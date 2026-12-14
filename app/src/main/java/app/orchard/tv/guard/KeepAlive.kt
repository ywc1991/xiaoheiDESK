package app.orchard.tv.guard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import app.orchard.tv.MainActivity
import app.orchard.tv.system.DiagLog

/**
 * Keeps xiaoheiDESK from staying gone (owner, 1.3.2).
 *
 * Two things bring it back on its own:
 *
 * - **A crash asks for a restart a moment later.** The alarm is held by the system, not by the
 *   dying process, so it still fires after the process is gone. A second one follows a few
 *   seconds later in case the first arrived before Android had finished taking the old process
 *   down. Crashes in a row are backed off, so a build that dies on start cannot machine-gun
 *   itself back to the front.
 * - **A check every minute.** If the guard is still bound, it does nothing but set the next
 *   one — a lookup, not work. If the guard is not bound (the firmware killed the process in the
 *   background, or dropped the accessibility service after a crash), it puts the guard back; the
 *   guard then decides what belongs in front, which is how an app the viewer opened is left
 *   alone. Only where no guard can be bound at all does it open Home itself, and then only when
 *   a home screen is what was in front.
 *
 * The firmware's own force-stop cannot be undone from inside the app; everything else that ends
 * the process — a crash, a kill for memory, the accessibility service being switched off — is
 * answered here.
 */
object KeepAlive {
    const val ACTION_CHECK = "app.orchard.tv.KEEPALIVE"
    private const val TAG = "XiaoheiGuard"
    /** The watchdog's beat. One wake-up a minute, and only a flag read when all is well. */
    private const val CHECK_MS = 60_000L
    /**
     * The same beat with the screen off. A panel that is off for the night does not need the
     * desk checked every minute, and a wake-up alarm that often is exactly what keeps a TV out
     * of deep standby.
     */
    private const val IDLE_CHECK_MS = 10 * 60_000L
    /** How long the guard is given to bind before Home is opened by hand. */
    private const val SETTLE_MS = 3_000L
    private const val REQUEST_CHECK = 7101
    private const val REQUEST_CRASH = 7102
    private const val REQUEST_CRASH_AGAIN = 7103

    private const val PREFS = "keepalive"
    private const val KEY_CRASHES = "crashes"
    private const val CRASH_WINDOW_MS = 3 * 60_000L

    private val handler = Handler(Looper.getMainLooper())

    /** Sets the next check. Called when Home opens, when the guard binds, and at boot. */
    fun arm(context: Context) =
        schedule(context, if (interactive(context)) CHECK_MS else IDLE_CHECK_MS, exact = false, request = REQUEST_CHECK)

    /**
     * Called from the crash handler while the process is still dying. Logs nothing itself: the
     * stack trace is already in the log by then.
     */
    fun onCrash(context: Context) {
        val delay = crashDelay(context)
        schedule(context, delay, exact = true, request = REQUEST_CRASH)
        schedule(context, delay + 5_000L, exact = true, request = REQUEST_CRASH_AGAIN)
    }

    /**
     * How long to wait before reopening after a crash: a second at first, longer when it keeps
     * happening, so a broken build does not fight the viewer for the screen.
     */
    private fun crashDelay(context: Context): Long {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val recent = prefs.getString(KEY_CRASHES, "").orEmpty()
            .split(',')
            .mapNotNull { it.toLongOrNull() }
            .filter { now - it in 0 until CRASH_WINDOW_MS }
        // commit, not apply: this thread is about to die, and apply's write would go with it.
        runCatching { prefs.edit().putString(KEY_CRASHES, (recent + now).joinToString(",")).commit() }
        return when {
            recent.isEmpty() -> 1_200L
            recent.size == 1 -> 10_000L
            else -> 60_000L
        }
    }

    /** One beat of the watchdog. Runs in whatever process the alarm started. */
    fun check(context: Context, done: () -> Unit) {
        val app = context.applicationContext
        // The next beat is set before anything else: a crash between here and the end of this
        // check must not leave xiaoheiDESK without one.
        arm(app)
        if (HomeGuardService.isRunning) {
            done()
            return
        }
        DiagLog.i("keep-alive: guard is not bound; putting it back")
        val restored = runCatching {
            GuardSetup.ensureEnabled(app)
            GuardSetup.rebindIfStalled(app)
        }.onFailure { Log.w(TAG, "keep-alive could not restore the guard", it) }.getOrDefault(false)
        DiagLog.i("keep-alive: guard restore requested (enabled now: $restored)")
        handler.postDelayed({
            if (!HomeGuardService.isRunning && shouldOpenByHand(app)) {
                DiagLog.i("keep-alive: no guard bound; opening Home")
                runCatching { app.startActivity(MainActivity.bringBackIntent(app)) }
                    .onFailure { Log.w(TAG, "keep-alive could not open Home", it) }
            }
            done()
        }, SETTLE_MS)
    }

    /**
     * Whether opening Home is the right thing: the screen is on, the guard is not out for standby
     * on purpose, and a home screen (or xiaoheiDESK itself) was what was in front. An app the
     * viewer opened is never covered.
     */
    private fun shouldOpenByHand(context: Context): Boolean {
        if (!interactive(context)) return false
        return frontIsHomeOrUs(context)
    }

    private fun interactive(context: Context): Boolean =
        runCatching { (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive }
            .getOrNull() ?: true

    /** Nothing in front but a home screen (or nothing at all, right after a kill). */
    private fun frontIsHomeOrUs(context: Context): Boolean {
        if (!HomeGuardService.usageStatsAllowed(context)) return false
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? android.app.usage.UsageStatsManager
            ?: return false
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(now - 20_000L, now) }.getOrNull() ?: return false
        val event = android.app.usage.UsageEvents.Event()
        var front: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            // MOVE_TO_FOREGROUND up to Android 9, ACTIVITY_RESUMED from 10: both are 1.
            if (event.eventType == 1) front = event.packageName
        }
        val pkg = front ?: return false
        return pkg == context.packageName || pkg in homePackages(context)
    }

    /** Every launcher the system knows, ours included. */
    private fun homePackages(context: Context): Set<String> = runCatching {
        context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0,
        ).mapNotNull { it.activityInfo?.packageName }.toSet()
    }.getOrDefault(emptySet())

    private fun schedule(context: Context, delayMs: Long, exact: Boolean, request: Int) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = PendingIntent.getBroadcast(
            context, request,
            Intent(context, KeepAliveReceiver::class.java).setAction(ACTION_CHECK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = SystemClock.elapsedRealtime() + delayMs
        val set = runCatching {
            if (exact && canBeExact(manager) && Build.VERSION.SDK_INT >= 23) {
                manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
            } else if (Build.VERSION.SDK_INT >= 23) {
                manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
            } else {
                manager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
            }
        }
        // An exact alarm the firmware does not allow: the inexact one still arrives, just later.
        if (set.isFailure) runCatching {
            manager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
        }
    }

    private fun canBeExact(manager: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < 31 || runCatching { manager.canScheduleExactAlarms() }.getOrDefault(true)
}

/** Receives the watchdog's beat and the restart after a crash. */
class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != KeepAlive.ACTION_CHECK) return
        // goAsync: the check waits a few seconds for the guard to bind, and the process must not
        // be let go of before it has finished.
        val pending = goAsync()
        KeepAlive.check(context) { pending.finish() }
    }
}

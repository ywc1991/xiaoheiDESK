package app.orchard.tv.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.orchard.tv.MainActivity
import app.orchard.tv.system.DiagLog

/**
 * After an in-place update — `adb install -r` or the in-app updater — open xiaoheiDESK on its own.
 * On a TV there is no app drawer to go back to: the owner would otherwise have to press Home to
 * find the new build, and, on this version, to find the activation gate.
 */
class UpgradeLaunchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DiagLog.i("upgrade receiver: action=" + intent.action + " data=" + intent.data)
        val mine = "package:" + context.packageName
        if (intent.action != Intent.ACTION_PACKAGE_ADDED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (intent.action == Intent.ACTION_PACKAGE_ADDED && intent.dataString != mine) return
        DiagLog.i("upgrade: package added/replaced, launching")
        val r = runCatching { context.startActivity(MainActivity.bringBackIntent(context)) }
        DiagLog.i("upgrade: startActivity ${r.isSuccess}")
    }
}

package app.orchard.tv.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * The first-install gate (owner, 1.2.8): a fresh install asks for the owner's code before the
 * desk opens. The answer is kept, so it is asked once and never again — until the app is
 * uninstalled and put on the TV afresh.
 */
object Activation {
    private const val PREFS = "activation"
    private const val KEY = "granted"

    /**
     * The code the owner hands out. Kept here, in one place, so it is easy to change.
     */
    const val CODE = "1314"

    /** Whether the code has been given. Read by the desk, so it is a state. */
    private var grantedState by mutableStateOf(false)

    /** Whether this is a fresh install: put on the TV for the first time, never updated. */
    private var freshState by mutableStateOf(false)

    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
        grantedState = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        // An install that was later updated is not a fresh one: the desk already ran on this TV.
        freshState = !grantedState && runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0)
                .let { it.firstInstallTime == it.lastUpdateTime }
        }.getOrDefault(false)
    }

    /** True while the desk is waiting for the code. */
    fun pending(): Boolean = freshState && !grantedState

    /** The code was given: let the desk open, and never ask again. */
    fun grant() {
        grantedState = true
        freshState = false
        if (::app.isInitialized) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY, true) }
    }

    /** Whether the code typed in is the owner's. */
    fun accepts(code: String): Boolean = code == CODE
}

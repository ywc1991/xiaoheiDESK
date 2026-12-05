package app.orchard.tv.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * The gate on this version (owner, 1.2.9): the code is asked once, before the desk opens, whether
 * the app was installed fresh or updated from an older build. Once it has been given it is kept,
 * so every later update opens straight into the desk. Only uninstalling the app clears the answer.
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

    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
        grantedState = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    /** True until the code has been given — on a fresh install or on an update to this version. */
    fun pending(): Boolean = !grantedState

    /** The code was given: let the desk open, and never ask again on any later update. */
    fun grant() {
        grantedState = true
        if (::app.isInitialized) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY, true) }
    }

    /** Whether the code typed in is the owner's. */
    fun accepts(code: String): Boolean = code == CODE
}

package app.orchard.tv.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import android.os.SystemClock
import android.provider.Settings
import app.orchard.tv.apps.IconLibrary
import app.orchard.tv.guard.GuardSetup
import app.orchard.tv.system.DeviceClass
import app.orchard.tv.wallpaper.XiaoheiQuality
import java.security.MessageDigest

/**
 * How the focused app shows itself, named after tvOS's Accessibility > Increase Contrast > Focus Style.
 *
 * tvOS's standard focus relies on the Siri Remote's touch surface: the icon tilts with the thumb, and
 * that motion is what the eye follows. With the D-pad remotes these TVs ship with, the icon only
 * grows, and owners lost track of it. High Contrast adds a white frame and is the default here.
 */
enum class FocusStyle(val key: String) {
    Standard("standard"), HighContrast("high_contrast");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: HighContrast
    }
}

/**
 * Where interface sounds come from. The TV's own are silent wherever its key sound setting is off,
 * which many TVs ship with (Sony, issue #160; #169), so that is not the default there.
 */
/**
 * Which of the museum paintings the gallery screensaver shows: the whole collection, just the
 * Chinese paintings, or just the Western ones (owner, 1.1.20).
 */
enum class ArtScope(val key: String) {
    All("all"), Chinese("cn"), Western("west");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: All
    }
}

/**
 * Which clock the Clock screensaver draws (owner, 1.2.6): the large clock that has been there since
 * 1.0, a split-flap board (Halo TV's screensaver), or a square wall clock with a glowing dial.
 */
enum class ClockStyle(val key: String) {
    Large("large"), Flip("flip"), Frame("frame"), Astro("astro");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Large
    }
}

enum class UiSounds(val key: String) {
    Tv("tv"), Xiaohei("aerial"), Off("off");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/**
 * How much of the interface's light and motion to draw. Full is the glass panels, a focused tile's
 * sheen, parallax and shadow, and the panel's highest refresh rate. Lite draws the panels in plain
 * dark glass (no offscreen layer per frame), a focused tile without sheen, parallax or shadow, and
 * stays at 60 Hz: for TVs whose GPU cannot keep up (issues #232, #354). Auto is Lite on a low-end
 * TV (DeviceClass) and Full elsewhere.
 */
enum class Effects(val key: String) {
    Auto("auto"), Full("full"), Lite("lite");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Auto
    }
}

/** xiaoheiDESK's own preferences. Compose state, written on the main thread only. */
object XiaoheiSettings {
    private const val PREFS = "settings"
    private var started = false
    private lateinit var app: Context

    private var chosenFocusStyle by mutableStateOf(FocusStyle.HighContrast)

    /** The style chosen; always the white frame in Elders mode (Restricted), where it is easiest to see (#969). */
    val focusStyle: FocusStyle get() = if (Restricted.active && Restricted.kind == RestrictedKind.Elders) FocusStyle.HighContrast else chosenFocusStyle


    /** TV inputs pinned to Home as tiles, by TvInputInfo id. */
    var pinnedSources by mutableStateOf<Set<String>>(emptySet()); private set

    /**
     * The input to open when the TV is switched on (a set-top box, an Apple TV), by TvSource id;
     * null for none. Home still comes back to xiaoheiDESK. Issue #25.
     */
    var bootSource by mutableStateOf<String?>(null); private set

    /**
     * An app to open when the TV is switched on instead of an input, by package name: a live TV
     * app that plays the last channel. Only one of this and [bootSource] is set.
     */
    var bootApp by mutableStateOf<String?>(null); private set

    /**
     * Only the top row on Home, low on the screen, so the wallpaper (a family photo) shows above it,
     * as tvOS does under a full-screen top shelf. The rest of the grid is one press down.
     */
    var oneRowHome by mutableStateOf(true); private set

    /**
     * Apps a row on Home: [HOME_COLUMNS], five by default as xiaoheiDESK always had, six as tvOS 26 lays
     * them out, four for bigger tiles from the sofa. Folders follow it.
     */
    private var chosenColumns by mutableIntStateOf(DEFAULT_HOME_COLUMNS)

    /** The number chosen; [Restricted.COLUMNS] in Kids and Elders mode, for bigger tiles from the sofa. */
    val homeColumns: Int get() = if (Restricted.active) Restricted.COLUMNS else chosenColumns

    /**
     * Home shows only its first this many tiles, for trying a nearly empty Home on a TV that has
     * many apps (ConfigReceiver preview_apps). Kept in memory only: nothing is hidden or moved,
     * and the next start, or 0, shows them all again.
     */
    var previewApps by mutableIntStateOf(0)

    /** In one-row mode, the top of the second row peeking under the first; off hides it until you go down. */
    var peekNextRow by mutableStateOf(true); private set

    /** Interface sounds (system/Sounds), as tvOS plays them on every press. */
    var uiSounds by mutableStateOf(UiSounds.Tv); private set

    /** The Liquid Glass plate under the top row; some prefer the apps straight on the wallpaper (#151). */
    var homePlate by mutableStateOf(true); private set

    /** The little black-cat companion that sits on the wallpaper and reacts to OK. Off unless asked for. */
    var showDeskCat by mutableStateOf(false); private set

    /** Show gallery/USB paintings whole (letterboxed) instead of cropping them to fill the screen. */
    var artFitWhole by mutableStateOf(true); private set

    /** Which museum paintings the gallery screensaver draws from (owner, 1.1.20). */
    var artScope by mutableStateOf(ArtScope.All); private set

    /** Which clock the Clock screensaver draws (owner, 1.2.6). */
    var clockStyle by mutableStateOf(ClockStyle.Large); private set

    /** Seconds each screensaver picture (photos, gallery, USB) stays before advancing. */
    private var chosenArtSlideSeconds by mutableIntStateOf(DEFAULT_ART_SLIDE_SECONDS)

    /** The picture-advance interval in seconds, one of [ART_SLIDE_SECONDS]. */
    val artSlideSeconds: Int get() = chosenArtSlideSeconds

    /**
     * Which picture comes next: shuffled (the default, so a visit never opens on the same picture
     * twice and never walks the same order twice) or in the owner's own arrangement — the folder
     * order on a USB drive, the gallery's list for photos (owner, 1.2.6).
     */
    var saverShuffle by mutableStateOf(true); private set

    /**
     * The picture a "Hold" (no-switch) screensaver last rested on, per source. Stored as a stable
     * id — a Wallpaper id for Photos, an Artwork's file path for Gallery/USB — so the next visit
     * opens on the same picture instead of a fresh shuffle. Only consulted when [artSlideSeconds]
     * is [ART_SLIDE_STAY]; an advancing slideshow keeps its old start-each-visit behaviour.
     */
    private var lastHoldPhoto by mutableStateOf<String?>(null)
    private var lastHoldGallery by mutableStateOf<String?>(null)
    private var lastHoldUsb by mutableStateOf<String?>(null)

    /** The remembered picture for a still-picture screensaver, null until one has been shown. */
    fun lastHoldPicture(source: String): String? = when (source) {
        "photos" -> lastHoldPhoto
        "gallery" -> lastHoldGallery
        "usb" -> lastHoldUsb
        else -> null
    }

    /** Remember where a Hold screensaver stopped, so the next visit opens on that picture. */
    fun rememberHoldPicture(source: String, id: String) {
        val key = when (source) {
            "photos" -> "saver_hold_photo"
            "gallery" -> "saver_hold_gallery"
            "usb" -> "saver_hold_usb"
            else -> return
        }
        when (source) {
            "photos" -> lastHoldPhoto = id
            "gallery" -> lastHoldGallery = id
            "usb" -> lastHoldUsb = id
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(key, id) }
    }

    /** Pop a corner panel preview while focus rests on date/weather/settings. Off by default. */
    var cornerAutoPeek by mutableStateOf(false); private set

    /** The clock, with the date and weather, in the top right instead of the top left. */
    var clockRight by mutableStateOf(false); private set

    /** The date and weather over a big clock above the top row, instead of one small line in the corner. */
    var largeClock by mutableStateOf(false); private set

    /**
     * The moving wallpaper (aerial films, the owner's own videos) plays on the top row whatever the
     * keys do, under a little shade, rather than only once Home has sat still (issues #360, #456).
     * The grid below and panels still stop it: they cover it.
     */
    var wallpaperAlwaysMoves by mutableStateOf(false); private set

    /** The weather beside the clock; off for those who want the time alone (issue #472). */
    var showWeather by mutableStateOf(true); private set

    /**
     * The time over xiaoheiDESK's aerial and photo screensavers (issue #240: TCL's firmware puts its own
     * clock over the system screensaver). The clock screensaver is the clock and keeps it.
     */
    var screensaverClock by mutableStateOf(false); private set

    /** A thin white mat around the screensaver picture, so the screen reads as a framed print. */
    var screensaverFrame by mutableStateOf(true); private set

    /**
     * Whether a screensaver film plays its own soundtrack (owner, 1.3.2). This is the film's own
     * audio — a video the owner added, or an aerial that carries one — not a soundtrack of ours.
     * Off by default: a screensaver that speaks up unasked is startling in a living room.
     */
    var saverVideoSound by mutableStateOf(false); private set

    /**
     * Which of the owner's films the video screensaver plays (owner, 1.3.2): the film's id, or null
     * for all of them in turn. A film deleted since leaves the id behind; the saver then plays all,
     * as it did before there was a choice, rather than nothing.
     */
    var saverFilm by mutableStateOf<String?>(null); private set

    /** Every app's name under its tile, not only the focused one's (issue #28), the top row's on the glass plate too. */
    private var chosenAllNames by mutableStateOf(false)

    /** As chosen; always every name in Elders mode (Restricted). */
    val showAllNames: Boolean get() = chosenAllNames || (Restricted.active && Restricted.kind == RestrictedKind.Elders)

    /** Back on Home's top row starts the screensaver, as on tvOS; off for homes where it gets pressed by accident (issue #94). */
    var backStartsScreensaver by mutableStateOf(true); private set

    /**
     * Parental PIN (issue #10): asked before TV settings open and before hidden apps come back.
     * Kept as a SHA-256 hash. One right entry holds for a while, until Home is pressed, xiaoheiDESK
     * leaves the screen or the screensaver starts.
     */
    var pinSet by mutableStateOf(false); private set

    /**
     * The PIN is four presses of the arrow keys rather than four digits: quicker on a remote with
     * no number keys, and a child watching sees nothing on screen to copy (issue #368).
     */
    var pinArrows by mutableStateOf(false); private set
    private var pinHash: String? = null
    private var unlockedUntil = 0L
    private const val UNLOCK_MS = 10 * 60 * 1000L

    /**
     * Minutes of no input on Home before xiaoheiDESK's screensaver starts (issue #66). The firmware's own
     * screensaver still caps it: xiaoheiDESK starts just ahead of that one, see MainActivity.
     * [NEVER] starts none, and switches off the system's while that is xiaoheiDESK's (issue #333).
     */
    var screensaverMinutes by mutableStateOf(DEFAULT_SCREENSAVER_MINUTES); private set

    const val NEVER = 0

    val screensaverChoices = listOf(2, 5, 10, 20, NEVER)

    /**
     * Hours the screensaver keeps the panel on before the TV's own sleep settings take over.
     * Holding it keeps the firmware's screensaver off ours; letting go lets the panel sleep.
     * [HOLD_ALWAYS] keeps it lit until a key ends the screensaver.
     */
    var holdHours by mutableStateOf(DEFAULT_HOLD_HOURS); private set

    const val HOLD_ALWAYS = 0

    val HOLD_HOUR_CHOICES = listOf(4, 12, 24, HOLD_ALWAYS)
    private const val DEFAULT_HOLD_HOURS = 4

    /** Which of Apple's files the aerial screensaver plays; Auto is the best this TV decodes (issues #198, #217). */
    var xiaoheiQuality by mutableStateOf(XiaoheiQuality.Auto); private set

    var effects by mutableStateOf(Effects.Auto); private set

    /** This TV counts as low-end for [Effects.Auto]; see DeviceClass. */
    var lowEnd = false; private set

    /** Draw the lighter interface (see [Effects]). */
    val lite: Boolean get() = effects == Effects.Lite || (effects == Effects.Auto && lowEnd)
    private const val DEFAULT_SCREENSAVER_MINUTES = 5

    val HOME_COLUMNS = 4..6
    private const val DEFAULT_HOME_COLUMNS = 5

    /** The interval that means "do not switch": the picture stays up until stepped by hand. */
    const val ART_SLIDE_STAY = 0

    /**
     * Picture-advance intervals offered in Settings, in seconds. [ART_SLIDE_STAY] is the owner
     * pinning one picture: it stays until the remote steps it, so no timer is started at all.
     */
    val ART_SLIDE_SECONDS = listOf(ART_SLIDE_STAY, 15, 30, 60, 120)
    private const val DEFAULT_ART_SLIDE_SECONDS = 30

    fun init(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        chosenFocusStyle = FocusStyle.of(prefs.getString("focus_style", null))
        pinnedSources = prefs.getStringSet("pinned_sources", null)?.toSet() ?: emptySet()
        bootSource = prefs.getString("boot_source", null)
        bootApp = prefs.getString("boot_app", null)
        pinHash = prefs.getString("pin_hash", null)
        pinSet = pinHash != null
        pinArrows = prefs.getBoolean("pin_arrows", false)
        oneRowHome = prefs.getBoolean("one_row_home", true)
        peekNextRow = prefs.getBoolean("peek_next_row", true)
        chosenColumns = prefs.getInt("home_columns", DEFAULT_HOME_COLUMNS).takeIf { it in HOME_COLUMNS } ?: DEFAULT_HOME_COLUMNS
        clockRight = prefs.getBoolean("clock_right", false)
        largeClock = prefs.getBoolean("large_clock", false)
        homePlate = prefs.getBoolean("home_plate", true)
        showDeskCat = prefs.getBoolean("show_desk_cat", false)
        artFitWhole = prefs.getBoolean("art_fit_whole", true)
        artScope = ArtScope.of(prefs.getString("art_scope", null))
        clockStyle = ClockStyle.of(prefs.getString("clock_style", null))
        chosenArtSlideSeconds = prefs.getInt("art_slide_seconds", DEFAULT_ART_SLIDE_SECONDS)
            .takeIf { it in ART_SLIDE_SECONDS } ?: DEFAULT_ART_SLIDE_SECONDS
        // Off only when the owner asked for the arrangement they made; shuffled is the default.
        saverShuffle = prefs.getBoolean("saver_shuffle", true)
        lastHoldPhoto = prefs.getString("saver_hold_photo", null)
        lastHoldGallery = prefs.getString("saver_hold_gallery", null)
        lastHoldUsb = prefs.getString("saver_hold_usb", null)
        cornerAutoPeek = prefs.getBoolean("corner_auto_peek", false)
        chosenAllNames = prefs.getBoolean("show_all_names", false)
        wallpaperAlwaysMoves = prefs.getBoolean("wallpaper_always_moves", false)
        showWeather = prefs.getBoolean("show_weather", true)
        // Off unless chosen: the screensaver is left to the picture alone, no time in the corner.
        screensaverClock = prefs.getBoolean("screensaver_clock", false)
        screensaverFrame = prefs.getBoolean("screensaver_frame", true)
        saverVideoSound = prefs.getBoolean("saver_video_sound", false)
        // Null means every film in turn, which is how the video saver has always played them.
        saverFilm = prefs.getString("saver_film", null)?.takeIf { it.isNotBlank() }
        // Before 1.28 this was on or off; on meant whichever sounds xiaoheiDESK played.
        uiSounds = UiSounds.of(prefs.getString("ui_sounds_kind", null)) ?: when {
            !prefs.getBoolean("ui_sounds", true) -> UiSounds.Off
            Settings.System.getInt(app.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) == 1 -> UiSounds.Tv
            else -> UiSounds.Xiaohei
        }
        backStartsScreensaver = prefs.getBoolean("back_starts_screensaver", true)
        screensaverMinutes = prefs.getInt("screensaver_minutes", DEFAULT_SCREENSAVER_MINUTES)
        holdHours = prefs.getInt("saver_hold_hours", DEFAULT_HOLD_HOURS)
        xiaoheiQuality = XiaoheiQuality.of(prefs.getString("aerial_quality", null))
        effects = Effects.of(prefs.getString("effects", null))
        lowEnd = DeviceClass.lowEnd(app)
    }

    fun chooseBootSource(id: String?) {
        bootSource = id
        bootApp = null
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("boot_source", id).remove("boot_app") }
    }

    fun chooseBootApp(pkg: String?) {
        bootApp = pkg
        bootSource = null
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("boot_app", pkg).remove("boot_source") }
    }

    /** Something opens when the TV is switched on. */
    val hasBootTarget: Boolean get() = bootSource != null || bootApp != null

    val locked: Boolean get() = pinSet && SystemClock.elapsedRealtime() > unlockedUntil

    fun unlock(pin: String): Boolean {
        if (hash(pin) != pinHash) return false
        unlockedUntil = SystemClock.elapsedRealtime() + UNLOCK_MS
        return true
    }

    fun relock() { unlockedUntil = 0L }

    /** Whether [pin] is the PIN, without unlocking anything: for leaving Kids mode and its time limits. */
    fun pinMatches(pin: String): Boolean = pinHash != null && hash(pin) == pinHash

    /** Sets the PIN, digits or [arrows] (U, D, L, R), or turns it off with null. */
    fun choosePin(pin: String?, arrows: Boolean = false) {
        pinHash = pin?.let(::hash)
        pinSet = pinHash != null
        pinArrows = pin != null && arrows
        // Locked from the start: a parent who sets the PIN and hands the remote over expects it
        // to hold at once, not after the next Home press (issue #718).
        unlockedUntil = 0L
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("pin_hash", pinHash); putBoolean("pin_arrows", pinArrows) }
    }

    private fun hash(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("aerial:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    fun chooseOneRowHome(on: Boolean) {
        oneRowHome = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("one_row_home", on) }
    }

    fun chooseHomeColumns(columns: Int) {
        if (columns !in HOME_COLUMNS) return
        chosenColumns = columns
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putInt("home_columns", columns) }
    }

    fun choosePeekNextRow(on: Boolean) {
        peekNextRow = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("peek_next_row", on) }
    }

    fun chooseUiSounds(kind: UiSounds) {
        uiSounds = kind
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("ui_sounds_kind", kind.key) }
    }

    fun chooseHomePlate(on: Boolean) {
        homePlate = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("home_plate", on) }
    }

    fun chooseClockRight(on: Boolean) {
        clockRight = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("clock_right", on) }
    }

    fun chooseShowDeskCat(on: Boolean) {
        showDeskCat = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("show_desk_cat", on) }
    }

    fun chooseArtFitWhole(on: Boolean) {
        artFitWhole = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("art_fit_whole", on) }
    }

    fun chooseArtScope(scope: ArtScope) {
        artScope = scope
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("art_scope", scope.key) }
    }

    fun chooseClockStyle(style: ClockStyle) {
        clockStyle = style
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("clock_style", style.key) }
    }

    fun chooseArtSlideSeconds(seconds: Int) {
        if (seconds !in ART_SLIDE_SECONDS) return
        chosenArtSlideSeconds = seconds
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putInt("art_slide_seconds", seconds) }
    }

    fun chooseSaverShuffle(on: Boolean) {
        saverShuffle = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("saver_shuffle", on) }
    }

    fun chooseCornerAutoPeek(on: Boolean) {
        cornerAutoPeek = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("corner_auto_peek", on) }
    }

    fun chooseLargeClock(on: Boolean) {
        largeClock = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("large_clock", on) }
    }

    fun chooseShowAllNames(on: Boolean) {
        chosenAllNames = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("show_all_names", on) }
    }

    fun chooseWallpaperAlwaysMoves(on: Boolean) {
        wallpaperAlwaysMoves = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("wallpaper_always_moves", on) }
    }

    fun chooseShowWeather(on: Boolean) {
        showWeather = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("show_weather", on) }
    }

    fun chooseScreensaverClock(on: Boolean) {
        screensaverClock = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("screensaver_clock", on) }
    }

    fun chooseScreensaverFrame(on: Boolean) {
        screensaverFrame = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("screensaver_frame", on) }
    }

    fun chooseSaverVideoSound(on: Boolean) {
        saverVideoSound = on
        // The screensaver's players watch this and unmute at once, so a choice made while one is
        // up is heard without leaving and coming back.
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("saver_video_sound", on) }
    }

    /** [id] null: every film in turn. */
    fun chooseSaverFilm(id: String?) {
        saverFilm = id
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (id == null) remove("saver_film") else putString("saver_film", id)
        }
    }

    fun chooseBackStartsScreensaver(on: Boolean) {
        backStartsScreensaver = on
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("back_starts_screensaver", on) }
    }

    fun chooseXiaoheiQuality(quality: XiaoheiQuality) {
        xiaoheiQuality = quality
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("aerial_quality", quality.key) }
    }

    fun chooseScreensaverMinutes(minutes: Int) {
        screensaverMinutes = minutes
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putInt("screensaver_minutes", minutes) }
        GuardSetup.setSystemScreensaverOff(app, minutes == NEVER)
    }

    fun chooseHoldHours(hours: Int) {
        holdHours = hours
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putInt("saver_hold_hours", hours) }
    }

    fun setPinned(inputId: String, pinned: Boolean) {
        pinnedSources = if (pinned) pinnedSources + inputId else pinnedSources - inputId
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putStringSet("pinned_sources", pinnedSources) }
    }


    fun chooseEffects(choice: Effects) {
        effects = choice
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("effects", choice.key) }
    }

    fun chooseFocusStyle(style: FocusStyle) {
        chosenFocusStyle = style
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("focus_style", style.key) }
    }

}

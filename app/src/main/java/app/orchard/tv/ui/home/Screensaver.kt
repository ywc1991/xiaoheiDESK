package app.orchard.tv.ui.home

import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import app.orchard.tv.MainActivity
import app.orchard.tv.R
import app.orchard.tv.system.SystemScreensaver
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.orchard.tv.ui.components.FilmSlot
import app.orchard.tv.apps.AppEntry
import app.orchard.tv.system.DiagLog
import app.orchard.tv.ui.components.Dissolve
import app.orchard.tv.ui.components.diagLayer
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.ui.theme.InterDisplay
import app.orchard.tv.settings.ClockStyle
import app.orchard.tv.weather.Weather
import app.orchard.tv.weather.WeatherKind
import androidx.compose.ui.res.stringResource
import app.orchard.tv.wallpaper.XiaoheiStream
import app.orchard.tv.wallpaper.Xiaohei
import app.orchard.tv.wallpaper.XiaoheiSet
import androidx.compose.runtime.mutableStateListOf
import app.orchard.tv.settings.XiaoheiSettings
import app.orchard.tv.wallpaper.XiaoheiFormats
import app.orchard.tv.wallpaper.XiaoheiQuality
import app.orchard.tv.wallpaper.ArtGallery
import app.orchard.tv.wallpaper.Images
import app.orchard.tv.wallpaper.XiaoheiFilms
import app.orchard.tv.wallpaper.ScreensaverMode
import app.orchard.tv.wallpaper.WallpaperKind
import app.orchard.tv.wallpaper.Wallpapers
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * xiaoheiDESK's screensaver, shown on Home after a few idle minutes, before the firmware's
 * (ad-carrying) one would start. Four kinds, chosen in Personalize:
 *
 * - xiaoheiDESK: Apple TV's aerial films, streamed from Apple, with the place named as the camera moves.
 * - Photos: the owner's own photos (the daily ones when there are none), slowly drifting, each
 *   with where it was taken.
 * - Clock: a large clock over the wallpaper, moving once a minute so nothing burns in.
 * - Videos: the owner's local films, uploaded from the phone page, playing silently offline.
 *
 * If the films cannot be reached, xiaoheiDESK falls back to Photos. Left and right step to the previous
 * or next film or photo, as on Apple TV; see [ScreensaverSkips].
 *
 * Until one is chosen the kind follows the wallpaper (Wallpapers.screensaver): aerial films with the
 * aerial wallpaper, photos with a picture, starting from that picture.
 *
 * With [carry], Home's own wallpaper carries on as the screensaver: the aerial wallpaper's film
 * already moving behind Home, or its picture beginning to draw in there, before the photos move on
 * from it. Home fades away around it (HomeScreen, whose clock becomes the screensaver's).
 */
@Composable
fun Screensaver(visible: Boolean, apps: List<AppEntry>, now: LocalDateTime, skips: ScreensaverSkips, carry: SaverCarry? = null) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(1200, easing = Motion.EaseOut)),
        // Leaves quickly: the viewer pressed a key and wants Home back.
        exit = fadeOut(tween(220, easing = Motion.EaseOut)),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Follows Home while up (the film may fail and hand over to the screensaver's own), and
        // stays as it was through the fade out, so leaving does not start a player.
        val held = remember { mutableStateOf(carry) }
        if (visible) held.value = carry
        when (val carried = held.value) {
            is SaverCarry.Film -> { FilmCarry(carried.film, now, skips.steps); return@AnimatedVisibility }
            is SaverCarry.Still -> { PhotoSaver(now, skips.steps, carried.wallpaper, carried); return@AnimatedVisibility }
            null -> Unit
        }
        val context = LocalContext.current
        var xiaoheiFailed by remember { mutableStateOf(false) }
        var videosFailed by remember { mutableStateOf(false) }
        var artFailed by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (Wallpapers.screensaver) {
                ScreensaverMode.Xiaohei -> if (xiaoheiFailed) PhotoSaver(now, skips.steps) else XiaoheiSaver(
                    now, skips.steps, onUnavailable = { xiaoheiFailed = true }, startAt = remember {
                        // A paused wallpaper film still holds the decoder (one 4K decoder, MiTV-MFTR0).
                        LiveFilm.onHome?.letDecoderGo()
                        XiaoheiStart.start(context)
                    },
                )
                ScreensaverMode.Photos -> PhotoSaver(now, skips.steps, remember { Wallpapers.screensaverPicture() })
                ScreensaverMode.Gallery -> if (artFailed) PhotoSaver(now, skips.steps) else ArtSaver(
                    ArtGallery.Source.Online, now, skips.steps, onUnavailable = { artFailed = true },
                )
                ScreensaverMode.Usb -> if (artFailed) PhotoSaver(now, skips.steps) else ArtSaver(
                    ArtGallery.Source.Usb, now, skips.steps, onUnavailable = { artFailed = true },
                )
                ScreensaverMode.Clock -> when (XiaoheiSettings.clockStyle) {
                    ClockStyle.Flip -> FlipClockSaver(now)
                    ClockStyle.Frame -> FrameClockSaver(now)
                    // The starfield clock takes left / right to step through the celestial bodies.
                    ClockStyle.Astro -> AstroClockSaver(now, skips.steps)
                    ClockStyle.Large -> ClockSaver(apps, now)
                }
                ScreensaverMode.System -> ClockSaver(apps, now)
                ScreensaverMode.Videos -> if (videosFailed) PhotoSaver(now, skips.steps) else VideoSaver(skips.steps, onUnavailable = { videosFailed = true })
            }
            // A thin white mat over the picture's edge, so the screen reads as a framed print (owner).
            // Drawn above every saver mode and clear of the player, so it cannot disturb decoding.
            // The art saver draws its own, hugging the painting, so it is left out here; so are the
            // two clock styles that bring their own frame — the flap board has none, and the wall
            // clock's square is the frame (owner, 1.2.6).
            val ownFrame = Wallpapers.screensaver == ScreensaverMode.Gallery ||
                Wallpapers.screensaver == ScreensaverMode.Usb ||
                (Wallpapers.screensaver == ScreensaverMode.Clock && XiaoheiSettings.clockStyle != ClockStyle.Large)
            if (!ownFrame) PictureFrame()
        }
    }
}

/**
 * The white border around the screensaver picture, like a picture frame's mat. Drawn on top of
 * every saver; the labels sit well inside it (their margins are larger than [frameWidth]), so no
 * text is covered. Off via XiaoheiSettings.screensaverFrame.
 */
@Composable
private fun PictureFrame() {
    if (!XiaoheiSettings.screensaverFrame) return
    Canvas(Modifier.fillMaxSize().diagLayer("picture-frame")) {
        val t = frameWidth.toPx()
        val w = size.width
        val h = size.height
        val white = frameColor
        drawRect(white, topLeft = Offset(0f, 0f), size = Size(w, t))
        drawRect(white, topLeft = Offset(0f, h - t), size = Size(w, t))
        drawRect(white, topLeft = Offset(0f, 0f), size = Size(t, h))
        drawRect(white, topLeft = Offset(w - t, 0f), size = Size(t, h))
    }
}

private val frameWidth = 22.dp

/**
 * The mount's colours, taken from a real gallery mount rather than from the screen: the ivory face of
 * the board, the white core its 45° cut exposes, the shadow that cut throws on the picture side, and
 * a narrower moulding outside it that is a shade deeper than the board (owner, 1.1.19).
 */
private val frameColor = Color(0xFFF7F3E8)
private val frameCore = Color(0xFFFFFFFF)
private val frameBevel = Color(0xFFCFC7B4)
private val frameMoulding = Color(0xFFD8CDB6)

/** Between a painting's bottom edge and its name, which now sits on the painting itself. */
private val CAPTION_INSET = 34.dp

/**
 * Left / right on the remote while the screensaver is up. The host (MainActivity on Home,
 * XiaoheiDream as the system screensaver) offers every key here first; keys not taken here wake.
 */
class ScreensaverSkips {
    private val flow = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val steps: SharedFlow<Int> get() = flow

    /** True if the screensaver took [event], both its down and its up. Only the starfield clock
     * steps through anything in Clock mode; the other clocks let left / right wake the screen. */
    fun onKey(event: KeyEvent): Boolean {
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> return false
        }
        if (Wallpapers.screensaver == ScreensaverMode.Clock &&
            XiaoheiSettings.clockStyle != ClockStyle.Astro) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) flow.tryEmit(step)
        return true
    }
}

/** What of Home's wallpaper carries on as the screensaver. */
sealed interface SaverCarry {
    /** The aerial wallpaper's film, moving on behind Home. */
    class Film(val film: LiveFilm) : SaverCarry

    /** The wallpaper's picture, drawing in behind Home (HomeBackground) as the photos' first. */
    class Still(val wallpaper: app.orchard.tv.wallpaper.Wallpaper) : SaverCarry {
        /** The photos have moved on over it: Home's picture can stop. */
        var covered by mutableStateOf(false)
    }
}

/**
 * What a wallpaper's picture is, for the screensaver: where it was taken, else its name. The owner's
 * own photos have no name but "My Photo", which says nothing over the photo itself.
 */
fun stillCaption(wp: app.orchard.tv.wallpaper.Wallpaper): String? =
    if (wp.kind == WallpaperKind.Photo) null else wp.caption?.takeIf { it.isNotBlank() } ?: wp.title

/** How long one slow push in (or back out) of a still wallpaper takes. */
private const val DRAW_IN_MS = 60_000

/** Pushes in and back out, slowly, for as long as the screensaver is up; from 0, the picture as Home has it. */
suspend fun drawIn(push: Animatable<Float, *>) {
    while (true) {
        push.animateTo(1f, tween(DRAW_IN_MS, easing = LinearEasing))
        push.animateTo(0f, tween(DRAW_IN_MS, easing = LinearEasing))
    }
}

/** [image] over the whole screen, [push] (0 to 1) of the way into its slow draw-in: larger by 8%, drifting right. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDrawingIn(image: ImageBitmap, push: Float, alpha: Float = 1f) {
    val s = 1f + 0.08f * push
    // Scaled and moved by the canvas, in fractions of a pixel: placed on whole pixels, the picture
    // stood still and jumped a pixel every few frames, its edges at different times (it draws in
    // only 2-3 px a second), and read as a shake (Xiaomi MiTV-MFTR0).
    val drift = 24.dp.toPx() * push
    withTransform({
        translate(left = drift)
        scale(s, s, center)
    }) {
        drawImage(
            image,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.Low,
        )
    }
}

/** Where a screensaver of aerials starts when it cannot carry Home's player on (XiaoheiDream). */
object XiaoheiStart {
    /**
     * Where a screensaver of aerials starts: the film and moment the aerial wallpaper or the last
     * screensaver left (one spot for both, whatever the wallpaper, so the two are always the same
     * film), or the day's new film from its start (XiaoheiSet.takeDaily).
     */
    fun start(context: android.content.Context): Pair<String, Long>? {
        XiaoheiSet.takeDaily(context)?.let { film ->
            DiagLog.i("today's new film ${film.id}")
            Wallpapers.leaveLiveFilm(film.id, 0L)
            return film.id to 0L
        }
        return LiveFilm.onHome?.spot() ?: Wallpapers.liveSpot()
    }

    /**
     * A few seconds before Home's screensaver: where it is to start in another format than the
     * wallpaper's (Dolby Vision chosen), that start is fetched to disk, at the moment the wallpaper's
     * film will be at [leadMs] on (XiaoheiStream.prepareStart). The screensaver then starts there.
     */
    suspend fun prepareAhead(context: android.content.Context, leadMs: Long) {
        // Gallery/USB: scan the drive and decode the first painting now, while Home is still up,
        // so the screensaver does not open onto seconds of black (owner, 1.1.21).
        if (Wallpapers.screensaver == ScreensaverMode.Usb || Wallpapers.screensaver == ScreensaverMode.Gallery) {
            val src = if (Wallpapers.screensaver == ScreensaverMode.Usb) ArtGallery.Source.Usb else ArtGallery.Source.Online
            ArtPrefetch.warm(context, src)
            return
        }
        if (Wallpapers.screensaver != ScreensaverMode.Xiaohei || XiaoheiFormats.screensaverCarriesWallpaper(context)) return
        val quality = XiaoheiFormats.forScreensaver(context, overWallpaper = true).let { q ->
            xiaoheiQualityCap?.takeIf { it.ordinal < q.ordinal } ?: q
        }
        val live = LiveFilm.onHome
        // A new day starts the screensaver on its new film, from the start (start()).
        val (id, at) = if (XiaoheiSet.due(context)) XiaoheiSet.nextNew(context).id to 0L
            else live?.spot()?.let { (id, at) -> id to at + if (live.moving) leadMs else 0L } ?: Wallpapers.liveSpot() ?: return
        val film = XiaoheiFilms.all(context).firstOrNull { it.id == id } ?: return
        XiaoheiStream.prepareStart(context, film, quality, xiaoheiFilmsOverHttp, at)
    }

    /** A screensaver of aerials of its own is up (Home's or the dream): it moves the wallpaper's spot on. */
    @Volatile
    var running = false
}

/**
 * The aerial wallpaper's film carried on as the screensaver, one shot from Home: the same player,
 * in the wallpaper's own format, through to the films after it. Not with Dolby Vision chosen by hand
 * (XiaoheiFormats.screensaverCarriesWallpaper): these TVs have one 4K decoder, and the switch showed
 * black for 1–3.5 s (Xiaomi MiTV-MFTR0), which only an owner who asked for Dolby Vision should get.
 */
@Composable
private fun FilmCarry(film: LiveFilm, now: LocalDateTime, steps: SharedFlow<Int>) {
    var caption by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(film.film) {
        while (true) {
            caption = film.film?.captionAt((film.positionMs / 1000).toInt())
            delay(1000)
        }
    }
    val context = LocalContext.current
    LaunchedEffect(steps) { steps.collect { film.skip(context, it) } }
    // A new day's film comes in as the screensaver starts, over the wallpaper's film (XiaoheiSet).
    LaunchedEffect(Unit) { if (XiaoheiSet.due(context)) film.skip(context, 1) }
    Labels(caption, now, showTime = false, shade = false)
}

/** Where the labels' shade ends at the top and starts at the bottom, of the screen's height. */
private const val SHADE_TOP = 0.18f
private const val SHADE_BOTTOM = 0.7f

/**
 * The labels' shade, baked small and stretched: as two full-screen gradients drawn each frame it
 * was the costliest thing on the screen over a playing film (see Images.homeShade).
 */
private val labelShadeImage by lazy { labelShade() }

private fun labelShade(): ImageBitmap {
    val h = 128f
    val out = android.graphics.Bitmap.createBitmap(4, h.toInt(), android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    fun black(a: Float) = android.graphics.Color.argb((a * 255).roundToInt(), 0, 0, 0)
    c.drawRect(0f, 0f, 4f, h, android.graphics.Paint().apply {
        shader = android.graphics.LinearGradient(0f, h * SHADE_BOTTOM, 0f, h, 0, black(0.45f), android.graphics.Shader.TileMode.CLAMP)
    })
    c.drawRect(0f, 0f, 4f, h, android.graphics.Paint().apply {
        shader = android.graphics.LinearGradient(0f, 0f, 0f, h * SHADE_TOP, black(0.3f), 0, android.graphics.Shader.TileMode.CLAMP)
    })
    return out.asImageBitmap()
}

/** Place name bottom-left, time top-right: how tvOS labels its screensaver. */
@Composable
private fun Labels(
    caption: String?,
    now: LocalDateTime,
    showTime: Boolean = true,
    switchKey: Any? = null,
    /** A shade under the labels: over photos. The aerial films are left as they are, as on Home. */
    shade: Boolean = true,
    /**
     * When set, the caption is laid centred this far above the bottom of the screen's picture area:
     * on a framed painting it prints on the painting itself, near its lower edge, rather than on a
     * strip of card left empty under it (owner).
     */
    captionBottom: Dp? = null,
    /** Longest the centred caption may run, a share of the picture it sits on. */
    captionMaxWidth: Dp = 620.dp,
    /** The caption's ink: white over a picture, dark when it is printed on a white mount. */
    captionColor: Color = Color.White.copy(alpha = 0.92f),
) {
    // Fades in where Home's own clock has moved to, as the photos cover it.
    val time by animateFloatAsState(if (showTime) 1f else 0f, tween(2000), label = "time")
    // Custom: both stay up for [LABELS_SHOW_MS] after each switch — the next film or photo, or a
    // new caption within a film — then fade out and leave the picture alone. Skipping with
    // left / right restarts the wait.
    var shown by remember(switchKey, caption) { mutableStateOf(true) }
    LaunchedEffect(switchKey, caption) {
        shown = true
        delay(LABELS_SHOW_MS)
        shown = false
    }
    val labelsAlpha by animateFloatAsState(
        if (shown) 1f else 0f,
        tween(if (shown) 250 else 800, easing = Motion.EaseOut),
        label = "labels",
    )
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = labelsAlpha }) {
        if (shade) Canvas(Modifier.fillMaxSize().diagLayer("shade")) {
            val shade = labelShadeImage
            // Just enough shade under the text to read it over bright sky or snow. Only its two
            // bands: the clear middle would cost the GPU as much to fill (Lite's SaverView.Shade).
            val w = size.width.roundToInt()
            val h = size.height.roundToInt()
            val top = (h * SHADE_TOP).roundToInt()
            val bottom = (h * SHADE_BOTTOM).roundToInt()
            val sh = shade.height
            drawImage(shade, srcSize = IntSize(shade.width, (sh * SHADE_TOP).roundToInt()), dstSize = IntSize(w, top), filterQuality = FilterQuality.Low)
            drawImage(
                shade, srcOffset = IntOffset(0, (sh * SHADE_BOTTOM).roundToInt()), srcSize = IntSize(shade.width, sh - (sh * SHADE_BOTTOM).roundToInt()),
                dstOffset = IntOffset(0, bottom), dstSize = IntSize(w, h - bottom), filterQuality = FilterQuality.Low,
            )
        }
        val drift = saverDrift(now)
        if (time > 0f && XiaoheiSettings.screensaverClock) BasicText(
            timeText(now),
            style = Type.Title.copy(color = Color.White.copy(alpha = 0.92f)),
            modifier = Modifier
                .align(if (XiaoheiSettings.clockRight) Alignment.TopEnd else Alignment.TopStart)
                .padding(top = SaverClockTop, start = SaverClockSide, end = SaverClockSide)
                .graphicsLayer {
                    alpha = time
                    translationX = drift.x.toPx()
                    translationY = drift.y.toPx()
                },
        )
        AnimatedContent(
            targetState = caption.orEmpty(),
            // One after the other: two names fading across each other in the same place smeared.
            transitionSpec = { fadeIn(tween(600, delayMillis = 400, easing = Motion.EaseOut)) togetherWith fadeOut(tween(400, easing = Motion.EaseOut)) },
            modifier = (if (captionBottom != null) Modifier.align(Alignment.BottomCenter).padding(bottom = captionBottom) else
                Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 44.dp))
                .graphicsLayer { translationX = drift.x.toPx(); translationY = -drift.y.toPx() },
            label = "caption",
        ) { text ->
            BasicText(
                text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = Type.Title.copy(
                    color = captionColor,
                    textAlign = if (captionBottom != null) TextAlign.Center else TextAlign.Start,
                    // On the painting the name may cross a bright sky or snow: a soft shadow keeps it
                    // readable without putting a plate behind it.
                    shadow = if (captionBottom != null) Shadow(Color(0xB3000000), blurRadius = 16f) else null,
                ),
                modifier = Modifier.widthIn(max = if (captionBottom != null) captionMaxWidth else 620.dp),
            )
        }
    }
}

/**
 * The screensaver's time, top left or right as Home's clock is (Personalize): Home's clock moves
 * here when the screensaver carries on its film, and from the left it crossed the whole screen to
 * the right, a long slide for a moment that should be quiet (issue #357).
 */
/**
 * How far the screensaver's words have wandered from their place: a little, somewhere new every
 * two minutes and eased over seconds, so nothing sits on the same pixels all night (OLED panels,
 * issue #416). Too little to read as movement; the clock screensaver moves its clock by itself.
 */
@Composable
internal fun saverDrift(now: LocalDateTime): DpOffset {
    val slot = now.toLocalDate().toEpochDay() * 720 + (now.hour * 60 + now.minute) / 2
    val rnd = remember(slot) { Random(slot) }
    val target = remember(slot) { DpOffset(SaverDriftX * (rnd.nextFloat() * 2 - 1), SaverDriftY * (rnd.nextFloat() * 2 - 1)) }
    val x by animateDpAsState(target.x, tween(6000, easing = Motion.EaseInOut), label = "drift-x")
    val y by animateDpAsState(target.y, tween(6000, easing = Motion.EaseInOut), label = "drift-y")
    return DpOffset(x, y)
}

private val SaverDriftX = 24.dp
private val SaverDriftY = 14.dp

// The same style as the small clock, which grows into it, so the hand-off does not jump.
internal val SaverClockStyle = Type.SmallClock.copy(fontSize = Type.LargeTitle.fontSize * 1.3f, color = Color.White.copy(alpha = 0.92f))
internal val SaverClockTop = 40.dp
internal val SaverClockSide = 56.dp

/**
 * Before Android 7.0 network_security_config is ignored, so Apple Root CA is never trusted and
 * HTTPS to Apple's video host always fails, but only after the player has retried for about half a
 * minute (34 s on TCL 75S365C). Those versions start on HTTP. From 7.0 on this is set for the rest of
 * the process once a film fails over HTTPS.
 */
private var xiaoheiFilmsOverHttp by mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.N)

/**
 * The quality a decoder gave up on, for the rest of the process: the screensaver then starts one
 * step lower. A TV can list a decoder it cannot drive at that size or profile.
 */
private var xiaoheiQualityCap: XiaoheiQuality? = null

/**
 * [startAt]: the aerial wallpaper's film and moment to begin with, played in the wallpaper's format
 * so it goes on as the wallpaper looked, or in Dolby Vision where chosen (XiaoheiFormats.forScreensaver).
 * Over the aerial wallpaper, the film and moment it is at are the wallpaper's to go on from
 * (Wallpapers.leaveLiveFilm): wallpaper and screensaver are one film in either format (owner,
 * 2026-10-29; until then the Dolby Vision screensaver began on any film whose start was on disk,
 * and Home came back on yet another).
 */
@Composable
private fun XiaoheiSaver(
    now: LocalDateTime,
    steps: SharedFlow<Int>,
    onUnavailable: () -> Unit,
    startAt: Pair<String, Long>? = null,
) {
    val context = LocalContext.current
    var quality by remember {
        val wanted = XiaoheiFormats.forScreensaver(context, overWallpaper = startAt != null)
        mutableStateOf(xiaoheiQualityCap?.takeIf { it.ordinal < wanted.ordinal } ?: wanted)
    }
    // Where it is goes to the one spot the aerial wallpaper and the next screensaver go on from
    // (Wallpapers.leaveLiveFilm), whatever the wallpaper is now: switched to the aerial one later,
    // it begins on this film.
    val overLive = remember { Wallpapers.selectedId == Wallpapers.LIVE }
    fun leave(film: String, atMs: Long, persist: Boolean) = Wallpapers.leaveLiveFilm(film, atMs, persist)
    // The moment fetched ahead (XiaoheiStart.prepareAhead), where it is the wallpaper's within a few
    // seconds: it plays from disk.
    @Suppress("NAME_SHADOWING")
    val startAt = remember {
        startAt?.let { (id, at) ->
            XiaoheiStream.prepared?.takeIf { it.film == id && it.quality == quality && kotlin.math.abs(it.atMs - at) < PREPARED_SLACK_MS }
                ?.let { DiagLog.i("screensaver starts at the moment fetched ahead (${it.atMs - at} ms off)"); id to it.atMs }
                ?: (id to at)
        }
    }
    // The films kept (XiaoheiSet), from the wallpaper's: the wallpaper plays them in the same order.
    val films = remember { mutableStateListOf<Xiaohei>().apply { addAll(XiaoheiSet.playlist(context, startAt?.first)) } }
    val firstAtMs = remember { startAt?.takeIf { (id, _) -> films.first().id == id }?.second ?: 0L }
    // Its decoder starts on the film's own surface, not ExoPlayer's placeholder (XiaoheiStream.player).
    // Sound: the aerial's own track, only when the owner asked for it (1.3.2).
    val soundOn = XiaoheiSettings.saverVideoSound
    val player = remember { XiaoheiStream.player(context, quality, decodeOnScreen = true, soundOn = soundOn) }
    // A choice made while the aerial is up is heard at once.
    LaunchedEffect(soundOn) { player.volume = if (soundOn) 1f else 0f }
    var index by remember { mutableIntStateOf(0) }
    var failures by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var caption by remember { mutableStateOf<String?>(null) }
    // Bumped whenever a film is (re)started, so the stall check below starts over.
    var attempt by remember { mutableIntStateOf(0) }
    var shownAny by remember { mutableStateOf(false) }
    var retried by remember { mutableStateOf(false) }
    val handler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val film = films[index.mod(films.size)]

    // Black veil that lifts once the film is actually moving, and drops when the viewer skips.
    // Quickly in Dolby Vision: the TV has gone black already as it changed mode, and 1.5 s more of
    // black on top read as the screensaver being slow to start (owner, 2026-10-29).
    val liftMs = if (quality == XiaoheiQuality.DolbyVision) DV_LIFT_MS else 1500
    val veil by animateFloatAsState(if (playing) 0f else 1f, tween(if (playing) liftMs else 400), label = "veil")

    fun load(at: Int, fromMs: Long = 0L) {
        player.setMediaItems(films.map { XiaoheiStream.mediaItem(it, quality, xiaoheiFilmsOverHttp) }, at, fromMs)
        player.prepare()
        player.playWhenReady = true
    }

    /** The next film kept, after one that would not play. */
    fun next() {
        playing = false
        player.seekToNextMediaItem()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    /** The viewer's left and right: back to a film kept, or a new one (XiaoheiSet.addNew). */
    fun skip(step: Int) {
        if (step < 0) {
            playing = false
            player.seekToPreviousMediaItem()
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            return
        }
        val new = XiaoheiSet.addNew(context)
        val at = player.currentMediaItemIndex + 1
        films.add(at, new)
        player.addMediaItem(at, XiaoheiStream.mediaItem(new, quality, xiaoheiFilmsOverHttp))
        playing = false
        player.seekTo(at, 0L)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    DisposableEffect(player) {
        val opened = SystemClock.elapsedRealtime()
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (!playing) {
                    DiagLog.i("first frame of ${player.currentMediaItem?.mediaId} after ${SystemClock.elapsedRealtime() - opened} ms")
                    SystemScreensaver.dreamFirstFrame()?.let { MainActivity.dreamShowedAfter(context, it) }
                }
                playing = true
                shownAny = true
                failures = 0
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) DiagLog.i("${mediaItem?.mediaId} starts over (kept film)")
                index = player.currentMediaItemIndex
                attempt++
                // A film that simply ended hands over to the next one, already loaded, without a gap.
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) playing = false
            }

            override fun onPlayerError(error: PlaybackException) {
                DiagLog.i("aerial film failed (${error.errorCodeName}): ${player.currentMediaItem?.localConfiguration?.uri}")
                playing = false
                // Before anything has shown, the decoder may still be held by Home's wallpaper film,
                // which is let go as Home goes behind the dream (TCL MT5879): once more at this
                // quality, a moment later, before going lower for good.
                if (!shownAny && !retried && error.errorCode in DECODER_ERRORS) {
                    retried = true
                    DiagLog.i("trying ${quality.key} again in $RETRY_MS ms")
                    handler.postDelayed({ load(player.currentMediaItemIndex, if (player.currentMediaItemIndex == 0) firstAtMs else 0L) }, RETRY_MS)
                    attempt++
                    return
                }
                // The decoder could not play this quality: the same film one step lower.
                if (quality != XiaoheiQuality.Hd && error.errorCode in DECODER_ERRORS) {
                    xiaoheiQualityCap = XiaoheiFormats.lower(quality)
                    quality = XiaoheiFormats.lower(quality)
                    load(player.currentMediaItemIndex)
                    attempt++
                    return
                }
                // Apple's video host chains to Apple Root CA, which Android does not ship. From 7.0 on
                // network_security_config trusts it for this host; 5.0 and 6.0 ignore that file and
                // start on HTTP. The same files are served over plain HTTP; try that before giving up.
                if (!xiaoheiFilmsOverHttp) {
                    xiaoheiFilmsOverHttp = true
                    load(player.currentMediaItemIndex)
                } else {
                    failures++
                    next()
                }
                attempt++
            }
        }
        player.addListener(listener)
        load(0, firstAtMs)
        XiaoheiStart.running = true
        onDispose {
            XiaoheiStart.running = false
            if (shownAny) player.currentMediaItem?.mediaId?.let { leave(it, player.currentPosition, persist = true) }
            handler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(index) {
        caption = null
        var ticks = 0
        while (true) {
            delay(1000)
            if (!playing) continue
            caption = film.captionAt((player.currentPosition / 1000).toInt())
            // Every second in memory, so Home comes back on this moment; to prefs now and then, for
            // a process that ends under the screensaver.
            leave(film.id, player.currentPosition, persist = ticks++ % 30 == 0)
        }
    }
    LaunchedEffect(steps) {
        steps.collect { step ->
            // Right always brings a new film; left needs another to go back to.
            if (step < 0 && films.size < 2) return@collect
            skip(step)
        }
    }
    // A film the CDN serves slowly is passed over rather than waited for.
    LaunchedEffect(attempt, playing) {
        if (playing) return@LaunchedEffect
        delay(STALL_MS)
        DiagLog.i("no picture from ${player.currentMediaItem?.mediaId} after $STALL_MS ms; next film")
        failures++
        // Nothing has played at all this time: Apple's CDN is out of reach. Hand over to the photo
        // screensaver after two films rather than three, so the screen is not black for long
        // (Sony A8G and X90J, TCL 65S515D, issue #20).
        if (!shownAny && failures >= 2) onUnavailable() else next()
    }
    LaunchedEffect(failures) {
        if (failures >= 3) onUnavailable()
    }
    // While a film plays, get the next screensaver's first film ready on disk.
    // And the index of this film in the wallpaper's format, where that is another: Home goes on
    // from this moment with one request to Apple.
    LaunchedEffect(playing, index) {
        val home = XiaoheiFormats.forWallpaper(context)
        if (playing && overLive && home != quality) XiaoheiStream.prepareSeek(context, film, home, xiaoheiFilmsOverHttp)
    }

    // A picture wallpaper is not carried into the aerial screensaver: the two cannot blend (another
    // plane, Dolby Vision or HDR on the film), and holding the picture until the film moved kept
    // Home's wallpaper on screen for seconds (Xiaomi MiTV-MFTR0, 1.61 to 1.63).
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            FilmSlot(ctx).also {
                it.surface.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = DiagLog.i("film surface created")
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) = DiagLog.i("film surface destroyed")
                })
                player.setVideoSurfaceView(it.surface)
            }
        },
        onRelease = { player.clearVideoSurfaceView(it.surface) },
    )
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = veil }.background(Color.Black))
    Labels(if (playing) caption ?: film.captionAt(((if (index == 0) firstAtMs else 0L) / 1000).toInt()) else null, now, switchKey = index, shade = false)
}

/** How quickly the black lifts off a Dolby Vision film once it moves. */
private const val DV_LIFT_MS = 400

/** How far from the wallpaper's moment a start fetched ahead may be and still be used. */
private const val PREPARED_SLACK_MS = 6_000L

/** How long before a film whose decoder would not open is tried once more at the same quality. */
private const val RETRY_MS = 1_500L

/** How long a film may take to show its first frame before the next one is tried. */
private const val STALL_MS = 8_000L

private val DECODER_ERRORS = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED

/** How long the time and the place stay up after the screensaver switches. */
private const val LABELS_SHOW_MS = 5_000L

/**
 * A slideshow of framed paintings: the museum collection downloaded from the web ([Source.Online])
 * or the owner's own images on a USB drive ([Source.Usb]). Pictures are decoded off the main thread
 * and cached to disk, so stepping back and forth is instant and a repeat visit works offline.
 */
@Composable
private fun ArtSaver(
    source: ArtGallery.Source,
    now: LocalDateTime,
    steps: SharedFlow<Int>,
    onUnavailable: () -> Unit,
) {
    val context = LocalContext.current
    val reduced = LocalReducedMotion.current
    // Show paintings whole (letterboxed) or cropped to fill, per the owner's Pictures setting.
    val fitWhole = XiaoheiSettings.artFitWhole
    val slideMs = XiaoheiSettings.artSlideSeconds * 1000L
    // The mat's width, taken out of the picture so the frame shows on all four sides: a picture
    // fitted to the full height would otherwise put the frame's top and bottom bands off-screen.
    val framed = XiaoheiSettings.screensaverFrame
    val density = LocalDensity.current
    val insetPx = if (framed && fitWhole) with(density) { frameWidth.toPx() } else 0f
    // No strip is reserved under the picture: its name prints on the picture itself (owner).
    val artW = (Wallpapers.screenW - insetPx * 2).roundToInt().coerceAtLeast(1)
    val artH = (Wallpapers.screenH - insetPx * 2).roundToInt().coerceAtLeast(1)
    // The cover crop fills the whole screen; the whole-picture mode leaves room for the mat. The
    // prewarmer used exactly these dimensions, so its decoded first frame is interchangeable.
    val decodeW = if (fitWhole) artW else Wallpapers.screenW
    val decodeH = if (fitWhole) artH else Wallpapers.screenH
    suspend fun decodeArt(file: java.io.File): ArtImage? = decodeArtFile(file, fitWhole, decodeW, decodeH)

    val art = remember { mutableStateListOf<ArtGallery.Artwork>() }
    var ready by remember { mutableStateOf(false) }
    var slide by remember { mutableIntStateOf(0) }
    var image by remember { mutableStateOf<Pair<Int, ArtImage>?>(null) }
    // The first frame scanned and decoded eight seconds ago, while Home was still up (owner 1.1.21).
    var prefetched by remember { mutableStateOf<ArtImage?>(null) }
    // Which memory slot this source uses. Only the no-switch slideshow reads or writes it.
    val holdKey = if (source == ArtGallery.Source.Online) "gallery" else "usb"
    val holding = XiaoheiSettings.artSlideSeconds == XiaoheiSettings.ART_SLIDE_STAY

    // Load the source once. A failure or an empty library hands over to the photo screensaver.
    // Shuffled by default (owner, 1.2.6): each visit opens on a different painting and never walks
    // the same order twice. In order follows the list as it is — the folder order the owner arranged
    // on the USB drive. A warmed list from before the saver opened is used first, so the drive is
    // not scanned a second time and the first frame is already decoded — no black gap.
    // Hold is the exception to the shuffle: open on the painting left on screen last time.
    LaunchedEffect(source) {
        val warmed = ArtPrefetch.take(source)
        val list = warmed?.first ?: run {
            val all = if (source == ArtGallery.Source.Online) ArtGallery.online(context) else ArtGallery.usb()
            if (XiaoheiSettings.saverShuffle) all.shuffled() else all
        }
        if (list.isEmpty()) {
            onUnavailable()
        } else {
            art.addAll(list)
            if (warmed != null) prefetched = warmed.second
            if (holding) {
                XiaoheiSettings.lastHoldPicture(holdKey)?.let { saved ->
                    val idx = list.indexOfFirst { it.file.absolutePath == saved }
                    if (idx > 0) slide = idx
                }
            }
            ready = true
        }
    }

    // Decode the slide being shown, keeping only it and the next: a full screen of paintings held
    // as bitmaps would be hundreds of megabytes.
    val decoded = remember(fitWhole, framed) { mutableMapOf<Int, ArtImage>() }
    var decodeMisses by remember { mutableIntStateOf(0) }
    LaunchedEffect(art.size, slide, fitWhole, framed) {
        if (!ready || art.isEmpty()) return@LaunchedEffect
        val idx = slide.mod(art.size)
        // First slide: take the frame decoded before the saver opened instead of decoding again —
        // that decode was the black gap. Drop it once used so a reshuffle cannot show a stale frame.
        val warmed = if (idx == 0 && decoded.isEmpty()) prefetched else null
        val pic = decoded[idx] ?: warmed ?: decodeArt(art[idx].file)
        if (warmed != null) prefetched = null
        if (pic != null) {
            decoded[idx] = pic
            image = idx to pic
            decodeMisses = 0
            // Remember what is on screen so a later Hold visit opens here. Automatic slideshows
            // keep walking the whole library and never write memory.
            if (holding) XiaoheiSettings.rememberHoldPicture(holdKey, art[idx].file.absolutePath)
            // Warm the next one so a manual step or the timer does not show a blank frame.
            val next = (idx + 1).mod(art.size)
            if (!decoded.containsKey(next)) decodeArt(art[next].file)?.let { decoded[next] = it }
            decoded.keys.retainAll(setOf(idx, next))
            // "Don't switch": this picture stays until the remote steps it. No timer is armed —
            // a delay of 0 would run through the whole gallery in one go.
            if (slideMs > 0) {
                delay(slideMs)
                slide++
            }
        } else {
            // A picture that will not decode: never hold the screen black for the whole interval,
            // and never touch the owner's file (a USB picture is theirs). Step on at once, and
            // hand over only after a run of misses (a whole broken library).
            decoded.remove(idx)
            val misses = ++decodeMisses
            if (misses >= art.size.coerceAtMost(4)) {
                onUnavailable()
            } else {
                delay(400)
                slide++
            }
        }
    }
    LaunchedEffect(steps) {
        steps.collect { slide += it }
    }

    val shown = image
    Box(Modifier.fillMaxSize()) {
        // A picture shown whole hangs on a wall rather than floating in the dark (owner, 1.1.15).
        if (fitWhole) WallBackdrop()
        // Both pictures fade at once when one gives way to the next: the new one comes up while the
        // old one goes on dimming underneath it, instead of holding full strength until the last
        // frame and vanishing (owner, 1.1.19). The new picture arrives first and the old one takes
        // its time leaving, which is what "slowly fades" means — and because the new one is opaque
        // and lies on top, the old one shows only where the pictures differ, so there is no ghost.
        // The mat rides in the same layer, or it would jump to the new picture's size before that
        // picture had appeared.
        AnimatedContent(
            targetState = shown,
            // The new picture is up in 1.2s; the old one keeps dimming for 2.2s underneath it.
            transitionSpec = {
                // Quick on, slow off: the new picture is solid within 0.9s so the two are only mixed
                // for a moment, then the old one keeps dimming underneath for another 2.4s — long
                // enough to watch it go, which is what "slowly fades" asks for.
                fadeIn(tween(900, easing = LinearEasing)) togetherWith
                    fadeOut(tween(2400, delayMillis = 300, easing = LinearEasing))
            },
            label = "art",
        ) { current ->
            if (current != null) {
                Box(Modifier.fillMaxSize()) {
                    val push = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { if (!reduced && !fitWhole) push.animateTo(1f, tween(20_000, easing = LinearEasing)) }
                    val dir = if (current.first.mod(2) == 0) 1f else -1f
                    Canvas(
                        Modifier.fillMaxSize().graphicsLayer {
                            if (fitWhole) {
                                // A fitted picture is already whole; any zoom would clip its edges again.
                                scaleX = 1f; scaleY = 1f; translationX = 0f
                            } else {
                                val s = 1.04f + 0.08f * push.value
                                scaleX = s; scaleY = s
                                translationX = dir * (push.value - 0.5f) * 40.dp.toPx()
                            }
                        },
                    ) {
                        // The wall shows through the bars either side of a picture unlike the screen,
                        // so nothing is painted behind it.
                        val src = current.second.bmp
                        drawImage(
                            image = src,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(src.width, src.height),
                            dstOffset = IntOffset(insetPx.roundToInt(), insetPx.roundToInt()),
                            dstSize = IntSize(
                                (size.width - insetPx * 2).roundToInt(),
                                (size.height - insetPx * 2).roundToInt(),
                            ),
                            filterQuality = FilterQuality.Medium,
                        )
                    }
                    // The mat hugs the painting itself rather than the screen's edge (owner, 1.1.12).
                    if (framed) ArtMat(current.second, insetPx)
                }
            }
        }
        // The mat hugs the painting itself rather than the screen's edge (owner, 1.1.12).
    }
    val cur = art.getOrNull((shown?.first ?: 0).mod(art.size.coerceAtLeast(1)))
    // The name prints on the painting itself, centred near its lower edge: no strip of card is left
    // under the picture for it (owner, 1.1.16).
    val captionBottom = shown?.second?.let { artCaptionBottom(it, insetPx) }
    // On the painting the name may run no wider than the picture, or a narrow painting's name would
    // spill onto the wall beside it.
    val captionMax = shown?.second?.let { pic ->
        val c = pic.content
        if (c == null || pic.bmp.width <= 0) null else with(density) {
            (c.width * (Wallpapers.screenW - insetPx * 2) / pic.bmp.width - 120.dp.toPx()).toDp().coerceAtLeast(240.dp)
        }
    }
    Labels(
        // Nothing to name while the first painting is still decoding: on a bare wall the name would
        // sit alone in the bottom-left corner, which is where it prints for a full-bleed picture.
        if (shown == null && fitWhole) null else cur?.let { "${it.title}" + if (it.subtitle.isNotEmpty()) " · ${it.subtitle}" else "" },
        now, switchKey = slide, captionBottom = captionBottom,
        captionColor = Color.White.copy(alpha = 0.94f),
        shade = captionBottom == null,
        captionMaxWidth = captionMax ?: 620.dp,
    )
}

/**
 * Where the name of a painting shown whole goes: centred, sitting on the painting near its bottom
 * edge. [ArtImage.content] is the size the picture fills in its canvas, which is centred in the
 * area inside the mat. Null for a picture that fills the screen, whose name keeps its old place.
 */
@Composable
private fun artCaptionBottom(pic: ArtImage, insetPx: Float): Dp? {
    val content = pic.content ?: return null
    val density = LocalDensity.current
    // The picture is drawn inside the mat and centred in it; its content is centred in that too.
    val screenH = Wallpapers.screenH.toFloat()
    val areaH = screenH - insetPx * 2
    val pictureBottom = insetPx + (areaH - content.height) / 2f + content.height
    // Measured up from the screen's bottom, so the name sits a little inside the painting's edge.
    return with(density) { (screenH - pictureBottom + CAPTION_INSET.toPx()).toDp() }
}

/** A decoded painting, plus the size its content fills inside the screen, for a mat that hugs it. */
private class ArtImage(val bmp: ImageBitmap, val content: android.util.Size?)

/** The picture's canvas in pixels, after the mat's inset. Shared by the live saver and the prewarmer. */
private fun artCanvasPx(insetPx: Float): Pair<Int, Int> =
    (Wallpapers.screenW - insetPx * 2).roundToInt().coerceAtLeast(1) to
        (Wallpapers.screenH - insetPx * 2).roundToInt().coerceAtLeast(1)

/** Decode one artwork to a [ArtImage] off the main thread, whole (letterboxed) or cover-cropped. */
private suspend fun decodeArtFile(
    file: java.io.File,
    fitWhole: Boolean,
    artW: Int,
    artH: Int,
): ArtImage? = withContext(Dispatchers.Default) {
    if (fitWhole) {
        Images.decodeFitMeasured(file, artW, artH)?.let { (bmp, content) ->
            ArtImage(bmp.asImageBitmap(), content)
        }
    } else {
        Images.decodeCover(file, artW, artH)?.let { ArtImage(it.asImageBitmap(), null) }
    }
}

/**
 * The first picture of a USB/gallery slideshow, scanned and decoded while Home is still up — the
 * eight seconds before the screensaver starts (owner, 1.1.21). Without this, entering the saver
 * scans the whole drive and decodes a large photo on the spot, and the black backing shows through
 * for seconds. The list and the decoded first frame are handed to [ArtSaver], which consumes them
 * once and clears the cache, so a later visit scans again rather than showing a stale picture.
 */
private object ArtPrefetch {
    @Volatile private var source: ArtGallery.Source? = null
    @Volatile private var list: List<ArtGallery.Artwork>? = null
    @Volatile private var first: ArtImage? = null

    /** True only when [src] still names what is on screen; guards a mode switch between warm and use. */
    fun matches(src: ArtGallery.Source): Boolean = source == src && list != null && first != null

    fun take(src: ArtGallery.Source): Pair<List<ArtGallery.Artwork>, ArtImage>? {
        if (!matches(src)) return null
        val l = list ?: return null
        val f = first ?: return null
        // Consume once: a stale frame must never reappear on a later visit.
        list = null; first = null; source = null
        return l to f
    }

    suspend fun warm(context: android.content.Context, src: ArtGallery.Source) {
        val fitted = XiaoheiSettings.artFitWhole
        val framed = XiaoheiSettings.screensaverFrame
        val density = context.resources.displayMetrics.density
        val insetPx = if (framed && fitted) 22f * density else 0f
        val (w, h) = if (fitted) artCanvasPx(insetPx) else Wallpapers.screenW to Wallpapers.screenH
        // Scan and decode off the main thread, exactly as the live saver does. Shuffled here with
        // the same rule the saver uses, so the frame decoded ahead belongs to the picture it opens on.
        val found = withContext(Dispatchers.IO) {
            val all = if (src == ArtGallery.Source.Online) ArtGallery.online(context) else ArtGallery.usb()
            if (XiaoheiSettings.saverShuffle) all.shuffled() else all
        }
        if (found.isEmpty()) return
        val decoded = decodeArtFile(found[0].file, fitted, w, h) ?: return
        // Publish all three at once so a partially warmed cache is never consumed.
        first = decoded
        list = found
        source = src
        DiagLog.i("art prefetch ready (${src.name}): ${found.size} pictures, first frame decoded")
    }
}

/**
 * What a framed picture hangs against, in the dark: the same smoked glass as 小黑TV's channel panel
 * (owner, 1.1.19) — a near-black neutral pane with a sheen across its top and light caught inside
 * it — stretched edge to edge, so it reads as the room's own glass rather than a card laid on top
 * (no rounded corners, no rim line). The thickness is carried by the edges sinking into shadow.
 */
@Composable
private fun WallBackdrop() {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().diagLayer("wall")) {
            val w = size.width
            val h = size.height
            // The room beyond the pane, in case the glass's own 14% shows through to it.
            drawRect(Color(0xFF070709))
            // The pane: the channel panel's exact pair of stops, unchanged, so both are one material.
            drawRect(
                Brush.verticalGradient(colors = listOf(Color(0xDB121316), Color(0xCC0B0B0D))),
            )
            // Light caught under the glass, so the black has depth instead of being a void. Kept to a
            // whisper: a white frame on a lit wall was the old look, and this is the opposite end.
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x34465368), Color(0x00465368)),
                    center = Offset(w * 0.22f, h * 0.10f),
                    radius = size.maxDimension * 0.76f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x266B4A35), Color(0x006B4A35)),
                    center = Offset(w * 0.86f, h * 0.90f),
                    radius = size.maxDimension * 0.62f,
                ),
            )
            // The room's own light, hanging somewhere behind the middle of the glass: this is what
            // keeps the pane from reading as a flat black board.
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x1E5C6678), Color(0x005C6678)),
                    center = Offset(w * 0.5f, h * 0.40f),
                    radius = size.maxDimension * 0.56f,
                ),
            )
            // The lit top edge: 200dp of white fading to nothing — the panel's own sheen.
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color(0x2AFFFFFF), Color(0x00FFFFFF)),
                    endY = 200.dp.toPx(),
                ),
            )
            // The glass is thickest where it runs off the screen: each side darkens over its last
            // band, which is what gives the pane a body without drawing a line round it.
            val edge = 120.dp.toPx()
            val deep = Color(0x5C000000)
            val clear = Color(0x00000000)
            drawRect(Brush.verticalGradient(listOf(deep, clear), endY = edge), size = Size(w, edge))
            drawRect(
                Brush.verticalGradient(listOf(clear, deep), startY = h - edge, endY = h),
                topLeft = Offset(0f, h - edge), size = Size(w, edge),
            )
            drawRect(Brush.horizontalGradient(listOf(deep, clear), endX = edge), size = Size(edge, h))
            drawRect(
                Brush.horizontalGradient(listOf(clear, deep), startX = w - edge, endX = w),
                topLeft = Offset(w - edge, 0f), size = Size(edge, h),
            )
            // And the corners settle further still, the way a dark room falls away at its edges.
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color(0x00000000), Color(0x26000000), Color(0x4E000000)),
                    center = Offset(w * 0.5f, h * 0.46f),
                    radius = size.maxDimension * 0.80f,
                ),
            )
        }
    }
}

/**
 * The white frame round the painting: the same width on all four sides — 22dp, never stretched to
 * fill the screen. The picture is fitted so the frame reaches one edge of the screen (its height
 * for most pictures, its width for a very wide one) and is centred the other way, hanging on the
 * wall (owner, 1.1.16).
 */
@Composable
private fun ArtMat(pic: ArtImage, inset: Float) {
    Canvas(Modifier.fillMaxSize().diagLayer("art-mat")) {
        val m = frameWidth.toPx()
        val content = pic.content
        if (content != null && pic.bmp.width > 0) {
            // Where the picture itself lands: centred on the screen.
            val f = if (inset > 0f) (size.width - inset * 2) / pic.bmp.width else size.width / pic.bmp.width
            val cw = content.width * f
            val ch = content.height * f
            // The frame: a band of the same width on every side of the picture, centred with it.
            val frameW = cw + m * 2
            val frameH = ch + m * 2
            val fx = (size.width - frameW) / 2f
            val fy = (size.height - frameH) / 2f
            // The frame hangs on the wall and throws a little shadow down it, which is what makes it
            // read as an object rather than a rectangle of paint. On smoked glass there is no wall
            // to catch it, so it stays close to the edge: enough to lift the frame off the pane.
            val sh = 9.dp.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color(0x66000000), Color(0x00000000)), startY = fy + frameH, endY = fy + frameH + sh),
                topLeft = Offset(fx - sh, fy + frameH),
                size = Size(frameW + sh * 2, sh),
            )
            drawRect(
                Brush.horizontalGradient(listOf(Color(0x00000000), Color(0x59000000)), startX = fx + frameW, endX = fx + frameW + sh),
                topLeft = Offset(fx + frameW, fy),
                size = Size(sh, frameH),
            )
            // The mount, built outwards from the picture in four bands that still add up to 22dp:
            // the shadow of the cut, the white core it exposes, the ivory face of the board, and the
            // moulding outside it. Laid down from the outside in, so each band meets the next edge
            // exactly. The picture is not pasted on the board — this is what says it is mounted.
            // A band's offsets are measured in from the outside of the frame, so the moulding sits at
            // 0 and the mount's cut — the part that touches the picture — ends at 22dp.
            val bevelDark = 1.dp.toPx()
            val bevelLight = 3.dp.toPx()
            val moulding = m * 0.227f // 5dp of the frame's 22dp
            fun band(from: Float, to: Float, color: Color) {
                drawRect(color, Offset(fx + from, fy + from), Size(frameW - from * 2, to - from))
                drawRect(color, Offset(fx + from, fy + frameH - to), Size(frameW - from * 2, to - from))
                drawRect(color, Offset(fx + from, fy + to), Size(to - from, frameH - to * 2))
                drawRect(color, Offset(fx + frameW - to, fy + to), Size(to - from, frameH - to * 2))
            }
            band(0f, m, frameMoulding)
            band(moulding, m, frameColor)
            band(m - bevelLight, m, frameCore)
            band(m - bevelDark, m, frameBevel)
        } else {
            drawRect(frameColor, Offset(0f, 0f), Size(size.width, m))
            drawRect(frameColor, Offset(0f, size.height - m), Size(size.width, m))
            drawRect(frameColor, Offset(0f, 0f), Size(m, size.height))
            drawRect(frameColor, Offset(size.width - m, 0f), Size(m, size.height))
        }
    }
}

@Composable
private fun PhotoSaver(
    now: LocalDateTime,
    steps: SharedFlow<Int>,
    /** The wallpaper's picture, shown first. */
    first: app.orchard.tv.wallpaper.Wallpaper? = null,
    /** Home already shows [first], drawing in: the photos take over from the second. */
    carried: SaverCarry.Still? = null,
) {
    val reduced = LocalReducedMotion.current
    val pool = remember(Wallpapers.items) {
        // The owner's own photos when there are any, else the daily ones (issue #27), else the
        // pictures built in. Shuffled by default so a visit never opens on the same photo twice;
        // in order keeps the arrangement the owner made (owner, 1.2.6).
        val pictures = Wallpapers.items.filter { it.kind == WallpaperKind.Photo }
            .ifEmpty { Wallpapers.items.filter { it.kind == WallpaperKind.Daily } }
            .ifEmpty { Wallpapers.items.filter { it.kind == WallpaperKind.Builtin } }
        val rest = if (XiaoheiSettings.saverShuffle) pictures.shuffled() else pictures
        if (first == null) rest else listOf(first) + rest.filter { it.id != first.id }
    }
    // A Hold screensaver opens on the picture it last rested on, instead of a fresh shuffle. The
    // pool is already built above, so resolve the remembered id to its index here. An advancing
    // slideshow keeps starting at 0 — memory is only for the no-switch case.
    var slide by remember(pool) {
        mutableIntStateOf(
            if (XiaoheiSettings.artSlideSeconds == XiaoheiSettings.ART_SLIDE_STAY) {
                XiaoheiSettings.lastHoldPicture("photos")?.let { saved ->
                    pool.indexOfFirst { it.id == saved }.takeIf { it >= 0 }
                } ?: 0
            } else 0
        )
    }
    var image by remember { mutableStateOf<Pair<Int, ImageBitmap>?>(null) }

    // Restarts on every slide, so a step from the remote also restarts the wait. "Don't switch"
    // arms no timer at all: the photo stays until the remote steps it.
    LaunchedEffect(pool, slide) {
        if (pool.isEmpty()) return@LaunchedEffect
        val wp = pool[slide.mod(pool.size)]
        // Remember the picture on screen — including the carried wallpaper at slide 0 — so the
        // next visit opens here. Automatic slideshows never write memory.
        if (XiaoheiSettings.artSlideSeconds == XiaoheiSettings.ART_SLIDE_STAY) {
            XiaoheiSettings.rememberHoldPicture("photos", wp.id)
        }
        if (carried == null || slide != 0) {
            val bmp = withContext(Dispatchers.Default) { Wallpapers.picture(wp, Wallpapers.screenW, Wallpapers.screenH)?.asImageBitmap() }
            if (bmp != null) image = slide to bmp
        }
        val slideMs = XiaoheiSettings.artSlideSeconds * 1000L
        if (slideMs > 0) {
            delay(slideMs)
            slide++
        }
    }
    // Once a photo has crossfaded in over Home's picture, Home can stop drawing it.
    LaunchedEffect(image != null) {
        if (carried != null && image != null) {
            delay(2_100)
            carried.covered = true
        }
    }
    LaunchedEffect(steps) {
        steps.collect { slide += it }
    }

    // Each photo fades in over the last, which stays whole beneath it (no dip to black mid-way).
    Dissolve(targetState = image, durationMs = 2000, easing = LinearEasing, label = "photo") { current ->
        if (current != null) {
            // Ken Burns: a slow push in, alternating direction slide to slide.
            val push = remember { Animatable(0f) }
            LaunchedEffect(Unit) { if (!reduced) push.animateTo(1f, tween(20_000, easing = LinearEasing)) }
            val dir = if (current.first.mod(2) == 0) 1f else -1f
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    val s = 1.04f + 0.08f * push.value
                    scaleX = s; scaleY = s
                    translationX = dir * (push.value - 0.5f) * 40.dp.toPx()
                },
            ) {
                drawImage(current.second, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium)
            }
        }
    }
    val wp = pool.getOrNull((image?.first ?: 0).mod(pool.size.coerceAtLeast(1)))
    Labels(wp?.let(::stillCaption), now, showTime = carried == null || image != null, switchKey = slide)
}

/** A large clock that moves once a minute over the wallpaper or the apps' light. */
@Composable
private fun ClockSaver(apps: List<AppEntry>, now: LocalDateTime) {
    val minute = now.withSecond(0).withNano(0)
    val scene = remember(minute, apps.size, Wallpapers.backdrop) {
        val rnd = Random(minute.hashCode())
        Scene(
            light = Wallpapers.backdrop ?: apps.takeIf { it.isNotEmpty() }?.get(rnd.nextInt(apps.size))?.art?.backdrop,
            x = rnd.nextFloat(),
            y = rnd.nextFloat(),
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        // The light apart from the clock: with a wallpaper it is the same picture every minute, and
        // crossfaded against itself it dimmed for two seconds each time the clock moved. Opaque
        // (black under it), so a new one can fade in over the old.
        Dissolve(targetState = scene.light, durationMs = 2400, easing = Motion.EaseInOut, modifier = Modifier.fillMaxSize(), label = "clock-light") { light ->
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color.Black)
                if (light != null) {
                    drawImage(light, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Low, alpha = 0.75f)
                }
            }
        }
        Crossfade(targetState = scene, animationSpec = tween(2400, easing = Motion.EaseInOut), label = "clock-scene") { s ->
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.offset(
                        x = 64.dp + (w - 64.dp * 2 - 420.dp) * s.x,
                        y = 56.dp + (h - 56.dp * 2 - 170.dp) * s.y,
                    ),
                ) { ShelfClock(now = now) }
            }
        }
    }
}

private data class Scene(val light: ImageBitmap?, val x: Float, val y: Float)

/** Inter's cap height, as a fraction of the em: a digit's ink is this tall at any size. */
private const val CAP_HEIGHT = 0.7275f

/** How long one split-flap fold takes: the old half falls, then the new one lands. */
private const val FLIP_MS = 520

/**
 * The split-flap clock (owner, 1.2.6), after Halo TV's screensaver: four white digits on black, cut
 * across their own middle, with the date, the place and the weather small underneath. When the
 * minute turns, each digit's old bottom half folds down and the new top half drops into place.
 *
 * 24-hour: a flap board has four cards and no room for AM or PM, and 12-hour would make 03:12 and
 * 15:12 look the same on a screen you glance at.
 */
@Composable
private fun FlipClockSaver(now: LocalDateTime) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val hPx = constraints.maxHeight.toFloat()
        // The digits' ink is this tall; the tile is exactly the ink, so the cut at its middle is the
        // cut through the digit's middle.
        val inkPx = hPx * 0.40f
        val style = remember(inkPx, density) {
            TextStyle(
                fontFamily = InterDisplay,
                fontWeight = FontWeight.W700,
                // toSp keeps the pixel size when the TV has its own font scale.
                fontSize = with(density) { (inkPx / CAP_HEIGHT).toSp() },
                letterSpacing = (-0.045).em,
                // Tabular figures: every digit the same advance, so the four cards line up.
                fontFeatureSettings = "tnum",
                color = Color(0xFFF8F8F6),
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            )
        }
        val layouts = remember(style) {
            (0..9).associate { d -> d.digitToChar() to measurer.measure(AnnotatedString(d.toString()), style) }
        }
        val tileWPx = layouts.values.maxOf { it.size.width }.toFloat()
        val baseline = layouts.getValue('0').firstBaseline
        val tileW = with(density) { tileWPx.toDp() }
        val tileH = with(density) { inkPx.toDp() }
        val baselineOffset = inkPx - baseline
        val gap = with(density) { (inkPx * 0.16f).toDp() }
        val digits = buildString(4) {
            append(now.hour.toString().padStart(2, '0'))
            append(now.minute.toString().padStart(2, '0'))
        }
        val caption = flipCaption(now)

        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(tileH)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    digits.forEachIndexed { i, c ->
                        FlipTile(c, layouts, tileW, tileH, baselineOffset, !reduced, key = i)
                    }
                }
                // The seam the two halves meet at, drawn over the cards: a hair lighter than black,
                // so it reads as a cut across the white digits and as a faint line in the gaps.
                Box(
                    Modifier.matchParentSize().drawBehind {
                        drawRect(
                            Color(0xFF23242A),
                            topLeft = Offset(0f, size.height / 2f - 1f),
                            size = Size(size.width, 2f),
                        )
                    },
                )
            }
            Spacer(Modifier.height(with(density) { (hPx * 0.10f).toDp() }))
            BasicText(
                caption,
                style = Type.Callout.copy(
                    color = Color(0xFF8B8B94),
                    letterSpacing = 0.08.em,
                    fontSize = with(density) { (hPx * 0.0205f).toSp() },
                ),
            )
        }
    }
}

/**
 * One card of the split-flap board: the digit's ink in a tile, split at its middle. On a change the
 * old bottom half folds away about the seam and the new top half drops down onto it; the halves
 * that stay put are drawn underneath, the old top above and the new bottom below.
 */
@Composable
private fun FlipTile(
    ch: Char,
    layouts: Map<Char, TextLayoutResult>,
    tileW: Dp,
    tileH: Dp,
    baselineOffset: Float,
    animate: Boolean,
    key: Int,
) {
    var shown by remember(key) { mutableStateOf(ch) }
    var previous by remember(key) { mutableStateOf(ch) }
    val fold = remember(key) { Animatable(180f) }
    LaunchedEffect(key, ch) {
        if (ch == shown) return@LaunchedEffect
        if (!animate) {
            shown = ch
            previous = ch
            fold.snapTo(180f)
            return@LaunchedEffect
        }
        previous = shown
        shown = ch
        fold.snapTo(0f)
        fold.animateTo(180f, tween(FLIP_MS, easing = LinearEasing))
        // Once landed, the still top half is the new digit too, so nothing can be seen of the old.
        previous = ch
    }
    val t = fold.value
    val dens = LocalDensity.current
    val wPx = with(dens) { tileW.toPx() }
    val hPx = with(dens) { tileH.toPx() }

    fun DrawScope.digit(c: Char, y: Float) {
        val l = layouts[c] ?: return
        drawText(l, topLeft = Offset((wPx - l.size.width) / 2f, y))
    }

    Box(Modifier.width(tileW).height(tileH)) {
        Canvas(Modifier.matchParentSize()) {
            clipRect(bottom = size.height / 2f) { digit(previous, baselineOffset) }
        }
        Canvas(Modifier.matchParentSize()) {
            clipRect(top = size.height / 2f) { digit(shown, baselineOffset) }
        }
        if (t < 90f) {
            // The old bottom half, hinged on the seam, falling away from the viewer.
            Canvas(
                Modifier
                    .align(Alignment.BottomCenter)
                    .width(tileW)
                    .height(tileH / 2)
                    .graphicsLayer {
                        rotationX = -t
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        cameraDistance = 18f * dens.density
                    }
                    .clipToBounds(),
            ) { digit(previous, baselineOffset - hPx / 2f) }
        } else if (t < 180f) {
            // The new top half, hinged on the seam, landing from above.
            Canvas(
                Modifier
                    .align(Alignment.TopCenter)
                    .width(tileW)
                    .height(tileH / 2)
                    .graphicsLayer {
                        rotationX = 180f - t
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        cameraDistance = 18f * dens.density
                    }
                    .clipToBounds(),
            ) { digit(shown, baselineOffset) }
        }
    }
}

/** The line under the flap board: the date, the place, the temperature, the sky. */
@Composable
private fun flipCaption(now: LocalDateTime): String {
    val weather = Weather.now
    val parts = mutableListOf(dateText(now))
    Weather.place?.let { parts += it }
    if (weather != null) {
        parts += "${weather.celsius}°"
        parts += weatherKindText(weather.kind)
    }
    return parts.joinToString("  ·  ")
}

/**
 * The moon clock (owner, 1.2.6): no frame at all — a bright, hazy blue sky runs edge to edge, a
 * powdery moon hangs dead centre, and its phase follows the hour, fullest at midnight and new at
 * noon.
 *
 * Drawn to look like a photograph rather than a diagram: the moon is a pale, grainy disc with a soft
 * halo bleeding into the sky, its dark side barely darker than the blue around it, so the two meet
 * in fog instead of at a line. The hands are thin tapered blades in a dusty blue-grey, the colour a
 * shadow takes on that much white.
 */
@Composable
private fun FrameClockSaver(now: LocalDateTime) {
    // `now` moves once a minute; the second hand keeps its own tick.
    var tick by remember { mutableStateOf(now) }
    LaunchedEffect(Unit) {
        while (true) {
            tick = LocalDateTime.now()
            delay(1_000L - System.currentTimeMillis() % 1_000L)
        }
    }
    val t = tick
    val hours = (t.hour % 12) + t.minute / 60f + t.second / 3600f
    val minutes = t.minute + t.second / 60f
    val seconds = t.second + t.nano / 1_000_000_000f
    // Midnight is the full moon, noon the new one: the disc is fullest when a moon would be out.
    val phase = ((t.hour + t.minute / 60f + 12f) % 24f) / 24f
    val surface = remember { moonSurface() }
    val grain = remember { moonGrain() }
    val grainBrush = remember(grain) {
        ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = minOf(maxWidth, maxHeight)
        val radius = side * 0.305f
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val c = Offset(w / 2f, h * 0.50f)
            val r = radius.toPx()
            val waxing = phase < 0.5f

            // The sky: a bright, slightly humid blue, lighter at the top like a high overcast.
            drawRect(
                Brush.verticalGradient(
                    0.00f to Color(0xFF3E739B),
                    0.45f to Color(0xFF2F5F85),
                    1.00f to Color(0xFF234A6C),
                    startY = 0f,
                    endY = h,
                ),
            )
            // Two drifts of haze, so the blue is not a flat wash.
            drawCircle(
                Brush.radialGradient(
                    0.00f to Color(0x16FFFFFF),
                    1.00f to Color(0x00FFFFFF),
                    center = Offset(w * 0.16f, h * 0.12f),
                    radius = h * 0.85f,
                ),
                radius = h * 0.85f,
                center = Offset(w * 0.16f, h * 0.12f),
            )
            drawCircle(
                Brush.radialGradient(
                    0.00f to Color(0x11FFFFFF),
                    1.00f to Color(0x00FFFFFF),
                    center = Offset(w * 0.88f, h * 0.92f),
                    radius = h * 0.70f,
                ),
                radius = h * 0.70f,
                center = Offset(w * 0.88f, h * 0.92f),
            )

            // The halo: a wide, faint bloom first, then a bright one hugging the limb. This is what
            // makes the disc sit in weather rather than on a background.
            // One wide wash for the air around it, then the glow that leaves the limb: brightest
            // right at the edge and thinning outward with no ring of its own.
            drawCircle(
                Brush.radialGradient(
                    0.00f to Color(0x0CFFFFFF),
                    0.62f to Color(0x12FFFFFF),
                    0.82f to Color(0x0CFFFFFF),
                    1.00f to Color(0x00FFFFFF),
                    center = c,
                    radius = r * 2.10f,
                ),
                radius = r * 2.10f,
                center = c,
            )
            drawCircle(
                Brush.radialGradient(
                    0.00f to Color(0x00FFFFFF),
                    0.685f to Color(0x00FFFFFF),
                    0.745f to Color(0x99FFFFFF),
                    0.795f to Color(0x4DFFFFFF),
                    0.865f to Color(0x1FFFFFFF),
                    0.935f to Color(0x0AFFFFFF),
                    1.00f to Color(0x00FFFFFF),
                    center = c,
                    radius = r * 1.36f,
                ),
                radius = r * 1.36f,
                center = c,
            )

            // The dark side: barely a shade deeper than the sky, so the two meet in fog.
            drawCircle(Color(0x11081E32), r, c)

            // The lit side: pale and matte, lit from the sun's side so the far limb falls away.
            val lit = moonPath(c, r, phase)
            drawPath(
                lit,
                Brush.radialGradient(
                    0.00f to Color(0xFFFFFEF9),
                    0.46f to Color(0xFFF1EDE2),
                    0.78f to Color(0xFFD6D1C3),
                    1.00f to Color(0xFFB6B0A1),
                    center = Offset(c.x + (if (waxing) r * 0.30f else -r * 0.30f), c.y - r * 0.28f),
                    radius = r * 1.45f,
                ),
            )
            clipPath(lit) {
                // The face is a map, not a wash: fractal rock with the maria sunk into it, drawn
                // once into a texture and laid over the lit disc.
                drawImage(
                    surface,
                    dstOffset = IntOffset((c.x - r).roundToInt(), (c.y - r).roundToInt()),
                    dstSize = IntSize((r * 2f).roundToInt(), (r * 2f).roundToInt()),
                    filterQuality = FilterQuality.Medium,
                    alpha = 0.68f,
                )
                // A powder of grain on top, so the surface does not look printed.
                drawRect(grainBrush, alpha = 0.42f)
            }
            // The limb falls away a little: the last turn from disc to sphere.
            clipPath(lit) {
                drawCircle(
                    Brush.radialGradient(
                        0.00f to Color(0x00000000),
                        0.62f to Color(0x00000000),
                        1.00f to Color(0x1C000000),
                        center = c,
                        radius = r,
                    ),
                    radius = r,
                    center = c,
                )
            }
            // A hair of light along the edge, so the lit face does not end like cut paper.
            drawPath(lit, Color(0xFFDAD5C7).copy(alpha = 0.40f), style = Stroke(width = r * 0.008f))
            // No line is drawn at the terminator or the limb: the lit face simply ends, the way a
            // real moon's does, and the halo carries the edge.

            // Hands: tapered blades in a dusty blue-grey, with the softest shadow under them.
            fun hand(degrees: Float, length: Float, halfW: Float, tail: Float, tint: Color) {
                rotate(degrees, pivot = c) {
                    val p = handPath(c, length, halfW, tail)
                    drawPath(
                        Path().apply { addPath(p, Offset(halfW * 0.7f, halfW * 0.9f)) },
                        Color(0x1F2B5A80),
                    )
                    drawPath(p, tint)
                }
            }
            hand(hours * 30f, r * 0.46f, r * 0.021f, r * 0.08f, Color(0xFF334F6B))
            hand(minutes * 6f, r * 0.72f, r * 0.015f, r * 0.09f, Color(0xFF3F6485))
            hand(seconds * 6f, r * 0.52f, r * 0.0034f, r * 0.10f, Color(0xFF7C9BB5))
            // The hub: a dusty cap with a pale pin of light, as on a real wall clock.
            drawCircle(Color(0x38FFFFFF), r * 0.026f, c)
            drawCircle(Color(0xFF334F6B), r * 0.019f, c)
            drawCircle(Color(0xFFF3F2EC), r * 0.006f, c)
        }
    }
}

/**
 * The moon's face, built once: broad drifts of tone with the near side's maria sunk into them, kept
 * low in contrast so the disc reads as chalk and shadow rather than as a printed map.
 */
private fun moonSurface(size: Int = 512): ImageBitmap {
    val rnd = Random(20261203)
    val octaves = intArrayOf(3, 7, 15, 31, 63).map { n ->
        n to FloatArray((n + 1) * (n + 1)) { rnd.nextFloat() }
    }
    fun sample(g: FloatArray, n: Int, x: Float, y: Float): Float {
        val fx = x * n
        val fy = y * n
        val x0 = fx.toInt().coerceIn(0, n - 1)
        val y0 = fy.toInt().coerceIn(0, n - 1)
        val tx = fx - x0
        val ty = fy - y0
        val sx = tx * tx * (3f - 2f * tx)
        val sy = ty * ty * (3f - 2f * ty)
        val w = n + 1
        val a = g[y0 * w + x0]
        val b = g[y0 * w + x0 + 1]
        val c = g[(y0 + 1) * w + x0]
        val d = g[(y0 + 1) * w + x0 + 1]
        return (a + (b - a) * sx) * (1f - sy) + (c + (d - c) * sx) * sy
    }
    // The maria of the near side: x, y, radius, depth.
    val maria = listOf(
        floatArrayOf(0.55f, 0.30f, 0.20f, 0.46f),
        floatArrayOf(0.66f, 0.43f, 0.14f, 0.40f),
        floatArrayOf(0.47f, 0.52f, 0.17f, 0.38f),
        floatArrayOf(0.62f, 0.63f, 0.12f, 0.32f),
        floatArrayOf(0.40f, 0.36f, 0.18f, 0.34f),
        floatArrayOf(0.73f, 0.34f, 0.10f, 0.28f),
        floatArrayOf(0.34f, 0.58f, 0.13f, 0.28f),
        floatArrayOf(0.56f, 0.73f, 0.10f, 0.24f),
        floatArrayOf(0.26f, 0.28f, 0.12f, 0.22f),
    )
    val px = IntArray(size * size)
    for (y in 0 until size) {
        val v = y.toFloat() / size
        for (x in 0 until size) {
            val u = x.toFloat() / size
            var n = 0f
            var amp = 0.55f
            var sum = 0f
            for ((freq, g) in octaves) {
                n += sample(g, freq, u, v) * amp
                sum += amp
                amp *= 0.55f
            }
            val grain = n / sum - 0.5f
            val dx = u - 0.5f
            val dy = v - 0.5f
            val dist = (dx * dx + dy * dy) * 4f
            // Chalk: pale, softly uneven, a shade heavier toward the limb.
            var shade = 0.93f + grain * 0.16f - dist * 0.07f
            for (m in maria) {
                val mx = (u - m[0]) / m[2]
                val my = (v - m[1]) / m[2]
                val d = mx * mx + my * my
                if (d < 1f) {
                    val f = 1f - d
                    shade -= m[3] * f * f * 0.46f
                }
            }
            val g8 = (shade.coerceIn(0.55f, 1f) * 255f).roundToInt()
            px[y * size + x] = android.graphics.Color.argb(255, g8, g8, (g8 * 0.985f).roundToInt())
        }
    }
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.setPixels(px, 0, size, 0, 0, size, size)
    return bmp.asImageBitmap()
}

/** A tile of fine grain: the powdery surface of the moon, repeated over the lit disc. */
private fun moonGrain(size: Int = 240): ImageBitmap {
    val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val paint = android.graphics.Paint()
    val rnd = Random(11)
    repeat(size * 34) {
        val dark = rnd.nextBoolean()
        val a = rnd.nextInt(16) + 5
        paint.color = if (dark) {
            android.graphics.Color.argb(a, 96, 100, 106)
        } else {
            android.graphics.Color.argb(a, 255, 255, 255)
        }
        canvas.drawCircle(rnd.nextFloat() * size, rnd.nextFloat() * size, rnd.nextFloat() * 1.3f + 0.25f, paint)
    }
    return out.asImageBitmap()
}

/**
 * One hand: widest at the hub, tapering to a rounded tip, with a short tail past the centre so the
 * blade looks balanced rather than pinned on.
 */
internal fun handPath(c: Offset, length: Float, halfW: Float, tail: Float): Path {
    val tipW = halfW * 0.58f
    val tip = c.y - length
    return Path().apply {
        moveTo(c.x - halfW, c.y)
        lineTo(c.x - tipW, tip + tipW)
        quadraticTo(c.x - tipW, tip, c.x, tip)
        quadraticTo(c.x + tipW, tip, c.x + tipW, tip + tipW)
        lineTo(c.x + halfW, c.y)
        lineTo(c.x, c.y + tail)
        close()
    }
}

/**
 * The lit part of the moon as one closed path: the half of the disc on the lit side, closed by half
 * of the terminator ellipse. The ellipse is the full width at the quarters and a bare line at the
 * new and full moons, bulging toward the lit limb on a crescent and away from it on a gibbous.
 */
internal fun moonPath(c: Offset, r: Float, phase: Float): Path {
    val p = ((phase % 1f) + 1f) % 1f
    val waxing = p < 0.5f
    val k = cos((p * 2f * PI.toFloat()))
    val a = r * abs(k)
    val disc = Rect(c.x - r, c.y - r, c.x + r, c.y + r)
    val term = Rect(c.x - a, c.y - r, c.x + a, c.y + r)
    // 270° is the top of the disc, 90° its bottom, 0° its right edge.
    val limb = if (waxing) 180f else -180f
    val bulge = if (k > 0f) -limb else limb
    return Path().apply {
        moveTo(c.x, c.y - r)
        arcTo(disc, 270f, limb, false)
        arcTo(term, 90f, bulge, false)
        close()
    }
}

/** The sky in a word, for the flap board's caption. */
@Composable
private fun weatherKindText(kind: WeatherKind): String = stringResource(
    when (kind) {
        WeatherKind.Clear -> R.string.wx_clear
        WeatherKind.PartlyCloudy -> R.string.wx_partly_cloudy
        WeatherKind.Cloudy -> R.string.wx_cloudy
        WeatherKind.Fog -> R.string.wx_fog
        WeatherKind.Rain -> R.string.wx_rain
        WeatherKind.Snow -> R.string.wx_snow
        WeatherKind.Thunder -> R.string.wx_thunder
    },
)

package app.orchard.tv.ui.home

import android.annotation.SuppressLint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.orchard.tv.R
import app.orchard.tv.ui.theme.InterDisplay
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.math.PI

/**
 * Wrap an equirectangular texture around a sphere: for every pixel inside the globe, rebuild the
 * surface normal, turn it into longitude and latitude, sample the texture there, then shade it
 * with a light from the upper left and darken it toward the limb. Running this on the GPU is what
 * lets the body turn smoothly at TV frame rates.
 */
private const val SPHERE_AGSL = """
uniform shader uTex;
uniform float2 uTexSize;
uniform float2 uCenter;
uniform float uRadius;
uniform float uSpin;
uniform float uTilt;
uniform float uEmit;
uniform float3 uLight;

half4 main(float2 fragCoord) {
    float2 p = (fragCoord - uCenter) / uRadius;
    float d2 = dot(p, p);
    if (d2 > 1.0) {
        return half4(0.0);
    }
    float z = sqrt(max(1.0 - d2, 0.0));
    // The axis leans, so the belts lean with it — the same lean the rings are drawn on.
    float ct = cos(uTilt);
    float st = sin(uTilt);
    float2 pr = float2(p.x * ct + p.y * st, -p.x * st + p.y * ct);
    float lon = atan(pr.x, z) + uSpin;
    float lat = asin(clamp(pr.y, -1.0, 1.0));
    float2 uv = float2(fract(lon / 6.28318531 + 0.5), 0.5 - lat / 3.14159265);
    float2 texel = clamp(uv * uTexSize, float2(0.0), uTexSize - float2(1.0));
    half4 c = uTex.eval(texel);
    float3 n = float3(p.x, p.y, z);
    float lam = max(dot(n, normalize(uLight)), 0.0);
    float shade = mix(0.24 + 0.76 * pow(lam, 0.90), 1.0, uEmit);
    float limb = mix(mix(1.0, 0.22, pow(1.0 - z, 1.8)), mix(1.0, 0.55, pow(1.0 - z, 2.4)), uEmit);
    float a = smoothstep(1.0, 1.0 - 2.0 / uRadius, d2);
    return half4(c.rgb * half(shade * limb), half(a));
}
"""

/**
 * Saturn's rings, drawn rather than pasted: an annulus in the ring plane, projected onto the
 * tilted ellipse, sampled by radius for the C / B / A bands and their gaps, and by longitude for
 * the clumps that make the ring visibly turn. The globe's shadow falls across the far side, and
 * the ring is cut into a far half and a near half so the near half can cross in front of the
 * planet while the far half disappears behind it.
 */
private const val RING_AGSL = """
uniform float2 uCenter;
uniform float uRadius;
uniform float uSpin;
uniform float uTilt;
uniform float uSquash;
uniform float uHalf;
uniform float3 uLight;

const float R_IN = 1.225;
const float R_OUT = 2.265;

/** A soft gaussian bump in radius: the shape every band and gap is built from. */
float hump(float r, float c, float w) {
    float t = (r - c) / w;
    return exp(-t * t);
}

half4 main(float2 fragCoord) {
    float2 p = (fragCoord - uCenter) / uRadius;
    float ct = cos(uTilt);
    float st = sin(uTilt);
    float2 q = float2(p.x * ct + p.y * st, -p.x * st + p.y * ct);
    float a = q.x;
    float b = q.y / uSquash;
    float rho = length(float2(a, b));
    if (rho < R_IN - 0.02 || rho > R_OUT + 0.02) {
        return half4(0.0);
    }
    // Far half (b < 0) is drawn before the globe, near half after it.
    if (b * uHalf < 0.0) {
        return half4(0.0);
    }

    float theta = atan(b, a) + uSpin;
    float r = rho;

    // A continuous radial density — thin C ring, broad B ring, Cassini division, A ring — rather
    // than a stack of hard-edged bands, which is what made it read as drawn hoops.
    float dens = 0.30
               + 0.64 * hump(r, 1.735, 0.235)
               + 0.44 * hump(r, 2.115, 0.115)
               - 0.58 * hump(r, 1.975, 0.042)
               - 0.24 * hump(r, 1.245, 0.055);
    dens = clamp(dens, 0.0, 1.0);

    // Encke and three other narrow gaps.
    dens *= 1.0 - 0.62 * hump(r, 2.213, 0.006);
    dens *= 1.0 - 0.20 * hump(r, 1.598, 0.005);
    dens *= 1.0 - 0.16 * hump(r, 1.718, 0.005);
    dens *= 1.0 - 0.22 * hump(r, 1.836, 0.005);
    dens *= 1.0 - 0.14 * hump(r, 1.905, 0.005);

    // Hundreds of fine ringlets.
    dens *= 0.82 + 0.18 * (0.5 + 0.5 * sin(r * 68.0) * sin(r * 21.0 + 0.7));

    // A sharp outer edge, a soft inner one.
    dens *= 1.0 - clamp((r - (R_OUT - 0.045)) / 0.045, 0.0, 1.0);
    dens *= clamp((r - R_IN) / 0.05, 0.0, 1.0);

    // Clumps, spokes and density waves: these are the marks that travel as the ring revolves.
    float az = 1.0
             + 0.26 * sin(3.0 * theta + r * 6.5)
             + 0.15 * sin(7.0 * theta - r * 3.0 + 1.2)
             + 0.08 * sin(13.0 * theta + r * 10.0 + 2.6)
             + 0.06 * sin(23.0 * theta + 4.0);
    dens = clamp(dens * clamp(az, 0.32, 1.68), 0.0, 1.0);

    // Spokes: the narrow dark streaks that drift across the B ring.
    float spoke = 0.20 * pow(max(0.0, cos(theta + 1.10)), 26.0)
                + 0.15 * pow(max(0.0, cos(theta + 3.90)), 34.0)
                + 0.11 * pow(max(0.0, cos(2.0 * theta + 5.20)), 30.0);
    spoke *= smoothstep(1.42, 1.56, r) * (1.0 - smoothstep(1.90, 2.02, r));
    dens *= 1.0 - spoke;

    // The planet's shadow: is this ring point behind the globe as seen from the light?
    float sinI = uSquash;
    float3 L = normalize(uLight);
    float3 P = float3(a, b * sinI, b * sqrt(max(1.0 - sinI * sinI, 0.0)));
    float t = -dot(P, L);
    float dd = length(P + t * L);
    float shadow = smoothstep(0.95, 1.12, dd);

    // Warm ice in the dense rings, dull dust in the C ring.
    float warm = clamp((r - 1.20) / 0.90, 0.0, 1.0);
    float3 col = mix(float3(0.48, 0.43, 0.36), float3(0.93, 0.88, 0.77), warm);
    col *= 0.38 + 0.62 * dens;
    col *= shadow;

    float alpha = clamp(dens * 0.85, 0.0, 1.0);
    float aa = 1.6 / uRadius;
    alpha *= smoothstep(R_IN - aa, R_IN + aa, rho) * (1.0 - smoothstep(R_OUT - aa, R_OUT + aa, rho));
    if (alpha <= 0.002) {
        return half4(0.0);
    }
    return half4(half3(col * alpha), half(alpha));
}
"""

/** How much of the ring layer's square canvas the globe's diameter fills; the rest is ring. */
private const val RING_GLOBE_FRACTION = 0.385f

/** The lean of the ring plane, shared by the rings and the belts of the globe. */
private const val RING_TILT = 0.205f

/** The ring's projected minor / major ratio: how far the disc is tipped away from us. */
private const val RING_SQUASH = 0.335f

/** How long the name and the time stay on screen after the world changes, in milliseconds. */
private const val LABEL_SHOW_MS = 2_000L

/** How long the whole solar system is shown before the camera sets off, in milliseconds. */
private const val SYSTEM_HOLD_MS = 12_000L

/**
 * The galaxy the saver opens on and closes with (owner, 1.3.3): how long it is held, and the two
 * flights — the camera diving in to the solar system, and rising back out to the galaxy.
 */
private const val GALAXY_HOLD_MS = 9_000L
private const val GALAXY_OPEN_MS = 2_600L
private const val GALAXY_BACK_MS = 2_400L

/** The flight from the solar system to one world, and back again. */
private const val FLY_IN_MS = 1_900L
private const val FLY_OUT_MS = 1_500L

/**
 * The hop the remote asks for: a quick step from the world in close-up to its neighbour, with
 * the system behind staying put instead of pulling all the way back.
 */
private const val MANUAL_IN_MS = 1_000L
private const val MANUAL_OUT_MS = 420L

/**
 * How long a world is held in close-up, and the pause between two of them. The world stays for
 * a minute: the change is timed to land on the minute of the clock, so the sky turns over on the
 * hour mark.
 */
private const val MINUTE_MS = 60_000L

/** The least time a world is on screen before the camera sets off for the next one. */
private const val MIN_VISIBLE_MS = 54_000L

/** The pause between two of them. */
private const val GAP_MS = 800L

// The bodies, by their place in BODIES.
private const val IDX_MOON = 0
private const val IDX_SUN = 1
private const val IDX_MERCURY = 2
private const val IDX_VENUS = 3
private const val IDX_EARTH = 4
private const val IDX_MARS = 5
private const val IDX_JUPITER = 6
private const val IDX_SATURN = 7
private const val IDX_URANUS = 8
private const val IDX_NEPTUNE = 9
private const val IDX_PLUTO = 10
private const val IDX_REDGIANT = 11

/**
 * One planet's place in the system: the half-width of its orbit, how long it takes to go round,
 * where it starts, and how wide it is drawn.
 */
private data class Orbit(
    val body: Int,
    val radius: Float,
    val period: Float,
    val phase: Float,
    // How wide it is drawn, in Earths. True diameters are the Earth 1.00, Mercury 0.38, Venus
    // 0.95, Mars 0.53, Jupiter 11.2, Saturn 9.5, Uranus 4.0, Neptune 3.9, Pluto 0.19; the
    // giants are drawn smaller than that, or they would swallow the picture, but they keep
    // their order — and the little ones keep their true size, so the Moon is a quarter of the
    // Earth and reads as a small companion rather than a twin.
    val look: Float,
)

/** The solar system, from the inside out. The Sun sits at its centre. */
private val SYSTEM = listOf(
    Orbit(IDX_MERCURY, 0.123f, 6.0f, 0.00f, 0.38f),
    Orbit(IDX_VENUS, 0.153f, 9.0f, 0.42f, 0.95f),
    Orbit(IDX_EARTH, 0.171f, 13.0f, 0.76f, 1.00f),
    Orbit(IDX_MARS, 0.198f, 17.0f, 0.18f, 0.53f),
    Orbit(IDX_JUPITER, 0.305f, 28.0f, 0.55f, 2.50f),
    Orbit(IDX_SATURN, 0.377f, 38.0f, 0.88f, 2.30f),
    Orbit(IDX_URANUS, 0.481f, 50.0f, 0.30f, 1.45f),
    Orbit(IDX_NEPTUNE, 0.563f, 62.0f, 0.66f, 1.40f),
    Orbit(IDX_PLUTO, 0.620f, 80.0f, 0.10f, 0.19f),
)

/**
 * The Sun: 109 Earths wide. Even compressed it would be a lamp that swallows the picture, so it
 * is drawn at three and a half Earths — still clearly the largest thing in the sky.
 */
private const val SUN_WIDTH = 3.50f

/**
 * The red giant, a wanderer outside the system: an old swollen star, so far away that it is a
 * bare ember at the edge of the sky — a third of the Earth's width and no more.
 */
private const val GIANT_WIDTH = 0.36f

/** The Moon beside the Earth: 0.27 Earths wide, and that is exactly how wide it is drawn. */
private const val MOON_WIDTH = 0.27f

/** The radius of the Earth in the wide view — every other body's size is read off this. */
private const val EARTH_DOT = 0.0126f

/**
 * The order the camera visits the worlds in: out from the Sun, with the Moon right after the
 * Earth it circles. The red giant is not of this system, so it comes last.
 */
private val SEQUENCE = listOf(
    IDX_SUN, IDX_MERCURY, IDX_VENUS, IDX_EARTH, IDX_MOON, IDX_MARS,
    IDX_JUPITER, IDX_SATURN, IDX_URANUS, IDX_NEPTUNE, IDX_PLUTO, IDX_REDGIANT,
)

/**
 * The starfield clock (owner, 1.2.7): it opens on the whole solar system, turning in a plain
 * night sky — the Sun at the centre with its warm corona, the planets running their orbits, a
 * dust band between them and the stars behind. Then the camera flies out of the system and in to
 * one world at a time, from the Sun inwards to the outside, each held in close-up with its name
 * and the time for two seconds. There are no hands: the world itself is the clock. Left / right
 * on the remote still steps through the worlds by hand. A meteor crosses the sky now and then,
 * and a few stars breathe gently.
 */
@SuppressLint("NewApi") // the RuntimeShader path is guarded by Build.VERSION.SDK_INT >= 33
@Composable
fun AstroClockSaver(now: LocalDateTime, steps: SharedFlow<Int>? = null) {
    // The time is read once a minute: with the hands gone nothing needs a faster beat.
    var tick by remember { mutableStateOf(now) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L + 30L)
            tick = LocalDateTime.now()
        }
    }

    // The camera: 0 is the whole system seen from far away, 1 is one world in close-up.
    val context = LocalContext.current
    val cam = remember { mutableFloatStateOf(0f) }
    // The galaxy over the sky: 1 while it fills the screen, 0 once the camera is in the system.
    val galaxyT = remember { mutableFloatStateOf(1f) }
    // Which world is the camera on (-1 for the whole system).
    var focus by remember { mutableIntStateOf(-1) }
    // When the name and the time last came up.
    var labelShownAt by remember { mutableStateOf(System.currentTimeMillis()) }
    // The remote's left / right, as a command the story below can pick up.
    val commands = remember { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(steps) {
        steps?.collect { commands.trySend(it) }
    }

    // The story: the system, then one world after another, for ever. The remote can take over
    // at any moment: a press flies straight to the neighbour, without waiting for the round.
    LaunchedEffect(Unit) {
        // The world in close-up right now; -1 while the whole system is on show.
        var cur = -1
        var wantWide = true
        var shown = 0
        var manual = false
        // The saver opens on the galaxy, not the system (owner, 1.3.3); after every round it
        // comes back to the galaxy before diving in again.
        var firstOpen = true
        fun wrap(v: Int): Int = ((v % SEQUENCE.size) + SEQUENCE.size) % SEQUENCE.size
        while (true) {
            if (wantWide) {
                // The whole system, turning.
                focus = -1
                manual = false
                animateCam(cam, 0f, FLY_OUT_MS)
                var cmd: Int? = null
                if (!firstOpen) {
                    // Back at the system after a round: it turns a while, then goes out to the
                    // galaxy (the owner's order: the system first, then the galaxy).
                    cmd = awaitCommand(commands, SYSTEM_HOLD_MS)
                }
                if (cmd == null) {
                    // The galaxy: held, then the camera dives from it into the system.
                    animateGalaxy(galaxyT, 1f, GALAXY_BACK_MS)
                    val inGalaxy = awaitCommand(commands, GALAXY_HOLD_MS)
                    animateGalaxy(galaxyT, 0f, GALAXY_OPEN_MS)
                    cmd = inGalaxy
                }
                firstOpen = false
                if (cmd != null) {
                    // The remote asked for a world: go straight to it.
                    cur = if (cur < 0) {
                        if (cmd > 0) 0 else SEQUENCE.size - 1
                    } else {
                        wrap(cur + cmd)
                    }
                    wantWide = false
                    manual = true
                    continue
                }
                // The wide view is over: start the close-ups from the Sun. Without this the
                // index is still -1 (the wide-view marker) and SEQUENCE[cur] throws.
                cur = 0
                wantWide = false
                shown = 0
            }
            // One world in close-up.
            focus = SEQUENCE[cur]
            animateCam(cam, 1f, if (manual) MANUAL_IN_MS else FLY_IN_MS)
            manual = false
            // The name and the time are timed from the moment the world is in place, not from
            // the moment the camera left.
            labelShownAt = System.currentTimeMillis()
            tick = LocalDateTime.now()
            // It holds for a minute: the world is on screen for the better part of it, and the
            // change itself is timed to land on the minute of the clock.
            val arrived = System.currentTimeMillis()
            val hold = (nextMinuteAfter(arrived + MIN_VISIBLE_MS) - System.currentTimeMillis() -
                (FLY_OUT_MS + GAP_MS)).coerceIn(8_000L, MINUTE_MS - FLY_OUT_MS - GAP_MS)
            val cmd = awaitCommand(commands, hold)
            if (cmd != null) {
                // Hand control to the remote: pull back and fly straight to the neighbour.
                cur = wrap(cur + cmd)
                shown++
                manual = true
                animateCam(cam, 0f, MANUAL_OUT_MS)
                continue
            }
            // On to the next one by itself.
            animateCam(cam, 0f, FLY_OUT_MS)
            val gap = awaitCommand(commands, GAP_MS)
            if (gap != null) {
                cur = wrap(cur + gap)
                manual = true
                continue
            }
            cur = wrap(cur + 1)
            shown++
            if (shown >= SEQUENCE.size) {
                // The whole round is done: back to the system for a while.
                wantWide = true
            }
        }
    }

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()

    // Every texture, decoded once: the whole system is on screen at the same time, so they are
    // all needed, and the camera may fly to any of them.
    var textures by remember { mutableStateOf<Map<Int, android.graphics.Bitmap>>(emptyMap()) }
    var bodies by remember { mutableStateOf<Map<Int, android.graphics.Bitmap>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val tex = LinkedHashMap<Int, android.graphics.Bitmap>()
        val bod = LinkedHashMap<Int, android.graphics.Bitmap>()
        withContext(Dispatchers.Default) {
            BODIES.forEachIndexed { i, b ->
                if (b.texture != 0) tex[i] = android.graphics.BitmapFactory.decodeResource(context.resources, b.texture)
                bod[i] = android.graphics.BitmapFactory.decodeResource(context.resources, b.drawable)
            }
        }
        textures = tex
        bodies = bod
    }
    val texShaders = remember(textures) {
        textures.mapValues { (_, bmp) ->
            android.graphics.BitmapShader(bmp, android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.CLAMP)
        }
    }
    val sphereShader = remember {
        if (android.os.Build.VERSION.SDK_INT >= 33) android.graphics.RuntimeShader(SPHERE_AGSL) else null
    }
    val spherePaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
        }
    }
    val ringShader = remember {
        if (android.os.Build.VERSION.SDK_INT >= 33) android.graphics.RuntimeShader(RING_AGSL) else null
    }
    val ringPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
        }
    }
    val space = remember {
        android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.space_bg).asImageBitmap()
    }
    // The galaxy the saver opens on and closes with: a real spiral (M83, NASA/ESA), re-framed
    // on black so it fills the screen and stays sharp as the camera dives into it.
    val galaxy = remember {
        android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.galaxy_m83).asImageBitmap()
    }

    // The globe turns: an equirectangular texture wrapped onto a sphere by a GPU shader, advanced
    // one frame at a time.
    var frameNanos by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { frameNanos = it }
            delay(18L)
        }
    }

    // The body breathes with the day: full in the deep night, a little smaller toward noon, back
    // to full through the evening.
    val hourOfDay = tick.hour + tick.minute / 60f + tick.second / 3600f
    val moonScale = 0.95f + 0.08f * cos(hourOfDay / 24f * 2f * PI.toFloat())
    val clockText = "%02d:%02d".format(tick.hour, tick.minute)

    // A slow pulse drives the twinkling stars; the canvas redraws on its own tick.
    var twinkle by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            twinkle = System.currentTimeMillis()
            delay(60L)
        }
    }
    val twinklers = remember { twinklingStars() }
    val dust = remember { dustField() }

    // A meteor now and then: a streak across the sky, gone in about a second.
    var meteor by remember { mutableStateOf<Meteor?>(null) }
    LaunchedEffect(Unit) {
        val rnd = Random(97)
        while (true) {
            delay(7_000L + rnd.nextLong(0L, 16_000L))
            val ang = Math.toRadians(15.0 + rnd.nextDouble() * 22.0)
            meteor = Meteor(
                x = rnd.nextFloat() * 0.82f,
                y = rnd.nextFloat() * 0.26f,
                dx = cos(ang).toFloat() * (0.16f + rnd.nextFloat() * 0.18f),
                dy = (0.16f + rnd.nextFloat() * 0.12f),
                born = System.currentTimeMillis(),
                life = 620L + rnd.nextInt(460),
            )
            delay(1_400L)
            meteor = null
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = minOf(maxWidth, maxHeight)
        // A world in close-up: large enough to loom, capped so that even the grandest body never
        // clips the top of the screen.
        val fullRadius = minOf(side * 0.278f * moonScale, side * 0.278f)
        // The name and the time in one line of plain white. The size follows the world in
        // close-up, so it does not change while the camera flies.
        val labelSize = with(density) { (fullRadius.toPx() * 0.115f).toSp() }
        val labelTracking = with(density) { (fullRadius.toPx() * 0.014f).toSp() }
        val labelStyle = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.W600,
            fontSize = labelSize,
            letterSpacing = labelTracking,
            color = Color.White,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        )

        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // A globe, lit and turning: the same shader whether it is a distant dot in the system
            // or a world in close-up.
            fun drawGlobe(idx: Int, centre: Offset, rad: Float, spinAngle: Float, alpha: Float, axisTilt: Float) {
                if (alpha <= 0.02f || rad < 0.6f) return
                val b = BODIES[idx]
                val shader = sphereShader
                val tex = texShaders[idx]
                val bmp = textures[idx]
                if (shader != null && tex != null && bmp != null) {
                    shader.setInputShader("uTex", tex)
                    shader.setFloatUniform("uTexSize", bmp.width.toFloat(), bmp.height.toFloat())
                    shader.setFloatUniform("uCenter", centre.x, centre.y)
                    shader.setFloatUniform("uRadius", rad)
                    shader.setFloatUniform("uSpin", spinAngle)
                    shader.setFloatUniform("uTilt", axisTilt)
                    shader.setFloatUniform("uEmit", if (b.emissive) 1f else 0f)
                    shader.setFloatUniform("uLight", -0.42f, -0.34f, 0.84f)
                    spherePaint.shader = shader
                    spherePaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawCircle(centre.x, centre.y, rad, spherePaint)
                    }
                    spherePaint.alpha = 255
                } else {
                    // Older devices: the photographic globe, still.
                    val pic = bodies[idx]
                    if (pic != null) {
                        drawImage(
                            pic.asImageBitmap(),
                            dstOffset = IntOffset((centre.x - rad).roundToInt(), (centre.y - rad).roundToInt()),
                            dstSize = IntSize((rad * 2f).roundToInt(), (rad * 2f).roundToInt()),
                            filterQuality = FilterQuality.High,
                            alpha = alpha,
                        )
                    }
                }
            }

            // Saturn's rings, in two halves around the globe: the far half first, so the planet
            // hides it, then the near half after, so it crosses in front.
            fun drawRings(centre: Offset, rad: Float, spinAngle: Float, half: Float, alpha: Float) {
                val shader = ringShader ?: return
                shader.setFloatUniform("uCenter", centre.x, centre.y)
                shader.setFloatUniform("uRadius", rad)
                shader.setFloatUniform("uSpin", spinAngle)
                shader.setFloatUniform("uTilt", RING_TILT)
                shader.setFloatUniform("uSquash", RING_SQUASH)
                shader.setFloatUniform("uHalf", half)
                shader.setFloatUniform("uLight", -0.42f, -0.34f, 0.84f)
                ringPaint.shader = shader
                ringPaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
                val a = 2.28f * rad
                val bAx = a * RING_SQUASH
                val ct2 = cos(RING_TILT)
                val st2 = sin(RING_TILT)
                val halfW = kotlin.math.sqrt(a * a * ct2 * ct2 + bAx * bAx * st2 * st2)
                val halfH = kotlin.math.sqrt(a * a * st2 * st2 + bAx * bAx * ct2 * ct2)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(
                        centre.x - halfW,
                        centre.y - halfH,
                        centre.x + halfW,
                        centre.y + halfH,
                        ringPaint,
                    )
                }
                ringPaint.alpha = 255
            }

            val t = frameNanos / 1_000_000_000f
            // The camera's place: 0 is the whole system, 1 is one world in close-up.
            val camT = cam.value
            val target = focus
            // The world in close-up sits on the upper golden section of the screen.
            val home = Offset(w / 2f, h * 0.382f)

            // The night: plain deep space, star dust and the Dipper, laid over the whole screen.
            drawImage(
                space,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                filterQuality = FilterQuality.High,
            )
            val sec = twinkle / 1000f
            for (s in twinklers) {
                val wave = ((sin(sec / s.period * 2f * PI.toFloat() + s.phase) + 1f) / 2f).pow(6)
                val a = 0.08f + wave * 0.80f
                drawCircle(Color(0xE8F2FF).copy(alpha = a), s.r, Offset(s.x * w, s.y * h))
            }

            // The system: the Sun a little off centre, the orbits a tilted table around it.
            val sun = Offset(w * 0.42f, h * 0.40f)
            val tilt = -0.31f + sin(t * 0.05f) * 0.05f
            val ct = cos(tilt)
            val st = sin(tilt)
            fun onOrbit(o: Orbit, spread: Float = 0f): Offset {
                val ang = ((t / o.period + o.phase) % 1f) * 2f * PI.toFloat()
                val a = w * o.radius * (1f + spread)
                val x = a * cos(ang)
                val y = a * 0.44f * sin(ang)
                return Offset(sun.x + x * ct - y * st, sun.y + x * st + y * ct)
            }
            // The Moon, close around the Earth.
            val earthOrbit = SYSTEM.first { it.body == IDX_EARTH }
            val earthPos = onOrbit(earthOrbit)
            val moonOrbitR = w * 0.030f
            val moonAng = (t / 2.3f % 1f) * 2f * PI.toFloat()
            val moonPos = Offset(
                earthPos.x + cos(moonAng) * moonOrbitR * ct,
                earthPos.y + cos(moonAng) * moonOrbitR * st + sin(moonAng) * moonOrbitR * 0.44f,
            )
            // The red giant is not of this system: it is far away, a cold ember at the very edge
            // of the sky, down in the right-hand corner where the eye never rests.
            val giantPos = Offset(w * 0.935f, h * 0.885f)

            // One world, wherever it is now: on its orbit, or in close-up.
            fun worldPos(idx: Int): Offset = when (idx) {
                IDX_SUN -> sun
                IDX_MOON -> moonPos
                IDX_REDGIANT -> giantPos
                else -> SYSTEM.firstOrNull { it.body == idx }?.let { onOrbit(it) } ?: sun
            }
            // How wide a world is drawn in the wide view: the Earth is the yardstick, and every
            // other body is measured against it by its true diameter, compressed so that Jupiter
            // is a giant without being the whole sky.
            fun worldDot(idx: Int): Float {
                val earth = w * EARTH_DOT
                val width = when (idx) {
                    IDX_SUN -> SUN_WIDTH
                    IDX_MOON -> MOON_WIDTH
                    IDX_REDGIANT -> GIANT_WIDTH
                    else -> SYSTEM.firstOrNull { it.body == idx }?.let { it.look } ?: 1f
                }
                // Pluto is a fifth of the Earth and would vanish; every world keeps a body
                // large enough to be seen at all.
                return maxOf(earth * width, w * 0.0042f)
            }
            // The camera flies along an arc, not a straight line, so the world swings into place.
            fun flight(idx: Int): Pair<Offset, Float> {
                val from = worldPos(idx)
                val to = home
                val mid = Offset((from.x + to.x) / 2f, (from.y + to.y) / 2f)
                val ctrl = Offset(mid.x, mid.y - h * 0.13f)
                val p = quadBezier(from, ctrl, to, camT)
                val r0 = worldDot(idx)
                val b = BODIES[idx]
                val r1 = minOf(fullRadius.toPx() * b.size, side.toPx() * 0.278f)
                return p to (r0 + (r1 - r0) * camT)
            }

            // The orbits, the dust between them, and the Sun: all of it fades away as the camera
            // closes in on a world. The fading starts at once, so the system is already behind the
            // world by the time the flight is half over.
            val wide = (1f - camT.pow(0.8f)).coerceIn(0f, 1f)
            if (wide > 0.01f) {
                rotate(Math.toDegrees(tilt.toDouble()).toFloat(), pivot = sun) {
                    for (o in SYSTEM) {
                        val a = w * o.radius
                        val b = a * 0.44f
                        drawOval(
                            Color(0xFF9FB6D8).copy(alpha = 0.16f * wide),
                            topLeft = Offset(sun.x - a, sun.y - b),
                            size = androidx.compose.ui.geometry.Size(a * 2f, b * 2f),
                            style = Stroke(width = 1.4f),
                        )
                    }
                }
                // The dust band: grains of rock along the orbits, turning with them.
                for (d in dust) {
                    val o = SYSTEM[d.orbit]
                    val ang = d.ang + (t / o.period) * 2f * PI.toFloat()
                    val a = w * o.radius * (1f + d.spread)
                    val x = a * cos(ang)
                    val y = a * 0.44f * sin(ang)
                    val p = Offset(sun.x + x * ct - y * st, sun.y + x * st + y * ct)
                    drawCircle(Color(0xFFE8DCC8).copy(alpha = d.alpha * wide * 0.8f), d.size, p)
                }
                // The Sun's corona, warm and wide: broad while the Sun is one world among many,
                // and a close halo once the camera is on it.
                val sunR = if (target == IDX_SUN) flight(IDX_SUN).second else worldDot(IDX_SUN)
                val sunP = if (target == IDX_SUN) flight(IDX_SUN).first else sun
                val glowA = if (target == IDX_SUN) 1f else wide
                val glowR = sunR * if (target == IDX_SUN) 2.3f else 4.2f
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFFFE2A8), Color(0x66FF9A3C), Color(0x00FF6A1E)),
                        center = sunP,
                        radius = glowR,
                    ),
                    glowR,
                    sunP,
                    alpha = 0.5f * glowA,
                )
                if (target != IDX_SUN) {
                    drawGlobe(IDX_SUN, sunP, sunR, t * 0.35f, wide, 0f)
                }
            }

            // The planets, running their orbits.
            for (o in SYSTEM) {
                if (o.body == target) continue
                val p = onOrbit(o)
                val r = worldDot(o.body)
                val spin = t * 1.6f
                // Saturn keeps its rings even here, in the wide view: the far half behind the
                // globe, the near half in front of it.
                if (o.body == IDX_SATURN) {
                    drawRings(p, r, spin, -1f, wide)
                    drawGlobe(o.body, p, r, spin, wide, RING_TILT)
                    drawRings(p, r, spin, 1f, wide)
                } else {
                    drawGlobe(o.body, p, r, spin, wide, 0f)
                }
            }
            if (target != IDX_MOON) {
                drawGlobe(IDX_MOON, moonPos, worldDot(IDX_MOON), t * 0.8f, wide, 0f)
            }
            if (target != IDX_REDGIANT) {
                drawGlobe(IDX_REDGIANT, giantPos, worldDot(IDX_REDGIANT), t * 0.5f, wide, 0f)
            }

            // The world the camera is on: last, so it lies in front of everything.
            if (target >= 0) {
                val (p, r) = flight(target)
                val b = BODIES[target]
                val spin = if (b.spinSeconds > 0f) {
                    (frameNanos / 1_000_000_000.0 / b.spinSeconds * 2.0 * PI).toFloat()
                } else 0f
                // A soft halo, tied to the world's own light.
                repeat(10) { i ->
                    val f = (i + 1) / 10f
                    drawCircle(
                        b.glow.copy(alpha = 0.05f * b.glowStrength * (1f - f) * (0.35f + 0.65f * camT)),
                        r * (0.30f + f * 0.55f),
                        p,
                    )
                }
                if (b.hasRings) {
                    drawRings(p, r, spin, -1f, camT)
                }
                drawGlobe(target, p, r, spin, 1f, if (b.hasRings) RING_TILT else 0f)
                if (b.hasRings) {
                    drawRings(p, r, spin, 1f, camT)
                }
            }

            // The name and the time, only for the first two seconds after a change.
            val labelAge = twinkle - labelShownAt
            if (target >= 0 && labelAge in 0L until LABEL_SHOW_MS) {
                val body = BODIES[target]
                val fade = if (labelAge > LABEL_SHOW_MS - 600L) (LABEL_SHOW_MS - labelAge) / 600f else 1f
                val layout = measurer.measure(AnnotatedString("${body.label}  $clockText"), labelStyle)
                drawText(
                    layout,
                    topLeft = Offset(home.x - layout.size.width / 2f, h * 0.70f),
                    alpha = fade.coerceIn(0f, 1f),
                )
            }

            // The meteor, if one is passing.
            meteor?.let { m ->
                val p = ((System.currentTimeMillis() - m.born).toFloat() / m.life).coerceIn(0f, 1f)
                if (p > 0f && p < 1f) {
                    val head = Offset((m.x + m.dx * p) * w, (m.y + m.dy * p) * h)
                    val tailPos = Offset((m.x + m.dx * (p - 0.34f)) * w, (m.y + m.dy * (p - 0.34f)) * h)
                    val fade = 1f - p * p
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0x00FFFFFF), Color(0x66FFFFFF), Color(0xE6FFFFFF)),
                            start = tailPos,
                            end = head,
                        ),
                        start = tailPos,
                        end = head,
                        strokeWidth = 2.0f + 2.0f * fade,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(Color.White.copy(alpha = 0.9f * fade), 2.4f, head)
                }
            }

            // The galaxy, laid over the whole sky (owner, 1.3.3): it opens the saver and closes
            // each round. Held, it is a still photograph, square to the screen and filling it
            // edge to edge, exactly like the photo screensaver — no drift, no breathing, no
            // turn, so nothing on screen ever moves. Only the flight moves: as the camera dives
            // into it (galaxyT 1 -> 0) it swells and fades, leaving the system in its place;
            // coming back out (0 -> 1) it settles and fades in the other way.
            val galT = galaxyT.value
            if (galT > 0.008f) {
                // Cover: one scale for both axes, so the picture keeps its shape and still
                // reaches every edge of the screen.
                val base = maxOf(w / galaxy.width.toFloat(), h / galaxy.height.toFloat())
                val scl = base * (1f + (1f - galT) * 1.7f)
                val dw = galaxy.width * scl
                val dh = galaxy.height * scl
                drawImage(
                    galaxy,
                    dstOffset = IntOffset(((w - dw) / 2f).roundToInt(), ((h - dh) / 2f).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    alpha = galT.coerceIn(0f, 1f),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}

/** A point on a quadratic Bezier: the arc the camera flies along. */
private fun quadBezier(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x,
        u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y,
    )
}

/** Ease in and out, so the camera slows at both ends of the flight. */
private fun easeInOut(p: Float): Float {
    val x = p.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}

/** Move the camera from where it is to where it should be, over the given time. */
private suspend fun animateCam(cam: androidx.compose.runtime.MutableFloatState, target: Float, durMs: Long) {
    val from = cam.value
    if (durMs <= 0L) {
        cam.value = target
        return
    }
    val start = System.currentTimeMillis()
    while (true) {
        val p = ((System.currentTimeMillis() - start).toFloat() / durMs).coerceIn(0f, 1f)
        cam.value = from + (target - from) * easeInOut(p)
        if (p >= 1f) break
        delay(16L)
    }
}

/** Fade the galaxy in or out over the given time, and zoom it as it goes (the dive). */
private suspend fun animateGalaxy(galaxyT: androidx.compose.runtime.MutableFloatState, target: Float, durMs: Long) {
    val from = galaxyT.value
    if (durMs <= 0L) {
        galaxyT.value = target
        return
    }
    val start = System.currentTimeMillis()
    while (true) {
        val p = ((System.currentTimeMillis() - start).toFloat() / durMs).coerceIn(0f, 1f)
        galaxyT.value = from + (target - from) * easeInOut(p)
        if (p >= 1f) break
        delay(16L)
    }
}

/**
 * The moment the clock strikes the next minute after `from`. Used so that the sky turns over on
 * the minute mark, not at some arbitrary moment.
 */
private fun nextMinuteAfter(from: Long): Long {
    val base = maxOf(System.currentTimeMillis(), from)
    return base - (base % MINUTE_MS) + MINUTE_MS
}

/**
 * Wait for a while, but stop early if the remote asks for another world. Returns the step it
 * asked for, or null if the time ran out.
 */
private suspend fun awaitCommand(commands: Channel<Int>, ms: Long): Int? {
    val deadline = System.currentTimeMillis() + ms
    while (true) {
        val left = deadline - System.currentTimeMillis()
        if (left <= 0L) return null
        val got = commands.tryReceive().getOrNull()
        if (got != null) return got
        delay(minOf(50L, left))
    }
}

/** The mark a world's second hand ended in. */
private enum class Accent { None, Star, Crescent, Flare, Orbit, Ring }

/** The metal a world's hands were cut from: hub, middle and tip, and how broad the needle was. */
private data class Hands(
    val base: Color,
    val mid: Color,
    val tip: Color,
    val weight: Float = 1f,
)

/** A world the clock can show, with its own texture, label, quiet size and glow colour. */
private data class CelestialBody(
    val key: String,
    val label: String,
    val drawable: Int,
    // How large it looks in close-up, against the Earth.
    val size: Float,
    val glow: Color,
    val glowStrength: Float = 1f,
    // The equirectangular texture wrapped around the globe, and how many seconds one turn takes.
    // Zero means the body does not spin — it has no surface to wrap.
    val texture: Int = 0,
    val spinSeconds: Float = 0f,
    // A star makes its own light, so it is not shaded like a lit ball — only the limb dims.
    val emissive: Boolean = false,
    // Saturn keeps its rings as a separate layer drawn over the globe.
    val hasRings: Boolean = false,
    // The hands this world was given — its own metal, and the mark at the tip of the second
    // hand. The hands are no longer drawn; the colours are kept as each world's signature.
    val hands: Hands = Hands(Color(0xFF9AACBE), Color(0xFFE4EEF7), Color(0xFFFFFFFF)),
    val accent: Accent = Accent.Star,
)

/** The Moon, the Sun, the eight planets, Pluto and a red giant, in remote-step order. */
private val BODIES = listOf(
    // Lunar silver, ending in a crescent.
    CelestialBody(
        "moon", "月球", R.drawable.moon_photo, 1.00f, Color(0xC4DCF0),
        texture = R.drawable.tex_moon, spinSeconds = 150f,
        hands = Hands(Color(0xFFA3B4C6), Color(0xFFE8F1FB), Color(0xFFFFFFFF)),
        accent = Accent.Crescent,
    ),
    // Solar gold, ending in a flare.
    CelestialBody(
        "sun", "太阳", R.drawable.planet_sun, 1.06f, Color(0xFFB0552A), 1.9f,
        emissive = true, texture = R.drawable.tex_sun, spinSeconds = 100f,
        hands = Hands(Color(0xFFB9742F), Color(0xFFF3C576), Color(0xFFFFF4DA)),
        accent = Accent.Flare,
    ),
    // Mercury: the thinnest needle of the lot, quick and grey.
    CelestialBody(
        "mercury", "水星", R.drawable.planet_mercury, 0.80f, Color(0xB9BEC6), 0.8f,
        texture = R.drawable.tex_mercury, spinSeconds = 170f,
        hands = Hands(Color(0xFF8A8E96), Color(0xFFC8CDD4), Color(0xFFF4F7FA), 0.90f),
    ),
    // Venus: warm pearl.
    CelestialBody(
        "venus", "金星", R.drawable.planet_venus, 0.96f, Color(0xE6C98E),
        texture = R.drawable.tex_venus, spinSeconds = 230f,
        hands = Hands(Color(0xFFBE9F72), Color(0xFFF0DDBC), Color(0xFFFFF6E7)),
    ),
    // Earth: sea blue, ending in a little orbit.
    CelestialBody(
        "earth", "地球", R.drawable.planet_earth, 1.00f, Color(0x74B2E8), 1.1f,
        texture = R.drawable.tex_earth, spinSeconds = 85f,
        hands = Hands(Color(0xFF6E93B6), Color(0xFFC3DBEC), Color(0xFFEBF7FF)),
        accent = Accent.Orbit,
    ),
    // Mars: rust.
    CelestialBody(
        "mars", "火星", R.drawable.planet_mars, 0.88f, Color(0xE07A58),
        texture = R.drawable.tex_mars, spinSeconds = 95f,
        hands = Hands(Color(0xFFAE6A4B), Color(0xFFE3A385), Color(0xFFFFDCC9)),
    ),
    // Jupiter: the broadest needle, in banded ivory.
    CelestialBody(
        "jupiter", "木星", R.drawable.planet_jupiter, 1.10f, Color(0xE0C6A0),
        texture = R.drawable.tex_jupiter, spinSeconds = 55f,
        hands = Hands(Color(0xFFB49B76), Color(0xFFE9D6B4), Color(0xFFFFF4DF), 1.12f),
    ),
    // Saturn: pale gold, ending in a ring of its own.
    CelestialBody(
        "saturn", "土星", R.drawable.planet_saturn, 1.15f, Color(0xDECBA6), 0.9f,
        texture = R.drawable.tex_saturn2, spinSeconds = 26f, hasRings = true,
        hands = Hands(Color(0xFFB7A177), Color(0xFFEAD9B1), Color(0xFFFFF6DE)),
        accent = Accent.Ring,
    ),
    // Uranus: pale cyan.
    CelestialBody(
        "uranus", "天王星", R.drawable.planet_uranus, 0.96f, Color(0xA6DEE0), 0.9f,
        texture = R.drawable.tex_uranus, spinSeconds = 120f,
        hands = Hands(Color(0xFF7EAEB3), Color(0xFFC6E5E7), Color(0xFFEEFCFC)),
    ),
    // Neptune: the coldest blue.
    CelestialBody(
        "neptune", "海王星", R.drawable.planet_neptune, 0.96f, Color(0x6E8EE0), 0.9f,
        texture = R.drawable.tex_neptune, spinSeconds = 90f,
        hands = Hands(Color(0xFF5E75B2), Color(0xFFACBFE9), Color(0xFFE6EDFF)),
    ),
    // Pluto turns too: the USGS New Horizons mosaic wrapped on the globe, the south — which the
    // flyby never saw — filled in smooth and dark. Its hands are small and dim.
    CelestialBody(
        "pluto", "冥王星", R.drawable.planet_pluto, 0.72f, Color(0xD9BFA6),
        texture = R.drawable.tex_pluto2, spinSeconds = 240f,
        hands = Hands(Color(0xFF96837A), Color(0xFFCBBBAE), Color(0xFFF4EBE1), 0.85f),
    ),
    // A red giant: a swollen old star, its whole surface one slow boil of convection cells, lit
    // from within rather than from outside, so the globe turns without ever showing a terminator.
    CelestialBody(
        "redgiant", "红巨星", R.drawable.planet_sun, 1.30f, Color(0xFF7B33), 2.0f,
        emissive = true, texture = R.drawable.tex_redgiant, spinSeconds = 120f,
        hands = Hands(Color(0xFFC0602A), Color(0xFFF1904F), Color(0xFFFFD3A8), 1.08f),
        accent = Accent.Flare,
    ),
)

/** A meteor on its way across, in fractions of the screen. */
private data class Meteor(
    val x: Float,
    val y: Float,
    val dx: Float,
    val dy: Float,
    val born: Long,
    val life: Long,
)

/** A bright star that breathes: position, radius, cycle length and where it sits in that cycle. */
private data class Twinkler(val x: Float, val y: Float, val r: Float, val period: Float, val phase: Float)

/** A handful of the brighter stars, on long and different cycles so no two flash together. */
private fun twinklingStars(): List<Twinkler> {
    val rnd = Random(2026)
    return List(11) {
        Twinkler(
            x = rnd.nextFloat(),
            // Only the sky twinkles — nothing below it to shimmer.
            y = rnd.nextFloat() * 0.88f,
            r = 1.2f + rnd.nextFloat() * 0.7f,
            period = 5f + rnd.nextFloat() * 11f,
            phase = rnd.nextFloat() * 6.2831855f,
        )
    }
}

/** A grain of rock on one of the orbits: which orbit, where on it, and how bright it is. */
private data class Dust(val orbit: Int, val ang: Float, val spread: Float, val size: Float, val alpha: Float)

/** The dust between the planets: a band of grains on every orbit, turning with it. */
private fun dustField(): List<Dust> {
    val rnd = Random(4242)
    return SYSTEM.flatMapIndexed { oi, _ ->
        List(44) {
            Dust(
                orbit = oi,
                ang = rnd.nextFloat() * 2f * PI.toFloat(),
                spread = (rnd.nextFloat() - 0.5f) * 0.07f,
                size = 0.7f + rnd.nextFloat() * 1.4f,
                alpha = 0.10f + rnd.nextFloat() * 0.34f,
            )
        }
    }
}

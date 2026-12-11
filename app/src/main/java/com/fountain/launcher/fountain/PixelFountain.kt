package com.fountain.launcher.fountain

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.fountain.launcher.ui.theme.FountainPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/**
 * The animated pixel fountain (spec §2.6): a towering pillar of purple light, in the
 * spirit of a "dark fountain" but entirely original. See [FountainSim] for the look.
 *
 * It renders a low-resolution grid — one cell per [cell] — and scales it up with no
 * smoothing, so every cell is a hard-edged pixel.
 *
 * Battery-conscious: the simulation sleeps between its [fps] steps, its maths runs off
 * the main thread, each frame is one small bitmap upload plus one draw, and it runs only
 * while the launcher is started (stops with the screen off or an app in front).
 */
@Composable
fun PixelFountain(
    modifier: Modifier = Modifier,
    running: Boolean = true,
    cell: Dp = 4.dp,
    fps: Int = 20,
) {
    val density = LocalDensity.current
    val cellPx = with(density) { cell.toPx() }

    BoxWithConstraints(modifier) {
        val cols = ceil(with(density) { maxWidth.toPx() } / cellPx).toInt().coerceAtLeast(1)
        val rows = ceil(with(density) { maxHeight.toPx() } / cellPx).toInt().coerceAtLeast(1)

        val sim = remember(cols, rows) { FountainSim(cols, rows, FountainSim.defaultColors()) }
        val bitmap = remember(cols, rows) { Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888) }
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        var frame by remember { mutableLongStateOf(0L) }

        val lifecycleOwner = LocalLifecycleOwner.current
        LaunchedEffect(sim, running, fps, lifecycleOwner) {
            if (!running) return@LaunchedEffect
            val stepMs = 1_000L / fps
            val start = System.nanoTime()
            // Only while the launcher is on screen; suspended entirely otherwise.
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    // Sleep between steps instead of waking on every vsync: 20 wake-ups a
                    // second, not 60–120, and only 20 redraws however fast the display is.
                    withFrameNanos { }
                    val stepStart = System.nanoTime()
                    val pixels = withContext(Dispatchers.Default) {
                        sim.step((stepStart - start) / 1_000_000_000f)
                    }
                    bitmap.setPixels(pixels, 0, cols, 0, 0, cols, rows)
                    frame++
                    val spentMs = (System.nanoTime() - stepStart) / 1_000_000L
                    delay((stepMs - spentMs).coerceAtLeast(1L))
                }
            }
        }

        Canvas(Modifier.matchParentSize()) {
            @Suppress("UNUSED_EXPRESSION") frame // subscribe: redraw each simulated step
            drawImage(
                image = image,
                dstSize = IntSize(ceil(cols * cellPx).toInt(), ceil(rows * cellPx).toInt()),
                filterQuality = FilterQuality.None,
            )
        }
    }
}

/**
 * The fountain's picture, one ARGB int per cell, rebuilt each [step]. Pure Kotlin with
 * no Android dependencies, so it is unit-testable.
 *
 * - A pillar of light rises from a glowing pool at the base and widens as it climbs.
 *   Its two edges ripple independently and bulges travel upward, so it billows.
 * - Inside, vertical streaks flow upward. The brightness is quantised into hard bands
 *   (deep → mid → primary → magenta → pale core), with ordered dithering at each band
 *   edge for pixel-art texture. The core stays low so the clock above remains legible.
 * - Wisps peel off the edges and curl away; sparks shoot up the core; sparse stars
 *   twinkle in the dark around it.
 */
internal class FountainSim(
    private val cols: Int,
    private val rows: Int,
    private val colors: Colors,
    seed: Int = 7,
) {
    /** Background, then bands from darkest to brightest. */
    class Colors(val background: Int, val bands: IntArray, val star: Int)

    private val pixels = IntArray(cols * rows)
    private val random = kotlin.random.Random(seed)

    private class Mote(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Int, val band: Int)

    private val wisps = ArrayList<Mote>()
    private val sparks = ArrayList<Mote>()
    private val stars = List(STAR_COUNT) { random.nextInt(cols) to random.nextInt(rows) }

    // Per-row shape, recomputed each step.
    private val rowCenter = FloatArray(rows)
    private val rowLeft = FloatArray(rows)
    private val rowRight = FloatArray(rows)

    fun step(t: Float): IntArray {
        shapeRows(t)
        drawPillar(t)
        drawStars(t)
        moveAndDrawWisps()
        moveAndDrawSparks()
        return pixels
    }

    /** v = 0 at the bottom row, 1 at the top. */
    private fun v(row: Int) = 1f - row / (rows - 1f).coerceAtLeast(1f)

    /**
     * Half-width of the pillar (as a fraction of half the screen) at height [v]: widest
     * and heaviest at the floor, holding that breadth through the lower part, then
     * tapering as it climbs — like a bonfire.
     */
    private fun widthAt(v: Float): Float =
        TOP_WIDTH + (BASE_WIDTH - TOP_WIDTH) * (1f - smoothstep(TAPER_FROM, TAPER_TO, v))

    private fun shapeRows(t: Float) {
        for (row in 0 until rows) {
            val v = v(row)
            // Slow bulges travel upward, so the body billows.
            val bulge = 1f + 0.18f * (noise(v * 3f - t * 0.55f, 11f) - 0.5f) * 2f
            val half = widthAt(v) * bulge
            // The upper column sways a little; the base stays anchored.
            rowCenter[row] = 0.16f * v * (noise(v * 1.6f - t * 0.25f, 3f) - 0.5f) * 2f
            // Each edge ripples on its own, flicking like a flame front.
            rowLeft[row] = half * (1f + 0.3f * edgeNoise(v, t, 21f))
            rowRight[row] = half * (1f + 0.3f * edgeNoise(v, t, 37f))
        }
    }

    private fun edgeNoise(v: Float, t: Float, seed: Float): Float =
        (noise(v * 7f - t * 1.7f, seed) - 0.5f) * 2f * 0.7f +
            (noise(v * 19f - t * 3.4f, seed + 5f) - 0.5f) * 2f * 0.3f

    private fun drawPillar(t: Float) {
        val bands = colors.bands
        for (row in 0 until rows) {
            val v = v(row)
            // Brightest low down, dimming as it climbs, and gone before the clock area.
            val profile = (1f - 0.45f * v) * (1f - smoothstep(FADE_FROM, FADE_TO, v))
            val center = rowCenter[row]
            val left = rowLeft[row]
            val right = rowRight[row]
            val base = row * cols
            for (col in 0 until cols) {
                val nx = (col + 0.5f) / cols * 2f - 1f
                val dx = nx - center
                val edge = if (dx < 0f) -dx / left else dx / right
                var intensity = (1f - edge)
                if (intensity > 0f) {
                    // Long vertical streaks flowing upward through the column.
                    val streak = noise(nx * 7f, v * 3.2f - t * 2.4f)
                    intensity = intensity * (0.7f + 0.6f * streak) * profile
                }
                // The glowing pool the pillar rises from: a little wider than the base,
                // fading at its ends, so it reads as a floor rather than a full-width bar.
                if (v < POOL_HEIGHT) {
                    val reach = widthAt(0f) * 1.5f
                    val pool = (1f - kotlin.math.abs(dx) / reach) * (1f - v / POOL_HEIGHT)
                    if (pool > intensity) intensity = pool
                }
                // 2x2 ordered dither shifts every band edge into a pixel checker,
                // including the outermost one, so faint haze dissolves into the sky
                // instead of ending in a hard line.
                val dithered = intensity + BAYER[(row and 1) * 2 + (col and 1)] * 0.08f
                pixels[base + col] = if (dithered < HAZE_MIN) {
                    colors.background
                } else {
                    bands[band(dithered, bands.size)]
                }
            }
        }
    }

    private fun drawStars(t: Float) {
        val blink = (t * 2f).toInt()
        stars.forEachIndexed { i, (x, y) ->
            val index = y * cols + x
            if (pixels[index] == colors.background && hash(i, blink) > 0.35f) {
                pixels[index] = colors.star
            }
        }
    }

    private fun moveAndDrawWisps() {
        if (wisps.size < MAX_WISPS && random.nextFloat() < 0.75f) {
            // Rows count down from the top: this spawns between v = 0.08 and v = 0.62.
            val row = (rows * (0.38f + random.nextFloat() * 0.54f)).toInt().coerceIn(0, rows - 1)
            val side = if (random.nextBoolean()) 1f else -1f
            val halfCells = (if (side > 0) rowRight[row] else rowLeft[row]) * cols / 2f
            val x = cols / 2f + rowCenter[row] * cols / 2f + side * halfCells
            wisps.add(
                Mote(
                    x = x, y = row.toFloat(),
                    vx = side * (0.5f + random.nextFloat() * 0.8f),
                    vy = -(0.4f + random.nextFloat() * 0.8f),
                    life = 18 + random.nextInt(26),
                    band = 1 + random.nextInt(2),
                )
            )
        }
        val iterator = wisps.iterator()
        while (iterator.hasNext()) {
            val w = iterator.next()
            // Curl: outward speed bleeds off while the lift grows, so each wisp hooks up.
            w.x += w.vx
            w.y += w.vy
            w.vx *= 0.9f
            w.vy -= 0.06f
            w.life--
            if (w.life <= 0 || !plot(w.x, w.y, if (w.life < 8) 0 else w.band)) iterator.remove()
        }
    }

    private fun moveAndDrawSparks() {
        if (sparks.size < MAX_SPARKS && random.nextFloat() < 0.6f) {
            val row = rows - 1 - (rows * POOL_HEIGHT * random.nextFloat()).toInt()
            val spread = rowLeft[rows - 1].coerceAtMost(rowRight[rows - 1]) * 0.6f
            val x = cols / 2f + (random.nextFloat() * 2f - 1f) * spread * cols / 2f
            sparks.add(
                Mote(
                    x = x, y = row.toFloat(), vx = 0f,
                    vy = -(1.6f + random.nextFloat() * 1.8f),
                    life = 200, band = colors.bands.size - 1,
                )
            )
        }
        val iterator = sparks.iterator()
        while (iterator.hasNext()) {
            val s = iterator.next()
            val row = s.y.toInt().coerceIn(0, rows - 1)
            // Ride the column as it sways.
            s.x += (rowCenter[row] * cols / 2f + cols / 2f - s.x) * 0.02f
            s.y += s.vy
            s.life--
            // Fade out over the dim upper column so they don't cut through the clock.
            val band = if (v(row) > 0.45f) colors.bands.size - 2 else s.band
            if (s.life <= 0 || v(row) > FADE_FROM || !plot(s.x, s.y, band)) iterator.remove()
        }
    }

    /** Draws one cell; false once it has left the grid. */
    private fun plot(x: Float, y: Float, band: Int): Boolean {
        val cx = x.toInt()
        val cy = y.toInt()
        if (cx !in 0 until cols || cy !in 0 until rows) return false
        pixels[cy * cols + cx] = colors.bands[band]
        return true
    }

    companion object {
        private const val STAR_COUNT = 60
        private const val MAX_WISPS = 46
        private const val MAX_SPARKS = 22
        private const val POOL_HEIGHT = 0.035f
        private const val BASE_WIDTH = 0.92f
        private const val TOP_WIDTH = 0.48f
        private const val TAPER_FROM = 0.22f
        private const val TAPER_TO = 0.82f

        /** Below this brightness a cell is sky: the outermost band's dithered edge. */
        private const val HAZE_MIN = 0.04f

        /** The pillar fades out between these heights, leaving the clock area dark. */
        private const val FADE_FROM = 0.54f
        private const val FADE_TO = 0.8f

        private fun smoothstep(from: Float, to: Float, x: Float): Float {
            val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        /** Ordered-dither thresholds, centred on zero. */
        private val BAYER = floatArrayOf(-0.375f, 0.125f, 0.375f, -0.125f)

        /** Band thresholds: below the first is the outermost haze, above the last the core. */
        private val THRESHOLDS = floatArrayOf(0.12f, 0.3f, 0.52f, 0.78f)

        fun band(intensity: Float, bandCount: Int): Int {
            var band = 0
            for (threshold in THRESHOLDS) if (intensity > threshold) band++
            return band.coerceAtMost(bandCount - 1)
        }

        fun defaultColors() = Colors(
            background = FountainPalette.Background.toArgb(),
            bands = intArrayOf(
                FountainPalette.PurpleDeep.toArgb(),
                0xFF5428B4.toInt(),            // between deep and primary
                FountainPalette.PurplePrimary.toArgb(),
                FountainPalette.MagentaHi.toArgb(),
                0xFFE7B8FF.toInt(),            // pale lilac core
            ),
            star = 0xFF6A5A8E.toInt(),         // a muted violet so stars stay faint
        )

        /** Deterministic 0..1 hash of two ints. */
        fun hash(x: Int, y: Int): Float {
            var h = x * 374761393 + y * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            h = h xor (h ushr 16)
            return (h and 0x7fffffff) / 2147483647f
        }

        /** Smooth 2D value noise in 0..1. */
        fun noise(x: Float, y: Float): Float {
            val x0 = kotlin.math.floor(x).toInt()
            val y0 = kotlin.math.floor(y).toInt()
            val fx = x - x0
            val fy = y - y0
            val sx = fx * fx * (3f - 2f * fx)
            val sy = fy * fy * (3f - 2f * fy)
            val top = lerp(hash(x0, y0), hash(x0 + 1, y0), sx)
            val bottom = lerp(hash(x0, y0 + 1), hash(x0 + 1, y0 + 1), sx)
            return lerp(top, bottom, sy)
        }

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    }
}

package com.fountain.launcher.fountain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fountain's picture is pure Kotlin, so its shape and its cost can be checked on
 * the JVM. Colors here are stand-ins: background 0, bands 1..5, star 9.
 */
class FountainSimTest {

    private val colors = FountainSim.Colors(
        background = 0,
        bands = intArrayOf(1, 2, 3, 4, 5),
        star = 9,
    )

    // A Note 9 at default density: 1440x2960 px at 4.0 density, 4dp cells → 90x185.
    private val cols = 90
    private val rows = 185

    @Test
    fun `every pixel is the background, a band, or a star`() {
        val sim = FountainSim(cols, rows, colors)
        repeat(60) { i ->
            val pixels = sim.step(i / 20f)
            assertEquals(cols * rows, pixels.size)
            assertTrue(pixels.all { it in 0..5 || it == 9 })
        }
    }

    @Test
    fun `a pillar rises through the middle with dark sky at the top corners`() {
        val sim = FountainSim(cols, rows, colors)
        var pixels = IntArray(0)
        repeat(40) { pixels = sim.step(it / 20f) }

        val midRow = rows / 2
        val center = pixels[midRow * cols + cols / 2]
        assertTrue("the column should be lit at its middle, was $center", center in 2..5)

        val topCorner = pixels[0]
        assertTrue("the top corner should be sky, was $topCorner", topCorner == 0 || topCorner == 9)
    }

    @Test
    fun `the core stays below the clock area at the top`() {
        val sim = FountainSim(cols, rows, colors)
        repeat(100) { i ->
            val pixels = sim.step(i / 20f)
            // Top 15% of the screen holds the clock: no pale-core pixels there.
            for (row in 0 until (rows * 0.15f).toInt()) {
                for (col in 0 until cols) {
                    assertTrue(pixels[row * cols + col] != 5)
                }
            }
        }
    }

    @Test
    fun `is deterministic for the same seed and time`() {
        val a = FountainSim(cols, rows, colors, seed = 3)
        val b = FountainSim(cols, rows, colors, seed = 3)
        repeat(10) { i -> assertTrue(a.step(i / 20f).contentEquals(b.step(i / 20f))) }
    }

    @Test
    fun `a step is cheap enough for 20 fps on old phones`() {
        // Largest realistic grid: a 1440px-wide QHD phone at its lowest density (3.0).
        val sim = FountainSim(120, 247, colors)
        repeat(200) { sim.step(it / 20f) } // warm up the JIT
        val steps = 400
        val start = System.nanoTime()
        repeat(steps) { sim.step(it / 20f) }
        val perStepMs = (System.nanoTime() - start) / 1_000_000.0 / steps
        println("FountainSim: %.3f ms per step at 120x247".format(perStepMs))
        // A step must fit 20 fps (50 ms) many times over. 2 ms here leaves ~10x headroom
        // for a phone CPU several times slower than a desktop core.
        assertTrue("step took $perStepMs ms", perStepMs < 2.0)
    }
}

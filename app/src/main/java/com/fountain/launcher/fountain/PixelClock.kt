package com.fountain.launcher.fountain

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The clock, drawn as hard pixels on the same cell grid as the fountain rather than set
 * in a font. The digits are an original 5×7 design chosen for legibility at a glance:
 * the 5 is open at the bottom-left so it can never read as an 8, and 0 and 8 differ by
 * their middle bar.
 */
@Composable
fun PixelClock(
    text: String,
    modifier: Modifier = Modifier,
    pixel: Dp = 8.dp,
    color: Color = Color.White,
    shadow: Color = Color.Black.copy(alpha = 0.85f),
) {
    val glyphs = text.mapNotNull { GLYPHS[it] }
    val columns = glyphs.sumOf { it.width } + (glyphs.size - 1).coerceAtLeast(0) * GAP
    // One extra cell right and below for the drop shadow.
    val width = pixel * (columns + 1)
    val height = pixel * (ROWS + 1)

    Canvas(
        modifier
            .semantics { contentDescription = text }
            .size(width, height),
    ) {
        val cell = pixel.toPx()
        val square = Size(cell, cell)
        fun drawGlyphs(offset: Float, tint: Color) {
            var x = 0
            for (glyph in glyphs) {
                for (row in 0 until ROWS) {
                    for (col in 0 until glyph.width) {
                        if (glyph.on(col, row)) {
                            drawRect(tint, Offset((x + col) * cell + offset, row * cell + offset), square)
                        }
                    }
                }
                x += glyph.width + GAP
            }
        }
        // Hard drop shadow, half a cell down-right, keeps the time legible over any band.
        drawGlyphs(cell / 2f, shadow)
        drawGlyphs(0f, color)
    }
}

private const val ROWS = 7
private const val GAP = 1

private class Glyph(rows: List<String>) {
    val width = rows.first().length
    private val bits = rows.map { row -> row.map { it == '#' } }
    fun on(col: Int, row: Int) = bits[row][col]
}

private val GLYPHS: Map<Char, Glyph> = mapOf(
    '0' to Glyph(listOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.")),
    '1' to Glyph(listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###.")),
    '2' to Glyph(listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####")),
    '3' to Glyph(listOf("####.", "....#", "....#", ".###.", "....#", "....#", "####.")),
    '4' to Glyph(listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#.")),
    '5' to Glyph(listOf("#####", "#....", "####.", "....#", "....#", "....#", "####.")),
    '6' to Glyph(listOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###.")),
    '7' to Glyph(listOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#...")),
    '8' to Glyph(listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###.")),
    '9' to Glyph(listOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##..")),
    ':' to Glyph(listOf(".", ".", "#", ".", "#", ".", ".")),
)

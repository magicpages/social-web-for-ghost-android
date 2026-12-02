package co.magicpages.socialweb.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaliencyTest {
    private val width = 64
    private val height = 48
    private val gray = 0xFF303030.toInt()
    private val white = 0xFFFFFFFF.toInt()

    /** A plain picture with one white square whose top left corner is at ([left], [top]). */
    private fun squareOnGray(left: Int, top: Int, size: Int = 12): IntArray =
        IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if (x in left until left + size && y in top until top + size) white else gray
        }

    private fun point(pixels: IntArray): FocalPoint.At =
        salientPoint(pixels, width, height) as? FocalPoint.At ?: throw AssertionError("expected a point")

    @Test
    fun `a subject at the top left pulls the point there`() {
        val at = point(squareOnGray(left = 4, top = 4))

        assertEquals(10f / width, at.x, 0.06f)
        assertEquals(10f / height, at.y, 0.06f)
    }

    @Test
    fun `a subject at the bottom right pulls the point there`() {
        val at = point(squareOnGray(left = 46, top = 30))

        assertTrue("x was ${at.x}", at.x > 0.7f)
        assertTrue("y was ${at.y}", at.y > 0.6f)
    }

    @Test
    fun `a flat picture has no subject`() {
        assertEquals(FocalPoint.Center, salientPoint(IntArray(width * height) { gray }, width, height))
    }

    @Test
    fun `a gradient across the whole picture has no subject`() {
        val gradient = IntArray(width * height) { i ->
            val level = (i % width) * 255 / (width - 1)
            0xFF000000.toInt() or (level shl 16) or (level shl 8) or level
        }

        assertEquals(FocalPoint.Center, salientPoint(gradient, width, height))
    }

    @Test
    fun `a picture too small to look at has no subject`() {
        assertEquals(FocalPoint.Center, salientPoint(intArrayOf(white, gray), 2, 1))
    }
}

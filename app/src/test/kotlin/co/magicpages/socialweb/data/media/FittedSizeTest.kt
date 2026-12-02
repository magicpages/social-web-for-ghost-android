package co.magicpages.socialweb.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FittedSizeTest {
    @Test
    fun `a picture within the budget keeps its size`() {
        assertEquals(3840 to 2160, fittedSize(3840, 2160, 3840L * 2160))
        assertEquals(800 to 600, fittedSize(800, 600, 3840L * 2160))
    }

    @Test
    fun `a larger photo comes down to the budget at its own shape`() {
        // A 50 MP phone photo, upright.
        val (width, height) = fittedSize(6144, 8192, 3840L * 2160)

        assertTrue(width.toLong() * height <= 3840L * 2160)
        assertTrue(width.toLong() * height > 3840L * 2160 * 99 / 100)
        assertEquals(6144.0 / 8192, width.toDouble() / height, 0.001)
    }

    @Test
    fun `a picture too thin to keep its shape still stays within the budget`() {
        val budget = 3840L * 2160
        for ((width, height) in listOf(1 to 33_177_600, 33_177_600 to 1)) {
            val (fittedWidth, fittedHeight) = fittedSize(width, height, budget)
            assertTrue("$width x $height", fittedWidth >= 1 && fittedHeight >= 1)
            assertTrue("$width x $height", fittedWidth.toLong() * fittedHeight <= budget)
        }
    }

    @Test
    fun `an upload comes down to 2000 pixels on its long side`() {
        val budget = 2000L * 2000
        // A 12 MP phone photo, either way up, lands on 2000 exactly.
        assertEquals(2000 to 1500, fittedSize(4000, 3000, budget, 2000))
        assertEquals(1500 to 2000, fittedSize(3000, 4000, budget, 2000))
        // Already within the edge: untouched.
        assertEquals(2000 to 1000, fittedSize(2000, 1000, budget, 2000))
        assertEquals(1200 to 800, fittedSize(1200, 800, budget, 2000))
    }

    @Test
    fun `a panorama is held to the edge and not shrunk to the area budget`() {
        val (width, height) = fittedSize(12_000, 1_000, 2000L * 2000, 2000)

        assertEquals(2000 to 166, width to height)
    }

    @Test
    fun `a very thin upload keeps at least a pixel on its short side`() {
        assertEquals(2000 to 1, fittedSize(40_000, 1, 2000L * 2000, 2000))
    }
}

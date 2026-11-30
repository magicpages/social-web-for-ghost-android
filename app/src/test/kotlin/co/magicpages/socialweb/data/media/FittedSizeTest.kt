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
}

package co.magicpages.socialweb.ui.media

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class CropAlignmentTest {
    @Test
    fun `a focus in the middle keeps the image centered`() {
        // A 300 long image in a 100 long frame sticks out by 100 on each side.
        assertEquals(-100, focusedOffset(content = 300, frame = 100, focus = 0.5f))
    }

    @Test
    fun `a focus near an edge goes as near the middle as the edge allows`() {
        // Centering it would need the image to start past the frame's start: it starts at it.
        assertEquals(0, focusedOffset(content = 300, frame = 100, focus = 0.1f))
        assertEquals(-200, focusedOffset(content = 300, frame = 100, focus = 0.95f))
    }

    @Test
    fun `a focus between puts that point under the frame's middle`() {
        // 0.4 * 300 = 120 into the image; the frame's middle is 50 in.
        assertEquals(-70, focusedOffset(content = 300, frame = 100, focus = 0.4f))
    }

    @Test
    fun `the axis that is not cropped stays centered`() {
        assertEquals(0, focusedOffset(content = 100, frame = 100, focus = 0.9f))
        assertEquals(10, focusedOffset(content = 80, frame = 100, focus = 0.9f))
    }

    @Test
    fun `the alignment places both axes from the sizes layout gives it`() {
        val alignment = FocalAlignment(x = 0.4f, y = 0.9f)

        // A 400 x 100 image filling a 160 x 100 frame: only x is cropped.
        val offset = alignment.align(IntSize(400, 100), IntSize(160, 100), LayoutDirection.Ltr)

        assertEquals(IntOffset(-80, 0), offset)
    }
}

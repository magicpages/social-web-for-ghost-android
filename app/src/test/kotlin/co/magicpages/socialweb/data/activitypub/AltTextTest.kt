package co.magicpages.socialweb.data.activitypub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AltTextTest {
    private val thumbsUp = "\uD83D\uDC4D\uD83C\uDFFD" // one emoji: two code points, four chars
    private val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" // one emoji: five code points, eight chars
    private val accented = "e\u0301" // one letter: two code points

    @Test
    fun limitIs1500() {
        assertEquals(1500, AltText.MaxLength)
    }

    @Test
    fun countsWhatAPersonSeesAsOne() {
        assertEquals(0, AltText.length(""))
        assertEquals(5, AltText.length("hello"))
        assertEquals(1, AltText.length(thumbsUp))
        assertEquals(1, AltText.length(family))
        assertEquals(1, AltText.length(accented))
        assertEquals(3, AltText.length("a$thumbsUp$accented"))
    }

    @Test
    fun counterShowsFromHundredLeft() {
        assertFalse(AltText.showsCounter("a".repeat(1399)))
        assertTrue(AltText.showsCounter("a".repeat(1400)))
        assertEquals(100, AltText.left("a".repeat(1400)))
        assertEquals(0, AltText.left("a".repeat(1500)))
    }

    @Test
    fun emojiCountAsOneTowardsTheCounter() {
        // 1400 characters, though 2800 chars: the counter is on, and well under the limit.
        val text = thumbsUp.repeat(1400)
        assertEquals(100, AltText.left(text))
        assertEquals(text, AltText.clamp(text))
    }

    @Test
    fun clampKeepsTextThatFits() {
        val text = "a".repeat(1500)
        assertEquals(text, AltText.clamp(text))
        assertEquals("", AltText.clamp(""))
    }

    @Test
    fun clampCutsAtTheLimit() {
        assertEquals("a".repeat(1500), AltText.clamp("a".repeat(1600)))
        assertEquals("abc", AltText.clamp("abcdef", limit = 3))
    }

    @Test
    fun clampNeverCutsInsideACharacter() {
        assertEquals("a$thumbsUp", AltText.clamp("a${thumbsUp}b", limit = 2))
        assertEquals("a$family", AltText.clamp("a${family}bc", limit = 2))
        assertEquals("a$accented", AltText.clamp("a${accented}bc", limit = 2))
        assertEquals(1500, AltText.length(AltText.clamp(thumbsUp.repeat(2000))))
    }
}

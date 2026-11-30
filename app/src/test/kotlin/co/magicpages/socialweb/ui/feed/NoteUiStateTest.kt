package co.magicpages.socialweb.ui.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteUiStateTest {
    @Test
    fun `a note that is still its seed can be closed without asking`() {
        val seed = "\n\nhttps://example.com/a"

        assertFalse(NoteUiState(text = seed, seedText = seed).hasDraft)
        assertFalse(NoteUiState().hasDraft)
    }

    @Test
    fun `words added to the seed are a draft`() {
        val seed = "\n\nhttps://example.com/a"

        assertTrue(NoteUiState(text = "Worth reading$seed", seedText = seed).hasDraft)
    }

    @Test
    fun `a note with words can be sent, one without can't`() {
        assertTrue(NoteUiState(text = "Hello").canSend)
        assertFalse(NoteUiState(text = "  \n").canSend)
    }

    @Test
    fun `a note waits for its quote card to be drawn before it is sent`() {
        val picked = NoteAttachment.Picked("content://media/1")

        assertFalse(NoteUiState(text = "Hello", attachments = listOf(picked, NoteAttachment.Rendering)).canSend)
    }

    @Test
    fun `images go after the ones there, and those past the limit are left out`() {
        assertEquals(listOf("a", "b", "c") to false, withAdded(listOf("a"), listOf("b", "c"), limit = 4))
        assertEquals(listOf("a", "b", "c", "d") to true, withAdded(listOf("a", "b"), listOf("c", "d", "e"), limit = 4))
        assertEquals(listOf("a", "b", "c", "d") to true, withAdded(listOf("a", "b", "c", "d"), listOf("e"), limit = 4))
    }

    @Test
    fun `with room for one image, a new one takes the old one's place`() {
        assertEquals(listOf("b") to false, withAdded(listOf("a"), listOf("b"), limit = 1))
        assertEquals(listOf("b") to true, withAdded(emptyList(), listOf("b", "c"), limit = 1))
    }
}

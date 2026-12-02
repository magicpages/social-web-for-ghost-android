package co.magicpages.socialweb.data.fediverse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HashtagPinsTest {
    private val cats = HashtagPin("Cats", "mastodon.social")
    private val dogs = HashtagPin("dogs", "fosstodon.org")
    private val birds = HashtagPin("birds", "mastodon.social")

    @Test
    fun `pins go after the others`() {
        assertEquals(listOf(cats, dogs, birds), emptyList<HashtagPin>().pinned(cats).pinned(dogs).pinned(birds))
    }

    @Test
    fun `the same tag in another case on the same server is one pin`() {
        val pins = listOf(cats, dogs).pinned(HashtagPin("CATS", "Mastodon.Social"))
        // The first spelling and its place stay.
        assertEquals(listOf(cats, dogs), pins)
        assertTrue(pins.isPinned(HashtagPin("cats", "mastodon.social")))
    }

    @Test
    fun `the same tag on another server is another pin`() {
        assertEquals(listOf(cats, HashtagPin("Cats", "c.im")), listOf(cats).pinned(HashtagPin("Cats", "c.im")))
    }

    @Test
    fun `unpinning ignores case and leaves the order`() {
        assertEquals(listOf(cats, birds), listOf(cats, dogs, birds).unpinned(HashtagPin("DOGS", "FOSSTODON.ORG")))
        assertFalse(listOf(cats).unpinned(cats).isPinned(cats))
    }

    @Test
    fun `moving a pin shifts the ones between`() {
        val pins = listOf(cats, dogs, birds)
        assertEquals(listOf(dogs, birds, cats), pins.moved(0, 2))
        assertEquals(listOf(birds, cats, dogs), pins.moved(2, 0))
        assertEquals(pins, pins.moved(1, 1))
        assertEquals(pins, pins.moved(1, 3))
        assertEquals(pins, pins.moved(-1, 0))
    }

    @Test
    fun `a pin is made from a tag with or without its hash and a server in any case`() {
        assertEquals(HashtagPin("Cats", "mastodon.social"), hashtagPinOf("#Cats", " Mastodon.Social "))
        assertEquals(HashtagPin("Cats", "mastodon.social"), hashtagPinOf("Cats", "mastodon.social"))
        assertNull(hashtagPinOf("#", "mastodon.social"))
        assertNull(hashtagPinOf("cats", " "))
    }

    @Test
    fun `stored pins read back in order, with their spelling`() {
        val pins = listOf(cats, dogs, HashtagPin("日本", "mstdn.jp"))
        assertEquals(pins, decodeHashtagPins(encodeHashtagPins(pins)))
    }

    @Test
    fun `reading skips broken lines and repeats`() {
        val stored = "mastodon.social\tCats\n\nnonsense\nMASTODON.social\tcats\na\tb\tc\nfosstodon.org\tdogs"
        assertEquals(listOf(cats, dogs), decodeHashtagPins(stored))
        assertEquals(emptyList<HashtagPin>(), decodeHashtagPins(null))
        assertEquals("", encodeHashtagPins(emptyList()))
    }

    @Test
    fun `a timeline cursor keeps the server the page came from`() {
        assertEquals(TagCursor("mastodon.social", "1234"), parseTagCursor(tagCursor("mastodon.social", "1234")))
        assertNull(parseTagCursor("1234"))
        assertNull(parseTagCursor("mastodon.social "))
    }
}

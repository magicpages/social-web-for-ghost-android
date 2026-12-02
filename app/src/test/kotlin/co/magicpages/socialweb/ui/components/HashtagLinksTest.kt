package co.magicpages.socialweb.ui.components

import co.magicpages.socialweb.data.fediverse.HashtagPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HashtagLinksTest {
    @Test
    fun `reads Mastodon and Pixelfed hashtag pages`() {
        assertEquals("caturday", HashtagLinks.tagOf("https://mastodon.social/tags/caturday"))
        assertEquals("photography", HashtagLinks.tagOf("https://pixelfed.social/discover/tags/photography?src=hash"))
        assertEquals("Fotografie", HashtagLinks.tagOf("https://chaos.social/tags/Fotografie/"))
    }

    @Test
    fun `decodes names that aren't ASCII`() {
        assertEquals("日本", HashtagLinks.tagOf("https://mstdn.jp/tags/%E6%97%A5%E6%9C%AC"))
    }

    @Test
    fun `leaves other links alone`() {
        // A Ghost blog's tag page is a website, not a fediverse hashtag.
        assertNull(HashtagLinks.tagOf("https://blog.example.com/tag/news/"))
        assertNull(HashtagLinks.tagOf("https://example.com/tags/a/b"))
        assertNull(HashtagLinks.tagOf("https://example.com/articles/tags"))
        assertNull(HashtagLinks.tagOf("mailto:me@example.com"))
        assertNull(HashtagLinks.tagOf("not a link"))
    }

    @Test
    fun `an in-app link names the tag and the server its page was on`() {
        val link = HashtagLinks.create("日本", "https://Mstdn.jp/tags/%E6%97%A5%E6%9C%AC")
        assertEquals(HashtagPin("日本", "mstdn.jp"), HashtagLinks.parse(link))
    }

    @Test
    fun `other links are not hashtag links`() {
        assertNull(HashtagLinks.parse("https://mastodon.social/tags/caturday"))
        assertNull(HashtagLinks.parse("socialweb://profile/%40a%40b.c"))
        assertNull(HashtagLinks.parse("socialweb://tag/cats"))
    }
}

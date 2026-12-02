package co.magicpages.socialweb.data.ghost

import co.magicpages.socialweb.data.activitypub.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FediverseProfileLinkTest {
    @Test
    fun `profile addresses of the common servers are recognised`() {
        assertTrue(FediverseProfileLink.isLikelyProfile("https://mastodon.social/@kornel"))
        assertTrue(FediverseProfileLink.isLikelyProfile("https://mastodon.social/@alice@example.com"))
        assertTrue(FediverseProfileLink.isLikelyProfile("https://mastodon.social/users/kornel"))
        assertTrue(FediverseProfileLink.isLikelyProfile("https://lemmy.world/u/alice"))
        assertTrue(FediverseProfileLink.isLikelyProfile("http://mastodon.social/@kornel?ref=x"))
    }

    @Test
    fun `posts, articles and other pages are not profiles`() {
        assertFalse(FediverseProfileLink.isLikelyProfile("https://mastodon.social/@kornel/117625790631441803"))
        assertFalse(FediverseProfileLink.isLikelyProfile("https://example.com/2026/11/some-article/"))
        assertFalse(FediverseProfileLink.isLikelyProfile("https://example.com/about"))
        assertFalse(FediverseProfileLink.isLikelyProfile("https://example.com/@"))
        assertFalse(FediverseProfileLink.isLikelyProfile("https://example.com/users"))
        assertFalse(FediverseProfileLink.isLikelyProfile("mailto:alice@example.com"))
    }

    @Test
    fun `a page names its handle outright`() {
        assertEquals("@kornel@mastodon.social", FediverseProfileLink.statedHandle("https://Mastodon.social/@kornel"))
        assertEquals("@alice@example.com", FediverseProfileLink.statedHandle("https://mastodon.social/@alice@example.com/"))
        assertNull(FediverseProfileLink.statedHandle("https://mastodon.social/users/kornel"))
        assertNull(FediverseProfileLink.statedHandle("https://example.com/"))
    }

    @Test
    fun `handles are guessed from the name the address ends with`() {
        assertEquals(listOf("@dansup@pixelfed.social"), FediverseProfileLink.guessedHandles("https://pixelfed.social/dansup"))
        assertEquals(listOf("@kornel@mastodon.social"), FediverseProfileLink.guessedHandles("https://mastodon.social/users/kornel"))
        assertEquals(listOf("@alice@lemmy.world"), FediverseProfileLink.guessedHandles("https://lemmy.world/u/alice"))
        assertTrue(FediverseProfileLink.guessedHandles("https://example.com/").isEmpty())
        assertTrue(FediverseProfileLink.guessedHandles("https://example.com/2026/11/post").isEmpty())
        assertTrue(FediverseProfileLink.guessedHandles("https://mastodon.social/@kornel").isEmpty())
    }

    @Test
    fun `mention links read a handle off the address without a lookup`() {
        assertEquals("@kornel@mastodon.social", FediverseProfileLink.readableHandle("https://mastodon.social/@kornel"))
        assertEquals("@kornel@mastodon.social", FediverseProfileLink.readableHandle("https://mastodon.social/users/kornel"))
        assertEquals("@alice@lemmy.world", FediverseProfileLink.readableHandle("https://lemmy.world/u/alice"))
        // A single name could be anything on other servers: only the service can say.
        assertNull(FediverseProfileLink.readableHandle("https://pixelfed.social/dansup"))
    }

    @Test
    fun `an account's page is its URL or ActivityPub id, whatever the scheme, case or trailing slash`() {
        val kornel = Profile(
            id = "1",
            apId = "https://mastodon.social/users/kornel",
            handle = "@kornel@mastodon.social",
            url = "https://mastodon.social/@kornel",
        )
        assertTrue(FediverseProfileLink.isPage("https://mastodon.social/@Kornel/", kornel))
        assertTrue(FediverseProfileLink.isPage("http://www.mastodon.social/users/kornel?x=1#top", kornel))
        assertFalse(FediverseProfileLink.isPage("https://mastodon.social/@gargron", kornel))
        assertFalse(FediverseProfileLink.isPage("https://mastodon.social/", kornel))
    }

    @Test
    fun `an account without an ActivityPub id is not every page`() {
        val bare = Profile(id = "1", handle = "@a@b.example", url = null)
        assertFalse(FediverseProfileLink.isPage("https://b.example/", bare))
    }

    @Test
    fun `the own handle matches in any spelling`() {
        assertTrue(FediverseProfileLink.isOwnHandle("@index@example.com", "@index@example.com"))
        assertTrue(FediverseProfileLink.isOwnHandle("Index@Example.com", "@index@example.com"))
        assertFalse(FediverseProfileLink.isOwnHandle("@other@example.com", "@index@example.com"))
        // `me` is the own profile already, and is not a handle to compare.
        assertFalse(FediverseProfileLink.isOwnHandle("me", "me"))
        assertFalse(FediverseProfileLink.isOwnHandle("@index@example.com", null))
    }
}

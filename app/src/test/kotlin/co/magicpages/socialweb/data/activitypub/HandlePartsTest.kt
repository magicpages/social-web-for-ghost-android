package co.magicpages.socialweb.data.activitypub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandlePartsTest {
    private fun author(handle: String, followed: Boolean = false) = Author(id = handle, handle = handle, followedByMe = followed)

    @Test
    fun `only a missing or unknown domain asks for a lookup`() {
        assertEquals("tag-ghost", HandleParts.parse("@tag-ghost@unknown")?.usernameIfDomainUnknown)
        assertEquals("tag-ghost", HandleParts.parse("tag-ghost@")?.usernameIfDomainUnknown)
        assertNull(HandleParts.parse("@index@example.com")?.usernameIfDomainUnknown)
        assertNull(HandleParts.parse("@unknown@unknown")?.usernameIfDomainUnknown)
        assertNull(HandleParts.parse("me"))
    }

    @Test
    fun `a search result of another account with a similar name is not taken`() {
        val results = listOf(author("@tag-ghosts@social.example", followed = true), author("@tag-ghost@relay.fedi.buzz"))
        assertEquals("@tag-ghost@relay.fedi.buzz", pickResolvedHandle("tag-ghost", results))
    }

    @Test
    fun `a followed account wins over others with the name`() {
        val results = listOf(author("@tag-ghost@relay.example"), author("@tag-ghost@relay.fedi.buzz", followed = true))
        assertEquals("@tag-ghost@relay.fedi.buzz", pickResolvedHandle("tag-ghost", results))
    }

    @Test
    fun `several accounts with the name and none followed stay unresolved`() {
        val results = listOf(author("@tag-ghost@a.example"), author("@tag-ghost@b.example"))
        assertNull(pickResolvedHandle("tag-ghost", results))
    }

    @Test
    fun `results that are unknown themselves do not count`() {
        assertNull(pickResolvedHandle("tag-ghost", listOf(author("@tag-ghost@unknown"))))
    }
}

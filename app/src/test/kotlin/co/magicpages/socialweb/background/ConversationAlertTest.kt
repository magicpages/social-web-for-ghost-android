package co.magicpages.socialweb.background

import co.magicpages.socialweb.data.account.Credential
import co.magicpages.socialweb.data.account.GhostSite
import co.magicpages.socialweb.data.account.Profile
import co.magicpages.socialweb.data.account.StoredAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationAlertTest {
    private fun account(handle: String = "@index@example.com", avatar: String? = null, icon: String? = null) = StoredAccount(
        site = GhostSite(
            title = "Example",
            siteUrl = "https://example.com/",
            adminApiUrl = "https://example.com/ghost/api/admin/",
            version = "6.10",
            iconUrl = icon,
        ),
        credential = Credential.StaffToken("id:secret"),
        profile = Profile(name = "Example", handle = handle, avatarUrl = avatar),
    )

    @Test
    fun `a single account keeps the app icon and two or more show the site`() {
        assertFalse(ConversationAlert.showsSite(0))
        assertFalse(ConversationAlert.showsSite(1))
        assertTrue(ConversationAlert.showsSite(2))
        assertTrue(ConversationAlert.showsSite(5))
    }

    @Test
    fun `the profile picture wins over the site icon`() {
        val both = account(avatar = "https://example.com/me.png", icon = "https://example.com/icon.png")
        assertEquals("https://example.com/me.png", ConversationAlert.avatarUrl(both))
    }

    @Test
    fun `a missing or blank profile picture falls back to the site icon`() {
        assertEquals("https://example.com/icon.png", ConversationAlert.avatarUrl(account(icon = "https://example.com/icon.png")))
        assertEquals("https://example.com/icon.png", ConversationAlert.avatarUrl(account(avatar = "", icon = "https://example.com/icon.png")))
    }

    @Test
    fun `no picture at all means a plain alert`() {
        assertNull(ConversationAlert.avatarUrl(account()))
    }

    @Test
    fun `each account has its own stable conversation`() {
        val a = ConversationAlert.shortcutId("https://a.example/@index@a.example")
        val b = ConversationAlert.shortcutId("https://b.example/@index@b.example")
        assertNotEquals(a, b)
        assertEquals(a, ConversationAlert.shortcutId("https://a.example/@index@a.example"))
    }
}

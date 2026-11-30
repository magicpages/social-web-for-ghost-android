package co.magicpages.socialweb.ui.posts

import co.magicpages.socialweb.data.activitypub.Author
import co.magicpages.socialweb.data.activitypub.Post
import co.magicpages.socialweb.data.activitypub.ReplyParent
import co.magicpages.socialweb.data.activitypub.ReplyParentAuthor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyContextTest {
    private val ann = Author(id = "https://a.example/users/ann", handle = "@ann@a.example", name = "Ann")

    private fun reply(parentAuthor: ReplyParentAuthor?) =
        Post(id = "https://a.example/notes/2", author = ann, inReplyTo = ReplyParent("https://b.example/notes/1", author = parentAuthor))

    @Test
    fun `a reply to someone else names them, with what opens their profile`() {
        val context = reply(ReplyParentAuthor("@bob@b.example", "Bob", "https://b.example/@bob")).replyContext()

        val bob = (context as ReplyContext.To).author
        assertEquals("@bob@b.example", bob.handle)
        assertEquals("Bob", bob.name)
        assertEquals("https://b.example/@bob", bob.url)
    }

    @Test
    fun `a reply to the replier's own post continues their thread, however the handle is spelled`() {
        assertEquals(ReplyContext.OwnThread, reply(ReplyParentAuthor("@Ann@A.example")).replyContext())
    }

    @Test
    fun `a reply to a post whose author isn't known says it replies to a post`() {
        assertEquals(ReplyContext.UnknownPost, reply(parentAuthor = null).replyContext())
        assertEquals(ReplyContext.UnknownPost, replyContext(ann, parent = null))
    }

    @Test
    fun `a post the service says nothing about answers nothing`() {
        assertNull(Post(id = "https://a.example/notes/2", author = ann).replyContext())
    }
}

package co.magicpages.socialweb.data.settings

import co.magicpages.socialweb.data.activitypub.Topic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicChoiceTest {
    private fun topics(vararg slugs: String) = slugs.map { Topic(it, it.replaceFirstChar(Char::uppercase)) }

    private fun List<Topic>.slugs() = map { it.slug }

    @Test
    fun `without a choice the service's order stands`() {
        assertEquals(listOf("top", "art", "tech"), topics("top", "art", "tech").arranged(TopicChoice()).slugs())
    }

    @Test
    fun `chosen topics come first, in the order chosen`() {
        val choice = TopicChoice(order = listOf("tech", "top", "art"))
        assertEquals(listOf("tech", "top", "art"), topics("top", "art", "tech").arranged(choice).slugs())
    }

    @Test
    fun `a topic the service added shows after the chosen ones`() {
        val choice = TopicChoice(order = listOf("tech", "art"))
        assertEquals(listOf("tech", "art", "top", "news"), topics("top", "art", "news", "tech").arranged(choice).slugs())
    }

    @Test
    fun `a topic the service dropped is gone from the order`() {
        val choice = TopicChoice(order = listOf("tech", "gone", "art"))
        assertEquals(listOf("tech", "art"), topics("art", "tech").arranged(choice).slugs())
    }

    @Test
    fun `a slug repeated in the stored order or the service's list shows once`() {
        val choice = TopicChoice(order = listOf("art", "art", "tech"))
        assertEquals(listOf("art", "tech", "top"), topics("top", "art", "art", "tech").arranged(choice).slugs())
    }

    @Test
    fun `hidden topics are arranged but not visible`() {
        val choice = TopicChoice(order = listOf("tech", "art"), hidden = setOf("tech", "gone"))
        val all = topics("top", "art", "tech")
        assertEquals(listOf("tech", "art", "top"), all.arranged(choice).slugs())
        assertEquals(listOf("art", "top"), all.visible(choice).slugs())
    }

    @Test
    fun `hiding every topic leaves none`() {
        assertTrue(topics("art", "tech").visible(TopicChoice(hidden = setOf("art", "tech"))).isEmpty())
    }

    @Test
    fun `only an empty choice is the default`() {
        assertTrue(TopicChoice().isDefault)
        assertFalse(TopicChoice(order = listOf("art")).isDefault)
        assertFalse(TopicChoice(hidden = setOf("art")).isDefault)
    }

    @Test
    fun `a site is its host and path in lower case`() {
        assertEquals("example.com", topicSiteKey("https://Example.com/"))
        assertEquals("example.com", topicSiteKey(" https://example.com "))
        assertEquals("example.com/blog", topicSiteKey("https://EXAMPLE.com/Blog/"))
        assertEquals("not a url", topicSiteKey("Not A Url/"))
    }
}

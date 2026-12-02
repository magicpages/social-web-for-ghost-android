package co.magicpages.socialweb.ui.posts

import co.magicpages.socialweb.data.activitypub.GhostAuthor
import org.junit.Assert.assertEquals
import org.junit.Test

class ArticleBylineTest {
    private fun writers(vararg names: String) = names.map { GhostAuthor(it) }
    private fun bylineNames(writers: List<GhostAuthor>, authorName: String) = bylineWriters(writers, authorName).map { it.name }

    @Test
    fun `no writers show no byline`() {
        assertEquals(emptyList<String>(), bylineNames(emptyList(), "Site"))
    }

    @Test
    fun `a lone writer named like the author adds nothing`() {
        assertEquals(emptyList<String>(), bylineNames(writers("Site"), "Site"))
        assertEquals(emptyList<String>(), bylineNames(writers(" site "), "Site"))
    }

    @Test
    fun `a lone writer with another name is shown`() {
        assertEquals(listOf("Ana"), bylineNames(writers("Ana"), "Site"))
    }

    @Test
    fun `several writers are shown in order, without one named like the author`() {
        assertEquals(listOf("Ana", "Ben"), bylineNames(writers("Ana", "Ben"), "Site"))
        assertEquals(listOf("Ben"), bylineNames(writers("Site", "Ben"), "Site"))
    }

    @Test
    fun `names match ignoring accents and spacing`() {
        assertEquals(listOf("Ayşe Yılmaz"), bylineNames(writers("Synaps  Media ", "synaps media", "Ayşe Yılmaz"), "Synaps Media"))
        assertEquals(emptyList<String>(), bylineNames(writers("Café Bülten"), "cafe bulten"))
        assertEquals(2, bylineNames(writers("Ana", "Ben"), " ").size)
    }

    @Test
    fun `repeated and blank names collapse`() {
        assertEquals(listOf("Ana"), bylineNames(writers("Ana", "ana", " "), "Site"))
        assertEquals(emptyList<String>(), bylineNames(writers("Site", "SITE"), "Site"))
    }
}

package co.magicpages.socialweb.ui.posts

import androidx.compose.ui.text.AnnotatedString
import co.magicpages.socialweb.data.activitypub.Attachment
import co.magicpages.socialweb.data.activitypub.Author
import co.magicpages.socialweb.data.activitypub.Post
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLoadsTest {
    private val author = Author(id = "a", handle = "@a@example.com")

    private fun item(
        attachments: List<Attachment> = emptyList(),
        quoteUrl: String? = null,
        previewUrl: String? = null,
        contentWarning: String? = null,
        type: Int = Post.TYPE_NOTE,
        featureImageUrl: String? = null,
    ) = FeedItem(
        post = Post(
            id = "p",
            type = type,
            attachments = attachments,
            author = author,
            contentWarning = contentWarning,
            featureImageUrl = featureImageUrl,
        ),
        content = AnnotatedString(""),
        publishedAtMillis = null,
        quoteUrl = quoteUrl,
        previewUrl = previewUrl,
    )

    private fun image(n: Int) = Attachment(type = "Image", url = "https://example.com/$n.jpg")

    @Test
    fun `a grid is loaded up to the four images it shows`() {
        val loads = item(attachments = (1..6).map(::image)).mediaLoads()

        // Several images share a grid, so each is cropped.
        assertEquals((1..4).map { MediaLoad.Image("https://example.com/$it.jpg", cropped = true) }, loads)
    }

    @Test
    fun `a single image shows whole, so it is not cropped`() {
        assertEquals(listOf(MediaLoad.Image("https://example.com/1.jpg", cropped = false)), item(attachments = listOf(image(1))).mediaLoads())
    }

    @Test
    fun `a video with a poster loads the poster, one without loads its first frame`() {
        val withPoster = Attachment(type = "Video", mediaType = "video/mp4", url = "https://example.com/a.mp4", posterUrl = "https://example.com/a.jpg")
        val bare = Attachment(type = "Video", mediaType = "video/mp4", url = "https://example.com/b.mp4")
        val playlist = Attachment(type = "Video", mediaType = "application/x-mpegURL", url = "https://example.com/c.m3u8")

        assertEquals(
            listOf(MediaLoad.Image("https://example.com/a.jpg"), MediaLoad.VideoFrame("https://example.com/b.mp4")),
            item(attachments = listOf(withPoster, bare, playlist)).mediaLoads(),
        )
    }

    @Test
    fun `a quote is loaded instead of a link card`() {
        assertEquals(
            listOf(MediaLoad.Quote("https://example.com/q")),
            item(quoteUrl = "https://example.com/q", previewUrl = "https://example.com/l").mediaLoads(),
        )
        assertEquals(listOf(MediaLoad.LinkPage("https://example.com/l")), item(previewUrl = "https://example.com/l").mediaLoads())
    }

    @Test
    fun `media behind a content warning is left alone`() {
        assertEquals(emptyList<MediaLoad>(), item(attachments = listOf(image(1)), contentWarning = "Spoilers").mediaLoads())
    }

    @Test
    fun `an article loads its cover`() {
        assertEquals(
            listOf(MediaLoad.Image("https://example.com/cover.jpg", cropped = true)),
            item(type = Post.TYPE_ARTICLE, featureImageUrl = "https://example.com/cover.jpg").mediaLoads(),
        )
    }

    @Test
    fun `a quoted post shows its pictures but no cover, link card or nested quote`() {
        assertEquals(
            listOf(MediaLoad.Image("https://example.com/1.jpg")),
            item(attachments = listOf(image(1)), quoteUrl = "https://example.com/q", previewUrl = "https://example.com/l").mediaLoads(quoted = true),
        )
        assertEquals(
            emptyList<MediaLoad>(),
            item(type = Post.TYPE_ARTICLE, featureImageUrl = "https://example.com/cover.jpg").mediaLoads(quoted = true),
        )
    }
}

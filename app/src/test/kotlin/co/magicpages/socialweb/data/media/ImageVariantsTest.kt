package co.magicpages.socialweb.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageVariantsTest {
    private fun source(url: String, size: Int) = ImageVariants.source(url, size)

    @Test
    fun `mastodon attachments shown small load the small copy`() {
        val original = "https://files.mastodon.social/media_attachments/files/117/689/506/158/007/451/original/b0b8e22d49462e22.png"
        assertEquals(original.replace("/original/", "/small/"), source(original, 640))
        // Larger, the original.
        assertEquals(original, source(original, 1600))
    }

    @Test
    fun `other servers' mastodon media, cached media and prefixed paths get the small copy too`() {
        for (url in listOf(
            "https://files.mastodon.social/cache/media_attachments/files/117/695/811/524/805/516/original/67db5b27c44c23be.jpg",
            "https://ec.social-network.europa.eu/system/media_attachments/files/117/676/130/169/323/195/original/16f011ebb4cab101.png",
        )) {
            assertEquals(url.replace("/original/", "/small/"), source(url, 640))
        }
    }

    @Test
    fun `the query and fragment of a mastodon address are kept`() {
        val url = "https://m.example/media_attachments/files/1/2/3/original/a.jpg?x=1#top"
        assertEquals("https://m.example/media_attachments/files/1/2/3/small/a.jpg?x=1#top", source(url, 640))
    }

    @Test
    fun `addresses that only look like mastodon stay as they are`() {
        for (url in listOf(
            // GIFs (the small copy is a still), avatars and headers, other servers.
            "https://files.mastodon.social/media_attachments/files/117/1/original/a.gif",
            "https://files.mastodon.social/accounts/avatars/000/000/001/original/a.png",
            "https://scamper.community/system/accounts/headers/117/021/original/feb7.png",
            "https://pixelfed.social/storage/m/_v2/1/original/a.jpg",
            "https://storage.googleapis.com/prd-activitypub/images%2Fcbb9%2F7783.webp",
            "not a url",
            "ftp://files.example/media_attachments/files/1/2/3/original/a.jpg",
        )) {
            assertEquals(url, source(url, 640))
        }
    }

    @Test
    fun `ghost site images load resized`() {
        val pro = "https://storage.ghost.io/c/9a/00/9a00467e/content/images/2026/11/Selanik_Fayn.png"
        assertEquals(
            "https://storage.ghost.io/c/9a/00/9a00467e/content/images/size/w1600/format/webp/2026/11/Selanik_Fayn.png",
            source(pro, 1600),
        )
        // The smallest width that's large enough; JPEGs and WebPs keep their format.
        assertEquals(
            "https://example.com/content/images/size/w600/2026/11/cover.jpg",
            source("https://example.com/content/images/2026/11/cover.jpg", 512),
        )
        assertEquals(
            "https://example.com/blog/content/images/size/w1000/2026/11/cover.webp",
            source("https://example.com/blog/content/images/2026/11/cover.webp", 1000),
        )
        assertEquals(
            "https://example.com/content/images/size/w2400/2026/11/cover.jpg",
            source("https://example.com/content/images/2026/11/cover.jpg", 2400),
        )
        // A grid tile (640) takes the 1000 px copy of a Ghost image: there is no smaller one that fits.
        assertEquals(
            "https://example.com/content/images/size/w1000/2026/11/cover.jpg",
            source("https://example.com/content/images/2026/11/cover.jpg", 640),
        )
        // Full screen: the original.
        assertEquals(
            "https://example.com/content/images/2026/11/cover.jpg",
            source("https://example.com/content/images/2026/11/cover.jpg", 3000),
        )
    }

    @Test
    fun `other ghost images stay as they are`() {
        for (url in listOf(
            // Already sized, posted with a note, animated, vector, not an upload.
            "https://example.com/content/images/size/w1200/2026/11/cover.jpg",
            "https://ap.example.com/content/images/activitypub/images/4dc5/29cb.png",
            "https://example.com/content/images/2026/11/funny.gif",
            "https://example.com/content/images/2026/11/logo.svg",
            "https://example.com/content/images/icon.png",
            "https://example.com/images/2026/11/cover.jpg",
        )) {
            assertEquals(url, source(url, 1600))
        }
    }

    @Test
    fun `rows ask for the size they show`() {
        // A grid and a saving device both load the small copies; covers always load the full size.
        assertEquals(1600, ImageVariants.pixelSize(ImageRole.Single, saving = false))
        assertEquals(640, ImageVariants.pixelSize(ImageRole.Single, saving = true))
        assertEquals(640, ImageVariants.pixelSize(ImageRole.Grid, saving = false))
        assertEquals(1600, ImageVariants.pixelSize(ImageRole.Cover, saving = true))
    }
}

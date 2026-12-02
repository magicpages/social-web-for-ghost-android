package co.magicpages.socialweb.data.media

import java.net.URI
import java.net.URISyntaxException

/** How a row shows an image, which decides how large a copy it needs. */
enum class ImageRole {
    /** A note's only image, shown whole in its own shape. */
    Single,

    /** One of several images sharing a grid. */
    Grid,

    /** An article's cover. */
    Cover,
}

/**
 * Smaller copies of remote images that their servers make themselves, so an image shown small
 * needn't be downloaded at its full size:
 *
 * - Mastodon keeps each image attachment's original and a "small" copy of at most 230,400 pixels
 *   (640x360 at 16:9, 480x480 square), at the same address with `small` in place of `original`.
 *   Neither the social web service nor ActivityPub passes the small copy's address on, so it is
 *   worked out here.
 * - Ghost resizes the images uploaded to a site (`/content/images/2026/11/cover.png`, articles'
 *   covers and the images in them) at `/content/images/size/w1600/...`, and can convert them
 *   (`/format/webp/`). A self-hosted site only makes the widths it is set up for ([GHOST_WIDTHS]
 *   by default) and redirects to the original for others. Images posted with notes
 *   (`/content/images/activitypub/...`, or Ghost(Pro)'s storage bucket) are not resized.
 *
 * A copy that fails to load (a server that only looks like Mastodon or Ghost) is replaced with the
 * original by [VariantFallbackInterceptor].
 *
 * Matches iOS's `ImageVariants`.
 */
object ImageVariants {
    /** The longest side of Mastodon's small copies (a 16:9 one; others are smaller). */
    const val MASTODON_SMALL_PIXEL_SIZE = 640

    /** What article covers and a note's single image load at, unless the device is saving. */
    const val FULL_PIXEL_SIZE = 1600

    /** The widths every Ghost site makes (Ghost's default `contentImageSizes`). */
    val GHOST_WIDTHS = intArrayOf(600, 1000, 1600, 2400)

    /**
     * The size a row loads [role]'s image at: small in a grid, and for a single image while the
     * device saves battery or data; [FULL_PIXEL_SIZE] otherwise, and for covers always. Full screen
     * loads the original and never asks.
     */
    fun pixelSize(role: ImageRole, saving: Boolean): Int = when (role) {
        ImageRole.Cover -> FULL_PIXEL_SIZE
        ImageRole.Grid -> MASTODON_SMALL_PIXEL_SIZE
        ImageRole.Single -> if (saving) MASTODON_SMALL_PIXEL_SIZE else FULL_PIXEL_SIZE
    }

    /**
     * The address to load [url]'s image from to show it at most [maxPixelSize] pixels on its longest
     * side: a smaller copy when its server makes one, otherwise [url] itself.
     */
    fun source(url: String, maxPixelSize: Int): String {
        val parsed = parse(url) ?: return url
        if (maxPixelSize <= MASTODON_SMALL_PIXEL_SIZE) mastodonSmall(parsed)?.let { return it }
        return ghostResized(parsed, maxPixelSize) ?: url
    }

    /** An address split where its path is, so only the path is rewritten and the rest kept as written. */
    private class Parts(val before: String, val path: String, val after: String) {
        fun withPath(path: String) = before + path + after
    }

    private fun parse(url: String): Parts? {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return null
        val authority = uri.rawAuthority ?: return null
        val path = uri.rawPath ?: return null
        val after = buildString {
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
        // Rebuilt from its parts, with the scheme as it was written.
        return Parts(url.substring(0, url.indexOf("://") + 3) + authority, path, after)
    }

    /**
     * Mastodon's small copy of an attachment (`.../media_attachments/files/.../original/x.png`, also
     * under a prefix or `cache/` for another server's media). Not for GIFs, whose small copy is a
     * still image.
     */
    private fun mastodonSmall(url: Parts): String? {
        val parts = url.path.split('/')
        if (parts.size < 4) return null
        val media = parts.indexOf("media_attachments")
        if (media < 0 || media + 1 >= parts.size || parts[media + 1] != "files") return null
        if (parts[parts.size - 2] != "original") return null
        val name = parts.last()
        if (name.isEmpty() || name.split('.').last().lowercase() == "gif") return null
        val small = parts.toMutableList().also { it[it.size - 2] = "small" }
        return url.withPath(small.joinToString("/"))
    }

    private val GHOST_UPLOAD = Regex("""\d{4}/\d{2}/[^/]+""")

    /**
     * A Ghost site's image at the smallest of [GHOST_WIDTHS] that is at least [maxPixelSize]; shown
     * larger than all of them (full screen), the original. PNGs, often photos saved losslessly, are
     * also converted to WebP: a tenth of the size, or less. JPEGs are not (WebP is barely smaller),
     * nor are GIFs or SVGs.
     */
    private fun ghostResized(url: Parts, maxPixelSize: Int): String? {
        val width = GHOST_WIDTHS.firstOrNull { it >= maxPixelSize } ?: return null
        val path = url.path
        val marker = path.indexOf(MARKER)
        if (marker < 0) return null
        val markerEnd = marker + MARKER.length
        val rest = path.substring(markerEnd)
        // Uploads are filed by year and month; sizes, note images and others are not resized.
        if (!GHOST_UPLOAD.matches(rest)) return null
        val format = when (rest.substringAfterLast('.', "").lowercase()) {
            "png" -> "format/webp/"
            "jpg", "jpeg", "webp" -> ""
            else -> return null
        }
        return url.withPath(path.substring(0, markerEnd) + "size/w$width/" + format + rest)
    }

    private const val MARKER = "/content/images/"
}

package co.magicpages.socialweb.ui.components

import co.magicpages.socialweb.data.fediverse.HashtagPin
import co.magicpages.socialweb.data.fediverse.hashtagPinOf
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * In-app links to a hashtag in a post. The post's own link goes to the tag's page on the server the post comes
 * from; [create] points it here instead, so a tap opens the tag's timeline in the app, and the page it replaced
 * says which server's timeline that is.
 */
object HashtagLinks {
    private const val PREFIX = "socialweb://tag/"

    private val tagPath = Regex("""/(?:discover/)?tags/([^/?#]+)/?""")

    /** `socialweb://tag/caturday?page=https://mastodon.social/tags/caturday`, with both parts encoded. */
    fun create(tag: String, page: String): String =
        PREFIX + URLEncoder.encode(tag, "UTF-8") + "?page=" + URLEncoder.encode(page, "UTF-8")

    /** The tag and the server whose timeline to show, or null when [uri] isn't a link made by [create]. */
    fun parse(uri: String): HashtagPin? {
        if (!uri.startsWith(PREFIX)) return null
        val rest = uri.removePrefix(PREFIX)
        val tag = URLDecoder.decode(rest.substringBefore('?'), "UTF-8")
        val page = rest.substringAfter("?page=", "").takeIf { it.isNotEmpty() }?.let { URLDecoder.decode(it, "UTF-8") } ?: return null
        val server = webUri(page)?.host?.takeIf { it.isNotEmpty() } ?: return null
        return hashtagPinOf(tag, server)
    }

    /**
     * The hashtag a link points to, for links to a hashtag's page as Mastodon, Pixelfed and the like write them
     * (`/tags/name`, `/discover/tags/name`), or null for any other link. A blog's `/tag/` pages aren't hashtags.
     */
    fun tagOf(url: String): String? {
        val uri = webUri(url)?.takeUnless { it.host.isNullOrEmpty() } ?: return null
        val name = tagPath.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1) ?: return null
        return URLDecoder.decode(name, "UTF-8").removePrefix("#").takeIf { it.isNotBlank() }
    }

    private fun webUri(url: String): URI? {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        return uri.takeIf { it.scheme?.lowercase() in setOf("https", "http") }
    }
}

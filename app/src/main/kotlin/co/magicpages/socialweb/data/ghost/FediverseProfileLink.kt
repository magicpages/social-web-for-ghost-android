package co.magicpages.socialweb.data.ghost

import co.magicpages.socialweb.data.activitypub.Profile

/**
 * Web addresses of a fediverse profile's page or ActivityPub ID (`https://mastodon.social/@kornel`, a Ghost
 * site's home page), which open as the profile screen. The shape alone says little, so the service finds the
 * account by its address ([co.magicpages.socialweb.data.activitypub.ActivityPubClient.profileAt]) and a
 * page that isn't one goes to the browser.
 */
object FediverseProfileLink {
    private val Handle = Regex("""@[\p{L}\p{N}_.-]+@[\p{L}\p{N}_-]+\.[\p{L}\p{N}_.-]*[A-Za-z]""")
    private val UserPrefixes = setOf("users", "u")

    /**
     * Whether [url] is shaped like the common servers' profile pages: `/@user` (Mastodon, Misskey,
     * GoToSocial), `/@user@domain` (a remote profile seen on another server), `/users/<name>` (the
     * ActivityPub ID on Mastodon and Pleroma) or `/u/<name>` (Lemmy). Tapped links are only looked up when
     * they are, so other web links reach the browser without a wait.
     */
    fun isLikelyProfile(url: String): Boolean {
        val parts = pathParts(url) ?: return false
        return when (parts.size) {
            1 -> parts[0].startsWith("@") && parts[0].length > 1
            2 -> parts[0] in UserPrefixes
            else -> false
        }
    }

    /** The handle a page names outright: `/@user` on its own server, or `/@user@domain`. Such a page is that account's. */
    fun statedHandle(url: String): String? {
        val parts = pathParts(url)?.singleOrNull()?.takeIf { it.startsWith("@") } ?: return null
        val handle = if (parts.drop(1).contains('@')) parts else "$parts@${hostOf(url) ?: return null}"
        return handle.takeIf(::isHandle)
    }

    /**
     * Handles the page may belong to, from the name its address ends with: `/users/<name>`, `/u/<name>`, or
     * a single `/<name>` (Pixelfed). Each is only taken when the account's own page or ID is the page
     * ([isPage]), as the name need not be a username there.
     */
    fun guessedHandles(url: String): List<String> {
        val parts = pathParts(url) ?: return emptyList()
        val host = hostOf(url) ?: return emptyList()
        val name = when {
            parts.size == 1 && !parts[0].startsWith("@") -> parts[0]
            parts.size == 2 && parts[0] in UserPrefixes -> parts[1]
            else -> return emptyList()
        }
        return listOf("@$name@$host").filter(::isHandle)
    }

    /**
     * The handle a profile address spells out without asking anyone: [statedHandle], or the one `/users/<name>`
     * and `/u/<name>` give. Mention links carry these, so a tap opens the profile at once.
     */
    fun readableHandle(url: String): String? =
        statedHandle(url) ?: pathParts(url)?.takeIf { it.size == 2 }?.let { guessedHandles(url).firstOrNull() }

    /** Whether [url] is [profile]'s page or ActivityPub ID. Scheme, a `www.`, letter case, a trailing slash, the query and the fragment don't count. */
    fun isPage(url: String, profile: Profile): Boolean {
        val page = normalized(url) ?: return false
        return listOfNotNull(profile.url, profile.apId.takeIf { it.isNotBlank() }).any { normalized(it) == page }
    }

    /**
     * Whether [handle] is [own], the signed-in site's handle (`@index@example.com`): with or without the
     * leading `@`, in any case. A link to it opens the own profile instead of a second copy of it.
     */
    fun isOwnHandle(handle: String, own: String?): Boolean {
        fun normalized(value: String?): String? =
            value?.trim()?.lowercase()?.removePrefix("@")?.takeIf { '@' in it }
        val target = normalized(handle) ?: return false
        return target == normalized(own)
    }

    /** `@user@domain`, as Ghost Admin checks it. */
    fun isHandle(value: String): Boolean = Handle.matches(value)

    private fun hostOf(url: String): String? = parseWebUri(url)?.host?.lowercase()

    private fun pathParts(url: String): List<String>? {
        val uri = parseWebUri(url) ?: return null
        return uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
    }

    private fun normalized(url: String): String? {
        val uri = parseWebUri(url) ?: return null
        return uri.host.lowercase().removePrefix("www.") + uri.path.orEmpty().lowercase().trimEnd('/')
    }
}

package co.magicpages.socialweb.data.activitypub

/**
 * `@user@domain` taken apart. Ghost builds a reposter's handle (and a post author's, on some endpoints) from
 * the account's profile URL; an actor without one, like the hashtag relay `@tag-ghost@relay.fedi.buzz`, comes
 * back as `@tag-ghost@unknown`, which no endpoint finds.
 */
internal class HandleParts private constructor(val username: String, val domain: String) {
    /** Ghost writes `unknown` for a domain it couldn't work out. */
    val isDomainUnknown: Boolean get() = domain.isEmpty() || domain == "unknown"

    /** The name to search for, when the domain is missing and the name says something. */
    val usernameIfDomainUnknown: String? get() = username.takeIf { isDomainUnknown && it != "unknown" }

    companion object {
        fun parse(handle: String): HandleParts? {
            val parts = handle.trimStart('@').split('@')
            if (parts.size != 2 || parts[0].isEmpty()) return null
            return HandleParts(parts[0], parts[1])
        }
    }
}

/**
 * The handle of the single account that [username] with an unknown domain can be among [candidates] (search
 * results), or null when none or several fit. Reposts come from accounts the site follows, so those win.
 */
internal fun pickResolvedHandle(username: String, candidates: List<Author>): String? {
    val matches = candidates.filter {
        val parts = HandleParts.parse(it.handle) ?: return@filter false
        parts.username.equals(username, ignoreCase = true) && !parts.isDomainUnknown
    }
    val followed = matches.filter { it.followedByMe }
    return (followed.singleOrNull() ?: matches.singleOrNull())?.handle
}

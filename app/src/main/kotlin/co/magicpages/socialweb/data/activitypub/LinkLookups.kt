package co.magicpages.socialweb.data.activitypub

import co.magicpages.socialweb.data.account.AccountStore
import co.magicpages.socialweb.data.account.StoredAccount
import co.magicpages.socialweb.data.ghost.GhostException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What a web address leads to in the app. */
sealed interface LinkTarget {
    /** A post, by the ActivityPub id the service gave it ([url] is its page). */
    data class Post(val id: String, val url: String?) : LinkTarget

    /** A profile, by the handle the service gave it. */
    data class Profile(val handle: String) : LinkTarget
}

/**
 * Finds out whether a web address is a fediverse post or a profile by asking the signed-in site's ActivityPub
 * service, which fetches what it hasn't seen from the address's own server. A post's page isn't its ActivityPub
 * id, and a profile's page isn't its handle, so the address alone can't say. Answers are kept per site for as
 * long as the app runs: tapping the same link again opens at once.
 */
@Singleton
class LinkLookups @Inject constructor(
    private val accounts: AccountStore,
    private val activityPub: ActivityPubClient,
) {
    private val known = ConcurrentHashMap<String, LinkTarget>()

    /**
     * What [url] is, looking for a post when [asPost] and for a profile when [asProfile], both at once. Null when
     * it is neither, or the service doesn't find it within [Timeout]: the address then goes to the browser.
     */
    suspend fun find(url: String, asPost: Boolean = true, asProfile: Boolean = true): LinkTarget? {
        val account = accounts.account.first() ?: return null
        val key = "${account.id} $url"
        known[key]?.let { return it }
        val lookups = buildList<suspend () -> LinkTarget?> {
            if (asPost) add { post(account, url) }
            if (asProfile) add { profile(account, url) }
        }
        return firstFound(Timeout, lookups)?.also { known[key] = it }
    }

    private suspend fun post(account: StoredAccount, url: String): LinkTarget? = try {
        activityPub.post(account.site, account.credential, url).let { LinkTarget.Post(it.id, it.url.ifBlank { null }) }
    } catch (_: SocialWebException) {
        null
    } catch (_: GhostException) {
        null
    }

    private suspend fun profile(account: StoredAccount, url: String): LinkTarget? = try {
        activityPub.profileAt(account.site, account.credential, url)?.let { LinkTarget.Profile(it.handle) }
    } catch (_: SocialWebException) {
        null
    } catch (_: GhostException) {
        null
    }

    companion object {
        /** How long a lookup may take before the address goes to the browser instead. Fetching from a slow server can take a few seconds. */
        val Timeout = 6.seconds
    }
}

/**
 * Runs [lookups] at once and gives the first result that isn't null, cancelling the rest. Null when every one
 * finds nothing, or none has a result within [timeout]. A lookup that finishes empty doesn't end the wait while
 * another is still running.
 */
internal suspend fun <T : Any> firstFound(timeout: Duration, lookups: List<suspend () -> T?>): T? =
    withTimeoutOrNull(timeout) {
        coroutineScope {
            val pending = lookups.map { lookup -> async { lookup() } }.toMutableList()
            var found: T? = null
            while (found == null && pending.isNotEmpty()) {
                val (done, result) = select<Pair<Deferred<T?>, T?>> {
                    for (lookup in pending) lookup.onAwait { lookup to it }
                }
                pending.remove(done)
                found = result
            }
            pending.forEach { it.cancel() }
            found
        }
    }

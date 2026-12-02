package co.magicpages.socialweb.ui.profile

import androidx.paging.PagingSource
import androidx.paging.PagingState
import co.magicpages.socialweb.data.account.StoredAccount
import co.magicpages.socialweb.data.activitypub.ActivityPubClient
import co.magicpages.socialweb.data.activitypub.OutboxReply
import co.magicpages.socialweb.data.activitypub.PostInteractions
import co.magicpages.socialweb.data.activitypub.RemoteObjects
import co.magicpages.socialweb.data.activitypub.SocialWebException
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.ui.posts.FeedItem
import co.magicpages.socialweb.ui.posts.LinkedPosts
import co.magicpages.socialweb.ui.posts.replyContext
import co.magicpages.socialweb.ui.posts.toFeedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * The replies an account wrote, newest first, each with what it answers. The service lists them,
 * except services from before November 2026, which answer 404. An account on another server keeps
 * its replies in its own outbox, so those come from there then, each looked up through the service,
 * which knows whether the site liked or reposted it. Ghost sites only list replies in their outbox
 * since December 2026, so the app skips their outbox and the list stays empty for them there.
 */
class RepliesPagingSource(
    private val remote: RemoteObjects,
    private val activityPub: ActivityPubClient,
    private val interactions: PostInteractions,
    private val linked: LinkedPosts,
    private val account: suspend () -> StoredAccount,
    /** Who the service is asked about: `@user@domain`, or `me`. */
    private val handle: () -> String,
    /** The account's ActivityPub id, for its outbox. */
    private val actorId: suspend () -> String,
    /** Whether the service's likes and reposts replace the app's, as they do for the site's own posts. */
    private val authoritative: Boolean,
) : PagingSource<String, FeedItem>() {
    private val seen = HashSet<String>()

    /** Set once the service turned out to have no list; the outbox's cursors only work there. */
    private var fromOutbox = false

    override suspend fun load(params: LoadParams<String>): LoadResult<String, FeedItem> {
        return try {
            if (!fromOutbox) {
                try {
                    return servicePage(params.key)
                } catch (e: SocialWebException) {
                    if (e.status != 404 || params.key != null) throw e
                    if (!hasListedOutbox(actorId())) return LoadResult.Page(data = emptyList(), prevKey = null, nextKey = null)
                    fromOutbox = true
                }
            }
            outboxPage(params.key)
        } catch (e: GhostException) {
            LoadResult.Error(e)
        } catch (e: SocialWebException) {
            LoadResult.Error(e)
        }
    }

    private suspend fun servicePage(cursor: String?): LoadResult<String, FeedItem> {
        val current = account()
        val page = activityPub.repliesBy(current.site, current.credential, handle(), cursor)
        if (authoritative) interactions.reconcile(page.posts)
        val items = withContext(Dispatchers.Default) {
            page.posts.filter { seen.add(it.id) }.map { it.toFeedItem().copy(replyingTo = it.replyContext()) }
        }
        return LoadResult.Page(data = items, prevKey = null, nextKey = page.next)
    }

    private suspend fun outboxPage(start: String?): LoadResult<String, FeedItem> {
        val actor = actorId()
        var cursor = start
        var pagesRead = 0
        var items: List<FeedItem>
        // Outbox pages count posts and reposts too, so one can hold no reply at all. Read on a little
        // so the list doesn't end up looking empty, but stop before it turns into a long wait.
        do {
            val page = remote.outboxReplies(actor, cursor)
            items = coroutineScope { page.replies.map { async { outboxItem(it) } }.awaitAll() }
                .filterNotNull()
                .filter { seen.add(it.post.id) }
            cursor = page.next
            pagesRead++
        } while (items.isEmpty() && cursor != null && pagesRead < MaxOutboxPagesPerLoad)
        return LoadResult.Page(data = items, prevKey = null, nextKey = cursor)
    }

    /** Null when the service can't show the reply: deleted since, or not public. */
    private suspend fun outboxItem(reply: OutboxReply): FeedItem? {
        val current = account()
        val post = try {
            activityPub.post(current.site, current.credential, reply.id)
        } catch (_: SocialWebException) {
            return null
        }
        // The answered post may be gone or out of reach; the reply still shows, without the name.
        val parent = try {
            linked.load(reply.inReplyTo) as? LinkedPosts.Result.Found
        } catch (_: SocialWebException) {
            null
        }
        return withContext(Dispatchers.Default) { post.toFeedItem() }
            .copy(replyingTo = replyContext(post.author, parent?.item?.post?.author))
    }

    // Cursor lists can't resume mid-way; refreshes start from the newest reply.
    override fun getRefreshKey(state: PagingState<String, FeedItem>): String? = null

    private companion object {
        const val MaxOutboxPagesPerLoad = 5
    }
}

/**
 * Whether the app reads replies from the outbox at [apId]. Ghost outboxes only list replies since
 * December 2026 (TryGhost/ActivityPub#2497); an older one would cost several page reads to show
 * nothing, so the app skips Ghost outboxes.
 */
internal fun hasListedOutbox(apId: String): Boolean = apId.startsWith("https://") && "/.ghost/activitypub/" !in apId

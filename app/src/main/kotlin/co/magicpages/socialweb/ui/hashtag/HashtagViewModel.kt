package co.magicpages.socialweb.ui.hashtag

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import co.magicpages.socialweb.data.account.AccountStore
import co.magicpages.socialweb.data.activitypub.Hidden
import co.magicpages.socialweb.data.activitypub.Moderation
import co.magicpages.socialweb.data.activitypub.Post
import co.magicpages.socialweb.data.activitypub.PostInteractions
import co.magicpages.socialweb.data.activitypub.PostsPage
import co.magicpages.socialweb.data.activitypub.SocialWebException
import co.magicpages.socialweb.data.fediverse.FediverseClient
import co.magicpages.socialweb.data.fediverse.HashtagPin
import co.magicpages.socialweb.data.fediverse.isPinned
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.data.settings.AppSettings
import co.magicpages.socialweb.ui.posts.FeedItem
import co.magicpages.socialweb.ui.posts.PostsPagingSource
import co.magicpages.socialweb.ui.posts.ReplyComposer
import co.magicpages.socialweb.ui.posts.postMessages
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * A hashtag's timeline on a server, as the hashtag screen and a pinned page of Notes show it: the public posts
 * under [tag] as [server] shares them, or as mastodon.social does when [server] keeps its hashtags to its members
 * (see [source]). The site has no hashtag timelines of its own, so the posts come from the server directly; likes,
 * reposts and replies still go through the site, which looks the posts up. What the site blocks is left out.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = HashtagViewModel.Factory::class)
class HashtagViewModel @AssistedInject constructor(
    @Assisted("tag") val tag: String,
    @Assisted("server") val server: String,
    private val accounts: AccountStore,
    private val fediverse: FediverseClient,
    private val interactions: PostInteractions,
    private val moderation: Moderation,
    private val settings: AppSettings,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(@Assisted("tag") tag: String, @Assisted("server") server: String): HashtagViewModel
    }

    private val _source = MutableStateFlow(server)

    /** The server the posts come from: [server], until its first page turns out to come from the fallback instead. */
    val source: StateFlow<String> = _source.asStateFlow()

    val posts: Flow<PagingData<FeedItem>> = accounts.activeId.filterNotNull().distinctUntilChanged()
        .flatMapLatest {
            Pager(PagingConfig(pageSize = PageSize, enablePlaceholders = false)) {
                // Read again with the first page of a load, as the blocks may have changed since.
                var blocks = Hidden()
                PostsPagingSource(interactions, authoritative = false) { next ->
                    if (next == null) blocks = siteBlocks()
                    readPage(next, blocks)
                }
            }.flow
        }
        .cachedIn(viewModelScope)
        .combine(interactions.overrides) { data, overrides ->
            if (overrides.isEmpty()) data else data.map { it.with(overrides) }
        }
        .combine(moderation.hidden) { data, hidden ->
            if (hidden.isEmpty) data else data.filter { !it.isHiddenBy(hidden) }
        }

    /**
     * A page of posts the site doesn't block. A page the blocks emptied is followed by the next, up to [MaxEmptyReads]
     * times: Paging doesn't load on from an empty page, so the list would end where the blocks were thickest.
     */
    private suspend fun readPage(next: String?, blocks: Hidden): PostsPage {
        var cursor = next
        var page = PostsPage()
        repeat(MaxEmptyReads) {
            val loaded = fediverse.tagTimeline(server, tag, cursor)
            _source.value = loaded.server
            page = PostsPage(loaded.page.posts.filterNot { blocks.hidesHere(it) }, loaded.page.next)
            if (page.posts.isNotEmpty() || page.next == null) return page
            cursor = page.next
        }
        return page
    }

    /** What the active site blocks; what can't be read is taken as nothing, so the posts still show. */
    private suspend fun siteBlocks(): Hidden {
        val id = accounts.activeId.first() ?: return Hidden()
        val blockedAccounts = try {
            moderation.blockedAccounts(id)
        } catch (_: SocialWebException) {
            emptyList()
        } catch (_: GhostException) {
            emptyList()
        }
        val blockedServers = try {
            moderation.blockedServers(id)
        } catch (_: SocialWebException) {
            emptyList()
        } catch (_: GhostException) {
            emptyList()
        }
        return Hidden(
            accounts = blockedAccounts.mapTo(HashSet()) { it.handle.lowercase() },
            servers = blockedServers.mapTo(HashSet()) { it.lowercase() },
        )
    }

    val composer = ReplyComposer(viewModelScope, interactions)
    val messages: Flow<Int> = postMessages(interactions, composer, moderation)

    fun toggleLike(post: Post) = interactions.toggleLike(post)
    fun toggleRepost(post: Post) = interactions.toggleRepost(post)

    private val activeId: StateFlow<String?> = accounts.activeId.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Whether the tag, from the server its posts come from, is pinned to the active account's Notes. */
    val pinned: StateFlow<Boolean> = combine(activeId, settings.pinnedHashtags, source) { id, pins, from ->
        id != null && pins[id].orEmpty().isPinned(HashtagPin(tag, from))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Pins the tag to Notes, or takes it off. The pin names the server the posts come from, not the one that kept them to itself. */
    fun setPinned(pinned: Boolean) {
        val id = activeId.value ?: return
        val pin = HashtagPin(tag, source.value)
        if (pinned) settings.pinHashtag(id, pin) else settings.unpinHashtag(id, pin)
    }

    private companion object {
        const val PageSize = 20
        const val MaxEmptyReads = 5
    }
}

/** Whether [post]'s author, or the server of the post or the author, is blocked: what the site's own server leaves out. */
private fun Hidden.hidesHere(post: Post): Boolean = hides(post) || hostOf(post.id) in servers

private fun hostOf(address: String): String? = try {
    URI(address).host?.lowercase()
} catch (_: URISyntaxException) {
    null
}

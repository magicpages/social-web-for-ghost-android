package co.magicpages.socialweb.ui.hashtag

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.activitypub.Author
import co.magicpages.socialweb.data.activitypub.Post
import co.magicpages.socialweb.data.fediverse.HashtagPin
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.ui.components.AppIcons
import co.magicpages.socialweb.ui.components.CenteredLoading
import co.magicpages.socialweb.ui.components.FullScreenError
import co.magicpages.socialweb.ui.components.OnReselect
import co.magicpages.socialweb.ui.components.errorMessage
import co.magicpages.socialweb.ui.components.scrollToTop
import co.magicpages.socialweb.ui.posts.CollectMessages
import co.magicpages.socialweb.ui.posts.MaxContentWidth
import co.magicpages.socialweb.ui.posts.PostCallbacks
import co.magicpages.socialweb.ui.posts.ReplyEditorHost
import co.magicpages.socialweb.ui.posts.feedItems
import co.magicpages.socialweb.ui.theme.Gutter

/** The model of #[tag]'s timeline on [server]; the screen and a pinned page of Notes with the same tag each have their own. */
@Composable
internal fun hashtagViewModel(tag: String, server: String): HashtagViewModel =
    hiltViewModel<HashtagViewModel, HashtagViewModel.Factory>(key = "hashtag:${server.lowercase()} ${tag.lowercase()}") {
        it.create(tag, server)
    }

/** Opens a hashtag's timeline from screens that list tags but get no link to follow, such as Explore's trending hashtags. */
val LocalOpenHashtag = staticCompositionLocalOf<(HashtagPin) -> Unit> { {} }

/**
 * A hashtag's posts, opened from a #hashtag in a post: the tag's public posts from the server its link points to,
 * newest first, as on Mastodon's own hashtag pages. The server is named under the title, and a note says so when it
 * isn't the one the link points to. The pin button adds the tag to Notes as a page of its own.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HashtagScreen(
    tag: String,
    server: String,
    onBack: () -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenProfile: (Author) -> Unit,
    onSignOut: () -> Unit,
) {
    val viewModel = hashtagViewModel(tag, server)
    val source by viewModel.source.collectAsStateWithLifecycle()
    val pinned by viewModel.pinned.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("#$tag", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = { Text(source, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // The pin is for the server the posts are from, once known: the one that shares, not the one that kept them to itself.
                    IconToggleButton(checked = pinned, onCheckedChange = viewModel::setPinned) {
                        Icon(
                            if (pinned) AppIcons.PushPinFilled else AppIcons.PushPin,
                            contentDescription = stringResource(if (pinned) R.string.hashtag_unpin else R.string.hashtag_pin),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!source.equals(server, ignoreCase = true)) {
                FallbackNote(original = server, fallback = source)
            }
            HashtagList(
                viewModel = viewModel,
                listState = listState,
                snackbar = snackbar,
                onOpenPost = onOpenPost,
                onOpenProfile = onOpenProfile,
                onSignOut = onSignOut,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

/** Said above a timeline from another server than the one the hashtag's link points to. */
@Composable
private fun FallbackNote(original: String, fallback: String) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.hashtag_fallback_note, original, fallback),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp),
            )
        }
    }
}

/**
 * One hashtag timeline with its pull to refresh, empty and error states, and its reply editor. [onLoaded] is
 * called each time the list has finished loading; only the [current] list scrolls to the top on [reselections].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HashtagList(
    viewModel: HashtagViewModel,
    listState: LazyListState,
    snackbar: SnackbarHostState,
    onOpenPost: (Post) -> Unit,
    onOpenProfile: (Author) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    current: Boolean = true,
    reselections: Int = 0,
    onLoaded: () -> Unit = {},
) {
    val posts = viewModel.posts.collectAsLazyPagingItems()
    val source by viewModel.source.collectAsStateWithLifecycle()
    if (current) OnReselect(reselections) { listState.scrollToTop() }
    CollectMessages(viewModel.messages, snackbar)
    val loaded by rememberUpdatedState(onLoaded)
    LaunchedEffect(posts) {
        snapshotFlow { posts.loadState.refresh }.collect { if (it is LoadState.NotLoading) loaded() }
    }
    val callbacks = remember(viewModel, onOpenPost, onOpenProfile) {
        PostCallbacks(
            open = onOpenPost,
            openProfile = onOpenProfile,
            reply = viewModel.composer::start,
            toggleLike = viewModel::toggleLike,
            toggleRepost = viewModel::toggleRepost,
        )
    }

    Box(modifier) {
        val refresh = posts.loadState.refresh
        val refreshing = refresh is LoadState.Loading && posts.itemCount > 0
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = posts::refresh,
            state = pullState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(pullState, refreshing, Modifier.align(Alignment.TopCenter))
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                refresh is LoadState.Error && posts.itemCount == 0 -> FullScreenError(
                    errorMessage(refresh.error),
                    onRetry = posts::retry,
                    sessionEnded = refresh.error is GhostException.Unauthorized,
                    onSignOut = onSignOut,
                )
                refresh is LoadState.Loading && posts.itemCount == 0 -> CenteredLoading()
                refresh is LoadState.NotLoading && posts.itemCount == 0 -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.explore_fediverse_tag_empty, viewModel.tag, source),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 48.dp),
                        )
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.Top,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    feedItems(posts, callbacks)
                }
            }
        }
        ReplyEditorHost(viewModel.composer)
    }
}

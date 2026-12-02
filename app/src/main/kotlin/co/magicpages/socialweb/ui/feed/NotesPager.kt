package co.magicpages.socialweb.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.fediverse.HashtagPin
import co.magicpages.socialweb.ui.components.AppIcons
import co.magicpages.socialweb.ui.posts.MaxContentWidth
import co.magicpages.socialweb.ui.theme.Gutter
import kotlinx.coroutines.launch

/**
 * Notes once hashtags are pinned to it (from a hashtag's screen): the notes of the people the account follows
 * first, then a page for each pin, in the order chosen in settings. As in the Reader, the chip of the page shown is
 * the selected one, picking a chip slides to its page, and swiping moves between them. A pin's chip has two lines,
 * the server over the tag. [following] draws the first page and [hashtag] a pin's; both get whether the page is the
 * one shown and a callback for when its list has loaded.
 *
 * The pages beside the one shown are composed, and so load, only once the page shown has loaded, so a page that
 * can't load isn't made worse by its neighbours asking too.
 */
@Composable
internal fun NotesPager(
    pins: List<HashtagPin>,
    modifier: Modifier = Modifier,
    following: @Composable (current: Boolean, onLoaded: () -> Unit) -> Unit,
    hashtag: @Composable (pin: HashtagPin, current: Boolean, onLoaded: () -> Unit) -> Unit,
) {
    // Null is the notes of the people the account follows.
    val sections = remember(pins) { listOf<HashtagPin?>(null) + pins }
    val pagerState = rememberPagerState { sections.size }
    val scope = rememberCoroutineScope()
    // Ids of the lists that have loaded; "" is the notes.
    val loaded = remember { mutableStateListOf<String>() }
    val shown = pagerState.currentPage.coerceIn(sections.indices)
    val shownLoaded = sections[shown]?.id.orEmpty() in loaded

    // The page shown was unpinned (in settings, or on its own screen): back to the notes, not the page that took its place.
    var shownId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sections) {
        val id = shownId
        if (id != null && id.isNotEmpty() && sections.none { it?.id == id }) pagerState.scrollToPage(0)
    }
    LaunchedEffect(shown, sections) { shownId = sections.getOrNull(shown)?.id.orEmpty() }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val chips = rememberLazyListState()
        // The chip of a page swiped to comes into view.
        LaunchedEffect(shown) {
            val info = chips.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == shown }
            if (item == null || item.offset < info.viewportStartOffset || item.offset + item.size > info.viewportEndOffset) {
                chips.animateScrollToItem(shown)
            }
        }
        LazyRow(
            modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth(),
            state = chips,
            contentPadding = PaddingValues(horizontal = Gutter, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(sections, key = { _, pin -> pin?.id ?: "" }) { index, pin ->
                NotesChip(
                    title = pin?.let { "#${it.tag}" } ?: stringResource(R.string.reader_following),
                    server = pin?.server,
                    selected = index == shown,
                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                )
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            pageSpacing = Gutter,
            beyondViewportPageCount = if (shownLoaded) 1 else 0,
            key = { sections.getOrNull(it)?.id.orEmpty() },
        ) { index ->
            val pin = sections.getOrNull(index)
            val id = pin?.id.orEmpty()
            val current = index == pagerState.currentPage
            val onLoaded = { if (id !in loaded) loaded += id }
            if (pin == null) following(current, onLoaded) else hashtag(pin, current, onLoaded)
        }
    }
}

/**
 * A chip of Notes, as the Reader's: filled, with a check, while [selected]. A pinned hashtag's has its [server] over
 * the [title]; every chip is as tall as those.
 */
@Composable
private fun NotesChip(title: String, server: String?, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.height(NotesChipHeight),
        label = {
            Column {
                if (server != null) {
                    Text(
                        server,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.alpha(0.7f),
                    )
                }
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, color = LocalContentColor.current)
            }
        },
        leadingIcon = if (selected) {
            { Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
    )
}

private val NotesChipHeight = 48.dp

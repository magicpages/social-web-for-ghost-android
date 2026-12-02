package co.magicpages.socialweb.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.fediverse.HashtagPin
import co.magicpages.socialweb.data.settings.AppSettings
import co.magicpages.socialweb.ui.components.AppIcons
import co.magicpages.socialweb.ui.posts.MaxContentWidth
import co.magicpages.socialweb.ui.theme.Gutter
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel(assistedFactory = PinnedHashtagsViewModel.Factory::class)
class PinnedHashtagsViewModel @AssistedInject constructor(
    @Assisted private val accountId: String,
    private val settings: AppSettings,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(accountId: String): PinnedHashtagsViewModel
    }

    val pins: StateFlow<List<HashtagPin>> = settings.pinnedHashtags
        .map { it[accountId].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settings.pinnedHashtags.value[accountId].orEmpty())

    fun move(from: Int, to: Int) = settings.moveHashtagPin(accountId, from, to)

    fun unpin(pin: HashtagPin) = settings.unpinHashtag(accountId, pin)
}

/**
 * The hashtags pinned to the Notes of the signed-in site [accountId], in the order Notes shows them. A long press
 * and drag puts a row in another place, which the move actions also do for those who don't drag. The button unpins.
 * Pinning happens on a hashtag's own screen.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PinnedHashtagsScreen(accountId: String, onBack: () -> Unit) {
    val viewModel = hiltViewModel<PinnedHashtagsViewModel, PinnedHashtagsViewModel.Factory>(key = accountId) { it.create(accountId) }
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.pinned_hashtags_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (pins.isEmpty()) {
                EmptyPins()
            } else {
                val listState = rememberLazyListState()
                val ids = pins.map { it.id }
                val move: (String, String) -> Unit = { from, to -> viewModel.move(ids.indexOf(from), ids.indexOf(to)) }
                val reorder = rememberDragReorder(listState, ids, move)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = Gutter, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    itemsIndexed(pins, key = { _, pin -> pin.id }) { index, pin ->
                        PinRow(
                            pin = pin,
                            index = index,
                            count = pins.size,
                            dragged = reorder.dragging == pin.id,
                            onUnpin = { viewModel.unpin(pin) },
                            modifier = Modifier.reorderable(
                                reorder = reorder,
                                scope = this,
                                key = pin.id,
                                index = index,
                                keys = ids,
                                moveUp = stringResource(R.string.pinned_hashtags_move_up, pin.tag),
                                moveDown = stringResource(R.string.pinned_hashtags_move_down, pin.tag),
                                onMove = move,
                            ),
                        )
                    }
                    item(key = "footer", contentType = "footer") {
                        Explainer(stringResource(R.string.pinned_hashtags_drag_hint), Modifier.widthIn(max = MaxContentWidth).fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun PinRow(pin: HashtagPin, index: Int, count: Int, dragged: Boolean, onUnpin: () -> Unit, modifier: Modifier = Modifier) {
    ReorderableRow(index = index, count = count, dragged = dragged, modifier = modifier) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(AppIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            overlineContent = { Text(pin.server, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            headlineContent = { Text("#${pin.tag}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = {
                IconButton(onClick = onUnpin) {
                    Icon(AppIcons.Delete, contentDescription = stringResource(R.string.pinned_hashtags_unpin, pin.tag))
                }
            },
        )
    }
}

@Composable
private fun EmptyPins() {
    Box(Modifier.fillMaxSize().padding(horizontal = Gutter, vertical = 48.dp), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = MaxContentWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(AppIcons.PushPin, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.pinned_hashtags_empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.pinned_hashtags_empty_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

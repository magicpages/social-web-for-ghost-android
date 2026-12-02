package co.magicpages.socialweb.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.activitypub.Topic
import co.magicpages.socialweb.data.curator.TopTopicSlug
import co.magicpages.socialweb.ui.components.AppIcons
import co.magicpages.socialweb.ui.components.CenteredLoading
import co.magicpages.socialweb.ui.components.FullScreenError
import co.magicpages.socialweb.ui.components.ScrollableMessage
import co.magicpages.socialweb.ui.components.errorMessage
import co.magicpages.socialweb.ui.posts.MaxContentWidth
import co.magicpages.socialweb.ui.theme.Gutter

/**
 * A site's categories (Ghost's topics) for the Reader and Explore: a switch to show or hide each, and a
 * long press and drag to put them in the order the chips show. Kept on this device, for the site.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TopicSettingsScreen(accountId: String, onBack: () -> Unit) {
    val viewModel = hiltViewModel<TopicSettingsViewModel, TopicSettingsViewModel.Factory>(key = accountId) { it.create(accountId) }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.categories_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (val state = ui) {
            TopicSettingsUi.Loading -> CenteredLoading(modifier)
            is TopicSettingsUi.Failed -> FullScreenError(errorMessage(state.error), onRetry = viewModel::load, modifier = modifier)
            is TopicSettingsUi.Loaded -> if (state.topics.isEmpty()) {
                ScrollableMessage(stringResource(R.string.categories_empty), modifier)
            } else {
                CategoryList(
                    topics = state.topics,
                    hidden = state.hidden,
                    customized = state.customized,
                    onShown = viewModel::setShown,
                    onMove = viewModel::move,
                    onReset = viewModel::reset,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun CategoryList(
    topics: List<Topic>,
    hidden: Set<String>,
    customized: Boolean,
    onShown: (slug: String, shown: Boolean) -> Unit,
    onMove: (slug: String, to: String) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val slugs = topics.map { it.slug }
    val reorder = rememberDragReorder(listState, slugs, onMove)

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = Gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(topics, key = { _, topic -> topic.slug }) { index, topic ->
            CategoryRow(
                topic = topic,
                shown = topic.slug !in hidden,
                onShown = { onShown(topic.slug, it) },
                index = index,
                count = topics.size,
                dragged = reorder.dragging == topic.slug,
                modifier = Modifier.reorderable(
                    reorder = reorder,
                    scope = this,
                    key = topic.slug,
                    index = index,
                    keys = slugs,
                    moveUp = stringResource(R.string.categories_move_up),
                    moveDown = stringResource(R.string.categories_move_down),
                    onMove = onMove,
                ),
            )
        }
        item(key = "footer", contentType = "footer") {
            Column(
                Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(top = 8.dp),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Explainer(stringResource(R.string.categories_footer))
                TextButton(onClick = onReset, enabled = customized) { Text(stringResource(R.string.categories_reset)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryRow(
    topic: Topic,
    shown: Boolean,
    onShown: (Boolean) -> Unit,
    index: Int,
    count: Int,
    dragged: Boolean,
    modifier: Modifier = Modifier,
) {
    ReorderableRow(index = index, count = count, dragged = dragged, modifier = modifier) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(AppIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            supportingContent = if (topic.slug == TopTopicSlug) {
                // Ghost Admin's Reader leaves "Top" out, and so does this app's.
                { Text(stringResource(R.string.categories_explore_only)) }
            } else {
                null
            },
            trailingContent = {
                Switch(
                    checked = shown,
                    onCheckedChange = onShown,
                    thumbContent = if (shown) {
                        { Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else {
                        null
                    },
                )
            },
        ) {
            Text(topic.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

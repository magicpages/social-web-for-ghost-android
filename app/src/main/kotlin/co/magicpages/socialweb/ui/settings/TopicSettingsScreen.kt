package co.magicpages.socialweb.ui.settings

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
    val haptic = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val currentTopics by rememberUpdatedState(topics)
    val currentMove by rememberUpdatedState(onMove)

    // The row being dragged, and where its top is in the list's viewport while the finger moves it.
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragTop by remember { mutableFloatStateOf(0f) }
    // The layout moves a row a frame after the swap that moves it; this keeps one swap from repeating until it has.
    var swappedAt by remember { mutableIntStateOf(Int.MIN_VALUE) }

    fun swapUnderDragged() {
        val key = dragging ?: return
        val rows = listState.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { it.key == key } ?: return
        if (row.offset == swappedAt) return
        val centre = dragTop + row.size / 2f
        val over = rows.firstOrNull { other ->
            other.key != key && other.key is String && currentTopics.any { it.slug == other.key } &&
                centre >= other.offset && centre <= other.offset + other.size
        } ?: return
        swappedAt = row.offset
        currentMove(key, over.key as String)
    }

    // A finger held at the top or bottom edge keeps the list scrolling under the row it carries.
    LaunchedEffect(dragging) {
        if (dragging == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val key = dragging ?: break
            val info = listState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val step = when {
                dragTop < info.viewportStartOffset + edge -> -SCROLL_STEP
                dragTop + row.size > info.viewportEndOffset - edge -> SCROLL_STEP
                else -> 0f
            }
            if (step != 0f) {
                listState.scrollBy(step)
                swapUnderDragged()
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(horizontal = Gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(topics, key = { _, topic -> topic.slug }) { index, topic ->
            val isDragging = dragging == topic.slug
            val shown = topic.slug !in hidden
            val moveUp = stringResource(R.string.categories_move_up)
            val moveDown = stringResource(R.string.categories_move_down)
            CategoryRow(
                topic = topic,
                shown = shown,
                onShown = { onShown(topic.slug, it) },
                index = index,
                count = topics.size,
                dragged = isDragging,
                modifier = Modifier
                    .widthIn(max = MaxContentWidth)
                    .fillMaxWidth()
                    .semantics {
                        // Dragging isn't something every way of using a phone does, so the order can also be changed by action.
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction(moveUp) { onMove(topic.slug, topics[index - 1].slug); true })
                            if (index < topics.lastIndex) add(CustomAccessibilityAction(moveDown) { onMove(topic.slug, topics[index + 1].slug); true })
                        }
                    }
                    .pointerInput(topic.slug) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == topic.slug }
                                dragTop = row?.offset?.toFloat() ?: 0f
                                swappedAt = Int.MIN_VALUE
                                dragging = topic.slug
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragTop += amount.y
                                swapUnderDragged()
                            },
                            onDragEnd = { dragging = null },
                            onDragCancel = { dragging = null },
                        )
                    }
                    .then(if (isDragging) draggedPlacement(listState, topic.slug) { dragTop } else Modifier.animateItem()),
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

/** A dragged row follows the finger above the others. */
private fun draggedPlacement(state: LazyListState, key: String, dragTop: () -> Float): Modifier =
    Modifier.zIndex(1f).graphicsLayer {
        val row = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        translationY = if (row == null) 0f else dragTop() - row.offset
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
    // Segmented like the other settings rows, but not a button: a long press has to start a drag, not toggle the row.
    val big = 20.dp
    val small = 4.dp
    val shape = RoundedCornerShape(
        topStart = if (index == 0) big else small,
        topEnd = if (index == 0) big else small,
        bottomStart = if (index == count - 1) big else small,
        bottomEnd = if (index == count - 1) big else small,
    )
    Surface(
        modifier = modifier,
        shape = shape,
        color = if (dragged) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = if (dragged) 6.dp else 0.dp,
    ) {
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

// Pixels per frame, about what a finger at the edge of a long list is after.
private const val SCROLL_STEP = 18f

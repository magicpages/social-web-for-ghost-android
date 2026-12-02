package co.magicpages.socialweb.ui.settings

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import co.magicpages.socialweb.ui.posts.MaxContentWidth

/**
 * The state of a list whose rows are put in order by a long press and a drag, with the key of each row (a
 * [LazyListState] item key) naming it. [onMove] puts the row [from] where the row [to] is, so the rows between shift by one.
 */
internal class DragReorder<K : Any>(
    private val listState: LazyListState,
    private val haptic: HapticFeedback,
    private val keys: () -> List<K>,
    private val onMove: (from: K, to: K) -> Unit,
) {
    /** The row being dragged, and where its top is in the list's viewport while the finger moves it. */
    var dragging by mutableStateOf<K?>(null)
        private set
    var dragTop by mutableFloatStateOf(0f)
        private set

    // The layout moves a row a frame after the swap that moves it; this keeps one swap from repeating until it has.
    private var swappedAt by mutableIntStateOf(Int.MIN_VALUE)

    fun start(key: K) {
        val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        dragTop = row?.offset?.toFloat() ?: 0f
        swappedAt = Int.MIN_VALUE
        dragging = key
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun dragBy(dy: Float) {
        dragTop += dy
        swapUnderDragged()
    }

    fun stop() {
        dragging = null
    }

    private fun swapUnderDragged() {
        val key = dragging ?: return
        val rows = listState.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { it.key == key } ?: return
        if (row.offset == swappedAt) return
        val centre = dragTop + row.size / 2f
        val ours = keys()
        val over = rows.firstOrNull { other ->
            other.key != key && ours.any { it == other.key } && centre >= other.offset && centre <= other.offset + other.size
        } ?: return
        swappedAt = row.offset
        @Suppress("UNCHECKED_CAST")
        onMove(key, over.key as K)
    }

    /** A finger held at the top or bottom edge keeps the list scrolling under the row it carries. */
    suspend fun scrollWhileDragging(edge: Float) {
        while (true) {
            withFrameNanos { }
            val key = dragging ?: return
            val info = listState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val step = when {
                dragTop < info.viewportStartOffset + edge -> -ScrollStep
                dragTop + row.size > info.viewportEndOffset - edge -> ScrollStep
                else -> 0f
            }
            if (step != 0f) {
                listState.scrollBy(step)
                swapUnderDragged()
            }
        }
    }

    /** A dragged row follows the finger above the others. */
    fun placement(key: K): Modifier = Modifier.zIndex(1f).graphicsLayer {
        val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        translationY = if (row == null) 0f else dragTop - row.offset
    }
}

@Composable
internal fun <K : Any> rememberDragReorder(listState: LazyListState, keys: List<K>, onMove: (from: K, to: K) -> Unit): DragReorder<K> {
    val haptic = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val currentKeys by rememberUpdatedState(keys)
    val currentMove by rememberUpdatedState(onMove)
    val reorder = remember(listState) { DragReorder(listState, haptic, { currentKeys }, { from, to -> currentMove(from, to) }) }
    LaunchedEffect(reorder.dragging) {
        if (reorder.dragging != null) reorder.scrollWhileDragging(edge)
    }
    return reorder
}

/**
 * The modifier of the row [key] at [index] of [keys] in a [LazyItemScope] list: a long press and drag moves it, and,
 * since dragging isn't something every way of using a phone does, [moveUp] and [moveDown] are accessibility actions
 * that move it by one place.
 */
internal fun <K : Any> Modifier.reorderable(
    reorder: DragReorder<K>,
    scope: LazyItemScope,
    key: K,
    index: Int,
    keys: List<K>,
    moveUp: String,
    moveDown: String,
    onMove: (from: K, to: K) -> Unit,
): Modifier = this
    .widthIn(max = MaxContentWidth)
    .fillMaxWidth()
    .semantics {
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(moveUp) { onMove(key, keys[index - 1]); true })
            if (index < keys.lastIndex) add(CustomAccessibilityAction(moveDown) { onMove(key, keys[index + 1]); true })
        }
    }
    .pointerInput(key) {
        detectDragGesturesAfterLongPress(
            onDragStart = { reorder.start(key) },
            onDrag = { change, amount ->
                change.consume()
                reorder.dragBy(amount.y)
            },
            onDragEnd = reorder::stop,
            onDragCancel = reorder::stop,
        )
    }
    .then(if (reorder.dragging == key) reorder.placement(key) else with(scope) { Modifier.animateItem() })

/**
 * A row of a segmented group that a long press starts dragging, so it is not a button: it has the shape the
 * other settings rows have, lifted while [dragged]. [index] of [count] gives the group its shape.
 */
@Composable
internal fun ReorderableRow(
    index: Int,
    count: Int,
    dragged: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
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
        content = content,
    )
}

// Pixels per frame, about what a finger at the edge of a long list is after.
private const val ScrollStep = 18f

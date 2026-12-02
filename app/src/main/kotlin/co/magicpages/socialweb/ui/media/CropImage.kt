package co.magicpages.socialweb.ui.media

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.magicpages.socialweb.data.media.FocalPoint
import co.magicpages.socialweb.data.media.FocalPoints
import co.magicpages.socialweb.data.media.FocalPointsEntryPoint
import co.magicpages.socialweb.data.media.LocalSaverState
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dagger.hilt.android.EntryPointAccessors
import kotlin.math.roundToInt
import kotlin.time.Duration

/**
 * An image that fills its frame (cropping it). With Smart image cropping on it is centered on its focal point (faces,
 * or what draws the eye, see [FocalPoints]) instead of its middle, and shows once that is known, so it doesn't
 * move once on screen; the frame, with whatever [modifier] puts on it, is there meanwhile. With the setting off it is
 * a plain cropped [AsyncImage]. Use it for images cropped to a shape of their own, not for ones that show whole.
 * [model] is the image's address, the key its focal point is kept under; [request] is what is loaded (by default the
 * address itself, or a feed image request that picks a smaller copy, see [rememberFeedImageRequest]).
 */
@Composable
fun CropImage(
    model: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    request: Any? = model,
    waitingAtMost: Duration = FocalPoints.DefaultWait,
    onError: ((AsyncImagePainter.State.Error) -> Unit)? = null,
) {
    val alignment = rememberCropAlignment(model, waitingAtMost)
    if (alignment == null) {
        Box(modifier)
    } else {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alignment = alignment,
            onError = onError,
            modifier = modifier,
        )
    }
}

/**
 * Where to align [url]'s image in its frame: the middle with Smart image cropping off, its focal point with it on, or null
 * while that is being worked out (for at most [waitingAtMost]).
 */
@Composable
fun rememberCropAlignment(url: String?, waitingAtMost: Duration = FocalPoints.DefaultWait): Alignment? {
    if (url.isNullOrBlank() || LocalInspectionMode.current) return Alignment.Center
    val context = LocalContext.current.applicationContext
    val points = remember(context) {
        EntryPointAccessors.fromApplication(context, FocalPointsEntryPoint::class.java).focalPoints()
    }
    val on by points.setting.collectAsStateWithLifecycle()
    // The saver state is read from the composition local so a change of mode recomposes.
    if (!on || LocalSaverState.current.lowPower) return Alignment.Center
    var focus by remember(url) { mutableStateOf(points.cached(url)) }
    LaunchedEffect(url) {
        if (focus == null) focus = points.focalPoint(url, waitingAtMost)
    }
    return focus?.let(::cropAlignment)
}

internal fun cropAlignment(focus: FocalPoint): Alignment = when (focus) {
    FocalPoint.Center -> Alignment.Center
    is FocalPoint.At -> FocalAlignment(focus.x, focus.y)
}

/**
 * Places a cropped image so the point ([x], [y]) of it, each from 0 to 1 from the top left, is as near the frame's middle
 * as the image's edges allow. Works from the sizes layout hands it, so it holds at any frame size.
 */
internal data class FocalAlignment(val x: Float, val y: Float) : Alignment {
    override fun align(size: IntSize, space: IntSize, layoutDirection: LayoutDirection): IntOffset =
        IntOffset(focusedOffset(size.width, space.width, x), focusedOffset(size.height, space.height, y))
}

/** Where the image starts along one axis: [content] is its scaled length, [frame] the frame's, [focus] from 0 to 1. */
internal fun focusedOffset(content: Int, frame: Int, focus: Float): Int {
    // Not overflowing on this axis (the other one is what's cropped): centered.
    if (content <= frame) return ((frame - content) / 2f).roundToInt()
    return (frame / 2f - focus * content).coerceIn((frame - content).toFloat(), 0f).roundToInt()
}

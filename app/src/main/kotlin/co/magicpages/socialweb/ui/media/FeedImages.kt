package co.magicpages.socialweb.ui.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import co.magicpages.socialweb.data.media.ImageRole
import co.magicpages.socialweb.data.media.ImageVariants
import co.magicpages.socialweb.data.media.LocalSaverState
import co.magicpages.socialweb.data.media.OriginalUrl
import coil3.compose.LocalPlatformContext
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest

/**
 * The request for an image a row shows: [role] decides which size it loads (a server's smaller
 * copy where there is one, the original when that fails; see [ImageVariants]), and the image
 * stays still, as its first frame, while animations are removed or, when [pausesWhenSaving],
 * while the device saves battery or data (see [co.magicpages.socialweb.data.media.SaverState]).
 * Full screen and the GIF picker pass `role = null` to load the original.
 */
@Composable
fun rememberFeedImageRequest(url: String?, role: ImageRole?, pausesWhenSaving: Boolean = true): ImageRequest {
    val context = LocalPlatformContext.current
    val saver = LocalSaverState.current
    val saving = saver.saving
    val plays = saver.playsAnimatedImages(pausesWhenSaving)
    return remember(url, role, saving, plays) {
        val source = if (url != null && role != null) ImageVariants.source(url, ImageVariants.pixelSize(role, saving)) else url
        ImageRequest.Builder(context).apply {
            data(source)
            if (url != null && source != url) extras[OriginalUrl] = url
            // A still frame needs the decoder that reads only the first one (a vector image has no frames to skip).
            if (!plays && url?.substringBefore('?')?.endsWith(".svg", ignoreCase = true) != true) {
                decoderFactory(BitmapFactoryDecoder.Factory())
                memoryCacheKeyExtra("still", "true")
            }
        }.build()
    }
}

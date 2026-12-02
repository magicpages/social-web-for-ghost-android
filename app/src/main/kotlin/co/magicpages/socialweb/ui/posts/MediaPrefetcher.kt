package co.magicpages.socialweb.ui.posts

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.paging.compose.LazyPagingItems
import co.magicpages.socialweb.data.activitypub.SocialWebException
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.data.linkpreview.LinkPreviews
import co.magicpages.socialweb.data.media.FocalPoints
import co.magicpages.socialweb.data.media.ImageLoaders
import co.magicpages.socialweb.data.media.PrefetchGate
import co.magicpages.socialweb.data.media.PrefetchPlanner
import co.magicpages.socialweb.data.media.PrefetchQueue
import co.magicpages.socialweb.di.ApplicationScope
import co.magicpages.socialweb.ui.media.VideoPosters
import co.magicpages.socialweb.ui.media.readsFrame
import co.magicpages.socialweb.ui.media.videos
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One thing a post's row loads to show itself. */
sealed interface MediaLoad {
    /**
     * An image attachment, an article's cover, a video's poster image or a link card's picture. [cropped] when the
     * row crops it to a shape of its own (a cover, an image in a grid, a link card's picture) rather than showing it
     * whole: with Smart image cropping on, its focal point is worked out ahead too.
     */
    data class Image(val url: String, val cropped: Boolean = false) : MediaLoad

    /** The first frame (and so the shape) of a video file that names no poster. */
    data class VideoFrame(val url: String) : MediaLoad

    /** The page of a note's first link, for its card. */
    data class LinkPage(val url: String) : MediaLoad

    /** The post a quote post quotes, and then its images. */
    data class Quote(val url: String) : MediaLoad
}

/** The most images a post's grid shows (see `Images` in PostCard). */
private const val MaxGridImages = 4

/**
 * What this post's row loads: its images (or an article's cover), its videos' posters, and its link
 * card or quoted post. Media behind a content warning isn't drawn until the reader asks, so it
 * isn't loaded either. With [quoted], what a quote card shows of the post: no cover, link card or
 * nested quote.
 */
internal fun FeedItem.mediaLoads(quoted: Boolean = false): List<MediaLoad> {
    val post = post
    if (post.isDeleted || !post.contentWarning.isNullOrBlank()) return emptyList()
    if (post.isArticle) {
        return if (quoted) emptyList() else listOfNotNull(post.featureImageUrl?.let { MediaLoad.Image(it, cropped = true) })
    }
    val loads = ArrayList<MediaLoad>()
    // One image shows in its own shape; several share a grid, where they're cropped.
    val grid = post.images.take(MaxGridImages)
    grid.mapTo(loads) { MediaLoad.Image(it.url, cropped = grid.size > 1) }
    for (video in post.videos) {
        loads += video.posterUrl?.let(MediaLoad::Image) ?: if (video.readsFrame) MediaLoad.VideoFrame(video.playbackUrl) else continue
    }
    if (!quoted) {
        val quote = quoteUrl
        val link = previewUrl
        if (quote != null) loads += MediaLoad.Quote(quote) else if (link != null) loads += MediaLoad.LinkPage(link)
    }
    return loads
}

/**
 * Loads timeline rows' media a few rows before they scroll in: images and covers, video posters,
 * link cards (and their pictures) and quoted posts (and their images). Rows read the same caches
 * when they compose, so a row that was prefetched shows its card, quote and pictures at their
 * final size at once instead of growing when they arrive. A row that comes in before its prefetch
 * finishes joins the load in progress ([LinkPreviews] and [LinkedPosts] share theirs).
 *
 * [PrefetchPlanner] picks the rows, [PrefetchQueue] runs a few loads at a time, nearest rows
 * first. Images go through the app's [ImageLoaders.general] loader into its disk cache (the same
 * address a row asks for, so the row's request is a disk hit); they are not decoded into the memory
 * cache, because that entry is keyed by the size the row measures, which isn't known yet.
 *
 * Loads run in the application scope: one that a scrolled-away row started still lands in the caches.
 */
@Singleton
class MediaPrefetcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val loaders: ImageLoaders,
    private val previews: LinkPreviews,
    private val quotes: LinkedPosts,
    private val gate: PrefetchGate,
    private val focalPoints: FocalPoints,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val planner = PrefetchPlanner()
    private val queue = PrefetchQueue<MediaLoad>(maxRunning = 4, maxWaiting = 40)

    /**
     * The row at [index] of a list of [count] rows is showing: loads the media of the rows around
     * it. [itemAt] must not trigger loading (a paged list's `peek`); a row that isn't there yet is
     * left for later.
     */
    fun showing(index: Int, count: Int, itemAt: (Int) -> FeedItem?) {
        if (!gate.allowed()) return
        val rows = planner.plan(index, count) { itemAt(it)?.post?.id }
        if (rows.isEmpty()) return
        start(queue.add(rows.flatMap { itemAt(it)?.mediaLoads().orEmpty() }))
    }

    private fun start(loads: List<MediaLoad>) {
        for (load in loads) {
            scope.launch {
                try {
                    perform(load)
                } finally {
                    start(queue.finish(load))
                }
            }
        }
    }

    private suspend fun perform(load: MediaLoad) {
        when (load) {
            is MediaLoad.Image -> fetch(load.url, load.cropped)
            is MediaLoad.VideoFrame -> VideoPosters.load(load.url)
            is MediaLoad.LinkPage -> {
                val found = previews.load(load.url) as? LinkPreviews.Result.Found
                // The card's picture is what makes its row tall: next in line, ahead of rows further down.
                found?.preview?.imageUrl?.let { start(queue.add(listOf(MediaLoad.Image(it, cropped = true)))) }
            }
            is MediaLoad.Quote -> {
                val found = try {
                    quotes.load(load.url) as? LinkedPosts.Result.Found
                } catch (e: CancellationException) {
                    throw e
                } catch (_: GhostException) {
                    null
                } catch (_: SocialWebException) {
                    null
                }
                found?.let { start(queue.add(it.item.mediaLoads(quoted = true))) }
            }
        }
    }

    private suspend fun fetch(url: String, cropped: Boolean) {
        val request = ImageRequest.Builder(context)
            .data(url)
            // Only the disk cache is wanted, so decode as little as possible and keep the bitmap out of memory.
            .size(Size(1, 1))
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        loaders.general.execute(request)
        // A cropped image shows once its focal point is known (CropImage): worked out now, from the cached file, so the row doesn't wait for it.
        if (cropped && focalPoints.isEnabled()) focalPoints.focalPoint(url)
    }
}

/** Provided once signed in; null in previews, where nothing is loaded ahead. */
val LocalMediaPrefetcher = staticCompositionLocalOf<MediaPrefetcher?> { null }

/**
 * Loads the media of the rows around the post at [index] of [posts] when its row composes (the
 * moment it scrolls into view). Call it from the row's item.
 */
@Composable
fun PrefetchAround(index: Int, posts: LazyPagingItems<FeedItem>) {
    val prefetcher = LocalMediaPrefetcher.current ?: return
    LaunchedEffect(index, posts.itemCount) {
        prefetcher.showing(index, posts.itemCount) { posts.peek(it) }
    }
}

/** The same for a list held whole, such as a thread's posts top to bottom. */
@Composable
fun PrefetchAround(index: Int, posts: List<FeedItem>) {
    val prefetcher = LocalMediaPrefetcher.current ?: return
    LaunchedEffect(index, posts.size) {
        prefetcher.showing(index, posts.size) { posts.getOrNull(it) }
    }
}

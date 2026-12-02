package co.magicpages.socialweb.ui.posts

import androidx.paging.PagingSource.LoadResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The load ended after [EmptyPageReader.maxEmptyPages] empty pages, or when the next one would have run past
 * [EmptyPageReader.maxWait], with more behind them. It is the paging layer's marker for the list to offer
 * "Look further back": `LoadState.Error` holding this stops Paging from loading on, and `retry()` resumes
 * from the page after the empty ones.
 */
class StoppedOnEmptyPages : Exception("Pages of the list had nothing to show; more are available.")

/**
 * Reads on through empty pages that have a next cursor, within one load. The service gives such pages for an
 * account on another server: it reads one page of that account's outbox, where posts, replies and reposts come
 * mixed, and keeps only what the tab shows. An account that mostly replies has pages of nothing in its Posts
 * tab, and one that rarely replies in its Replies tab.
 *
 * Paging 3.5 (`PageFetcherSnapshot.doLoad`) goes on appending by itself while fewer items than
 * `PagingConfig.prefetchDistance` are loaded, which an empty page never changes. Returned as they come, empty
 * pages with a next key would turn into one request after another until the outbox ends, with no way to stop
 * them. So this reads on within a budget instead, and when the budget runs out with more available it returns
 * [LoadResult.Error] holding [StoppedOnEmptyPages]. That is the one result Paging doesn't load past. The retry
 * that follows asks the source for the key it stopped at, so [load] swaps it for the cursor of the page not
 * read yet.
 *
 * Each page can take the service 5 to 9 seconds (mastodon.social), so reading is bounded by count and by time:
 * another page is read only while, at the pace so far, it would arrive within [maxWait]. These are the limits
 * of the iOS app, which reads 20 outbox items per page, 200 at most.
 *
 * One reader per paging source. Not for concurrent loads; Paging runs one per direction, and these sources
 * load only forward.
 */
class EmptyPageReader<Item : Any>(
    val maxEmptyPages: Int = MaxEmptyPages,
    val maxWait: Duration = MaxEmptyWait,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    /** Where a stopped load went on from: Paging asks for [key] again on retry, the next page to read is [cursor]. */
    private class Stop(val key: String?, val cursor: String)

    private var stop: Stop? = null

    /** Reads the page at [key], and the ones after it while they are empty and the budget allows. */
    suspend fun load(
        key: String?,
        read: suspend (cursor: String?) -> LoadResult.Page<String, Item>,
    ): LoadResult<String, Item> {
        var cursor = stop?.takeIf { it.key == key }?.cursor ?: key
        stop = null
        val started = timeSource.markNow()
        var requests = 0
        while (true) {
            val page = read(cursor)
            requests++
            val next = page.nextKey
            if (page.data.isNotEmpty() || next == null) return page
            val elapsed = started.elapsedNow()
            if (requests >= maxEmptyPages || elapsed + elapsed / requests > maxWait) {
                stop = Stop(key, next)
                return LoadResult.Error(StoppedOnEmptyPages())
            }
            cursor = next
        }
    }

    companion object {
        const val MaxEmptyPages = 10
        val MaxEmptyWait = 12.seconds
    }
}

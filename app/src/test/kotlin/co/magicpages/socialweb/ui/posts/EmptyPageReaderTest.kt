package co.magicpages.socialweb.ui.posts

import androidx.paging.LoadState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.paging.PagingSource
import androidx.paging.PagingState
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyPageReaderTest {
    /**
     * An outbox of numbered pages: page 0 has no cursor, page n has "pn". Only [filled] pages have an
     * item (their own number), and each read takes [secondsPerPage] of [time].
     */
    private class Outbox(
        private val time: TestTimeSource = TestTimeSource(),
        private val secondsPerPage: Int = 0,
        private val filled: Set<Int> = emptySet(),
        var lastPage: Int = 99,
    ) {
        val reads = CopyOnWriteArrayList<String?>()

        fun read(cursor: String?): PagingSource.LoadResult.Page<String, Int> {
            reads += cursor
            val number = cursor?.removePrefix("p")?.toInt() ?: 0
            time += secondsPerPage.seconds
            return PagingSource.LoadResult.Page(
                data = if (number in filled) listOf(number) else emptyList(),
                prevKey = null,
                nextKey = if (number < lastPage) "p${number + 1}" else null,
            )
        }
    }

    private fun PagingSource.LoadResult<String, Int>.page() = this as PagingSource.LoadResult.Page

    private fun PagingSource.LoadResult<String, Int>.assertStopped() {
        assertTrue("expected a stop, got $this", this is PagingSource.LoadResult.Error && throwable is StoppedOnEmptyPages)
    }

    @Test
    fun `reads past empty pages to the first one with items`() = runTest {
        val outbox = Outbox(filled = setOf(3))

        val page = EmptyPageReader<Int>().load(null, outbox::read).page()

        assertEquals(listOf(3), page.data)
        assertEquals("p4", page.nextKey)
        assertEquals(listOf(null, "p1", "p2", "p3"), outbox.reads)
    }

    @Test
    fun `a page with items is returned as it is`() = runTest {
        val outbox = Outbox(filled = setOf(0))

        val page = EmptyPageReader<Int>().load(null, outbox::read).page()

        assertEquals(listOf(0), page.data)
        assertEquals(1, outbox.reads.size)
    }

    @Test
    fun `stops after the page cap, with the rest of the list still available`() = runTest {
        val outbox = Outbox()

        EmptyPageReader<Int>().load(null, outbox::read).assertStopped()

        assertEquals(EmptyPageReader.MaxEmptyPages, outbox.reads.size)
    }

    @Test
    fun `resuming reads on from the page after the ones it stopped at`() = runTest {
        val outbox = Outbox(filled = setOf(12))
        val reader = EmptyPageReader<Int>()
        reader.load(null, outbox::read).assertStopped()

        // Paging asks for the same key again when the user retries.
        val page = reader.load(null, outbox::read).page()

        assertEquals(listOf(12), page.data)
        assertEquals(List(13) { if (it == 0) null else "p$it" }, outbox.reads)
    }

    @Test
    fun `a stop is used once, by the key it stopped at`() = runTest {
        val outbox = Outbox(filled = setOf(15))
        val reader = EmptyPageReader<Int>()
        reader.load("p3", outbox::read).assertStopped()
        assertEquals("p3", outbox.reads.first())
        assertEquals("p12", outbox.reads.last())
        outbox.reads.clear()

        reader.load("p3", outbox::read).page()
        assertEquals("p13", outbox.reads.first())
        outbox.reads.clear()

        // The stop was used up by the resume: a later load of this key starts where it says.
        reader.load("p3", outbox::read).assertStopped()
        assertEquals("p3", outbox.reads.first())
    }

    @Test
    fun `stops when the next page would arrive after the wait`() = runTest {
        // 6 s a page: after two pages 12 s have passed, and a third at that pace would end at 18 s.
        val time = TestTimeSource()
        val outbox = Outbox(time, secondsPerPage = 6)

        EmptyPageReader<Int>(timeSource = time).load(null, outbox::read).assertStopped()

        assertEquals(listOf(null, "p1"), outbox.reads)
    }

    @Test
    fun `stops after one slow page when a second would not fit`() = runTest {
        val time = TestTimeSource()
        val outbox = Outbox(time, secondsPerPage = 9)

        EmptyPageReader<Int>(timeSource = time).load(null, outbox::read).assertStopped()

        assertEquals(1, outbox.reads.size)
    }

    @Test
    fun `reads a second slow page as long as it fits the wait`() = runTest {
        val time = TestTimeSource()
        val outbox = Outbox(time, secondsPerPage = 5, filled = setOf(1))

        val page = EmptyPageReader<Int>(timeSource = time).load(null, outbox::read).page()

        assertEquals(listOf(1), page.data)
    }

    @Test
    fun `the end of the list is a page, not a stop`() = runTest {
        val outbox = Outbox(lastPage = 4)

        val page = EmptyPageReader<Int>().load(null, outbox::read).page()

        assertTrue(page.data.isEmpty())
        assertEquals(null, page.nextKey)
        assertEquals(5, outbox.reads.size)
    }

    // The two tests below run the real Pager, to see what Paging does with empty pages.

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun TestScope.presenterOf(pager: Pager<String, Int>): PagingDataPresenter<Int> {
        val presenter = object : PagingDataPresenter<Int>(mainContext = UnconfinedTestDispatcher(testScheduler)) {
            override suspend fun presentPagingDataEvent(event: PagingDataEvent<Int>) = Unit
        }
        backgroundScope.launch { pager.flow.collect { presenter.collectFrom(it) } }
        return presenter
    }

    private fun sourceOf(read: suspend (String?) -> PagingSource.LoadResult<String, Int>) = Pager(
        PagingConfig(pageSize = 20, enablePlaceholders = false),
    ) {
        object : PagingSource<String, Int>() {
            override suspend fun load(params: LoadParams<String>) = read(params.key)
            override fun getRefreshKey(state: PagingState<String, Int>): String? = null
        }
    }

    @Test
    fun `paging appends through empty pages by itself until the list ends`() = runTest {
        val outbox = Outbox(lastPage = 30)
        val presenter = presenterOf(sourceOf { outbox.read(it) })

        presenter.loadStateFlow.first { it?.source?.append?.endOfPaginationReached == true }

        // Nothing scrolled or asked: the 31 reads are all Paging's own.
        assertEquals(31, outbox.reads.size)
    }

    @Test
    fun `paging stops at the marker, and retry reads on from there`() = runTest {
        val outbox = Outbox(filled = setOf(12), lastPage = 25)
        val reader = EmptyPageReader<Int>()
        val presenter = presenterOf(sourceOf { reader.load(it, outbox::read) })

        // Nothing on the first ten pages: the refresh stops.
        val refreshStopped = presenter.loadStateFlow.first { it?.source?.refresh is LoadState.Error }
        assertTrue((refreshStopped!!.source.refresh as LoadState.Error).error is StoppedOnEmptyPages)
        // Paging doesn't go on by itself.
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(10, outbox.reads.size)

        // The retry takes up at page 10 and finds an item on 12. The list shows it, which is what asks
        // Paging for more (the screen reads each item it composes); with the list short of a screenful
        // Paging appends, and the next ten pages are empty too, so the append stops.
        presenter.retry()
        presenter.loadStateFlow.first { it?.source?.refresh is LoadState.NotLoading && presenter.size == 1 }
        presenter.get(0)
        val appendStopped = presenter.loadStateFlow.first { it?.source?.append is LoadState.Error }
        assertTrue((appendStopped!!.source.append as LoadState.Error).error is StoppedOnEmptyPages)
        assertEquals(listOf(12), presenter.snapshot().items)
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(23, outbox.reads.size)

        // Page 25 is the last one: the retry ends the list.
        presenter.retry()
        presenter.loadStateFlow.first { it?.source?.append?.endOfPaginationReached == true }
        assertEquals(26, outbox.reads.size)
        assertEquals(listOf(12), presenter.snapshot().items)
    }
}

package co.magicpages.socialweb.data.media

/**
 * Picks which rows of a list to load media for, ahead of the scroll. When the row at `showing`
 * comes into view, the [lookahead] rows after it are planned, then the [lookbehind] rows before it
 * (for scrolling back up). Each row is planned once: its media are in the caches by then, or its
 * row loads them itself.
 *
 * Rows are addressed by index and identified by a stable id, so the list can be a paged one that
 * is never held as a whole.
 */
class PrefetchPlanner(
    val lookahead: Int = DefaultLookahead,
    val lookbehind: Int = DefaultLookbehind,
    /** How many rows are remembered as planned; beyond it the memory starts over. */
    val memory: Int = DefaultMemory,
) {
    private val planned = HashSet<String>()

    /**
     * The indices to load media for now, nearest first: the rows after [showing], then the rows
     * before it, nearest to it first. Rows with no id yet ([idAt] returns null, a page still
     * loading) are left out and stay unplanned. The row at [showing] is on screen and loads its
     * own, so it only gets marked as planned.
     */
    @Synchronized
    fun plan(showing: Int, count: Int, idAt: (Int) -> String?): List<Int> {
        if (showing !in 0 until count) return emptyList()
        idAt(showing)?.let(planned::add)
        val result = ArrayList<Int>()
        for (index in window(showing, count)) {
            val id = idAt(index) ?: continue
            if (planned.add(id)) result.add(index)
        }
        if (planned.size > memory) planned.clear()
        return result
    }

    /** Forgets what was planned, after the caches were cleared. */
    @Synchronized
    fun reset() = planned.clear()

    /** The indices around [showing] that are worth looking at, in the order to load them. */
    fun window(showing: Int, count: Int): List<Int> {
        val after = (showing + 1)..minOf(showing + lookahead, count - 1)
        val before = (showing - 1) downTo maxOf(showing - lookbehind, 0)
        return after.toList() + before.toList()
    }

    companion object {
        const val DefaultLookahead = 8
        const val DefaultLookbehind = 2
        const val DefaultMemory = 2000
    }
}

/**
 * The loads waiting and running: at most [maxRunning] at a time. Newly added loads go ahead of the
 * ones already waiting (they are for the rows nearest the screen now), and beyond [maxWaiting] the
 * oldest waiting ones are dropped (their rows have likely scrolled by and load themselves if they
 * show). A load already waiting or running isn't added twice.
 *
 * Not thread safe; the caller serialises access.
 */
class PrefetchQueue<T : Any>(
    val maxRunning: Int = 4,
    val maxWaiting: Int = 40,
) {
    private val waiting = ArrayDeque<T>()
    private val running = HashSet<T>()

    val waitingCount: Int get() = waiting.size
    val runningCount: Int get() = running.size

    /** Adds [items] (nearest first) and returns the ones to start now. */
    fun add(items: List<T>): List<T> {
        val fresh = LinkedHashSet<T>()
        for (item in items) if (item !in running && item !in waiting) fresh.add(item)
        waiting.addAll(0, fresh)
        while (waiting.size > maxWaiting) waiting.removeLast()
        return startable()
    }

    /** Marks [item] done and returns the loads to start in its place. */
    fun finish(item: T): List<T> {
        running.remove(item)
        return startable()
    }

    private fun startable(): List<T> {
        val started = ArrayList<T>()
        while (running.size < maxRunning && waiting.isNotEmpty()) {
            val item = waiting.removeFirst()
            running.add(item)
            started.add(item)
        }
        return started
    }
}

package co.magicpages.socialweb.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

class PrefetchPlanningTest {
    private fun ids(count: Int): (Int) -> String? = { "post-$it" }

    @Test
    fun `the window is the next rows nearest first, then the rows before`() {
        val planner = PrefetchPlanner(lookahead = 3, lookbehind = 2)

        assertEquals(listOf(11, 12, 13, 9, 8), planner.window(showing = 10, count = 100))
    }

    @Test
    fun `the window stops at both ends of the list`() {
        val planner = PrefetchPlanner(lookahead = 8, lookbehind = 2)

        assertEquals(listOf(1, 2), planner.window(showing = 0, count = 3))
        assertEquals(listOf(1, 0), planner.window(showing = 2, count = 3))
        assertEquals(emptyList<Int>(), planner.window(showing = 0, count = 1))
    }

    @Test
    fun `a row is planned once, however often a neighbour shows`() {
        val planner = PrefetchPlanner(lookahead = 3, lookbehind = 1)

        assertEquals(listOf(6, 7, 8, 4), planner.plan(5, 50, ids(50)))
        // The next row shows: only the row that came into the window is new.
        assertEquals(listOf(9), planner.plan(6, 50, ids(50)))
        assertEquals(emptyList<Int>(), planner.plan(6, 50, ids(50)))
    }

    @Test
    fun `the row showing is marked planned, so a neighbour doesn't load what is on screen`() {
        val planner = PrefetchPlanner(lookahead = 2, lookbehind = 2)

        planner.plan(5, 50, ids(50))
        // Row 6 shows next: 5 was on screen and 7 is planned already, so only 8 is new.
        assertEquals(listOf(8), planner.plan(6, 50, ids(50)))
    }

    @Test
    fun `rows that have no id yet stay unplanned until they arrive`() {
        val planner = PrefetchPlanner(lookahead = 4, lookbehind = 0)
        var loaded = 7
        val idAt = { index: Int -> if (index < loaded) "post-$index" else null }

        assertEquals(listOf(6), planner.plan(5, 10, idAt))
        loaded = 10
        assertEquals(listOf(7, 8, 9), planner.plan(5, 10, idAt))
    }

    @Test
    fun `an index outside the list plans nothing`() {
        val planner = PrefetchPlanner()

        assertEquals(emptyList<Int>(), planner.plan(-1, 10, ids(10)))
        assertEquals(emptyList<Int>(), planner.plan(10, 10, ids(10)))
    }

    @Test
    fun `the planner starts over once its memory is full, and when reset`() {
        val planner = PrefetchPlanner(lookahead = 3, lookbehind = 0, memory = 3)

        assertEquals(listOf(1, 2, 3), planner.plan(0, 10, ids(10)))
        // 4 ids were remembered, past the limit of 3: everything is forgotten.
        assertEquals(listOf(1, 2, 3), planner.plan(0, 10, ids(10)))

        val roomy = PrefetchPlanner(lookahead = 2, lookbehind = 0)
        roomy.plan(0, 10, ids(10))
        roomy.reset()
        assertEquals(listOf(1, 2), roomy.plan(0, 10, ids(10)))
    }

    @Test
    fun `the queue runs at most maxRunning loads and starts the next as one finishes`() {
        val queue = PrefetchQueue<String>(maxRunning = 2, maxWaiting = 10)

        assertEquals(listOf("a", "b"), queue.add(listOf("a", "b", "c", "d")))
        assertEquals(2, queue.waitingCount)
        assertEquals(listOf("c"), queue.finish("a"))
        assertEquals(listOf("d"), queue.finish("b"))
        assertEquals(emptyList<String>(), queue.finish("c"))
        assertEquals(1, queue.runningCount)
    }

    @Test
    fun `newer loads go ahead of those waiting, and none is queued twice`() {
        val queue = PrefetchQueue<String>(maxRunning = 1, maxWaiting = 10)

        queue.add(listOf("a", "b", "c"))
        // "a" runs, "b" and "c" wait; "x" and "y" are for rows nearer the screen now, "c" is already waiting.
        assertEquals(emptyList<String>(), queue.add(listOf("x", "y", "c", "a")))
        assertEquals(listOf("x"), queue.finish("a"))
        assertEquals(listOf("y"), queue.finish("x"))
        assertEquals(listOf("b"), queue.finish("y"))
        assertEquals(listOf("c"), queue.finish("b"))
        assertEquals(emptyList<String>(), queue.finish("c"))
    }

    @Test
    fun `beyond maxWaiting the oldest waiting loads are dropped`() {
        val queue = PrefetchQueue<Int>(maxRunning = 1, maxWaiting = 3)

        queue.add(listOf(0))
        queue.add(listOf(1, 2))
        queue.add(listOf(3, 4))

        // Waiting is now 3, 4, 1 (2 was the oldest and fell off the end).
        assertEquals(3, queue.waitingCount)
        assertEquals(listOf(3), queue.finish(0))
        assertEquals(listOf(4), queue.finish(3))
        assertEquals(listOf(1), queue.finish(4))
        assertEquals(emptyList<Int>(), queue.finish(1))
    }
}

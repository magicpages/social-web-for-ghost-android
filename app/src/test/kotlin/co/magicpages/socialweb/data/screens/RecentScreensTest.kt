package co.magicpages.socialweb.data.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentScreensTest {
    private var time = 0L
    private val screens = RecentScreens { time }

    @Test
    fun `a screen is kept for an hour after it was last opened`() {
        screens.put("a", "one")
        time = RecentScreens.Lifetime - 1
        assertEquals("one", screens.get<String>("a"))
        // Opening it again restarts the hour.
        time += RecentScreens.Lifetime - 1
        assertEquals("one", screens.get<String>("a"))
        time += RecentScreens.Lifetime
        assertNull(screens.get<String>("a"))
    }

    @Test
    fun `the least recently opened screen goes first beyond the capacity`() {
        repeat(RecentScreens.Capacity) { time = it.toLong(); screens.put("k$it", it) }
        time = 100
        screens.get<Int>("k0")
        time = 101
        screens.put("new", -1)
        assertEquals(0, screens.get<Int>("k0"))
        assertNull(screens.get<Int>("k1"))
    }

    @Test
    fun `a forgotten screen and one of another type are not returned`() {
        screens.put("a", "one")
        assertNull(screens.get<Int>("a"))
        screens.forget("a")
        assertNull(screens.get<String>("a"))
    }
}

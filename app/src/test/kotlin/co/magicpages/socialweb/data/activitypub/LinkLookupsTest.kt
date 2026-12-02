package co.magicpages.socialweb.data.activitypub

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkLookupsTest {
    @Test
    fun `a lookup that finds nothing does not end the wait for the other`() = runTest {
        val found = firstFound(6.seconds, listOf<suspend () -> String?>({ null }, { delay(2_000); "profile" }))
        assertEquals("profile", found)
    }

    @Test
    fun `the first lookup to find something wins and the slower one is cancelled`() = runTest {
        var finished = false
        val found = firstFound(
            6.seconds,
            listOf<suspend () -> String?>({ delay(5_000); finished = true; "post" }, { delay(1_000); "profile" }),
        )
        assertEquals("profile", found)
        assertEquals(false, finished)
    }

    @Test
    fun `nothing found is null`() = runTest {
        assertNull(firstFound(6.seconds, listOf<suspend () -> String?>({ null }, { null })))
    }

    @Test
    fun `a lookup that takes too long is given up on`() = runTest {
        assertNull(firstFound(6.seconds, listOf<suspend () -> String?>({ delay(10_000); "late" })))
    }
}

package co.magicpages.socialweb.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocalPointTest {
    private fun face(left: Float, top: Float, right: Float, bottom: Float, confidence: Float = 0.9f) =
        DetectedFace(FocalBox(left, top, right, bottom), confidence)

    private fun assertAt(expectedX: Float, expectedY: Float, point: FocalPoint?) {
        val at = point as? FocalPoint.At ?: throw AssertionError("expected a point, got $point")
        assertEquals(expectedX, at.x, 0.001f)
        assertEquals(expectedY, at.y, 0.001f)
    }

    @Test
    fun `no faces leaves the decision to the saliency`() {
        assertNull(focusOnFaces(emptyList()))
    }

    @Test
    fun `a face the detector is unsure of does not count`() {
        assertNull(focusOnFaces(listOf(face(0.4f, 0.2f, 0.6f, 0.6f, confidence = 0.3f))))
    }

    @Test
    fun `one face gives the middle of its box`() {
        assertAt(0.6f, 0.4f, focusOnFaces(listOf(face(0.5f, 0.2f, 0.7f, 0.6f))))
    }

    @Test
    fun `a small face in the background does not pull the crop off the person in front`() {
        val front = face(0.5f, 0.2f, 0.7f, 0.6f)
        val behind = face(0f, 0f, 0.1f, 0.1f)

        assertAt(0.6f, 0.4f, focusOnFaces(listOf(behind, front)))
    }

    @Test
    fun `faces of similar size are centered together`() {
        val left = face(0.1f, 0.2f, 0.3f, 0.4f)
        val right = face(0.7f, 0.2f, 0.9f, 0.4f)

        assertAt(0.5f, 0.3f, focusOnFaces(listOf(left, right)))
    }

    @Test
    fun `stored points come back as they were written`() {
        val store = FocalPointStore()
        store["https://a.example/1.jpg"] = FocalPoint.At(0.25f, 0.75f)
        store["https://a.example/2.jpg"] = FocalPoint.Center

        val read = FocalPointStore.decode(store.encode())

        assertEquals(FocalPoint.At(0.25f, 0.75f), read["https://a.example/1.jpg"])
        assertEquals(FocalPoint.Center, read["https://a.example/2.jpg"])
        assertNull(read["https://a.example/3.jpg"])
    }

    @Test
    fun `an unreadable line in the file loses only itself`() {
        val read = FocalPointStore.decode("https://a.example/1.jpg\t0.5\tnope\n\nhttps://a.example/2.jpg\t0.1\t0.2\n")

        assertNull(read["https://a.example/1.jpg"])
        assertEquals(FocalPoint.At(0.1f, 0.2f), read["https://a.example/2.jpg"])
    }

    @Test
    fun `past the limit the oldest quarter goes first`() {
        val store = FocalPointStore(limit = 8)
        for (i in 1..8) store["u$i"] = FocalPoint.Center
        assertEquals(8, store.size)

        store["u9"] = FocalPoint.Center

        assertEquals(7, store.size)
        assertNull(store["u1"])
        assertNull(store["u2"])
        assertTrue(store["u3"] != null && store["u9"] != null)
    }

    @Test
    fun `working an address out again does not make it the newest`() {
        val store = FocalPointStore(limit = 4)
        for (i in 1..4) store["u$i"] = FocalPoint.Center
        store["u1"] = FocalPoint.At(0.5f, 0.5f)

        store["u5"] = FocalPoint.Center

        // The oldest, u1, goes although it was just rewritten.
        assertNull(store["u1"])
        assertTrue(store["u2"] != null)
    }
}

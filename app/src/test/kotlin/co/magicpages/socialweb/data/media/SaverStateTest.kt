package co.magicpages.socialweb.data.media

import android.net.ConnectivityManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaverStateTest {
    @Test
    fun `nothing is held back by default`() {
        val state = SaverState()

        assertFalse(state.saving)
        assertTrue(state.playsVideo)
        assertTrue(state.playsAnimatedImages())
    }

    @Test
    fun `battery saver and data saver each stop timeline videos and animated images`() {
        for (state in listOf(SaverState(lowPower = true), SaverState(dataSaver = true))) {
            assertTrue(state.saving)
            assertFalse(state.playsVideo)
            assertFalse(state.playsAnimatedImages())
        }
    }

    @Test
    fun `an image the person opened still plays while saving`() {
        // Full screen and the GIF picker pass pausesWhenSaving = false.
        assertTrue(SaverState(lowPower = true, dataSaver = true).playsAnimatedImages(pausesWhenSaving = false))
    }

    @Test
    fun `removed animations stop everything, full screen included`() {
        val state = SaverState(reduceMotion = true)

        assertFalse(state.saving)
        assertFalse(state.playsVideo)
        assertFalse(state.playsAnimatedImages())
        assertFalse(state.playsAnimatedImages(pausesWhenSaving = false))
    }

    @Test
    fun `data saver counts only on a metered network`() {
        assertTrue(dataSaverActive(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED, metered = true))
        // The person let this app past Data Saver in the background; it is still on.
        assertTrue(dataSaverActive(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED, metered = true))
        assertFalse(dataSaverActive(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED, metered = false))
        assertFalse(dataSaverActive(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED, metered = true))
    }
}

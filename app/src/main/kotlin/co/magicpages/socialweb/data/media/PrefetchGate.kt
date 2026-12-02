package co.magicpages.socialweb.data.media

import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether loading media ahead of the scroll is allowed right now. It spends data and battery on
 * rows the reader may never reach, so it waits for an unmetered network (which is also how Data
 * Saver shows up: it only restricts metered ones) and for Battery Saver to be off. Rows then load
 * their own media when they show, as they did before.
 */
@Singleton
class PrefetchGate @Inject constructor(@ApplicationContext private val context: Context) {
    private val connectivity = context.getSystemService<ConnectivityManager>()
    private val power = context.getSystemService<PowerManager>()

    fun allowed(): Boolean {
        // No answer from the system: assume the cautious one.
        val metered = connectivity?.isActiveNetworkMetered ?: return false
        return !metered && power?.isPowerSaveMode != true
    }
}

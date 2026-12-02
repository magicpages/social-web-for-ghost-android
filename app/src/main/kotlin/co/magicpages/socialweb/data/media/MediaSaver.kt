package co.magicpages.socialweb.data.media

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.compositionLocalOf
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Whether the device is saving battery (Battery Saver), saving data (Data Saver, on a metered network)
 * or has animations removed. While it is, timelines do less with media:
 *
 * - videos and animated images do not play by themselves ([playsVideo], [playsAnimatedImages]);
 * - Mastodon images load as their servers' small copies (see [ImageVariants.pixelSize]), and full
 *   size only when opened;
 * - in Battery Saver, images are not looked at for Smart image cropping ([lowPower]).
 *
 * Removed animations stop animated images and video autoplay everywhere, full screen included.
 * Matches iOS's `DataSaver` and its Reduce Motion handling.
 */
data class SaverState(
    val lowPower: Boolean = false,
    val dataSaver: Boolean = false,
    val reduceMotion: Boolean = false,
) {
    /** Either saver is on. */
    val saving: Boolean get() = lowPower || dataSaver

    /** Timeline videos may start by themselves. */
    val playsVideo: Boolean get() = !saving && !reduceMotion

    /**
     * An animated image may move. [pausesWhenSaving] is off where the person asked for the image
     * (full screen, the GIF picker): only removed animations hold it still there.
     */
    fun playsAnimatedImages(pausesWhenSaving: Boolean = true): Boolean =
        !reduceMotion && !(pausesWhenSaving && saving)
}

/**
 * Data Saver counts only where it applies: on a metered network, as Android itself restricts only
 * those. [restrictBackgroundStatus] is [ConnectivityManager.getRestrictBackgroundStatus]; an app the
 * person let past Data Saver ("whitelisted") still sits behind a Data Saver they turned on.
 */
fun dataSaverActive(restrictBackgroundStatus: Int, metered: Boolean): Boolean =
    metered && restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED

/** What views read to follow the saver modes; the default (nothing saved) is for previews and tests. */
val LocalSaverState = compositionLocalOf { SaverState() }

/** Whether the system's animations are on; "Remove animations" (animator duration scale 0) turns them off. */
fun animationsOn(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

/** Keeps [state] current for the life of the process; the listeners are never removed. */
@Singleton
class MediaSaver @Inject constructor(@ApplicationContext private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<SaverState> = _state.asStateFlow()

    init {
        val refresh = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val filter = IntentFilter().apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED)
        }
        ContextCompat.registerReceiver(context, refresh, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        // Moving between Wi-Fi and mobile data changes whether Data Saver applies.
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
            override fun onLost(network: Network) = refresh()
        })

        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = refresh()
            },
        )
    }

    private fun refresh() = _state.update { read() }

    private fun read() = SaverState(
        lowPower = power.isPowerSaveMode,
        dataSaver = dataSaverActive(connectivity.restrictBackgroundStatus, connectivity.isActiveNetworkMetered),
        reduceMotion = !animationsOn(context.contentResolver),
    )
}

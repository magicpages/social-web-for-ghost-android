package co.magicpages.socialweb.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.media.FaceDetector
import android.os.PowerManager
import android.os.SystemClock
import co.magicpages.socialweb.data.settings.AppSettings
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Each image's focal point (see [FocalPoint]), worked out once on this device and kept, by address, in memory
 * and in the cache folder. An image waits for its point before it shows, so it doesn't move once on screen
 * (`CropImage`), but never longer than [DefaultWait]: past that it shows centered and the answer is kept for
 * next time. Android's face detector and the [salientPoint] heuristic both run on a thread of their own, one
 * image at a time, so a call that hangs can't hold up image decoding or network requests; while one has run for
 * [STUCK_AFTER], images show centered instead of queueing behind it. Matches iOS's `FocalPoints`.
 */
@Singleton
class FocalPoints @Inject constructor(
    @ApplicationContext private val context: Context,
    private val loaders: ImageLoaders,
    private val settings: AppSettings,
) {
    /** The Settings switch. See [isEnabled] for what else decides. */
    val setting: StateFlow<Boolean> = settings.smartCrop

    /** Whether images are cropped around their focal points: not in battery saver, when they aren't looked at. */
    fun isEnabled(): Boolean = settings.smartCrop.value && context.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true

    private val lock = Any()
    private val store by lazy { FocalPointStore.decode(runCatching { file.readText() }.getOrDefault("")) }
    private val running = HashMap<String, Deferred<FocalPoint>>()
    private val file get() = File(context.cacheDir, FILE_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var saveJob: Job? = null

    /** One thread for the analysis, so no other work waits on it. */
    private val analysisThread = Executors.newSingleThreadExecutor { task ->
        Thread(task, "focal-points").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /** When the analysis now running began, in [SystemClock.elapsedRealtime]; 0 when none runs. */
    private val runningSince = AtomicLong(0)

    /** The focal point already worked out for [url]'s image, if it has been. */
    fun cached(url: String): FocalPoint? = synchronized(lock) { store[url] }

    /**
     * [url]'s image's focal point: kept, or worked out now from the image itself, read through the app's image
     * cache at the small size the analysis uses. Asked again while it's being worked out, the same work is
     * joined. The middle when that takes longer than [waitingAtMost], downloading included, or when the
     * analysis seems stuck.
     */
    suspend fun focalPoint(url: String, waitingAtMost: Duration = DefaultWait): FocalPoint {
        val task = synchronized(lock) {
            store[url]?.let { return it }
            running[url] ?: if (isStuck()) return FocalPoint.Center else start(url)
        }
        return withTimeoutOrNull(waitingAtMost) { task.await() } ?: FocalPoint.Center
    }

    private fun isStuck(): Boolean {
        val since = runningSince.get()
        return since != 0L && SystemClock.elapsedRealtime() - since > STUCK_AFTER.inWholeMilliseconds
    }

    /** Called with [lock] held. The task outlives whoever asked: its answer is kept even after they gave up. */
    private fun start(url: String): Deferred<FocalPoint> {
        val task = scope.async {
            val bitmap = load(url)
            if (bitmap == null) {
                // Not kept: a failed download is worth another try.
                synchronized(lock) { running.remove(url) }
                return@async FocalPoint.Center
            }
            val point = withContext(analysisThread) {
                runningSince.set(SystemClock.elapsedRealtime())
                try {
                    analyze(bitmap)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    FocalPoint.Center
                } finally {
                    runningSince.set(0)
                }
            }
            synchronized(lock) {
                running.remove(url)
                store[url] = point
            }
            scheduleSave()
            point
        }
        running[url] = task
        return task
    }

    /** The image as a software bitmap of at most [ANALYSIS_SIZE] on its longest side; null when it can't be fetched or decoded. */
    private suspend fun load(url: String): Bitmap? = try {
        val request = ImageRequest.Builder(context).data(url).size(ANALYSIS_SIZE).allowHardware(false).build()
        (loaders.general.execute(request) as? SuccessResult)?.image?.toBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Saves a few seconds after the last change, not after each image. */
    private fun scheduleSave() {
        synchronized(lock) {
            saveJob?.cancel()
            saveJob = scope.launch(Dispatchers.IO) {
                delay(SAVE_DELAY)
                val text = synchronized(lock) { store.encode() }
                runCatching {
                    val target = file
                    val temporary = File(target.parentFile, "$FILE_NAME.tmp")
                    temporary.writeText(text)
                    temporary.renameTo(target)
                }
            }
        }
    }

    companion object {
        /** How long an image waits for its focal point before it shows centered. Analysis itself takes milliseconds. */
        val DefaultWait = 2.seconds

        /** The reader view's cover waits less, so a slow image doesn't hold up the article. */
        val ReaderCoverWait = 1.5.seconds

        /** The longest side of the copy that's looked at. */
        const val ANALYSIS_SIZE = 512

        /** An analysis takes milliseconds; one running this long has stopped, and the queue behind it won't move. */
        private val STUCK_AFTER = 10.seconds

        private val SAVE_DELAY = 3.seconds

        private const val FILE_NAME = "focal_points.txt"

        /** The side of the grid [salientPoint] works on. */
        private const val SALIENCY_SIZE = 64

        /** The most faces looked for in a picture. */
        private const val MAX_FACES = 8

        /** Faces first (the larger ones), then what stands out, then the middle. */
        internal fun analyze(original: Bitmap): FocalPoint {
            val image = scaledToFit(original, ANALYSIS_SIZE)
            faces(image)?.let { return it }
            val grid = scaledToFit(image, SALIENCY_SIZE)
            val pixels = IntArray(grid.width * grid.height)
            grid.getPixels(pixels, 0, grid.width, 0, 0, grid.width, grid.height)
            return salientPoint(pixels, grid.width, grid.height)
        }

        private fun scaledToFit(bitmap: Bitmap, longest: Int): Bitmap {
            val side = maxOf(bitmap.width, bitmap.height)
            if (side <= longest) return bitmap
            val scale = longest.toFloat() / side
            return Bitmap.createScaledBitmap(
                bitmap,
                maxOf(1, (bitmap.width * scale).toInt()),
                maxOf(1, (bitmap.height * scale).toInt()),
                true,
            )
        }

        /**
         * The platform's face detector (no Google services, so it also runs on F-Droid builds): it wants an
         * RGB_565 bitmap of even width, and reports each face as the midpoint between its eyes and the distance
         * between them, which gives a rough box: a little wider than the eyes' spread, from above the brows to
         * below the chin.
         */
        private fun faces(image: Bitmap): FocalPoint? {
            val width = image.width and 1.inv()
            val height = image.height
            if (width < MIN_DETECTOR_SIZE || height < MIN_DETECTOR_SIZE) return null
            val rgb = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            Canvas(rgb).drawBitmap(image, 0f, 0f, null)
            val found = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
            val count = FaceDetector(width, height, MAX_FACES).findFaces(rgb, found)
            val middle = PointF()
            val faces = (0 until count).mapNotNull { index ->
                val face = found[index] ?: return@mapNotNull null
                face.getMidPoint(middle)
                val eyes = face.eyesDistance()
                if (eyes <= 0f) return@mapNotNull null
                DetectedFace(
                    FocalBox(
                        left = ((middle.x - 1.2f * eyes) / width).coerceIn(0f, 1f),
                        top = ((middle.y - 1.2f * eyes) / height).coerceIn(0f, 1f),
                        right = ((middle.x + 1.2f * eyes) / width).coerceIn(0f, 1f),
                        bottom = ((middle.y + 1.8f * eyes) / height).coerceIn(0f, 1f),
                    ),
                    face.confidence(),
                )
            }
            return focusOnFaces(faces)
        }

        private const val MIN_DETECTOR_SIZE = 32
    }
}

/** Lets composables, which can't be injected, reach [FocalPoints]. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface FocalPointsEntryPoint {
    fun focalPoints(): FocalPoints
}

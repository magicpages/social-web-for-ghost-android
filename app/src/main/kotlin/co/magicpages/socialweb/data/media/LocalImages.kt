package co.magicpages.socialweb.data.media

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import co.magicpages.socialweb.data.activitypub.ImageRejection
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** An image read from a `content://` Uri, ready to upload. */
class LocalImage(val bytes: ByteArray, val mimeType: String, val fileName: String)

/** Reads images the user picked, off the main thread and without ever holding more than a limit. */
@Singleton
class LocalImages @Inject constructor(@ApplicationContext private val context: Context) {
    sealed interface Result {
        class Loaded(val image: LocalImage) : Result
        data object TooLarge : Result
        data object UnsupportedType : Result
        data object Unreadable : Result
    }

    /** A shared image copied into the cache, or why it was turned away. */
    sealed interface Staged {
        /** [uri] is a `file:` Uri that [load] reads. */
        class Ready(val uri: String) : Staged
        class Rejected(val reason: ImageRejection) : Staged
    }

    /**
     * Copies the image behind a shared `content://` [uri] into the app's cache. The sender's grant lasts
     * only as long as the receiving activity, and a note can outlive it.
     */
    suspend fun stage(uri: String, maxBytes: Long): Staged {
        val image = when (val result = loadFitted(uri, maxBytes)) {
            is Result.Loaded -> result.image
            Result.TooLarge -> return Staged.Rejected(ImageRejection.TooLarge)
            Result.UnsupportedType -> return Staged.Rejected(ImageRejection.UnsupportedType)
            Result.Unreadable -> return Staged.Rejected(ImageRejection.Unreadable)
        }
        return stage(image.bytes, image.mimeType)
    }

    /** Saves [bytes] of a type the service accepts (a downloaded GIF, say) where [load] reads it as a `file:` Uri. */
    suspend fun stage(bytes: ByteArray, mimeType: String): Staged {
        val extension = FILE_EXTENSIONS[mimeType] ?: return Staged.Rejected(ImageRejection.UnsupportedType)
        return withContext(Dispatchers.IO) {
            try {
                val dir = stagingDir().apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - STAGING_MAX_AGE_MS
                dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
                val file = File(dir, "${UUID.randomUUID()}.$extension")
                file.writeBytes(bytes)
                Staged.Ready(Uri.fromFile(file).toString())
            } catch (_: IOException) {
                Staged.Rejected(ImageRejection.Unreadable)
            }
        }
    }

    /** An empty file in the cache for the camera app to write a photo to, and the `content://` Uri to hand it. */
    class Capture(val file: File, val uri: Uri)

    /**
     * Makes the file for one camera capture, and clears out ones an earlier capture left behind (a photo too large
     * to stage stays where the composer can still read it). Null when the cache can't be written.
     */
    fun newCapture(): Capture? {
        return try {
            val dir = File(context.cacheDir, CAPTURE_DIR).apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - STAGING_MAX_AGE_MS
            dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
            val file = File(dir, "${UUID.randomUUID()}.jpg")
            Capture(file, FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun stagingDir() = File(context.cacheDir, STAGING_DIR)

    /** The type of a `file:` Uri that [stage] made; the cache holds nothing else the app may read this way. */
    private fun stagedType(uri: Uri): String? {
        val file = File(uri.path ?: return null).canonicalFile
        if (file.parentFile != stagingDir().canonicalFile) return null
        return TYPES_BY_EXTENSION[file.extension.lowercase()]
    }

    /** Loads [uri], rejecting types the service won't take and files over [maxBytes] before reading them whole. */
    suspend fun load(uri: String, maxBytes: Long): Result = withContext(Dispatchers.IO) {
        try {
            val parsed = uri.toUri()
            val resolver = context.contentResolver
            val mimeType = typeOf(parsed)
            if (mimeType == null || mimeType !in SUPPORTED_TYPES) return@withContext Result.UnsupportedType

            var name: String? = null
            var size: Long? = null
            resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getStringOrNull(OpenableColumns.DISPLAY_NAME)
                    size = cursor.getLongOrNull(OpenableColumns.SIZE)
                }
            }
            if ((size ?: 0L) > maxBytes) return@withContext Result.TooLarge

            // The reported size can be missing or wrong, so the read enforces the limit itself.
            val bytes = resolver.openInputStream(parsed)?.use { input ->
                val out = ByteArrayOutputStream(size?.toInt()?.coerceAtLeast(DEFAULT_BUFFER) ?: DEFAULT_BUFFER)
                val buffer = ByteArray(DEFAULT_BUFFER)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) return@withContext Result.TooLarge
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: return@withContext Result.Unreadable

            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "img"
            Result.Loaded(LocalImage(bytes, mimeType, name?.takeIf { it.isNotBlank() } ?: "image.$extension"))
        } catch (_: IOException) {
            Result.Unreadable
        } catch (_: SecurityException) {
            Result.Unreadable
        }
    }

    /**
     * Loads [uri] like [load], but a photo over [maxBytes] (a phone camera's full-size shot, say) comes
     * back scaled down to [MAX_PIXELS] and saved as JPEG, smaller still if it doesn't fit yet. An
     * animated GIF or WebP stays too large, as re-encoding it would stop it moving.
     */
    suspend fun loadFitted(uri: String, maxBytes: Long): Result {
        val loaded = load(uri, maxBytes)
        if (loaded != Result.TooLarge) return loaded
        // One at a time: a decoded photo takes about 33 MB, and a note can carry four.
        return shrinking.withLock { shrink(uri, maxBytes) }
    }

    private val shrinking = Mutex()

    private suspend fun shrink(uri: String, maxBytes: Long): Result = withContext(Dispatchers.IO) {
        try {
            val parsed = uri.toUri()
            val name = displayName(parsed)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "image"
            // Read straight from the Uri, so the full-size file is never held in memory.
            val source = if (parsed.scheme == ContentResolver.SCHEME_FILE) {
                ImageDecoder.createSource(File(parsed.path ?: return@withContext Result.Unreadable))
            } else {
                ImageDecoder.createSource(context.contentResolver, parsed)
            }
            var maxPixels = MAX_PIXELS
            repeat(SHRINK_STEPS) {
                val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    if (info.isAnimated) throw Animated()
                    // Software, as a hardware bitmap can't be compressed without a copy.
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val (width, height) = fittedSize(info.size.width, info.size.height, maxPixels)
                    decoder.setTargetSize(width, height)
                }
                try {
                    for (quality in JPEG_QUALITIES) {
                        val out = ByteArrayOutputStream()
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) return@withContext Result.Unreadable
                        if (out.size() <= maxBytes) return@withContext Result.Loaded(LocalImage(out.toByteArray(), "image/jpeg", "$name.jpg"))
                    }
                } finally {
                    bitmap.recycle()
                }
                maxPixels /= 2
            }
            Result.TooLarge
        } catch (_: Animated) {
            Result.TooLarge
        } catch (_: IOException) {
            Result.Unreadable
        } catch (_: SecurityException) {
            Result.Unreadable
        } catch (_: OutOfMemoryError) {
            Result.TooLarge
        }
    }

    /** Stops [shrink] at the header: only the first frame would make it into the JPEG. */
    private class Animated : RuntimeException()

    /** The type of [uri], as far as the app may read it; null for a `file:` Uri outside the staging folder. */
    private fun typeOf(uri: Uri): String? =
        (if (uri.scheme == ContentResolver.SCHEME_FILE) stagedType(uri) else context.contentResolver.getType(uri))?.lowercase()

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getStringOrNull(OpenableColumns.DISPLAY_NAME) else null
        }

    private fun android.database.Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getString(index) else null
    }

    private fun android.database.Cursor.getLongOrNull(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getLong(index) else null
    }

    private companion object {
        const val DEFAULT_BUFFER = 8 * 1024
        const val STAGING_DIR = "shared-images"
        const val CAPTURE_DIR = "camera-captures"
        const val STAGING_MAX_AGE_MS = 24L * 60 * 60 * 1000

        /** 3840 by 2160: what Mastodon scales a picture down to, so remote servers keep it as sent. */
        const val MAX_PIXELS = 3840L * 2160
        const val SHRINK_STEPS = 3
        val JPEG_QUALITIES = intArrayOf(90, 80, 70)

        /** What the service accepts, with the extension staged copies are saved under. */
        val FILE_EXTENSIONS = mapOf(
            "image/jpeg" to "jpg",
            "image/png" to "png",
            "image/webp" to "webp",
            "image/heic" to "heic",
            "image/heif" to "heif",
            "image/gif" to "gif",
        )
        val SUPPORTED_TYPES = FILE_EXTENSIONS.keys
        val TYPES_BY_EXTENSION = FILE_EXTENSIONS.entries.associate { it.value to it.key }
    }
}

/**
 * [width] by [height] scaled down, keeping its shape, to at most [maxPixels]; unchanged when it already
 * fits. A side can't go below one pixel, so a very thin picture gives up its shape on the long side
 * instead of going over [maxPixels].
 */
fun fittedSize(width: Int, height: Int, maxPixels: Long): Pair<Int, Int> {
    val pixels = width.toLong() * height
    if (pixels <= maxPixels) return width to height
    val scale = sqrt(maxPixels.toDouble() / pixels)
    val fittedWidth = (width * scale).toLong().coerceIn(1, maxPixels)
    val fittedHeight = (height * scale).toLong().coerceIn(1, maxPixels / fittedWidth)
    return fittedWidth.toInt() to fittedHeight.toInt()
}

/** Lets composables, which can't be injected, reach [LocalImages]. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface LocalImagesEntryPoint {
    fun localImages(): LocalImages
}

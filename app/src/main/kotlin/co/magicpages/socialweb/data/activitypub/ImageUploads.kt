package co.magicpages.socialweb.data.activitypub

import co.magicpages.socialweb.data.account.Credential
import co.magicpages.socialweb.data.account.GhostSite
import co.magicpages.socialweb.data.account.StoredAccount
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.data.media.LocalImages
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** A picture the writer picked for a reply: a `content://` Uri, read only when it is sent. */
data class PickedImage(val uri: String, val altText: String = "")

/** Why a picture can't go with a note or reply. */
enum class ImageRejection { TooLarge, UnsupportedType, Unreadable }

/** The picture was turned down, by the app or by the site, for [reason]. */
class ImageRejectedException(val reason: ImageRejection) : Exception("Image rejected: $reason")

/** Puts pictures for notes and replies on the account's site. */
@Singleton
class ImageUploads @Inject constructor(private val client: ActivityPubClient, private val images: LocalImages) {
    /** Each account's answer from [ActivityPubClient.takesSeveralImages], for as long as the app runs. */
    private val limits = ConcurrentHashMap<String, Int>()

    /**
     * How many images a note or reply from [account] can carry: [ActivityPubClient.MAX_IMAGES], or one
     * on an older service. One too while the service can't be asked; the next composer asks again.
     */
    suspend fun limit(account: StoredAccount): Int {
        limits[account.id]?.let { return it }
        val limit = try {
            if (client.takesSeveralImages(account.site, account.credential)) ActivityPubClient.MAX_IMAGES else 1
        } catch (_: SocialWebException) {
            return 1
        } catch (_: GhostException) {
            return 1
        }
        limits[account.id] = limit
        return limit
    }

    /** Uploads [images] side by side and returns them in the same order. Throws [ImageRejectedException]. */
    suspend fun uploadAll(site: GhostSite, credential: Credential, images: List<PickedImage>): List<NoteImage> =
        coroutineScope { images.map { async { upload(site, credential, it) } }.awaitAll() }

    /** Uploads [image] and returns it as a post's attachment. Throws [ImageRejectedException]. */
    suspend fun upload(site: GhostSite, credential: Credential, image: PickedImage): NoteImage {
        val file = when (val loaded = images.loadFitted(image.uri, ActivityPubClient.MAX_IMAGE_BYTES)) {
            is LocalImages.Result.Loaded -> loaded.image
            LocalImages.Result.TooLarge -> throw ImageRejectedException(ImageRejection.TooLarge)
            LocalImages.Result.UnsupportedType -> throw ImageRejectedException(ImageRejection.UnsupportedType)
            LocalImages.Result.Unreadable -> throw ImageRejectedException(ImageRejection.Unreadable)
        }
        val url = upload(site, credential, file.bytes, file.fileName, file.mimeType)
        return NoteImage(url, image.altText.trim().ifBlank { null })
    }

    /** Uploads [bytes] and returns the URL. Throws [ImageRejectedException] when the site refuses their size or type. */
    suspend fun upload(site: GhostSite, credential: Credential, bytes: ByteArray, fileName: String, mimeType: String): String =
        try {
            client.uploadImage(site, credential, bytes, fileName, mimeType)
        } catch (e: SocialWebException) {
            throw when (e.status) {
                413 -> ImageRejectedException(ImageRejection.TooLarge)
                415 -> ImageRejectedException(ImageRejection.UnsupportedType)
                else -> e
            }
        }
}

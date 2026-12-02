package co.magicpages.socialweb.background

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import co.magicpages.socialweb.MainActivity
import co.magicpages.socialweb.data.media.ImageLoaders
import co.magicpages.socialweb.ui.home.HomeTab
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The site as the sender of its alerts. Android treats a notification as a conversation when it is
 * a messaging-style one whose sender has a picture and whose shortcut is a long-lived one the app
 * published; it then shows the sender's picture in place of the app icon.
 */
@Singleton
class SiteConversations @Inject internal constructor(
    @ApplicationContext private val context: Context,
    // Only the alerts of a second site need images; settings screens that inject the announcer must not build the loaders.
    private val imageLoaders: Lazy<ImageLoaders>,
) {
    /** A round picture from the avatar cache, or null if it doesn't load within [LoadTimeoutMillis]; the alert is then a plain one. */
    suspend fun loadAvatar(url: String): Bitmap? = withTimeoutOrNull(LoadTimeoutMillis) {
        val request = ImageRequest.Builder(context).data(url).size(AvatarPixels, AvatarPixels).allowHardware(false).build()
        (imageLoaders.get().avatars.execute(request) as? SuccessResult)?.image?.toBitmap()?.circle()
    }

    fun person(accountId: String, name: String, avatar: Bitmap): Person = Person.Builder()
        .setKey(ConversationAlert.shortcutId(accountId))
        .setName(name)
        .setIcon(IconCompat.createWithBitmap(avatar))
        .setImportant(true)
        .build()

    /** The conversation's long-lived shortcut; without it Android shows the alert as an ordinary notification. Opens the account's notifications. */
    fun publish(accountId: String, site: Person) {
        val id = ConversationAlert.shortcutId(accountId)
        val open = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.ExtraOpenTab, HomeTab.Notifications.name)
            .putExtra(MainActivity.ExtraOpenAccount, accountId)
        val shortcut = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(site.name ?: id)
            .setLongLived(true)
            .setIntent(open)
            .setPerson(site)
            .setIcon(site.icon)
            .setLocusId(LocusIdCompat(id))
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
    }

    fun remove(accountId: String) {
        ShortcutManagerCompat.removeLongLivedShortcuts(context, listOf(ConversationAlert.shortcutId(accountId)))
    }

    /** Android crops conversation pictures to a circle itself, but not on every launcher that shows the shortcut. */
    private fun Bitmap.circle(): Bitmap {
        val side = minOf(width, height)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(side / 2f, side / 2f, side / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val from = Rect((width - side) / 2, (height - side) / 2, (width + side) / 2, (height + side) / 2)
        canvas.drawBitmap(this, from, Rect(0, 0, side, side), paint)
        return out
    }

    private companion object {
        const val AvatarPixels = 256
        const val LoadTimeoutMillis = 10_000L
    }
}

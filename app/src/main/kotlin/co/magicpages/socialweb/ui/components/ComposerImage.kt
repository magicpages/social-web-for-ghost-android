package co.magicpages.socialweb.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.activitypub.ActivityPubClient
import co.magicpages.socialweb.data.activitypub.AltText
import co.magicpages.socialweb.data.media.LocalImages
import co.magicpages.socialweb.data.media.LocalImagesEntryPoint
import coil3.compose.AsyncImage
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.launch

/**
 * How many more images a draft holding [count] can take under [limit]. At a limit of one there is
 * always room, as a new image takes the old one's place.
 */
fun imageSlotsLeft(count: Int, limit: Int): Int = if (limit <= 1) 1 else (limit - count).coerceAtLeast(0)

/**
 * Opens the photo picker for up to [slotsLeft] images; [onPick] gets their `content://` Uris in the
 * order they were picked. Disabled once there is no room left.
 */
@Composable
fun AddImageButton(slotsLeft: Int, enabled: Boolean, onPick: (List<String>) -> Unit) {
    val single = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPick(listOf(uri.toString()))
    }
    // The contract refuses a limit below two; with room for one, the single picker opens instead.
    val several = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(slotsLeft.coerceAtLeast(2))) { uris ->
        if (uris.isNotEmpty()) onPick(uris.map { it.toString() })
    }
    IconButton(
        onClick = {
            val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            if (slotsLeft >= 2) several.launch(request) else single.launch(request)
        },
        enabled = enabled && slotsLeft > 0,
    ) {
        Icon(AppIcons.AddPhotoAlternate, contentDescription = stringResource(R.string.note_add_image))
    }
}

/**
 * Takes a photo with the device's camera app (no camera permission needed: the app writes to a cache file
 * this app hands it) and passes it on as a picked image is: copied into the staging cache, so the camera's
 * file can go. A photo too large or unreadable to stage goes on as the capture file itself, so it is turned
 * away at send time with the same message a picked one gets. Hidden when no camera app can take a photo.
 */
@Composable
fun TakePhotoButton(enabled: Boolean, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val available = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) &&
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(context.packageManager) != null
    }
    if (!available) return
    val images = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, LocalImagesEntryPoint::class.java).localImages()
    }
    val scope = rememberCoroutineScope()
    // Saved, so a photo survives the app being stopped while the camera is open.
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingUri by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val path = pendingPath ?: return@rememberLauncherForActivityResult
        val uri = pendingUri ?: return@rememberLauncherForActivityResult
        pendingPath = null
        pendingUri = null
        val file = File(path)
        if (!taken || file.length() == 0L) {
            file.delete()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            when (val staged = images.stage(uri, ActivityPubClient.MAX_IMAGE_BYTES)) {
                is LocalImages.Staged.Ready -> {
                    file.delete()
                    onPick(staged.uri)
                }
                is LocalImages.Staged.Rejected -> onPick(uri)
            }
        }
    }
    IconButton(
        onClick = {
            val capture = images.newCapture() ?: return@IconButton
            pendingPath = capture.file.absolutePath
            pendingUri = capture.uri.toString()
            try {
                camera.launch(capture.uri)
            } catch (_: ActivityNotFoundException) {
                capture.file.delete()
                pendingPath = null
                pendingUri = null
            }
        },
        enabled = enabled,
    ) {
        Icon(AppIcons.PhotoCamera, contentDescription = stringResource(R.string.note_take_photo))
    }
}

/** A picked image as it will go out: full width up to a height, or cropped to a square in a grid. */
@Composable
fun PickedImagePreview(uri: String, square: Boolean = false) {
    AsyncImage(
        model = uri,
        contentDescription = null,
        contentScale = if (square) ContentScale.Crop else ContentScale.FillWidth,
        modifier = if (square) Modifier.fillMaxWidth().aspectRatio(1f) else Modifier.fillMaxWidth().heightIn(max = 320.dp),
    )
}

/**
 * A draft's [count] images, each drawn by [image] with its own buttons: one at full width, two to four
 * in a grid of squares, two to a row, in the order they will go out. [hasAlt] as for [AttachedImage].
 */
@Composable
fun AttachedImages(
    count: Int,
    hasAlt: (Int) -> Boolean?,
    enabled: Boolean,
    onEditAlt: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
    image: @Composable (index: Int, square: Boolean) -> Unit,
) {
    if (count == 0) return
    if (count == 1) {
        AttachedImage(hasAlt(0), enabled, { onEditAlt(0) }, { onRemove(0) }, modifier) { image(0, false) }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in (0 until count).chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in row) {
                    AttachedImage(hasAlt(index), enabled, { onEditAlt(index) }, { onRemove(index) }, Modifier.weight(1f)) {
                        image(index, true)
                    }
                }
                // An odd one out keeps its half, so it stays the size of the others.
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * The image attached to a draft, drawn by [image], with buttons to describe it and to remove it in
 * a row below: laid over the image they would hide part of it, and a quote card has words at every edge.
 * [hasAlt] null hides the description button, for an image that isn't ready yet.
 */
@Composable
fun AttachedImage(
    hasAlt: Boolean?,
    enabled: Boolean,
    onEditAlt: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    image: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) { image() }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        ) {
            if (hasAlt != null) {
                val altLabel = stringResource(if (hasAlt) R.string.note_alt_edit else R.string.note_alt_add)
                FilledTonalButton(
                    onClick = onEditAlt,
                    enabled = enabled,
                    contentPadding = ButtonDefaults.SmallContentPadding,
                    modifier = Modifier.semantics { contentDescription = altLabel },
                ) {
                    if (hasAlt) {
                        Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(ButtonDefaults.SmallIconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    }
                    Text(stringResource(R.string.note_alt_badge))
                }
            }
            Spacer(Modifier.weight(1f))
            FilledTonalIconButton(onClick = onRemove, enabled = enabled) {
                Icon(AppIcons.Close, contentDescription = stringResource(R.string.note_remove_image))
            }
        }
    }
}

/** Writing the description of an attached image, for people who can't see it. */
@Composable
fun AltTextDialog(altText: String, onAltTextChange: (String) -> Unit, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.note_alt_title)) },
        text = {
            OutlinedTextField(
                value = altText,
                // A paste past the limit keeps its first part, as the iOS field does.
                onValueChange = { onAltTextChange(AltText.clamp(it)) },
                placeholder = { Text(stringResource(R.string.note_alt_hint)) },
                supportingText = if (AltText.showsCounter(altText)) {
                    {
                        val left = AltText.left(altText)
                        val label = stringResource(R.string.note_alt_left, left)
                        Text(
                            left.toString(),
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                        )
                    }
                } else {
                    null
                },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.note_alt_done)) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

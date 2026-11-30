package co.magicpages.socialweb.ui.feed

import co.magicpages.socialweb.data.account.AccountStore
import co.magicpages.socialweb.data.activitypub.ActivityPubClient
import co.magicpages.socialweb.data.activitypub.ImageRejectedException
import co.magicpages.socialweb.data.activitypub.ImageRejection
import co.magicpages.socialweb.data.activitypub.ImageUploads
import co.magicpages.socialweb.data.activitypub.NoteImage
import co.magicpages.socialweb.data.activitypub.PickedImage
import co.magicpages.socialweb.data.activitypub.SocialWebException
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.di.ApplicationScope
import co.magicpages.socialweb.ui.quote.NoteSeed
import co.magicpages.socialweb.ui.quote.QuoteCardPalette
import co.magicpages.socialweb.ui.quote.QuoteCardRenderer
import co.magicpages.socialweb.ui.quote.QuoteCardSpec
import co.magicpages.socialweb.ui.quote.RenderedCard
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NoteFailure { TooLarge, UnsupportedType, CardFailed, TooManyImages, OneImageOnly, Failed }

/** A picture on a note, with what describes it for people who can't see it. */
sealed interface NoteAttachment {
    val altText: String

    /** An image the writer picked: a `content://` Uri, read only when the note is sent. */
    data class Picked(val uri: String, override val altText: String = "") : NoteAttachment

    /** A quote card that is still being drawn. */
    data object Rendering : NoteAttachment {
        override val altText = ""
    }

    /** A quote card, drawn and ready to upload. */
    class Rendered(val card: RenderedCard, override val altText: String = card.altText) : NoteAttachment
}

data class NoteUiState(
    val text: String = "",
    /** What the note started with, so an untouched prefilled note can be closed without asking. */
    val seedText: String = "",
    val attachments: List<NoteAttachment> = emptyList(),
    /** How many images the site's service takes; one until it has said. */
    val imageLimit: Int = 1,
    val sending: Boolean = false,
    /** What went wrong, in the order it happened; a share can be both cut short and have a picture turned away. */
    val failures: List<NoteFailure> = emptyList(),
) {
    /** Whether closing would throw away something the writer made: words, a picked image, or a card's reworded description. */
    val hasDraft: Boolean
        get() = text.trim() != seedText.trim() ||
            attachments.any { it is NoteAttachment.Picked || (it is NoteAttachment.Rendered && it.altText.trim() != it.card.altText.trim()) }

    val canSend: Boolean
        get() = text.isNotBlank() && NoteAttachment.Rendering !in attachments
}

/**
 * [current] with [added] after it, as far as [limit] allows, and whether some of [added] didn't fit.
 * With room for one, a new image takes the place of the old, as picking another one always did.
 */
internal fun <T> withAdded(current: List<T>, added: List<T>, limit: Int): Pair<List<T>, Boolean> {
    if (added.isEmpty()) return current to false
    if (limit <= 1) return listOf(added.first()) to (added.size > 1)
    val room = (limit - current.size).coerceAtLeast(0)
    return current + added.take(room) to (added.size > room)
}

/** What to tell the writer when images didn't fit under [limit]. */
private fun leftOut(limit: Int) = if (limit <= 1) NoteFailure.OneImageOnly else NoteFailure.TooManyImages

/**
 * State behind [NoteEditor]: composing a new note, optionally with images. They are picked from the
 * gallery or shared, or one is a quote card drawn for a post or a shared page. One instance serves
 * the whole app, so a note can start from any screen and from a share.
 */
@Singleton
class NoteComposer @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
    private val accounts: AccountStore,
    private val client: ActivityPubClient,
    private val uploads: ImageUploads,
    private val cards: QuoteCardRenderer,
) {
    /** `null` while the sheet is closed. */
    private val _state = MutableStateFlow<NoteUiState?>(null)
    val state: StateFlow<NoteUiState?> = _state.asStateFlow()

    private val _posted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits each time a note goes through. */
    val posted: Flow<Unit> = _posted

    private var drawing: Job? = null

    init {
        // A draft belongs to the account it was started as: another one posts nothing of it. A note
        // being sent keeps going as the account that sent it.
        scope.launch {
            accounts.activeId.drop(1).collect {
                if (_state.value?.sending != true) {
                    drawing?.cancel()
                    _state.value = null
                }
            }
        }
    }

    /**
     * How many images the active account's service takes, or `null` when another account became active
     * while asking: the answer belongs to the one that was asked about.
     */
    private suspend fun imageLimit(): Int? {
        val account = accounts.account.first()
        val limit = account?.let { uploads.limit(it) } ?: 1
        return limit.takeIf { accounts.activeId.first() == account?.id }
    }

    /**
     * The limit for whichever account is active once the answer comes in. A seed isn't tied to an
     * account: after a switch it opens for the new one, whose avatar the writer sees before posting.
     */
    private suspend fun settledImageLimit(): Int {
        while (true) imageLimit()?.let { return it }
    }

    fun start() {
        _state.update { it ?: NoteUiState() }
        scope.launch {
            // After a switch, the composer is closed, and opening it again asks for the new account.
            val limit = imageLimit() ?: return@launch
            _state.update { it?.copy(imageLimit = limit) }
        }
    }

    /** Opens a note about [seed] like [accept], from a tap; ignored while a note is being sent. */
    fun startWith(seed: NoteSeed, palette: QuoteCardPalette) {
        scope.launch { accept(seed, palette) }
    }

    /**
     * Opens a note about [seed]: its text, and its quote card drawn in [palette] or its images. A note
     * the writer already began keeps their words; the seed's text goes below them, and its images join
     * any already there, as far as the limit allows. Its card is only drawn when there are no pictures
     * yet. Opens once the service has said how many images it takes, so a share isn't cut down twice.
     * Returns false, leaving everything as it was, when a note is being sent; the caller can try again
     * once it's gone.
     */
    suspend fun accept(seed: NoteSeed, palette: QuoteCardPalette): Boolean {
        val limit = settledImageLimit()
        val current = _state.value
        if (current?.sending == true) return false
        val draft = current?.takeIf { it.hasDraft }
        val kept = draft?.attachments.orEmpty()
        val shared = seed.images.map { NoteAttachment.Picked(it) }
        // With room for one, the writer's own picture stays; withAdded would swap it for the share's.
        val (attachments, cut) = if (kept.isNotEmpty() && limit <= 1) kept to shared.isNotEmpty() else withAdded(kept, shared, limit)
        val failures = listOfNotNull(seed.imageRejection?.toFailure(), leftOut(limit).takeIf { cut || seed.imagesLeftOut })
        if (draft == null) {
            drawing?.cancel()
            _state.value = NoteUiState(
                text = seed.text, seedText = seed.text, attachments = attachments, imageLimit = limit, failures = failures,
            )
        } else {
            val text = listOf(draft.text.trimEnd(), seed.text.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
            _state.value = draft.copy(text = text, attachments = attachments, imageLimit = limit, failures = failures)
        }
        if (kept.isEmpty()) seed.card?.let { draw(it, palette) }
        return true
    }

    fun onTextChange(text: String) = _state.update { it?.copy(text = text, failures = emptyList()) }

    fun onAltTextChange(index: Int, text: String) = _state.update { state ->
        state?.copy(
            attachments = state.attachments.mapIndexed { i, attachment ->
                if (i != index) {
                    attachment
                } else {
                    when (attachment) {
                        is NoteAttachment.Picked -> attachment.copy(altText = text)
                        is NoteAttachment.Rendered -> NoteAttachment.Rendered(attachment.card, text)
                        NoteAttachment.Rendering -> attachment
                    }
                }
            },
        )
    }

    /** Adds picked images, each described by [altText] (a GIF comes with its own). */
    fun addImages(uris: List<String>, altText: String = "") {
        val current = _state.value ?: return
        val (attachments, cut) = withAdded(current.attachments, uris.map { NoteAttachment.Picked(it, altText) }, current.imageLimit)
        if (NoteAttachment.Rendering !in attachments) drawing?.cancel()
        _state.value = current.copy(attachments = attachments, failures = listOfNotNull(leftOut(current.imageLimit).takeIf { cut }))
    }

    fun removeImage(index: Int) {
        val current = _state.value ?: return
        if (current.attachments.getOrNull(index) == NoteAttachment.Rendering) drawing?.cancel()
        _state.value = current.copy(attachments = current.attachments.filterIndexed { i, _ -> i != index }, failures = emptyList())
    }

    /** Closes the sheet and drops the draft; ignored while a note is being sent. */
    fun dismiss() {
        if (_state.value?.sending == true) return
        drawing?.cancel()
        _state.value = null
    }

    private fun draw(card: () -> QuoteCardSpec, palette: QuoteCardPalette) {
        _state.update { it?.copy(attachments = it.attachments + NoteAttachment.Rendering) }
        drawing?.cancel()
        drawing = scope.launch {
            // Building the spec may parse HTML; the renderer then moves itself off the main thread too.
            val spec = withContext(Dispatchers.Default) { card() }
            val rendered = cards.render(spec, palette, ActivityPubClient.MAX_IMAGE_BYTES)
            _state.update { current ->
                when {
                    current == null || NoteAttachment.Rendering !in current.attachments -> current
                    rendered == null -> current.copy(attachments = current.attachments - NoteAttachment.Rendering, failures = listOf(NoteFailure.CardFailed))
                    else -> current.copy(
                        attachments = current.attachments.map { if (it == NoteAttachment.Rendering) NoteAttachment.Rendered(rendered) else it },
                    )
                }
            }
        }
    }

    fun send() {
        val current = _state.value ?: return
        if (current.sending || !current.canSend) return
        _state.value = current.copy(sending = true, failures = emptyList())
        scope.launch {
            val failure = publish(current)
            if (failure == null) {
                _state.value = null
                _posted.emit(Unit)
            } else {
                _state.update { it?.copy(sending = false, failures = listOf(failure)) }
            }
        }
    }

    private suspend fun publish(note: NoteUiState): NoteFailure? {
        val account = accounts.account.first() ?: return NoteFailure.Failed
        if (NoteAttachment.Rendering in note.attachments) return NoteFailure.Failed
        return try {
            // Side by side, in the order the writer put them.
            val images = coroutineScope {
                note.attachments.map { attachment ->
                    async {
                        when (attachment) {
                            is NoteAttachment.Rendered -> {
                                val card = attachment.card
                                NoteImage(
                                    uploads.upload(account.site, account.credential, card.bytes, card.fileName, card.mimeType),
                                    attachment.altText.trim().ifBlank { null },
                                )
                            }
                            is NoteAttachment.Picked ->
                                uploads.upload(account.site, account.credential, PickedImage(attachment.uri, attachment.altText))
                            NoteAttachment.Rendering -> error("Checked above")
                        }
                    }
                }.awaitAll()
            }
            client.createNote(account.site, account.credential, note.text.trim(), images)
            null
        } catch (e: ImageRejectedException) {
            e.reason.toFailure()
        } catch (_: SocialWebException) {
            NoteFailure.Failed
        } catch (_: GhostException) {
            NoteFailure.Failed
        }
    }
}

private fun ImageRejection.toFailure(): NoteFailure = when (this) {
    ImageRejection.TooLarge -> NoteFailure.TooLarge
    ImageRejection.UnsupportedType -> NoteFailure.UnsupportedType
    ImageRejection.Unreadable -> NoteFailure.Failed
}

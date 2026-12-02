package co.magicpages.socialweb.data.settings

import android.content.Context
import androidx.core.content.edit
import co.magicpages.socialweb.data.activitypub.Notification
import co.magicpages.socialweb.data.feed.FeedFilter
import co.magicpages.socialweb.data.feed.SavedFeedPosition
import co.magicpages.socialweb.data.fediverse.FediverseExplore
import co.magicpages.socialweb.data.fediverse.HashtagPin
import co.magicpages.socialweb.data.fediverse.decodeHashtagPins
import co.magicpages.socialweb.data.fediverse.encodeHashtagPins
import co.magicpages.socialweb.data.fediverse.moved
import co.magicpages.socialweb.data.fediverse.pinned
import co.magicpages.socialweb.data.fediverse.unpinned
import co.magicpages.socialweb.data.fediverse.normalizeServer
import co.magicpages.socialweb.data.translation.siteOf
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Choices from the Settings screen: device-wide ones, and each account's colours. Nothing here is secret, so plain preferences do. */
@Singleton
class AppSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val _autoplayVideos = MutableStateFlow(prefs.getBoolean(KeyAutoplay, true))

    /** Whether timeline videos play muted on their own while on screen. */
    val autoplayVideos: StateFlow<Boolean> = _autoplayVideos.asStateFlow()

    fun setAutoplayVideos(enabled: Boolean) {
        prefs.edit { putBoolean(KeyAutoplay, enabled) }
        _autoplayVideos.value = enabled
    }

    private val _announcedTypes = MutableStateFlow(readAnnouncedTypes())

    /** Which kinds of notification the background check turns into system notifications. */
    val announcedTypes: StateFlow<Set<Notification.Type>> = _announcedTypes.asStateFlow()

    fun setAnnounced(type: Notification.Type, enabled: Boolean) {
        val next = if (enabled) _announcedTypes.value + type else _announcedTypes.value - type
        prefs.edit { putStringSet(KeyAnnounced, next.mapTo(mutableSetOf()) { it.name }) }
        _announcedTypes.value = next
    }

    private fun readAnnouncedTypes(): Set<Notification.Type> {
        val stored = prefs.getStringSet(KeyAnnounced, null) ?: return AnnounceableTypes
        return stored.mapNotNullTo(mutableSetOf()) { name -> Notification.Type.entries.firstOrNull { it.name == name } }
    }

    private val _accountColors = MutableStateFlow(readAccountColors())

    /** Each account's colour choice by account id. An account that isn't listed uses [AccountColors] defaults. */
    val accountColors: StateFlow<Map<String, AccountColors>> = _accountColors.asStateFlow()

    fun setAccountColors(accountId: String, colors: AccountColors) {
        prefs.edit {
            putString(KeyColorSource + accountId, colors.source.name)
            if (colors.custom != null) putInt(KeyCustomColor + accountId, colors.custom) else remove(KeyCustomColor + accountId)
        }
        _accountColors.value += accountId to colors
    }

    /** Drops what was stored for an account that was signed out of. */
    fun forgetAccount(accountId: String) {
        prefs.edit {
            remove(KeyColorSource + accountId)
            remove(KeyCustomColor + accountId)
            remove(KeyPinnedTopics + accountId)
            remove(KeyPinnedHashtags + accountId)
            prefs.all.keys
                .filter { it.startsWith("$KeyFeedPosition$accountId:") }
                .forEach { remove(it) }
        }
        _accountColors.value -= accountId
        _pinnedTopics.value -= accountId
        _pinnedHashtags.value -= accountId
    }

    private val _pinnedTopics = MutableStateFlow(readPinnedTopics())

    /**
     * Each account's topics pinned to the Reader, as slugs, by account id. An account that isn't listed has none: the
     * Reader shows only its timeline until topics are picked, since a page for each of Ghost's topics is too many.
     */
    val pinnedTopics: StateFlow<Map<String, Set<String>>> = _pinnedTopics.asStateFlow()

    fun setTopicPinned(accountId: String, slug: String, pinned: Boolean) {
        val current = _pinnedTopics.value[accountId].orEmpty()
        val next = if (pinned) current + slug else current - slug
        prefs.edit { putStringSet(KeyPinnedTopics + accountId, next) }
        _pinnedTopics.value += accountId to next
    }

    private fun readPinnedTopics(): Map<String, Set<String>> =
        prefs.all.keys.filter { it.startsWith(KeyPinnedTopics) }.associate { key ->
            key.removePrefix(KeyPinnedTopics) to prefs.getStringSet(key, null)?.toSet().orEmpty()
        }

    private val _topicChoices = MutableStateFlow(readTopicChoices())

    /**
     * How each site's categories are ordered and which are hidden, by [topicSiteKey]. A site that isn't listed
     * has Ghost's own order with every category shown. Kept on this device only. Pins stay as they are: a hidden
     * category is not shown, pinned or not, and comes back with its pin when it is switched on again.
     */
    val topicChoices: StateFlow<Map<String, TopicChoice>> = _topicChoices.asStateFlow()

    fun setTopicHidden(siteKey: String, slug: String, hidden: Boolean) {
        val current = _topicChoices.value[siteKey] ?: TopicChoice()
        saveTopicChoice(siteKey, current.copy(hidden = if (hidden) current.hidden + slug else current.hidden - slug))
    }

    /** Saves the order the categories were put in, as slugs. */
    fun setTopicOrder(siteKey: String, order: List<String>) {
        saveTopicChoice(siteKey, (_topicChoices.value[siteKey] ?: TopicChoice()).copy(order = order))
    }

    /** Back to Ghost's order with every category shown. */
    fun resetTopics(siteKey: String) = saveTopicChoice(siteKey, TopicChoice())

    private fun saveTopicChoice(siteKey: String, choice: TopicChoice) {
        prefs.edit {
            if (choice.isDefault) {
                remove(KeyTopicOrder + siteKey)
                remove(KeyTopicHidden + siteKey)
            } else {
                // Slugs are URL-safe, so a line break can't be in one.
                putString(KeyTopicOrder + siteKey, choice.order.joinToString("\n"))
                putStringSet(KeyTopicHidden + siteKey, choice.hidden)
            }
        }
        _topicChoices.value = if (choice.isDefault) _topicChoices.value - siteKey else _topicChoices.value + (siteKey to choice)
    }

    private fun readTopicChoices(): Map<String, TopicChoice> {
        val sites = prefs.all.keys.mapNotNull {
            when {
                it.startsWith(KeyTopicOrder) -> it.removePrefix(KeyTopicOrder)
                it.startsWith(KeyTopicHidden) -> it.removePrefix(KeyTopicHidden)
                else -> null
            }
        }.toSet()
        return sites.associateWith { site ->
            TopicChoice(
                order = prefs.getString(KeyTopicOrder + site, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty(),
                hidden = prefs.getStringSet(KeyTopicHidden + site, null)?.toSet().orEmpty(),
            )
        }
    }

    private val _pinnedHashtags = MutableStateFlow(readPinnedHashtags())

    /**
     * Each account's hashtags pinned to Notes, in the order chosen, by account id. An account that isn't listed has
     * none, and Notes shows only the notes of the people it follows.
     */
    val pinnedHashtags: StateFlow<Map<String, List<HashtagPin>>> = _pinnedHashtags.asStateFlow()

    fun pinHashtag(accountId: String, pin: HashtagPin) = changeHashtagPins(accountId) { it.pinned(pin) }

    fun unpinHashtag(accountId: String, pin: HashtagPin) = changeHashtagPins(accountId) { it.unpinned(pin) }

    /** Moves a pin from one place in the list to another, as the settings list is rearranged. */
    fun moveHashtagPin(accountId: String, from: Int, to: Int) = changeHashtagPins(accountId) { it.moved(from, to) }

    private fun changeHashtagPins(accountId: String, change: (List<HashtagPin>) -> List<HashtagPin>) {
        val current = _pinnedHashtags.value[accountId].orEmpty()
        val next = change(current)
        if (next == current) return
        prefs.edit {
            if (next.isEmpty()) remove(KeyPinnedHashtags + accountId) else putString(KeyPinnedHashtags + accountId, encodeHashtagPins(next))
        }
        _pinnedHashtags.value += accountId to next
    }

    private fun readPinnedHashtags(): Map<String, List<HashtagPin>> =
        prefs.all.keys.filter { it.startsWith(KeyPinnedHashtags) }.associate { key ->
            key.removePrefix(KeyPinnedHashtags) to decodeHashtagPins(prefs.getString(key, null))
        }

    private val _feedFilter = MutableStateFlow(FeedFilter(prefs.getBoolean(KeyHideReposts, false), readMutedWords()))

    /** What the Notes and Reader feeds leave out. Device-wide: it applies to every account. */
    val feedFilter: StateFlow<FeedFilter> = _feedFilter.asStateFlow()

    fun setHideReposts(hide: Boolean) {
        prefs.edit { putBoolean(KeyHideReposts, hide) }
        _feedFilter.value = _feedFilter.value.copy(hideReposts = hide)
    }

    /** Mutes [word] unless it is empty or already muted (ignoring case). Returns whether the list changed. */
    fun addMutedWord(word: String): Boolean {
        val clean = FeedFilter.normalizeWord(word) ?: return false
        val words = _feedFilter.value.mutedWords
        if (words.any { it.equals(clean, ignoreCase = true) }) return false
        writeMutedWords(words + clean)
        return true
    }

    fun removeMutedWord(word: String) {
        writeMutedWords(_feedFilter.value.mutedWords - word)
    }

    private fun writeMutedWords(words: List<String>) {
        prefs.edit { putString(KeyMutedWords, words.joinToString("\n")) }
        _feedFilter.value = _feedFilter.value.copy(mutedWords = words)
    }

    private fun readMutedWords(): List<String> =
        prefs.getString(KeyMutedWords, null)?.split('\n')?.mapNotNull(FeedFilter::normalizeWord)?.distinct().orEmpty()

    /** Where [accountId] left the feed named [feed] (a `Feed` name), or null before the first time. */
    fun feedPosition(accountId: String, feed: String): SavedFeedPosition? =
        SavedFeedPosition.decode(prefs.getString("$KeyFeedPosition$accountId:$feed", null))

    fun saveFeedPosition(accountId: String, feed: String, position: SavedFeedPosition) {
        prefs.edit { putString("$KeyFeedPosition$accountId:$feed", position.encode()) }
    }

    private val _reader = MutableStateFlow(
        ReaderSettings(
            background = ReaderBackground.entries.firstOrNull { it.name == prefs.getString(KeyReaderBackground, null) } ?: ReaderBackground.Auto,
            font = ReaderFont.entries.firstOrNull { it.name == prefs.getString(KeyReaderFont, null) } ?: ReaderFont.Sans,
            textSize = prefs.getInt(KeyReaderTextSize, ReaderSettings.DefaultTextSize).coerceIn(ReaderSettings.TextScales.indices),
        ),
    )

    /** How the article reader looks. Device-wide: it applies to every account. */
    val reader: StateFlow<ReaderSettings> = _reader.asStateFlow()

    fun setReader(settings: ReaderSettings) {
        prefs.edit {
            putString(KeyReaderBackground, settings.background.name)
            putString(KeyReaderFont, settings.font.name)
            putInt(KeyReaderTextSize, settings.textSize)
        }
        _reader.value = settings
    }

    private val _readerHiddenSites = MutableStateFlow(prefs.getStringSet(KeyReaderHiddenSites, null)?.toSet().orEmpty())

    /**
     * The sites (hosts without "www.") whose articles open as their page in the browser instead of the reader view,
     * as chosen with "Hide reader". Device-wide: it applies to every account.
     */
    val readerHiddenSites: StateFlow<Set<String>> = _readerHiddenSites.asStateFlow()

    /** Hides or shows the reader view for the site [articleUrl] is on; nothing happens for an address without a host. */
    fun setReaderHidden(articleUrl: String, hidden: Boolean) {
        val site = siteOf(articleUrl) ?: return
        val next = if (hidden) _readerHiddenSites.value + site else _readerHiddenSites.value - site
        prefs.edit { putStringSet(KeyReaderHiddenSites, next) }
        _readerHiddenSites.value = next
    }

    private val _fediverseExplore = MutableStateFlow(
        FediverseExplore(
            enabled = prefs.getBoolean(KeyFediverseEnabled, false),
            server = prefs.getString(KeyFediverseServer, null)?.let(::normalizeServer) ?: FediverseExplore.DefaultServer,
        ),
    )

    /** The experimental Explore source: trending posts from a public server. Device-wide: it applies to every account. */
    val fediverseExplore: StateFlow<FediverseExplore> = _fediverseExplore.asStateFlow()

    fun setFediverseExploreEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KeyFediverseEnabled, enabled) }
        _fediverseExplore.value = _fediverseExplore.value.copy(enabled = enabled)
    }

    /** [server] is a bare host, as [normalizeServer] gives it. */
    fun setFediverseServer(server: String) {
        prefs.edit { putString(KeyFediverseServer, server) }
        _fediverseExplore.value = _fediverseExplore.value.copy(server = server)
    }

    private val _smartCrop = MutableStateFlow(prefs.getBoolean(KeySmartCrop, false))

    /**
     * Experimental: images cropped to fill a frame (covers, link cards, images in a grid) are centered on their faces or on
     * what draws the eye instead of their middle (`FocalPoints`). Off until switched on. Device-wide.
     */
    val smartCrop: StateFlow<Boolean> = _smartCrop.asStateFlow()

    fun setSmartCrop(enabled: Boolean) {
        prefs.edit { putBoolean(KeySmartCrop, enabled) }
        _smartCrop.value = enabled
    }

    private fun readAccountColors(): Map<String, AccountColors> =
        prefs.all.keys.filter { it.startsWith(KeyColorSource) }.associate { key ->
            val id = key.removePrefix(KeyColorSource)
            val source = ColorSource.entries.firstOrNull { it.name == prefs.getString(key, null) } ?: ColorSource.Site
            val custom = if (prefs.contains(KeyCustomColor + id)) prefs.getInt(KeyCustomColor + id, 0) else null
            id to AccountColors(source, custom)
        }

    companion object {
        /** The kinds a user can switch on or off; all are on until they choose otherwise. */
        val AnnounceableTypes: Set<Notification.Type> = Notification.Type.entries.toSet() - Notification.Type.Unknown

        private const val KeyAutoplay = "autoplay_videos"
        private const val KeyAnnounced = "announced_notification_types"
        private const val KeyColorSource = "color_source:"
        private const val KeyCustomColor = "custom_color:"
        private const val KeyHideReposts = "feed_hide_reposts"
        private const val KeyMutedWords = "feed_muted_words"
        private const val KeyFeedPosition = "feed_position:"
        private const val KeyPinnedTopics = "pinned_topics:"
        private const val KeyTopicOrder = "topic_order:"
        private const val KeyTopicHidden = "topic_hidden:"
        private const val KeyPinnedHashtags = "pinned_hashtags:"
        private const val KeyReaderBackground = "reader_background"
        private const val KeyReaderFont = "reader_font"
        private const val KeyReaderTextSize = "reader_text_size"
        private const val KeyReaderHiddenSites = "reader_hidden_sites"
        private const val KeyFediverseEnabled = "fediverse_explore"
        private const val KeyFediverseServer = "fediverse_explore_server"
        private const val KeySmartCrop = "smart_crop"
    }
}

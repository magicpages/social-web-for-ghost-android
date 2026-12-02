package co.magicpages.socialweb.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.magicpages.socialweb.data.account.AccountStore
import co.magicpages.socialweb.data.activitypub.ActivityPubClient
import co.magicpages.socialweb.data.activitypub.SocialWebException
import co.magicpages.socialweb.data.activitypub.Topic
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.data.settings.AppSettings
import co.magicpages.socialweb.data.settings.TopicChoice
import co.magicpages.socialweb.data.settings.arranged
import co.magicpages.socialweb.data.settings.topicSiteKey
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The categories screen: what the service lists, arranged as the site's choice says. */
sealed interface TopicSettingsUi {
    data object Loading : TopicSettingsUi

    data class Failed(val error: Throwable) : TopicSettingsUi

    /** [topics] in the chosen order, hidden ones included; [hidden] are their slugs. */
    data class Loaded(val topics: List<Topic>, val hidden: Set<String>, val customized: Boolean) : TopicSettingsUi
}

/**
 * The order and visibility of the categories the signed-in account [accountId] sees in the Reader and Explore.
 * The choice belongs to the site, so every account on it shares it.
 */
@HiltViewModel(assistedFactory = TopicSettingsViewModel.Factory::class)
class TopicSettingsViewModel @AssistedInject constructor(
    @Assisted private val accountId: String,
    private val accounts: AccountStore,
    private val activityPub: ActivityPubClient,
    private val settings: AppSettings,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(accountId: String): TopicSettingsViewModel
    }

    private class Listing(val siteKey: String, val topics: List<Topic>)

    private val listing = MutableStateFlow<Result<Listing>?>(null)

    val ui: StateFlow<TopicSettingsUi> = combine(listing, settings.topicChoices) { result, choices ->
        when {
            result == null -> TopicSettingsUi.Loading
            result.isFailure -> TopicSettingsUi.Failed(result.exceptionOrNull()!!)
            else -> {
                val loaded = result.getOrThrow()
                val choice = choices[loaded.siteKey] ?: TopicChoice()
                TopicSettingsUi.Loaded(loaded.topics.arranged(choice), choice.hidden, customized = !choice.isDefault)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TopicSettingsUi.Loading)

    init {
        load()
    }

    fun load() {
        listing.update { if (it?.isSuccess == true) it else null }
        viewModelScope.launch {
            val account = accounts.signedIn(accountId) ?: return@launch
            val result = try {
                Result.success(Listing(topicSiteKey(account.site.siteUrl), activityPub.topics(account.site, account.credential)))
            } catch (e: SocialWebException) {
                Result.failure(e)
            } catch (e: GhostException) {
                Result.failure(e)
            }
            // A reload that fails leaves the categories already shown.
            listing.update { if (result.isFailure && it?.isSuccess == true) it else result }
        }
    }

    private fun siteKey(): String? = listing.value?.getOrNull()?.siteKey

    fun setShown(slug: String, shown: Boolean) {
        settings.setTopicHidden(siteKey() ?: return, slug, hidden = !shown)
    }

    /** Puts the category [slug] where [to] is now, so the ones between shift by one. */
    fun move(slug: String, to: String) {
        val key = siteKey() ?: return
        val slugs = (ui.value as? TopicSettingsUi.Loaded)?.topics?.map { it.slug }?.toMutableList() ?: return
        val from = slugs.indexOf(slug)
        val target = slugs.indexOf(to)
        if (from < 0 || target < 0 || from == target) return
        slugs.add(target, slugs.removeAt(from))
        settings.setTopicOrder(key, slugs)
    }

    fun reset() {
        settings.resetTopics(siteKey() ?: return)
    }
}

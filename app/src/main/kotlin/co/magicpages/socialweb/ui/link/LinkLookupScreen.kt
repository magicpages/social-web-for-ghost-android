package co.magicpages.socialweb.ui.link

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.activitypub.LinkLookups
import co.magicpages.socialweb.data.activitypub.LinkTarget
import co.magicpages.socialweb.ui.components.AppIcons
import co.magicpages.socialweb.ui.components.CenteredLoading
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the lookup found: [target] is null when the address is neither a post nor a profile the service can show. */
class LinkOutcome(val target: LinkTarget?)

@HiltViewModel(assistedFactory = LinkLookupViewModel.Factory::class)
class LinkLookupViewModel @AssistedInject constructor(
    @Assisted url: String,
    @Assisted("post") asPost: Boolean,
    @Assisted("profile") asProfile: Boolean,
    lookups: LinkLookups,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(url: String, @Assisted("post") asPost: Boolean, @Assisted("profile") asProfile: Boolean): LinkLookupViewModel
    }

    private val _outcome = MutableStateFlow<LinkOutcome?>(null)

    /** Null while the service is being asked. */
    val outcome: StateFlow<LinkOutcome?> = _outcome.asStateFlow()

    init {
        // Leaving the screen clears this view model, which ends the lookup.
        viewModelScope.launch { _outcome.value = LinkOutcome(lookups.find(url, asPost, asProfile)) }
    }
}

/**
 * Shown while the service is asked what a web address is. Hands the answer to [onResult], which replaces this
 * screen with the post or profile, or with the browser when there is none.
 */
@Composable
fun LinkLookupScreen(
    url: String,
    asPost: Boolean,
    asProfile: Boolean,
    onBack: () -> Unit,
    onResult: (LinkTarget?) -> Unit,
) {
    val viewModel = hiltViewModel<LinkLookupViewModel, LinkLookupViewModel.Factory>(key = "$url $asPost $asProfile") {
        it.create(url, asPost, asProfile)
    }
    val outcome by viewModel.outcome.collectAsStateWithLifecycle()
    outcome?.let { found -> LaunchedEffect(found) { onResult(found.target) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding -> CenteredLoading(Modifier.padding(padding)) }
}

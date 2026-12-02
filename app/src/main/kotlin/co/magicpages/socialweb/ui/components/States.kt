package co.magicpages.socialweb.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.activitypub.SocialWebException
import co.magicpages.socialweb.data.fediverse.PublicServerException
import co.magicpages.socialweb.data.fediverse.HashtagUnavailableException
import co.magicpages.socialweb.data.fediverse.FallbackServer
import co.magicpages.socialweb.data.ghost.GhostException
import co.magicpages.socialweb.ui.posts.StoppedOnEmptyPages
import co.magicpages.socialweb.ui.theme.Gutter

@Composable
fun errorMessage(error: Throwable): String = when (error) {
    is GhostException.Unauthorized -> stringResource(R.string.session_ended)
    is GhostException.Network -> stringResource(R.string.error_network)
    // A 2xx here means the body didn't parse, not that the server refused.
    is SocialWebException -> if (error.status in 200..299) {
        stringResource(R.string.error_unreadable)
    } else {
        stringResource(R.string.error_unexpected, error.status)
    }
    is GhostException.Unexpected -> stringResource(R.string.error_unexpected, error.status)
    is HashtagUnavailableException -> stringResource(R.string.hashtag_unavailable, error.server, FallbackServer)
    is PublicServerException -> when {
        error.notPublic -> stringResource(R.string.fediverse_not_public, error.server)
        error.status == 429 -> stringResource(R.string.fediverse_rate_limited, error.server)
        error.status in 200..299 -> stringResource(R.string.error_unreadable)
        else -> stringResource(R.string.error_unexpected, error.status)
    }
    else -> error.message.orEmpty()
}

/** A whole-screen failure. Offers signing in again when the session ended and [onSignOut] is given. */
@Composable
fun FullScreenError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    sessionEnded: Boolean = false,
    onSignOut: (() -> Unit)? = null,
    secondary: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = Gutter, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (sessionEnded && onSignOut != null) {
            Button(onClick = onSignOut) { Text(stringResource(R.string.sign_in_again)) }
        } else {
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
        secondary()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CenteredLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
}

/**
 * The footer of a paged list: a loading indicator while the next page loads, retry when it failed. Pages with
 * nothing to show (see `EmptyPageReader`) end in a button that reads on instead of a failure.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppendState(state: LoadState, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 16.dp), contentAlignment = Alignment.Center) {
        when (state) {
            is LoadState.Loading -> LoadingIndicator()
            is LoadState.Error -> TextButton(onClick = onRetry) {
                Text(stringResource(if (state.error is StoppedOnEmptyPages) R.string.look_further_back else R.string.load_more_failed))
            }
            is LoadState.NotLoading -> Unit
        }
    }
}

/**
 * Lives in a LazyColumn so pull-to-refresh still works when there's nothing else to scroll. A [header] sits above
 * the message, which then takes just the room it needs instead of the whole screen.
 */
@Composable
fun ScrollableMessage(text: String, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    LazyColumn(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (header != null) item(key = "header") { header() }
        item {
            val size = if (header == null) Modifier.fillParentMaxSize() else Modifier.fillParentMaxWidth()
            Box(size.padding(horizontal = Gutter, vertical = 24.dp), contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
        }
    }
}

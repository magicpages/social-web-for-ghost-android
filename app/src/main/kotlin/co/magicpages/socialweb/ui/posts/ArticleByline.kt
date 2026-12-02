package co.magicpages.socialweb.ui.posts

import android.icu.text.ListFormatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import co.magicpages.socialweb.R
import co.magicpages.socialweb.data.activitypub.GhostAuthor
import co.magicpages.socialweb.data.activitypub.Post
import java.text.Normalizer

/**
 * The writers a byline shows: names trimmed and without repeats, and without any named like the site's account
 * (ignoring case, accents and spacing). Some sites publish under their own name, which would list the site as its
 * own writer next to the author line. Matches iOS's `ArticleWriters.excludingPublication`.
 */
internal fun bylineWriters(writers: List<GhostAuthor>, authorName: String): List<GhostAuthor> {
    val publication = comparableName(authorName)
    return writers.map { it.copy(name = it.name.trim()) }
        .filter { it.name.isNotEmpty() }
        .distinctBy { comparableName(it.name) }
        .filter { publication.isEmpty() || comparableName(it.name) != publication }
}

private val Marks = Regex("\\p{M}+")
private val Spaces = Regex("\\s+")

private fun comparableName(name: String): String =
    Normalizer.normalize(name.trim().replace(Spaces, " "), Normalizer.Form.NFD).replace(Marks, "").lowercase()

/** The article's writers worth naming next to the site's account ([bylineWriters]). */
@Composable
fun articleWriters(post: Post): List<GhostAuthor> =
    remember(post.metadata, post.author) { bylineWriters(post.ghostAuthors, post.author.displayName) }

/** "Ana, Ben and Cem" in the app's language. */
@Composable
fun writerNames(writers: List<GhostAuthor>): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(writers, locale) { ListFormatter.getInstance(locale).format(writers.map { it.name }) }
}

/** "By Ana and Ben" for an article with named writers; null for anything else. */
@Composable
fun articleByline(post: Post): String? {
    val writers = articleWriters(post)
    if (writers.isEmpty()) return null
    return stringResource(R.string.post_byline, writerNames(writers))
}

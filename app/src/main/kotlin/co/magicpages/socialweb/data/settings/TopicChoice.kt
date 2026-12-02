package co.magicpages.socialweb.data.settings

import co.magicpages.socialweb.data.activitypub.Topic
import java.net.URI

/**
 * How one site's categories (Ghost's topics) are ordered and which are hidden in the Reader's and Explore's chips:
 * the slugs in the order the writer chose, and the slugs they switched off. Ghost's list stays the source of truth
 * and its own order is the default, so a category Ghost drops is gone from the list and one it adds shows at the
 * end until it is moved.
 */
data class TopicChoice(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    /** Whether this is Ghost's own order with every category shown, which needs nothing stored. */
    val isDefault: Boolean get() = order.isEmpty() && hidden.isEmpty()
}

/** Every one of [this], hidden ones included, in the order [choice] gives: the chosen ones first, then the rest in the service's order. */
fun List<Topic>.arranged(choice: TopicChoice): List<Topic> {
    val bySlug = LinkedHashMap<String, Topic>()
    // The first of a repeated slug wins, as the service lists it.
    for (topic in this) bySlug.putIfAbsent(topic.slug, topic)
    val chosen = choice.order.distinct().mapNotNull { bySlug.remove(it) }
    return chosen + bySlug.values
}

/** The categories to show: [arranged], without those [choice] hides. */
fun List<Topic>.visible(choice: TopicChoice): List<Topic> = arranged(choice).filter { it.slug !in choice.hidden }

/**
 * The key a site's choice is kept under: its host and path, lower-cased. The site, not the account, because
 * everyone signed in to a site sees the same categories.
 */
fun topicSiteKey(siteUrl: String): String {
    val uri = runCatching { URI(siteUrl.trim()) }.getOrNull()
    val host = uri?.host?.lowercase() ?: return siteUrl.trim().trimEnd('/').lowercase()
    val path = uri.path.orEmpty().trim('/').lowercase()
    return if (path.isEmpty()) host else "$host/$path"
}

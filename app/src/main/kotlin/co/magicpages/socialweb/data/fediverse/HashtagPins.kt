package co.magicpages.socialweb.data.fediverse

import java.util.Locale

/**
 * A hashtag pinned to Notes: the posts under [tag] as [server] shares them, shown as a page beside Following.
 * The tag keeps the case it was pinned with and is written without its "#".
 */
data class HashtagPin(val tag: String, val server: String) {
    /** What tells pins apart: the same tag on the same server, whatever the case, is one pin. */
    val id: String get() = "${server.lowercase(Locale.ROOT)} ${tag.lowercase(Locale.ROOT)}"

    fun matches(other: HashtagPin): Boolean = id == other.id
}

/**
 * A pin for [tag] (with or without "#") on [server], or null when either is empty. Hosts are case-insensitive,
 * so the pin keeps the server in lower case.
 */
fun hashtagPinOf(tag: String, server: String): HashtagPin? {
    val name = tag.trim().removePrefix("#").trim()
    val host = server.trim().lowercase(Locale.ROOT)
    return if (name.isEmpty() || host.isEmpty()) null else HashtagPin(name, host)
}

/** [pin] after the others, unless the list has it already (in any case): pinning twice keeps the place and the spelling of the first. */
fun List<HashtagPin>.pinned(pin: HashtagPin): List<HashtagPin> = if (any { it.matches(pin) }) this else this + pin

fun List<HashtagPin>.unpinned(pin: HashtagPin): List<HashtagPin> = filterNot { it.matches(pin) }

fun List<HashtagPin>.isPinned(pin: HashtagPin): Boolean = any { it.matches(pin) }

/** The pin at [from] moved to [to]; an index outside the list leaves it as it is. */
fun List<HashtagPin>.moved(from: Int, to: Int): List<HashtagPin> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** Pins as stored: one line each, the server and the tag apart by a tab (neither can hold one). */
fun encodeHashtagPins(pins: List<HashtagPin>): String = pins.joinToString("\n") { "${it.server}\t${it.tag}" }

/** The pins [encodeHashtagPins] wrote; lines that aren't a server and a tag are skipped, and a repeated pin is kept once. */
fun decodeHashtagPins(stored: String?): List<HashtagPin> =
    stored.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size == 2) hashtagPinOf(parts[1], parts[0]) else null
    }.fold(emptyList()) { pins, pin -> pins.pinned(pin) }

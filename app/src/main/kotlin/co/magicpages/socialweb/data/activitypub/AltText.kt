package co.magicpages.socialweb.data.activitypub

import java.text.BreakIterator

/** An image's description for people who can't see it. */
object AltText {
    /**
     * Ghost doesn't limit alt text, but Mastodon cuts image descriptions from other servers to this many
     * characters, so a longer one wouldn't reach everyone.
     */
    const val MaxLength = 1500

    /** The counter shows only this close to the limit, which few descriptions reach. */
    const val CounterThreshold = 100

    /**
     * How many characters [text] has as a person counts them: an emoji with a skin tone or a letter with an
     * accent is one, whatever number of UTF-16 units or code points it takes. The iOS app counts the same way.
     */
    fun length(text: String): Int {
        if (text.isEmpty()) return 0
        val breaks = BreakIterator.getCharacterInstance()
        breaks.setText(text)
        var count = 0
        while (breaks.next() != BreakIterator.DONE) count++
        return count
    }

    /** How many more characters [text] takes, negative over the limit. */
    fun left(text: String, limit: Int = MaxLength): Int = limit - length(text)

    /** Whether the counter shows for [text]: close to the limit, or past it. */
    fun showsCounter(text: String, limit: Int = MaxLength): Boolean = left(text, limit) <= CounterThreshold

    /** [text] cut to at most [limit] characters, never inside one. */
    fun clamp(text: String, limit: Int = MaxLength): String {
        // Most text is far below the limit, and fewer chars than the limit means fewer characters too.
        if (text.length <= limit) return text
        val breaks = BreakIterator.getCharacterInstance()
        breaks.setText(text)
        // The boundary after the limit-th character, or none when the text ends sooner.
        var end = 0
        repeat(limit) { if (end != BreakIterator.DONE) end = breaks.next() }
        return if (end == BreakIterator.DONE || end >= text.length) text else text.substring(0, end)
    }
}

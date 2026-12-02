package co.magicpages.socialweb.data.screens

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Recently opened profiles and posts, kept in memory for an hour so opening one again shows it straight away while it
 * refreshes in the background, instead of loading from nothing. Matches iOS's `RecentScreens`.
 */
@Singleton
class RecentScreens(private val now: () -> Long) {
    @Inject constructor() : this(System::currentTimeMillis)

    private class Entry(val value: Any, var openedAt: Long)

    private val entries = HashMap<String, Entry>()

    /** What was kept under [key], if it was kept within the last hour. Looking it up counts as opening it. */
    @Synchronized
    fun <T : Any> get(key: String, type: Class<T>): T? {
        val time = now()
        dropExpired(time)
        val entry = entries[key] ?: return null
        entry.openedAt = time
        return entry.value.takeIf(type::isInstance)?.let(type::cast)
    }

    /** Keeps [value] under [key]; beyond [Capacity] screens the least recently opened go first. */
    @Synchronized
    fun put(key: String, value: Any) {
        val time = now()
        dropExpired(time)
        entries[key] = Entry(value, time)
        while (entries.size > Capacity) {
            val oldest = entries.minByOrNull { it.value.openedAt }?.key ?: break
            entries.remove(oldest)
        }
    }

    /** Forgets [key]: its screen loads from nothing next time. */
    @Synchronized
    fun forget(key: String) {
        entries.remove(key)
    }

    private fun dropExpired(time: Long) {
        entries.values.removeAll { time - it.openedAt >= Lifetime }
    }

    inline fun <reified T : Any> get(key: String): T? = get(key, T::class.javaObjectType)

    companion object {
        /** How long a screen is kept after it was last opened. */
        const val Lifetime = 60L * 60 * 1000
        const val Capacity = 30
    }
}

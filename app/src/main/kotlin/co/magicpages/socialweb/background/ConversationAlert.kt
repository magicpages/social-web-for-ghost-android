package co.magicpages.socialweb.background

import co.magicpages.socialweb.data.account.StoredAccount

/**
 * When and how a site's alerts become conversation notifications: a message "from" the site, so
 * Android shows the site's avatar in place of the app icon. Matches the iOS app's communication
 * notifications.
 */
internal object ConversationAlert {
    private const val ShortcutPrefix = "site:"

    /**
     * With one account the app icon already says which site it is, so only a second account makes
     * the avatar worth showing (iOS does the same).
     */
    fun showsSite(accountCount: Int): Boolean = accountCount > 1

    /** The picture of the site's own profile, or its icon when the profile has none. */
    fun avatarUrl(account: StoredAccount): String? =
        account.profile.avatarUrl?.ifBlank { null } ?: account.site.iconUrl?.ifBlank { null }

    /**
     * Names the account's conversation for the system. The shortcut, the notifications' locus and
     * the sender share it, so all of the site's alerts stack in one conversation.
     */
    fun shortcutId(accountId: String): String = ShortcutPrefix + accountId
}

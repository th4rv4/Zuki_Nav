package com.th4rv4.zukinav.update

/** Why Android didn't install an update, and what to do about it, in plain words. */
object InstallErrors {

    // PackageInstaller's STATUS_FAILURE_... values, as numbers so this can be tested off the phone.
    const val BLOCKED = 2
    const val ABORTED = 3
    const val CONFLICT = 5
    const val STORAGE = 6
    const val INCOMPATIBLE = 7

    /** [status] and [message] as Android's installer reported them. */
    fun explain(status: Int, message: String?): String {
        val m = message.orEmpty().uppercase()
        return when {
            status == CONFLICT || "UPDATE_INCOMPATIBLE" in m ->
                "The installed app is signed with a different key, so Android can't update it. " + reinstall()
            "DOWNGRADE" in m ->
                "Android sees the installed app as newer than this release, which happens with a test build. " + reinstall()
            "VERIFICATION" in m || status == BLOCKED ->
                "Your phone blocked the install, usually Play Protect. Try again and choose to install anyway if it asks."
            status == ABORTED ->
                "The update wasn't installed. If your phone asked to allow installs from Zuki Nav, allow it and try again."
            status == STORAGE -> "There isn't enough free storage for the update."
            status == INCOMPATIBLE -> "This release doesn't support your phone."
            else -> "Android couldn't install the update." + (message?.takeIf { it.isNotBlank() }?.let { " It said: $it" } ?: "")
        }
    }

    private fun reinstall() =
        "Save a backup in Settings › Backup & Restore, uninstall Zuki Nav, then install the new version from GitHub. After that, updates work from here."
}

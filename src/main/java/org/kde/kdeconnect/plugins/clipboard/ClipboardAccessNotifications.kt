// SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
package org.kde.kdeconnect.plugins.clipboard

import android.os.Build
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Android's "Show clipboard access" setting, shared by all apps for the active user. */
internal class ClipboardAccessNotifications(
    private val run: (List<String>) -> String = ::runSettingsCommand,
) {
    fun isEnabled(): Boolean {
        return when (run(SETTINGS + listOf("get", "secure", KEY))) {
            "1" -> true
            "0" -> false
            // An unset per-user value inherits ClipboardService's device default.
            "null" -> when (run(listOf("/system/bin/device_config", "get", "clipboard", "show_access_notifications"))) {
                "false" -> false
                "true", "null" -> true
                else -> error("Unknown clipboard access notification default")
            }
            else -> error("Cannot read clipboard access notification setting")
        }
    }

    fun setEnabled(enabled: Boolean) {
        // Android can ignore a write, so verify the setting by reading it back.
        val _ = run(SETTINGS + listOf("put", "secure", KEY, if (enabled) "1" else "0"))
        check(isEnabled() == enabled) { "Android did not apply the clipboard access notification setting" }
    }

    private companion object {
        const val KEY = "clipboard_show_access_notifications"
        val SETTINGS = listOf("/system/bin/settings", "--user", "current")
    }
}

// Called only from a Shizuku user service binder thread, never on each clipboard read.
private fun runSettingsCommand(command: List<String>): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) throw UnsupportedOperationException()
    try {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        try {
            check(process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0) {
                "Clipboard access notification command failed"
            }
            return process.inputStream.bufferedReader().use { it.readText().trim() }
        } finally {
            process.destroy()
        }
    } catch (e: IOException) {
        throw IllegalStateException("Cannot access Android clipboard settings", e)
    }
}

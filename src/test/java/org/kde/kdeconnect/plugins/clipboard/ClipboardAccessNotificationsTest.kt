// SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
package org.kde.kdeconnect.plugins.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardAccessNotificationsTest {
    private val settings = listOf("/system/bin/settings", "--user", "current")
    private val read = settings + listOf("get", "secure", "clipboard_show_access_notifications")
    private val write = settings + listOf("put", "secure", "clipboard_show_access_notifications")
    private val default = listOf("/system/bin/device_config", "get", "clipboard", "show_access_notifications")

    @Test
    fun readingTracksExternalChangesWithoutWriting() {
        var value = "0"
        val notifications = ClipboardAccessNotifications { command ->
            assertEquals(read, command)
            value
        }
        assertFalse(notifications.isEnabled())
        value = "1"
        assertTrue(notifications.isEnabled())
    }

    @Test
    fun unsetSettingUsesTheDeviceDefault() {
        for ((value, expected) in listOf("null" to true, "true" to true, "false" to false)) {
            val notifications = ClipboardAccessNotifications { command ->
                when (command) {
                    read -> "null"
                    default -> value
                    else -> error("Unexpected command")
                }
            }
            assertEquals(expected, notifications.isEnabled())
        }
    }

    @Test
    fun hidingAndRestoringChangeOnlyTheActiveUsersAccessNotificationSetting() {
        val commands = mutableListOf<List<String>>()
        var value = "1"
        val notifications = ClipboardAccessNotifications { command ->
            commands.add(command)
            if (command == read) value else {
                value = command.last()
                ""
            }
        }
        notifications.setEnabled(false)
        notifications.setEnabled(true)
        assertEquals(listOf(write + "0", read, write + "1", read), commands)
    }

    @Test
    fun refusedWriteAndUnreadableSettingsAreNotReportedAsSuccess() {
        val unchanged = ClipboardAccessNotifications { if (it == read) "1" else "" }
        assertThrows(IllegalStateException::class.java) { unchanged.setEnabled(false) }
        val unavailable = ClipboardAccessNotifications { "Permission denied" }
        assertThrows(IllegalStateException::class.java) { unavailable.isEnabled() }
        val missingDefault = ClipboardAccessNotifications { if (it == read) "null" else "" }
        assertThrows(IllegalStateException::class.java) { missingDefault.isEnabled() }
    }
}

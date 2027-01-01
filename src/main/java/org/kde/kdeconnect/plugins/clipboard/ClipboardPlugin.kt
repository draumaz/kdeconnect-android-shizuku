/*
 * SPDX-FileCopyrightText: 2014 Albert Vaca Cintora <albertvaka@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
 */
package org.kde.kdeconnect.plugins.clipboard

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import org.kde.kdeconnect.NetworkPacket
import org.kde.kdeconnect.helpers.FilesHelper
import org.kde.kdeconnect.plugins.Plugin
import org.kde.kdeconnect.plugins.PluginFactory.LoadablePlugin
import org.kde.kdeconnect.plugins.clipboard.ClipboardListener.ClipboardFile
import org.kde.kdeconnect.plugins.clipboard.ClipboardListener.ClipboardObserver
import org.kde.kdeconnect.ui.PluginSettingsFragment
import org.kde.kdeconnect_tp.R
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

@LoadablePlugin
class ClipboardPlugin : Plugin() {
    override val displayName: String
        get() = context.resources.getString(R.string.pref_plugin_clipboard)

    override val description: String
        get() = context.resources.getString(R.string.pref_plugin_clipboard_desc)

    override val hasSettings: Boolean = true

    override val settingsScope = SettingsScope.PER_DEVICE

    override fun getSettingsFragment(activity: Activity): PluginSettingsFragment {
        return PluginSettingsFragment.newInstance(pluginKey, device.deviceId, R.xml.clipboardplugin_preferences)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    // Bound queued payloads so a slow transfer cannot retain arbitrary numbers of sockets.
    private val clipboardFileExecutor = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(2),
        { runnable -> Thread(runnable, "kdeconnect-clipboard-receive").apply { isDaemon = true } },
    )

    override fun onPacketReceived(np: NetworkPacket): Boolean {
        val content = np.getString("content")
        when (np.type) {
            PACKET_TYPE_CLIPBOARD -> {
                if (isDeviceLocalUri(content)) {
                    Log.w(TAG, "Ignoring a device-local clipboard URI")
                    return false
                }
                ClipboardListener.instance(context).setText(content)
                return true
            }
            PACKET_TYPE_CLIPBOARD_CONNECT -> {
                val packetTime = np.getLong("timestamp")
                // If the packetTime is 0, it means the timestamp is unknown (so do nothing).
                if (packetTime == 0L || packetTime < ClipboardListener.instance(context).updateTimestamp) {
                    return false
                }
                if ("content" in np) { // change clipboard if content is in NetworkPacket
                    if (isDeviceLocalUri(content)) {
                        Log.w(TAG, "Ignoring a device-local clipboard URI")
                    } else {
                        ClipboardListener.instance(context).setText(content)
                    }
                }
                return true
            }
            PACKET_TYPE_CLIPBOARD_FILE -> return receiveClipboardFile(np)
            else -> throw UnsupportedOperationException("Unknown packet type: ${np.type}")
        }
    }

    private fun shouldSkip(type: ClipboardListener.ClipboardContentType) =
        type == ClipboardListener.ClipboardContentType.Password &&
            preferences.getBoolean(context.getString(R.string.clipboard_preference_key_skip_sensitive), false)

    private val observer: ClipboardObserver = object : ClipboardObserver {
        override fun clipboardChanged(content: String, contentType: ClipboardListener.ClipboardContentType) {
            if (!shouldSkip(contentType)) propagateClipboard(content)
        }

        override fun clipboardFileChanged(file: ClipboardFile, contentType: ClipboardListener.ClipboardContentType) {
            if (!shouldSkip(contentType)) propagateClipboardFile(file)
        }
    }

    @VisibleForTesting
    fun propagateClipboard(content: String) {
        if (isDeviceLocalUri(content)) {
            Log.w(TAG, "Skipping device-local clipboard URI")
            return
        }

        val np = NetworkPacket(PACKET_TYPE_CLIPBOARD)
        np["content"] = content
        device.sendPacket(np)
    }

    /**
     * Sends the clipboard image using the KDE Connect clipboard-file protocol.
     *
     * The remote client must advertise kdeconnect.clipboard.file. Old clients
     * (for example Soduto) do not, and in that case the image is skipped instead
     * of leaking a device-local content:// URI as clipboard text.
     */
    @VisibleForTesting
    fun propagateClipboardFile(file: ClipboardFile): Boolean {
        // Device.supportsPacketType assumes support while capabilities are unknown.
        if (device.deviceInfo.incomingCapabilities?.contains(PACKET_TYPE_CLIPBOARD_FILE) != true) return false
        if (!file.file.isFile || file.size !in 1..ClipboardImageCache.MAX_BYTES) return false
        val input = try {
            file.file.inputStream()
        } catch (_: IOException) {
            // Android may have evicted the cached image since it was copied.
            return false
        }
        val packet = NetworkPacket(PACKET_TYPE_CLIPBOARD_FILE).apply {
            this["filename"] = file.displayName
            this["timestamp"] = ClipboardListener.instance(context).updateTimestamp
            payload = NetworkPacket.Payload(input, file.size)
        }
        device.sendPacket(packet)
        return true
    }

    private fun sendConnectPacket() {
        val listener = ClipboardListener.instance(context)
        if (shouldSkip(listener.currentContentType)) return
        listener.currentFile?.let { file ->
            // A received image must not bounce back on reconnect.
            if (file.contentUri == null) propagateClipboardFile(file)
            return
        }
        val content = listener.currentContent ?: return
        if (isDeviceLocalUri(content)) return
        val np = NetworkPacket(PACKET_TYPE_CLIPBOARD_CONNECT)
        np["timestamp"] = listener.updateTimestamp
        np["content"] = content
        device.sendPacket(np)
    }

    override fun onCreate() {
        ClipboardListener.instance(context).registerObserver(observer)
        sendConnectPacket()
    }

    override fun onDestroy() {
        ClipboardListener.instance(context).removeObserver(observer)
        clipboardFileExecutor.shutdown() // Queued jobs still have to close their payloads.
    }

    override val supportedPacketTypes: Array<String> =
        arrayOf(PACKET_TYPE_CLIPBOARD, PACKET_TYPE_CLIPBOARD_CONNECT, PACKET_TYPE_CLIPBOARD_FILE)

    override val outgoingPacketTypes: Array<String> =
        arrayOf(PACKET_TYPE_CLIPBOARD, PACKET_TYPE_CLIPBOARD_CONNECT, PACKET_TYPE_CLIPBOARD_FILE)

    override fun getUiButtons(): List<PluginUiButton> {
        return if (!canSyncAutomatically(context)) {
            listOf(PluginUiButton(context.getString(R.string.send_clipboard), R.drawable.ic_baseline_content_paste_24) { _: Activity? ->
                userInitiatedSendClipboard()
            })
        } else {
            emptyList()
        }
    }

    override fun getUiMenuEntries(): List<PluginUiMenuEntry> {
        return if (canSyncAutomatically(context)) {
            // If automatic sync is supported, add the manual action less prominently, as a menu entry instead of a button.
            listOf(PluginUiMenuEntry(context.getString(R.string.send_clipboard)) { _: Activity? ->
                userInitiatedSendClipboard()
            })
        } else {
            emptyList()
        }
    }

    private fun userInitiatedSendClipboard() {
        if (!isDeviceInitialized) return

        val listener = ClipboardListener.instance(context)

        val file = listener.currentFile
        if (file != null) {
            // Don't check if the content is sensitive, just send it.
            if (!propagateClipboardFile(file)) return
            Toast.makeText(context, R.string.pref_plugin_clipboard_sent, Toast.LENGTH_SHORT).show()
            return
        }

        val currentContent = listener.currentContent
        if (currentContent != null) {
            if (isDeviceLocalUri(currentContent)) {
                return
            }
            propagateClipboard(currentContent)
            Toast.makeText(context, R.string.pref_plugin_clipboard_sent, Toast.LENGTH_SHORT).show()
            return
        }

        // The listener has not seen a clipboard change yet (for example on Android 10
        // before Shizuku has connected). Read it directly if we are allowed to.
        val clipboardManager = context.getSystemService<ClipboardManager>()!!
        if (!clipboardManager.hasPrimaryClip()) return

        val item: ClipData.Item = clipboardManager.primaryClip?.getItemAt(0) ?: return
        val content = item.text?.toString() ?: item.htmlText ?: return
        if (isDeviceLocalUri(content)) return
        // Don't check if the content is sensitive, just send it
        propagateClipboard(content)
        Toast.makeText(context, R.string.pref_plugin_clipboard_sent, Toast.LENGTH_SHORT).show()
    }

    private fun receiveClipboardFile(np: NetworkPacket): Boolean {
        val payload = np.payload ?: return false
        val listener = ClipboardListener.instance(context)
        val localTime = listener.updateTimestamp
        val packetTime = np.getLong("timestamp")
        val name = np.getString("filename")
        val type = FilesHelper.getMimeTypeFromFile(name.lowercase())
        val input = payload.inputStream
        if (input == null || !np.hasPayload() || np.payloadSize > ClipboardImageCache.MAX_BYTES ||
            !type.startsWith("image/") || (packetTime > 0 && packetTime < localTime)
        ) {
            payload.close()
            return false
        }

        try {
            clipboardFileExecutor.execute {
                payload.use {
                    if (clipboardFileExecutor.isShutdown) return@execute
                    val file = try {
                        val safeName = ClipboardImageCache.fileName(name, type)
                        ClipboardImageCache.store(context, safeName, input, np.payloadSize)
                    } catch (e: IOException) {
                        Log.w(TAG, "Cannot receive clipboard image", e)
                        return@execute
                    }
                    mainHandler.post {
                        // A newer copy may have arrived while the payload was in flight.
                        if (clipboardFileExecutor.isShutdown || listener.updateTimestamp != localTime) {
                            file.delete()
                        } else {
                            listener.setFile(file, type)
                        }
                    }
                }
            }
            return true
        } catch (_: RejectedExecutionException) {
            payload.close()
            return false
        }
    }

    private fun isDeviceLocalUri(content: String): Boolean {
        val value = content.trimStart()
        return value.startsWith("content://", ignoreCase = true) || value.startsWith("file://", ignoreCase = true)
    }

    companion object {
        private const val TAG = "ClipboardPlugin"

        /**
         * Packet containing just clipboard contents, sent when a device updates its clipboard.
         *
         * The body should look like so:
         * {
         * "content": "password"
         * }
         */
        const val PACKET_TYPE_CLIPBOARD = "kdeconnect.clipboard"

        /**
         * Packet containing file data, sent when a device updates its clipboard and the top element is an image/file.
         *
         * The body should look like so:
         * {
         * "filename": "image.jpg"
         * }
         */
        const val PACKET_TYPE_CLIPBOARD_FILE = "kdeconnect.clipboard.file"

        /**
         * Packet containing clipboard contents and a timestamp that the contents were last updated, sent
         * on first connection
         *
         * The timestamp is milliseconds since epoch. It can be 0, which indicates that the clipboard
         * update time is currently unknown.
         *
         * The body should look like so:
         * {
         * "timestamp": 542904563213,
         * "content": "password"
         * }
         */
        const val PACKET_TYPE_CLIPBOARD_CONNECT = "kdeconnect.clipboard.connect"

        fun canSyncAutomatically(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return true
            }
            // Check if hack to read clipboard changes from logs is enabled
            return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED
        }
    }
}

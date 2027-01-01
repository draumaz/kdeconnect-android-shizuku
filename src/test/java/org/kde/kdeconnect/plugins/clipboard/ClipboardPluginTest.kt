package org.kde.kdeconnect.plugins.clipboard

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PersistableBundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kde.kdeconnect.Device
import org.kde.kdeconnect.MockSharedPreference
import org.kde.kdeconnect.NetworkPacket
import org.kde.kdeconnect_tp.R
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class ClipboardPluginTest {
    private lateinit var clipboardPlugin: ClipboardPlugin
    private lateinit var clipboardListener: ClipboardListener
    private lateinit var context: Application
    private lateinit var device: Device
    private lateinit var preferences: MockSharedPreference
    private var packet: NetworkPacket? = null

    private companion object {
        const val SKIP_SENSITIVE_PREF_KEY = "clipboard_skip_sensitive_sync"
        const val PREFERENCES_NAME = "testDevice_ClipboardPlugin_preferences"
    }

    @Before
    fun setup() {
        preferences = MockSharedPreference()
        context = spyk(ApplicationProvider.getApplicationContext()) {
            every { getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) } returns preferences
            every { getString(R.string.clipboard_preference_key_skip_sensitive) } returns SKIP_SENSITIVE_PREF_KEY
        }

        val realListener = ClipboardListener.instance(context)
        shadowOf(Looper.getMainLooper()).idle()
        clipboardListener = spyk(realListener)

        mockkObject(ClipboardListener.Companion)
        every { ClipboardListener.instance(context) } returns clipboardListener

        device = mockk {
            every { deviceId } returns "testDevice"
            every { deviceInfo.incomingCapabilities } returns null
            every { sendPacket(any()) } answers {
                packet = arg<NetworkPacket>(0)
            }
        }

        clipboardPlugin = ClipboardPlugin().also {
            it.setContext(context, device)
        }
    }

    @After
    fun cleanup() {
        clipboardPlugin.onDestroy()
        unmockkObject(ClipboardListener.Companion)
        packet?.payload?.close()
        packet = null
        preferences.edit().clear().apply()
    }

    // REMOTE -> LOCAL

    @Test
    fun testReceiveAndApplyClipboardUpdate() {
        val content = "Gr5hDjL68YQKfH6pez7n59Dm6"
        val packet = NetworkPacket("kdeconnect.clipboard").apply {
            set("content", content)
        }

        Assert.assertTrue(clipboardPlugin.onPacketReceived(packet))

        // Verify that the clipboard content has been set
        verify(exactly = 1) { clipboardListener.setText(content) }
    }

    @Test
    fun testReceiveAndDiscardClipboardUpdateTimestampZero() {
        val content = "DLWq7RvblSa6zFPrwLjs9JAdA"
        val timestamp = System.currentTimeMillis()
        val packet = NetworkPacket("kdeconnect.clipboard.connect").apply {
            set("content", content)
            set("timestamp", timestamp)
        }

        every { clipboardListener.updateTimestamp } returns 0L // Existing timestamp is invalid

        Assert.assertTrue(clipboardPlugin.onPacketReceived(packet))

        // Verify that the clipboard content is updated
        verify(exactly = 1) { clipboardListener.setText(content) }
    }

    @Test
    fun testReceiveAndDiscardClipboardUpdateTimestampOld() {
        val content = "2aZB2x22brdYSubSPPDr864LW"
        val timestamp = System.currentTimeMillis() - 1000 // Simulating an older timestamp
        val packet = NetworkPacket("kdeconnect.clipboard.connect").apply {
            set("content", content)
            set("timestamp", timestamp)
        }

        every { clipboardListener.updateTimestamp } returns timestamp + 1000

        Assert.assertFalse(clipboardPlugin.onPacketReceived(packet))

        // Verify that the clipboard content is NOT updated
        verify(exactly = 0) { clipboardListener.setText(content) }
    }

    @Test
    fun testReceiveLocalContentUriIsIgnored() {
        val packet = NetworkPacket("kdeconnect.clipboard").apply {
            set("content", "content://com.chrome.dev.FileProvider/images/screenshot/17940544564891603890348292716354.jpg")
        }

        // A content:// URI is only valid on the device that created it; syncing it
        // as text must not touch the local clipboard.
        Assert.assertFalse(clipboardPlugin.onPacketReceived(packet))
        verify(exactly = 0) { clipboardListener.setText(any()) }
    }

    @Test
    fun testReceiveClipboardFile() {
        var received: File? = null
        every { clipboardListener.setFile(any(), any()) } answers { received = firstArg() }
        val packet = NetworkPacket(ClipboardPlugin.PACKET_TYPE_CLIPBOARD_FILE).apply {
            set("filename", "../clipboard.png")
            payload = NetworkPacket.Payload("PNG".toByteArray())
        }
        Assert.assertTrue(clipboardPlugin.onPacketReceived(packet))

        // File creation precedes copying and the main-thread callback.
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 5000
        while (received == null && System.currentTimeMillis() < deadline) {
            looper.idle()
            Thread.sleep(10)
        }
        val file = checkNotNull(received)
        Assert.assertEquals(File(context.cacheDir, "clipboard/clipboard.png"), file)
        Assert.assertEquals("PNG", file.readText())
        verify(exactly = 1) { clipboardListener.setFile(file, "image/png") }
    }

    @Test
    fun rejectInvalidClipboardImagesAndCloseThePayload() {
        every { clipboardListener.updateTimestamp } returns 100L
        for ((filename, size, time) in listOf(
            Triple("image.png", 1L, 99L),
            Triple("image.png", ClipboardImageCache.MAX_BYTES + 1, 101L),
            Triple("file.apk", 1L, 101L),
            Triple("", 1L, 101L),
            Triple("empty.jpg", 0L, 101L),
        )) {
            var closed = false
            val stream = object : ByteArrayInputStream(byteArrayOf(1)) {
                override fun close() { closed = true }
            }
            val packet = NetworkPacket(ClipboardPlugin.PACKET_TYPE_CLIPBOARD_FILE).apply {
                set("filename", filename)
                set("timestamp", time)
                payload = NetworkPacket.Payload(stream, size)
            }
            Assert.assertFalse(clipboardPlugin.onPacketReceived(packet))
            Assert.assertTrue(closed)
        }
        verify(exactly = 0) { clipboardListener.setFile(any(), any()) }
    }

    @Test
    fun incompleteImageDoesNotOverwriteEarlierCopyOrLeavePartialFile() {
        val name = ClipboardImageCache.fileName("../test.png", "image/png")
        val first = ClipboardImageCache.store(context, name, "first".byteInputStream())
        Assert.assertThrows(IOException::class.java) {
            ClipboardImageCache.store(context, name, "partial".byteInputStream(), 42)
        }
        Assert.assertEquals("first", first.readText())
        Assert.assertEquals(listOf(first), first.parentFile!!.listFiles()!!.toList())
    }

    @Test
    @Config(sdk = [34], application = Application::class)
    fun shellReaderPreservesSensitiveImageAndIgnoresFilePaths() {
        val uri = Uri.parse("content://test.clip/image.png")
        val clip = ClipData("image", arrayOf("text/plain", "image/png"), ClipData.Item(uri))
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        Assert.assertEquals(ShellClip(uri.toString(), true, "image/png"), ShellClipboardReader.snapshot(clip))
        val local = ClipData("image", arrayOf("image/png"), ClipData.Item(Uri.parse("file:///local.png")))
        Assert.assertNull(ShellClipboardReader.snapshot(local))
    }

    @Test
    fun changingSensitivityOnTheSameImageUpdatesTheClipboard() {
        val image = File(context.cacheDir, "recopied.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val uri = Uri.parse("content://test.clip/recopied.png")
        for (sensitive in listOf(true, false, true)) {
            val source = ParcelFileDescriptor.open(image, ParcelFileDescriptor.MODE_READ_ONLY)
            clipboardListener.onPrivilegedClipboardFile(uri, "image/png", image.name, image.length(), sensitive, source)
            shadowOf(Looper.getMainLooper()).idle()
            val expected = if (sensitive) ClipboardListener.ClipboardContentType.Password else ClipboardListener.ClipboardContentType.File
            Assert.assertEquals(expected, clipboardListener.currentContentType)
        }
    }

    @Test
    fun doNotSendLocalUrisAsTextOrOnReconnect() {
        val uri = "content://example/123"
        every { clipboardListener.currentContent } returns uri
        clipboardPlugin.propagateClipboard(uri)
        clipboardPlugin.propagateClipboard("file:///local.png")
        clipboardPlugin.onCreate()
        verify(exactly = 0) { device.sendPacket(any()) }
    }

    @Test
    fun skipClipboardImageForIncompatiblePeerAndSensitiveReconnect() {
        val file = File(context.cacheDir, "secret.png").apply { writeText("photo") }
        val image = ClipboardListener.ClipboardFile(file, file.name, "image/png", file.length())
        Assert.assertFalse(clipboardPlugin.propagateClipboardFile(image))
        every { device.deviceInfo.incomingCapabilities } returns setOf(ClipboardPlugin.PACKET_TYPE_CLIPBOARD)
        Assert.assertFalse(clipboardPlugin.propagateClipboardFile(image))
        every { device.deviceInfo.incomingCapabilities } returns setOf(ClipboardPlugin.PACKET_TYPE_CLIPBOARD_FILE)
        every { clipboardListener.currentFile } returns image
        every { clipboardListener.currentContentType } returns ClipboardListener.ClipboardContentType.Password
        preferences.edit().putBoolean(SKIP_SENSITIVE_PREF_KEY, true).apply()
        clipboardPlugin.onCreate()
        verify(exactly = 0) { device.sendPacket(any()) }
    }

    @Test
    fun receivedImageDoesNotEchoOnReconnect() {
        val file = File(context.cacheDir, "received.png").apply { writeText("photo") }
        val uri = Uri.parse("content://test/received.png")
        every { clipboardListener.currentFile } returns
            ClipboardListener.ClipboardFile(file, file.name, "image/png", file.length(), uri)
        every { device.deviceInfo.incomingCapabilities } returns setOf(ClipboardPlugin.PACKET_TYPE_CLIPBOARD_FILE)
        clipboardPlugin.onCreate()
        verify(exactly = 0) { device.sendPacket(any()) }
    }

    @Test(expected = UnsupportedOperationException::class)
    fun testReceiveInvalidPacket() {
        val invalidPacket = NetworkPacket("invalid.type")
        clipboardPlugin.onPacketReceived(invalidPacket) // Should throw exception
    }

    // LOCAL -> REMOTE

    @Test
    fun testOnCreate() {
        val content = "B7n30xe0NNO6Y1J7PXOFj6pGd"
        every { clipboardListener.currentContent } returns content
        every { clipboardListener.currentContentType } returns ClipboardListener.ClipboardContentType.Text

        clipboardPlugin.onCreate()

        val sentPacket = checkNotNull(packet)
        Assert.assertEquals("kdeconnect.clipboard.connect", sentPacket.type)
        Assert.assertEquals(0, sentPacket.getLong("timestamp"))
        Assert.assertEquals(content, sentPacket.getString("content"))
    }

    @Test
    fun testSendConnectPacketSkippedWhenClipSensitiveAndPreferenceOn() {
        preferences.edit().putBoolean(SKIP_SENSITIVE_PREF_KEY, true).apply()

        every { clipboardListener.currentContent } returns "secret"
        every { clipboardListener.currentContentType } returns ClipboardListener.ClipboardContentType.Password
        every { clipboardListener.updateTimestamp } returns 12345L

        clipboardPlugin.onCreate()

        Assert.assertNull(packet)
        verify(exactly = 0) { device.sendPacket(any()) }
    }

    @Test
    fun testSendConnectPacketSentWhenClipSensitiveButPreferenceOff() {
        preferences.edit().putBoolean(SKIP_SENSITIVE_PREF_KEY, false).apply()

        val content = "still-sent"
        every { clipboardListener.currentContent } returns content
        every { clipboardListener.currentContentType } returns ClipboardListener.ClipboardContentType.Password
        every { clipboardListener.updateTimestamp } returns 999L

        clipboardPlugin.onCreate()

        val sentPacket = checkNotNull(packet)
        Assert.assertEquals("kdeconnect.clipboard.connect", sentPacket.type)
        Assert.assertEquals(content, sentPacket.getString("content"))
    }

    @Test
    fun testPropagateClipboard() {
        val content = "llY3kfZNhPur9ldTWEuHQBHPC"
        every { clipboardListener.currentContent } returns content

        clipboardPlugin.propagateClipboard(content)

        val sentPacket = checkNotNull(packet)
        Assert.assertEquals("kdeconnect.clipboard", sentPacket.type)
        Assert.assertEquals(content, sentPacket.getString("content"))
    }

    @Test
    fun testPropagateClipboardFileUsesFilePacket() {
        val file = File(context.cacheDir, "clipboard.png").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        every { device.deviceInfo.incomingCapabilities } returns setOf(ClipboardPlugin.PACKET_TYPE_CLIPBOARD_FILE)

        clipboardPlugin.propagateClipboardFile(
            ClipboardListener.ClipboardFile(file, "clipboard.png", "image/png", file.length()),
        )

        val sentPacket = checkNotNull(packet)
        Assert.assertEquals(ClipboardPlugin.PACKET_TYPE_CLIPBOARD_FILE, sentPacket.type)
        Assert.assertEquals("clipboard.png", sentPacket.getString("filename"))
        Assert.assertEquals(file.length(), sentPacket.payloadSize)
        sentPacket.payload?.close()
    }

}

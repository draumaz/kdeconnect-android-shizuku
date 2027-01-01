package org.kde.kdeconnect.plugins.clipboard

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import org.kde.kdeconnect_tp.BuildConfig
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class ClipboardMonitorUserService @JvmOverloads constructor(
    context: Context? = null
) : IClipboardMonitorService.Stub() {

    private val rootHelper = if (android.os.Process.myUid() == 0) RootClipboardHelper(context) else null
    private val accessNotifications = ClipboardAccessNotifications()

    override fun areClipboardAccessNotificationsEnabled(): Boolean = accessNotifications.isEnabled()

    override fun setClipboardAccessNotificationsEnabled(enabled: Boolean) = accessNotifications.setEnabled(enabled)

    @Volatile
    private var callback: IClipboardMonitorCallback? = null

    @Volatile
    private var worker: Thread? = null

    @Volatile
    private var process: Process? = null

    @Volatile
    private var lastDeliveredClipboard: ShellClip? = null

    private val lock = Any()

    private fun clipboardLogcatFilter(): String {
        return if (android.os.Build.VERSION.SDK_INT > android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            "E ClipboardService"
        } else {
            "ClipboardService:E"
        }
    }

    private fun clipboardLogcatSince(): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
    }

    override fun start(callback: IClipboardMonitorCallback?) {
        synchronized(lock) {
            this.callback = callback

            val existing = worker
            if (existing != null && existing.isAlive) {
                Log.d(TAG, "start(): worker already alive")
                return
            }

            Log.d(TAG, "start(): launching logcat watcher")
            worker = Thread(
                { runLoop() },
                "kdeconnect-clipboard-monitor"
            ).apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun runLoop() {
        var nextRead = 0L
        while (!Thread.currentThread().isInterrupted) {
            var localProcess: Process? = null

            try {
                Log.d(
                    TAG,
                    "runLoop(): starting watcher uid=${android.os.Process.myUid()} pid=${android.os.Process.myPid()}"
                )

                localProcess = ProcessBuilder(
                    "logcat",
                    "-T", clipboardLogcatSince(),
                    clipboardLogcatFilter(),
                    "*:S"
                )
                    .redirectErrorStream(true)
                    .start()

                synchronized(lock) {
                    process = localProcess
                }

                BufferedReader(InputStreamReader(localProcess.inputStream)).useLines { lines ->
                    for (line in lines) {
                        if (Thread.currentThread().isInterrupted) break
                        if (!line.contains(BuildConfig.APPLICATION_ID) || !line.contains("Denying clipboard access")) continue
                        val now = SystemClock.elapsedRealtime()
                        if (now < nextRead) continue
                        // Allow Android to finish committing the new clip before reading it.
                        Thread.sleep(120)
                        val clip = if (rootHelper != null) rootHelper.read() else ShellClipboardReader.read()
                        nextRead = now + if (clip == null) 1000 else 300
                        if (clip == null || clip == lastDeliveredClipboard) continue

                        val client = callback ?: break
                        if (clip.imageType == null) {
                            client.onClipboardTextChanged(clip.value, clip.sensitive)
                        } else {
                            val uri = Uri.parse(clip.value)
                            openImage(uri).use { fd ->
                                client.onClipboardFileChanged(
                                    fd, clip.value, clip.imageType, uri.lastPathSegment, -1, clip.sensitive
                                )
                            }
                        }
                        lastDeliveredClipboard = clip
                    }
                }
                localProcess.waitFor()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                Log.w(TAG, "Clipboard watcher failed", e)
            } finally {
                localProcess?.destroy()
                synchronized(lock) {
                    if (process === localProcess) process = null
                }
            }
            try {
                Thread.sleep(1000)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        rootHelper?.close()
    }

    private fun openImage(uri: Uri): ParcelFileDescriptor? {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
        // The app can open its own cached images. Let the listener distinguish
        // an echo from a deliberate re-copy without starting a shell reader.
        if (uri.authority == "${BuildConfig.APPLICATION_ID}.fileprovider" && uri.pathSegments.firstOrNull() == "clipboard") {
            return null
        }

        // For other providers only the shell received the URI grant. Stream
        // through a pipe without leaving files in shared temporary storage.
        val value = uri.toString()
        require('\n' !in value && '\r' !in value && '\u0000' !in value)
        val child = if (rootHelper == null) {
            ProcessBuilder("/system/bin/content", "read", "--uri", value)
        } else {
            // The URI is data on stdin, never part of a command.
            rootHelper.shellCommand(
                "IFS= read -r uri && exec /system/bin/content read --uri \"\$uri\"")
        }.start()
        // Keep diagnostics out of the image stream on all supported API levels.
        child.errorStream.close()
        if (rootHelper != null) child.outputStream.bufferedWriter().use { it.write("$value\n") }
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        thread(name = "clipboard-image", isDaemon = true) {
            val output = ParcelFileDescriptor.AutoCloseOutputStream(writeEnd)
            try {
                child.inputStream.use { it.copyTo(output) }
                if (child.waitFor() != 0) throw IOException("Image provider failed")
            } catch (e: IOException) {
                Log.w(TAG, "Could not stream clipboard image", e)
            } finally {
                child.destroy()
                output.close()
            }
        }
        return readEnd
    }

    override fun stop() {
        synchronized(lock) {
            try {
                worker?.interrupt()
            } catch (_: Throwable) {
            }

            try {
                process?.destroy()
            } catch (_: Throwable) {
            }

            rootHelper?.close()
            worker = null
            process = null
            callback = null
            lastDeliveredClipboard = null
            Log.d(TAG, "stop(): stopped")
        }
    }

    override fun destroy() {
        Log.d(TAG, "destroy()")
        stop()
        System.exit(0)
    }

    companion object {
        private const val TAG = "KDEClipboardService"
    }
}

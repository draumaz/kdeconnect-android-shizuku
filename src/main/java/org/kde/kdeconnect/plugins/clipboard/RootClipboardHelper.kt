// SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
package org.kde.kdeconnect.plugins.clipboard

import android.content.Context
import android.os.Process
import android.util.Base64
import android.util.Log
import org.kde.kdeconnect_tp.BuildConfig
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException

/** Owned by the clipboard watcher. Only used when Shizuku itself runs as root. */
internal class RootClipboardHelper(private val context: Context?) : Closeable {
    @Volatile private var process: java.lang.Process? = null
    private lateinit var reader: BufferedReader
    private lateinit var writer: BufferedWriter

    private fun apkPath(): String {
        context?.takeIf { it.packageName == BuildConfig.APPLICATION_ID }?.applicationInfo?.sourceDir?.let { return it }
        val pm = ProcessBuilder("/system/bin/pm", "path", BuildConfig.APPLICATION_ID).start()
        try {
            return pm.inputStream.bufferedReader().useLines { lines ->
                lines.first { it.startsWith("package:") && it.endsWith(".apk") }.removePrefix("package:")
            }
        } finally {
            pm.destroy()
        }
    }

    // The AOSP su binary expects an executable, whereas Magisk accepts -c.
    private var aospSu = false

    fun shellCommand(command: String): ProcessBuilder {
        val uid = ShellClipboardReader.SHELL_UID.toString()
        return if (aospSu) ProcessBuilder("su", uid, "/system/bin/sh", "-c", command)
        else ProcessBuilder("su", uid, "-c", command)
    }

    private fun start() {
        check(Process.myUid() == 0)
        val path = apkPath()
        require(path.startsWith("/") && path.endsWith(".apk") && '\'' !in path)
        val command = "CLASSPATH='$path' exec /system/bin/app_process /system/bin ${ShellClipboardReader::class.java.name}"
        for (aosp in listOf(false, true)) {
            aospSu = aosp
            val child = shellCommand(command).start()
            process = child
            reader = child.inputStream.bufferedReader()
            writer = child.outputStream.bufferedWriter()
            if (reader.readLine() == "READY uid=${ShellClipboardReader.SHELL_UID}") return
            close()
        }
        throw IOException("Shell clipboard helper did not start as shell")
    }

    fun read(): ShellClip? {
        try {
            if (process == null) start()
            writer.write("READ\n")
            writer.flush()
            val line = reader.readLine() ?: throw IOException("Shell clipboard helper stopped")
            if (line == "ERR") return null
            val fields = line.split(' ', limit = 4)
            require(fields.size == 4 && fields[0] == "OK" && fields[1] in listOf("0", "1"))
            val value = String(Base64.decode(fields[2], Base64.NO_WRAP), Charsets.UTF_8)
            val type = String(Base64.decode(fields[3], Base64.NO_WRAP), Charsets.UTF_8)
            return ShellClip(value, fields[1] == "1", type.ifEmpty { null })
        } catch (e: Exception) {
            close()
            Log.w("KDEClipboardService", "Shell clipboard helper failed", e)
            return null
        }
    }

    override fun close() {
        process?.destroy()
        process = null
    }
}

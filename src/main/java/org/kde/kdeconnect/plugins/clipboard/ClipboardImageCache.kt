// SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
package org.kde.kdeconnect.plugins.clipboard

import android.content.Context
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Shared by the local clipboard and all paired devices. Call on a worker thread. */
internal object ClipboardImageCache {
    const val MAX_BYTES = 50L * 1024 * 1024
    private const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    fun fileName(name: String?, mimeType: String): String {
        val base = name.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.').replace(Regex("""[\p{Cntrl}:*?"<>|]"""), "_")
            .take(60).trim(' ', '.').ifEmpty { "clipboard" }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "png"
        return "$base.$extension"
    }

    /** The caller owns the input stream, which can also belong to a NetworkPacket.Payload. */
    fun store(context: Context, name: String, input: InputStream, expectedSize: Long = -1): File {
        val directory = File(context.cacheDir, "clipboard")
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Cannot create clipboard cache")
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        directory.listFiles()?.forEach { if (it.isFile && it.lastModified() < cutoff) it.delete() }

        // Cache writes for different peers and local copies may race.
        val basename = File(name).name
        val extension = basename.substringAfterLast('.')
        val stem = basename.substringBeforeLast('.')
        var target = File(directory, basename)
        var suffix = 1
        while (!target.createNewFile()) target = File(directory, "$stem (${suffix++}).$extension")

        var complete = false
        try {
            var total = 0L
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_BYTES) throw IOException("Clipboard image exceeds size limit")
                    output.write(buffer, 0, count)
                }
            }
            if (total == 0L || (expectedSize > 0 && total != expectedSize)) {
                throw IOException("Empty or incomplete clipboard image")
            }
            complete = true
            return target
        } finally {
            if (!complete) target.delete()
        }
    }
}

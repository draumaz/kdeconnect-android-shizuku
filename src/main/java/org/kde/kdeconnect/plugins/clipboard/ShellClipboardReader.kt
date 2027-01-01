// SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
package org.kde.kdeconnect.plugins.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ContentResolver
import android.os.IBinder
import android.os.Process
import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader

/** A non-null MIME type identifies an image content URI. Never send that URI as text. */
internal data class ShellClip(val value: String, val sensitive: Boolean, val imageType: String? = null)

/**
 * Shizuku started as root must open the clipboard binder in a separate shell-UID
 * process. The same reader runs in-process when Shizuku already runs as shell.
 */
internal object ShellClipboardReader {
    const val SHELL_UID = 2000
    private const val SHELL_PACKAGE = "com.android.shell"

    @JvmStatic
    fun main(args: Array<String>) {
        if (Process.myUid() != SHELL_UID) return
        println("READY uid=$SHELL_UID")
        val reader = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))
        while (reader.readLine() == "READ") {
            val clip = runCatching { read() }.getOrNull()
            if (clip == null) {
                println("ERR")
            } else {
                // Base64 keeps newlines in text from becoming protocol delimiters.
                val value = Base64.encodeToString(clip.value.toByteArray(), Base64.NO_WRAP)
                val type = Base64.encodeToString(clip.imageType.orEmpty().toByteArray(), Base64.NO_WRAP)
                println("OK ${if (clip.sensitive) 1 else 0} $value $type")
            }
            System.out.flush()
        }
    }

    fun read(): ShellClip? {
        check(Process.myUid() == SHELL_UID)
        val binder = getClipboardBinder() ?: return null
        val clipboard = getClipboardInterface(binder) ?: return null
        val methods = clipboard.javaClass.methods
            .filter { it.name == "getPrimaryClip" }
            .sortedByDescending { it.parameterCount }

        for (method in methods) {
            val args = buildArgsFor(method.parameterTypes, SHELL_PACKAGE) ?: continue
            val clip = runCatching { method.invoke(clipboard, *args) as? ClipData }.getOrNull() ?: continue
            return snapshot(clip)
        }
        return null
    }

    internal fun snapshot(clip: ClipData): ShellClip? {
        if (clip.itemCount == 0) return null
        val item = clip.getItemAt(0)
        val sensitive = clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        val uri = item.uri
        if (uri?.scheme == ContentResolver.SCHEME_CONTENT) {
            val type = clip.description.filterMimeTypes("image/*")?.firstOrNull()
            if (type != null) return ShellClip(uri.toString(), sensitive, type)
        }
        // Local file paths and intent contents do not belong on a paired device.
        val text = item.text?.toString() ?: item.htmlText ?: return null
        return ShellClip(text, sensitive)
    }

    private fun getClipboardBinder(): IBinder? {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val getService = serviceManager.getDeclaredMethod("getService", String::class.java)
        return getService.invoke(null, "clipboard") as? IBinder
    }

    private fun getClipboardInterface(binder: IBinder): Any? {
        val stub = Class.forName("android.content.IClipboard\$Stub")
        val asInterface = stub.getDeclaredMethod("asInterface", IBinder::class.java)
        return asInterface.invoke(null, binder)
    }

    private fun buildArgsFor(paramTypes: Array<Class<*>>, opPkg: String): Array<Any?>? {
        val args = arrayOfNulls<Any>(paramTypes.size)
        for (i in paramTypes.indices) {
            val type = paramTypes[i]
            args[i] = when {
                type == String::class.java -> if (i == 0) opPkg else null
                type.name == "int" || type == Int::class.javaObjectType -> 0
                type.name == "long" || type == Long::class.javaObjectType -> 0L
                type.name == "boolean" || type == Boolean::class.javaObjectType -> false
                !type.isPrimitive -> null
                else -> return null
            }
        }
        return args
    }
}

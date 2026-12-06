package com.clipvault.app.engine

import android.content.Context
import android.net.Uri
import java.io.File

data class CookiesInfo(
    val exists: Boolean,
    val lineCount: Int = 0,
    val sizeBytes: Long = 0L
)

/**
 * Stores the user's optional Netscape-format cookies.txt exclusively inside app-private
 * noBackupFilesDir so it is never included in Android cloud backup or shared externally.
 */
object CookiesStore {
    private const val FILE_NAME = "user_cookies.txt"
    private const val MAX_BYTES = 2 * 1024 * 1024 // 2 MB sanity limit

    fun file(context: Context): File = File(context.applicationContext.noBackupFilesDir, FILE_NAME)

    fun activeFilePath(context: Context, enabled: Boolean): String? {
        if (!enabled) return null
        val f = file(context)
        return if (f.isFile && f.length() > 0L) f.absolutePath else null
    }

    fun info(context: Context): CookiesInfo {
        val f = file(context)
        if (!f.isFile || f.length() <= 0L) return CookiesInfo(exists = false)
        val entries = runCatching {
            f.readLines().count { isCookieEntryLine(it) }
        }.getOrDefault(0)
        return CookiesInfo(exists = true, lineCount = entries, sizeBytes = f.length())
    }

    fun importFromUri(context: Context, uri: Uri): CookiesInfo {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            if (bytes.size > MAX_BYTES) {
                throw IllegalArgumentException("El archivo supera el límite de 2 MB.")
            }
            bytes.toString(Charsets.UTF_8)
        } ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")

        val validLines = countValidEntries(raw)
        if (validLines == 0) {
            throw IllegalArgumentException(
                "Formato no válido. Exporta cookies en formato Netscape (cookies.txt, columnas separadas por tabulación)."
            )
        }

        val normalized = if (raw.trimStart().startsWith("# Netscape", ignoreCase = true) ||
            raw.trimStart().startsWith("# HTTP Cookie File", ignoreCase = true)
        ) {
            raw
        } else {
            "# Netscape HTTP Cookie File\n$raw"
        }

        val dest = file(context)
        dest.writeText(normalized, Charsets.UTF_8)
        return CookiesInfo(exists = true, lineCount = validLines, sizeBytes = dest.length())
    }

    fun delete(context: Context): Boolean {
        val f = file(context)
        return !f.exists() || f.delete()
    }

    internal fun countValidEntries(content: String): Int {
        return content.lineSequence().count { isCookieEntryLine(it) }
    }

    internal fun isCookieEntryLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("#") && !trimmed.startsWith("#HttpOnly_", ignoreCase = true)) {
            return false
        }
        val clean = if (trimmed.startsWith("#HttpOnly_", ignoreCase = true)) {
            trimmed.removeRange(0, "#HttpOnly_".length)
        } else {
            trimmed
        }
        val parts = clean.split('\t')
        return parts.size >= 7 && parts[0].isNotBlank() && parts[5].isNotBlank()
    }
}

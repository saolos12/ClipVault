package com.clipvault.app.domain

import java.util.Locale

object FilenameUtils {
    private val illegalChars = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val zeroWidthChars = Regex("""[\u200B-\u200D\uFEFF]""")
    private val whitespace = Regex("""\s+""")

    fun sanitizeFileName(raw: String, maxLength: Int = 110, fallback: String = "clipvault_media"): String {
        val cleaned = raw
            .replace(zeroWidthChars, "")
            .replace(illegalChars, " ")
            .replace(whitespace, " ")
            .trim()
            .trim('.')
            .trim()
        if (cleaned.isEmpty()) return fallback
        return if (cleaned.length > maxLength) {
            cleaned.substring(0, maxLength).trim().trim('.').ifEmpty { fallback }
        } else {
            cleaned
        }
    }

    fun sanitizeFolderName(raw: String, maxLength: Int = 60, fallback: String = "Playlist"): String {
        return sanitizeFileName(raw, maxLength = maxLength, fallback = fallback)
    }

    fun formatExportBaseName(
        template: FilenameTemplate,
        title: String,
        author: String?,
        platform: Platform
    ): String {
        val cleanTitle = title.trim().ifEmpty { "clipvault_media" }
        val cleanAuthor = author?.trim()?.takeIf { it.isNotEmpty() }
        val combined = when (template) {
            FilenameTemplate.TITLE -> cleanTitle
            FilenameTemplate.AUTHOR_TITLE -> when {
                cleanAuthor == null -> cleanTitle
                cleanTitle.startsWith("$cleanAuthor -", ignoreCase = true) ||
                    cleanTitle.startsWith("$cleanAuthor –", ignoreCase = true) -> cleanTitle
                else -> "$cleanAuthor - $cleanTitle"
            }
            FilenameTemplate.TITLE_AUTHOR -> when {
                cleanAuthor == null -> cleanTitle
                cleanTitle.endsWith("- $cleanAuthor", ignoreCase = true) ||
                    cleanTitle.endsWith("– $cleanAuthor", ignoreCase = true) -> cleanTitle
                else -> "$cleanTitle - $cleanAuthor"
            }
            FilenameTemplate.PLATFORM_TITLE -> "[${platform.displayName}] $cleanTitle"
        }
        return sanitizeFileName(combined)
    }

    fun nextAvailableName(
        baseName: String,
        extension: String,
        exists: (String) -> Boolean
    ): String {
        val safeBase = sanitizeFileName(baseName)
        val ext = extension.trimStart('.').lowercase(Locale.US).ifEmpty { "bin" }
        val first = "$safeBase.$ext"
        if (!exists(first)) return first

        var counter = 1
        while (counter < 10_000) {
            val candidate = "$safeBase ($counter).$ext"
            if (!exists(candidate)) return candidate
            counter++
        }
        return "${safeBase}_${System.currentTimeMillis()}.$ext"
    }

    fun mimeTypeForExtension(extension: String, isVideo: Boolean): String {
        return when (extension.trimStart('.').lowercase(Locale.US)) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> if (isVideo) "video/webm" else "audio/webm"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "opus" -> "audio/opus"
            "ogg" -> "audio/ogg"
            "aac" -> "audio/aac"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> if (isVideo) "video/mp4" else "audio/mpeg"
        }
    }

    fun formatViewCount(views: Long?): String {
        if (views == null || views <= 0L) return ""
        return when {
            views >= 1_000_000_000L -> String.format(Locale.US, "%.1fB vistas", views / 1_000_000_000.0)
            views >= 1_000_000L -> String.format(Locale.US, "%.1fM vistas", views / 1_000_000.0)
            views >= 1_000L -> String.format(Locale.US, "%.1fK vistas", views / 1_000.0)
            else -> "$views vistas"
        }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return ""
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return ""
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L || seconds > 86_400L) return ""
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hrs > 0 -> "${hrs}h ${mins}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }
}

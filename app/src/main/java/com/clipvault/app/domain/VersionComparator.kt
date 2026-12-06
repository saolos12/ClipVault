package com.clipvault.app.domain

object VersionComparator {
    /**
     * Normalizes tag/version strings like "v1.2.0", "1.2.0-debug", "1.2" into numeric segments.
     */
    fun parseSegments(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (cleaned.isEmpty()) return emptyList()
        return cleaned.split('.').mapNotNull { part ->
            part.trim().toIntOrNull()?.takeIf { it >= 0 }
        }
    }

    /**
     * Returns true when [remoteVersion] is strictly newer than [currentVersion].
     */
    fun isNewer(remoteVersion: String?, currentVersion: String?): Boolean {
        val remote = parseSegments(remoteVersion)
        val current = parseSegments(currentVersion)
        if (remote.isEmpty() || current.isEmpty()) return false
        val maxLen = maxOf(remote.size, current.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    fun normalizeDisplay(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        return "v$trimmed"
    }
}

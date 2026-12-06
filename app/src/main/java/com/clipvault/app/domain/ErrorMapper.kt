package com.clipvault.app.domain

object ErrorMapper {
    fun map(rawError: String?, isTikTokPhoto: Boolean = false): FriendlyError {
        val raw = (rawError ?: "").trim()
        val lower = raw.lowercase()

        if (isTikTokPhoto && (lower.contains("no video") || lower.contains("format") || lower.contains("unsupported"))) {
            return FriendlyError(
                message = "Este enlace de TikTok es un carrusel de fotos (sin video). Prueba descargarlo en MP3.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )
        }

        return when {
            lower.contains("confirm you're not a bot") ||
                lower.contains("confirm you’re not a bot") ||
                lower.contains("captcha") ||
                lower.contains("too many requests") ||
                lower.contains("http error 429") -> FriendlyError(
                message = "Bloqueo temporal anti-bot de la plataforma. Intenta de nuevo más tarde o cambia de red (Wi-Fi/datos).",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = true
            )

            lower.contains("private video") ||
                lower.contains("this video is private") ||
                lower.contains("account is private") -> FriendlyError(
                message = "Este contenido es privado. ClipVault solo descarga enlaces públicos.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("sign in to confirm your age") ||
                lower.contains("age-restricted") ||
                lower.contains("login required") -> FriendlyError(
                message = "Este enlace requiere iniciar sesión o tiene restricción de edad. ClipVault solo descarga enlaces públicos.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("drm") ||
                lower.contains("widevine") -> FriendlyError(
                message = "Contenido protegido con DRM. No se puede descargar.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("members-only") ||
                lower.contains("join this channel") ||
                lower.contains("requires payment") ||
                lower.contains("rent or buy") -> FriendlyError(
                message = "Contenido de pago o exclusivo para miembros. ClipVault solo descarga enlaces públicos.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("is live") ||
                lower.contains("live event will begin") ||
                lower.contains("premieres in") -> FriendlyError(
                message = "Transmisión en vivo o estreno pendiente. Espera a que termine para descargarlo.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("video unavailable") ||
                lower.contains("has been removed") ||
                lower.contains("does not exist") ||
                lower.contains("item doesn't exist") ||
                lower.contains("deleted") ||
                lower.contains("not available in your country") -> FriendlyError(
                message = "El video no está disponible, fue eliminado o está restringido en tu región.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("no space left") ||
                lower.contains("enospc") -> FriendlyError(
                message = "Sin espacio suficiente en el almacenamiento del celular.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("temporary failure in name resolution") ||
                lower.contains("network is unreachable") ||
                lower.contains("failed to resolve") ||
                lower.contains("connection reset") ||
                lower.contains("timed out") ||
                lower.contains("unable to connect") ||
                lower.contains("no address associated") -> FriendlyError(
                message = "Error de red al descargar. Verifica tu conexión e inténtalo de nuevo.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = false
            )

            lower.contains("http error 403") ||
                lower.contains("unable to extract") ||
                lower.contains("nsig") ||
                lower.contains("signature extraction") ||
                lower.contains("javascript runtime") ||
                lower.contains("requested format is not available") ||
                lower.contains("unsupported url") ||
                lower.contains("sabr") -> FriendlyError(
                message = "YouTube o TikTok cambió su formato de extracción. Actualiza el motor yt-dlp y reintenta.",
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = true
            )

            else -> FriendlyError(
                message = conciseRaw(raw).ifEmpty { "No se pudo completar la descarga." },
                rawDetail = conciseRaw(raw),
                suggestEngineUpdate = true
            )
        }
    }

    private fun conciseRaw(raw: String): String {
        val errorLine = raw.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith("ERROR:", ignoreCase = true) }
            ?: raw.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }
            ?: ""
        val cleaned = errorLine.removePrefix("ERROR:").removePrefix("error:").trim()
        return if (cleaned.length > 220) cleaned.take(217) + "…" else cleaned
    }
}

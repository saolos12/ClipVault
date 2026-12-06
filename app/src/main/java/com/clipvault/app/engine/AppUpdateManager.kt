package com.clipvault.app.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.clipvault.app.BuildConfig
import com.clipvault.app.domain.FilenameUtils
import com.clipvault.app.domain.VersionComparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppReleaseInfo(
    val tagName: String,
    val versionDisplay: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?
)

data class AppUpdateProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Float
)

object AppUpdateManager {
    private const val REPO_OWNER = "saolos12"
    private const val REPO_NAME = "ClipVault"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    private const val UPDATES_SUBDIR = "updates"
    private const val MAX_REDIRECTS = 5
    private const val BUFFER_SIZE = 64 * 1024

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val conn = openHttpsConnection(LATEST_RELEASE_API, accept = "application/vnd.github+json")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub respondió HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                return@withContext null
            }
            val tag = json.optString("tag_name").trim()
            if (!VersionComparator.isNewer(tag, currentVersion)) {
                return@withContext null
            }
            val assets = json.optJSONArray("assets") ?: JSONArray()
            val apkAsset = pickBestApkAsset(assets) ?: return@withContext null
            val downloadUrl = apkAsset.optString("browser_download_url").trim()
            if (!downloadUrl.startsWith("https://", ignoreCase = true)) {
                return@withContext null
            }
            val rawDigest = apkAsset.optString("digest").trim()
            val sha256 = rawDigest
                .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } }

            AppReleaseInfo(
                tagName = tag,
                versionDisplay = VersionComparator.normalizeDisplay(tag),
                title = json.optString("name").trim().ifEmpty { "ClipVault ${VersionComparator.normalizeDisplay(tag)}" },
                releaseNotes = json.optString("body").trim(),
                htmlUrl = json.optString("html_url").trim().ifEmpty { RELEASES_PAGE_URL },
                apkName = apkAsset.optString("name").trim().ifEmpty { "ClipVault-$tag.apk" },
                apkDownloadUrl = downloadUrl,
                apkSizeBytes = apkAsset.optLong("size", 0L),
                expectedSha256 = sha256
            )
        } finally {
            conn.disconnect()
        }
    }

    fun findCachedApk(context: Context, release: AppReleaseInfo): File? {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        val file = File(dir, safeApkFilename(release.apkName))
        if (!file.isFile || file.length() <= 0L) return null
        if (release.apkSizeBytes > 0L && file.length() != release.apkSizeBytes) return null
        return file
    }

    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (AppUpdateProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        if (!dir.exists()) dir.mkdirs()

        val finalName = safeApkFilename(release.apkName)
        val finalFile = File(dir, finalName)

        // Reuse already downloaded APK if size & SHA-256 match.
        if (finalFile.isFile && finalFile.length() > 0L) {
            val sizeOk = release.apkSizeBytes <= 0L || finalFile.length() == release.apkSizeBytes
            val hashOk = release.expectedSha256 == null || computeSha256(finalFile) == release.expectedSha256
            if (sizeOk && hashOk) {
                val len = finalFile.length()
                onProgress(AppUpdateProgress(len, len, 100f))
                return@withContext finalFile
            }
        }

        // Remove older cached APKs so cache stays lean.
        dir.listFiles()?.forEach { it.delete() }

        val tempFile = File(dir, "$finalName.tmp")
        val conn = openHttpsWithRedirects(release.apkDownloadUrl)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Error al descargar APK (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastEmitMs = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (!isActive) throw CancellationException("Descarga cancelada")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 180L || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastEmitMs = now
                            val pct = if (totalBytes > 0L) {
                                (downloaded * 100f / totalBytes).coerceIn(0f, 100f)
                            } else {
                                0f
                            }
                            onProgress(AppUpdateProgress(downloaded, totalBytes, pct))
                        }
                    }
                    output.flush()
                }
            }

            if (release.expectedSha256 != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(release.expectedSha256, ignoreCase = true)) {
                    tempFile.delete()
                    throw SecurityException("La verificación SHA-256 del APK no coincide. Descarga descartada por seguridad.")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(AppUpdateProgress(finalFile.length(), finalFile.length(), 100f))
            finalFile
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }

    fun cleanupOldCachedApks(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, UPDATES_SUBDIR)
            if (!dir.exists()) return
            val currentTag = VersionComparator.normalizeDisplay(BuildConfig.VERSION_NAME).removePrefix("v")
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".tmp") || f.name.contains(currentTag)) {
                    f.delete()
                }
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun pickBestApkAsset(assets: JSONArray): JSONObject? {
        val apks = mutableListOf<JSONObject>()
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name").lowercase()
            if (name.endsWith(".apk")) {
                apks += item
            }
        }
        if (apks.isEmpty()) return null
        val wantSelfUpdate = BuildConfig.ENABLE_IN_APP_INSTALLER
        val matchingFlavor = apks.filter {
            val isSelf = it.optString("name").contains("selfupdate", ignoreCase = true)
            if (wantSelfUpdate) isSelf else !isSelf
        }.ifEmpty { apks }
        return matchingFlavor.firstOrNull { it.optString("name").contains("arm64", ignoreCase = true) }
            ?: matchingFlavor.firstOrNull { it.optString("name").contains("universal", ignoreCase = true) }
            ?: matchingFlavor.first()
    }

    private fun openHttpsWithRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) {
                throw SecurityException("Solo se permiten descargas HTTPS.")
            }
            val conn = openHttpsConnection(currentUrl, accept = "application/octet-stream")
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) {
                    throw IllegalStateException("Redirección sin destino (HTTP $code)")
                }
                currentUrl = URL(URL(currentUrl), next).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException("Demasiadas redirecciones al descargar el APK.")
    }

    private fun openHttpsConnection(url: String, accept: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "ClipVault-Android/${BuildConfig.VERSION_NAME}")
        }
    }

    private fun safeApkFilename(raw: String): String {
        val base = raw.removeSuffix(".apk").removeSuffix(".APK")
        return "${FilenameUtils.sanitizeFileName(base, maxLength = 80, fallback = "clipvault_update")}.apk"
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

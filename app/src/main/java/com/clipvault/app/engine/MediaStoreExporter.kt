package com.clipvault.app.engine

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.FilenameUtils
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ExportedMedia(
    val contentUri: String,
    val legacyFilePath: String?,
    val displayName: String,
    val mimeType: String,
    val relativeFolder: String,
    val sizeBytes: Long
)

object MediaStoreExporter {
    private const val APP_FOLDER = "ClipVault"
    private const val BUFFER_SIZE = 64 * 1024

    fun export(
        context: Context,
        sourceFile: File,
        desiredTitle: String,
        format: DownloadFormat,
        playlistSubfolder: String?
    ): ExportedMedia {
        if (format == DownloadFormat.IMAGE) {
            return exportImage(
                context = context,
                sourceFile = sourceFile,
                desiredTitle = desiredTitle,
                subfolder = playlistSubfolder
            )
        }
        val isVideo = format == DownloadFormat.MP4
        val extension = sourceFile.extension.ifEmpty { if (isVideo) "mp4" else "mp3" }.lowercase()
        val mimeType = FilenameUtils.mimeTypeForExtension(extension, isVideo)
        val rootDirName = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        val safePlaylist = playlistSubfolder?.takeIf { it.isNotBlank() }
            ?.let { FilenameUtils.sanitizeFolderName(it) }
        val relativeFolder = if (safePlaylist != null) {
            "$rootDirName/$APP_FOLDER/$safePlaylist"
        } else {
            "$rootDirName/$APP_FOLDER"
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            exportWithMediaStoreQ(
                resolver = context.contentResolver,
                collection = collection,
                sourceFile = sourceFile,
                desiredTitle = desiredTitle,
                extension = extension,
                mimeType = mimeType,
                markAsMusic = !isVideo,
                relativeFolder = relativeFolder
            )
        } else {
            exportLegacy(
                context = context,
                sourceFile = sourceFile,
                desiredTitle = desiredTitle,
                extension = extension,
                mimeType = mimeType,
                rootDirType = rootDirName,
                safeSubfolder = safePlaylist,
                relativeFolder = relativeFolder
            )
        }
    }

    fun exportImage(
        context: Context,
        sourceFile: File,
        desiredTitle: String,
        subfolder: String? = null
    ): ExportedMedia {
        val extension = sourceFile.extension.ifEmpty { "jpg" }.lowercase()
        val mimeType = FilenameUtils.mimeTypeForExtension(extension, isVideo = false)
        val rootDirName = Environment.DIRECTORY_PICTURES
        val safeSub = subfolder?.takeIf { it.isNotBlank() }
            ?.let { FilenameUtils.sanitizeFolderName(it) }
        val relativeFolder = if (safeSub != null) {
            "$rootDirName/$APP_FOLDER/$safeSub"
        } else {
            "$rootDirName/$APP_FOLDER"
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportWithMediaStoreQ(
                resolver = context.contentResolver,
                collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                sourceFile = sourceFile,
                desiredTitle = desiredTitle,
                extension = extension,
                mimeType = mimeType,
                markAsMusic = false,
                relativeFolder = relativeFolder
            )
        } else {
            exportLegacy(
                context = context,
                sourceFile = sourceFile,
                desiredTitle = desiredTitle,
                extension = extension,
                mimeType = mimeType,
                rootDirType = rootDirName,
                safeSubfolder = safeSub,
                relativeFolder = relativeFolder
            )
        }
    }

    private fun exportWithMediaStoreQ(
        resolver: ContentResolver,
        collection: Uri,
        sourceFile: File,
        desiredTitle: String,
        extension: String,
        mimeType: String,
        markAsMusic: Boolean,
        relativeFolder: String
    ): ExportedMedia {
        val relPathWithSlash = "$relativeFolder/"
        val existingNames = queryExistingNames(resolver, collection, relPathWithSlash)
        val finalName = FilenameUtils.nextAvailableName(desiredTitle, extension) { candidate ->
            candidate.lowercase() in existingNames
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPathWithSlash)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (markAsMusic) {
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
        }

        val insertedUri = resolver.insert(collection, values)
            ?: throw IllegalStateException("No se pudo crear el archivo en $relativeFolder.")

        try {
            resolver.openOutputStream(insertedUri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IllegalStateException("No se pudo abrir el flujo de escritura en MediaStore.")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publishValues, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(insertedUri, null, null) }
            throw e
        }

        return ExportedMedia(
            contentUri = insertedUri.toString(),
            legacyFilePath = null,
            displayName = finalName,
            mimeType = mimeType,
            relativeFolder = relativeFolder,
            sizeBytes = sourceFile.length()
        )
    }

    private fun queryExistingNames(
        resolver: ContentResolver,
        collection: Uri,
        relPathWithSlash: String
    ): Set<String> {
        val names = HashSet<String>()
        val relPathNoSlash = relPathWithSlash.trimEnd('/')
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        val args = arrayOf(relPathWithSlash, relPathNoSlash)
        runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(idx)?.let { names.add(it.lowercase()) }
                    }
                }
            }
        }
        return names
    }

    @Suppress("DEPRECATION")
    private fun exportLegacy(
        context: Context,
        sourceFile: File,
        desiredTitle: String,
        extension: String,
        mimeType: String,
        rootDirType: String,
        safeSubfolder: String?,
        relativeFolder: String
    ): ExportedMedia {
        val root = Environment.getExternalStoragePublicDirectory(rootDirType)
        val targetDir = if (safeSubfolder != null) {
            File(File(root, APP_FOLDER), safeSubfolder)
        } else {
            File(root, APP_FOLDER)
        }
        if (!targetDir.exists()) targetDir.mkdirs()

        val finalName = FilenameUtils.nextAvailableName(desiredTitle, extension) { candidate ->
            File(targetDir, candidate).exists()
        }
        val destFile = File(targetDir, finalName)
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        }

        MediaScannerConnection.scanFile(
            context.applicationContext,
            arrayOf(destFile.absolutePath),
            arrayOf(mimeType),
            null
        )

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile
        )

        return ExportedMedia(
            contentUri = uri.toString(),
            legacyFilePath = destFile.absolutePath,
            displayName = finalName,
            mimeType = mimeType,
            relativeFolder = relativeFolder,
            sizeBytes = destFile.length()
        )
    }

    fun deleteFile(context: Context, contentUri: String?, legacyFilePath: String?): Boolean {
        var deleted = false
        if (!legacyFilePath.isNullOrBlank()) {
            val file = File(legacyFilePath)
            if (file.exists()) {
                deleted = file.delete()
            }
        }
        if (!deleted && !contentUri.isNullOrBlank()) {
            val uri = Uri.parse(contentUri)
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
                deleted = runCatching {
                    context.contentResolver.delete(uri, null, null) > 0
                }.getOrDefault(false)
            }
        }
        return deleted
    }

    fun exists(context: Context, contentUri: String?, legacyFilePath: String?): Boolean {
        if (!legacyFilePath.isNullOrBlank() && File(legacyFilePath).exists()) return true
        if (contentUri.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }
}

package com.clipvault.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<DownloadEntity>): List<Long>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query(
        """
        SELECT * FROM downloads
        WHERE status IN ('QUEUED', 'DOWNLOADING', 'PROCESSING', 'FAILED')
        ORDER BY
            CASE status
                WHEN 'DOWNLOADING' THEN 0
                WHEN 'PROCESSING' THEN 1
                WHEN 'QUEUED' THEN 2
                ELSE 3
            END,
            createdAtMs DESC
        """
    )
    fun observeQueueAndFailed(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE status = 'COMPLETED'
        ORDER BY COALESCE(completedAtMs, createdAtMs) DESC
        """
    )
    fun observeCompletedHistory(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE status = 'QUEUED'
        ORDER BY createdAtMs ASC
        LIMIT :limit
        """
    )
    suspend fun getNextQueued(limit: Int): List<DownloadEntity>

    @Query(
        """
        SELECT COUNT(*) FROM downloads
        WHERE status IN ('QUEUED', 'DOWNLOADING', 'PROCESSING')
        """
    )
    suspend fun countActiveOrQueued(): Int

    @Query(
        """
        SELECT * FROM downloads
        WHERE canonicalKey = :canonicalKey
          AND format = :format
          AND status IN ('COMPLETED', 'QUEUED', 'DOWNLOADING', 'PROCESSING')
        ORDER BY createdAtMs DESC
        LIMIT 1
        """
    )
    suspend fun findDuplicate(canonicalKey: String, format: String): DownloadEntity?

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            statusDetail = :detail,
            progress = :progress,
            speedText = :speedText,
            etaSeconds = :etaSeconds,
            errorMessage = NULL,
            suggestEngineUpdate = 0
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        detail: String,
        progress: Float,
        speedText: String,
        etaSeconds: Long
    )

    @Query(
        """
        UPDATE downloads
        SET title = :title,
            author = COALESCE(:author, author),
            durationSec = COALESCE(:durationSec, durationSec),
            thumbnailUrl = COALESCE(:thumbnailUrl, thumbnailUrl),
            sourceId = COALESCE(:sourceId, sourceId)
        WHERE id = :id
        """
    )
    suspend fun updateMetadata(
        id: Long,
        title: String,
        author: String?,
        durationSec: Long?,
        thumbnailUrl: String?,
        sourceId: String?
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED',
            statusDetail = 'Completado',
            progress = 100.0,
            speedText = '',
            etaSeconds = -1,
            title = :title,
            author = COALESCE(:author, author),
            durationSec = COALESCE(:durationSec, durationSec),
            thumbnailUrl = COALESCE(:thumbnailUrl, thumbnailUrl),
            sourceId = COALESCE(:sourceId, sourceId),
            qualityLabel = :qualityLabel,
            fileName = :fileName,
            mimeType = :mimeType,
            contentUri = :contentUri,
            legacyFilePath = :legacyFilePath,
            relativeFolder = :relativeFolder,
            fileSizeBytes = :fileSizeBytes,
            errorMessage = NULL,
            suggestEngineUpdate = 0,
            completedAtMs = :completedAtMs
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: Long,
        title: String,
        author: String?,
        durationSec: Long?,
        thumbnailUrl: String?,
        sourceId: String?,
        qualityLabel: String,
        fileName: String,
        mimeType: String,
        contentUri: String,
        legacyFilePath: String?,
        relativeFolder: String,
        fileSizeBytes: Long,
        completedAtMs: Long
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'FAILED',
            statusDetail = 'Error',
            speedText = '',
            etaSeconds = -1,
            errorMessage = :errorMessage,
            suggestEngineUpdate = :suggestEngineUpdate
        WHERE id = :id
        """
    )
    suspend fun markFailed(id: Long, errorMessage: String, suggestEngineUpdate: Boolean)

    @Query(
        """
        UPDATE downloads
        SET status = 'QUEUED',
            statusDetail = 'En cola',
            progress = 0.0,
            speedText = '',
            etaSeconds = -1,
            errorMessage = NULL,
            suggestEngineUpdate = 0
        WHERE id = :id
        """
    )
    suspend fun requeue(id: Long)

    @Query(
        """
        UPDATE downloads
        SET status = 'FAILED',
            statusDetail = 'Interrumpido',
            speedText = '',
            etaSeconds = -1,
            errorMessage = 'Descarga interrumpida al cerrarse la app. Toca reintentar.',
            suggestEngineUpdate = 0
        WHERE status IN ('DOWNLOADING', 'PROCESSING')
        """
    )
    suspend fun recoverInterruptedOnStartup()

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('FAILED', 'CANCELLED')")
    suspend fun clearFailed()

    @Query("DELETE FROM downloads WHERE status = 'COMPLETED'")
    suspend fun clearCompletedHistory()
}

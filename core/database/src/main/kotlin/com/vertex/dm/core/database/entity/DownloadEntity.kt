package com.vertex.dm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.vertex.dm.core.common.DownloadKind

/**
 * Single logical download. Persisted source of truth for the whole app — the
 * engine, UI and notifications all read from this.
 */
@Entity(
    tableName = "downloads",
    indices = [
        // Unique over live rows only: the migration creates this as a
        // partial index (WHERE is_deleted = 0) so a soft-deleted row never
        // blocks re-adding the same URL. Room's schema check compares name,
        // columns and uniqueness only, so it validates against the partial
        // index. Two concurrent adds of one URL now fail at the DB instead
        // of racing past the check-then-insert in the use case.
        Index(value = ["url"], unique = true),
    ],
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** Effective URL (already redirected at probe time, final location kept). */
    val url: String,

    @ColumnInfo(name = "download_kind")
    val kind: String = DownloadKind.DIRECT.name,

    /** Name of the final file (with extension). */
    @ColumnInfo(name = "final_file_name")
    val finalFileName: String,

    /** User-facing display name (may differ from file name before rename). */
    @ColumnInfo(name = "display_name")
    val displayName: String,

    @ColumnInfo(name = "mime_type")
    val mimeType: String?,
    val category: String,
    val status: String,
    val priority: String,

    /** SAF tree uri, MediaStore marker or null for the app-private directory. */
    @ColumnInfo(name = "save_location_uri")
    val saveLocationUri: String?,

    /** Path/uri of the completed file, set after assembly. */
    @ColumnInfo(name = "final_file_uri")
    val finalFileUri: String?,

    @ColumnInfo(name = "total_bytes")
    val totalBytes: Long,

    @ColumnInfo(name = "downloaded_bytes")
    val downloadedBytes: Long,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "started_at")
    val startedAt: Long?,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long?,

    @ColumnInfo(name = "last_error")
    val lastError: String?,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int,

    @ColumnInfo(name = "max_retries")
    val maxRetries: Int,

    @ColumnInfo(name = "connection_count")
    val connectionCount: Int,

    @ColumnInfo(name = "speed_limit_bytes_per_sec")
    val speedLimitBytesPerSec: Long,

    /** JSON-encoded list of "Key: value" custom headers. */
    @ColumnInfo(name = "headers_json")
    val headersJson: String?,

    val userAgent: String?,
    val referrer: String?,

    @ColumnInfo(name = "network_policy")
    val networkPolicy: String,

    @ColumnInfo(name = "requires_charging")
    val requiresCharging: Boolean,

    @ColumnInfo(name = "requires_unmetered_network")
    val requiresUnmeteredNetwork: Boolean,

    @ColumnInfo(name = "checksum_algorithm")
    val checksumAlgorithm: String?,

    @ColumnInfo(name = "expected_checksum")
    val expectedChecksum: String?,

    @ColumnInfo(name = "actual_checksum")
    val actualChecksum: String?,

    @ColumnInfo(name = "supports_resume")
    val supportsResume: Boolean,

    @ColumnInfo(name = "server_supports_range")
    val serverSupportsRange: Boolean,

    @ColumnInfo(name = "e_tag")
    val eTag: String?,
    @ColumnInfo(name = "last_modified")
    val lastModified: String?,

    @ColumnInfo(name = "auto_resume_enabled")
    val autoResumeEnabled: Boolean,

    /**
     * Per-download file-exists reaction (ASK/AUTO_RENAME/OVERWRITE).
     * null → follow the global setting. Settled when the user answers the
     * conflict dialog in the add-download flow.
     */
    @ColumnInfo(name = "conflict_policy")
    val conflictPolicy: String? = null,

    @ColumnInfo(name = "is_hidden")
    val isHidden: Boolean,

    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean,

    /** Ordered position used to stabilize the queue within the same priority. */
    @ColumnInfo(name = "queue_order")
    val queueOrder: Long,

    /** Small log of recent errors, newest first, separated by \n. */
    @ColumnInfo(name = "error_log")
    val errorLog: String?,

    @ColumnInfo(name = "archive_extracted")
    val archiveExtracted: Boolean = false,
)

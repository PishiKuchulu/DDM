package com.vertex.dm.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.vertex.dm.core.database.dao.DownloadChunkDao
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.dao.DownloadQueueDao
import com.vertex.dm.core.database.dao.TorrentFileDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.database.entity.DownloadHistoryEntity
import com.vertex.dm.core.database.entity.DownloadQueueEntity
import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity

@Database(
    entities = [
        DownloadEntity::class,
        DownloadChunkEntity::class,
        DownloadHistoryEntity::class,
        TorrentMetadataEntity::class,
        TorrentFileEntity::class,
        DownloadQueueEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class VertexDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun downloadChunkDao(): DownloadChunkDao
    abstract fun downloadHistoryDao(): DownloadHistoryDao
    abstract fun torrentMetadataDao(): TorrentMetadataDao
    abstract fun torrentFileDao(): TorrentFileDao
    abstract fun downloadQueueDao(): DownloadQueueDao

    companion object {
        const val NAME = "vertex_downloads.db"

        /**
         * v1 → v2: per-download file-exists reaction (`conflict_policy` TEXT
         * NULL — null keeps following the global setting). Additive only;
         * existing rows/settings are untouched.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE downloads ADD COLUMN conflict_policy TEXT DEFAULT NULL",
                )
            }
        }


        /** v2 → v3: persist the transport pipeline used by each download. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN download_kind TEXT NOT NULL DEFAULT 'DIRECT'")
            }
        }

        /** v3 → v4: track automatic archive extraction idempotently. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN archive_extracted INTEGER NOT NULL DEFAULT 0")
            }
        }


        /** v4 → v5: durable torrent foundation metadata, isolated from direct-download fields. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `torrent_metadata` (
                        `download_id` INTEGER NOT NULL,
                        `info_hash_v1` TEXT,
                        `info_hash_v2` TEXT,
                        `metadata_state` TEXT NOT NULL,
                        `torrent_name` TEXT NOT NULL,
                        `total_size_bytes` INTEGER NOT NULL,
                        `file_count` INTEGER NOT NULL,
                        `piece_length_bytes` INTEGER NOT NULL,
                        `piece_count` INTEGER NOT NULL,
                        `is_private` INTEGER NOT NULL,
                        `trackers_json` TEXT NOT NULL,
                        `source_uri` TEXT,
                        PRIMARY KEY(`download_id`),
                        FOREIGN KEY(`download_id`) REFERENCES `downloads`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )""".trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_torrent_metadata_info_hash_v1` ON `torrent_metadata` (`info_hash_v1`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_torrent_metadata_info_hash_v2` ON `torrent_metadata` (`info_hash_v2`)")
            }
        }

        /**
         * v5 → v6: per-file torrent selection/priorities (`torrent_files`), named queues
         * (`download_queues`), recycle-bin `trashed_at`, and torrent sequential/resume fields.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN queue_id INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE downloads ADD COLUMN trashed_at INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE download_history ADD COLUMN trashed_at INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN sequential_download INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN resume_data_base64 TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN seed_ratio_limit REAL NOT NULL DEFAULT 0.0")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `torrent_files` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `download_id` INTEGER NOT NULL,
                        `file_index` INTEGER NOT NULL,
                        `path` TEXT NOT NULL,
                        `size_bytes` INTEGER NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `selected` INTEGER NOT NULL,
                        `renamed_path` TEXT,
                        FOREIGN KEY(`download_id`) REFERENCES `downloads`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )""".trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_torrent_files_download_id_file_index` ON `torrent_files` (`download_id`, `file_index`)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `download_queues` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `max_concurrent` INTEGER NOT NULL,
                        `speed_limit_bps` INTEGER NOT NULL,
                        `wifi_only` INTEGER NOT NULL,
                        `is_default` INTEGER NOT NULL
                    )""".trimIndent(),
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `download_queues` (`id`, `name`, `max_concurrent`, `speed_limit_bps`, `wifi_only`, `is_default`) VALUES (1, 'Default', 3, 0, 0, 1)",
                )
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
    }
}

package com.vertex.dm.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.vertex.dm.core.database.dao.DownloadChunkDao
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.database.entity.DownloadHistoryEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity

@Database(
    entities = [
        DownloadEntity::class,
        DownloadChunkEntity::class,
        DownloadHistoryEntity::class,
        TorrentMetadataEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class VertexDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun downloadChunkDao(): DownloadChunkDao
    abstract fun downloadHistoryDao(): DownloadHistoryDao
    abstract fun torrentMetadataDao(): TorrentMetadataDao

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

        /** v5 → v6: per-file list/selection, manual trackers and seed settings. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN files_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN file_selection_json TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN extra_trackers_json TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN seed_enabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN seed_explicit INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN seed_ratio_limit REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE torrent_metadata ADD COLUMN seed_time_limit_minutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v6 → v7: unique URL over live rows (AUD-575). A partial index so
         * soft-deleted rows never block a re-add. Pre-existing duplicates
         * are collapsed first (keep the earliest row per URL) so index
         * creation cannot fail on legacy data.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM downloads WHERE is_deleted = 0 AND id NOT IN " +
                        "(SELECT MIN(id) FROM downloads WHERE is_deleted = 0 GROUP BY url)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_downloads_url` " +
                        "ON `downloads` (`url`) WHERE `is_deleted` = 0",
                )
            }
        }

        val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
            MIGRATION_6_7,
        )
    }
}

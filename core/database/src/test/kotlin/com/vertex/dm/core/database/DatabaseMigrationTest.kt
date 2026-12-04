package com.vertex.dm.core.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase E2 migration verification: every supported upgrade path (v1→v7,
 * v2→v7, v3→v7, v4→v7, v5→v7, v6→v7) must migrate non-destructively — old data survives, new
 * columns receive valid defaults, and Room's post-migration schema
 * validation passes (otherwise Room itself throws).
 *
 * Legacy DDLs are reconstructed from the current v4 schema minus the columns
 * each migration adds (the migrations are additive ALTER TABLEs, documented
 * in VertexDatabase).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val chunkTable =
        "CREATE TABLE `download_chunks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`downloadId` INTEGER NOT NULL, `chunk_index` INTEGER NOT NULL, `startByte` INTEGER NOT NULL, " +
            "`endByte` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
            "`temp_file_path` TEXT NOT NULL, `eTag` TEXT, `last_updated` INTEGER NOT NULL, " +
            "FOREIGN KEY(`downloadId`) REFERENCES `downloads`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
    private val chunkIndex =
        "CREATE INDEX `index_download_chunks_downloadId` ON `download_chunks` (`downloadId`)"
    private val historyTable =
        "CREATE TABLE `download_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`downloadId` INTEGER NOT NULL, `filePath` TEXT NOT NULL, `fileName` TEXT NOT NULL, " +
            "`fileSize` INTEGER NOT NULL, `category` TEXT NOT NULL, `mimeType` TEXT, " +
            "`completed_at` INTEGER NOT NULL, `opened_at` INTEGER, `favorite` INTEGER NOT NULL, " +
            "`sourceUrl` TEXT NOT NULL)"

    // v5 columns that were introduced by migrations.
    private val conflictPolicyCol = "`conflict_policy` TEXT DEFAULT NULL"
    private val downloadKindCol = "`download_kind` TEXT NOT NULL DEFAULT 'DIRECT'"
    private val archiveExtractedCol = "`archive_extracted` INTEGER NOT NULL DEFAULT 0"

    /** v1 base columns (v4 order minus the three migrated columns). */
    private val v1DownloadsCols =
        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, " +
            "`final_file_name` TEXT NOT NULL, `display_name` TEXT NOT NULL, `mime_type` TEXT, " +
            "`category` TEXT NOT NULL, `status` TEXT NOT NULL, `priority` TEXT NOT NULL, " +
            "`save_location_uri` TEXT, `final_file_uri` TEXT, `total_bytes` INTEGER NOT NULL, " +
            "`downloaded_bytes` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `started_at` INTEGER, " +
            "`completed_at` INTEGER, `last_error` TEXT, `retry_count` INTEGER NOT NULL, " +
            "`max_retries` INTEGER NOT NULL, `connection_count` INTEGER NOT NULL, " +
            "`speed_limit_bytes_per_sec` INTEGER NOT NULL, `headers_json` TEXT, `userAgent` TEXT, " +
            "`referrer` TEXT, `network_policy` TEXT NOT NULL, `requires_charging` INTEGER NOT NULL, " +
            "`requires_unmetered_network` INTEGER NOT NULL, `checksum_algorithm` TEXT, " +
            "`expected_checksum` TEXT, `actual_checksum` TEXT, `supports_resume` INTEGER NOT NULL, " +
            "`server_supports_range` INTEGER NOT NULL, `e_tag` TEXT, `last_modified` TEXT, " +
            "`auto_resume_enabled` INTEGER NOT NULL, `is_hidden` INTEGER NOT NULL, " +
            "`is_deleted` INTEGER NOT NULL, `queue_order` INTEGER NOT NULL, `error_log` TEXT"

    private fun downloadsDdl(vararg extraCols: String): String =
        "CREATE TABLE `downloads` (" + (listOf(v1DownloadsCols) + extraCols.toList()).joinToString(", ") + ")"

    /** Creates a database file at the given legacy version with sample data. */
    private fun createLegacyDb(name: String, version: Int): File {
        val dbFile = context.getDatabasePath(name)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val configuration = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    when (version) {
                        1 -> {
                            db.execSQL(downloadsDdl())
                            db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                        }
                        2 -> {
                            db.execSQL(downloadsDdl(conflictPolicyCol))
                            db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                        }
                        3 -> {
                            db.execSQL(downloadsDdl(conflictPolicyCol, downloadKindCol))
                            db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                        }
                        else -> {
                            db.execSQL(downloadsDdl(conflictPolicyCol, downloadKindCol, archiveExtractedCol))
                            db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                        }
                    }
                    seedLegacyData(db, version)
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        // Accessing the database forces onCreate to run.
        helper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
        helper.close()
        return dbFile
    }

    /** v5 torrent_metadata columns (v6 adds the seven columns below). */
    private val torrentMetadataBaseCols = listOf(
        "`download_id` INTEGER NOT NULL",
        "`info_hash_v1` TEXT",
        "`info_hash_v2` TEXT",
        "`metadata_state` TEXT NOT NULL",
        "`torrent_name` TEXT NOT NULL",
        "`total_size_bytes` INTEGER NOT NULL",
        "`file_count` INTEGER NOT NULL",
        "`piece_length_bytes` INTEGER NOT NULL",
        "`piece_count` INTEGER NOT NULL",
        "`is_private` INTEGER NOT NULL",
        "`trackers_json` TEXT NOT NULL",
        "`source_uri` TEXT",
    )
    private val torrentMetadataV6Cols = listOf(
        "`files_json` TEXT NOT NULL DEFAULT '[]'",
        "`file_selection_json` TEXT DEFAULT NULL",
        "`extra_trackers_json` TEXT NOT NULL DEFAULT '[]'",
        "`seed_enabled` INTEGER NOT NULL DEFAULT 0",
        "`seed_explicit` INTEGER NOT NULL DEFAULT 0",
        "`seed_ratio_limit` REAL NOT NULL DEFAULT 0",
        "`seed_time_limit_minutes` INTEGER NOT NULL DEFAULT 0",
    )

    private fun torrentMetadataDdl(extraCols: List<String>): String =
        "CREATE TABLE IF NOT EXISTS `torrent_metadata` (" +
            (torrentMetadataBaseCols + extraCols).joinToString(", ") +
            ", PRIMARY KEY(`download_id`), " +
            "FOREIGN KEY(`download_id`) REFERENCES `downloads`(`id`) " +
            "ON UPDATE NO ACTION ON DELETE CASCADE)"

    /** Creates a database file at a v5/v6 legacy version and runs [seed]. */
    private fun createVersionedDb(
        name: String,
        version: Int,
        seed: (SupportSQLiteDatabase) -> Unit,
    ): File {
        val dbFile = context.getDatabasePath(name)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val configuration = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        downloadsDdl(conflictPolicyCol, downloadKindCol, archiveExtractedCol),
                    )
                    db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                    if (version >= 5) {
                        db.execSQL(
                            torrentMetadataDdl(
                                if (version >= 6) torrentMetadataV6Cols else emptyList(),
                            ),
                        )
                        if (version >= 5) {
                            db.execSQL(
                                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                                    "`index_torrent_metadata_info_hash_v1` ON `torrent_metadata` (`info_hash_v1`)",
                            )
                            db.execSQL(
                                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                                    "`index_torrent_metadata_info_hash_v2` ON `torrent_metadata` (`info_hash_v2`)",
                            )
                        }
                    }
                    seed(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        helper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
        helper.close()
        return dbFile
    }

    /** Minimal download row insert with an explicit id, for migration seeds. */
    private fun insertDownload(
        db: SupportSQLiteDatabase,
        id: Long,
        url: String,
        status: String,
        isDeleted: Int = 0,
    ) {
        db.execSQL(
            "INSERT INTO downloads (`id`, `url`, `download_kind`, `archive_extracted`, `final_file_name`, " +
                "`display_name`, `mime_type`, `category`, `status`, `priority`, `save_location_uri`, " +
                "`final_file_uri`, `total_bytes`, `downloaded_bytes`, `created_at`, `started_at`, " +
                "`completed_at`, `last_error`, `retry_count`, `max_retries`, `connection_count`, " +
                "`speed_limit_bytes_per_sec`, `headers_json`, `userAgent`, `referrer`, `network_policy`, " +
                "`requires_charging`, `requires_unmetered_network`, `checksum_algorithm`, " +
                "`expected_checksum`, `actual_checksum`, `supports_resume`, `server_supports_range`, " +
                "`e_tag`, `last_modified`, `auto_resume_enabled`, `is_hidden`, `is_deleted`, " +
                "`queue_order`, `error_log`) VALUES " +
                "($id, '$url', 'DIRECT', 0, 'file.bin', 'File', " +
                "'application/octet-stream', 'DOCS', '$status', 'NORMAL', NULL, NULL, 1000, 0, " +
                "1700000000, NULL, NULL, NULL, 0, 3, 1, 0, NULL, NULL, NULL, 'ANY', 0, 0, NULL, " +
                "NULL, NULL, 0, 0, NULL, NULL, 1, 0, $isDeleted, 5, NULL)",
        )
    }

    private fun seedLegacyData(db: SupportSQLiteDatabase, version: Int) {
        val kindCol = if (version >= 3) ", `download_kind`" else ""
        val kindVal = if (version >= 3) ", 'DIRECT'" else ""
        val archiveCol = if (version >= 4) ", `archive_extracted`" else ""
        val archiveVal = if (version >= 4) ", 0" else ""
        db.execSQL(
            "INSERT INTO downloads (`url`$kindCol$archiveCol, `final_file_name`, `display_name`, `mime_type`, " +
                "`category`, `status`, `priority`, `save_location_uri`, `final_file_uri`, `total_bytes`, " +
                "`downloaded_bytes`, `created_at`, `started_at`, `completed_at`, `last_error`, " +
                "`retry_count`, `max_retries`, `connection_count`, `speed_limit_bytes_per_sec`, " +
                "`headers_json`, `userAgent`, `referrer`, `network_policy`, `requires_charging`, " +
                "`requires_unmetered_network`, `checksum_algorithm`, `expected_checksum`, " +
                "`actual_checksum`, `supports_resume`, `server_supports_range`, `e_tag`, `last_modified`, " +
                "`auto_resume_enabled`, `is_hidden`, `is_deleted`, `queue_order`, `error_log`) VALUES " +
                "('https://legacy.example.com/file.bin'$kindVal$archiveVal, 'file.bin', 'Legacy file', " +
                "'application/octet-stream', 'DOCS', 'PAUSED', 'NORMAL', NULL, NULL, 1000, 400, 1700000000, " +
                "1700000001, NULL, NULL, 0, 3, 4, 0, NULL, NULL, NULL, 'ANY', 0, 0, NULL, NULL, NULL, 1, 1, " +
                "\"abc\", NULL, 1, 0, 0, 5, NULL)",
        )
        db.execSQL(
            "INSERT INTO download_chunks (`downloadId`, `chunk_index`, `startByte`, `endByte`, " +
                "`downloadedBytes`, `status`, `temp_file_path`, `eTag`, `last_updated`) VALUES " +
                "(1, 0, 0, 499, 400, 'RUNNING', '/tmp/part0', \"abc\", 1700000002)",
        )
        db.execSQL(
            "INSERT INTO download_history (`downloadId`, `filePath`, `fileName`, `fileSize`, `category`, " +
                "`mimeType`, `completed_at`, `opened_at`, `favorite`, `sourceUrl`) VALUES " +
                "(1, '/legacy/old.bin', 'old.bin', 42, 'DOCS', NULL, 1699999999, NULL, 0, 'https://legacy.example.com/old.bin')",
        )
    }

    private fun openMigrated(name: String): VertexDatabase =
        Room.databaseBuilder(context, VertexDatabase::class.java, name)
            .addMigrations(*VertexDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

    private fun verifyDataIntegrity(db: VertexDatabase) = kotlinx.coroutines.runBlocking {
        val row = db.downloadDao().getById(1)
            ?: throw AssertionError("Download row did not survive migration")
        assertEquals("https://legacy.example.com/file.bin", row.url)
        assertEquals("file.bin", row.finalFileName)
        assertEquals("PAUSED", row.status)
        assertEquals(1000L, row.totalBytes)
        assertEquals(400L, row.downloadedBytes)
        // Migrated columns get valid defaults.
        assertEquals("DIRECT", row.kind)
        assertEquals(null, row.conflictPolicy)
        assertEquals(false, row.archiveExtracted)

        val history = db.downloadHistoryDao().getByDownloadId(1)
            ?: throw AssertionError("History row did not survive migration")
        assertEquals("old.bin", history.fileName)
        assertEquals(42L, history.fileSize)

        db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'torrent_metadata'").use {
            assertTrue(it.moveToFirst())
        }
    }

    @Test fun `migrate from v1 preserves data and applies defaults`() {
        createLegacyDb("migration-v1.db", 1)
        val db = openMigrated("migration-v1.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(7, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v2 preserves data and applies defaults`() {
        createLegacyDb("migration-v2.db", 2)
        val db = openMigrated("migration-v2.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(7, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v3 preserves data and applies defaults`() {
        createLegacyDb("migration-v3.db", 3)
        val db = openMigrated("migration-v3.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(7, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    // AUD-604: v4 -> v5 creates the torrent_metadata table; legacy rows survive.

    @Test fun `migrate from v4 preserves data and creates torrent metadata`() {
        createLegacyDb("migration-v4.db", 4)
        val db = openMigrated("migration-v4.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(7, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    // AUD-518: v5 -> v6 adds the seven torrent columns with valid defaults.

    @Test fun `migrate from v5 adds torrent columns with defaults`() {
        createVersionedDb("migration-v5.db", 5) { db ->
            insertDownload(db, id = 1, url = "https://legacy.example.com/torrent.bin", status = "PAUSED")
            db.execSQL(
                "INSERT INTO torrent_metadata (`download_id`, `info_hash_v1`, `info_hash_v2`, " +
                    "`metadata_state`, `torrent_name`, `total_size_bytes`, `file_count`, " +
                    "`piece_length_bytes`, `piece_count`, `is_private`, `trackers_json`, `source_uri`) VALUES " +
                    "(1, 'aabbcc', NULL, 'READY', 'ubuntu.iso', 1000, 1, 262144, 4, 0, '[]', NULL)",
            )
        }
        val db = openMigrated("migration-v5.db")
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            val meta = kotlinx.coroutines.runBlocking {
                db.torrentMetadataDao().getByDownloadId(1)
            } ?: throw AssertionError("Torrent metadata row did not survive migration")
            assertEquals("ubuntu.iso", meta.torrentName)
            assertEquals("[]", meta.filesJson)
            assertEquals(null, meta.fileSelectionJson)
            assertEquals("[]", meta.extraTrackersJson)
            assertEquals(false, meta.seedEnabled)
            assertEquals(false, meta.seedExplicit)
            assertEquals(0f, meta.seedRatioLimit)
            assertEquals(0L, meta.seedTimeLimitMinutes)
        } finally {
            db.close()
        }
    }

    // AUD-575: v6 -> v7 collapses live duplicate URLs, keeps soft-deleted
    // rows, and enforces the partial unique index afterwards.

    @Test fun `migrate from v6 to v7 collapses duplicate urls and enforces uniqueness`() {
        createVersionedDb("migration-v6.db", 6) { db ->
            insertDownload(db, id = 1, url = "https://dup.example.com/file.bin", status = "PAUSED")
            insertDownload(db, id = 2, url = "https://dup.example.com/file.bin", status = "QUEUED")
            insertDownload(db, id = 3, url = "https://dup.example.com/file.bin", status = "COMPLETED", isDeleted = 1)
            insertDownload(db, id = 4, url = "https://gone.example.com/old.bin", status = "COMPLETED", isDeleted = 1)
        }
        val db = openMigrated("migration-v6.db")
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            kotlinx.coroutines.runBlocking {
                // Earliest live row kept; the live duplicate is gone.
                assertTrue(db.downloadDao().getById(1) != null)
                assertEquals(null, db.downloadDao().getById(2))
                // Soft-deleted rows are untouched by the collapse.
                assertTrue(db.downloadDao().getById(3) != null)
                // A live duplicate insert now fails at the DB, not silently.
                val duplicate = db.downloadDao().getById(1)!!.copy(id = 0)
                val failed = runCatching { db.downloadDao().insert(duplicate) }.exceptionOrNull()
                assertTrue(
                    "expected SQLiteConstraintException, got $failed",
                    failed is android.database.sqlite.SQLiteConstraintException,
                )
                // A soft-deleted URL can be re-added as a live row.
                val reAdd = db.downloadDao().getById(4)!!.copy(id = 0, isDeleted = false, status = "QUEUED")
                val newId = db.downloadDao().insert(reAdd)
                assertTrue(newId > 0)
                assertEquals(
                    "https://gone.example.com/old.bin",
                    db.downloadDao().getById(newId)?.url,
                )
            }
        } finally {
            db.close()
        }
    }

    @Test fun `fresh install opens at current version`() {
        val db = openMigrated("fresh.db")
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            assertEquals(null, kotlinx.coroutines.runBlocking { db.downloadDao().getById(1) })
        } finally {
            db.close()
        }
    }

    @Test fun `downgrade falls back destructively by design`() {
        // Documented behavior: downgrades are not supported; the builder uses
        // fallbackToDestructiveMigrationOnDowngrade (see DatabaseModule).
        // Simulate a future-version DB (user_version=8) and confirm it opens
        // as an empty v7 database instead of crashing.
        val dbFile = createLegacyDb("downgrade.db", 4)
        setVersion(dbFile, 8)
        val db = Room.databaseBuilder(context, VertexDatabase::class.java, "downgrade.db")
            .addMigrations(*VertexDatabase.ALL_MIGRATIONS)
            .fallbackToDestructiveMigrationOnDowngrade()
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(7, db.openHelper.readableDatabase.version)
            assertEquals(null, kotlinx.coroutines.runBlocking { db.downloadDao().getById(1) })
        } finally {
            db.close()
        }
    }

    private fun setVersion(dbFile: File, version: Int) {
        val configuration = androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        // Opening a lower-version file with Callback(version) runs onUpgrade
        // and persists user_version = version automatically.
        helper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
        assertEquals(version, helper.writableDatabase.version)
        helper.close()
    }
}

package com.vertex.dm.core.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Migration verification across every upgrade path (v1→v6, v2→v6, v3→v6, v4→v6, v5→v6):
 * old rows survive intact, new columns receive safe defaults, `torrent_files` cascades
 * cleanly on delete, and `download_queues` seeds the default queue.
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
    private val v5TorrentMetadataTable =
        "CREATE TABLE `torrent_metadata` (`download_id` INTEGER NOT NULL, `info_hash_v1` TEXT, " +
            "`info_hash_v2` TEXT, `metadata_state` TEXT NOT NULL, `torrent_name` TEXT NOT NULL, " +
            "`total_size_bytes` INTEGER NOT NULL, `file_count` INTEGER NOT NULL, " +
            "`piece_length_bytes` INTEGER NOT NULL, `piece_count` INTEGER NOT NULL, " +
            "`is_private` INTEGER NOT NULL, `trackers_json` TEXT NOT NULL, `source_uri` TEXT, " +
            "PRIMARY KEY(`download_id`), " +
            "FOREIGN KEY(`download_id`) REFERENCES `downloads`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
    private val v5TorrentMetaIndex =
        "CREATE UNIQUE INDEX `index_torrent_metadata_info_hash_v1` ON `torrent_metadata` (`info_hash_v1`)"
    private val v5TorrentMetaIndexV2 =
        "CREATE UNIQUE INDEX `index_torrent_metadata_info_hash_v2` ON `torrent_metadata` (`info_hash_v2`)"

    private val conflictPolicyCol = "`conflict_policy` TEXT DEFAULT NULL"
    private val downloadKindCol = "`download_kind` TEXT NOT NULL DEFAULT 'DIRECT'"
    private val archiveExtractedCol = "`archive_extracted` INTEGER NOT NULL DEFAULT 0"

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
                        4 -> {
                            db.execSQL(downloadsDdl(conflictPolicyCol, downloadKindCol, archiveExtractedCol))
                            db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                        }
                        else -> {
                            db.execSQL(downloadsDdl(conflictPolicyCol, downloadKindCol, archiveExtractedCol))
                            db.execSQL(chunkTable); db.execSQL(chunkIndex); db.execSQL(historyTable)
                            db.execSQL(v5TorrentMetadataTable); db.execSQL(v5TorrentMetaIndex); db.execSQL(v5TorrentMetaIndexV2)
                        }
                    }
                    seedLegacyData(db, version)
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        helper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
        helper.close()
        return dbFile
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
        assertEquals("DIRECT", row.kind)
        assertEquals(null, row.conflictPolicy)
        assertEquals(false, row.archiveExtracted)
        assertEquals(1L, row.queueId)
        assertNull(row.trashedAt)

        val history = db.downloadHistoryDao().getByDownloadId(1)
            ?: throw AssertionError("History row did not survive migration")
        assertEquals("old.bin", history.fileName)
        assertEquals(42L, history.fileSize)
        assertNull(history.trashedAt)

        for (table in listOf("torrent_metadata", "torrent_files", "download_queues")) {
            db.openHelper.readableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = '$table'")
                .use { assertTrue("Missing table $table", it.moveToFirst()) }
        }
        val queues = db.downloadQueueDao().getAll()
        assertTrue("Default queue should be seeded by v5->v6 migration", queues.any { it.isDefault })
    }

    @Test fun `migrate from v1 preserves data and reaches v6`() {
        createLegacyDb("migration-v1.db", 1)
        val db = openMigrated("migration-v1.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(6, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v2 preserves data and reaches v6`() {
        createLegacyDb("migration-v2.db", 2)
        val db = openMigrated("migration-v2.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(6, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v3 preserves data and reaches v6`() {
        createLegacyDb("migration-v3.db", 3)
        val db = openMigrated("migration-v3.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(6, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v4 preserves data and reaches v6`() {
        createLegacyDb("migration-v4.db", 4)
        val db = openMigrated("migration-v4.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(6, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v5 preserves data and validates torrent_files foreign key cascade`() {
        createLegacyDb("migration-v5.db", 5)
        val db = openMigrated("migration-v5.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(6, db.openHelper.readableDatabase.version)
            kotlinx.coroutines.runBlocking {
                db.torrentMetadataDao().upsert(
                    TorrentMetadataEntity(
                        downloadId = 1L,
                        infoHashV1 = "0123456789abcdef0123456789abcdef01234567",
                        infoHashV2 = null,
                        metadataState = "READY",
                        torrentName = "sample",
                        totalSizeBytes = 1000L,
                        fileCount = 2,
                        pieceLengthBytes = 16384,
                        pieceCount = 1,
                        isPrivate = false,
                        trackersJson = "[]",
                        sourceUri = null,
                        sequentialDownload = true,
                    ),
                )
                db.torrentFileDao().insertAll(
                    listOf(
                        TorrentFileEntity(downloadId = 1L, fileIndex = 0, path = "a.bin", sizeBytes = 600L, priority = 4),
                        TorrentFileEntity(downloadId = 1L, fileIndex = 1, path = "b.bin", sizeBytes = 400L, priority = 0),
                    ),
                )
                assertNotNull(db.torrentMetadataDao().getByDownloadId(1L))
                assertEquals(2, db.torrentFileDao().getForDownload(1L).size)
                // Deleting parent download must cascade-delete torrent_metadata & torrent_files.
                db.downloadDao().delete(1L)
                assertNull(db.torrentMetadataDao().getByDownloadId(1L))
                assertTrue(db.torrentFileDao().getForDownload(1L).isEmpty())
            }
        } finally {
            db.close()
        }
    }

    @Test fun `fresh install opens at version 6`() {
        val db = openMigrated("fresh.db")
        try {
            assertEquals(6, db.openHelper.readableDatabase.version)
            assertNull(kotlinx.coroutines.runBlocking { db.downloadDao().getById(1) })
        } finally {
            db.close()
        }
    }

    @Test fun `downgrade falls back destructively by design`() {
        val dbFile = createLegacyDb("downgrade.db", 5)
        setVersion(dbFile, 7)
        val db = Room.databaseBuilder(context, VertexDatabase::class.java, "downgrade.db")
            .addMigrations(*VertexDatabase.ALL_MIGRATIONS)
            .fallbackToDestructiveMigrationOnDowngrade()
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(6, db.openHelper.readableDatabase.version)
            assertNull(kotlinx.coroutines.runBlocking { db.downloadDao().getById(1) })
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
        helper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
        assertEquals(version, helper.writableDatabase.version)
        helper.close()
    }
}

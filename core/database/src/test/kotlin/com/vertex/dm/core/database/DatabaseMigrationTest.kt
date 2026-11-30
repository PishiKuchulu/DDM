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
 * Phase E2 migration verification: every supported upgrade path (v1→v5,
 * v2→v5, v3→v5) must migrate non-destructively — old data survives, new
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
            assertEquals(5, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v2 preserves data and applies defaults`() {
        createLegacyDb("migration-v2.db", 2)
        val db = openMigrated("migration-v2.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(5, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `migrate from v3 preserves data and applies defaults`() {
        createLegacyDb("migration-v3.db", 3)
        val db = openMigrated("migration-v3.db")
        try {
            verifyDataIntegrity(db)
            assertEquals(5, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test fun `fresh install opens at current version`() {
        val db = openMigrated("fresh.db")
        try {
            assertEquals(5, db.openHelper.readableDatabase.version)
            assertEquals(null, kotlinx.coroutines.runBlocking { db.downloadDao().getById(1) })
        } finally {
            db.close()
        }
    }

    @Test fun `downgrade falls back destructively by design`() {
        // Documented behavior: downgrades are not supported; the builder uses
        // fallbackToDestructiveMigrationOnDowngrade (see DatabaseModule).
        // Simulate a future-version DB (user_version=6) and confirm it opens
        // as an empty v4 database instead of crashing.
        val dbFile = createLegacyDb("downgrade.db", 4)
        setVersion(dbFile, 6)
        val db = Room.databaseBuilder(context, VertexDatabase::class.java, "downgrade.db")
            .addMigrations(*VertexDatabase.ALL_MIGRATIONS)
            .fallbackToDestructiveMigrationOnDowngrade()
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(5, db.openHelper.readableDatabase.version)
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
        // Opening a lower-version file with Callback(6) runs onUpgrade and
        // persists user_version = 5 automatically.
        helper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
        assertEquals(6, helper.writableDatabase.version)
        helper.close()
    }
}

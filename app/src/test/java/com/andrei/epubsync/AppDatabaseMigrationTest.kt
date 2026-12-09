package com.andrei.epubsync

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.andrei.epubsync.data.db.AppDatabase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun migrate1To2_addsWordCountFontAndAnnotationsTable() {
        val dbName = "migration-test-1-2"
        helper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO books (
                    bookHash, title, author, localUri, coverCachePath, fileSizeBytes,
                    isFinished, startedAtEpochMs, finishedAtEpochMs, finishedYear,
                    addedAtEpochMs, updatedAtEpochMs, needsSync
                ) VALUES (
                    'hash-v1', 'Dune', 'Frank Herbert', 'file:///Books/dune.epub', NULL, 123456,
                    0, 1700000000000, NULL, NULL,
                    1700000000000, 1700000000000, 1
                )
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO reading_sessions (
                    sessionId, bookHash, deviceId, deviceLabel,
                    startedAtEpochMs, endedAtEpochMs, activeDurationMs,
                    startProgression, endProgression, needsSync
                ) VALUES (
                    'sess-v1', 'hash-v1', 'dev-1', 'Pixel',
                    1700000000000, 1700000600000, 600000,
                    0.0, 0.05, 1
                )
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 2, true, AppDatabase.MIGRATION_1_2)
        db.query("SELECT title, estimatedTotalWords FROM books WHERE bookHash = 'hash-v1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Dune", c.getString(0))
            assertTrue(c.isNull(1))
        }
        db.query("SELECT fontFamily, estimatedWordsRead FROM reading_sessions WHERE sessionId = 'sess-v1'").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))
            assertTrue(c.isNull(1))
        }
        db.execSQL(
            """
            INSERT INTO reader_annotations (
                annotationId, bookHash, kind, locatorJson, progression,
                chapterTitle, selectedText, note, colorHex,
                createdAtEpochMs, updatedAtEpochMs, sourceDeviceLabel, isDeleted, needsSync
            ) VALUES (
                'ann-1', 'hash-v1', 'BOOKMARK', '{}', 0.05,
                'Chapter 1', NULL, NULL, '#FFE082',
                1700000600000, 1700000600000, 'Pixel', 0, 1
            )
            """.trimIndent()
        )
        db.close()
    }

    @Test
    fun migrate2To3_addsGenreColumns() {
        val dbName = "migration-test-2-3"
        helper.createDatabase(dbName, 2).apply {
            execSQL(
                """
                INSERT INTO books (
                    bookHash, title, author, localUri, coverCachePath, fileSizeBytes,
                    estimatedTotalWords, isFinished, startedAtEpochMs, finishedAtEpochMs,
                    finishedYear, addedAtEpochMs, updatedAtEpochMs, needsSync
                ) VALUES (
                    'hash-v2', 'Hyperion', 'Dan Simmons', NULL, NULL, 200000,
                    185000, 1, 1700000000000, 1700500000000,
                    2026, 1700000000000, 1700500000000, 0
                )
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 3, true, AppDatabase.MIGRATION_2_3)
        db.query("SELECT title, genresJson, suggestedGenresJson FROM books WHERE bookHash = 'hash-v2'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Hyperion", c.getString(0))
            assertTrue(c.isNull(1))
            assertTrue(c.isNull(2))
        }
        db.close()
    }

    @Test
    fun migrate3To4_addsRatingAndDnfColumnsWithDefaults() {
        val dbName = "migration-test-3-4"
        helper.createDatabase(dbName, 3).apply {
            execSQL(
                """
                INSERT INTO books (
                    bookHash, title, author, localUri, coverCachePath, fileSizeBytes,
                    estimatedTotalWords, isFinished, startedAtEpochMs, finishedAtEpochMs,
                    finishedYear, genresJson, suggestedGenresJson,
                    addedAtEpochMs, updatedAtEpochMs, needsSync
                ) VALUES (
                    'hash-v3', 'Project Hail Mary', 'Andy Weir', NULL, NULL, 300000,
                    160000, 1, 1700000000000, 1700500000000,
                    2026, '["Sci-Fi"]', NULL,
                    1700000000000, 1700500000000, 0
                )
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 4, true, AppDatabase.MIGRATION_3_4)
        db.query("SELECT title, rating, isDnf, genresJson FROM books WHERE bookHash = 'hash-v3'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Project Hail Mary", c.getString(0))
            assertTrue(c.isNull(1))
            assertEquals(0, c.getInt(2))
            assertEquals("""["Sci-Fi"]""", c.getString(3))
        }
        db.close()
    }

    @Test
    fun migrateAll_1To4_preservesExistingReadingHistoryThroughRoomDao() = runTest {
        val dbName = "migration-test-1-4"
        helper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO books (
                    bookHash, title, author, localUri, coverCachePath, fileSizeBytes,
                    isFinished, startedAtEpochMs, finishedAtEpochMs, finishedYear,
                    addedAtEpochMs, updatedAtEpochMs, needsSync
                ) VALUES (
                    'hash-full', 'The Name of the Wind', 'Patrick Rothfuss', 'file:///Books/notw.epub', NULL, 512000,
                    1, 1700000000000, 1701000000000, 2026,
                    1700000000000, 1701000000000, 0
                )
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO reading_positions (
                    bookHash, locatorJson, progression, quoteSnippet,
                    updatedAtEpochMs, sourceDeviceId, sourceDeviceLabel, needsSync, lastSyncedAtEpochMs
                ) VALUES (
                    'hash-full', '{"href":"ch1.xhtml"}', 1.0, 'Silence of three parts',
                    1701000000000, 'dev-1', 'Pixel', 0, 1701000005000
                )
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO reading_sessions (
                    sessionId, bookHash, deviceId, deviceLabel,
                    startedAtEpochMs, endedAtEpochMs, activeDurationMs,
                    startProgression, endProgression, needsSync
                ) VALUES (
                    'sess-full', 'hash-full', 'dev-1', 'Pixel',
                    1700000000000, 1700001800000, 1800000,
                    0.0, 0.12, 0
                )
                """.trimIndent()
            )
            close()
        }

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
            dbName
        )
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4
            )
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomDb.libraryDao()
            val books = dao.getAllBooks()
            assertEquals(1, books.size)
            val book = books.single()
            assertEquals("The Name of the Wind", book.title)
            assertTrue(book.isFinished)
            assertEquals(2026, book.finishedYear)
            assertFalse(book.isDnf)
            assertNull(book.rating)
            assertNull(book.genresJson)

            val positions = dao.getAllPositions()
            assertEquals(1, positions.size)
            assertEquals(1.0, positions.single().progression, 0.0001)

            val sessions = dao.getAllSessions()
            assertEquals(1, sessions.size)
            assertEquals(1800000L, sessions.single().activeDurationMs)
            assertNull(sessions.single().fontFamily)

            assertTrue(dao.getAllAnnotations().isEmpty())
        } finally {
            roomDb.close()
        }
    }
}

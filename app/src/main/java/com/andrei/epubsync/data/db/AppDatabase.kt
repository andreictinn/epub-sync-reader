package com.andrei.epubsync.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        ReadingPositionEntity::class,
        ReadingSessionEntity::class,
        AnnotationEntity::class,
        FileFingerprintCacheEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN estimatedTotalWords INTEGER")
                db.execSQL("ALTER TABLE reading_sessions ADD COLUMN fontFamily TEXT")
                db.execSQL("ALTER TABLE reading_sessions ADD COLUMN estimatedWordsRead INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reader_annotations` (
                        `annotationId` TEXT NOT NULL,
                        `bookHash` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `locatorJson` TEXT NOT NULL,
                        `progression` REAL NOT NULL,
                        `chapterTitle` TEXT,
                        `selectedText` TEXT,
                        `note` TEXT,
                        `colorHex` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        `sourceDeviceLabel` TEXT NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `needsSync` INTEGER NOT NULL,
                        PRIMARY KEY(`annotationId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reader_annotations_bookHash` ON `reader_annotations` (`bookHash`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN genresJson TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN suggestedGenresJson TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN rating INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN ratedAtEpochMs INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN ratingTagsJson TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN isDnf INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE books ADD COLUMN dnfAtEpochMs INTEGER")
            }
        }
    }
}

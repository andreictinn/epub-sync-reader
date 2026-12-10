package com.andrei.epubsync.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE ASC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE bookHash = :bookHash LIMIT 1")
    suspend fun getBookByHash(bookHash: String): BookEntity?

    @Upsert
    suspend fun upsertBook(book: BookEntity)

    @Query("DELETE FROM books WHERE bookHash IN (:bookHashes)")
    suspend fun deleteBooksByHashes(bookHashes: List<String>)

    @Query("DELETE FROM reading_positions WHERE bookHash IN (:bookHashes)")
    suspend fun deletePositionsByHashes(bookHashes: List<String>)

    @Query("SELECT * FROM books WHERE needsSync = 1")
    suspend fun getPendingSyncBooks(): List<BookEntity>

    @Query("UPDATE books SET coverCachePath = :coverCachePath WHERE bookHash = :bookHash")
    suspend fun updateCoverCachePath(bookHash: String, coverCachePath: String)

    @Query(
        """
        UPDATE books
        SET estimatedTotalWords = :estimatedTotalWords,
            updatedAtEpochMs = :updatedAtEpochMs,
            needsSync = 1
        WHERE bookHash = :bookHash
        """
    )
    suspend fun updateEstimatedTotalWords(
        bookHash: String,
        estimatedTotalWords: Int,
        updatedAtEpochMs: Long
    )

    @Query("UPDATE books SET needsSync = 0 WHERE bookHash IN (:bookHashes)")
    suspend fun markBooksSynced(bookHashes: List<String>)

    @Query(
        """
        UPDATE books
        SET isFinished = :isFinished,
            finishedAtEpochMs = :finishedAtEpochMs,
            finishedYear = :finishedYear,
            isDnf = CASE WHEN :isFinished = 1 THEN 0 ELSE isDnf END,
            dnfAtEpochMs = CASE WHEN :isFinished = 1 THEN NULL ELSE dnfAtEpochMs END,
            updatedAtEpochMs = :updatedAtEpochMs,
            needsSync = 1
        WHERE bookHash = :bookHash
        """
    )
    suspend fun updateFinishedStatus(
        bookHash: String,
        isFinished: Boolean,
        finishedAtEpochMs: Long?,
        finishedYear: Int?,
        updatedAtEpochMs: Long
    )

    @Query(
        """
        UPDATE books
        SET genresJson = :genresJson,
            isFinished = :isFinished,
            finishedAtEpochMs = :finishedAtEpochMs,
            finishedYear = :finishedYear,
            isDnf = CASE WHEN :isFinished = 1 THEN 0 ELSE isDnf END,
            dnfAtEpochMs = CASE WHEN :isFinished = 1 THEN NULL ELSE dnfAtEpochMs END,
            updatedAtEpochMs = :updatedAtEpochMs,
            needsSync = 1
        WHERE bookHash = :bookHash
        """
    )
    suspend fun updateBookOrganization(
        bookHash: String,
        genresJson: String?,
        isFinished: Boolean,
        finishedAtEpochMs: Long?,
        finishedYear: Int?,
        updatedAtEpochMs: Long
    )

    @Query(
        """
        UPDATE books
        SET title = :title,
            author = :author,
            genresJson = :genresJson,
            isFinished = :isFinished,
            finishedAtEpochMs = :finishedAtEpochMs,
            finishedYear = :finishedYear,
            isDnf = :isDnf,
            dnfAtEpochMs = :dnfAtEpochMs,
            rating = :rating,
            ratedAtEpochMs = :ratedAtEpochMs,
            ratingTagsJson = :ratingTagsJson,
            updatedAtEpochMs = :updatedAtEpochMs,
            needsSync = 1
        WHERE bookHash = :bookHash
        """
    )
    suspend fun updateBookDetailsAndOrganization(
        bookHash: String,
        title: String,
        author: String?,
        genresJson: String?,
        isFinished: Boolean,
        finishedAtEpochMs: Long?,
        finishedYear: Int?,
        isDnf: Boolean,
        dnfAtEpochMs: Long?,
        rating: Int?,
        ratedAtEpochMs: Long?,
        ratingTagsJson: String?,
        updatedAtEpochMs: Long
    )

    @Query(
        """
        UPDATE books
        SET isFinished = :isFinished,
            finishedAtEpochMs = :finishedAtEpochMs,
            finishedYear = :finishedYear,
            isDnf = CASE WHEN :isFinished = 1 THEN 0 ELSE isDnf END,
            dnfAtEpochMs = CASE WHEN :isFinished = 1 THEN NULL ELSE dnfAtEpochMs END,
            rating = :rating,
            ratedAtEpochMs = :ratedAtEpochMs,
            ratingTagsJson = :ratingTagsJson,
            updatedAtEpochMs = :updatedAtEpochMs,
            needsSync = 1
        WHERE bookHash = :bookHash
        """
    )
    suspend fun updateBookRatingAndFinish(
        bookHash: String,
        isFinished: Boolean,
        finishedAtEpochMs: Long?,
        finishedYear: Int?,
        rating: Int?,
        ratedAtEpochMs: Long?,
        ratingTagsJson: String?,
        updatedAtEpochMs: Long
    )

    @Query("UPDATE books SET localUri = NULL WHERE bookHash = :bookHash")
    suspend fun clearLocalFile(bookHash: String)

    @Query("UPDATE books SET suggestedGenresJson = :suggestedGenresJson WHERE bookHash = :bookHash")
    suspend fun updateSuggestedGenres(bookHash: String, suggestedGenresJson: String?)

    @Query(
        """
        UPDATE books
        SET startedAtEpochMs = COALESCE(startedAtEpochMs, :startedAtEpochMs),
            updatedAtEpochMs = :updatedAtEpochMs,
            needsSync = 1
        WHERE bookHash = :bookHash
        """
    )
    suspend fun markBookStartedIfUnset(
        bookHash: String,
        startedAtEpochMs: Long,
        updatedAtEpochMs: Long
    )

    @Query("SELECT * FROM reading_positions")
    fun observeAllPositions(): Flow<List<ReadingPositionEntity>>

    @Query("SELECT * FROM reading_positions")
    suspend fun getAllPositions(): List<ReadingPositionEntity>

    @Query("SELECT * FROM reading_positions WHERE bookHash = :bookHash")
    suspend fun getPosition(bookHash: String): ReadingPositionEntity?

    @Upsert
    suspend fun upsertPosition(position: ReadingPositionEntity)

    @Query("SELECT * FROM reading_positions WHERE needsSync = 1")
    suspend fun getPendingSyncPositions(): List<ReadingPositionEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: ReadingSessionEntity)

    @Upsert
    suspend fun upsertSession(session: ReadingSessionEntity)

    @Query("SELECT * FROM reading_sessions ORDER BY startedAtEpochMs DESC")
    fun observeAllSessions(): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions")
    suspend fun getAllSessions(): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions WHERE bookHash = :bookHash ORDER BY startedAtEpochMs DESC")
    suspend fun getSessionsForBook(bookHash: String): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions WHERE needsSync = 1")
    suspend fun getPendingSyncSessions(): List<ReadingSessionEntity>

    @Query("UPDATE reading_sessions SET needsSync = 0 WHERE sessionId IN (:sessionIds)")
    suspend fun markSessionsSynced(sessionIds: List<String>)

    @Query("UPDATE reading_sessions SET deviceLabel = :newLabel, needsSync = 1 WHERE deviceId = :deviceId")
    suspend fun updateSessionDeviceLabel(deviceId: String, newLabel: String)

    @Query("UPDATE reading_positions SET sourceDeviceLabel = :newLabel, needsSync = 1 WHERE sourceDeviceId = :deviceId")
    suspend fun updatePositionDeviceLabel(deviceId: String, newLabel: String)

    @Query("SELECT * FROM reader_annotations WHERE bookHash = :bookHash AND isDeleted = 0 ORDER BY progression ASC, createdAtEpochMs ASC")
    fun observeActiveAnnotationsForBook(bookHash: String): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM reader_annotations WHERE isDeleted = 0")
    fun observeAllActiveAnnotations(): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM reader_annotations")
    suspend fun getAllAnnotations(): List<AnnotationEntity>

    @Upsert
    suspend fun upsertAnnotation(annotation: AnnotationEntity)

    @Query("UPDATE reader_annotations SET isDeleted = 1, updatedAtEpochMs = :updatedAtEpochMs, needsSync = 1 WHERE annotationId = :annotationId")
    suspend fun softDeleteAnnotation(annotationId: String, updatedAtEpochMs: Long)

    @Query("UPDATE reader_annotations SET isDeleted = 1, updatedAtEpochMs = :updatedAtEpochMs, needsSync = 1 WHERE bookHash IN (:bookHashes) AND isDeleted = 0")
    suspend fun softDeleteAnnotationsForBooks(bookHashes: List<String>, updatedAtEpochMs: Long)

    @Query("UPDATE reader_annotations SET needsSync = 0 WHERE annotationId IN (:annotationIds)")
    suspend fun markAnnotationsSynced(annotationIds: List<String>)

    @Query("SELECT * FROM file_fingerprint_cache WHERE uriString = :uriString LIMIT 1")
    suspend fun getCachedFingerprint(uriString: String): FileFingerprintCacheEntity?

    @Upsert
    suspend fun upsertCachedFingerprint(entry: FileFingerprintCacheEntity)

    @Query("DELETE FROM file_fingerprint_cache WHERE bookHash IN (:bookHashes)")
    suspend fun deleteCachedFingerprintsByHashes(bookHashes: List<String>)
}

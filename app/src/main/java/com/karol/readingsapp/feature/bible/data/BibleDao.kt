package com.karol.readingsapp.feature.bible.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface BibleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTranslation(translation: TranslationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVerses(verses: List<Verse>)

    @Query("DELETE FROM verses WHERE translation_code = :code")
    suspend fun deleteVersesByTranslation(code: String)

    @Query("SELECT * FROM translations")
    suspend fun getAvailableTranslations(): List<TranslationEntity>

    @Query(
        "SELECT * FROM translations WHERE code IN (SELECT DISTINCT translation_code FROM verses) OR code = 'ENG'",
    )
    suspend fun getDownloadedTranslations(): List<TranslationEntity>

    @Query("SELECT * FROM books ORDER BY sort_order ASC")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT DISTINCT book_id as bookId, chapter FROM verses ORDER BY book_id ASC, chapter ASC")
    suspend fun getAllChapters(): List<ChapterReference>

    @Query("SELECT MAX(chapter) FROM verses WHERE book_id = :bookId")
    suspend fun getChapterCount(bookId: Int): Int

    @Query("SELECT MAX(verse) FROM verses WHERE book_id = :bookId AND chapter = :chapter")
    suspend fun getVerseCount(bookId: Int, chapter: Int): Int

    @Query("SELECT COUNT(*) FROM verses WHERE translation_code = :translationCode OR translation_code = UPPER(:translationCode) OR (SELECT COUNT(DISTINCT translation_code) FROM verses) = 1")
    suspend fun getTotalVerseCount(translationCode: String): Int

    @Query(
        """
        SELECT :date AS date, :bookId AS bookId, :bookName AS bookName, chapter,
               verse AS verseId, text, :readingType AS readingType,
               translation_code AS translationCode
        FROM verses
        WHERE book_id = :bookId AND chapter IN (:chapters)
          AND (translation_code = :translationCode OR translation_code = UPPER(:translationCode) OR (SELECT COUNT(DISTINCT translation_code) FROM verses) = 1)
        ORDER BY verse ASC
        """,
    )
    suspend fun getVersesForReading(
        date: String,
        bookId: Int,
        chapters: List<Int>,
        readingType: String,
        translationCode: String,
        bookName: String,
    ): List<TargetReadingDetails>

    @Query(
        """
        SELECT '' AS date, :bookId AS bookId, '' AS bookName, chapter,
               verse AS verseId, text, 'Bible' AS readingType,
               translation_code AS translationCode
        FROM verses
        WHERE book_id = :bookId AND chapter = :chapter
          AND (translation_code = :translationCode OR translation_code = UPPER(:translationCode) OR (SELECT COUNT(DISTINCT translation_code) FROM verses) = 1)
        ORDER BY verse ASC
        """,
    )
    suspend fun getChapterVerses(bookId: Int, chapter: Int, translationCode: String): List<TargetReadingDetails>
}

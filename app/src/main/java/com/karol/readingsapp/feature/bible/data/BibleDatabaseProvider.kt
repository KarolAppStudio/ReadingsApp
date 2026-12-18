package com.karol.readingsapp.feature.bible.data

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class BibleDatabaseProvider(private val context: Context) {
    private val databases = ConcurrentHashMap<String, BibleDatabase>()
    private val currentTranslationCode = MutableStateFlow<String?>(null)

    private val mutex = Mutex()
    private val databasesDir = File(context.filesDir, "downloaded_translations")

    init {
        if (!databasesDir.exists()) {
            databasesDir.mkdirs()
        }
    }

    suspend fun switchToTranslation(code: String) = mutex.withLock {
        currentTranslationCode.value = code
        getDaoForTranslation(code)
    }

    fun getDaoForTranslation(code: String): BibleDao? {
        val upperCode = code.uppercase()
        databases[upperCode]?.let { return it.bibleDao() }

        val dbFile = File(databasesDir, "$upperCode.db")
        if (!dbFile.exists()) {
            return null
        }

        return try {
            synchronized(databases) {
                databases[upperCode]?.let { return it.bibleDao() }
                val db = Room.databaseBuilder(
                    context,
                    BibleDatabase::class.java,
                    "bible_$upperCode.db",
                )
                    .createFromFile(dbFile)
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()

                databases[upperCode] = db
                db.bibleDao()
            }
        } catch (e: Exception) {
            Log.e("BibleDatabaseProvider", "Error opening database for $upperCode", e)
            null
        }
    }

    fun getDao(): BibleDao? {
        val code = currentTranslationCode.value ?: return null
        return getDaoForTranslation(code)
    }

    fun closeDatabase(code: String) {
        val upperCode = code.uppercase()
        synchronized(databases) {
            databases.remove(upperCode)?.close()
        }
    }
}

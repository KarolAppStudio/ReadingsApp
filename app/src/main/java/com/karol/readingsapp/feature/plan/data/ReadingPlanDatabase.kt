package com.karol.readingsapp.feature.plan.data

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ReadingPlanEntity::class],
    version = 7,
    exportSchema = false,
)
abstract class ReadingPlanDatabase : RoomDatabase() {
    abstract fun readingPlanDao(): ReadingPlanDao

    companion object {
        @Volatile
        private var INSTANCE: ReadingPlanDatabase? = null

        fun getDatabase(context: Context): ReadingPlanDatabase = INSTANCE ?: synchronized(this) {
            val instance = try {
                val db = buildDatabase(context, useAsset = true)
                db.openHelper.writableDatabase
                db
            } catch (e: Exception) {
                Log.e("ReadingPlanDatabase", "Asset database corrupt or invalid, building clean database", e)
                context.deleteDatabase("readingplan.db")
                val db = buildDatabase(context, useAsset = false)
                db.openHelper.writableDatabase
                db
            }
            INSTANCE = instance
            instance
        }

        private fun buildDatabase(context: Context, useAsset: Boolean): ReadingPlanDatabase {
            val builder = Room.databaseBuilder(
                context.applicationContext,
                ReadingPlanDatabase::class.java,
                "readingplan.db",
            )
            if (useAsset) {
                try {
                    context.assets.open("readingplan.db").use { input ->
                        val header = ByteArray(16)
                        val read = input.read(header)
                        val expected = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
                        if ((read == 16) && header.contentEquals(expected)) {
                            builder.createFromAsset("readingplan.db")
                        }
                    }
                } catch (_: Exception) {}
            }

            return builder
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .addCallback(
                    object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            validateDatabase(db)
                        }
                    },
                )
                .build()
        }

        private fun validateDatabase(db: SupportSQLiteDatabase) {
            val cursor = db.query("SELECT COUNT(*) FROM reading_plan")
            var count = 0
            if (cursor.moveToFirst()) {
                count = cursor.getInt(0)
            }
            cursor.close()
            Log.d("ReadingPlanDatabase", "Reading plan count: $count")

            if (count == 0) {
                // If the table is empty despite copying the asset, something is wrong.
                // We might need to force a re-copy next time or handle it.
                Log.e("ReadingPlanDatabase", "Reading plan table is empty!")
            }
        }
    }
}

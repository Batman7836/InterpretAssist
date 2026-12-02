package com.example.interpretassist.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.interpretassist.data.local.db.dao.GlossaryDao
import com.example.interpretassist.data.local.db.dao.SessionDao
import com.example.interpretassist.data.local.db.dao.TurnDao
import com.example.interpretassist.data.local.db.entity.GlossaryCollectionEntity
import com.example.interpretassist.data.local.db.entity.GlossaryEntryEntity
import com.example.interpretassist.data.local.db.entity.SessionEntity
import com.example.interpretassist.data.local.db.entity.TurnEntity

@Database(
    entities = [
        SessionEntity::class,
        TurnEntity::class,
        GlossaryCollectionEntity::class,
        GlossaryEntryEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class InterpretDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun turnDao(): TurnDao
    abstract fun glossaryDao(): GlossaryDao

    companion object {
        private const val DATABASE_NAME = "interpret_assist.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `glossary_collections` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `is_active` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `glossary_collections` (`id`, `name`, `is_active`, `created_at`)
                    VALUES (1, 'General', 1, CAST(strftime('%s', 'now') AS INTEGER) * 1000)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `glossary_entries_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `collection_id` INTEGER NOT NULL,
                        `source_term` TEXT NOT NULL,
                        `target_term` TEXT NOT NULL,
                        `source_language_code` TEXT NOT NULL,
                        `target_language_code` TEXT NOT NULL,
                        `notes` TEXT,
                        `created_at_epoch_ms` INTEGER NOT NULL,
                        FOREIGN KEY(`collection_id`) REFERENCES `glossary_collections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `glossary_entries_new` (
                        `id`, `collection_id`, `source_term`, `target_term`,
                        `source_language_code`, `target_language_code`, `notes`, `created_at_epoch_ms`
                    )
                    SELECT
                        `id`, 1, `source_term`, `target_term`,
                        `source_language_code`, `target_language_code`, `notes`, `created_at_epoch_ms`
                    FROM `glossary_entries`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `glossary_entries`")
                db.execSQL("ALTER TABLE `glossary_entries_new` RENAME TO `glossary_entries`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_glossary_entries_collection_id` ON `glossary_entries` (`collection_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_glossary_entries_source_language_code_target_language_code` ON `glossary_entries` (`source_language_code`, `target_language_code`)"
                )
            }
        }

        fun create(context: Context): InterpretDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                InterpretDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}

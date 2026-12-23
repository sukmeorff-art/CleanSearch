package com.example.search.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val url: String,
    val title: String,
    val snippet: String,
    val rootDomain: String,
    val fileExtension: String?,
    val thumbnailUrl: String?,
    val savedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "search_history")
data class HistoryEntity(
    @PrimaryKey val query: String,
    val mode: String,
    val searchedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "blocked_domains")
data class BlockedDomainEntity(
    @PrimaryKey val domain: String,
    val blockedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "boosted_domains")
data class BoostedDomainEntity(
    @PrimaryKey val domain: String,
    val boostedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_extractions")
data class SavedExtractionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceUrl: String,
    val kind: String,
    val markdownContent: String,
    val summaryPreview: String,
    val savedAt: Long = System.currentTimeMillis()
)

@Fts4(contentEntity = SavedExtractionEntity::class)
@Entity(tableName = "saved_extractions_fts")
data class SavedExtractionFts(
    val title: String,
    val sourceUrl: String,
    val markdownContent: String,
    val summaryPreview: String
)

@Entity(tableName = "topic_monitors")
data class TopicMonitorEntity(
    @PrimaryKey val id: String,
    val name: String,
    val queryOrUrl: String,
    val calibratedThreshold: Double,
    val positiveFeedbackCount: Int = 0,
    val negativeFeedbackCount: Int = 0,
    val lastMatchedCount: Int = 0,
    val lastRunAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface CleanSearchDao {

    @Query("SELECT * FROM bookmarks ORDER BY savedAt DESC")
    fun observeBookmarks(): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteBookmark(url: String)

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 10")
    fun observeRecentHistory(): Flow<List<HistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: HistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteHistoryItem(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearHistory()

    @Query("SELECT * FROM blocked_domains ORDER BY blockedAt DESC")
    fun observeBlockedDomains(): Flow<List<BlockedDomainEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlockedDomain(domain: BlockedDomainEntity)

    @Query("DELETE FROM blocked_domains WHERE domain = :domain")
    suspend fun deleteBlockedDomain(domain: String)

    @Query("SELECT * FROM boosted_domains ORDER BY boostedAt DESC")
    fun observeBoostedDomains(): Flow<List<BoostedDomainEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBoostedDomain(domain: BoostedDomainEntity)

    @Query("DELETE FROM boosted_domains WHERE domain = :domain")
    suspend fun deleteBoostedDomain(domain: String)

    @Query("SELECT * FROM saved_extractions ORDER BY savedAt DESC")
    fun observeSavedExtractions(): Flow<List<SavedExtractionEntity>>

    @Query(
        """
        SELECT saved_extractions.* FROM saved_extractions
        JOIN saved_extractions_fts ON saved_extractions.rowid = saved_extractions_fts.rowid
        WHERE saved_extractions_fts MATCH :matchQuery
        ORDER BY saved_extractions.savedAt DESC
        """
    )
    suspend fun searchSavedExtractionsFts(matchQuery: String): List<SavedExtractionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedExtraction(item: SavedExtractionEntity)

    @Query("DELETE FROM saved_extractions WHERE id = :id")
    suspend fun deleteSavedExtraction(id: String)

    @Query("SELECT * FROM topic_monitors ORDER BY lastRunAt DESC")
    fun observeTopicMonitors(): Flow<List<TopicMonitorEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTopicMonitor(monitor: TopicMonitorEntity)

    @Query("DELETE FROM topic_monitors WHERE id = :id")
    suspend fun deleteTopicMonitor(id: String)
}

@Database(
    entities = [
        BookmarkEntity::class,
        HistoryEntity::class,
        BlockedDomainEntity::class,
        BoostedDomainEntity::class,
        SavedExtractionEntity::class,
        SavedExtractionFts::class,
        TopicMonitorEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class CleanSearchDatabase : RoomDatabase() {
    abstract fun dao(): CleanSearchDao

    companion object {
        @Volatile
        private var INSTANCE: CleanSearchDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `boosted_domains` (
                        `domain` TEXT NOT NULL,
                        `boostedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`domain`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_extractions` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `markdownContent` TEXT NOT NULL,
                        `summaryPreview` TEXT NOT NULL,
                        `savedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `topic_monitors` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `queryOrUrl` TEXT NOT NULL,
                        `calibratedThreshold` REAL NOT NULL,
                        `positiveFeedbackCount` INTEGER NOT NULL,
                        `negativeFeedbackCount` INTEGER NOT NULL,
                        `lastMatchedCount` INTEGER NOT NULL,
                        `lastRunAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS `saved_extractions_fts`
                    USING FTS4(
                        `title` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `markdownContent` TEXT NOT NULL,
                        `summaryPreview` TEXT NOT NULL,
                        content=`saved_extractions`
                    )
                    """.trimIndent()
                )
                db.execSQL("INSERT INTO `saved_extractions_fts`(`saved_extractions_fts`) VALUES('rebuild')")
            }
        }

        fun sanitizeFtsQuery(raw: String): String {
            val tokens = raw
                .lowercase()
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.length >= 2 }
                .take(8)
            return tokens.joinToString(" ") { "$it*" }
        }

        fun getInstance(context: Context): CleanSearchDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CleanSearchDatabase::class.java,
                    "cleansearch_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

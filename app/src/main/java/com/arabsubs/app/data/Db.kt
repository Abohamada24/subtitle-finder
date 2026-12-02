package com.arabsubs.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "history")
data class HistoryEntity(@PrimaryKey val query: String, val type: String, val season: Int?, val episode: Int?, val at: Long)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val key: String, val sourceId: String, val sourceName: String, val mediaTitle: String,
    val releaseName: String, val uploader: String?, val format: String?, val downloadRef: String, val at: Long,
    @ColumnInfo(defaultValue = "ar") val language: String = "ar",
)

@Dao
interface AppDao {
    @Query("SELECT * FROM history ORDER BY at DESC LIMIT 20") fun history(): Flow<List<HistoryEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(h: HistoryEntity)
    @Query("DELETE FROM history") suspend fun clearHistory()
    @Query("SELECT * FROM favorites ORDER BY at DESC") fun favorites(): Flow<List<FavoriteEntity>>
    @Query("SELECT key FROM favorites") fun favoriteKeys(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(f: FavoriteEntity)
    @Query("DELETE FROM favorites WHERE key = :key") suspend fun removeFavorite(key: String)
}

@Database(entities = [HistoryEntity::class, FavoriteEntity::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() { abstract fun dao(): AppDao }

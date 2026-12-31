package com.streambox.tv.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY createdAt")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles ORDER BY createdAt")
    suspend fun getAll(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :id")
    fun observe(id: String): Flow<ProfileEntity?>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun get(id: String): ProfileEntity?

    @Upsert
    suspend fun upsert(profile: ProfileEntity)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE profiles SET lastRefreshed = :time, detectedEpgUrl = :detectedEpg WHERE id = :id")
    fun markRefreshed(id: String, time: Long, detectedEpg: String)

    @Query("UPDATE profiles SET lastEpgRefreshed = :time WHERE id = :id")
    fun markEpgRefreshed(id: String, time: Long)
}

@Dao
interface StreamDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(items: List<StreamEntity>)

    @Query("DELETE FROM streams WHERE profileId = :profileId")
    fun deleteForProfile(profileId: String)

    @Query(
        """SELECT groupTitle AS name, COUNT(*) AS count, MIN(sortIndex) AS firstIndex
           FROM streams WHERE profileId = :profileId AND kind = :kind
           GROUP BY groupTitle ORDER BY firstIndex""",
    )
    fun observeGroups(profileId: String, kind: StreamKind): Flow<List<GroupCount>>

    @Query("SELECT * FROM streams WHERE profileId = :profileId AND kind = :kind AND groupTitle = :group ORDER BY sortIndex")
    fun observeByGroup(profileId: String, kind: StreamKind, group: String): Flow<List<StreamEntity>>

    @Query("SELECT * FROM streams WHERE profileId = :profileId AND kind = :kind ORDER BY sortIndex")
    fun observeAll(profileId: String, kind: StreamKind): Flow<List<StreamEntity>>

    @Query(
        """SELECT s.* FROM streams s INNER JOIN favorites f
           ON f.profileId = s.profileId AND f.itemKey = s.streamKey AND f.kind = :favKind
           WHERE s.profileId = :profileId AND s.kind = :kind ORDER BY f.addedAt DESC""",
    )
    fun observeFavorites(profileId: String, kind: StreamKind, favKind: FavoriteKind): Flow<List<StreamEntity>>

    @Query("SELECT * FROM streams WHERE profileId = :profileId AND streamKey = :key")
    suspend fun get(profileId: String, key: String): StreamEntity?

    @Query(
        """SELECT * FROM streams WHERE profileId = :profileId AND kind = :kind AND name LIKE '%' || :query || '%'
           ORDER BY sortIndex LIMIT :limit""",
    )
    suspend fun search(profileId: String, kind: StreamKind, query: String, limit: Int): List<StreamEntity>

    @Query("SELECT COUNT(*) FROM streams WHERE profileId = :profileId AND kind = :kind")
    fun observeCount(profileId: String, kind: StreamKind): Flow<Int>

    @Query("SELECT streamKey, name, tvgId FROM streams WHERE profileId = :profileId AND kind = 'LIVE'")
    fun liveChannelRefs(profileId: String): List<ChannelRef>

    @Query("UPDATE streams SET tvgId = :tvgId WHERE profileId = :profileId AND streamKey = :key")
    fun setTvgId(profileId: String, key: String, tvgId: String)

    @Query("UPDATE streams SET plot = :plot, rating = :rating, year = :year WHERE profileId = :profileId AND streamKey = :key")
    suspend fun updateDetails(profileId: String, key: String, plot: String?, rating: String?, year: String?)
}

data class ChannelRef(val streamKey: String, val name: String, val tvgId: String?)

@Dao
interface SeriesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSeries(items: List<SeriesEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertEpisodes(items: List<EpisodeEntity>)

    @Query("DELETE FROM series WHERE profileId = :profileId")
    fun deleteSeriesForProfile(profileId: String)

    @Query("DELETE FROM episodes WHERE profileId = :profileId")
    fun deleteEpisodesForProfile(profileId: String)

    @Query(
        """SELECT groupTitle AS name, COUNT(*) AS count, MIN(sortIndex) AS firstIndex
           FROM series WHERE profileId = :profileId GROUP BY groupTitle ORDER BY firstIndex""",
    )
    fun observeGroups(profileId: String): Flow<List<GroupCount>>

    @Query("SELECT * FROM series WHERE profileId = :profileId AND groupTitle = :group ORDER BY sortIndex")
    fun observeByGroup(profileId: String, group: String): Flow<List<SeriesEntity>>

    @Query("SELECT * FROM series WHERE profileId = :profileId ORDER BY sortIndex")
    fun observeAll(profileId: String): Flow<List<SeriesEntity>>

    @Query(
        """SELECT s.* FROM series s INNER JOIN favorites f
           ON f.profileId = s.profileId AND f.itemKey = s.seriesKey AND f.kind = 'SERIES'
           WHERE s.profileId = :profileId ORDER BY f.addedAt DESC""",
    )
    fun observeFavorites(profileId: String): Flow<List<SeriesEntity>>

    @Query("SELECT * FROM series WHERE profileId = :profileId AND seriesKey = :key")
    fun observe(profileId: String, key: String): Flow<SeriesEntity?>

    @Query("SELECT * FROM series WHERE profileId = :profileId AND seriesKey = :key")
    suspend fun get(profileId: String, key: String): SeriesEntity?

    @Query("SELECT * FROM series WHERE profileId = :profileId AND name LIKE '%' || :query || '%' ORDER BY sortIndex LIMIT :limit")
    suspend fun search(profileId: String, query: String, limit: Int): List<SeriesEntity>

    @Query("SELECT * FROM episodes WHERE profileId = :profileId AND seriesKey = :seriesKey ORDER BY season, episode")
    fun observeEpisodes(profileId: String, seriesKey: String): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE profileId = :profileId AND seriesKey = :seriesKey ORDER BY season, episode")
    suspend fun getEpisodes(profileId: String, seriesKey: String): List<EpisodeEntity>

    @Query("SELECT COUNT(*) FROM series WHERE profileId = :profileId")
    fun observeCount(profileId: String): Flow<Int>

    @Query(
        """UPDATE series SET episodesLoaded = 1, plot = COALESCE(:plot, plot), rating = COALESCE(:rating, rating),
           genre = COALESCE(:genre, genre), year = COALESCE(:year, year) WHERE profileId = :profileId AND seriesKey = :key""",
    )
    fun markEpisodesLoaded(profileId: String, key: String, plot: String?, rating: String?, genre: String?, year: String?)

    @Query("DELETE FROM episodes WHERE profileId = :profileId AND seriesKey = :seriesKey")
    fun deleteEpisodes(profileId: String, seriesKey: String)
}

@Dao
interface EpgDao {
    @Insert
    fun insertAll(items: List<EpgProgramEntity>)

    @Query("DELETE FROM epg WHERE profileId = :profileId")
    fun deleteForProfile(profileId: String)

    @Query(
        """SELECT * FROM epg WHERE profileId = :profileId AND channelId IN (:channelIds)
           AND stop > :from AND start < :to ORDER BY channelId, start""",
    )
    suspend fun programs(profileId: String, channelIds: List<String>, from: Long, to: Long): List<EpgProgramEntity>

    @Query("SELECT * FROM epg WHERE profileId = :profileId AND channelId = :channelId AND stop > :from ORDER BY start LIMIT :limit")
    suspend fun upcoming(profileId: String, channelId: String, from: Long, limit: Int): List<EpgProgramEntity>

    @Query("SELECT COUNT(*) FROM epg WHERE profileId = :profileId")
    fun observeCount(profileId: String): Flow<Int>
}

@Dao
interface FavoriteDao {
    @Query("SELECT itemKey FROM favorites WHERE profileId = :profileId AND kind = :kind")
    fun observeKeys(profileId: String, kind: FavoriteKind): Flow<List<String>>

    @Query("SELECT * FROM favorites WHERE profileId = :profileId")
    suspend fun getAll(profileId: String): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(fav: FavoriteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(favs: List<FavoriteEntity>)

    @Query("DELETE FROM favorites WHERE profileId = :profileId AND kind = :kind AND itemKey = :key")
    suspend fun delete(profileId: String, kind: FavoriteKind, key: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE profileId = :profileId AND kind = :kind AND itemKey = :key)")
    fun observeIsFavorite(profileId: String, kind: FavoriteKind, key: String): Flow<Boolean>

    @Query("DELETE FROM favorites WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: String)
}

@Dao
interface ProgressDao {
    @Upsert
    suspend fun upsert(progress: ProgressEntity)

    @Upsert
    suspend fun upsertAll(progress: List<ProgressEntity>)

    @Query("SELECT * FROM progress WHERE profileId = :profileId AND itemKey = :key")
    suspend fun get(profileId: String, key: String): ProgressEntity?

    @Query("SELECT * FROM progress WHERE profileId = :profileId")
    suspend fun getAll(profileId: String): List<ProgressEntity>

    @Query("SELECT * FROM progress WHERE profileId = :profileId ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(profileId: String, limit: Int): Flow<List<ProgressEntity>>

    @Query("SELECT * FROM progress WHERE profileId = :profileId AND seriesKey = :seriesKey")
    fun observeForSeries(profileId: String, seriesKey: String): Flow<List<ProgressEntity>>

    @Query("DELETE FROM progress WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: String)
}

@Database(
    entities = [
        ProfileEntity::class,
        StreamEntity::class,
        SeriesEntity::class,
        EpisodeEntity::class,
        EpgProgramEntity::class,
        FavoriteEntity::class,
        ProgressEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profiles(): ProfileDao
    abstract fun streams(): StreamDao
    abstract fun series(): SeriesDao
    abstract fun epg(): EpgDao
    abstract fun favorites(): FavoriteDao
    abstract fun progress(): ProgressDao
}

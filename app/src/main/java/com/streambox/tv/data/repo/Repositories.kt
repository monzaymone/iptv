package com.streambox.tv.data.repo

import com.streambox.tv.data.db.AppDatabase
import com.streambox.tv.data.db.EpisodeEntity
import com.streambox.tv.data.db.FavoriteEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.ProgressEntity
import com.streambox.tv.data.db.SeriesEntity
import com.streambox.tv.data.db.SourceType
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.xtream.XtreamClient
import com.streambox.tv.data.xtream.int
import com.streambox.tv.data.xtream.obj
import com.streambox.tv.data.xtream.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/** Events emitted when user data that is synced to the cloud changes locally. */
sealed interface LocalChange {
    data class Profile(val profileId: String) : LocalChange
    data class ProfileDeleted(val profileId: String) : LocalChange
    data class Favorites(val profileId: String) : LocalChange
    data class Progress(val profileId: String, val itemKey: String) : LocalChange
}

class ProfileRepository(private val db: AppDatabase) {
    private val _changes = MutableSharedFlow<LocalChange>(extraBufferCapacity = 64)
    val changes: SharedFlow<LocalChange> = _changes

    val profiles: Flow<List<ProfileEntity>> = db.profiles().observeAll()

    fun observe(id: String): Flow<ProfileEntity?> = db.profiles().observe(id)
    suspend fun get(id: String): ProfileEntity? = db.profiles().get(id)
    suspend fun getAll(): List<ProfileEntity> = db.profiles().getAll()

    suspend fun save(
        existingId: String?,
        name: String,
        type: SourceType,
        url: String,
        username: String,
        password: String,
        epgUrl: String,
    ): ProfileEntity {
        val existing = existingId?.let { db.profiles().get(it) }
        val now = System.currentTimeMillis()
        val profile = (existing ?: ProfileEntity(id = UUID.randomUUID().toString(), name = name, type = type, url = url, createdAt = now))
            .copy(
                name = name.trim(),
                type = type,
                url = if (type == SourceType.XTREAM) XtreamClient.normalizeServer(url) else url.trim(),
                username = username.trim(),
                password = password,
                epgUrl = epgUrl.trim(),
                updatedAt = now,
            )
        db.profiles().upsert(profile)
        _changes.tryEmit(LocalChange.Profile(profile.id))
        return profile
    }

    /** Used by cloud sync to apply remote profiles without echoing a change event. */
    suspend fun upsertFromRemote(profile: ProfileEntity) = db.profiles().upsert(profile)

    suspend fun delete(id: String, fromRemote: Boolean = false) = withContext(Dispatchers.IO) {
        db.runInTransaction {
            db.streams().deleteForProfile(id)
            db.series().deleteSeriesForProfile(id)
            db.series().deleteEpisodesForProfile(id)
            db.epg().deleteForProfile(id)
        }
        db.favorites().deleteForProfile(id)
        db.progress().deleteForProfile(id)
        db.profiles().delete(id)
        if (!fromRemote) _changes.tryEmit(LocalChange.ProfileDeleted(id))
    }

    internal fun emit(change: LocalChange) {
        _changes.tryEmit(change)
    }
}

class FavoritesRepository(private val db: AppDatabase, private val profiles: ProfileRepository) {
    fun keys(profileId: String, kind: FavoriteKind): Flow<List<String>> = db.favorites().observeKeys(profileId, kind)
    fun isFavorite(profileId: String, kind: FavoriteKind, key: String): Flow<Boolean> =
        db.favorites().observeIsFavorite(profileId, kind, key)

    suspend fun toggle(profileId: String, kind: FavoriteKind, key: String): Boolean {
        val dao = db.favorites()
        val all = dao.getAll(profileId)
        val exists = all.any { it.kind == kind && it.itemKey == key }
        if (exists) dao.delete(profileId, kind, key) else dao.insert(FavoriteEntity(profileId, kind, key))
        profiles.emit(LocalChange.Favorites(profileId))
        return !exists
    }

    suspend fun getAll(profileId: String) = db.favorites().getAll(profileId)

    /** Replace local favorites with the remote set (cloud sync). */
    suspend fun replaceFromRemote(profileId: String, favorites: List<FavoriteEntity>) {
        db.favorites().deleteForProfile(profileId)
        db.favorites().insertAll(favorites)
    }
}

class ProgressRepository(private val db: AppDatabase, private val profiles: ProfileRepository) {
    fun recent(profileId: String, limit: Int = 30): Flow<List<ProgressEntity>> = db.progress().observeRecent(profileId, limit)
    fun forSeries(profileId: String, seriesKey: String) = db.progress().observeForSeries(profileId, seriesKey)
    suspend fun get(profileId: String, key: String) = db.progress().get(profileId, key)
    suspend fun getAll(profileId: String) = db.progress().getAll(profileId)

    suspend fun save(progress: ProgressEntity) {
        db.progress().upsert(progress)
        profiles.emit(LocalChange.Progress(progress.profileId, progress.itemKey))
    }

    /** Merge remote progress, keeping whichever entry is newer. */
    suspend fun mergeFromRemote(remote: List<ProgressEntity>) {
        if (remote.isEmpty()) return
        val pid = remote.first().profileId
        val local = db.progress().getAll(pid).associateBy { it.itemKey }
        val newer = remote.filter { r -> (local[r.itemKey]?.updatedAt ?: 0L) < r.updatedAt }
        if (newer.isNotEmpty()) db.progress().upsertAll(newer)
    }
}

/** Browsing queries plus lazy loading of Xtream series episodes / movie details. */
class LibraryRepository(private val db: AppDatabase, private val xtream: XtreamClient) {
    val streams get() = db.streams()
    val series get() = db.series()

    suspend fun ensureEpisodes(profile: ProfileEntity, show: SeriesEntity): Result<Unit> = withContext(Dispatchers.IO) {
        if (show.episodesLoaded || profile.type != SourceType.XTREAM) return@withContext Result.success(Unit)
        runCatching {
            val acc = profile.xtreamAccount
            val seriesId = show.seriesKey.removePrefix("xs")
            val info = xtream.seriesInfo(acc, seriesId)
            val meta = info.obj("info")
            val episodes = mutableListOf<EpisodeEntity>()
            fun addEpisode(o: JsonObject, seasonHint: Int?) {
                val id = o.str("id") ?: return
                val epInfo = o.obj("info")
                val season = o.int("season") ?: seasonHint ?: 1
                episodes += EpisodeEntity(
                    profileId = profile.id,
                    seriesKey = show.seriesKey,
                    episodeKey = "xe$id",
                    season = season,
                    episode = o.int("episode_num") ?: (episodes.size + 1),
                    title = o.str("title") ?: "Episode ${o.int("episode_num") ?: ""}",
                    url = XtreamClient.episodeUrl(acc, id, o.str("container_extension") ?: "mp4"),
                    cover = epInfo?.str("movie_image") ?: show.cover,
                    plot = epInfo?.str("plot"),
                    durationSecs = epInfo?.int("duration_secs") ?: 0,
                )
            }
            when (val eps = info["episodes"]) {
                is JsonObject -> eps.forEach { (season, list) ->
                    (list as? JsonArray)?.forEach { (it as? JsonObject)?.let { o -> addEpisode(o, season.toIntOrNull()) } }
                }
                is JsonArray -> eps.forEach { seasonList ->
                    when (seasonList) {
                        is JsonArray -> seasonList.forEach { (it as? JsonObject)?.let { o -> addEpisode(o, null) } }
                        is JsonObject -> addEpisode(seasonList, null)
                        else -> Unit
                    }
                }
                else -> Unit
            }
            db.runInTransaction {
                db.series().deleteEpisodes(profile.id, show.seriesKey)
                db.series().insertEpisodes(episodes)
                db.series().markEpisodesLoaded(
                    profile.id,
                    show.seriesKey,
                    plot = meta?.str("plot"),
                    rating = meta?.str("rating"),
                    genre = meta?.str("genre"),
                    year = meta?.str("releaseDate")?.take(4),
                )
            }
        }
    }

    suspend fun ensureMovieDetails(profile: ProfileEntity, movie: StreamEntity) {
        if (profile.type != SourceType.XTREAM || !movie.plot.isNullOrBlank()) return
        runCatching {
            val info = xtream.vodInfo(profile.xtreamAccount, movie.streamKey.removePrefix("xm")).obj("info") ?: return
            db.streams().updateDetails(
                profile.id,
                movie.streamKey,
                plot = info.str("plot") ?: info.str("description"),
                rating = info.str("rating") ?: movie.rating,
                year = info.str("releasedate")?.take(4) ?: info.str("year") ?: movie.year,
            )
        }
    }
}

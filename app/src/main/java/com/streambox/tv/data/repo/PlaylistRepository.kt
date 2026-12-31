package com.streambox.tv.data.repo

import android.content.Context
import android.net.Uri
import com.streambox.tv.data.db.AppDatabase
import com.streambox.tv.data.db.EpisodeEntity
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.SeriesEntity
import com.streambox.tv.data.db.SourceType
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.db.StreamKind
import com.streambox.tv.data.parser.EntryClassifier
import com.streambox.tv.data.parser.EntryKind
import com.streambox.tv.data.parser.M3uParser
import com.streambox.tv.data.parser.XmltvParser
import com.streambox.tv.data.xtream.XtreamAccount
import com.streambox.tv.data.xtream.XtreamClient
import com.streambox.tv.data.xtream.int
import com.streambox.tv.data.xtream.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream

sealed interface RefreshState {
    data object Idle : RefreshState
    data class Running(val profileId: String, val message: String, val count: Int = 0) : RefreshState
    data class Failed(val profileId: String, val message: String) : RefreshState
    data class Done(val profileId: String, val summary: String) : RefreshState
}

val ProfileEntity.xtreamAccount: XtreamAccount get() = XtreamAccount(url, username, password)

const val DEFAULT_USER_AGENT = "StreamBox/1.0 (Linux; Android TV)"

/** Downloads/parses a profile's source and atomically replaces its channels, movies and series. */
class PlaylistRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val http: OkHttpClient,
    private val xtream: XtreamClient,
    private val settings: SettingsStore,
) {
    private val _state = MutableStateFlow<RefreshState>(RefreshState.Idle)
    val state: StateFlow<RefreshState> = _state.asStateFlow()
    private val mutex = Mutex()

    suspend fun refresh(profile: ProfileEntity): Result<String> = mutex.withLock {
        withContext(Dispatchers.IO) {
            _state.value = RefreshState.Running(profile.id, "Connecting…")
            runCatching {
                when (profile.type) {
                    SourceType.M3U_URL, SourceType.M3U_FILE -> importM3u(profile)
                    SourceType.XTREAM -> importXtream(profile)
                }
            }.onSuccess {
                _state.value = RefreshState.Done(profile.id, it)
            }.onFailure {
                _state.value = RefreshState.Failed(profile.id, it.message ?: it.javaClass.simpleName)
            }
        }
    }

    fun clearState() {
        _state.value = RefreshState.Idle
    }

    private fun openSource(profile: ProfileEntity): InputStream {
        if (profile.type == SourceType.M3U_FILE) {
            return context.contentResolver.openInputStream(Uri.parse(profile.url))
                ?: throw IOException("Cannot open playlist file")
        }
        val request = Request.Builder().url(profile.url.trim()).header("User-Agent", DEFAULT_USER_AGENT).build()
        val response = http.newCall(request).execute()
        if (!response.isSuccessful) {
            response.close()
            throw IOException("Playlist download failed (HTTP ${response.code})")
        }
        return response.body?.byteStream() ?: throw IOException("Empty playlist")
    }

    private fun importM3u(profile: ProfileEntity): String {
        val pid = profile.id
        var live = 0
        var movies = 0
        var episodes = 0
        var header: Map<String, String> = emptyMap()

        openSource(profile).use { raw ->
            val input = XmltvParser.maybeGunzip(raw)
            db.runInTransaction {
                db.streams().deleteForProfile(pid)
                db.series().deleteSeriesForProfile(pid)
                db.series().deleteEpisodesForProfile(pid)

                val streamBatch = ArrayList<StreamEntity>(BATCH)
                val episodeBatch = ArrayList<EpisodeEntity>(BATCH)
                val seriesMap = LinkedHashMap<String, SeriesEntity>()
                val usedKeys = HashSet<String>()
                var index = 0

                fun uniqueKey(base: String): String {
                    var key = base
                    var n = 2
                    while (!usedKeys.add(key)) key = "$base#${n++}"
                    return key
                }

                header = M3uParser.parse(input) { e ->
                    index++
                    when (EntryClassifier.classify(e)) {
                        EntryKind.LIVE -> {
                            live++
                            streamBatch += StreamEntity(
                                profileId = pid,
                                streamKey = uniqueKey("L" + StableHash.of(e.groupTitle + "|" + e.displayName)),
                                kind = StreamKind.LIVE,
                                name = e.displayName,
                                groupTitle = e.groupTitle,
                                logo = e.logo,
                                url = e.url,
                                tvgId = e.tvgId,
                                number = e.chno ?: live,
                                sortIndex = index,
                                userAgent = e.userAgent,
                                referrer = e.referrer,
                                catchupDays = e.catchupDays,
                            )
                        }
                        EntryKind.MOVIE -> {
                            movies++
                            streamBatch += StreamEntity(
                                profileId = pid,
                                streamKey = uniqueKey("M" + StableHash.of(e.groupTitle + "|" + e.displayName)),
                                kind = StreamKind.MOVIE,
                                name = e.displayName,
                                groupTitle = e.groupTitle,
                                logo = e.logo,
                                url = e.url,
                                tvgId = null,
                                number = movies,
                                sortIndex = index,
                                userAgent = e.userAgent,
                                referrer = e.referrer,
                            )
                        }
                        EntryKind.EPISODE -> {
                            val info = EntryClassifier.episodeInfo(e.displayName)!!
                            val seriesKey = "S" + StableHash.of(e.groupTitle + "|" + info.showName.lowercase())
                            if (seriesKey !in seriesMap) {
                                seriesMap[seriesKey] = SeriesEntity(
                                    profileId = pid,
                                    seriesKey = seriesKey,
                                    name = info.showName,
                                    groupTitle = e.groupTitle,
                                    cover = e.logo,
                                    sortIndex = index,
                                    episodesLoaded = true,
                                )
                            }
                            episodes++
                            episodeBatch += EpisodeEntity(
                                profileId = pid,
                                seriesKey = seriesKey,
                                episodeKey = uniqueKey("E" + StableHash.of(seriesKey + "|" + info.season + "|" + info.episode + "|" + e.displayName)),
                                season = info.season,
                                episode = info.episode,
                                title = e.displayName,
                                url = e.url,
                                cover = e.logo,
                                userAgent = e.userAgent,
                                referrer = e.referrer,
                            )
                        }
                    }
                    if (streamBatch.size >= BATCH) {
                        db.streams().insertAll(streamBatch)
                        streamBatch.clear()
                    }
                    if (episodeBatch.size >= BATCH) {
                        db.series().insertEpisodes(episodeBatch)
                        episodeBatch.clear()
                    }
                    if (index % 500 == 0) {
                        _state.value = RefreshState.Running(pid, "Loading playlist…", index)
                    }
                }
                if (streamBatch.isNotEmpty()) db.streams().insertAll(streamBatch)
                if (episodeBatch.isNotEmpty()) db.series().insertEpisodes(episodeBatch)
                if (seriesMap.isNotEmpty()) db.series().insertSeries(seriesMap.values.toList())

                if (index == 0) throw IOException("The playlist is empty or not a valid M3U file")
                db.profiles().markRefreshed(pid, System.currentTimeMillis(), M3uParser.epgUrlFromHeader(header))
            }
        }
        return summary(live, movies, 0, episodes)
    }

    private suspend fun importXtream(profile: ProfileEntity): String {
        val pid = profile.id
        val acc = profile.xtreamAccount
        if (acc.password.isEmpty()) throw IOException("Enter the password for this playlist in Settings → Edit playlist")
        _state.value = RefreshState.Running(pid, "Signing in…")
        val auth = xtream.authenticate(acc)
        val preferred = settings.streamFormatNow()
        val liveExt = when {
            auth.allowedFormats.isEmpty() -> preferred.ext
            preferred.ext in auth.allowedFormats -> preferred.ext
            "ts" in auth.allowedFormats -> "ts"
            else -> auth.allowedFormats.first()
        }

        _state.value = RefreshState.Running(pid, "Loading live channels…")
        val liveCats = xtream.liveCategories(acc)
        val liveEntities = buildXtreamStreams(pid, StreamKind.LIVE, liveCats, xtream.liveStreams(acc)) { o, id ->
            XtreamClient.liveUrl(acc, id, liveExt)
        }

        _state.value = RefreshState.Running(pid, "Loading movies…", liveEntities.size)
        val vodCats = xtream.vodCategories(acc)
        val vodEntities = buildXtreamStreams(pid, StreamKind.MOVIE, vodCats, xtream.vodStreams(acc)) { o, id ->
            XtreamClient.movieUrl(acc, id, o.str("container_extension") ?: "mp4")
        }

        _state.value = RefreshState.Running(pid, "Loading series…", liveEntities.size + vodEntities.size)
        val seriesCats = xtream.seriesCategories(acc)
        val catOrder = seriesCats.withIndex().associate { it.value.first to it.index }
        val catNames = seriesCats.toMap()
        val seriesEntities = xtream.series(acc)
            .withIndex()
            .mapNotNull { (i, o) ->
                val id = o.str("series_id") ?: return@mapNotNull null
                val cat = o.str("category_id")
                Triple(catOrder[cat] ?: Int.MAX_VALUE, i, SeriesEntity(
                    profileId = pid,
                    seriesKey = "xs$id",
                    name = o.str("name") ?: "Series $id",
                    groupTitle = catNames[cat] ?: "Uncategorized",
                    cover = o.str("cover"),
                    plot = o.str("plot"),
                    rating = o.str("rating"),
                    year = o.str("releaseDate")?.take(4) ?: o.str("year"),
                    genre = o.str("genre"),
                    sortIndex = 0,
                ))
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .mapIndexed { idx, t -> t.third.copy(sortIndex = idx) }

        _state.value = RefreshState.Running(pid, "Saving…", liveEntities.size + vodEntities.size + seriesEntities.size)
        db.runInTransaction {
            db.streams().deleteForProfile(pid)
            db.series().deleteSeriesForProfile(pid)
            db.series().deleteEpisodesForProfile(pid)
            liveEntities.chunked(BATCH).forEach { db.streams().insertAll(it) }
            vodEntities.chunked(BATCH).forEach { db.streams().insertAll(it) }
            seriesEntities.chunked(BATCH).forEach { db.series().insertSeries(it) }
            db.profiles().markRefreshed(pid, System.currentTimeMillis(), XtreamClient.xmltvUrl(acc))
        }
        return summary(liveEntities.size, vodEntities.size, seriesEntities.size, 0)
    }

    private fun buildXtreamStreams(
        pid: String,
        kind: StreamKind,
        categories: List<Pair<String, String>>,
        items: List<kotlinx.serialization.json.JsonObject>,
        urlFor: (kotlinx.serialization.json.JsonObject, String) -> String,
    ): List<StreamEntity> {
        val catOrder = categories.withIndex().associate { it.value.first to it.index }
        val catNames = categories.toMap()
        return items.withIndex()
            .mapNotNull { (i, o) ->
                val id = o.str("stream_id") ?: return@mapNotNull null
                val cat = o.str("category_id")
                Triple(catOrder[cat] ?: Int.MAX_VALUE, i, o to id)
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .mapIndexed { idx, (_, _, pair) ->
                val (o, id) = pair
                StreamEntity(
                    profileId = pid,
                    streamKey = (if (kind == StreamKind.LIVE) "xl" else "xm") + id,
                    kind = kind,
                    name = o.str("name") ?: "Stream $id",
                    groupTitle = catNames[o.str("category_id")] ?: "Uncategorized",
                    logo = o.str("stream_icon"),
                    url = urlFor(o, id),
                    tvgId = o.str("epg_channel_id"),
                    number = if (kind == StreamKind.LIVE) (o.int("num") ?: (idx + 1)) else idx + 1,
                    sortIndex = idx,
                    rating = o.str("rating"),
                    year = o.str("year"),
                    catchupDays = if (o.int("tv_archive") == 1) (o.int("tv_archive_duration") ?: 0) else 0,
                )
            }
    }

    private fun summary(live: Int, movies: Int, series: Int, episodes: Int): String = buildList {
        add("$live channels")
        if (movies > 0) add("$movies movies")
        if (series > 0) add("$series series")
        if (episodes > 0) add("$episodes episodes")
    }.joinToString(" · ")

    private companion object {
        const val BATCH = 500
    }
}

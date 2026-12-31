package com.streambox.tv.data.repo

import android.util.Xml
import com.streambox.tv.data.db.AppDatabase
import com.streambox.tv.data.db.EpgProgramEntity
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.parser.XmltvParser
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

/** Downloads XMLTV, keeps only programmes for this profile's channels within a rolling window. */
class EpgRepository(
    private val db: AppDatabase,
    private val http: OkHttpClient,
) {
    private val _state = MutableStateFlow<RefreshState>(RefreshState.Idle)
    val state: StateFlow<RefreshState> = _state.asStateFlow()
    private val mutex = Mutex()

    fun isStale(profile: ProfileEntity): Boolean =
        profile.effectiveEpgUrl.isNotBlank() &&
            System.currentTimeMillis() - profile.lastEpgRefreshed > STALE_AFTER_MS

    suspend fun refresh(profile: ProfileEntity): Result<String> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val url = profile.effectiveEpgUrl
            if (url.isBlank()) {
                return@withContext Result.failure<String>(IOException("No EPG (XMLTV) URL configured for this playlist"))
                    .also { _state.value = RefreshState.Failed(profile.id, "No EPG URL configured") }
            }
            _state.value = RefreshState.Running(profile.id, "Downloading TV guide…")
            runCatching { import(profile, url) }
                .onSuccess { _state.value = RefreshState.Done(profile.id, it) }
                .onFailure { _state.value = RefreshState.Failed(profile.id, it.message ?: "EPG download failed") }
        }
    }

    private fun import(profile: ProfileEntity, url: String): String {
        val pid = profile.id
        val now = System.currentTimeMillis()
        val from = now - WINDOW_PAST_MS
        val to = now + WINDOW_FUTURE_MS
        val request = Request.Builder().url(url.trim()).header("User-Agent", DEFAULT_USER_AGENT).build()
        var programs = 0
        var matchedChannels = 0
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("EPG download failed (HTTP ${resp.code})")
            val body = resp.body ?: throw IOException("Empty EPG response")
            db.runInTransaction {
                db.epg().deleteForProfile(pid)
                val refs = db.streams().liveChannelRefs(pid)
                val wanted = HashSet<String>()
                refs.forEach { r -> r.tvgId?.takeIf { it.isNotBlank() }?.let { wanted += it.lowercase() } }
                // Channels without tvg-id get matched by normalized display name.
                val unmatched = refs.filter { it.tvgId.isNullOrBlank() }
                    .groupBy { NameNormalizer.normalize(it.name) }
                    .toMutableMap()
                val batch = ArrayList<EpgProgramEntity>(1000)

                XmltvParser(Xml.newPullParser()).parse(
                    input = body.byteStream(),
                    from = from,
                    to = to,
                    onChannel = { ch ->
                        if (unmatched.isEmpty()) return@parse
                        for (name in ch.displayNames + ch.id) {
                            val hits = unmatched.remove(NameNormalizer.normalize(name)) ?: continue
                            hits.forEach { db.streams().setTvgId(pid, it.streamKey, ch.id) }
                            wanted += ch.id.lowercase()
                        }
                    },
                    accept = { id -> id.lowercase() in wanted },
                    onProgram = { p ->
                        batch += EpgProgramEntity(
                            profileId = pid,
                            channelId = p.channelId.lowercase(),
                            start = p.start,
                            stop = p.stop,
                            title = p.title,
                            description = p.description,
                        )
                        programs++
                        if (batch.size >= 1000) {
                            db.epg().insertAll(batch)
                            batch.clear()
                            _state.value = RefreshState.Running(pid, "Loading TV guide…", programs)
                        }
                    },
                )
                if (batch.isNotEmpty()) db.epg().insertAll(batch)
                matchedChannels = wanted.size
                db.profiles().markEpgRefreshed(pid, System.currentTimeMillis())
            }
        }
        return "$programs programmes for $matchedChannels channels"
    }

    suspend fun programs(profileId: String, tvgIds: List<String>, from: Long, to: Long): List<EpgProgramEntity> {
        val ids = tvgIds.filter { it.isNotBlank() }.map { it.lowercase() }.distinct()
        if (ids.isEmpty()) return emptyList()
        return ids.chunked(500).flatMap { db.epg().programs(profileId, it, from, to) }
    }

    /** Map of lower-cased tvg-id → (current, next) programme. */
    suspend fun nowNext(profileId: String, tvgIds: List<String>): Map<String, Pair<EpgProgramEntity?, EpgProgramEntity?>> {
        val now = System.currentTimeMillis()
        val list = programs(profileId, tvgIds, now, now + 6 * 3_600_000L)
        return list.groupBy { it.channelId }.mapValues { (_, progs) ->
            val sorted = progs.sortedBy { it.start }
            val current = sorted.firstOrNull { it.start <= now && it.stop > now }
            val next = sorted.firstOrNull { it.start >= (current?.stop ?: now) && it !== current }
            current to next
        }
    }

    companion object {
        const val STALE_AFTER_MS = 12 * 3_600_000L
        const val WINDOW_PAST_MS = 3 * 3_600_000L
        const val WINDOW_FUTURE_MS = 4 * 24 * 3_600_000L
    }
}

package com.streambox.tv.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType { M3U_URL, M3U_FILE, XTREAM }

enum class StreamKind { LIVE, MOVIE }

enum class FavoriteKind { LIVE, MOVIE, SERIES }

enum class ProgressKind { MOVIE, EPISODE }

/**
 * A saved playlist source ("profile"). Each profile owns its own channels, EPG,
 * favorites and watch progress.
 */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: SourceType,
    /** M3U URL, content:// URI of a local M3U file, or Xtream server base URL. */
    val url: String,
    val username: String = "",
    /** Stored on-device only; never uploaded to the cloud. */
    val password: String = "",
    /** User supplied XMLTV URL. Empty means "auto-detect". */
    val epgUrl: String = "",
    /** XMLTV URL detected from the M3U header (url-tvg / x-tvg-url) or the Xtream server. */
    val detectedEpgUrl: String = "",
    val lastRefreshed: Long = 0,
    val lastEpgRefreshed: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val effectiveEpgUrl: String get() = epgUrl.ifBlank { detectedEpgUrl }
    val needsPassword: Boolean get() = type == SourceType.XTREAM && password.isEmpty()
}

@Entity(
    tableName = "streams",
    primaryKeys = ["profileId", "streamKey"],
    indices = [
        Index("profileId", "kind", "groupTitle"),
        Index("profileId", "kind", "sortIndex"),
    ],
)
data class StreamEntity(
    val profileId: String,
    val streamKey: String,
    val kind: StreamKind,
    val name: String,
    val groupTitle: String,
    val logo: String?,
    val url: String,
    val tvgId: String?,
    val number: Int,
    val sortIndex: Int,
    val userAgent: String? = null,
    val referrer: String? = null,
    val rating: String? = null,
    val plot: String? = null,
    val year: String? = null,
    val catchupDays: Int = 0,
)

@Entity(
    tableName = "series",
    primaryKeys = ["profileId", "seriesKey"],
    indices = [Index("profileId", "groupTitle"), Index("profileId", "sortIndex")],
)
data class SeriesEntity(
    val profileId: String,
    val seriesKey: String,
    val name: String,
    val groupTitle: String,
    val cover: String?,
    val plot: String? = null,
    val rating: String? = null,
    val year: String? = null,
    val genre: String? = null,
    val sortIndex: Int,
    /** True for M3U sources: episodes are imported up-front. Xtream episodes load lazily. */
    val episodesLoaded: Boolean = false,
)

@Entity(
    tableName = "episodes",
    primaryKeys = ["profileId", "episodeKey"],
    indices = [Index("profileId", "seriesKey")],
)
data class EpisodeEntity(
    val profileId: String,
    val seriesKey: String,
    val episodeKey: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val url: String,
    val cover: String? = null,
    val plot: String? = null,
    val durationSecs: Int = 0,
    val userAgent: String? = null,
    val referrer: String? = null,
)

@Entity(
    tableName = "epg",
    indices = [Index("profileId", "channelId", "start"), Index("profileId", "stop")],
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: String,
    /** Lower-cased XMLTV channel id (matches lower-cased tvg-id). */
    val channelId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val description: String?,
)

@Entity(tableName = "favorites", primaryKeys = ["profileId", "kind", "itemKey"])
data class FavoriteEntity(
    val profileId: String,
    val kind: FavoriteKind,
    val itemKey: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "progress",
    primaryKeys = ["profileId", "itemKey"],
    indices = [Index("profileId", "updatedAt")],
)
data class ProgressEntity(
    val profileId: String,
    val itemKey: String,
    val kind: ProgressKind,
    val title: String,
    val image: String?,
    val seriesKey: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val isFinished: Boolean get() = durationMs > 0 && positionMs > durationMs * 0.95
}

data class GroupCount(val name: String, val count: Int, val firstIndex: Int)

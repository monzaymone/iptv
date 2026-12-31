package com.streambox.tv.player

import com.streambox.tv.data.db.EpisodeEntity
import com.streambox.tv.data.db.SeriesEntity
import com.streambox.tv.data.db.StreamEntity
import com.streambox.tv.data.db.StreamKind

enum class PlayKind { LIVE, MOVIE, EPISODE }

data class PlayItem(
    val key: String,
    val kind: PlayKind,
    val title: String,
    val subtitle: String?,
    val url: String,
    val image: String?,
    val userAgent: String?,
    val referrer: String?,
    val tvgId: String? = null,
    val number: Int? = null,
    val seriesKey: String? = null,
)

fun StreamEntity.toPlayItem() = PlayItem(
    key = streamKey,
    kind = if (kind == StreamKind.LIVE) PlayKind.LIVE else PlayKind.MOVIE,
    title = name,
    subtitle = groupTitle,
    url = url,
    image = logo,
    userAgent = userAgent,
    referrer = referrer,
    tvgId = tvgId,
    number = if (kind == StreamKind.LIVE) number else null,
)

fun EpisodeEntity.toPlayItem(show: SeriesEntity) = PlayItem(
    key = episodeKey,
    kind = PlayKind.EPISODE,
    title = title,
    subtitle = "${show.name} · S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}",
    url = url,
    image = cover ?: show.cover,
    userAgent = userAgent,
    referrer = referrer,
    seriesKey = seriesKey,
)

/**
 * Holds the current play queue (e.g. the channel list of the selected group, or a season's episodes)
 * so the player can zap up/down or auto-play the next episode without passing large lists via navigation.
 */
class PlaybackSession {
    var profileId: String = ""
        private set
    var queue: List<PlayItem> = emptyList()
        private set
    var index: Int = 0

    fun start(profileId: String, queue: List<PlayItem>, index: Int) {
        this.profileId = profileId
        this.queue = queue
        this.index = index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    }

    val current: PlayItem? get() = queue.getOrNull(index)
}

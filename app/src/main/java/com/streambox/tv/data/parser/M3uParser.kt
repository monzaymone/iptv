package com.streambox.tv.data.parser

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class M3uEntry(
    val title: String,
    val url: String,
    val attributes: Map<String, String>,
    val group: String?,
    val userAgent: String?,
    val referrer: String?,
) {
    val tvgId: String? get() = attributes["tvg-id"]?.takeIf { it.isNotBlank() }
    val tvgName: String? get() = attributes["tvg-name"]?.takeIf { it.isNotBlank() }
    val logo: String? get() = attributes["tvg-logo"]?.takeIf { it.isNotBlank() } ?: attributes["logo"]?.takeIf { it.isNotBlank() }
    val groupTitle: String get() = attributes["group-title"]?.takeIf { it.isNotBlank() } ?: group ?: "Uncategorized"
    val chno: Int? get() = attributes["tvg-chno"]?.trim()?.toIntOrNull()
    val catchupDays: Int get() = attributes["catchup-days"]?.trim()?.toIntOrNull() ?: attributes["tvg-rec"]?.trim()?.toIntOrNull() ?: 0
    val displayName: String get() = title.ifBlank { tvgName ?: url.substringAfterLast('/') }
}

/**
 * Streaming M3U / M3U8 (extended M3U) parser. Handles:
 *  - `#EXTM3U url-tvg="..." x-tvg-url="..."` header attributes
 *  - `#EXTINF:-1 key="value" ...,Title` (titles may contain commas)
 *  - `#EXTGRP:`, `#EXTVLCOPT:http-user-agent=` / `http-referrer=`
 *  - Kodi style `url|User-Agent=...&Referer=...` header suffixes
 */
object M3uParser {
    private val attrRegex = Regex("""([A-Za-z0-9_\-]+)\s*=\s*"([^"]*)"""")

    /** Parses the playlist, invoking [onEntry] for each stream. Returns header attributes. */
    fun parse(input: InputStream, onEntry: (M3uEntry) -> Unit): Map<String, String> {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
        var header: Map<String, String> = emptyMap()
        var pendingTitle: String? = null
        var pendingAttrs: Map<String, String> = emptyMap()
        var pendingGroup: String? = null
        var pendingUa: String? = null
        var pendingRef: String? = null

        fun reset() {
            pendingTitle = null
            pendingAttrs = emptyMap()
            pendingGroup = null
            pendingUa = null
            pendingRef = null
        }

        var first = true
        while (true) {
            var line = reader.readLine() ?: break
            if (first) {
                line = line.removePrefix("\uFEFF")
                first = false
            }
            line = line.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    header = parseAttributes(line)
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val body = line.substringAfter(':', "")
                    val commaIdx = findTitleComma(body)
                    val attrPart = if (commaIdx >= 0) body.substring(0, commaIdx) else body
                    pendingTitle = if (commaIdx >= 0) body.substring(commaIdx + 1).trim() else ""
                    pendingAttrs = parseAttributes(attrPart)
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    pendingGroup = line.substringAfter(':').trim().takeIf { it.isNotEmpty() }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':')
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim()
                    when (key) {
                        "http-user-agent" -> pendingUa = value
                        "http-referrer", "http-referer" -> pendingRef = value
                    }
                }
                line.startsWith("#") -> Unit // Other directives/comments are ignored.
                else -> {
                    var url = line
                    var ua = pendingUa
                    var ref = pendingRef
                    val pipe = url.indexOf('|')
                    if (pipe > 0) {
                        val headers = url.substring(pipe + 1)
                        url = url.substring(0, pipe)
                        headers.split('&').forEach { kv ->
                            val k = kv.substringBefore('=').trim().lowercase()
                            val v = java.net.URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
                            when (k) {
                                "user-agent" -> ua = v
                                "referer", "referrer" -> ref = v
                            }
                        }
                    }
                    onEntry(
                        M3uEntry(
                            title = pendingTitle ?: "",
                            url = url,
                            attributes = pendingAttrs,
                            group = pendingGroup,
                            userAgent = ua,
                            referrer = ref,
                        ),
                    )
                    reset()
                }
            }
        }
        return header
    }

    fun parseAttributes(text: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        attrRegex.findAll(text).forEach { m -> result[m.groupValues[1].lowercase()] = m.groupValues[2].trim() }
        return result
    }

    /** Index of the first comma outside of double quotes, which separates attributes from the title. */
    private fun findTitleComma(body: String): Int {
        var inQuotes = false
        for (i in body.indices) {
            when (body[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) return i
            }
        }
        return -1
    }

    /** EPG URL advertised in the M3U header, if any (first URL when comma-separated). */
    fun epgUrlFromHeader(header: Map<String, String>): String =
        (header["url-tvg"] ?: header["x-tvg-url"] ?: header["tvg-url"] ?: "")
            .split(',').firstOrNull()?.trim().orEmpty()
}

enum class EntryKind { LIVE, MOVIE, EPISODE }

data class EpisodeInfo(val showName: String, val season: Int, val episode: Int)

object EntryClassifier {
    private val vodExtensions = setOf("mp4", "mkv", "avi", "mov", "wmv", "m4v", "flv", "webm", "mpg", "mpeg")
    private val episodeRegex = Regex("""^(.*?)[\s._\-]*[Ss](\d{1,2})[\s._\-]*[Ee](\d{1,3})\b.*$""")

    fun classify(entry: M3uEntry): EntryKind {
        val path = entry.url.substringBefore('?').lowercase()
        if ("/series/" in path) return if (episodeInfo(entry.displayName) != null) EntryKind.EPISODE else EntryKind.MOVIE
        if ("/movie/" in path) return EntryKind.MOVIE
        val ext = path.substringAfterLast('/').substringAfterLast('.', "")
        if (ext in vodExtensions) {
            return if (episodeInfo(entry.displayName) != null) EntryKind.EPISODE else EntryKind.MOVIE
        }
        return EntryKind.LIVE
    }

    fun episodeInfo(title: String): EpisodeInfo? {
        val m = episodeRegex.matchEntire(title.trim()) ?: return null
        val show = m.groupValues[1].trim().trimEnd('-', ':', '.', '|').trim()
        if (show.isEmpty()) return null
        return EpisodeInfo(show, m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }
}

package com.streambox.tv.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uParserTest {

    private val sample = """
        #EXTM3U url-tvg="http://epg.example.com/guide.xml.gz,http://backup/epg.xml" tvg-shift="0"
        #EXTINF:-1 tvg-id="bbc1.uk" tvg-name="BBC One" tvg-logo="http://logo/bbc1.png" group-title="UK News",BBC One HD
        http://example.com/live/user/pass/1001.ts
        #EXTINF:-1 tvg-id="" tvg-logo="http://logo/x.png" group-title="Movies, Action",Die Hard, Part 2 (1990)
        http://example.com/movie/user/pass/2002.mkv
        #EXTINF:-1 group-title="Series",Breaking Bad S01 E03
        http://example.com/series/user/pass/3003.mp4
        #EXTINF:-1,Plain Channel
        #EXTGRP:Misc
        #EXTVLCOPT:http-user-agent=VLC/3.0
        #EXTVLCOPT:http-referrer=http://ref.example.com
        http://example.com/plain.m3u8
        #EXTINF:-1 tvg-chno="42" group-title="Sports",Sky Sports
        http://example.com/sky.m3u8|User-Agent=Kodi%2F20&Referer=http://kodi.ref
    """.trimIndent()

    @Test
    fun parsesHeaderAndEntries() {
        val entries = mutableListOf<M3uEntry>()
        val header = M3uParser.parse(sample.byteInputStream()) { entries += it }

        assertEquals("http://epg.example.com/guide.xml.gz", M3uParser.epgUrlFromHeader(header))
        assertEquals(5, entries.size)

        val bbc = entries[0]
        assertEquals("BBC One HD", bbc.displayName)
        assertEquals("bbc1.uk", bbc.tvgId)
        assertEquals("UK News", bbc.groupTitle)
        assertEquals("http://logo/bbc1.png", bbc.logo)
        assertEquals(EntryKind.LIVE, EntryClassifier.classify(bbc))

        val movie = entries[1]
        assertEquals("Die Hard, Part 2 (1990)", movie.displayName)
        assertEquals("Movies, Action", movie.groupTitle)
        assertNull(movie.tvgId)
        assertEquals(EntryKind.MOVIE, EntryClassifier.classify(movie))

        val episode = entries[2]
        assertEquals(EntryKind.EPISODE, EntryClassifier.classify(episode))
        val info = EntryClassifier.episodeInfo(episode.displayName)!!
        assertEquals("Breaking Bad", info.showName)
        assertEquals(1, info.season)
        assertEquals(3, info.episode)

        val plain = entries[3]
        assertEquals("Misc", plain.groupTitle)
        assertEquals("VLC/3.0", plain.userAgent)
        assertEquals("http://ref.example.com", plain.referrer)
        assertEquals(EntryKind.LIVE, EntryClassifier.classify(plain))

        val sky = entries[4]
        assertEquals("http://example.com/sky.m3u8", sky.url)
        assertEquals("Kodi/20", sky.userAgent)
        assertEquals("http://kodi.ref", sky.referrer)
        assertEquals(42, sky.chno)
    }

    @Test
    fun handlesBomAndMissingExtinf() {
        val entries = mutableListOf<M3uEntry>()
        M3uParser.parse("\uFEFF#EXTM3U\r\nhttp://a/stream1.ts\r\n".byteInputStream()) { entries += it }
        assertEquals(1, entries.size)
        assertEquals("stream1.ts", entries[0].displayName)
        assertEquals("Uncategorized", entries[0].groupTitle)
    }

    @Test
    fun episodeRegexVariants() {
        assertEquals(EpisodeInfo("The Office", 2, 10), EntryClassifier.episodeInfo("The Office - S02E10"))
        assertEquals(EpisodeInfo("Lost", 1, 1), EntryClassifier.episodeInfo("Lost.S01.E01.720p"))
        assertNull(EntryClassifier.episodeInfo("Some Movie 2020"))
    }
}

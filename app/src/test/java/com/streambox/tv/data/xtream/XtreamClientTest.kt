package com.streambox.tv.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XtreamClientTest {
    @Test
    fun normalizesServerUrls() {
        assertEquals("http://host:8080", XtreamClient.normalizeServer("host:8080"))
        assertEquals("http://host:8080", XtreamClient.normalizeServer(" http://host:8080/ "))
        assertEquals("https://host", XtreamClient.normalizeServer("https://host/player_api.php?username=a&password=b"))
        assertEquals("http://host:80", XtreamClient.normalizeServer("http://host:80/get.php?username=a"))
    }

    @Test
    fun detectsCredentialsInM3uUrl() {
        val acc = XtreamClient.fromM3uUrl("http://host:8080/get.php?username=bob&password=secret&type=m3u_plus&output=ts")!!
        assertEquals("http://host:8080", acc.server)
        assertEquals("bob", acc.username)
        assertEquals("secret", acc.password)
        assertNull(XtreamClient.fromM3uUrl("http://host/playlist.m3u"))
    }

    @Test
    fun buildsStreamUrls() {
        val acc = XtreamAccount("host:8080", "u", "p")
        assertEquals("http://host:8080/live/u/p/12.ts", XtreamClient.liveUrl(acc, "12", "ts"))
        assertEquals("http://host:8080/movie/u/p/34.mkv", XtreamClient.movieUrl(acc, "34", "mkv"))
        assertEquals("http://host:8080/series/u/p/56.mp4", XtreamClient.episodeUrl(acc, "56", "mp4"))
    }
}

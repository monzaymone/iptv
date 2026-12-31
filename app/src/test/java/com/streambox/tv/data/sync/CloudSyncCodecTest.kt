package com.streambox.tv.data.sync

import com.streambox.tv.data.db.FavoriteEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.ProgressEntity
import com.streambox.tv.data.db.ProgressKind
import com.streambox.tv.data.db.SourceType
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncCodecTest {

    @Test
    fun profileToFieldsExcludesPasswordAndSkipsLocalFiles() {
        val xtream = ProfileEntity(
            id = "p1",
            name = "Living Room",
            type = SourceType.XTREAM,
            url = "http://panel.example.com:8080/player_api.php?username=bob&password=secret",
            username = "bob",
            password = "super-secret-password",
            epgUrl = "http://panel.example.com/xmltv.php",
            createdAt = 1000L,
            updatedAt = 2000L,
        )
        val fields = CloudSyncCodec.profileToFields("uid123", xtream)
        assertNotNull(fields)
        fields!!
        assertFalse("password field must never be serialized", "password" in fields)
        assertFalse("serialized json must never contain password value", fields.toString().contains("super-secret-password"))
        assertEquals("http://panel.example.com:8080/player_api.php", fields["url"]!!.toString().let {
            fields["url"]!!.let { el -> (el as kotlinx.serialization.json.JsonObject)["stringValue"]!!.jsonPrimitive.content }
        })
        assertEquals("uid123", (fields["ownerId"] as kotlinx.serialization.json.JsonObject)["stringValue"]!!.jsonPrimitive.content)

        val localFile = xtream.copy(type = SourceType.M3U_FILE, url = "content://downloads/list.m3u")
        assertNull(CloudSyncCodec.profileToFields("uid123", localFile))
    }

    @Test
    fun remoteProfileMergePreservesLocalPasswordAndTimestamps() {
        val local = ProfileEntity(
            id = "p1",
            name = "Old Name",
            type = SourceType.XTREAM,
            url = "http://panel.example.com:8080",
            username = "bob",
            password = "kept-on-device",
            epgUrl = "",
            detectedEpgUrl = "http://detected/epg.xml",
            lastRefreshed = 5555L,
            lastEpgRefreshed = 6666L,
            createdAt = 1000L,
            updatedAt = 2000L,
        )
        val remoteFields = CloudSyncCodec.profileToFields(
            "uid123",
            local.copy(name = "New Name", password = "", updatedAt = 3000L),
        )!!
        val merged = CloudSyncCodec.profileFromFields(remoteFields, local)!!
        assertEquals("New Name", merged.name)
        assertEquals("kept-on-device", merged.password)
        assertEquals("http://detected/epg.xml", merged.detectedEpgUrl)
        assertEquals(5555L, merged.lastRefreshed)
        assertEquals(6666L, merged.lastEpgRefreshed)
        assertEquals(3000L, merged.updatedAt)
    }

    @Test
    fun favoriteRoundTripAndDeterministicId() {
        val fav = FavoriteEntity("p1", FavoriteKind.LIVE, "xl101", addedAt = 42L)
        val fields = CloudSyncCodec.favoriteToFields("uid123", fav)
        val decoded = CloudSyncCodec.favoriteFromFields(fields)!!
        assertEquals(fav, decoded)
        assertEquals(
            CloudSyncCodec.favoriteDocId("p1", FavoriteKind.LIVE, "xl101"),
            CloudSyncCodec.favoriteDocId("p1", FavoriteKind.LIVE, "xl101"),
        )
    }

    @Test
    fun progressMergeKeepsNewerUpdatedAt() {
        val localOlder = ProgressEntity("p1", "m1", ProgressKind.MOVIE, "Movie 1", "https://img/1.jpg", null, 1000L, 10000L, updatedAt = 100L)
        val localNewer = ProgressEntity("p1", "m2", ProgressKind.MOVIE, "Movie 2", null, null, 5000L, 10000L, updatedAt = 500L)
        val remoteNewer = localOlder.copy(positionMs = 4000L, updatedAt = 300L)
        val remoteOlder = localNewer.copy(positionMs = 2000L, updatedAt = 200L)

        val (toSaveLocal, toPushRemote) = CloudSyncCodec.mergeProgress(
            local = listOf(localOlder, localNewer),
            remote = listOf(remoteNewer, remoteOlder),
        )
        assertEquals(listOf(remoteNewer), toSaveLocal)
        assertEquals(listOf(localNewer), toPushRemote)

        val encoded = CloudSyncCodec.progressToFields("uid123", localOlder.copy(image = "content://local/poster.jpg"))
        val decoded = CloudSyncCodec.progressFromFields(encoded)!!
        assertNull("non-HTTP image URI should be stripped when syncing", decoded.image)
        assertTrue(decoded.positionMs <= decoded.durationMs)
    }
}

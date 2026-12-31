package com.streambox.tv.data.xtream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

data class XtreamAccount(val server: String, val username: String, val password: String)

data class XtreamAuthInfo(
    val status: String?,
    val expiresAt: Long?,
    val maxConnections: Int?,
    val activeConnections: Int?,
    val allowedFormats: List<String>,
)

class XtreamException(message: String) : IOException(message)

/** Minimal Xtream Codes `player_api.php` client. Field types vary between panels, so JSON is read leniently. */
class XtreamClient(private val http: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun authenticate(acc: XtreamAccount): XtreamAuthInfo {
        val root = get(acc, null) as? JsonObject ?: throw XtreamException("Unexpected server response")
        val user = root["user_info"] as? JsonObject ?: throw XtreamException("Invalid server response (no user_info)")
        val auth = user.str("auth")
        if (auth == "0") throw XtreamException("Login failed: wrong username or password")
        val status = user.str("status")
        if (status != null && !status.equals("Active", ignoreCase = true)) {
            throw XtreamException("Account status: $status")
        }
        val formats = (user["allowed_output_formats"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        return XtreamAuthInfo(
            status = status,
            expiresAt = user.long("exp_date")?.times(1000),
            maxConnections = user.int("max_connections"),
            activeConnections = user.int("active_cons"),
            allowedFormats = formats,
        )
    }

    suspend fun liveCategories(acc: XtreamAccount) = categories(acc, "get_live_categories")
    suspend fun vodCategories(acc: XtreamAccount) = categories(acc, "get_vod_categories")
    suspend fun seriesCategories(acc: XtreamAccount) = categories(acc, "get_series_categories")

    suspend fun liveStreams(acc: XtreamAccount) = list(acc, "get_live_streams")
    suspend fun vodStreams(acc: XtreamAccount) = list(acc, "get_vod_streams")
    suspend fun series(acc: XtreamAccount) = list(acc, "get_series")

    suspend fun seriesInfo(acc: XtreamAccount, seriesId: String): JsonObject =
        get(acc, "get_series_info", "series_id" to seriesId) as? JsonObject ?: JsonObject(emptyMap())

    suspend fun vodInfo(acc: XtreamAccount, vodId: String): JsonObject =
        get(acc, "get_vod_info", "vod_id" to vodId) as? JsonObject ?: JsonObject(emptyMap())

    /** Returns ordered list of (categoryId, name). */
    private suspend fun categories(acc: XtreamAccount, action: String): List<Pair<String, String>> =
        (get(acc, action) as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("category_id") ?: return@mapNotNull null
            id to (o.str("category_name") ?: "Uncategorized")
        }

    private suspend fun list(acc: XtreamAccount, action: String): List<JsonObject> =
        (get(acc, action) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private suspend fun get(acc: XtreamAccount, action: String?, vararg params: Pair<String, String>): JsonElement =
        withContext(Dispatchers.IO) {
            val base = normalizeServer(acc.server).toHttpUrlOrNull() ?: throw XtreamException("Invalid server URL")
            val url: HttpUrl = base.newBuilder()
                .addPathSegment("player_api.php")
                .addQueryParameter("username", acc.username)
                .addQueryParameter("password", acc.password)
                .apply {
                    if (action != null) addQueryParameter("action", action)
                    params.forEach { (k, v) -> addQueryParameter(k, v) }
                }
                .build()
            http.newCall(
                Request.Builder()
                    .url(url)
                    .header("User-Agent", "StreamBox/1.0 (Linux; Android TV)")
                    .build(),
            ).execute().use { resp ->
                if (!resp.isSuccessful) throw XtreamException("Server error ${resp.code}")
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext JsonArray(emptyList())
                try {
                    json.parseToJsonElement(body)
                } catch (e: Exception) {
                    throw XtreamException("Server did not return valid data")
                }
            }
        }

    companion object {
        /** Accepts things like `host:8080`, `http://host:8080/`, or a pasted `.../player_api.php?...` / `get.php?...` URL. */
        fun normalizeServer(input: String): String {
            var s = input.trim()
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            s = s.substringBefore('?')
            for (suffix in listOf("/player_api.php", "/get.php", "/xmltv.php", "/panel_api.php")) {
                if (s.endsWith(suffix, true)) s = s.dropLast(suffix.length)
            }
            return s.trimEnd('/')
        }

        /** Detects Xtream credentials inside an M3U `get.php?username=..&password=..` URL. */
        fun fromM3uUrl(url: String): XtreamAccount? {
            val parsed = url.trim().toHttpUrlOrNull() ?: return null
            if (!parsed.encodedPath.endsWith("get.php")) return null
            val user = parsed.queryParameter("username") ?: return null
            val pass = parsed.queryParameter("password") ?: return null
            val server = parsed.newBuilder().encodedPath("/").query(null).build().toString().trimEnd('/')
            return XtreamAccount(server, user, pass)
        }

        fun liveUrl(acc: XtreamAccount, streamId: String, ext: String) =
            "${normalizeServer(acc.server)}/live/${acc.username}/${acc.password}/$streamId.$ext"

        fun movieUrl(acc: XtreamAccount, streamId: String, ext: String) =
            "${normalizeServer(acc.server)}/movie/${acc.username}/${acc.password}/$streamId.$ext"

        fun episodeUrl(acc: XtreamAccount, episodeId: String, ext: String) =
            "${normalizeServer(acc.server)}/series/${acc.username}/${acc.password}/$episodeId.$ext"

        fun xmltvUrl(acc: XtreamAccount) =
            "${normalizeServer(acc.server)}/xmltv.php?username=${acc.username}&password=${acc.password}"
    }
}

fun JsonObject.str(key: String): String? {
    val v = this[key] ?: return null
    if (v is JsonNull) return null
    val p = v as? JsonPrimitive ?: return null
    return p.content.trim().takeIf { it.isNotEmpty() && it != "null" }
}

fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()

fun JsonObject.long(key: String): Long? = str(key)?.toDoubleOrNull()?.toLong()

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

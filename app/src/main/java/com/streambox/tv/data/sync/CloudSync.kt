package com.streambox.tv.data.sync

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.streambox.tv.BuildConfig
import com.streambox.tv.data.db.FavoriteEntity
import com.streambox.tv.data.db.FavoriteKind
import com.streambox.tv.data.db.ProfileEntity
import com.streambox.tv.data.db.ProgressEntity
import com.streambox.tv.data.db.ProgressKind
import com.streambox.tv.data.db.SourceType
import com.streambox.tv.data.repo.FavoritesRepository
import com.streambox.tv.data.repo.LocalChange
import com.streambox.tv.data.repo.ProfileRepository
import com.streambox.tv.data.repo.ProgressRepository
import com.streambox.tv.data.repo.StableHash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

private val Context.cloudDataStore by preferencesDataStore(name = "cloud_auth")

data class CloudAccount(
    val uid: String,
    val email: String,
    val displayName: String,
    val lastSyncAt: Long,
)

data class PairingSession(
    val code: String,
    val deviceSecret: String,
    val expiresInSec: Int,
)

sealed interface PairingPollResult {
    data object Pending : PairingPollResult
    data object Expired : PairingPollResult
    data class Approved(val account: CloudAccount) : PairingPollResult
    data class Failed(val message: String) : PairingPollResult
}

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Syncing : SyncStatus
    data class Synced(val timestamp: Long) : SyncStatus
    data class Error(val message: String) : SyncStatus
}

class CloudAuthStore(
    private val context: Context,
    private val http: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val tokenMutex = Mutex()

    private val kUid = stringPreferencesKey("uid")
    private val kEmail = stringPreferencesKey("email")
    private val kDisplayName = stringPreferencesKey("display_name")
    private val kRefreshToken = stringPreferencesKey("refresh_token")
    private val kIdToken = stringPreferencesKey("id_token")
    private val kIdTokenExpiresAt = longPreferencesKey("id_token_expires_at")
    private val kLastSyncAt = longPreferencesKey("last_sync_at")

    val isConfigured: Boolean
        get() = BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
            BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.COMPANION_URL.isNotBlank()

    val account: Flow<CloudAccount?> = context.cloudDataStore.data.map { prefs ->
        val uid = prefs[kUid]?.takeIf { it.isNotBlank() } ?: return@map null
        CloudAccount(
            uid = uid,
            email = prefs[kEmail].orEmpty(),
            displayName = prefs[kDisplayName].orEmpty(),
            lastSyncAt = prefs[kLastSyncAt] ?: 0L,
        )
    }

    suspend fun currentAccount(): CloudAccount? = account.first()

    suspend fun markSynced(timestamp: Long) {
        context.cloudDataStore.edit { it[kLastSyncAt] = timestamp }
    }

    suspend fun startPairing(): Result<PairingSession> = withContext(Dispatchers.IO) {
        if (BuildConfig.COMPANION_URL.isBlank()) {
            return@withContext Result.failure(IOException("Cloud pairing server is not configured."))
        }
        runCatching {
            val req = Request.Builder()
                .url("${BuildConfig.COMPANION_URL.trimEnd('/')}/api/pair/start")
                .post("{}".toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Pairing server error (${resp.code})")
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                PairingSession(
                    code = obj["code"]!!.jsonPrimitive.content,
                    deviceSecret = obj["deviceSecret"]!!.jsonPrimitive.content,
                    expiresInSec = obj["expiresInSec"]?.jsonPrimitive?.content?.toIntOrNull() ?: 600,
                )
            }
        }
    }

    suspend fun pollPairing(session: PairingSession): PairingPollResult = withContext(Dispatchers.IO) {
        try {
            val body = buildJsonObject {
                put("code", session.code)
                put("deviceSecret", session.deviceSecret)
            }.toString()
            val req = Request.Builder()
                .url("${BuildConfig.COMPANION_URL.trimEnd('/')}/api/pair/poll")
                .post(body.toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 403) {
                    return@withContext PairingPollResult.Failed("Pairing error (${resp.code})")
                }
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                when (obj["status"]?.jsonPrimitive?.contentOrNull) {
                    "pending" -> PairingPollResult.Pending
                    "expired" -> PairingPollResult.Expired
                    "approved" -> {
                        val uid = obj["uid"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val email = obj["email"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val idToken = obj["idToken"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val refreshToken = obj["refreshToken"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (uid.isBlank() || idToken.isBlank() || refreshToken.isBlank()) {
                            return@withContext PairingPollResult.Failed("Incomplete sign-in response")
                        }
                        val expiresAt = System.currentTimeMillis() + 50 * 60_000L
                        context.cloudDataStore.edit { p ->
                            p[kUid] = uid
                            p[kEmail] = email
                            p[kDisplayName] = displayName
                            p[kIdToken] = idToken
                            p[kRefreshToken] = refreshToken
                            p[kIdTokenExpiresAt] = expiresAt
                        }
                        PairingPollResult.Approved(CloudAccount(uid, email, displayName, 0L))
                    }
                    else -> PairingPollResult.Failed("Unexpected pairing status")
                }
            }
        } catch (e: Exception) {
            PairingPollResult.Failed(e.message ?: "Network error while waiting for sign-in")
        }
    }

    /** Returns a valid Firebase ID token, refreshing via Secure Token API when needed. */
    suspend fun validIdToken(): String? = tokenMutex.withLock {
        val prefs = context.cloudDataStore.data.first()
        val uid = prefs[kUid]?.takeIf { it.isNotBlank() } ?: return@withLock null
        val cached = prefs[kIdToken]
        val expiresAt = prefs[kIdTokenExpiresAt] ?: 0L
        if (!cached.isNullOrBlank() && System.currentTimeMillis() < expiresAt - 120_000L) {
            return@withLock cached
        }
        val refreshToken = prefs[kRefreshToken]?.takeIf { it.isNotBlank() } ?: return@withLock null
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .build()
            val req = Request.Builder()
                .url("https://securetoken.googleapis.com/v1/token?key=${BuildConfig.FIREBASE_API_KEY}")
                .post(form)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 400 && (text.contains("INVALID_REFRESH_TOKEN") || text.contains("TOKEN_EXPIRED"))) {
                        signOut()
                    }
                    throw IOException("Session expired. Please sign in again.")
                }
                val obj = json.parseToJsonElement(text).jsonObject
                val newId = obj["id_token"]?.jsonPrimitive?.contentOrNull
                    ?: throw IOException("Missing refreshed ID token")
                val newRefresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken
                val expiresInSec = obj["expires_in"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 3600L
                context.cloudDataStore.edit { p ->
                    p[kUid] = uid
                    p[kIdToken] = newId
                    p[kRefreshToken] = newRefresh
                    p[kIdTokenExpiresAt] = System.currentTimeMillis() + expiresInSec * 1000L
                }
                newId
            }
        }
    }

    suspend fun signOut() {
        context.cloudDataStore.edit { it.clear() }
    }
}

/**
 * Pure codec helpers for converting between Room entities and Firestore REST fields.
 * Separated for JVM unit testing and to guarantee Xtream passwords are never serialized.
 */
object CloudSyncCodec {
    private const val MAX_DURATION_MS = 864_000_000L
    private val httpRegex = Regex("^[hH][tT][tT][pP][sS]?://[^\\s/@?#]+[^\\s]*$")

    fun favoriteDocId(profileId: String, kind: FavoriteKind, itemKey: String): String =
        "${profileId}_${kind.name}_${StableHash.of(itemKey)}"

    fun progressDocId(profileId: String, itemKey: String): String =
        "${profileId}_${StableHash.of(itemKey)}"

    private fun isValidHttpUrl(url: String): Boolean = url.length in 1..2048 && httpRegex.matches(url)

    private fun sanitizeUrl(url: String): String = if (isValidHttpUrl(url)) url else ""

    fun encodeString(v: String): JsonObject = buildJsonObject { put("stringValue", v) }
    fun encodeInt(v: Long): JsonObject = buildJsonObject { put("integerValue", v.toString()) }

    fun JsonObject.fsString(key: String): String? =
        (this[key] as? JsonObject)?.get("stringValue")?.jsonPrimitive?.contentOrNull

    fun JsonObject.fsLong(key: String): Long? =
        (this[key] as? JsonObject)?.get("integerValue")?.jsonPrimitive?.contentOrNull?.toLongOrNull()

    /**
     * Converts a local profile to Firestore fields.
     * Returns null for local-only M3U_FILE profiles or invalid URLs.
     * SECURITY: Never includes `password`.
     */
    fun profileToFields(uid: String, profile: ProfileEntity): JsonObject? {
        if (profile.type == SourceType.M3U_FILE) return null
        val cleanUrl = if (profile.type == SourceType.XTREAM) {
            profile.url.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        } else {
            profile.url.trim()
        }
        if (!isValidHttpUrl(cleanUrl)) return null
        val safeName = profile.name.trim().ifEmpty { "Playlist" }.take(120)
        val safeUser = if (profile.type == SourceType.XTREAM) profile.username.take(200) else ""
        val safeEpg = sanitizeUrl(profile.epgUrl.trim())
        val created = profile.createdAt.coerceAtLeast(0L)
        val updated = profile.updatedAt.coerceAtLeast(created)
        return buildJsonObject {
            put("ownerId", encodeString(uid))
            put("id", encodeString(profile.id.take(128)))
            put("name", encodeString(safeName))
            put("type", encodeString(profile.type.name))
            put("url", encodeString(cleanUrl.take(2048)))
            put("username", encodeString(safeUser))
            put("epgUrl", encodeString(safeEpg))
            put("createdAt", encodeInt(created))
            put("updatedAt", encodeInt(updated))
        }
    }

    /** Decodes a Firestore profile document, preserving local password and refresh timestamps. */
    fun profileFromFields(fields: JsonObject, existingLocal: ProfileEntity?): ProfileEntity? {
        val id = fields.fsString("id")?.takeIf { it.isNotBlank() } ?: return null
        val name = fields.fsString("name")?.takeIf { it.isNotBlank() } ?: return null
        val typeStr = fields.fsString("type") ?: return null
        val type = when (typeStr) {
            SourceType.M3U_URL.name -> SourceType.M3U_URL
            SourceType.XTREAM.name -> SourceType.XTREAM
            else -> return null
        }
        val url = fields.fsString("url")?.takeIf { it.isNotBlank() } ?: return null
        val username = fields.fsString("username").orEmpty()
        val epgUrl = fields.fsString("epgUrl").orEmpty()
        val createdAt = fields.fsLong("createdAt") ?: 0L
        val updatedAt = fields.fsLong("updatedAt") ?: createdAt
        return ProfileEntity(
            id = id,
            name = name,
            type = type,
            url = url,
            username = username,
            password = existingLocal?.password.orEmpty(),
            epgUrl = epgUrl,
            detectedEpgUrl = existingLocal?.detectedEpgUrl.orEmpty(),
            lastRefreshed = existingLocal?.lastRefreshed ?: 0L,
            lastEpgRefreshed = existingLocal?.lastEpgRefreshed ?: 0L,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    fun favoriteToFields(uid: String, fav: FavoriteEntity): JsonObject = buildJsonObject {
        put("ownerId", encodeString(uid))
        put("profileId", encodeString(fav.profileId.take(128)))
        put("kind", encodeString(fav.kind.name))
        put("itemKey", encodeString(fav.itemKey.take(200)))
        put("addedAt", encodeInt(fav.addedAt.coerceAtLeast(0L)))
    }

    fun favoriteFromFields(fields: JsonObject): FavoriteEntity? {
        val profileId = fields.fsString("profileId")?.takeIf { it.isNotBlank() } ?: return null
        val kindStr = fields.fsString("kind") ?: return null
        val kind = runCatching { FavoriteKind.valueOf(kindStr) }.getOrNull() ?: return null
        val itemKey = fields.fsString("itemKey")?.takeIf { it.isNotBlank() } ?: return null
        val addedAt = fields.fsLong("addedAt") ?: 0L
        return FavoriteEntity(profileId = profileId, kind = kind, itemKey = itemKey, addedAt = addedAt)
    }

    fun progressToFields(uid: String, prog: ProgressEntity): JsonObject {
        val dur = prog.durationMs.coerceIn(0L, MAX_DURATION_MS)
        val pos = prog.positionMs.coerceIn(0L, if (dur > 0L) dur else MAX_DURATION_MS)
        return buildJsonObject {
            put("ownerId", encodeString(uid))
            put("profileId", encodeString(prog.profileId.take(128)))
            put("itemKey", encodeString(prog.itemKey.take(200)))
            put("kind", encodeString(prog.kind.name))
            put("title", encodeString(prog.title.trim().ifEmpty { "Untitled" }.take(300)))
            put("image", encodeString(sanitizeUrl(prog.image.orEmpty().trim())))
            put("seriesKey", encodeString(if (prog.kind == ProgressKind.EPISODE) prog.seriesKey.orEmpty().take(200) else ""))
            put("positionMs", encodeInt(pos))
            put("durationMs", encodeInt(dur))
            put("updatedAt", encodeInt(prog.updatedAt.coerceAtLeast(0L)))
        }
    }

    fun progressFromFields(fields: JsonObject): ProgressEntity? {
        val profileId = fields.fsString("profileId")?.takeIf { it.isNotBlank() } ?: return null
        val itemKey = fields.fsString("itemKey")?.takeIf { it.isNotBlank() } ?: return null
        val kindStr = fields.fsString("kind") ?: return null
        val kind = runCatching { ProgressKind.valueOf(kindStr) }.getOrNull() ?: return null
        val title = fields.fsString("title")?.takeIf { it.isNotBlank() } ?: return null
        val image = fields.fsString("image")?.takeIf { it.isNotBlank() }
        val seriesKey = fields.fsString("seriesKey")?.takeIf { it.isNotBlank() }
        val pos = fields.fsLong("positionMs") ?: 0L
        val dur = fields.fsLong("durationMs") ?: 0L
        val updatedAt = fields.fsLong("updatedAt") ?: 0L
        return ProgressEntity(
            profileId = profileId,
            itemKey = itemKey,
            kind = kind,
            title = title,
            image = image,
            seriesKey = seriesKey,
            positionMs = pos,
            durationMs = dur,
            updatedAt = updatedAt,
        )
    }

    /** Picks the newer progress entry per `(profileId, itemKey)`. */
    fun mergeProgress(local: List<ProgressEntity>, remote: List<ProgressEntity>): Pair<List<ProgressEntity>, List<ProgressEntity>> {
        val localMap = local.associateBy { it.profileId to it.itemKey }
        val remoteMap = remote.associateBy { it.profileId to it.itemKey }
        val toSaveLocal = remote.filter { r -> (localMap[r.profileId to r.itemKey]?.updatedAt ?: -1L) < r.updatedAt }
        val toPushRemote = local.filter { l -> (remoteMap[l.profileId to l.itemKey]?.updatedAt ?: -1L) < l.updatedAt }
        return toSaveLocal to toPushRemote
    }
}

class FirestoreRestClient(
    private val http: OkHttpClient,
    private val projectId: String = BuildConfig.FIREBASE_PROJECT_ID,
    private val databaseId: String = BuildConfig.FIRESTORE_DATABASE_ID.ifBlank { "streambox-db" },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val docRoot = "projects/$projectId/databases/$databaseId/documents"
    private val baseUrl = "https://firestore.googleapis.com/v1/$docRoot"

    suspend fun listCollection(idToken: String, subPath: String): List<Pair<String, JsonObject>> =
        withContext(Dispatchers.IO) {
            val out = mutableListOf<Pair<String, JsonObject>>()
            var pageToken: String? = null
            do {
                val url = buildString {
                    append("$baseUrl/${subPath.trimStart('/')}?pageSize=300")
                    if (!pageToken.isNullOrBlank()) append("&pageToken=$pageToken")
                }
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $idToken")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.code == 404) return@withContext emptyList()
                    if (!resp.isSuccessful) throw IOException("Firestore list failed (${resp.code})")
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val docs = root["documents"] as? JsonArray
                    docs?.forEach { el ->
                        val docObj = el as? JsonObject ?: return@forEach
                        val name = docObj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                        val id = name.substringAfterLast('/')
                        val fields = docObj["fields"] as? JsonObject ?: return@forEach
                        out += id to fields
                    }
                    pageToken = root["nextPageToken"]?.jsonPrimitive?.contentOrNull
                }
            } while (!pageToken.isNullOrBlank())
            out
        }

    suspend fun upsertDocument(idToken: String, docPath: String, fields: JsonObject) =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject { put("fields", fields) }.toString()
            val req = Request.Builder()
                .url("$baseUrl/${docPath.trimStart('/')}")
                .header("Authorization", "Bearer $idToken")
                .patch(body.toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Firestore write failed (${resp.code})")
            }
        }

    suspend fun deleteDocument(idToken: String, docPath: String) =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$baseUrl/${docPath.trimStart('/')}")
                .header("Authorization", "Bearer $idToken")
                .delete()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    throw IOException("Firestore delete failed (${resp.code})")
                }
            }
        }

    /** Commits a batch of upserts/deletes (chunked at 400 writes per request). */
    suspend fun commitWrites(idToken: String, writes: List<JsonObject>) = withContext(Dispatchers.IO) {
        if (writes.isEmpty()) return@withContext
        writes.chunked(400).forEach { chunk ->
            val body = buildJsonObject {
                put("writes", buildJsonArray { chunk.forEach { add(it) } })
            }.toString()
            val req = Request.Builder()
                .url("$baseUrl:commit")
                .header("Authorization", "Bearer $idToken")
                .post(body.toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Firestore commit failed (${resp.code})")
            }
        }
    }

    fun updateWrite(docPath: String, fields: JsonObject): JsonObject = buildJsonObject {
        put(
            "update",
            buildJsonObject {
                put("name", "$docRoot/${docPath.trimStart('/')}")
                put("fields", fields)
            },
        )
    }

    fun deleteWrite(docPath: String): JsonObject = buildJsonObject {
        put("delete", "$docRoot/${docPath.trimStart('/')}")
    }
}

class CloudSyncManager(
    private val appScope: CoroutineScope,
    private val auth: CloudAuthStore,
    private val rest: FirestoreRestClient,
    private val profiles: ProfileRepository,
    private val favorites: FavoritesRepository,
    private val progress: ProgressRepository,
) {
    private val _syncState = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val syncState: StateFlow<SyncStatus> = _syncState.asStateFlow()
    private val syncMutex = Mutex()

    init {
        appScope.launch {
            if (auth.isConfigured && auth.currentAccount() != null) {
                syncNow()
            }
        }
        appScope.launch {
            profiles.changes.collect { change ->
                if (!auth.isConfigured) return@collect
                val acct = auth.currentAccount() ?: return@collect
                runCatching {
                    val token = auth.validIdToken() ?: return@collect
                    pushChange(acct.uid, token, change)
                }
            }
        }
    }

    private suspend fun pushChange(uid: String, idToken: String, change: LocalChange) {
        when (change) {
            is LocalChange.Profile -> {
                val p = profiles.get(change.profileId) ?: return
                val fields = CloudSyncCodec.profileToFields(uid, p) ?: return
                rest.upsertDocument(idToken, "users/$uid/profiles/${p.id}", fields)
            }
            is LocalChange.ProfileDeleted -> {
                val pid = change.profileId
                val writes = mutableListOf(rest.deleteWrite("users/$uid/profiles/$pid"))
                rest.listCollection(idToken, "users/$uid/favorites")
                    .filter { it.second["profileId"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.contentOrNull == pid }
                    .forEach { (id, _) -> writes += rest.deleteWrite("users/$uid/favorites/$id") }
                rest.listCollection(idToken, "users/$uid/progress")
                    .filter { it.second["profileId"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.contentOrNull == pid }
                    .forEach { (id, _) -> writes += rest.deleteWrite("users/$uid/progress/$id") }
                rest.commitWrites(idToken, writes)
            }
            is LocalChange.Favorites -> {
                val pid = change.profileId
                val p = profiles.get(pid) ?: return
                if (p.type == SourceType.M3U_FILE) return
                val localFavs = favorites.getAll(pid)
                val localIds = localFavs.map { CloudSyncCodec.favoriteDocId(pid, it.kind, it.itemKey) }.toSet()
                val remoteForProfile = rest.listCollection(idToken, "users/$uid/favorites")
                    .filter { it.second["profileId"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.contentOrNull == pid }
                val writes = mutableListOf<JsonObject>()
                localFavs.forEach { fav ->
                    val docId = CloudSyncCodec.favoriteDocId(pid, fav.kind, fav.itemKey)
                    writes += rest.updateWrite("users/$uid/favorites/$docId", CloudSyncCodec.favoriteToFields(uid, fav))
                }
                remoteForProfile.filter { it.first !in localIds }.forEach { (docId, _) ->
                    writes += rest.deleteWrite("users/$uid/favorites/$docId")
                }
                rest.commitWrites(idToken, writes)
            }
            is LocalChange.Progress -> {
                val p = profiles.get(change.profileId) ?: return
                if (p.type == SourceType.M3U_FILE) return
                val prog = progress.get(change.profileId, change.itemKey) ?: return
                val docId = CloudSyncCodec.progressDocId(prog.profileId, prog.itemKey)
                rest.upsertDocument(idToken, "users/$uid/progress/$docId", CloudSyncCodec.progressToFields(uid, prog))
            }
        }
    }

    suspend fun syncNow(): Result<Unit> = syncMutex.withLock {
        if (!auth.isConfigured) {
            return@withLock Result.failure(IOException("Cloud sync is not configured"))
        }
        val acct = auth.currentAccount() ?: return@withLock Result.failure(IOException("Not signed in"))
        _syncState.value = SyncStatus.Syncing
        runCatching {
            val uid = acct.uid
            val token = auth.validIdToken() ?: throw IOException("Not signed in")
            val writes = mutableListOf<JsonObject>()

            // 1. Sync profiles (preserving local Xtream passwords and refresh timestamps).
            val localProfiles = profiles.getAll().associateBy { it.id }
            val remoteProfileDocs = rest.listCollection(token, "users/$uid/profiles")
            val remoteProfiles = remoteProfileDocs.mapNotNull { (_, fields) ->
                CloudSyncCodec.profileFromFields(fields, localProfiles[fields["id"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.contentOrNull])
            }.associateBy { it.id }

            val syncedProfileIds = mutableSetOf<String>()
            for ((id, remote) in remoteProfiles) {
                syncedProfileIds += id
                val local = localProfiles[id]
                if (local == null || remote.updatedAt > local.updatedAt) {
                    profiles.upsertFromRemote(remote)
                }
            }
            for ((id, local) in localProfiles) {
                if (local.type == SourceType.M3U_FILE) continue
                syncedProfileIds += id
                val remote = remoteProfiles[id]
                if (remote == null || local.updatedAt > remote.updatedAt) {
                    CloudSyncCodec.profileToFields(uid, local)?.let { fields ->
                        writes += rest.updateWrite("users/$uid/profiles/$id", fields)
                    }
                }
            }

            // 2. Sync favorites (union on sync so nothing is unexpectedly dropped).
            val remoteFavs = rest.listCollection(token, "users/$uid/favorites")
                .mapNotNull { (_, fields) -> CloudSyncCodec.favoriteFromFields(fields) }
                .groupBy { it.profileId }

            for (pid in syncedProfileIds) {
                val localList = favorites.getAll(pid)
                val remoteList = remoteFavs[pid].orEmpty()
                val union = (remoteList + localList).distinctBy { it.kind to it.itemKey }
                if (union.size != localList.size) {
                    favorites.replaceFromRemote(pid, union)
                }
                val remoteKeys = remoteList.map { it.kind to it.itemKey }.toSet()
                union.filter { (it.kind to it.itemKey) !in remoteKeys }.forEach { fav ->
                    val docId = CloudSyncCodec.favoriteDocId(pid, fav.kind, fav.itemKey)
                    writes += rest.updateWrite("users/$uid/favorites/$docId", CloudSyncCodec.favoriteToFields(uid, fav))
                }
            }

            // 3. Sync watch progress (last-write-wins by updatedAt).
            val remoteProgs = rest.listCollection(token, "users/$uid/progress")
                .mapNotNull { (_, fields) -> CloudSyncCodec.progressFromFields(fields) }
            val localProgs = syncedProfileIds.flatMap { progress.getAll(it) }
            val (toSaveLocal, toPushRemote) = CloudSyncCodec.mergeProgress(
                local = localProgs,
                remote = remoteProgs.filter { it.profileId in syncedProfileIds },
            )
            toSaveLocal.groupBy { it.profileId }.forEach { (_, list) -> progress.mergeFromRemote(list) }
            toPushRemote.forEach { prog ->
                val docId = CloudSyncCodec.progressDocId(prog.profileId, prog.itemKey)
                writes += rest.updateWrite("users/$uid/progress/$docId", CloudSyncCodec.progressToFields(uid, prog))
            }

            rest.commitWrites(token, writes)
            val now = System.currentTimeMillis()
            auth.markSynced(now)
            _syncState.value = SyncStatus.Synced(now)
        }.onFailure { err ->
            _syncState.value = SyncStatus.Error(err.message ?: "Sync failed")
        }
    }
}

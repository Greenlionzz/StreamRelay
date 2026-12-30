package com.streamrelay.torrent.core.seedr

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * HTTP client for Seedr's device-code OAuth (`seedr_xbmc`) and folder/resource endpoints,
 * compatible with free Seedr accounts (2 GB cloud quota).
 */
class SeedrClient(
    val httpClient: OkHttpClient = defaultHttpClient(),
    private val rawExecutor: ((Request) -> Pair<Int, String>)? = null
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun requestDeviceCode(): SeedrDeviceCode = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$DEVICE_CODE_URL?client_id=$CLIENT_ID")
            .get()
            .build()
        val (code, body) = execute(req)
        if (code !in 200..299) throw IOException("Seedr device code failed (HTTP $code)")
        parseDeviceCode(body)
    }

    suspend fun pollDeviceToken(deviceCode: String): SeedrTokenPollResult = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$DEVICE_AUTH_URL?device_code=${deviceCode.trim()}&client_id=$CLIENT_ID")
            .get()
            .build()
        val (_, body) = execute(req)
        parseTokenPoll(body)
    }

    suspend fun refreshAccessToken(refreshToken: String): SeedrTokenPollResult = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken.trim())
            .add("client_id", CLIENT_ID)
            .build()
        val req = Request.Builder()
            .url(TOKEN_URL)
            .post(form)
            .build()
        val (_, body) = execute(req)
        parseTokenPoll(body)
    }

    suspend fun getRootFolder(accessToken: String): SeedrFolderContents =
        getFolder(accessToken = accessToken, folderId = null)

    suspend fun getFolder(accessToken: String, folderId: Long?): SeedrFolderContents =
        withContext(Dispatchers.IO) {
            val path = if (folderId == null || folderId <= 0L) {
                "$API_BASE/folder"
            } else {
                "$API_BASE/folder/$folderId"
            }
            val req = Request.Builder()
                .url("$path?access_token=$accessToken")
                .get()
                .build()
            val (code, body) = execute(req)
            if (code == 401) throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            if (code !in 200..299) throw IOException("Seedr folder fetch failed (HTTP $code)")
            parseFolderContents(body, fallbackFolderId = folderId ?: 0L)
        }

    suspend fun addMagnet(accessToken: String, magnetUri: String): SeedrAddResult =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("access_token", accessToken)
                .add("func", "add_torrent")
                .add("torrent_magnet", magnetUri.trim())
                .add("folder_id", "-1")
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .post(form)
                .build()
            val (code, body) = execute(req)
            if (code == 401) throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            if (code !in 200..299) throw IOException("Seedr add magnet failed (HTTP $code)")
            parseAddResult(body)
        }

    suspend fun addTorrentFile(accessToken: String, torrentFile: File): SeedrAddResult =
        withContext(Dispatchers.IO) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("access_token", accessToken)
                .addFormDataPart("func", "add_torrent")
                .addFormDataPart("folder_id", "-1")
                .addFormDataPart(
                    "torrent_file",
                    torrentFile.name,
                    torrentFile.asRequestBody("application/x-bittorrent".toMediaType())
                )
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .post(multipart)
                .build()
            val (code, body) = execute(req)
            if (code == 401) throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            if (code !in 200..299) throw IOException("Seedr add torrent failed (HTTP $code)")
            parseAddResult(body)
        }

    suspend fun fetchFileDownloadUrl(accessToken: String, fileId: Long): String =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("access_token", accessToken)
                .add("func", "fetch_file")
                .add("folder_file_id", fileId.toString())
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .post(form)
                .build()
            val (code, body) = execute(req)
            if (code == 401) throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            if (code !in 200..299) throw IOException("Seedr file link failed (HTTP $code)")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw IOException(obj["error"]?.jsonPrimitive?.contentOrNull ?: "Seedr returned no download URL")
        }

    suspend fun deleteItems(accessToken: String, items: List<SeedrDeleteEntry>) {
        if (items.isEmpty()) return
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("access_token", accessToken)
                .add("func", "delete")
                .add("delete_arr", json.encodeToString(items))
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .post(form)
                .build()
            runCatching { execute(req) }
        }
    }

    suspend fun collectFilesRecursive(
        accessToken: String,
        folderId: Long,
        prefixPath: String = ""
    ): List<SeedrFileItem> {
        val contents = getFolder(accessToken, folderId)
        val out = mutableListOf<SeedrFileItem>()
        for (f in contents.files) {
            val rel = if (prefixPath.isBlank()) f.name else "$prefixPath/${f.name}"
            out += f.copy(relativePath = rel)
        }
        for (sub in contents.folders) {
            val subPrefix = if (prefixPath.isBlank()) sub.name else "$prefixPath/${sub.name}"
            out += collectFilesRecursive(accessToken, sub.id, subPrefix)
        }
        return out
    }

    internal fun parseDeviceCode(body: String): SeedrDeviceCode {
        val obj = json.parseToJsonElement(body).jsonObject
        val deviceCode = obj["device_code"]?.jsonPrimitive?.contentOrNull
            ?: throw IOException("Seedr response missing device_code")
        val userCode = obj["user_code"]?.jsonPrimitive?.contentOrNull
            ?: throw IOException("Seedr response missing user_code")
        val verificationUrl = obj["verification_url"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_VERIFY_URL
        val interval = obj["interval"]?.jsonPrimitive?.intOrNull ?: 5
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.intOrNull ?: 1800
        return SeedrDeviceCode(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUrl = verificationUrl,
            intervalSeconds = interval.coerceIn(2, 15),
            expiresInSeconds = expiresIn
        )
    }

    internal fun parseTokenPoll(body: String): SeedrTokenPollResult {
        val obj = json.parseToJsonElement(body).jsonObject
        val accessToken = obj["access_token"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (accessToken != null) {
            val refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            return SeedrTokenPollResult.Authorized(accessToken, refreshToken)
        }
        val err = obj["error"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return if (err.isBlank() || err.contains("pending", ignoreCase = true) || err.contains("slow_down", ignoreCase = true)) {
            SeedrTokenPollResult.Pending
        } else {
            SeedrTokenPollResult.Error(obj["error_description"]?.jsonPrimitive?.contentOrNull ?: err)
        }
    }

    internal fun parseAddResult(body: String): SeedrAddResult {
        val obj = json.parseToJsonElement(body).jsonObject
        val resultVal = obj["result"]?.jsonPrimitive?.contentOrNull
        val ok = obj["result"]?.jsonPrimitive?.booleanOrNull == true ||
            resultVal.equals("true", ignoreCase = true) ||
            obj["user_torrent_id"] != null
        val error = if (!ok) {
            obj["error"]?.jsonPrimitive?.contentOrNull
                ?: resultVal?.takeIf { it != "false" }
                ?: "Seedr rejected the torrent"
        } else {
            null
        }
        return SeedrAddResult(
            torrentId = obj["user_torrent_id"]?.jsonPrimitive?.longOrNull,
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            infoHash = obj["torrent_hash"]?.jsonPrimitive?.contentOrNull?.lowercase(),
            error = error
        )
    }

    internal fun parseFolderContents(body: String, fallbackFolderId: Long = 0L): SeedrFolderContents {
        val obj = json.parseToJsonElement(body).jsonObject
        val errorMsg = obj["error"]?.jsonPrimitive?.contentOrNull
        if (!errorMsg.isNullOrBlank()) {
            if (errorMsg.contains("expired", ignoreCase = true) || errorMsg.contains("token", ignoreCase = true)) {
                throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            }
            throw IOException("Seedr error: $errorMsg")
        }
        val folderId = obj["folder_id"]?.jsonPrimitive?.longOrNull ?: fallbackFolderId
        val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val spaceMax = obj["space_max"]?.jsonPrimitive?.longOrNull ?: SEEDR_FREE_LIMIT_BYTES
        val spaceUsed = obj["space_used"]?.jsonPrimitive?.longOrNull ?: 0L

        val torrents = (obj["torrents"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val t = elem as? JsonObject ?: return@mapNotNull null
            val id = t["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            SeedrTorrentItem(
                id = id,
                name = t["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                sizeBytes = t["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                progressPercent = t["progress"]?.asDoubleSafe() ?: 0.0,
                hash = t["hash"]?.jsonPrimitive?.contentOrNull?.lowercase(),
                warnings = t["warnings"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }

        val folders = (obj["folders"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val f = elem as? JsonObject ?: return@mapNotNull null
            val id = f["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            SeedrFolderItem(
                id = id,
                name = f["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                sizeBytes = f["size"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }

        val files = (obj["files"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val f = elem as? JsonObject ?: return@mapNotNull null
            val id = f["folder_file_id"]?.jsonPrimitive?.longOrNull
                ?: f["file_id"]?.jsonPrimitive?.longOrNull
                ?: return@mapNotNull null
            val fileName = f["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            SeedrFileItem(
                id = id,
                folderId = folderId,
                name = fileName,
                relativePath = fileName,
                sizeBytes = f["size"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }

        return SeedrFolderContents(
            folderId = folderId,
            name = name,
            spaceMaxBytes = spaceMax,
            spaceUsedBytes = spaceUsed,
            torrents = torrents,
            folders = folders,
            files = files
        )
    }

    private fun JsonElement.asDoubleSafe(): Double? =
        runCatching { jsonPrimitive.doubleOrNull ?: jsonPrimitive.contentOrNull?.toDoubleOrNull() }.getOrNull()

    private fun execute(request: Request): Pair<Int, String> {
        rawExecutor?.let { return it(request) }
        return httpClient.newCall(request).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty()
        }
    }

    class SeedrAuthExpiredException(message: String) : IOException(message)

    companion object {
        const val API_BASE = "https://www.seedr.cc/api"
        const val DEVICE_CODE_URL = "https://www.seedr.cc/api/device/code"
        const val DEVICE_AUTH_URL = "https://www.seedr.cc/api/device/authorize"
        const val TOKEN_URL = "https://www.seedr.cc/oauth_test/token.php"
        const val RESOURCE_URL = "https://www.seedr.cc/oauth_test/resource.php"
        const val DEFAULT_VERIFY_URL = "https://www.seedr.cc/devices"
        const val CLIENT_ID = "seedr_xbmc"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

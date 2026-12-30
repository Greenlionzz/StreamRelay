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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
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
    private val authClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun requestDeviceCode(): SeedrDeviceCode = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(buildDeviceCodeUrl())
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .get()
            .build()
        val (code, body) = execute(req, useAuthClient = true)
        if (code !in 200..299) throw IOException("Seedr device code failed (HTTP $code)")
        parseDeviceCode(body)
    }

    suspend fun pollDeviceToken(deviceCode: String): SeedrTokenPollResult = withContext(Dispatchers.IO) {
        val trimmedCode = deviceCode.trim()
        val getReq = Request.Builder()
            .url(buildDeviceAuthUrl(trimmedCode))
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .get()
            .build()
        val (getCode, getBody) = execute(getReq, useAuthClient = true)
        val getResult = parseTokenPoll(getBody, httpCode = getCode)

        if (getResult is SeedrTokenPollResult.Authorized) {
            return@withContext getResult
        }
        // Fallback to POST if GET returns 400/405/403 or a non-JSON body (e.g. proxy interference).
        val shouldTryPost = getCode == 400 || getCode == 403 || getCode == 405 ||
            (getResult is SeedrTokenPollResult.Error && !getResult.isTerminal && getCode in 200..299)
        if (shouldTryPost) {
            val form = FormBody.Builder()
                .add("device_code", trimmedCode)
                .add("client_id", CLIENT_ID)
                .build()
            val postReq = Request.Builder()
                .url(DEVICE_AUTH_URL)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store")
                .post(form)
                .build()
            val (postCode, postBody) = execute(postReq, useAuthClient = true)
            val postResult = parseTokenPoll(postBody, httpCode = postCode)
            if (postResult is SeedrTokenPollResult.Authorized || postResult !is SeedrTokenPollResult.Error) {
                return@withContext postResult
            }
            return@withContext postResult
        }
        getResult
    }

    /**
     * Authenticates via Seedr's active `seedr_chrome` OAuth password endpoint.
     * Credentials are sent once over HTTPS to exchange for an access/refresh token and are never stored.
     */
    suspend fun loginWithPassword(email: String, password: String): SeedrTokenPollResult =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "password")
                .add("client_id", REFRESH_CLIENT_ID)
                .add("type", "login")
                .add("username", email.trim())
                .add("password", password)
                .build()
            val req = Request.Builder()
                .url(TOKEN_URL)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache, no-store")
                .post(form)
                .build()
            val (code, body) = execute(req, useAuthClient = true)
            parseTokenPoll(body, httpCode = code)
        }

    suspend fun refreshAccessToken(refreshToken: String): SeedrTokenPollResult = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken.trim())
            .add("client_id", REFRESH_CLIENT_ID)
            .build()
        val req = Request.Builder()
            .url(TOKEN_URL)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .post(form)
            .build()
        val (code, body) = execute(req, useAuthClient = true)
        parseTokenPoll(body, httpCode = code)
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
            val url = path.toHttpUrl().newBuilder()
                .addQueryParameter("access_token", accessToken)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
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
                .add("folder_id", ROOT_FOLDER_ID)
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .header("Accept", "application/json")
                .post(form)
                .build()
            val (code, body) = execute(req)
            if (code == 401) throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            if (code !in 200..299) throw IOException("Seedr add magnet failed (HTTP $code${formatErrorSuffix(body)})")
            parseAddResult(body)
        }

    suspend fun addTorrentFile(accessToken: String, torrentFile: File): SeedrAddResult =
        withContext(Dispatchers.IO) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("access_token", accessToken)
                .addFormDataPart("func", "add_torrent")
                .addFormDataPart("folder_id", ROOT_FOLDER_ID)
                .addFormDataPart(
                    "torrent_file",
                    torrentFile.name,
                    torrentFile.asRequestBody("application/x-bittorrent".toMediaType())
                )
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .header("Accept", "application/json")
                .post(multipart)
                .build()
            val (code, body) = execute(req)
            if (code == 401) throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            if (code !in 200..299) throw IOException("Seedr add torrent failed (HTTP $code${formatErrorSuffix(body)})")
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
            obj["url"].asStringSafe()?.takeIf { it.isNotBlank() }
                ?: throw IOException(obj["error"].asStringSafe() ?: "Seedr returned no download URL")
        }

    suspend fun deleteItems(accessToken: String, items: List<SeedrDeleteEntry>): Boolean {
        if (items.isEmpty()) return true
        return withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("access_token", accessToken)
                .add("func", "delete")
                .add("delete_arr", json.encodeToString(items))
                .build()
            val req = Request.Builder()
                .url(RESOURCE_URL)
                .post(form)
                .build()
            runCatching {
                val (code, body) = execute(req)
                if (code !in 200..299) return@runCatching false
                val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    ?: return@runCatching true
                val resultBool = parsed["result"].asBoolSafe()
                val resultStr = parsed["result"].asStringSafe()
                val failed = resultBool == false || resultStr.equals("false", ignoreCase = true)
                !failed
            }.getOrDefault(false)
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
        val deviceCode = obj["device_code"].asStringSafe()
            ?: throw IOException("Seedr response missing device_code")
        val userCode = obj["user_code"].asStringSafe()
            ?: throw IOException("Seedr response missing user_code")
        val verificationUrl = obj["verification_url"].asStringSafe()
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_VERIFY_URL
        val interval = obj["interval"].asIntSafe() ?: 5
        val expiresIn = obj["expires_in"].asIntSafe() ?: 1800
        return SeedrDeviceCode(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUrl = verificationUrl,
            intervalSeconds = interval.coerceIn(2, 15),
            expiresInSeconds = expiresIn
        )
    }

    internal fun parseTokenPoll(body: String, httpCode: Int = 200): SeedrTokenPollResult {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            val snippet = body.trim().replace(Regex("\\s+"), " ").take(100)
            val prefix = if (httpCode > 0) "HTTP $httpCode: " else ""
            return SeedrTokenPollResult.Error(
                message = "${prefix}unexpected non-JSON response${if (snippet.isNotBlank()) " ($snippet)" else ""}",
                isTerminal = false
            )
        }

        extractTokenPair(obj)?.let { (accessToken, refreshToken) ->
            return SeedrTokenPollResult.Authorized(accessToken, refreshToken)
        }

        val errRaw = obj["error"].asStringSafe()?.trim().orEmpty()
        val errDesc = obj["error_description"].asStringSafe()?.trim().orEmpty()
        val msg = errDesc.ifBlank { errRaw }

        return when {
            errRaw.equals("authorization_pending", ignoreCase = true) ||
                errRaw.contains("pending", ignoreCase = true) ||
                errRaw.equals("slow_down", ignoreCase = true) -> SeedrTokenPollResult.Pending

            errRaw.isNotBlank() -> {
                val lower = msg.lowercase()
                val terminal = lower.contains("access_denied") ||
                    lower.contains("denied") ||
                    lower.contains("expired") ||
                    lower.contains("doesn't exist") ||
                    lower.contains("does not exist") ||
                    lower.contains("invalid_device") ||
                    lower.contains("invalid_grant") ||
                    httpCode == 401
                val formatted = if (httpCode >= 400) "HTTP $httpCode: $msg" else msg
                SeedrTokenPollResult.Error(message = formatted, isTerminal = terminal)
            }

            httpCode >= 400 -> SeedrTokenPollResult.Error(
                message = "HTTP $httpCode: authorization check failed",
                isTerminal = httpCode == 401
            )

            else -> {
                if ("access_token" in obj) {
                    val elem = obj["access_token"]
                    val reason = when {
                        elem == null || elem is JsonNull -> "null"
                        elem is JsonPrimitive && elem.contentOrNull.isNullOrBlank() -> "empty"
                        elem is JsonObject -> "object"
                        elem is JsonArray -> "array"
                        else -> "blank"
                    }
                    SeedrTokenPollResult.Error(
                        message = "Seedr returned an $reason access_token (legacy device code auth is discontinued). Use Email & Password sign-in instead.",
                        isTerminal = true
                    )
                } else {
                    val keys = obj.keys.joinToString(", ").ifBlank { "empty" }
                    SeedrTokenPollResult.Error(
                        message = "Unexpected Seedr response (keys: $keys)",
                        isTerminal = false
                    )
                }
            }
        }
    }

    private fun extractTokenPair(obj: JsonObject): Pair<String, String>? {
        val candidates = listOfNotNull(
            obj,
            obj["data"] as? JsonObject,
            obj["result"] as? JsonObject
        )
        for (candidate in candidates) {
            val access = candidate["access_token"].asStringSafe()?.takeIf { it.isNotBlank() }
                ?: candidate["token"].asStringSafe()?.takeIf { it.isNotBlank() }
            if (access != null) {
                val refresh = candidate["refresh_token"].asStringSafe().orEmpty()
                return access to refresh
            }
        }
        return null
    }

    internal fun parseAddResult(body: String): SeedrAddResult {
        val obj = json.parseToJsonElement(body).jsonObject
        val resultVal = obj["result"].asStringSafe()
        val ok = obj["result"].asBoolSafe() == true ||
            resultVal.equals("true", ignoreCase = true) ||
            resultVal.equals("success", ignoreCase = true) ||
            obj["code"].asIntSafe() == 200 ||
            (obj["user_torrent_id"] != null && obj["user_torrent_id"] !is JsonNull)
        val error = if (!ok) {
            obj["error"].asStringSafe()
                ?: obj["reason_phrase"].asStringSafe()
                ?: resultVal?.takeIf { !it.equals("false", ignoreCase = true) }
                ?: "Seedr rejected the torrent"
        } else {
            null
        }
        return SeedrAddResult(
            torrentId = obj["user_torrent_id"].asLongSafe(),
            title = obj["title"].asStringSafe().orEmpty(),
            infoHash = obj["torrent_hash"].asStringSafe()?.lowercase(),
            error = error
        )
    }

    internal fun parseFolderContents(body: String, fallbackFolderId: Long = 0L): SeedrFolderContents {
        val obj = json.parseToJsonElement(body).jsonObject
        val errorMsg = obj["error"].asStringSafe()
        if (!errorMsg.isNullOrBlank()) {
            if (errorMsg.contains("expired", ignoreCase = true) || errorMsg.contains("token", ignoreCase = true)) {
                throw SeedrAuthExpiredException("Seedr session expired. Reconnect in Settings.")
            }
            throw IOException("Seedr error: $errorMsg")
        }
        val folderId = obj["folder_id"].asLongSafe() ?: fallbackFolderId
        val name = obj["name"].asStringSafe().orEmpty()
        val spaceMax = obj["space_max"].asLongSafe() ?: SEEDR_FREE_LIMIT_BYTES
        val spaceUsed = obj["space_used"].asLongSafe() ?: 0L

        val torrents = (obj["torrents"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val t = elem as? JsonObject ?: return@mapNotNull null
            val id = t["id"].asLongSafe() ?: return@mapNotNull null
            SeedrTorrentItem(
                id = id,
                name = t["name"].asStringSafe().orEmpty(),
                sizeBytes = t["size"].asLongSafe() ?: 0L,
                progressPercent = t["progress"].asDoubleSafe() ?: 0.0,
                hash = t["hash"].asStringSafe()?.lowercase(),
                warnings = t["warnings"].asWarningsText()
            )
        }

        val folders = (obj["folders"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val f = elem as? JsonObject ?: return@mapNotNull null
            val id = f["id"].asLongSafe() ?: return@mapNotNull null
            SeedrFolderItem(
                id = id,
                name = f["name"].asStringSafe().orEmpty(),
                sizeBytes = f["size"].asLongSafe() ?: 0L
            )
        }

        val files = (obj["files"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val f = elem as? JsonObject ?: return@mapNotNull null
            val id = f["folder_file_id"].asLongSafe()
                ?: f["file_id"].asLongSafe()
                ?: return@mapNotNull null
            val fileName = f["name"].asStringSafe().orEmpty()
            SeedrFileItem(
                id = id,
                folderId = folderId,
                name = fileName,
                relativePath = fileName,
                sizeBytes = f["size"].asLongSafe() ?: 0L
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

    private fun JsonElement?.asStringSafe(): String? =
        (this as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.asLongSafe(): Long? =
        (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

    private fun JsonElement?.asIntSafe(): Int? =
        (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    private fun JsonElement?.asBoolSafe(): Boolean? =
        (this as? JsonPrimitive)?.booleanOrNull

    private fun JsonElement?.asDoubleSafe(): Double? =
        (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }

    private fun JsonElement?.asWarningsText(): String = when (this) {
        is JsonPrimitive -> contentOrNull.orEmpty()
        is JsonArray -> mapNotNull { it.asStringSafe()?.takeIf { s -> s.isNotBlank() } }.joinToString("; ")
        else -> ""
    }

    private fun execute(request: Request, useAuthClient: Boolean = false): Pair<Int, String> {
        rawExecutor?.let { return it(request) }
        val client = if (useAuthClient) authClient else httpClient
        return client.newCall(request).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty()
        }
    }

    private fun formatErrorSuffix(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return ""
        val parsed = runCatching {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            obj["error_description"].asStringSafe()
                ?: obj["error"].asStringSafe()
                ?: obj["reason_phrase"].asStringSafe()
        }.getOrNull()
        val detail = (parsed ?: trimmed.replace(Regex("\\s+"), " ")).take(120).trim()
        return if (detail.isNotBlank()) ": $detail" else ""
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
        const val REFRESH_CLIENT_ID = "seedr_chrome"
        const val ROOT_FOLDER_ID = "0"

        internal fun buildDeviceCodeUrl(): String =
            DEVICE_CODE_URL.toHttpUrl().newBuilder()
                .addQueryParameter("client_id", CLIENT_ID)
                .build()
                .toString()

        internal fun buildDeviceAuthUrl(deviceCode: String): String =
            DEVICE_AUTH_URL.toHttpUrl().newBuilder()
                .addQueryParameter("device_code", deviceCode.trim())
                .addQueryParameter("client_id", CLIENT_ID)
                .build()
                .toString()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

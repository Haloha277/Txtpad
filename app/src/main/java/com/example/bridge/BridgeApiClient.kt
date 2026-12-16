package com.example.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class BridgeHttpException(
    val statusCode: Int,
    message: String
) : IOException(message)

class BridgeApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS) // Safely covers server waitMs=6000ms
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun pairDevice(
        serverUrl: String,
        requestPayload: BridgePairRequest
    ): Result<BridgePairResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(serverUrl)
            val bodyString = json.encodeToString(BridgePairRequest.serializer(), requestPayload)
            val request = Request.Builder()
                .url("$base/api/bridge/pair")
                .post(bodyString.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw BridgeHttpException(
                        response.code,
                        "Pairing failed (${response.code}): ${raw.take(200)}"
                    )
                }
                json.decodeFromString(BridgePairResponse.serializer(), raw)
            }
        }
    }

    suspend fun pollCommands(
        serverUrl: String,
        deviceToken: String,
        waitMs: Long = 6_000L,
        appVersion: String = "1.0.0"
    ): Result<BridgeCommandsPollResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(serverUrl)
            val url = "$base/api/bridge/commands".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("waitMs", waitMs.toString())
                ?.addQueryParameter("appVersion", appVersion)
                ?.build()
                ?: throw IllegalArgumentException("Invalid server URL: $serverUrl")

            val request = Request.Builder()
                .url(url)
                .header("X-TxtPad-Device-Token", deviceToken)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw BridgeHttpException(
                        response.code,
                        "Poll failed (${response.code}): ${raw.take(200)}"
                    )
                }
                json.decodeFromString(BridgeCommandsPollResponse.serializer(), raw)
            }
        }
    }

    suspend fun submitResponse(
        serverUrl: String,
        deviceToken: String,
        payload: BridgeCommandResponsePayload
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val baseResult = runCatching { normalizeBaseUrl(serverUrl) }
        val base = baseResult.getOrElse { return@withContext Result.failure(it) }
        val bodyString = json.encodeToString(BridgeCommandResponsePayload.serializer(), payload)

        var lastError: Throwable? = null
        val retryDelays = longArrayOf(0L, 200L, 500L)
        for (attemptDelay in retryDelays) {
            if (attemptDelay > 0L) delay(attemptDelay)
            val attemptResult = runCatching {
                val request = Request.Builder()
                    .url("$base/api/bridge/responses")
                    .header("X-TxtPad-Device-Token", deviceToken)
                    .header("X-Request-Nonce", UUID.randomUUID().toString())
                    .post(bodyString.toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw BridgeHttpException(
                            response.code,
                            "Submit response failed (${response.code}): ${raw.take(200)}"
                        )
                    }
                }
            }
            if (attemptResult.isSuccess) {
                return@withContext Result.success(Unit)
            }
            val err = attemptResult.exceptionOrNull()
            lastError = err
            // Do not retry non-transient 4xx client/conflict rejections.
            if (err is BridgeHttpException && err.statusCode in 400..499 && err.statusCode != 429) {
                return@withContext Result.failure(err)
            }
        }
        Result.failure(lastError ?: IOException("Submit response failed"))
    }

    suspend fun sendHeartbeat(
        serverUrl: String,
        deviceToken: String,
        appVersion: String = "1.0.0"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(serverUrl)
            val bodyString = """{"appVersion":"$appVersion"}"""
            val request = Request.Builder()
                .url("$base/api/bridge/heartbeat")
                .header("X-TxtPad-Device-Token", deviceToken)
                .post(bodyString.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw BridgeHttpException(
                        response.code,
                        "Heartbeat failed (${response.code})"
                    )
                }
            }
        }
    }

    companion object {
        fun normalizeBaseUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            val parsed = trimmed.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Enter a valid http(s) MCP Server URL.")
            val isLocalDev = parsed.host == "localhost" ||
                parsed.host == "127.0.0.1" ||
                parsed.host == "10.0.2.2"
            if (!parsed.isHttps && !isLocalDev) {
                throw IllegalArgumentException("Remote MCP Server URL must use HTTPS.")
            }
            return "${parsed.scheme}://${parsed.host}" +
                if ((parsed.isHttps && parsed.port != 443) || (!parsed.isHttps && parsed.port != 80)) {
                    ":${parsed.port}"
                } else {
                    ""
                }
        }
    }
}

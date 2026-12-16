package com.example.mcp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Handler
import android.os.Looper

/** Outbound-only WSS relay. Android never opens a public listening port. */
class RemoteMcpRelay(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("txtpad_remote_mcp", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(true).pingInterval(30, TimeUnit.SECONDS).build()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var localEndpoint = ""
    @Volatile private var localToken = ""
    @Volatile private var localSessionId: String? = null
    @Volatile private var connected = false
    @Volatile private var relayEnabled = false
    @Volatile private var reconnectAttempt = 0
    @Volatile private var statusCallback: (Boolean) -> Unit = {}
    private val reconnectHandler = Handler(Looper.getMainLooper())
    private var reconnectTask: Runnable? = null

    fun isConnected() = connected
    fun isPaired() = SecretStore(prefs).load() != null

    suspend fun pair(gatewayHttpsUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = gatewayHttpsUrl.trim().trimEnd('/')
            require(base.startsWith("https://")) { "Gateway must use HTTPS." }
            val body = JSONObject().put("label", "TxtPad Android device").toString()
            val request = Request.Builder().url(base + "/v1/device/register")
                .post(body.toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                check(response.isSuccessful) { JSONObject(text).optString("error", "Device registration failed, HTTP " + response.code) }
                val data = JSONObject(text)
                val id = data.getString("device_id")
                val token = data.getString("device_token")
                val relayUrl = data.getString("relay_url")
                require(relayUrl.startsWith("wss://")) { "Gateway did not return a secure WSS relay URL." }
                SecretStore(prefs).save(id, token, relayUrl)
                id
            }
        }
    }

    fun connect(endpoint: String, token: String, onStatus: (Boolean) -> Unit = {}) {
        require(endpoint.startsWith("http://127.0.0.1:")) { "Local MCP must remain loopback-only." }
        val stored = SecretStore(prefs).load() ?: throw IllegalStateException("Pair this TxtPad device first.")
        localEndpoint = endpoint
        localToken = token
        localSessionId = null
        statusCallback = onStatus
        relayEnabled = true
        reconnectAttempt = 0
        connectSocket(stored)
    }

    @Synchronized
    private fun connectSocket(stored: StoredDevice) {
        if (!relayEnabled) return
        reconnectTask?.let(reconnectHandler::removeCallbacks)
        reconnectTask = null
        socket?.cancel()
        val request = Request.Builder().url(stored.relayUrl)
            .header("Authorization", "Bearer " + stored.token).build()
        val newSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (socket !== webSocket || !relayEnabled) return
                reconnectAttempt = 0
                connected = true
                statusCallback(true)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (socket !== webSocket || !relayEnabled) return
                try {
                    val msg = JSONObject(text)
                    if (msg.optString("type") != "tool_request") return
                    val id = msg.optString("id")
                    val payload = msg.optJSONObject("payload") ?: JSONObject()
                    val result = callLocalTool(payload)
                    webSocket.send(JSONObject().put("type", "tool_result").put("id", id).put("result", result).toString())
                } catch (_: Exception) { }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket !== webSocket) return
                socket = null
                connected = false
                statusCallback(false)
                scheduleReconnect(stored)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket !== webSocket) return
                socket = null
                connected = false
                statusCallback(false)
                scheduleReconnect(stored)
            }
        })
        socket = newSocket
    }

    @Synchronized
    private fun scheduleReconnect(stored: StoredDevice) {
        if (!relayEnabled || reconnectTask != null) return
        val exponent = reconnectAttempt.coerceAtMost(5)
        val delayMs = (2_000L shl exponent).coerceAtMost(60_000L)
        reconnectAttempt += 1
        val task = Runnable {
            reconnectTask = null
            if (relayEnabled && !connected) connectSocket(stored)
        }
        reconnectTask = task
        reconnectHandler.postDelayed(task, delayMs)
    }

    @Synchronized
    fun disconnect() {
        relayEnabled = false
        reconnectTask?.let(reconnectHandler::removeCallbacks)
        reconnectTask = null
        connected = false
        socket?.close(1000, "User disconnected")
        socket = null
        statusCallback(false)
    }

    suspend fun unpair(gatewayHttpsUrl: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val stored = SecretStore(prefs).load()
            if (stored != null) {
                val base = gatewayHttpsUrl.trim().trimEnd('/')
                require(base.startsWith("https://")) { "Gateway must use HTTPS." }
                val request = Request.Builder().url(base + "/v1/device/revoke")
                    .header("Authorization", "Bearer " + stored.token)
                    .post("{}".toRequestBody("application/json".toMediaType())).build()
                client.newCall(request).execute().use { response ->
                    check(response.isSuccessful || response.code == 401) { "Gateway device revocation failed, HTTP " + response.code }
                }
            }
            disconnect()
            SecretStore(prefs).clear()
            true
        }
    }

    private fun callLocalTool(payload: JSONObject): JSONObject {
        val name = payload.optString("name")
        val args = payload.optJSONObject("arguments") ?: JSONObject()
        val scopes = payload.optJSONArray("scopes")
        val write = name in setOf("create_document", "update_document", "append_document", "rename_document")
        var allowedWrite = false
        if (scopes != null) for (i in 0 until scopes.length()) if (scopes.optString(i) == "documents:write") allowedWrite = true
        if (write && !allowedWrite) return errorResult("This AI client is read-only.")
        if (localSessionId == null && !initializeLocalMcp()) return errorResult("Local TxtPad MCP initialization failed.")
        val rpc = JSONObject().put("jsonrpc", "2.0").put("id", System.nanoTime().toString())
            .put("method", "tools/call").put("params", JSONObject().put("name", name).put("arguments", args))
        val requestBuilder = Request.Builder().url(localEndpoint).header("Authorization", "Bearer " + localToken)
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", "2025-03-26")
            .post(rpc.toString().toRequestBody("application/json".toMediaType()))
        localSessionId?.let { requestBuilder.header("Mcp-Session-Id", it) }
        val request = requestBuilder.build()
        return try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) return errorResult("Local TxtPad MCP rejected request, HTTP " + response.code)
                val jsonText = if (raw.startsWith("data:")) raw.lineSequence().firstOrNull { it.startsWith("data:") }?.removePrefix("data:")?.trim().orEmpty() else raw
                val result = JSONObject(jsonText).optJSONObject("result") ?: return errorResult("Unexpected local MCP response.")
                val content = result.optJSONArray("content")
                val text = if (content != null && content.length() > 0) content.optJSONObject(0)?.optString("text").orEmpty() else result.toString()
                JSONObject().put("text", text).put("isError", result.optBoolean("isError"))
            }
        } catch (_: IOException) {
            errorResult("Could not reach local TxtPad MCP. Start Local MCP in Settings.")
        }
    }

    private fun initializeLocalMcp(): Boolean {
        return try {
            val body = JSONObject().put("jsonrpc", "2.0").put("id", "txtpad-relay-init")
                .put("method", "initialize")
                .put("params", JSONObject().put("protocolVersion", "2025-03-26")
                    .put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "TxtPad Remote Relay").put("version", "1.0.0")))
            val request = Request.Builder().url(localEndpoint).header("Authorization", "Bearer " + localToken)
                .header("Accept", "application/json, text/event-stream")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                localSessionId = response.header("Mcp-Session-Id")
                val notification = JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized")
                val notificationBuilder = Request.Builder().url(localEndpoint).header("Authorization", "Bearer " + localToken)
                    .header("Accept", "application/json, text/event-stream")
                    .header("MCP-Protocol-Version", "2025-03-26")
                    .post(notification.toString().toRequestBody("application/json".toMediaType()))
                localSessionId?.let { notificationBuilder.header("Mcp-Session-Id", it) }
                client.newCall(notificationBuilder.build()).execute().close()
                true
            }
        } catch (_: Exception) { false }
    }

    private fun errorResult(message: String) = JSONObject().put("text", message).put("isError", true)

    private data class StoredDevice(val id: String, val token: String, val relayUrl: String)

    private class SecretStore(private val prefs: android.content.SharedPreferences) {
        private val alias = "txtpad_remote_mcp_key"
        private fun key(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(alias, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
            return generator.generateKey()
        }
        fun save(id: String, token: String, url: String) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            val plain = JSONObject().put("id", id).put("token", token).put("url", url).toString().toByteArray(Charsets.UTF_8)
            val encrypted = cipher.doFinal(plain)
            prefs.edit().putString("iv", android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP))
                .putString("secret", android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP)).apply()
        }
        fun load(): StoredDevice? = runCatching {
            val iv = android.util.Base64.decode(prefs.getString("iv", null), android.util.Base64.NO_WRAP)
            val encrypted = android.util.Base64.decode(prefs.getString("secret", null), android.util.Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
            val data = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
            StoredDevice(data.getString("id"), data.getString("token"), data.getString("url"))
        }.getOrNull()
        fun clear() { prefs.edit().remove("iv").remove("secret").apply() }
    }
}

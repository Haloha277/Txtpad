package com.example.mcp

import com.example.data.repository.TxtPadRepository
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.request.path
import io.ktor.server.engine.embeddedServer
import io.ktor.server.cio.CIO
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.util.Base64

/**
 * On-device MCP endpoint. It binds to loopback only; remote/LAN exposure is deliberately
 * not enabled because plain HTTP on a local network would expose document contents.
 *
 * Keep this server opt-in and run it only while the user explicitly enables it.
 */
class TxtPadMcpServer(
    private val repository: TxtPadRepository,
    private val port: Int = 8765
) {
    private var engine: io.ktor.server.engine.EmbeddedServer<*, *>? = null
    private var accessToken: String? = null
    @Volatile private var writeAccessEnabled: Boolean = false

    @Synchronized
    fun start(): String {
        if (engine != null) return endpoint()
        val token = generateToken()
        accessToken = token
        val server = buildMcpServer()
        engine = embeddedServer(CIO, host = "127.0.0.1", port = port) {
            intercept(ApplicationCallPipeline.Call) {
                if (call.request.path() == "/mcp") {
                    val supplied = call.request.headers["Authorization"]
                    if (supplied != "Bearer $token") {
                        call.respond(HttpStatusCode.Unauthorized, "TxtPad MCP authentication required")
                        finish()
                    }
                }
            }
            mcpStreamableHttp { server }
        }.start(wait = false)
        return endpoint()
    }

    @Synchronized
    fun stop() {
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 1500)
        engine = null
        accessToken = null
        writeAccessEnabled = false
    }

    @Synchronized
    fun isRunning(): Boolean = engine != null

    fun setWriteAccessEnabled(enabled: Boolean) { writeAccessEnabled = enabled }

    fun isWriteAccessEnabled(): Boolean = writeAccessEnabled

    @Synchronized
    fun getAccessToken(): String? = accessToken

    fun endpoint(): String = "http://127.0.0.1:$port/mcp"

    private fun generateToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun buildMcpServer(): Server {
        val server = Server(
            serverInfo = Implementation(name = "TxtPad", version = "1.0.0"),
            options = ServerOptions(
                capabilities = ServerCapabilities(
                    tools = ServerCapabilities.Tools(listChanged = true)
                )
            )
        )

        server.addTool(
            name = "list_documents",
            description = "List TxtPad documents. Locked documents are listed with metadata only.",
            inputSchema = ToolSchema(properties = buildJsonObject {})
        ) {
            val docs = repository.documentsFlow.first()
            val json = docs.joinToString(prefix = "[", postfix = "]") { doc ->
                """{"id":${quote(doc.id)},"name":${quote(fileName(doc))},"locked":${doc.isLocked},"favorite":${doc.isFavorite},"updated_at":${doc.updatedAt}}"""
            }
            textResult(json)
        }

        server.addTool(
            name = "search_documents",
            description = "Search document names and unlocked document contents. Locked content is never searched.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    put("query", buildJsonObject { put("type", "string") })
                },
                required = listOf("query")
            )
        ) { request ->
            val query = request.arguments?.get("query")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (query.isBlank()) return@addTool textResult("Search query cannot be empty.", true)
            val docs = repository.documentsFlow.first()
            val matches = mutableListOf<com.example.domain.model.TxtDocument>()
            for (doc in docs) {
                if (fileName(doc).contains(query, ignoreCase = true)) {
                    matches += doc
                    continue
                }
                if (doc.isLocked) continue
                val contentMatches = repository.loadDocumentContent(doc.id).getOrNull()
                    ?.content?.contains(query, ignoreCase = true) == true
                if (contentMatches) matches += doc
            }
            textResult(matches.joinToString(prefix = "[", postfix = "]") {
                """{"id":${quote(it.id)},"name":${quote(fileName(it))},"locked":${it.isLocked}}"""
            })
        }

        server.addTool(
            name = "read_document",
            description = "Read a document by its TxtPad document ID. Locked documents cannot be read through MCP.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    put("document_id", buildJsonObject { put("type", "string") })
                },
                required = listOf("document_id")
            )
        ) { request ->
            val id = request.arguments?.get("document_id")?.jsonPrimitive?.contentOrNull.orEmpty()
            val doc = repository.getDocument(id)
                ?: return@addTool textResult("Document not found.", true)
            if (doc.isLocked) return@addTool textResult("Access denied: this document is locked in TxtPad.", true)
            val loaded = repository.loadDocumentContent(id).getOrElse {
                return@addTool textResult(it.message ?: "Unable to read document.", true)
            }
            textResult(loaded.content)
        }

        server.addTool(
            name = "create_document",
            description = "Create a new local TxtPad draft. The user can later save/export it to Android shared storage.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    put("title", buildJsonObject { put("type", "string") })
                    put("content", buildJsonObject { put("type", "string") })
                },
                required = listOf("title")
            )
        ) { request ->
            if (!writeAccessEnabled) return@addTool textResult("Write access is disabled. Enable Read & Write in TxtPad MCP settings first.", true)
            val title = request.arguments?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val content = request.arguments?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isBlank()) return@addTool textResult("Document title cannot be empty.", true)
            val doc = repository.createNewDocument(title = title, initialContent = content)
            textResult("""{"id":${quote(doc.id)},"name":${quote(fileName(doc))},"saved_to_device":false,"message":"Created as a local TxtPad draft."}""")
        }

        server.addTool(
            name = "update_document",
            description = "Replace the full contents of an unlocked document. Linked external files are updated through TxtPad's SAF storage layer.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    put("document_id", buildJsonObject { put("type", "string") })
                    put("content", buildJsonObject { put("type", "string") })
                },
                required = listOf("document_id", "content")
            )
        ) { request ->
            if (!writeAccessEnabled) return@addTool textResult("Write access is disabled. Enable Read & Write in TxtPad MCP settings first.", true)
            val id = request.arguments?.get("document_id")?.jsonPrimitive?.contentOrNull.orEmpty()
            val content = request.arguments?.get("content")?.jsonPrimitive?.contentOrNull
                ?: return@addTool textResult("Missing content.", true)
            val doc = repository.getDocument(id)
                ?: return@addTool textResult("Document not found.", true)
            if (doc.isLocked) return@addTool textResult("Access denied: locked documents cannot be edited through MCP.", true)
            val result = repository.saveDocumentChanges(id, doc.title, content, writeExternalIfLinked = true)
            result.fold(
                onSuccess = { textResult("""{"success":true,"name":${quote(fileName(it))},"external_file_updated":${(it.safUri != null)}}""") },
                onFailure = { textResult(it.message ?: "Update failed.", true) }
            )
        }

        server.addTool(
            name = "append_document",
            description = "Append text to an unlocked document.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    put("document_id", buildJsonObject { put("type", "string") })
                    put("text", buildJsonObject { put("type", "string") })
                },
                required = listOf("document_id", "text")
            )
        ) { request ->
            if (!writeAccessEnabled) return@addTool textResult("Write access is disabled. Enable Read & Write in TxtPad MCP settings first.", true)
            val id = request.arguments?.get("document_id")?.jsonPrimitive?.contentOrNull.orEmpty()
            val addition = request.arguments?.get("text")?.jsonPrimitive?.contentOrNull
                ?: return@addTool textResult("Missing text.", true)
            val doc = repository.getDocument(id)
                ?: return@addTool textResult("Document not found.", true)
            if (doc.isLocked) return@addTool textResult("Access denied: locked documents cannot be edited through MCP.", true)
            val loaded = repository.loadDocumentContent(id).getOrElse {
                return@addTool textResult(it.message ?: "Unable to read document.", true)
            }
            val result = repository.saveDocumentChanges(id, doc.title, loaded.content + addition, true)
            result.fold(
                onSuccess = { textResult("""{"success":true,"name":${quote(fileName(it))}}""") },
                onFailure = { textResult(it.message ?: "Append failed.", true) }
            )
        }

        server.addTool(
            name = "rename_document",
            description = "Rename a TxtPad document record. This does not bypass Android provider rename restrictions.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    put("document_id", buildJsonObject { put("type", "string") })
                    put("new_title", buildJsonObject { put("type", "string") })
                },
                required = listOf("document_id", "new_title")
            )
        ) { request ->
            if (!writeAccessEnabled) return@addTool textResult("Write access is disabled. Enable Read & Write in TxtPad MCP settings first.", true)
            val id = request.arguments?.get("document_id")?.jsonPrimitive?.contentOrNull.orEmpty()
            val title = request.arguments?.get("new_title")?.jsonPrimitive?.contentOrNull.orEmpty()
            val doc = repository.getDocument(id)
                ?: return@addTool textResult("Document not found.", true)
            if (doc.isLocked) return@addTool textResult("Access denied: unlock this document in TxtPad first.", true)
            val result = repository.renameDocument(id, title)
            result.fold(
                onSuccess = { textResult("""{"success":true,"name":${quote(fileName(it))}}""") },
                onFailure = { textResult(it.message ?: "Rename failed.", true) }
            )
        }

        return server
    }

    private fun fileName(document: com.example.domain.model.TxtDocument): String = document.fullFileName

    private fun textResult(value: String, isError: Boolean = false) =
        CallToolResult(content = listOf(TextContent(value)), isError = isError)

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r") + "\""
}

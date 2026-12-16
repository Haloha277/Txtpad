package com.example.bridge

import com.example.data.repository.LoadedDocumentContent
import com.example.data.repository.TxtPadRepository
import com.example.domain.model.FolderItem
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant

interface BridgeDocumentGateway {
    suspend fun getAllDocuments(): List<TxtDocument>
    suspend fun getAllFolders(): List<FolderItem>
    suspend fun getAllTags(): List<TagItem>
    suspend fun getDocument(id: String): TxtDocument?
    suspend fun loadContent(id: String): Result<LoadedDocumentContent>
    suspend fun createDocument(title: String, content: String, folderId: String?): TxtDocument
    suspend fun saveDocument(id: String, title: String, content: String): Result<TxtDocument>
    suspend fun renameDocument(id: String, newTitle: String): Result<TxtDocument>
    suspend fun createTag(name: String): TagItem
    suspend fun setDocumentTags(documentId: String, tagIds: Set<String>)
}

class RepositoryBridgeDocumentGateway(
    private val repository: TxtPadRepository
) : BridgeDocumentGateway {
    override suspend fun getAllDocuments(): List<TxtDocument> = repository.documentsFlow.first()
    override suspend fun getAllFolders(): List<FolderItem> = repository.foldersFlow.first()
    override suspend fun getAllTags(): List<TagItem> = repository.tagsFlow.first()
    override suspend fun getDocument(id: String): TxtDocument? = repository.getDocument(id)
    override suspend fun loadContent(id: String): Result<LoadedDocumentContent> =
        repository.loadDocumentContent(id)

    override suspend fun createDocument(
        title: String,
        content: String,
        folderId: String?
    ): TxtDocument {
        val created = repository.createNewDocument(
            title = title,
            initialContent = content,
            folderId = folderId
        )
        return repository.saveDocumentChanges(
            documentId = created.id,
            title = created.title,
            content = content,
            writeExternalIfLinked = true
        ).getOrElse { created }
    }

    override suspend fun saveDocument(
        id: String,
        title: String,
        content: String
    ): Result<TxtDocument> = repository.saveDocumentChanges(
        documentId = id,
        title = title,
        content = content,
        writeExternalIfLinked = true
    )

    override suspend fun renameDocument(id: String, newTitle: String): Result<TxtDocument> =
        repository.renameDocument(id, newTitle)

    override suspend fun createTag(name: String): TagItem = repository.createTag(name)

    override suspend fun setDocumentTags(documentId: String, tagIds: Set<String>) {
        repository.setDocumentTags(documentId, tagIds)
    }
}

/**
 * Executes inbound MCP Bridge commands locally against TxtPad's repository.
 * Strictly enforces PIN/AES vault lock boundaries so locked notes can never be read or edited remotely.
 */
class RemoteBridgeExecutor(
    private val gateway: BridgeDocumentGateway,
    private val json: Json = Json {
        encodeDefaults = true
        explicitNulls = false
    }
) {
    suspend fun execute(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        if (command.expiresAt > 0L && System.currentTimeMillis() > command.expiresAt) {
            return errorResponse(
                requestId = command.requestId,
                code = "BRIDGE_TIMEOUT",
                message = "Command expired before Android device could process it."
            )
        }

        return try {
            when (command.action) {
                "list_documents" -> handleListDocuments(command)
                "search_documents" -> handleSearchDocuments(command)
                "read_document" -> handleReadDocument(command)
                "create_document" -> handleCreateDocument(command)
                "update_document" -> handleUpdateDocument(command)
                "append_document" -> handleAppendDocument(command)
                "rename_document" -> handleRenameDocument(command)
                else -> errorResponse(
                    requestId = command.requestId,
                    code = "VALIDATION_ERROR",
                    message = "Unsupported bridge action: ${command.action}"
                )
            }
        } catch (t: Throwable) {
            errorResponse(
                requestId = command.requestId,
                code = "STORAGE_ERROR",
                message = t.message ?: "Local document storage failed."
            )
        }
    }

    private suspend fun handleListDocuments(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val folderFilter = command.payload.stringOrNull("folder")?.trim()?.takeIf { it.isNotEmpty() }
        val tagFilter = command.payload.stringOrNull("tag")?.trim()?.takeIf { it.isNotEmpty() }
        val favoritesOnly = command.payload.booleanOrDefault("favoritesOnly", false)
        val includeLocked = command.payload.booleanOrDefault("includeLocked", true)
        val limit = (command.payload.intOrNull("limit") ?: 50).coerceIn(1, 100)
        val offset = command.payload.stringOrNull("cursor")?.toIntOrNull()?.coerceAtLeast(0) ?: 0

        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val filtered = gateway.getAllDocuments()
            .asSequence()
            .filter { doc ->
                folderFilter == null ||
                    doc.folderId == folderFilter ||
                    foldersById[doc.folderId]?.name.equals(folderFilter, ignoreCase = true)
            }
            .filter { doc ->
                tagFilter == null || doc.tags.any { it.name.equals(tagFilter, ignoreCase = true) }
            }
            .filter { doc -> !favoritesOnly || doc.isFavorite }
            .filter { doc -> includeLocked || !doc.isLocked }
            .toList()

        val page = filtered.drop(offset).take(limit)
        val nextCursor = if (offset + page.size < filtered.size) (offset + page.size).toString() else null
        val summaries = page.map { it.toSummary(foldersById) }

        val data = buildJsonObject {
            put("documents", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(BridgeDocumentSummary.serializer()), summaries))
            if (nextCursor != null) {
                put("nextCursor", nextCursor)
            } else {
                put("nextCursor", kotlinx.serialization.json.JsonNull)
            }
            put("totalCount", filtered.size)
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private suspend fun handleSearchDocuments(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val query = command.payload.stringOrNull("query")?.trim().orEmpty()
        if (query.isEmpty()) {
            return errorResponse(command.requestId, "VALIDATION_ERROR", "Search query is required.")
        }
        val searchContent = command.payload.booleanOrDefault("searchContent", true)
        val includeSnippet = command.payload.booleanOrDefault("includeSnippet", true)
        val folderFilter = command.payload.stringOrNull("folder")?.trim()?.takeIf { it.isNotEmpty() }
        val tagFilter = command.payload.stringOrNull("tag")?.trim()?.takeIf { it.isNotEmpty() }
        val limit = (command.payload.intOrNull("limit") ?: 20).coerceIn(1, 50)

        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val qLower = query.lowercase()
        val matches = mutableListOf<BridgeSearchMatch>()

        for (doc in gateway.getAllDocuments()) {
            if (folderFilter != null &&
                doc.folderId != folderFilter &&
                !foldersById[doc.folderId]?.name.equals(folderFilter, ignoreCase = true)
            ) {
                continue
            }
            if (tagFilter != null && doc.tags.none { it.name.equals(tagFilter, ignoreCase = true) }) {
                continue
            }

            val nameMatched = doc.fullFileName.lowercase().contains(qLower) ||
                doc.title.lowercase().contains(qLower)

            // Locked notes must NEVER have their plaintext searched or leaked via snippets.
            var contentMatched = false
            var snippet: String? = null
            if (!doc.isLocked && searchContent) {
                val content = gateway.loadContent(doc.id).getOrNull()?.content ?: doc.localDraftContent
                val matchIdx = content.lowercase().indexOf(qLower)
                if (matchIdx >= 0) {
                    contentMatched = true
                    if (includeSnippet) {
                        val start = (matchIdx - 40).coerceAtLeast(0)
                        val end = (matchIdx + query.length + 80).coerceAtMost(content.length)
                        snippet = content.substring(start, end).replace(Regex("\\s+"), " ").trim()
                    }
                }
            }

            if (nameMatched || contentMatched) {
                matches.add(
                    BridgeSearchMatch(
                        id = doc.id,
                        name = doc.fullFileName,
                        extension = doc.extension,
                        folder = doc.folderId?.let { foldersById[it]?.name },
                        tags = doc.tags.map { it.name },
                        updatedAt = Instant.ofEpochMilli(doc.updatedAt).toString(),
                        sizeBytes = doc.sizeBytes,
                        isFavorite = doc.isFavorite,
                        isLocked = doc.isLocked,
                        snippet = if (doc.isLocked) null else snippet,
                        matchedIn = when {
                            nameMatched && contentMatched -> "both"
                            nameMatched -> "name"
                            else -> "content"
                        }
                    )
                )
                if (matches.size >= limit) break
            }
        }

        val data = buildJsonObject {
            put("matches", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(BridgeSearchMatch.serializer()), matches))
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private suspend fun handleReadDocument(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val docId = command.payload.stringOrNull("documentId")?.trim().orEmpty()
        if (docId.isEmpty()) {
            return errorResponse(command.requestId, "VALIDATION_ERROR", "documentId is required.")
        }
        val doc = gateway.getDocument(docId)
            ?: return errorResponse(command.requestId, "NOT_FOUND", "Document not found.")

        if (doc.isLocked) {
            return errorResponse(
                command.requestId,
                "DOCUMENT_LOCKED",
                "Document is protected by TxtPad lock and cannot be read remotely."
            )
        }

        val loaded = gateway.loadContent(docId).getOrElse { err ->
            return errorResponse(
                command.requestId,
                "STORAGE_ERROR",
                err.message ?: "Unable to read local document."
            )
        }
        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val resultDoc = BridgeDocumentWithContent(
            id = loaded.document.id,
            name = loaded.document.fullFileName,
            extension = loaded.document.extension,
            folder = loaded.document.folderId?.let { foldersById[it]?.name },
            tags = loaded.document.tags.map { it.name },
            updatedAt = Instant.ofEpochMilli(loaded.document.updatedAt).toString(),
            sizeBytes = loaded.document.sizeBytes,
            isFavorite = loaded.document.isFavorite,
            isLocked = false,
            content = loaded.content
        )

        val data = buildJsonObject {
            put("document", json.encodeToJsonElement(BridgeDocumentWithContent.serializer(), resultDoc))
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private suspend fun handleCreateDocument(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val name = command.payload.stringOrNull("name")?.trim().orEmpty()
        if (name.isEmpty() || name.contains("/") || name.contains("\\") || name.contains("..")) {
            return errorResponse(command.requestId, "VALIDATION_ERROR", "Invalid document name.")
        }
        val content = command.payload.stringOrNull("content") ?: ""
        val folderName = command.payload.stringOrNull("folder")?.trim()?.takeIf { it.isNotEmpty() }
        val tagNames = command.payload.stringList("tags")

        val folders = gateway.getAllFolders()
        val matchedFolderId = folderName?.let { target ->
            folders.firstOrNull { it.name.equals(target, ignoreCase = true) || it.id == target }?.id
        }

        val created = gateway.createDocument(
            title = name,
            content = content,
            folderId = matchedFolderId
        )

        if (tagNames.isNotEmpty()) {
            val resolvedTagIds = tagNames.map { gateway.createTag(it).id }.toSet()
            gateway.setDocumentTags(created.id, resolvedTagIds)
        }

        val refreshed = gateway.getDocument(created.id) ?: created
        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val data = buildJsonObject {
            put("document", json.encodeToJsonElement(BridgeDocumentSummary.serializer(), refreshed.toSummary(foldersById)))
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private suspend fun handleUpdateDocument(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val docId = command.payload.stringOrNull("documentId")?.trim().orEmpty()
        val content = command.payload.stringOrNull("content")
        val expectedUpdatedAt = command.payload.stringOrNull("expectedUpdatedAt")

        if (docId.isEmpty() || content == null) {
            return errorResponse(command.requestId, "VALIDATION_ERROR", "documentId and content are required.")
        }
        val doc = gateway.getDocument(docId)
            ?: return errorResponse(command.requestId, "NOT_FOUND", "Document not found.")

        if (doc.isLocked) {
            return errorResponse(command.requestId, "DOCUMENT_LOCKED", "Locked document cannot be modified remotely.")
        }

        if (!expectedUpdatedAt.isNullOrBlank()) {
            val currentIso = Instant.ofEpochMilli(doc.updatedAt).toString()
            if (currentIso != expectedUpdatedAt) {
                return errorResponse(
                    command.requestId,
                    "CONFLICT",
                    "Document was modified locally at $currentIso."
                )
            }
        }

        val updated = gateway.saveDocument(doc.id, doc.title, content).getOrElse { err ->
            return errorResponse(command.requestId, "STORAGE_ERROR", err.message ?: "Failed to save document.")
        }
        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val data = buildJsonObject {
            put("document", json.encodeToJsonElement(BridgeDocumentSummary.serializer(), updated.toSummary(foldersById)))
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private suspend fun handleAppendDocument(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val docId = command.payload.stringOrNull("documentId")?.trim().orEmpty()
        val addition = command.payload.stringOrNull("content").orEmpty()
        val separator = command.payload.stringOrNull("separator") ?: "\n"

        if (docId.isEmpty() || addition.isEmpty()) {
            return errorResponse(command.requestId, "VALIDATION_ERROR", "documentId and non-empty content are required.")
        }
        val doc = gateway.getDocument(docId)
            ?: return errorResponse(command.requestId, "NOT_FOUND", "Document not found.")

        if (doc.isLocked) {
            return errorResponse(command.requestId, "DOCUMENT_LOCKED", "Locked document cannot be modified remotely.")
        }

        val existingContent = gateway.loadContent(docId).getOrElse { err ->
            return errorResponse(command.requestId, "STORAGE_ERROR", err.message ?: "Failed to load document.")
        }.content

        val nextContent = if (existingContent.isEmpty()) addition else "$existingContent$separator$addition"
        val updated = gateway.saveDocument(doc.id, doc.title, nextContent).getOrElse { err ->
            return errorResponse(command.requestId, "STORAGE_ERROR", err.message ?: "Failed to save document.")
        }
        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val data = buildJsonObject {
            put("document", json.encodeToJsonElement(BridgeDocumentSummary.serializer(), updated.toSummary(foldersById)))
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private suspend fun handleRenameDocument(command: BridgeCommandEnvelope): BridgeCommandResponsePayload {
        val docId = command.payload.stringOrNull("documentId")?.trim().orEmpty()
        val newName = command.payload.stringOrNull("newName")?.trim().orEmpty()

        if (docId.isEmpty() || newName.isEmpty() || newName.contains("/") || newName.contains("\\") || newName.contains("..")) {
            return errorResponse(command.requestId, "VALIDATION_ERROR", "Invalid documentId or newName.")
        }
        val doc = gateway.getDocument(docId)
            ?: return errorResponse(command.requestId, "NOT_FOUND", "Document not found.")

        if (doc.isLocked) {
            return errorResponse(command.requestId, "DOCUMENT_LOCKED", "Locked document cannot be renamed remotely.")
        }

        val renamed = gateway.renameDocument(docId, newName).getOrElse { err ->
            return errorResponse(command.requestId, "STORAGE_ERROR", err.message ?: "Failed to rename document.")
        }
        val foldersById = gateway.getAllFolders().associateBy { it.id }
        val data = buildJsonObject {
            put("document", json.encodeToJsonElement(BridgeDocumentSummary.serializer(), renamed.toSummary(foldersById)))
        }
        return BridgeCommandResponsePayload(requestId = command.requestId, ok = true, data = data)
    }

    private fun TxtDocument.toSummary(foldersById: Map<String, FolderItem>): BridgeDocumentSummary {
        return BridgeDocumentSummary(
            id = id,
            name = fullFileName,
            extension = extension,
            folder = folderId?.let { foldersById[it]?.name },
            tags = tags.map { it.name },
            updatedAt = Instant.ofEpochMilli(updatedAt).toString(),
            sizeBytes = sizeBytes,
            isFavorite = isFavorite,
            isLocked = isLocked
        )
    }

    private fun errorResponse(
        requestId: String,
        code: String,
        message: String,
        retryable: Boolean = false
    ): BridgeCommandResponsePayload {
        return BridgeCommandResponsePayload(
            requestId = requestId,
            ok = false,
            error = BridgeErrorPayload(code = code, message = message, retryable = retryable)
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return if (prim.isString) prim.content else null
    }

    private fun JsonObject.booleanOrDefault(key: String, default: Boolean): Boolean {
        val prim = this[key] as? JsonPrimitive ?: return default
        return prim.booleanOrNull ?: default
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.intOrNull
    }

    private fun JsonObject.stringList(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            (elem as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}

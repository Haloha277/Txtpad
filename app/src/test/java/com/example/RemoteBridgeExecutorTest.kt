package com.example

import com.example.bridge.BridgeApiClient
import com.example.bridge.BridgeCommandEnvelope
import com.example.bridge.BridgeDocumentGateway
import com.example.bridge.RemoteBridgeExecutor
import com.example.data.repository.LoadedDocumentContent
import com.example.domain.model.FolderItem
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteBridgeExecutorTest {

    private class FakeGateway : BridgeDocumentGateway {
        val docs = linkedMapOf(
            "doc_1" to TxtDocument(
                id = "doc_1",
                title = "notes",
                extension = "txt",
                folderId = "folder_work",
                localDraftContent = "Hello from TxtPad local storage",
                sizeBytes = 31L,
                updatedAt = 1_765_800_000_000L,
                isFavorite = true,
                isLocked = false,
                tags = listOf(TagItem("t1", "work"))
            ),
            "doc_locked" to TxtDocument(
                id = "doc_locked",
                title = "vault_secret",
                extension = "txt",
                folderId = null,
                localDraftContent = "",
                encryptedPayload = "v1:iv:cipher",
                sizeBytes = 24L,
                updatedAt = 1_765_800_100_000L,
                isLocked = true
            )
        )
        val contents = mutableMapOf(
            "doc_1" to "Hello from TxtPad local storage",
            "doc_locked" to "SHOULD_NEVER_BE_READ"
        )
        val folders = listOf(FolderItem(id = "folder_work", name = "Work"))
        val tags = mutableMapOf("t1" to TagItem("t1", "work"))

        override suspend fun getAllDocuments(): List<TxtDocument> = docs.values.toList()
        override suspend fun getAllFolders(): List<FolderItem> = folders
        override suspend fun getAllTags(): List<TagItem> = tags.values.toList()
        override suspend fun getDocument(id: String): TxtDocument? = docs[id]
        override suspend fun loadContent(id: String): Result<LoadedDocumentContent> {
            val d = docs[id] ?: return Result.failure(IllegalArgumentException("Missing"))
            return Result.success(LoadedDocumentContent(d, contents[id].orEmpty()))
        }

        override suspend fun createDocument(title: String, content: String, folderId: String?): TxtDocument {
            val clean = title.removeSuffix(".txt")
            val id = "doc_${docs.size + 1}"
            val doc = TxtDocument(
                id = id,
                title = clean,
                folderId = folderId,
                localDraftContent = content,
                sizeBytes = content.toByteArray().size.toLong(),
                updatedAt = 1_765_800_200_000L
            )
            docs[id] = doc
            contents[id] = content
            return doc
        }

        override suspend fun saveDocument(id: String, title: String, content: String): Result<TxtDocument> {
            val existing = docs[id] ?: return Result.failure(IllegalArgumentException("Missing"))
            val updated = existing.copy(
                title = title.removeSuffix(".txt"),
                localDraftContent = content,
                sizeBytes = content.toByteArray().size.toLong(),
                updatedAt = existing.updatedAt + 1000L
            )
            docs[id] = updated
            contents[id] = content
            return Result.success(updated)
        }

        override suspend fun renameDocument(id: String, newTitle: String): Result<TxtDocument> {
            val existing = docs[id] ?: return Result.failure(IllegalArgumentException("Missing"))
            val updated = existing.copy(title = newTitle.removeSuffix(".txt"))
            docs[id] = updated
            return Result.success(updated)
        }

        override suspend fun createTag(name: String): TagItem {
            val item = TagItem(id = "t_${tags.size + 1}", name = name)
            tags[item.id] = item
            return item
        }

        override suspend fun setDocumentTags(documentId: String, tagIds: Set<String>) {
            val existing = docs[documentId] ?: return
            docs[documentId] = existing.copy(tags = tagIds.mapNotNull { tags[it] })
        }
    }

    @Test
    fun executesAllSevenActionsAndEnforcesLockedVaultProtection() = runTest {
        val gateway = FakeGateway()
        val executor = RemoteBridgeExecutor(gateway)

        // 1. list_documents
        val listRes = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_1",
                userId = "u1",
                deviceId = "d1",
                action = "list_documents"
            )
        )
        assertTrue(listRes.ok)
        assertEquals(2, listRes.data!!.jsonObject["documents"]!!.jsonArray.size)

        // 2. search_documents ignores locked content
        val searchLocked = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_2",
                userId = "u1",
                deviceId = "d1",
                action = "search_documents",
                payload = buildJsonObject { put("query", "SHOULD_NEVER_BE_READ") }
            )
        )
        assertTrue(searchLocked.ok)
        assertEquals(0, searchLocked.data!!.jsonObject["matches"]!!.jsonArray.size)

        // 3. read_document blocks locked doc
        val lockedRead = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_3",
                userId = "u1",
                deviceId = "d1",
                action = "read_document",
                payload = buildJsonObject { put("documentId", "doc_locked") }
            )
        )
        assertFalse(lockedRead.ok)
        assertEquals("DOCUMENT_LOCKED", lockedRead.error?.code)

        // 4. create_document + tags + folder resolution
        val createRes = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_4",
                userId = "u1",
                deviceId = "d1",
                action = "create_document",
                payload = buildJsonObject {
                    put("name", "sprint.txt")
                    put("content", "Line 1")
                    put("folder", "Work")
                    put("tags", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("urgent")) })
                }
            )
        )
        assertTrue(createRes.ok)
        val createdId = createRes.data!!.jsonObject["document"]!!.jsonObject["id"]!!.jsonPrimitive.content

        // 5. append_document
        val appendRes = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_5",
                userId = "u1",
                deviceId = "d1",
                action = "append_document",
                payload = buildJsonObject {
                    put("documentId", createdId)
                    put("content", "Line 2")
                }
            )
        )
        assertTrue(appendRes.ok)
        assertEquals("Line 1\nLine 2", gateway.contents[createdId])

        // 6. update_document
        val updateRes = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_6",
                userId = "u1",
                deviceId = "d1",
                action = "update_document",
                payload = buildJsonObject {
                    put("documentId", createdId)
                    put("content", "Replaced")
                }
            )
        )
        assertTrue(updateRes.ok)
        assertEquals("Replaced", gateway.contents[createdId])

        // 7. rename_document
        val renameRes = executor.execute(
            BridgeCommandEnvelope(
                requestId = "req_7",
                userId = "u1",
                deviceId = "d1",
                action = "rename_document",
                payload = buildJsonObject {
                    put("documentId", createdId)
                    put("newName", "sprint_final.txt")
                }
            )
        )
        assertTrue(renameRes.ok)
        assertEquals("sprint_final.txt", gateway.docs[createdId]?.fullFileName)
    }

    @Test
    fun normalizesValidHttpsAndLocalUrlsAndRejectsPlainHttpRemote() {
        assertEquals(
            "https://txtpad-mcp.vercel.app",
            BridgeApiClient.normalizeBaseUrl("https://txtpad-mcp.vercel.app/")
        )
        assertEquals(
            "http://10.0.2.2:8787",
            BridgeApiClient.normalizeBaseUrl("http://10.0.2.2:8787/")
        )
        var failed = false
        try {
            BridgeApiClient.normalizeBaseUrl("http://insecure-remote.example.com")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }
}

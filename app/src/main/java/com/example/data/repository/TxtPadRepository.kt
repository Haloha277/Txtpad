package com.example.data.repository

import android.net.Uri
import com.example.data.local.DocumentDao
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentTagCrossRef
import com.example.data.local.DocumentWithTags
import com.example.data.local.FolderDao
import com.example.data.local.FolderEntity
import com.example.data.local.LockCredentialsState
import com.example.data.local.SettingsDataStore
import com.example.data.local.TagDao
import com.example.data.local.TagEntity
import com.example.domain.model.AppSettings
import com.example.domain.model.BackupConflictResolution
import com.example.domain.model.BackupPreview
import com.example.domain.model.FolderItem
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import com.example.security.KeystoreCryptoManager
import com.example.storage.BackupDocumentRecord
import com.example.storage.BackupFolderRecord
import com.example.storage.BackupManifest
import com.example.storage.BackupTagRecord
import com.example.storage.ParsedBackupArchive
import com.example.storage.SafStorageManager
import com.example.storage.StorageFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class LoadedDocumentContent(
    val document: TxtDocument,
    val content: String,
    val warningMessage: String? = null
)

data class RestoreSummary(
    val restoredCount: Int,
    val skippedCount: Int,
    val renamedCount: Int
)

class TxtPadRepository(
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val tagDao: TagDao,
    private val settingsDataStore: SettingsDataStore,
    private val safStorageManager: SafStorageManager,
    private val cryptoManager: KeystoreCryptoManager
) {
    val documentsFlow: Flow<List<TxtDocument>> =
        documentDao.observeAllDocumentsWithTags().map { list -> list.map { it.toDomain() } }

    val foldersFlow: Flow<List<FolderItem>> =
        folderDao.observeAllFolders().map { list -> list.map { it.toDomain() } }

    val tagsFlow: Flow<List<TagItem>> =
        tagDao.observeAllTags().map { list -> list.map { it.toDomain() } }

    val settingsFlow: Flow<AppSettings> = settingsDataStore.settingsFlow

    val lockCredentialsFlow: Flow<LockCredentialsState> = settingsDataStore.lockCredentialsFlow

    fun observeDocument(id: String): Flow<TxtDocument?> =
        documentDao.observeDocumentWithTags(id).map { it?.toDomain() }

    suspend fun getDocument(id: String): TxtDocument? =
        documentDao.getDocumentWithTags(id)?.toDomain()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsDataStore.updateSettings(transform)
    }

    suspend fun hasPinConfigured(): Boolean =
        settingsDataStore.getLockCredentialsSnapshot().hasPinConfigured

    suspend fun setOrChangePin(newPin: String) {
        val (hash, salt) = cryptoManager.derivePinHash(newPin)
        settingsDataStore.savePinCredentials(hash, salt)
    }

    suspend fun verifyPin(candidate: String): Boolean {
        val creds = settingsDataStore.getLockCredentialsSnapshot()
        val ok = cryptoManager.verifyPin(candidate, creds.pinHash, creds.pinSalt)
        if (ok) {
            settingsDataStore.markAuthenticatedNow()
        }
        return ok
    }

    suspend fun markBiometricAuthenticated() {
        settingsDataStore.markAuthenticatedNow()
    }

    suspend fun clearAuthSession() {
        settingsDataStore.clearAuthenticationSession()
    }

    suspend fun isAuthSessionValid(timeoutSeconds: Int): Boolean {
        if (timeoutSeconds <= 0) return false
        val creds = settingsDataStore.getLockCredentialsSnapshot()
        if (!creds.hasPinConfigured) return true
        val elapsedMs = System.currentTimeMillis() - creds.lastAuthTimestamp
        return creds.lastAuthTimestamp > 0L && elapsedMs <= timeoutSeconds * 1000L
    }

    suspend fun createNewDocument(
        title: String = "Untitled",
        initialContent: String = "",
        folderId: String? = null
    ): TxtDocument {
        val settings = settingsDataStore.getSettingsSnapshot()
        val creds = settingsDataStore.getLockCredentialsSnapshot()
        val now = System.currentTimeMillis()
        val shouldLock = settings.lockNewByDefault && creds.hasPinConfigured
        val cleanTitle = stripExtension(title.ifBlank { "Untitled" })
        val id = UUID.randomUUID().toString()
        val sizeBytes = initialContent.toByteArray(Charsets.UTF_8).size.toLong()

        val entity = if (shouldLock) {
            DocumentEntity(
                id = id,
                title = cleanTitle,
                extension = settings.defaultExtension,
                safUri = null,
                folderId = folderId,
                contentPreview = "",
                localDraftContent = "",
                encryptedPayload = cryptoManager.encrypt(initialContent),
                isLocked = true,
                isFavorite = false,
                isDirty = true,
                sizeBytes = sizeBytes,
                encoding = "UTF-8",
                createdAt = now,
                updatedAt = now,
                lastOpenedAt = now
            )
        } else {
            DocumentEntity(
                id = id,
                title = cleanTitle,
                extension = settings.defaultExtension,
                safUri = null,
                folderId = folderId,
                contentPreview = buildPreview(initialContent),
                localDraftContent = initialContent,
                encryptedPayload = null,
                isLocked = false,
                isFavorite = false,
                isDirty = true,
                sizeBytes = sizeBytes,
                encoding = "UTF-8",
                createdAt = now,
                updatedAt = now,
                lastOpenedAt = now
            )
        }
        documentDao.upsertDocument(entity)
        return entity.toDomain()
    }

    suspend fun loadDocumentContent(documentId: String): Result<LoadedDocumentContent> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val docWithTags = documentDao.getDocumentWithTags(documentId)
                ?: return@withContext Result.failure(StorageFailure.FileMissing("Document record not found."))
            val doc = docWithTags.toDomain()
            val now = System.currentTimeMillis()
            documentDao.updateDocument(docWithTags.document.copy(lastOpenedAt = now))

            if (doc.isLocked) {
                val payload = doc.encryptedPayload
                val decrypted = if (payload.isNullOrBlank()) {
                    Result.success(doc.localDraftContent)
                } else {
                    cryptoManager.decrypt(payload)
                }
                return@withContext decrypted.map { plain ->
                    LoadedDocumentContent(
                        document = doc.copy(lastOpenedAt = now),
                        content = plain
                    )
                }
            }

            if (!doc.safUri.isNullOrBlank() && !doc.isDirty) {
                val uri = Uri.parse(doc.safUri)
                val external = safStorageManager.readTextFromUri(uri)
                if (external.isSuccess) {
                    val read = external.getOrThrow()
                    val refreshed = docWithTags.document.copy(
                        contentPreview = buildPreview(read.content),
                        localDraftContent = read.content,
                        sizeBytes = read.sizeBytes,
                        encoding = read.encoding,
                        lastOpenedAt = now
                    )
                    documentDao.updateDocument(refreshed)
                    return@withContext Result.success(
                        LoadedDocumentContent(
                            document = refreshed.toDomain(doc.tags),
                            content = read.content
                        )
                    )
                } else {
                    val warning = (external.exceptionOrNull() as? StorageFailure)?.userMessage
                        ?: "External storage unreachable; opened cached local copy."
                    return@withContext Result.success(
                        LoadedDocumentContent(
                            document = doc.copy(lastOpenedAt = now),
                            content = doc.localDraftContent,
                            warningMessage = warning
                        )
                    )
                }
            }

            Result.success(
                LoadedDocumentContent(
                    document = doc.copy(lastOpenedAt = now),
                    content = doc.localDraftContent
                )
            )
        }

    suspend fun saveDocumentChanges(
        documentId: String,
        title: String,
        content: String,
        writeExternalIfLinked: Boolean = true
    ): Result<TxtDocument> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val currentWithTags = documentDao.getDocumentWithTags(documentId)
            ?: return@withContext Result.failure(StorageFailure.FileMissing("Document no longer exists."))
        val current = currentWithTags.document
        val cleanTitle = stripExtension(title.ifBlank { current.title })
        val now = System.currentTimeMillis()
        val sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()

        if (current.isLocked) {
            val encrypted = cryptoManager.encrypt(content)
            val updated = current.copy(
                title = cleanTitle,
                contentPreview = "",
                localDraftContent = "",
                encryptedPayload = encrypted,
                isDirty = false,
                sizeBytes = sizeBytes,
                updatedAt = now
            )
            documentDao.updateDocument(updated)
            return@withContext Result.success(updated.toDomain(currentWithTags.tags.map { it.toDomain() }))
        }

        val uriString = current.safUri
        if (writeExternalIfLinked && !uriString.isNullOrBlank()) {
            val writeResult = safStorageManager.writeTextToUri(
                uri = Uri.parse(uriString),
                content = content,
                encoding = current.encoding
            )
            return@withContext if (writeResult.isSuccess) {
                val writtenSize = writeResult.getOrDefault(sizeBytes)
                val synced = current.copy(
                    title = cleanTitle,
                    contentPreview = buildPreview(content),
                    localDraftContent = content,
                    isDirty = false,
                    sizeBytes = writtenSize,
                    updatedAt = now
                )
                documentDao.updateDocument(synced)
                Result.success(synced.toDomain(currentWithTags.tags.map { it.toDomain() }))
            } else {
                val preservedDraft = current.copy(
                    title = cleanTitle,
                    contentPreview = buildPreview(content),
                    localDraftContent = content,
                    isDirty = true,
                    sizeBytes = sizeBytes,
                    updatedAt = now
                )
                documentDao.updateDocument(preservedDraft)
                Result.failure(
                    writeResult.exceptionOrNull()
                        ?: StorageFailure.WriteError("Failed to write to external file. Draft preserved locally.")
                )
            }
        }

        val draftEntity = current.copy(
            title = cleanTitle,
            contentPreview = buildPreview(content),
            localDraftContent = content,
            isDirty = true,
            sizeBytes = sizeBytes,
            updatedAt = now
        )
        documentDao.updateDocument(draftEntity)
        Result.success(draftEntity.toDomain(currentWithTags.tags.map { it.toDomain() }))
    }

    suspend fun bindExternalUriAndSave(
        documentId: String,
        targetUri: Uri,
        title: String,
        content: String
    ): Result<TxtDocument> {
        val currentWithTags = documentDao.getDocumentWithTags(documentId)
            ?: return Result.failure(StorageFailure.FileMissing("Document not found."))
        val current = currentWithTags.document
        safStorageManager.takePersistablePermission(targetUri, write = true)

        val writeResult = safStorageManager.writeTextToUri(targetUri, content, current.encoding)
        if (writeResult.isFailure) {
            return Result.failure(
                writeResult.exceptionOrNull()
                    ?: StorageFailure.WriteError("Unable to write document to chosen location.")
            )
        }

        val readMeta = safStorageManager.readTextFromUri(targetUri).getOrNull()
        val resolvedTitle = stripExtension(readMeta?.displayName ?: title)
        val now = System.currentTimeMillis()
        val updated = current.copy(
            title = resolvedTitle.ifBlank { stripExtension(title) },
            safUri = targetUri.toString(),
            contentPreview = if (current.isLocked) "" else buildPreview(content),
            localDraftContent = if (current.isLocked) "" else content,
            encryptedPayload = if (current.isLocked) cryptoManager.encrypt(content) else null,
            isDirty = false,
            sizeBytes = writeResult.getOrDefault(content.toByteArray().size.toLong()),
            updatedAt = now
        )
        documentDao.updateDocument(updated)
        return Result.success(updated.toDomain(currentWithTags.tags.map { it.toDomain() }))
    }

    suspend fun saveToDefaultTreeIfConfigured(
        documentId: String,
        title: String,
        content: String
    ): Result<TxtDocument>? {
        val treeUriStr = settingsDataStore.getSettingsSnapshot().defaultTreeUri ?: return null
        val treeUri = Uri.parse(treeUriStr)
        val created = safStorageManager.createDocumentInTree(treeUri, title, content)
        return if (created.isSuccess) {
            bindExternalUriAndSave(documentId, created.getOrThrow(), title, content)
        } else {
            Result.failure(created.exceptionOrNull() ?: StorageFailure.PermissionRevoked())
        }
    }

    suspend fun importFromUri(uri: Uri, folderId: String? = null): Result<TxtDocument> {
        safStorageManager.takePersistablePermission(uri, write = true)
        val existing = documentDao.findBySafUri(uri.toString())
        val readResult = safStorageManager.readTextFromUri(uri)
        if (readResult.isFailure) {
            return Result.failure(
                readResult.exceptionOrNull() ?: StorageFailure.UnsupportedFormat()
            )
        }
        val data = readResult.getOrThrow()
        val now = System.currentTimeMillis()
        val cleanTitle = stripExtension(data.displayName)
        val ext = extractExtension(data.displayName)

        if (existing != null) {
            val updated = existing.copy(
                title = cleanTitle,
                extension = ext,
                contentPreview = if (existing.isLocked) "" else buildPreview(data.content),
                localDraftContent = if (existing.isLocked) "" else data.content,
                sizeBytes = data.sizeBytes,
                encoding = data.encoding,
                isDirty = false,
                updatedAt = now,
                lastOpenedAt = now
            )
            documentDao.updateDocument(updated)
            val tags = documentDao.getDocumentWithTags(updated.id)?.tags?.map { it.toDomain() }.orEmpty()
            return Result.success(updated.toDomain(tags))
        }

        val entity = DocumentEntity(
            id = UUID.randomUUID().toString(),
            title = cleanTitle,
            extension = ext,
            safUri = uri.toString(),
            folderId = folderId,
            contentPreview = buildPreview(data.content),
            localDraftContent = data.content,
            encryptedPayload = null,
            isLocked = false,
            isFavorite = false,
            isDirty = false,
            sizeBytes = data.sizeBytes,
            encoding = data.encoding,
            createdAt = now,
            updatedAt = now,
            lastOpenedAt = now
        )
        documentDao.upsertDocument(entity)
        return Result.success(entity.toDomain())
    }

    suspend fun renameDocument(documentId: String, newTitle: String): Result<TxtDocument> {
        val withTags = documentDao.getDocumentWithTags(documentId)
            ?: return Result.failure(StorageFailure.FileMissing("Document not found."))
        val clean = stripExtension(newTitle.trim())
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Filename cannot be empty."))
        }
        val updated = withTags.document.copy(
            title = clean,
            updatedAt = System.currentTimeMillis()
        )
        documentDao.updateDocument(updated)
        return Result.success(updated.toDomain(withTags.tags.map { it.toDomain() }))
    }

    suspend fun duplicateDocument(documentId: String): Result<TxtDocument> {
        val withTags = documentDao.getDocumentWithTags(documentId)
            ?: return Result.failure(StorageFailure.FileMissing("Document not found."))
        val source = withTags.document
        val now = System.currentTimeMillis()
        val copyId = UUID.randomUUID().toString()
        val copyEntity = source.copy(
            id = copyId,
            title = "${source.title} (Copy)",
            safUri = null,
            isDirty = !source.isLocked,
            createdAt = now,
            updatedAt = now,
            lastOpenedAt = now
        )
        documentDao.upsertDocument(copyEntity)
        withTags.tags.forEach { tag ->
            documentDao.insertDocumentTagCrossRef(DocumentTagCrossRef(copyId, tag.id))
        }
        return Result.success(copyEntity.toDomain(withTags.tags.map { it.toDomain() }))
    }

    suspend fun moveDocument(documentId: String, targetFolderId: String?) {
        val doc = documentDao.getDocumentWithTags(documentId)?.document ?: return
        documentDao.updateDocument(
            doc.copy(folderId = targetFolderId, updatedAt = System.currentTimeMillis())
        )
    }

    suspend fun toggleFavorite(documentId: String) {
        val doc = documentDao.getDocumentWithTags(documentId)?.document ?: return
        documentDao.updateDocument(doc.copy(isFavorite = !doc.isFavorite))
    }

    suspend fun lockDocument(documentId: String, currentPlaintext: String? = null): Result<TxtDocument> {
        val creds = settingsDataStore.getLockCredentialsSnapshot()
        if (!creds.hasPinConfigured) {
            return Result.failure(IllegalStateException("Configure a PIN or password before locking documents."))
        }
        val withTags = documentDao.getDocumentWithTags(documentId)
            ?: return Result.failure(StorageFailure.FileMissing("Document not found."))
        val doc = withTags.document
        if (doc.isLocked) return Result.success(withTags.toDomain())

        val plaintext = currentPlaintext ?: loadDocumentContent(documentId).getOrNull()?.content ?: doc.localDraftContent
        val encrypted = cryptoManager.encrypt(plaintext)
        val lockedEntity = doc.copy(
            isLocked = true,
            encryptedPayload = encrypted,
            localDraftContent = "",
            contentPreview = "",
            isDirty = false,
            updatedAt = System.currentTimeMillis()
        )
        documentDao.updateDocument(lockedEntity)
        return Result.success(lockedEntity.toDomain(withTags.tags.map { it.toDomain() }))
    }

    suspend fun unlockDocument(documentId: String): Result<TxtDocument> {
        val withTags = documentDao.getDocumentWithTags(documentId)
            ?: return Result.failure(StorageFailure.FileMissing("Document not found."))
        val doc = withTags.document
        if (!doc.isLocked) return Result.success(withTags.toDomain())

        val payload = doc.encryptedPayload
        val plaintext = if (payload.isNullOrBlank()) {
            doc.localDraftContent
        } else {
            cryptoManager.decrypt(payload).getOrElse { return Result.failure(it) }
        }
        val unlockedEntity = doc.copy(
            isLocked = false,
            encryptedPayload = null,
            localDraftContent = plaintext,
            contentPreview = buildPreview(plaintext),
            isDirty = doc.safUri == null,
            updatedAt = System.currentTimeMillis()
        )
        documentDao.updateDocument(unlockedEntity)
        return Result.success(unlockedEntity.toDomain(withTags.tags.map { it.toDomain() }))
    }

    suspend fun exportDecryptedCopyToUri(
        documentId: String,
        targetUri: Uri
    ): Result<Long> {
        val loaded = loadDocumentContent(documentId).getOrElse { return Result.failure(it) }
        safStorageManager.takePersistablePermission(targetUri, write = true)
        return safStorageManager.writeTextToUri(targetUri, loaded.content, loaded.document.encoding)
    }

    suspend fun deleteDocument(documentId: String, deleteExternalFile: Boolean = false) {
        val doc = documentDao.getDocumentWithTags(documentId)?.document
        val uriStr = doc?.safUri
        if (deleteExternalFile && !uriStr.isNullOrBlank()) {
            safStorageManager.deleteExternalDocument(Uri.parse(uriStr))
        }
        documentDao.deleteDocumentById(documentId)
    }

    suspend fun createFolder(name: String, parentId: String? = null, colorIndex: Int = 0): FolderItem {
        val entity = FolderEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifEmpty { "New Folder" },
            parentId = parentId,
            colorIndex = colorIndex,
            createdAt = System.currentTimeMillis()
        )
        folderDao.upsertFolder(entity)
        return entity.toDomain()
    }

    suspend fun renameFolder(folderId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            folderDao.renameFolder(folderId, trimmed)
        }
    }

    suspend fun deleteFolder(folderId: String) {
        val folders = folderDao.getAllFoldersSnapshot()
        val deleted = folders.firstOrNull { it.id == folderId }
        folderDao.reparentChildFolders(folderId, deleted?.parentId)
        documentDao.detachDocumentsFromFolder(folderId)
        folderDao.deleteFolderById(folderId)
    }

    suspend fun createTag(name: String, colorIndex: Int = 0): TagItem {
        val trimmed = name.trim()
        val existing = tagDao.getAllTagsSnapshot().firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        if (existing != null) return existing.toDomain()
        val entity = TagEntity(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            colorIndex = colorIndex
        )
        tagDao.upsertTag(entity)
        return entity.toDomain()
    }

    suspend fun deleteTag(tagId: String) {
        tagDao.deleteTagById(tagId)
    }

    suspend fun setDocumentTags(documentId: String, tagIds: Set<String>) {
        documentDao.clearTagsForDocument(documentId)
        tagIds.forEach { tagId ->
            documentDao.insertDocumentTagCrossRef(DocumentTagCrossRef(documentId, tagId))
        }
    }

    suspend fun clearSyncedTemporaryDrafts(): Int {
        return documentDao.clearSyncedDrafts()
    }

    suspend fun prepareShareUri(documentId: String): Result<Uri> {
        val loaded = loadDocumentContent(documentId).getOrElse { return Result.failure(it) }
        return runCatching {
            safStorageManager.createShareableTxtUri(loaded.document.fullFileName, loaded.content)
        }
    }

    suspend fun exportBackupZip(
        targetZipUri: Uri,
        selectedDocumentIds: Set<String>
    ): Result<Long> {
        val allDocs = documentDao.getAllDocumentsSnapshot()
            .filter { selectedDocumentIds.isEmpty() || it.id in selectedDocumentIds }
        val allFolders = folderDao.getAllFoldersSnapshot()
        val allTags = tagDao.getAllTagsSnapshot()
        val plaintextMap = mutableMapOf<String, String>()
        val backupDocs = mutableListOf<BackupDocumentRecord>()

        for (doc in allDocs) {
            val withTags = documentDao.getDocumentWithTags(doc.id)
            val tagIds = withTags?.tags?.map { it.id }.orEmpty()
            val entryName = "documents/${doc.id}_${doc.title.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.${doc.extension}"
            if (!doc.isLocked) {
                val content = loadDocumentContent(doc.id).getOrNull()?.content ?: doc.localDraftContent
                plaintextMap[doc.id] = content
            }
            backupDocs.add(
                BackupDocumentRecord(
                    id = doc.id,
                    title = doc.title,
                    extension = doc.extension,
                    folderId = doc.folderId,
                    isFavorite = doc.isFavorite,
                    isLocked = doc.isLocked,
                    encoding = doc.encoding,
                    createdAt = doc.createdAt,
                    updatedAt = doc.updatedAt,
                    tagIds = tagIds,
                    zipEntryName = entryName,
                    encryptedPayload = doc.encryptedPayload
                )
            )
        }

        val manifest = BackupManifest(
            schemaVersion = 1,
            exportedAt = System.currentTimeMillis(),
            folders = allFolders.map {
                BackupFolderRecord(it.id, it.name, it.parentId, it.colorIndex, it.createdAt)
            },
            tags = allTags.map {
                BackupTagRecord(it.id, it.name, it.colorIndex)
            },
            documents = backupDocs
        )
        return safStorageManager.exportBackupZip(targetZipUri, manifest, plaintextMap)
    }

    suspend fun inspectBackupZip(sourceZipUri: Uri): Result<Pair<BackupPreview, ParsedBackupArchive>> {
        val parsed = safStorageManager.parseBackupZip(sourceZipUri).getOrElse {
            return Result.failure(it)
        }
        val existingTitles = documentDao.getAllDocumentsSnapshot()
            .map { "${it.title}.${it.extension}".lowercase() }
            .toSet()

        val duplicates = parsed.manifest.documents
            .map { "${it.title}.${it.extension}" }
            .filter { it.lowercase() in existingTitles }

        val preview = BackupPreview(
            backupUri = sourceZipUri.toString(),
            documentCount = parsed.manifest.documents.size,
            folderCount = parsed.manifest.folders.size,
            tagCount = parsed.manifest.tags.size,
            duplicateTitles = duplicates
        )
        return Result.success(preview to parsed)
    }

    suspend fun restoreFromBackup(
        archive: ParsedBackupArchive,
        resolution: BackupConflictResolution
    ): RestoreSummary {
        archive.manifest.folders.forEach { folder ->
            folderDao.upsertFolder(
                FolderEntity(folder.id, folder.name, folder.parentId, folder.colorIndex, folder.createdAt)
            )
        }
        archive.manifest.tags.forEach { tag ->
            tagDao.upsertTag(TagEntity(tag.id, tag.name, tag.colorIndex))
        }

        var restored = 0
        var skipped = 0
        var renamed = 0
        val now = System.currentTimeMillis()

        for (doc in archive.manifest.documents) {
            val existingByTitle = documentDao.findByTitle(doc.title)
            val content = archive.documentContents[doc.zipEntryName] ?: ""

            if (existingByTitle != null) {
                when (resolution) {
                    BackupConflictResolution.SKIP -> {
                        skipped++
                        continue
                    }
                    BackupConflictResolution.OVERWRITE -> {
                        val updated = existingByTitle.copy(
                            extension = doc.extension,
                            folderId = doc.folderId,
                            isFavorite = doc.isFavorite,
                            isLocked = doc.isLocked,
                            encryptedPayload = doc.encryptedPayload,
                            localDraftContent = if (doc.isLocked) "" else content,
                            contentPreview = if (doc.isLocked) "" else buildPreview(content),
                            isDirty = !doc.isLocked,
                            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
                            encoding = doc.encoding,
                            updatedAt = now
                        )
                        documentDao.upsertDocument(updated)
                        doc.tagIds.forEach { tid ->
                            documentDao.insertDocumentTagCrossRef(DocumentTagCrossRef(updated.id, tid))
                        }
                        restored++
                    }
                    BackupConflictResolution.KEEP_BOTH -> {
                        val newId = UUID.randomUUID().toString()
                        val newTitle = "${doc.title} (Restored)"
                        val inserted = DocumentEntity(
                            id = newId,
                            title = newTitle,
                            extension = doc.extension,
                            safUri = null,
                            folderId = doc.folderId,
                            contentPreview = if (doc.isLocked) "" else buildPreview(content),
                            localDraftContent = if (doc.isLocked) "" else content,
                            encryptedPayload = doc.encryptedPayload,
                            isLocked = doc.isLocked,
                            isFavorite = doc.isFavorite,
                            isDirty = !doc.isLocked,
                            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
                            encoding = doc.encoding,
                            createdAt = doc.createdAt.takeIf { it > 0 } ?: now,
                            updatedAt = now,
                            lastOpenedAt = now
                        )
                        documentDao.upsertDocument(inserted)
                        doc.tagIds.forEach { tid ->
                            documentDao.insertDocumentTagCrossRef(DocumentTagCrossRef(newId, tid))
                        }
                        restored++
                        renamed++
                    }
                }
            } else {
                val inserted = DocumentEntity(
                    id = doc.id,
                    title = doc.title,
                    extension = doc.extension,
                    safUri = null,
                    folderId = doc.folderId,
                    contentPreview = if (doc.isLocked) "" else buildPreview(content),
                    localDraftContent = if (doc.isLocked) "" else content,
                    encryptedPayload = doc.encryptedPayload,
                    isLocked = doc.isLocked,
                    isFavorite = doc.isFavorite,
                    isDirty = !doc.isLocked,
                    sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
                    encoding = doc.encoding,
                    createdAt = doc.createdAt.takeIf { it > 0 } ?: now,
                    updatedAt = doc.updatedAt.takeIf { it > 0 } ?: now,
                    lastOpenedAt = now
                )
                documentDao.upsertDocument(inserted)
                doc.tagIds.forEach { tid ->
                    documentDao.insertDocumentTagCrossRef(DocumentTagCrossRef(doc.id, tid))
                }
                restored++
            }
        }
        return RestoreSummary(restoredCount = restored, skippedCount = skipped, renamedCount = renamed)
    }

    private fun buildPreview(content: String): String {
        return content.take(360).replace(Regex("\\s+"), " ").trim().take(180)
    }

    private fun stripExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }

    private fun extractExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot in 1 until name.length - 1) name.substring(dot + 1).lowercase() else "txt"
    }

    private fun DocumentWithTags.toDomain(): TxtDocument =
        document.toDomain(tags.map { it.toDomain() })

    private fun DocumentEntity.toDomain(tagItems: List<TagItem> = emptyList()): TxtDocument =
        TxtDocument(
            id = id,
            title = title,
            extension = extension,
            safUri = safUri,
            folderId = folderId,
            contentPreview = if (isLocked) "" else contentPreview,
            localDraftContent = if (isLocked) "" else localDraftContent,
            encryptedPayload = encryptedPayload,
            isLocked = isLocked,
            isFavorite = isFavorite,
            isDirty = isDirty,
            sizeBytes = sizeBytes,
            encoding = encoding,
            createdAt = createdAt,
            updatedAt = updatedAt,
            lastOpenedAt = lastOpenedAt,
            tags = tagItems
        )

    private fun FolderEntity.toDomain(): FolderItem =
        FolderItem(id = id, name = name, parentId = parentId, colorIndex = colorIndex, createdAt = createdAt)

    private fun TagEntity.toDomain(): TagItem =
        TagItem(id = id, name = name, colorIndex = colorIndex)
}

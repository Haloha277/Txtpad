package com.example.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SafReadResult(
    val content: String,
    val displayName: String,
    val sizeBytes: Long,
    val encoding: String
)

sealed class StorageFailure(val userMessage: String) : Exception(userMessage) {
    class PermissionRevoked(message: String = "Permission to access this external file was revoked. Re-grant access or export a copy.") :
        StorageFailure(message)
    class FileMissing(message: String = "The external file could not be found. It may have been moved or deleted.") :
        StorageFailure(message)
    class UnsupportedFormat(message: String = "Unsupported file format. Only plain-text (.txt) documents can be opened here.") :
        StorageFailure(message)
    class CorruptedBackup(message: String = "This backup file is invalid or corrupted.") :
        StorageFailure(message)
    class WriteError(message: String) : StorageFailure(message)
}

@Serializable
data class BackupDocumentRecord(
    val id: String,
    val title: String,
    val extension: String,
    val folderId: String? = null,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val encoding: String = "UTF-8",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val tagIds: List<String> = emptyList(),
    val zipEntryName: String,
    val encryptedPayload: String? = null
)

@Serializable
data class BackupFolderRecord(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val colorIndex: Int = 0,
    val createdAt: Long = 0L
)

@Serializable
data class BackupTagRecord(
    val id: String,
    val name: String,
    val colorIndex: Int = 0
)

@Serializable
data class BackupManifest(
    val schemaVersion: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val folders: List<BackupFolderRecord> = emptyList(),
    val tags: List<BackupTagRecord> = emptyList(),
    val documents: List<BackupDocumentRecord> = emptyList()
)

data class ParsedBackupArchive(
    val manifest: BackupManifest,
    val documentContents: Map<String, String>
)

class SafStorageManager(private val context: Context) {

    private val uriMutexes = ConcurrentHashMap<String, Mutex>()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private fun mutexFor(uriString: String): Mutex =
        uriMutexes.computeIfAbsent(uriString) { Mutex() }

    fun takePersistablePermission(uri: Uri, write: Boolean = true): Boolean {
        val flags = if (write) {
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        } else {
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        return try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
            true
        } catch (_: SecurityException) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }

    fun hasPersistedUriAccess(uriString: String): Boolean {
        val uri = Uri.parse(uriString)
        val hasPersisted = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (hasPersisted) return true
        return try {
            DocumentFile.fromSingleUri(context, uri)?.canRead() == true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun readTextFromUri(uri: Uri): Result<SafReadResult> = withContext(Dispatchers.IO) {
        mutexFor(uri.toString()).withLock {
            runCatching {
                val resolver = context.contentResolver
                val meta = queryMeta(uri)
                val name = meta.first ?: "Imported.txt"
                if (!isSupportedTextFile(uri, name)) {
                    throw StorageFailure.UnsupportedFormat()
                }
                val bytes = try {
                    resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw StorageFailure.FileMissing()
                } catch (e: SecurityException) {
                    throw StorageFailure.PermissionRevoked()
                } catch (e: FileNotFoundException) {
                    throw StorageFailure.FileMissing()
                }

                val (decoded, encoding) = decodeBytesWithEncoding(bytes)
                SafReadResult(
                    content = decoded,
                    displayName = name,
                    sizeBytes = bytes.size.toLong(),
                    encoding = encoding
                )
            }
        }
    }

    suspend fun writeTextToUri(
        uri: Uri,
        content: String,
        encoding: String = "UTF-8"
    ): Result<Long> = withContext(Dispatchers.IO) {
        mutexFor(uri.toString()).withLock {
            runCatching {
                val charset = resolveCharset(encoding)
                val bytes = content.toByteArray(charset)
                val resolver = context.contentResolver
                try {
                    val stream = resolver.openOutputStream(uri, "wt")
                        ?: resolver.openOutputStream(uri, "w")
                        ?: throw StorageFailure.FileMissing()
                    stream.use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                } catch (e: SecurityException) {
                    throw StorageFailure.PermissionRevoked()
                } catch (e: FileNotFoundException) {
                    throw StorageFailure.FileMissing()
                } catch (e: StorageFailure) {
                    throw e
                } catch (e: Exception) {
                    throw StorageFailure.WriteError(e.message ?: "Unable to write to document")
                }
                bytes.size.toLong()
            }
        }
    }

    suspend fun createDocumentInTree(
        treeUri: Uri,
        fileName: String,
        content: String,
        encoding: String = "UTF-8"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val tree = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw StorageFailure.PermissionRevoked("Selected default folder is no longer accessible.")
            if (!tree.canWrite()) {
                throw StorageFailure.PermissionRevoked("Write access to the selected folder was revoked.")
            }
            val normalizedName = if (fileName.endsWith(".txt", ignoreCase = true)) fileName else "$fileName.txt"
            val created = tree.createFile("text/plain", normalizedName)
                ?: throw StorageFailure.WriteError("Could not create $normalizedName in the selected folder.")
            writeTextToUri(created.uri, content, encoding).getOrThrow()
            created.uri
        }
    }

    suspend fun deleteExternalDocument(uri: Uri): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = DocumentFile.fromSingleUri(context, uri)
            if (doc != null && doc.exists()) {
                doc.delete()
            } else {
                false
            }
        }
    }

    fun resolveTreeDisplayName(treeUriString: String?): String? {
        if (treeUriString.isNullOrBlank()) return null
        return try {
            val uri = Uri.parse(treeUriString)
            DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment
        } catch (_: Exception) {
            null
        }
    }

    suspend fun createShareableTxtUri(fileName: String, content: String): Uri =
        withContext(Dispatchers.IO) {
            val shareDir = File(context.cacheDir, "shared_txt").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val finalName = if (safeName.endsWith(".txt", ignoreCase = true)) safeName else "$safeName.txt"
            val outFile = File(shareDir, finalName)
            outFile.writeText(content, Charsets.UTF_8)
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
        }

    suspend fun exportBackupZip(
        targetZipUri: Uri,
        manifest: BackupManifest,
        plaintextContents: Map<String, String>
    ): Result<Long> = withContext(Dispatchers.IO) {
        mutexFor(targetZipUri.toString()).withLock {
            runCatching {
                val manifestJson = json.encodeToString(BackupManifest.serializer(), manifest)
                val outStream = context.contentResolver.openOutputStream(targetZipUri, "wt")
                    ?: context.contentResolver.openOutputStream(targetZipUri, "w")
                    ?: throw StorageFailure.WriteError("Cannot open backup destination")

                outStream.use { rawOut ->
                    ZipOutputStream(rawOut).use { zip ->
                        zip.putNextEntry(ZipEntry("manifest.json"))
                        zip.write(manifestJson.toByteArray(Charsets.UTF_8))
                        zip.closeEntry()

                        manifest.documents.forEach { doc ->
                            if (!doc.isLocked) {
                                val text = plaintextContents[doc.id] ?: ""
                                zip.putNextEntry(ZipEntry(doc.zipEntryName))
                                zip.write(text.toByteArray(Charsets.UTF_8))
                                zip.closeEntry()
                            }
                        }
                        zip.finish()
                    }
                }
                queryMeta(targetZipUri).second.coerceAtLeast(manifestJson.length.toLong())
            }
        }
    }

    suspend fun parseBackupZip(sourceZipUri: Uri): Result<ParsedBackupArchive> =
        withContext(Dispatchers.IO) {
            runCatching {
                val inputStream = context.contentResolver.openInputStream(sourceZipUri)
                    ?: throw StorageFailure.CorruptedBackup()

                var manifestJson: String? = null
                val entryTexts = mutableMapOf<String, String>()

                inputStream.use { raw ->
                    ZipInputStream(raw).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val buffer = ByteArrayOutputStream()
                                val chunk = ByteArray(4096)
                                var read: Int
                                while (zip.read(chunk).also { read = it } != -1) {
                                    buffer.write(chunk, 0, read)
                                }
                                val text = buffer.toString(Charsets.UTF_8.name())
                                if (entry.name == "manifest.json") {
                                    manifestJson = text
                                } else {
                                    entryTexts[entry.name] = text
                                }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                    }
                }

                val rawManifest = manifestJson ?: throw StorageFailure.CorruptedBackup()
                val manifest = try {
                    json.decodeFromString(BackupManifest.serializer(), rawManifest)
                } catch (_: Exception) {
                    throw StorageFailure.CorruptedBackup()
                }
                ParsedBackupArchive(manifest = manifest, documentContents = entryTexts)
            }
        }

    private fun queryMeta(uri: Uri): Pair<String?, Long> {
        var name: String? = null
        var size = 0L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
            // Fallback to DocumentFile below
        }
        if (name == null) {
            name = DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment
        }
        return name to size
    }

    private fun isSupportedTextFile(uri: Uri, displayName: String): Boolean {
        val mime = context.contentResolver.getType(uri)?.lowercase() ?: ""
        if (mime.startsWith("text/")) return true
        val lowerName = displayName.lowercase()
        val allowedExt = listOf(".txt", ".md", ".log", ".csv", ".json", ".xml", ".ini", ".cfg")
        if (allowedExt.any { lowerName.endsWith(it) }) return true
        return mime == "application/octet-stream" && lowerName.endsWith(".txt")
    }

    private fun decodeBytesWithEncoding(bytes: ByteArray): Pair<String, String> {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8) to "UTF-8 BOM"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE) to "UTF-16BE"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE) to "UTF-16LE"
        }
        return String(bytes, Charsets.UTF_8) to "UTF-8"
    }

    private fun resolveCharset(encoding: String): Charset = when (encoding.uppercase()) {
        "UTF-16BE" -> Charsets.UTF_16BE
        "UTF-16LE" -> Charsets.UTF_16LE
        "ISO-8859-1" -> Charsets.ISO_8859_1
        else -> Charsets.UTF_8
    }
}

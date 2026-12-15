package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocumentsWithTags(): Flow<List<DocumentWithTags>>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id")
    fun observeDocumentWithTags(id: String): Flow<DocumentWithTags?>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocumentWithTags(id: String): DocumentWithTags?

    @Query("SELECT * FROM documents")
    suspend fun getAllDocumentsSnapshot(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE title = :title COLLATE NOCASE LIMIT 1")
    suspend fun findByTitle(title: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE safUri = :uri LIMIT 1")
    suspend fun findBySafUri(uri: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: DocumentEntity)

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocumentById(id: String)

    @Query("UPDATE documents SET localDraftContent = '' WHERE isDirty = 0 AND safUri IS NOT NULL AND isLocked = 0")
    suspend fun clearSyncedDrafts(): Int

    @Query("UPDATE documents SET folderId = NULL WHERE folderId = :folderId")
    suspend fun detachDocumentsFromFolder(folderId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDocumentTagCrossRef(crossRef: DocumentTagCrossRef)

    @Query("DELETE FROM document_tag_cross_ref WHERE documentId = :documentId")
    suspend fun clearTagsForDocument(documentId: String)

    @Query("DELETE FROM document_tag_cross_ref WHERE documentId = :documentId AND tagId = :tagId")
    suspend fun removeTagFromDocument(documentId: String, tagId: String)
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name ASC")
    fun observeAllFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun getAllFoldersSnapshot(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: FolderEntity)

    @Query("UPDATE folders SET name = :newName WHERE id = :folderId")
    suspend fun renameFolder(folderId: String, newName: String)

    @Query("UPDATE folders SET parentId = :newParentId WHERE parentId = :oldParentId")
    suspend fun reparentChildFolders(oldParentId: String, newParentId: String?)

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteFolderById(folderId: String)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun observeAllTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags")
    suspend fun getAllTagsSnapshot(): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTag(tag: TagEntity)

    @Delete
    suspend fun deleteTag(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun deleteTagById(tagId: String)
}

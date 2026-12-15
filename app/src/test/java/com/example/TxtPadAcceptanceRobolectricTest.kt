package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SettingsDataStore
import com.example.data.local.TxtPadDatabase
import com.example.data.repository.TxtPadRepository
import com.example.domain.model.BackupConflictResolution
import com.example.security.KeystoreCryptoManager
import com.example.storage.SafStorageManager
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TxtPadAcceptanceRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: TxtPadDatabase
    private lateinit var settingsStore: SettingsDataStore
    private lateinit var storageManager: SafStorageManager
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var repository: TxtPadRepository
    private lateinit var tempDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TxtPadDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsDataStore(context)
        storageManager = SafStorageManager(context)
        cryptoManager = KeystoreCryptoManager()
        repository = TxtPadRepository(
            documentDao = db.documentDao(),
            folderDao = db.folderDao(),
            tagDao = db.tagDao(),
            settingsDataStore = settingsStore,
            safStorageManager = storageManager,
            cryptoManager = cryptoManager
        )
        tempDir = File(context.filesDir, "qa_saf_sim").apply { mkdirs() }
    }

    @After
    fun teardown() {
        db.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `qa tests 1 to 5 create bind external file autosave and survive reload`() = runBlocking {
        // Test 1: Create new TXT document & write text
        val doc = repository.createNewDocument(title = "MeetingNotes", initialContent = "Draft line 1\n")
        assertTrue(doc.isDirty)

        // Test 2 & 3: Bind external URI and verify real file contains text
        val realFile = File(tempDir, "MeetingNotes.txt")
        val uri = Uri.fromFile(realFile)
        val bound = repository.bindExternalUriAndSave(doc.id, uri, doc.title, "Draft line 1\nLine 2").getOrThrow()
        assertFalse(bound.isDirty)
        assertEquals("Draft line 1\nLine 2", realFile.readText(Charsets.UTF_8))

        // Test 4: Subsequent autosave updates the same external file
        val updatedContent = "Draft line 1\nLine 2\nCatatan Bahasa Indonesia: selesai!"
        repository.saveDocumentChanges(doc.id, "MeetingNotes", updatedContent, writeExternalIfLinked = true).getOrThrow()
        assertEquals(updatedContent, realFile.readText(Charsets.UTF_8))

        // Test 5: Re-read from repository confirms persistence
        val reloaded = repository.loadDocumentContent(doc.id).getOrThrow()
        assertEquals(updatedContent, reloaded.content)
    }

    @Test
    fun `qa test 6 and 7 import rename duplicate move folder and delete`() = runBlocking {
        val extFile = File(tempDir, "ExternalNote.txt")
        extFile.writeText("Imported plain text content", Charsets.UTF_8)

        val imported = repository.importFromUri(Uri.fromFile(extFile)).getOrThrow()
        assertEquals("ExternalNote", imported.title)

        val folder = repository.createFolder("Work")
        repository.moveDocument(imported.id, folder.id)
        val renamed = repository.renameDocument(imported.id, "ProjectNote").getOrThrow()
        assertEquals("ProjectNote", renamed.title)
        assertEquals(folder.id, renamed.folderId)

        val copy = repository.duplicateDocument(imported.id).getOrThrow()
        assertEquals("ProjectNote (Copy)", copy.title)

        val loadedCopy = repository.loadDocumentContent(copy.id).getOrThrow()
        assertEquals("Imported plain text content", loadedCopy.content)

        repository.deleteDocument(copy.id, deleteExternalFile = false)
        assertEquals(1, repository.documentsFlow.first().size)
    }

    @Test
    fun `qa test 8 lock document encrypts payload hides preview and verifies pin`() = runBlocking {
        repository.setOrChangePin("2580")
        assertTrue(repository.verifyPin("2580"))
        assertFalse(repository.verifyPin("0000"))

        val secretText = "Confidential API plan and personal journal."
        val doc = repository.createNewDocument("SecretNote", secretText)
        val locked = repository.lockDocument(doc.id, secretText).getOrThrow()

        assertTrue(locked.isLocked)
        assertEquals("", locked.contentPreview)
        assertEquals("", locked.localDraftContent)
        assertFalse(locked.encryptedPayload.isNullOrBlank())
        assertNotEquals(secretText, locked.encryptedPayload)

        val decrypted = repository.loadDocumentContent(locked.id).getOrThrow()
        assertEquals(secretText, decrypted.content)

        val unlocked = repository.unlockDocument(locked.id).getOrThrow()
        assertFalse(unlocked.isLocked)
        assertEquals(secretText, unlocked.localDraftContent)
    }

    @Test
    fun `qa test 10 and 11 settings persistence large multiline text and backup restore`() = runBlocking {
        repository.updateSettings { it.copy(themeMode = AppThemeMode.AMOLED, defaultFontSizeSp = 20) }
        val persisted = repository.settingsFlow.first()
        assertEquals(AppThemeMode.AMOLED, persisted.themeMode)
        assertEquals(20, persisted.defaultFontSizeSp)

        val largeText = buildString {
            repeat(1500) { idx ->
                append("Baris ke-$idx: teks panjang dengan huruf Indonesia & Unicode αβγ.\n")
            }
        }
        val largeDoc = repository.createNewDocument("LargeDoc", largeText)
        val loaded = repository.loadDocumentContent(largeDoc.id).getOrThrow()
        assertEquals(largeText, loaded.content)

        // Backup ZIP and Restore with conflict detection
        val zipFile = File(tempDir, "backup.zip")
        val bytes = repository.exportBackupZip(Uri.fromFile(zipFile), setOf(largeDoc.id)).getOrThrow()
        assertTrue(bytes > 0L)

        val (preview, archive) = repository.inspectBackupZip(Uri.fromFile(zipFile)).getOrThrow()
        assertEquals(1, preview.documentCount)
        assertTrue(preview.duplicateTitles.contains("LargeDoc.txt"))

        val summary = repository.restoreFromBackup(archive, BackupConflictResolution.KEEP_BOTH)
        assertEquals(1, summary.restoredCount)
        assertEquals(1, summary.renamedCount)
    }

    @Test
    fun `qa test 12 external write failure preserves local draft`() = runBlocking {
        val doc = repository.createNewDocument("SafeDraft", "Initial")
        // Bind to an unwritable content:// URI that fails on openOutputStream
        val badUri = Uri.parse("content://com.invalid.provider/missing/file.txt")
        val entity = db.documentDao().getDocumentWithTags(doc.id)!!.document.copy(safUri = badUri.toString())
        db.documentDao().updateDocument(entity)

        val result = repository.saveDocumentChanges(doc.id, "SafeDraft", "Must not be lost!", writeExternalIfLinked = true)
        assertTrue(result.isFailure)

        val preserved = db.documentDao().getDocumentWithTags(doc.id)!!.document
        assertEquals("Must not be lost!", preserved.localDraftContent)
        assertTrue(preserved.isDirty)
    }
}

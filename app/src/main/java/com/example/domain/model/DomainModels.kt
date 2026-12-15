package com.example.domain.model

import com.example.ui.theme.AppAccentColor
import com.example.ui.theme.AppFontChoice
import com.example.ui.theme.AppThemeMode

enum class HomeFilter(val label: String) {
    ALL("All"),
    RECENT("Recent"),
    FAVORITES("Favorites"),
    LOCKED("Locked"),
    FOLDERS("Folders")
}

enum class SortOption(val label: String) {
    MODIFIED_DESC("Recently modified"),
    CREATED_DESC("Recently created"),
    NAME_ASC("Filename A–Z"),
    NAME_DESC("Filename Z–A"),
    SIZE_DESC("Largest file"),
    SIZE_ASC("Smallest file")
}

enum class DisplayMode {
    LIST,
    GRID
}

enum class SaveStatus(val label: String) {
    DRAFT("Local draft"),
    SAVING("Saving…"),
    SAVED("Saved"),
    ERROR("Save error")
}

enum class EditorColorPreset(
    val label: String,
    val backgroundHex: Long,
    val textHex: Long
) {
    THEME_DEFAULT("Match Theme", 0x00000000L, 0x00000000L),
    PAPER_WHITE("Crisp Paper", 0xFFFFFFFFL, 0xFF1B243BL),
    PASTEL_SKY("Pastel Sky", 0xFFEBF6FFL, 0xFF1B243BL),
    WARM_CREAM("Warm Cream", 0xFFFFF8E8L, 0xFF33291AL),
    NIGHT_INK("Night Ink", 0xFF131B2EL, 0xFFEBF2FFL),
    AMOLED_INK("AMOLED Ink", 0xFF000000L, 0xFFF2F6FFL)
}

enum class BackupConflictResolution(val label: String, val description: String) {
    KEEP_BOTH("Keep Both (Rename)", "Create a copy with a timestamp suffix if filename matches"),
    OVERWRITE("Overwrite Existing", "Replace existing metadata and local copy on duplicate"),
    SKIP("Skip Duplicates", "Keep existing documents unchanged and skip conflicts")
}

data class TxtDocument(
    val id: String,
    val title: String,
    val extension: String = "txt",
    val safUri: String? = null,
    val folderId: String? = null,
    val contentPreview: String = "",
    val localDraftContent: String = "",
    val encryptedPayload: String? = null,
    val isLocked: Boolean = false,
    val isFavorite: Boolean = false,
    val isDirty: Boolean = false,
    val sizeBytes: Long = 0L,
    val encoding: String = "UTF-8",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis(),
    val tags: List<TagItem> = emptyList()
) {
    val fullFileName: String
        get() = if (title.endsWith(".$extension", ignoreCase = true)) title else "$title.$extension"

    val hasExternalUri: Boolean
        get() = !safUri.isNullOrBlank()
}

data class FolderItem(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val colorIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

data class TagItem(
    val id: String,
    val name: String,
    val colorIndex: Int = 0
)

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val accentColor: AppAccentColor = AppAccentColor.PRIMARY_BLUE,
    val fontChoice: AppFontChoice = AppFontChoice.NUNITO,
    val animationsEnabled: Boolean = true,
    val defaultFontSizeSp: Int = 16,
    val editorFontChoice: AppFontChoice = AppFontChoice.NUNITO,
    val editorLineSpacing: Float = 1.45f,
    val editorColorPreset: EditorColorPreset = EditorColorPreset.THEME_DEFAULT,
    val autosaveEnabled: Boolean = true,
    val autosaveIntervalMs: Long = 650L,
    val wordWrap: Boolean = true,
    val monospaceMode: Boolean = false,
    val tabWidth: Int = 4,
    val defaultExtension: String = "txt",
    val lockNewByDefault: Boolean = false,
    val biometricEnabled: Boolean = true,
    val autoLockTimeoutSeconds: Int = 60,
    val defaultTreeUri: String? = null,
    val onboardingCompleted: Boolean = false,
    val displayMode: DisplayMode = DisplayMode.LIST,
    val sortOption: SortOption = SortOption.MODIFIED_DESC
)

data class BackupPreview(
    val backupUri: String,
    val documentCount: Int,
    val folderCount: Int,
    val tagCount: Int,
    val duplicateTitles: List<String>
)

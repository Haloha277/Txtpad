package com.example.presentation.navigation

import kotlinx.serialization.Serializable

sealed interface TxtPadRoute {
    @Serializable data object Splash : TxtPadRoute
    @Serializable data object Onboarding : TxtPadRoute
    @Serializable data object Home : TxtPadRoute
    @Serializable data object Search : TxtPadRoute
    @Serializable data object Recent : TxtPadRoute
    @Serializable data object Favorites : TxtPadRoute
    @Serializable data class Folders(val folderId: String? = null) : TxtPadRoute
    @Serializable data class Editor(val documentId: String) : TxtPadRoute
    @Serializable data class FindReplace(val documentId: String) : TxtPadRoute
    @Serializable data class DocumentInfo(val documentId: String) : TxtPadRoute
    @Serializable data class LockAuth(
        val documentId: String,
        val action: String = ACTION_OPEN_EDITOR
    ) : TxtPadRoute {
        companion object {
            const val ACTION_OPEN_EDITOR = "open_editor"
            const val ACTION_UNLOCK_PERMANENT = "unlock_permanent"
            const val ACTION_EXPORT_DECRYPTED = "export_decrypted"
        }
    }
    @Serializable data object LockConfig : TxtPadRoute
    @Serializable data object Import : TxtPadRoute
    @Serializable data class Export(val documentId: String? = null) : TxtPadRoute
    @Serializable data object BackupRestore : TxtPadRoute
    @Serializable data object Settings : TxtPadRoute
    @Serializable data object ThemeCustomization : TxtPadRoute
    @Serializable data object StorageManagement : TxtPadRoute
    @Serializable data object AboutPrivacy : TxtPadRoute
    @Serializable data object McpBridge : TxtPadRoute
}

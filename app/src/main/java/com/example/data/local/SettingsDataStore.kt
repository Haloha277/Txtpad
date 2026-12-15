package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.DisplayMode
import com.example.domain.model.EditorColorPreset
import com.example.domain.model.SortOption
import com.example.ui.theme.AppAccentColor
import com.example.ui.theme.AppFontChoice
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "txtpad_settings")

data class LockCredentialsState(
    val hasPinConfigured: Boolean = false,
    val pinHash: String = "",
    val pinSalt: String = "",
    val lastAuthTimestamp: Long = 0L
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val FONT_CHOICE = stringPreferencesKey("font_choice")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val DEFAULT_FONT_SIZE = intPreferencesKey("default_font_size")
        val EDITOR_FONT_CHOICE = stringPreferencesKey("editor_font_choice")
        val EDITOR_LINE_SPACING = floatPreferencesKey("editor_line_spacing")
        val EDITOR_COLOR_PRESET = stringPreferencesKey("editor_color_preset")
        val AUTOSAVE_ENABLED = booleanPreferencesKey("autosave_enabled")
        val AUTOSAVE_INTERVAL_MS = longPreferencesKey("autosave_interval_ms")
        val WORD_WRAP = booleanPreferencesKey("word_wrap")
        val MONOSPACE_MODE = booleanPreferencesKey("monospace_mode")
        val TAB_WIDTH = intPreferencesKey("tab_width")
        val DEFAULT_EXTENSION = stringPreferencesKey("default_extension")
        val LOCK_NEW_BY_DEFAULT = booleanPreferencesKey("lock_new_by_default")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val AUTO_LOCK_TIMEOUT_SEC = intPreferencesKey("auto_lock_timeout_sec")
        val DEFAULT_TREE_URI = stringPreferencesKey("default_tree_uri")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val DISPLAY_MODE = stringPreferencesKey("display_mode")
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val PIN_HASH = stringPreferencesKey("lock_pin_hash")
        val PIN_SALT = stringPreferencesKey("lock_pin_salt")
        val LAST_AUTH_TS = longPreferencesKey("lock_last_auth_ts")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = enumOrDefault(prefs[Keys.THEME_MODE], AppThemeMode.LIGHT),
            accentColor = enumOrDefault(prefs[Keys.ACCENT_COLOR], AppAccentColor.PRIMARY_BLUE),
            fontChoice = enumOrDefault(prefs[Keys.FONT_CHOICE], AppFontChoice.NUNITO),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            defaultFontSizeSp = prefs[Keys.DEFAULT_FONT_SIZE] ?: 16,
            editorFontChoice = enumOrDefault(prefs[Keys.EDITOR_FONT_CHOICE], AppFontChoice.NUNITO),
            editorLineSpacing = prefs[Keys.EDITOR_LINE_SPACING] ?: 1.45f,
            editorColorPreset = enumOrDefault(prefs[Keys.EDITOR_COLOR_PRESET], EditorColorPreset.THEME_DEFAULT),
            autosaveEnabled = prefs[Keys.AUTOSAVE_ENABLED] ?: true,
            autosaveIntervalMs = prefs[Keys.AUTOSAVE_INTERVAL_MS] ?: 650L,
            wordWrap = prefs[Keys.WORD_WRAP] ?: true,
            monospaceMode = prefs[Keys.MONOSPACE_MODE] ?: false,
            tabWidth = prefs[Keys.TAB_WIDTH] ?: 4,
            defaultExtension = prefs[Keys.DEFAULT_EXTENSION] ?: "txt",
            lockNewByDefault = prefs[Keys.LOCK_NEW_BY_DEFAULT] ?: false,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: true,
            autoLockTimeoutSeconds = prefs[Keys.AUTO_LOCK_TIMEOUT_SEC] ?: 60,
            defaultTreeUri = prefs[Keys.DEFAULT_TREE_URI],
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            displayMode = enumOrDefault(prefs[Keys.DISPLAY_MODE], DisplayMode.LIST),
            sortOption = enumOrDefault(prefs[Keys.SORT_OPTION], SortOption.MODIFIED_DESC)
        )
    }

    val lockCredentialsFlow: Flow<LockCredentialsState> = context.settingsDataStore.data.map { prefs ->
        val hash = prefs[Keys.PIN_HASH] ?: ""
        val salt = prefs[Keys.PIN_SALT] ?: ""
        LockCredentialsState(
            hasPinConfigured = hash.isNotEmpty() && salt.isNotEmpty(),
            pinHash = hash,
            pinSalt = salt,
            lastAuthTimestamp = prefs[Keys.LAST_AUTH_TS] ?: 0L
        )
    }

    suspend fun getSettingsSnapshot(): AppSettings = settingsFlow.first()

    suspend fun getLockCredentialsSnapshot(): LockCredentialsState = lockCredentialsFlow.first()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val current = getSettingsSnapshot()
        val updated = transform(current)
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.ACCENT_COLOR] = updated.accentColor.name
            prefs[Keys.FONT_CHOICE] = updated.fontChoice.name
            prefs[Keys.ANIMATIONS_ENABLED] = updated.animationsEnabled
            prefs[Keys.DEFAULT_FONT_SIZE] = updated.defaultFontSizeSp
            prefs[Keys.EDITOR_FONT_CHOICE] = updated.editorFontChoice.name
            prefs[Keys.EDITOR_LINE_SPACING] = updated.editorLineSpacing
            prefs[Keys.EDITOR_COLOR_PRESET] = updated.editorColorPreset.name
            prefs[Keys.AUTOSAVE_ENABLED] = updated.autosaveEnabled
            prefs[Keys.AUTOSAVE_INTERVAL_MS] = updated.autosaveIntervalMs
            prefs[Keys.WORD_WRAP] = updated.wordWrap
            prefs[Keys.MONOSPACE_MODE] = updated.monospaceMode
            prefs[Keys.TAB_WIDTH] = updated.tabWidth
            prefs[Keys.DEFAULT_EXTENSION] = updated.defaultExtension
            prefs[Keys.LOCK_NEW_BY_DEFAULT] = updated.lockNewByDefault
            prefs[Keys.BIOMETRIC_ENABLED] = updated.biometricEnabled
            prefs[Keys.AUTO_LOCK_TIMEOUT_SEC] = updated.autoLockTimeoutSeconds
            if (updated.defaultTreeUri == null) {
                prefs.remove(Keys.DEFAULT_TREE_URI)
            } else {
                prefs[Keys.DEFAULT_TREE_URI] = updated.defaultTreeUri
            }
            prefs[Keys.ONBOARDING_COMPLETED] = updated.onboardingCompleted
            prefs[Keys.DISPLAY_MODE] = updated.displayMode.name
            prefs[Keys.SORT_OPTION] = updated.sortOption.name
        }
    }

    suspend fun savePinCredentials(hashBase64: String, saltBase64: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PIN_HASH] = hashBase64
            prefs[Keys.PIN_SALT] = saltBase64
            prefs[Keys.LAST_AUTH_TS] = System.currentTimeMillis()
        }
    }

    suspend fun markAuthenticatedNow() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_AUTH_TS] = System.currentTimeMillis()
        }
    }

    suspend fun clearAuthenticationSession() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_AUTH_TS] = 0L
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return enumValues<T>().firstOrNull { it.name == raw } ?: default
    }
}

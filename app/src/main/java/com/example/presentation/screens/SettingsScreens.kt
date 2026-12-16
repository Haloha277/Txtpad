package com.example.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppSettings
import com.example.domain.model.TxtDocument
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.components.formatFileSize
import com.example.ui.theme.AppAccentColor
import com.example.ui.theme.AppFontChoice
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalTxtPadColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenThemeCustomization: () -> Unit,
    onOpenLockConfig: () -> Unit,
    onOpenStorageManagement: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenAboutPrivacy: () -> Unit,
    mcpRunning: Boolean,
    mcpEndpoint: String,
    mcpToken: String,
    mcpWriteAccess: Boolean,
    onToggleMcpServer: () -> Unit,
    onToggleMcpWriteAccess: (Boolean) -> Unit,
    remoteMcpConnected: Boolean,
    remoteMcpPaired: Boolean,
    remoteGatewayUrl: String,
    onRemoteGatewayUrlChange: (String) -> Unit,
    onPairRemoteMcp: () -> Unit,
    onToggleRemoteMcp: () -> Unit,
    onUnpairRemoteMcp: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    PastelScreenBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("Settings", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                Text("Customize TxtPad appearance, editor, security & storage", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
            }

            item {
                SettingsGroupCard(title = "Appearance") {
                    SettingsNavRow(
                        icon = Icons.Filled.Palette,
                        title = "Theme, Accent & Typography",
                        subtitle = "${settings.themeMode.label} · ${settings.accentColor.label} · ${settings.fontChoice.displayName}",
                        badgeColor = colors.pinkCard,
                        tag = "settings_theme_row",
                        onClick = onOpenThemeCustomization
                    )
                    HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                    SettingsSwitchRow(
                        title = "Smooth UI Animations",
                        subtitle = "Animated transitions and tactile card feedback",
                        checked = settings.animationsEnabled
                    ) { enabled -> onUpdateSettings { it.copy(animationsEnabled = enabled) } }
                }
            }

            item {
                SettingsGroupCard(title = "Editor Defaults") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Default Font Size: ${settings.defaultFontSizeSp} sp", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = settings.defaultFontSizeSp.toFloat(),
                            onValueChange = { onUpdateSettings { s -> s.copy(defaultFontSizeSp = it.toInt()) } },
                            valueRange = 12f..26f
                        )
                        Text("Default Editor Font", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppFontChoice.entries.forEach { font ->
                                FilterChip(
                                    selected = settings.editorFontChoice == font,
                                    onClick = { onUpdateSettings { it.copy(editorFontChoice = font) } },
                                    label = { Text(font.displayName) }
                                )
                            }
                        }
                        SettingsSwitchRow(
                            title = "Real-Time Autosave",
                            subtitle = "Automatically save edits after ${settings.autosaveIntervalMs} ms",
                            checked = settings.autosaveEnabled
                        ) { enabled -> onUpdateSettings { it.copy(autosaveEnabled = enabled) } }
                        SettingsSwitchRow(
                            title = "Word Wrap",
                            subtitle = "Wrap long lines within editor viewport",
                            checked = settings.wordWrap
                        ) { enabled -> onUpdateSettings { it.copy(wordWrap = enabled) } }
                        SettingsSwitchRow(
                            title = "Monospace Mode",
                            subtitle = "Use JetBrains Mono inside text editor",
                            checked = settings.monospaceMode
                        ) { enabled -> onUpdateSettings { it.copy(monospaceMode = enabled) } }
                    }
                }
            }

            item {
                SettingsGroupCard(title = "Security & Lock") {
                    SettingsNavRow(
                        icon = Icons.Filled.Lock,
                        title = "PIN, Password & Biometrics",
                        subtitle = "Configure AES-256-GCM lock & auto-lock timeout (${settings.autoLockTimeoutSeconds}s)",
                        badgeColor = colors.purpleCard,
                        tag = "settings_security_row",
                        onClick = onOpenLockConfig
                    )
                }
            }

            item {
                SettingsGroupCard(title = "Storage & Backups") {
                    SettingsNavRow(
                        icon = Icons.Filled.Storage,
                        title = "Storage Management",
                        subtitle = "Default save location, drafts cleanup & SAF status",
                        badgeColor = colors.blueCard,
                        tag = "settings_storage_row",
                        onClick = onOpenStorageManagement
                    )
                    HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                    SettingsNavRow(
                        icon = Icons.Filled.FolderOpen,
                        title = "Backup & Restore (ZIP)",
                        subtitle = "Export offline archive or restore documents",
                        badgeColor = colors.yellowCard,
                        tag = "settings_backup_row",
                        onClick = onOpenBackupRestore
                    )
                }
            }

            item {
                SettingsGroupCard(title = "AI Integration · MCP") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Universal Remote Connection", fontWeight = FontWeight.SemiBold, color = colors.primaryText)
                        Text(
                            if (remoteMcpConnected) "Connected to the secure gateway" else "Pair this device to let remote MCP clients reach TxtPad without opening a port on your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        OutlinedTextField(
                            value = remoteGatewayUrl,
                            onValueChange = onRemoteGatewayUrlChange,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Gateway HTTPS URL") },
                            placeholder = { Text("https://your-gateway.example") },
                            singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = onPairRemoteMcp, enabled = !remoteMcpPaired) { Text(if (remoteMcpPaired) "Paired" else "Pair & connect") }
                            OutlinedButton(onClick = onToggleRemoteMcp, enabled = remoteMcpPaired) { Text(if (remoteMcpConnected) "Disconnect" else "Connect relay") }
                            if (remoteMcpPaired) OutlinedButton(onClick = onUnpairRemoteMcp) { Text("Unpair") }
                        }
                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
                        Text(
                            "Connect compatible AI clients to your TxtPad documents through the Model Context Protocol.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Local MCP Server", fontWeight = FontWeight.SemiBold, color = colors.primaryText)
                                Text(
                                    if (mcpRunning) "Running on this device only" else "Stopped · not accepting connections",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                            OutlinedButton(onClick = onToggleMcpServer) {
                                Text(if (mcpRunning) "Stop" else "Start")
                            }
                        }
                        if (mcpRunning) {
                            Text("Endpoint", style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                            Text(mcpEndpoint, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
                            Text("Bearer token (keep private)", style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                            Text(mcpToken, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
                            SettingsSwitchRow(
                                title = "Allow AI to edit documents",
                                subtitle = "Off by default. Enables create, update, append and rename tools.",
                                checked = mcpWriteAccess,
                                onCheckedChange = onToggleMcpWriteAccess
                            )
                        }
                        Text(
                            "Background connection: Android runs an ongoing foreground service with a persistent notification and automatic reconnect. You can lock the screen or leave TxtPad; Android may still stop services under extreme battery or system restrictions. The phone makes an outbound encrypted WSS connection, no public port is opened, and documents stay on this device. Unpair revokes this device at the gateway.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                    }
                }
            }

            item {
                SettingsGroupCard(title = "About") {
                    SettingsNavRow(
                        icon = Icons.Filled.Info,
                        title = "About TxtPad & Privacy",
                        subtitle = "Version 1.0.0 · 100% offline · Open-source licenses",
                        badgeColor = colors.selectedBlue,
                        tag = "settings_about_row",
                        onClick = onOpenAboutPrivacy
                    )
                }
            }
        }
    }
}

@Composable
fun ThemeCustomizationScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    PastelScreenBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                    }
                    Text("Theme & Typography", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            // Theme Cards with selection badge (inspired by Payment selection cards in reference!)
            item {
                Text("Color Theme", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = settings.themeMode == mode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { onUpdateSettings { it.copy(themeMode = mode) } }
                                .testTag("theme_mode_${mode.name.lowercase()}"),
                            shape = RoundedCornerShape(20.dp),
                            color = if (selected) colors.selectedBlue else colors.cardSurface,
                            border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.border)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) colors.accent else colors.inactiveSurface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(mode.label, style = MaterialTheme.typography.labelMedium, color = colors.primaryText)
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("Accent Color", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppAccentColor.entries.forEach { accent ->
                                val selected = settings.accentColor == accent
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateSettings { it.copy(accentColor = accent) } },
                                    label = { Text(accent.label) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(accent.color)
                                        )
                                    }
                                )
                            }
                        }

                        Text("App Typography", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppFontChoice.entries.forEach { font ->
                                FilterChip(
                                    selected = settings.fontChoice == font,
                                    onClick = { onUpdateSettings { it.copy(fontChoice = font) } },
                                    label = { Text(font.displayName) }
                                )
                            }
                        }

                        SettingsSwitchRow(
                            title = "UI Motion & Spring Transitions",
                            subtitle = "Keep animations smooth across screens",
                            checked = settings.animationsEnabled
                        ) { enabled -> onUpdateSettings { it.copy(animationsEnabled = enabled) } }
                    }
                }
            }
        }
    }
}

@Composable
fun StorageManagementScreen(
    settings: AppSettings,
    documents: List<TxtDocument>,
    defaultFolderDisplayName: String?,
    onPickDefaultFolder: () -> Unit,
    onClearDefaultFolder: () -> Unit,
    onClearTemporaryDrafts: () -> Unit,
    onOpenBackupRestore: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    val totalBytes = documents.sumOf { it.sizeBytes }
    val safCount = documents.count { it.hasExternalUri }
    val draftOnlyCount = documents.count { !it.hasExternalUri }

    PastelScreenBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                    }
                    Text("Storage Management", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.blueCard
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Workspace Footprint", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("${documents.size} total documents · ${formatFileSize(totalBytes)} total size")
                        Text("$safCount linked to Android Files (SAF) · $draftOnlyCount local draft(s)")
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Default Save Folder (SAF Tree)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = defaultFolderDisplayName ?: "Not configured (Save picker opens on first save)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onPickDefaultFolder,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("storage_pick_tree_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                            ) {
                                Text("Choose Folder", color = Color.White)
                            }
                            if (settings.defaultTreeUri != null) {
                                OutlinedButton(
                                    onClick = onClearDefaultFolder,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Clear")
                                }
                            }
                        }

                        HorizontalDivider(color = colors.border.copy(alpha = 0.5f))

                        OutlinedButton(
                            onClick = onClearTemporaryDrafts,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.DeleteSweep, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Clear Synced Temporary Draft Buffers")
                        }

                        OutlinedButton(
                            onClick = onOpenBackupRestore,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Open Backup & Restore")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AboutPrivacyScreen(
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    PastelScreenBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                    }
                    Text("About & Privacy", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Shield, null, tint = colors.success)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("TxtPad — Notepad & Editor TXT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("Version 1.0.0 · Offline-First Android App", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                        }
                        Text(
                            "Privacy Guarantee: TxtPad operates 100% offline with zero accounts, zero analytics, zero ads, and zero cloud uploads. Your documents stay on your device in Room and Android Storage Access Framework files.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primaryText
                        )
                        Text(
                            "Encryption: Locked documents are encrypted locally using Android Keystore AES-256-GCM. Passwords and PINs are salted and hashed with PBKDF2WithHmacSHA256.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Open-Source Licenses", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("• AndroidX Jetpack Compose, Material 3, Room, DataStore, DocumentFile, Biometric, WorkManager (Apache 2.0)", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        Text("• Kotlin Coroutines & Kotlinx Serialization (Apache 2.0)", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        Text("• Nunito, Quicksand & JetBrains Mono Fonts (SIL Open Font License 1.1)", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = LocalTxtPadColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = colors.secondaryText,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = colors.cardSurface,
            border = BorderStroke(1.dp, colors.border)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeColor: Color,
    tag: String,
    onClick: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(badgeColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = colors.primaryText, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.secondaryText)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalTxtPadColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

package com.example.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.BackupConflictResolution
import com.example.domain.model.BackupPreview
import com.example.domain.model.TxtDocument
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.components.formatFileSize
import com.example.ui.theme.LocalTxtPadColors

@Composable
fun ImportScreen(
    importedDocuments: List<TxtDocument>,
    onPickTxtFile: () -> Unit,
    onOpenDoc: (TxtDocument) -> Unit,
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
                    Text("Import .TXT Files", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.blueCard
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Open from Android Storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.primaryText)
                        Text(
                            "Select any .txt or plain-text document using Android's Storage Access Framework. Original encoding (UTF-8, UTF-16) and persistable read/write access are preserved where supported.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primaryText.copy(alpha = 0.85f)
                        )
                        Button(
                            onClick = onPickTxtFile,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("import_pick_button")
                        ) {
                            Icon(Icons.Filled.FileUpload, null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("Choose .TXT File", color = Color.White)
                        }
                    }
                }
            }

            item {
                Text("Linked External Files (${importedDocuments.size})", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
            }

            if (importedDocuments.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Text(
                            "No external .txt files linked yet. Imported files appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                }
            } else {
                items(importedDocuments, key = { it.id }) { doc ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDoc(doc) },
                        shape = RoundedCornerShape(18.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.fullFileName, style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                                Text("${doc.encoding} · ${formatFileSize(doc.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                            Text("Open", style = MaterialTheme.typography.labelMedium, color = colors.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExportScreen(
    preselectedDocument: TxtDocument?,
    allDocuments: List<TxtDocument>,
    onExportDocument: (TxtDocument) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    var selectedDocId by remember(preselectedDocument, allDocuments) {
        mutableStateOf(preselectedDocument?.id ?: allDocuments.firstOrNull()?.id)
    }
    val selectedDoc = allDocuments.firstOrNull { it.id == selectedDocId }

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
                    Text("Export .TXT Document", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            if (selectedDoc?.isLocked == true) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.pinkCard
                    ) {
                        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.Warning, null, tint = colors.primaryText)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Plaintext Export Security Notice", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.primaryText)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "You are exporting a locked document. Authentication is required first, and the exported .txt file in Android storage will be unencrypted plain text—not protected by TxtPad encryption.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text("Select Document to Export", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
            }

            items(allDocuments, key = { it.id }) { doc ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedDocId = doc.id },
                    shape = RoundedCornerShape(18.dp),
                    color = if (doc.id == selectedDocId) colors.selectedBlue else colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = doc.id == selectedDocId,
                            onClick = { selectedDocId = doc.id }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(doc.fullFileName, style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                            Text(
                                "${doc.encoding} · ${formatFileSize(doc.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }
                        if (doc.isLocked) {
                            Icon(Icons.Filled.Lock, "Locked", tint = colors.accent)
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = { selectedDoc?.let(onExportDocument) },
                    enabled = selectedDoc != null,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("export_confirm_button")
                ) {
                    Icon(Icons.Filled.FileDownload, null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (selectedDoc?.isLocked == true) "Authenticate & Export Plaintext" else "Choose Save Location",
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun BackupRestoreScreen(
    documents: List<TxtDocument>,
    backupPreview: BackupPreview?,
    onExportZipBackup: (selectedIds: Set<String>) -> Unit,
    onPickZipToRestore: () -> Unit,
    onConfirmRestore: (BackupConflictResolution) -> Unit,
    onDismissPreview: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    var selectedIds by remember(documents) { mutableStateOf(documents.map { it.id }.toSet()) }
    var conflictMode by remember { mutableStateOf(BackupConflictResolution.KEEP_BOTH) }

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
                    Text("Backup & Restore", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            if (backupPreview != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.yellowCard,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Backup Archive Ready to Restore", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${backupPreview.documentCount} documents · ${backupPreview.folderCount} folders · ${backupPreview.tagCount} tags",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (backupPreview.duplicateTitles.isNotEmpty()) {
                                Text(
                                    "Duplicate filenames detected (${backupPreview.duplicateTitles.size}): ${backupPreview.duplicateTitles.take(4).joinToString()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.danger
                                )
                                Text("Conflict Resolution", style = MaterialTheme.typography.titleSmall)
                                BackupConflictResolution.entries.forEach { option ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { conflictMode = option },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = conflictMode == option,
                                            onClick = { conflictMode = option }
                                        )
                                        Column {
                                            Text(option.label, style = MaterialTheme.typography.labelLarge)
                                            Text(option.description, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = onDismissPreview,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Cancel")
                                }
                                Button(
                                    onClick = { onConfirmRestore(conflictMode) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                                ) {
                                    Text("Restore Now", color = Color.White)
                                }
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
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Local ZIP Backup", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Exports selected .txt documents, folders, tags, and metadata into a single offline ZIP file on your device. Locked documents stay encrypted in the archive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${selectedIds.size} of ${documents.size} selected", style = MaterialTheme.typography.labelMedium)
                            TextButton(onClick = {
                                selectedIds = if (selectedIds.size == documents.size) emptySet() else documents.map { it.id }.toSet()
                            }) {
                                Text(if (selectedIds.size == documents.size) "Deselect All" else "Select All")
                            }
                        }

                        documents.take(8).forEach { doc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedIds = if (doc.id in selectedIds) selectedIds - doc.id else selectedIds + doc.id
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = doc.id in selectedIds,
                                    onCheckedChange = { checked ->
                                        selectedIds = if (checked) selectedIds + doc.id else selectedIds - doc.id
                                    }
                                )
                                Text(doc.fullFileName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        Button(
                            onClick = { onExportZipBackup(selectedIds) },
                            enabled = documents.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("backup_export_zip_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                        ) {
                            Icon(Icons.Filled.Archive, null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("Export ZIP Backup", color = Color.White)
                        }

                        OutlinedButton(
                            onClick = onPickZipToRestore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("backup_restore_zip_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Filled.Restore, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Restore from ZIP Backup")
                        }
                    }
                }
            }
        }
    }
}

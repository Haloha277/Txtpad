package com.example.presentation.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.FolderItem
import com.example.domain.model.TxtDocument
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.components.formatFileSize
import com.example.presentation.components.formatTimestamp
import com.example.presentation.viewmodel.EditorUiState
import com.example.presentation.viewmodel.EditorViewModel
import com.example.ui.theme.LocalTxtPadColors

@Composable
fun FindReplaceScreen(
    uiState: EditorUiState,
    viewModel: EditorViewModel,
    onBackToEditor: () -> Unit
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
                    IconButton(onClick = onBackToEditor) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                    }
                    Column {
                        Text("Find & Replace", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                        Text(uiState.document?.fullFileName ?: "Active document", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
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
                        OutlinedTextField(
                            value = uiState.findQuery,
                            onValueChange = viewModel::updateFindQuery,
                            label = { Text("Find text") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("find_screen_query"),
                            shape = RoundedCornerShape(16.dp)
                        )
                        OutlinedTextField(
                            value = uiState.replaceQuery,
                            onValueChange = viewModel::updateReplaceQuery,
                            label = { Text("Replace with") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("find_screen_replace"),
                            shape = RoundedCornerShape(16.dp)
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uiState.caseSensitive,
                                onClick = viewModel::toggleCaseSensitive,
                                label = { Text("Case Sensitive") }
                            )
                            FilterChip(
                                selected = uiState.wholeWord,
                                onClick = viewModel::toggleWholeWord,
                                label = { Text("Whole Word") }
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.blueCard.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (uiState.matchRanges.isEmpty()) {
                                        "0 matches found"
                                    } else {
                                        "Match ${uiState.currentMatchIndex + 1} of ${uiState.matchRanges.size}"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.primaryText
                                )
                                Row {
                                    IconButton(onClick = viewModel::previousMatch) {
                                        Icon(Icons.Filled.KeyboardArrowUp, "Previous match")
                                    }
                                    IconButton(onClick = viewModel::nextMatch) {
                                        Icon(Icons.Filled.KeyboardArrowDown, "Next match")
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = viewModel::replaceCurrent,
                                enabled = uiState.matchRanges.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text("Replace Current")
                            }
                            Button(
                                onClick = viewModel::replaceAll,
                                enabled = uiState.matchRanges.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                            ) {
                                Text("Replace All", color = Color.White)
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Document Preview", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                        Spacer(Modifier.height(8.dp))
                        val previewSnippet = uiState.textFieldValue.text.take(600).ifEmpty { "(Empty document)" }
                        Text(previewSnippet, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
                    }
                }
            }
        }
    }
}

@Composable
fun DocumentInfoScreen(
    document: TxtDocument?,
    folders: List<FolderItem>,
    onBack: () -> Unit,
    onOpenEditor: (String) -> Unit,
    onExport: (TxtDocument) -> Unit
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                    }
                    Text("Document Information", style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                }
            }

            if (document == null) {
                item {
                    Text("Document metadata unavailable.", color = colors.secondaryText)
                }
            } else {
                val folderName = folders.firstOrNull { it.id == document.folderId }?.name ?: "Root (No folder)"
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
                            InfoRow("Filename", document.fullFileName)
                            InfoRow("Folder", folderName)
                            InfoRow("File Size", formatFileSize(document.sizeBytes))
                            InfoRow("Encoding", document.encoding)
                            InfoRow(
                                "Storage Link",
                                if (document.hasExternalUri) "Android SAF File (${document.safUri})" else "Local Draft (Not yet exported)"
                            )
                            InfoRow(
                                "Protection",
                                if (document.isLocked) "Encrypted inside TxtPad (AES-256-GCM)" else "Standard Plain Text"
                            )
                            InfoRow("Created", formatTimestamp(document.createdAt))
                            InfoRow("Last Modified", formatTimestamp(document.updatedAt))
                            InfoRow("Last Opened", formatTimestamp(document.lastOpenedAt))
                            InfoRow(
                                "Tags",
                                if (document.tags.isEmpty()) "None" else document.tags.joinToString { "#${it.name}" }
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { onOpenEditor(document.id) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                        ) {
                            Text("Open in Editor", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = { onExport(document) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("Export .txt")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = LocalTxtPadColors.current
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = colors.primaryText)
    }
}

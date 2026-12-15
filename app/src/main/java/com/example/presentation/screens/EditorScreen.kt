package com.example.presentation.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardTab
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.model.AppSettings
import com.example.domain.model.EditorColorPreset
import com.example.domain.model.SaveStatus
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.viewmodel.EditorUiState
import com.example.presentation.viewmodel.EditorViewModel
import com.example.ui.theme.AppFontChoice
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTxtPadColors
import com.example.ui.theme.TxtPadColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    uiState: EditorUiState,
    settings: AppSettings,
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onRequestCreateSafFile: (suggestedName: String) -> Unit,
    onShareDoc: () -> Unit,
    onOpenFindReplaceScreen: () -> Unit,
    onOpenDocumentInfo: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleLock: () -> Unit,
    onExportCopy: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    val colors = LocalTxtPadColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showMoreSheet by remember { mutableStateOf(false) }
    var showCustomizeSheet by remember { mutableStateOf(false) }
    var showActionDeck by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushPendingSave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushPendingSave()
        }
    }

    BackHandler {
        if (showActionDeck) {
            showActionDeck = false
        } else {
            viewModel.flushPendingSave()
            onBack()
        }
    }

    val editorBg = when (settings.editorColorPreset) {
        EditorColorPreset.THEME_DEFAULT -> colors.cardSurface
        else -> Color(settings.editorColorPreset.backgroundHex)
    }
    val editorFg = when (settings.editorColorPreset) {
        EditorColorPreset.THEME_DEFAULT -> colors.primaryText
        else -> Color(settings.editorColorPreset.textHex)
    }
    val editorFontFamily = if (settings.monospaceMode) {
        JetBrainsMonoFontFamily
    } else {
        settings.editorFontChoice.toFontFamily()
    }

    // Zero-allocation VisualTransformation.None during normal typing and massive pastes
    val shouldHighlightMatches = uiState.showFindBar &&
        uiState.matchRanges.isNotEmpty() &&
        uiState.textFieldValue.text.length <= 250_000
    val visualTransformation = remember(
        shouldHighlightMatches,
        uiState.matchRanges,
        uiState.currentMatchIndex
    ) {
        if (shouldHighlightMatches) {
            EditorHighlightTransformation(
                matches = uiState.matchRanges,
                activeIndex = uiState.currentMatchIndex
            )
        } else {
            VisualTransformation.None
        }
    }

    PastelScreenBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Clean Top Header Bar
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border),
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                viewModel.flushPendingSave()
                                onBack()
                            },
                            modifier = Modifier.testTag("editor_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.primaryText
                            )
                        }

                        BasicTextField(
                            value = uiState.title,
                            onValueChange = viewModel::onTitleChanged,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                color = colors.primaryText,
                                fontWeight = FontWeight.Bold
                            ),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                                .testTag("editor_filename_input")
                        )

                        Text(
                            text = ".${uiState.document?.extension ?: settings.defaultExtension}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(end = 6.dp)
                        )

                        Button(
                            onClick = { viewModel.manualSave(onRequestCreateSafFile) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            modifier = Modifier.testTag("editor_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Save,
                                contentDescription = "Save document",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Save", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }

                        IconButton(
                            onClick = { showMoreSheet = true },
                            modifier = Modifier.testTag("editor_more_button")
                        ) {
                            Icon(Icons.Filled.MoreVert, "Document options", tint = colors.primaryText)
                        }
                    }
                }

                // Warning / Error Banner
                AnimatedVisibility(visible = uiState.warningMessage != null || uiState.statusMessage != null) {
                    val msg = uiState.statusMessage ?: uiState.warningMessage ?: ""
                    val bannerColor = if (uiState.saveStatus == SaveStatus.ERROR) {
                        colors.pinkCard
                    } else {
                        colors.yellowCard
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = bannerColor
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = viewModel::clearStatusMessage, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Filled.Close, "Dismiss", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Inline Find & Replace Card
                AnimatedVisibility(visible = uiState.showFindBar) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border),
                        shadowElevation = 3.dp
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = uiState.findQuery,
                                    onValueChange = viewModel::updateFindQuery,
                                    placeholder = { Text("Find…") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("inline_find_input"),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Text(
                                    text = if (uiState.matchRanges.isEmpty()) "0/0" else "${uiState.currentMatchIndex + 1}/${uiState.matchRanges.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.secondaryText
                                )
                                IconButton(onClick = viewModel::previousMatch) {
                                    Icon(Icons.Filled.KeyboardArrowUp, "Previous")
                                }
                                IconButton(onClick = viewModel::nextMatch) {
                                    Icon(Icons.Filled.KeyboardArrowDown, "Next")
                                }
                                IconButton(onClick = { viewModel.toggleFindBar(false) }) {
                                    Icon(Icons.Filled.Close, "Close find")
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = uiState.replaceQuery,
                                    onValueChange = viewModel::updateReplaceQuery,
                                    placeholder = { Text("Replace with…") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("inline_replace_input"),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                TextButton(onClick = viewModel::replaceCurrent) { Text("Replace") }
                                TextButton(onClick = viewModel::replaceAll) { Text("All") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = uiState.caseSensitive,
                                    onClick = viewModel::toggleCaseSensitive,
                                    label = { Text("Match Case") }
                                )
                                FilterChip(
                                    selected = uiState.wholeWord,
                                    onClick = viewModel::toggleWholeWord,
                                    label = { Text("Whole Word") }
                                )
                            }
                        }
                    }
                }

                // Distraction-Free Writing Surface (Direct native BasicTextField viewport scrolling, zero line/char stats, no char limit)
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = editorBg,
                    border = BorderStroke(1.dp, colors.border),
                    shadowElevation = 2.dp
                ) {
                    if (uiState.isLoading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = colors.accent)
                        }
                    } else {
                        val hScroll = rememberScrollState()
                        val textStyle = TextStyle(
                            fontFamily = editorFontFamily,
                            fontSize = settings.defaultFontSizeSp.sp,
                            lineHeight = (settings.defaultFontSizeSp * settings.editorLineSpacing).sp,
                            color = editorFg
                        )
                        val editorModifier = if (settings.wordWrap) {
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                        } else {
                            Modifier
                                .fillMaxSize()
                                .horizontalScroll(hScroll)
                                .padding(16.dp)
                        }

                        Box(modifier = editorModifier) {
                            if (uiState.textFieldValue.text.isEmpty()) {
                                Text(
                                    text = "Start writing plain text…",
                                    style = textStyle.copy(color = colors.mutedText)
                                )
                            }
                            BasicTextField(
                                value = uiState.textFieldValue,
                                onValueChange = viewModel::onTextFieldValueChanged,
                                textStyle = textStyle,
                                cursorBrush = SolidColor(colors.accent),
                                visualTransformation = visualTransformation,
                                maxLines = Int.MAX_VALUE,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("editor_text_area")
                            )
                        }
                    }
                }

                // Compact Grouped Floating Dock (Undo, Redo, Save Status Pill, and Single Grouped "Actions" Button)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border),
                        shadowElevation = 3.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = viewModel::undo,
                                enabled = uiState.canUndo,
                                modifier = Modifier.testTag("toolbar_undo")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo",
                                    tint = if (uiState.canUndo) colors.primaryText else colors.mutedText
                                )
                            }
                            IconButton(
                                onClick = viewModel::redo,
                                enabled = uiState.canRedo,
                                modifier = Modifier.testTag("toolbar_redo")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Redo,
                                    contentDescription = "Redo",
                                    tint = if (uiState.canRedo) colors.primaryText else colors.mutedText
                                )
                            }
                        }
                    }

                    SaveStatusPill(uiState.saveStatus)

                    Surface(
                        onClick = { showActionDeck = !showActionDeck },
                        shape = CircleShape,
                        color = if (showActionDeck) colors.accent else colors.ctaNavy,
                        shadowElevation = 4.dp,
                        modifier = Modifier.testTag("editor_grouped_actions_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (showActionDeck) Icons.Filled.Close else Icons.Filled.Apps,
                                contentDescription = "Editor actions",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (showActionDeck) "Close" else "Actions",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Custom Non-Generic Pastel Action Deck Popover above the dock
            AnimatedVisibility(
                visible = showActionDeck,
                enter = fadeIn() + scaleIn(
                    initialScale = 0.92f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                ) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut() + scaleOut(targetScale = 0.94f) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 14.dp, end = 14.dp, bottom = 72.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_action_deck"),
                    shape = RoundedCornerShape(26.dp),
                    color = colors.cardSurface,
                    border = BorderStroke(1.dp, colors.border),
                    shadowElevation = 12.dp
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Quick Tools",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Tap an action",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondaryText
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PastelActionTile(
                                label = "Find",
                                icon = Icons.Filled.FindReplace,
                                tileColor = colors.blueCard,
                                tag = "toolbar_find",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                viewModel.toggleFindBar(true)
                            }
                            PastelActionTile(
                                label = "Select All",
                                icon = Icons.Filled.SelectAll,
                                tileColor = colors.yellowCard,
                                tag = "toolbar_select_all",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                viewModel.selectAll()
                            }
                            PastelActionTile(
                                label = "Copy",
                                icon = Icons.Filled.ContentCopy,
                                tileColor = colors.selectedBlue,
                                tag = "toolbar_copy",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                copyToClipboard(context, viewModel.getSelectedOrAllText())
                            }
                            PastelActionTile(
                                label = "Cut",
                                icon = Icons.Filled.ContentCut,
                                tileColor = colors.pinkCard,
                                tag = "toolbar_cut",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                viewModel.cutSelection()?.let { copyToClipboard(context, it) }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PastelActionTile(
                                label = "Paste",
                                icon = Icons.Filled.ContentPaste,
                                tileColor = colors.purpleCard,
                                tag = "toolbar_paste",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                readFromClipboard(context)?.let { viewModel.pasteText(it) }
                            }
                            PastelActionTile(
                                label = "Tab",
                                icon = Icons.AutoMirrored.Filled.KeyboardTab,
                                tileColor = colors.inactiveSurface,
                                tag = "toolbar_tab",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                viewModel.insertTab(settings.tabWidth)
                            }
                            PastelActionTile(
                                label = "Share",
                                icon = Icons.Filled.Share,
                                tileColor = colors.blueCard,
                                tag = "toolbar_share",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                onShareDoc()
                            }
                            PastelActionTile(
                                label = "Style",
                                icon = Icons.Filled.Tune,
                                tileColor = colors.yellowCard,
                                tag = "toolbar_customize",
                                modifier = Modifier.weight(1f)
                            ) {
                                showActionDeck = false
                                showCustomizeSheet = true
                            }
                        }
                    }
                }
            }
        }
    }

    // Custom Pastel Document Options Sheet (replaces generic DropdownMenu)
    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            containerColor = colors.cardSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Document Options",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.primaryText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PastelActionTile(
                        label = "Style",
                        icon = Icons.Filled.Tune,
                        tileColor = colors.blueCard,
                        tag = "sheet_style",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; showCustomizeSheet = true }
                    PastelActionTile(
                        label = "Replace",
                        icon = Icons.Filled.FindReplace,
                        tileColor = colors.yellowCard,
                        tag = "sheet_find_replace",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; onOpenFindReplaceScreen() }
                    PastelActionTile(
                        label = "Info",
                        icon = Icons.Filled.Info,
                        tileColor = colors.purpleCard,
                        tag = "sheet_info",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; onOpenDocumentInfo() }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PastelActionTile(
                        label = if (uiState.document?.isFavorite == true) "Unstar" else "Star",
                        icon = Icons.Filled.Favorite,
                        tileColor = colors.pinkCard,
                        tag = "sheet_favorite",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; onToggleFavorite() }
                    PastelActionTile(
                        label = if (uiState.document?.isLocked == true) "Unlock" else "Lock",
                        icon = Icons.Filled.Lock,
                        tileColor = colors.purpleCard,
                        tag = "sheet_lock",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; onToggleLock() }
                    PastelActionTile(
                        label = "Export",
                        icon = Icons.Filled.Save,
                        tileColor = colors.selectedBlue,
                        tag = "sheet_export",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; onExportCopy() }
                    PastelActionTile(
                        label = "Share",
                        icon = Icons.Filled.Share,
                        tileColor = colors.blueCard,
                        tag = "sheet_share",
                        modifier = Modifier.weight(1f)
                    ) { showMoreSheet = false; onShareDoc() }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (showCustomizeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCustomizeSheet = false },
            containerColor = colors.cardSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Editor Customization", style = MaterialTheme.typography.headlineSmall)

                Text("Font Family", style = MaterialTheme.typography.titleSmall)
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

                Text("Font Size: ${settings.defaultFontSizeSp} sp", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = settings.defaultFontSizeSp.toFloat(),
                    onValueChange = { size -> onUpdateSettings { it.copy(defaultFontSizeSp = size.toInt()) } },
                    valueRange = 12f..26f
                )

                Text("Line Spacing: ${String.format("%.2f", settings.editorLineSpacing)}x", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = settings.editorLineSpacing,
                    onValueChange = { spacing -> onUpdateSettings { it.copy(editorLineSpacing = spacing) } },
                    valueRange = 1.1f..2.0f
                )

                Text("Paper & Text Color", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EditorColorPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.editorColorPreset == preset,
                            onClick = { onUpdateSettings { it.copy(editorColorPreset = preset) } },
                            label = { Text(preset.label) }
                        )
                    }
                }

                HorizontalDivider()
                EditorToggleRow("Monospace Mode", settings.monospaceMode) { checked ->
                    onUpdateSettings { it.copy(monospaceMode = checked) }
                }
                EditorToggleRow("Word Wrap", settings.wordWrap) { checked ->
                    onUpdateSettings { it.copy(wordWrap = checked) }
                }

                Text("Tab Width: ${settings.tabWidth} spaces", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 4, 8).forEach { w ->
                        FilterChip(
                            selected = settings.tabWidth == w,
                            onClick = { onUpdateSettings { it.copy(tabWidth = w) } },
                            label = { Text("$w spaces") }
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun PastelActionTile(
    label: String,
    icon: ImageVector,
    tileColor: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(18.dp),
        color = tileColor,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = colors.cardSurface,
                modifier = Modifier.size(34.dp),
                shadowElevation = 1.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = colors.primaryText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SaveStatusPill(status: SaveStatus) {
    val colors = LocalTxtPadColors.current
    val (bg, icon) = when (status) {
        SaveStatus.SAVED -> colors.selectedBlue to Icons.Filled.CheckCircle
        SaveStatus.SAVING -> colors.yellowCard to Icons.Filled.Sync
        SaveStatus.DRAFT -> colors.inactiveSurface to Icons.Filled.Save
        SaveStatus.ERROR -> colors.pinkCard to Icons.Filled.ErrorOutline
    }
    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.testTag("editor_save_status")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = colors.primaryText, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text(status.label, style = MaterialTheme.typography.labelSmall, color = colors.primaryText)
        }
    }
}

@Composable
private fun EditorToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private class EditorHighlightTransformation(
    private val matches: List<IntRange>,
    private val activeIndex: Int
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val len = text.text.length
        val annotated = buildAnnotatedString {
            append(text.text)
            matches.forEachIndexed { idx, range ->
                val start = range.first.coerceIn(0, len)
                val end = (range.last + 1).coerceIn(start, len)
                if (start < end) {
                    val highlight = if (idx == activeIndex) {
                        TxtPadColors.PrimaryBlue.copy(alpha = 0.35f)
                    } else {
                        TxtPadColors.YellowPastel
                    }
                    addStyle(SpanStyle(background = highlight), start, end)
                }
            }
        }
        return TransformedText(annotated, OffsetMapping.Identity)
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("TxtPad text", text))
}

private fun readFromClipboard(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val item = cm.primaryClip?.getItemAt(0) ?: return null
    return item.coerceToText(context)?.toString()
}

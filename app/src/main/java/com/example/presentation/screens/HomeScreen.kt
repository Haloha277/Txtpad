package com.example.presentation.screens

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppSettings
import com.example.domain.model.DisplayMode
import com.example.domain.model.FolderItem
import com.example.domain.model.HomeFilter
import com.example.domain.model.SortOption
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import com.example.presentation.components.DeleteDocumentDialog
import com.example.presentation.components.DocumentGridItemCard
import com.example.presentation.components.DocumentListItemCard
import com.example.presentation.components.EmptyPastelState
import com.example.presentation.components.ManageTagsDialog
import com.example.presentation.components.MoveToFolderDialog
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.components.RenameDialog
import com.example.presentation.viewmodel.HomeUiState
import com.example.ui.theme.LocalTxtPadColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    allDocuments: List<TxtDocument>,
    filteredDocuments: List<TxtDocument>,
    folders: List<FolderItem>,
    tags: List<TagItem>,
    settings: AppSettings,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onFilterSelected: (HomeFilter) -> Unit,
    onTagSelected: (String?) -> Unit,
    onFolderQuickSelect: (String?) -> Unit,
    onToggleDisplayMode: () -> Unit,
    onSortSelected: (SortOption) -> Unit,
    onCreateNewDoc: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onImportTxt: () -> Unit,
    onOpenDoc: (TxtDocument) -> Unit,
    onToggleFavorite: (TxtDocument) -> Unit,
    onRenameDoc: (TxtDocument, String) -> Unit,
    onDuplicateDoc: (TxtDocument) -> Unit,
    onMoveDoc: (TxtDocument, String?) -> Unit,
    onCreateTag: (String) -> Unit,
    onSaveDocTags: (TxtDocument, Set<String>) -> Unit,
    onShareDoc: (TxtDocument) -> Unit,
    onExportDoc: (TxtDocument) -> Unit,
    onToggleLockDoc: (TxtDocument) -> Unit,
    onInfoDoc: (TxtDocument) -> Unit,
    onDeleteDoc: (TxtDocument, Boolean) -> Unit,
    onNavigateRoute: (String) -> Unit
) {
    val colors = LocalTxtPadColors.current
    var fabExpanded by remember { mutableStateOf(false) }
    var showHubSheet by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var docToRename by remember { mutableStateOf<TxtDocument?>(null) }
    var docToMove by remember { mutableStateOf<TxtDocument?>(null) }
    var docToTag by remember { mutableStateOf<TxtDocument?>(null) }
    var docToDelete by remember { mutableStateOf<TxtDocument?>(null) }

    val latestDoc = allDocuments.firstOrNull()
    val safLinkedCount = allDocuments.count { it.hasExternalUri }

    PastelScreenBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onOpenDrawer,
                            modifier = Modifier.testTag("home_drawer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = "Open navigation menu",
                                tint = colors.primaryText
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.accent,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.EditNote,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "TxtPad",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Notepad & Editor TXT",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }
                        IconButton(
                            onClick = onOpenSearch,
                            modifier = Modifier.testTag("home_search_icon")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "Search documents",
                                tint = colors.primaryText
                            )
                        }
                        IconButton(
                            onClick = { showHubSheet = true },
                            modifier = Modifier.testTag("home_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "Workspace tools",
                                tint = colors.primaryText
                            )
                        }
                    }
                }

                // Yellow Pastel Quick Status / Resume Banner
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                if (latestDoc != null) onOpenDoc(latestDoc) else onCreateNewDoc()
                            }
                            .testTag("home_yellow_banner"),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.yellowCard
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (latestDoc != null) {
                                        "Resume: ${latestDoc.fullFileName}"
                                    } else {
                                        "Welcome to TxtPad!"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${allDocuments.size} documents · $safLinkedCount linked to Android Files",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText.copy(alpha = 0.78f)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = colors.cardSurface,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Open",
                                        tint = colors.primaryText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Sky-Blue Hero Card
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = colors.blueCard
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .offset(x = (-18).dp, y = (-12).dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .align(Alignment.BottomEnd)
                                    .offset(x = 12.dp, y = 10.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f))
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Start a New .TXT Note",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primaryText
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Real plain-text editor with instant offline autosave",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText.copy(alpha = 0.75f)
                                )
                                Spacer(Modifier.height(14.dp))
                                Surface(
                                    onClick = onCreateNewDoc,
                                    shape = CircleShape,
                                    color = colors.ctaNavy,
                                    shadowElevation = 6.dp,
                                    modifier = Modifier
                                        .size(62.dp)
                                        .testTag("hero_create_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                                            contentDescription = "Create new TXT file",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Pastel Quick Action Tiles
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PastelQuickTile(
                            title = "Favorites",
                            subtitle = "${allDocuments.count { it.isFavorite }} starred",
                            icon = Icons.Filled.Favorite,
                            containerColor = colors.pinkCard,
                            onClick = { onFilterSelected(HomeFilter.FAVORITES) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tile_favorites")
                        )
                        PastelQuickTile(
                            title = "Locked",
                            subtitle = "${allDocuments.count { it.isLocked }} encrypted",
                            icon = Icons.Filled.Lock,
                            containerColor = colors.purpleCard,
                            onClick = { onFilterSelected(HomeFilter.LOCKED) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tile_locked")
                        )
                        PastelQuickTile(
                            title = "Import",
                            subtitle = "Open .txt",
                            icon = Icons.Filled.FileUpload,
                            containerColor = colors.cardSurface,
                            onClick = onImportTxt,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tile_import")
                        )
                    }
                }

                // Inline Search Bar
                item {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_search_field"),
                        placeholder = {
                            Text(
                                "Search filename, content, or #tag…",
                                color = colors.mutedText
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = colors.secondaryText
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChanged("") }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear search"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.cardSurface,
                            unfocusedContainerColor = colors.cardSurface,
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.border
                        )
                    )
                }

                // Category Filter Chips
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HomeFilter.entries.forEach { filter ->
                            val selected = uiState.activeFilter == filter
                            FilterChip(
                                selected = selected,
                                onClick = { onFilterSelected(filter) },
                                label = { Text(filter.label) },
                                shape = RoundedCornerShape(14.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.selectedBlue,
                                    selectedLabelColor = colors.primaryText,
                                    containerColor = colors.cardSurface
                                ),
                                modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                            )
                        }
                        tags.forEach { tag ->
                            val selected = uiState.selectedTagId == tag.id
                            FilterChip(
                                selected = selected,
                                onClick = { onTagSelected(tag.id) },
                                label = { Text("#${tag.name}") },
                                shape = RoundedCornerShape(14.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.purpleCard,
                                    selectedLabelColor = colors.primaryText,
                                    containerColor = colors.cardSurface
                                )
                            )
                        }
                    }
                }

                if (uiState.activeFilter == HomeFilter.FOLDERS && folders.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = uiState.currentFolderId == null,
                                onClick = { onFolderQuickSelect(null) },
                                label = { Text("All Folders") },
                                leadingIcon = { Icon(Icons.Filled.Folder, null, Modifier.size(16.dp)) }
                            )
                            folders.forEach { folder ->
                                FilterChip(
                                    selected = uiState.currentFolderId == folder.id,
                                    onClick = { onFolderQuickSelect(folder.id) },
                                    label = { Text(folder.name) },
                                    leadingIcon = { Icon(Icons.Filled.Folder, null, Modifier.size(16.dp)) }
                                )
                            }
                        }
                    }
                }

                // Section Header + Sort + Display Toggle
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Documents (${filteredDocuments.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Surface(
                                    onClick = { sortMenuExpanded = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.cardSurface,
                                    border = BorderStroke(1.dp, colors.border),
                                    modifier = Modifier.testTag("home_sort_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Sort,
                                            contentDescription = "Sort",
                                            tint = colors.primaryText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = settings.sortOption.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.primaryText
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false }
                                ) {
                                    SortOption.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (settings.sortOption == option) "✓ ${option.label}" else option.label
                                                )
                                            },
                                            onClick = {
                                                sortMenuExpanded = false
                                                onSortSelected(option)
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            IconButton(
                                onClick = onToggleDisplayMode,
                                modifier = Modifier.testTag("home_display_toggle")
                            ) {
                                Icon(
                                    imageVector = if (settings.displayMode == DisplayMode.LIST) {
                                        Icons.Filled.GridView
                                    } else {
                                        Icons.AutoMirrored.Filled.ViewList
                                    },
                                    contentDescription = "Toggle list or grid view",
                                    tint = colors.primaryText
                                )
                            }
                        }
                    }
                }

                if (filteredDocuments.isEmpty()) {
                    item {
                        EmptyPastelState(
                            icon = Icons.Filled.Description,
                            title = if (uiState.searchQuery.isNotBlank()) "No matching documents" else "No .txt documents yet",
                            subtitle = if (uiState.searchQuery.isNotBlank()) {
                                "Try a different keyword, tag, or filter."
                            } else {
                                "Create a new plain-text file or import an existing .txt file from Android storage."
                            },
                            primaryLabel = "New TXT",
                            onPrimaryClick = onCreateNewDoc,
                            secondaryLabel = "Import TXT",
                            onSecondaryClick = onImportTxt
                        )
                    }
                } else if (settings.displayMode == DisplayMode.LIST) {
                    items(filteredDocuments, key = { it.id }) { doc ->
                        DocumentListItemCard(
                            doc = doc,
                            onOpen = { onOpenDoc(doc) },
                            onToggleFavorite = { onToggleFavorite(doc) },
                            onRename = { docToRename = doc },
                            onDuplicate = { onDuplicateDoc(doc) },
                            onMove = { docToMove = doc },
                            onManageTags = { docToTag = doc },
                            onShare = { onShareDoc(doc) },
                            onExport = { onExportDoc(doc) },
                            onToggleLock = { onToggleLockDoc(doc) },
                            onInfo = { onInfoDoc(doc) },
                            onDelete = { docToDelete = doc }
                        )
                    }
                } else {
                    val rows = filteredDocuments.chunked(2)
                    items(rows, key = { row -> row.joinToString("_") { it.id } }) { rowDocs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowDocs.forEach { doc ->
                                DocumentGridItemCard(
                                    doc = doc,
                                    onOpen = { onOpenDoc(doc) },
                                    onToggleFavorite = { onToggleFavorite(doc) },
                                    onRename = { docToRename = doc },
                                    onDuplicate = { onDuplicateDoc(doc) },
                                    onMove = { docToMove = doc },
                                    onManageTags = { docToTag = doc },
                                    onShare = { onShareDoc(doc) },
                                    onExport = { onExportDoc(doc) },
                                    onToggleLock = { onToggleLockDoc(doc) },
                                    onInfo = { onInfoDoc(doc) },
                                    onDelete = { docToDelete = doc },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowDocs.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Grouped Quick-Create Pastel Hub Card + Main FAB
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = fabExpanded,
                    enter = fadeIn() + scaleIn(
                        initialScale = 0.9f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                    ) + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut() + scaleOut(targetScale = 0.92f) + shrinkVertically(shrinkTowards = Alignment.Bottom)
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border),
                        shadowElevation = 10.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HomeActionTile(
                                label = "New TXT",
                                icon = Icons.AutoMirrored.Filled.NoteAdd,
                                tileColor = colors.blueCard,
                                tag = "fab_new_txt"
                            ) { fabExpanded = false; onCreateNewDoc() }
                            HomeActionTile(
                                label = "Folder",
                                icon = Icons.Filled.CreateNewFolder,
                                tileColor = colors.yellowCard,
                                tag = "fab_new_folder"
                            ) { fabExpanded = false; showCreateFolderDialog = true }
                            HomeActionTile(
                                label = "Import",
                                icon = Icons.Filled.FileUpload,
                                tileColor = colors.purpleCard,
                                tag = "fab_import_txt"
                            ) { fabExpanded = false; onImportTxt() }
                        }
                    }
                }

                FloatingActionButton(
                    onClick = { fabExpanded = !fabExpanded },
                    shape = CircleShape,
                    containerColor = if (fabExpanded) colors.accent else colors.ctaNavy,
                    contentColor = Color.White,
                    modifier = Modifier.testTag("home_fab_main")
                ) {
                    Icon(
                        imageVector = if (fabExpanded) Icons.Filled.Close else Icons.Filled.Add,
                        contentDescription = "Create or import"
                    )
                }
            }
        }
    }

    // Custom Pastel Workspace Hub Sheet (replaces generic top-right DropdownMenu)
    if (showHubSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHubSheet = false },
            containerColor = colors.cardSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Workspace Hub", style = MaterialTheme.typography.headlineSmall, color = colors.primaryText)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HomeActionTile(
                        label = "Import",
                        icon = Icons.Filled.FileUpload,
                        tileColor = colors.blueCard,
                        tag = "hub_import",
                        modifier = Modifier.weight(1f)
                    ) { showHubSheet = false; onImportTxt() }
                    HomeActionTile(
                        label = "Backup",
                        icon = Icons.Filled.Archive,
                        tileColor = colors.yellowCard,
                        tag = "hub_backup",
                        modifier = Modifier.weight(1f)
                    ) { showHubSheet = false; onNavigateRoute("backup") }
                    HomeActionTile(
                        label = "Lock",
                        icon = Icons.Filled.Lock,
                        tileColor = colors.purpleCard,
                        tag = "hub_lock",
                        modifier = Modifier.weight(1f)
                    ) { showHubSheet = false; onNavigateRoute("lock_config") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HomeActionTile(
                        label = "Storage",
                        icon = Icons.Filled.Storage,
                        tileColor = colors.selectedBlue,
                        tag = "hub_storage",
                        modifier = Modifier.weight(1f)
                    ) { showHubSheet = false; onNavigateRoute("storage") }
                    HomeActionTile(
                        label = "Themes",
                        icon = Icons.Filled.Palette,
                        tileColor = colors.pinkCard,
                        tag = "hub_theme",
                        modifier = Modifier.weight(1f)
                    ) { showHubSheet = false; onNavigateRoute("theme") }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (showCreateFolderDialog) {
        RenameDialog(
            initialName = "",
            title = "Create Folder",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    docToRename?.let { target ->
        RenameDialog(
            initialName = target.title,
            title = "Rename Document",
            onDismiss = { docToRename = null },
            onConfirm = { newName ->
                docToRename = null
                onRenameDoc(target, newName)
            }
        )
    }

    docToMove?.let { target ->
        MoveToFolderDialog(
            folders = folders,
            currentFolderId = target.folderId,
            onDismiss = { docToMove = null },
            onSelectFolder = { folderId ->
                docToMove = null
                onMoveDoc(target, folderId)
            }
        )
    }

    docToTag?.let { target ->
        ManageTagsDialog(
            allTags = tags,
            selectedTagIds = target.tags.map { it.id }.toSet(),
            onCreateTag = onCreateTag,
            onSaveTags = { tagIds ->
                docToTag = null
                onSaveDocTags(target, tagIds)
            },
            onDismiss = { docToTag = null }
        )
    }

    docToDelete?.let { target ->
        DeleteDocumentDialog(
            doc = target,
            onDismiss = { docToDelete = null },
            onConfirm = { alsoExternal ->
                docToDelete = null
                onDeleteDoc(target, alsoExternal)
            }
        )
    }
}

@Composable
private fun PastelQuickTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTxtPadColors.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = colors.cardSurface,
                modifier = Modifier.size(38.dp),
                shadowElevation = 2.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = colors.primaryText,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.primaryText,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.primaryText.copy(alpha = 0.72f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HomeActionTile(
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
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                maxLines = 1
            )
        }
    }
}

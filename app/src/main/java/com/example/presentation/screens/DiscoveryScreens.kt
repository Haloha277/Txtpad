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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.FolderItem
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import com.example.presentation.components.DeleteDocumentDialog
import com.example.presentation.components.DocumentListItemCard
import com.example.presentation.components.EmptyPastelState
import com.example.presentation.components.ManageTagsDialog
import com.example.presentation.components.MoveToFolderDialog
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.components.RenameDialog
import com.example.ui.theme.LocalTxtPadColors

@Composable
fun SearchResultsScreen(
    query: String,
    selectedTagId: String?,
    allDocuments: List<TxtDocument>,
    tags: List<TagItem>,
    onQueryChange: (String) -> Unit,
    onSelectTag: (String?) -> Unit,
    onBack: () -> Unit,
    onOpenDoc: (TxtDocument) -> Unit,
    onToggleFavorite: (TxtDocument) -> Unit,
    onRenameDoc: (TxtDocument, String) -> Unit,
    onDuplicateDoc: (TxtDocument) -> Unit,
    onMoveDoc: (TxtDocument, String?) -> Unit,
    onCreateTag: (String) -> Unit,
    onSaveTags: (TxtDocument, Set<String>) -> Unit,
    onShareDoc: (TxtDocument) -> Unit,
    onExportDoc: (TxtDocument) -> Unit,
    onToggleLock: (TxtDocument) -> Unit,
    onInfoDoc: (TxtDocument) -> Unit,
    onDeleteDoc: (TxtDocument, Boolean) -> Unit,
    folders: List<FolderItem>,
    onCreateNew: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    val results = remember(query, selectedTagId, allDocuments) {
        allDocuments.filter { doc ->
            val tagOk = selectedTagId == null || doc.tags.any { it.id == selectedTagId }
            val q = query.trim()
            val queryOk = q.isEmpty() ||
                doc.fullFileName.contains(q, ignoreCase = true) ||
                (!doc.isLocked && (
                    doc.localDraftContent.contains(q, ignoreCase = true) ||
                        doc.contentPreview.contains(q, ignoreCase = true)
                    )) ||
                doc.tags.any { it.name.contains(q, ignoreCase = true) }
            tagOk && queryOk
        }
    }

    DocumentCollectionTemplate(
        title = "Search Documents",
        subtitle = "${results.size} result(s)",
        showBack = true,
        onBack = onBack,
        topExtra = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_screen_input"),
                    placeholder = { Text("Search filenames, text, or #tags…") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Filled.Close, "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.cardSurface,
                        unfocusedContainerColor = colors.cardSurface
                    )
                )
                if (tags.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        tags.forEach { tag ->
                            FilterChip(
                                selected = selectedTagId == tag.id,
                                onClick = { onSelectTag(tag.id) },
                                label = { Text("#${tag.name}") }
                            )
                        }
                    }
                }
            }
        },
        documents = results,
        folders = folders,
        tags = tags,
        emptyState = {
            EmptyPastelState(
                icon = Icons.Filled.Search,
                title = "No matching documents",
                subtitle = "No files or unlocked note content matched '$query'.",
                primaryLabel = "New TXT",
                onPrimaryClick = onCreateNew
            )
        },
        onOpenDoc = onOpenDoc,
        onToggleFavorite = onToggleFavorite,
        onRenameDoc = onRenameDoc,
        onDuplicateDoc = onDuplicateDoc,
        onMoveDoc = onMoveDoc,
        onCreateTag = onCreateTag,
        onSaveTags = onSaveTags,
        onShareDoc = onShareDoc,
        onExportDoc = onExportDoc,
        onToggleLock = onToggleLock,
        onInfoDoc = onInfoDoc,
        onDeleteDoc = onDeleteDoc
    )
}

@Composable
fun RecentFilesScreen(
    allDocuments: List<TxtDocument>,
    folders: List<FolderItem>,
    tags: List<TagItem>,
    onOpenDoc: (TxtDocument) -> Unit,
    onToggleFavorite: (TxtDocument) -> Unit,
    onRenameDoc: (TxtDocument, String) -> Unit,
    onDuplicateDoc: (TxtDocument) -> Unit,
    onMoveDoc: (TxtDocument, String?) -> Unit,
    onCreateTag: (String) -> Unit,
    onSaveTags: (TxtDocument, Set<String>) -> Unit,
    onShareDoc: (TxtDocument) -> Unit,
    onExportDoc: (TxtDocument) -> Unit,
    onToggleLock: (TxtDocument) -> Unit,
    onInfoDoc: (TxtDocument) -> Unit,
    onDeleteDoc: (TxtDocument, Boolean) -> Unit,
    onCreateNew: () -> Unit,
    onImportTxt: () -> Unit
) {
    val recentDocs = remember(allDocuments) {
        allDocuments.sortedByDescending { maxOf(it.lastOpenedAt, it.updatedAt) }
    }
    DocumentCollectionTemplate(
        title = "Recent Files",
        subtitle = "Recently opened & edited",
        showBack = false,
        onBack = {},
        documents = recentDocs,
        folders = folders,
        tags = tags,
        emptyState = {
            EmptyPastelState(
                icon = Icons.Filled.Schedule,
                title = "No recent files yet",
                subtitle = "Documents you create, open, or edit will appear here for fast access.",
                primaryLabel = "Create TXT",
                onPrimaryClick = onCreateNew,
                secondaryLabel = "Import TXT",
                onSecondaryClick = onImportTxt
            )
        },
        onOpenDoc = onOpenDoc,
        onToggleFavorite = onToggleFavorite,
        onRenameDoc = onRenameDoc,
        onDuplicateDoc = onDuplicateDoc,
        onMoveDoc = onMoveDoc,
        onCreateTag = onCreateTag,
        onSaveTags = onSaveTags,
        onShareDoc = onShareDoc,
        onExportDoc = onExportDoc,
        onToggleLock = onToggleLock,
        onInfoDoc = onInfoDoc,
        onDeleteDoc = onDeleteDoc
    )
}

@Composable
fun FavoritesScreen(
    allDocuments: List<TxtDocument>,
    folders: List<FolderItem>,
    tags: List<TagItem>,
    onOpenDoc: (TxtDocument) -> Unit,
    onToggleFavorite: (TxtDocument) -> Unit,
    onRenameDoc: (TxtDocument, String) -> Unit,
    onDuplicateDoc: (TxtDocument) -> Unit,
    onMoveDoc: (TxtDocument, String?) -> Unit,
    onCreateTag: (String) -> Unit,
    onSaveTags: (TxtDocument, Set<String>) -> Unit,
    onShareDoc: (TxtDocument) -> Unit,
    onExportDoc: (TxtDocument) -> Unit,
    onToggleLock: (TxtDocument) -> Unit,
    onInfoDoc: (TxtDocument) -> Unit,
    onDeleteDoc: (TxtDocument, Boolean) -> Unit,
    onCreateNew: () -> Unit
) {
    val favDocs = remember(allDocuments) { allDocuments.filter { it.isFavorite } }
    DocumentCollectionTemplate(
        title = "Favorites",
        subtitle = "${favDocs.size} starred document(s)",
        showBack = false,
        onBack = {},
        documents = favDocs,
        folders = folders,
        tags = tags,
        emptyState = {
            EmptyPastelState(
                icon = Icons.Filled.Favorite,
                title = "No favorite documents",
                subtitle = "Star any .txt document from its menu or inside the editor to keep it pinned here.",
                primaryLabel = "Create New TXT",
                onPrimaryClick = onCreateNew
            )
        },
        onOpenDoc = onOpenDoc,
        onToggleFavorite = onToggleFavorite,
        onRenameDoc = onRenameDoc,
        onDuplicateDoc = onDuplicateDoc,
        onMoveDoc = onMoveDoc,
        onCreateTag = onCreateTag,
        onSaveTags = onSaveTags,
        onShareDoc = onShareDoc,
        onExportDoc = onExportDoc,
        onToggleLock = onToggleLock,
        onInfoDoc = onInfoDoc,
        onDeleteDoc = onDeleteDoc
    )
}

@Composable
fun FolderBrowserScreen(
    currentFolderId: String?,
    folders: List<FolderItem>,
    allDocuments: List<TxtDocument>,
    tags: List<TagItem>,
    onSelectFolder: (String?) -> Unit,
    onCreateFolder: (name: String, parentId: String?) -> Unit,
    onRenameFolder: (folderId: String, newName: String) -> Unit,
    onDeleteFolder: (folderId: String) -> Unit,
    onCreateDocInFolder: (folderId: String?) -> Unit,
    onOpenDoc: (TxtDocument) -> Unit,
    onToggleFavorite: (TxtDocument) -> Unit,
    onRenameDoc: (TxtDocument, String) -> Unit,
    onDuplicateDoc: (TxtDocument) -> Unit,
    onMoveDoc: (TxtDocument, String?) -> Unit,
    onCreateTag: (String) -> Unit,
    onSaveTags: (TxtDocument, Set<String>) -> Unit,
    onShareDoc: (TxtDocument) -> Unit,
    onExportDoc: (TxtDocument) -> Unit,
    onToggleLock: (TxtDocument) -> Unit,
    onInfoDoc: (TxtDocument) -> Unit,
    onDeleteDoc: (TxtDocument, Boolean) -> Unit
) {
    val colors = LocalTxtPadColors.current
    var showCreateFolder by remember { mutableStateOf(false) }
    var folderToRename by remember { mutableStateOf<FolderItem?>(null) }
    var docToRename by remember { mutableStateOf<TxtDocument?>(null) }
    var docToMove by remember { mutableStateOf<TxtDocument?>(null) }
    var docToTag by remember { mutableStateOf<TxtDocument?>(null) }
    var docToDelete by remember { mutableStateOf<TxtDocument?>(null) }

    val childFolders = remember(folders, currentFolderId) {
        folders.filter { it.parentId == currentFolderId }
    }
    val docsInFolder = remember(allDocuments, currentFolderId) {
        allDocuments.filter { it.folderId == currentFolderId }
    }
    val breadcrumbs = remember(folders, currentFolderId) {
        val chain = mutableListOf<FolderItem>()
        var cursor = currentFolderId
        var guard = 0
        while (cursor != null && guard < 12) {
            val found = folders.firstOrNull { it.id == cursor } ?: break
            chain.add(0, found)
            cursor = found.parentId
            guard++
        }
        chain
    }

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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = breadcrumbs.lastOrNull()?.name ?: "Folders",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            Text(
                                text = "${childFolders.size} subfolder(s) · ${docsInFolder.size} document(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }
                        Row {
                            IconButton(
                                onClick = { showCreateFolder = true },
                                modifier = Modifier.testTag("folders_create_button")
                            ) {
                                Icon(Icons.Filled.CreateNewFolder, "New Folder", tint = colors.primaryText)
                            }
                            IconButton(
                                onClick = { onCreateDocInFolder(currentFolderId) },
                                modifier = Modifier.testTag("folders_new_doc_button")
                            ) {
                                Icon(Icons.Filled.NoteAdd, "New TXT in folder", tint = colors.primaryText)
                            }
                        }
                    }
                }

                // Breadcrumbs for nested folders
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = currentFolderId == null,
                            onClick = { onSelectFolder(null) },
                            label = { Text("Root") }
                        )
                        breadcrumbs.forEach { folder ->
                            Text("/", color = colors.secondaryText)
                            FilterChip(
                                selected = folder.id == currentFolderId,
                                onClick = { onSelectFolder(folder.id) },
                                label = { Text(folder.name) }
                            )
                        }
                    }
                }

                // Subfolders
                items(childFolders, key = { it.id }) { folder ->
                    var menuOpen by remember { mutableStateOf(false) }
                    val pastelTint = when (folder.colorIndex % 4) {
                        0 -> colors.yellowCard
                        1 -> colors.blueCard
                        2 -> colors.pinkCard
                        else -> colors.purpleCard
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onSelectFolder(folder.id) }
                            .testTag("folder_card_${folder.id}"),
                        shape = RoundedCornerShape(20.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(pastelTint),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Folder, null, tint = colors.primaryText)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primaryText
                                )
                                val count = allDocuments.count { it.folderId == folder.id }
                                val subCount = folders.count { it.parentId == folder.id }
                                Text(
                                    text = "$count file(s) · $subCount subfolder(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Filled.MoreVert, "Folder menu", tint = colors.secondaryText)
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Open") },
                                        onClick = { menuOpen = false; onSelectFolder(folder.id) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rename folder") },
                                        onClick = { menuOpen = false; folderToRename = folder }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete folder") },
                                        onClick = { menuOpen = false; onDeleteFolder(folder.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (childFolders.isEmpty() && docsInFolder.isEmpty()) {
                    item {
                        EmptyPastelState(
                            icon = Icons.Filled.Folder,
                            title = if (currentFolderId == null) "No folders yet" else "This folder is empty",
                            subtitle = "Organize your .txt files with nested folders or create a document right inside.",
                            primaryLabel = "Create Folder",
                            onPrimaryClick = { showCreateFolder = true },
                            secondaryLabel = "New TXT Here",
                            onSecondaryClick = { onCreateDocInFolder(currentFolderId) }
                        )
                    }
                } else {
                    items(docsInFolder, key = { it.id }) { doc ->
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
                            onToggleLock = { onToggleLock(doc) },
                            onInfo = { onInfoDoc(doc) },
                            onDelete = { docToDelete = doc }
                        )
                    }
                }
            }

            FloatingActionButton(
                onClick = { showCreateFolder = true },
                shape = CircleShape,
                containerColor = colors.ctaNavy,
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp)
            ) {
                Icon(Icons.Filled.CreateNewFolder, "New Folder")
            }
        }
    }

    if (showCreateFolder) {
        RenameDialog(
            initialName = "",
            title = "Create Folder",
            onDismiss = { showCreateFolder = false },
            onConfirm = { name ->
                showCreateFolder = false
                onCreateFolder(name, currentFolderId)
            }
        )
    }

    folderToRename?.let { target ->
        RenameDialog(
            initialName = target.name,
            title = "Rename Folder",
            onDismiss = { folderToRename = null },
            onConfirm = { name ->
                folderToRename = null
                onRenameFolder(target.id, name)
            }
        )
    }

    docToRename?.let { target ->
        RenameDialog(target.title, "Rename Document", { docToRename = null }) { newName ->
            docToRename = null
            onRenameDoc(target, newName)
        }
    }
    docToMove?.let { target ->
        MoveToFolderDialog(folders, target.folderId, { docToMove = null }) { fid ->
            docToMove = null
            onMoveDoc(target, fid)
        }
    }
    docToTag?.let { target ->
        ManageTagsDialog(tags, target.tags.map { it.id }.toSet(), onCreateTag, { t ->
            docToTag = null
            onSaveTags(target, t)
        }, { docToTag = null })
    }
    docToDelete?.let { target ->
        DeleteDocumentDialog(target, { docToDelete = null }) { ext ->
            docToDelete = null
            onDeleteDoc(target, ext)
        }
    }
}

@Composable
private fun DocumentCollectionTemplate(
    title: String,
    subtitle: String,
    showBack: Boolean,
    onBack: () -> Unit,
    topExtra: (@Composable () -> Unit)? = null,
    documents: List<TxtDocument>,
    folders: List<FolderItem>,
    tags: List<TagItem>,
    emptyState: @Composable () -> Unit,
    onOpenDoc: (TxtDocument) -> Unit,
    onToggleFavorite: (TxtDocument) -> Unit,
    onRenameDoc: (TxtDocument, String) -> Unit,
    onDuplicateDoc: (TxtDocument) -> Unit,
    onMoveDoc: (TxtDocument, String?) -> Unit,
    onCreateTag: (String) -> Unit,
    onSaveTags: (TxtDocument, Set<String>) -> Unit,
    onShareDoc: (TxtDocument) -> Unit,
    onExportDoc: (TxtDocument) -> Unit,
    onToggleLock: (TxtDocument) -> Unit,
    onInfoDoc: (TxtDocument) -> Unit,
    onDeleteDoc: (TxtDocument, Boolean) -> Unit
) {
    val colors = LocalTxtPadColors.current
    var docToRename by remember { mutableStateOf<TxtDocument?>(null) }
    var docToMove by remember { mutableStateOf<TxtDocument?>(null) }
    var docToTag by remember { mutableStateOf<TxtDocument?>(null) }
    var docToDelete by remember { mutableStateOf<TxtDocument?>(null) }

    PastelScreenBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showBack) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                        }
                    }
                    Column {
                        Text(title, style = MaterialTheme.typography.headlineMedium, color = colors.primaryText)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    }
                }
            }
            if (topExtra != null) {
                item { topExtra() }
            }
            if (documents.isEmpty()) {
                item { emptyState() }
            } else {
                items(documents, key = { it.id }) { doc ->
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
                        onToggleLock = { onToggleLock(doc) },
                        onInfo = { onInfoDoc(doc) },
                        onDelete = { docToDelete = doc }
                    )
                }
            }
        }
    }

    docToRename?.let { target ->
        RenameDialog(target.title, "Rename Document", { docToRename = null }) { newName ->
            docToRename = null
            onRenameDoc(target, newName)
        }
    }
    docToMove?.let { target ->
        MoveToFolderDialog(folders, target.folderId, { docToMove = null }) { fid ->
            docToMove = null
            onMoveDoc(target, fid)
        }
    }
    docToTag?.let { target ->
        ManageTagsDialog(tags, target.tags.map { it.id }.toSet(), onCreateTag, { t ->
            docToTag = null
            onSaveTags(target, t)
        }, { docToTag = null })
    }
    docToDelete?.let { target ->
        DeleteDocumentDialog(target, { docToDelete = null }) { ext ->
            docToDelete = null
            onDeleteDoc(target, ext)
        }
    }
}

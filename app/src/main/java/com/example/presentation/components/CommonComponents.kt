package com.example.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.FolderItem
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import com.example.ui.theme.LocalTxtPadColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PastelScreenBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalTxtPadColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(colors.backgroundTop, colors.backgroundBottom)
                )
            )
    ) {
        content()
    }
}

@Composable
fun TxtPadBottomBar(
    currentRouteKey: String,
    onNavigate: (String) -> Unit
) {
    val colors = LocalTxtPadColors.current
    val items = listOf(
        Triple("home", "Home", Pair(Icons.Filled.Home, Icons.Outlined.Home)),
        Triple("recent", "Recent", Pair(Icons.Filled.Schedule, Icons.Outlined.Schedule)),
        Triple("favorites", "Favorites", Pair(Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder)),
        Triple("folders", "Folders", Pair(Icons.Filled.Folder, Icons.Outlined.Folder)),
        Triple("settings", "Settings", Pair(Icons.Filled.Settings, Icons.Outlined.Settings))
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), ambientColor = Color.Black.copy(alpha = 0.08f)),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (key, label, icons) ->
                val selected = currentRouteKey == key
                val pillColor by animateColorAsState(
                    targetValue = if (selected) colors.selectedBlue else Color.Transparent,
                    label = "nav_pill"
                )
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onNavigate(key) }
                        .testTag("nav_$key")
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(pillColor)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (selected) icons.first else icons.second,
                            contentDescription = label,
                            tint = if (selected) colors.primaryText else colors.secondaryText,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) colors.primaryText else colors.secondaryText,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun TxtPadDrawerSheet(
    totalDocs: Int,
    lockedDocs: Int,
    onNavigate: (String) -> Unit,
    onCloseDrawer: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 296.dp)
            .fillMaxWidth(0.82f)
            .background(
                Brush.verticalGradient(
                    colors = listOf(colors.secondarySurface, colors.backgroundTop)
                )
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(20.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = colors.cardSurface,
                    modifier = Modifier.size(56.dp),
                    shadowElevation = 4.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.EditNote,
                            contentDescription = "TxtPad Logo",
                            tint = colors.accent,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        text = "TxtPad",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.primaryText
                    )
                    Text(
                        text = "$totalDocs docs · $lockedDocs locked",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            DrawerMenuItem(Icons.Outlined.Home, "All Documents") { onCloseDrawer(); onNavigate("home") }
            DrawerMenuItem(Icons.Outlined.Search, "Search Files") { onCloseDrawer(); onNavigate("search") }
            DrawerMenuItem(Icons.Outlined.Schedule, "Recent Files") { onCloseDrawer(); onNavigate("recent") }
            DrawerMenuItem(Icons.Outlined.FavoriteBorder, "Favorites") { onCloseDrawer(); onNavigate("favorites") }
            DrawerMenuItem(Icons.Outlined.Folder, "Folders & Tags") { onCloseDrawer(); onNavigate("folders") }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = colors.primaryText.copy(alpha = 0.08f))
            Spacer(Modifier.height(8.dp))
            DrawerMenuItem(Icons.Outlined.Lock, "Text Lock Security") { onCloseDrawer(); onNavigate("lock_config") }
            DrawerMenuItem(Icons.Outlined.Backup, "Backup & Restore") { onCloseDrawer(); onNavigate("backup") }
            DrawerMenuItem(Icons.Outlined.Storage, "Storage Manager") { onCloseDrawer(); onNavigate("storage") }
            DrawerMenuItem(Icons.Outlined.Settings, "Settings") { onCloseDrawer(); onNavigate("settings") }
            DrawerMenuItem(Icons.Outlined.Info, "About & Privacy") { onCloseDrawer(); onNavigate("about") }

            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.cardSurface.copy(alpha = 0.85f)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "100% Offline & Private",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primaryText
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = colors.primaryText,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = colors.primaryText
        )
    }
}

@Composable
fun DocumentListItemCard(
    doc: TxtDocument,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onManageTags: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onToggleLock: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTxtPadColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "card_press"
    )

    val badgeColor = when {
        doc.isLocked -> colors.purpleCard
        doc.isFavorite -> colors.pinkCard
        doc.hasExternalUri -> colors.blueCard
        else -> colors.yellowCard
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onOpen)
            .testTag("doc_card_${doc.id}"),
        shape = RoundedCornerShape(20.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border),
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (doc.isLocked) Icons.Filled.Lock else Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = if (doc.isLocked) "Locked document" else "Text document",
                    tint = colors.primaryText,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = doc.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.inactiveSurface
                    ) {
                        Text(
                            text = ".${doc.extension}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (doc.isFavorite) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = "Favorite",
                            tint = Color(0xFFE0579E),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    if (doc.isLocked) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Locked",
                            tint = colors.accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (doc.isLocked) {
                        "Encrypted content hidden · Authenticate to open"
                    } else if (doc.contentPreview.isNotBlank()) {
                        doc.contentPreview
                    } else {
                        "Empty text document"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${formatTimestamp(doc.updatedAt)} · ${formatFileSize(doc.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.mutedText
                    )
                    if (doc.hasExternalUri) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colors.selectedBlue.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "SAF",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = colors.primaryText,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    } else if (doc.isDirty) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colors.yellowCard
                        ) {
                            Text(
                                text = "Draft",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = colors.primaryText,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                if (doc.tags.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        doc.tags.take(3).forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.purpleCard.copy(alpha = 0.55f)
                            ) {
                                Text(
                                    text = "#${tag.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primaryText,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("doc_menu_${doc.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Document options",
                        tint = colors.secondaryText
                    )
                }
                DocumentContextDropdown(
                    expanded = menuExpanded,
                    isFavorite = doc.isFavorite,
                    isLocked = doc.isLocked,
                    onDismiss = { menuExpanded = false },
                    onOpen = onOpen,
                    onRename = onRename,
                    onDuplicate = onDuplicate,
                    onMove = onMove,
                    onToggleFavorite = onToggleFavorite,
                    onManageTags = onManageTags,
                    onShare = onShare,
                    onExport = onExport,
                    onToggleLock = onToggleLock,
                    onInfo = onInfo,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
fun DocumentGridItemCard(
    doc: TxtDocument,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onManageTags: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onToggleLock: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTxtPadColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val badgeColor = when {
        doc.isLocked -> colors.purpleCard
        doc.isFavorite -> colors.pinkCard
        doc.hasExternalUri -> colors.blueCard
        else -> colors.yellowCard
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onOpen)
            .testTag("doc_grid_${doc.id}"),
        shape = RoundedCornerShape(22.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border),
        shadowElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(badgeColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (doc.isLocked) Icons.Filled.Lock else Icons.Filled.Description,
                        contentDescription = null,
                        tint = colors.primaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Document options",
                            tint = colors.secondaryText
                        )
                    }
                    DocumentContextDropdown(
                        expanded = menuExpanded,
                        isFavorite = doc.isFavorite,
                        isLocked = doc.isLocked,
                        onDismiss = { menuExpanded = false },
                        onOpen = onOpen,
                        onRename = onRename,
                        onDuplicate = onDuplicate,
                        onMove = onMove,
                        onToggleFavorite = onToggleFavorite,
                        onManageTags = onManageTags,
                        onShare = onShare,
                        onExport = onExport,
                        onToggleLock = onToggleLock,
                        onInfo = onInfo,
                        onDelete = onDelete
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = doc.fullFileName,
                style = MaterialTheme.typography.titleSmall,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (doc.isLocked) "Locked · Encrypted" else doc.contentPreview.ifBlank { "Empty note" },
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(32.dp)
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatFileSize(doc.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.mutedText
                )
                if (doc.isFavorite) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = "Favorite",
                        tint = Color(0xFFE0579E),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DocumentContextDropdown(
    expanded: Boolean,
    isFavorite: Boolean,
    isLocked: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onMove: () -> Unit,
    onToggleFavorite: () -> Unit,
    onManageTags: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onToggleLock: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("Open") }, onClick = { onDismiss(); onOpen() })
        DropdownMenuItem(text = { Text("Rename") }, onClick = { onDismiss(); onRename() })
        DropdownMenuItem(text = { Text("Duplicate") }, onClick = { onDismiss(); onDuplicate() })
        DropdownMenuItem(text = { Text("Move to folder") }, onClick = { onDismiss(); onMove() })
        DropdownMenuItem(
            text = { Text(if (isFavorite) "Remove from favorites" else "Add to favorites") },
            onClick = { onDismiss(); onToggleFavorite() }
        )
        DropdownMenuItem(text = { Text("Manage tags") }, onClick = { onDismiss(); onManageTags() })
        DropdownMenuItem(text = { Text("Share") }, onClick = { onDismiss(); onShare() })
        DropdownMenuItem(text = { Text("Export .txt") }, onClick = { onDismiss(); onExport() })
        DropdownMenuItem(
            text = { Text(if (isLocked) "Unlock document" else "Lock document") },
            onClick = { onDismiss(); onToggleLock() }
        )
        DropdownMenuItem(text = { Text("Document info") }, onClick = { onDismiss(); onInfo() })
        DropdownMenuItem(text = { Text("Delete") }, onClick = { onDismiss(); onDelete() })
    }
}

@Composable
fun EmptyPastelState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalTxtPadColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        shape = RoundedCornerShape(24.dp),
        color = colors.cardSurface,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(colors.blueCard),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.primaryText,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPrimaryClick,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy)
                ) {
                    Text(primaryLabel, color = Color.White)
                }
                if (secondaryLabel != null && onSecondaryClick != null) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
fun RenameDialog(
    initialName: String,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Name") },
                shape = RoundedCornerShape(14.dp)
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun MoveToFolderDialog(
    folders: List<FolderItem>,
    currentFolderId: String?,
    onDismiss: () -> Unit,
    onSelectFolder: (String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move Document") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onSelectFolder(null) }) {
                    Text(
                        text = if (currentFolderId == null) "✓ Root (No folder)" else "Root (No folder)",
                        fontWeight = if (currentFolderId == null) FontWeight.Bold else FontWeight.Normal
                    )
                }
                folders.forEach { folder ->
                    TextButton(onClick = { onSelectFolder(folder.id) }) {
                        Text(
                            text = if (folder.id == currentFolderId) "✓ ${folder.name}" else folder.name,
                            fontWeight = if (folder.id == currentFolderId) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun ManageTagsDialog(
    allTags: List<TagItem>,
    selectedTagIds: Set<String>,
    onCreateTag: (String) -> Unit,
    onSaveTags: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember(selectedTagIds) { mutableStateOf(selectedTagIds) }
    var newTagName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage Tags") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        label = { Text("New tag") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (newTagName.isNotBlank()) {
                                onCreateTag(newTagName.trim())
                                newTagName = ""
                            }
                        }
                    ) {
                        Text("Add")
                    }
                }
                allTags.forEach { tag ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (tag.id in selected) selected - tag.id else selected + tag.id
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = tag.id in selected,
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + tag.id else selected - tag.id
                            }
                        )
                        Text("#${tag.name}")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSaveTags(selected) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun DeleteDocumentDialog(
    doc: TxtDocument,
    onDismiss: () -> Unit,
    onConfirm: (deleteExternalFile: Boolean) -> Unit
) {
    var alsoDeleteExternal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${doc.fullFileName}?") },
        text = {
            Column {
                Text("This removes the document from TxtPad.")
                if (doc.hasExternalUri) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = alsoDeleteExternal,
                            onCheckedChange = { alsoDeleteExternal = it }
                        )
                        Text("Also delete the linked .txt file in Android storage")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(alsoDeleteExternal) },
                colors = ButtonDefaults.buttonColors(containerColor = LocalTxtPadColors.current.danger)
            ) {
                Text("Delete", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

fun formatTimestamp(millis: Long): String {
    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    return fmt.format(Date(millis))
}

fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}

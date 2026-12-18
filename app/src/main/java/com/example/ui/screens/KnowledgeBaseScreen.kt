package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.data.local.entity.CategoryEntity
import com.example.data.preferences.CategoryIconStyle
import com.example.data.preferences.CategoryViewMode
import com.example.ui.components.CategoryIconBadge
import com.example.ui.components.CategoryIcons
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KnowledgeBaseScreen(
    strings: AppStrings,
    categories: List<CategoryEntity>,
    iconStyle: CategoryIconStyle,
    viewMode: CategoryViewMode,
    noteCountsByCat: Map<String, Int> = emptyMap(),
    fileCountsByCat: Map<String, Int> = emptyMap(),
    onChangeViewMode: (CategoryViewMode) -> Unit = {},
    onOpenCategory: (String) -> Unit,
    onSaveCategory: (existing: CategoryEntity?, name: String, desc: String, iconKey: String, colorHex: Long) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit,
    onImportNotesBundle: (Uri) -> Unit = {},
    onPickCustomIconUri: suspend (Uri) -> String? = { null }
) {
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showViewMenu by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<CategoryEntity?>(null) }

    val importBundleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportNotesBundle(uri)
    }

    val filtered = remember(categories, searchQuery) {
        if (searchQuery.isBlank()) categories
        else categories.filter {
            it.name.contains(searchQuery.trim(), true) || it.description.contains(searchQuery.trim(), true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Solid Cobalt Blue Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = strings.knowledgeBase,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(
                        onClick = { showViewMenu = true },
                        modifier = Modifier.testTag("kb_view_mode_btn")
                    ) {
                        val viewIcon = when (viewMode) {
                            CategoryViewMode.GRID_3 -> Icons.Filled.Apps
                            CategoryViewMode.GRID_2 -> Icons.Filled.GridView
                            CategoryViewMode.LIST -> Icons.Filled.ViewAgenda
                            CategoryViewMode.COMPACT -> Icons.Filled.ViewList
                        }
                        Icon(viewIcon, contentDescription = "Switch View Mode", tint = Color.White)
                    }
                    DropdownMenu(expanded = showViewMenu, onDismissRequest = { showViewMenu = false }) {
                        listOf(
                            Triple(CategoryViewMode.GRID_3, strings.viewTiles, Icons.Filled.Apps),
                            Triple(CategoryViewMode.GRID_2, strings.viewLargeTiles, Icons.Filled.GridView),
                            Triple(CategoryViewMode.LIST, strings.viewList, Icons.Filled.ViewAgenda),
                            Triple(CategoryViewMode.COMPACT, strings.viewCompact, Icons.Filled.ViewList)
                        ).forEach { (mode, label, icon) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        label,
                                        fontWeight = if (viewMode == mode) FontWeight.Bold else FontWeight.Normal,
                                        color = if (viewMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        icon,
                                        contentDescription = null,
                                        tint = if (viewMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                trailingIcon = {
                                    if (viewMode == mode) {
                                        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                                onClick = {
                                    showViewMenu = false
                                    onChangeViewMode(mode)
                                },
                                modifier = Modifier.testTag("kb_view_opt_${mode.name}")
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    },
                    modifier = Modifier.testTag("kb_search_btn")
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Search Categories", tint = Color.White)
                }
                IconButton(
                    onClick = {
                        importBundleLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    },
                    modifier = Modifier.testTag("kb_import_bundle_btn")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = strings.importNotesBundle, tint = Color.White)
                }
                IconButton(
                    onClick = {
                        editingCategory = null
                        showCategoryDialog = true
                    },
                    modifier = Modifier.testTag("kb_add_category_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = strings.addCategory, tint = Color.White)
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            val isWide = maxWidth >= 600.dp

            Column(modifier = Modifier.fillMaxSize()) {
                if (showSearch) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(strings.searchHint) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 4.dp)
                            .testTag("kb_search_input")
                    )
                }

                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Filled.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(strings.noResults, style = MaterialTheme.typography.titleMedium)
                            Button(
                                onClick = {
                                    editingCategory = null
                                    showCategoryDialog = true
                                },
                                modifier = Modifier.testTag("kb_empty_add_btn")
                            ) {
                                Text(strings.addCategory)
                            }
                        }
                    }
                } else {
                    when (viewMode) {
                        CategoryViewMode.GRID_3 -> {
                            val columns = if (isWide) 5 else 3
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)
                            ) {
                                items(filtered, key = { it.id }) { cat ->
                                    CategoryTileCard(
                                        strings = strings,
                                        cat = cat,
                                        iconStyle = iconStyle,
                                        menuOpen = menuTarget?.id == cat.id,
                                        onOpen = { onOpenCategory(cat.id) },
                                        onLongPress = { menuTarget = cat },
                                        onDismissMenu = { menuTarget = null },
                                        onEdit = {
                                            menuTarget = null
                                            editingCategory = cat
                                            showCategoryDialog = true
                                        },
                                        onDelete = {
                                            menuTarget = null
                                            deleteConfirmTarget = cat
                                        }
                                    )
                                }
                            }
                        }

                        CategoryViewMode.GRID_2 -> {
                            val columns = if (isWide) 3 else 2
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)
                            ) {
                                items(filtered, key = { it.id }) { cat ->
                                    CategoryLargeTileCard(
                                        strings = strings,
                                        cat = cat,
                                        iconStyle = iconStyle,
                                        notesCount = noteCountsByCat[cat.id] ?: 0,
                                        filesCount = fileCountsByCat[cat.id] ?: 0,
                                        menuOpen = menuTarget?.id == cat.id,
                                        onOpen = { onOpenCategory(cat.id) },
                                        onLongPress = { menuTarget = cat },
                                        onDismissMenu = { menuTarget = null },
                                        onEdit = {
                                            menuTarget = null
                                            editingCategory = cat
                                            showCategoryDialog = true
                                        },
                                        onDelete = {
                                            menuTarget = null
                                            deleteConfirmTarget = cat
                                        }
                                    )
                                }
                            }
                        }

                        CategoryViewMode.LIST -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)
                            ) {
                                items(filtered, key = { it.id }) { cat ->
                                    CategoryDetailedListCard(
                                        strings = strings,
                                        cat = cat,
                                        iconStyle = iconStyle,
                                        notesCount = noteCountsByCat[cat.id] ?: 0,
                                        filesCount = fileCountsByCat[cat.id] ?: 0,
                                        menuOpen = menuTarget?.id == cat.id,
                                        onOpen = { onOpenCategory(cat.id) },
                                        onOpenMenu = { menuTarget = cat },
                                        onDismissMenu = { menuTarget = null },
                                        onEdit = {
                                            menuTarget = null
                                            editingCategory = cat
                                            showCategoryDialog = true
                                        },
                                        onDelete = {
                                            menuTarget = null
                                            deleteConfirmTarget = cat
                                        }
                                    )
                                }
                            }
                        }

                        CategoryViewMode.COMPACT -> {
                            LazyColumn(
                                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)
                            ) {
                                item {
                                    Card(
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column {
                                            filtered.forEachIndexed { idx, cat ->
                                                CategoryCompactRow(
                                                    strings = strings,
                                                    cat = cat,
                                                    iconStyle = iconStyle,
                                                    notesCount = noteCountsByCat[cat.id] ?: 0,
                                                    filesCount = fileCountsByCat[cat.id] ?: 0,
                                                    menuOpen = menuTarget?.id == cat.id,
                                                    onOpen = { onOpenCategory(cat.id) },
                                                    onOpenMenu = { menuTarget = cat },
                                                    onDismissMenu = { menuTarget = null },
                                                    onEdit = {
                                                        menuTarget = null
                                                        editingCategory = cat
                                                        showCategoryDialog = true
                                                    },
                                                    onDelete = {
                                                        menuTarget = null
                                                        deleteConfirmTarget = cat
                                                    }
                                                )
                                                if (idx < filtered.lastIndex) {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(horizontal = 14.dp),
                                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCategoryDialog) {
        CategoryFormDialog(
            strings = strings,
            existing = editingCategory,
            iconStyle = iconStyle,
            onDismiss = { showCategoryDialog = false },
            onPickCustomIconUri = onPickCustomIconUri,
            onSave = { name, desc, iconKey, colorHex ->
                onSaveCategory(editingCategory, name, desc, iconKey, colorHex)
                showCategoryDialog = false
            }
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("${strings.delete}: ${target.name}") },
            text = {
                Text("This category will move to the Recycle Bin for 30 days (both locally and in Cloud sync). You can restore it anytime before 30 days.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCategory(target)
                        deleteConfirmTarget = null
                    }
                ) { Text(strings.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) { Text(strings.cancel) }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryTileCard(
    strings: AppStrings,
    cat: CategoryEntity,
    iconStyle: CategoryIconStyle,
    menuOpen: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val catColor = Color(cat.colorHex)
    Box {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.95f)
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = onLongPress
                )
                .testTag("kb_category_${cat.id}")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CategoryIconBadge(
                    iconKey = cat.iconName,
                    tint = catColor,
                    style = iconStyle,
                    contentDescription = cat.name,
                    boxSize = 50.dp,
                    iconSize = 26.dp,
                    cornerRadius = 14.dp
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = cat.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        CategoryContextDropdown(strings, menuOpen, onDismissMenu, onEdit, onDelete)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryLargeTileCard(
    strings: AppStrings,
    cat: CategoryEntity,
    iconStyle: CategoryIconStyle,
    notesCount: Int,
    filesCount: Int,
    menuOpen: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val catColor = Color(cat.colorHex)
    Box {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = onLongPress
                )
                .testTag("kb_category_${cat.id}")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CategoryIconBadge(
                        iconKey = cat.iconName,
                        tint = catColor,
                        style = iconStyle,
                        contentDescription = cat.name,
                        boxSize = 46.dp,
                        iconSize = 24.dp,
                        cornerRadius = 12.dp
                    )
                    IconButton(onClick = onLongPress) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "Options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = cat.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (cat.description.isNotBlank()) {
                    Text(
                        text = cat.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$notesCount ${strings.notesTab} · $filesCount ${strings.filesTab}",
                    style = MaterialTheme.typography.labelSmall,
                    color = catColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        CategoryContextDropdown(strings, menuOpen, onDismissMenu, onEdit, onDelete)
    }
}

@Composable
private fun CategoryDetailedListCard(
    strings: AppStrings,
    cat: CategoryEntity,
    iconStyle: CategoryIconStyle,
    notesCount: Int,
    filesCount: Int,
    menuOpen: Boolean,
    onOpen: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val catColor = Color(cat.colorHex)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .testTag("kb_category_${cat.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CategoryIconBadge(
                iconKey = cat.iconName,
                tint = catColor,
                style = iconStyle,
                contentDescription = cat.name,
                boxSize = 46.dp,
                iconSize = 24.dp,
                cornerRadius = 12.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = cat.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (cat.description.isNotBlank()) {
                    Text(
                        text = cat.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$notesCount ${strings.notesTab} · $filesCount ${strings.filesTab}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box {
                IconButton(onClick = onOpenMenu) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Options")
                }
                CategoryContextDropdown(strings, menuOpen, onDismissMenu, onEdit, onDelete)
            }
        }
    }
}

@Composable
private fun CategoryCompactRow(
    strings: AppStrings,
    cat: CategoryEntity,
    iconStyle: CategoryIconStyle,
    notesCount: Int,
    filesCount: Int,
    menuOpen: Boolean,
    onOpen: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val catColor = Color(cat.colorHex)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            .testTag("kb_category_${cat.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CategoryIconBadge(
            iconKey = cat.iconName,
            tint = catColor,
            style = iconStyle,
            contentDescription = cat.name,
            boxSize = 36.dp,
            iconSize = 20.dp,
            cornerRadius = 10.dp
        )
        Text(
            text = cat.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "$notesCount · $filesCount",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            IconButton(onClick = onOpenMenu) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Options", modifier = Modifier.size(18.dp))
            }
            CategoryContextDropdown(strings, menuOpen, onDismissMenu, onEdit, onDelete)
        }
    }
}

@Composable
private fun CategoryContextDropdown(
    strings: AppStrings,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("${strings.rename} / ${strings.editCategory}") },
            leadingIcon = { Icon(Icons.Filled.Edit, null) },
            onClick = onEdit
        )
        DropdownMenuItem(
            text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = onDelete
        )
    }
}

@Composable
fun CategoryFormDialog(
    strings: AppStrings,
    existing: CategoryEntity?,
    iconStyle: CategoryIconStyle,
    onDismiss: () -> Unit,
    onPickCustomIconUri: suspend (Uri) -> String? = { null },
    onSave: (name: String, desc: String, iconKey: String, colorHex: Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var selectedIcon by remember { mutableStateOf(existing?.iconName ?: CategoryIcons.all.first().key) }
    var selectedColor by remember { mutableStateOf(existing?.colorHex ?: CategoryIcons.presetColors.first()) }
    var iconModeTab by remember(existing) {
        mutableIntStateOf(
            when {
                existing?.iconName?.startsWith(CategoryIcons.CUSTOM_IMAGE_PREFIX) == true -> 2
                existing?.iconName?.startsWith(CategoryIcons.EMOJI_PREFIX) == true -> 1
                else -> 0
            }
        )
    }
    var customEmojiText by remember(existing) {
        mutableStateOf(
            existing?.iconName?.takeIf { it.startsWith(CategoryIcons.EMOJI_PREFIX) }
                ?.removePrefix(CategoryIcons.EMOJI_PREFIX) ?: ""
        )
    }

    val iconGalleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val importedKey = onPickCustomIconUri(uri)
                if (importedKey != null) {
                    selectedIcon = importedKey
                    iconModeTab = 2
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) strings.addCategory else strings.editCategory) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CategoryIconBadge(
                        iconKey = selectedIcon,
                        tint = Color(selectedColor),
                        style = iconStyle,
                        contentDescription = null,
                        boxSize = 54.dp,
                        iconSize = 28.dp,
                        cornerRadius = 14.dp
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Category Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("category_name_input")
                    )
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Icon Type", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = iconModeTab == 0,
                        onClick = { iconModeTab = 0 },
                        label = { Text("Icons") }
                    )
                    FilterChip(
                        selected = iconModeTab == 1,
                        onClick = { iconModeTab = 1 },
                        label = { Text("Emoji") }
                    )
                    FilterChip(
                        selected = iconModeTab == 2,
                        onClick = { iconModeTab = 2 },
                        label = { Text("Gallery") }
                    )
                }

                when (iconModeTab) {
                    0 -> {
                        val rows = CategoryIcons.all.chunked(6)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            rows.forEach { rowIcons ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    rowIcons.forEach { opt ->
                                        val isSel = selectedIcon == opt.key
                                        IconButton(
                                            onClick = { selectedIcon = opt.key },
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSel) Color(selectedColor).copy(alpha = 0.2f)
                                                    else Color.Transparent
                                                )
                                        ) {
                                            Icon(
                                                imageVector = CategoryIcons.resolve(opt.key, iconStyle),
                                                contentDescription = opt.label,
                                                tint = if (isSel) Color(selectedColor) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customEmojiText,
                                onValueChange = { txt ->
                                    customEmojiText = txt
                                    val clean = txt.trim()
                                    if (clean.isNotEmpty()) {
                                        selectedIcon = "${CategoryIcons.EMOJI_PREFIX}$clean"
                                    }
                                },
                                label = { Text("Type / Paste any Emoji or Symbol") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("category_custom_emoji_input")
                            )
                            val emojiRows = CategoryIcons.quickEmojis.chunked(6)
                            emojiRows.forEach { rowEmojis ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    rowEmojis.forEach { emoji ->
                                        val key = "${CategoryIcons.EMOJI_PREFIX}$emoji"
                                        val isSel = selectedIcon == key
                                        IconButton(
                                            onClick = {
                                                customEmojiText = emoji
                                                selectedIcon = key
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSel) Color(selectedColor).copy(alpha = 0.2f)
                                                    else Color.Transparent
                                                )
                                        ) {
                                            Text(emoji, style = MaterialTheme.typography.titleMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    iconGalleryPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().testTag("category_pick_gallery_icon_btn")
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(strings.customIconFromGallery)
                            }
                            if (selectedIcon.startsWith(CategoryIcons.CUSTOM_IMAGE_PREFIX)) {
                                Text(
                                    "Custom image icon active",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Text("Color", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryIcons.presetColors.forEach { hex ->
                        val isSel = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (isSel) 3.dp else 0.dp,
                                    color = if (isSel) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, description, selectedIcon, selectedColor) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("category_save_btn")
            ) { Text(strings.confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

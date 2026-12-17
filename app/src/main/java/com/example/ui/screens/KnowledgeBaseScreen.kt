package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.components.CategoryIcons

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KnowledgeBaseScreen(
    strings: AppStrings,
    categories: List<CategoryEntity>,
    iconStyle: CategoryIconStyle,
    onOpenCategory: (String) -> Unit,
    onSaveCategory: (existing: CategoryEntity?, name: String, desc: String, iconKey: String, colorHex: Long) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit,
    onLoadStarterCategories: () -> Unit
) {
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<CategoryEntity?>(null) }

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
        // Solid Cobalt Blue Top Header Bar (Page 2)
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
                color = Color.White
            )
            Row {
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
            val columns = if (maxWidth >= 600.dp) 5 else 3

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
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        editingCategory = null
                                        showCategoryDialog = true
                                    },
                                    modifier = Modifier.testTag("kb_empty_add_btn")
                                ) {
                                    Text(strings.addCategory)
                                }
                                if (categories.isEmpty()) {
                                    OutlinedButton(
                                        onClick = onLoadStarterCategories,
                                        modifier = Modifier.testTag("kb_starter_categories_btn")
                                    ) {
                                        Text("Add 12 Starter Categories")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)
                    ) {
                        items(filtered, key = { it.id }) { cat ->
                            val catColor = Color(cat.colorHex)
                            Box {
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.95f)
                                        .clip(RoundedCornerShape(18.dp))
                                        .combinedClickable(
                                            onClick = { onOpenCategory(cat.id) },
                                            onLongClick = { menuTarget = cat }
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
                                        Box(
                                            modifier = Modifier
                                                .size(50.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(catColor.copy(alpha = 0.14f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = CategoryIcons.resolve(cat.iconName, iconStyle),
                                                contentDescription = cat.name,
                                                tint = catColor,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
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

                                DropdownMenu(
                                    expanded = menuTarget?.id == cat.id,
                                    onDismissRequest = { menuTarget = null }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("${strings.rename} / ${strings.editCategory}") },
                                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                        onClick = {
                                            menuTarget = null
                                            editingCategory = cat
                                            showCategoryDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            menuTarget = null
                                            deleteConfirmTarget = cat
                                        }
                                    )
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

@Composable
fun CategoryFormDialog(
    strings: AppStrings,
    existing: CategoryEntity?,
    iconStyle: CategoryIconStyle,
    onDismiss: () -> Unit,
    onSave: (name: String, desc: String, iconKey: String, colorHex: Long) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var selectedIcon by remember { mutableStateOf(existing?.iconName ?: CategoryIcons.all.first().key) }
    var selectedColor by remember { mutableStateOf(existing?.colorHex ?: CategoryIcons.presetColors.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) strings.addCategory else strings.editCategory) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("category_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Icon", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryIcons.all.take(6).forEach { opt ->
                        val isSel = selectedIcon == opt.key
                        IconButton(
                            onClick = { selectedIcon = opt.key },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (isSel) Color(selectedColor).copy(alpha = 0.2f) else Color.Transparent)
                        ) {
                            Icon(
                                imageVector = CategoryIcons.resolve(opt.key, iconStyle),
                                contentDescription = opt.label,
                                tint = if (isSel) Color(selectedColor) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryIcons.all.drop(6).forEach { opt ->
                        val isSel = selectedIcon == opt.key
                        IconButton(
                            onClick = { selectedIcon = opt.key },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (isSel) Color(selectedColor).copy(alpha = 0.2f) else Color.Transparent)
                        ) {
                            Icon(
                                imageVector = CategoryIcons.resolve(opt.key, iconStyle),
                                contentDescription = opt.label,
                                tint = if (isSel) Color(selectedColor) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Text("Color", style = MaterialTheme.typography.labelMedium)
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

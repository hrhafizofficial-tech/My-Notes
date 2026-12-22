package com.example.ui.screens

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.*
import com.example.data.preferences.CategoryIconStyle
import com.example.data.preferences.TaskViewMode
import com.example.ui.components.CategoryIconBadge
import com.example.ui.theme.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class TaskFilter { ALL, NOT_STARTED, IN_PROGRESS, PENDING, COMPLETED, OVERDUE, UPCOMING }

@Composable
fun TaskListScreen(
    strings: AppStrings,
    tasks: List<TaskEntity>,
    categories: List<CategoryEntity>,
    viewMode: TaskViewMode,
    requestedFilter: String? = null,
    onFilterConsumed: () -> Unit = {},
    onToggleViewMode: (TaskViewMode) -> Unit,
    onOpenTask: (String) -> Unit,
    onSaveTask: (
        existing: TaskEntity?,
        title: String,
        desc: String,
        startDate: Long,
        deadline: Long?,
        categoryId: String?,
        status: String,
        reminderEnabled: Boolean,
        reminderAt: Long?
    ) -> Unit
) {
    var activeFilter by remember { mutableStateOf(TaskFilter.ALL) }
    LaunchedEffect(requestedFilter) {
        if (!requestedFilter.isNullOrBlank()) {
            activeFilter = runCatching { TaskFilter.valueOf(requestedFilter) }.getOrDefault(TaskFilter.ALL)
            onFilterConsumed()
        }
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showViewMenu by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val now = remember { System.currentTimeMillis() }
    val sevenDaysMs = remember { java.util.concurrent.TimeUnit.DAYS.toMillis(7) }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }

    fun isOverdue(t: TaskEntity): Boolean =
        t.deadline != null && t.deadline < now && t.status != TaskStatus.COMPLETED.name

    fun isUpcoming(t: TaskEntity): Boolean =
        t.deadline != null && t.deadline >= now && t.deadline <= now + sevenDaysMs && t.status != TaskStatus.COMPLETED.name

    val totalCount = tasks.size
    val inProgressCount = tasks.count { it.status == TaskStatus.IN_PROGRESS.name }
    val completedCount = tasks.count { it.status == TaskStatus.COMPLETED.name }
    val pendingCount = tasks.count { it.status == TaskStatus.PENDING.name }
    val overdueCount = tasks.count { isOverdue(it) }

    val filteredTasks = remember(tasks, activeFilter, searchQuery) {
        val byStatus = when (activeFilter) {
            TaskFilter.ALL -> tasks
            TaskFilter.NOT_STARTED -> tasks.filter { it.status == TaskStatus.NOT_STARTED.name }
            TaskFilter.IN_PROGRESS -> tasks.filter { it.status == TaskStatus.IN_PROGRESS.name }
            TaskFilter.PENDING -> tasks.filter { it.status == TaskStatus.PENDING.name }
            TaskFilter.COMPLETED -> tasks.filter { it.status == TaskStatus.COMPLETED.name }
            TaskFilter.OVERDUE -> tasks.filter { isOverdue(it) }
            TaskFilter.UPCOMING -> tasks.filter { isUpcoming(it) }
        }
        val q = searchQuery.trim()
        if (q.isBlank()) byStatus
        else byStatus.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.description.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Solid Cobalt Blue Top Header Bar (Pages 6 & 7)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.navTasks,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(
                        onClick = { showViewMenu = true },
                        modifier = Modifier.testTag("tasks_view_toggle_btn")
                    ) {
                        val icon = when (viewMode) {
                            TaskViewMode.CARD -> Icons.Filled.ViewAgenda
                            TaskViewMode.GRID -> Icons.Filled.GridView
                            TaskViewMode.LIST -> Icons.Filled.ViewList
                            TaskViewMode.BOARD -> Icons.Filled.ViewKanban
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Switch View Mode",
                            tint = Color.White
                        )
                    }
                    DropdownMenu(expanded = showViewMenu, onDismissRequest = { showViewMenu = false }) {
                        listOf(
                            Triple(TaskViewMode.CARD, strings.viewList, Icons.Filled.ViewAgenda),
                            Triple(TaskViewMode.GRID, strings.viewLargeTiles, Icons.Filled.GridView),
                            Triple(TaskViewMode.LIST, strings.viewCompact, Icons.Filled.ViewList),
                            Triple(TaskViewMode.BOARD, strings.viewBoard, Icons.Filled.ViewKanban)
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
                                    onToggleViewMode(mode)
                                },
                                modifier = Modifier.testTag("tasks_view_opt_${mode.name}")
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    }
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Search tasks", tint = Color.White)
                }
                IconButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("tasks_add_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = strings.newTask, tint = Color.White)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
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
                        .padding(top = 12.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            // Unified 5-Column White Overview Card (Pages 6 & 7)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TaskOverviewMetric(strings.total, totalCount, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)) { activeFilter = TaskFilter.ALL }
                    TaskOverviewMetric(strings.inProgress, inProgressCount, StatusInProgress, Modifier.weight(1f)) { activeFilter = TaskFilter.IN_PROGRESS }
                    TaskOverviewMetric(strings.pending, pendingCount, StatusPending, Modifier.weight(1f)) { activeFilter = TaskFilter.PENDING }
                    TaskOverviewMetric(strings.completed, completedCount, StatusCompleted, Modifier.weight(1f)) { activeFilter = TaskFilter.COMPLETED }
                    TaskOverviewMetric(strings.overdue, overdueCount, StatusOverdue, Modifier.weight(1f)) { activeFilter = TaskFilter.OVERDUE }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Rounded Pill Filters (Pages 6 & 7)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskFilter.entries.forEach { f ->
                    val label = when (f) {
                        TaskFilter.ALL -> strings.all
                        TaskFilter.NOT_STARTED -> strings.notStarted
                        TaskFilter.IN_PROGRESS -> strings.inProgress
                        TaskFilter.PENDING -> strings.pending
                        TaskFilter.COMPLETED -> strings.completed
                        TaskFilter.OVERDUE -> strings.overdue
                        TaskFilter.UPCOMING -> strings.upcomingDeadlines
                    }
                    val selected = activeFilter == f
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable { activeFilter = f }
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (filteredTasks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.TaskAlt, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(strings.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                when (viewMode) {
                    TaskViewMode.CARD -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(filteredTasks, key = { it.id }) { task ->
                                val cat = task.categoryId?.let { categoryMap[it] }
                                val overdue = isOverdue(task)
                                TaskCardRow(strings, task, cat, overdue) { onOpenTask(task.id) }
                            }
                        }
                    }

                    TaskViewMode.GRID -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val columns = if (maxWidth >= 600.dp) 3 else 2
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                gridItems(filteredTasks, key = { it.id }) { task ->
                                    val cat = task.categoryId?.let { categoryMap[it] }
                                    val overdue = isOverdue(task)
                                    TaskGridTileCard(strings, task, cat, overdue) { onOpenTask(task.id) }
                                }
                            }
                        }
                    }

                    TaskViewMode.LIST -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            item {
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column {
                                        filteredTasks.forEachIndexed { idx, task ->
                                            val cat = task.categoryId?.let { categoryMap[it] }
                                            val overdue = isOverdue(task)
                                            TaskCompactListRow(strings, task, cat?.name, overdue) { onOpenTask(task.id) }
                                            if (idx < filteredTasks.lastIndex) {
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

                    TaskViewMode.BOARD -> {
                        val statusOrder = listOf(
                            TaskStatus.IN_PROGRESS,
                            TaskStatus.PENDING,
                            TaskStatus.NOT_STARTED,
                            TaskStatus.COMPLETED
                        )
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            statusOrder.forEach { st ->
                                val group = filteredTasks.filter { it.status == st.name }
                                if (group.isNotEmpty()) {
                                    item(key = "board_hdr_${st.name}") {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(top = 4.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(statusColorFor(st.name, false))
                                            )
                                            Text(
                                                text = "${strings.taskStatusLabel(st.name)} (${group.size})",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    items(group, key = { "board_${it.id}" }) { task ->
                                        val cat = task.categoryId?.let { categoryMap[it] }
                                        TaskCardRow(strings, task, cat, isOverdue(task)) { onOpenTask(task.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        TaskCreateEditDialog(
            strings = strings,
            existing = null,
            categories = categories,
            onDismiss = { showCreateDialog = false },
            onSave = { title, desc, start, deadline, catId, status, remEn, remAt ->
                onSaveTask(null, title, desc, start, deadline, catId, status, remEn, remAt)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun TaskOverviewMetric(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TaskCardRow(
    strings: AppStrings,
    task: TaskEntity,
    category: CategoryEntity?,
    overdue: Boolean,
    onClick: () -> Unit
) {
    val baseStatusColor = statusColorFor(task.status, false)
    val badgeBg = statusContainerColorFor(task.status, false)
    val badgeFg = statusContentColorFor(task.status, false)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (overdue) StatusOverdue.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .testTag("task_card_${task.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = badgeBg
                    ) {
                        Text(
                            text = strings.taskStatusLabel(task.status),
                            color = badgeFg,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (overdue) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFFFEE2E2)
                        ) {
                            Text(
                                text = strings.overdue,
                                color = StatusOverdue,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Start: ${DateFormatters.formatDate(task.startDate)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (task.deadline != null) {
                    Text(
                        text = "Deadline: ${DateFormatters.formatDate(task.deadline)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (overdue) FontWeight.Bold else FontWeight.Normal,
                        color = if (overdue) StatusOverdue else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (category != null) {
                    val catColor = Color(category.colorHex)
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = catColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = category.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = catColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Text(
                    text = "Updated: ${DateFormatters.formatFriendlyTimestamp(task.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TaskGridTileCard(
    strings: AppStrings,
    task: TaskEntity,
    category: CategoryEntity?,
    overdue: Boolean,
    onClick: () -> Unit
) {
    val badgeBg = statusContainerColorFor(task.status, overdue)
    val badgeFg = statusContentColorFor(task.status, overdue)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (overdue) StatusOverdue.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("task_tile_${task.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(shape = RoundedCornerShape(50), color = badgeBg) {
                Text(
                    text = if (overdue) strings.overdue else strings.taskStatusLabel(task.status),
                    color = badgeFg,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (task.deadline != null) {
                Text(
                    text = DateFormatters.formatShortDate(task.deadline),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (overdue) StatusOverdue else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (category != null) {
                val catColor = Color(category.colorHex)
                Surface(shape = RoundedCornerShape(50), color = catColor.copy(alpha = 0.14f)) {
                    Text(
                        text = category.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = catColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCompactListRow(
    strings: AppStrings,
    task: TaskEntity,
    categoryName: String?,
    overdue: Boolean,
    onClick: () -> Unit
) {
    val iconColor = statusColorFor(task.status, overdue)
    val badgeBg = statusContainerColorFor(task.status, overdue)
    val badgeFg = statusContentColorFor(task.status, overdue)
    val statusIcon = when {
        overdue -> Icons.Filled.WarningAmber
        task.status == TaskStatus.COMPLETED.name -> Icons.Filled.Check
        task.status == TaskStatus.IN_PROGRESS.name -> Icons.Filled.Schedule
        task.status == TaskStatus.PENDING.name -> Icons.Filled.Pause
        else -> Icons.Filled.RadioButtonUnchecked
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(iconColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(statusIcon, contentDescription = null, tint = iconColor, modifier = Modifier.size(18.dp))
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val dateRange = buildString {
                append(DateFormatters.formatShortDate(task.startDate))
                if (task.deadline != null) {
                    append(" → ")
                    append(DateFormatters.formatShortDate(task.deadline))
                }
                if (!categoryName.isNullOrBlank()) {
                    append(" · ")
                    append(categoryName)
                }
            }
            Text(
                text = dateRange,
                style = MaterialTheme.typography.labelSmall,
                color = if (overdue) StatusOverdue else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (overdue) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = badgeBg
        ) {
            Text(
                text = if (overdue) strings.overdue else strings.taskStatusLabel(task.status),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeFg,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskCreateEditDialog(
    strings: AppStrings,
    existing: TaskEntity?,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        desc: String,
        startDate: Long,
        deadline: Long?,
        categoryId: String?,
        status: String,
        reminderEnabled: Boolean,
        reminderAt: Long?
    ) -> Unit
) {
    val context = LocalContext.current
    val isBn = strings.navHome == "হোম"
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var startDate by remember { mutableLongStateOf(existing?.startDate ?: System.currentTimeMillis()) }
    var deadline by remember { mutableStateOf<Long?>(existing?.deadline) }
    var selectedCategoryId by remember { mutableStateOf(existing?.categoryId) }
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: false) }
    var reminderAt by remember { mutableStateOf(existing?.reminderAt) }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }
    var titleFocused by remember { mutableStateOf(false) }
    var descFocused by remember { mutableStateOf(false) }

    val timeOnlyFmt = remember { SimpleDateFormat("hh:mm a", Locale.ENGLISH) }

    fun pickDate(initial: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initial }
        DatePickerDialog(
            context,
            { _, y, m, d ->
                cal.set(y, m, d)
                onPicked(cal.timeInMillis)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun pickTime(initial: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initial }
        TimePickerDialog(
            context,
            { _, hour, minute ->
                cal.set(Calendar.HOUR_OF_DAY, hour)
                cal.set(Calendar.MINUTE, minute)
                cal.set(Calendar.SECOND, 0)
                onPicked(cal.timeInMillis)
            },
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            false
        ).show()
    }

    // Page 8 Full-Screen Modal Dialog
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White
                    ),
                    title = {
                        Text(
                            text = if (existing == null) strings.newTask else strings.editTask,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.cancel)
                        }
                    },
                    actions = {
                        Button(
                            onClick = {
                                onSave(
                                    title,
                                    description,
                                    startDate,
                                    deadline,
                                    selectedCategoryId,
                                    existing?.status ?: TaskStatus.NOT_STARTED.name,
                                    reminderEnabled,
                                    if (reminderEnabled) reminderAt else null
                                )
                            },
                            enabled = title.isNotBlank(),
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = MaterialTheme.colorScheme.primary,
                                disabledContainerColor = Color.White.copy(alpha = 0.55f),
                                disabledContentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag("task_save_btn")
                        ) {
                            Text(strings.confirm, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Task Title Card *
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (titleFocused) 1.5.dp else 1.dp,
                        color = if (titleFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isBn) "টাস্কের শিরোনাম *" else "Task Title *",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (title.isEmpty()) {
                                Text(
                                    text = if (isBn) "শিরোনাম লিখুন..." else "Enter task title...",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = title,
                                onValueChange = { title = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { titleFocused = it.isFocused }
                                    .testTag("task_title_input")
                            )
                        }
                    }
                }

                // 2. Start Date Card *
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { pickDate(startDate) { startDate = it } }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isBn) "শুরুর তারিখ *" else "Start Date *",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = DateFormatters.formatDate(startDate),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Icon(
                            Icons.Filled.CalendarToday,
                            contentDescription = "Pick start date",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 3. Description Card (Optional)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (descFocused) 1.5.dp else 1.dp,
                        color = if (descFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isBn) "বিস্তারিত বিবরণ" else "Description",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (isBn) "ঐচ্ছিক" else "Optional",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        Box(modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 68.dp)) {
                            if (description.isEmpty()) {
                                Text(
                                    text = if (isBn) "বিস্তারিত লিখুন..." else "Add task notes or details...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = description,
                                onValueChange = { description = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 68.dp)
                                    .onFocusChanged { descFocused = it.isFocused }
                            )
                        }
                    }
                }

                // 4. Deadline Card (Optional)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { pickDate(deadline ?: startDate) { deadline = it } }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isBn) "ডেডলাইন" else "Deadline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (isBn) "ঐচ্ছিক" else "Optional",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                            Text(
                                text = if (deadline != null) DateFormatters.formatDate(deadline)
                                else (if (isBn) "তারিখ নির্বাচন করুন" else "Select deadline"),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (deadline != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (deadline != null) {
                                IconButton(onClick = { deadline = null }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear deadline", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(
                                Icons.Filled.CalendarToday,
                                contentDescription = "Pick deadline",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 5. Knowledge Base Category Picker Card (Optional)
                val selectedCat = categories.firstOrNull { it.id == selectedCategoryId }
                Box {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { categoryDropdownExpanded = true }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (isBn) "নলেজ ভান্ডার ক্যাটাগরি" else "Knowledge Base Category",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (isBn) "ঐচ্ছিক" else "Optional",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (selectedCat != null) {
                                        val catColor = Color(selectedCat.colorHex)
                                        CategoryIconBadge(
                                            iconKey = selectedCat.iconName,
                                            tint = catColor,
                                            style = CategoryIconStyle.FILLED,
                                            contentDescription = null,
                                            boxSize = 30.dp,
                                            iconSize = 16.dp,
                                            cornerRadius = 8.dp
                                        )
                                        Text(
                                            text = selectedCat.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium
                                        )
                                    } else {
                                        Text(
                                            text = if (isBn) "ক্যাটাগরি নির্বাচন করুন" else "No Category Selected",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Choose category",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = categoryDropdownExpanded,
                        onDismissRequest = { categoryDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (isBn) "কোনোটি না" else "None") },
                            onClick = { selectedCategoryId = null; categoryDropdownExpanded = false }
                        )
                        categories.forEach { c ->
                            DropdownMenuItem(
                                text = { Text(c.name) },
                                onClick = { selectedCategoryId = c.id; categoryDropdownExpanded = false }
                            )
                        }
                    }
                }

                // 6. Reminder Card with Side-by-Side Date & Time Cards (Page 8)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Filled.NotificationsNone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (isBn) "রিমাইন্ডার" else "Reminder",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Switch(
                                checked = reminderEnabled,
                                onCheckedChange = { enabled ->
                                    reminderEnabled = enabled
                                    if (enabled && reminderAt == null) {
                                        reminderAt = System.currentTimeMillis() + 3_600_000L
                                    }
                                }
                            )
                        }

                        if (reminderEnabled) {
                            val currentRem = reminderAt ?: (System.currentTimeMillis() + 3_600_000L)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.background,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { pickDate(currentRem) { reminderAt = it } }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = if (isBn) "তারিখ" else "Date",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = DateFormatters.formatDate(currentRem),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.background,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { pickTime(currentRem) { reminderAt = it } }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = if (isBn) "সময়" else "Time",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = timeOnlyFmt.format(Date(currentRem)),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    text = if (isBn) {
                        "* আবশ্যিক · স্ট্যাটাস নতুন টাস্কে স্বয়ংক্রিয়ভাবে \"${strings.notStarted}\" থাকবে"
                    } else {
                        "* Required · Status defaults to \"${strings.notStarted}\" for new tasks"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailsScreen(
    strings: AppStrings,
    task: TaskEntity?,
    categories: List<CategoryEntity>,
    notes: List<NoteEntity>,
    files: List<VaultFileEntity>,
    downloadProgress: Map<String, Float>,
    largeFileThresholdBytes: Long,
    onBack: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onUpdateStatus: (TaskEntity, TaskStatus) -> Unit,
    onSaveTask: (
        existing: TaskEntity?,
        title: String,
        desc: String,
        startDate: Long,
        deadline: Long?,
        categoryId: String?,
        status: String,
        reminderEnabled: Boolean,
        reminderAt: Long?
    ) -> Unit,
    onDeleteTask: (TaskEntity) -> Unit,
    onExportTask: (TaskEntity, List<NoteEntity>, Boolean) -> Unit,
    onAddNote: () -> Unit,
    onEditNote: (NoteEntity) -> Unit,
    onDeleteNote: (NoteEntity) -> Unit,
    onToggleCheckbox: (NoteEntity, Int, Boolean) -> Unit,
    onExportNote: (NoteEntity, Boolean) -> Unit,
    onInspectFiles: (List<Uri>) -> List<Triple<Uri, String, Long>>,
    onImportFiles: (List<Uri>, String?) -> Unit,
    onOpenFile: (VaultFileEntity) -> Unit,
    onDownloadFile: (VaultFileEntity) -> Unit,
    onSaveFileToDevice: (VaultFileEntity, Uri) -> Unit,
    onShareFiles: (List<VaultFileEntity>) -> Unit,
    onRenameFile: (VaultFileEntity, String) -> Unit,
    onUpdateFileDescription: (VaultFileEntity, String) -> Unit,
    onRemoveLocalCopy: (VaultFileEntity) -> Unit,
    onDeleteFile: (VaultFileEntity, Boolean) -> Unit,
    onExportZip: (List<VaultFileEntity>) -> Unit,
    onCreateCameraTarget: () -> Pair<File, Uri>,
    onImportCameraPhoto: (File, String?) -> Unit,
    onCameraMessage: (String) -> Unit,
    onExportNotesBundle: (List<NoteEntity>, List<VaultFileEntity>, String) -> Unit = { _, _, _ -> },
    onMoveNote: ((NoteEntity) -> Unit)? = null,
    onMoveFile: ((VaultFileEntity) -> Unit)? = null,
    onInsertImageToNote: ((VaultFileEntity) -> Unit)? = null,
    onOpenNoteImage: ((String, String) -> Unit)? = null,
    onOpenExternalFile: ((VaultFileEntity) -> Unit)? = null,
    headingOnlyMode: Boolean = false,
    onToggleHeadingOnly: (Boolean) -> Unit = {}
) {
    if (task == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    var showOverflow by remember { mutableStateOf(false) }
    var showStatusMenu by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showAddFileSourceDialog by remember { mutableStateOf(false) }
    var pendingCameraTempFile by remember { mutableStateOf<File?>(null) }
    var pendingCameraNamePrompt by remember { mutableStateOf<File?>(null) }
    var deleteNoteTarget by remember { mutableStateOf<NoteEntity?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onImportFiles(uris, null)
    }

    val galleryMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onImportFiles(uris, null)
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val tempFile = pendingCameraTempFile
        pendingCameraTempFile = null
        if (success && tempFile != null && tempFile.exists() && tempFile.length() > 0L) {
            pendingCameraNamePrompt = tempFile
        } else if (tempFile != null) {
            runCatching { tempFile.delete() }
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val (tempFile, tempUri) = onCreateCameraTarget()
            pendingCameraTempFile = tempFile
            takePictureLauncher.launch(tempUri)
        }.onFailure {
            pendingCameraTempFile?.let { f -> runCatching { f.delete() } }
            pendingCameraTempFile = null
            onCameraMessage("Camera unavailable on this device")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            onCameraMessage(strings.cameraPermissionRequired)
        }
    }

    fun requestCameraOrLaunch() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                title = {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("task_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showOverflow = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                            if (notes.isNotEmpty() || files.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(strings.exportNotesBundle) },
                                    leadingIcon = { Icon(Icons.Filled.IosShare, null) },
                                    onClick = { showOverflow = false; onExportNotesBundle(notes, files, task.title) }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Export PDF") },
                                leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) },
                                onClick = { showOverflow = false; onExportTask(task, notes, false) }
                            )
                            DropdownMenuItem(
                                text = { Text("Export Word (.docx)") },
                                leadingIcon = { Icon(Icons.Filled.Description, null) },
                                onClick = { showOverflow = false; onExportTask(task, notes, true) }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.delete, color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { showOverflow = false; showDeleteConfirm = true }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            // Page 9 Floating Speed-Dial Card + Blue Rounded-16dp Plus/Close FAB
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (showAddMenu) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 6.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.widthIn(min = 190.dp).padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showAddMenu = false
                                        onAddNote()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = strings.addNote,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showAddMenu = false
                                        showAddFileSourceDialog = true
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    Icons.Filled.AttachFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = strings.addFile,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                FloatingActionButton(
                    onClick = { showAddMenu = !showAddMenu },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    modifier = Modifier.testTag("task_detail_add_fab")
                ) {
                    Icon(
                        if (showAddMenu) Icons.Filled.Close else Icons.Filled.Add,
                        contentDescription = "Add Note or File"
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Pure White Task Sub-Header Strip (Page 9: Status Pill + Quick Actions + Start/End dates)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box {
                            val overdue = task.deadline != null && task.deadline < System.currentTimeMillis() && task.status != TaskStatus.COMPLETED.name
                            val pillBg = statusContainerColorFor(task.status, overdue)
                            val pillFg = statusContentColorFor(task.status, overdue)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = pillBg,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { showStatusMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = strings.taskStatusLabel(task.status),
                                        color = pillFg,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Icon(
                                        Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "Change status",
                                        tint = pillFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            DropdownMenu(expanded = showStatusMenu, onDismissRequest = { showStatusMenu = false }) {
                                TaskStatus.entries.forEach { st ->
                                    DropdownMenuItem(
                                        text = { Text(strings.taskStatusLabel(st.name)) },
                                        onClick = {
                                            showStatusMenu = false
                                            onUpdateStatus(task, st)
                                        }
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (task.categoryId != null) {
                                IconButton(onClick = { onOpenCategory(task.categoryId) }) {
                                    Icon(
                                        Icons.Filled.ChatBubbleOutline,
                                        contentDescription = "Knowledge Base Category",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            IconButton(onClick = { showEditDialog = true }) {
                                Icon(
                                    if (task.reminderEnabled) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                                    contentDescription = "Reminder",
                                    tint = if (task.reminderEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { showEditDialog = true }) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = strings.editTask,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "Start: ${DateFormatters.formatDate(task.startDate)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (task.deadline != null) {
                            Text(
                                text = "End: ${DateFormatters.formatDate(task.deadline)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (task.description.isNotBlank()) {
                        Text(
                            text = task.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            var taskNoteSearchQuery by remember(task.id) { mutableStateOf("") }
            val isBn = strings.navHome == "হোম"
            val filteredTaskNotes = remember(notes, taskNoteSearchQuery) {
                val q = taskNoteSearchQuery.trim()
                if (q.isBlank()) notes
                else notes.filter {
                    it.title.contains(q, ignoreCase = true) ||
                        it.plainTextPreview.contains(q, ignoreCase = true)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Notes FIRST
                if (notes.isNotEmpty()) {
                    item(key = "task_notes_search_bar") {
                        OutlinedTextField(
                            value = taskNoteSearchQuery,
                            onValueChange = { taskNoteSearchQuery = it },
                            placeholder = { Text(if (isBn) "টাস্ক নোট খুঁজুন..." else "Search task notes...") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                if (taskNoteSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { taskNoteSearchQuery = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("task_notes_search_input")
                        )
                    }
                }
                item {
                    NoteDisplayModeToggleBar(
                        strings = strings,
                        noteCount = filteredTaskNotes.size,
                        headingOnlyMode = headingOnlyMode,
                        onToggleHeadingOnly = onToggleHeadingOnly,
                        testTagPrefix = "task_note_display"
                    )
                }
                if (filteredTaskNotes.isEmpty()) {
                    item {
                        Text(
                            text = strings.noResults,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(filteredTaskNotes, key = { it.id }) { note ->
                        InlineNoteCard(
                            strings = strings,
                            note = note,
                            headingOnlyDefault = headingOnlyMode,
                            onEdit = { onEditNote(note) },
                            onDelete = { deleteNoteTarget = note },
                            onToggleCheckbox = { idx, checked -> onToggleCheckbox(note, idx, checked) },
                            onExportPdf = { onExportNote(note, false) },
                            onExportWord = { onExportNote(note, true) },
                            onExportBundle = { onExportNotesBundle(listOf(note), emptyList(), note.title.ifBlank { "TaskNote" }) },
                            onMoveNote = onMoveNote?.let { cb -> { cb(note) } },
                            onOpenNoteImage = onOpenNoteImage
                        )
                    }
                }

                // Files SECOND
                item {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.filesTab,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(modifier = Modifier.heightIn(min = 160.dp, max = 520.dp)) {
                        FileVaultSection(
                            strings = strings,
                            parentTitle = task.title,
                            files = files,
                            downloadProgress = downloadProgress,
                            largeFileThresholdBytes = largeFileThresholdBytes,
                            onInspectFiles = onInspectFiles,
                            onImportFiles = onImportFiles,
                            onOpenFile = onOpenFile,
                            onOpenExternalFile = onOpenExternalFile,
                            onDownloadFile = onDownloadFile,
                            onSaveFileToDevice = onSaveFileToDevice,
                            onShareFiles = onShareFiles,
                            onRenameFile = onRenameFile,
                            onUpdateFileDescription = onUpdateFileDescription,
                            onRemoveLocalCopy = onRemoveLocalCopy,
                            onDeleteFile = onDeleteFile,
                            onExportZip = onExportZip,
                            onCreateCameraTarget = onCreateCameraTarget,
                            onImportCameraPhoto = onImportCameraPhoto,
                            onCameraMessage = onCameraMessage,
                            showHeader = false,
                            onMoveFile = onMoveFile,
                            onInsertImageToNote = onInsertImageToNote
                        )
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        TaskCreateEditDialog(
            strings = strings,
            existing = task,
            categories = categories,
            onDismiss = { showEditDialog = false },
            onSave = { t, d, s, dl, c, st, rEn, rAt ->
                onSaveTask(task, t, d, s, dl, c, st, rEn, rAt)
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("${strings.delete}: ${task.title}") },
            text = { Text("Move this task to Recycle Bin for 30 days?") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteTask(task)
                    onBack()
                }) { Text(strings.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(strings.cancel) } }
        )
    }

    deleteNoteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteNoteTarget = null },
            title = { Text("${strings.delete}: ${target.title.ifBlank { "Note" }}") },
            text = { Text("Move this task note to Recycle Bin?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteNote(target)
                    deleteNoteTarget = null
                }) { Text(strings.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteNoteTarget = null }) { Text(strings.cancel) } }
        )
    }

    if (showAddFileSourceDialog) {
        AlertDialog(
            onDismissRequest = { showAddFileSourceDialog = false },
            title = { Text(strings.addFile) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = {
                            showAddFileSourceDialog = false
                            runCatching {
                                galleryMediaPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }.onFailure {
                                filePicker.launch(arrayOf("image/*", "video/*"))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("task_add_file_gallery_btn")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.chooseFromGallery)
                    }
                    FilledTonalButton(
                        onClick = {
                            showAddFileSourceDialog = false
                            requestCameraOrLaunch()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("task_add_file_camera_btn")
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.takePhotoCamera)
                    }
                    OutlinedButton(
                        onClick = {
                            showAddFileSourceDialog = false
                            filePicker.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth().testTag("task_add_file_picker_btn")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.chooseFromDevice)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddFileSourceDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    pendingCameraNamePrompt?.let { tempFile ->
        var baseName by remember(tempFile.absolutePath) { mutableStateOf(tempFile.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = {
                runCatching { tempFile.delete() }
                pendingCameraNamePrompt = null
            },
            title = { Text(strings.takePhotoCamera) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = baseName,
                        onValueChange = { baseName = it },
                        label = { Text("Short Display Name (e.g. Spot_Photo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Extension: .jpg", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingCameraNamePrompt = null
                    onImportCameraPhoto(tempFile, baseName)
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = {
                    runCatching { tempFile.delete() }
                    pendingCameraNamePrompt = null
                }) { Text(strings.cancel) }
            }
        )
    }
}

private fun statusColorFor(status: String, overdue: Boolean): Color {
    if (overdue) return StatusOverdue
    return when (status) {
        TaskStatus.COMPLETED.name -> StatusCompleted
        TaskStatus.IN_PROGRESS.name -> StatusInProgress
        TaskStatus.PENDING.name -> StatusPending
        else -> StatusNotStarted
    }
}

private fun statusContainerColorFor(status: String, overdue: Boolean): Color {
    if (overdue) return Color(0xFFFEE2E2)
    return when (status) {
        TaskStatus.COMPLETED.name -> Color(0xFFDCFCE7)
        TaskStatus.IN_PROGRESS.name -> Color(0xFFDBEAFE)
        TaskStatus.PENDING.name -> Color(0xFFFEF3C7)
        else -> Color(0xFFE8EEF5)
    }
}

private fun statusContentColorFor(status: String, overdue: Boolean): Color {
    if (overdue) return StatusOverdue
    return when (status) {
        TaskStatus.COMPLETED.name -> Color(0xFF15803D)
        TaskStatus.IN_PROGRESS.name -> Color(0xFF1D4ED8)
        TaskStatus.PENDING.name -> Color(0xFFB45309)
        else -> Color(0xFF475569)
    }
}

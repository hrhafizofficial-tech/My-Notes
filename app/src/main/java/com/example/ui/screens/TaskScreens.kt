package com.example.ui.screens

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.*
import com.example.data.preferences.TaskViewMode
import com.example.ui.theme.*
import java.io.File
import java.util.Calendar

private enum class TaskFilter { ALL, NOT_STARTED, IN_PROGRESS, PENDING, COMPLETED, OVERDUE }

@Composable
fun TaskListScreen(
    strings: AppStrings,
    tasks: List<TaskEntity>,
    categories: List<CategoryEntity>,
    viewMode: TaskViewMode,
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
    var showCreateDialog by remember { mutableStateOf(false) }

    val now = remember { System.currentTimeMillis() }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }

    fun isOverdue(t: TaskEntity): Boolean =
        t.deadline != null && t.deadline < now && t.status != TaskStatus.COMPLETED.name

    val totalCount = tasks.size
    val inProgressCount = tasks.count { it.status == TaskStatus.IN_PROGRESS.name }
    val completedCount = tasks.count { it.status == TaskStatus.COMPLETED.name }
    val pendingCount = tasks.count { it.status == TaskStatus.PENDING.name }
    val overdueCount = tasks.count { isOverdue(it) }

    val filteredTasks = remember(tasks, activeFilter) {
        when (activeFilter) {
            TaskFilter.ALL -> tasks
            TaskFilter.NOT_STARTED -> tasks.filter { it.status == TaskStatus.NOT_STARTED.name }
            TaskFilter.IN_PROGRESS -> tasks.filter { it.status == TaskStatus.IN_PROGRESS.name }
            TaskFilter.PENDING -> tasks.filter { it.status == TaskStatus.PENDING.name }
            TaskFilter.COMPLETED -> tasks.filter { it.status == TaskStatus.COMPLETED.name }
            TaskFilter.OVERDUE -> tasks.filter { isOverdue(it) }
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                modifier = Modifier.testTag("tasks_add_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = strings.newTask)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.taskManagement,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = {
                        val next = if (viewMode == TaskViewMode.CARD) TaskViewMode.LIST else TaskViewMode.CARD
                        onToggleViewMode(next)
                    },
                    modifier = Modifier.testTag("tasks_view_toggle_btn")
                ) {
                    Icon(
                        imageVector = if (viewMode == TaskViewMode.CARD) Icons.Filled.ViewList else Icons.Filled.ViewModule,
                        contentDescription = "Switch View Mode"
                    )
                }
            }

            // Overview Strip (No Progress Bar / Percentage!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskMiniOverviewChip(strings.total, totalCount, MaterialTheme.colorScheme.primary)
                TaskMiniOverviewChip(strings.inProgress, inProgressCount, StatusInProgress)
                TaskMiniOverviewChip(strings.completed, completedCount, StatusCompleted)
                TaskMiniOverviewChip(strings.pending, pendingCount, StatusPending)
                TaskMiniOverviewChip(strings.overdue, overdueCount, StatusOverdue)
            }

            Spacer(Modifier.height(8.dp))

            // Filters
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
                    }
                    FilterChip(
                        selected = activeFilter == f,
                        onClick = { activeFilter = f },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (filteredTasks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.TaskAlt, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(strings.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(if (viewMode == TaskViewMode.CARD) 10.dp else 6.dp),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    items(filteredTasks, key = { it.id }) { task ->
                        val catName = task.categoryId?.let { categoryMap[it]?.name }
                        val overdue = isOverdue(task)
                        if (viewMode == TaskViewMode.CARD) {
                            TaskCardRow(strings, task, catName, overdue) { onOpenTask(task.id) }
                        } else {
                            TaskCompactListRow(strings, task, catName, overdue) { onOpenTask(task.id) }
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
private fun TaskMiniOverviewChip(label: String, count: Int, color: Color) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(count.toString(), fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun TaskCardRow(
    strings: AppStrings,
    task: TaskEntity,
    categoryName: String?,
    overdue: Boolean,
    onClick: () -> Unit
) {
    val statusColor = statusColorFor(task.status, overdue)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("task_card_${task.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = if (overdue) strings.overdue else strings.taskStatusLabel(task.status),
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Start: ${DateFormatters.formatDate(task.startDate)}", style = MaterialTheme.typography.labelSmall)
                if (task.deadline != null) {
                    Text(
                        text = "Due: ${DateFormatters.formatDate(task.deadline)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (overdue) StatusOverdue else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!categoryName.isNullOrBlank()) {
                    Text("• $categoryName", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                text = "Updated: ${DateFormatters.formatDateTime(task.updatedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
    val statusColor = statusColorFor(task.status, overdue)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${DateFormatters.formatDate(task.startDate)}${if (task.deadline != null) " → ${DateFormatters.formatDate(task.deadline)}" else ""}${if (categoryName != null) " • $categoryName" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (overdue) strings.overdue else strings.taskStatusLabel(task.status),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = statusColor
            )
        }
    }
}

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
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var startDate by remember { mutableLongStateOf(existing?.startDate ?: System.currentTimeMillis()) }
    var deadline by remember { mutableStateOf<Long?>(existing?.deadline) }
    var selectedCategoryId by remember { mutableStateOf(existing?.categoryId) }
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: false) }
    var reminderAt by remember { mutableStateOf(existing?.reminderAt) }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }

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

    fun pickDateTime(initial: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initial }
        DatePickerDialog(
            context,
            { _, y, m, d ->
                cal.set(y, m, d)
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
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) strings.newTask else strings.editTask) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task Title *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("task_title_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (Optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate(startDate) { startDate = it } }, modifier = Modifier.weight(1f)) {
                        Text("Start: ${DateFormatters.formatDate(startDate)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { pickDate(deadline ?: startDate) { deadline = it } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (deadline != null) "Due: ${DateFormatters.formatDate(deadline)}" else "Deadline (Opt)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Knowledge Base Category Picker (from Room)
                Box {
                    val catName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: "No Category (Optional)"
                    OutlinedButton(
                        onClick = { categoryDropdownExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Category: $catName")
                    }
                    DropdownMenu(
                        expanded = categoryDropdownExpanded,
                        onDismissRequest = { categoryDropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("None") },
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Reminder")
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
                    OutlinedButton(
                        onClick = { pickDateTime(reminderAt ?: System.currentTimeMillis()) { reminderAt = it } },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Reminder: ${DateFormatters.formatDateTime(reminderAt)}")
                    }
                }
            }
        },
        confirmButton = {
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
                modifier = Modifier.testTag("task_save_btn")
            ) { Text(strings.confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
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
    onCameraMessage: (String) -> Unit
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
        topBar = {
            TopAppBar(
                title = { Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
            // Single Plus Button with exact two menu items: Note, File
            Box {
                FloatingActionButton(
                    onClick = { showAddMenu = true },
                    modifier = Modifier.testTag("task_detail_add_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add Note or File")
                }
                DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(strings.addNote) },
                        leadingIcon = { Icon(Icons.Filled.NoteAdd, null) },
                        onClick = { showAddMenu = false; onAddNote() }
                    )
                    DropdownMenuItem(
                        text = { Text(strings.addFile) },
                        leadingIcon = { Icon(Icons.Filled.AttachFile, null) },
                        onClick = { showAddMenu = false; showAddFileSourceDialog = true }
                    )
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Compact Top Row: small Status Dropdown, KB Reference Icon, Reminder Icon, Edit Task Icon
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box {
                        val overdue = task.deadline != null && task.deadline < System.currentTimeMillis() && task.status != TaskStatus.COMPLETED.name
                        val sColor = statusColorFor(task.status, overdue)
                        OutlinedButton(
                            onClick = { showStatusMenu = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(strings.taskStatusLabel(task.status), color = sColor, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = sColor)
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

                    Row {
                        if (task.categoryId != null) {
                            IconButton(onClick = { onOpenCategory(task.categoryId) }) {
                                Icon(Icons.Filled.Folder, contentDescription = "Knowledge Base Category")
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
                            Icon(Icons.Filled.Edit, contentDescription = strings.editTask)
                        }
                    }
                }
            }

            // Compact Dates & Subtle Description (no large description block)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("Start: ${DateFormatters.formatDate(task.startDate)}", style = MaterialTheme.typography.labelMedium)
                    if (task.deadline != null) {
                        Text("End: ${DateFormatters.formatDate(task.deadline)}", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (task.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = task.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Notes FIRST (Full Inline, Newest First)
            item {
                Text("${strings.notesTab} (${notes.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (notes.isEmpty()) {
                item {
                    Text(strings.noResults, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(notes, key = { it.id }) { note ->
                    InlineNoteCard(
                        strings = strings,
                        note = note,
                        onEdit = { onEditNote(note) },
                        onDelete = { deleteNoteTarget = note },
                        onToggleCheckbox = { idx, checked -> onToggleCheckbox(note, idx, checked) },
                        onExportPdf = { onExportNote(note, false) },
                        onExportWord = { onExportNote(note, true) }
                    )
                }
            }

            // Files SECOND
            item {
                Spacer(Modifier.height(4.dp))
                Text("${strings.filesTab} (${files.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Box(modifier = Modifier.heightIn(min = 180.dp, max = 520.dp)) {
                    FileVaultSection(
                        strings = strings,
                        parentTitle = task.title,
                        files = files,
                        downloadProgress = downloadProgress,
                        largeFileThresholdBytes = largeFileThresholdBytes,
                        onInspectFiles = onInspectFiles,
                        onImportFiles = onImportFiles,
                        onOpenFile = onOpenFile,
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
                        showHeader = false
                    )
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
                        Icon(Icons.Filled.AttachFile, contentDescription = null)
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

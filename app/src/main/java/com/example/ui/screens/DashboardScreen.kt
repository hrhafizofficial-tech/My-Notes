package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.*
import com.example.ui.theme.*
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    strings: AppStrings,
    categories: List<CategoryEntity>,
    tasks: List<TaskEntity>,
    notes: List<NoteEntity>,
    files: List<VaultFileEntity>,
    notifications: List<AppNotificationEntity>,
    onOpenKnowledgeBase: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onMarkAllRead: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showNotificationsSheet by remember { mutableStateOf(false) }

    val now = remember { System.currentTimeMillis() }
    val sevenDaysMs = TimeUnit.DAYS.toMillis(7)
    val unreadCount = notifications.count { !it.isRead }

    val totalTasks = tasks.size
    val inProgressCount = tasks.count { it.status == TaskStatus.IN_PROGRESS.name }
    val completedCount = tasks.count { it.status == TaskStatus.COMPLETED.name }
    val pendingCount = tasks.count { it.status == TaskStatus.PENDING.name }
    val overdueCount = tasks.count {
        it.deadline != null && it.deadline < now && it.status != TaskStatus.COMPLETED.name
    }
    val upcomingCount = tasks.count {
        it.deadline != null && it.deadline >= now && it.deadline <= now + sevenDaysMs && it.status != TaskStatus.COMPLETED.name
    }

    val trimmedQuery = searchQuery.trim()
    val matchingCategories = remember(trimmedQuery, categories) {
        if (trimmedQuery.isBlank()) emptyList()
        else categories.filter { it.name.contains(trimmedQuery, true) || it.description.contains(trimmedQuery, true) }
    }
    val matchingTasks = remember(trimmedQuery, tasks) {
        if (trimmedQuery.isBlank()) emptyList()
        else tasks.filter { it.title.contains(trimmedQuery, true) || it.description.contains(trimmedQuery, true) }
    }
    val matchingNotes = remember(trimmedQuery, notes) {
        if (trimmedQuery.isBlank()) emptyList()
        else notes.filter { it.title.contains(trimmedQuery, true) || it.plainTextPreview.contains(trimmedQuery, true) }
    }
    val matchingFiles = remember(trimmedQuery, files) {
        if (trimmedQuery.isBlank()) emptyList()
        else files.filter { it.displayName.contains(trimmedQuery, true) || it.storageName.contains(trimmedQuery, true) }
    }

    data class RecentItem(val title: String, val subtitle: String, val updatedAt: Long, val onClick: () -> Unit)
    val recentActivities = remember(categories, tasks, notes, files) {
        val items = mutableListOf<RecentItem>()
        tasks.take(5).forEach { t ->
            items.add(RecentItem(t.title, "${strings.taskManagement} • ${strings.taskStatusLabel(t.status)}", t.updatedAt) { onOpenTask(t.id) })
        }
        notes.take(5).forEach { n ->
            items.add(
                RecentItem(
                    n.title.ifBlank { "Untitled Note" },
                    n.plainTextPreview.ifBlank { strings.notesTab },
                    n.updatedAt
                ) {
                    if (n.parentType == ParentType.CATEGORY.name) onOpenCategory(n.parentId) else onOpenTask(n.parentId)
                }
            )
        }
        files.take(4).forEach { f ->
            items.add(
                RecentItem(
                    f.displayName,
                    "${DateFormatters.formatBytes(f.sizeBytes)} • ${f.parentName}",
                    f.updatedAt
                ) {
                    if (f.parentType == ParentType.CATEGORY.name) onOpenCategory(f.parentId) else onOpenTask(f.parentId)
                }
            )
        }
        items.sortedByDescending { it.updatedAt }.take(8)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header with App Name & In-app Notification Bell
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = { showNotificationsSheet = true },
                    modifier = Modifier.testTag("dashboard_notifications_btn")
                ) {
                    BadgedBox(
                        badge = {
                            if (unreadCount > 0) {
                                Badge { Text(unreadCount.toString()) }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Notifications,
                            contentDescription = strings.notificationsReminders
                        )
                    }
                }
            }
        }

        // Global Search
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(strings.searchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("global_search_input")
            )
        }

        // Search Results if active
        if (trimmedQuery.isNotBlank()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val totalHits = matchingCategories.size + matchingTasks.size + matchingNotes.size + matchingFiles.size
                        if (totalHits == 0) {
                            Text(strings.noResults, style = MaterialTheme.typography.bodyMedium)
                        } else {
                            matchingCategories.forEach { cat ->
                                ListItem(
                                    headlineContent = { Text(cat.name) },
                                    supportingContent = { Text(strings.knowledgeBase) },
                                    leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                                    modifier = Modifier.clickable { onOpenCategory(cat.id) }
                                )
                            }
                            matchingTasks.forEach { task ->
                                ListItem(
                                    headlineContent = { Text(task.title) },
                                    supportingContent = { Text("${strings.taskManagement} • ${strings.taskStatusLabel(task.status)}") },
                                    leadingContent = { Icon(Icons.Filled.TaskAlt, contentDescription = null) },
                                    modifier = Modifier.clickable { onOpenTask(task.id) }
                                )
                            }
                            matchingNotes.forEach { note ->
                                ListItem(
                                    headlineContent = { Text(note.title.ifBlank { "Untitled Note" }) },
                                    supportingContent = { Text(note.plainTextPreview, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingContent = { Icon(Icons.Filled.Description, contentDescription = null) },
                                    modifier = Modifier.clickable {
                                        if (note.parentType == ParentType.CATEGORY.name) onOpenCategory(note.parentId) else onOpenTask(note.parentId)
                                    }
                                )
                            }
                            matchingFiles.forEach { file ->
                                ListItem(
                                    headlineContent = { Text(file.displayName) },
                                    supportingContent = { Text("${file.parentName} • ${DateFormatters.formatBytes(file.sizeBytes)}") },
                                    leadingContent = { Icon(Icons.Filled.AttachFile, contentDescription = null) },
                                    modifier = Modifier.clickable {
                                        if (file.parentType == ParentType.CATEGORY.name) onOpenCategory(file.parentId) else onOpenTask(file.parentId)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Two Main Module Cards: Knowledge Base & Task Management
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ModuleMainCard(
                    title = strings.knowledgeBase,
                    countText = "${categories.size} • ${notes.count { it.parentType == ParentType.CATEGORY.name }}",
                    icon = Icons.AutoMirrored.Filled.LibraryBooks,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_knowledge_card"),
                    onClick = onOpenKnowledgeBase
                )
                ModuleMainCard(
                    title = strings.taskManagement,
                    countText = "$totalTasks • $inProgressCount",
                    icon = Icons.Filled.TaskAlt,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_tasks_card"),
                    onClick = onOpenTasks
                )
            }
        }

        // Task Overview Summary Cards (Icon top-right, Number centered, Label centered)
        item {
            Text(
                text = strings.taskOverview,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryStatCard(strings.total, totalTasks, Icons.Filled.Assignment, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    SummaryStatCard(strings.inProgress, inProgressCount, Icons.Filled.Autorenew, StatusInProgress, Modifier.weight(1f))
                    SummaryStatCard(strings.completed, completedCount, Icons.Filled.CheckCircle, StatusCompleted, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SummaryStatCard(strings.pending, pendingCount, Icons.Filled.HourglassBottom, StatusPending, Modifier.weight(1f))
                    SummaryStatCard(strings.overdue, overdueCount, Icons.Filled.WarningAmber, StatusOverdue, Modifier.weight(1f))
                    SummaryStatCard(strings.upcomingDeadlines, upcomingCount, Icons.Filled.Event, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                }
            }
        }

        // Recent Activity
        item {
            Text(
                text = strings.recentActivity,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (recentActivities.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = strings.noResults,
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(recentActivities) { item ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { item.onClick() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = DateFormatters.formatDate(item.updatedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showNotificationsSheet) {
        ModalBottomSheet(onDismissRequest = { showNotificationsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.notificationsReminders, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onMarkAllRead) { Text("Mark all read") }
                }
                if (notifications.isEmpty()) {
                    Text(strings.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    notifications.take(20).forEach { notif ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (notif.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onMarkNotificationRead(notif.id)
                                    showNotificationsSheet = false
                                    onOpenTask(notif.taskId)
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(notif.title, fontWeight = FontWeight.SemiBold)
                                Text(notif.message, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    DateFormatters.formatDateTime(notif.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ModuleMainCard(
    title: String,
    countText: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = modifier
            .heightIn(min = 112.dp)
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(icon, contentDescription = title, tint = contentColor, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
fun SummaryStatCard(
    label: String,
    count: Int,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    // Section 10: Icon top-right, count centered, label centered
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = modifier.height(94.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accentColor,
                modifier = Modifier
                    .size(18.dp)
                    .align(Alignment.TopEnd)
            )
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

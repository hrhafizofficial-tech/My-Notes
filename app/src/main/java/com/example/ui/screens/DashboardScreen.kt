package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.AppStrings
import com.example.core.DateFormatters
import com.example.data.local.entity.*
import com.example.ui.theme.*
import java.util.concurrent.TimeUnit

private enum class RecentKind { NOTE, FILE, TASK }

private data class DashboardRecentItem(
    val kind: RecentKind,
    val title: String,
    val subtitle: String,
    val updatedAt: Long,
    val onClick: () -> Unit
)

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
    onOpenTasksWithFilter: (String) -> Unit = { onOpenTasks() },
    onOpenCategory: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onMarkAllRead: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showNotificationsSheet by remember { mutableStateOf(false) }
    var showAllRecent by remember { mutableStateOf(false) }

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

    val categoryMap = remember(categories) { categories.associateBy { it.id } }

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

    val recentActivities = remember(categories, tasks, notes, files, showAllRecent) {
        val items = mutableListOf<DashboardRecentItem>()
        notes.take(8).forEach { n ->
            val parentLabel = if (n.parentType == ParentType.CATEGORY.name) {
                "${strings.navKnowledge} · ${categoryMap[n.parentId]?.name ?: ""}".trimEnd(' ', '·')
            } else {
                strings.navTasks
            }
            items.add(
                DashboardRecentItem(
                    kind = RecentKind.NOTE,
                    title = n.title.ifBlank { "Untitled Note" },
                    subtitle = parentLabel,
                    updatedAt = n.updatedAt
                ) {
                    if (n.parentType == ParentType.CATEGORY.name) onOpenCategory(n.parentId) else onOpenTask(n.parentId)
                }
            )
        }
        files.take(6).forEach { f ->
            items.add(
                DashboardRecentItem(
                    kind = RecentKind.FILE,
                    title = f.displayName,
                    subtitle = "${f.parentName} • ${DateFormatters.formatBytes(f.sizeBytes)}",
                    updatedAt = f.updatedAt
                ) {
                    if (f.parentType == ParentType.CATEGORY.name) onOpenCategory(f.parentId) else onOpenTask(f.parentId)
                }
            )
        }
        tasks.take(6).forEach { t ->
            items.add(
                DashboardRecentItem(
                    kind = RecentKind.TASK,
                    title = t.title,
                    subtitle = "${strings.navTasks} · ${strings.taskStatusLabel(t.status)}",
                    updatedAt = t.updatedAt
                ) { onOpenTask(t.id) }
            )
        }
        val sorted = items.sortedByDescending { it.updatedAt }
        if (showAllRecent) sorted.take(15) else sorted.take(4)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Solid Cobalt Blue Top Header + Embedded White Search Pill (Page 1)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primary)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFF59E0B),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.FolderSpecial,
                                contentDescription = null,
                                tint = Color(0xFF1E293B),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                IconButton(
                    onClick = { showNotificationsSheet = true },
                    modifier = Modifier.testTag("dashboard_notifications_btn")
                ) {
                    BadgedBox(
                        badge = {
                            if (unreadCount > 0) {
                                Badge(containerColor = Color(0xFFEF4444), contentColor = Color.White) {
                                    Text(unreadCount.toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Notifications,
                            contentDescription = strings.notificationsReminders,
                            tint = Color.White
                        )
                    }
                }
            }

            // Crisp White Rounded Search Bar inside Blue Header
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = strings.searchHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("global_search_input")
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Search Results when active
            if (trimmedQuery.isNotBlank()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val totalHits = matchingCategories.size + matchingTasks.size + matchingNotes.size + matchingFiles.size
                            if (totalHits == 0) {
                                Text(strings.noResults, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
                            } else {
                                matchingCategories.forEach { cat ->
                                    ListItem(
                                        headlineContent = { Text(cat.name) },
                                        supportingContent = { Text(strings.knowledgeBase) },
                                        leadingContent = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                                        modifier = Modifier.clickable { onOpenCategory(cat.id) }
                                    )
                                }
                                matchingTasks.forEach { task ->
                                    ListItem(
                                        headlineContent = { Text(task.title) },
                                        supportingContent = { Text("${strings.taskManagement} · ${strings.taskStatusLabel(task.status)}") },
                                        leadingContent = { Icon(Icons.Filled.TaskAlt, null, tint = Color(0xFF157A4C)) },
                                        modifier = Modifier.clickable { onOpenTask(task.id) }
                                    )
                                }
                                matchingNotes.forEach { note ->
                                    ListItem(
                                        headlineContent = { Text(note.title.ifBlank { "Untitled Note" }) },
                                        supportingContent = { Text(note.plainTextPreview, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingContent = { Icon(Icons.Filled.Description, null, tint = MaterialTheme.colorScheme.primary) },
                                        modifier = Modifier.clickable {
                                            if (note.parentType == ParentType.CATEGORY.name) onOpenCategory(note.parentId) else onOpenTask(note.parentId)
                                        }
                                    )
                                }
                                matchingFiles.forEach { file ->
                                    ListItem(
                                        headlineContent = { Text(file.displayName) },
                                        supportingContent = { Text("${file.parentName} · ${DateFormatters.formatBytes(file.sizeBytes)}") },
                                        leadingContent = { Icon(Icons.Filled.AttachFile, null, tint = PdfIconRed) },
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

            // Dual Hero Module Cards: Royal Blue Knowledge Base & Emerald Green Task Management (Page 1)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HeroModuleCard(
                        title = strings.knowledgeBase,
                        subtitle = "${categories.size} ${if (strings.navHome == "হোম") "ক্যাটাগরি" else "Categories"}",
                        icon = Icons.AutoMirrored.Filled.Chat,
                        containerColor = Color(0xFF1E57CE),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_knowledge_card"),
                        onClick = onOpenKnowledgeBase
                    )
                    HeroModuleCard(
                        title = strings.taskManagement,
                        subtitle = "$totalTasks ${if (strings.navHome == "হোম") "টাস্ক" else "Tasks"}",
                        icon = Icons.Filled.CheckBox,
                        containerColor = Color(0xFF157A4C),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_tasks_card"),
                        onClick = onOpenTasks
                    )
                }
            }

            // Task Overview 2x3 Grid (Page 1)
            item {
                Text(
                    text = strings.taskOverview,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryStatCard(strings.total, totalTasks, Icons.Filled.FormatListBulleted, MaterialTheme.colorScheme.primary, Modifier.weight(1f).testTag("stat_card_all")) {
                            onOpenTasksWithFilter("ALL")
                        }
                        SummaryStatCard(strings.inProgress, inProgressCount, Icons.Filled.Schedule, StatusInProgress, Modifier.weight(1f).testTag("stat_card_in_progress")) {
                            onOpenTasksWithFilter("IN_PROGRESS")
                        }
                        SummaryStatCard(strings.completed, completedCount, Icons.Filled.CheckCircleOutline, StatusCompleted, Modifier.weight(1f).testTag("stat_card_completed")) {
                            onOpenTasksWithFilter("COMPLETED")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        SummaryStatCard(strings.pending, pendingCount, Icons.Filled.PauseCircleOutline, StatusPending, Modifier.weight(1f).testTag("stat_card_pending")) {
                            onOpenTasksWithFilter("PENDING")
                        }
                        SummaryStatCard(strings.overdue, overdueCount, Icons.Filled.WarningAmber, StatusOverdue, Modifier.weight(1f).testTag("stat_card_overdue")) {
                            onOpenTasksWithFilter("OVERDUE")
                        }
                        SummaryStatCard(strings.upcomingDeadlines, upcomingCount, Icons.Filled.DateRange, Color(0xFF7C3AED), Modifier.weight(1f).testTag("stat_card_upcoming")) {
                            onOpenTasksWithFilter("UPCOMING")
                        }
                    }
                }
            }

            // Recent Activity Header + "সব দেখুন" link
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.recentActivity,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (recentActivities.isNotEmpty()) {
                        TextButton(
                            onClick = { showAllRecent = !showAllRecent },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (showAllRecent) (if (strings.navHome == "হোম") "কম দেখুন" else "Show less")
                                else (if (strings.navHome == "হোম") "সব দেখুন" else "See all"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Unified Recent Activity Card (Page 1)
            item {
                if (recentActivities.isEmpty()) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.noResults,
                            modifier = Modifier.padding(18.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            recentActivities.forEachIndexed { idx, item ->
                                val (icon, tint) = when (item.kind) {
                                    RecentKind.NOTE -> Icons.Filled.Description to Color(0xFF1D4ED8)
                                    RecentKind.FILE -> Icons.Filled.InsertDriveFile to Color(0xFFD93025)
                                    RecentKind.TASK -> Icons.Filled.CheckBox to Color(0xFF157A4C)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { item.onClick() }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(tint.copy(alpha = 0.12f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = DateFormatters.formatRelativeTime(item.updatedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (idx < recentActivities.lastIndex) {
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
private fun HeroModuleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier
            .height(126.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
fun SummaryStatCard(
    label: String,
    count: Int,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = modifier
            .height(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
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
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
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

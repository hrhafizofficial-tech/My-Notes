package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.AppStrings
import com.example.data.drive.DriveAuthManager
import com.example.data.local.entity.NoteEntity
import com.example.data.local.entity.ParentType
import com.example.data.local.entity.VaultFileEntity
import com.example.notifications.TaskReminderScheduler
import com.example.ui.navigation.AppRoute
import com.example.ui.screens.*
import com.example.ui.theme.InvestigationProTheme
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.NoteEditorViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val incomingIntentFlow = MutableStateFlow<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingIntentFlow.value = intent
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val app = application as InvestigationApp
        val initialTaskId = intent?.getStringExtra(TaskReminderScheduler.EXTRA_TASK_ID)
        incomingIntentFlow.value = intent

        setContent {
            val mainViewModel: MainViewModel = viewModel(
                factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return MainViewModel(app.container) as T
                    }
                }
            )
            val pendingIntent by incomingIntentFlow.collectAsStateWithLifecycle()
            LaunchedEffect(pendingIntent) {
                pendingIntent?.let {
                    mainViewModel.handleIncomingIntent(it)
                    incomingIntentFlow.value = null
                }
            }
            val prefs by mainViewModel.preferencesState.collectAsStateWithLifecycle()
            val isLocked by mainViewModel.isLocked.collectAsStateWithLifecycle()
            val strings = remember(prefs.language) { AppStrings.forLanguage(prefs.language) }
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }

            // App Lock lifecycle observer
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> app.container.pinLockManager.onAppBackgrounded()
                        Lifecycle.Event.ON_START -> scope.launch { app.container.pinLockManager.onAppForegrounded() }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // Toast / Snackbar messages
            LaunchedEffect(Unit) {
                mainViewModel.toastMessage.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }

            var pendingPinRecovery by remember { mutableStateOf<String?>(null) }
            var pinRecoveryError by remember { mutableStateOf<String?>(null) }

            // Google Drive OAuth Consent Launcher
            val driveAuthLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                scope.launch {
                    when (val authRes = app.container.driveAuthManager.handleAuthorizationIntentResult(result.data)) {
                        is DriveAuthManager.AuthLaunchResult.Authorized -> {
                            val recoveryPin = pendingPinRecovery
                            if (recoveryPin != null) {
                                pendingPinRecovery = null
                                val expected = prefs.googleEmail
                                if (expected.isNullOrBlank() || authRes.email.equals(expected, ignoreCase = true)) {
                                    app.container.pinLockManager.resetPinAfterGoogleVerification(recoveryPin)
                                    pinRecoveryError = null
                                    mainViewModel.emitMessage("PIN reset verified with Google Account")
                                } else {
                                    pinRecoveryError = "Signed-in account (${authRes.email ?: "unknown"}) does not match $expected"
                                }
                            } else {
                                mainViewModel.emitMessage("Google Drive connected: ${authRes.email ?: "Authorized"}")
                                mainViewModel.syncNow()
                            }
                        }
                        is DriveAuthManager.AuthLaunchResult.Failed -> {
                            if (pendingPinRecovery != null) {
                                pendingPinRecovery = null
                                pinRecoveryError = authRes.message
                            } else {
                                mainViewModel.emitMessage(authRes.message)
                            }
                        }
                        else -> Unit
                    }
                }
            }

            val connectGoogleDrive: () -> Unit = {
                scope.launch {
                    when (val res = app.container.driveAuthManager.requestDriveAuthorization(this@MainActivity)) {
                        is DriveAuthManager.AuthLaunchResult.Authorized -> {
                            app.container.driveAuthManager.finalizeTokenAndFetchProfile(res.accessToken)
                            mainViewModel.emitMessage("Google Drive connected")
                            mainViewModel.syncNow()
                        }
                        is DriveAuthManager.AuthLaunchResult.NeedsConsent -> {
                            driveAuthLauncher.launch(res.intentSenderRequest)
                        }
                        is DriveAuthManager.AuthLaunchResult.Failed -> {
                            mainViewModel.emitMessage("OAuth unavailable: ${res.message}. Local mode remains active.")
                        }
                    }
                }
            }

            InvestigationProTheme(
                themePreset = prefs.themePreset,
                customColorHex = prefs.customColorHex,
                appearanceMode = prefs.appearanceMode
            ) {
                if (isLocked && prefs.pinEnabled) {
                    PinLockScreen(
                        hasGoogleAccount = !prefs.googleEmail.isNullOrBlank(),
                        googleEmail = prefs.googleEmail,
                        recoveryError = pinRecoveryError,
                        onVerifyPin = { pin -> mainViewModel.unlockPin(pin) },
                        onRecoverPinWithGoogle = { newPin ->
                            scope.launch {
                                pinRecoveryError = null
                                when (val res = app.container.driveAuthManager.requestDriveAuthorization(this@MainActivity)) {
                                    is DriveAuthManager.AuthLaunchResult.Authorized -> {
                                        val (verifiedEmail, _) = app.container.driveAuthManager.finalizeTokenAndFetchProfile(res.accessToken)
                                        val expected = prefs.googleEmail
                                        if (expected.isNullOrBlank() || verifiedEmail.equals(expected, ignoreCase = true)) {
                                            app.container.pinLockManager.resetPinAfterGoogleVerification(newPin)
                                            mainViewModel.emitMessage("PIN reset verified with Google Account")
                                        } else {
                                            pinRecoveryError = "Verified Google account does not match $expected"
                                        }
                                    }
                                    is DriveAuthManager.AuthLaunchResult.NeedsConsent -> {
                                        pendingPinRecovery = newPin
                                        driveAuthLauncher.launch(res.intentSenderRequest)
                                    }
                                    is DriveAuthManager.AuthLaunchResult.Failed -> {
                                        pinRecoveryError = "Google verification failed (internet required): ${res.message}"
                                    }
                                }
                            }
                        }
                    )
                } else {
                    InvestigationProShell(
                        strings = strings,
                        mainViewModel = mainViewModel,
                        snackbarHostState = snackbarHostState,
                        initialTaskId = initialTaskId,
                        onConnectGoogleDrive = connectGoogleDrive
                    )
                }
            }
        }
    }
}

@Composable
private fun InvestigationProShell(
    strings: AppStrings,
    mainViewModel: MainViewModel,
    snackbarHostState: SnackbarHostState,
    initialTaskId: String?,
    onConnectGoogleDrive: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination

    val prefs by mainViewModel.preferencesState.collectAsStateWithLifecycle()
    val categories by mainViewModel.categories.collectAsStateWithLifecycle()
    val tasks by mainViewModel.tasks.collectAsStateWithLifecycle()
    val allNotes by mainViewModel.allNotes.collectAsStateWithLifecycle()
    val allFiles by mainViewModel.allFiles.collectAsStateWithLifecycle()
    val notifications by mainViewModel.notifications.collectAsStateWithLifecycle()
    val downloadProgress by mainViewModel.downloadProgress.collectAsStateWithLifecycle()
    val syncStatus by mainViewModel.syncStatus.collectAsStateWithLifecycle()
    val syncQueue by mainViewModel.syncQueue.collectAsStateWithLifecycle()
    val conflicts by mainViewModel.conflicts.collectAsStateWithLifecycle()
    val remoteBackups by mainViewModel.remoteBackups.collectAsStateWithLifecycle()
    val deletedCats by mainViewModel.deletedCategories.collectAsStateWithLifecycle()
    val deletedTasks by mainViewModel.deletedTasks.collectAsStateWithLifecycle()
    val deletedNotes by mainViewModel.deletedNotes.collectAsStateWithLifecycle()
    val deletedFiles by mainViewModel.deletedFiles.collectAsStateWithLifecycle()
    val versionHistory by mainViewModel.versionHistory.collectAsStateWithLifecycle()
    val errorLogs by mainViewModel.errorLogs.collectAsStateWithLifecycle()
    val transferState by mainViewModel.container.wifiTransferManager.state.collectAsStateWithLifecycle()
    val pendingShareRequest by mainViewModel.pendingShareRequest.collectAsStateWithLifecycle()
    val pendingBundleImport by mainViewModel.pendingBundleImport.collectAsStateWithLifecycle()
    val activeMediaViewer by mainViewModel.activeMediaViewer.collectAsStateWithLifecycle()
    var moveNoteTarget by remember { mutableStateOf<NoteEntity?>(null) }
    var moveFileTarget by remember { mutableStateOf<VaultFileEntity?>(null) }
    var insertImageFileTarget by remember { mutableStateOf<VaultFileEntity?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(initialTaskId) {
        if (!initialTaskId.isNullOrBlank()) {
            navController.navigate(AppRoute.TaskDetails(initialTaskId))
        }
    }

    val isTopLevel = currentDest?.let { dest ->
        dest.hasRoute<AppRoute.Home>() ||
            dest.hasRoute<AppRoute.Knowledge>() ||
            dest.hasRoute<AppRoute.Tasks>() ||
            dest.hasRoute<AppRoute.Settings>()
    } ?: true

    fun navigateTopLevel(route: AppRoute) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useRail) {
                    val navItemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = currentDest?.hasRoute<AppRoute.Home>() == true,
                                onClick = { navigateTopLevel(AppRoute.Home) },
                                colors = navItemColors,
                                icon = {
                                    Icon(
                                        if (currentDest?.hasRoute<AppRoute.Home>() == true) Icons.Filled.Home else Icons.Outlined.Home,
                                        strings.navHome
                                    )
                                },
                                label = { Text(strings.navHome) },
                                modifier = Modifier.testTag("nav_home")
                            )
                            NavigationBarItem(
                                selected = currentDest?.hasRoute<AppRoute.Knowledge>() == true,
                                onClick = { navigateTopLevel(AppRoute.Knowledge) },
                                colors = navItemColors,
                                icon = {
                                    Icon(
                                        if (currentDest?.hasRoute<AppRoute.Knowledge>() == true) Icons.AutoMirrored.Filled.LibraryBooks else Icons.AutoMirrored.Outlined.LibraryBooks,
                                        strings.navKnowledge
                                    )
                                },
                                label = { Text(strings.navKnowledge) },
                                modifier = Modifier.testTag("nav_knowledge")
                            )
                            NavigationBarItem(
                                selected = currentDest?.hasRoute<AppRoute.Tasks>() == true,
                                onClick = { navigateTopLevel(AppRoute.Tasks) },
                                colors = navItemColors,
                                icon = {
                                    Icon(
                                        if (currentDest?.hasRoute<AppRoute.Tasks>() == true) Icons.Filled.TaskAlt else Icons.Outlined.TaskAlt,
                                        strings.navTasks
                                    )
                                },
                                label = { Text(strings.navTasks) },
                                modifier = Modifier.testTag("nav_tasks")
                            )
                            NavigationBarItem(
                                selected = currentDest?.hasRoute<AppRoute.Settings>() == true,
                                onClick = { navigateTopLevel(AppRoute.Settings) },
                                colors = navItemColors,
                                icon = {
                                    Icon(
                                        if (currentDest?.hasRoute<AppRoute.Settings>() == true) Icons.Filled.Settings else Icons.Outlined.Settings,
                                        strings.navSettings
                                    )
                                },
                                label = { Text(strings.navSettings) },
                                modifier = Modifier.testTag("nav_settings")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail {
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<AppRoute.Home>() == true,
                            onClick = { navigateTopLevel(AppRoute.Home) },
                            icon = { Icon(Icons.Filled.Home, strings.navHome) },
                            label = { Text(strings.navHome) }
                        )
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<AppRoute.Knowledge>() == true,
                            onClick = { navigateTopLevel(AppRoute.Knowledge) },
                            icon = { Icon(Icons.AutoMirrored.Filled.LibraryBooks, strings.navKnowledge) },
                            label = { Text(strings.navKnowledge) }
                        )
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<AppRoute.Tasks>() == true,
                            onClick = { navigateTopLevel(AppRoute.Tasks) },
                            icon = { Icon(Icons.Filled.TaskAlt, strings.navTasks) },
                            label = { Text(strings.navTasks) }
                        )
                        NavigationRailItem(
                            selected = currentDest?.hasRoute<AppRoute.Settings>() == true,
                            onClick = { navigateTopLevel(AppRoute.Settings) },
                            icon = { Icon(Icons.Filled.Settings, strings.navSettings) },
                            label = { Text(strings.navSettings) }
                        )
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppRoute.Home,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    composable<AppRoute.Home> {
                        DashboardScreen(
                            strings = strings,
                            categories = categories,
                            tasks = tasks,
                            notes = allNotes,
                            files = allFiles,
                            notifications = notifications,
                            onOpenKnowledgeBase = { navigateTopLevel(AppRoute.Knowledge) },
                            onOpenTasks = {
                                mainViewModel.requestTaskFilter("ALL")
                                navigateTopLevel(AppRoute.Tasks)
                            },
                            onOpenTasksWithFilter = { filterKey ->
                                mainViewModel.requestTaskFilter(filterKey)
                                navigateTopLevel(AppRoute.Tasks)
                            },
                            onOpenCategory = { catId -> navController.navigate(AppRoute.CategoryDetails(catId)) },
                            onOpenTask = { taskId -> navController.navigate(AppRoute.TaskDetails(taskId)) },
                            onMarkNotificationRead = { mainViewModel.markNotificationRead(it) },
                            onMarkAllRead = { mainViewModel.markAllNotificationsRead() }
                        )
                    }

                    composable<AppRoute.Knowledge> {
                        val noteCountsByCat = remember(allNotes) {
                            allNotes
                                .filter { it.parentType == ParentType.CATEGORY.name }
                                .groupingBy { it.parentId }
                                .eachCount()
                        }
                        val fileCountsByCat = remember(allFiles) {
                            allFiles
                                .filter { it.parentType == ParentType.CATEGORY.name }
                                .groupingBy { it.parentId }
                                .eachCount()
                        }
                        KnowledgeBaseScreen(
                            strings = strings,
                            categories = categories,
                            iconStyle = prefs.iconStyle,
                            viewMode = prefs.categoryViewMode,
                            noteCountsByCat = noteCountsByCat,
                            fileCountsByCat = fileCountsByCat,
                            onChangeViewMode = { mainViewModel.updateCategoryViewMode(it) },
                            onOpenCategory = { catId -> navController.navigate(AppRoute.CategoryDetails(catId)) },
                            onSaveCategory = { existing, name, desc, icon, color ->
                                mainViewModel.saveCategory(existing, name, desc, icon, color)
                            },
                            onDeleteCategory = { mainViewModel.softDeleteCategory(it) },
                            onImportNotesBundle = { uri -> mainViewModel.inspectImportBundle(uri) },
                            onPickCustomIconUri = { uri -> mainViewModel.importCategoryIconFromUri(uri) }
                        )
                    }

                    composable<AppRoute.CategoryDetails> { backEntry ->
                        val route = backEntry.toRoute<AppRoute.CategoryDetails>()
                        val category = categories.firstOrNull { it.id == route.categoryId }
                        val catNotes by mainViewModel.observeNotesFor(ParentType.CATEGORY.name, route.categoryId)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val catFiles by mainViewModel.observeFilesFor(ParentType.CATEGORY.name, route.categoryId)
                            .collectAsStateWithLifecycle(initialValue = emptyList())

                        CategoryDetailsScreen(
                            strings = strings,
                            category = category,
                            notes = catNotes,
                            files = catFiles,
                            iconStyle = prefs.iconStyle,
                            downloadProgress = downloadProgress,
                            largeFileThresholdBytes = prefs.largeFileThresholdBytes,
                            initialTab = route.initialTab,
                            onBack = { navController.popBackStack() },
                            onEditCategory = { cat, n, d, i, c -> mainViewModel.saveCategory(cat, n, d, i, c) },
                            onDeleteCategory = { mainViewModel.softDeleteCategory(it) },
                            onNewNote = {
                                navController.navigate(
                                    AppRoute.NoteEditor(null, ParentType.CATEGORY.name, route.categoryId)
                                )
                            },
                            onEditNote = { note ->
                                navController.navigate(
                                    AppRoute.NoteEditor(note.id, ParentType.CATEGORY.name, route.categoryId)
                                )
                            },
                            onDeleteNote = { mainViewModel.softDeleteNote(it) },
                            onToggleCheckbox = { note, idx, ch -> mainViewModel.toggleNoteCheckbox(note, idx, ch) },
                            onExportNote = { note, word -> mainViewModel.exportNote(note, word) },
                            onInspectFiles = { uris -> mainViewModel.inspectPickedFiles(uris) },
                            onImportFiles = { uris, base ->
                                val cat = category ?: return@CategoryDetailsScreen
                                mainViewModel.importFiles(uris, ParentType.CATEGORY, cat.id, cat.number, cat.name, base)
                            },
                            onOpenFile = { mainViewModel.openOrDownloadFile(it) },
                            onDownloadFile = { mainViewModel.downloadOnlyFile(it) },
                            onSaveFileToDevice = { file, uri -> mainViewModel.saveFileToSafUri(file, uri) },
                            onShareFiles = { mainViewModel.container.fileVaultManager.shareFiles(it) },
                            onRenameFile = { file, base -> mainViewModel.renameFile(file, base) },
                            onUpdateFileDescription = { file, desc -> mainViewModel.updateFileDescription(file, desc) },
                            onRemoveLocalCopy = { mainViewModel.removeLocalCopy(it) },
                            onDeleteFile = { file, cloud -> mainViewModel.deleteFile(file, cloud) },
                            onExportZip = { mainViewModel.exportBatchZip(it) },
                            onCreateCameraTarget = { mainViewModel.createCameraCaptureTarget() },
                            onImportCameraPhoto = { tempFile, base ->
                                val cat = category ?: return@CategoryDetailsScreen
                                mainViewModel.importCameraPhoto(tempFile, ParentType.CATEGORY, cat.id, cat.number, cat.name, base)
                            },
                            onCameraMessage = { mainViewModel.emitMessage(it) },
                            onExportNotesBundle = { nList, fList, title ->
                                mainViewModel.exportNotesBundle(nList, fList, title)
                            },
                            onMoveNote = { moveNoteTarget = it },
                            onMoveFile = { moveFileTarget = it },
                            onInsertImageToNote = { insertImageFileTarget = it },
                            onOpenNoteImage = { path, title -> mainViewModel.openNoteImageInViewer(path, title) },
                            onOpenExternalFile = { mainViewModel.openFileExternalOnly(it) },
                            onPickCustomIconUri = { uri -> mainViewModel.importCategoryIconFromUri(uri) },
                            headingOnlyMode = "${ParentType.CATEGORY.name}:${route.categoryId}" in prefs.headingOnlyContainers,
                            onToggleHeadingOnly = { headOnly ->
                                mainViewModel.setNoteHeadingOnly(ParentType.CATEGORY.name, route.categoryId, headOnly)
                            }
                        )
                    }

                    composable<AppRoute.NoteEditor> { backEntry ->
                        val route = backEntry.toRoute<AppRoute.NoteEditor>()
                        val noteVm: NoteEditorViewModel = viewModel(
                            factory = object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return NoteEditorViewModel(mainViewModel.container) as T
                                }
                            }
                        )
                        NoteEditorScreen(
                            strings = strings,
                            viewModel = noteVm,
                            noteId = route.noteId,
                            parentType = route.parentType,
                            parentId = route.parentId,
                            onNavigateBack = { navController.popBackStack() },
                            onOpenNoteImage = { path, title -> mainViewModel.openNoteImageInViewer(path, title) }
                        )
                    }

                    composable<AppRoute.Tasks> {
                        val pendingFilter by mainViewModel.pendingTaskFilter.collectAsStateWithLifecycle()
                        TaskListScreen(
                            strings = strings,
                            tasks = tasks,
                            categories = categories,
                            viewMode = prefs.taskViewMode,
                            requestedFilter = pendingFilter,
                            onFilterConsumed = { mainViewModel.consumePendingTaskFilter() },
                            onToggleViewMode = { mainViewModel.updateTaskViewMode(it) },
                            onOpenTask = { taskId -> navController.navigate(AppRoute.TaskDetails(taskId)) },
                            onSaveTask = { ex, t, d, s, dl, c, st, rEn, rAt ->
                                mainViewModel.saveTask(ex, t, d, s, dl, c, st, rEn, rAt)
                            }
                        )
                    }

                    composable<AppRoute.TaskDetails> { backEntry ->
                        val route = backEntry.toRoute<AppRoute.TaskDetails>()
                        val task = tasks.firstOrNull { it.id == route.taskId }
                        val taskNotes by mainViewModel.observeNotesFor(ParentType.TASK.name, route.taskId)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val taskFiles by mainViewModel.observeFilesFor(ParentType.TASK.name, route.taskId)
                            .collectAsStateWithLifecycle(initialValue = emptyList())

                        TaskDetailsScreen(
                            strings = strings,
                            task = task,
                            categories = categories,
                            notes = taskNotes,
                            files = taskFiles,
                            downloadProgress = downloadProgress,
                            largeFileThresholdBytes = prefs.largeFileThresholdBytes,
                            onBack = { navController.popBackStack() },
                            onOpenCategory = { catId -> navController.navigate(AppRoute.CategoryDetails(catId)) },
                            onUpdateStatus = { t, st -> mainViewModel.updateTaskStatus(t, st) },
                            onSaveTask = { ex, t, d, s, dl, c, st, rEn, rAt ->
                                mainViewModel.saveTask(ex, t, d, s, dl, c, st, rEn, rAt)
                            },
                            onDeleteTask = { mainViewModel.softDeleteTask(it) },
                            onExportTask = { t, n, word -> mainViewModel.exportTask(t, n, word) },
                            onAddNote = {
                                navController.navigate(AppRoute.NoteEditor(null, ParentType.TASK.name, route.taskId))
                            },
                            onEditNote = { note ->
                                navController.navigate(AppRoute.NoteEditor(note.id, ParentType.TASK.name, route.taskId))
                            },
                            onDeleteNote = { mainViewModel.softDeleteNote(it) },
                            onToggleCheckbox = { note, idx, ch -> mainViewModel.toggleNoteCheckbox(note, idx, ch) },
                            onExportNote = { note, word -> mainViewModel.exportNote(note, word) },
                            onInspectFiles = { uris -> mainViewModel.inspectPickedFiles(uris) },
                            onImportFiles = { uris, base ->
                                val t = task ?: return@TaskDetailsScreen
                                mainViewModel.importFiles(uris, ParentType.TASK, t.id, 0, t.title, base)
                            },
                            onOpenFile = { mainViewModel.openOrDownloadFile(it) },
                            onDownloadFile = { mainViewModel.downloadOnlyFile(it) },
                            onSaveFileToDevice = { file, uri -> mainViewModel.saveFileToSafUri(file, uri) },
                            onShareFiles = { mainViewModel.container.fileVaultManager.shareFiles(it) },
                            onRenameFile = { file, base -> mainViewModel.renameFile(file, base) },
                            onUpdateFileDescription = { file, desc -> mainViewModel.updateFileDescription(file, desc) },
                            onRemoveLocalCopy = { mainViewModel.removeLocalCopy(it) },
                            onDeleteFile = { file, cloud -> mainViewModel.deleteFile(file, cloud) },
                            onExportZip = { mainViewModel.exportBatchZip(it) },
                            onCreateCameraTarget = { mainViewModel.createCameraCaptureTarget() },
                            onImportCameraPhoto = { tempFile, base ->
                                val t = task ?: return@TaskDetailsScreen
                                mainViewModel.importCameraPhoto(tempFile, ParentType.TASK, t.id, 0, t.title, base)
                            },
                            onCameraMessage = { mainViewModel.emitMessage(it) },
                            onExportNotesBundle = { nList, fList, title ->
                                mainViewModel.exportNotesBundle(nList, fList, title)
                            },
                            onMoveNote = { moveNoteTarget = it },
                            onMoveFile = { moveFileTarget = it },
                            onInsertImageToNote = { insertImageFileTarget = it },
                            onOpenNoteImage = { path, title -> mainViewModel.openNoteImageInViewer(path, title) },
                            onOpenExternalFile = { mainViewModel.openFileExternalOnly(it) },
                            headingOnlyMode = "${ParentType.TASK.name}:${route.taskId}" in prefs.headingOnlyContainers,
                            onToggleHeadingOnly = { headOnly ->
                                mainViewModel.setNoteHeadingOnly(ParentType.TASK.name, route.taskId, headOnly)
                            }
                        )
                    }

                    composable<AppRoute.Settings> {
                        val (localBytes, cacheBytes) = remember(allFiles) {
                            mainViewModel.container.fileVaultManager.calculateStorageBreakdown()
                        }
                        SettingsScreen(
                            strings = strings,
                            prefs = prefs,
                            localStorageBytes = localBytes,
                            cacheBytes = cacheBytes,
                            hasNotificationPermission = mainViewModel.container.reminderScheduler.hasNotificationPermission(),
                            canExactAlarm = mainViewModel.container.reminderScheduler.canScheduleExactAlarms(),
                            onUpdateTheme = { preset, hex, mode -> mainViewModel.updateTheme(preset, hex, mode) },
                            onUpdateLanguage = { mainViewModel.updateLanguage(it) },
                            onUpdateIconStyle = { mainViewModel.updateIconStyle(it) },
                            onUpdateSyncPrefs = { tMob, fMob, wifi, thresh ->
                                mainViewModel.updateSyncPrefsWithContext(context, tMob, fMob, wifi, thresh)
                            },
                            onClearCache = { mainViewModel.clearLocalCache() },
                            onUpdateNotificationsEnabled = { en ->
                                scope.launch { mainViewModel.container.preferences.updateNotificationsEnabled(en) }
                            },
                            onUpdateExternalPdfImage = { ext ->
                                scope.launch { mainViewModel.container.preferences.updateExternalFilePref(ext) }
                            },
                            onSetupPin = { pin, timeout -> mainViewModel.setupPin(pin, timeout) },
                            onDisablePin = { mainViewModel.disablePin() },
                            onUpdateLockTimeout = { mainViewModel.updateLockTimeout(it) },
                            onLockNow = { mainViewModel.lockAppNow() },
                            onOpenCloudStorage = { navController.navigate(AppRoute.CloudStorage) },
                            onOpenBackupRestore = { navController.navigate(AppRoute.BackupRestore) },
                            onOpenRecycleBin = { navController.navigate(AppRoute.RecycleBin) },
                            onOpenVersionHistory = { navController.navigate(AppRoute.VersionHistory) },
                            onOpenDiagnostics = { navController.navigate(AppRoute.Diagnostics) },
                            onOpenPhoneTransfer = { navController.navigate(AppRoute.PhoneTransfer) }
                        )
                    }

                    composable<AppRoute.CloudStorage> {
                        CloudStorageScreen(
                            strings = strings,
                            prefs = prefs,
                            syncStatus = syncStatus,
                            queue = syncQueue,
                            conflicts = conflicts,
                            appSigningSha1 = remember { mainViewModel.getAppSigningSha1() },
                            onBack = { navController.popBackStack() },
                            onConnectGoogleDrive = onConnectGoogleDrive,
                            onDisconnectGoogle = { mainViewModel.disconnectGoogleAccount() },
                            onSyncNow = { mainViewModel.syncNow() },
                            onResolveConflict = { c, keepLocal -> mainViewModel.resolveConflict(c, keepLocal) },
                            onCopiedMessage = { mainViewModel.emitMessage(it) }
                        )
                    }

                    composable<AppRoute.BackupRestore> {
                        BackupRestoreScreen(
                            strings = strings,
                            prefs = prefs,
                            backups = remoteBackups,
                            onBack = { navController.popBackStack() },
                            onRefreshBackups = { mainViewModel.refreshRemoteBackups() },
                            onSetupPassphrase = { mainViewModel.setupRecoveryPassphrase(it) },
                            onRotatePassphrase = { oldP, newP -> mainViewModel.rotateRecoveryPassphrase(oldP, newP) },
                            onUpdateInterval = { days -> mainViewModel.updateBackupInterval(context, days, true) },
                            onCreateBackupNow = { mainViewModel.createBackupNow() },
                            onRestoreBackup = { b, p, mode -> mainViewModel.restoreBackup(b, p, mode) },
                            onShareBackupFile = { mainViewModel.shareBackupFile(it) },
                            onImportBackupFile = { mainViewModel.importBackupFromUri(it) }
                        )
                    }

                    composable<AppRoute.RecycleBin> {
                        RecycleBinScreen(
                            strings = strings,
                            deletedCategories = deletedCats,
                            deletedTasks = deletedTasks,
                            deletedNotes = deletedNotes,
                            deletedFiles = deletedFiles,
                            onBack = { navController.popBackStack() },
                            onRestore = { type, id -> mainViewModel.restoreDeletedItem(type, id) },
                            onPermanentDelete = { type, id -> mainViewModel.permanentlyDeleteItem(type, id) }
                        )
                    }

                    composable<AppRoute.VersionHistory> {
                        VersionHistoryScreen(
                            strings = strings,
                            entries = versionHistory,
                            onBack = { navController.popBackStack() },
                            onRestoreVersion = { mainViewModel.restoreVersion(it) }
                        )
                    }

                    composable<AppRoute.Diagnostics> {
                        DiagnosticsScreen(
                            strings = strings,
                            logs = errorLogs,
                            onBack = { navController.popBackStack() },
                            onClearLogs = { mainViewModel.clearErrorLogs() },
                            onExportReport = { mainViewModel.exportDiagnosticReport() }
                        )
                    }

                    composable<AppRoute.PhoneTransfer> {
                        PhoneTransferScreen(
                            strings = strings,
                            transferState = transferState,
                            onBack = { navController.popBackStack() },
                            onStartHosting = {
                                scope.launch { mainViewModel.container.wifiTransferManager.startSenderServer() }
                            },
                            onReceivePairing = { code, mode ->
                                scope.launch { mainViewModel.container.wifiTransferManager.receiveFromPairing(code, mode) }
                            },
                            onStop = { mainViewModel.container.wifiTransferManager.stopServer() }
                        )
                    }
                }
            }
        }
    }

    pendingShareRequest?.let { req ->
        IncomingShareReceiverDialog(
            strings = strings,
            request = req,
            categories = categories,
            tasks = tasks,
            notes = allNotes,
            onDismiss = { mainViewModel.dismissIncomingShare() },
            onConfirmSave = { mode, targetId, asNote, title ->
                mainViewModel.saveIncomingShare(req, mode, targetId, asNote, title)
            }
        )
    }

    pendingBundleImport?.let { (uri, inspect) ->
        BundleImportPreviewDialog(
            strings = strings,
            uri = uri,
            inspect = inspect,
            categories = categories,
            onDismiss = { mainViewModel.dismissBundleImport() },
            onConfirmImport = { importUri, overrideCatId ->
                mainViewModel.confirmImportBundle(importUri, overrideCatId) { primaryCatId ->
                    if (primaryCatId != null) {
                        navController.navigate(AppRoute.CategoryDetails(primaryCatId))
                    }
                }
            }
        )
    }

    moveNoteTarget?.let { note ->
        MoveItemTargetDialog(
            strings = strings,
            itemLabel = note.title.ifBlank { "Note" },
            categories = categories,
            tasks = tasks,
            onDismiss = { moveNoteTarget = null },
            onSelectTarget = { pType, pId ->
                mainViewModel.moveNoteToParent(note, pType, pId)
                moveNoteTarget = null
            }
        )
    }

    moveFileTarget?.let { file ->
        MoveItemTargetDialog(
            strings = strings,
            itemLabel = file.displayName,
            categories = categories,
            tasks = tasks,
            onDismiss = { moveFileTarget = null },
            onSelectTarget = { pType, pId ->
                mainViewModel.moveFileToParent(file, pType, pId)
                moveFileTarget = null
            }
        )
    }

    insertImageFileTarget?.let { file ->
        InsertImageIntoNoteDialog(
            strings = strings,
            file = file,
            notes = allNotes,
            categories = categories,
            onDismiss = { insertImageFileTarget = null },
            onAttachToExisting = { targetNote, removeOrig ->
                mainViewModel.attachVaultImageToNote(
                    file = file,
                    targetNote = targetNote,
                    fallbackParentType = ParentType.CATEGORY,
                    fallbackParentId = file.parentId,
                    newNoteTitle = file.userBaseName,
                    removeFromVault = removeOrig
                )
                insertImageFileTarget = null
            },
            onCreateNewNoteWithImage = { catId, title, removeOrig ->
                mainViewModel.attachVaultImageToNote(
                    file = file,
                    targetNote = null,
                    fallbackParentType = ParentType.CATEGORY,
                    fallbackParentId = catId,
                    newNoteTitle = title,
                    removeFromVault = removeOrig
                )
                insertImageFileTarget = null
            }
        )
    }

    activeMediaViewer?.let { target ->
        InAppMediaViewerDialog(
            strings = strings,
            target = target,
            onDismiss = { mainViewModel.dismissMediaViewer() }
        )
    }
}

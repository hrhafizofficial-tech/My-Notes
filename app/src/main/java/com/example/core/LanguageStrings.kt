package com.example.core

import com.example.data.local.entity.TaskStatus
import com.example.data.preferences.AppLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DateFormatters {
    // Section 15: Date/Time Display English Only
    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH)
    private val dateTimeFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)

    fun formatDate(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        return dateFmt.format(Date(millis))
    }

    fun formatDateTime(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        return dateTimeFmt.format(Date(millis))
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.ENGLISH, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.ENGLISH, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.ENGLISH, "%.2f GB", gb)
    }
}

data class AppStrings(
    val appName: String,
    val navHome: String,
    val navKnowledge: String,
    val navTasks: String,
    val navSettings: String,
    val searchHint: String,
    val knowledgeBase: String,
    val taskManagement: String,
    val taskOverview: String,
    val total: String,
    val notStarted: String,
    val inProgress: String,
    val pending: String,
    val completed: String,
    val overdue: String,
    val upcomingDeadlines: String,
    val recentActivity: String,
    val all: String,
    val notesTab: String,
    val filesTab: String,
    val addCategory: String,
    val editCategory: String,
    val addNote: String,
    val addFile: String,
    val newTask: String,
    val editTask: String,
    val saveNow: String,
    val saving: String,
    val saved: String,
    val saveFailed: String,
    val cloudPending: String,
    val synced: String,
    val settingsTitle: String,
    val groupAppearance: String,
    val groupCloudStorage: String,
    val groupFilePrefs: String,
    val groupAppControls: String,
    val cloudStorage: String,
    val syncPrefs: String,
    val localStorageCache: String,
    val themeAppearance: String,
    val defaultIconStyle: String,
    val languageLabel: String,
    val fileOpeningPrefs: String,
    val sharingExport: String,
    val notificationsReminders: String,
    val securityAppLock: String,
    val aboutApp: String,
    val backupRestore: String,
    val recycleBin: String,
    val versionHistory: String,
    val errorLogsDiagnostics: String,
    val newPhoneTransfer: String,
    val cancel: String,
    val confirm: String,
    val delete: String,
    val restore: String,
    val rename: String,
    val share: String,
    val download: String,
    val noResults: String,
    val chooseFromDevice: String,
    val takePhotoCamera: String,
    val cameraPermissionRequired: String,
    val draftSavedLocal: String
) {
    fun taskStatusLabel(status: String): String = when (status) {
        TaskStatus.NOT_STARTED.name -> notStarted
        TaskStatus.IN_PROGRESS.name -> inProgress
        TaskStatus.PENDING.name -> pending
        TaskStatus.COMPLETED.name -> completed
        else -> status
    }

    companion object {
        fun forLanguage(lang: AppLanguage): AppStrings = when (lang) {
            AppLanguage.BN -> AppStrings(
                appName = "My Notes",
                navHome = "হোম",
                navKnowledge = "নলেজ",
                navTasks = "টাস্ক",
                navSettings = "সেটিংস",
                searchHint = "নোট, টাস্ক, ক্যাটাগরি বা ফাইল খুঁজুন...",
                knowledgeBase = "নলেজ ভান্ডার",
                taskManagement = "টাস্ক ম্যানেজমেন্ট",
                taskOverview = "টাস্ক সারসংক্ষেপ",
                total = "মোট",
                notStarted = "শুরু হয়নি",
                inProgress = "চলমান",
                pending = "অপেক্ষমাণ",
                completed = "সম্পন্ন",
                overdue = "সময়োত্তীর্ণ",
                upcomingDeadlines = "আসন্ন ডেডলাইন",
                recentActivity = "সাম্প্রতিক কার্যক্রম",
                all = "সব",
                notesTab = "নোট",
                filesTab = "ফাইল",
                addCategory = "নতুন ক্যাটাগরি",
                editCategory = "ক্যাটাগরি সম্পাদনা",
                addNote = "নোট যোগ করুন",
                addFile = "ফাইল যোগ করুন",
                newTask = "নতুন টাস্ক",
                editTask = "টাস্ক সম্পাদনা",
                saveNow = "এখনই সেভ",
                saving = "সেভ হচ্ছে...",
                saved = "সেভ হয়েছে",
                saveFailed = "সেভ ব্যর্থ",
                cloudPending = "ক্লাউড অপেক্ষমাণ",
                synced = "সিংক সম্পন্ন",
                settingsTitle = "সেটিংস",
                groupAppearance = "অ্যাপিয়ারেন্স ও পার্সোনালাইজেশন",
                groupCloudStorage = "ক্লাউড ও স্টোরেজ",
                groupFilePrefs = "ফাইল পছন্দসমূহ",
                groupAppControls = "অ্যাপ কন্ট্রোল",
                cloudStorage = "ক্লাউড স্টোরেজ ও ড্রাইভ",
                syncPrefs = "সিংক পছন্দসমূহ",
                localStorageCache = "লোকাল স্টোরেজ ও ক্যাশ",
                themeAppearance = "থিম ও অ্যাপিয়ারেন্স",
                defaultIconStyle = "ডিফল্ট ক্যাটাগরি আইকন",
                languageLabel = "ভাষা (Language)",
                fileOpeningPrefs = "ফাইল খোলার নিয়ম",
                sharingExport = "শেয়ারিং ও এক্সপোর্ট",
                notificationsReminders = "নোটিফিকেশন ও রিমাইন্ডার",
                securityAppLock = "সিকিউরিটি ও পিন লক",
                aboutApp = "অ্যাপ তথ্য",
                backupRestore = "এনক্রিপ্টেড ব্যাকআপ ও রিস্টোর",
                recycleBin = "রিসাইকেল বিন (৩০ দিন)",
                versionHistory = "ভার্সন হিস্ট্রি",
                errorLogsDiagnostics = "এরর লগ ও ডায়াগনস্টিকস",
                newPhoneTransfer = "নতুন ফোনে ট্রান্সফার",
                cancel = "বাতিল",
                confirm = "নিশ্চিত করুন",
                delete = "মুছে ফেলুন",
                restore = "পুনরুদ্ধার",
                rename = "নাম পরিবর্তন",
                share = "শেয়ার",
                download = "ডাউনলোড",
                noResults = "কোনো তথ্য পাওয়া যায়নি",
                chooseFromDevice = "ডিভাইস থেকে ফাইল বেছে নিন",
                takePhotoCamera = "ক্যামেরা দিয়ে ছবি তুলুন",
                cameraPermissionRequired = "ছবি তুলতে ক্যামেরার অনুমতি প্রয়োজন",
                draftSavedLocal = "খসড়া লোকালে সেভ হয়েছে"
            )

            AppLanguage.EN -> AppStrings(
                appName = "My Notes",
                navHome = "Home",
                navKnowledge = "Knowledge",
                navTasks = "Tasks",
                navSettings = "Settings",
                searchHint = "Search categories, notes, tasks, files...",
                knowledgeBase = "Knowledge Base",
                taskManagement = "Task Management",
                taskOverview = "Task Overview",
                total = "Total",
                notStarted = "Not Started",
                inProgress = "In Progress",
                pending = "Pending",
                completed = "Completed",
                overdue = "Overdue",
                upcomingDeadlines = "Upcoming Deadlines",
                recentActivity = "Recent Activity",
                all = "All",
                notesTab = "Notes",
                filesTab = "Files",
                addCategory = "New Category",
                editCategory = "Edit Category",
                addNote = "Add Note",
                addFile = "Add File",
                newTask = "New Task",
                editTask = "Edit Task",
                saveNow = "Save Now",
                saving = "Saving...",
                saved = "Saved",
                saveFailed = "Save Failed",
                cloudPending = "Cloud Pending",
                synced = "Synced",
                settingsTitle = "Settings",
                groupAppearance = "Appearance & Personalization",
                groupCloudStorage = "Cloud & Storage",
                groupFilePrefs = "File Preferences",
                groupAppControls = "App Controls",
                cloudStorage = "Cloud Storage & Drive",
                syncPrefs = "Sync Preferences",
                localStorageCache = "Local Storage & Cache",
                themeAppearance = "Theme & Appearance",
                defaultIconStyle = "Default Category Icon Style",
                languageLabel = "Language",
                fileOpeningPrefs = "File Opening Preferences",
                sharingExport = "Sharing & Export",
                notificationsReminders = "Notifications & Reminders",
                securityAppLock = "Security & App Lock",
                aboutApp = "About & App Info",
                backupRestore = "Encrypted Backup & Restore",
                recycleBin = "Recycle Bin (30 days)",
                versionHistory = "Version History",
                errorLogsDiagnostics = "Error Log & Diagnostics",
                newPhoneTransfer = "New Phone Transfer",
                cancel = "Cancel",
                confirm = "Confirm",
                delete = "Delete",
                restore = "Restore",
                rename = "Rename",
                share = "Share",
                download = "Download",
                noResults = "No matching items found",
                chooseFromDevice = "Choose Files from Device",
                takePhotoCamera = "Take Photo (Camera)",
                cameraPermissionRequired = "Camera permission is required to take photos",
                draftSavedLocal = "Draft saved locally"
            )
        }
    }
}

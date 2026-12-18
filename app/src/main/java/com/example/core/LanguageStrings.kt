package com.example.core

import com.example.data.local.entity.TaskStatus
import com.example.data.preferences.AppLanguage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DateFormatters {
    private val dateFmt = SimpleDateFormat("MMM dd, yyyy", Locale.ENGLISH)
    private val shortDateFmt = SimpleDateFormat("MMM dd", Locale.ENGLISH)
    private val timeOnlyFmt = SimpleDateFormat("hh:mm a", Locale.ENGLISH)
    private val dateTimeFmt = SimpleDateFormat("MMM dd, yyyy, hh:mm a", Locale.ENGLISH)

    fun formatDate(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        return dateFmt.format(Date(millis))
    }

    fun formatShortDate(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        return shortDateFmt.format(Date(millis))
    }

    fun formatDateTime(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        return dateTimeFmt.format(Date(millis))
    }

    fun formatRelativeTime(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        val diff = System.currentTimeMillis() - millis
        return when {
            diff < 60_000L -> "Just now"
            diff < 3_600_000L -> "${(diff / 60_000L).coerceAtLeast(1)} min ago"
            diff < 86_400_000L -> "${(diff / 3_600_000L).coerceAtLeast(1)} hr ago"
            else -> dateFmt.format(Date(millis))
        }
    }

    fun formatFriendlyTimestamp(millis: Long?): String {
        if (millis == null || millis <= 0L) return "-"
        val nowCal = java.util.Calendar.getInstance()
        val targetCal = java.util.Calendar.getInstance().apply { timeInMillis = millis }
        val sameYear = nowCal.get(java.util.Calendar.YEAR) == targetCal.get(java.util.Calendar.YEAR)
        val dayDiff = nowCal.get(java.util.Calendar.DAY_OF_YEAR) - targetCal.get(java.util.Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "Today, ${timeOnlyFmt.format(Date(millis))}"
            sameYear && dayDiff == 1 -> "Yesterday, ${timeOnlyFmt.format(Date(millis))}"
            else -> dateFmt.format(Date(millis))
        }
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
    val chooseFromGallery: String,
    val chooseFromDevice: String,
    val takePhotoCamera: String,
    val cameraPermissionRequired: String,
    val draftSavedLocal: String,
    val moveTo: String,
    val moveToNote: String,
    val exportNotesBundle: String,
    val importNotesBundle: String,
    val saveToInbox: String,
    val viewTiles: String,
    val viewLargeTiles: String,
    val viewList: String,
    val viewCompact: String,
    val viewBoard: String,
    val customIconFromGallery: String,
    val openExternalApp: String,
    val noteDisplayFull: String,
    val noteDisplayHeadingOnly: String,
    val bijoyConvertedToast: String,
    val convertBijoyToUnicode: String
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
                searchHint = "নোট, টাস্ক, ফাইল খুঁজুন",
                knowledgeBase = "নলেজ ভান্ডার",
                taskManagement = "টাস্ক ম্যানেজমেন্ট",
                taskOverview = "টাস্ক ওভারভিউ",
                total = "মোট",
                notStarted = "শুরু হয়নি",
                inProgress = "চলমান",
                pending = "পেন্ডিং",
                completed = "সম্পন্ন",
                overdue = "ওভারডিউ",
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
                groupFilePrefs = "ফাইল প্রেফারেন্স",
                groupAppControls = "অ্যাপ কন্ট্রোল",
                cloudStorage = "ক্লাউড স্টোরেজ",
                syncPrefs = "সিঙ্ক প্রেফারেন্স",
                localStorageCache = "লোকাল স্টোরেজ ও ক্যাশ",
                themeAppearance = "থিম ও অ্যাপিয়ারেন্স",
                defaultIconStyle = "ডিফল্ট ক্যাটাগরি আইকন স্টাইল",
                languageLabel = "ভাষা (Language)",
                fileOpeningPrefs = "ফাইল ওপেনিং প্রেফারেন্স",
                sharingExport = "শেয়ারিং ও এক্সপোর্ট",
                notificationsReminders = "নোটিফিকেশন ও রিমাইন্ডার",
                securityAppLock = "সিকিউরিটি ও অ্যাপ লক",
                aboutApp = "অ্যাবাউট ও অ্যাপ তথ্য",
                backupRestore = "এনক্রিপ্টেড ব্যাকআপ ও রিস্টোর",
                recycleBin = "রিসাইকেল বিন (৩০ দিন)",
                versionHistory = "ভার্সন হিস্ট্রি",
                errorLogsDiagnostics = "এরর লগ ও ডায়াগনস্টিকস",
                newPhoneTransfer = "নতুন ফোনে ট্রান্সফার",
                cancel = "বাতিল",
                confirm = "সংরক্ষণ",
                delete = "মুছে ফেলুন",
                restore = "পুনরুদ্ধার",
                rename = "নাম পরিবর্তন",
                share = "শেয়ার",
                download = "ডাউনলোড",
                noResults = "কোনো তথ্য পাওয়া যায়নি",
                chooseFromGallery = "গ্যালারি থেকে ছবি / ভিডিও",
                chooseFromDevice = "ফাইল ম্যানেজার থেকে ফাইল",
                takePhotoCamera = "ক্যামেরা দিয়ে ছবি তুলুন",
                cameraPermissionRequired = "ছবি তুলতে ক্যামেরার অনুমতি প্রয়োজন",
                draftSavedLocal = "লোকাল সেভ সম্পন্ন",
                moveTo = "অন্যত্র সরান (Move)",
                moveToNote = "নোটের ভেতর যুক্ত করুন",
                exportNotesBundle = "নোট প্যাকেজ এক্সপোর্ট (.zip)",
                importNotesBundle = "নোট প্যাকেজ ইমপোর্ট (.zip)",
                saveToInbox = "ইনবক্সে সেভ করুন (পরে সরানো যাবে)",
                viewTiles = "টাইলস (৩ কলাম)",
                viewLargeTiles = "বড় টাইলস (২ কলাম)",
                viewList = "বিস্তারিত লিস্ট",
                viewCompact = "কম্প্যাক্ট লিস্ট",
                viewBoard = "স্ট্যাটাস বোর্ড",
                customIconFromGallery = "গ্যালারি থেকে নিজের আইকন/ছবি নিন",
                openExternalApp = "বাইরের অ্যাপে খুলুন",
                noteDisplayFull = "সম্পূর্ণ নোট",
                noteDisplayHeadingOnly = "শুধু শিরোনাম",
                bijoyConvertedToast = "বিজয় (SutonnyMJ) লেখা স্বয়ংক্রিয়ভাবে ইউনিকোডে রূপান্তর করা হয়েছে",
                convertBijoyToUnicode = "বিজয় → ইউনিকোড"
            )

            AppLanguage.EN -> AppStrings(
                appName = "My Notes",
                navHome = "Home",
                navKnowledge = "Knowledge",
                navTasks = "Tasks",
                navSettings = "Settings",
                searchHint = "Search notes, tasks, files",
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
                confirm = "Save",
                delete = "Delete",
                restore = "Restore",
                rename = "Rename",
                share = "Share",
                download = "Download",
                noResults = "No matching items found",
                chooseFromGallery = "Choose from Gallery (Photos / Videos)",
                chooseFromDevice = "File Manager (Documents / All Files)",
                takePhotoCamera = "Take Photo (Camera)",
                cameraPermissionRequired = "Camera permission is required to take photos",
                draftSavedLocal = "Local save complete",
                moveTo = "Move to Category / Task",
                moveToNote = "Insert into Note",
                exportNotesBundle = "Export Notes Bundle (.zip)",
                importNotesBundle = "Import Notes Bundle (.zip)",
                saveToInbox = "Save to Inbox (Move later)",
                viewTiles = "Tiles (3-Col)",
                viewLargeTiles = "Large Tiles (2-Col)",
                viewList = "Detailed List",
                viewCompact = "Compact List",
                viewBoard = "Status Board",
                customIconFromGallery = "Pick Custom Image from Gallery",
                openExternalApp = "Open in External App",
                noteDisplayFull = "Full Note",
                noteDisplayHeadingOnly = "Heading Only",
                bijoyConvertedToast = "Bijoy (SutonnyMJ) text automatically converted to Unicode",
                convertBijoyToUnicode = "Bijoy → Unicode"
            )
        }
    }
}

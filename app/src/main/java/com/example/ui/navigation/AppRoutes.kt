package com.example.ui.navigation

import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable data object Home : AppRoute
    @Serializable data object Knowledge : AppRoute
    @Serializable data object Tasks : AppRoute
    @Serializable data object Settings : AppRoute

    @Serializable data class CategoryDetails(val categoryId: String, val initialTab: Int = -1) : AppRoute
    @Serializable data class NoteEditor(
        val noteId: String? = null,
        val parentType: String,
        val parentId: String
    ) : AppRoute

    @Serializable data class TaskDetails(val taskId: String) : AppRoute

    @Serializable data object CloudStorage : AppRoute
    @Serializable data object BackupRestore : AppRoute
    @Serializable data object RecycleBin : AppRoute
    @Serializable data object VersionHistory : AppRoute
    @Serializable data object Diagnostics : AppRoute
    @Serializable data object PhoneTransfer : AppRoute
}

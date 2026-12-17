package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.data.preferences.CategoryIconStyle

data class CategoryIconOption(
    val key: String,
    val label: String,
    val filled: ImageVector,
    val outlined: ImageVector
)

object CategoryIcons {
    val all: List<CategoryIconOption> = listOf(
        CategoryIconOption("Gavel", "Law / আইন", Icons.Filled.Gavel, Icons.Outlined.Gavel),
        CategoryIconOption("Search", "Investigation / তদন্ত", Icons.Filled.ManageSearch, Icons.Outlined.ManageSearch),
        CategoryIconOption("Security", "Security / মামলা", Icons.Filled.Security, Icons.Outlined.Security),
        CategoryIconOption("Description", "GD / নথি", Icons.Filled.Description, Icons.Outlined.Description),
        CategoryIconOption("Warning", "Dispute / ঘটনা", Icons.Filled.ReportProblem, Icons.Outlined.ReportProblem),
        CategoryIconOption("Land", "Land / জমি", Icons.Filled.Landscape, Icons.Outlined.Landscape),
        CategoryIconOption("Tech", "Tech / প্রযুক্তি", Icons.Filled.Devices, Icons.Outlined.Devices),
        CategoryIconOption("Account", "Finance / হিসাব", Icons.Filled.AccountBalance, Icons.Outlined.AccountBalance),
        CategoryIconOption("Book", "Book / বই", Icons.AutoMirrored.Filled.MenuBook, Icons.AutoMirrored.Outlined.MenuBook),
        CategoryIconOption("Folder", "Folder / ফোল্ডার", Icons.Filled.Folder, Icons.Outlined.Folder),
        CategoryIconOption("Person", "Person / ব্যক্তি", Icons.Filled.PersonSearch, Icons.Outlined.PersonSearch),
        CategoryIconOption("Archive", "Archive / অন্যান্য", Icons.Filled.Inventory2, Icons.Outlined.Inventory2)
    )

    val presetColors: List<Long> = listOf(
        0xFF1565C0, // Blue
        0xFF0E7C5B, // Emerald
        0xFFC62828, // Crimson
        0xFFD95B16, // Amber/Orange
        0xFF6B3FA0, // Purple
        0xFF00796B, // Teal
        0xFFAD1457, // Rose
        0xFF37474F  // Slate
    )

    fun resolve(key: String, style: CategoryIconStyle): ImageVector {
        val opt = all.firstOrNull { it.key == key } ?: all.last()
        return when (style) {
            CategoryIconStyle.OUTLINED -> opt.outlined
            CategoryIconStyle.FILLED, CategoryIconStyle.TONAL -> opt.filled
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.preferences.CategoryIconStyle
import java.io.File

data class CategoryIconOption(
    val key: String,
    val label: String,
    val filled: ImageVector,
    val outlined: ImageVector
)

object CategoryIcons {
    const val CUSTOM_IMAGE_PREFIX = "custom_img:"
    const val EMOJI_PREFIX = "emoji:"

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
        CategoryIconOption("Archive", "Archive / অন্যান্য", Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
        CategoryIconOption("Home", "Home / বাড়ি", Icons.Filled.Home, Icons.Outlined.Home),
        CategoryIconOption("Work", "Office / অফিস", Icons.Filled.Work, Icons.Outlined.Work),
        CategoryIconOption("School", "Study / পড়াশোনা", Icons.Filled.School, Icons.Outlined.School),
        CategoryIconOption("Health", "Health / স্বাস্থ্য", Icons.Filled.MedicalServices, Icons.Outlined.MedicalServices),
        CategoryIconOption("Camera", "Photo / ছবি", Icons.Filled.PhotoCamera, Icons.Outlined.PhotoCamera),
        CategoryIconOption("Star", "Important / গুরুত্বপূর্ণ", Icons.Filled.Star, Icons.Outlined.Star),
        CategoryIconOption("Favorite", "Personal / ব্যক্তিগত", Icons.Filled.Favorite, Icons.Outlined.Favorite),
        CategoryIconOption("Lightbulb", "Ideas / আইডিয়া", Icons.Filled.Lightbulb, Icons.Outlined.Lightbulb),
        CategoryIconOption("Lock", "Private / গোপনীয়", Icons.Filled.Lock, Icons.Outlined.Lock),
        CategoryIconOption("Money", "Budget / টাকা", Icons.Filled.AttachMoney, Icons.Outlined.AttachMoney),
        CategoryIconOption("Map", "Travel / ভ্রমণ", Icons.Filled.Map, Icons.Outlined.Map),
        CategoryIconOption("Event", "Events / ইভেন্ট", Icons.Filled.Event, Icons.Outlined.Event)
    )

    val quickEmojis: List<String> = listOf(
        "📁", "⚖️", "🔍", "📝", "📸", "🔐", "💼", "🏠", "💰", "📚", "🚗", "⭐"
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
        val opt = all.firstOrNull { it.key == key } ?: all.first { it.key == "Folder" }
        return when (style) {
            CategoryIconStyle.OUTLINED -> opt.outlined
            CategoryIconStyle.FILLED, CategoryIconStyle.TONAL -> opt.filled
        }
    }
}

@Composable
fun CategoryIconBadge(
    iconKey: String,
    tint: Color,
    style: CategoryIconStyle,
    contentDescription: String?,
    boxSize: Dp = 50.dp,
    iconSize: Dp = 26.dp,
    cornerRadius: Dp = 14.dp,
    containerAlpha: Float = 0.14f
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(cornerRadius)
    val customImgFile = remember(iconKey) {
        if (iconKey.startsWith(CategoryIcons.CUSTOM_IMAGE_PREFIX)) {
            val fname = iconKey.removePrefix(CategoryIcons.CUSTOM_IMAGE_PREFIX)
            File(File(context.filesDir, "category_icons"), fname).takeIf { it.exists() }
        } else null
    }

    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(shape)
            .background(tint.copy(alpha = containerAlpha)),
        contentAlignment = Alignment.Center
    ) {
        when {
            customImgFile != null -> {
                AsyncImage(
                    model = customImgFile,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(2.dp)
                        .clip(shape)
                )
            }
            iconKey.startsWith(CategoryIcons.EMOJI_PREFIX) -> {
                val emoji = iconKey.removePrefix(CategoryIcons.EMOJI_PREFIX).ifBlank { "📁" }
                Text(
                    text = emoji,
                    fontSize = (iconSize.value * 0.92f).sp
                )
            }
            else -> {
                Icon(
                    imageVector = CategoryIcons.resolve(iconKey, style),
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

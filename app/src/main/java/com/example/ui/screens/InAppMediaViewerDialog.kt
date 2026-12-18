package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.core.AppStrings
import com.example.ui.components.AudioMemoPlayerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class MediaViewerImageItem(
    val title: String,
    val localPath: String,
    val onOpenExternal: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null
)

data class MediaViewerTarget(
    val title: String,
    val localPath: String,
    val isPdf: Boolean,
    val isAudio: Boolean = false,
    val onOpenExternal: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val imageGallery: List<MediaViewerImageItem> = emptyList(),
    val initialImageIndex: Int = 0
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppMediaViewerDialog(
    strings: AppStrings,
    target: MediaViewerTarget,
    onDismiss: () -> Unit
) {
    val isBn = strings.navHome == "হোম"
    if (target.isAudio) {
        AudioMemoPlayerDialog(
            isBn = isBn,
            title = target.title,
            filePath = target.localPath,
            onShare = target.onShare,
            onDismiss = onDismiss
        )
        return
    }

    val hasSwipeGallery = !target.isPdf && target.imageGallery.size > 1
    val pagerState = rememberPagerState(
        initialPage = if (hasSwipeGallery) target.initialImageIndex.coerceIn(0, target.imageGallery.lastIndex) else 0,
        pageCount = { if (hasSwipeGallery) target.imageGallery.size else 1 }
    )
    var currentPageZoomed by remember { mutableStateOf(false) }

    val activeImageItem = if (hasSwipeGallery) {
        target.imageGallery[pagerState.currentPage.coerceIn(0, target.imageGallery.lastIndex)]
    } else null
    val activeTitle = activeImageItem?.title ?: target.title
    val activePath = activeImageItem?.localPath ?: target.localPath
    val activeOpenExternal = activeImageItem?.onOpenExternal ?: target.onOpenExternal
    val activeShare = activeImageItem?.onShare ?: target.onShare

    val file = remember(activePath) { File(activePath) }
    var pageCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(pagerState.currentPage) {
        currentPageZoomed = false
    }

    LaunchedEffect(target.localPath, hasSwipeGallery, target.imageGallery.size, target.initialImageIndex) {
        if (hasSwipeGallery) {
            val desired = target.initialImageIndex.coerceIn(0, target.imageGallery.lastIndex)
            if (pagerState.currentPage != desired) {
                pagerState.scrollToPage(desired)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            containerColor = Color(0xFF0F172A),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xFF0F172A),
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("media_viewer_close_btn")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close viewer")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = activeTitle.ifBlank { if (target.isPdf) "PDF Document" else "Image Preview" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (target.isPdf && pageCount > 0) {
                                Text(
                                    text = "$pageCount page(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            } else if (hasSwipeGallery) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${target.imageGallery.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.testTag("media_viewer_gallery_counter")
                                )
                            }
                        }
                    },
                    actions = {
                        activeOpenExternal?.let { openExt ->
                            IconButton(
                                onClick = openExt,
                                modifier = Modifier.testTag("media_viewer_external_btn")
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = strings.openExternalApp)
                            }
                        }
                        activeShare?.let { share ->
                            IconButton(
                                onClick = share,
                                modifier = Modifier.testTag("media_viewer_share_btn")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = strings.share)
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(Color(0xFF0F172A)),
                contentAlignment = Alignment.Center
            ) {
                if (hasSwipeGallery) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !currentPageZoomed,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("media_viewer_pager")
                    ) { pageIndex ->
                        val item = target.imageGallery[pageIndex]
                        val itemFile = remember(item.localPath) { File(item.localPath) }
                        if (!itemFile.exists()) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center).padding(24.dp)
                            ) {
                                Icon(Icons.Filled.BrokenImage, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(48.dp))
                                Text("Local file not found on device.", color = Color.White)
                            }
                        } else {
                            InAppImageViewerBody(
                                file = itemFile,
                                title = item.title,
                                hintText = if (isBn) {
                                    "${pageIndex + 1} / ${target.imageGallery.size}  •  সোয়াইপ বা জুম করুন"
                                } else {
                                    "${pageIndex + 1} / ${target.imageGallery.size}  •  Swipe or pinch to zoom"
                                },
                                isActivePage = pagerState.currentPage == pageIndex,
                                onZoomChanged = { zoomed ->
                                    if (pagerState.currentPage == pageIndex) {
                                        currentPageZoomed = zoomed
                                    }
                                }
                            )
                        }
                    }
                } else if (!file.exists()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(Icons.Filled.BrokenImage, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(48.dp))
                        Text("Local file not found on device.", color = Color.White)
                    }
                } else if (target.isPdf) {
                    InAppPdfViewerBody(
                        file = file,
                        strings = strings,
                        onPageCountResolved = { pageCount = it },
                        onOpenExternal = target.onOpenExternal
                    )
                } else {
                    InAppImageViewerBody(
                        file = file,
                        title = target.title,
                        hintText = if (isBn) "জুম করতে পিঞ্চ বা ডাবল-ট্যাপ করুন" else "Pinch or double-tap to zoom"
                    )
                }
            }
        }
    }
}

@Composable
private fun InAppImageViewerBody(
    file: File,
    title: String,
    hintText: String = "Pinch or double-tap to zoom",
    isActivePage: Boolean = true,
    onZoomChanged: (Boolean) -> Unit = {}
) {
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.02f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(file.absolutePath) {
                // Only consume 1-finger drag when zoomed in so HorizontalPager can swipe cleanly at 1x zoom
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || scale > 1.02f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = nextScale
                            offset = if (nextScale > 1.02f) {
                                Offset(
                                    x = (offset.x + panChange.x).coerceIn(-1200f, 1200f),
                                    y = (offset.y + panChange.y).coerceIn(-1600f, 1600f)
                                )
                            } else {
                                Offset.Zero
                            }
                            if (pointerCount >= 2 || zoomChange != 1f || panChange != Offset.Zero) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = file,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )

        if (scale <= 1.02f) {
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
            ) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun InAppPdfViewerBody(
    file: File,
    strings: AppStrings,
    onPageCountResolved: (Int) -> Unit,
    onOpenExternal: (() -> Unit)?
) {
    var pages by remember(file.absolutePath) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var loading by remember(file.absolutePath) { mutableStateOf(true) }
    var errorMessage by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(file.absolutePath) {
        loading = true
        errorMessage = null
        val renderRes = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        val total = renderer.pageCount
                        onPageCountResolved(total)
                        val rendered = ArrayList<Bitmap>(total)
                        val targetWidth = 1240
                        for (i in 0 until total) {
                            renderer.openPage(i).use { page ->
                                val ratio = if (page.width > 0) targetWidth.toFloat() / page.width.toFloat() else 1f
                                val w = (page.width * ratio).toInt().coerceAtLeast(240)
                                val h = (page.height * ratio).toInt().coerceAtLeast(240)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(AndroidColor.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                rendered.add(bmp)
                            }
                        }
                        rendered
                    }
                }
            }
        }
        loading = false
        renderRes.onSuccess {
            pages = it
            if (it.isEmpty()) errorMessage = "PDF has no renderable pages"
        }.onFailure {
            errorMessage = it.message ?: "Unable to render PDF inside app"
        }
    }

    if (loading) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(color = Color.White)
            Text("Rendering PDF...", color = Color.White)
        }
    } else if (errorMessage != null) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Icon(Icons.Filled.PictureAsPdf, null, tint = Color(0xFFF87171), modifier = Modifier.size(48.dp))
            Text(errorMessage ?: "PDF error", color = Color.White)
            onOpenExternal?.let { openExt ->
                Button(onClick = openExt) {
                    Icon(Icons.Filled.OpenInNew, null)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.openExternalApp)
                }
            }
        }
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = zoomScale, scaleY = zoomScale),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(pages) { index, bitmap ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Page ${index + 1}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White)
                        )
                        Text(
                            text = "Page ${index + 1} / ${pages.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                }
            }

            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(1f) }) {
                        Icon(Icons.Filled.ZoomOut, contentDescription = "Zoom out", tint = Color.White)
                    }
                    Text(
                        text = "${(zoomScale * 100).toInt()}%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(2.5f) }) {
                        Icon(Icons.Filled.ZoomIn, contentDescription = "Zoom in", tint = Color.White)
                    }
                }
            }
        }
    }
}

package com.example.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.data.local.TaskAttachmentEntity
import com.example.ui.theme.KenGenSteel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen in-app viewer for attached photos and PDFs so users always have
 * a clear Back button inside Gemba instead of getting trapped in external apps.
 */
@Composable
fun AttachmentViewerDialog(
    attachment: TaskAttachmentEntity,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isPdf = attachment.mimeType == "application/pdf"
    val isVideo = attachment.mimeType.startsWith("video/")

    var resolvedPath by remember(attachment.id, attachment.localPath) {
        mutableStateOf(
            if (attachment.localPath.startsWith(com.example.data.remote.SupabaseCacheMapper.REMOTE_PATH_PREFIX)) {
                null
            } else {
                attachment.localPath
            }
        )
    }
    var downloadError by remember(attachment.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(attachment.id, attachment.localPath) {
        if (resolvedPath == null) {
            val app = context.applicationContext as? com.example.GembaApp
            if (app == null) {
                downloadError = "Could not load file."
            } else {
                when (val res = app.repository.ensureAttachmentLocal(attachment)) {
                    is com.example.data.model.BackendResult.Success -> resolvedPath = res.data.absolutePath
                    is com.example.data.model.BackendResult.Error -> downloadError = res.message
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler(onBack = onDismiss)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isPdf) MaterialTheme.colorScheme.background else Color.Black),
        ) {
            Surface(
                color = KenGenSteel,
                contentColor = Color.White,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("viewer_back_button"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to task",
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = attachment.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        enabled = resolvedPath != null,
                        onClick = {
                            val local = resolvedPath ?: return@IconButton
                            runCatching {
                                val file = File(local)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file,
                                )
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, attachment.mimeType)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Open ${attachment.fileName}"))
                            }
                        },
                        modifier = Modifier.testTag("viewer_open_external_button"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open in another app",
                            tint = if (resolvedPath != null) Color.White else Color.White.copy(alpha = 0.45f),
                        )
                    }
                }
            }

            when {
                downloadError != null -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = downloadError.orEmpty(),
                        color = if (isPdf) MaterialTheme.colorScheme.error else Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                resolvedPath == null -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = if (isPdf) MaterialTheme.colorScheme.primary else Color.White)
                }
                isPdf -> PdfPreviewBody(
                    localPath = resolvedPath!!,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                isVideo -> VideoPreviewBody(
                    localPath = resolvedPath!!,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                else -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = File(resolvedPath!!),
                        contentDescription = attachment.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoPreviewBody(
    localPath: String,
    modifier: Modifier = Modifier,
) {
    var isLoading by remember(localPath) { mutableStateOf(true) }
    var errorMessage by remember(localPath) { mutableStateOf<String?>(null) }
    var videoViewRef by remember(localPath) { mutableStateOf<VideoView?>(null) }

    DisposableEffect(localPath) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        if (errorMessage != null) {
            Text(
                text = errorMessage.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.padding(24.dp),
            )
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener { mp ->
                            isLoading = false
                            mp.isLooping = false
                            start()
                        }
                        setOnErrorListener { _, _, _ ->
                            isLoading = false
                            errorMessage = "Could not preview this video inside Gemba. Tap the top-right icon to open it externally."
                            true
                        }
                        setVideoURI(Uri.fromFile(File(localPath)))
                        requestFocus()
                        videoViewRef = this
                    }
                },
            )
            if (isLoading) {
                CircularProgressIndicator(color = Color.White)
            }
        }
    }
}

@Composable
private fun PdfPreviewBody(
    localPath: String,
    modifier: Modifier = Modifier,
) {
    var pageIndex by remember(localPath) { mutableIntStateOf(0) }
    var pageCount by remember(localPath) { mutableIntStateOf(0) }
    var renderedBitmap by remember(localPath) { mutableStateOf<Bitmap?>(null) }
    var errorMessage by remember(localPath) { mutableStateOf<String?>(null) }
    var isLoading by remember(localPath) { mutableStateOf(true) }

    val rendererHolder = remember(localPath) {
        runCatching {
            val file = File(localPath)
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(descriptor)
            descriptor to renderer
        }.onFailure {
            errorMessage = "Could not preview this PDF inside Gemba. Tap the top-right icon to open it externally."
        }.getOrNull()
    }

    DisposableEffect(rendererHolder) {
        onDispose {
            runCatching { rendererHolder?.second?.close() }
            runCatching { rendererHolder?.first?.close() }
        }
    }

    LaunchedEffect(rendererHolder, pageIndex) {
        val renderer = rendererHolder?.second ?: run {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        pageCount = renderer.pageCount
        val safeIdx = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
        val bmp = withContext(Dispatchers.IO) {
            if (renderer.pageCount == 0) return@withContext null
            renderer.openPage(safeIdx).use { page ->
                val scale = 2
                val width = (page.width * scale).coerceAtMost(2000)
                val height = (page.height * scale).coerceAtMost(2800)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
        renderedBitmap = bmp
        isLoading = false
    }

    Column(modifier = modifier.navigationBarsPadding()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            when {
                errorMessage != null -> Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
                isLoading -> CircularProgressIndicator(color = KenGenSteel)
                renderedBitmap != null -> Image(
                    bitmap = renderedBitmap!!.asImageBitmap(),
                    contentDescription = "PDF page ${pageIndex + 1} of $pageCount",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                )
            }
        }

        if (pageCount > 1) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = { if (pageIndex > 0) pageIndex-- },
                        enabled = pageIndex > 0,
                        modifier = Modifier.testTag("pdf_prev_page_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "Previous page")
                    }
                    Text(
                        text = "Page ${pageIndex + 1} of $pageCount",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    IconButton(
                        onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                        enabled = pageIndex < pageCount - 1,
                        modifier = Modifier.testTag("pdf_next_page_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "Next page")
                    }
                }
            }
        }
    }
}

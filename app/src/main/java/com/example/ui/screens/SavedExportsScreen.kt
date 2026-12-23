package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.core.files.GembaAttachmentHelper
import com.example.core.time.EatDateTime
import com.example.data.model.EffectiveRole
import com.example.data.model.StaffWithRole
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.GembaTopBar
import com.example.ui.components.ViewAsBanner
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.KenGenSteelLight
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyAmberOnSoft
import com.example.ui.theme.SafetyAmberSoft
import com.example.ui.theme.SafetyCrimson
import java.io.File

@Composable
fun SavedExportsScreen(
    currentUser: StaffWithRole,
    effectiveRole: EffectiveRole,
    savedExports: List<File>,
    unreadAlerts: Int,
    onBack: () -> Unit,
    onHomeClick: () -> Unit,
    onMenuClick: () -> Unit,
    onAlertsClick: () -> Unit,
    onViewAsClick: () -> Unit,
    onRefresh: () -> Unit,
    onNewExportClick: () -> Unit,
    onSaveZipToUri: (File, Uri) -> Unit,
    onDeleteExport: (File) -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var pendingSaveFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    var filePendingDelete by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val path = pendingSaveFilePath
        pendingSaveFilePath = null
        if (uri != null && !path.isNullOrBlank()) {
            val target = savedExports.firstOrNull { it.absolutePath == path } ?: File(path)
            if (target.exists()) {
                onSaveZipToUri(target, uri)
            } else {
                Toast.makeText(context, "That export file is no longer available.", Toast.LENGTH_SHORT).show()
                onRefresh()
            }
        }
    }

    val countLabel = when (savedExports.size) {
        0 -> "No saved ZIP files"
        1 -> "1 ZIP file"
        else -> "${savedExports.size} ZIP files"
    }
    val subtitle = "${currentUser.staffNumber} · $countLabel"

    Scaffold(
        topBar = {
            GembaTopBar(
                title = "Saved exports",
                subtitle = subtitle,
                unreadAlerts = unreadAlerts,
                showBack = true,
                onMenuClick = onMenuClick,
                onBackClick = onBack,
                onAlertsClick = onAlertsClick,
                onHomeClick = onHomeClick,
                actions = {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("saved_exports_refresh_button"),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh saved exports")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewExportClick,
                containerColor = SafetyAmber,
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Download, contentDescription = null) },
                text = { Text("New export", fontWeight = FontWeight.Bold) },
                modifier = Modifier.testTag("saved_exports_new_fab"),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (currentUser.isOwner) {
                ViewAsBanner(effectiveRole = effectiveRole, onSwitchClick = onViewAsClick)
            }

            if (savedExports.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 420.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            color = KenGenSteelLight,
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Icon(
                                Icons.Default.FolderZip,
                                contentDescription = null,
                                tint = KenGenSteel,
                                modifier = Modifier
                                    .padding(18.dp)
                                    .size(44.dp),
                            )
                        }
                        Text(
                            "No saved exports yet",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "Generate a work history ZIP to find it in your profile (${currentUser.staffNumber}) anytime so you can open, save to your phone, or share it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onNewExportClick,
                            colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("saved_exports_empty_new_button"),
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Export work history")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "cache_hint") {
                        Surface(
                            color = SafetyAmberSoft,
                            contentColor = SafetyAmberOnSoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SafetyAmber.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = null,
                                    tint = SafetyAmberOnSoft,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    "Only visible in your profile (${currentUser.staffNumber}). Recent ZIPs stay in Gemba's temporary cache and may be cleared by Android—use Save to keep a permanent copy.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SafetyAmberOnSoft,
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        items = savedExports,
                        key = { _, file -> file.absolutePath },
                    ) { index, file ->
                        SavedExportCard(
                            file = file,
                            index = index,
                            onOpen = { openExportZip(context, file) },
                            onSave = {
                                pendingSaveFilePath = file.absolutePath
                                saveLauncher.launch(file.name)
                            },
                            onShare = { shareExportZip(context, file) },
                            onDelete = { filePendingDelete = file },
                        )
                    }
                }
            }
        }
    }

    filePendingDelete?.let { file ->
        ConfirmActionDialog(
            title = "Delete export ZIP?",
            message = "Remove ${file.name} from Gemba's saved exports cache? Copies you already saved to a phone folder will not be affected.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                filePendingDelete = null
                onDeleteExport(file)
            },
            onDismiss = { filePendingDelete = null },
        )
    }
}

@Composable
private fun SavedExportCard(
    file: File,
    index: Int,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .testTag("saved_export_card_$index"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    color = KenGenSteelLight,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        Icons.Default.FolderZip,
                        contentDescription = null,
                        tint = KenGenSteel,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${GembaAttachmentHelper.formatFileSize(file.length())} · ${EatDateTime.formatDateTime(file.lastModified())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("saved_export_delete_$index"),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete ${file.name}",
                        tint = SafetyCrimson,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpen,
                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("saved_export_open_$index"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onSave,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("saved_export_save_$index"),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onShare,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("saved_export_share_$index"),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share", maxLines = 1)
                }
            }
        }
    }
}

private fun openExportZip(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(viewIntent, "Open Gemba export"))
    }.onFailure {
        Toast.makeText(
            context,
            "No app available to open ZIP files. Use Save or Share instead.",
            Toast.LENGTH_LONG,
        ).show()
    }
}

private fun shareExportZip(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Gemba export"))
    }.onFailure {
        Toast.makeText(context, "Could not share this export file.", Toast.LENGTH_SHORT).show()
    }
}

package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AssignmentInd
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.core.files.GembaAttachmentHelper
import com.example.core.time.EatDateTime
import com.example.data.local.TaskAttachmentEntity
import com.example.data.local.TaskCommentEntity
import com.example.data.local.TaskHistoryEntity
import com.example.data.model.EffectiveRole
import com.example.data.model.HistoryEventType
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.data.model.TaskStatus
import com.example.data.model.TaskSummary
import com.example.ui.components.AttachmentViewerDialog
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.GembaTopBar
import com.example.ui.components.OfflineBanner
import com.example.ui.components.OverdueBadge
import com.example.ui.components.QueuedBadge
import com.example.ui.components.StatusChip
import com.example.ui.components.ViewAsBanner
import com.example.ui.theme.EnergyTeal
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyAmberOnSoft
import com.example.ui.theme.SafetyAmberSoft
import com.example.ui.theme.SafetyCrimson
import com.example.ui.theme.SafetyCrimsonOnSoft
import com.example.ui.theme.SafetyCrimsonSoft
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskDetailScreen(
    currentUser: StaffWithRole,
    effectiveRole: EffectiveRole,
    allStaff: List<StaffWithRole>,
    task: TaskSummary?,
    comments: List<TaskCommentEntity>,
    attachments: List<TaskAttachmentEntity>,
    history: List<TaskHistoryEntity>,
    unreadAlerts: Int,
    isOnline: Boolean,
    isSyncing: Boolean,
    pendingQueueCount: Int,
    onBack: () -> Unit,
    onHomeClick: () -> Unit,
    onMenuClick: () -> Unit,
    onAlertsClick: () -> Unit,
    onViewAsClick: () -> Unit,
    onSyncQueue: () -> Unit,
    onPickUp: () -> Unit,
    onAddComment: (String) -> Unit,
    onAddAttachment: (android.net.Uri) -> Unit,
    onSuspend: (String) -> Unit,
    onAssign: (List<String>) -> Unit,
    onMarkComplete: (String) -> Unit,
    onAccept: () -> Unit,
    onResolve: () -> Unit,
    onModify: (Long, String, List<String>) -> Unit,
    onReopen: () -> Unit,
    onEditHeader: (String, String?, Long) -> Unit,
) {
    val context = LocalContext.current
    val staffNames = remember(allStaff) { allStaff.associate { it.staffNumber to it.name } }
    val activeStaff = remember(allStaff) { allStaff.filter { it.status == StaffStatus.ACTIVE } }

    var selectedTab by rememberSaveable(task?.id) { mutableIntStateOf(0) }
    var commentText by remember { mutableStateOf("") }
    var isCommentComposerExpanded by remember { mutableStateOf(false) }
    var showPhotoSourceDialog by remember { mutableStateOf(false) }
    var showVideoSourceDialog by remember { mutableStateOf(false) }
    var viewingAttachment by remember { mutableStateOf<TaskAttachmentEntity?>(null) }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingVideoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingVideoPath by rememberSaveable { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val commentFocusRequester = remember { FocusRequester() }
    val collapseComposer: () -> Unit = {
        if (isCommentComposerExpanded) {
            isCommentComposerExpanded = false
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    BackHandler {
        when {
            viewingAttachment != null -> viewingAttachment = null
            showPhotoSourceDialog -> showPhotoSourceDialog = false
            showVideoSourceDialog -> showVideoSourceDialog = false
            isCommentComposerExpanded -> collapseComposer()
            else -> onBack()
        }
    }

    LaunchedEffect(isCommentComposerExpanded) {
        if (isCommentComposerExpanded) {
            commentFocusRequester.requestFocus()
        }
    }

    // Dialog states
    var showCompleteDialog by remember { mutableStateOf(false) }
    var showSuspendDialog by remember { mutableStateOf(false) }
    var showAssignDialog by remember { mutableStateOf(false) }
    var showModifyDialog by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var confirmAccept by remember { mutableStateOf(false) }
    var confirmResolve by remember { mutableStateOf(false) }
    var confirmModify by remember { mutableStateOf(false) }

    // Zero-permission Photo Picker, instant Camera capture, and PDF OpenDocument
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(onAddAttachment) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uriStr = pendingCameraUriString
        val path = pendingCameraPath
        pendingCameraUriString = null
        pendingCameraPath = null
        if (success && uriStr != null) {
            onAddAttachment(Uri.parse(uriStr))
        } else if (path != null) {
            runCatching { File(path).delete() }
        }
    }

    fun launchCameraNow() {
        runCatching {
            val (file, uri) = GembaAttachmentHelper.createTempCameraTarget(context)
            pendingCameraPath = file.absolutePath
            pendingCameraUriString = uri.toString()
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            pendingCameraUriString = null
            pendingCameraPath?.let { p -> runCatching { File(p).delete() } }
            pendingCameraPath = null
            val message = if (err is ActivityNotFoundException) {
                "No camera app available on this device. Choose from gallery instead."
            } else {
                "Could not open camera. Please try again."
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraNow()
        } else {
            Toast.makeText(
                context,
                "Camera permission is needed to take a photo. You can still choose from gallery.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(onAddAttachment) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(onAddAttachment) }

    val videoCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uriStr = pendingVideoUriString
        val path = pendingVideoPath
        pendingVideoUriString = null
        pendingVideoPath = null
        if (success && uriStr != null) {
            onAddAttachment(Uri.parse(uriStr))
        } else if (path != null) {
            runCatching { File(path).delete() }
        }
    }

    fun launchVideoCameraNow() {
        runCatching {
            val (file, uri) = GembaAttachmentHelper.createTempVideoTarget(context)
            pendingVideoPath = file.absolutePath
            pendingVideoUriString = uri.toString()
            videoCaptureLauncher.launch(uri)
        }.onFailure { err ->
            pendingVideoUriString = null
            pendingVideoPath?.let { p -> runCatching { File(p).delete() } }
            pendingVideoPath = null
            val message = if (err is ActivityNotFoundException) {
                "No video camera app available on this device. Choose from gallery instead."
            } else {
                "Could not open video camera. Please try again."
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    val videoCameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVideoCameraNow()
        } else {
            Toast.makeText(
                context,
                "Camera permission is needed to record a video. You can still choose from gallery.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GembaTopBar(
                title = "Task detail",
                subtitle = task?.latestWorkOrderNumber?.let { "WO: $it" } ?: task?.status?.label,
                unreadAlerts = unreadAlerts,
                showBack = true,
                onBackClick = onBack,
                onHomeClick = onHomeClick,
                onMenuClick = onMenuClick,
                onAlertsClick = onAlertsClick,
                actions = {
                    val canEditHeader = task != null &&
                        task.status != TaskStatus.RESOLVED &&
                        (task.createdBy == currentUser.staffNumber || effectiveRole == EffectiveRole.SUPERVISOR || currentUser.isSupervisor || currentUser.isOwner)
                    if (canEditHeader) {
                        IconButton(onClick = { showEditDialog = true }, modifier = Modifier.testTag("edit_task_header_button")) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit task details")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = collapseComposer,
                ),
        ) {
            if (currentUser.isOwner) {
                ViewAsBanner(effectiveRole = effectiveRole, onSwitchClick = onViewAsClick)
            }
            OfflineBanner(
                isOnline = isOnline,
                pendingCount = pendingQueueCount,
                isSyncing = isSyncing,
                onSyncClick = onSyncQueue,
            )

            if (task == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Text("This task is not available to you.", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "It may be outside your active access window or no longer accessible.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onBack) { Text("Back to board") }
                    }
                }
                return@Column
            }

            val isResolved = task.status == TaskStatus.RESOLVED
            val actingAsSupervisor = effectiveRole == EffectiveRole.SUPERVISOR ||
                (effectiveRole == EffectiveRole.OWNER && (currentUser.isSupervisor || currentUser.isOwner))
            val actingAsAssistantManager = effectiveRole == EffectiveRole.ASSISTANT_MANAGER ||
                (effectiveRole == EffectiveRole.OWNER && (currentUser.isAssistantManager || currentUser.isOwner))

            val canPickUp = task.status == TaskStatus.OPEN || task.status == TaskStatus.IN_PROGRESS
            val canMarkComplete = task.status == TaskStatus.OPEN || task.status == TaskStatus.IN_PROGRESS
            val canSuspend = task.status == TaskStatus.OPEN || task.status == TaskStatus.IN_PROGRESS
            val canAssign = !isResolved && actingAsSupervisor
            val canAccept = task.status == TaskStatus.MARKED_COMPLETE && actingAsSupervisor
            val canResolve = task.status == TaskStatus.ACCEPTED && actingAsAssistantManager
            val canModify = ((task.status == TaskStatus.MARKED_COMPLETE || task.status == TaskStatus.SUSPENDED) && actingAsSupervisor) ||
                (task.status == TaskStatus.ACCEPTED && actingAsAssistantManager)
            val canReopen = isResolved && actingAsAssistantManager

            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .weight(1f)
                    .align(Alignment.CenterHorizontally)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = collapseComposer,
                    ),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header card
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusChip(status = task.status)
                                if (task.isOverdue) OverdueBadge()
                                if (task.pendingQueueCount > 0) QueuedBadge()
                            }
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (!task.description.isNullOrBlank()) {
                                Text(
                                    text = task.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("task_detail_description"),
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (task.isOverdue) SafetyCrimson else MaterialTheme.colorScheme.primary)
                                    Text(
                                        "Due ${EatDateTime.formatDate(task.dueDateMillis)}",
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (task.isOverdue) SafetyCrimson else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                if (!task.latestWorkOrderNumber.isNullOrBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(
                                            "WO: ${task.latestWorkOrderNumber}",
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            Text(
                                "Created by ${task.createdByName} on ${EatDateTime.formatDateTime(task.createdAtMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Suspended Banner
                if (task.status == TaskStatus.SUSPENDED) {
                    item {
                        Surface(
                            color = SafetyCrimsonSoft,
                            contentColor = SafetyCrimsonOnSoft,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SafetyCrimson.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth().testTag("suspended_banner"),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.PauseCircle, contentDescription = null)
                                    Text("Task Suspended", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                                if (!task.suspendedReason.isNullOrBlank()) {
                                    Text(task.suspendedReason, style = MaterialTheme.typography.bodyMedium)
                                }
                                Text(
                                    "Only a Supervisor can modify this task to return it to Open.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }

                // Modified Banner
                if (!task.modifiedComment.isNullOrBlank()) {
                    item {
                        Surface(
                            color = SafetyAmberSoft,
                            contentColor = SafetyAmberOnSoft,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SafetyAmber.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth().testTag("modified_banner"),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Default.EditNote, contentDescription = null)
                                    Text(
                                        "Modified by ${task.modifiedByName ?: "Reviewer"}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(task.modifiedComment, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Next completion requires a new work order number. Previous completions stay in History.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }

                // People Card (Assigned separately from Working!)
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("People", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            PeopleRow("Assigned", task.assignees.joinToString(", ") { it.second }.ifBlank { "Unassigned" })
                            PeopleRow("Working on this", task.workers.joinToString(", ") { it.second }.ifBlank { "Nobody yet" })
                            if (task.completedByName != null) {
                                PeopleRow(
                                    "Completed by",
                                    "${task.completedByName} (${task.completedAtMillis?.let(EatDateTime::formatDateTimeShort) ?: ""})",
                                )
                            }
                            if (task.contributors.isNotEmpty()) {
                                PeopleRow("Contributors", task.contributors.joinToString(", ") { it.second })
                            }
                            if (task.acceptedByName != null) {
                                PeopleRow(
                                    "Accepted by",
                                    "${task.acceptedByName} (${task.acceptedAtMillis?.let(EatDateTime::formatDateTimeShort) ?: ""})",
                                )
                            }
                            if (task.resolvedByName != null) {
                                PeopleRow(
                                    "Resolved by",
                                    "${task.resolvedByName} (${task.resolvedAtMillis?.let(EatDateTime::formatDateTimeShort) ?: ""})",
                                )
                            }
                        }
                    }
                }

                // Contextual Actions
                if (canPickUp || canMarkComplete || canSuspend || canAssign || canAccept || canResolve || canModify || canReopen) {
                    item {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (canPickUp && task.workers.none { it.first == currentUser.staffNumber }) {
                                Button(
                                    onClick = onPickUp,
                                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_pick_up"),
                                ) {
                                    Icon(Icons.Default.Handyman, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pick up")
                                }
                            }
                            if (canMarkComplete) {
                                Button(
                                    onClick = { showCompleteDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = EnergyTeal, contentColor = Color.White),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_mark_complete"),
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mark complete")
                                }
                            }
                            if (canAccept) {
                                Button(
                                    onClick = { confirmAccept = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = EnergyTeal, contentColor = Color.White),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_accept"),
                                ) {
                                    Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Accept")
                                }
                            }
                            if (canResolve) {
                                Button(
                                    onClick = { confirmResolve = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = EnergyTeal, contentColor = Color.White),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_resolve"),
                                ) {
                                    Icon(Icons.Default.TaskAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Resolve")
                                }
                            }
                            if (canModify) {
                                OutlinedButton(
                                    onClick = { confirmModify = true },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_modify"),
                                ) {
                                    Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Modify")
                                }
                            }
                            if (canAssign) {
                                OutlinedButton(
                                    onClick = { showAssignDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_assign"),
                                ) {
                                    Icon(Icons.Default.AssignmentInd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (task.status == TaskStatus.SUSPENDED || task.assignees.isNotEmpty()) "Reassign" else "Assign")
                                }
                            }
                            if (canSuspend) {
                                OutlinedButton(
                                    onClick = { showSuspendDialog = true },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SafetyCrimson),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_suspend"),
                                ) {
                                    Icon(Icons.Default.PauseCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Suspend")
                                }
                            }
                            if (canReopen) {
                                OutlinedButton(
                                    onClick = onReopen,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("action_reopen"),
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Reopen")
                                }
                            }
                        }
                    }
                }

                // Detail Tabs: Comments, Attachments, History
                item {
                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)),
                        indicator = { positions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                                color = SafetyAmber,
                                height = 3.dp,
                            )
                        },
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Comments (${comments.size})") },
                            modifier = Modifier.testTag("detail_tab_comments"),
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Files (${attachments.size}/10)") },
                            modifier = Modifier.testTag("detail_tab_files"),
                        )
                        Tab(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            text = { Text("History (${history.size})") },
                            modifier = Modifier.testTag("detail_tab_history"),
                        )
                    }
                }

                when (selectedTab) {
                    0 -> {
                        if (comments.isEmpty()) {
                            item {
                                Text(
                                    "No comments yet. Share progress, issues, or handover notes below.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        } else {
                            items(comments, key = { it.id }) { comment ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                staffNames[comment.authorStaffNumber] ?: comment.authorStaffNumber,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            if (comment.pendingSync) {
                                                QueuedBadge()
                                            } else {
                                                Text(
                                                    EatDateTime.formatDateTimeShort(comment.createdAtMillis),
                                                    fontFamily = MonoFontFamily,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (!isResolved) {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { showPhotoSourceDialog = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("attach_photo_button"),
                                    ) {
                                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Photo", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { showVideoSourceDialog = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("attach_video_button"),
                                    ) {
                                        Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Video", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                pdfPicker.launch(arrayOf("application/pdf"))
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(
                                                    context,
                                                    "No PDF/document picker found on this device.",
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("attach_pdf_button"),
                                    ) {
                                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("PDF", maxLines = 1)
                                    }
                                }
                            }
                        }
                        if (attachments.isEmpty()) {
                            item {
                                Text(
                                    "No photos, videos, or PDFs attached (max 10 MB each, max 10 files).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                )
                            }
                        } else {
                            items(attachments, key = { it.id }) { att ->
                                AttachmentCard(
                                    attachment = att,
                                    uploaderName = staffNames[att.uploadedBy] ?: att.uploadedBy,
                                    onOpen = { viewingAttachment = att },
                                )
                            }
                        }
                    }

                    2 -> {
                        items(history, key = { it.id }) { h ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(HistoryEventType.fromRaw(h.eventType).label, style = MaterialTheme.typography.titleSmall)
                                            if (!h.workOrderNumber.isNullOrBlank()) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    shape = RoundedCornerShape(6.dp),
                                                ) {
                                                    Text(
                                                        "WO: ${h.workOrderNumber}",
                                                        fontFamily = MonoFontFamily,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        Text(h.summary, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${staffNames[h.actorStaffNumber] ?: h.actorStaffNumber} • ${EatDateTime.formatDateTime(h.createdAtMillis)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible Comment Composer (available on all non-resolved tasks, including Marked complete!)
            if (!isResolved) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { /* absorb clicks inside composer so it doesn't collapse */ },
                        ),
                ) {
                    if (!isCommentComposerExpanded) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .clickable { isCommentComposerExpanded = true }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("open_comment_composer_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Default.AddComment,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = if (commentText.isNotBlank()) {
                                    "Draft: ${commentText.take(40)}${if (commentText.length > 40) "…" else ""}"
                                } else {
                                    "Add a comment (tap to write)..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (commentText.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(
                                onClick = collapseComposer,
                                modifier = Modifier.size(48.dp).testTag("collapse_comment_button"),
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Collapse comment box",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedTextField(
                                value = commentText,
                                onValueChange = { commentText = it },
                                placeholder = { Text("Add a comment (alerts supervisors)...") },
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(commentFocusRequester)
                                    .testTag("comment_input"),
                                maxLines = 3,
                            )
                            IconButton(
                                onClick = {
                                    val text = commentText
                                    if (text.isNotBlank()) {
                                        onAddComment(text)
                                        commentText = ""
                                        isCommentComposerExpanded = false
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                    }
                                },
                                enabled = commentText.isNotBlank(),
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        if (commentText.isNotBlank()) KenGenSteel else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .testTag("send_comment_button"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send comment",
                                    tint = if (commentText.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showPhotoSourceDialog) {
        AlertDialog(
            onDismissRequest = { showPhotoSourceDialog = false },
            title = { Text("Add photo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showPhotoSourceDialog = false
                            val hasCameraPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCameraPerm) {
                                launchCameraNow()
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("photo_source_camera_button"),
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Take photo now")
                    }
                    OutlinedButton(
                        onClick = {
                            showPhotoSourceDialog = false
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("photo_source_gallery_button"),
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose from gallery")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showPhotoSourceDialog = false },
                    modifier = Modifier.testTag("photo_source_cancel_button"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showVideoSourceDialog) {
        AlertDialog(
            onDismissRequest = { showVideoSourceDialog = false },
            title = { Text("Add video") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showVideoSourceDialog = false
                            val hasCameraPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCameraPerm) {
                                launchVideoCameraNow()
                            } else {
                                videoCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("video_source_camera_button"),
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Record video now")
                    }
                    OutlinedButton(
                        onClick = {
                            showVideoSourceDialog = false
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("video_source_gallery_button"),
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose from gallery")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showVideoSourceDialog = false },
                    modifier = Modifier.testTag("video_source_cancel_button"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
    viewingAttachment?.let { att ->
        AttachmentViewerDialog(
            attachment = att,
            onDismiss = { viewingAttachment = null },
        )
    }
    if (showCompleteDialog && task != null) {
        MarkCompleteDialog(
            requiresNewWo = task.requiresNewWorkOrder,
            previousWo = task.latestWorkOrderNumber,
            onDismiss = { showCompleteDialog = false },
            onSubmit = { wo ->
                showCompleteDialog = false
                onMarkComplete(wo)
            },
        )
    }
    if (showSuspendDialog) {
        SuspendTaskDialog(
            onDismiss = { showSuspendDialog = false },
            onSubmit = { reason ->
                showSuspendDialog = false
                onSuspend(reason)
            },
        )
    }
    if (showAssignDialog && task != null) {
        AssignReassignDialog(
            activeStaff = activeStaff,
            initialSelected = task.assignees.map { it.first }.toSet(),
            onDismiss = { showAssignDialog = false },
            onSubmit = { list ->
                showAssignDialog = false
                onAssign(list)
            },
        )
    }
    if (showModifyDialog && task != null) {
        ModifyTaskDialog(
            activeStaff = activeStaff,
            initialDueDateMillis = task.dueDateMillis,
            initialAssignees = task.assignees.map { it.first }.toSet(),
            onDismiss = { showModifyDialog = false },
            onSubmit = { newDue, comment, assignees ->
                showModifyDialog = false
                onModify(newDue, comment, assignees)
            },
        )
    }
    if (showEditDialog && task != null) {
        EditTaskHeaderDialog(
            initialTitle = task.title,
            initialDescription = task.description,
            initialDueMillis = task.dueDateMillis,
            onDismiss = { showEditDialog = false },
            onSubmit = { title, description, due ->
                showEditDialog = false
                onEditHeader(title, description, due)
            },
        )
    }
    if (confirmAccept) {
        ConfirmActionDialog(
            title = "Are you sure?",
            message = "Accept this completed task and notify all Assistant Managers for final resolution?",
            confirmLabel = "Accept task",
            onConfirm = {
                confirmAccept = false
                onAccept()
            },
            onDismiss = { confirmAccept = false },
        )
    }
    if (confirmResolve) {
        ConfirmActionDialog(
            title = "Are you sure?",
            message = "Resolve and close this task? It will become read-only unless reopened by an Assistant Manager.",
            confirmLabel = "Resolve task",
            onConfirm = {
                confirmResolve = false
                onResolve()
            },
            onDismiss = { confirmResolve = false },
        )
    }
    if (confirmModify && task != null) {
        ConfirmActionDialog(
            title = "Are you sure?",
            message = if (task.status == TaskStatus.SUSPENDED) {
                "Return this suspended task to Open so any staff member can pick it up? You'll confirm the due date, note, and optional reassignment."
            } else {
                "Return this task to Open so any staff member can pick it up? You'll enter a new due date, comment, and optional reassignment."
            },
            confirmLabel = "Continue to modify",
            onConfirm = {
                confirmModify = false
                showModifyDialog = true
            },
            onDismiss = { confirmModify = false },
        )
    }
}

@Composable
private fun PeopleRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(116.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AttachmentCard(
    attachment: TaskAttachmentEntity,
    uploaderName: String,
    onOpen: () -> Unit,
) {
    val isImage = attachment.mimeType.startsWith("image/")
    val isVideo = attachment.mimeType.startsWith("video/")
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val isLocalReady = !attachment.localPath.startsWith(com.example.data.remote.SupabaseCacheMapper.REMOTE_PATH_PREFIX)
            when {
                isImage && isLocalReady -> AsyncImage(
                    model = File(attachment.localPath),
                    contentDescription = attachment.fileName,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop,
                )
                isImage -> Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = "Image attachment (tap to download)",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                isVideo -> Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.PlayCircleFilled,
                        contentDescription = "Video attachment",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                }
                else -> Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SafetyCrimsonSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = SafetyCrimson, modifier = Modifier.size(28.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(attachment.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    "${GembaAttachmentHelper.formatFileSize(attachment.sizeBytes)} • $uploaderName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    EatDateTime.formatDateTimeShort(attachment.uploadedAtMillis),
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

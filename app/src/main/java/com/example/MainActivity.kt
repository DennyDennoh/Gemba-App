package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.OfflineQueueStatus
import com.example.data.repository.GembaRepository
import com.example.ui.GembaRoute
import com.example.ui.GembaViewModel
import com.example.ui.components.RolePill
import com.example.ui.screens.AddTaskDialog
import com.example.ui.screens.AlertsInboxScreen
import com.example.ui.screens.ChangePinDialog
import com.example.ui.screens.ExportHistoryDialog
import com.example.ui.screens.IssuedCodeDialog
import com.example.ui.screens.RedeemCodeScreen
import com.example.ui.screens.RolesManagementScreen
import com.example.ui.screens.SavedExportsScreen
import com.example.ui.screens.SignInScreen
import com.example.ui.screens.StaffListScreen
import com.example.ui.screens.TaskBoardScreen
import com.example.ui.screens.TaskDetailScreen
import com.example.ui.screens.ViewAsSwitcherDialog
import com.example.ui.theme.GembaTheme
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.KenGenTopBarSubtitle
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyCrimson
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GembaTheme {
                GembaRoot()
            }
        }
    }
}

@Composable
private fun GembaRoot(viewModel: GembaViewModel = viewModel()) {
    val isSeeded by viewModel.isSeeded.collectAsStateWithLifecycle()
    val route by viewModel.route.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val effectiveRole by viewModel.effectiveRole.collectAsStateWithLifecycle()
    val allStaff by viewModel.allStaff.collectAsStateWithLifecycle()
    val tasks by viewModel.visibleTasks.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val unreadAlerts by viewModel.unreadAlertCount.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val activeQueue by viewModel.activeQueue.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncingQueue.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val authLoading by viewModel.authLoading.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val savedExports by viewModel.savedExports.collectAsStateWithLifecycle()
    val issuedCode by viewModel.issuedCode.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var showAddTaskDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showViewAsDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            val result = snackbarHostState.showSnackbar(
                message = msg.text,
                actionLabel = if (msg.duplicateStaffNumber != null) "View pending" else null,
                duration = if (msg.isError) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && msg.duplicateStaffNumber != null) {
                viewModel.navigate(GembaRoute.StaffList(highlightStaffNumber = msg.duplicateStaffNumber))
            }
        }
    }

    if (!isSeeded) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val user = currentUser
    val isAuthRoute = user == null ||
        route is GembaRoute.SignIn ||
        route is GembaRoute.ActivateAccount ||
        route is GembaRoute.ResetPin

    // Auto-refresh immediately when returning to the foreground
    DisposableEffect(lifecycleOwner, isAuthRoute) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !isAuthRoute) {
                viewModel.refreshData(isManual = false, minIntervalMillis = 2_000L)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-refresh every 30 seconds while signed in and open
    LaunchedEffect(lifecycleOwner, isAuthRoute) {
        if (isAuthRoute) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                delay(30_000L)
                viewModel.refreshData(isManual = false)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isAuthRoute) {
            val ownerIsActivated = allStaff
                .firstOrNull { it.staffNumber == GembaRepository.OWNER_STAFF_NUMBER }
                ?.isActivated == true
            when (val r = route) {
                is GembaRoute.ActivateAccount -> RedeemCodeScreen(
                    isActivation = true,
                    initialStaffNumber = r.prefillStaff,
                    isLoading = authLoading,
                    errorMessage = authError,
                    onSubmit = viewModel::activateAccount,
                    onBack = viewModel::navigateBack,
                    onClearError = viewModel::clearAuthError,
                )
                is GembaRoute.ResetPin -> RedeemCodeScreen(
                    isActivation = false,
                    initialStaffNumber = r.prefillStaff,
                    isLoading = authLoading,
                    errorMessage = authError,
                    onSubmit = viewModel::resetPinWithCode,
                    onBack = viewModel::navigateBack,
                    onClearError = viewModel::clearAuthError,
                )
                else -> SignInScreen(
                    isLoading = authLoading,
                    errorMessage = authError,
                    isOnline = isOnline,
                    ownerIsActivated = ownerIsActivated,
                    onSignIn = viewModel::signIn,
                    onOpenActivate = { sn -> viewModel.navigate(GembaRoute.ActivateAccount(sn)) },
                    onOpenForgotPin = { sn -> viewModel.navigate(GembaRoute.ResetPin(sn)) },
                    onClearError = viewModel::clearAuthError,
                )
            }
        } else {
            val openMenu: () -> Unit = { scope.launch { drawerState.open() } }
            val navigateFromDrawer: (GembaRoute) -> Unit = { dest ->
                scope.launch { drawerState.close() }
                viewModel.navigate(dest)
            }

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet {
                        Surface(color = KenGenSteel, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Surface(
                                            color = Color.White.copy(alpha = 0.96f),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_kengen_logo_watermark),
                                                contentDescription = "KenGen logo",
                                                modifier = Modifier
                                                    .padding(horizontal = 5.dp, vertical = 4.dp)
                                                    .size(34.dp),
                                                contentScale = ContentScale.Fit,
                                            )
                                        }
                                        Text("Gemba", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    Text(user.name, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                    Text(
                                        user.staffNumber,
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = KenGenTopBarSubtitle,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    RolePill(role = effectiveRole)
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .background(SafetyAmber),
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                            label = { Text("Board") },
                            selected = route is GembaRoute.TaskBoard || route is GembaRoute.TaskDetail,
                            onClick = { navigateFromDrawer(GembaRoute.TaskBoard) },
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_board"),
                        )
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                            label = { Text(if (unreadAlerts > 0) "Alerts ($unreadAlerts)" else "Alerts") },
                            selected = route is GembaRoute.AlertsInbox,
                            onClick = { navigateFromDrawer(GembaRoute.AlertsInbox) },
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_alerts"),
                        )
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Group, contentDescription = null) },
                            label = { Text("Staff list") },
                            selected = route is GembaRoute.StaffList,
                            onClick = { navigateFromDrawer(GembaRoute.StaffList()) },
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_staff"),
                        )
                        if (effectiveRole.canManageRoles && (user.isAssistantManager || user.isOwner)) {
                            NavigationDrawerItem(
                                icon = { Icon(Icons.Default.AdminPanelSettings, contentDescription = null) },
                                label = { Text("Roles") },
                                selected = route is GembaRoute.RolesManagement,
                                onClick = { navigateFromDrawer(GembaRoute.RolesManagement) },
                                modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_roles"),
                            )
                        }
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.FolderZip, contentDescription = null) },
                            label = {
                                Text(if (savedExports.isNotEmpty()) "Saved exports (${savedExports.size})" else "Saved exports")
                            },
                            selected = route is GembaRoute.SavedExports,
                            onClick = {
                                viewModel.refreshSavedExports()
                                navigateFromDrawer(GembaRoute.SavedExports)
                            },
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_saved_exports"),
                        )

                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                        if (user.isOwner) {
                            NavigationDrawerItem(
                                icon = { Icon(Icons.Default.Visibility, contentDescription = null) },
                                label = { Text("View as: ${effectiveRole.label}") },
                                selected = false,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    showViewAsDialog = true
                                },
                                modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_view_as"),
                            )
                        }

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Pin, contentDescription = null) },
                            label = { Text("Change PIN") },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                showChangePinDialog = true
                            },
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_change_pin"),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CloudOff, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("Simulate offline", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            }
                            Switch(
                                checked = session.simulateOffline,
                                onCheckedChange = viewModel::setSimulateOffline,
                                modifier = Modifier.testTag("drawer_offline_switch"),
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                        NavigationDrawerItem(
                            icon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = SafetyCrimson) },
                            label = { Text("Sign out", color = SafetyCrimson, fontWeight = FontWeight.Bold) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.signOut()
                            },
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("drawer_sign_out"),
                        )
                    }
                },
            ) {
                val pendingCount = activeQueue.count { it.status == OfflineQueueStatus.PENDING.name }
                when (val r = route) {
                    is GembaRoute.TaskDetail -> {
                        val task by remember(r.taskId, user.staffNumber) { viewModel.observeTask(r.taskId) }
                            .collectAsStateWithLifecycle(initialValue = null)
                        val comments by remember(r.taskId) { viewModel.observeComments(r.taskId) }
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val attachments by remember(r.taskId) { viewModel.observeAttachments(r.taskId) }
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val history by remember(r.taskId) { viewModel.observeHistory(r.taskId) }
                            .collectAsStateWithLifecycle(initialValue = emptyList())

                        TaskDetailScreen(
                            currentUser = user,
                            effectiveRole = effectiveRole,
                            allStaff = allStaff,
                            task = task,
                            comments = comments,
                            attachments = attachments,
                            history = history,
                            unreadAlerts = unreadAlerts,
                            isOnline = isOnline,
                            isSyncing = isSyncing,
                            pendingQueueCount = pendingCount,
                            onBack = viewModel::navigateBack,
                            onHomeClick = { viewModel.navigate(GembaRoute.TaskBoard) },
                            onMenuClick = openMenu,
                            onAlertsClick = { viewModel.navigate(GembaRoute.AlertsInbox) },
                            onViewAsClick = { showViewAsDialog = true },
                            onSyncQueue = viewModel::syncOfflineQueue,
                            onPickUp = { viewModel.pickUpTask(r.taskId) },
                            onAddComment = { text -> viewModel.addComment(r.taskId, text) },
                            onAddAttachment = { uri -> viewModel.addAttachment(r.taskId, uri) },
                            onSuspend = { reason -> viewModel.suspendTask(r.taskId, reason) },
                            onAssign = { list -> viewModel.assignOrReassign(r.taskId, list) },
                            onMarkComplete = { wo -> viewModel.markComplete(r.taskId, wo) },
                            onAccept = { viewModel.acceptTask(r.taskId) },
                            onResolve = { viewModel.resolveTask(r.taskId) },
                            onModify = { due, comment, assignees -> viewModel.modifyTask(r.taskId, due, comment, assignees) },
                            onReopen = { viewModel.reopenTask(r.taskId) },
                            onEditHeader = { title, description, due -> viewModel.editTaskHeader(r.taskId, title, description, due) },
                        )
                    }

                    is GembaRoute.AlertsInbox -> AlertsInboxScreen(
                        currentUser = user,
                        effectiveRole = effectiveRole,
                        alerts = alerts,
                        unreadAlerts = unreadAlerts,
                        isRefreshing = isRefreshing,
                        onBack = viewModel::navigateBack,
                        onHomeClick = { viewModel.navigate(GembaRoute.TaskBoard) },
                        onMenuClick = openMenu,
                        onRefresh = { viewModel.refreshData(isManual = true) },
                        onViewAsClick = { showViewAsDialog = true },
                        onAlertClick = viewModel::openAlert,
                        onMarkAllRead = viewModel::markAllAlertsRead,
                    )

                    is GembaRoute.StaffList -> StaffListScreen(
                        currentUser = user,
                        effectiveRole = effectiveRole,
                        allStaff = allStaff,
                        highlightStaffNumber = r.highlightStaffNumber,
                        unreadAlerts = unreadAlerts,
                        isOnline = isOnline,
                        isSyncing = isSyncing,
                        isRefreshing = isRefreshing,
                        pendingQueueCount = pendingCount,
                        onBack = viewModel::navigateBack,
                        onHomeClick = { viewModel.navigate(GembaRoute.TaskBoard) },
                        onMenuClick = openMenu,
                        onAlertsClick = { viewModel.navigate(GembaRoute.AlertsInbox) },
                        onRefresh = { viewModel.refreshData(isManual = true) },
                        onViewAsClick = { showViewAsDialog = true },
                        onSyncQueue = viewModel::syncOfflineQueue,
                        onProposeOrAddStaff = viewModel::proposeOrAddStaff,
                        onReviewProposal = viewModel::reviewStaffProposal,
                        onRemoveStaff = viewModel::removeStaff,
                        onIssueCode = viewModel::issueCode,
                    )

                    is GembaRoute.RolesManagement -> RolesManagementScreen(
                        currentUser = user,
                        effectiveRole = effectiveRole,
                        allStaff = allStaff,
                        unreadAlerts = unreadAlerts,
                        onBack = viewModel::navigateBack,
                        onHomeClick = { viewModel.navigate(GembaRoute.TaskBoard) },
                        onMenuClick = openMenu,
                        onAlertsClick = { viewModel.navigate(GembaRoute.AlertsInbox) },
                        onViewAsClick = { showViewAsDialog = true },
                        onSetRole = viewModel::setStaffRole,
                        onAddStaffDirect = { sn, name, onDone ->
                            viewModel.proposeOrAddStaff(sn, name, true, onDone)
                        },
                        onReviewProposal = viewModel::reviewStaffProposal,
                        onRemoveStaff = viewModel::removeStaff,
                    )

                    is GembaRoute.SavedExports -> SavedExportsScreen(
                        currentUser = user,
                        effectiveRole = effectiveRole,
                        savedExports = savedExports,
                        unreadAlerts = unreadAlerts,
                        onBack = viewModel::navigateBack,
                        onHomeClick = { viewModel.navigate(GembaRoute.TaskBoard) },
                        onMenuClick = openMenu,
                        onAlertsClick = { viewModel.navigate(GembaRoute.AlertsInbox) },
                        onViewAsClick = { showViewAsDialog = true },
                        onRefresh = viewModel::refreshSavedExports,
                        onNewExportClick = {
                            viewModel.resetExportState()
                            showExportDialog = true
                        },
                        onSaveZipToUri = viewModel::copyZipToUri,
                        onDeleteExport = viewModel::deleteSavedExport,
                    )

                    else -> TaskBoardScreen(
                        currentUser = user,
                        effectiveRole = effectiveRole,
                        allStaff = allStaff,
                        tasks = tasks,
                        filters = filters,
                        unreadAlerts = unreadAlerts,
                        isOnline = isOnline,
                        isSyncing = isSyncing,
                        isRefreshing = isRefreshing,
                        activeQueue = activeQueue,
                        onMenuClick = openMenu,
                        onAlertsClick = { viewModel.navigate(GembaRoute.AlertsInbox) },
                        onRefresh = { viewModel.refreshData(isManual = true) },
                        onExportClick = {
                            viewModel.resetExportState()
                            showExportDialog = true
                        },
                        onViewAsClick = { showViewAsDialog = true },
                        onSyncQueue = viewModel::syncOfflineQueue,
                        onDismissQueueNotice = viewModel::dismissQueueNotice,
                        onTabSelected = viewModel::selectTab,
                        onStatusFilter = viewModel::setStatusFilter,
                        onAssigneeFilter = viewModel::setAssigneeFilter,
                        onToggleOverdue = viewModel::toggleOverdueOnly,
                        onClearFilters = viewModel::clearFilters,
                        onTaskClick = { id -> viewModel.navigate(GembaRoute.TaskDetail(id)) },
                        onAddTaskClick = { showAddTaskDialog = true },
                    )
                }
            }
        }

        // Global Snackbar host floating cleanly above bottom content
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = KenGenSteel,
                contentColor = Color.White,
                actionColor = SafetyAmber,
            )
        }
    }

    if (showAddTaskDialog) {
        AddTaskDialog(
            onDismiss = { showAddTaskDialog = false },
            onCreate = { title, description, due ->
                showAddTaskDialog = false
                viewModel.createTask(title, description, due) {}
            },
        )
    }

    if (showExportDialog) {
        ExportHistoryDialog(
            allStaff = allStaff,
            exportState = exportState,
            onDismiss = { showExportDialog = false },
            onRunExport = viewModel::runExport,
            onSaveZipToUri = viewModel::copyZipToUri,
        )
    }

    if (showViewAsDialog) {
        ViewAsSwitcherDialog(
            currentViewAs = effectiveRole,
            onSelect = viewModel::setViewAsRole,
            onDismiss = { showViewAsDialog = false },
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            onDismiss = { showChangePinDialog = false },
            onChangePin = viewModel::changeOwnPin,
        )
    }

    issuedCode?.let { issued ->
        IssuedCodeDialog(issued = issued, onDismiss = viewModel::dismissIssuedCode)
    }
}

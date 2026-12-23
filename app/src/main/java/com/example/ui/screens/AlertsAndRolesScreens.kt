package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.core.time.EatDateTime
import com.example.data.local.AlertEntity
import com.example.data.model.EffectiveRole
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.GembaTopBar
import com.example.ui.components.RefreshIconButton
import com.example.ui.components.ViewAsBanner
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyCrimson

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsInboxScreen(
    currentUser: StaffWithRole,
    effectiveRole: EffectiveRole,
    alerts: List<AlertEntity>,
    unreadAlerts: Int,
    isRefreshing: Boolean,
    onBack: () -> Unit,
    onHomeClick: () -> Unit,
    onMenuClick: () -> Unit,
    onRefresh: () -> Unit,
    onViewAsClick: () -> Unit,
    onAlertClick: (AlertEntity) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GembaTopBar(
                title = "Alerts inbox",
                subtitle = "$unreadAlerts unread",
                unreadAlerts = unreadAlerts,
                showBack = true,
                onBackClick = onBack,
                onHomeClick = onHomeClick,
                onMenuClick = onMenuClick,
                onAlertsClick = {},
                actions = {
                    RefreshIconButton(
                        isRefreshing = isRefreshing,
                        onClick = onRefresh,
                        testTag = "alerts_refresh_button",
                        contentDescription = "Refresh alerts",
                    )
                    if (unreadAlerts > 0) {
                        IconButton(onClick = onMarkAllRead, modifier = Modifier.testTag("mark_all_alerts_read")) {
                            Icon(Icons.Default.DoneAll, contentDescription = "Mark all read")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (currentUser.isOwner) {
                ViewAsBanner(effectiveRole = effectiveRole, onSwitchClick = onViewAsClick)
            }
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (alerts.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Default.NotificationsNone,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("All caught up", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "In-app alerts for comments, suspensions, completions, approvals, and staff proposals appear here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(alerts, key = { it.id }) { alert ->
                            Surface(
                                color = if (!alert.isRead) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = if (!alert.isRead) 1.5.dp else 1.dp,
                                    color = if (!alert.isRead) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAlertClick(alert) }
                                    .testTag("alert_item_${alert.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 5.dp)
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(if (!alert.isRead) SafetyAmber else Color.Transparent),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                alert.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = if (!alert.isRead) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            )
                                            Text(
                                                EatDateTime.formatDateTimeShort(alert.createdAtMillis),
                                                fontFamily = MonoFontFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(alert.message, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RolesManagementScreen(
    currentUser: StaffWithRole,
    effectiveRole: EffectiveRole,
    allStaff: List<StaffWithRole>,
    unreadAlerts: Int,
    onBack: () -> Unit,
    onHomeClick: () -> Unit,
    onMenuClick: () -> Unit,
    onAlertsClick: () -> Unit,
    onViewAsClick: () -> Unit,
    onSetRole: (staffNumber: String, role: EffectiveRole, enabled: Boolean, onDone: (Boolean) -> Unit) -> Unit,
    onAddStaffDirect: (staffNumber: String, name: String, onDone: (Boolean) -> Unit) -> Unit,
    onReviewProposal: (staffNumber: String, approve: Boolean) -> Unit,
    onRemoveStaff: (staffNumber: String) -> Unit,
) {
    BackHandler(onBack = onBack)

    val canAccess = effectiveRole.canManageRoles && (currentUser.isAssistantManager || currentUser.isOwner)
    val staffMembers = remember(allStaff) { allStaff.filter { it.status == StaffStatus.ACTIVE } }
    val supervisors = remember(allStaff) { allStaff.filter { it.isSupervisor && it.status == StaffStatus.ACTIVE } }
    val assistantManagers = remember(allStaff) { allStaff.filter { it.isAssistantManager && it.status == StaffStatus.ACTIVE } }

    var staffInput by remember { mutableStateOf("") }
    var staffNotice by remember { mutableStateOf<String?>(null) }
    var pendingNewStaffSn by remember { mutableStateOf<String?>(null) }
    var pendingNewStaffName by remember { mutableStateOf("") }
    var pendingStaffRemoval by remember { mutableStateOf<StaffWithRole?>(null) }

    var supervisorInput by remember { mutableStateOf("") }
    var amInput by remember { mutableStateOf("") }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GembaTopBar(
                title = "Roles",
                subtitle = "Staff, Supervisors & Assistant Managers",
                unreadAlerts = unreadAlerts,
                showBack = true,
                onBackClick = onBack,
                onHomeClick = onHomeClick,
                onMenuClick = onMenuClick,
                onAlertsClick = onAlertsClick,
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (currentUser.isOwner) {
                ViewAsBanner(effectiveRole = effectiveRole, onSwitchClick = onViewAsClick)
            }
            if (!canAccess) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Only Assistant Managers and the Owner can manage roles.",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                return@Column
            }

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        RoleSectionCard(
                            title = "Staff (${staffMembers.size})",
                            description = "Active staff who can sign in, add tasks, pick up work, comment, attach photos/PDFs, suspend, mark complete (with work order number), and propose new staff.",
                            icon = { Icon(Icons.Default.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            inputValue = staffInput,
                            onInputChange = {
                                staffInput = it.uppercase().filter(Char::isLetterOrDigit).take(16)
                                staffNotice = null
                            },
                            helperMessage = staffNotice,
                            onAdd = {
                                val sn = staffInput.trim().uppercase()
                                val existing = allStaff.firstOrNull { it.staffNumber.equals(sn, ignoreCase = true) }
                                when (existing?.status) {
                                    StaffStatus.ACTIVE -> {
                                        staffNotice = "${existing.name} ($sn) is already active on the staff list."
                                    }
                                    StaffStatus.PENDING -> {
                                        if (currentUser.isSupervisor || currentUser.isOwner) {
                                            onReviewProposal(existing.staffNumber, true)
                                            staffInput = ""
                                            staffNotice = null
                                        } else {
                                            staffNotice = "${existing.name} ($sn) is pending approval by a Supervisor."
                                        }
                                    }
                                    StaffStatus.REMOVED, StaffStatus.DECLINED -> {
                                        onAddStaffDirect(existing.staffNumber, existing.name) { ok ->
                                            if (ok) {
                                                staffInput = ""
                                                staffNotice = null
                                            }
                                        }
                                    }
                                    null -> {
                                        pendingNewStaffSn = sn
                                        pendingNewStaffName = ""
                                        staffNotice = null
                                    }
                                }
                            },
                            members = staffMembers,
                            canRemove = { !it.isOwner },
                            onRemove = { sn ->
                                pendingStaffRemoval = staffMembers.firstOrNull { it.staffNumber == sn }
                            },
                            showRoleSuffix = true,
                            tagPrefix = "staff",
                        )
                    }
                    item {
                        RoleSectionCard(
                            title = "Supervisors (${supervisors.size})",
                            description = "Can assign tasks, accept completed work, modify tasks, approve/decline staff proposals, add/remove staff, issue codes, and export.",
                            icon = { Icon(Icons.Default.SupervisorAccount, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            inputValue = supervisorInput,
                            onInputChange = { supervisorInput = it.uppercase().filter(Char::isLetterOrDigit).take(16) },
                            onAdd = {
                                onSetRole(supervisorInput, EffectiveRole.SUPERVISOR, true) { ok ->
                                    if (ok) supervisorInput = ""
                                }
                            },
                            members = supervisors,
                            canRemove = { true },
                            onRemove = { sn -> onSetRole(sn, EffectiveRole.SUPERVISOR, false) {} },
                            tagPrefix = "supervisor",
                        )
                    }
                    item {
                        RoleSectionCard(
                            title = "Assistant Managers (${assistantManagers.size})",
                            description = "Can view everything, resolve accepted tasks, modify tasks, add/remove staff, manage roles, issue codes, and export.",
                            icon = { Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            inputValue = amInput,
                            onInputChange = { amInput = it.uppercase().filter(Char::isLetterOrDigit).take(16) },
                            onAdd = {
                                onSetRole(amInput, EffectiveRole.ASSISTANT_MANAGER, true) { ok ->
                                    if (ok) amInput = ""
                                }
                            },
                            members = assistantManagers,
                            canRemove = { !it.isOwner },
                            onRemove = { sn -> onSetRole(sn, EffectiveRole.ASSISTANT_MANAGER, false) {} },
                            tagPrefix = "am",
                        )
                    }
                }
            }
        }
    }

    pendingNewStaffSn?.let { newSn ->
        AlertDialog(
            onDismissRequest = { pendingNewStaffSn = null },
            title = { Text("Add new staff member") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter the full name for $newSn to add them directly to the active staff list.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = pendingNewStaffName,
                        onValueChange = { pendingNewStaffName = it },
                        label = { Text("Full name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("role_new_staff_name_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = pendingNewStaffName.trim()
                        if (name.length >= 2) {
                            onAddStaffDirect(newSn, name) { ok ->
                                if (ok) {
                                    staffInput = ""
                                    pendingNewStaffSn = null
                                    pendingNewStaffName = ""
                                }
                            }
                        }
                    },
                    enabled = pendingNewStaffName.trim().length >= 2,
                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("role_new_staff_confirm"),
                ) {
                    Text("Add staff")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { pendingNewStaffSn = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingStaffRemoval?.let { member ->
        ConfirmActionDialog(
            title = "Remove ${member.name}?",
            message = "Removing ${member.name} (${member.staffNumber}) cuts off their access immediately. If re-added later, they will only see tasks created during the new active period.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = {
                onRemoveStaff(member.staffNumber)
                pendingStaffRemoval = null
            },
            onDismiss = { pendingStaffRemoval = null },
        )
    }
}

@Composable
private fun RoleSectionCard(
    title: String,
    description: String,
    icon: @Composable () -> Unit,
    inputValue: String,
    onInputChange: (String) -> Unit,
    onAdd: () -> Unit,
    members: List<StaffWithRole>,
    canRemove: (StaffWithRole) -> Boolean,
    onRemove: (String) -> Unit,
    tagPrefix: String,
    helperMessage: String? = null,
    showRoleSuffix: Boolean = false,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                icon()
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = inputValue,
                    onValueChange = onInputChange,
                    label = { Text("Staff number") },
                    placeholder = { Text("e.g. KG102") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.weight(1f).testTag("role_input_$tagPrefix"),
                )
                Button(
                    onClick = onAdd,
                    enabled = inputValue.length >= 3,
                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 52.dp).testTag("role_add_$tagPrefix"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
            if (!helperMessage.isNullOrBlank()) {
                Text(
                    text = helperMessage,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (members.isEmpty()) {
                Text(
                    "None assigned yet. Add an active staff member by staff number.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                members.forEach { m ->
                    val nameLabel = when {
                        m.isOwner -> "${m.name} (Owner)"
                        showRoleSuffix -> {
                            val tags = buildList {
                                if (m.isAssistantManager) add("AM")
                                if (m.isSupervisor) add("Supervisor")
                            }
                            if (tags.isEmpty()) m.name else "${m.name} (${tags.joinToString(", ")})"
                        }
                        else -> m.name
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    nameLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    m.staffNumber,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (canRemove(m)) {
                                IconButton(
                                    onClick = { onRemove(m.staffNumber) },
                                    modifier = Modifier.testTag("role_remove_${tagPrefix}_${m.staffNumber}"),
                                ) {
                                    Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Remove role", tint = SafetyCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

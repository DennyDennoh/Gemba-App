package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.core.time.EatDateTime
import com.example.data.model.CodePurpose
import com.example.data.model.EffectiveRole
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.GembaTopBar
import com.example.ui.components.OfflineBanner
import com.example.ui.components.RefreshIconButton
import com.example.ui.components.RolePill
import com.example.ui.components.StaffStatusChip
import com.example.ui.components.ViewAsBanner
import com.example.ui.theme.EnergyTeal
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyCrimson
import com.example.ui.theme.SafetyCrimsonOnSoft
import com.example.ui.theme.SafetyCrimsonSoft

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StaffListScreen(
    currentUser: StaffWithRole,
    effectiveRole: EffectiveRole,
    allStaff: List<StaffWithRole>,
    highlightStaffNumber: String?,
    unreadAlerts: Int,
    isOnline: Boolean,
    isSyncing: Boolean,
    isRefreshing: Boolean,
    pendingQueueCount: Int,
    onBack: () -> Unit,
    onHomeClick: () -> Unit,
    onMenuClick: () -> Unit,
    onAlertsClick: () -> Unit,
    onRefresh: () -> Unit,
    onViewAsClick: () -> Unit,
    onSyncQueue: () -> Unit,
    onProposeOrAddStaff: (staffNumber: String, name: String, addDirectly: Boolean, onDone: (Boolean) -> Unit) -> Unit,
    onReviewProposal: (staffNumber: String, approve: Boolean) -> Unit,
    onRemoveStaff: (staffNumber: String) -> Unit,
    onIssueCode: (staffNumber: String, purpose: CodePurpose) -> Unit,
) {
    BackHandler(onBack = onBack)

    var searchQuery by remember { mutableStateOf(highlightStaffNumber.orEmpty()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<StaffWithRole?>(null) }

    val staffNames = remember(allStaff) { allStaff.associate { it.staffNumber to it.name } }
    val canManageDirect = effectiveRole.canManageStaffDirectly && (currentUser.isSupervisor || currentUser.isAssistantManager || currentUser.isOwner)
    val canApprove = effectiveRole.canApproveProposals && (currentUser.isSupervisor || currentUser.isOwner)
    val canIssueCodes = effectiveRole.canIssueCodes && (currentUser.isSupervisor || currentUser.isAssistantManager || currentUser.isOwner)

    val filtered = remember(allStaff, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allStaff
        else allStaff.filter {
            it.name.lowercase().contains(q) ||
                it.staffNumber.lowercase().contains(q) ||
                it.status.label.lowercase().contains(q)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GembaTopBar(
                title = "Staff list",
                subtitle = "${allStaff.count { it.status == StaffStatus.ACTIVE }} active • ${allStaff.count { it.status == StaffStatus.PENDING }} pending",
                unreadAlerts = unreadAlerts,
                showBack = true,
                onBackClick = onBack,
                onHomeClick = onHomeClick,
                onMenuClick = onMenuClick,
                onAlertsClick = onAlertsClick,
                actions = {
                    RefreshIconButton(
                        isRefreshing = isRefreshing,
                        onClick = onRefresh,
                        testTag = "staff_refresh_button",
                        contentDescription = "Refresh staff list",
                    )
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = SafetyAmber,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("add_or_propose_staff_fab"),
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(if (canManageDirect) "Add staff" else "Propose staff") },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (currentUser.isOwner) {
                ViewAsBanner(effectiveRole = effectiveRole, onSwitchClick = onViewAsClick)
            }
            OfflineBanner(
                isOnline = isOnline,
                pendingCount = pendingQueueCount,
                isSyncing = isSyncing,
                onSyncClick = onSyncQueue,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search by name, staff number, or status") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().testTag("staff_search_input"),
                )
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filtered, key = { it.staffNumber }) { member ->
                        val isHighlighted = highlightStaffNumber == member.staffNumber
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                width = if (isHighlighted) 2.dp else 1.dp,
                                color = if (isHighlighted) SafetyAmber else MaterialTheme.colorScheme.outline,
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("staff_card_${member.staffNumber}"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(member.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            member.staffNumber,
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        StaffStatusChip(status = member.status)
                                        if (member.highestRole != EffectiveRole.STAFF) {
                                            RolePill(role = member.highestRole)
                                        }
                                    }
                                }

                                // Access dates & flags
                                Text(
                                    text = "Access start: ${EatDateTime.formatDate(member.accessStartMillis)}" +
                                        (member.accessEndMillis?.let { " • Ended: ${EatDateTime.formatDate(it)}" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                if (member.proposedBy != null && (member.status == StaffStatus.PENDING || member.status == StaffStatus.DECLINED)) {
                                    Text(
                                        "Proposed by ${staffNames[member.proposedBy] ?: member.proposedBy}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                if (member.isLocked && member.status == StaffStatus.ACTIVE) {
                                    Surface(
                                        color = SafetyCrimsonSoft,
                                        contentColor = SafetyCrimsonOnSoft,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Text("Locked (5 failed PIN attempts) — issue reset code", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }

                                if (!member.isActivated && member.status == StaffStatus.ACTIVE) {
                                    Text(
                                        "Not activated yet — issue a 30-min activation code.",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = SafetyAmber,
                                    )
                                }

                                // Role-based actions
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (member.status == StaffStatus.PENDING && canApprove) {
                                        Button(
                                            onClick = { onReviewProposal(member.staffNumber, true) },
                                            colors = ButtonDefaults.buttonColors(containerColor = EnergyTeal, contentColor = Color.White),
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("approve_staff_${member.staffNumber}"),
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Approve")
                                        }
                                        OutlinedButton(
                                            onClick = { onReviewProposal(member.staffNumber, false) },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SafetyCrimson),
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("decline_staff_${member.staffNumber}"),
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Decline")
                                        }
                                    }

                                    if (member.status == StaffStatus.ACTIVE && canIssueCodes) {
                                        if (!member.isActivated) {
                                            OutlinedButton(
                                                onClick = { onIssueCode(member.staffNumber, CodePurpose.ACTIVATE) },
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("issue_activate_${member.staffNumber}"),
                                            ) {
                                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Activation code")
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = { onIssueCode(member.staffNumber, CodePurpose.RESET_PIN) },
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("issue_reset_${member.staffNumber}"),
                                            ) {
                                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Reset code")
                                            }
                                        }
                                    }

                                    if (member.status == StaffStatus.ACTIVE && canManageDirect && !member.isOwner) {
                                        OutlinedButton(
                                            onClick = { pendingRemoval = member },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SafetyCrimson),
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("remove_staff_${member.staffNumber}"),
                                        ) {
                                            Icon(Icons.Default.PersonRemove, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Remove")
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

    if (showAddDialog) {
        AddOrProposeStaffDialog(
            canAddDirectly = canManageDirect,
            onDismiss = { showAddDialog = false },
            onSubmit = { sn, name, direct ->
                onProposeOrAddStaff(sn, name, direct) { ok ->
                    if (ok) showAddDialog = false
                }
            },
        )
    }

    pendingRemoval?.let { target ->
        ConfirmActionDialog(
            title = "Are you sure?",
            message = "Remove ${target.name} (${target.staffNumber})? Their access ends immediately. Past comments and work stay visible to authorized staff.",
            confirmLabel = "Remove staff",
            destructive = true,
            onConfirm = {
                pendingRemoval = null
                onRemoveStaff(target.staffNumber)
            },
            onDismiss = { pendingRemoval = null },
        )
    }
}

@Composable
private fun AddOrProposeStaffDialog(
    canAddDirectly: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (staffNumber: String, name: String, addDirectly: Boolean) -> Unit,
) {
    var staffNumber by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (canAddDirectly) "Add staff member" else "Propose new staff") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (canAddDirectly) {
                        "Added directly as Active. Issue a 30-minute activation code afterwards so they can set their 4-digit PIN."
                    } else {
                        "Submitted as Pending for a Supervisor to approve or decline."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = staffNumber,
                    onValueChange = { staffNumber = it.uppercase().filter(Char::isLetterOrDigit).take(16) },
                    label = { Text("Staff number (letters + numbers) *") },
                    placeholder = { Text("e.g. KG104") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth().testTag("staff_dialog_number_input"),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Full name *") },
                    placeholder = { Text("e.g. Jane Wanjiku") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().testTag("staff_dialog_name_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(staffNumber, name, canAddDirectly) },
                enabled = staffNumber.length >= 3 && name.trim().length >= 2,
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("staff_dialog_submit"),
            ) {
                Text(if (canAddDirectly) "Add staff" else "Submit proposal")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

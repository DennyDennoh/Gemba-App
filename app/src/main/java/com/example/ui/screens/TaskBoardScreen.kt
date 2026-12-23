package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AssignmentInd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.time.EatDateTime
import com.example.data.local.OfflineActionEntity
import com.example.data.model.BoardTab
import com.example.data.model.EffectiveRole
import com.example.data.model.OfflineQueueStatus
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.data.model.TaskStatus
import com.example.data.model.TaskSummary
import com.example.ui.BoardFilterState
import com.example.ui.components.GembaTopBar
import com.example.ui.components.OfflineBanner
import com.example.ui.components.OverdueBadge
import com.example.ui.components.QueuedBadge
import com.example.ui.components.RefreshIconButton
import com.example.ui.components.StatusChip
import com.example.ui.components.ViewAsBanner
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyCrimson
import com.example.ui.theme.SafetyCrimsonOnSoft
import com.example.ui.theme.SafetyCrimsonSoft
import com.example.ui.theme.SignInBannerTopDark

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskBoardScreen(
    currentUser: StaffWithRole,
    effectiveRole: EffectiveRole,
    allStaff: List<StaffWithRole>,
    tasks: List<TaskSummary>,
    filters: BoardFilterState,
    unreadAlerts: Int,
    isOnline: Boolean,
    isSyncing: Boolean,
    isRefreshing: Boolean,
    activeQueue: List<OfflineActionEntity>,
    onMenuClick: () -> Unit,
    onAlertsClick: () -> Unit,
    onRefresh: () -> Unit,
    onExportClick: () -> Unit,
    onViewAsClick: () -> Unit,
    onSyncQueue: () -> Unit,
    onDismissQueueNotice: (Long) -> Unit,
    onTabSelected: (BoardTab) -> Unit,
    onStatusFilter: (TaskStatus?) -> Unit,
    onAssigneeFilter: (String?) -> Unit,
    onToggleOverdue: () -> Unit,
    onClearFilters: () -> Unit,
    onTaskClick: (String) -> Unit,
    onAddTaskClick: () -> Unit,
) {
    val tabs = remember(effectiveRole) { BoardTab.tabsFor(effectiveRole) }
    val activeTab = if (filters.selectedTab in tabs) filters.selectedTab else BoardTab.ALL
    val activeStaff = remember(allStaff) { allStaff.filter { it.status == StaffStatus.ACTIVE } }
    val pendingQueueCount = activeQueue.count { it.status == OfflineQueueStatus.PENDING.name }
    val conflictNotices = activeQueue.filter {
        it.status == OfflineQueueStatus.CONFLICT.name || it.status == OfflineQueueStatus.FAILED.name
    }

    val filteredTasks = remember(tasks, activeTab, filters, currentUser.staffNumber) {
        tasks.filter { task ->
            val matchesTab = when (activeTab) {
                BoardTab.ALL -> true
                BoardTab.ASSIGNED_TO_ME -> task.assignees.any { it.first == currentUser.staffNumber }
                BoardTab.I_WORKED_ON -> task.workers.any { it.first == currentUser.staffNumber } ||
                    task.contributors.any { it.first == currentUser.staffNumber } ||
                    task.completedBy == currentUser.staffNumber
                BoardTab.TO_ACCEPT -> task.status == TaskStatus.MARKED_COMPLETE
                BoardTab.ASSIGNED_BY_ME -> task.assignedBy == currentUser.staffNumber
                BoardTab.TO_RESOLVE -> task.status == TaskStatus.ACCEPTED
                BoardTab.RESOLVED -> task.status == TaskStatus.RESOLVED
            }
            val matchesStatus = filters.statusFilter == null || task.status == filters.statusFilter
            val matchesAssignee = filters.assigneeFilter == null ||
                task.assignees.any { it.first == filters.assigneeFilter }
            val matchesOverdue = !filters.overdueOnly || task.isOverdue
            matchesTab && matchesStatus && matchesAssignee && matchesOverdue
        }
    }

    val hasAnyFilters = filters.statusFilter != null || filters.assigneeFilter != null || filters.overdueOnly

    var statusMenuOpen by remember { mutableStateOf(false) }
    var assigneeMenuOpen by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GembaTopBar(
                title = "Gemba",
                subtitle = "${currentUser.name} • ${effectiveRole.label}",
                unreadAlerts = unreadAlerts,
                onMenuClick = onMenuClick,
                onAlertsClick = onAlertsClick,
                actions = {
                    RefreshIconButton(
                        isRefreshing = isRefreshing,
                        onClick = onRefresh,
                        testTag = "board_refresh_button",
                        contentDescription = "Refresh tasks",
                    )
                    IconButton(
                        onClick = onExportClick,
                        modifier = Modifier.testTag("board_export_button"),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Export work history")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddTaskClick,
                containerColor = SafetyAmber,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("add_task_fab"),
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add task", style = MaterialTheme.typography.labelLarge) },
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
            OfflineBanner(
                isOnline = isOnline,
                pendingCount = pendingQueueCount,
                isSyncing = isSyncing,
                onSyncClick = onSyncQueue,
            )
            conflictNotices.forEach { notice ->
                Surface(
                    color = SafetyCrimsonSoft,
                    contentColor = SafetyCrimsonOnSoft,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = notice.statusMessage ?: "Queued action could not be applied.",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onDismissQueueNotice(notice.id) }) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }

            // Role Tabs
            ScrollableTabRow(
                selectedTabIndex = tabs.indexOf(activeTab).coerceAtLeast(0),
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = 12.dp,
                indicator = { positions ->
                    val idx = tabs.indexOf(activeTab).coerceAtLeast(0)
                    if (idx < positions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(positions[idx]),
                            height = 3.dp,
                            color = SafetyAmber,
                        )
                    }
                },
            ) {
                tabs.forEach { tab ->
                    val count = when (tab) {
                        BoardTab.TO_ACCEPT -> tasks.count { it.status == TaskStatus.MARKED_COMPLETE }
                        BoardTab.TO_RESOLVE -> tasks.count { it.status == TaskStatus.ACCEPTED }
                        else -> null
                    }
                    Tab(
                        selected = activeTab == tab,
                        onClick = { onTabSelected(tab) },
                        modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (activeTab == tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (count != null && count > 0) {
                                    Surface(
                                        color = SafetyAmber,
                                        contentColor = Color.White,
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text(
                                            text = count.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }

            // Filter Row (status, assignee, overdue)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        FilterChip(
                            selected = filters.statusFilter != null,
                            onClick = { statusMenuOpen = true },
                            modifier = Modifier.testTag("filter_status_chip"),
                            leadingIcon = { Icon(Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(filters.statusFilter?.label ?: "Status") },
                        )
                        DropdownMenu(expanded = statusMenuOpen, onDismissRequest = { statusMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("All statuses") },
                                onClick = {
                                    onStatusFilter(null)
                                    statusMenuOpen = false
                                },
                            )
                            TaskStatus.entries.filter { it != TaskStatus.MODIFIED }.forEach { st ->
                                DropdownMenuItem(
                                    text = { Text(st.label) },
                                    onClick = {
                                        onStatusFilter(st)
                                        statusMenuOpen = false
                                    },
                                )
                            }
                        }
                    }

                    Box {
                        val selectedAssigneeName = activeStaff.firstOrNull { it.staffNumber == filters.assigneeFilter }?.name
                        FilterChip(
                            selected = filters.assigneeFilter != null,
                            onClick = { assigneeMenuOpen = true },
                            modifier = Modifier.testTag("filter_assignee_chip"),
                            leadingIcon = { Icon(Icons.Default.AssignmentInd, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(selectedAssigneeName ?: "Assignee") },
                        )
                        DropdownMenu(expanded = assigneeMenuOpen, onDismissRequest = { assigneeMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Anyone") },
                                onClick = {
                                    onAssigneeFilter(null)
                                    assigneeMenuOpen = false
                                },
                            )
                            activeStaff.forEach { sp ->
                                DropdownMenuItem(
                                    text = { Text("${sp.name} (${sp.staffNumber})") },
                                    onClick = {
                                        onAssigneeFilter(sp.staffNumber)
                                        assigneeMenuOpen = false
                                    },
                                )
                            }
                        }
                    }

                    FilterChip(
                        selected = filters.overdueOnly,
                        onClick = onToggleOverdue,
                        modifier = Modifier.testTag("filter_overdue_chip"),
                        leadingIcon = { Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Overdue") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SafetyCrimsonSoft,
                            selectedLabelColor = SafetyCrimsonOnSoft,
                            selectedLeadingIconColor = SafetyCrimson,
                        ),
                    )

                    if (hasAnyFilters) {
                        TextButton(onClick = onClearFilters, modifier = Modifier.testTag("clear_filters_button")) {
                            Text("Clear")
                        }
                    }
                }
            }

            // Task List or Empty State (Pull to refresh)
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (filteredTasks.isEmpty()) {
                    EmptyBoardState(
                        isFiltered = hasAnyFilters || activeTab != BoardTab.ALL,
                        onClearFilters = onClearFilters,
                        onAddTaskClick = onAddTaskClick,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            Text(
                                text = "${filteredTasks.size} task${if (filteredTasks.size == 1) "" else "s"} • EAT (UTC+3)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                        items(filteredTasks, key = { it.id }) { task ->
                            TaskCard(task = task, onClick = { onTaskClick(task.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCard(task: TaskSummary, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("task_card_${task.id}"),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (task.isOverdue) 1.5.dp else 1.dp,
            color = if (task.isOverdue) SafetyCrimson.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline,
        ),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(status = task.status)
                if (task.isOverdue) {
                    OverdueBadge()
                }
                if (task.pendingQueueCount > 0) {
                    QueuedBadge()
                }
            }

            Text(
                text = task.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Default.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (task.isOverdue) SafetyCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Due ${EatDateTime.formatDate(task.dueDateMillis)}",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (task.isOverdue) SafetyCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (!task.latestWorkOrderNumber.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = task.latestWorkOrderNumber,
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.AssignmentInd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (task.assignees.isEmpty()) "Unassigned"
                        else task.assignees.joinToString(", ") { it.second },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Default.Group,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${task.workers.size} working",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyBoardState(
    isFiltered: Boolean,
    onClearFilters: () -> Unit,
    onAddTaskClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val isDark = isSystemInDarkTheme()
        Surface(
            color = if (isDark) SignInBannerTopDark else Color.Transparent,
            shape = RoundedCornerShape(18.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_kengen_logo_watermark),
                contentDescription = "KenGen logo",
                modifier = Modifier
                    .padding(if (isDark) 16.dp else 0.dp)
                    .widthIn(max = 220.dp)
                    .fillMaxWidth(0.6f)
                    .height(160.dp),
                contentScale = ContentScale.Fit,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (isFiltered) "Nothing matches these filters." else "No tasks yet. Add the first one.",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (isFiltered) {
                "Try changing the role tab or clearing your active filters."
            } else {
                "Tap Add task to log field work, assign crews, and track approvals."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        if (isFiltered) {
            TextButton(onClick = onClearFilters, modifier = Modifier.testTag("empty_clear_filters_button")) {
                Text("Clear filters", fontWeight = FontWeight.Bold)
            }
        } else {
            Surface(
                onClick = onAddTaskClick,
                color = KenGenSteel,
                contentColor = Color.White,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("empty_add_task_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add first task", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

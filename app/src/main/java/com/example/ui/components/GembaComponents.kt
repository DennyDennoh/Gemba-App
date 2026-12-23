package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.time.EatDateTime
import com.example.data.model.EffectiveRole
import com.example.data.model.StaffStatus
import com.example.data.model.TaskStatus
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.KenGenSteelDeep
import com.example.ui.theme.KenGenTopBarSubtitle
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SafetyAmberOnSoft
import com.example.ui.theme.SafetyAmberSoft
import com.example.ui.theme.SafetyCrimson
import com.example.ui.theme.SafetyCrimsonOnSoft
import com.example.ui.theme.SafetyCrimsonSoft
import com.example.ui.theme.StatusAcceptedBg
import com.example.ui.theme.StatusAcceptedFg
import com.example.ui.theme.StatusCompleteBg
import com.example.ui.theme.StatusCompleteFg
import com.example.ui.theme.StatusModifiedBg
import com.example.ui.theme.StatusModifiedFg
import com.example.ui.theme.StatusOpenBg
import com.example.ui.theme.StatusOpenFg
import com.example.ui.theme.StatusProgressBg
import com.example.ui.theme.StatusProgressFg
import com.example.ui.theme.StatusResolvedBg
import com.example.ui.theme.StatusResolvedFg
import com.example.ui.theme.StatusSuspendedBg
import com.example.ui.theme.StatusSuspendedFg

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GembaTopBar(
    title: String,
    subtitle: String? = null,
    unreadAlerts: Int,
    showBack: Boolean = false,
    onMenuClick: () -> Unit,
    onBackClick: () -> Unit = {},
    onAlertsClick: () -> Unit,
    onHomeClick: () -> Unit = {},
    actions: @Composable () -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = KenGenSteel,
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White,
            ),
            navigationIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showBack) {
                        IconButton(
                            onClick = onBackClick,
                            modifier = Modifier.testTag("top_back_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier.testTag("top_menu_button"),
                    ) {
                        Icon(Icons.Default.Menu, contentDescription = "Open menu")
                    }
                }
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = onHomeClick,
                        color = Color.White.copy(alpha = 0.96f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("topbar_kengen_logo"),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_kengen_logo_watermark),
                            contentDescription = "KenGen logo, go to main board",
                            modifier = Modifier
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .size(30.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = KenGenTopBarSubtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            actions = {
                actions()
                IconButton(
                    onClick = onAlertsClick,
                    modifier = Modifier.testTag("top_alerts_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (unreadAlerts > 0) {
                                Badge(
                                    containerColor = SafetyAmber,
                                    contentColor = Color.White,
                                ) {
                                    Text(if (unreadAlerts > 99) "99+" else unreadAlerts.toString())
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Default.Notifications, contentDescription = "Alerts inbox")
                    }
                }
            },
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(SafetyAmber),
        )
    }
}

@Composable
fun RefreshIconButton(
    isRefreshing: Boolean,
    onClick: () -> Unit,
    testTag: String,
    contentDescription: String = "Refresh",
) {
    IconButton(
        onClick = onClick,
        enabled = !isRefreshing,
        modifier = Modifier.testTag(testTag),
    ) {
        if (isRefreshing) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = Color.White,
            )
        } else {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = contentDescription,
            )
        }
    }
}

@Composable
fun StatusChip(status: TaskStatus, modifier: Modifier = Modifier) {
    val (bg, fg, icon) = when (status) {
        TaskStatus.OPEN -> Triple(StatusOpenBg, StatusOpenFg, Icons.Default.RadioButtonUnchecked)
        TaskStatus.IN_PROGRESS -> Triple(StatusProgressBg, StatusProgressFg, Icons.Default.PlayCircle)
        TaskStatus.SUSPENDED -> Triple(StatusSuspendedBg, StatusSuspendedFg, Icons.Default.PauseCircle)
        TaskStatus.MARKED_COMPLETE -> Triple(StatusCompleteBg, StatusCompleteFg, Icons.Default.PendingActions)
        TaskStatus.ACCEPTED -> Triple(StatusAcceptedBg, StatusAcceptedFg, Icons.Default.CheckCircle)
        TaskStatus.MODIFIED -> Triple(StatusModifiedBg, StatusModifiedFg, Icons.Default.EditNote)
        TaskStatus.RESOLVED -> Triple(StatusResolvedBg, StatusResolvedFg, Icons.Default.TaskAlt)
    }
    Surface(
        modifier = modifier,
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = fg)
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun StaffStatusChip(status: StaffStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        StaffStatus.ACTIVE -> StatusResolvedBg to StatusResolvedFg
        StaffStatus.PENDING -> StatusProgressBg to StatusProgressFg
        StaffStatus.REMOVED -> StatusSuspendedBg to StatusSuspendedFg
        StaffStatus.DECLINED -> Color(0xFFE5E7EB) to Color(0xFF374151)
    }
    Surface(
        modifier = modifier,
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.22f)),
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun OverdueBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = SafetyCrimson,
        contentColor = Color.White,
        shape = RoundedCornerShape(6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(13.dp))
            Text("OVERDUE", style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}

@Composable
fun QueuedBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = SafetyAmberSoft,
        contentColor = SafetyAmberOnSoft,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, SafetyAmber.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Default.CloudOff, contentDescription = null, modifier = Modifier.size(13.dp))
            Text("Waiting to send", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun RolePill(role: EffectiveRole, modifier: Modifier = Modifier) {
    val (bg, fg) = when (role) {
        EffectiveRole.OWNER -> SafetyAmberSoft to SafetyAmberOnSoft
        EffectiveRole.ASSISTANT_MANAGER -> StatusCompleteBg to StatusCompleteFg
        EffectiveRole.SUPERVISOR -> StatusOpenBg to StatusOpenFg
        EffectiveRole.STAFF -> Color(0xFFECE8F0) to KenGenSteelDeep
    }
    Surface(
        modifier = modifier,
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = role.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun OfflineBanner(
    isOnline: Boolean,
    pendingCount: Int,
    isSyncing: Boolean,
    onSyncClick: () -> Unit,
) {
    if (isOnline && pendingCount == 0) return
    val bg = if (!isOnline) SafetyCrimsonSoft else SafetyAmberSoft
    val fg = if (!isOnline) SafetyCrimsonOnSoft else SafetyAmberOnSoft
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bg,
        contentColor = fg,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    if (!isOnline) Icons.Default.CloudOff else Icons.Default.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = fg,
                )
                Text(
                    text = if (!isOnline) {
                        if (pendingCount > 0) "Offline — $pendingCount action${if (pendingCount == 1) "" else "s"} waiting to send"
                        else "Offline mode — actions will queue locally"
                    } else {
                        if (isSyncing) "Syncing queued actions..."
                        else "$pendingCount queued action${if (pendingCount == 1) "" else "s"} ready to send"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = fg,
                )
            }
            if (isOnline && pendingCount > 0 && !isSyncing) {
                TextButton(
                    onClick = onSyncClick,
                    modifier = Modifier.testTag("sync_queue_button"),
                ) {
                    Text("Sync now", color = fg, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ViewAsBanner(
    effectiveRole: EffectiveRole,
    onSwitchClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSwitchClick)
            .testTag("view_as_banner"),
        color = SafetyAmberSoft,
        contentColor = SafetyAmberOnSoft,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = "Prototype View as: ${effectiveRole.label}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                )
            }
            Text(
                text = "Switch",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold),
                color = KenGenSteelDeep,
            )
        }
    }
}

@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String = "Yes, continue",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                if (destructive) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (destructive) SafetyCrimson else KenGenSteel,
            )
        },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(containerColor = SafetyCrimson, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White)
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_dialog_yes"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_dialog_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun PinDots(pinLength: Int, maxDigits: Int = 4, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(maxDigits) { idx ->
            val filled = idx < pinLength
            val primaryColor = MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (filled) primaryColor else Color.Transparent)
                    .border(
                        width = 2.dp,
                        color = if (filled) primaryColor else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    ),
            )
        }
    }
}

/** Glove-friendly 64.dp tall numeric keypad for 4-digit PIN entry. */
@Composable
fun NumericPinKeypad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("", "0", "DEL"),
    )
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { key ->
                    if (key.isEmpty()) {
                        Spacer(modifier = Modifier.weight(1f).height(60.dp))
                    } else if (key == "DEL") {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = enabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onBackspace()
                                }
                                .testTag("pin_key_backspace"),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = "Delete digit",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = enabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDigit(key)
                                }
                                .testTag("pin_key_$key"),
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = key,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EatDatePickerField(
    label: String,
    selectedEatMillis: Long,
    onDateSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    isWarning: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = EatDateTime.formatDate(selectedEatMillis),
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        trailingIcon = {
            IconButton(
                onClick = { open = true },
                modifier = Modifier.testTag("open_date_picker_${label.lowercase().replace(" ", "_")}"),
            ) {
                Icon(Icons.Default.DateRange, contentDescription = "Pick date")
            }
        },
        supportingText = if (supportingText != null) {
            {
                Text(
                    supportingText,
                    color = if (isWarning) SafetyAmberDarkColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else null,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
        modifier = modifier
            .fillMaxWidth()
            .clickable { open = true },
    )

    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = EatDateTime.eatMillisToDatePickerUtc(selectedEatMillis)
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { utc ->
                            onDateSelected(EatDateTime.datePickerUtcToEatStart(utc))
                        }
                        open = false
                    },
                ) {
                    Text("Select", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

private val SafetyAmberDarkColor = Color(0xFFB84B00)

@Composable
fun SpacerW(dp: Int) {
    Spacer(modifier = Modifier.width(dp.dp))
}

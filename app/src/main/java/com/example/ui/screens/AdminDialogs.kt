package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.core.time.EatDateTime
import com.example.data.model.EffectiveRole
import com.example.data.model.ExportFilters
import com.example.data.model.IssuedCodeResult
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.data.model.TaskStatus
import com.example.ui.ExportUiState
import com.example.ui.components.EatDatePickerField
import com.example.ui.theme.EnergyTeal
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyAmberSoft
import com.example.ui.theme.SafetyCrimsonOnSoft
import com.example.ui.theme.SafetyCrimsonSoft
import java.io.File

@Composable
fun ExportHistoryDialog(
    allStaff: List<StaffWithRole>,
    exportState: ExportUiState,
    onDismiss: () -> Unit,
    onRunExport: (ExportFilters) -> Unit,
    onSaveZipToUri: (File, android.net.Uri) -> Unit,
) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    var startDate by remember { mutableLongStateOf(EatDateTime.startOfDayEat(now - 30L * 86_400_000L)) }
    var endDate by remember { mutableLongStateOf(EatDateTime.startOfDayEat(now)) }
    var selectedStatus by remember { mutableStateOf<TaskStatus?>(null) }
    var selectedAssignee by remember { mutableStateOf<String?>(null) }
    var workOrderFilter by remember { mutableStateOf("") }
    var statusExpanded by remember { mutableStateOf(false) }
    var assigneeExpanded by remember { mutableStateOf(false) }

    val activeStaff = remember(allStaff) { allStaff.filter { it.status == StaffStatus.ACTIVE } }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val file = exportState.readyZipFile
        if (uri != null && file != null) {
            onSaveZipToUri(file, uri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export work history", style = MaterialTheme.typography.headlineMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Creates one ZIP containing a 3-sheet Excel workbook (Tasks, Comments, History) plus a PDF summary per task and uploaded PDFs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                EatDatePickerField(label = "From date (EAT) *", selectedEatMillis = startDate, onDateSelected = { startDate = it })
                EatDatePickerField(label = "To date (EAT) *", selectedEatMillis = endDate, onDateSelected = { endDate = it })

                Box {
                    OutlinedButton(
                        onClick = { statusExpanded = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Status: ${selectedStatus?.label ?: "All statuses"}")
                    }
                    DropdownMenu(expanded = statusExpanded, onDismissRequest = { statusExpanded = false }) {
                        DropdownMenuItem(text = { Text("All statuses") }, onClick = { selectedStatus = null; statusExpanded = false })
                        TaskStatus.entries.filter { it != TaskStatus.MODIFIED }.forEach { st ->
                            DropdownMenuItem(text = { Text(st.label) }, onClick = { selectedStatus = st; statusExpanded = false })
                        }
                    }
                }

                Box {
                    val name = activeStaff.firstOrNull { it.staffNumber == selectedAssignee }?.name ?: "Anyone"
                    OutlinedButton(
                        onClick = { assigneeExpanded = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("Assignee: $name")
                    }
                    DropdownMenu(expanded = assigneeExpanded, onDismissRequest = { assigneeExpanded = false }) {
                        DropdownMenuItem(text = { Text("Anyone") }, onClick = { selectedAssignee = null; assigneeExpanded = false })
                        activeStaff.forEach { sp ->
                            DropdownMenuItem(
                                text = { Text("${sp.name} (${sp.staffNumber})") },
                                onClick = { selectedAssignee = sp.staffNumber; assigneeExpanded = false },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = workOrderFilter,
                    onValueChange = { workOrderFilter = it },
                    label = { Text("Work order number (optional)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (exportState.isExporting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { exportState.progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("Building Excel workbook & PDFs… ${(exportState.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (!exportState.error.isNullOrBlank()) {
                    Surface(
                        color = SafetyCrimsonSoft,
                        contentColor = SafetyCrimsonOnSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(exportState.error, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(10.dp))
                    }
                }

                exportState.readyZipFile?.let { file ->
                    Surface(
                        color = SafetyAmberSoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EnergyTeal)
                                Text("ZIP ready: ${file.name}", style = MaterialTheme.typography.labelLarge)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { saveLauncher.launch(file.name) },
                                    colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Save")
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                file,
                                            )
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/zip"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(share, "Share Gemba export"))
                                        }
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onRunExport(
                        ExportFilters(
                            startDateMillis = startDate,
                            endDateMillis = endDate,
                            statusFilter = selectedStatus,
                            assigneeFilter = selectedAssignee,
                            workOrderFilter = workOrderFilter,
                        )
                    )
                },
                enabled = !exportState.isExporting,
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("export_download_zip_button"),
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (exportState.error != null) "Retry ZIP" else "Download ZIP")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Close")
            }
        },
    )
}

@Composable
fun ViewAsSwitcherDialog(
    currentViewAs: EffectiveRole,
    onSelect: (EffectiveRole) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("View as (Owner prototype)", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Preview role tabs and permissions. Remove or lock before production.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                EffectiveRole.entries.forEach { role ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .clickable {
                                onSelect(role)
                                onDismiss()
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = currentViewAs == role, onClick = {
                            onSelect(role)
                            onDismiss()
                        })
                        Text(role.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Close")
            }
        },
    )
}

@Composable
fun IssuedCodeDialog(
    issued: IssuedCodeResult,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(issued.purpose.label, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "Share this one-time code with ${issued.staffName} (${issued.staffNumber}) in person or by phone. It will not be shown again.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = issued.code.chunked(3).joinToString(" "),
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(vertical = 18.dp, horizontal = 12.dp),
                    )
                }
                Text(
                    "Expires at ${EatDateTime.formatDateTime(issued.expiresAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(issued.code))
                        copied = true
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (copied) "Copied!" else "Copy code")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Done")
            }
        },
    )
}

@Composable
fun ChangePinDialog(
    onDismiss: () -> Unit,
    onChangePin: (currentPin: String, newPin: String, onDone: (Boolean, String?) -> Unit) -> Unit,
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change PIN", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { currentPin = it.filter(Char::isDigit).take(4); error = null },
                    label = { Text("Current 4-digit PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it.filter(Char::isDigit).take(4); error = null },
                    label = { Text("New 4-digit PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it.filter(Char::isDigit).take(4); error = null },
                    label = { Text("Confirm new PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newPin != confirmPin) {
                        error = "New PINs do not match."
                        return@Button
                    }
                    onChangePin(currentPin, newPin) { ok, msg ->
                        if (ok) onDismiss() else error = msg
                    }
                },
                enabled = currentPin.length == 4 && newPin.length == 4 && confirmPin.length == 4,
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Update PIN")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

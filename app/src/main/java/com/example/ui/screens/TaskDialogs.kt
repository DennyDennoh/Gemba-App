package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.time.EatDateTime
import com.example.data.model.StaffWithRole
import com.example.ui.components.EatDatePickerField
import com.example.ui.theme.EnergyTeal
import com.example.ui.theme.KenGenSteel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SafetyCrimson

@Composable
fun AddTaskDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, description: String?, dueDateMillis: Long) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var dueDate by remember { mutableLongStateOf(EatDateTime.startOfDayEat(System.currentTimeMillis())) }
    val isPast = EatDateTime.isPastCalendarDay(dueDate)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add task", style = MaterialTheme.typography.headlineMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task title *") },
                    placeholder = { Text("e.g. Inspect Unit 3 cooling valve") },
                    modifier = Modifier.fillMaxWidth().testTag("add_task_title_input"),
                    maxLines = 3,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    placeholder = { Text("Add scope, location, safety notes, or extra details") },
                    modifier = Modifier.fillMaxWidth().testTag("add_task_description_input"),
                    minLines = 3,
                    maxLines = 6,
                )
                EatDatePickerField(
                    label = "Due date (EAT) *",
                    selectedEatMillis = dueDate,
                    onDateSelected = { dueDate = it },
                    supportingText = if (isPast) "Warning: This date is in the past. Past dates are allowed." else "Format: DD/MM/YYYY",
                    isWarning = isPast,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, description.trim().takeIf { it.isNotEmpty() }, dueDate) },
                enabled = title.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("add_task_save_button"),
            ) {
                Text("Save task")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun MarkCompleteDialog(
    requiresNewWo: Boolean,
    previousWo: String?,
    onDismiss: () -> Unit,
    onSubmit: (workOrderNumber: String) -> Unit,
) {
    var wo by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark complete", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (requiresNewWo && !previousWo.isNullOrBlank()) {
                        "This task was modified after WO $previousWo. Enter a new work order number to complete."
                    } else {
                        "Enter the work order number. Marking complete stops the overdue flag and alerts all supervisors."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = wo,
                    onValueChange = { wo = it },
                    label = { Text("Work order number *") },
                    placeholder = { Text("e.g. WO-2026-0412") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth().testTag("work_order_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(wo) },
                enabled = wo.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = EnergyTeal, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("mark_complete_confirm"),
            ) {
                Text("Mark complete")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun SuspendTaskDialog(
    onDismiss: () -> Unit,
    onSubmit: (reason: String) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Suspend task", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "A comment explaining why work is blocked is required. All supervisors will be alerted.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason / blocker *") },
                    modifier = Modifier.fillMaxWidth().testTag("suspend_reason_input"),
                    minLines = 2,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(reason) },
                enabled = reason.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = SafetyCrimson, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("suspend_confirm"),
            ) {
                Text("Suspend")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun AssignReassignDialog(
    activeStaff: List<StaffWithRole>,
    initialSelected: Set<String>,
    onDismiss: () -> Unit,
    onSubmit: (List<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(initialSelected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign / reassign staff", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (activeStaff.isEmpty()) {
                    Text("No active staff available.")
                } else {
                    activeStaff.forEach { sp ->
                        val checked = sp.staffNumber in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    selected = if (checked) selected - sp.staffNumber else selected + sp.staffNumber
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selected = if (isChecked) selected + sp.staffNumber else selected - sp.staffNumber
                                },
                            )
                            Column {
                                Text(sp.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    sp.staffNumber,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(selected.toList()) },
                enabled = selected.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("assign_confirm"),
            ) {
                Text("Save assignment")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun ModifyTaskDialog(
    activeStaff: List<StaffWithRole>,
    initialDueDateMillis: Long,
    initialAssignees: Set<String>,
    onDismiss: () -> Unit,
    onSubmit: (newDueDateMillis: Long, comment: String, reassignees: List<String>) -> Unit,
) {
    var dueDate by remember { mutableLongStateOf(initialDueDateMillis) }
    var comment by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(initialAssignees) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modify task", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EatDatePickerField(
                    label = "New due date (EAT) *",
                    selectedEatMillis = dueDate,
                    onDateSelected = { dueDate = it },
                )
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Comment (expected)") },
                    placeholder = { Text("Explain what needs rework...") },
                    modifier = Modifier.fillMaxWidth().testTag("modify_comment_input"),
                    minLines = 2,
                )
                Text("Optional reassignment:", style = MaterialTheme.typography.labelLarge)
                activeStaff.forEach { sp ->
                    val checked = sp.staffNumber in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                selected = if (checked) selected - sp.staffNumber else selected + sp.staffNumber
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { c ->
                                selected = if (c) selected + sp.staffNumber else selected - sp.staffNumber
                            },
                        )
                        Text("${sp.name} (${sp.staffNumber})", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(dueDate, comment, selected.toList()) },
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("modify_confirm"),
            ) {
                Text("Return to Open")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun EditTaskHeaderDialog(
    initialTitle: String,
    initialDescription: String?,
    initialDueMillis: Long,
    onDismiss: () -> Unit,
    onSubmit: (title: String, description: String?, dueDateMillis: Long) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var description by remember { mutableStateOf(initialDescription.orEmpty()) }
    var due by remember { mutableLongStateOf(initialDueMillis) }
    val isPast = EatDateTime.isPastCalendarDay(due)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit task", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task title *") },
                    modifier = Modifier.fillMaxWidth().testTag("edit_task_title_input"),
                    maxLines = 3,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    placeholder = { Text("Add scope, location, safety notes, or extra details") },
                    modifier = Modifier.fillMaxWidth().testTag("edit_task_description_input"),
                    minLines = 3,
                    maxLines = 6,
                )
                EatDatePickerField(
                    label = "Due date (EAT) *",
                    selectedEatMillis = due,
                    onDateSelected = { due = it },
                    supportingText = if (isPast) "Warning: Past date selected." else null,
                    isWarning = isPast,
                )
                Spacer(Modifier.heightIn(min = 0.dp))
                Text(
                    "All edits are recorded in History.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(title, description.trim(), due) },
                enabled = title.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = KenGenSteel, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("edit_task_save_button"),
            ) {
                Text("Save changes")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        },
    )
}

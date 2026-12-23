package com.example.data.remote

import com.example.data.local.AlertEntity
import com.example.data.local.StaffProfileEntity
import com.example.data.local.TaskAttachmentEntity
import com.example.data.local.TaskCommentEntity
import com.example.data.local.TaskEntity
import com.example.data.local.TaskHistoryEntity
import com.example.data.local.TaskPersonEntity
import com.example.data.local.UserRoleEntity
import com.example.data.model.CommentKind
import com.example.data.model.HistoryEventType
import com.example.data.model.StaffStatus
import com.example.data.model.TaskPersonRelation
import com.example.data.model.TaskStatus
import org.json.JSONObject

data class MappedSnapshot(
    val staffProfiles: List<StaffProfileEntity>,
    val userRoles: List<UserRoleEntity>,
    val tasks: List<TaskEntity>,
    val taskPeople: List<TaskPersonEntity>,
    val comments: List<TaskCommentEntity>,
    val attachments: List<TaskAttachmentEntity>,
    val history: List<TaskHistoryEntity>,
    val alerts: List<AlertEntity>,
    val staffIdByUpperNumber: Map<String, String>,
    val upperNumberByStaffId: Map<String, String>,
    val canonicalStaffNumberByUpper: Map<String, String>,
    val pendingPeriodIdByUpperNumber: Map<String, String>,
)

/**
 * Maps Supabase RLS snapshot payloads into Room cache entities.
 * Room is strictly an offline mirror — Supabase enforces access windows & RBAC.
 */
object SupabaseCacheMapper {
    fun normalizeKey(staffNumber: String): String = staffNumber.trim().uppercase()

    fun map(snapshot: SupabaseSnapshot, existingLocalAttachments: Map<String, String>): MappedSnapshot {
        val now = System.currentTimeMillis()
        val idToUpper = mutableMapOf<String, String>()
        val upperToId = mutableMapOf<String, String>()
        val upperToCanonical = mutableMapOf<String, String>()

        snapshot.staffDirectory.forEach { row ->
            val key = normalizeKey(row.staffNumber)
            idToUpper[row.id] = key
            upperToId[key] = row.id
            upperToCanonical[key] = row.staffNumber
        }

        val periodsByStaff = snapshot.accessPeriods.groupBy { it.staffId }
        val pendingPeriodByUpper = mutableMapOf<String, String>()

        val staffProfiles = snapshot.staffDirectory.map { row ->
            val key = normalizeKey(row.staffNumber)
            val periods = periodsByStaff[row.id].orEmpty().sortedByDescending { it.createdAtMillis }
            val active = periods.firstOrNull { it.status == "active" && it.endAtMillis == null }
            val pending = periods.firstOrNull { it.status == "pending" }
            val latest = active ?: pending ?: periods.firstOrNull()

            if (pending != null) {
                pendingPeriodByUpper[key] = pending.id
            }

            val status = when {
                active != null -> StaffStatus.ACTIVE
                pending != null -> StaffStatus.PENDING
                latest?.status == "declined" -> StaffStatus.DECLINED
                latest?.status == "removed" -> StaffStatus.REMOVED
                else -> StaffStatus.PENDING
            }

            StaffProfileEntity(
                staffNumber = key,
                internalIdentity = row.id,
                name = row.fullName,
                status = status.name,
                accessStartMillis = active?.startAtMillis ?: latest?.startAtMillis ?: row.createdAtMillis,
                accessEndMillis = active?.endAtMillis ?: latest?.endAtMillis,
                proposedBy = latest?.proposedBy?.let { idToUpper[it] },
                approvedOrDeclinedBy = latest?.approvedBy?.let { idToUpper[it] },
                createdAtMillis = row.createdAtMillis,
                updatedAtMillis = now,
            )
        }

        val rolesGrouped = snapshot.userRoles.groupBy { it.staffId }
        val userRoles = snapshot.staffDirectory.map { row ->
            val key = normalizeKey(row.staffNumber)
            val held = rolesGrouped[row.id].orEmpty().map { it.role }.toSet()
            UserRoleEntity(
                staffNumber = key,
                isOwner = "owner" in held,
                isAssistantManager = "assistant_manager" in held,
                isSupervisor = "supervisor" in held,
                updatedBy = key,
                updatedAtMillis = now,
            )
        }

        val assignmentsByTask = snapshot.assignments.groupBy { it.taskId }
        val workersByTask = snapshot.workers.groupBy { it.taskId }
        val completionsByTask = snapshot.completions.groupBy { it.taskId }
        val commentsByTask = snapshot.comments.groupBy { it.taskId }
        val historyByTask = snapshot.history.groupBy { it.taskId }

        val taskPeople = mutableListOf<TaskPersonEntity>()
        val tasks = snapshot.tasks.map { t ->
            val status = mapTaskStatus(t.status)
            val activeAssignments = assignmentsByTask[t.id].orEmpty().filter { it.active }
            activeAssignments.forEach { a ->
                val sn = idToUpper[a.staffId] ?: return@forEach
                taskPeople.add(
                    TaskPersonEntity(
                        taskId = t.id,
                        staffNumber = sn,
                        relation = TaskPersonRelation.ASSIGNED.name,
                        addedBy = idToUpper[a.assignedBy] ?: sn,
                        addedAtMillis = a.assignedAtMillis,
                    )
                )
            }
            workersByTask[t.id].orEmpty().forEach { w ->
                val sn = idToUpper[w.staffId] ?: return@forEach
                taskPeople.add(
                    TaskPersonEntity(
                        taskId = t.id,
                        staffNumber = sn,
                        relation = TaskPersonRelation.WORKING.name,
                        addedBy = sn,
                        addedAtMillis = w.pickedAtMillis,
                    )
                )
            }

            val latestComp = completionsByTask[t.id]
                .orEmpty()
                .filter { it.voidedAtMillis == null }
                .maxByOrNull { it.completedAtMillis }

            val taskHist = historyByTask[t.id].orEmpty()
            val acceptedHist = taskHist
                .filter { it.eventType == "status_changed" && detailsNewStatus(it.detailsJson) == "accepted" }
                .maxByOrNull { it.createdAtMillis }
            val resolvedHist = taskHist
                .filter { it.eventType == "status_changed" && detailsNewStatus(it.detailsJson) == "resolved" }
                .maxByOrNull { it.createdAtMillis }
            val openAfterModHist = taskHist
                .filter { it.eventType == "status_changed" && detailsNewStatus(it.detailsJson) == "open" }
                .maxByOrNull { it.createdAtMillis }

            val taskComments = commentsByTask[t.id].orEmpty()
            val suspendComment = if (status == TaskStatus.SUSPENDED) {
                taskComments.lastOrNull { it.body.startsWith("Suspended:") }?.body?.removePrefix("Suspended:")?.trim()
            } else null
            val modifyComment = taskComments.lastOrNull { it.body.startsWith("Modified") }?.body

            val lastUpdated = listOfNotNull(
                t.createdAtMillis,
                taskHist.maxOfOrNull { it.createdAtMillis },
                taskComments.maxOfOrNull { it.createdAtMillis },
                latestComp?.completedAtMillis,
            ).maxOrNull() ?: t.createdAtMillis

            val hadCompletionBeforeReopen = latestComp != null &&
                openAfterModHist != null &&
                openAfterModHist.createdAtMillis > latestComp.completedAtMillis &&
                status == TaskStatus.OPEN

            TaskEntity(
                id = t.id,
                title = t.title,
                description = t.description,
                status = status.name,
                dueDateMillis = t.dueDateMillis,
                createdBy = idToUpper[t.createdBy] ?: t.createdBy,
                createdAtMillis = t.createdAtMillis,
                assignedBy = activeAssignments.maxByOrNull { it.assignedAtMillis }?.assignedBy?.let { idToUpper[it] },
                latestWorkOrderNumber = latestComp?.workOrderNumber,
                completedBy = latestComp?.completedBy?.let { idToUpper[it] },
                completedAtMillis = latestComp?.completedAtMillis,
                acceptedBy = if (status == TaskStatus.ACCEPTED || status == TaskStatus.RESOLVED) {
                    acceptedHist?.actorId?.let { idToUpper[it] }
                } else null,
                acceptedAtMillis = if (status == TaskStatus.ACCEPTED || status == TaskStatus.RESOLVED) {
                    acceptedHist?.createdAtMillis
                } else null,
                resolvedBy = if (status == TaskStatus.RESOLVED) resolvedHist?.actorId?.let { idToUpper[it] } else null,
                resolvedAtMillis = if (status == TaskStatus.RESOLVED) resolvedHist?.createdAtMillis else null,
                suspendedReason = suspendComment,
                modifiedComment = if (status == TaskStatus.OPEN && hadCompletionBeforeReopen) modifyComment else null,
                modifiedBy = if (status == TaskStatus.OPEN && hadCompletionBeforeReopen) {
                    openAfterModHist.actorId?.let { idToUpper[it] }
                } else null,
                modifiedAtMillis = if (status == TaskStatus.OPEN && hadCompletionBeforeReopen) {
                    openAfterModHist.createdAtMillis
                } else null,
                requiresNewWorkOrder = hadCompletionBeforeReopen,
                updatedAtMillis = lastUpdated,
            )
        }

        val comments = snapshot.comments.map { c ->
            val kind = when {
                c.body.startsWith("Suspended:") -> CommentKind.SUSPEND
                c.body.startsWith("Modified") -> CommentKind.MODIFY
                else -> CommentKind.COMMENT
            }
            TaskCommentEntity(
                id = c.id,
                taskId = c.taskId,
                authorStaffNumber = idToUpper[c.authorId] ?: c.authorId,
                text = c.body,
                kind = kind.name,
                createdAtMillis = c.createdAtMillis,
                pendingSync = false,
            )
        }

        // Preserve any already-downloaded local file path; otherwise store storage_path with "supabase:" prefix
        val attachments = snapshot.attachments.map { a ->
            val existingLocal = existingLocalAttachments[a.id]
            TaskAttachmentEntity(
                id = a.id,
                taskId = a.taskId,
                commentId = a.commentId,
                fileName = a.fileName,
                mimeType = a.mimeType,
                sizeBytes = a.sizeBytes,
                localPath = existingLocal ?: "$REMOTE_PATH_PREFIX${a.storagePath}",
                uploadedBy = idToUpper[a.uploadedBy] ?: a.uploadedBy,
                uploadedAtMillis = a.createdAtMillis,
            )
        }

        val history = snapshot.history.map { h ->
            val (eventType, summary, wo) = mapHistoryEntry(h, idToUpper)
            TaskHistoryEntity(
                id = h.id,
                taskId = h.taskId,
                eventType = eventType.name,
                actorStaffNumber = h.actorId?.let { idToUpper[it] ?: it } ?: "SYSTEM",
                summary = summary,
                workOrderNumber = wo,
                createdAtMillis = h.createdAtMillis,
            )
        }

        val alerts = snapshot.alerts.map { a ->
            val recipient = idToUpper[a.recipientId] ?: a.recipientId
            AlertEntity(
                id = a.id,
                recipientStaffNumber = recipient,
                title = alertTitle(a.alertType),
                message = a.message,
                taskId = a.taskId,
                relatedStaffNumber = if (a.alertType.startsWith("staff")) "" else null,
                eventType = a.alertType.uppercase(),
                isRead = a.readAtMillis != null,
                createdAtMillis = a.createdAtMillis,
            )
        }

        return MappedSnapshot(
            staffProfiles = staffProfiles,
            userRoles = userRoles,
            tasks = tasks,
            taskPeople = taskPeople,
            comments = comments,
            attachments = attachments,
            history = history,
            alerts = alerts,
            staffIdByUpperNumber = upperToId,
            upperNumberByStaffId = idToUpper,
            canonicalStaffNumberByUpper = upperToCanonical,
            pendingPeriodIdByUpperNumber = pendingPeriodByUpper,
        )
    }

    const val REMOTE_PATH_PREFIX = "supabase://"

    private fun mapTaskStatus(raw: String): TaskStatus = when (raw.lowercase()) {
        "open" -> TaskStatus.OPEN
        "in_progress" -> TaskStatus.IN_PROGRESS
        "marked_complete" -> TaskStatus.MARKED_COMPLETE
        "accepted" -> TaskStatus.ACCEPTED
        "resolved" -> TaskStatus.RESOLVED
        "suspended" -> TaskStatus.SUSPENDED
        "modified" -> TaskStatus.MODIFIED
        else -> TaskStatus.OPEN
    }

    private fun detailsNewStatus(detailsJson: String): String? {
        return try {
            JSONObject(detailsJson).optJSONObject("new")?.optString("status")?.lowercase()
        } catch (_: Exception) {
            null
        }
    }

    private fun alertTitle(alertType: String): String = when (alertType.lowercase()) {
        "task_assigned" -> "Task assigned to you"
        "ready_for_accept" -> "Task ready to accept"
        "ready_for_resolve" -> "Task ready to resolve"
        "task_resolved" -> "Task resolved"
        "staff_proposal" -> "Staff addition proposed"
        "comment_posted" -> "New comment on task"
        "task_suspended" -> "Task suspended"
        "task_modified" -> "Task modified"
        else -> alertType.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    private fun mapHistoryEntry(
        h: RemoteTaskHistoryRow,
        idToUpper: Map<String, String>,
    ): Triple<HistoryEventType, String, String?> {
        val obj = try {
            JSONObject(h.detailsJson)
        } catch (_: Exception) {
            JSONObject()
        }
        val oldObj = obj.optJSONObject("old")
        val newObj = obj.optJSONObject("new")

        return when (h.eventType.lowercase()) {
            "task_created" -> Triple(
                HistoryEventType.CREATED,
                "Task created: \"${newObj?.optString("title").orEmpty()}\"",
                null,
            )
            "status_changed" -> {
                val from = oldObj?.optString("status").orEmpty().replace("_", " ")
                val to = newObj?.optString("status").orEmpty().lowercase()
                val evt = when (to) {
                    "marked_complete" -> HistoryEventType.MARKED_COMPLETE
                    "accepted" -> HistoryEventType.ACCEPTED
                    "resolved" -> HistoryEventType.RESOLVED
                    "suspended" -> HistoryEventType.SUSPENDED
                    "modified" -> HistoryEventType.MODIFIED
                    "open" -> HistoryEventType.MODIFIED
                    else -> HistoryEventType.PICKED_UP
                }
                Triple(evt, "Status: $from → ${to.replace("_", " ")}", null)
            }
            "title_changed" -> Triple(
                HistoryEventType.TITLE_EDITED,
                "Title changed to \"${newObj?.optString("title").orEmpty()}\"",
                null,
            )
            "description_changed" -> {
                val updated = newObj?.takeUnless { it.isNull("description") }
                    ?.optString("description")
                    ?.takeIf { it.isNotBlank() && it != "null" }
                Triple(
                    HistoryEventType.MODIFIED,
                    if (updated != null) "Description updated" else "Description cleared",
                    null,
                )
            }
            "due_date_changed" -> Triple(
                HistoryEventType.DUE_DATE_EDITED,
                "Due date changed from ${oldObj?.optString("due_date").orEmpty()} to ${newObj?.optString("due_date").orEmpty()}",
                null,
            )
            "worker_picked_up" -> {
                val who = idToUpper[obj.optString("staff_id")] ?: "Staff"
                Triple(HistoryEventType.PICKED_UP, "$who picked up the task", null)
            }
            "task_assigned" -> {
                val who = idToUpper[obj.optString("assignee_id")] ?: "Staff"
                Triple(HistoryEventType.ASSIGNED, "Assigned to $who", null)
            }
            "task_reopened" -> Triple(HistoryEventType.REOPENED, "Task reopened", null)
            "completion_voided" -> Triple(
                HistoryEventType.MODIFIED,
                "Completion voided${obj.optString("reason").takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}",
                null,
            )
            else -> Triple(HistoryEventType.COMMENTED, h.eventType.replace("_", " "), null)
        }
    }
}

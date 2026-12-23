package com.example.data.model

enum class StaffStatus(val label: String) {
    ACTIVE("Active"),
    PENDING("Pending"),
    REMOVED("Removed"),
    DECLINED("Declined");

    companion object {
        fun fromRaw(raw: String): StaffStatus = entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class EffectiveRole(val label: String) {
    OWNER("Owner"),
    ASSISTANT_MANAGER("Assistant Manager"),
    SUPERVISOR("Supervisor"),
    STAFF("Staff");

    val canManageRoles: Boolean get() = this == OWNER || this == ASSISTANT_MANAGER
    val canResolve: Boolean get() = this == OWNER || this == ASSISTANT_MANAGER
    val canAccept: Boolean get() = this == SUPERVISOR
    val canManageStaffDirectly: Boolean get() = this == OWNER || this == ASSISTANT_MANAGER || this == SUPERVISOR
    val canApproveProposals: Boolean get() = this == SUPERVISOR
    val canIssueCodes: Boolean get() = this == OWNER || this == ASSISTANT_MANAGER || this == SUPERVISOR
    val canAssign: Boolean get() = this == SUPERVISOR
    val canExport: Boolean get() = true
}

enum class TaskStatus(val label: String) {
    OPEN("Open"),
    IN_PROGRESS("In progress"),
    SUSPENDED("Suspended"),
    MARKED_COMPLETE("Marked complete"),
    ACCEPTED("Accepted"),
    MODIFIED("Modified"),
    RESOLVED("Resolved");

    val stopsOverdue: Boolean
        get() = this == MARKED_COMPLETE || this == ACCEPTED || this == RESOLVED

    companion object {
        fun fromRaw(raw: String): TaskStatus = entries.firstOrNull { it.name == raw } ?: OPEN
    }
}

enum class BoardTab(val label: String) {
    ALL("All"),
    ASSIGNED_TO_ME("Assigned to me"),
    I_WORKED_ON("I worked on"),
    TO_ACCEPT("To accept"),
    ASSIGNED_BY_ME("Assigned by me"),
    TO_RESOLVE("To resolve"),
    RESOLVED("Resolved");

    companion object {
        fun tabsFor(role: EffectiveRole): List<BoardTab> = when (role) {
            EffectiveRole.STAFF -> listOf(ALL, ASSIGNED_TO_ME, I_WORKED_ON)
            EffectiveRole.SUPERVISOR -> listOf(ALL, TO_ACCEPT, ASSIGNED_BY_ME, ASSIGNED_TO_ME)
            EffectiveRole.ASSISTANT_MANAGER, EffectiveRole.OWNER -> listOf(ALL, TO_RESOLVE, RESOLVED)
        }
    }
}

enum class TaskPersonRelation {
    ASSIGNED,
    WORKING,
    CONTRIBUTOR,
}

enum class CodePurpose(val label: String) {
    ACTIVATE("Activation code"),
    RESET_PIN("PIN reset code"),
}

enum class CommentKind {
    COMMENT,
    SUSPEND,
    MODIFY,
    COMPLETE,
    SYSTEM,
}

enum class HistoryEventType(val label: String) {
    CREATED("Created"),
    TITLE_EDITED("Title edited"),
    DUE_DATE_EDITED("Due date edited"),
    PICKED_UP("Picked up"),
    ASSIGNED("Assigned"),
    REASSIGNED("Reassigned"),
    COMMENTED("Comment added"),
    ATTACHMENT_ADDED("Attachment added"),
    SUSPENDED("Suspended"),
    MARKED_COMPLETE("Marked complete"),
    ACCEPTED("Accepted"),
    MODIFIED("Modified"),
    RESOLVED("Resolved"),
    REOPENED("Reopened"),
    EXPORT("Work history exported");

    companion object {
        fun fromRaw(raw: String): HistoryEventType = entries.firstOrNull { it.name == raw } ?: COMMENTED
    }
}

enum class OfflineQueueStatus {
    PENDING,
    CONFLICT,
    FAILED,
    SYNCED,
}

data class StaffWithRole(
    val staffNumber: String,
    val name: String,
    val internalIdentity: String,
    val status: StaffStatus,
    val accessStartMillis: Long,
    val accessEndMillis: Long?,
    val proposedBy: String?,
    val approvedOrDeclinedBy: String?,
    val isOwner: Boolean,
    val isAssistantManager: Boolean,
    val isSupervisor: Boolean,
    val isActivated: Boolean,
    val isLocked: Boolean,
    val failedAttempts: Int,
) {
    val highestRole: EffectiveRole
        get() = when {
            isOwner -> EffectiveRole.OWNER
            isAssistantManager -> EffectiveRole.ASSISTANT_MANAGER
            isSupervisor -> EffectiveRole.SUPERVISOR
            else -> EffectiveRole.STAFF
        }
}

data class TaskSummary(
    val id: String,
    val title: String,
    val description: String? = null,
    val status: TaskStatus,
    val dueDateMillis: Long,
    val createdBy: String,
    val createdByName: String,
    val createdAtMillis: Long,
    val assignedBy: String?,
    val assignees: List<Pair<String, String>>, // staffNumber to name
    val workers: List<Pair<String, String>>,
    val contributors: List<Pair<String, String>>,
    val completedBy: String?,
    val completedByName: String?,
    val completedAtMillis: Long?,
    val acceptedBy: String?,
    val acceptedByName: String?,
    val acceptedAtMillis: Long?,
    val resolvedBy: String?,
    val resolvedByName: String?,
    val resolvedAtMillis: Long?,
    val latestWorkOrderNumber: String?,
    val suspendedReason: String?,
    val modifiedComment: String?,
    val modifiedBy: String?,
    val modifiedByName: String?,
    val requiresNewWorkOrder: Boolean,
    val pendingQueueCount: Int = 0,
    val isOverdue: Boolean = false,
)

data class ExportFilters(
    val startDateMillis: Long,
    val endDateMillis: Long,
    val statusFilter: TaskStatus? = null,
    val assigneeFilter: String? = null,
    val workOrderFilter: String = "",
)

data class IssuedCodeResult(
    val staffNumber: String,
    val staffName: String,
    val code: String,
    val purpose: CodePurpose,
    val expiresAtMillis: Long,
)

sealed interface BackendResult<out T> {
    data class Success<T>(
        val data: T,
        val queuedOffline: Boolean = false,
        val notice: String? = null,
        val refreshError: String? = null,
    ) : BackendResult<T>
    data class Error(
        val message: String,
        val duplicateStaffNumber: String? = null,
        val isConflict: Boolean = false,
        val isUnauthorized: Boolean = false,
    ) : BackendResult<Nothing>
}

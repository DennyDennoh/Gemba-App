package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "staff_profiles")
data class StaffProfileEntity(
    @PrimaryKey val staffNumber: String,
    val internalIdentity: String,
    val name: String,
    val status: String, // ACTIVE, PENDING, REMOVED, DECLINED
    val accessStartMillis: Long,
    val accessEndMillis: Long? = null,
    val proposedBy: String? = null,
    val approvedOrDeclinedBy: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** Roles stored in a separate table from staff profiles per spec requirement. */
@Entity(tableName = "user_roles")
data class UserRoleEntity(
    @PrimaryKey val staffNumber: String,
    val isOwner: Boolean = false,
    val isAssistantManager: Boolean = false,
    val isSupervisor: Boolean = false,
    val updatedBy: String,
    val updatedAtMillis: Long,
)

/** Server-style credential store with salted PBKDF2 hash and 5-attempt lockout. */
@Entity(tableName = "auth_credentials")
data class AuthCredentialEntity(
    @PrimaryKey val staffNumber: String,
    val pinHash: String = "",
    val pinSalt: String = "",
    val failedAttempts: Int = 0,
    val isLocked: Boolean = false,
    val isActivated: Boolean = false,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "one_time_codes",
    indices = [Index("staffNumber")],
)
data class OneTimeCodeEntity(
    @PrimaryKey val id: String,
    val staffNumber: String,
    val purpose: String, // ACTIVATE, RESET_PIN
    val codeHash: String,
    val codeSalt: String,
    val issuedBy: String,
    val issuedAtMillis: Long,
    val expiresAtMillis: Long,
    val usedAtMillis: Long? = null,
)

@Entity(
    tableName = "tasks",
    indices = [Index("createdAtMillis"), Index("status")],
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String? = null,
    val status: String,
    val dueDateMillis: Long,
    val createdBy: String,
    val createdAtMillis: Long,
    val assignedBy: String? = null,
    val latestWorkOrderNumber: String? = null,
    val completedBy: String? = null,
    val completedAtMillis: Long? = null,
    val acceptedBy: String? = null,
    val acceptedAtMillis: Long? = null,
    val resolvedBy: String? = null,
    val resolvedAtMillis: Long? = null,
    val suspendedReason: String? = null,
    val modifiedComment: String? = null,
    val modifiedBy: String? = null,
    val modifiedAtMillis: Long? = null,
    val requiresNewWorkOrder: Boolean = false,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "task_people",
    primaryKeys = ["taskId", "staffNumber", "relation"],
    indices = [Index("taskId"), Index("staffNumber")],
)
data class TaskPersonEntity(
    val taskId: String,
    val staffNumber: String,
    val relation: String, // ASSIGNED, WORKING, CONTRIBUTOR
    val addedBy: String,
    val addedAtMillis: Long,
)

@Entity(
    tableName = "task_comments",
    indices = [Index("taskId")],
)
data class TaskCommentEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val authorStaffNumber: String,
    val text: String,
    val kind: String = "COMMENT",
    val createdAtMillis: Long,
    val pendingSync: Boolean = false,
)

@Entity(
    tableName = "task_attachments",
    indices = [Index("taskId"), Index("commentId")],
)
data class TaskAttachmentEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val commentId: String? = null,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String,
    val uploadedBy: String,
    val uploadedAtMillis: Long,
)

@Entity(
    tableName = "task_history",
    indices = [Index("taskId"), Index("createdAtMillis")],
)
data class TaskHistoryEntity(
    @PrimaryKey val id: String,
    val taskId: String? = null,
    val eventType: String,
    val actorStaffNumber: String,
    val summary: String,
    val workOrderNumber: String? = null,
    val createdAtMillis: Long,
)

@Entity(
    tableName = "alerts",
    indices = [Index("recipientStaffNumber"), Index("createdAtMillis")],
)
data class AlertEntity(
    @PrimaryKey val id: String,
    val recipientStaffNumber: String,
    val title: String,
    val message: String,
    val taskId: String? = null,
    val relatedStaffNumber: String? = null,
    val eventType: String,
    val isRead: Boolean = false,
    val createdAtMillis: Long,
)

@Entity(tableName = "offline_queue")
data class OfflineActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val actionType: String,
    val actorStaffNumber: String,
    val taskId: String? = null,
    val payloadJson: String,
    val status: String = "PENDING", // PENDING, CONFLICT, FAILED, SYNCED
    val statusMessage: String? = null,
    val createdAtMillis: Long,
)

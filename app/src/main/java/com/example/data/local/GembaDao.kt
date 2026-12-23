package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GembaDao {
    // --- Staff profiles ---
    @Query("SELECT * FROM staff_profiles ORDER BY name ASC")
    fun observeAllStaff(): Flow<List<StaffProfileEntity>>

    @Query("SELECT * FROM staff_profiles ORDER BY name ASC")
    suspend fun getAllStaff(): List<StaffProfileEntity>

    @Query("SELECT * FROM staff_profiles WHERE staffNumber = :staffNumber LIMIT 1")
    suspend fun getStaff(staffNumber: String): StaffProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStaff(staff: StaffProfileEntity)

    // --- Roles (separate table) ---
    @Query("SELECT * FROM user_roles")
    fun observeAllRoles(): Flow<List<UserRoleEntity>>

    @Query("SELECT * FROM user_roles")
    suspend fun getAllRoles(): List<UserRoleEntity>

    @Query("SELECT * FROM user_roles WHERE staffNumber = :staffNumber LIMIT 1")
    suspend fun getRole(staffNumber: String): UserRoleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRole(role: UserRoleEntity)

    // --- Auth credentials ---
    @Query("SELECT * FROM auth_credentials")
    fun observeAllCredentials(): Flow<List<AuthCredentialEntity>>

    @Query("SELECT * FROM auth_credentials WHERE staffNumber = :staffNumber LIMIT 1")
    suspend fun getCredential(staffNumber: String): AuthCredentialEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCredential(credential: AuthCredentialEntity)

    // --- One-time codes ---
    @Query(
        "SELECT * FROM one_time_codes WHERE staffNumber = :staffNumber AND purpose = :purpose " +
            "AND usedAtMillis IS NULL ORDER BY issuedAtMillis DESC"
    )
    suspend fun getUnusedCodesFor(staffNumber: String, purpose: String): List<OneTimeCodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCode(code: OneTimeCodeEntity)

    @Query("UPDATE one_time_codes SET usedAtMillis = :usedAt WHERE id = :id")
    suspend fun markCodeUsed(id: String, usedAt: Long)

    @Query(
        "UPDATE one_time_codes SET usedAtMillis = :now WHERE staffNumber = :staffNumber " +
            "AND purpose = :purpose AND usedAtMillis IS NULL"
    )
    suspend fun invalidateExistingCodes(staffNumber: String, purpose: String, now: Long)

    // --- Tasks ---
    @Query("SELECT * FROM tasks ORDER BY updatedAtMillis DESC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY createdAtMillis DESC")
    suspend fun getAllTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTask(taskId: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    fun observeTask(taskId: String): Flow<TaskEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    // --- Task people ---
    @Query("SELECT * FROM task_people")
    fun observeAllTaskPeople(): Flow<List<TaskPersonEntity>>

    @Query("SELECT * FROM task_people WHERE taskId = :taskId")
    fun observeTaskPeople(taskId: String): Flow<List<TaskPersonEntity>>

    @Query("SELECT * FROM task_people WHERE taskId = :taskId")
    suspend fun getTaskPeople(taskId: String): List<TaskPersonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaskPerson(person: TaskPersonEntity)

    @Query("DELETE FROM task_people WHERE taskId = :taskId AND relation = :relation")
    suspend fun clearTaskPeopleByRelation(taskId: String, relation: String)

    // --- Comments ---
    @Query("SELECT * FROM task_comments WHERE taskId = :taskId ORDER BY createdAtMillis ASC")
    fun observeComments(taskId: String): Flow<List<TaskCommentEntity>>

    @Query("SELECT * FROM task_comments WHERE taskId = :taskId ORDER BY createdAtMillis ASC")
    suspend fun getComments(taskId: String): List<TaskCommentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertComment(comment: TaskCommentEntity)

    // --- Attachments ---
    @Query("SELECT * FROM task_attachments WHERE taskId = :taskId ORDER BY uploadedAtMillis DESC")
    fun observeAttachments(taskId: String): Flow<List<TaskAttachmentEntity>>

    @Query("SELECT * FROM task_attachments WHERE taskId = :taskId ORDER BY uploadedAtMillis DESC")
    suspend fun getAttachments(taskId: String): List<TaskAttachmentEntity>

    @Query("SELECT COUNT(*) FROM task_attachments WHERE taskId = :taskId")
    suspend fun countAttachments(taskId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachment(attachment: TaskAttachmentEntity)

    // --- History ---
    @Query("SELECT * FROM task_history WHERE taskId = :taskId ORDER BY createdAtMillis DESC")
    fun observeHistory(taskId: String): Flow<List<TaskHistoryEntity>>

    @Query("SELECT * FROM task_history WHERE taskId = :taskId ORDER BY createdAtMillis ASC")
    suspend fun getHistoryAsc(taskId: String): List<TaskHistoryEntity>

    @Query("SELECT * FROM task_history ORDER BY createdAtMillis DESC")
    fun observeAllHistory(): Flow<List<TaskHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: TaskHistoryEntity)

    // --- Alerts ---
    @Query(
        "SELECT * FROM alerts WHERE recipientStaffNumber = :staffNumber ORDER BY createdAtMillis DESC"
    )
    fun observeAlertsFor(staffNumber: String): Flow<List<AlertEntity>>

    @Query(
        "SELECT COUNT(*) FROM alerts WHERE recipientStaffNumber = :staffNumber AND isRead = 0"
    )
    fun observeUnreadAlertCount(staffNumber: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlert(alert: AlertEntity)

    @Query("UPDATE alerts SET isRead = 1 WHERE id = :alertId")
    suspend fun markAlertRead(alertId: String)

    @Query("UPDATE alerts SET isRead = 1 WHERE recipientStaffNumber = :staffNumber")
    suspend fun markAllAlertsRead(staffNumber: String)

    // --- Offline queue ---
    @Query("SELECT * FROM offline_queue WHERE status IN ('PENDING', 'CONFLICT', 'FAILED') ORDER BY id ASC")
    fun observeActiveQueue(): Flow<List<OfflineActionEntity>>

    @Query("SELECT * FROM offline_queue WHERE status = 'PENDING' ORDER BY id ASC")
    suspend fun getPendingQueue(): List<OfflineActionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun enqueueAction(action: OfflineActionEntity): Long

    @Update
    suspend fun updateQueueAction(action: OfflineActionEntity)

    @Query("DELETE FROM offline_queue WHERE id = :id")
    suspend fun deleteQueueAction(id: Long)

    @Query("DELETE FROM offline_queue WHERE status IN ('CONFLICT', 'FAILED', 'SYNCED')")
    suspend fun clearResolvedQueueNotices()

    // --- Offline cache replacement helpers (never clears offline_queue) ---
    @Query("DELETE FROM staff_profiles")
    suspend fun clearStaffProfiles()

    @Query("DELETE FROM user_roles")
    suspend fun clearUserRoles()

    @Query("DELETE FROM auth_credentials")
    suspend fun clearAuthCredentials()

    @Query("DELETE FROM one_time_codes")
    suspend fun clearOneTimeCodes()

    @Query("DELETE FROM tasks")
    suspend fun clearTasks()

    @Query("DELETE FROM task_people")
    suspend fun clearTaskPeople()

    @Query("DELETE FROM task_comments WHERE pendingSync = 0")
    suspend fun clearSyncedComments()

    @Query("DELETE FROM task_attachments")
    suspend fun clearTaskAttachments()

    @Query("DELETE FROM task_history")
    suspend fun clearTaskHistory()

    @Query("DELETE FROM alerts")
    suspend fun clearAlerts()

    @Query("SELECT * FROM task_comments WHERE pendingSync = 1")
    suspend fun getPendingComments(): List<TaskCommentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllStaff(items: List<StaffProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllRoles(items: List<UserRoleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllTasks(items: List<TaskEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllTaskPeople(items: List<TaskPersonEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllComments(items: List<TaskCommentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllAttachments(items: List<TaskAttachmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllHistory(items: List<TaskHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllAlerts(items: List<AlertEntity>)

    @Query("DELETE FROM task_comments WHERE id = :id")
    suspend fun deleteCommentById(id: String)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteTaskById(id: String)

    @Transaction
    suspend fun replaceCacheSnapshot(
        staffProfiles: List<StaffProfileEntity>,
        userRoles: List<UserRoleEntity>,
        tasks: List<TaskEntity>,
        taskPeople: List<TaskPersonEntity>,
        comments: List<TaskCommentEntity>,
        attachments: List<TaskAttachmentEntity>,
        history: List<TaskHistoryEntity>,
        alerts: List<AlertEntity>,
    ) {
        val pendingComments = getPendingComments()

        clearAlerts()
        clearTaskHistory()
        clearTaskAttachments()
        clearSyncedComments()
        clearTaskPeople()
        clearTasks()
        clearUserRoles()
        clearStaffProfiles()

        upsertAllStaff(staffProfiles)
        upsertAllRoles(userRoles)
        upsertAllTasks(tasks)
        upsertAllTaskPeople(taskPeople)
        upsertAllComments(comments)
        if (pendingComments.isNotEmpty()) {
            upsertAllComments(pendingComments)
        }
        upsertAllAttachments(attachments)
        upsertAllHistory(history)
        upsertAllAlerts(alerts)
    }
}

package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.core.export.ExportTaskBundle
import com.example.core.export.GembaExportBuilder
import com.example.core.files.GembaAttachmentHelper
import com.example.core.time.EatDateTime
import com.example.data.local.AlertEntity
import com.example.data.local.GembaDao
import com.example.data.local.OfflineActionEntity
import com.example.data.local.StaffProfileEntity
import com.example.data.local.TaskAttachmentEntity
import com.example.data.local.TaskCommentEntity
import com.example.data.local.TaskEntity
import com.example.data.local.TaskHistoryEntity
import com.example.data.local.TaskPersonEntity
import com.example.data.model.BackendResult
import com.example.data.model.CodePurpose
import com.example.data.model.CommentKind
import com.example.data.model.EffectiveRole
import com.example.data.model.ExportFilters
import com.example.data.model.IssuedCodeResult
import com.example.data.model.OfflineQueueStatus
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.data.model.TaskPersonRelation
import com.example.data.model.TaskStatus
import com.example.data.model.TaskSummary
import com.example.data.remote.RemoteStaffSession
import com.example.data.remote.SupabaseApi
import com.example.data.remote.SupabaseCacheMapper
import com.example.data.remote.SupabaseResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Supabase-backed repository where Room serves strictly as an offline cache.
 *
 * - Auth (sign-in, activation, reset, refresh) runs exclusively through `gemba-auth`.
 * - Staff, roles, tasks, comments, attachments, history, alerts, and export logs run
 *   through Supabase PostgREST + RPC functions under Row Level Security.
 * - No hardcoded activation codes exist anywhere in this class.
 */
class GembaRepository(
    private val context: Context,
    private val dao: GembaDao,
    private val supabase: SupabaseApi,
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private val syncMutex = Mutex()

    @Volatile private var activeAuthToken: String? = null
    @Volatile private var activeStaffId: String? = null
    @Volatile private var staffIdByUpper: Map<String, String> = emptyMap()
    @Volatile private var canonicalByUpper: Map<String, String> = emptyMap()
    @Volatile private var pendingPeriodIdByUpper: Map<String, String> = emptyMap()
    @Volatile var lastSyncCompletedAtMillis: Long = 0L
        private set

    companion object {
        const val OWNER_STAFF_NUMBER = "KGN71590"
    }

    fun isBackendConfigured(): Boolean = supabase.isConfigured

    fun setSessionContext(token: String?, staffId: String?) {
        activeAuthToken = token
        activeStaffId = staffId
    }

    suspend fun clearCache() {
        syncMutex.withLock {
            dao.clearAlerts()
            dao.clearTaskHistory()
            dao.clearTaskAttachments()
            dao.clearSyncedComments()
            dao.clearTaskPeople()
            dao.clearTasks()
            dao.clearUserRoles()
            dao.clearStaffProfiles()
            dao.clearAuthCredentials()
            dao.clearOneTimeCodes()
            staffIdByUpper = emptyMap()
            canonicalByUpper = emptyMap()
            pendingPeriodIdByUpper = emptyMap()
        }
    }

    /**
     * Pulls the RLS-scoped snapshot from Supabase and refreshes the local Room cache.
     * Preserves any queued offline actions and unsent local comments.
     */
    suspend fun syncFromSupabase(token: String? = activeAuthToken): BackendResult<Unit> {
        val jwt = token?.takeIf { it.isNotBlank() }
            ?: return BackendResult.Error("Sign in to sync with the server.")
        if (!supabase.isConfigured) {
            return BackendResult.Error("Supabase is not configured in this build.")
        }

        return syncMutex.withLock {
            when (val res = supabase.fetchSnapshot(jwt)) {
                is SupabaseResult.Failure -> BackendResult.Error(
                    res.message,
                    isConflict = res.isConflict,
                    isUnauthorized = res.isUnauthorized,
                )
                is SupabaseResult.Success -> {
                    val existingLocalAttachments = dao.getAllTasks()
                        .flatMap { dao.getAttachments(it.id) }
                        .filter { !it.localPath.startsWith(SupabaseCacheMapper.REMOTE_PATH_PREFIX) && File(it.localPath).exists() }
                        .associate { it.id to it.localPath }

                    val mapped = SupabaseCacheMapper.map(res.data, existingLocalAttachments)
                    staffIdByUpper = mapped.staffIdByUpperNumber
                    canonicalByUpper = mapped.canonicalStaffNumberByUpper
                    pendingPeriodIdByUpper = mapped.pendingPeriodIdByUpperNumber

                    dao.replaceCacheSnapshot(
                        staffProfiles = mapped.staffProfiles,
                        userRoles = mapped.userRoles,
                        tasks = mapped.tasks,
                        taskPeople = mapped.taskPeople,
                        comments = mapped.comments,
                        attachments = mapped.attachments,
                        history = mapped.history,
                        alerts = mapped.alerts,
                    )
                    lastSyncCompletedAtMillis = System.currentTimeMillis()

                    BackendResult.Success(Unit)
                }
            }
        }
    }

    private suspend fun syncAfterWrite(token: String): String? = when (val res = syncFromSupabase(token)) {
        is BackendResult.Success -> null
        is BackendResult.Error -> "Saved, but refresh failed: ${res.message}"
    }

    // --- Reactive Observations (from Room offline cache) ---

    fun observeAllStaffWithRoles(): Flow<List<StaffWithRole>> = combine(
        dao.observeAllStaff(),
        dao.observeAllRoles(),
        dao.observeAllCredentials(),
    ) { profiles, roles, creds ->
        val roleMap = roles.associateBy { it.staffNumber }
        val credMap = creds.associateBy { it.staffNumber }
        profiles.map { p ->
            val r = roleMap[p.staffNumber]
            val c = credMap[p.staffNumber]
            StaffWithRole(
                staffNumber = p.staffNumber,
                name = p.name,
                internalIdentity = p.internalIdentity,
                status = StaffStatus.fromRaw(p.status),
                accessStartMillis = p.accessStartMillis,
                accessEndMillis = p.accessEndMillis,
                proposedBy = p.proposedBy,
                approvedOrDeclinedBy = p.approvedOrDeclinedBy,
                isOwner = r?.isOwner == true,
                isAssistantManager = r?.isAssistantManager == true,
                isSupervisor = r?.isSupervisor == true,
                isActivated = c?.isActivated ?: (p.status == StaffStatus.ACTIVE.name),
                isLocked = c?.isLocked == true,
                failedAttempts = c?.failedAttempts ?: 0,
            )
        }
    }

    fun observeVisibleTasks(viewerStaffNumber: String): Flow<List<TaskSummary>> = combine(
        dao.observeAllTasks(),
        dao.observeAllTaskPeople(),
        dao.observeAllStaff(),
        dao.observeActiveQueue(),
    ) { tasks, people, staffList, queue ->
        val viewer = staffList.firstOrNull { it.staffNumber == viewerStaffNumber } ?: return@combine emptyList()
        if (viewer.status != StaffStatus.ACTIVE.name) return@combine emptyList()
        val names = staffList.associate { it.staffNumber to it.name }
        val peopleByTask = people.groupBy { it.taskId }
        val pendingByTask = queue.filter { it.status == OfflineQueueStatus.PENDING.name && it.taskId != null }
            .groupingBy { it.taskId!! }
            .eachCount()
        val now = System.currentTimeMillis()

        tasks
            .filter { isTaskInAccessWindow(viewer, it) }
            .map { task ->
                toTaskSummary(task, peopleByTask[task.id].orEmpty(), names, pendingByTask[task.id] ?: 0, now)
            }
    }

    fun observeTaskDetail(viewerStaffNumber: String, taskId: String): Flow<TaskSummary?> = combine(
        dao.observeTask(taskId),
        dao.observeTaskPeople(taskId),
        dao.observeAllStaff(),
        dao.observeActiveQueue(),
    ) { task, people, staffList, queue ->
        val t = task ?: return@combine null
        val viewer = staffList.firstOrNull { it.staffNumber == viewerStaffNumber } ?: return@combine null
        if (viewer.status != StaffStatus.ACTIVE.name || !isTaskInAccessWindow(viewer, t)) {
            return@combine null
        }
        val names = staffList.associate { it.staffNumber to it.name }
        val pending = queue.count { it.status == OfflineQueueStatus.PENDING.name && it.taskId == taskId }
        toTaskSummary(t, people, names, pending, System.currentTimeMillis())
    }

    fun observeComments(taskId: String): Flow<List<TaskCommentEntity>> = dao.observeComments(taskId)
    fun observeAttachments(taskId: String): Flow<List<TaskAttachmentEntity>> = dao.observeAttachments(taskId)
    fun observeHistory(taskId: String): Flow<List<TaskHistoryEntity>> = dao.observeHistory(taskId)
    fun observeAlerts(staffNumber: String): Flow<List<AlertEntity>> = dao.observeAlertsFor(staffNumber)
    fun observeUnreadAlertCount(staffNumber: String): Flow<Int> = dao.observeUnreadAlertCount(staffNumber)
    fun observeActiveQueue(): Flow<List<OfflineActionEntity>> = dao.observeActiveQueue()

    private fun isTaskInAccessWindow(staff: StaffProfileEntity, task: TaskEntity): Boolean {
        val afterStart = task.createdAtMillis >= staff.accessStartMillis
        val beforeEnd = staff.accessEndMillis == null || task.createdAtMillis <= staff.accessEndMillis
        return afterStart && beforeEnd
    }

    private fun toTaskSummary(
        task: TaskEntity,
        people: List<TaskPersonEntity>,
        names: Map<String, String>,
        pendingCount: Int,
        nowMillis: Long,
    ): TaskSummary {
        val status = TaskStatus.fromRaw(task.status)
        fun pair(sn: String) = sn to (names[sn] ?: sn)
        return TaskSummary(
            id = task.id,
            title = task.title,
            description = task.description,
            status = status,
            dueDateMillis = task.dueDateMillis,
            createdBy = task.createdBy,
            createdByName = names[task.createdBy] ?: task.createdBy,
            createdAtMillis = task.createdAtMillis,
            assignedBy = task.assignedBy,
            assignees = people.filter { it.relation == TaskPersonRelation.ASSIGNED.name }.map { pair(it.staffNumber) },
            workers = people.filter { it.relation == TaskPersonRelation.WORKING.name }.map { pair(it.staffNumber) },
            contributors = people.filter { it.relation == TaskPersonRelation.CONTRIBUTOR.name }.map { pair(it.staffNumber) },
            completedBy = task.completedBy,
            completedByName = task.completedBy?.let { names[it] ?: it },
            completedAtMillis = task.completedAtMillis,
            acceptedBy = task.acceptedBy,
            acceptedByName = task.acceptedBy?.let { names[it] ?: it },
            acceptedAtMillis = task.acceptedAtMillis,
            resolvedBy = task.resolvedBy,
            resolvedByName = task.resolvedBy?.let { names[it] ?: it },
            resolvedAtMillis = task.resolvedAtMillis,
            latestWorkOrderNumber = task.latestWorkOrderNumber,
            suspendedReason = task.suspendedReason,
            modifiedComment = task.modifiedComment,
            modifiedBy = task.modifiedBy,
            modifiedByName = task.modifiedBy?.let { names[it] ?: it },
            requiresNewWorkOrder = task.requiresNewWorkOrder,
            pendingQueueCount = pendingCount,
            isOverdue = !status.stopsOverdue && EatDateTime.isPastDue(task.dueDateMillis, nowMillis),
        )
    }

    // --- Authentication (gemba-auth Edge Function) ---

    suspend fun signIn(
        rawStaffNumber: String,
        pin: String,
        isOnline: Boolean,
    ): BackendResult<RemoteStaffSession> {
        if (!isOnline) {
            return BackendResult.Error("Sign in requires an internet connection.")
        }
        val cleanStaff = rawStaffNumber.trim()
        if (cleanStaff.length < 3) {
            return BackendResult.Error("Enter a valid staff number.")
        }
        if (!Regex("^\\d{4}$").matches(pin.trim())) {
            return BackendResult.Error("Enter your 4-digit PIN.")
        }

        return when (val res = supabase.signIn(cleanStaff, pin)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                val session = res.data
                setSessionContext(session.token, session.staffId)
                // Seed immediate user row in Room cache before full snapshot finishes
                cacheSessionProfile(session)
                syncFromSupabase(session.token)
                BackendResult.Success(session)
            }
        }
    }

    suspend fun redeemOneTimeCode(
        rawStaffNumber: String,
        rawCode: String,
        newPin: String,
        purpose: CodePurpose,
        isOnline: Boolean,
    ): BackendResult<RemoteStaffSession> {
        if (!isOnline) {
            return BackendResult.Error("Account activation and PIN reset require an internet connection.")
        }
        val cleanStaff = rawStaffNumber.trim()
        val code = rawCode.trim()
        if (cleanStaff.length < 3) {
            return BackendResult.Error("Enter a valid staff number.")
        }
        if (!Regex("^\\d{6}$").matches(code)) {
            return BackendResult.Error("Enter the 6-digit code given by your supervisor.")
        }
        if (!Regex("^\\d{4}$").matches(newPin.trim())) {
            return BackendResult.Error("Choose a 4-digit numeric PIN.")
        }

        return when (val res = supabase.setPinWithCode(cleanStaff, code, newPin)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                val session = res.data
                if (purpose == CodePurpose.ACTIVATE) {
                    setSessionContext(session.token, session.staffId)
                    cacheSessionProfile(session)
                    syncFromSupabase(session.token)
                }
                BackendResult.Success(session)
            }
        }
    }

    suspend fun refreshSession(token: String): SupabaseResult<RemoteStaffSession> {
        val res = supabase.refreshSession(token)
        if (res is SupabaseResult.Success) {
            setSessionContext(res.data.token, res.data.staffId)
            cacheSessionProfile(res.data)
        }
        return res
    }

    suspend fun changeOwnPin(
        @Suppress("UNUSED_PARAMETER") actorStaffNumber: String,
        @Suppress("UNUSED_PARAMETER") currentPin: String,
        @Suppress("UNUSED_PARAMETER") newPin: String,
    ): BackendResult<Unit> {
        return BackendResult.Error("Ask a Supervisor or Assistant Manager for a 6-digit reset code to change your PIN.")
    }

    private suspend fun cacheSessionProfile(session: RemoteStaffSession) {
        val key = SupabaseCacheMapper.normalizeKey(session.staffNumber)
        val now = System.currentTimeMillis()
        dao.upsertStaff(
            StaffProfileEntity(
                staffNumber = key,
                internalIdentity = session.staffId,
                name = session.fullName,
                status = StaffStatus.ACTIVE.name,
                accessStartMillis = session.accessStartMillis,
                accessEndMillis = null,
                createdAtMillis = session.accessStartMillis,
                updatedAtMillis = now,
            )
        )
        dao.upsertRole(
            com.example.data.local.UserRoleEntity(
                staffNumber = key,
                isOwner = "owner" in session.roles,
                isAssistantManager = "assistant_manager" in session.roles,
                isSupervisor = "supervisor" in session.roles,
                updatedBy = key,
                updatedAtMillis = now,
            )
        )
    }

    // --- Staff & Roles (Supabase RPCs) ---

    suspend fun issueOneTimeCode(
        targetStaffNumber: String,
        purpose: CodePurpose,
        isOnline: Boolean,
    ): BackendResult<IssuedCodeResult> {
        if (!isOnline) {
            return BackendResult.Error("Issuing activation or reset codes requires an internet connection.")
        }
        val token = activeAuthToken ?: return BackendResult.Error("Sign in again to issue codes.")
        val canonical = canonicalByUpper[SupabaseCacheMapper.normalizeKey(targetStaffNumber)] ?: targetStaffNumber.trim()
        val purposeParam = if (purpose == CodePurpose.RESET_PIN) "reset" else "activation"

        return when (val res = supabase.issueAuthCode(token, canonical, purposeParam)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> BackendResult.Success(
                IssuedCodeResult(
                    staffNumber = SupabaseCacheMapper.normalizeKey(res.data.staffNumber),
                    staffName = res.data.fullName,
                    code = res.data.code,
                    purpose = if (res.data.purpose == "reset") CodePurpose.RESET_PIN else CodePurpose.ACTIVATE,
                    expiresAtMillis = res.data.expiresAtMillis,
                )
            )
        }
    }

    suspend fun proposeOrAddStaff(
        actorStaffNumber: String,
        rawStaffNumber: String,
        rawName: String,
        addDirectly: Boolean,
        isOnline: Boolean,
    ): BackendResult<String> {
        val cleanStaff = rawStaffNumber.trim()
        val cleanKey = SupabaseCacheMapper.normalizeKey(cleanStaff)
        val name = rawName.trim()
        if (!Regex("^(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{3,32}$").matches(cleanStaff)) {
            return BackendResult.Error("Staff number must combine letters and numbers (e.g. Kgn10422).")
        }
        if (name.length < 2) {
            return BackendResult.Error("Enter the staff member's full name.")
        }

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "PROPOSE_OR_ADD_STAFF",
                    actorStaffNumber = actorStaffNumber,
                    payloadJson = mapAdapter.toJson(
                        mapOf("staffNumber" to cleanStaff, "name" to name, "addDirectly" to addDirectly)
                    ),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(cleanKey, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val res = if (addDirectly) {
            supabase.addStaffDirect(token, cleanStaff, name)
        } else {
            supabase.proposeStaff(token, cleanStaff, name)
        }
        return when (res) {
            is SupabaseResult.Failure -> {
                val dup = if (res.message.contains("already", ignoreCase = true)) cleanKey else null
                BackendResult.Error(res.message, duplicateStaffNumber = dup)
            }
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(
                    cleanKey,
                    notice = if (addDirectly) "$name added to active staff." else "Proposal submitted for supervisor approval.",
                    refreshError = syncErr,
                )
            }
        }
    }

    suspend fun reviewStaffProposal(
        actorStaffNumber: String,
        targetStaffNumber: String,
        approve: Boolean,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "REVIEW_STAFF",
                    actorStaffNumber = actorStaffNumber,
                    payloadJson = mapAdapter.toJson(mapOf("target" to targetStaffNumber, "approve" to approve)),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val key = SupabaseCacheMapper.normalizeKey(targetStaffNumber)
        var periodId = pendingPeriodIdByUpper[key]
        if (periodId == null) {
            syncFromSupabase(token)
            periodId = pendingPeriodIdByUpper[key]
        }
        if (periodId == null) {
            return BackendResult.Error("No pending proposal found for $targetStaffNumber.")
        }

        return when (val res = supabase.reviewStaffProposal(token, periodId, approve)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(
                    Unit,
                    notice = if (approve) "Staff proposal approved." else "Staff proposal declined.",
                    refreshError = syncErr,
                )
            }
        }
    }

    suspend fun removeStaff(
        actorStaffNumber: String,
        targetStaffNumber: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "REMOVE_STAFF",
                    actorStaffNumber = actorStaffNumber,
                    payloadJson = mapAdapter.toJson(mapOf("target" to targetStaffNumber)),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val staffId = resolveStaffId(targetStaffNumber, token)
            ?: return BackendResult.Error("Staff member not found.")

        return when (val res = supabase.removeStaff(token, staffId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Staff removed. Access cut immediately.", refreshError = syncErr)
            }
        }
    }

    suspend fun setStaffRoleFlag(
        targetStaffNumber: String,
        roleKind: EffectiveRole,
        enabled: Boolean,
    ): BackendResult<Unit> {
        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val roleParam = when (roleKind) {
            EffectiveRole.SUPERVISOR -> "supervisor"
            EffectiveRole.ASSISTANT_MANAGER -> "assistant_manager"
            else -> return BackendResult.Error("Only Supervisor and Assistant Manager roles can be edited.")
        }
        val staffId = resolveStaffId(targetStaffNumber, token)
            ?: return BackendResult.Error("Staff number $targetStaffNumber is not on the staff list.")

        return when (val res = supabase.setStaffRole(token, staffId, roleParam, enabled)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Roles updated.", refreshError = syncErr)
            }
        }
    }

    // --- Task Lifecycle ---

    suspend fun createTask(
        actorStaffNumber: String,
        title: String,
        dueDateMillis: Long,
        isOnline: Boolean,
        description: String? = null,
        existingTaskId: String? = null,
    ): BackendResult<String> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return BackendResult.Error("Enter a task title.")
        val cleanDescription = description?.trim()?.takeIf { it.isNotEmpty() }
        val endDue = EatDateTime.endOfDayEat(dueDateMillis)
        val localTempId = existingTaskId ?: "pending-${UUID.randomUUID()}"

        if (!isOnline) {
            val now = System.currentTimeMillis()
            val payload = mutableMapOf<String, Any>(
                "taskId" to localTempId,
                "title" to cleanTitle,
                "dueDateMillis" to endDue,
            )
            if (cleanDescription != null) payload["description"] = cleanDescription
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "CREATE_TASK",
                    actorStaffNumber = actorStaffNumber,
                    taskId = localTempId,
                    payloadJson = mapAdapter.toJson(payload),
                    createdAtMillis = now,
                )
            )
            dao.upsertTask(
                TaskEntity(
                    id = localTempId,
                    title = cleanTitle,
                    description = cleanDescription,
                    status = TaskStatus.OPEN.name,
                    dueDateMillis = endDue,
                    createdBy = actorStaffNumber,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
            return BackendResult.Success(localTempId, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val creatorId = activeStaffId ?: resolveStaffId(actorStaffNumber, token)
            ?: return BackendResult.Error("Could not resolve your staff profile.")

        return when (val res = supabase.createTask(token, cleanTitle, cleanDescription, endDue, creatorId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                if (localTempId.startsWith("pending-")) dao.deleteTaskById(localTempId)
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(res.data, refreshError = syncErr)
            }
        }
    }

    suspend fun editTaskHeader(
        actorStaffNumber: String,
        taskId: String,
        newTitle: String,
        newDueDateMillis: Long,
        isOnline: Boolean,
        newDescription: String? = null,
    ): BackendResult<Unit> {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return BackendResult.Error("Title cannot be empty.")
        val cleanDescription = newDescription?.trim() ?: ""
        val endDue = EatDateTime.endOfDayEat(newDueDateMillis)

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "EDIT_HEADER",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(
                        mapOf(
                            "title" to cleanTitle,
                            "description" to cleanDescription,
                            "dueDateMillis" to endDue,
                        )
                    ),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.editTaskHeader(token, taskId, cleanTitle, cleanDescription, endDue)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Task updated.", refreshError = syncErr)
            }
        }
    }

    suspend fun pickUpTask(actorStaffNumber: String, taskId: String, isOnline: Boolean): BackendResult<Unit> {
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "PICK_UP",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = "{}",
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.pickUpTask(token, taskId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "You are now working on this task.", refreshError = syncErr)
            }
        }
    }

    suspend fun addComment(
        actorStaffNumber: String,
        taskId: String,
        text: String,
        isOnline: Boolean,
        kind: CommentKind = CommentKind.COMMENT,
        existingCommentId: String? = null,
    ): BackendResult<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return BackendResult.Error("Enter a comment.")
        val tempId = existingCommentId ?: "pending-${UUID.randomUUID()}"
        val now = System.currentTimeMillis()

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "COMMENT",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(mapOf("commentId" to tempId, "text" to clean)),
                    createdAtMillis = now,
                )
            )
            dao.insertComment(
                TaskCommentEntity(
                    id = tempId,
                    taskId = taskId,
                    authorStaffNumber = actorStaffNumber,
                    text = clean,
                    kind = kind.name,
                    createdAtMillis = now,
                    pendingSync = true,
                )
            )
            return BackendResult.Success(tempId, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val authorId = activeStaffId ?: resolveStaffId(actorStaffNumber, token)
            ?: return BackendResult.Error("Could not resolve your staff profile.")

        return when (val res = supabase.insertComment(token, taskId, authorId, clean)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                if (tempId.startsWith("pending-")) dao.deleteCommentById(tempId)
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(res.data, refreshError = syncErr)
            }
        }
    }

    suspend fun addAttachment(
        actorStaffNumber: String,
        taskId: String,
        uri: Uri,
        commentId: String? = null,
    ): BackendResult<TaskAttachmentEntity> {
        val token = activeAuthToken ?: return BackendResult.Error("Sign in again to upload attachments.")
        val uploaderId = activeStaffId ?: resolveStaffId(actorStaffNumber, token)
            ?: return BackendResult.Error("Could not resolve your staff profile.")
        val count = dao.countAttachments(taskId)
        if (count >= GembaAttachmentHelper.MAX_FILES_PER_TASK) {
            return BackendResult.Error("Maximum of 10 files per task reached.")
        }

        val copied = GembaAttachmentHelper.copyUriToAppStorage(context, uri)
            .getOrElse { return BackendResult.Error(it.message ?: "Could not attach file.") }

        val safeName = copied.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        val storagePath = "$taskId/${UUID.randomUUID()}_$safeName"

        val uploadRes = supabase.uploadTaskFile(token, storagePath, File(copied.localPath), copied.mimeType)
        if (uploadRes is SupabaseResult.Failure) {
            return BackendResult.Error(uploadRes.message)
        }

        val metaRes = supabase.insertAttachmentMetadata(
            token = token,
            taskId = taskId,
            commentId = commentId,
            uploadedByStaffId = uploaderId,
            storagePath = storagePath,
            fileName = copied.fileName,
            mimeType = copied.mimeType,
            sizeBytes = copied.sizeBytes,
        )
        if (metaRes is SupabaseResult.Failure) {
            return BackendResult.Error(metaRes.message)
        }

        val newId = (metaRes as SupabaseResult.Success).data
        val att = TaskAttachmentEntity(
            id = newId,
            taskId = taskId,
            commentId = commentId,
            fileName = copied.fileName,
            mimeType = copied.mimeType,
            sizeBytes = copied.sizeBytes,
            localPath = copied.localPath,
            uploadedBy = actorStaffNumber,
            uploadedAtMillis = System.currentTimeMillis(),
        )
        dao.insertAttachment(att)
        val syncErr = syncAfterWrite(token)
        return BackendResult.Success(att, notice = "${copied.fileName} uploaded.", refreshError = syncErr)
    }

    /** Downloads a remote `supabase://...` attachment into app cache for viewing/exporting. */
    suspend fun ensureAttachmentLocal(attachment: TaskAttachmentEntity): BackendResult<File> {
        if (!attachment.localPath.startsWith(SupabaseCacheMapper.REMOTE_PATH_PREFIX)) {
            val file = File(attachment.localPath)
            if (file.exists()) return BackendResult.Success(file)
        }
        val token = activeAuthToken ?: return BackendResult.Error("Sign in again to download this file.")
        val storagePath = attachment.localPath.removePrefix(SupabaseCacheMapper.REMOTE_PATH_PREFIX)
        val safeName = attachment.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dest = File(context.cacheDir, "attachments_cache/${attachment.id}_$safeName")
        if (dest.exists() && dest.length() > 0L) {
            dao.insertAttachment(attachment.copy(localPath = dest.absolutePath))
            return BackendResult.Success(dest)
        }
        return when (val res = supabase.downloadTaskFile(token, storagePath, dest)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message)
            is SupabaseResult.Success -> {
                dao.insertAttachment(attachment.copy(localPath = res.data.absolutePath))
                BackendResult.Success(res.data)
            }
        }
    }

    suspend fun suspendTask(
        actorStaffNumber: String,
        taskId: String,
        reason: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        val clean = reason.trim()
        if (clean.isEmpty()) return BackendResult.Error("A comment is required to suspend a task.")
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "SUSPEND",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(mapOf("reason" to clean)),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.suspendTask(token, taskId, clean)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Task suspended.", refreshError = syncErr)
            }
        }
    }

    suspend fun assignOrReassignTask(
        actorStaffNumber: String,
        taskId: String,
        assigneeStaffNumbers: List<String>,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        val cleanList = assigneeStaffNumbers.distinct()
        if (cleanList.isEmpty()) return BackendResult.Error("Select at least one active staff member.")
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "ASSIGN",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(mapOf("assignees" to cleanList)),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        // Existing live assign_task RPC supports one active assignee at a time.
        val staffId = resolveStaffId(cleanList.first(), token)
            ?: return BackendResult.Error("Selected staff member not found.")
        return when (val res = supabase.assignTask(token, taskId, staffId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                val note = if (cleanList.size > 1) {
                    "Assigned to ${cleanList.first()} (live server supports 1 active assignee per task)."
                } else {
                    "Task assigned."
                }
                BackendResult.Success(Unit, notice = note, refreshError = syncErr)
            }
        }
    }

    suspend fun markComplete(
        actorStaffNumber: String,
        taskId: String,
        workOrderNumber: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        val wo = workOrderNumber.trim()
        if (wo.isEmpty()) return BackendResult.Error("A work order number is required to mark complete.")
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "MARK_COMPLETE",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(mapOf("workOrderNumber" to wo)),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.markTaskComplete(token, taskId, wo)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Marked complete (WO: $wo).", refreshError = syncErr)
            }
        }
    }

    suspend fun acceptTask(actorStaffNumber: String, taskId: String, isOnline: Boolean): BackendResult<Unit> {
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "ACCEPT",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = "{}",
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.acceptTask(token, taskId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Task accepted.", refreshError = syncErr)
            }
        }
    }

    suspend fun resolveTask(actorStaffNumber: String, taskId: String, isOnline: Boolean): BackendResult<Unit> {
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "RESOLVE",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = "{}",
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.resolveTask(token, taskId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Task resolved.", refreshError = syncErr)
            }
        }
    }

    suspend fun modifyTask(
        actorStaffNumber: String,
        taskId: String,
        newDueDateMillis: Long,
        comment: String,
        reassignees: List<String>,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        val cleanComment = comment.trim()
        val endDue = EatDateTime.endOfDayEat(newDueDateMillis)

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "MODIFY",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(
                        mapOf("newDueDateMillis" to endDue, "comment" to cleanComment, "assignees" to reassignees)
                    ),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        val currentTitle = dao.getTask(taskId)?.title ?: return BackendResult.Error("Task not found.")
        val modRes = supabase.modifyTask(token, taskId, currentTitle, endDue)
        if (modRes is SupabaseResult.Failure) {
            return BackendResult.Error(modRes.message, isConflict = modRes.isConflict)
        }

        // Preserve modification note as a task comment (since live modify_task takes title + due_date).
        val note = cleanComment.ifBlank { "Returned to Open for pickup and rework." }
        val authorId = activeStaffId ?: resolveStaffId(actorStaffNumber, token)
        if (authorId != null) {
            supabase.insertComment(
                token,
                taskId,
                authorId,
                "Modified (due ${EatDateTime.formatDate(endDue)}): $note",
            )
        }
        val syncErr = syncAfterWrite(token)
        return BackendResult.Success(Unit, notice = "Task modified and returned to Open.", refreshError = syncErr)
    }

    suspend fun reopenTask(actorStaffNumber: String, taskId: String, isOnline: Boolean): BackendResult<Unit> {
        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "REOPEN",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = "{}",
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val token = activeAuthToken ?: return BackendResult.Error("Sign in again.")
        return when (val res = supabase.reopenTask(token, taskId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isConflict = res.isConflict)
            is SupabaseResult.Success -> {
                val syncErr = syncAfterWrite(token)
                BackendResult.Success(Unit, notice = "Task reopened.", refreshError = syncErr)
            }
        }
    }

    // --- Alerts ---

    suspend fun markAlertRead(alertId: String): BackendResult<Unit> {
        dao.markAlertRead(alertId)
        val token = activeAuthToken ?: return BackendResult.Success(Unit)
        return when (val res = supabase.markAlertRead(token, alertId)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isUnauthorized = res.isUnauthorized)
            is SupabaseResult.Success -> BackendResult.Success(Unit, refreshError = syncAfterWrite(token))
        }
    }

    suspend fun markAllAlertsRead(staffNumber: String): BackendResult<Unit> {
        dao.markAllAlertsRead(staffNumber)
        val token = activeAuthToken ?: return BackendResult.Success(Unit)
        return when (val res = supabase.markAllAlertsRead(token)) {
            is SupabaseResult.Failure -> BackendResult.Error(res.message, isUnauthorized = res.isUnauthorized)
            is SupabaseResult.Success -> BackendResult.Success(Unit, refreshError = syncAfterWrite(token))
        }
    }

    // --- Offline Queue Sync (FIFO replay to Supabase) ---

    suspend fun syncPendingQueue(): List<String> {
        val pending = dao.getPendingQueue()
        val notices = mutableListOf<String>()
        for (item in pending) {
            val payload = try {
                mapAdapter.fromJson(item.payloadJson) ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            val result: BackendResult<*> = when (item.actionType) {
                "CREATE_TASK" -> createTask(
                    item.actorStaffNumber,
                    payload["title"] as? String ?: "",
                    (payload["dueDateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isOnline = true,
                    description = payload["description"] as? String,
                    existingTaskId = payload["taskId"] as? String ?: item.taskId,
                )
                "EDIT_HEADER" -> editTaskHeader(
                    item.actorStaffNumber,
                    item.taskId ?: "",
                    payload["title"] as? String ?: "",
                    (payload["dueDateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isOnline = true,
                    newDescription = payload["description"] as? String,
                )
                "PICK_UP" -> pickUpTask(item.actorStaffNumber, item.taskId ?: "", isOnline = true)
                "COMMENT" -> addComment(
                    item.actorStaffNumber,
                    item.taskId ?: "",
                    payload["text"] as? String ?: "",
                    isOnline = true,
                    existingCommentId = payload["commentId"] as? String,
                )
                "SUSPEND" -> suspendTask(
                    item.actorStaffNumber,
                    item.taskId ?: "",
                    payload["reason"] as? String ?: "",
                    isOnline = true,
                )
                "ASSIGN" -> {
                    @Suppress("UNCHECKED_CAST")
                    val list = (payload["assignees"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                    assignOrReassignTask(item.actorStaffNumber, item.taskId ?: "", list, isOnline = true)
                }
                "MARK_COMPLETE" -> markComplete(
                    item.actorStaffNumber,
                    item.taskId ?: "",
                    payload["workOrderNumber"] as? String ?: "",
                    isOnline = true,
                )
                "ACCEPT" -> acceptTask(item.actorStaffNumber, item.taskId ?: "", isOnline = true)
                "RESOLVE" -> resolveTask(item.actorStaffNumber, item.taskId ?: "", isOnline = true)
                "MODIFY" -> {
                    @Suppress("UNCHECKED_CAST")
                    val list = (payload["assignees"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                    modifyTask(
                        item.actorStaffNumber,
                        item.taskId ?: "",
                        (payload["newDueDateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        payload["comment"] as? String ?: "",
                        list,
                        isOnline = true,
                    )
                }
                "REOPEN" -> reopenTask(item.actorStaffNumber, item.taskId ?: "", isOnline = true)
                "PROPOSE_OR_ADD_STAFF" -> proposeOrAddStaff(
                    item.actorStaffNumber,
                    payload["staffNumber"] as? String ?: "",
                    payload["name"] as? String ?: "",
                    payload["addDirectly"] as? Boolean ?: false,
                    isOnline = true,
                )
                "REVIEW_STAFF" -> reviewStaffProposal(
                    item.actorStaffNumber,
                    payload["target"] as? String ?: "",
                    payload["approve"] as? Boolean ?: false,
                    isOnline = true,
                )
                "REMOVE_STAFF" -> removeStaff(
                    item.actorStaffNumber,
                    payload["target"] as? String ?: "",
                    isOnline = true,
                )
                else -> BackendResult.Error("Unknown queued action.")
            }

            when (result) {
                is BackendResult.Success -> dao.deleteQueueAction(item.id)
                is BackendResult.Error -> {
                    dao.updateQueueAction(
                        item.copy(
                            status = if (result.isConflict) OfflineQueueStatus.CONFLICT.name else OfflineQueueStatus.FAILED.name,
                            statusMessage = result.message,
                        )
                    )
                    notices.add(result.message)
                }
            }
        }
        if (pending.isNotEmpty() && notices.isEmpty()) {
            notices.add("Synced ${pending.size} queued action${if (pending.size == 1) "" else "s"}.")
        }
        return notices
    }

    suspend fun dismissQueueNotice(id: Long) = dao.deleteQueueAction(id)

    // --- Export Work History (Online-only, profile-isolated, logged via Supabase log_export) ---

    suspend fun exportWorkHistory(
        actorStaffNumber: String,
        filters: ExportFilters,
        isOnline: Boolean,
        onProgress: (Float) -> Unit,
    ): BackendResult<File> {
        if (!isOnline) {
            return BackendResult.Error("Export requires an internet connection.")
        }
        val token = activeAuthToken ?: return BackendResult.Error("Sign in again to export.")
        syncFromSupabase(token)

        val actor = dao.getStaff(actorStaffNumber)?.takeIf { it.status == StaffStatus.ACTIVE.name }
            ?: return BackendResult.Error("Your access has been removed.")

        val start = EatDateTime.startOfDayEat(filters.startDateMillis)
        val end = EatDateTime.endOfDayEat(filters.endDateMillis)
        if (end < start) return BackendResult.Error("End date must be on or after start date.")

        val allStaff = dao.getAllStaff()
        val staffNames = allStaff.associate { it.staffNumber to it.name }
        val woQuery = filters.workOrderFilter.trim().lowercase()

        val matchingTasks = dao.getAllTasks()
            .filter { isTaskInAccessWindow(actor, it) }
            .filter { it.createdAtMillis in start..end || it.dueDateMillis in start..end }
            .filter { filters.statusFilter == null || it.status == filters.statusFilter.name }
            .filter { task ->
                if (filters.assigneeFilter.isNullOrBlank()) true
                else dao.getTaskPeople(task.id).any {
                    it.relation == TaskPersonRelation.ASSIGNED.name && it.staffNumber == filters.assigneeFilter
                }
            }
            .filter { task ->
                if (woQuery.isEmpty()) true
                else (task.latestWorkOrderNumber?.lowercase()?.contains(woQuery) == true) ||
                    dao.getHistoryAsc(task.id).any { it.workOrderNumber?.lowercase()?.contains(woQuery) == true }
            }

        if (matchingTasks.isEmpty()) {
            return BackendResult.Error("No tasks match these filters.")
        }
        if (matchingTasks.size > GembaExportBuilder.MAX_EXPORT_TASKS) {
            return BackendResult.Error(
                "This export includes ${matchingTasks.size} tasks. Choose a shorter date range (max ${GembaExportBuilder.MAX_EXPORT_TASKS} tasks)."
            )
        }

        val bundles = matchingTasks.map { task ->
            val attachments = dao.getAttachments(task.id).map { att ->
                val resolved = ensureAttachmentLocal(att)
                if (resolved is BackendResult.Success) att.copy(localPath = resolved.data.absolutePath) else att
            }
            ExportTaskBundle(
                task = task,
                people = dao.getTaskPeople(task.id),
                comments = dao.getComments(task.id),
                attachments = attachments,
                history = dao.getHistoryAsc(task.id),
            )
        }

        val rangeLabel = "${EatDateTime.formatDate(start)} – ${EatDateTime.formatDate(end)}"
        return try {
            val zipFile = GembaExportBuilder.buildZip(
                context = context,
                ownerStaffNumber = actorStaffNumber,
                bundles = bundles,
                staffNames = staffNames,
                rangeLabel = rangeLabel,
                onProgress = onProgress,
            )
            supabase.logExport(
                token,
                JSONObject()
                    .put("start_date", SupabaseApi.formatPgDate(start))
                    .put("end_date", SupabaseApi.formatPgDate(end))
                    .put("status", filters.statusFilter?.name ?: JSONObject.NULL)
                    .put("assignee", filters.assigneeFilter ?: JSONObject.NULL)
                    .put("work_order", filters.workOrderFilter.ifBlank { JSONObject.NULL })
                    .put("task_count", bundles.size),
            )
            BackendResult.Success(zipFile)
        } catch (e: Exception) {
            BackendResult.Error("Export failed: ${e.message ?: "unexpected error"}")
        }
    }

    private suspend fun resolveStaffId(staffNumber: String, token: String): String? {
        val key = SupabaseCacheMapper.normalizeKey(staffNumber)
        staffIdByUpper[key]?.let { return it }
        syncFromSupabase(token)
        return staffIdByUpper[key]
    }
}

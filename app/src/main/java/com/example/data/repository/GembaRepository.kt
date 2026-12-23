package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.core.export.ExportTaskBundle
import com.example.core.export.GembaExportBuilder
import com.example.core.files.GembaAttachmentHelper
import com.example.core.security.PinHasher
import com.example.core.time.EatDateTime
import com.example.data.local.AlertEntity
import com.example.data.local.AuthCredentialEntity
import com.example.data.local.GembaDao
import com.example.data.local.OfflineActionEntity
import com.example.data.local.OneTimeCodeEntity
import com.example.data.local.StaffProfileEntity
import com.example.data.local.TaskAttachmentEntity
import com.example.data.local.TaskCommentEntity
import com.example.data.local.TaskEntity
import com.example.data.local.TaskHistoryEntity
import com.example.data.local.TaskPersonEntity
import com.example.data.local.UserRoleEntity
import com.example.data.model.BackendResult
import com.example.data.model.CodePurpose
import com.example.data.model.CommentKind
import com.example.data.model.EffectiveRole
import com.example.data.model.ExportFilters
import com.example.data.model.HistoryEventType
import com.example.data.model.IssuedCodeResult
import com.example.data.model.OfflineQueueStatus
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.data.model.TaskPersonRelation
import com.example.data.model.TaskStatus
import com.example.data.model.TaskSummary
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.io.File
import java.util.UUID

/**
 * Server-style repository enforcing ALL RBAC permissions, access windows,
 * PBKDF2 PIN hashing, 5-attempt lockouts, first-click-wins concurrency,
 * audit logging, alert triggers, and FIFO offline queue replay.
 */
class GembaRepository(
    private val context: Context,
    private val dao: GembaDao,
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    companion object {
        const val OWNER_STAFF_NUMBER = "KGN71590"
        const val OWNER_NAME = "Dennis Githinji"
        const val OWNER_PROTOTYPE_ACTIVATION_CODE = "123456"
        private const val OWNER_ACTIVATION_TTL_MILLIS = 24L * 60L * 60_000L
        private const val CODE_TTL_MILLIS = 30L * 60_000L
        private const val MAX_LOCKOUT_ATTEMPTS = 5
    }

    /**
     * Seeds the initial Owner account (KGN71590) with no PIN set yet and a
     * single-use 24-hour activation code (123456, stored salted/hashed).
     */
    suspend fun ensureSeeded() {
        val now = System.currentTimeMillis()
        // Owner active window starts well in the past so any task they create is always visible.
        val ownerStart = EatDateTime.parseDateInput("01/01/2024") ?: (now - 86_400_000L * 365L)

        if (dao.getStaff(OWNER_STAFF_NUMBER) == null) {
            dao.upsertStaff(
                StaffProfileEntity(
                    staffNumber = OWNER_STAFF_NUMBER,
                    internalIdentity = PinHasher.toInternalIdentity(OWNER_STAFF_NUMBER),
                    name = OWNER_NAME,
                    status = StaffStatus.ACTIVE.name,
                    accessStartMillis = ownerStart,
                    accessEndMillis = null,
                    proposedBy = null,
                    approvedOrDeclinedBy = null,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
        }

        if (dao.getRole(OWNER_STAFF_NUMBER) == null) {
            dao.upsertRole(
                UserRoleEntity(
                    staffNumber = OWNER_STAFF_NUMBER,
                    isOwner = true,
                    isAssistantManager = true,
                    isSupervisor = false,
                    updatedBy = OWNER_STAFF_NUMBER,
                    updatedAtMillis = now,
                )
            )
        }

        val cred = dao.getCredential(OWNER_STAFF_NUMBER)
        if (cred == null) {
            dao.upsertCredential(
                AuthCredentialEntity(
                    staffNumber = OWNER_STAFF_NUMBER,
                    pinHash = "",
                    pinSalt = "",
                    failedAttempts = 0,
                    isLocked = false,
                    isActivated = false,
                    updatedAtMillis = now,
                )
            )
        }

        // Seed a one-time 24-hour activation code if the Owner has not activated yet.
        val needsActivation = dao.getCredential(OWNER_STAFF_NUMBER)?.isActivated != true
        if (needsActivation) {
            val activeCodes = dao.getUnusedCodesFor(OWNER_STAFF_NUMBER, CodePurpose.ACTIVATE.name)
                .filter { it.expiresAtMillis > now }
            if (activeCodes.isEmpty()) {
                val salt = PinHasher.generateSaltHex()
                dao.insertCode(
                    OneTimeCodeEntity(
                        id = UUID.randomUUID().toString(),
                        staffNumber = OWNER_STAFF_NUMBER,
                        purpose = CodePurpose.ACTIVATE.name,
                        codeHash = PinHasher.hashSecret(OWNER_PROTOTYPE_ACTIVATION_CODE, salt),
                        codeSalt = salt,
                        issuedBy = OWNER_STAFF_NUMBER,
                        issuedAtMillis = now,
                        expiresAtMillis = now + OWNER_ACTIVATION_TTL_MILLIS,
                    )
                )
            }
        }
    }

    // --- Reactive Observations ---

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
                isActivated = c?.isActivated == true,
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

    suspend fun getStaffWithRole(staffNumber: String): StaffWithRole? {
        val p = dao.getStaff(staffNumber) ?: return null
        val r = dao.getRole(staffNumber)
        val c = dao.getCredential(staffNumber)
        return StaffWithRole(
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
            isActivated = c?.isActivated == true,
            isLocked = c?.isLocked == true,
            failedAttempts = c?.failedAttempts ?: 0,
        )
    }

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

    // --- Authentication (online-only) ---

    suspend fun signIn(rawStaffNumber: String, pin: String, isOnline: Boolean): BackendResult<StaffWithRole> {
        if (!isOnline) {
            return BackendResult.Error("Sign in requires an internet connection.")
        }
        val staffNumber = PinHasher.normalizeStaffNumber(rawStaffNumber)
        if (!PinHasher.isValidStaffNumber(staffNumber)) {
            return BackendResult.Error("We can\u2019t find that staff number. Ask a supervisor.")
        }
        if (!PinHasher.isValidPin(pin)) {
            return BackendResult.Error("Enter your 4-digit PIN.")
        }
        val profile = dao.getStaff(staffNumber)
            ?: return BackendResult.Error("We can\u2019t find that staff number. Ask a supervisor.")

        when (StaffStatus.fromRaw(profile.status)) {
            StaffStatus.PENDING -> return BackendResult.Error("Your staff entry is pending supervisor approval and cannot be activated yet.")
            StaffStatus.DECLINED -> return BackendResult.Error("Your staff entry was declined. Ask a supervisor for help.")
            StaffStatus.REMOVED -> return BackendResult.Error("Your access has been removed. Ask a supervisor if you need access restored.")
            StaffStatus.ACTIVE -> Unit
        }

        val cred = dao.getCredential(staffNumber)
            ?: return BackendResult.Error("This account is not activated yet. Tap Activate account with your code.")

        if (!cred.isActivated || cred.pinHash.isBlank()) {
            return BackendResult.Error("This account is not activated yet. Tap Activate account with your code.")
        }
        if (cred.isLocked) {
            return BackendResult.Error("Account locked after 5 wrong attempts. Ask a supervisor or assistant manager for a reset code.")
        }

        val verified = PinHasher.verifySecret(pin, cred.pinSalt, cred.pinHash)
        if (!verified) {
            val attempts = cred.failedAttempts + 1
            val locked = attempts >= MAX_LOCKOUT_ATTEMPTS
            dao.upsertCredential(
                cred.copy(
                    failedAttempts = attempts,
                    isLocked = locked,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
            return if (locked) {
                BackendResult.Error("Account locked after 5 wrong attempts. Ask a supervisor or assistant manager for a reset code.")
            } else {
                val left = MAX_LOCKOUT_ATTEMPTS - attempts
                BackendResult.Error("Staff number or PIN is incorrect. $left attempt${if (left == 1) "" else "s"} left before lockout.")
            }
        }

        if (cred.failedAttempts != 0) {
            dao.upsertCredential(cred.copy(failedAttempts = 0, updatedAtMillis = System.currentTimeMillis()))
        }
        val swr = getStaffWithRole(staffNumber)
            ?: return BackendResult.Error("We can\u2019t find that staff number. Ask a supervisor.")
        return BackendResult.Success(swr)
    }

    suspend fun redeemOneTimeCode(
        rawStaffNumber: String,
        rawCode: String,
        newPin: String,
        purpose: CodePurpose,
        isOnline: Boolean,
    ): BackendResult<StaffWithRole> {
        if (!isOnline) {
            return BackendResult.Error("Account activation and PIN reset require an internet connection.")
        }
        val staffNumber = PinHasher.normalizeStaffNumber(rawStaffNumber)
        val code = rawCode.trim()
        if (!PinHasher.isValidStaffNumber(staffNumber)) {
            return BackendResult.Error("We can\u2019t find that staff number. Ask a supervisor.")
        }
        if (!Regex("^\\d{6}$").matches(code)) {
            return BackendResult.Error("Enter the 6-digit code given by your supervisor.")
        }
        if (!PinHasher.isValidPin(newPin)) {
            return BackendResult.Error("Choose a 4-digit numeric PIN.")
        }

        val profile = dao.getStaff(staffNumber)
            ?: return BackendResult.Error("We can\u2019t find that staff number. Ask a supervisor.")

        when (StaffStatus.fromRaw(profile.status)) {
            StaffStatus.PENDING -> return BackendResult.Error("This staff number is pending supervisor approval and cannot be activated yet.")
            StaffStatus.DECLINED -> return BackendResult.Error("This staff number was declined. Ask a supervisor.")
            StaffStatus.REMOVED -> return BackendResult.Error("Your access has been removed. Ask a supervisor.")
            StaffStatus.ACTIVE -> Unit
        }

        val now = System.currentTimeMillis()
        val candidates = dao.getUnusedCodesFor(staffNumber, purpose.name)
        if (candidates.isEmpty()) {
            return BackendResult.Error("No active code found for this account. Ask a supervisor or assistant manager to issue a new code.")
        }

        val matched = candidates.firstOrNull { candidate ->
            PinHasher.verifySecret(code, candidate.codeSalt, candidate.codeHash)
        } ?: return BackendResult.Error("Invalid code. Check the 6 digits and try again.")

        if (now > matched.expiresAtMillis) {
            return BackendResult.Error("That code has expired. Ask a supervisor for a new code.")
        }

        dao.markCodeUsed(matched.id, now)
        val salt = PinHasher.generateSaltHex()
        dao.upsertCredential(
            AuthCredentialEntity(
                staffNumber = staffNumber,
                pinHash = PinHasher.hashSecret(newPin, salt),
                pinSalt = salt,
                failedAttempts = 0,
                isLocked = false,
                isActivated = true,
                updatedAtMillis = now,
            )
        )
        val swr = getStaffWithRole(staffNumber)!!
        return BackendResult.Success(swr)
    }

    suspend fun changeOwnPin(
        actorStaffNumber: String,
        currentPin: String,
        newPin: String,
    ): BackendResult<Unit> {
        val actor = dao.getStaff(actorStaffNumber)
        if (actor == null || actor.status != StaffStatus.ACTIVE.name) {
            return BackendResult.Error("Your access has been removed.")
        }
        if (!PinHasher.isValidPin(newPin)) {
            return BackendResult.Error("New PIN must be exactly 4 digits.")
        }
        val cred = dao.getCredential(actorStaffNumber)
            ?: return BackendResult.Error("Account credentials not found.")
        if (!PinHasher.verifySecret(currentPin, cred.pinSalt, cred.pinHash)) {
            return BackendResult.Error("Current PIN is incorrect.")
        }
        val salt = PinHasher.generateSaltHex()
        dao.upsertCredential(
            cred.copy(
                pinHash = PinHasher.hashSecret(newPin, salt),
                pinSalt = salt,
                failedAttempts = 0,
                isLocked = false,
                updatedAtMillis = System.currentTimeMillis(),
            )
        )
        return BackendResult.Success(Unit, notice = "PIN updated.")
    }

    // --- Staff & Roles (Server-side RBAC enforced) ---

    suspend fun issueOneTimeCode(
        actorStaffNumber: String,
        targetStaffNumber: String,
        purpose: CodePurpose,
        isOnline: Boolean,
    ): BackendResult<IssuedCodeResult> {
        if (!isOnline) {
            return BackendResult.Error("Issuing activation or reset codes requires an internet connection.")
        }
        val actorRole = requireActiveRole(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        if (!actorRole.isSupervisor && !actorRole.isAssistantManager && !actorRole.isOwner) {
            return BackendResult.Error("Only supervisors and assistant managers can issue codes.")
        }
        val target = dao.getStaff(targetStaffNumber)
            ?: return BackendResult.Error("Staff member not found.")
        if (target.status != StaffStatus.ACTIVE.name) {
            return BackendResult.Error("Only active staff members can receive codes.")
        }

        val now = System.currentTimeMillis()
        dao.invalidateExistingCodes(targetStaffNumber, purpose.name, now)
        val rawCode = PinHasher.generateOneTimeCode()
        val salt = PinHasher.generateSaltHex()
        val expiresAt = now + CODE_TTL_MILLIS
        dao.insertCode(
            OneTimeCodeEntity(
                id = UUID.randomUUID().toString(),
                staffNumber = targetStaffNumber,
                purpose = purpose.name,
                codeHash = PinHasher.hashSecret(rawCode, salt),
                codeSalt = salt,
                issuedBy = actorStaffNumber,
                issuedAtMillis = now,
                expiresAtMillis = expiresAt,
            )
        )
        return BackendResult.Success(
            IssuedCodeResult(
                staffNumber = target.staffNumber,
                staffName = target.name,
                code = rawCode,
                purpose = purpose,
                expiresAtMillis = expiresAt,
            )
        )
    }

    suspend fun proposeOrAddStaff(
        actorStaffNumber: String,
        rawStaffNumber: String,
        rawName: String,
        addDirectly: Boolean,
        isOnline: Boolean,
    ): BackendResult<String> {
        val staffNumber = PinHasher.normalizeStaffNumber(rawStaffNumber)
        val name = rawName.trim()
        if (!PinHasher.isValidStaffNumber(staffNumber)) {
            return BackendResult.Error("Staff number must combine letters and numbers (3–16 characters, e.g. KG104).")
        }
        if (name.length < 2) {
            return BackendResult.Error("Enter the staff member's full name.")
        }

        if (!isOnline) {
            val payload = mapAdapter.toJson(
                mapOf(
                    "staffNumber" to staffNumber,
                    "name" to name,
                    "addDirectly" to addDirectly,
                )
            )
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "PROPOSE_OR_ADD_STAFF",
                    actorStaffNumber = actorStaffNumber,
                    payloadJson = payload,
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(staffNumber, queuedOffline = true, notice = "Waiting to send")
        }

        val actorRole = requireActiveRole(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val actorProfile = dao.getStaff(actorStaffNumber)!!
        val canDirect = actorRole.isSupervisor || actorRole.isAssistantManager || actorRole.isOwner
        if (addDirectly && !canDirect) {
            return BackendResult.Error("Only supervisors and assistant managers can add staff directly.")
        }

        val existing = dao.getStaff(staffNumber)
        val now = System.currentTimeMillis()
        if (existing != null) {
            val st = StaffStatus.fromRaw(existing.status)
            if (st == StaffStatus.PENDING) {
                return BackendResult.Error(
                    "A pending proposal already exists for $staffNumber (${existing.name}).",
                    duplicateStaffNumber = staffNumber,
                )
            }
            if (st == StaffStatus.ACTIVE) {
                return BackendResult.Error("Staff number $staffNumber is already active (${existing.name}).")
            }
            if (addDirectly && canDirect) {
                // Re-adding a removed or declined staff member starts a NEW access window.
                dao.upsertStaff(
                    existing.copy(
                        name = name,
                        status = StaffStatus.ACTIVE.name,
                        accessStartMillis = now,
                        accessEndMillis = null,
                        approvedOrDeclinedBy = actorStaffNumber,
                        updatedAtMillis = now,
                    )
                )
                return BackendResult.Success(staffNumber, notice = "$name re-added with a new access window.")
            } else {
                return BackendResult.Error("Staff number $staffNumber was previously ${st.label.lowercase()}. Ask a supervisor to re-add them.")
            }
        }

        val status = if (addDirectly) StaffStatus.ACTIVE else StaffStatus.PENDING
        dao.upsertStaff(
            StaffProfileEntity(
                staffNumber = staffNumber,
                internalIdentity = PinHasher.toInternalIdentity(staffNumber),
                name = name,
                status = status.name,
                accessStartMillis = now,
                accessEndMillis = null,
                proposedBy = if (addDirectly) null else actorStaffNumber,
                approvedOrDeclinedBy = if (addDirectly) actorStaffNumber else null,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        )
        dao.upsertCredential(
            AuthCredentialEntity(
                staffNumber = staffNumber,
                isActivated = false,
                updatedAtMillis = now,
            )
        )
        dao.upsertRole(
            UserRoleEntity(
                staffNumber = staffNumber,
                updatedBy = actorStaffNumber,
                updatedAtMillis = now,
            )
        )

        if (!addDirectly) {
            notifyAllSupervisors(
                title = "Staff addition proposed",
                message = "${actorProfile.name} proposed $name ($staffNumber) for the staff list.",
                taskId = null,
                relatedStaffNumber = staffNumber,
                eventType = "STAFF_PROPOSED",
                exclude = actorStaffNumber,
            )
        }
        return BackendResult.Success(
            staffNumber,
            notice = if (addDirectly) "$name added to active staff." else "Proposal submitted for supervisor approval.",
        )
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
                    payloadJson = mapAdapter.toJson(
                        mapOf("target" to targetStaffNumber, "approve" to approve)
                    ),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val actorRole = requireActiveRole(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        if (!actorRole.isSupervisor && !actorRole.isOwner) {
            return BackendResult.Error("Only supervisors can approve or decline staff proposals.")
        }
        val target = dao.getStaff(targetStaffNumber)
            ?: return BackendResult.Error("Staff entry not found.")
        if (target.status != StaffStatus.PENDING.name) {
            return BackendResult.Error("This proposal is already ${StaffStatus.fromRaw(target.status).label.lowercase()}.")
        }
        val now = System.currentTimeMillis()
        dao.upsertStaff(
            target.copy(
                status = if (approve) StaffStatus.ACTIVE.name else StaffStatus.DECLINED.name,
                accessStartMillis = if (approve) now else target.accessStartMillis,
                accessEndMillis = null,
                approvedOrDeclinedBy = actorStaffNumber,
                updatedAtMillis = now,
            )
        )
        val actorName = dao.getStaff(actorStaffNumber)?.name ?: actorStaffNumber
        target.proposedBy?.let { proposer ->
            dao.insertAlert(
                AlertEntity(
                    id = UUID.randomUUID().toString(),
                    recipientStaffNumber = proposer,
                    title = if (approve) "Staff proposal approved" else "Staff proposal declined",
                    message = "$actorName ${if (approve) "approved" else "declined"} ${target.name} (${target.staffNumber}).",
                    relatedStaffNumber = target.staffNumber,
                    eventType = if (approve) "STAFF_APPROVED" else "STAFF_DECLINED",
                    createdAtMillis = now,
                )
            )
        }
        return BackendResult.Success(Unit, notice = if (approve) "${target.name} approved." else "${target.name} declined.")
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

        val actorRole = requireActiveRole(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        if (!actorRole.isSupervisor && !actorRole.isAssistantManager && !actorRole.isOwner) {
            return BackendResult.Error("Only supervisors and assistant managers can remove staff.")
        }
        val targetRole = dao.getRole(targetStaffNumber)
        if (targetRole?.isOwner == true) {
            return BackendResult.Error("The Owner account cannot be removed.")
        }
        val target = dao.getStaff(targetStaffNumber)
            ?: return BackendResult.Error("Staff member not found.")
        val now = System.currentTimeMillis()
        dao.upsertStaff(
            target.copy(
                status = StaffStatus.REMOVED.name,
                accessEndMillis = now,
                updatedAtMillis = now,
            )
        )
        return BackendResult.Success(Unit, notice = "${target.name} removed. Access cut immediately.")
    }

    suspend fun setStaffRoleFlag(
        actorStaffNumber: String,
        rawTargetStaffNumber: String,
        roleKind: EffectiveRole,
        enabled: Boolean,
    ): BackendResult<Unit> {
        val actorRole = requireActiveRole(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        if (!actorRole.isAssistantManager && !actorRole.isOwner) {
            return BackendResult.Error("Only assistant managers can modify roles.")
        }
        val targetSn = PinHasher.normalizeStaffNumber(rawTargetStaffNumber)
        val target = dao.getStaff(targetSn)
            ?: return BackendResult.Error("Staff number $targetSn is not on the staff list.")
        if (target.status != StaffStatus.ACTIVE.name) {
            return BackendResult.Error("Only active staff can hold elevated roles.")
        }
        val current = dao.getRole(targetSn) ?: UserRoleEntity(
            staffNumber = targetSn,
            updatedBy = actorStaffNumber,
            updatedAtMillis = System.currentTimeMillis(),
        )
        if (roleKind == EffectiveRole.ASSISTANT_MANAGER && !enabled && current.isOwner) {
            return BackendResult.Error("The Owner must keep the first Assistant Manager role.")
        }
        val updated = when (roleKind) {
            EffectiveRole.SUPERVISOR -> current.copy(isSupervisor = enabled)
            EffectiveRole.ASSISTANT_MANAGER -> current.copy(isAssistantManager = enabled)
            else -> return BackendResult.Error("Only Supervisor and Assistant Manager roles can be edited.")
        }.copy(updatedBy = actorStaffNumber, updatedAtMillis = System.currentTimeMillis())

        dao.upsertRole(updated)
        return BackendResult.Success(Unit, notice = "Roles updated for ${target.name}.")
    }

    // --- Task Lifecycle (Offline-queueable) ---

    suspend fun createTask(
        actorStaffNumber: String,
        title: String,
        dueDateMillis: Long,
        isOnline: Boolean,
        existingTaskId: String? = null,
    ): BackendResult<String> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return BackendResult.Error("Enter a task title.")
        val taskId = existingTaskId ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val endDue = EatDateTime.endOfDayEat(dueDateMillis)

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "CREATE_TASK",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(
                        mapOf("taskId" to taskId, "title" to cleanTitle, "dueDateMillis" to endDue)
                    ),
                    createdAtMillis = now,
                )
            )
            // Optimistically create locally so user can open detail & add comments/attachments offline
            dao.upsertTask(
                TaskEntity(
                    id = taskId,
                    title = cleanTitle,
                    status = TaskStatus.OPEN.name,
                    dueDateMillis = endDue,
                    createdBy = actorStaffNumber,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
            return BackendResult.Success(taskId, queuedOffline = true, notice = "Waiting to send")
        }

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        dao.upsertTask(
            TaskEntity(
                id = taskId,
                title = cleanTitle,
                status = TaskStatus.OPEN.name,
                dueDateMillis = endDue,
                createdBy = actor.staffNumber,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.CREATED.name,
                actorStaffNumber = actor.staffNumber,
                summary = "Task created: \"$cleanTitle\" (due ${EatDateTime.formatDate(endDue)})",
                createdAtMillis = now,
            )
        )
        return BackendResult.Success(taskId)
    }

    suspend fun editTaskHeader(
        actorStaffNumber: String,
        taskId: String,
        newTitle: String,
        newDueDateMillis: Long,
        isOnline: Boolean,
    ): BackendResult<Unit> {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return BackendResult.Error("Title cannot be empty.")
        val endDue = EatDateTime.endOfDayEat(newDueDateMillis)

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "EDIT_HEADER",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(
                        mapOf("title" to cleanTitle, "dueDateMillis" to endDue)
                    ),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val role = dao.getRole(actorStaffNumber)
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) {
            return BackendResult.Error("This task is not available to you.")
        }
        if (task.status == TaskStatus.RESOLVED.name) {
            return BackendResult.Error("Resolved tasks are read-only.")
        }
        val canEdit = task.createdBy == actorStaffNumber || role?.isSupervisor == true || role?.isOwner == true
        if (!canEdit) {
            return BackendResult.Error("Only the task creator or a Supervisor can edit the title or due date.")
        }

        val now = System.currentTimeMillis()
        if (task.title != cleanTitle) {
            dao.insertHistory(
                TaskHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    taskId = taskId,
                    eventType = HistoryEventType.TITLE_EDITED.name,
                    actorStaffNumber = actorStaffNumber,
                    summary = "Title changed from \"${task.title}\" to \"$cleanTitle\"",
                    createdAtMillis = now,
                )
            )
        }
        if (EatDateTime.formatDate(task.dueDateMillis) != EatDateTime.formatDate(endDue)) {
            dao.insertHistory(
                TaskHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    taskId = taskId,
                    eventType = HistoryEventType.DUE_DATE_EDITED.name,
                    actorStaffNumber = actorStaffNumber,
                    summary = "Due date changed from ${EatDateTime.formatDate(task.dueDateMillis)} to ${EatDateTime.formatDate(endDue)}",
                    createdAtMillis = now,
                )
            )
        }
        dao.upsertTask(task.copy(title = cleanTitle, dueDateMillis = endDue, updatedAtMillis = now))
        return BackendResult.Success(Unit, notice = "Task updated.")
    }

    suspend fun pickUpTask(
        actorStaffNumber: String,
        taskId: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) {
            return BackendResult.Error("This task is not available to you.")
        }
        val st = TaskStatus.fromRaw(task.status)
        if (st == TaskStatus.SUSPENDED) {
            return BackendResult.Error("Suspended tasks cannot be picked up. Only a Supervisor can modify the task back to Open.")
        }
        if (st == TaskStatus.MARKED_COMPLETE || st == TaskStatus.ACCEPTED || st == TaskStatus.RESOLVED) {
            return BackendResult.Error("Cannot pick up a task that is already ${st.label.lowercase()}.")
        }
        val now = System.currentTimeMillis()
        dao.insertTaskPerson(
            TaskPersonEntity(
                taskId = taskId,
                staffNumber = actorStaffNumber,
                relation = TaskPersonRelation.WORKING.name,
                addedBy = actorStaffNumber,
                addedAtMillis = now,
            )
        )
        val newStatus = if (st == TaskStatus.OPEN) TaskStatus.IN_PROGRESS else st
        dao.upsertTask(task.copy(status = newStatus.name, updatedAtMillis = now))
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.PICKED_UP.name,
                actorStaffNumber = actorStaffNumber,
                summary = "${actor.name} picked up the task",
                createdAtMillis = now,
            )
        )
        return BackendResult.Success(Unit, notice = "You are now working on this task.")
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
        val commentId = existingCommentId ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        if (!isOnline) {
            dao.enqueueAction(
                OfflineActionEntity(
                    actionType = "COMMENT",
                    actorStaffNumber = actorStaffNumber,
                    taskId = taskId,
                    payloadJson = mapAdapter.toJson(mapOf("commentId" to commentId, "text" to clean)),
                    createdAtMillis = now,
                )
            )
            dao.insertComment(
                TaskCommentEntity(
                    id = commentId,
                    taskId = taskId,
                    authorStaffNumber = actorStaffNumber,
                    text = clean,
                    kind = kind.name,
                    createdAtMillis = now,
                    pendingSync = true,
                )
            )
            return BackendResult.Success(commentId, queuedOffline = true, notice = "Waiting to send")
        }

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) {
            return BackendResult.Error("This task is not available to you.")
        }
        if (task.status == TaskStatus.RESOLVED.name) {
            return BackendResult.Error("Resolved tasks are read-only.")
        }

        dao.insertComment(
            TaskCommentEntity(
                id = commentId,
                taskId = taskId,
                authorStaffNumber = actorStaffNumber,
                text = clean,
                kind = kind.name,
                createdAtMillis = now,
                pendingSync = false,
            )
        )
        dao.upsertTask(task.copy(updatedAtMillis = now))
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.COMMENTED.name,
                actorStaffNumber = actorStaffNumber,
                summary = clean.take(120),
                createdAtMillis = now,
            )
        )
        // Every comment alerts all supervisors (including on tasks already marked complete).
        notifyAllSupervisors(
            title = "New comment on task",
            message = "${actor.name} commented on \"${task.title}\": ${clean.take(80)}",
            taskId = taskId,
            relatedStaffNumber = null,
            eventType = "COMMENT_POSTED",
            exclude = null,
        )
        return BackendResult.Success(commentId)
    }

    suspend fun addAttachment(
        actorStaffNumber: String,
        taskId: String,
        uri: Uri,
        commentId: String? = null,
    ): BackendResult<TaskAttachmentEntity> {
        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) {
            return BackendResult.Error("This task is not available to you.")
        }
        if (task.status == TaskStatus.RESOLVED.name) {
            return BackendResult.Error("Resolved tasks are read-only.")
        }
        val count = dao.countAttachments(taskId)
        if (count >= GembaAttachmentHelper.MAX_FILES_PER_TASK) {
            return BackendResult.Error("Maximum of 10 files per task reached.")
        }
        val copied = GembaAttachmentHelper.copyUriToAppStorage(context, uri)
            .getOrElse { return BackendResult.Error(it.message ?: "Could not attach file.") }

        val now = System.currentTimeMillis()
        val att = TaskAttachmentEntity(
            id = UUID.randomUUID().toString(),
            taskId = taskId,
            commentId = commentId,
            fileName = copied.fileName,
            mimeType = copied.mimeType,
            sizeBytes = copied.sizeBytes,
            localPath = copied.localPath,
            uploadedBy = actorStaffNumber,
            uploadedAtMillis = now,
        )
        dao.insertAttachment(att)
        dao.upsertTask(task.copy(updatedAtMillis = now))
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.ATTACHMENT_ADDED.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Attached ${copied.fileName} (${GembaAttachmentHelper.formatFileSize(copied.sizeBytes)})",
                createdAtMillis = now,
            )
        )
        return BackendResult.Success(att, notice = "${copied.fileName} attached.")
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) return BackendResult.Error("This task is not available to you.")
        val st = TaskStatus.fromRaw(task.status)
        if (st == TaskStatus.RESOLVED || st == TaskStatus.ACCEPTED || st == TaskStatus.MARKED_COMPLETE) {
            return BackendResult.Error("Cannot suspend a task that is ${st.label.lowercase()}.")
        }
        val now = System.currentTimeMillis()
        dao.upsertTask(task.copy(status = TaskStatus.SUSPENDED.name, suspendedReason = clean, updatedAtMillis = now))
        dao.insertComment(
            TaskCommentEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                authorStaffNumber = actorStaffNumber,
                text = "Suspended: $clean",
                kind = CommentKind.SUSPEND.name,
                createdAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.SUSPENDED.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Suspended — $clean",
                createdAtMillis = now,
            )
        )
        notifyAllSupervisors(
            title = "Task suspended",
            message = "${actor.name} suspended \"${task.title}\": ${clean.take(80)}",
            taskId = taskId,
            relatedStaffNumber = null,
            eventType = "TASK_SUSPENDED",
            exclude = null,
        )
        return BackendResult.Success(Unit, notice = "Task suspended.")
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val role = dao.getRole(actorStaffNumber)
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) return BackendResult.Error("This task is not available to you.")
        val st = TaskStatus.fromRaw(task.status)
        if (st == TaskStatus.RESOLVED) return BackendResult.Error("Resolved tasks are read-only.")

        val allowed = role?.isSupervisor == true || role?.isOwner == true
        if (!allowed) {
            return BackendResult.Error("Only supervisors can assign or reassign tasks.")
        }

        val now = System.currentTimeMillis()
        dao.clearTaskPeopleByRelation(taskId, TaskPersonRelation.ASSIGNED.name)
        val names = mutableListOf<String>()
        cleanList.forEach { sn ->
            val sp = dao.getStaff(sn)
            if (sp != null && sp.status == StaffStatus.ACTIVE.name) {
                dao.insertTaskPerson(
                    TaskPersonEntity(
                        taskId = taskId,
                        staffNumber = sn,
                        relation = TaskPersonRelation.ASSIGNED.name,
                        addedBy = actorStaffNumber,
                        addedAtMillis = now,
                    )
                )
                names.add(sp.name)
            }
        }
        if (names.isEmpty()) return BackendResult.Error("No valid active staff selected.")

        dao.upsertTask(
            task.copy(
                assignedBy = actorStaffNumber,
                updatedAtMillis = now,
            )
        )
        val event = if (task.assignedBy != null) {
            HistoryEventType.REASSIGNED
        } else {
            HistoryEventType.ASSIGNED
        }
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = event.name,
                actorStaffNumber = actorStaffNumber,
                summary = "${event.label} to ${names.joinToString(", ")}",
                createdAtMillis = now,
            )
        )
        return BackendResult.Success(Unit, notice = "Assigned to ${names.joinToString(", ")}.")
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) return BackendResult.Error("This task is not available to you.")
        val st = TaskStatus.fromRaw(task.status)
        if (st == TaskStatus.SUSPENDED) {
            return BackendResult.Error("Suspended tasks cannot be marked complete. Only a Supervisor can modify the task back to Open.")
        }
        if (st == TaskStatus.RESOLVED || st == TaskStatus.ACCEPTED || st == TaskStatus.MARKED_COMPLETE) {
            return BackendResult.Error("Task is already ${st.label.lowercase()}.")
        }
        if (task.requiresNewWorkOrder && !task.latestWorkOrderNumber.isNullOrBlank() &&
            wo.equals(task.latestWorkOrderNumber, ignoreCase = true)
        ) {
            return BackendResult.Error("After a modification, enter a new work order number.")
        }

        val now = System.currentTimeMillis()
        val existingPeople = dao.getTaskPeople(taskId)
        // Ensure completer is recorded in WORKING too if they weren't already
        dao.insertTaskPerson(
            TaskPersonEntity(
                taskId = taskId,
                staffNumber = actorStaffNumber,
                relation = TaskPersonRelation.WORKING.name,
                addedBy = actorStaffNumber,
                addedAtMillis = now,
            )
        )
        // All other workers become Contributors
        existingPeople
            .filter { it.relation == TaskPersonRelation.WORKING.name && it.staffNumber != actorStaffNumber }
            .forEach { worker ->
                dao.insertTaskPerson(
                    TaskPersonEntity(
                        taskId = taskId,
                        staffNumber = worker.staffNumber,
                        relation = TaskPersonRelation.CONTRIBUTOR.name,
                        addedBy = actorStaffNumber,
                        addedAtMillis = now,
                    )
                )
            }

        dao.upsertTask(
            task.copy(
                status = TaskStatus.MARKED_COMPLETE.name,
                latestWorkOrderNumber = wo,
                completedBy = actorStaffNumber,
                completedAtMillis = now,
                acceptedBy = null,
                acceptedAtMillis = null,
                modifiedComment = null,
                modifiedBy = null,
                modifiedAtMillis = null,
                requiresNewWorkOrder = false,
                suspendedReason = null,
                updatedAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.MARKED_COMPLETE.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Marked complete by ${actor.name}",
                workOrderNumber = wo,
                createdAtMillis = now,
            )
        )
        notifyAllSupervisors(
            title = "Task ready to accept",
            message = "${actor.name} marked \"${task.title}\" complete (WO: $wo).",
            taskId = taskId,
            relatedStaffNumber = null,
            eventType = "TASK_COMPLETED",
            exclude = null,
        )
        return BackendResult.Success(Unit, notice = "Marked complete (WO: $wo).")
    }

    suspend fun acceptTask(
        actorStaffNumber: String,
        taskId: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val role = dao.getRole(actorStaffNumber)
        if (role?.isSupervisor != true && role?.isOwner != true) {
            return BackendResult.Error("Only supervisors can accept completed tasks.")
        }
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) return BackendResult.Error("This task is not available to you.")

        val st = TaskStatus.fromRaw(task.status)
        if (st == TaskStatus.ACCEPTED) {
            val winnerName = task.acceptedBy?.let { dao.getStaff(it)?.name ?: it } ?: "another supervisor"
            return BackendResult.Error("Already accepted by $winnerName.", isConflict = true)
        }
        if (st == TaskStatus.RESOLVED) {
            val winnerName = task.resolvedBy?.let { dao.getStaff(it)?.name ?: it } ?: "an assistant manager"
            return BackendResult.Error("Already resolved by $winnerName.", isConflict = true)
        }
        if (st != TaskStatus.MARKED_COMPLETE) {
            return BackendResult.Error("Only tasks marked complete can be accepted.")
        }

        val now = System.currentTimeMillis()
        dao.upsertTask(
            task.copy(
                status = TaskStatus.ACCEPTED.name,
                acceptedBy = actorStaffNumber,
                acceptedAtMillis = now,
                updatedAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.ACCEPTED.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Accepted by ${actor.name}",
                workOrderNumber = task.latestWorkOrderNumber,
                createdAtMillis = now,
            )
        )
        notifyAllAssistantManagers(
            title = "Task ready to resolve",
            message = "${actor.name} accepted \"${task.title}\".",
            taskId = taskId,
            eventType = "TASK_ACCEPTED",
        )
        return BackendResult.Success(Unit, notice = "Task accepted.")
    }

    suspend fun resolveTask(
        actorStaffNumber: String,
        taskId: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val role = dao.getRole(actorStaffNumber)
        if (role?.isAssistantManager != true && role?.isOwner != true) {
            return BackendResult.Error("Only assistant managers can resolve accepted tasks.")
        }
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) return BackendResult.Error("This task is not available to you.")

        val st = TaskStatus.fromRaw(task.status)
        if (st == TaskStatus.RESOLVED) {
            val winnerName = task.resolvedBy?.let { dao.getStaff(it)?.name ?: it } ?: "another assistant manager"
            return BackendResult.Error("Already resolved by $winnerName.", isConflict = true)
        }
        if (st != TaskStatus.ACCEPTED) {
            return BackendResult.Error("Only accepted tasks can be resolved.")
        }

        val now = System.currentTimeMillis()
        dao.upsertTask(
            task.copy(
                status = TaskStatus.RESOLVED.name,
                resolvedBy = actorStaffNumber,
                resolvedAtMillis = now,
                updatedAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.RESOLVED.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Resolved & closed by ${actor.name}",
                workOrderNumber = task.latestWorkOrderNumber,
                createdAtMillis = now,
            )
        )
        return BackendResult.Success(Unit, notice = "Task resolved.")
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
                        mapOf(
                            "newDueDateMillis" to endDue,
                            "comment" to cleanComment,
                            "assignees" to reassignees,
                        )
                    ),
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            return BackendResult.Success(Unit, queuedOffline = true, notice = "Waiting to send")
        }

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val role = dao.getRole(actorStaffNumber)
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (!isTaskInAccessWindow(actor, task)) return BackendResult.Error("This task is not available to you.")

        val st = TaskStatus.fromRaw(task.status)
        val allowed = ((st == TaskStatus.MARKED_COMPLETE || st == TaskStatus.SUSPENDED) && (role?.isSupervisor == true || role?.isOwner == true)) ||
            (st == TaskStatus.ACCEPTED && (role?.isAssistantManager == true || role?.isOwner == true))
        if (!allowed) {
            return BackendResult.Error("Modify is available to Supervisors at Suspended or Marked complete, and Assistant Managers at Accepted.")
        }

        val now = System.currentTimeMillis()
        val previousAcceptedBy = task.acceptedBy
        val previousPeople = dao.getTaskPeople(taskId)

        // Preserve previous active workers as Contributors, then clear WORKING so
        // either the assigned staff or any other active staff can pick the Open task up.
        previousPeople
            .filter { it.relation == TaskPersonRelation.WORKING.name }
            .forEach { worker ->
                dao.insertTaskPerson(
                    TaskPersonEntity(
                        taskId = taskId,
                        staffNumber = worker.staffNumber,
                        relation = TaskPersonRelation.CONTRIBUTOR.name,
                        addedBy = actorStaffNumber,
                        addedAtMillis = now,
                    )
                )
            }
        dao.clearTaskPeopleByRelation(taskId, TaskPersonRelation.WORKING.name)

        if (reassignees.isNotEmpty()) {
            dao.clearTaskPeopleByRelation(taskId, TaskPersonRelation.ASSIGNED.name)
            reassignees.distinct().forEach { sn ->
                val sp = dao.getStaff(sn)
                if (sp != null && sp.status == StaffStatus.ACTIVE.name) {
                    dao.insertTaskPerson(
                        TaskPersonEntity(
                            taskId = taskId,
                            staffNumber = sn,
                            relation = TaskPersonRelation.ASSIGNED.name,
                            addedBy = actorStaffNumber,
                            addedAtMillis = now,
                        )
                    )
                }
            }
        }

        val note = cleanComment.ifBlank { "Returned to Open for pickup and rework." }
        dao.upsertTask(
            task.copy(
                status = TaskStatus.OPEN.name,
                dueDateMillis = endDue,
                suspendedReason = null,
                modifiedComment = note,
                modifiedBy = actorStaffNumber,
                modifiedAtMillis = now,
                acceptedBy = null,
                acceptedAtMillis = null,
                requiresNewWorkOrder = !task.latestWorkOrderNumber.isNullOrBlank(),
                updatedAtMillis = now,
            )
        )
        dao.insertComment(
            TaskCommentEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                authorStaffNumber = actorStaffNumber,
                text = "Modified (due ${EatDateTime.formatDate(endDue)}): $note",
                kind = CommentKind.MODIFY.name,
                createdAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.MODIFIED.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Modified — returned to Open, new due ${EatDateTime.formatDate(endDue)}. $note",
                workOrderNumber = task.latestWorkOrderNumber,
                createdAtMillis = now,
            )
        )

        // Alert previous workers, assignees, completer/accepter, and modifying supervisor
        val currentPeople = dao.getTaskPeople(taskId)
        val recipients = buildSet {
            previousPeople.forEach { add(it.staffNumber) }
            currentPeople.forEach { add(it.staffNumber) }
            task.completedBy?.let { add(it) }
            previousAcceptedBy?.let { add(it) }
            if (role?.isSupervisor == true) add(actorStaffNumber)
        }
        recipients.forEach { recipient ->
            val sp = dao.getStaff(recipient)
            if (sp?.status == StaffStatus.ACTIVE.name) {
                dao.insertAlert(
                    AlertEntity(
                        id = UUID.randomUUID().toString(),
                        recipientStaffNumber = recipient,
                        title = "Task modified",
                        message = "${actor.name} returned \"${task.title}\" to Open: ${note.take(80)}",
                        taskId = taskId,
                        eventType = "TASK_MODIFIED",
                        createdAtMillis = now,
                    )
                )
            }
        }
        return BackendResult.Success(Unit, notice = "Task modified and returned to Open.")
    }

    suspend fun reopenTask(
        actorStaffNumber: String,
        taskId: String,
        isOnline: Boolean,
    ): BackendResult<Unit> {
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

        val actor = requireActiveStaff(actorStaffNumber)
            ?: return BackendResult.Error("Your access has been removed.")
        val role = dao.getRole(actorStaffNumber)
        if (role?.isAssistantManager != true && role?.isOwner != true) {
            return BackendResult.Error("Only assistant managers can reopen resolved tasks.")
        }
        val task = dao.getTask(taskId) ?: return BackendResult.Error("This task is not available to you.")
        if (task.status != TaskStatus.RESOLVED.name) {
            return BackendResult.Error("Only resolved tasks can be reopened.")
        }
        val now = System.currentTimeMillis()
        dao.upsertTask(
            task.copy(
                status = TaskStatus.IN_PROGRESS.name,
                resolvedBy = null,
                resolvedAtMillis = null,
                requiresNewWorkOrder = true,
                updatedAtMillis = now,
            )
        )
        dao.insertHistory(
            TaskHistoryEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = HistoryEventType.REOPENED.name,
                actorStaffNumber = actorStaffNumber,
                summary = "Reopened by ${actor.name}",
                createdAtMillis = now,
            )
        )
        return BackendResult.Success(Unit, notice = "Task reopened.")
    }

    // --- Alerts ---

    suspend fun markAlertRead(alertId: String) = dao.markAlertRead(alertId)
    suspend fun markAllAlertsRead(staffNumber: String) = dao.markAllAlertsRead(staffNumber)

    // --- Offline Queue Sync (FIFO) ---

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
                    existingTaskId = payload["taskId"] as? String ?: item.taskId,
                )
                "EDIT_HEADER" -> editTaskHeader(
                    item.actorStaffNumber,
                    item.taskId ?: "",
                    payload["title"] as? String ?: "",
                    (payload["dueDateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isOnline = true,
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

    // --- Export Work History (Online-only, strictly scoped to exporter's access window) ---

    suspend fun exportWorkHistory(
        actorStaffNumber: String,
        filters: ExportFilters,
        isOnline: Boolean,
        onProgress: (Float) -> Unit,
    ): BackendResult<File> {
        if (!isOnline) {
            return BackendResult.Error("Export requires an internet connection.")
        }
        val actor = requireActiveStaff(actorStaffNumber)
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
            ExportTaskBundle(
                task = task,
                people = dao.getTaskPeople(task.id),
                comments = dao.getComments(task.id),
                attachments = dao.getAttachments(task.id),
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
            dao.insertHistory(
                TaskHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    taskId = null,
                    eventType = HistoryEventType.EXPORT.name,
                    actorStaffNumber = actorStaffNumber,
                    summary = "Exported ${bundles.size} tasks ($rangeLabel)",
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            BackendResult.Success(zipFile)
        } catch (e: Exception) {
            BackendResult.Error("Export failed: ${e.message ?: "unexpected error"}")
        }
    }

    // --- Helpers ---

    private suspend fun requireActiveStaff(staffNumber: String): StaffProfileEntity? {
        val sp = dao.getStaff(staffNumber) ?: return null
        return sp.takeIf { it.status == StaffStatus.ACTIVE.name }
    }

    private suspend fun requireActiveRole(staffNumber: String): UserRoleEntity? {
        requireActiveStaff(staffNumber) ?: return null
        return dao.getRole(staffNumber)
    }

    private suspend fun notifyAllSupervisors(
        title: String,
        message: String,
        taskId: String?,
        relatedStaffNumber: String?,
        eventType: String,
        exclude: String?,
    ) {
        val now = System.currentTimeMillis()
        val roles = dao.getAllRoles().filter { it.isSupervisor }
        roles.forEach { r ->
            if (r.staffNumber == exclude) return@forEach
            val sp = dao.getStaff(r.staffNumber)
            if (sp?.status == StaffStatus.ACTIVE.name) {
                dao.insertAlert(
                    AlertEntity(
                        id = UUID.randomUUID().toString(),
                        recipientStaffNumber = r.staffNumber,
                        title = title,
                        message = message,
                        taskId = taskId,
                        relatedStaffNumber = relatedStaffNumber,
                        eventType = eventType,
                        createdAtMillis = now,
                    )
                )
            }
        }
    }

    private suspend fun notifyAllAssistantManagers(
        title: String,
        message: String,
        taskId: String?,
        eventType: String,
    ) {
        val now = System.currentTimeMillis()
        val roles = dao.getAllRoles().filter { it.isAssistantManager || it.isOwner }
        roles.forEach { r ->
            val sp = dao.getStaff(r.staffNumber)
            if (sp?.status == StaffStatus.ACTIVE.name) {
                dao.insertAlert(
                    AlertEntity(
                        id = UUID.randomUUID().toString(),
                        recipientStaffNumber = r.staffNumber,
                        title = title,
                        message = message,
                        taskId = taskId,
                        eventType = eventType,
                        createdAtMillis = now,
                    )
                )
            }
        }
    }
}

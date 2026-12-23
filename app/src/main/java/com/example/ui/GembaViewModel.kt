package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.GembaApp
import com.example.core.export.GembaExportBuilder
import com.example.core.time.EatDateTime
import com.example.data.local.AlertEntity
import com.example.data.local.OfflineActionEntity
import com.example.data.local.SessionState
import com.example.data.local.TaskAttachmentEntity
import com.example.data.local.TaskCommentEntity
import com.example.data.local.TaskHistoryEntity
import com.example.data.model.BackendResult
import com.example.data.model.BoardTab
import com.example.data.model.CodePurpose
import com.example.data.model.EffectiveRole
import com.example.data.model.ExportFilters
import com.example.data.model.IssuedCodeResult
import com.example.data.model.StaffStatus
import com.example.data.model.StaffWithRole
import com.example.data.model.TaskStatus
import com.example.data.model.TaskSummary
import com.example.data.remote.SupabaseCacheMapper
import com.example.data.remote.SupabaseResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface GembaRoute {
    data object SignIn : GembaRoute
    data class ActivateAccount(val prefillStaff: String = "") : GembaRoute
    data class ResetPin(val prefillStaff: String = "") : GembaRoute
    data object TaskBoard : GembaRoute
    data class TaskDetail(val taskId: String) : GembaRoute
    data object AlertsInbox : GembaRoute
    data class StaffList(val highlightStaffNumber: String? = null) : GembaRoute
    data object RolesManagement : GembaRoute
    data object SavedExports : GembaRoute
}

data class BoardFilterState(
    val selectedTab: BoardTab = BoardTab.ALL,
    val statusFilter: TaskStatus? = null,
    val assigneeFilter: String? = null,
    val overdueOnly: Boolean = false,
)

data class ExportUiState(
    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val readyZipFile: File? = null,
)

data class GembaUiMessage(
    val text: String,
    val isError: Boolean = false,
    val duplicateStaffNumber: String? = null,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class GembaViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GembaApp
    private val repo = app.repository
    private val prefs = app.sessionPreferences
    private val networkMonitor = app.networkMonitor

    private val _isSeeded = MutableStateFlow(false)
    val isSeeded: StateFlow<Boolean> = _isSeeded.asStateFlow()

    private val _route = MutableStateFlow<GembaRoute>(GembaRoute.SignIn)
    val route: StateFlow<GembaRoute> = _route.asStateFlow()

    private val _filters = MutableStateFlow(BoardFilterState())
    val filters: StateFlow<BoardFilterState> = _filters.asStateFlow()

    private val _messages = MutableSharedFlow<GembaUiMessage>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _savedExports = MutableStateFlow<List<File>>(emptyList())
    val savedExports: StateFlow<List<File>> = _savedExports.asStateFlow()

    private val _issuedCode = MutableStateFlow<IssuedCodeResult?>(null)
    val issuedCode: StateFlow<IssuedCodeResult?> = _issuedCode.asStateFlow()

    private val _authLoading = MutableStateFlow(false)
    val authLoading: StateFlow<Boolean> = _authLoading.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isSyncingQueue = MutableStateFlow(false)
    val isSyncingQueue: StateFlow<Boolean> = _isSyncingQueue.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    val session: StateFlow<SessionState> = prefs.sessionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SessionState())

    val deviceOnline: StateFlow<Boolean> = networkMonitor.isOnlineFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val isOnline: StateFlow<Boolean> = combine(deviceOnline, session) { net, sess ->
        net && !sess.simulateOffline
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val allStaff: StateFlow<List<StaffWithRole>> = repo.observeAllStaffWithRoles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentUser: StateFlow<StaffWithRole?> = combine(session, allStaff) { sess, list ->
        val sn = sess.signedInStaffNumber ?: return@combine null
        if (sess.sessionExpiresAtMillis > 0L && System.currentTimeMillis() > sess.sessionExpiresAtMillis) {
            return@combine null
        }
        val user = list.firstOrNull { it.staffNumber == sn }
        user?.takeIf { it.status == StaffStatus.ACTIVE }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Effective role for UI personalization (Owner may switch View-as for prototype testing). */
    val effectiveRole: StateFlow<EffectiveRole> = combine(currentUser, session) { user, sess ->
        if (user == null) return@combine EffectiveRole.STAFF
        if (user.isOwner && !sess.viewAsRole.isNullOrBlank()) {
            EffectiveRole.entries.firstOrNull { it.name == sess.viewAsRole } ?: user.highestRole
        } else {
            user.highestRole
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EffectiveRole.STAFF)

    val activeQueue: StateFlow<List<OfflineActionEntity>> = repo.observeActiveQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val visibleTasks: StateFlow<List<TaskSummary>> = currentUser
        .flatMapLatest { user ->
            if (user == null) flowOf(emptyList()) else repo.observeVisibleTasks(user.staffNumber)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val alerts: StateFlow<List<AlertEntity>> = currentUser
        .flatMapLatest { user ->
            if (user == null) flowOf(emptyList()) else repo.observeAlerts(user.staffNumber)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unreadAlertCount: StateFlow<Int> = currentUser
        .flatMapLatest { user ->
            if (user == null) flowOf(0) else repo.observeUnreadAlertCount(user.staffNumber)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    init {
        viewModelScope.launch {
            val saved = prefs.sessionFlow.first()
            if (!saved.authToken.isNullOrBlank() && !saved.signedInStaffNumber.isNullOrBlank()) {
                repo.setSessionContext(saved.authToken, saved.staffId)
                if (deviceOnline.value && !saved.simulateOffline && repo.isBackendConfigured()) {
                    when (val refreshed = repo.refreshSession(saved.authToken)) {
                        is SupabaseResult.Success -> {
                            val s = refreshed.data
                            prefs.saveSession(
                                staffNumber = SupabaseCacheMapper.normalizeKey(s.staffNumber),
                                staffId = s.staffId,
                                authToken = s.token,
                                expiresAtMillis = s.expiresAtMillis,
                                preserveViewAs = true,
                            )
                            val syncRes = repo.syncFromSupabase(s.token)
                            if (syncRes is BackendResult.Error) {
                                emitMessage("Couldn't refresh: ${syncRes.message}", isError = true)
                            }
                        }
                        is SupabaseResult.Failure -> {
                            emitMessage("Couldn't refresh session: ${refreshed.message}", isError = true)
                        }
                    }
                }
            }
            _isSeeded.value = true
            refreshSavedExports()
        }

        // Restore session or handle removal / session expiry gracefully
        viewModelScope.launch {
            combine(isSeeded, session, allStaff) { seeded, sess, staff ->
                Triple(seeded, sess, staff)
            }.collect { (seeded, sess, staff) ->
                if (!seeded) return@collect
                val sn = sess.signedInStaffNumber
                val currentRoute = _route.value
                val isAuthScreen = currentRoute is GembaRoute.SignIn ||
                    currentRoute is GembaRoute.ActivateAccount ||
                    currentRoute is GembaRoute.ResetPin

                if (sn == null) {
                    if (!isAuthScreen) _route.value = GembaRoute.SignIn
                    return@collect
                }

                if (sess.sessionExpiresAtMillis > 0L && System.currentTimeMillis() > sess.sessionExpiresAtMillis) {
                    val saved = serializeRoute(currentRoute)
                    prefs.clearSession(preserveLastRoute = saved)
                    _authError.value = "Your session expired. Sign in to return to your page."
                    _route.value = GembaRoute.SignIn
                    return@collect
                }

                val profile = staff.firstOrNull { it.staffNumber == sn }
                if (profile != null && profile.status != StaffStatus.ACTIVE) {
                    prefs.clearSession()
                    _authError.value = "Your access has been removed. Ask a supervisor if you need access restored."
                    _route.value = GembaRoute.SignIn
                    return@collect
                }

                if (profile != null && isAuthScreen) {
                    if (sess.lastRouteBeforeExpiry != null) prefs.saveLastRoute(null)
                    _filters.value = BoardFilterState()
                    _route.value = GembaRoute.TaskBoard
                }
            }
        }

        // Keep saved exports and ready export state strictly isolated to the signed-in user
        viewModelScope.launch {
            currentUser
                .map { it?.staffNumber }
                .distinctUntilChanged()
                .collect { sn ->
                    _exportState.value = ExportUiState()
                    _savedExports.value = emptyList()
                    if (sn != null) {
                        loadSavedExportsFor(sn)
                    }
                }
        }

        // Automatically sync queued offline actions and pull fresh data when connectivity returns
        viewModelScope.launch {
            var wasOnline = true
            isOnline.collect { online ->
                if (online && !wasOnline && currentUser.value != null) {
                    syncOfflineQueue()
                    refreshData()
                }
                wasOnline = online
            }
        }
    }

    fun refreshData(isManual: Boolean = false, minIntervalMillis: Long = 0L) {
        val token = session.value.authToken ?: return
        if (!isOnline.value) {
            if (isManual) {
                emitMessage("You're offline. Showing saved data.", isError = true)
            }
            return
        }
        if (!isManual && minIntervalMillis > 0L) {
            val elapsed = System.currentTimeMillis() - repo.lastSyncCompletedAtMillis
            if (elapsed in 0 until minIntervalMillis) return
        }
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                var activeToken = token
                var res = repo.syncFromSupabase(activeToken)
                if (res is BackendResult.Error && res.isUnauthorized) {
                    when (val refreshed = repo.refreshSession(activeToken)) {
                        is SupabaseResult.Success -> {
                            val s = refreshed.data
                            activeToken = s.token
                            prefs.saveSession(
                                staffNumber = SupabaseCacheMapper.normalizeKey(s.staffNumber),
                                staffId = s.staffId,
                                authToken = s.token,
                                expiresAtMillis = s.expiresAtMillis,
                                preserveViewAs = true,
                            )
                            res = repo.syncFromSupabase(activeToken)
                        }
                        is SupabaseResult.Failure -> {
                            // Keep user signed in and report the refresh error
                            res = BackendResult.Error(refreshed.message, isUnauthorized = refreshed.isUnauthorized)
                        }
                    }
                }
                if (res is BackendResult.Error) {
                    emitMessage("Couldn't refresh: ${res.message}", isError = true)
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    // --- Navigation ---

    fun navigate(target: GembaRoute) {
        _authError.value = null
        _route.value = target
    }

    fun navigateBack() {
        _route.value = when (_route.value) {
            is GembaRoute.ActivateAccount, is GembaRoute.ResetPin -> GembaRoute.SignIn
            is GembaRoute.TaskDetail,
            is GembaRoute.AlertsInbox,
            is GembaRoute.StaffList,
            is GembaRoute.RolesManagement,
            is GembaRoute.SavedExports,
            -> GembaRoute.TaskBoard
            else -> _route.value
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    // --- Filters & Role View-as ---

    fun selectTab(tab: BoardTab) {
        _filters.update { it.copy(selectedTab = tab) }
    }

    fun setStatusFilter(status: TaskStatus?) {
        _filters.update { it.copy(statusFilter = status) }
    }

    fun setAssigneeFilter(staffNumber: String?) {
        _filters.update { it.copy(assigneeFilter = staffNumber) }
    }

    fun toggleOverdueOnly() {
        _filters.update { it.copy(overdueOnly = !it.overdueOnly) }
    }

    fun clearFilters() {
        _filters.update { it.copy(statusFilter = null, assigneeFilter = null, overdueOnly = false) }
    }

    fun setViewAsRole(role: EffectiveRole) {
        val user = currentUser.value ?: return
        if (!user.isOwner) return
        viewModelScope.launch {
            prefs.setViewAsRole(if (role == EffectiveRole.OWNER) null else role.name)
            _filters.value = BoardFilterState()
            _route.value = GembaRoute.TaskBoard
            emitMessage("Viewing as ${role.label}")
        }
    }

    fun setSimulateOffline(offline: Boolean) {
        viewModelScope.launch {
            prefs.setSimulateOffline(offline)
            if (offline) {
                emitMessage("Offline simulation enabled — actions will queue locally.")
            } else {
                emitMessage("Back online — checking queued actions.")
                if (deviceOnline.value) syncOfflineQueue()
            }
        }
    }

    // --- Auth ---

    fun signIn(staffNumber: String, pin: String) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            val res = repo.signIn(staffNumber, pin, isOnline.value)
            _authLoading.value = false
            when (res) {
                is BackendResult.Success -> {
                    val s = res.data
                    prefs.saveSession(
                        staffNumber = SupabaseCacheMapper.normalizeKey(s.staffNumber),
                        staffId = s.staffId,
                        authToken = s.token,
                        expiresAtMillis = s.expiresAtMillis,
                    )
                    prefs.saveLastRoute(null)
                    _filters.value = BoardFilterState()
                    _route.value = GembaRoute.TaskBoard
                }
                is BackendResult.Error -> _authError.value = res.message
            }
        }
    }

    fun activateAccount(staffNumber: String, code: String, newPin: String) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            val res = repo.redeemOneTimeCode(staffNumber, code, newPin, CodePurpose.ACTIVATE, isOnline.value)
            _authLoading.value = false
            when (res) {
                is BackendResult.Success -> {
                    val s = res.data
                    prefs.saveSession(
                        staffNumber = SupabaseCacheMapper.normalizeKey(s.staffNumber),
                        staffId = s.staffId,
                        authToken = s.token,
                        expiresAtMillis = s.expiresAtMillis,
                    )
                    prefs.saveLastRoute(null)
                    _filters.value = BoardFilterState()
                    _route.value = GembaRoute.TaskBoard
                    emitMessage("Account activated. Welcome, ${s.fullName}!")
                }
                is BackendResult.Error -> _authError.value = res.message
            }
        }
    }

    fun resetPinWithCode(staffNumber: String, code: String, newPin: String) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            val res = repo.redeemOneTimeCode(staffNumber, code, newPin, CodePurpose.RESET_PIN, isOnline.value)
            _authLoading.value = false
            when (res) {
                is BackendResult.Success -> {
                    emitMessage("PIN updated. You can now sign in.")
                    _route.value = GembaRoute.SignIn
                }
                is BackendResult.Error -> _authError.value = res.message
            }
        }
    }

    fun changeOwnPin(currentPin: String, newPin: String, onDone: (Boolean, String?) -> Unit) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            when (val res = repo.changeOwnPin(actor, currentPin, newPin)) {
                is BackendResult.Success -> {
                    emitMessage(res.notice ?: "PIN changed.")
                    onDone(true, null)
                }
                is BackendResult.Error -> onDone(false, res.message)
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repo.setSessionContext(null, null)
            repo.clearCache()
            prefs.clearSession()
            _filters.value = BoardFilterState()
            _exportState.value = ExportUiState()
            _savedExports.value = emptyList()
            _authError.value = null
            _route.value = GembaRoute.SignIn
        }
    }

    // --- Task Detail Observations ---

    fun observeTask(taskId: String): Flow<TaskSummary?> {
        val sn = currentUser.value?.staffNumber ?: return flowOf(null)
        return repo.observeTaskDetail(sn, taskId)
    }

    fun observeComments(taskId: String): Flow<List<TaskCommentEntity>> = repo.observeComments(taskId)
    fun observeAttachments(taskId: String): Flow<List<TaskAttachmentEntity>> = repo.observeAttachments(taskId)
    fun observeHistory(taskId: String): Flow<List<TaskHistoryEntity>> = repo.observeHistory(taskId)

    // --- Task Actions ---

    fun createTask(title: String, description: String? = null, dueDateMillis: Long, onCreated: (String) -> Unit) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            when (val res = repo.createTask(actor, title, dueDateMillis, isOnline.value, description = description)) {
                is BackendResult.Success -> {
                    res.notice?.let { emitMessage(it) }
                    res.refreshError?.let { emitMessage(it, isError = true) }
                    onCreated(res.data)
                    _route.value = GembaRoute.TaskDetail(res.data)
                }
                is BackendResult.Error -> emitMessage(res.message, isError = true)
            }
        }
    }

    fun editTaskHeader(taskId: String, title: String, description: String? = null, dueDateMillis: Long) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            handleResult(repo.editTaskHeader(actor, taskId, title, dueDateMillis, isOnline.value, newDescription = description))
        }
    }

    fun pickUpTask(taskId: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.pickUpTask(actor, taskId, isOnline.value)) }
    }

    fun addComment(taskId: String, text: String, onSuccess: () -> Unit = {}) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            when (val res = repo.addComment(actor, taskId, text, isOnline.value)) {
                is BackendResult.Success -> {
                    res.notice?.let { emitMessage(it) }
                    res.refreshError?.let { emitMessage(it, isError = true) }
                    onSuccess()
                }
                is BackendResult.Error -> emitMessage(res.message, isError = true)
            }
        }
    }

    fun addAttachment(taskId: String, uri: Uri) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.addAttachment(actor, taskId, uri)) }
    }

    fun suspendTask(taskId: String, reason: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.suspendTask(actor, taskId, reason, isOnline.value)) }
    }

    fun assignOrReassign(taskId: String, assigneeStaffNumbers: List<String>) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.assignOrReassignTask(actor, taskId, assigneeStaffNumbers, isOnline.value)) }
    }

    fun markComplete(taskId: String, workOrderNumber: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.markComplete(actor, taskId, workOrderNumber, isOnline.value)) }
    }

    fun acceptTask(taskId: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.acceptTask(actor, taskId, isOnline.value)) }
    }

    fun resolveTask(taskId: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.resolveTask(actor, taskId, isOnline.value)) }
    }

    fun modifyTask(taskId: String, newDueDateMillis: Long, comment: String, reassignees: List<String>) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            handleResult(repo.modifyTask(actor, taskId, newDueDateMillis, comment, reassignees, isOnline.value))
        }
    }

    fun reopenTask(taskId: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.reopenTask(actor, taskId, isOnline.value)) }
    }

    // --- Staff & Roles ---

    fun proposeOrAddStaff(staffNumber: String, name: String, addDirectly: Boolean, onDone: (Boolean) -> Unit) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            when (val res = repo.proposeOrAddStaff(actor, staffNumber, name, addDirectly, isOnline.value)) {
                is BackendResult.Success -> {
                    res.notice?.let { emitMessage(it) }
                    res.refreshError?.let { emitMessage(it, isError = true) }
                    onDone(true)
                }
                is BackendResult.Error -> {
                    emitMessage(res.message, isError = true, duplicateStaffNumber = res.duplicateStaffNumber)
                    onDone(false)
                }
            }
        }
    }

    fun reviewStaffProposal(targetStaffNumber: String, approve: Boolean) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.reviewStaffProposal(actor, targetStaffNumber, approve, isOnline.value)) }
    }

    fun removeStaff(targetStaffNumber: String) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch { handleResult(repo.removeStaff(actor, targetStaffNumber, isOnline.value)) }
    }

    fun issueCode(targetStaffNumber: String, purpose: CodePurpose) {
        viewModelScope.launch {
            when (val res = repo.issueOneTimeCode(targetStaffNumber, purpose, isOnline.value)) {
                is BackendResult.Success -> _issuedCode.value = res.data
                is BackendResult.Error -> emitMessage(res.message, isError = true)
            }
        }
    }

    fun dismissIssuedCode() {
        _issuedCode.value = null
    }

    fun setStaffRole(targetStaffNumber: String, roleKind: EffectiveRole, enabled: Boolean, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            when (val res = repo.setStaffRoleFlag(targetStaffNumber, roleKind, enabled)) {
                is BackendResult.Success -> {
                    res.notice?.let { emitMessage(it) }
                    res.refreshError?.let { emitMessage(it, isError = true) }
                    onDone(true)
                }
                is BackendResult.Error -> {
                    emitMessage(res.message, isError = true)
                    onDone(false)
                }
            }
        }
    }

    // --- Alerts ---

    fun openAlert(alert: AlertEntity) {
        viewModelScope.launch {
            val res = repo.markAlertRead(alert.id)
            handleResult(res)
            when {
                alert.taskId != null -> {
                    val user = currentUser.value
                    val hasTask = user != null && visibleTasks.value.any { it.id == alert.taskId }
                    if (hasTask) {
                        _route.value = GembaRoute.TaskDetail(alert.taskId)
                    } else {
                        emitMessage("This task is not available to you.", isError = true)
                    }
                }
                alert.relatedStaffNumber != null -> _route.value = GembaRoute.StaffList(alert.relatedStaffNumber)
            }
        }
    }

    fun markAllAlertsRead() {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            val res = repo.markAllAlertsRead(actor)
            handleResult(res)
        }
    }

    // --- Offline Queue ---

    fun syncOfflineQueue() {
        if (!isOnline.value || _isSyncingQueue.value) return
        viewModelScope.launch {
            _isSyncingQueue.value = true
            val notices = repo.syncPendingQueue()
            _isSyncingQueue.value = false
            notices.forEach { msg ->
                val isErr = msg.contains("Already", ignoreCase = true) || msg.contains("Only ", ignoreCase = true)
                emitMessage(msg, isError = isErr)
            }
            refreshData(isManual = false)
        }
    }

    fun dismissQueueNotice(id: Long) {
        viewModelScope.launch { repo.dismissQueueNotice(id) }
    }

    // --- Export ---

    fun runExport(filters: ExportFilters) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            _exportState.value = ExportUiState(isExporting = true, progress = 0.04f)
            val res = repo.exportWorkHistory(actor, filters, isOnline.value) { p ->
                if (currentUser.value?.staffNumber == actor) {
                    _exportState.update { it.copy(progress = p) }
                }
            }
            if (currentUser.value?.staffNumber != actor) return@launch
            when (res) {
                is BackendResult.Success -> {
                    _exportState.value = ExportUiState(
                        isExporting = false,
                        progress = 1f,
                        readyZipFile = res.data,
                    )
                    loadSavedExportsFor(actor)
                }
                is BackendResult.Error -> _exportState.value = ExportUiState(
                    isExporting = false,
                    progress = 0f,
                    error = res.message,
                )
            }
        }
    }

    fun resetExportState() {
        _exportState.value = ExportUiState()
    }

    fun refreshSavedExports() {
        val actor = currentUser.value?.staffNumber
        if (actor == null) {
            _savedExports.value = emptyList()
            return
        }
        viewModelScope.launch {
            loadSavedExportsFor(actor)
        }
    }

    private suspend fun loadSavedExportsFor(staffNumber: String) {
        val files = withContext(Dispatchers.IO) {
            val exportDir = GembaExportBuilder.userExportDir(app, staffNumber)
            if (!exportDir.exists() || !exportDir.isDirectory) {
                emptyList()
            } else {
                exportDir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".zip", ignoreCase = true) }
                    ?.sortedByDescending { it.lastModified() }
                    .orEmpty()
            }
        }
        if (currentUser.value?.staffNumber == staffNumber) {
            _savedExports.value = files
        }
    }

    fun deleteSavedExport(file: File) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                runCatching {
                    val exportDir = GembaExportBuilder.userExportDir(app, actor).canonicalFile
                    val target = file.canonicalFile
                    val allowedPrefix = exportDir.path + File.separator
                    if (target.path.startsWith(allowedPrefix) && target.isFile) {
                        target.delete()
                    } else {
                        false
                    }
                }.getOrDefault(false)
            }
            if (currentUser.value?.staffNumber != actor) return@launch
            if (deleted) {
                emitMessage("Deleted ${file.name}")
            } else {
                emitMessage("Could not delete ${file.name}", isError = true)
            }
            loadSavedExportsFor(actor)
        }
    }

    fun copyZipToUri(zipFile: File, targetUri: Uri) {
        val actor = currentUser.value?.staffNumber ?: return
        viewModelScope.launch {
            try {
                val allowed = withContext(Dispatchers.IO) {
                    val exportDir = GembaExportBuilder.userExportDir(app, actor).canonicalFile
                    val target = zipFile.canonicalFile
                    val ok = target.path.startsWith(exportDir.path + File.separator) && target.isFile
                    if (ok) {
                        app.contentResolver.openOutputStream(targetUri)?.use { out ->
                            target.inputStream().use { input -> input.copyTo(out) }
                        }
                    }
                    ok
                }
                if (allowed) {
                    emitMessage("ZIP saved: ${zipFile.name}")
                } else {
                    emitMessage("This export does not belong to your profile.", isError = true)
                }
            } catch (e: Exception) {
                emitMessage("Could not save ZIP: ${e.message}", isError = true)
            }
        }
    }

    // --- Helpers ---

    private fun handleResult(result: BackendResult<*>) {
        when (result) {
            is BackendResult.Success -> {
                result.notice?.let { emitMessage(it) }
                result.refreshError?.let { emitMessage(it, isError = true) }
            }
            is BackendResult.Error -> emitMessage(result.message, isError = true)
        }
    }

    private fun emitMessage(text: String, isError: Boolean = false, duplicateStaffNumber: String? = null) {
        _messages.tryEmit(GembaUiMessage(text, isError, duplicateStaffNumber))
    }

    private fun serializeRoute(route: GembaRoute): String? = when (route) {
        is GembaRoute.TaskBoard -> "board"
        is GembaRoute.TaskDetail -> "task:${route.taskId}"
        is GembaRoute.AlertsInbox -> "alerts"
        is GembaRoute.StaffList -> "staff"
        is GembaRoute.RolesManagement -> "roles"
        is GembaRoute.SavedExports -> "exports"
        else -> null
    }

    private fun deserializeRoute(raw: String?): GembaRoute? = when {
        raw == null -> null
        raw == "board" -> GembaRoute.TaskBoard
        raw.startsWith("task:") -> GembaRoute.TaskDetail(raw.removePrefix("task:"))
        raw == "alerts" -> GembaRoute.AlertsInbox
        raw == "staff" -> GembaRoute.StaffList()
        raw == "roles" -> GembaRoute.RolesManagement
        raw == "exports" -> GembaRoute.SavedExports
        else -> null
    }

    fun currentDateTimeLabel(): String = EatDateTime.formatDateTime(System.currentTimeMillis())
}

package com.example.data.remote

import com.example.BuildConfig
import com.example.core.time.EatDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

sealed class SupabaseResult<out T> {
    data class Success<T>(val data: T) : SupabaseResult<T>()
    data class Failure(
        val message: String,
        val errorCode: String? = null,
        val httpStatus: Int? = null,
        val attemptsRemaining: Int? = null,
        val isUnauthorized: Boolean = false,
        val isConflict: Boolean = false,
    ) : SupabaseResult<Nothing>()
}

data class RemoteStaffSession(
    val token: String,
    val expiresAtMillis: Long,
    val staffId: String,
    val staffNumber: String,
    val fullName: String,
    val accessStartMillis: Long,
    val roles: List<String>,
)

data class RemoteIssuedCode(
    val staffNumber: String,
    val fullName: String,
    val purpose: String, // activation | reset
    val code: String,
    val expiresAtMillis: Long,
)

data class RemoteStaffDirectoryRow(
    val id: String,
    val staffNumber: String,
    val fullName: String,
    val createdAtMillis: Long,
)

data class RemoteAccessPeriodRow(
    val id: String,
    val staffId: String,
    val status: String, // pending | active | declined | removed
    val proposedBy: String?,
    val approvedBy: String?,
    val startAtMillis: Long,
    val endAtMillis: Long?,
    val createdAtMillis: Long,
)

data class RemoteUserRoleRow(
    val staffId: String,
    val role: String, // staff | supervisor | assistant_manager | owner
)

data class RemoteTaskRow(
    val id: String,
    val title: String,
    val description: String? = null,
    val dueDateMillis: Long,
    val status: String,
    val createdBy: String,
    val createdAtMillis: Long,
)

data class RemoteTaskAssignmentRow(
    val taskId: String,
    val staffId: String,
    val assignedBy: String,
    val assignedAtMillis: Long,
    val active: Boolean,
)

data class RemoteTaskWorkerRow(
    val taskId: String,
    val staffId: String,
    val pickedAtMillis: Long,
)

data class RemoteTaskCompletionRow(
    val id: String,
    val taskId: String,
    val workOrderNumber: String,
    val completedBy: String,
    val completedAtMillis: Long,
    val voidedAtMillis: Long?,
)

data class RemoteTaskCommentRow(
    val id: String,
    val taskId: String,
    val authorId: String,
    val body: String,
    val createdAtMillis: Long,
)

data class RemoteTaskAttachmentRow(
    val id: String,
    val taskId: String,
    val commentId: String?,
    val uploadedBy: String,
    val storagePath: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val createdAtMillis: Long,
)

data class RemoteTaskHistoryRow(
    val id: String,
    val taskId: String,
    val actorId: String?,
    val eventType: String,
    val detailsJson: String,
    val createdAtMillis: Long,
)

data class RemoteAlertRow(
    val id: String,
    val recipientId: String,
    val taskId: String?,
    val alertType: String,
    val message: String,
    val readAtMillis: Long?,
    val createdAtMillis: Long,
)

data class SupabaseSnapshot(
    val staffDirectory: List<RemoteStaffDirectoryRow>,
    val accessPeriods: List<RemoteAccessPeriodRow>,
    val userRoles: List<RemoteUserRoleRow>,
    val tasks: List<RemoteTaskRow>,
    val assignments: List<RemoteTaskAssignmentRow>,
    val workers: List<RemoteTaskWorkerRow>,
    val completions: List<RemoteTaskCompletionRow>,
    val comments: List<RemoteTaskCommentRow>,
    val attachments: List<RemoteTaskAttachmentRow>,
    val history: List<RemoteTaskHistoryRow>,
    val alerts: List<RemoteAlertRow>,
)

/**
 * OkHttp client for Gemba's Supabase backend:
 * - Edge Function `gemba-auth` for staff-number + 4-digit PIN sign-in, activation/reset, refresh
 * - PostgREST tables under strict RLS
 * - Security-definer RPC functions for state transitions, staff, roles, alerts, and export logs
 * - Private `task-files` Storage bucket for photos, videos, and PDFs
 *
 * Uses only BuildConfig.SUPABASE_URL and BuildConfig.SUPABASE_ANON_KEY (never service-role keys).
 */
class SupabaseApi {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val baseUrl: String
        get() = BuildConfig.SUPABASE_URL.trim().trim('"').trimEnd('/')

    val anonKey: String
        get() = BuildConfig.SUPABASE_ANON_KEY.trim().trim('"')

    val isConfigured: Boolean
        get() = (baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) &&
            anonKey.isNotEmpty() &&
            !anonKey.equals("YOUR_SUPABASE_ANON_KEY", ignoreCase = true)

    // --- gemba-auth Edge Function ---

    suspend fun signIn(staffNumber: String, pin: String): SupabaseResult<RemoteStaffSession> =
        callAuth(
            JSONObject()
                .put("action", "sign_in")
                .put("staff_number", staffNumber.trim())
                .put("pin", pin.trim()),
            bearerToken = null,
        )

    suspend fun setPinWithCode(
        staffNumber: String,
        code: String,
        newPin: String,
    ): SupabaseResult<RemoteStaffSession> =
        callAuth(
            JSONObject()
                .put("action", "set_pin")
                .put("staff_number", staffNumber.trim())
                .put("code", code.trim())
                .put("new_pin", newPin.trim()),
            bearerToken = null,
        )

    suspend fun refreshSession(token: String): SupabaseResult<RemoteStaffSession> =
        callAuth(
            JSONObject().put("action", "refresh"),
            bearerToken = token,
        )

    private suspend fun callAuth(
        payload: JSONObject,
        bearerToken: String?,
    ): SupabaseResult<RemoteStaffSession> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext notConfigured()
        val reqBuilder = Request.Builder()
            .url("$baseUrl/functions/v1/gemba-auth")
            .header("Content-Type", "application/json")
            .header("apikey", anonKey)
            .post(payload.toString().toRequestBody(jsonMedia))
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = parseJsonObject(raw)
                if (!resp.isSuccessful || json?.optBoolean("ok", false) != true) {
                    val code = json?.optString("error")?.takeIf { it.isNotBlank() } ?: "AUTH_ERROR"
                    val attempts = if (json != null && json.has("attempts_remaining") && !json.isNull("attempts_remaining")) {
                        json.optInt("attempts_remaining")
                    } else null
                    return@withContext SupabaseResult.Failure(
                        message = friendlyAuthError(code, attempts),
                        errorCode = code,
                        httpStatus = resp.code,
                        attemptsRemaining = attempts,
                        isUnauthorized = resp.code == 401 || code == "INACTIVE" || code == "UNAUTHORIZED",
                    )
                }

                val staff = json.optJSONObject("staff")
                    ?: return@withContext SupabaseResult.Failure("Unexpected sign-in response from server.")
                val rolesArray = json.optJSONArray("roles") ?: JSONArray()
                val roles = (0 until rolesArray.length()).mapNotNull { rolesArray.optString(it).takeIf(String::isNotBlank) }
                val token = json.optString("token")
                if (token.isBlank()) {
                    return@withContext SupabaseResult.Failure("Server did not return a session token.")
                }

                SupabaseResult.Success(
                    RemoteStaffSession(
                        token = token,
                        expiresAtMillis = parseIsoMillis(json.optString("expires_at"))
                            ?: (System.currentTimeMillis() + 12 * 60 * 60_000L),
                        staffId = staff.optString("id"),
                        staffNumber = staff.optString("staff_number"),
                        fullName = staff.optString("full_name"),
                        accessStartMillis = parseIsoMillis(staff.optString("access_start_at"))
                            ?: System.currentTimeMillis(),
                        roles = roles,
                    )
                )
            }
        } catch (_: IOException) {
            SupabaseResult.Failure("Could not reach the server. Check your internet connection.", errorCode = "NETWORK")
        }
    }

    // --- Full RLS Snapshot Sync ---

    suspend fun fetchSnapshot(token: String): SupabaseResult<SupabaseSnapshot> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext notConfigured()

        fun <T> unwrapOrNull(res: SupabaseResult<T>, onError: (SupabaseResult.Failure) -> Unit): T? {
            return when (res) {
                is SupabaseResult.Success -> res.data
                is SupabaseResult.Failure -> {
                    onError(res)
                    null
                }
            }
        }

        var firstError: SupabaseResult.Failure? = null
        fun capture(err: SupabaseResult.Failure) {
            if (firstError == null) firstError = err
        }

        val staffArr = unwrapOrNull(getArray(token, "staff_directory?select=id,staff_number,full_name,created_at&order=full_name.asc"), ::capture)
            ?: return@withContext firstError!!
        val periodsArr = unwrapOrNull(getArray(token, "staff_access_periods?select=id,staff_id,status,proposed_by,approved_by,start_at,end_at,created_at&order=created_at.desc"), ::capture)
            ?: return@withContext firstError!!
        val rolesArr = unwrapOrNull(getArray(token, "user_roles?select=staff_id,role"), ::capture)
            ?: return@withContext firstError!!
        val tasksArr = unwrapOrNull(getArray(token, "tasks?select=id,title,description,due_date,status,created_by,created_at&order=created_at.desc&limit=500"), ::capture)
            ?: return@withContext firstError!!
        val assignArr = unwrapOrNull(getArray(token, "task_assignments?select=task_id,staff_id,assigned_by,assigned_at,active"), ::capture)
            ?: return@withContext firstError!!
        val workersArr = unwrapOrNull(getArray(token, "task_workers?select=task_id,staff_id,picked_at"), ::capture)
            ?: return@withContext firstError!!
        val compArr = unwrapOrNull(getArray(token, "task_completions?select=id,task_id,work_order_number,completed_by,completed_at,voided_at&order=completed_at.desc"), ::capture)
            ?: return@withContext firstError!!
        val commArr = unwrapOrNull(getArray(token, "task_comments?select=id,task_id,author_id,body,created_at&order=created_at.asc"), ::capture)
            ?: return@withContext firstError!!
        val attArr = unwrapOrNull(getArray(token, "task_attachments?select=id,task_id,comment_id,uploaded_by,storage_path,file_name,mime_type,size_bytes,created_at&order=created_at.desc"), ::capture)
            ?: return@withContext firstError!!
        val histArr = unwrapOrNull(getArray(token, "task_history?select=id,task_id,actor_id,event_type,details,created_at&order=created_at.desc&limit=1000"), ::capture)
            ?: return@withContext firstError!!
        val alertsArr = unwrapOrNull(getArray(token, "alerts?select=id,recipient_id,task_id,alert_type,message,read_at,created_at&order=created_at.desc&limit=200"), ::capture)
            ?: return@withContext firstError!!

        SupabaseResult.Success(
            SupabaseSnapshot(
                staffDirectory = staffArr.mapObjects { o ->
                    RemoteStaffDirectoryRow(
                        id = o.optString("id"),
                        staffNumber = o.optString("staff_number"),
                        fullName = o.optString("full_name"),
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
                accessPeriods = periodsArr.mapObjects { o ->
                    RemoteAccessPeriodRow(
                        id = o.optString("id"),
                        staffId = o.optString("staff_id"),
                        status = o.optString("status"),
                        proposedBy = o.optNullableString("proposed_by"),
                        approvedBy = o.optNullableString("approved_by"),
                        startAtMillis = parseIsoMillis(o.optString("start_at")) ?: System.currentTimeMillis(),
                        endAtMillis = o.optNullableString("end_at")?.let(::parseIsoMillis),
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
                userRoles = rolesArr.mapObjects { o ->
                    RemoteUserRoleRow(
                        staffId = o.optString("staff_id"),
                        role = o.optString("role"),
                    )
                },
                tasks = tasksArr.mapObjects { o ->
                    RemoteTaskRow(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        description = o.optNullableString("description"),
                        dueDateMillis = parsePgDateMillis(o.optString("due_date")) ?: System.currentTimeMillis(),
                        status = o.optString("status"),
                        createdBy = o.optString("created_by"),
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
                assignments = assignArr.mapObjects { o ->
                    RemoteTaskAssignmentRow(
                        taskId = o.optString("task_id"),
                        staffId = o.optString("staff_id"),
                        assignedBy = o.optString("assigned_by"),
                        assignedAtMillis = parseIsoMillis(o.optString("assigned_at")) ?: System.currentTimeMillis(),
                        active = o.optBoolean("active", true),
                    )
                },
                workers = workersArr.mapObjects { o ->
                    RemoteTaskWorkerRow(
                        taskId = o.optString("task_id"),
                        staffId = o.optString("staff_id"),
                        pickedAtMillis = parseIsoMillis(o.optString("picked_at")) ?: System.currentTimeMillis(),
                    )
                },
                completions = compArr.mapObjects { o ->
                    RemoteTaskCompletionRow(
                        id = o.optString("id"),
                        taskId = o.optString("task_id"),
                        workOrderNumber = o.optString("work_order_number"),
                        completedBy = o.optString("completed_by"),
                        completedAtMillis = parseIsoMillis(o.optString("completed_at")) ?: System.currentTimeMillis(),
                        voidedAtMillis = o.optNullableString("voided_at")?.let(::parseIsoMillis),
                    )
                },
                comments = commArr.mapObjects { o ->
                    RemoteTaskCommentRow(
                        id = o.optString("id"),
                        taskId = o.optString("task_id"),
                        authorId = o.optString("author_id"),
                        body = o.optString("body"),
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
                attachments = attArr.mapObjects { o ->
                    RemoteTaskAttachmentRow(
                        id = o.optString("id"),
                        taskId = o.optString("task_id"),
                        commentId = o.optNullableString("comment_id"),
                        uploadedBy = o.optString("uploaded_by"),
                        storagePath = o.optString("storage_path"),
                        fileName = o.optString("file_name"),
                        mimeType = o.optString("mime_type"),
                        sizeBytes = o.optLong("size_bytes", 0L),
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
                history = histArr.mapObjects { o ->
                    RemoteTaskHistoryRow(
                        id = o.optString("id"),
                        taskId = o.optString("task_id"),
                        actorId = o.optNullableString("actor_id"),
                        eventType = o.optString("event_type"),
                        detailsJson = o.optJSONObject("details")?.toString() ?: "{}",
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
                alerts = alertsArr.mapObjects { o ->
                    RemoteAlertRow(
                        id = o.optString("id"),
                        recipientId = o.optString("recipient_id"),
                        taskId = o.optNullableString("task_id"),
                        alertType = o.optString("alert_type"),
                        message = o.optString("message"),
                        readAtMillis = o.optNullableString("read_at")?.let(::parseIsoMillis),
                        createdAtMillis = parseIsoMillis(o.optString("created_at")) ?: System.currentTimeMillis(),
                    )
                },
            )
        )
    }

    // --- Direct PostgREST Inserts (RLS-enforced) ---

    suspend fun createTask(
        token: String,
        title: String,
        description: String? = null,
        dueDateMillis: Long,
        createdByStaffId: String,
    ): SupabaseResult<String> = postRowReturnId(
        token = token,
        table = "tasks",
        body = JSONObject()
            .put("title", title.trim())
            .put("description", description?.trim()?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            .put("due_date", formatPgDate(dueDateMillis))
            .put("status", "open")
            .put("created_by", createdByStaffId),
    )

    suspend fun insertComment(
        token: String,
        taskId: String,
        authorStaffId: String,
        bodyText: String,
    ): SupabaseResult<String> = postRowReturnId(
        token = token,
        table = "task_comments",
        body = JSONObject()
            .put("task_id", taskId)
            .put("author_id", authorStaffId)
            .put("body", bodyText.trim()),
    )

    suspend fun insertAttachmentMetadata(
        token: String,
        taskId: String,
        commentId: String?,
        uploadedByStaffId: String,
        storagePath: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
    ): SupabaseResult<String> = postRowReturnId(
        token = token,
        table = "task_attachments",
        body = JSONObject().apply {
            put("task_id", taskId)
            if (!commentId.isNullOrBlank()) put("comment_id", commentId)
            put("uploaded_by", uploadedByStaffId)
            put("storage_path", storagePath)
            put("file_name", fileName)
            put("mime_type", mimeType)
            put("size_bytes", sizeBytes)
        },
    )

    // --- Private Storage Bucket: task-files ---

    suspend fun uploadTaskFile(
        token: String,
        storagePath: String,
        file: File,
        mimeType: String,
    ): SupabaseResult<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext notConfigured()
        val encodedPath = storagePath.split("/").joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        val body = file.readBytes().toRequestBody(mimeType.toMediaType())
        val req = Request.Builder()
            .url("$baseUrl/storage/v1/object/task-files/$encodedPath")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", mimeType)
            .header("x-upsert", "false")
            .post(body)
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    return@withContext failureFromResponse(resp.code, raw, "Could not upload attachment.")
                }
                SupabaseResult.Success(Unit)
            }
        } catch (_: IOException) {
            SupabaseResult.Failure("Upload failed. Check your connection and try again.", errorCode = "NETWORK")
        }
    }

    suspend fun downloadTaskFile(
        token: String,
        storagePath: String,
        destination: File,
    ): SupabaseResult<File> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext notConfigured()
        val encodedPath = storagePath.split("/").joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        val req = Request.Builder()
            .url("$baseUrl/storage/v1/object/authenticated/task-files/$encodedPath")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext failureFromResponse(resp.code, resp.body?.string().orEmpty(), "Could not download file.")
                }
                destination.parentFile?.mkdirs()
                resp.body?.byteStream()?.use { input ->
                    destination.outputStream().use { out -> input.copyTo(out) }
                } ?: return@withContext SupabaseResult.Failure("Empty file returned from server.")
                SupabaseResult.Success(destination)
            }
        } catch (_: IOException) {
            SupabaseResult.Failure("Download failed. Check your connection.", errorCode = "NETWORK")
        }
    }

    // --- RPC Functions ---

    suspend fun issueAuthCode(
        token: String,
        staffNumber: String,
        purpose: String, // activation | reset
    ): SupabaseResult<RemoteIssuedCode> = withContext(Dispatchers.IO) {
        val raw = postRpcRaw(
            token,
            "issue_auth_code",
            JSONObject()
                .put("p_staff_number", staffNumber.trim())
                .put("p_purpose", purpose),
        )
        when (raw) {
            is SupabaseResult.Failure -> raw
            is SupabaseResult.Success -> {
                val obj = parseJsonObject(raw.data)
                    ?: return@withContext SupabaseResult.Failure("Could not parse issued code response.")
                SupabaseResult.Success(
                    RemoteIssuedCode(
                        staffNumber = obj.optString("staff_number"),
                        fullName = obj.optString("full_name"),
                        purpose = obj.optString("purpose", purpose),
                        code = obj.optString("code"),
                        expiresAtMillis = parseIsoMillis(obj.optString("expires_at"))
                            ?: (System.currentTimeMillis() + 30 * 60_000L),
                    )
                )
            }
        }
    }

    suspend fun proposeStaff(token: String, staffNumber: String, fullName: String): SupabaseResult<Unit> =
        postRpcUnit(token, "propose_staff", JSONObject().put("p_staff_number", staffNumber.trim()).put("p_full_name", fullName.trim()))

    suspend fun addStaffDirect(token: String, staffNumber: String, fullName: String): SupabaseResult<Unit> =
        postRpcUnit(token, "add_staff_direct", JSONObject().put("p_staff_number", staffNumber.trim()).put("p_full_name", fullName.trim()))

    suspend fun reviewStaffProposal(token: String, periodId: String, approve: Boolean): SupabaseResult<Unit> =
        postRpcUnit(token, "review_staff_proposal", JSONObject().put("p_period_id", periodId).put("p_approve", approve))

    suspend fun removeStaff(token: String, staffId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "remove_staff", JSONObject().put("p_staff_id", staffId))

    suspend fun setStaffRole(token: String, staffId: String, role: String, enabled: Boolean): SupabaseResult<Unit> =
        postRpcUnit(token, "set_staff_role", JSONObject().put("p_staff_id", staffId).put("p_role", role).put("p_enabled", enabled))

    suspend fun pickUpTask(token: String, taskId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "pick_up_task", JSONObject().put("p_task_id", taskId))

    suspend fun assignTask(token: String, taskId: String, staffId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "assign_task", JSONObject().put("p_task_id", taskId).put("p_staff_id", staffId))

    suspend fun modifyTask(token: String, taskId: String, title: String, dueDateMillis: Long): SupabaseResult<Unit> =
        postRpcUnit(
            token,
            "modify_task",
            JSONObject()
                .put("p_task_id", taskId)
                .put("p_title", title.trim())
                .put("p_due_date", formatPgDate(dueDateMillis)),
        )

    suspend fun suspendTask(token: String, taskId: String, reason: String): SupabaseResult<Unit> =
        postRpcUnit(token, "suspend_task", JSONObject().put("p_task_id", taskId).put("p_reason", reason.trim()))

    suspend fun markTaskComplete(token: String, taskId: String, workOrderNumber: String): SupabaseResult<Unit> =
        postRpcUnit(
            token,
            "mark_task_complete",
            JSONObject()
                .put("p_task_id", taskId)
                .put("p_work_order_number", workOrderNumber.trim()),
        )

    suspend fun acceptTask(token: String, taskId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "accept_task", JSONObject().put("p_task_id", taskId))

    suspend fun resolveTask(token: String, taskId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "resolve_task", JSONObject().put("p_task_id", taskId))

    suspend fun editTaskHeader(
        token: String,
        taskId: String,
        title: String,
        description: String? = null,
        dueDateMillis: Long,
    ): SupabaseResult<Unit> =
        postRpcUnit(
            token,
            "edit_task_header",
            JSONObject()
                .put("p_task_id", taskId)
                .put("p_title", title.trim())
                .put("p_due_date", formatPgDate(dueDateMillis))
                .put("p_description", description?.trim() ?: ""),
        )

    suspend fun reopenTask(token: String, taskId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "reopen_task", JSONObject().put("p_task_id", taskId))

    suspend fun markAlertRead(token: String, alertId: String): SupabaseResult<Unit> =
        postRpcUnit(token, "mark_alert_read", JSONObject().put("p_alert_id", alertId))

    suspend fun markAllAlertsRead(token: String): SupabaseResult<Unit> =
        postRpcUnit(token, "mark_all_alerts_read", JSONObject())

    suspend fun logExport(token: String, filters: JSONObject): SupabaseResult<Unit> =
        postRpcUnit(token, "log_export", JSONObject().put("p_filters", filters))

    // --- HTTP Helpers ---

    private suspend fun getArray(token: String, pathAndQuery: String): SupabaseResult<JSONArray> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/$pathAndQuery")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext failureFromResponse(resp.code, raw, "Could not load data from server.")
                    }
                    val arr = try {
                        JSONArray(raw.ifBlank { "[]" })
                    } catch (_: Exception) {
                        return@withContext SupabaseResult.Failure("Unexpected data format from server.")
                    }
                    SupabaseResult.Success(arr)
                }
            } catch (_: IOException) {
                SupabaseResult.Failure("Could not reach the server. Check your internet connection.", errorCode = "NETWORK")
            }
        }

    private suspend fun postRowReturnId(
        token: String,
        table: String,
        body: JSONObject,
    ): SupabaseResult<String> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext notConfigured()
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/$table?select=id")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext failureFromResponse(resp.code, raw, "Could not save changes.")
                }
                val id = try {
                    val arr = JSONArray(raw)
                    if (arr.length() > 0) arr.optJSONObject(0)?.optString("id").orEmpty() else ""
                } catch (_: Exception) {
                    ""
                }
                if (id.isBlank()) {
                    SupabaseResult.Failure("Server saved record without returning an ID.")
                } else {
                    SupabaseResult.Success(id)
                }
            }
        } catch (_: IOException) {
            SupabaseResult.Failure("Could not reach the server. Check your internet connection.", errorCode = "NETWORK")
        }
    }

    private suspend fun postRpcUnit(
        token: String,
        rpcName: String,
        body: JSONObject,
    ): SupabaseResult<Unit> {
        return when (val res = postRpcRaw(token, rpcName, body)) {
            is SupabaseResult.Success -> SupabaseResult.Success(Unit)
            is SupabaseResult.Failure -> res
        }
    }

    private suspend fun postRpcRaw(
        token: String,
        rpcName: String,
        body: JSONObject,
    ): SupabaseResult<String> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext notConfigured()
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/$rpcName")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext failureFromResponse(resp.code, raw, "Action could not be completed.")
                }
                SupabaseResult.Success(raw)
            }
        } catch (_: IOException) {
            SupabaseResult.Failure("Could not reach the server. Check your internet connection.", errorCode = "NETWORK")
        }
    }

    private fun failureFromResponse(code: Int, raw: String, fallback: String): SupabaseResult.Failure {
        val json = parseJsonObject(raw)
        val serverMsg = json?.optString("message")?.takeIf { it.isNotBlank() }
            ?: json?.optString("error")?.takeIf { it.isNotBlank() }
            ?: json?.optString("hint")?.takeIf { it.isNotBlank() }
        val pgCode = json?.optString("code")?.takeIf { it.isNotBlank() }
        val displayMsg = when {
            pgCode == "PGRST202" || (serverMsg?.contains("Could not find the function", ignoreCase = true) == true) ->
                "This action needs the latest safe SQL migration run in Supabase (safe_migration_gemba_sync.sql / safe_migration_task_description.sql)."
            code == 401 -> "Your session expired. Sign in again."
            !serverMsg.isNullOrBlank() -> serverMsg
            else -> fallback
        }
        val isConflict = displayMsg.contains("Already", ignoreCase = true) ||
            displayMsg.contains("must be accepted", ignoreCase = true) ||
            displayMsg.contains("must be marked complete", ignoreCase = true) ||
            displayMsg.contains("no longer pending", ignoreCase = true)
        return SupabaseResult.Failure(
            message = displayMsg,
            errorCode = pgCode,
            httpStatus = code,
            isUnauthorized = code == 401,
            isConflict = isConflict,
        )
    }

    private fun notConfigured(): SupabaseResult.Failure = SupabaseResult.Failure(
        message = "Supabase is not configured in this build. Set SUPABASE_URL and SUPABASE_ANON_KEY in AI Studio Secrets.",
        errorCode = "NOT_CONFIGURED",
    )

    private fun friendlyAuthError(code: String, attemptsRemaining: Int?): String {
        if (code == "INVALID_CREDENTIALS" && attemptsRemaining != null) {
            return "Wrong PIN. $attemptsRemaining attempt${if (attemptsRemaining == 1) "" else "s"} left before lockout."
        }
        return when (code) {
            "INVALID_CREDENTIALS" -> "Wrong staff number or 4-digit PIN."
            "LOCKED" -> "This account is locked after 5 wrong attempts. Ask a Supervisor or Assistant Manager for a reset code."
            "NO_PIN_SET" -> "No PIN is set for this account yet. Tap Activate account with your 6-digit code."
            "INACTIVE" -> "Your access is inactive or has been removed. Ask a supervisor."
            "INVALID_CODE" -> "That code is invalid, already used, or expired. Ask for a new code."
            "INVALID_PIN" -> "PIN must be exactly 4 digits."
            "INVALID_INPUT" -> "Check your staff number, 6-digit code, and 4-digit PIN."
            "SERVER_MISCONFIGURED" -> "Server auth function is missing required secrets."
            "UNAUTHORIZED" -> "Your session expired. Sign in again."
            else -> "Sign-in failed. Please try again."
        }
    }

    private fun parseJsonObject(raw: String): JSONObject? {
        if (raw.isBlank()) return null
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> {
        val list = ArrayList<T>(length())
        for (i in 0 until length()) {
            val obj = optJSONObject(i) ?: continue
            list.add(transform(obj))
        }
        return list
    }

    companion object {
        fun formatPgDate(epochMillis: Long): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).apply {
                timeZone = EatDateTime.NAIROBI_TZ
            }.format(java.util.Date(epochMillis))
        }

        fun parsePgDateMillis(raw: String): Long? {
            val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(raw.trim()) ?: return null
            val (y, m, d) = match.destructured
            return Calendar.getInstance(EatDateTime.NAIROBI_TZ).apply {
                set(Calendar.YEAR, y.toInt())
                set(Calendar.MONTH, m.toInt() - 1)
                set(Calendar.DAY_OF_MONTH, d.toInt())
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }.timeInMillis
        }

        /**
         * API 24-safe ISO-8601 timestamp parser for Postgres timestamptz strings
         * such as `2026-12-22T14:30:05.123456+00:00` or `2026-12-22T14:30:05Z`.
         */
        fun parseIsoMillis(raw: String): Long? {
            val s = raw.trim()
            if (s.isEmpty() || s == "null") return null
            val normalized = s
                .replace(Regex("(\\.\\d{3})\\d+"), "$1")
                .replace("Z", "+0000")
                .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd'T'HH:mm:ss.SSS",
                "yyyy-MM-dd'T'HH:mm:ss",
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                        isLenient = true
                    }
                    sdf.parse(normalized)?.let { return it.time }
                } catch (_: Exception) {
                }
            }
            return null
        }
    }
}

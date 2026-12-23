import type { StaffRole } from "./authApi";
import { createAuthedClient } from "./supabaseClient";

export type TaskStatus =
  | "open"
  | "in_progress"
  | "marked_complete"
  | "accepted"
  | "resolved"
  | "suspended"
  | "modified";

export interface StaffDirectoryRow {
  id: string;
  staff_number: string;
  full_name: string;
  created_at: string;
}

export interface AccessPeriodRow {
  id: string;
  staff_id: string;
  status: "pending" | "active" | "declined" | "removed";
  proposed_by: string;
  approved_by: string | null;
  start_at: string;
  end_at: string | null;
  created_at: string;
}

export interface UserRoleRow {
  staff_id: string;
  role: StaffRole;
}

export interface StaffMemberView {
  id: string;
  staffNumber: string;
  fullName: string;
  status: "pending" | "active" | "declined" | "removed";
  pendingPeriodId: string | null;
  accessStartAt: string;
  roles: StaffRole[];
}

export interface TaskRow {
  id: string;
  title: string;
  description: string | null;
  due_date: string;
  status: TaskStatus;
  created_by: string;
  created_at: string;
}

export interface TaskAssignmentRow {
  task_id: string;
  staff_id: string;
  assigned_by: string;
  active: boolean;
}

export interface TaskWorkerRow {
  task_id: string;
  staff_id: string;
}

export interface TaskCompletionRow {
  id: string;
  task_id: string;
  work_order_number: string;
  completed_by: string;
  completed_at: string;
  voided_at: string | null;
}

export interface TaskCommentRow {
  id: string;
  task_id: string;
  author_id: string;
  body: string;
  created_at: string;
}

export interface TaskHistoryRow {
  id: string;
  task_id: string;
  actor_id: string | null;
  event_type: string;
  details: Record<string, unknown>;
  created_at: string;
}

export interface AlertRow {
  id: string;
  recipient_id: string;
  task_id: string | null;
  alert_type: string;
  message: string;
  read_at: string | null;
  created_at: string;
}

export interface GembaWorkspaceData {
  staff: StaffMemberView[];
  staffById: Record<string, StaffMemberView>;
  tasks: TaskRow[];
  assignments: TaskAssignmentRow[];
  workers: TaskWorkerRow[];
  completions: TaskCompletionRow[];
  comments: TaskCommentRow[];
  history: TaskHistoryRow[];
  alerts: AlertRow[];
}

export interface ApiResult<T = void> {
  ok: boolean;
  data?: T;
  message?: string;
}

function errMsg(error: { message?: string } | null | undefined, fallback: string): string {
  return error?.message?.trim() || fallback;
}

export async function fetchWorkspaceData(token: string): Promise<ApiResult<GembaWorkspaceData>> {
  const client = createAuthedClient(token);
  if (!client) return { ok: false, message: "Supabase is not configured." };

  const [
    staffRes,
    periodRes,
    roleRes,
    taskRes,
    assignRes,
    workerRes,
    compRes,
    commRes,
    histRes,
    alertRes,
  ] = await Promise.all([
    client.from("staff_directory").select("id,staff_number,full_name,created_at").order("full_name"),
    client
      .from("staff_access_periods")
      .select("id,staff_id,status,proposed_by,approved_by,start_at,end_at,created_at")
      .order("created_at", { ascending: false }),
    client.from("user_roles").select("staff_id,role"),
    client
      .from("tasks")
      .select("id,title,description,due_date,status,created_by,created_at")
      .order("created_at", { ascending: false })
      .limit(500),
    client.from("task_assignments").select("task_id,staff_id,assigned_by,active"),
    client.from("task_workers").select("task_id,staff_id"),
    client
      .from("task_completions")
      .select("id,task_id,work_order_number,completed_by,completed_at,voided_at")
      .order("completed_at", { ascending: false }),
    client
      .from("task_comments")
      .select("id,task_id,author_id,body,created_at")
      .order("created_at", { ascending: true }),
    client
      .from("task_history")
      .select("id,task_id,actor_id,event_type,details,created_at")
      .order("created_at", { ascending: false })
      .limit(500),
    client
      .from("alerts")
      .select("id,recipient_id,task_id,alert_type,message,read_at,created_at")
      .order("created_at", { ascending: false })
      .limit(200),
  ]);

  const firstErr =
    staffRes.error ||
    periodRes.error ||
    roleRes.error ||
    taskRes.error ||
    assignRes.error ||
    workerRes.error ||
    compRes.error ||
    commRes.error ||
    histRes.error ||
    alertRes.error;
  if (firstErr) {
    return { ok: false, message: errMsg(firstErr, "Could not load workspace data.") };
  }

  const periodsByStaff = new Map<string, AccessPeriodRow[]>();
  for (const p of (periodRes.data ?? []) as AccessPeriodRow[]) {
    const list = periodsByStaff.get(p.staff_id) ?? [];
    list.push(p);
    periodsByStaff.set(p.staff_id, list);
  }

  const rolesByStaff = new Map<string, StaffRole[]>();
  for (const r of (roleRes.data ?? []) as UserRoleRow[]) {
    const list = rolesByStaff.get(r.staff_id) ?? [];
    list.push(r.role);
    rolesByStaff.set(r.staff_id, list);
  }

  const staff: StaffMemberView[] = ((staffRes.data ?? []) as StaffDirectoryRow[]).map((s) => {
    const periods = periodsByStaff.get(s.id) ?? [];
    const active = periods.find((p) => p.status === "active" && !p.end_at);
    const pending = periods.find((p) => p.status === "pending");
    const latest = active ?? pending ?? periods[0];
    return {
      id: s.id,
      staffNumber: s.staff_number,
      fullName: s.full_name,
      status: active ? "active" : pending ? "pending" : (latest?.status ?? "pending"),
      pendingPeriodId: pending?.id ?? null,
      accessStartAt: active?.start_at ?? latest?.start_at ?? s.created_at,
      roles: rolesByStaff.get(s.id) ?? [],
    };
  });

  const staffById: Record<string, StaffMemberView> = {};
  for (const s of staff) staffById[s.id] = s;

  return {
    ok: true,
    data: {
      staff,
      staffById,
      tasks: (taskRes.data ?? []) as TaskRow[],
      assignments: (assignRes.data ?? []) as TaskAssignmentRow[],
      workers: (workerRes.data ?? []) as TaskWorkerRow[],
      completions: (compRes.data ?? []) as TaskCompletionRow[],
      comments: (commRes.data ?? []) as TaskCommentRow[],
      history: (histRes.data ?? []) as TaskHistoryRow[],
      alerts: (alertRes.data ?? []) as AlertRow[],
    },
  };
}

export async function createTask(
  token: string,
  staffId: string,
  title: string,
  dueDate: string,
  description?: string | null,
): Promise<ApiResult<string>> {
  const client = createAuthedClient(token);
  if (!client) return { ok: false, message: "Supabase is not configured." };
  const cleanDescription = description?.trim() || null;
  const { data, error } = await client
    .from("tasks")
    .insert({
      title: title.trim(),
      description: cleanDescription,
      due_date: dueDate,
      status: "open",
      created_by: staffId,
    })
    .select("id")
    .single();
  if (error || !data) return { ok: false, message: errMsg(error, "Could not create task.") };
  return { ok: true, data: String(data.id) };
}

export async function postComment(
  token: string,
  staffId: string,
  taskId: string,
  body: string,
): Promise<ApiResult> {
  const client = createAuthedClient(token);
  if (!client) return { ok: false, message: "Supabase is not configured." };
  const { error } = await client
    .from("task_comments")
    .insert({ task_id: taskId, author_id: staffId, body: body.trim() });
  return error ? { ok: false, message: errMsg(error, "Could not post comment.") } : { ok: true };
}

async function runRpc(
  token: string,
  fn: string,
  args: Record<string, unknown>,
  fallback: string,
): Promise<ApiResult> {
  const client = createAuthedClient(token);
  if (!client) return { ok: false, message: "Supabase is not configured." };
  const { error } = await client.rpc(fn, args);
  return error ? { ok: false, message: errMsg(error, fallback) } : { ok: true };
}

export const pickUpTask = (token: string, taskId: string) =>
  runRpc(token, "pick_up_task", { p_task_id: taskId }, "Could not pick up task.");

export const assignTask = (token: string, taskId: string, staffId: string) =>
  runRpc(token, "assign_task", { p_task_id: taskId, p_staff_id: staffId }, "Could not assign task.");

export const suspendTask = (token: string, taskId: string, reason: string) =>
  runRpc(token, "suspend_task", { p_task_id: taskId, p_reason: reason.trim() }, "Could not suspend task.");

export const markTaskComplete = (token: string, taskId: string, workOrderNumber: string) =>
  runRpc(
    token,
    "mark_task_complete",
    { p_task_id: taskId, p_work_order_number: workOrderNumber.trim() },
    "Could not mark task complete.",
  );

export const acceptTask = (token: string, taskId: string) =>
  runRpc(token, "accept_task", { p_task_id: taskId }, "Could not accept task.");

export const resolveTask = (token: string, taskId: string) =>
  runRpc(token, "resolve_task", { p_task_id: taskId }, "Could not resolve task.");

export const modifyTask = (token: string, taskId: string, title: string, dueDate: string) =>
  runRpc(
    token,
    "modify_task",
    { p_task_id: taskId, p_title: title.trim(), p_due_date: dueDate },
    "Could not modify task.",
  );

export const editTaskHeader = (
  token: string,
  taskId: string,
  title: string,
  dueDate: string,
  description: string,
) =>
  runRpc(
    token,
    "edit_task_header",
    {
      p_task_id: taskId,
      p_title: title.trim(),
      p_due_date: dueDate,
      p_description: description.trim(),
    },
    "Could not update task.",
  );

export const proposeStaff = (token: string, staffNumber: string, fullName: string) =>
  runRpc(
    token,
    "propose_staff",
    { p_staff_number: staffNumber.trim(), p_full_name: fullName.trim() },
    "Could not submit staff proposal.",
  );

export const addStaffDirect = (token: string, staffNumber: string, fullName: string) =>
  runRpc(
    token,
    "add_staff_direct",
    { p_staff_number: staffNumber.trim(), p_full_name: fullName.trim() },
    "Could not add staff member.",
  );

export const reviewStaffProposal = (token: string, periodId: string, approve: boolean) =>
  runRpc(
    token,
    "review_staff_proposal",
    { p_period_id: periodId, p_approve: approve },
    "Could not review proposal.",
  );

export const removeStaff = (token: string, staffId: string) =>
  runRpc(token, "remove_staff", { p_staff_id: staffId }, "Could not remove staff member.");

export const setStaffRole = (
  token: string,
  staffId: string,
  role: "supervisor" | "assistant_manager",
  enabled: boolean,
) =>
  runRpc(
    token,
    "set_staff_role",
    { p_staff_id: staffId, p_role: role, p_enabled: enabled },
    "Could not update role.",
  );

export const markAlertRead = (token: string, alertId: string) =>
  runRpc(token, "mark_alert_read", { p_alert_id: alertId }, "Could not mark alert read.");

export const markAllAlertsRead = (token: string) =>
  runRpc(token, "mark_all_alerts_read", {}, "Could not mark alerts read.");

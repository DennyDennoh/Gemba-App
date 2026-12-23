import { type FormEvent, useMemo, useState } from "react";
import { type AuthSession, issueAuthCode, type IssuedCodeResult } from "../lib/authApi";
import { formatEatDateTime } from "../lib/dateEat";
import {
  acceptTask,
  addStaffDirect,
  assignTask,
  createTask,
  type GembaWorkspaceData,
  markAlertRead,
  markAllAlertsRead,
  markTaskComplete,
  modifyTask,
  pickUpTask,
  postComment,
  proposeStaff,
  removeStaff,
  resolveTask,
  reviewStaffProposal,
  setStaffRole,
  suspendTask,
  type TaskRow,
} from "../lib/gembaApi";

function statusLabel(status: string): string {
  return status.replace(/_/g, " ").replace(/\b\w/g, (c) => c.toUpperCase());
}

function todayIso(): string {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

export function BoardTabView({
  session,
  data,
  onRefresh,
  onNotice,
}: {
  session: AuthSession;
  data: GembaWorkspaceData;
  onRefresh: () => Promise<void>;
  onNotice: (text: string, isError?: boolean) => void;
}) {
  const [statusFilter, setStatusFilter] = useState<string>("all");
  const [selectedTaskId, setSelectedTaskId] = useState<string | null>(null);
  const [newTitle, setNewTitle] = useState("");
  const [newDue, setNewDue] = useState(todayIso());
  const [busy, setBusy] = useState(false);

  const isSupervisor = session.roles.includes("supervisor");
  const isAM = session.roles.includes("assistant_manager");
  const isOwner = session.roles.includes("owner");
  const activeStaff = useMemo(
    () => data.staff.filter((s) => s.status === "active"),
    [data.staff],
  );

  const visibleTasks = useMemo(() => {
    if (statusFilter === "all") return data.tasks;
    return data.tasks.filter((t) => t.status === statusFilter);
  }, [data.tasks, statusFilter]);

  const selectedTask = useMemo(
    () => data.tasks.find((t) => t.id === selectedTaskId) ?? null,
    [data.tasks, selectedTaskId],
  );

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    if (!newTitle.trim()) {
      onNotice("Enter a task title.", true);
      return;
    }
    setBusy(true);
    const res = await createTask(session.token, session.staff.id, newTitle, newDue);
    setBusy(false);
    if (!res.ok) {
      onNotice(res.message ?? "Could not create task.", true);
      return;
    }
    setNewTitle("");
    onNotice("Task created.");
    await onRefresh();
    if (res.data) setSelectedTaskId(res.data);
  }

  return (
    <div className="workspace-stack">
      <section className="card">
        <h2 className="card-heading">New Task</h2>
        <form className="form-stack" onSubmit={handleCreate}>
          <label className="field">
            <span className="field-label">Title</span>
            <input
              type="text"
              className="text-input"
              value={newTitle}
              onChange={(e) => setNewTitle(e.target.value)}
              placeholder="Describe the field task..."
              disabled={busy}
            />
          </label>
          <label className="field">
            <span className="field-label">Due Date</span>
            <input
              type="date"
              className="text-input"
              value={newDue}
              onChange={(e) => setNewDue(e.target.value)}
              disabled={busy}
            />
          </label>
          <button type="submit" className="btn-primary" disabled={busy}>
            {busy ? "Creating..." : "Create Task"}
          </button>
        </form>
      </section>

      <section className="card">
        <div className="section-head">
          <h2 className="card-heading">Tasks ({visibleTasks.length})</h2>
          <select
            className="select-input compact-select"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            aria-label="Filter by status"
          >
            <option value="all">All statuses</option>
            <option value="open">Open</option>
            <option value="in_progress">In progress</option>
            <option value="suspended">Suspended</option>
            <option value="marked_complete">Marked complete</option>
            <option value="accepted">Accepted</option>
            <option value="resolved">Resolved</option>
          </select>
        </div>

        {visibleTasks.length === 0 ? (
          <p className="empty-text">No tasks in this view yet.</p>
        ) : (
          <div className="item-list">
            {visibleTasks.map((task) => {
              const assignee = data.assignments.find((a) => a.task_id === task.id && a.active);
              const assigneeName = assignee ? data.staffById[assignee.staff_id]?.fullName : null;
              return (
                <button
                  key={task.id}
                  type="button"
                  className={`task-row ${selectedTaskId === task.id ? "task-row--active" : ""}`}
                  onClick={() => setSelectedTaskId(task.id === selectedTaskId ? null : task.id)}
                >
                  <div className="task-row-top">
                    <span className="task-row-title">{task.title}</span>
                    <span className={`status-badge status-${task.status}`}>
                      {statusLabel(task.status)}
                    </span>
                  </div>
                  <div className="task-row-meta">
                    <span>Due: {task.due_date}</span>
                    {assigneeName && <span>Assigned: {assigneeName}</span>}
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </section>

      {selectedTask && (
        <TaskDetailCard
          session={session}
          task={selectedTask}
          data={data}
          activeStaff={activeStaff}
          isSupervisor={isSupervisor}
          isAM={isAM}
          isOwner={isOwner}
          onRefresh={onRefresh}
          onNotice={onNotice}
        />
      )}
    </div>
  );
}

function TaskDetailCard({
  session,
  task,
  data,
  activeStaff,
  isSupervisor,
  isAM,
  isOwner,
  onRefresh,
  onNotice,
}: {
  session: AuthSession;
  task: TaskRow;
  data: GembaWorkspaceData;
  activeStaff: GembaWorkspaceData["staff"];
  isSupervisor: boolean;
  isAM: boolean;
  isOwner: boolean;
  onRefresh: () => Promise<void>;
  onNotice: (text: string, isError?: boolean) => void;
}) {
  const [comment, setComment] = useState("");
  const [workOrder, setWorkOrder] = useState("");
  const [suspendReason, setSuspendReason] = useState("");
  const [assigneeId, setAssigneeId] = useState("");
  const [modDue, setModDue] = useState(task.due_date);
  const [modNote, setModNote] = useState("");
  const [busy, setBusy] = useState(false);

  const comments = useMemo(
    () => data.comments.filter((c) => c.task_id === task.id),
    [data.comments, task.id],
  );
  const completions = useMemo(
    () => data.completions.filter((c) => c.task_id === task.id && !c.voided_at),
    [data.completions, task.id],
  );
  const history = useMemo(
    () => data.history.filter((h) => h.task_id === task.id).slice(0, 12),
    [data.history, task.id],
  );

  async function run(action: () => Promise<{ ok: boolean; message?: string }>, okText: string) {
    setBusy(true);
    const res = await action();
    setBusy(false);
    if (!res.ok) {
      onNotice(res.message ?? "Action failed.", true);
      return;
    }
    onNotice(okText);
    await onRefresh();
  }

  return (
    <section className="card">
      <div className="section-head">
        <h3 className="card-heading">{task.title}</h3>
        <span className={`status-badge status-${task.status}`}>{statusLabel(task.status)}</span>
      </div>
      <div className="meta-row">
        <span>
          Due: <strong className="meta-strong">{task.due_date}</strong>
        </span>
        <span>
          Created: <strong className="meta-strong">{formatEatDateTime(task.created_at)}</strong>
        </span>
        {completions[0] && (
          <span>
            Latest WO: <strong className="meta-strong">{completions[0].work_order_number}</strong>
          </span>
        )}
      </div>

      {task.status !== "resolved" && (
        <div className="action-grid">
          {task.status === "open" && (
            <button
              type="button"
              className="btn-primary"
              disabled={busy}
              onClick={() => run(() => pickUpTask(session.token, task.id), "Picked up task.")}
            >
              Pick up
            </button>
          )}
          {task.status === "marked_complete" && isSupervisor && (
            <button
              type="button"
              className="btn-primary"
              disabled={busy}
              onClick={() => run(() => acceptTask(session.token, task.id), "Task accepted.")}
            >
              Accept
            </button>
          )}
          {task.status === "accepted" && (isAM || isOwner) && (
            <button
              type="button"
              className="btn-primary"
              disabled={busy}
              onClick={() => run(() => resolveTask(session.token, task.id), "Task resolved.")}
            >
              Resolve
            </button>
          )}
        </div>
      )}

      {(task.status === "open" || task.status === "in_progress") && (
        <div className="inline-action">
          <input
            type="text"
            className="text-input"
            placeholder="Work order number"
            value={workOrder}
            onChange={(e) => setWorkOrder(e.target.value)}
            disabled={busy}
          />
          <button
            type="button"
            className="btn-primary"
            disabled={busy || !workOrder.trim()}
            onClick={() => {
              const wo = workOrder.trim();
              void run(() => markTaskComplete(session.token, task.id, wo), "Marked complete.");
              setWorkOrder("");
            }}
          >
            Mark Complete
          </button>
        </div>
      )}

      {(task.status === "open" || task.status === "in_progress" || task.status === "marked_complete") && (
        <div className="inline-action">
          <input
            type="text"
            className="text-input"
            placeholder="Reason to suspend"
            value={suspendReason}
            onChange={(e) => setSuspendReason(e.target.value)}
            disabled={busy}
          />
          <button
            type="button"
            className="btn-secondary"
            disabled={busy || !suspendReason.trim()}
            onClick={() => {
              const r = suspendReason.trim();
              void run(() => suspendTask(session.token, task.id, r), "Task suspended.");
              setSuspendReason("");
            }}
          >
            Suspend
          </button>
        </div>
      )}

      {(isSupervisor || isAM) && task.status !== "resolved" && (
        <div className="inline-action">
          <select
            className="select-input"
            value={assigneeId}
            onChange={(e) => setAssigneeId(e.target.value)}
            disabled={busy}
          >
            <option value="">Assign to active staff...</option>
            {activeStaff.map((s) => (
              <option key={s.id} value={s.id}>
                {s.fullName} ({s.staffNumber})
              </option>
            ))}
          </select>
          <button
            type="button"
            className="btn-secondary"
            disabled={busy || !assigneeId}
            onClick={() =>
              run(() => assignTask(session.token, task.id, assigneeId), "Task assigned.")
            }
          >
            Assign
          </button>
        </div>
      )}

      {((isSupervisor && (task.status === "suspended" || task.status === "marked_complete")) ||
        (isAM && task.status === "accepted")) && (
        <div className="form-stack sub-panel">
          <span className="field-label">Modify task (returns to Open)</span>
          <input
            type="date"
            className="text-input"
            value={modDue}
            onChange={(e) => setModDue(e.target.value)}
            disabled={busy}
          />
          <input
            type="text"
            className="text-input"
            placeholder="Reason / rework note"
            value={modNote}
            onChange={(e) => setModNote(e.target.value)}
            disabled={busy}
          />
          <button
            type="button"
            className="btn-secondary"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              const res = await modifyTask(session.token, task.id, task.title, modDue);
              if (res.ok && modNote.trim()) {
                await postComment(
                  session.token,
                  session.staff.id,
                  task.id,
                  `Modified (due ${modDue}): ${modNote.trim()}`,
                );
              }
              setBusy(false);
              if (!res.ok) onNotice(res.message ?? "Could not modify task.", true);
              else {
                setModNote("");
                onNotice("Task modified and returned to Open.");
                await onRefresh();
              }
            }}
          >
            Modify → Open
          </button>
        </div>
      )}

      <div className="sub-panel">
        <span className="field-label">Comments ({comments.length})</span>
        {comments.map((c) => (
          <div key={c.id} className="comment-row">
            <div className="comment-meta">
              <strong>{data.staffById[c.author_id]?.fullName ?? "Staff"}</strong> •{" "}
              {formatEatDateTime(c.created_at)}
            </div>
            <div>{c.body}</div>
          </div>
        ))}
        {task.status !== "resolved" && (
          <div className="inline-action">
            <input
              type="text"
              className="text-input"
              placeholder="Write a comment..."
              value={comment}
              onChange={(e) => setComment(e.target.value)}
              disabled={busy}
            />
            <button
              type="button"
              className="btn-primary"
              disabled={busy || !comment.trim()}
              onClick={() => {
                const text = comment.trim();
                void run(
                  () => postComment(session.token, session.staff.id, task.id, text),
                  "Comment posted.",
                );
                setComment("");
              }}
            >
              Send
            </button>
          </div>
        )}
      </div>

      <div className="sub-panel">
        <span className="field-label">History</span>
        {history.map((h) => (
          <div key={h.id} className="comment-meta">
            {formatEatDateTime(h.created_at)} — {h.event_type.replace(/_/g, " ")} (
            {h.actor_id ? (data.staffById[h.actor_id]?.fullName ?? "Staff") : "System"})
          </div>
        ))}
      </div>
    </section>
  );
}

export function AlertsTabView({
  session,
  data,
  onRefresh,
  onNotice,
}: {
  session: AuthSession;
  data: GembaWorkspaceData;
  onRefresh: () => Promise<void>;
  onNotice: (text: string, isError?: boolean) => void;
}) {
  const unread = data.alerts.filter((a) => !a.read_at).length;
  return (
    <section className="card">
      <div className="section-head">
        <h2 className="card-heading">Alerts ({unread} unread)</h2>
        {unread > 0 && (
          <button
            type="button"
            className="btn-secondary compact-btn"
            onClick={async () => {
              const res = await markAllAlertsRead(session.token);
              if (!res.ok) onNotice(res.message ?? "Could not mark alerts read.", true);
              await onRefresh();
            }}
          >
            Mark all read
          </button>
        )}
      </div>
      {data.alerts.length === 0 ? (
        <p className="empty-text">No alerts yet.</p>
      ) : (
        <div className="item-list">
          {data.alerts.map((a) => (
            <button
              key={a.id}
              type="button"
              className={`task-row ${!a.read_at ? "task-row--unread" : ""}`}
              onClick={async () => {
                if (!a.read_at) {
                  await markAlertRead(session.token, a.id);
                  await onRefresh();
                }
              }}
            >
              <div className="task-row-top">
                <span className="task-row-title">{a.alert_type.replace(/_/g, " ")}</span>
                {!a.read_at && <span className="status-badge status-open">New</span>}
              </div>
              <div className="task-row-meta">{a.message}</div>
              <div className="comment-meta">{formatEatDateTime(a.created_at)}</div>
            </button>
          ))}
        </div>
      )}
    </section>
  );
}

export function StaffTabView({
  session,
  data,
  onRefresh,
  onNotice,
}: {
  session: AuthSession;
  data: GembaWorkspaceData;
  onRefresh: () => Promise<void>;
  onNotice: (text: string, isError?: boolean) => void;
}) {
  const [staffNumber, setStaffNumber] = useState("");
  const [fullName, setFullName] = useState("");
  const [busy, setBusy] = useState(false);
  const [issuedResult, setIssuedResult] = useState<IssuedCodeResult | null>(null);

  const isSupervisor = session.roles.includes("supervisor");
  const isAM = session.roles.includes("assistant_manager");
  const isOwner = session.roles.includes("owner");
  const canDirect = isSupervisor || isAM || isOwner;

  async function handleAdd(e: FormEvent) {
    e.preventDefault();
    if (!staffNumber.trim() || !fullName.trim()) {
      onNotice("Enter staff number and full name.", true);
      return;
    }
    setBusy(true);
    const res = canDirect
      ? await addStaffDirect(session.token, staffNumber, fullName)
      : await proposeStaff(session.token, staffNumber, fullName);
    setBusy(false);
    if (!res.ok) {
      onNotice(res.message ?? "Could not save staff entry.", true);
      return;
    }
    setStaffNumber("");
    setFullName("");
    onNotice(canDirect ? "Staff member added." : "Proposal submitted for supervisor approval.");
    await onRefresh();
  }

  async function handleIssue(targetStaffNumber: string, purpose: "activation" | "reset") {
    setBusy(true);
    const res = await issueAuthCode(session.token, targetStaffNumber, purpose);
    setBusy(false);
    setIssuedResult(res);
    if (!res.ok) onNotice(res.message ?? "Could not issue code.", true);
  }

  return (
    <div className="workspace-stack">
      <section className="card">
        <h2 className="card-heading">{canDirect ? "Add Staff Member" : "Propose Staff Addition"}</h2>
        <form className="form-stack" onSubmit={handleAdd}>
          <label className="field">
            <span className="field-label">Staff Number</span>
            <input
              type="text"
              className="text-input"
              placeholder="e.g. Kgn10422"
              value={staffNumber}
              onChange={(e) => setStaffNumber(e.target.value)}
              disabled={busy}
            />
          </label>
          <label className="field">
            <span className="field-label">Full Name</span>
            <input
              type="text"
              className="text-input"
              placeholder="Full name"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              disabled={busy}
            />
          </label>
          <button type="submit" className="btn-primary" disabled={busy}>
            {busy ? "Saving..." : canDirect ? "Add Active Staff" : "Submit Proposal"}
          </button>
        </form>
      </section>

      {issuedResult && issuedResult.ok && issuedResult.code && (
        <section className="card">
          <div className="code-display" role="status">
            <span className="field-label">
              Single-use {issuedResult.purpose} code for {issuedResult.fullName} (
              {issuedResult.staffNumber})
            </span>
            <strong className="code-value">{issuedResult.code}</strong>
            <span className="brand-subtitle">
              Expires {formatEatDateTime(issuedResult.expiresAt ?? "")}
            </span>
          </div>
        </section>
      )}

      <section className="card">
        <h2 className="card-heading">Staff List ({data.staff.length})</h2>
        <div className="item-list">
          {data.staff.map((s) => (
            <div key={s.id} className="staff-card">
              <div className="task-row-top">
                <span className="task-row-title">{s.fullName}</span>
                <span className={`status-badge status-${s.status}`}>{statusLabel(s.status)}</span>
              </div>
              <div className="task-row-meta">
                <span>{s.staffNumber}</span>
                <span>{s.roles.length ? s.roles.join(", ").replace(/_/g, " ") : "staff"}</span>
              </div>
              {s.status === "pending" && isSupervisor && s.pendingPeriodId && (
                <div className="action-grid">
                  <button
                    type="button"
                    className="btn-primary"
                    disabled={busy}
                    onClick={async () => {
                      await reviewStaffProposal(session.token, s.pendingPeriodId!, true);
                      await onRefresh();
                    }}
                  >
                    Approve
                  </button>
                  <button
                    type="button"
                    className="btn-secondary"
                    disabled={busy}
                    onClick={async () => {
                      await reviewStaffProposal(session.token, s.pendingPeriodId!, false);
                      await onRefresh();
                    }}
                  >
                    Decline
                  </button>
                </div>
              )}
              {s.status === "active" && canDirect && (
                <div className="action-grid">
                  <button
                    type="button"
                    className="btn-secondary compact-btn"
                    disabled={busy}
                    onClick={() => handleIssue(s.staffNumber, "activation")}
                  >
                    Activation code
                  </button>
                  <button
                    type="button"
                    className="btn-secondary compact-btn"
                    disabled={busy}
                    onClick={() => handleIssue(s.staffNumber, "reset")}
                  >
                    Reset PIN code
                  </button>
                  {!s.roles.includes("owner") && (
                    <button
                      type="button"
                      className="btn-secondary compact-btn"
                      disabled={busy}
                      onClick={async () => {
                        if (!window.confirm(`Remove ${s.fullName} (${s.staffNumber})? Access will be cut immediately.`)) {
                          return;
                        }
                        const res = await removeStaff(session.token, s.id);
                        if (!res.ok) onNotice(res.message ?? "Could not remove staff.", true);
                        else onNotice(`${s.fullName} removed.`);
                        await onRefresh();
                      }}
                    >
                      Remove
                    </button>
                  )}
                </div>
              )}
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}

export function RolesTabView({
  session,
  data,
  onRefresh,
  onNotice,
}: {
  session: AuthSession;
  data: GembaWorkspaceData;
  onRefresh: () => Promise<void>;
  onNotice: (text: string, isError?: boolean) => void;
}) {
  const canEdit = session.roles.includes("assistant_manager");
  const active = data.staff.filter((s) => s.status === "active");

  async function toggle(staffId: string, role: "supervisor" | "assistant_manager", enabled: boolean) {
    const res = await setStaffRole(session.token, staffId, role, enabled);
    if (!res.ok) onNotice(res.message ?? "Could not update role.", true);
    else onNotice("Roles updated.");
    await onRefresh();
  }

  return (
    <section className="card">
      <h2 className="card-heading">Roles Management</h2>
      {!canEdit && (
        <p className="empty-text">
          Only Assistant Managers can add or remove Supervisor and Assistant Manager roles.
        </p>
      )}
      <div className="item-list">
        {active.map((s) => {
          const isSup = s.roles.includes("supervisor");
          const isAM = s.roles.includes("assistant_manager");
          const isOwner = s.roles.includes("owner");
          return (
            <div key={s.id} className="staff-card">
              <div className="task-row-top">
                <span className="task-row-title">{s.fullName}</span>
                <span className="comment-meta">{s.staffNumber}</span>
              </div>
              <div className="action-grid">
                <button
                  type="button"
                  className={isSup ? "btn-primary compact-btn" : "btn-secondary compact-btn"}
                  disabled={!canEdit}
                  onClick={() => toggle(s.id, "supervisor", !isSup)}
                >
                  {isSup ? "Supervisor ✓" : "Make Supervisor"}
                </button>
                <button
                  type="button"
                  className={isAM ? "btn-primary compact-btn" : "btn-secondary compact-btn"}
                  disabled={!canEdit || (isOwner && isAM)}
                  onClick={() => toggle(s.id, "assistant_manager", !isAM)}
                >
                  {isAM ? "Asst. Manager ✓" : "Make Asst. Manager"}
                </button>
              </div>
            </div>
          );
        })}
      </div>
    </section>
  );
}

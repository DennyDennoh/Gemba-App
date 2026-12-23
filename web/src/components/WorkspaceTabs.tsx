import { type FormEvent, type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { type AuthSession, issueAuthCode, type IssuedCodeResult } from "../lib/authApi";
import { formatEatDateTime } from "../lib/dateEat";
import {
  acceptTask,
  addStaffDirect,
  assignTask,
  createTask,
  editTaskHeader,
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
import {
  BadgeUserIcon,
  CalendarIcon,
  CheckCircleIcon,
  ClockIcon,
  CloseIcon,
  DotCircleIcon,
  EditIcon,
  FilterListIcon,
  GroupIcon,
  PauseCircleIcon,
  PlayCircleIcon,
  PlusIcon,
  ReceiptIcon,
  WarningIcon,
} from "./Icons";

type BoardTab = "all" | "to_resolve" | "resolved";

const STATUS_OPTIONS: Array<{ value: string; label: string }> = [
  { value: "all", label: "All statuses" },
  { value: "open", label: "Open" },
  { value: "in_progress", label: "In progress" },
  { value: "suspended", label: "Suspended" },
  { value: "marked_complete", label: "Marked complete" },
  { value: "accepted", label: "Accepted" },
  { value: "modified", label: "Modified" },
  { value: "resolved", label: "Resolved" },
];

function statusLabel(status: string): string {
  return status.replace(/_/g, " ").replace(/\b\w/g, (c) => c.toUpperCase());
}

function StatusIcon({ status }: { status: string }): ReactNode {
  switch (status) {
    case "resolved":
    case "accepted":
    case "marked_complete":
      return <CheckCircleIcon size={14} />;
    case "in_progress":
      return <PlayCircleIcon size={14} />;
    case "suspended":
      return <PauseCircleIcon size={14} />;
    case "modified":
      return <EditIcon size={14} />;
    case "open":
    default:
      return <DotCircleIcon size={14} />;
  }
}

function eatTodayIso(): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Africa/Nairobi",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(new Date());
  const y = parts.find((p) => p.type === "year")?.value ?? "2026";
  const m = parts.find((p) => p.type === "month")?.value ?? "01";
  const d = parts.find((p) => p.type === "day")?.value ?? "01";
  return `${y}-${m}-${d}`;
}

function isoToEatDisplay(iso: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso);
  if (!match) return iso;
  return `${match[3]}/${match[2]}/${match[1]}`;
}

function eatDisplayToIso(display: string): string | null {
  const trimmed = display.trim();
  const match = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(trimmed);
  if (!match) return null;
  const day = Number(match[1]);
  const month = Number(match[2]);
  const year = Number(match[3]);
  if (month < 1 || month > 12 || day < 1 || day > 31 || year < 2000 || year > 2100) {
    return null;
  }
  const check = new Date(Date.UTC(year, month - 1, day));
  if (
    check.getUTCFullYear() !== year ||
    check.getUTCMonth() !== month - 1 ||
    check.getUTCDate() !== day
  ) {
    return null;
  }
  return `${match[3]}-${match[2]}-${match[1]}`;
}

function isTaskOverdue(task: TaskRow, todayIso: string): boolean {
  if (task.status === "resolved") return false;
  return task.due_date < todayIso;
}

interface MenuCoords {
  top: number;
  left: number;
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
  const [boardTab, setBoardTab] = useState<BoardTab>("all");
  const [statusFilter, setStatusFilter] = useState<string>("all");
  const [assigneeFilter, setAssigneeFilter] = useState<string>("all");
  const [overdueOnly, setOverdueOnly] = useState<boolean>(false);

  const [openMenu, setOpenMenu] = useState<"status" | "assignee" | null>(null);
  const [menuCoords, setMenuCoords] = useState<MenuCoords>({ top: 0, left: 14 });
  const statusBtnRef = useRef<HTMLButtonElement | null>(null);
  const assigneeBtnRef = useRef<HTMLButtonElement | null>(null);

  const [selectedTaskId, setSelectedTaskId] = useState<string | null>(null);
  const [addOpen, setAddOpen] = useState(false);
  const [newTitle, setNewTitle] = useState("");
  const [newDescription, setNewDescription] = useState("");
  const [newDueDisplay, setNewDueDisplay] = useState(() => isoToEatDisplay(eatTodayIso()));
  const [busy, setBusy] = useState(false);

  const isSupervisor = session.roles.includes("supervisor");
  const isAM = session.roles.includes("assistant_manager");
  const isOwner = session.roles.includes("owner");
  const todayIso = useMemo(() => eatTodayIso(), []);

  const activeStaff = useMemo(
    () => data.staff.filter((s) => s.status === "active"),
    [data.staff],
  );

  const activeAssigneeByTask = useMemo(() => {
    const map: Record<string, string> = {};
    for (const a of data.assignments) {
      if (a.active) map[a.task_id] = a.staff_id;
    }
    return map;
  }, [data.assignments]);

  const workersCountByTask = useMemo(() => {
    const map: Record<string, number> = {};
    for (const w of data.workers) {
      map[w.task_id] = (map[w.task_id] ?? 0) + 1;
    }
    return map;
  }, [data.workers]);

  const latestWoByTask = useMemo(() => {
    const map: Record<string, string> = {};
    for (const c of data.completions) {
      if (!c.voided_at && !map[c.task_id]) {
        map[c.task_id] = c.work_order_number;
      }
    }
    return map;
  }, [data.completions]);

  const toResolveCount = useMemo(
    () => data.tasks.filter((t) => t.status === "accepted").length,
    [data.tasks],
  );

  const visibleTasks = useMemo(() => {
    return data.tasks.filter((task) => {
      if (boardTab === "to_resolve" && task.status !== "accepted") return false;
      if (boardTab === "resolved" && task.status !== "resolved") return false;
      if (statusFilter !== "all" && task.status !== statusFilter) return false;
      if (assigneeFilter !== "all") {
        const assignedId = activeAssigneeByTask[task.id] ?? null;
        if (assigneeFilter === "unassigned" && assignedId !== null) return false;
        if (assigneeFilter !== "unassigned" && assignedId !== assigneeFilter) return false;
      }
      if (overdueOnly && !isTaskOverdue(task, todayIso)) return false;
      return true;
    });
  }, [data.tasks, boardTab, statusFilter, assigneeFilter, overdueOnly, activeAssigneeByTask, todayIso]);

  const selectedTask = useMemo(
    () => data.tasks.find((t) => t.id === selectedTaskId) ?? null,
    [data.tasks, selectedTaskId],
  );

  const hasFilters = statusFilter !== "all" || assigneeFilter !== "all" || overdueOnly;
  const parsedDueIso = eatDisplayToIso(newDueDisplay);
  const canSaveNewTask = newTitle.trim().length > 0 && parsedDueIso !== null && !busy;

  useEffect(() => {
    if (!openMenu) return;
    function onKey(e: KeyboardEvent) {
      if (e.key === "Escape") setOpenMenu(null);
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [openMenu]);

  useEffect(() => {
    if (!addOpen && !selectedTaskId) return;
    function onKey(e: KeyboardEvent) {
      if (e.key === "Escape") {
        setAddOpen(false);
        setSelectedTaskId(null);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [addOpen, selectedTaskId]);

  function openChipMenu(kind: "status" | "assignee") {
    if (openMenu === kind) {
      setOpenMenu(null);
      return;
    }
    const el = kind === "status" ? statusBtnRef.current : assigneeBtnRef.current;
    if (el) {
      const rect = el.getBoundingClientRect();
      const left = Math.min(Math.max(12, rect.left), window.innerWidth - 224);
      setMenuCoords({ top: rect.bottom + 6, left });
    }
    setOpenMenu(kind);
  }

  function clearFilters() {
    setStatusFilter("all");
    setAssigneeFilter("all");
    setOverdueOnly(false);
    setOpenMenu(null);
  }

  function openAddDialog() {
    setNewTitle("");
    setNewDescription("");
    setNewDueDisplay(isoToEatDisplay(eatTodayIso()));
    setAddOpen(true);
  }

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    if (!newTitle.trim()) {
      onNotice("Enter a task title.", true);
      return;
    }
    const iso = eatDisplayToIso(newDueDisplay);
    if (!iso) {
      onNotice("Enter a valid date in DD/MM/YYYY format.", true);
      return;
    }
    setBusy(true);
    const res = await createTask(session.token, session.staff.id, newTitle, iso, newDescription);
    setBusy(false);
    if (!res.ok) {
      onNotice(res.message ?? "Could not create task.", true);
      return;
    }
    setNewTitle("");
    setNewDescription("");
    setAddOpen(false);
    onNotice("Task created.");
    await onRefresh();
  }

  const activeStatusLabel =
    statusFilter === "all"
      ? "Status"
      : STATUS_OPTIONS.find((o) => o.value === statusFilter)?.label ?? "Status";

  const activeAssigneeLabel =
    assigneeFilter === "all"
      ? "Assignee"
      : assigneeFilter === "unassigned"
        ? "Unassigned"
        : data.staffById[assigneeFilter]?.fullName ?? "Assignee";

  return (
    <>
      <nav className="board-tabs-bar" aria-label="Task views">
        <div className="board-tabs-inner" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={boardTab === "all"}
            className={`board-tab ${boardTab === "all" ? "board-tab--active" : ""}`}
            onClick={() => setBoardTab("all")}
          >
            All
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={boardTab === "to_resolve"}
            className={`board-tab ${boardTab === "to_resolve" ? "board-tab--active" : ""}`}
            onClick={() => setBoardTab("to_resolve")}
          >
            To resolve
            {toResolveCount > 0 && <span className="tab-count-pill">{toResolveCount}</span>}
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={boardTab === "resolved"}
            className={`board-tab ${boardTab === "resolved" ? "board-tab--active" : ""}`}
            onClick={() => setBoardTab("resolved")}
          >
            Resolved
          </button>
        </div>
      </nav>

      <div className="filter-bar">
        <div className="filter-bar-inner">
          <div className="chip-wrap">
            <button
              ref={statusBtnRef}
              type="button"
              className={`filter-chip ${statusFilter !== "all" ? "filter-chip--active" : ""}`}
              aria-expanded={openMenu === "status"}
              onClick={() => openChipMenu("status")}
            >
              <FilterListIcon size={16} />
              <span>{activeStatusLabel}</span>
            </button>
          </div>

          <div className="chip-wrap">
            <button
              ref={assigneeBtnRef}
              type="button"
              className={`filter-chip ${assigneeFilter !== "all" ? "filter-chip--active" : ""}`}
              aria-expanded={openMenu === "assignee"}
              onClick={() => openChipMenu("assignee")}
            >
              <BadgeUserIcon size={16} />
              <span>{activeAssigneeLabel}</span>
            </button>
          </div>

          <button
            type="button"
            className={`filter-chip ${overdueOnly ? "filter-chip--overdue-active" : ""}`}
            aria-pressed={overdueOnly}
            onClick={() => {
              setOverdueOnly((v) => !v);
              setOpenMenu(null);
            }}
          >
            <WarningIcon size={16} />
            <span>Overdue</span>
          </button>

          {hasFilters && (
            <button type="button" className="filter-clear-btn" onClick={clearFilters}>
              Clear
            </button>
          )}
        </div>
      </div>

      {openMenu && (
        <div
          style={{ position: "fixed", inset: 0, zIndex: 55 }}
          onClick={() => setOpenMenu(null)}
          aria-hidden="true"
        >
          <div
            className="chip-menu"
            style={{ top: menuCoords.top, left: menuCoords.left }}
            role="menu"
            onClick={(e) => e.stopPropagation()}
          >
            {openMenu === "status"
              ? STATUS_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    role="menuitem"
                    className={`chip-menu-item ${statusFilter === opt.value ? "chip-menu-item--selected" : ""}`}
                    onClick={() => {
                      setStatusFilter(opt.value);
                      setOpenMenu(null);
                    }}
                  >
                    <span>{opt.label}</span>
                  </button>
                ))
              : (
                <>
                  <button
                    type="button"
                    role="menuitem"
                    className={`chip-menu-item ${assigneeFilter === "all" ? "chip-menu-item--selected" : ""}`}
                    onClick={() => {
                      setAssigneeFilter("all");
                      setOpenMenu(null);
                    }}
                  >
                    <span>Anyone</span>
                  </button>
                  <button
                    type="button"
                    role="menuitem"
                    className={`chip-menu-item ${assigneeFilter === "unassigned" ? "chip-menu-item--selected" : ""}`}
                    onClick={() => {
                      setAssigneeFilter("unassigned");
                      setOpenMenu(null);
                    }}
                  >
                    <span>Unassigned</span>
                  </button>
                  {activeStaff.map((s) => (
                    <button
                      key={s.id}
                      type="button"
                      role="menuitem"
                      className={`chip-menu-item ${assigneeFilter === s.id ? "chip-menu-item--selected" : ""}`}
                      onClick={() => {
                        setAssigneeFilter(s.id);
                        setOpenMenu(null);
                      }}
                    >
                      <span>{s.fullName}</span>
                    </button>
                  ))}
                </>
              )}
          </div>
        </div>
      )}

      <div className="page-wrap">
        {visibleTasks.length === 0 ? (
          <section className="empty-state" aria-live="polite">
            <div className="empty-logo-tile">
              <img src="./kengen-logo.png" alt="KenGen logo" />
            </div>
            <p className="empty-title">
              {data.tasks.length === 0
                ? "No tasks yet. Add the first one."
                : "Nothing matches these filters."}
            </p>
            <p className="empty-sub">
              {data.tasks.length === 0
                ? "Create a field task to assign staff, track work orders, and log progress."
                : "Try switching tabs or clearing your active filters."}
            </p>
            {data.tasks.length === 0 ? (
              <button type="button" className="btn-pill-purple" onClick={openAddDialog}>
                <PlusIcon size={18} />
                <span>Add first task</span>
              </button>
            ) : hasFilters ? (
              <button type="button" className="btn-pill-outline" onClick={clearFilters}>
                Clear filters
              </button>
            ) : (
              <button type="button" className="btn-pill-outline" onClick={() => setBoardTab("all")}>
                Show all tasks
              </button>
            )}
          </section>
        ) : (
          <>
            <p className="task-count-line">
              {visibleTasks.length} {visibleTasks.length === 1 ? "task" : "tasks"} • EAT (UTC+3)
            </p>
            <div className="task-list">
              {visibleTasks.map((task) => {
                const assigneeId = activeAssigneeByTask[task.id];
                const assigneeName = assigneeId
                  ? data.staffById[assigneeId]?.fullName ?? "Assigned"
                  : "Unassigned";
                const workerCount = workersCountByTask[task.id] ?? 0;
                const woNumber = latestWoByTask[task.id];
                const overdue = isTaskOverdue(task, todayIso);

                return (
                  <button
                    key={task.id}
                    type="button"
                    className={`task-card ${overdue ? "task-card--overdue" : ""} ${selectedTaskId === task.id ? "task-card--selected" : ""}`}
                    onClick={() => setSelectedTaskId(task.id)}
                  >
                    <div className="task-card-badges">
                      <span className={`status-badge status-${task.status}`}>
                        <StatusIcon status={task.status} />
                        <span>{statusLabel(task.status)}</span>
                      </span>
                      {overdue && (
                        <span className="status-badge status-overdue">
                          <WarningIcon size={13} />
                          <span>Overdue</span>
                        </span>
                      )}
                    </div>

                    <h3 className="task-card-title">{task.title}</h3>

                    <div className="task-card-meta">
                      <span className={`meta-chip ${overdue ? "meta-chip--overdue" : ""}`}>
                        <ClockIcon size={15} />
                        <span>Due {isoToEatDisplay(task.due_date)}</span>
                      </span>
                      {woNumber && (
                        <span className="meta-chip meta-chip--wo">
                          <ReceiptIcon size={15} />
                          <span>wo {woNumber}</span>
                        </span>
                      )}
                    </div>

                    <div className="task-card-footer">
                      <span className="meta-chip">
                        <BadgeUserIcon size={15} />
                        <span>{assigneeName}</span>
                      </span>
                      <span className="meta-chip">
                        <GroupIcon size={15} />
                        <span>{workerCount} working</span>
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </>
        )}
      </div>

      <button type="button" className="fab" onClick={openAddDialog} aria-label="Add task">
        <PlusIcon size={20} />
        <span>Add task</span>
      </button>

      {addOpen && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="add-task-title"
          onClick={() => {
            if (!busy) setAddOpen(false);
          }}
        >
          <form
            className="modal-dialog"
            onSubmit={handleCreate}
            onClick={(e) => e.stopPropagation()}
            noValidate
          >
            <h2 id="add-task-title" className="modal-title">
              Add task
            </h2>

            <div className="outlined-field">
              <label htmlFor="new-task-title" className="outlined-label">
                Task title *
              </label>
              <input
                id="new-task-title"
                type="text"
                className="outlined-input"
                value={newTitle}
                onChange={(e) => setNewTitle(e.target.value)}
                placeholder=""
                autoFocus
                disabled={busy}
              />
            </div>

            <div className="outlined-field">
              <label htmlFor="new-task-description" className="outlined-label">
                Description (optional)
              </label>
              <textarea
                id="new-task-description"
                className="outlined-input outlined-textarea"
                rows={4}
                value={newDescription}
                onChange={(e) => setNewDescription(e.target.value)}
                placeholder="Add scope, location, safety notes, or extra details"
                disabled={busy}
              />
            </div>

            <div className="outlined-field">
              <label htmlFor="new-task-due" className="outlined-label">
                Due date (EAT) *
              </label>
              <div className="outlined-input-wrap">
                <input
                  id="new-task-due"
                  type="text"
                  inputMode="numeric"
                  className="outlined-input outlined-input--with-icon"
                  value={newDueDisplay}
                  onChange={(e) => setNewDueDisplay(e.target.value)}
                  placeholder="DD/MM/YYYY"
                  disabled={busy}
                />
                <div className="date-picker-trigger" aria-hidden="true">
                  <CalendarIcon size={20} />
                  <input
                    type="date"
                    className="native-date-overlay"
                    tabIndex={-1}
                    value={parsedDueIso ?? eatTodayIso()}
                    onChange={(e) => {
                      if (e.target.value) setNewDueDisplay(isoToEatDisplay(e.target.value));
                    }}
                    disabled={busy}
                  />
                </div>
              </div>
              <span
                className={`field-helper ${newDueDisplay.trim() && !parsedDueIso ? "field-helper--error" : ""}`}
              >
                Format: DD/MM/YYYY
              </span>
            </div>

            <div className="modal-actions">
              <button
                type="button"
                className="btn-pill-outline"
                disabled={busy}
                onClick={() => setAddOpen(false)}
              >
                Cancel
              </button>
              <button type="submit" className="btn-pill-primary" disabled={!canSaveNewTask}>
                {busy ? "Saving..." : "Save task"}
              </button>
            </div>
          </form>
        </div>
      )}

      {selectedTask && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label={selectedTask.title}
          onClick={() => setSelectedTaskId(null)}
        >
          <div
            className="modal-dialog modal-dialog--wide"
            onClick={(e) => e.stopPropagation()}
          >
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
              onClose={() => setSelectedTaskId(null)}
            />
          </div>
        </div>
      )}
    </>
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
  onClose,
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
  onClose: () => void;
}) {
  const [comment, setComment] = useState("");
  const [workOrder, setWorkOrder] = useState("");
  const [suspendReason, setSuspendReason] = useState("");
  const [assigneeId, setAssigneeId] = useState("");
  const [modDue, setModDue] = useState(task.due_date);
  const [modNote, setModNote] = useState("");
  const [editingHeader, setEditingHeader] = useState(false);
  const [editTitle, setEditTitle] = useState(task.title);
  const [editDescription, setEditDescription] = useState(task.description ?? "");
  const [editDueDisplay, setEditDueDisplay] = useState(isoToEatDisplay(task.due_date));
  const [busy, setBusy] = useState(false);

  const canEditHeader =
    task.status !== "resolved" &&
    (task.created_by === session.staff.id || isSupervisor || isOwner);
  const parsedEditDueIso = eatDisplayToIso(editDueDisplay);

  useEffect(() => {
    setEditingHeader(false);
    setEditTitle(task.title);
    setEditDescription(task.description ?? "");
    setEditDueDisplay(isoToEatDisplay(task.due_date));
    setModDue(task.due_date);
  }, [task.id]);

  function openHeaderEditor() {
    setEditTitle(task.title);
    setEditDescription(task.description ?? "");
    setEditDueDisplay(isoToEatDisplay(task.due_date));
    setEditingHeader(true);
  }

  async function handleSaveHeader(e: FormEvent) {
    e.preventDefault();
    if (!editTitle.trim()) {
      onNotice("Title cannot be empty.", true);
      return;
    }
    const iso = eatDisplayToIso(editDueDisplay);
    if (!iso) {
      onNotice("Enter a valid date in DD/MM/YYYY format.", true);
      return;
    }
    setBusy(true);
    const res = await editTaskHeader(session.token, task.id, editTitle, iso, editDescription);
    setBusy(false);
    if (!res.ok) {
      onNotice(res.message ?? "Could not update task.", true);
      return;
    }
    setEditingHeader(false);
    onNotice("Task updated.");
    await onRefresh();
  }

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
    <div className="form-stack">
      <div className="modal-head">
        <div className="form-stack" style={{ gap: 8, flex: 1, minWidth: 0 }}>
          <div className="task-card-badges">
            <span className={`status-badge status-${task.status}`}>
              <StatusIcon status={task.status} />
              <span>{statusLabel(task.status)}</span>
            </span>
          </div>
          {!editingHeader && (
            <>
              <h3 className="modal-title">{task.title}</h3>
              {task.description?.trim() && (
                <p className="task-detail-description">{task.description}</p>
              )}
            </>
          )}
        </div>
        <div className="modal-head-actions">
          {canEditHeader && !editingHeader && (
            <button
              type="button"
              className="modal-close-btn"
              aria-label="Edit task details"
              title="Edit task details"
              onClick={openHeaderEditor}
            >
              <EditIcon size={20} />
            </button>
          )}
          <button
            type="button"
            className="modal-close-btn"
            aria-label="Close task details"
            onClick={onClose}
          >
            <CloseIcon size={22} />
          </button>
        </div>
      </div>

      {editingHeader && (
        <form className="edit-header-form" onSubmit={handleSaveHeader} noValidate>
          <div className="outlined-field">
            <label htmlFor="edit-task-title" className="outlined-label">
              Task title *
            </label>
            <input
              id="edit-task-title"
              type="text"
              className="outlined-input"
              value={editTitle}
              onChange={(e) => setEditTitle(e.target.value)}
              disabled={busy}
            />
          </div>

          <div className="outlined-field">
            <label htmlFor="edit-task-description" className="outlined-label">
              Description (optional)
            </label>
            <textarea
              id="edit-task-description"
              className="outlined-input outlined-textarea"
              rows={4}
              value={editDescription}
              onChange={(e) => setEditDescription(e.target.value)}
              placeholder="Add scope, location, safety notes, or extra details"
              disabled={busy}
            />
          </div>

          <div className="outlined-field">
            <label htmlFor="edit-task-due" className="outlined-label">
              Due date (EAT) *
            </label>
            <div className="outlined-input-wrap">
              <input
                id="edit-task-due"
                type="text"
                inputMode="numeric"
                className="outlined-input outlined-input--with-icon"
                value={editDueDisplay}
                onChange={(e) => setEditDueDisplay(e.target.value)}
                placeholder="DD/MM/YYYY"
                disabled={busy}
              />
              <div className="date-picker-trigger" aria-hidden="true">
                <CalendarIcon size={20} />
                <input
                  type="date"
                  className="native-date-overlay"
                  tabIndex={-1}
                  value={parsedEditDueIso ?? eatTodayIso()}
                  onChange={(e) => {
                    if (e.target.value) setEditDueDisplay(isoToEatDisplay(e.target.value));
                  }}
                  disabled={busy}
                />
              </div>
            </div>
            <span
              className={`field-helper ${editDueDisplay.trim() && !parsedEditDueIso ? "field-helper--error" : ""}`}
            >
              Format: DD/MM/YYYY
            </span>
          </div>

          <div className="modal-actions">
            <button
              type="button"
              className="btn-pill-outline"
              disabled={busy}
              onClick={() => setEditingHeader(false)}
            >
              Cancel
            </button>
            <button
              type="submit"
              className="btn-pill-primary"
              disabled={busy || !editTitle.trim() || !parsedEditDueIso}
            >
              {busy ? "Saving..." : "Save changes"}
            </button>
          </div>
        </form>
      )}

      <div className="meta-row">
        <span>
          Due: <strong className="meta-strong">{isoToEatDisplay(task.due_date)}</strong>
        </span>
        <span>
          Created: <strong className="meta-strong">{formatEatDateTime(task.created_at)}</strong>
        </span>
        {completions[0] && (
          <span>
            Latest WO:{" "}
            <strong className="meta-strong mono-text">
              {completions[0].work_order_number}
            </strong>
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

      {(task.status === "open" ||
        task.status === "in_progress" ||
        task.status === "marked_complete") && (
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
    </div>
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
    <div className="page-wrap">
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
                className={`alert-row ${!a.read_at ? "alert-row--unread" : ""}`}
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
    </div>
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
    <div className="page-wrap">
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
                  <span className="mono-text">{s.staffNumber}</span>
                  <span>{s.roles.length ? s.roles.join(", ").replace(/_/g, " ") : "staff"}</span>
                </div>
                {s.status === "pending" && isSupervisor && s.pendingPeriodId && (
                  <div className="action-grid">
                    <button
                      type="button"
                      className="btn-primary compact-btn"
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
                      className="btn-secondary compact-btn"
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
                        className="btn-secondary btn-danger-outline compact-btn"
                        disabled={busy}
                        onClick={async () => {
                          if (
                            !window.confirm(
                              `Remove ${s.fullName} (${s.staffNumber})? Access will be cut immediately.`,
                            )
                          ) {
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
    <div className="page-wrap">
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
                  <span className="comment-meta mono-text">{s.staffNumber}</span>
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
    </div>
  );
}

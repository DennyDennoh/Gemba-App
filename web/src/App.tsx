import { type FormEvent, useCallback, useEffect, useState } from "react";
import { Link, Navigate, Route, Routes, useNavigate } from "react-router-dom";
import {
  BellIcon,
  DashboardIcon,
  GroupIcon,
  LogoutIcon,
  MenuIcon,
  RefreshIcon,
  ShieldUserIcon,
} from "./components/Icons";
import { PinPad } from "./components/PinPad";
import {
  AlertsTabView,
  BoardTabView,
  RolesTabView,
  StaffTabView,
} from "./components/WorkspaceTabs";
import {
  type AuthSession,
  setPinWithCode,
  signInWithPin,
} from "./lib/authApi";
import { fetchWorkspaceData, type GembaWorkspaceData } from "./lib/gembaApi";
import { isSupabaseConfigured } from "./lib/supabaseClient";

type WorkspaceTab = "board" | "alerts" | "staff" | "roles";

function highestRoleLabel(roles: string[]): string {
  if (roles.includes("owner")) return "Owner";
  if (roles.includes("assistant_manager")) return "Asst. Manager";
  if (roles.includes("supervisor")) return "Supervisor";
  return "Staff";
}

function BrandHeader({ subtitle }: { subtitle: string }) {
  return (
    <header className="brand-header">
      <div className="brand-logo-row">
        <div className="brand-logo-frame">
          <img
            src="./kengen-logo.png"
            alt="KenGen logo"
            width={96}
            height={96}
            className="brand-logo"
          />
        </div>
        <img
          src="./gemba-icon.png"
          alt="Gemba app icon"
          width={82}
          height={82}
          className="gemba-app-icon"
        />
      </div>
      <h1 className="brand-title">Gemba</h1>
      <p className="brand-subtitle">{subtitle}</p>
    </header>
  );
}

function SignInScreen({ onSignedIn }: { onSignedIn: (session: AuthSession) => void }) {
  const navigate = useNavigate();
  const [staffNumber, setStaffNumber] = useState("");
  const [pin, setPin] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setErrorMsg(null);

    if (!staffNumber.trim()) {
      setErrorMsg("Enter your staff number.");
      return;
    }
    if (pin.length !== 4) {
      setErrorMsg("Enter your 4-digit PIN.");
      return;
    }

    setSubmitting(true);
    const result = await signInWithPin(staffNumber, pin);
    setSubmitting(false);

    if (!result.ok || !result.session) {
      setPin("");
      setErrorMsg(result.message ?? "Sign-in failed.");
      return;
    }

    onSignedIn(result.session);
    navigate("/home", { replace: true });
  }

  return (
    <main className="auth-shell">
      <BrandHeader subtitle="KenGen Staff Task Board" />
      <form className="card" onSubmit={handleSubmit} noValidate>
        <h2 className="card-heading">Sign in</h2>

        {!isSupabaseConfigured && (
          <div className="banner" role="alert">
            <span>
              Backend not connected yet. Set VITE_SUPABASE_URL and VITE_SUPABASE_ANON_KEY to enable
              sign-in.
            </span>
          </div>
        )}

        {errorMsg && (
          <div className="banner" role="alert">
            <span>{errorMsg}</span>
          </div>
        )}

        <label className="field">
          <span className="field-label">Staff Number</span>
          <input
            type="text"
            className="text-input"
            value={staffNumber}
            onChange={(e) => setStaffNumber(e.target.value)}
            placeholder="e.g. Kgn71590"
            autoComplete="username"
            autoCapitalize="characters"
            disabled={submitting}
          />
        </label>

        <PinPad value={pin} onChange={setPin} disabled={submitting} label="4-Digit PIN" />

        <button type="submit" className="btn-primary" disabled={submitting || !isSupabaseConfigured}>
          {submitting ? "Signing in..." : "Sign in"}
        </button>

        <div className="link-row">
          <Link to="/activate" className="text-link">
            Have an activation or reset code?
          </Link>
        </div>
      </form>
    </main>
  );
}

function ActivatePinScreen({ onSignedIn }: { onSignedIn: (session: AuthSession) => void }) {
  const navigate = useNavigate();
  const [staffNumber, setStaffNumber] = useState("");
  const [code, setCode] = useState("");
  const [newPin, setNewPin] = useState("");
  const [confirmPin, setConfirmPin] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setErrorMsg(null);

    if (!staffNumber.trim()) {
      setErrorMsg("Enter your staff number.");
      return;
    }
    if (!/^[0-9]{6}$/.test(code.trim())) {
      setErrorMsg("Enter the 6-digit single-use code.");
      return;
    }
    if (!/^[0-9]{4}$/.test(newPin)) {
      setErrorMsg("Choose a 4-digit PIN.");
      return;
    }
    if (newPin !== confirmPin) {
      setErrorMsg("The two PINs do not match.");
      return;
    }

    setSubmitting(true);
    const result = await setPinWithCode(staffNumber, code, newPin);
    setSubmitting(false);

    if (!result.ok || !result.session) {
      setErrorMsg(result.message ?? "Could not set PIN.");
      return;
    }

    onSignedIn(result.session);
    navigate("/home", { replace: true });
  }

  return (
    <main className="auth-shell">
      <BrandHeader subtitle="Activate Account or Reset PIN" />
      <form className="card" onSubmit={handleSubmit} noValidate>
        <h2 className="card-heading">Set your 4-digit PIN</h2>

        {errorMsg && (
          <div className="banner" role="alert">
            <span>{errorMsg}</span>
          </div>
        )}

        <label className="field">
          <span className="field-label">Staff Number</span>
          <input
            type="text"
            className="text-input"
            value={staffNumber}
            onChange={(e) => setStaffNumber(e.target.value)}
            placeholder="e.g. Kgn71590"
            autoComplete="username"
            autoCapitalize="characters"
            disabled={submitting}
          />
        </label>

        <label className="field">
          <span className="field-label">6-Digit Activation / Reset Code</span>
          <input
            type="text"
            inputMode="numeric"
            maxLength={6}
            className="text-input"
            value={code}
            onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 6))}
            placeholder="000000"
            autoComplete="one-time-code"
            disabled={submitting}
          />
        </label>

        <label className="field">
          <span className="field-label">New 4-Digit PIN</span>
          <input
            type="password"
            inputMode="numeric"
            maxLength={4}
            className="text-input"
            value={newPin}
            onChange={(e) => setNewPin(e.target.value.replace(/\D/g, "").slice(0, 4))}
            placeholder="••••"
            autoComplete="new-password"
            disabled={submitting}
          />
        </label>

        <label className="field">
          <span className="field-label">Confirm 4-Digit PIN</span>
          <input
            type="password"
            inputMode="numeric"
            maxLength={4}
            className="text-input"
            value={confirmPin}
            onChange={(e) => setConfirmPin(e.target.value.replace(/\D/g, "").slice(0, 4))}
            placeholder="••••"
            autoComplete="new-password"
            disabled={submitting}
          />
        </label>

        <button type="submit" className="btn-primary" disabled={submitting || !isSupabaseConfigured}>
          {submitting ? "Saving PIN..." : "Save PIN & Sign in"}
        </button>

        <div className="link-row">
          <Link to="/" className="text-link">
            Back to Sign in
          </Link>
        </div>
      </form>
    </main>
  );
}

function HomeScreen({
  session,
  onSignOut,
}: {
  session: AuthSession;
  onSignOut: () => void;
}) {
  const [activeTab, setActiveTab] = useState<WorkspaceTab>("board");
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [data, setData] = useState<GembaWorkspaceData | null>(null);
  const [loading, setLoading] = useState(true);
  const [notice, setNotice] = useState<{ text: string; isError: boolean } | null>(null);

  const loadData = useCallback(async () => {
    const res = await fetchWorkspaceData(session.token);
    setLoading(false);
    if (!res.ok || !res.data) {
      setNotice({ text: res.message ?? "Could not load workspace data.", isError: true });
      return;
    }
    setData(res.data);
  }, [session.token]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  useEffect(() => {
    if (!drawerOpen) return;
    function onKey(e: KeyboardEvent) {
      if (e.key === "Escape") setDrawerOpen(false);
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [drawerOpen]);

  const unreadAlerts = data ? data.alerts.filter((a) => !a.read_at).length : 0;
  const roleBadge = highestRoleLabel(session.roles);

  function goToTab(tab: WorkspaceTab) {
    setActiveTab(tab);
    setDrawerOpen(false);
  }

  return (
    <div className="app-shell">
      <header className="top-bar">
        <div className="top-bar-inner">
          <div className="top-bar-left">
            <button
              type="button"
              className="top-icon-btn"
              aria-label="Open navigation menu"
              onClick={() => setDrawerOpen(true)}
            >
              <MenuIcon size={24} />
            </button>

            <button
              type="button"
              className="top-brand-btn"
              onClick={() => goToTab("board")}
              aria-label="Gemba board"
            >
              <span className="kengen-tile">
                <img src="./kengen-logo.png" alt="KenGen logo" />
              </span>
              <span className="top-title-stack">
                <span className="top-title">Gemba</span>
                <span className="top-subtitle">
                  {session.staff.full_name} • {roleBadge}
                </span>
              </span>
            </button>
          </div>

          <div className="top-bar-actions">
            <button
              type="button"
              className="top-icon-btn"
              aria-label="Refresh workspace"
              onClick={() => void loadData()}
            >
              <RefreshIcon size={20} />
            </button>
            <button
              type="button"
              className="top-icon-btn"
              aria-label={unreadAlerts > 0 ? `Alerts, ${unreadAlerts} unread` : "Alerts"}
              onClick={() => goToTab("alerts")}
            >
              <BellIcon size={22} />
              {unreadAlerts > 0 && (
                <span className="bell-badge" aria-hidden="true">
                  {unreadAlerts > 99 ? "99+" : unreadAlerts}
                </span>
              )}
            </button>
          </div>
        </div>
      </header>

      {drawerOpen && (
        <div
          className="drawer-backdrop"
          onClick={() => setDrawerOpen(false)}
          role="dialog"
          aria-modal="true"
          aria-label="Navigation menu"
        >
          <aside className="drawer-panel" onClick={(e) => e.stopPropagation()}>
            <div className="drawer-header">
              <div className="drawer-brand-row">
                <span className="kengen-tile kengen-tile--lg">
                  <img src="./kengen-logo.png" alt="KenGen logo" />
                </span>
                <span className="drawer-brand-title">Gemba</span>
              </div>
              <div className="drawer-user-name">{session.staff.full_name}</div>
              <div className="drawer-staff-no">{session.staff.staff_number}</div>
              <span className="drawer-role-pill">{roleBadge}</span>
            </div>

            <nav className="drawer-nav" aria-label="Workspace navigation">
              <button
                type="button"
                className={`drawer-item ${activeTab === "board" ? "drawer-item--active" : ""}`}
                onClick={() => goToTab("board")}
              >
                <DashboardIcon size={22} />
                <span>Board</span>
              </button>
              <button
                type="button"
                className={`drawer-item ${activeTab === "alerts" ? "drawer-item--active" : ""}`}
                onClick={() => goToTab("alerts")}
              >
                <BellIcon size={22} />
                <span>{unreadAlerts > 0 ? `Alerts (${unreadAlerts})` : "Alerts"}</span>
              </button>
              <button
                type="button"
                className={`drawer-item ${activeTab === "staff" ? "drawer-item--active" : ""}`}
                onClick={() => goToTab("staff")}
              >
                <GroupIcon size={22} />
                <span>Staff list</span>
              </button>
              <button
                type="button"
                className={`drawer-item ${activeTab === "roles" ? "drawer-item--active" : ""}`}
                onClick={() => goToTab("roles")}
              >
                <ShieldUserIcon size={22} />
                <span>Roles</span>
              </button>
            </nav>

            <div className="drawer-footer">
              <button
                type="button"
                className="drawer-item drawer-item--danger"
                onClick={() => {
                  setDrawerOpen(false);
                  onSignOut();
                }}
              >
                <LogoutIcon size={22} />
                <span>Sign out</span>
              </button>
            </div>
          </aside>
        </div>
      )}

      <main className="main-content">
        {notice && (
          <div className="notice-wrap">
            <div className={`banner ${notice.isError ? "" : "banner-ok"}`} role="status">
              <span>{notice.text}</span>
              <button
                type="button"
                className="banner-dismiss"
                onClick={() => setNotice(null)}
                aria-label="Dismiss message"
              >
                Dismiss
              </button>
            </div>
          </div>
        )}

        {loading && !data ? (
          <div className="page-wrap">
            <section className="card">
              <p className="empty-text">Loading workspace from Supabase...</p>
            </section>
          </div>
        ) : data ? (
          <>
            {activeTab === "board" && (
              <BoardTabView
                session={session}
                data={data}
                onRefresh={loadData}
                onNotice={(text, isError = false) => setNotice({ text, isError })}
              />
            )}
            {activeTab === "alerts" && (
              <AlertsTabView
                session={session}
                data={data}
                onRefresh={loadData}
                onNotice={(text, isError = false) => setNotice({ text, isError })}
              />
            )}
            {activeTab === "staff" && (
              <StaffTabView
                session={session}
                data={data}
                onRefresh={loadData}
                onNotice={(text, isError = false) => setNotice({ text, isError })}
              />
            )}
            {activeTab === "roles" && (
              <RolesTabView
                session={session}
                data={data}
                onRefresh={loadData}
                onNotice={(text, isError = false) => setNotice({ text, isError })}
              />
            )}
          </>
        ) : null}
      </main>
    </div>
  );
}

export default function App() {
  // Hold session token strictly in React memory (never persisted to web storage)
  const [session, setSession] = useState<AuthSession | null>(null);

  return (
    <Routes>
      <Route
        path="/"
        element={
          session ? (
            <Navigate to="/home" replace />
          ) : (
            <SignInScreen onSignedIn={setSession} />
          )
        }
      />
      <Route
        path="/activate"
        element={
          session ? (
            <Navigate to="/home" replace />
          ) : (
            <ActivatePinScreen onSignedIn={setSession} />
          )
        }
      />
      <Route
        path="/home"
        element={
          session ? (
            <HomeScreen session={session} onSignOut={() => setSession(null)} />
          ) : (
            <Navigate to="/" replace />
          )
        }
      />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}

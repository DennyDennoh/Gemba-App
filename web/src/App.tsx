import { type FormEvent, useCallback, useEffect, useState } from "react";
import { Link, Navigate, Route, Routes, useNavigate } from "react-router-dom";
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
import { formatEatDateTime } from "./lib/dateEat";
import { fetchWorkspaceData, type GembaWorkspaceData } from "./lib/gembaApi";
import { isSupabaseConfigured } from "./lib/supabaseClient";

type WorkspaceTab = "board" | "alerts" | "staff" | "roles";

function BrandHeader({ subtitle }: { subtitle: string }) {
  return (
    <header className="brand-header">
      <div className="brand-logo-row">
        <img
          src="./kengen-logo.png"
          alt="KenGen logo"
          width={120}
          height={120}
          className="brand-logo"
        />
        <img
          src="./gemba-icon.png"
          alt="Gemba app icon"
          width={88}
          height={88}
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
            Backend not connected yet. Set VITE_SUPABASE_URL and VITE_SUPABASE_ANON_KEY to enable
            sign-in.
          </div>
        )}

        {errorMsg && (
          <div className="banner" role="alert">
            {errorMsg}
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
            {errorMsg}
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
  const [nowText, setNowText] = useState(() => formatEatDateTime(new Date()));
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
    const id = window.setInterval(() => setNowText(formatEatDateTime(new Date())), 30_000);
    return () => window.clearInterval(id);
  }, [loadData]);

  const unreadAlerts = data ? data.alerts.filter((a) => !a.read_at).length : 0;

  return (
    <main className="home-shell">
      <header className="top-bar">
        <div className="top-brand">
          <img
            src="./gemba-icon.png"
            alt="Gemba app icon"
            width={40}
            height={40}
            className="top-gemba-icon"
          />
          <img
            src="./kengen-logo.png"
            alt="KenGen logo"
            width={44}
            height={44}
            className="top-logo"
          />
          <h1 className="top-title">Gemba</h1>
        </div>
        <div className="action-inline-sm">
          <button type="button" className="btn-secondary top-signout" onClick={() => void loadData()}>
            Refresh
          </button>
          <button type="button" className="btn-secondary top-signout" onClick={onSignOut}>
            Sign out
          </button>
        </div>
      </header>

      <section className="card">
        <div className="section-head">
          <div>
            <h2 className="card-heading">{session.staff.full_name}</h2>
            <div className="meta-row">
              <span>
                Staff No: <strong className="meta-strong">{session.staff.staff_number}</strong> •{" "}
                Nairobi Time: <strong className="meta-strong">{nowText}</strong>
              </span>
            </div>
          </div>
          <div className="role-list" aria-label="Assigned roles">
            {(session.roles.length > 0 ? session.roles : ["staff"]).map((role) => (
              <span key={role} className="role-chip">
                {role.replace("_", " ")}
              </span>
            ))}
          </div>
        </div>
      </section>

      <nav className="tab-bar" aria-label="Workspace navigation">
        <button
          type="button"
          className={`tab-btn ${activeTab === "board" ? "tab-btn--active" : ""}`}
          onClick={() => setActiveTab("board")}
        >
          Board
        </button>
        <button
          type="button"
          className={`tab-btn ${activeTab === "alerts" ? "tab-btn--active" : ""}`}
          onClick={() => setActiveTab("alerts")}
        >
          Alerts{unreadAlerts > 0 ? ` (${unreadAlerts})` : ""}
        </button>
        <button
          type="button"
          className={`tab-btn ${activeTab === "staff" ? "tab-btn--active" : ""}`}
          onClick={() => setActiveTab("staff")}
        >
          Staff
        </button>
        <button
          type="button"
          className={`tab-btn ${activeTab === "roles" ? "tab-btn--active" : ""}`}
          onClick={() => setActiveTab("roles")}
        >
          Roles
        </button>
      </nav>

      {notice && (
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
      )}

      {loading && !data ? (
        <section className="card">
          <p className="empty-text">Loading workspace from Supabase...</p>
        </section>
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

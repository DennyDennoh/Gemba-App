import { type FormEvent, useEffect, useState } from "react";
import { Link, Navigate, Route, Routes, useNavigate } from "react-router-dom";
import { PinPad } from "./components/PinPad";
import {
  type AuthSession,
  issueAuthCode,
  type IssuedCodeResult,
  setPinWithCode,
  signInWithPin,
} from "./lib/authApi";
import { formatEatDateTime } from "./lib/dateEat";
import { isSupabaseConfigured } from "./lib/supabaseClient";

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
  const isPrototypeMode = Boolean(import.meta.env.DEV);
  const [staffNumber, setStaffNumber] = useState(isPrototypeMode ? "Kgn71590" : "");
  const [code, setCode] = useState(isPrototypeMode ? "123456" : "");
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

        {isPrototypeMode && (
          <div className="banner" role="status">
            Prototype Owner seed: Staff # <strong>Kgn71590</strong> • One-time code{" "}
            <strong>123456</strong> (valid 24 hours).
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
  const [nowText, setNowText] = useState(() => formatEatDateTime(new Date()));
  const [targetStaff, setTargetStaff] = useState("");
  const [purpose, setPurpose] = useState<"activation" | "reset">("activation");
  const [issuing, setIssuing] = useState(false);
  const [issuedResult, setIssuedResult] = useState<IssuedCodeResult | null>(null);

  const canIssueCodes =
    session.roles.includes("supervisor") ||
    session.roles.includes("assistant_manager") ||
    session.roles.includes("owner");

  useEffect(() => {
    const id = window.setInterval(() => setNowText(formatEatDateTime(new Date())), 30_000);
    return () => window.clearInterval(id);
  }, []);

  async function handleIssueCode(e: FormEvent) {
    e.preventDefault();
    if (!targetStaff.trim()) {
      setIssuedResult({ ok: false, message: "Enter the staff member's staff number." });
      return;
    }
    setIssuing(true);
    const res = await issueAuthCode(session.token, targetStaff, purpose);
    setIssuing(false);
    setIssuedResult(res);
  }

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
        <button type="button" className="btn-secondary top-signout" onClick={onSignOut}>
          Sign out
        </button>
      </header>

      <section className="card">
        <h2 className="card-heading">{session.staff.full_name}</h2>
        <div className="meta-row">
          <span>
            Staff No: <strong className="meta-strong">{session.staff.staff_number}</strong>
          </span>
          <span>
            Access Window Start:{" "}
            <strong className="meta-strong">{formatEatDateTime(session.staff.access_start_at)}</strong>
          </span>
          <span>
            Nairobi Time: <strong className="meta-strong">{nowText}</strong>
          </span>
        </div>
        <div className="role-list" aria-label="Assigned roles">
          {(session.roles.length > 0 ? session.roles : ["staff"]).map((role) => (
            <span key={role} className="role-chip">
              {role.replace("_", " ")}
            </span>
          ))}
        </div>
      </section>

      {canIssueCodes && (
        <section className="card">
          <h2 className="card-heading">Issue Activation or Reset Code</h2>
          <form onSubmit={handleIssueCode} className="form-stack" noValidate>
            <label className="field">
              <span className="field-label">Target Staff Number</span>
              <input
                type="text"
                className="text-input"
                value={targetStaff}
                onChange={(e) => setTargetStaff(e.target.value)}
                placeholder="e.g. Kgn10422"
                autoCapitalize="characters"
                disabled={issuing}
              />
            </label>

            <label className="field">
              <span className="field-label">Code Type</span>
              <select
                className="select-input"
                value={purpose}
                onChange={(e) =>
                  setPurpose(e.target.value === "reset" ? "reset" : "activation")
                }
                disabled={issuing}
              >
                <option value="activation">Activation (new staff)</option>
                <option value="reset">PIN Reset (forgotten / locked)</option>
              </select>
            </label>

            <button type="submit" className="btn-primary" disabled={issuing}>
              {issuing ? "Generating code..." : "Generate 30-Minute Code"}
            </button>
          </form>

          {issuedResult && !issuedResult.ok && (
            <div className="banner" role="alert">
              {issuedResult.message}
            </div>
          )}

          {issuedResult && issuedResult.ok && issuedResult.code && (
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
          )}
        </section>
      )}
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

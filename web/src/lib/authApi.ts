import { createAuthedClient, isSupabaseConfigured, supabaseAnonKey, supabaseUrl } from "./supabaseClient";

export type StaffRole = "staff" | "supervisor" | "assistant_manager" | "owner";

export interface StaffProfile {
  id: string;
  staff_number: string;
  full_name: string;
  access_start_at: string;
}

export interface AuthSession {
  token: string;
  expiresAt: string;
  staff: StaffProfile;
  roles: StaffRole[];
}

export interface AuthResult {
  ok: boolean;
  session?: AuthSession;
  errorCode?: string;
  message?: string;
  attemptsRemaining?: number;
}

export interface IssuedCodeResult {
  ok: boolean;
  staffNumber?: string;
  fullName?: string;
  purpose?: "activation" | "reset";
  code?: string;
  expiresAt?: string;
  message?: string;
}

const AUTH_ERROR_MESSAGES: Record<string, string> = {
  INVALID_CREDENTIALS: "Wrong staff number or 4-digit PIN.",
  LOCKED: "This account is locked after 5 wrong attempts. Ask a Supervisor or Assistant Manager for a reset code.",
  NO_PIN_SET: "No PIN is set for this account yet. Use your activation code to create one.",
  INACTIVE: "This staff account is not active.",
  INVALID_CODE: "That code is invalid, already used, or expired. Ask for a new code.",
  INVALID_PIN: "PIN must be exactly 4 digits.",
  INVALID_INPUT: "Check your staff number, 6-digit code, and 4-digit PIN.",
  NOT_CONFIGURED: "Supabase URL and anon key are not configured for this build yet.",
  NETWORK: "Could not reach the server. Check your connection and try again.",
};

function friendlyAuthError(code: string | undefined, attemptsRemaining?: number): string {
  if (code === "INVALID_CREDENTIALS" && typeof attemptsRemaining === "number") {
    return `Wrong PIN. ${attemptsRemaining} attempt${attemptsRemaining === 1 ? "" : "s"} left before lockout.`;
  }
  return AUTH_ERROR_MESSAGES[code ?? ""] ?? "Sign-in failed. Please try again.";
}

async function callAuthFunction(
  payload: Record<string, unknown>,
  bearerToken?: string,
): Promise<AuthResult> {
  if (!isSupabaseConfigured) {
    return { ok: false, errorCode: "NOT_CONFIGURED", message: AUTH_ERROR_MESSAGES.NOT_CONFIGURED };
  }

  try {
    const headers: Record<string, string> = {
      "Content-Type": "application/json",
      apikey: supabaseAnonKey,
    };
    if (bearerToken) {
      headers.Authorization = `Bearer ${bearerToken}`;
    }

    const res = await fetch(`${supabaseUrl}/functions/v1/gemba-auth`, {
      method: "POST",
      headers,
      body: JSON.stringify(payload),
    });

    const data = (await res.json().catch(() => ({}))) as Record<string, unknown>;
    if (!res.ok || !data.ok) {
      const errorCode = typeof data.error === "string" ? data.error : "AUTH_ERROR";
      const attemptsRemaining =
        typeof data.attempts_remaining === "number" ? data.attempts_remaining : undefined;
      return {
        ok: false,
        errorCode,
        attemptsRemaining,
        message: friendlyAuthError(errorCode, attemptsRemaining),
      };
    }

    return {
      ok: true,
      session: {
        token: String(data.token),
        expiresAt: String(data.expires_at),
        staff: data.staff as StaffProfile,
        roles: Array.isArray(data.roles) ? (data.roles as StaffRole[]) : [],
      },
    };
  } catch {
    return { ok: false, errorCode: "NETWORK", message: AUTH_ERROR_MESSAGES.NETWORK };
  }
}

export function signInWithPin(staffNumber: string, pin: string): Promise<AuthResult> {
  return callAuthFunction({
    action: "sign_in",
    staff_number: staffNumber.trim(),
    pin: pin.trim(),
  });
}

export function setPinWithCode(
  staffNumber: string,
  code: string,
  newPin: string,
): Promise<AuthResult> {
  return callAuthFunction({
    action: "set_pin",
    staff_number: staffNumber.trim(),
    code: code.trim(),
    new_pin: newPin.trim(),
  });
}

export function refreshSession(token: string): Promise<AuthResult> {
  return callAuthFunction({ action: "refresh" }, token);
}

export async function issueAuthCode(
  token: string,
  staffNumber: string,
  purpose: "activation" | "reset",
): Promise<IssuedCodeResult> {
  const client = createAuthedClient(token);
  if (!client) {
    return { ok: false, message: AUTH_ERROR_MESSAGES.NOT_CONFIGURED };
  }

  const { data, error } = await client.rpc("issue_auth_code", {
    p_staff_number: staffNumber.trim(),
    p_purpose: purpose,
  });

  if (error || !data || typeof data !== "object") {
    return { ok: false, message: error?.message ?? "Could not issue code." };
  }

  const row = data as Record<string, unknown>;
  return {
    ok: true,
    staffNumber: String(row.staff_number),
    fullName: String(row.full_name),
    purpose: row.purpose === "reset" ? "reset" : "activation",
    code: String(row.code),
    expiresAt: String(row.expires_at),
  };
}

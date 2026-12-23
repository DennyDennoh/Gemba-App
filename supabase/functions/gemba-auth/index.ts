// =============================================================================
// Gemba — Supabase Edge Function: gemba-auth
// File: supabase/functions/gemba-auth/index.ts
//
// Handles staff-number + 4-digit PIN sign-in, single-use activation/reset code
// redemption, and session token refresh without collecting any email address.
//
// Required Edge Function secrets (see supabase/.env.example):
//   SUPABASE_URL
//   SUPABASE_SERVICE_ROLE_KEY
//   SUPABASE_JWT_SECRET
//   ALLOWED_ORIGINS   (comma-separated exact origins; no wildcard "*")
// =============================================================================

import { createClient } from "jsr:@supabase/supabase-js@2";

const TOKEN_TTL_SECONDS = 60 * 60 * 12; // 12 hours
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const STAFF_NUMBER_RE = /^[A-Za-z0-9]{3,32}$/;
const PIN_RE = /^[0-9]{4}$/;
const CODE_RE = /^[0-9]{6}$/;

const encoder = new TextEncoder();
const decoder = new TextDecoder();

function base64UrlEncode(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlDecode(str: string): Uint8Array {
  const padded = str.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (str.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a[i] ^ b[i];
  }
  return diff === 0;
}

async function importHmacKey(secret: string, usages: KeyUsage[]): Promise<CryptoKey> {
  return crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    usages,
  );
}

async function signStaffJwt(
  secret: string,
  staffId: string,
  staffNumber: string,
  roles: string[],
): Promise<{ token: string; expiresAt: string }> {
  const now = Math.floor(Date.now() / 1000);
  const exp = now + TOKEN_TTL_SECONDS;
  const header = base64UrlEncode(encoder.encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const payload = base64UrlEncode(
    encoder.encode(
      JSON.stringify({
        aud: "authenticated",
        role: "authenticated",
        sub: staffId,
        staff_id: staffId,
        staff_number: staffNumber,
        roles,
        iat: now,
        exp,
      }),
    ),
  );
  const signingInput = `${header}.${payload}`;
  const key = await importHmacKey(secret, ["sign"]);
  const signature = await crypto.subtle.sign("HMAC", key, encoder.encode(signingInput));
  return {
    token: `${signingInput}.${base64UrlEncode(new Uint8Array(signature))}`,
    expiresAt: new Date(exp * 1000).toISOString(),
  };
}

async function verifyStaffJwt(
  secret: string,
  token: string,
): Promise<{ staff_id: string } | null> {
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  const [header, payload, signature] = parts;
  try {
    const parsedHeader = JSON.parse(decoder.decode(base64UrlDecode(header))) as Record<string, unknown>;
    if (parsedHeader.alg !== "HS256") return null;

    const signKey = await importHmacKey(secret, ["sign"]);
    const computed = new Uint8Array(
      await crypto.subtle.sign("HMAC", signKey, encoder.encode(`${header}.${payload}`)),
    );
    if (!timingSafeEqual(computed, base64UrlDecode(signature))) return null;

    const parsed = JSON.parse(decoder.decode(base64UrlDecode(payload))) as Record<string, unknown>;
    const exp = typeof parsed.exp === "number" ? parsed.exp : 0;
    if (exp <= Math.floor(Date.now() / 1000)) return null;
    const staffId = typeof parsed.staff_id === "string" ? parsed.staff_id : "";
    if (!UUID_RE.test(staffId)) return null;
    return { staff_id: staffId };
  } catch {
    return null;
  }
}

function getCorsHeaders(req: Request): Record<string, string> {
  const rawAllowed = (Deno.env.get("ALLOWED_ORIGINS") ?? "").trim();
  const allowedList = rawAllowed
    .split(",")
    .map((o) => o.trim())
    .filter((o) => o.length > 0 && o !== "*");

  const origin = req.headers.get("origin") ?? "";
  const headers: Record<string, string> = {
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Access-Control-Allow-Headers": "authorization, content-type, apikey, x-client-info",
    "Vary": "Origin",
    "Cache-Control": "no-store",
  };

  if (origin && allowedList.includes(origin)) {
    headers["Access-Control-Allow-Origin"] = origin;
  }
  return headers;
}

function jsonResponse(
  req: Request,
  status: number,
  body: Record<string, unknown>,
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      ...getCorsHeaders(req),
    },
  });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: getCorsHeaders(req) });
  }

  if (req.method !== "POST") {
    return jsonResponse(req, 405, { ok: false, error: "METHOD_NOT_ALLOWED" });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const jwtSecret = Deno.env.get("SUPABASE_JWT_SECRET") ?? "";

  if (!supabaseUrl || !serviceRoleKey || !jwtSecret) {
    return jsonResponse(req, 500, { ok: false, error: "SERVER_MISCONFIGURED" });
  }

  let body: Record<string, unknown>;
  try {
    body = (await req.json()) as Record<string, unknown>;
  } catch {
    return jsonResponse(req, 400, { ok: false, error: "INVALID_JSON" });
  }

  const action = typeof body.action === "string" ? body.action : "";
  const admin = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  if (action === "sign_in") {
    const staffNumber = typeof body.staff_number === "string" ? body.staff_number.trim() : "";
    const pin = typeof body.pin === "string" ? body.pin.trim() : "";

    if (!STAFF_NUMBER_RE.test(staffNumber) || !PIN_RE.test(pin)) {
      return jsonResponse(req, 400, { ok: false, error: "INVALID_CREDENTIALS" });
    }

    const { data, error } = await admin.rpc("verify_staff_pin", {
      p_staff_number: staffNumber,
      p_pin: pin,
    });

    if (error || !data || typeof data !== "object") {
      return jsonResponse(req, 500, { ok: false, error: "AUTH_ERROR" });
    }

    const result = data as Record<string, unknown>;
    if (!result.ok) {
      const code = String(result.error ?? "INVALID_CREDENTIALS");
      const status = code === "LOCKED" ? 423 : code === "INACTIVE" ? 403 : 401;
      return jsonResponse(req, status, result);
    }

    const staff = result.staff as { id: string; staff_number: string; full_name: string; access_start_at: string };
    const roles = Array.isArray(result.roles) ? (result.roles as string[]) : [];
    const { token, expiresAt } = await signStaffJwt(jwtSecret, staff.id, staff.staff_number, roles);

    return jsonResponse(req, 200, { ok: true, token, expires_at: expiresAt, staff, roles });
  }

  if (action === "set_pin") {
    const staffNumber = typeof body.staff_number === "string" ? body.staff_number.trim() : "";
    const code = typeof body.code === "string" ? body.code.trim() : "";
    const newPin = typeof body.new_pin === "string" ? body.new_pin.trim() : "";

    if (!STAFF_NUMBER_RE.test(staffNumber) || !CODE_RE.test(code) || !PIN_RE.test(newPin)) {
      return jsonResponse(req, 400, { ok: false, error: "INVALID_INPUT" });
    }

    const { data, error } = await admin.rpc("activate_or_reset_pin", {
      p_staff_number: staffNumber,
      p_code: code,
      p_new_pin: newPin,
    });

    if (error || !data || typeof data !== "object") {
      return jsonResponse(req, 500, { ok: false, error: "AUTH_ERROR" });
    }

    const result = data as Record<string, unknown>;
    if (!result.ok) {
      return jsonResponse(req, 401, result);
    }

    const staff = result.staff as { id: string; staff_number: string; full_name: string; access_start_at: string };
    const roles = Array.isArray(result.roles) ? (result.roles as string[]) : [];
    const { token, expiresAt } = await signStaffJwt(jwtSecret, staff.id, staff.staff_number, roles);

    return jsonResponse(req, 200, { ok: true, token, expires_at: expiresAt, staff, roles });
  }

  if (action === "refresh") {
    const authHeader = req.headers.get("authorization") ?? "";
    const bearer = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
    if (!bearer) {
      return jsonResponse(req, 401, { ok: false, error: "UNAUTHORIZED" });
    }

    const verified = await verifyStaffJwt(jwtSecret, bearer);
    if (!verified) {
      return jsonResponse(req, 401, { ok: false, error: "UNAUTHORIZED" });
    }

    const { data, error } = await admin.rpc("get_active_staff_session", {
      p_staff_id: verified.staff_id,
    });

    if (error || !data || typeof data !== "object") {
      return jsonResponse(req, 401, { ok: false, error: "UNAUTHORIZED" });
    }

    const result = data as Record<string, unknown>;
    if (!result.ok) {
      return jsonResponse(req, 403, { ok: false, error: "INACTIVE" });
    }

    const staff = result.staff as { id: string; staff_number: string; full_name: string; access_start_at: string };
    const roles = Array.isArray(result.roles) ? (result.roles as string[]) : [];
    const { token, expiresAt } = await signStaffJwt(jwtSecret, staff.id, staff.staff_number, roles);

    return jsonResponse(req, 200, { ok: true, token, expires_at: expiresAt, staff, roles });
  }

  return jsonResponse(req, 400, { ok: false, error: "UNKNOWN_ACTION" });
});

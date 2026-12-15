/** Minimal backend client for the Phase 0 test app. Every call hits the real API. */

const BASE_KEY = "ec.apiBaseUrl";
const TOKEN_KEY = "ec.accessToken";

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

export const session = {
  get baseUrl(): string {
    return localStorage.getItem(BASE_KEY) ?? import.meta.env.VITE_API_BASE_URL ?? "";
  },
  set baseUrl(v: string) {
    localStorage.setItem(BASE_KEY, v.replace(/\/+$/, ""));
  },
  get token(): string | null {
    return sessionStorage.getItem(TOKEN_KEY);
  },
  set token(v: string | null) {
    if (v) sessionStorage.setItem(TOKEN_KEY, v);
    else sessionStorage.removeItem(TOKEN_KEY);
  },
};

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (session.token) headers.Authorization = `Bearer ${session.token}`;
  const r = await fetch(`${session.baseUrl}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const data = r.status === 204 ? null : await r.json().catch(() => null);
  if (!r.ok) {
    const err = data?.error ?? {};
    throw new ApiError(r.status, err.code ?? "HTTP_ERROR", err.message ?? `HTTP ${r.status}`);
  }
  return data as T;
}

export interface LiveKitJoin {
  url: string;
  room: string;
  token: string;
  expires_in: number;
}

export interface CallInfo {
  id: string;
  state: "ringing" | "active" | "ended";
  end_reason: string | null;
  callee_id: string;
}

export const api = {
  login: (email: string, password: string) =>
    call<{ access_token: string; expires_in: number }>("POST", "/api/v1/auth/login", {
      email,
      password,
    }),
  registerDevice: (body: { platform: string; push_token: string; apns_env?: string; app_version?: string }) =>
    call<{ device_id: string; device_secret: string }>("POST", "/api/v1/devices", body),
  lookup: (email: string) =>
    call<{ id: string; display_name: string }>(
      "GET",
      `/api/v1/employees/lookup?email=${encodeURIComponent(email)}`,
    ),
  openDirect: (employeeId: string) =>
    call<{ id: string }>("POST", "/api/v1/conversations/direct", { employee_id: employeeId }),
  startCall: (conversationId: string) =>
    call<{ call: CallInfo; livekit: LiveKitJoin }>("POST", "/api/v1/calls", {
      conversation_id: conversationId,
    }),
  getCall: (id: string) => call<{ call: CallInfo }>("GET", `/api/v1/calls/${id}`),
  cancel: (id: string) => call<{ call: CallInfo }>("POST", `/api/v1/calls/${id}/cancel`),
  hangup: (id: string) => call<{ call: CallInfo }>("POST", `/api/v1/calls/${id}/hangup`),
};

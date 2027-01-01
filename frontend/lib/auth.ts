import { createCipheriv, createDecipheriv, createHash, createHmac, randomBytes, timingSafeEqual } from "node:crypto";
import { cookies } from "next/headers";

export type SessionUser = {
  sub: string;
  username: string;
  name: string;
  email?: string;
  roles: string[];
};

type StoredSession = {
  id: string;
  accessToken: string;
  refreshToken?: string;
  idToken?: string;
  accessTokenExpiresAt: number;
  createdAt: number;
  user: SessionUser;
};

type OidcTransaction = {
  state: string;
  nonce: string;
  codeVerifier: string;
  next: string;
  createdAt: number;
};

export const SESSION_COOKIE = "et_session";
export const TX_COOKIE = "et_oidc_tx";

const globalStore = globalThis as typeof globalThis & {
  __energytwinSessions?: Map<string, StoredSession>;
  __energytwinEphemeralSecret?: string;
};

function sessions(): Map<string, StoredSession> {
  if (!globalStore.__energytwinSessions) {
    globalStore.__energytwinSessions = new Map();
  }
  return globalStore.__energytwinSessions;
}

export function authConfig() {
  const publicBase = (process.env.KEYCLOAK_PUBLIC_URL || "http://localhost:8085").replace(/\/+$/, "");
  const internalBase = (process.env.KEYCLOAK_INTERNAL_URL || publicBase).replace(/\/+$/, "");
  const realm = process.env.KEYCLOAK_REALM || "energytwin";
  const clientId = process.env.KEYCLOAK_WEB_CLIENT_ID || "energytwin-web";
  const webPublicUrl = (process.env.WEB_PUBLIC_URL || "http://localhost:3000").replace(/\/+$/, "");
  const secureCookie = webPublicUrl.startsWith("https://");
  return {
    publicBase,
    internalBase,
    realm,
    clientId,
    webPublicUrl,
    secureCookie,
    issuer: `${publicBase}/realms/${realm}`,
    authorizationEndpoint: `${publicBase}/realms/${realm}/protocol/openid-connect/auth`,
    logoutEndpoint: `${publicBase}/realms/${realm}/protocol/openid-connect/logout`,
    tokenEndpoint: `${internalBase}/realms/${realm}/protocol/openid-connect/token`,
    redirectUri: `${webPublicUrl}/api/auth/callback`,
    postLogoutRedirectUri: `${webPublicUrl}/login?logged_out=1`,
  };
}

function sessionSecretKey(): Buffer {
  let raw = process.env.WEB_SESSION_SECRET;
  if (!raw || raw.trim().length < 16) {
    if (!globalStore.__energytwinEphemeralSecret) {
      globalStore.__energytwinEphemeralSecret = randomBytes(32).toString("hex");
    }
    raw = globalStore.__energytwinEphemeralSecret;
  }
  return createHash("sha256").update(raw, "utf8").digest();
}

export function sanitizeNextPath(candidate: string | null | undefined): string {
  if (!candidate || !candidate.startsWith("/") || candidate.startsWith("//") || candidate.startsWith("/api/")) {
    return "/";
  }
  return candidate;
}

export function createPkcePair(): { codeVerifier: string; codeChallenge: string } {
  const codeVerifier = randomBytes(32).toString("base64url");
  const codeChallenge = createHash("sha256").update(codeVerifier, "ascii").digest("base64url");
  return { codeVerifier, codeChallenge };
}

export function createRandomToken(): string {
  return randomBytes(24).toString("base64url");
}

export function sealTransaction(tx: OidcTransaction): string {
  const iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", sessionSecretKey(), iv);
  const plaintext = Buffer.from(JSON.stringify(tx), "utf8");
  const encrypted = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  const tag = cipher.getAuthTag();
  return `${iv.toString("base64url")}.${tag.toString("base64url")}.${encrypted.toString("base64url")}`;
}

export function unsealTransaction(cookieValue: string | undefined): OidcTransaction | null {
  if (!cookieValue) return null;
  const parts = cookieValue.split(".");
  if (parts.length !== 3) return null;
  try {
    const iv = Buffer.from(parts[0], "base64url");
    const tag = Buffer.from(parts[1], "base64url");
    const ciphertext = Buffer.from(parts[2], "base64url");
    const decipher = createDecipheriv("aes-256-gcm", sessionSecretKey(), iv);
    decipher.setAuthTag(tag);
    const decrypted = Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString("utf8");
    const parsed = JSON.parse(decrypted) as OidcTransaction;
    if (!parsed.state || !parsed.nonce || !parsed.codeVerifier) return null;
    if (Date.now() - parsed.createdAt > 5 * 60 * 1000) return null;
    return parsed;
  } catch {
    return null;
  }
}

function signSessionId(id: string): string {
  const mac = createHmac("sha256", sessionSecretKey()).update(id, "utf8").digest("base64url");
  return `${id}.${mac}`;
}

function verifySignedSessionId(cookieValue: string | undefined): string | null {
  if (!cookieValue) return null;
  const idx = cookieValue.lastIndexOf(".");
  if (idx <= 0) return null;
  const id = cookieValue.slice(0, idx);
  const provided = cookieValue.slice(idx + 1);
  const expected = createHmac("sha256", sessionSecretKey()).update(id, "utf8").digest("base64url");
  const a = Buffer.from(provided, "utf8");
  const b = Buffer.from(expected, "utf8");
  if (a.length !== b.length || !timingSafeEqual(a, b)) return null;
  return id;
}

function decodeJwtPayload(token: string): Record<string, unknown> | null {
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  try {
    const json = Buffer.from(parts[1], "base64url").toString("utf8");
    const parsed = JSON.parse(json);
    return parsed && typeof parsed === "object" ? (parsed as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

function extractRoles(payload: Record<string, unknown> | null): string[] {
  if (!payload) return [];
  const found = new Set<string>();
  const realmAccess = payload.realm_access;
  if (realmAccess && typeof realmAccess === "object" && "roles" in realmAccess) {
    const list = (realmAccess as { roles?: unknown }).roles;
    if (Array.isArray(list)) {
      for (const role of list) {
        if (typeof role === "string" && role.trim()) found.add(role.trim().toUpperCase());
      }
    }
  }
  if (Array.isArray(payload.roles)) {
    for (const role of payload.roles) {
      if (typeof role === "string" && role.trim()) found.add(role.trim().toUpperCase());
    }
  }
  const relevant = ["ADMIN", "OPERATOR", "USER"];
  return relevant.filter(r => found.has(r));
}

function buildUser(accessPayload: Record<string, unknown>, idPayload: Record<string, unknown> | null): SessionUser {
  const sub = String(idPayload?.sub || accessPayload.sub || "");
  const username = String(idPayload?.preferred_username || accessPayload.preferred_username || sub);
  const name = String(idPayload?.name || accessPayload.name || username);
  const email = typeof (idPayload?.email ?? accessPayload.email) === "string"
    ? String(idPayload?.email ?? accessPayload.email)
    : undefined;
  const roles = extractRoles(accessPayload);
  return { sub, username, name, email, roles: roles.length ? roles : extractRoles(idPayload) };
}

export function createSessionFromTokens(tokens: {
  access_token: string;
  refresh_token?: string;
  id_token?: string;
  expires_in?: number;
}, expectedNonce?: string): { signedCookie: string; session: StoredSession } {
  const cfg = authConfig();
  const accessPayload = decodeJwtPayload(tokens.access_token);
  const idPayload = tokens.id_token ? decodeJwtPayload(tokens.id_token) : null;
  if (!accessPayload || !accessPayload.sub) {
    throw new Error("Invalid access token payload");
  }
  if (accessPayload.iss !== cfg.issuer) {
    throw new Error(`Unexpected token issuer: ${String(accessPayload.iss)}`);
  }
  if (expectedNonce && (!idPayload || idPayload.nonce !== expectedNonce)) {
    throw new Error("OIDC nonce mismatch");
  }
  const ttlSec = typeof tokens.expires_in === "number" && tokens.expires_in > 0 ? tokens.expires_in : 300;
  const id = randomBytes(32).toString("base64url");
  const session: StoredSession = {
    id,
    accessToken: tokens.access_token,
    refreshToken: tokens.refresh_token,
    idToken: tokens.id_token,
    accessTokenExpiresAt: Date.now() + ttlSec * 1000,
    createdAt: Date.now(),
    user: buildUser(accessPayload, idPayload),
  };
  pruneSessions();
  sessions().set(id, session);
  return { signedCookie: signSessionId(id), session };
}

function pruneSessions() {
  const cutoff = Date.now() - 12 * 60 * 60 * 1000;
  for (const [key, value] of sessions().entries()) {
    if (value.createdAt < cutoff) {
      sessions().delete(key);
    }
  }
}

async function refreshStoredSession(session: StoredSession): Promise<StoredSession | null> {
  if (!session.refreshToken) {
    sessions().delete(session.id);
    return null;
  }
  const cfg = authConfig();
  const form = new URLSearchParams({
    grant_type: "refresh_token",
    client_id: cfg.clientId,
    refresh_token: session.refreshToken,
  });
  try {
    const response = await fetch(cfg.tokenEndpoint, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded" },
      body: form.toString(),
      cache: "no-store",
      signal: AbortSignal.timeout(8_000),
    });
    if (!response.ok) {
      sessions().delete(session.id);
      return null;
    }
    const payload = (await response.json()) as {
      access_token?: string;
      refresh_token?: string;
      id_token?: string;
      expires_in?: number;
    };
    if (!payload.access_token) {
      sessions().delete(session.id);
      return null;
    }
    const accessPayload = decodeJwtPayload(payload.access_token);
    const idPayload = payload.id_token ? decodeJwtPayload(payload.id_token) : null;
    if (!accessPayload || accessPayload.iss !== cfg.issuer) {
      sessions().delete(session.id);
      return null;
    }
    const ttlSec = typeof payload.expires_in === "number" && payload.expires_in > 0 ? payload.expires_in : 300;
    const updated: StoredSession = {
      ...session,
      accessToken: payload.access_token,
      refreshToken: payload.refresh_token || session.refreshToken,
      idToken: payload.id_token || session.idToken,
      accessTokenExpiresAt: Date.now() + ttlSec * 1000,
      user: buildUser(accessPayload, idPayload),
    };
    sessions().set(session.id, updated);
    return updated;
  } catch {
    sessions().delete(session.id);
    return null;
  }
}

export async function getValidSession(): Promise<StoredSession | null> {
  const cookieStore = await cookies();
  const id = verifySignedSessionId(cookieStore.get(SESSION_COOKIE)?.value);
  if (!id) return null;
  const session = sessions().get(id);
  if (!session) return null;
  if (Date.now() < session.accessTokenExpiresAt - 30_000) {
    return session;
  }
  return refreshStoredSession(session);
}

export async function getValidAccessToken(): Promise<string | null> {
  const session = await getValidSession();
  return session?.accessToken ?? null;
}

export async function destroyCurrentSession(): Promise<{ idToken?: string }> {
  const cookieStore = await cookies();
  const id = verifySignedSessionId(cookieStore.get(SESSION_COOKIE)?.value);
  if (!id) return {};
  const existing = sessions().get(id);
  sessions().delete(id);
  return { idToken: existing?.idToken };
}

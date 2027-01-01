import { NextRequest, NextResponse } from "next/server";
import {
  SESSION_COOKIE,
  TX_COOKIE,
  authConfig,
  createSessionFromTokens,
  sanitizeNextPath,
  unsealTransaction,
} from "../../../../lib/auth";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  const cfg = authConfig();
  const loginFail = (reason: string) => {
    const res = NextResponse.redirect(new URL(`/login?error=${encodeURIComponent(reason)}`, cfg.webPublicUrl), 302);
    res.cookies.delete(TX_COOKIE);
    return res;
  };

  const error = request.nextUrl.searchParams.get("error");
  if (error) {
    return loginFail("auth_cancelled");
  }

  const code = request.nextUrl.searchParams.get("code");
  const state = request.nextUrl.searchParams.get("state");
  const tx = unsealTransaction(request.cookies.get(TX_COOKIE)?.value);
  if (!code || !state || !tx || tx.state !== state) {
    return loginFail("invalid_state");
  }

  const form = new URLSearchParams({
    grant_type: "authorization_code",
    client_id: cfg.clientId,
    redirect_uri: cfg.redirectUri,
    code,
    code_verifier: tx.codeVerifier,
  });

  try {
    const tokenRes = await fetch(cfg.tokenEndpoint, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded" },
      body: form.toString(),
      cache: "no-store",
      signal: AbortSignal.timeout(10_000),
    });
    if (!tokenRes.ok) {
      return loginFail("token_exchange_failed");
    }
    const tokens = (await tokenRes.json()) as {
      access_token: string;
      refresh_token?: string;
      id_token?: string;
      expires_in?: number;
    };
    const { signedCookie } = createSessionFromTokens(tokens, tx.nonce);
    const destination = new URL(sanitizeNextPath(tx.next), cfg.webPublicUrl);
    const response = NextResponse.redirect(destination, 302);
    response.cookies.delete(TX_COOKIE);
    response.cookies.set(SESSION_COOKIE, signedCookie, {
      httpOnly: true,
      sameSite: "lax",
      secure: cfg.secureCookie,
      path: "/",
      maxAge: 60 * 60 * 8,
    });
    return response;
  } catch {
    return loginFail("keycloak_unavailable");
  }
}

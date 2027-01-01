import { NextRequest, NextResponse } from "next/server";
import {
  TX_COOKIE,
  authConfig,
  createPkcePair,
  createRandomToken,
  sanitizeNextPath,
  sealTransaction,
} from "../../../../lib/auth";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  const cfg = authConfig();
  const next = sanitizeNextPath(request.nextUrl.searchParams.get("next"));
  const state = createRandomToken();
  const nonce = createRandomToken();
  const { codeVerifier, codeChallenge } = createPkcePair();

  const authUrl = new URL(cfg.authorizationEndpoint);
  authUrl.searchParams.set("client_id", cfg.clientId);
  authUrl.searchParams.set("redirect_uri", cfg.redirectUri);
  authUrl.searchParams.set("response_type", "code");
  authUrl.searchParams.set("scope", "openid profile email");
  authUrl.searchParams.set("state", state);
  authUrl.searchParams.set("nonce", nonce);
  authUrl.searchParams.set("code_challenge", codeChallenge);
  authUrl.searchParams.set("code_challenge_method", "S256");

  const response = NextResponse.redirect(authUrl, 302);
  response.cookies.set(
    TX_COOKIE,
    sealTransaction({ state, nonce, codeVerifier, next, createdAt: Date.now() }),
    {
      httpOnly: true,
      sameSite: "lax",
      secure: cfg.secureCookie,
      path: "/",
      maxAge: 300,
    },
  );
  return response;
}

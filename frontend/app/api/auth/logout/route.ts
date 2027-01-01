import { NextResponse } from "next/server";
import { SESSION_COOKIE, TX_COOKIE, authConfig, destroyCurrentSession } from "../../../../lib/auth";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST() {
  const cfg = authConfig();
  const { idToken } = await destroyCurrentSession();

  const logoutUrl = new URL(cfg.logoutEndpoint);
  logoutUrl.searchParams.set("client_id", cfg.clientId);
  logoutUrl.searchParams.set("post_logout_redirect_uri", cfg.postLogoutRedirectUri);
  if (idToken) {
    logoutUrl.searchParams.set("id_token_hint", idToken);
  }

  const response = NextResponse.redirect(logoutUrl, 303);
  response.cookies.delete(SESSION_COOKIE);
  response.cookies.delete(TX_COOKIE);
  return response;
}

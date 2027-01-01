import { NextRequest } from "next/server";
import { getValidAccessToken } from "../../../lib/auth";

export async function forwardAlert(request: NextRequest, path: string[] = []): Promise<Response> {
  if (path.some(segment => !/^[a-zA-Z0-9-]{1,80}$/.test(segment))) {
    return Response.json({ error: "Adresse demandée invalide" }, { status: 400 });
  }
  const accessToken = await getValidAccessToken();
  if (!accessToken) {
    return Response.json(
      { error: "Authentification requise. Veuillez vous reconnecter." },
      { status: 401, headers: { "cache-control": "no-store" } },
    );
  }
  const gateway = (process.env.ALERTS_GATEWAY_URL || process.env.METER_GATEWAY_URL ||
    (process.env.NODE_ENV === "production" ? "http://api-gateway:8080" : "http://127.0.0.1:8090")).replace(/\/$/, "");
  const target = new URL(`${gateway}/api/v1/alerts${path.length ? `/${path.join("/")}` : ""}`);
  target.search = request.nextUrl.search;
  const headers = new Headers({
    accept: "application/json",
    authorization: `Bearer ${accessToken}`,
  });
  const method = request.method;
  let body: string | undefined;
  if (["POST", "PUT", "PATCH"].includes(method)) {
    if (!(request.headers.get("content-type") || "").startsWith("application/json")) {
      return Response.json({ error: "Corps JSON requis" }, { status: 415 });
    }
    body = await request.text();
    headers.set("content-type", "application/json");
  }
  try {
    const upstream = await fetch(target, { method, headers, body, cache: "no-store", signal: AbortSignal.timeout(10000) });
    return new Response(await upstream.arrayBuffer(), { status: upstream.status, headers: {
      "content-type": upstream.headers.get("content-type") || "application/json", "cache-control": "no-store",
    } });
  } catch {
    return Response.json({ error: "Les alertes sont momentanément indisponibles. Réessayez plus tard." },
      { status: 503, headers: { "cache-control": "no-store" } });
  }
}

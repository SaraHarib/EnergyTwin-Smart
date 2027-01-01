import { NextRequest } from "next/server";
import { getValidAccessToken } from "./auth";

/** Server-side, route-restricted proxy. Browser never reaches Docker-internal addresses or raw tokens. */
export async function forwardMeterRequest(request: NextRequest, path: string[]): Promise<Response> {
  if (!Array.isArray(path) || path.some(segment => !/^[a-zA-Z0-9-]{1,80}$/.test(segment))) {
    return Response.json({ error: "Adresse demandée invalide" }, { status: 400 });
  }
  const accessToken = await getValidAccessToken();
  if (!accessToken) {
    return Response.json(
      { error: "Authentification requise. Veuillez vous reconnecter." },
      { status: 401, headers: { "cache-control": "no-store" } },
    );
  }
  const gateway = (process.env.METER_GATEWAY_URL ||
    (process.env.NODE_ENV === "production" ? "http://api-gateway:8080" : "http://127.0.0.1:8090"))
    .replace(/\/$/, "");
  const suffix = path.length ? `/${path.join("/")}` : "";
  const target = new URL(`${gateway}/api/v1/meters${suffix}`);
  target.search = request.nextUrl.search;

  const headers = new Headers({
    accept: "application/json",
    authorization: `Bearer ${accessToken}`,
  });
  let body: BodyInit | undefined;
  if (request.method === "POST" || request.method === "PATCH") {
    const contentType = request.headers.get("content-type") || "";
    if (request.method === "POST" && contentType.startsWith("multipart/form-data")) {
      body = await request.formData();
    } else if (contentType.startsWith("application/json")) {
      body = await request.text();
      headers.set("content-type", "application/json");
    } else {
      return Response.json({ error: "Type de contenu non accepté" }, { status: 415 });
    }
  }

  try {
    const upstream = await fetch(target, {
      method: request.method,
      headers,
      body,
      cache: "no-store",
      signal: AbortSignal.timeout(30000),
    });
    return new Response(await upstream.arrayBuffer(), {
      status: upstream.status,
      headers: {
        "content-type": upstream.headers.get("content-type") || "application/json",
        "cache-control": "no-store",
      },
    });
  } catch {
    return Response.json(
      { error: "Les compteurs sont momentanément indisponibles. Réessayez plus tard." },
      { status: 503, headers: { "cache-control": "no-store" } },
    );
  }
}

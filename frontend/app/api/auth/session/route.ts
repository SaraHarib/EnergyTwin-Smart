import { NextResponse } from "next/server";
import { getValidSession } from "../../../../lib/auth";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET() {
  const session = await getValidSession();
  if (!session) {
    return NextResponse.json(
      { authenticated: false, user: null },
      { status: 200, headers: { "cache-control": "no-store" } },
    );
  }
  return NextResponse.json(
    { authenticated: true, user: session.user },
    { status: 200, headers: { "cache-control": "no-store" } },
  );
}

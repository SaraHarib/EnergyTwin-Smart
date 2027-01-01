import { NextRequest } from "next/server";
import { forwardMeterRequest } from "../../../../lib/meter-gateway";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Context = { params: Promise<{ path: string[] }> };

export async function GET(request: NextRequest, context: Context) {
  const { path } = await context.params;
  return forwardMeterRequest(request, path);
}
export async function POST(request: NextRequest, context: Context) {
  const { path } = await context.params;
  return forwardMeterRequest(request, path);
}
export async function PATCH(request: NextRequest, context: Context) {
  const { path } = await context.params;
  return forwardMeterRequest(request, path);
}

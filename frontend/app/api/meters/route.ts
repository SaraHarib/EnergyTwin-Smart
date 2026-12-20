import { NextRequest } from "next/server";
import { forwardMeterRequest } from "../../../lib/meter-gateway";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  return forwardMeterRequest(request, []);
}
export async function POST(request: NextRequest) {
  return forwardMeterRequest(request, []);
}

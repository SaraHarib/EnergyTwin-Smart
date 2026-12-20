import { NextRequest } from "next/server";
import { forwardAlert } from "./proxy";
export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export async function GET(request: NextRequest) { return forwardAlert(request); }

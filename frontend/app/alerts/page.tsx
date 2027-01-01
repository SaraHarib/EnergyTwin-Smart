import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { getValidSession } from "../../lib/auth";
import AlertsWorkspace from "./workspace";

export const dynamic = "force-dynamic";

export const metadata: Metadata = { title: "Alertes et seuils | EnergyTwin Smart", description: "Règles de seuil et suivi des alertes" };

export default async function AlertsPage() {
  const session = await getValidSession();
  if (!session) redirect("/login?next=/alerts");
  return <AlertsWorkspace />;
}

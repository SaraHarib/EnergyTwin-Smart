import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { getValidSession } from "../../lib/auth";
import MeterWorkspace from "./meter-workspace";

export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: "Compteurs et consommation | EnergyTwin Smart",
  description: "Suivi des compteurs, historiques horaires et import CSV",
};

export default async function MetersPage() {
  const session = await getValidSession();
  if (!session) redirect("/login?next=/meters");
  return <MeterWorkspace />;
}

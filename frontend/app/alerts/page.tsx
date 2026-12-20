import type { Metadata } from "next";
import AlertsWorkspace from "./workspace";

export const metadata: Metadata = { title: "Alertes et seuils | EnergyTwin Smart", description: "Règles de seuil et suivi des alertes" };
export default function AlertsPage() { return <AlertsWorkspace />; }

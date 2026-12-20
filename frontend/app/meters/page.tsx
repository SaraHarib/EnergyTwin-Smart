import type { Metadata } from "next";
import MeterWorkspace from "./meter-workspace";

export const metadata: Metadata = {
  title: "Compteurs et consommation | EnergyTwin Smart",
  description: "Suivi des compteurs, historiques horaires et import CSV",
};

export default function MetersPage() {
  return <MeterWorkspace />;
}

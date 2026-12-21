import type { ReactNode } from "react";
import AppNavigation from "../components/shell/AppNavigation";
import "./globals.css";

export const metadata = {
  title: { default: "EnergyTwin Smart | Pilotage énergétique", template: "%s | EnergyTwin Smart" },
  description: "Suivez vos consommations, explorez vos prévisions et gardez vos alertes sous contrôle.",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="fr">
      <body>
        <div className="et-shell">
          <AppNavigation />
          <div className="et-main-column">
            <header className="et-topbar">
              <div className="et-topbar-label"><span className="et-status-dot" aria-hidden="true" /> Plateforme de pilotage énergétique</div>
              <div className="et-topbar-actions"><span className="et-utc">Heures affichées en UTC</span><a href="/forecasts">Explorer les prévisions <span aria-hidden="true">↗</span></a></div>
            </header>
            <div className="et-page-content">{children}</div>
          </div>
        </div>
      </body>
    </html>
  );
}

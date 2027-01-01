import type { ReactNode } from "react";
import AppNavigation from "../components/shell/AppNavigation";
import { getValidSession } from "../lib/auth";
import "./globals.css";

export const metadata = {
  title: { default: "EnergyTwin Smart | Pilotage énergétique", template: "%s | EnergyTwin Smart" },
  description: "Suivez vos consommations, explorez vos prévisions et gardez vos alertes sous contrôle.",
};

const ROLE_LABELS: Record<string, string> = {
  ADMIN: "Administrateur",
  OPERATOR: "Opérateur",
  USER: "Utilisateur",
};

export default async function RootLayout({ children }: { children: ReactNode }) {
  const session = await getValidSession();
  const user = session?.user ?? null;
  const primaryRole = user?.roles?.[0] ? (ROLE_LABELS[user.roles[0]] ?? user.roles[0]) : null;

  return (
    <html lang="fr">
      <body>
        <div className="et-shell">
          <AppNavigation />
          <div className="et-main-column">
            <header className="et-topbar">
              <div className="et-topbar-label">
                <span className="et-status-dot" aria-hidden="true" /> Plateforme de pilotage énergétique
              </div>
              <div className="et-topbar-actions">
                <span className="et-utc">Heures affichées en UTC</span>
                {user ? (
                  <>
                    <span className="et-user-chip" title={user.email ?? user.username}>
                      <strong>{user.name || user.username}</strong>
                      {primaryRole && <em className="et-role-pill">{primaryRole}</em>}
                    </span>
                    <form method="post" action="/api/auth/logout" className="et-logout-form">
                      <button type="submit" className="et-logout-btn">Se déconnecter</button>
                    </form>
                  </>
                ) : (
                  <a href="/login">Se connecter <span aria-hidden="true">→</span></a>
                )}
              </div>
            </header>
            <div className="et-page-content">{children}</div>
          </div>
        </div>
      </body>
    </html>
  );
}

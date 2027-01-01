import { redirect } from "next/navigation";
import { getValidSession, sanitizeNextPath } from "../../lib/auth";
import styles from "./login.module.css";

export const dynamic = "force-dynamic";
export const metadata = { title: "Connexion" };

const ERROR_MESSAGES: Record<string, string> = {
  auth_cancelled: "La connexion a été annulée ou refusée par Keycloak.",
  invalid_state: "La session de connexion a expiré. Relancez l’authentification.",
  token_exchange_failed: "Impossible de valider le code d’autorisation auprès de Keycloak.",
  keycloak_unavailable: "Le serveur d’authentification Keycloak est momentanément indisponible.",
};

export default async function LoginPage({
  searchParams,
}: {
  searchParams: Promise<{ next?: string; error?: string; logged_out?: string }>;
}) {
  const params = await searchParams;
  const next = sanitizeNextPath(params.next);
  const session = await getValidSession();
  if (session) {
    redirect(next);
  }

  const errorText = params.error ? ERROR_MESSAGES[params.error] ?? "Erreur d’authentification." : null;
  const loggedOut = params.logged_out === "1";

  return (
    <main className={styles.wrap}>
      <section className={styles.card} aria-labelledby="login-title">
        <p className={styles.eyebrow}>
          <span className={styles.dot} aria-hidden="true" />
          AUTHENTIFICATION KEYCLOAK · OIDC + PKCE
        </p>
        <h1 id="login-title">
          Accéder à <span>EnergyTwin Smart</span>
        </h1>
        <p className={styles.lead}>
          Connectez-vous avec votre compte Keycloak pour consulter vos compteurs, vos prévisions énergétiques et vos alertes.
        </p>

        {errorText && <p className={styles.alert} role="alert">{errorText}</p>}
        {loggedOut && !errorText && <p className={styles.notice} role="status">Vous êtes déconnecté. Votre session a été fermée.</p>}

        <a
          className={styles.cta}
          href={`/api/auth/login?next=${encodeURIComponent(next)}`}
        >
          Se connecter avec Keycloak <span aria-hidden="true">→</span>
        </a>

        <div className={styles.meta}>
          <div><strong>Session sécurisée :</strong> cookie serveur <code>HttpOnly</code>, jetons non exposés au navigateur.</div>
          <div><strong>Rôles pris en charge :</strong> Administrateur, Opérateur et Utilisateur (isolation par compteur).</div>
        </div>
      </section>
    </main>
  );
}

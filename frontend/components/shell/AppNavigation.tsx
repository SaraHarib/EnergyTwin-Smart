"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import styles from "./navigation.module.css";

type SymbolName = "dashboard" | "meters" | "forecasts" | "alerts";

function Symbol({ name }: { name: SymbolName }) {
  const common = { fill: "none", stroke: "currentColor", strokeWidth: 1.75, strokeLinecap: "round" as const, strokeLinejoin: "round" as const };
  return (
    <svg aria-hidden="true" width="19" height="19" viewBox="0 0 24 24" {...common}>
      {name === "dashboard" && <><rect x="3" y="3" width="7" height="7" rx="1.7"/><rect x="14" y="3" width="7" height="7" rx="1.7"/><rect x="3" y="14" width="7" height="7" rx="1.7"/><rect x="14" y="14" width="7" height="7" rx="1.7"/></>}
      {name === "meters" && <><circle cx="12" cy="12" r="9"/><path d="M6 16a7 7 0 0 1 12 0"/><path d="m12 13 3.2-4.3"/><circle cx="12" cy="13" r="1"/></>}
      {name === "forecasts" && <><path d="M3 19h18"/><path d="M4 16 9 11l4 3 7-9"/><path d="M15.5 5H20v4.5"/></>}
      {name === "alerts" && <><path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9"/><path d="M10 21h4"/></>}
    </svg>
  );
}

const items: { href: string; label: string; icon: SymbolName; description: string }[] = [
  { href: "/", label: "Vue d’ensemble", icon: "dashboard", description: "Indicateurs et activité" },
  { href: "/meters", label: "Compteurs", icon: "meters", description: "Mesures et import CSV" },
  { href: "/forecasts", label: "Prévisions IA", icon: "forecasts", description: "Analyses et comparaisons" },
  { href: "/alerts", label: "Alertes & seuils", icon: "alerts", description: "Règles et suivi" },
];

export default function AppNavigation() {
  const pathname = usePathname();
  return (
    <aside className={styles.sidebar}>
      <Link href="/" className={styles.brand} aria-label="EnergyTwin Smart, accueil">
        <span className={styles.logo} aria-hidden="true">
          <svg viewBox="0 0 52 52" width="40" height="40" fill="none"><defs><linearGradient id="et-logo-gradient" x1="0" y1="0" x2="52" y2="52" gradientUnits="userSpaceOnUse"><stop stopColor="#00aea8"/><stop offset=".53" stopColor="#55c7b0"/><stop offset="1" stopColor="#f68a4e"/></linearGradient></defs><path d="M7 27c8-19 18-19 26 0s12 14 12-1c-1-17-15-17-23 1S7 44 7 27Z" stroke="url(#et-logo-gradient)" strokeWidth="5" strokeLinecap="round"/></svg>
        </span>
        <span className={styles.brandText}><strong>EnergyTwin <em>Smart</em></strong><small>Votre espace de suivi énergétique</small></span>
      </Link>
      <div className={styles.groupLabel}>NAVIGATION</div>
      <nav aria-label="Navigation principale" className={styles.nav}>
        {items.map((item) => {
          const active = item.href === "/" ? pathname === "/" : pathname.startsWith(item.href);
          return <Link key={item.href} href={item.href} className={`${styles.navLink} ${active ? styles.current : ""}`} aria-current={active ? "page" : undefined}>
            <Symbol name={item.icon}/><span>{item.label}</span>
          </Link>;
        })}
      </nav>
      <div className={styles.bottom}>
        <div className={styles.bottomLabel}>INFORMATIONS CLAIRES</div>
        <p>Des mesures enregistrées, des prévisions identifiées et aucun chiffre affiché à la place d’une donnée manquante.</p>
        <div className={styles.wave} aria-hidden="true"/>
      </div>
    </aside>
  );
}

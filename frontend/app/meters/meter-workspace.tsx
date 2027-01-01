"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import styles from "./meters.module.css";

type Meter = { id: string; externalId: string; displayName: string; createdAt: string };
type Observation = {
  id: string; meterId: string; intervalStartUtc: string;
  consumptionKwh: number; sourceName: string; createdAt: string;
};
type Page<T> = { content: T[]; totalElements: number; totalPages: number; number: number };
type ImportRow = { lineNumber: number; status: string; detail: string };
type ImportReport = {
  meterId: string; dryRun: boolean; processed: number;
  ready: number; created: number; skipped: number; rejected: number; rows: ImportRow[];
};

async function api<T>(url: string, options?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...options, cache: "no-store" });
  const raw = await response.text();
  let data: unknown;
  try { data = raw ? JSON.parse(raw) : {}; } catch { data = {}; }
  if (response.status === 401 && typeof window !== "undefined") {
    window.location.href = `/login?next=${encodeURIComponent(window.location.pathname)}`;
    throw new Error("Session expirée. Redirection vers la connexion...");
  }
  if (!response.ok) {
    const object = data !== null && typeof data === "object" ? data as Record<string, unknown> : {};
    const detail = object.detail || object.message || object.error || object.title;
    throw new Error(typeof detail === "string" ? detail : `Erreur HTTP ${response.status}`);
  }
  return data as T;
}

function formatHour(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? value : date.toLocaleString("fr-FR", {
    timeZone: "UTC", day: "2-digit", month: "2-digit", year: "numeric",
    hour: "2-digit", minute: "2-digit", hour12: false,
  }) + " UTC";
}

function HourlyChart({ readings }: { readings: Observation[] }) {
  const values = useMemo(() => [...readings]
    .filter(item => Number.isFinite(Number(item.consumptionKwh)))
    .sort((a, b) => Date.parse(a.intervalStartUtc) - Date.parse(b.intervalStartUtc)), [readings]);
  if (values.length === 0) {
    return <div className={styles.empty}>Aucune observation à visualiser pour cette page.</div>;
  }
  const maxKwh = Math.max(1, ...values.map(item => Number(item.consumptionKwh)));
  const width = 760;
  const height = 236;
  const left = 54;
  const right = 18;
  const top = 20;
  const bottom = 38;
  const x = (index: number) => left + (index / Math.max(1, values.length - 1)) * (width - left - right);
  const y = (value: number) => top + (1 - value / maxKwh) * (height - top - bottom);
  const points = values.map((item, index) => `${x(index).toFixed(1)},${y(Number(item.consumptionKwh)).toFixed(1)}`).join(" ");
  const tickIndices = Array.from(new Set([0, Math.floor((values.length - 1) / 2), values.length - 1]));
  return (
    <div className={styles.chartWrap}>
      <svg viewBox={`0 0 ${width} ${height}`} width="100%" role="img"
        aria-label={`Consommation horaire en kWh pour ${values.length} observations, de ${formatHour(values[0].intervalStartUtc)} à ${formatHour(values[values.length - 1].intervalStartUtc)}`}>
        {[0, 0.5, 1].map(factor => (
          <g key={factor}>
            <line x1={left} y1={y(maxKwh * factor)} x2={width - right}
              y2={y(maxKwh * factor)} stroke="#dfe8ee" strokeDasharray="4 5" />
            <text x={left - 12} y={y(maxKwh * factor) + 4} textAnchor="end"
              fontSize="11" fill="#5c6f7b">{(maxKwh * factor).toFixed(2)}</text>
          </g>
        ))}
        {values.length > 1 ? <polyline points={points} fill="none" stroke="#078c89"
          strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" /> : null}
        {values.map((item, index) => (
          <circle key={item.id} cx={x(index)} cy={y(Number(item.consumptionKwh))}
            r={values.length <= 50 ? 3.5 : 2} fill="#087f7d">
            <title>{`${formatHour(item.intervalStartUtc)} : ${Number(item.consumptionKwh).toFixed(3)} kWh`}</title>
          </circle>
        ))}
        {tickIndices.map(index => (
          <text key={index} x={x(index)} y={height - 13} textAnchor="middle"
            fontSize="11" fill="#536776">{new Date(values[index].intervalStartUtc).toLocaleString("fr-FR", {
              timeZone: "UTC", day: "2-digit", month: "2-digit", hour: "2-digit", hour12: false,
            })}</text>
        ))}
        <text x={left} y={13} fill="#536776" fontSize="11">kWh par heure</text>
      </svg>
      <p className={styles.note}>Affichage en UTC. Le graphique représente les observations de la page sélectionnée, sans interpolation des heures manquantes.</p>
    </div>
  );
}

export default function MeterWorkspace() {
  const [meterPage, setMeterPage] = useState(0);
  const [meterList, setMeterList] = useState<Page<Meter> | null>(null);
  const [selectedMeterId, setSelectedMeterId] = useState<string | null>(null);
  const [historyPage, setHistoryPage] = useState(0);
  const [history, setHistory] = useState<Page<Observation> | null>(null);
  const [busy, setBusy] = useState(false);
  const [loadingMeters, setLoadingMeters] = useState(false);
  const [loadingHistory, setLoadingHistory] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [externalId, setExternalId] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<ImportReport | null>(null);
  const [report, setReport] = useState<ImportReport | null>(null);

  const loadMeters = useCallback(async () => {
    setLoadingMeters(true);
    try {
      const value = await api<Page<Meter>>(`/api/meters?page=${meterPage}&size=10`);
      setMeterList(value);
      setSelectedMeterId(previous => previous || value.content[0]?.id || null);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Impossible de charger les compteurs");
    } finally { setLoadingMeters(false); }
  }, [meterPage]);

  const loadHistory = useCallback(async () => {
    if (!selectedMeterId) { setHistory(null); return; }
    setLoadingHistory(true);
    try {
      setHistory(await api<Page<Observation>>(
        `/api/meters/${selectedMeterId}/observations?page=${historyPage}&size=48`));
    } catch (cause) {
      setHistory(null);
      setError(cause instanceof Error ? cause.message : "Historique indisponible");
    } finally { setLoadingHistory(false); }
  }, [selectedMeterId, historyPage]);

  useEffect(() => { void loadMeters(); }, [loadMeters]);
  useEffect(() => { void loadHistory(); }, [loadHistory]);

  const selectedMeter = meterList?.content.find(item => item.id === selectedMeterId);

  const selectMeter = (id: string) => {
    setSelectedMeterId(id);
    setHistoryPage(0);
    setFile(null);
    setPreview(null);
    setReport(null);
    setError("");
    setMessage("");
  };

  const createMeter = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setError(""); setMessage(""); setBusy(true);
    try {
      const created = await api<Meter>("/api/meters", {
        method: "POST", headers: { "content-type": "application/json" },
        body: JSON.stringify({ externalId: externalId.trim(), displayName: displayName.trim() }),
      });
      setExternalId(""); setDisplayName("");
      setSelectedMeterId(created.id);
      setMeterPage(0);
      setHistoryPage(0);
      setFile(null); setPreview(null); setReport(null);
      setMessage(`Compteur « ${created.displayName} » créé avec succès.`);
      await loadMeters();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Création du compteur impossible");
    } finally { setBusy(false); }
  };

  const upload = async (dryRun: boolean) => {
    if (!selectedMeterId || !file) return;
    if (file.size > 1_048_576) { setError("Fichier CSV supérieur à 1 Mio."); return; }
    setError(""); setMessage(""); setBusy(true);
    try {
      const form = new FormData();
      form.set("file", file);
      const value = await api<ImportReport>(
        `/api/meters/${selectedMeterId}/observations/import?dryRun=${dryRun}`,
        { method: "POST", body: form });
      if (dryRun) {
        setPreview(value); setReport(null);
        setMessage(`Prévisualisation : ${value.ready} prête(s), ${value.skipped} doublon(s), ${value.rejected} rejetée(s).`);
      } else {
        setPreview(null); setReport(value);
        setMessage(`Import terminé : ${value.created} créée(s), ${value.skipped} ignorée(s), ${value.rejected} rejetée(s).`);
        setHistoryPage(0);
        await loadHistory();
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Import CSV impossible");
    } finally { setBusy(false); }
  };

  const activeReport = report || preview;

  return (
    <main className={styles.workspace}>
      <header className={styles.heading}>
        <div>
          <a href="/" className={styles.back}>← EnergyTwin Smart</a>
          <p className={styles.eyebrow}>SUIVI DES CONSOMMATIONS</p>
          <h1>Compteurs et consommation</h1>
          <p>Gérer les compteurs, importer les mesures horaires et explorer leur historique réel.</p>
        </div>
        <span className={styles.status}>Mesures en kWh · heures UTC</span>
      </header>

      {error ? <div role="alert" className={styles.alertError}>{error}</div> : null}
      {message ? <div role="status" className={styles.alertSuccess}>{message}</div> : null}

      <section className={styles.panel} aria-labelledby="add-title">
        <div className={styles.sectionHeading}><h2 id="add-title">Ajouter un compteur</h2><p>Un identifiant externe unique et un nom descriptif.</p></div>
        <form onSubmit={createMeter} className={styles.createForm}>
          <label>Identifiant externe<input value={externalId} onChange={e => setExternalId(e.target.value)}
            placeholder="ex. BAT-A-001" maxLength={120} required /></label>
          <label>Nom du compteur<input value={displayName} onChange={e => setDisplayName(e.target.value)}
            placeholder="ex. Bâtiment A" maxLength={200} required /></label>
          <button type="submit" disabled={busy || !externalId.trim() || !displayName.trim()}>Créer le compteur</button>
        </form>
      </section>

      <section className={styles.panel} aria-labelledby="meters-title">
        <div className={styles.sectionHeading}><h2 id="meters-title">Mes compteurs</h2><p>Sélectionner un compteur pour consulter ou importer ses mesures.</p></div>
        {loadingMeters ? <p className={styles.muted}>Chargement des compteurs…</p> : null}
        {meterList?.content.length === 0 ? <div className={styles.empty}>Aucun compteur enregistré. Créez votre premier compteur ci-dessus.</div> : null}
        <div className={styles.meterGrid}>
          {meterList?.content.map(item => (
            <button key={item.id} type="button"
              className={`${styles.meterItem} ${selectedMeterId === item.id ? styles.selected : ""}`}
              aria-pressed={selectedMeterId === item.id} onClick={() => selectMeter(item.id)}>
              <strong>{item.displayName}</strong><small>{item.externalId}</small>
            </button>
          ))}
        </div>
        {meterList && meterList.totalPages > 1 ? <div className={styles.pager}>
          <button type="button" disabled={meterPage === 0 || loadingMeters} onClick={() => setMeterPage(n => n - 1)}>Précédent</button>
          <span>Page {meterPage + 1} / {meterList.totalPages}</span>
          <button type="button" disabled={meterPage + 1 >= meterList.totalPages || loadingMeters} onClick={() => setMeterPage(n => n + 1)}>Suivant</button>
        </div> : null}
      </section>

      {selectedMeterId ? <>
        <section className={styles.panel} aria-labelledby="upload-title">
          <div className={styles.sectionHeading}>
            <h2 id="upload-title">Import CSV {selectedMeter ? `— ${selectedMeter.displayName}` : ""}</h2>
            <p>La prévisualisation ne modifie pas la base. Confirmez ensuite pour enregistrer les mesures valides.</p>
          </div>
          <div className={styles.uploadBox}>
            <label htmlFor="meter-csv">Fichier CSV UTF-8 (1 Mio et 1 000 lignes maximum)</label>
            <input id="meter-csv" type="file" accept=".csv,text/csv" onChange={event => {
              setFile(event.target.files?.[0] || null); setPreview(null); setReport(null); setMessage("");
            }} />
            <div className={styles.codeHint}>
              interval_start_utc,consumption_kwh,source_name<br />
              2026-12-20T10:00:00Z,0.800000,manual
            </div>
            <div className={styles.actions}>
              <button type="button" disabled={busy || !file} onClick={() => void upload(true)}>Prévisualiser</button>
              <button type="button" className={styles.confirm} disabled={busy || !file || !preview || preview.ready === 0}
                onClick={() => void upload(false)}>Confirmer l’import ({preview?.ready ?? 0})</button>
            </div>
          </div>
          {activeReport ? <div className={styles.report}>
            <div className={styles.stats}>
              <div><strong>{activeReport.processed}</strong><span>Lignes examinées</span></div>
              <div><strong>{activeReport.dryRun ? activeReport.ready : activeReport.created}</strong><span>{activeReport.dryRun ? "Prêtes" : "Créées"}</span></div>
              <div><strong>{activeReport.skipped}</strong><span>Doublons</span></div>
              <div><strong>{activeReport.rejected}</strong><span>Rejetées</span></div>
            </div>
            <div className={styles.tableWrap}>
              <table><thead><tr><th>Ligne</th><th>État</th><th>Détail</th></tr></thead>
                <tbody>{activeReport.rows.map((row, index) => (
                  <tr key={`${row.lineNumber}-${index}`}><td>{row.lineNumber}</td><td>{row.status}</td><td>{row.detail}</td></tr>
                ))}</tbody></table>
            </div>
          </div> : null}
        </section>

        <section className={styles.panel} aria-labelledby="history-title">
          <div className={styles.sectionHeading}>
            <h2 id="history-title">Historique des observations</h2>
            <p>Consommations enregistrées, des plus récentes aux plus anciennes.</p>
          </div>
          {loadingHistory ? <p className={styles.muted}>Chargement des mesures…</p> : null}
          <HourlyChart readings={history?.content ?? []} />
          <div className={styles.tableWrap}>
            <table><thead><tr><th>Heure UTC</th><th>Consommation</th><th>Source</th></tr></thead>
              <tbody>{history?.content.map(item => (
                <tr key={item.id}><td>{formatHour(item.intervalStartUtc)}</td>
                  <td className={styles.numeric}>{Number(item.consumptionKwh).toFixed(3)} kWh</td><td>{item.sourceName}</td></tr>
              ))}</tbody></table>
          </div>
          {history && history.totalPages > 1 ? <div className={styles.pager}>
            <button type="button" disabled={historyPage === 0 || loadingHistory} onClick={() => setHistoryPage(n => n - 1)}>Précédent</button>
            <span>Page {historyPage + 1} / {history.totalPages} · {history.totalElements} mesures</span>
            <button type="button" disabled={historyPage + 1 >= history.totalPages || loadingHistory} onClick={() => setHistoryPage(n => n + 1)}>Suivant</button>
          </div> : null}
        </section>
      </> : <div className={styles.empty}>Sélectionnez un compteur pour afficher le détail de ses mesures.</div>}
      <footer className={styles.footer}>Mesures horaires uniquement · Aucune interpolation ni prévision artificielle.</footer>
    </main>
  );
}

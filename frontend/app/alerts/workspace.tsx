"use client";

import { useCallback, useEffect, useState } from "react";
import styles from "./alerts.module.css";

type Meter = { id: string; displayName: string; externalId: string };
type MeterPage = { content: Meter[]; totalElements: number; totalPages: number };
type Rule = { id: string; meter_id: string; threshold_kwh: number; comparison: "GT" | "GTE"; active: boolean; version: number; updated_at: string };
type RulePage = { content: Rule[]; totalElements: number; totalPages: number };
type Status = "OPEN" | "ACKNOWLEDGED" | "RESOLVED";
type Alert = { id: string; rule_id: string; rule_version: number; forecast_id: string; meter_id: string; forecast_for: string; model_id: string; model_version: string; predicted_kwh: number; threshold_snapshot_kwh: number; comparison_snapshot: "GT" | "GTE"; status: Status; detected_at: string; timing: "ANTICIPATED" | "RETROSPECTIVE" };
type AlertPage = { content: Alert[]; page: number; size: number; total_elements: number; total_pages: number };
type Event = { id: string; action: string; from_status: Status | null; to_status: Status; actor_label: string | null; occurred_at: string };
type Detail = { alert: Alert; history: Event[] };
type Evaluation = { outcome: string; evaluated_rules: number; created_alert_ids: string[]; already_existing_alert_ids: string[]; timing: string };
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const statusName: Record<Status, string> = { OPEN: "Ouverte", ACKNOWLEDGED: "Acquittée", RESOLVED: "Résolue" };
const timingName = { ANTICIPATED: "Anticipée", RETROSPECTIVE: "Rétrospective" };

class ApiError extends Error { constructor(message: string, public status: number) { super(message); } }
async function api<T>(url: string, options?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...options, cache: "no-store" });
  const raw = await response.text();
  let value: unknown;
  try { value = raw ? JSON.parse(raw) : {}; } catch { value = {}; }
  const object = value && typeof value === "object" ? value as Record<string, unknown> : {};
  if (response.status === 401 && typeof window !== "undefined") {
    window.location.href = `/login?next=${encodeURIComponent(window.location.pathname)}`;
    throw new ApiError("Session expirée. Redirection vers la connexion...", 401);
  }
  if (!response.ok) throw new ApiError(
    typeof (object.detail || object.message || object.error || object.title) === "string" ? String(object.detail || object.message || object.error || object.title) : `Erreur HTTP ${response.status}`, response.status);
  return value as T;
}
function time(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? value : date.toLocaleString("fr-FR", {
    timeZone: "UTC", day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit", hour12: false,
  }) + " UTC";
}
function amount(value: number) { return Number(value).toLocaleString("fr-FR", { maximumFractionDigits: 6 }) + " kWh"; }
function message(error: unknown) { return error instanceof Error ? error.message : "Service indisponible"; }
function pager(page: number, total: number, change: (next: number) => void) {
  return total > 1 ? <div className={styles.pager}><button type="button" disabled={page === 0} onClick={() => change(page - 1)}>Précédent</button>
    <span>Page {page + 1} / {total}</span><button type="button" disabled={page + 1 >= total} onClick={() => change(page + 1)}>Suivant</button></div> : null;
}

export default function AlertsWorkspace() {
  const [meterPage, setMeterPage] = useState(0);
  const [meters, setMeters] = useState<MeterPage | null>(null);
  const [meterId, setMeterId] = useState("");
  const [rules, setRules] = useState<RulePage | null>(null);
  const [rulePage, setRulePage] = useState(0);
  const [alerts, setAlerts] = useState<AlertPage | null>(null);
  const [alertPage, setAlertPage] = useState(0);
  const [filterMeter, setFilterMeter] = useState("");
  const [filterStatus, setFilterStatus] = useState("");
  const [detail, setDetail] = useState<Detail | null>(null);
  const [editing, setEditing] = useState<Rule | null>(null);
  const [threshold, setThreshold] = useState("");
  const [comparison, setComparison] = useState<"GT" | "GTE">("GT");
  const [forecastId, setForecastId] = useState("");
  const [actor, setActor] = useState("");
  const [loading, setLoading] = useState({ meters: true, rules: true, alerts: true, detail: false });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const loadMeters = useCallback(async () => {
    setLoading(s => ({ ...s, meters: true }));
    try { setMeters(await api<MeterPage>(`/api/meters?page=${meterPage}&size=20`)); }
    catch (cause) { setMeters(null); setError(`Compteurs : ${message(cause)}`); }
    finally { setLoading(s => ({ ...s, meters: false })); }
  }, [meterPage]);
  const loadRules = useCallback(async () => {
    setLoading(s => ({ ...s, rules: true }));
    try { setRules(await api<RulePage>(`/alerts/api/rules?page=${rulePage}&size=10${meterId ? `&meter_id=${meterId}` : ""}`)); }
    catch (cause) { setRules(null); setError(`Règles : ${message(cause)}`); }
    finally { setLoading(s => ({ ...s, rules: false })); }
  }, [rulePage, meterId]);
  const loadAlerts = useCallback(async () => {
    setLoading(s => ({ ...s, alerts: true }));
    const params = new URLSearchParams({ page: String(alertPage), size: "10" });
    if (filterMeter) params.set("meter_id", filterMeter);
    if (filterStatus) params.set("status", filterStatus);
    try { setAlerts(await api<AlertPage>(`/alerts/api?${params}`)); }
    catch (cause) { setAlerts(null); setError(`Alertes : ${message(cause)}`); }
    finally { setLoading(s => ({ ...s, alerts: false })); }
  }, [alertPage, filterMeter, filterStatus]);
  const loadDetail = useCallback(async (id: string) => {
    setLoading(s => ({ ...s, detail: true }));
    try { setDetail(await api<Detail>(`/alerts/api/${id}`)); }
    catch (cause) { setDetail(null); setError(`Détail : ${message(cause)}`); }
    finally { setLoading(s => ({ ...s, detail: false })); }
  }, []);
  useEffect(() => { void loadMeters(); }, [loadMeters]);
  useEffect(() => { void loadRules(); }, [loadRules]);
  useEffect(() => { void loadAlerts(); }, [loadAlerts]);

  const submitRule = async (event: React.FormEvent) => {
    event.preventDefault(); setError(""); setNotice("");
    if (!meterId && !editing) { setError("Sélectionnez un compteur."); return; }
    if (!/^(?:0|[1-9]\d{0,7})(?:\.\d{1,6})?$/.test(threshold)) { setError("Seuil requis : 0 à 8 chiffres entiers et 6 décimales maximum, en kWh."); return; }
    setBusy(true);
    try {
      const body = editing ? { threshold_kwh: threshold, comparison, active: editing.active, version: editing.version }
        : { meter_id: meterId, threshold_kwh: threshold, comparison };
      await api<Rule>(editing ? `/alerts/api/rules/${editing.id}` : "/alerts/api/rules", {
        method: editing ? "PUT" : "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body),
      });
      setNotice(editing ? "Règle modifiée. Les alertes historiques conservent leur seuil initial." : "Règle créée.");
      setEditing(null); setThreshold(""); setRulePage(0); await loadRules();
    } catch (cause) { setError(cause instanceof ApiError && cause.status === 409 ? "Conflit de version : la règle a changé. Rechargez la liste avant de réessayer." : message(cause)); }
    finally { setBusy(false); }
  };
  const toggleRule = async (rule: Rule) => {
    setError(""); setNotice(""); setBusy(true);
    try {
      await api<Rule>(`/alerts/api/rules/${rule.id}/activation`, { method: "PATCH", headers: { "content-type": "application/json" },
        body: JSON.stringify({ active: !rule.active, version: rule.version }) });
      setNotice(rule.active ? "Règle désactivée." : "Règle activée."); await loadRules();
    } catch (cause) { setError(cause instanceof ApiError && cause.status === 409 ? "Conflit de version : rechargez les règles." : message(cause)); }
    finally { setBusy(false); }
  };
  const evaluate = async (event: React.FormEvent) => {
    event.preventDefault(); setError(""); setNotice("");
    if (!uuid.test(forecastId)) { setError("Saisissez une référence de prévision valide."); return; }
    setBusy(true);
    try {
      const result = await api<Evaluation>("/alerts/api/evaluate", { method: "POST", headers: { "content-type": "application/json" },
        body: JSON.stringify({ forecast_id: forecastId }) });
      const outcome: Record<string, string> = { CREATED: `${result.created_alert_ids.length} alerte(s) créée(s)`,
        ALREADY_EXISTS: "Alerte(s) déjà enregistrée(s)", NO_THRESHOLD_EXCEEDED: "Aucun seuil dépassé", NO_ACTIVE_RULES: "Aucune règle active pour ce compteur" };
      setNotice(`${outcome[result.outcome] || result.outcome}. ${result.evaluated_rules} règle(s) évaluée(s).`);
      setAlertPage(0); await loadAlerts();
    } catch (cause) { setError(cause instanceof ApiError && [404, 503].includes(cause.status)
      ? `Prévision indisponible (${cause.status}). Vérifiez la référence et réessayez lorsque la prévision est disponible.` : message(cause)); }
    finally { setBusy(false); }
  };
  const transition = async (target: "acknowledge" | "resolve") => {
    if (!detail) return;
    const label = target === "acknowledge" ? "acquitter" : "résoudre";
    if (!actor.trim() || actor.trim().length > 100) { setError("Saisissez un acteur (1 à 100 caractères)."); return; }
    if (!window.confirm(`Confirmer : ${label} cette alerte ?`)) return;
    setBusy(true); setError(""); setNotice("");
    try {
      await api(`/alerts/api/${detail.alert.id}/${target}`, { method: "POST", headers: { "content-type": "application/json" },
        body: JSON.stringify({ actor_label: actor.trim() }) });
      await Promise.all([loadDetail(detail.alert.id), loadAlerts()]); setNotice(`Alerte ${target === "acknowledge" ? "acquittée" : "résolue"}.`);
    } catch (cause) { setError(cause instanceof ApiError && cause.status === 409 ? "L’état de l’alerte a changé. Rechargez son détail." : message(cause)); await loadDetail(detail.alert.id); }
    finally { setBusy(false); }
  };

  return <main className={styles.workspace}>
    <header className={styles.heading}><div><a className={styles.back} href="/">← EnergyTwin Smart</a>
      <p className={styles.eyebrow}>SUIVI DES ALERTES</p><h1>Alertes et seuils</h1>
      <p>Gérer les seuils, évaluer les prévisions enregistrées et suivre les alertes.</p></div>
      <span className={styles.statusPill}>Seuils en kWh · heures UTC</span></header>
    {error && <div role="alert" className={styles.error}>{error}</div>}
    {notice && <div role="status" className={styles.success}>{notice}</div>}
    <section className={styles.panel} aria-labelledby="rule-title"><div className={styles.sectionHeading}><h2 id="rule-title">Règles de seuil</h2>
      <p>Les alertes déjà détectées gardent le seuil et le modèle enregistrés au moment de leur création.</p></div>
      <div className={styles.toolbar}><label>Compteur
        <select value={meterId} onChange={e => { setMeterId(e.target.value); setRulePage(0); setEditing(null); }} disabled={loading.meters}>
          <option value="">Tous les compteurs</option>{meters?.content.map(m => <option key={m.id} value={m.id}>{m.displayName} · {m.externalId}</option>)}
        </select></label><div className={styles.meterPaging}><span>{meters ? `${meters.totalElements} compteur(s)` : "Compteurs indisponibles"}</span>
          {pager(meterPage, meters?.totalPages || 0, setMeterPage)}</div></div>
      <form onSubmit={submitRule} className={styles.form}><label>Seuil horaire (kWh)<input inputMode="decimal" value={threshold} onChange={e => setThreshold(e.target.value.replace(",", "."))} placeholder="ex. 2.500000" required /></label>
        <label>Comparaison<select value={comparison} onChange={e => setComparison(e.target.value as "GT" | "GTE")}><option value="GT">Strictement supérieur à</option><option value="GTE">Supérieur ou égal à</option></select></label>
        <button disabled={busy || (!meterId && !editing)}>{editing ? `Enregistrer la version ${editing.version + 1}` : "Créer la règle"}</button>
        {editing && <button type="button" className={styles.secondary} onClick={() => { setEditing(null); setThreshold(""); }}>Annuler</button>}</form>
      {loading.rules ? <p className={styles.muted}>Chargement des règles…</p> : rules?.content.length === 0 ? <div className={styles.empty}>Aucune règle pour cette sélection.</div> : null}
      <div className={styles.tableWrap}><table><thead><tr><th>Compteur</th><th>Seuil</th><th>Comparateur</th><th>État</th><th>Révision</th><th>Actions</th></tr></thead><tbody>
        {rules?.content.map(r => <tr key={r.id}><td>{meters?.content.find(m => m.id === r.meter_id)?.displayName || "Autre compteur"}</td>
          <td>{amount(r.threshold_kwh)}</td><td>{r.comparison === "GT" ? "Supérieur à" : "Supérieur ou égal"}</td><td><span className={r.active ? styles.enabled : styles.disabled}>{r.active ? "Active" : "Inactive"}</span></td><td>v{r.version}</td>
          <td className={styles.rowActions}><button type="button" disabled={busy} onClick={() => { setEditing(r); setMeterId(r.meter_id); setThreshold(String(r.threshold_kwh)); setComparison(r.comparison); }}>Modifier</button>
            <button type="button" disabled={busy} onClick={() => void toggleRule(r)}>{r.active ? "Désactiver" : "Activer"}</button></td></tr>)}
      </tbody></table></div>{pager(rulePage, rules?.totalPages || 0, setRulePage)}
    </section>
    <section className={styles.panel} aria-labelledby="evaluate-title"><div className={styles.sectionHeading}><h2 id="evaluate-title">Évaluer une prévision</h2>
      <p>Utilisez la référence d’une prévision enregistrée pour vérifier les éventuels dépassements de seuil.</p></div>
      <form onSubmit={evaluate} className={styles.form}><label>Référence de prévision<input value={forecastId} onChange={e => setForecastId(e.target.value.trim())} placeholder="Référence de la prévision" aria-label="Référence de prévision" required /></label>
        <button disabled={busy || !uuid.test(forecastId)}>Évaluer</button></form></section>
    <section className={styles.panel} aria-labelledby="alerts-title"><div className={styles.sectionHeading}><h2 id="alerts-title">Alertes enregistrées</h2>
      <p>Prévisions et seuils enregistrés dans votre historique.</p></div>
      <div className={styles.toolbar}><label>Compteur<select value={filterMeter} onChange={e => { setFilterMeter(e.target.value); setAlertPage(0); }}>
        <option value="">Tous</option>{meters?.content.map(m => <option key={m.id} value={m.id}>{m.displayName}</option>)}</select></label>
        <label>Statut<select value={filterStatus} onChange={e => { setFilterStatus(e.target.value); setAlertPage(0); }}>
          <option value="">Tous</option>{Object.entries(statusName).map(([key, value]) => <option key={key} value={key}>{value}</option>)}</select></label></div>
      {alerts && <div className={styles.metrics}><div><strong>{alerts.total_elements}</strong><span>Alertes correspondant aux filtres</span></div>
        <div><strong>{alerts.content.length}</strong><span>Affichées sur cette page</span></div></div>}
      {loading.alerts ? <p className={styles.muted}>Chargement des alertes…</p> : alerts?.content.length === 0 ? <div className={styles.empty}>Aucune alerte pour ces filtres.</div> : null}
      <div className={styles.tableWrap}><table><thead><tr><th>Heure cible</th><th>Compteur</th><th>Prévision</th><th>Seuil initial</th><th>Modèle</th><th>Type</th><th>Statut</th><th></th></tr></thead><tbody>
        {alerts?.content.map(a => <tr key={a.id}><td>{time(a.forecast_for)}</td><td>{meters?.content.find(m => m.id === a.meter_id)?.displayName || "Autre compteur"}</td>
          <td>{amount(a.predicted_kwh)}</td><td>{amount(a.threshold_snapshot_kwh)}</td><td>{a.model_id} · {a.model_version}</td>
          <td><span className={a.timing === "ANTICIPATED" ? styles.enabled : styles.retrospective}>{timingName[a.timing]}</span></td><td>{statusName[a.status]}</td>
          <td><button type="button" onClick={() => void loadDetail(a.id)}>Détail</button></td></tr>)}
      </tbody></table></div>{pager(alertPage, alerts?.total_pages || 0, setAlertPage)}</section>
    {loading.detail && <p className={styles.muted}>Chargement du détail…</p>}
    {detail && <section className={styles.panel} aria-labelledby="detail-title"><div className={styles.sectionHeading}><h2 id="detail-title">Détail de l’alerte</h2><p>{detail.alert.id}</p></div>
      <div className={styles.detailGrid}><div><small>Prévision</small><strong>{amount(detail.alert.predicted_kwh)}</strong></div><div><small>Seuil sauvegardé</small><strong>{amount(detail.alert.threshold_snapshot_kwh)} · {detail.alert.comparison_snapshot}</strong></div>
        <div><small>Heure cible</small><strong>{time(detail.alert.forecast_for)}</strong></div><div><small>Détection</small><strong>{time(detail.alert.detected_at)}</strong></div>
        <div><small>Type</small><strong>{timingName[detail.alert.timing]}</strong></div><div><small>Statut</small><strong>{statusName[detail.alert.status]}</strong></div>
        <div><small>Modèle</small><strong>{detail.alert.model_id} · {detail.alert.model_version}</strong></div><div><small>Référence de prévision</small><strong className={styles.long}>{detail.alert.forecast_id}</strong></div></div>
      <h3>Historique</h3>{detail.history.length === 0 ? <div className={styles.empty}>Aucune transition enregistrée.</div> : <ol className={styles.history}>{detail.history.map(e => <li key={e.id}><strong>{statusName[e.to_status]}</strong> · {time(e.occurred_at)} · {e.actor_label || "Acteur non renseigné"}</li>)}</ol>}
      {detail.alert.status !== "RESOLVED" && <div className={styles.actions}><label>Acteur<input value={actor} onChange={e => setActor(e.target.value)} maxLength={100} placeholder="Votre nom ou rôle" /></label>
        {detail.alert.status === "OPEN" && <button type="button" disabled={busy} onClick={() => void transition("acknowledge")}>Acquitter</button>}
        {detail.alert.status === "ACKNOWLEDGED" && <button type="button" disabled={busy} onClick={() => void transition("resolve")}>Résoudre</button>}</div>}
      <button type="button" className={styles.secondary} onClick={() => setDetail(null)}>Fermer le détail</button></section>}
    <footer className={styles.footer}>Horodatages affichés en UTC · Données enregistrées dans votre espace</footer>
  </main>;
}

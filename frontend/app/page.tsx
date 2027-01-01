import Link from "next/link";
import { redirect } from "next/navigation";
import { getValidSession } from "../lib/auth";
import { gatewayRequest, type ForecastComparisonResult } from "./forecasts/gateway";
import styles from "./dashboard.module.css";
import { modelName } from "../components/forecasts/presentation";

export const dynamic = "force-dynamic";

type Meter = { id: string; displayName: string; externalId: string };
type MeterPage = { content: Meter[]; totalElements: number };
type Reading = { id: string; intervalStartUtc: string; consumptionKwh: number | string };
type ReadingPage = { content: Reading[]; totalElements: number };
type Run = { id: string; meter_id?: string; model_id: string; model_version?: string; forecast_for: string; predicted_kwh?: number | string | null; actual_kwh?: number | string | null; status: string };
type RunPage = { forecasts: Run[]; total_elements: number };
type Alert = { id: string; meter_id: string; model_id: string; forecast_for: string; predicted_kwh: number | string; threshold_snapshot_kwh: number | string; status: string; timing: string };
type AlertPage = { content: Alert[]; total_elements: number };

async function load<T>(path: string): Promise<T | null> {
  try { return await gatewayRequest<T>(path); } catch { return null; }
}

function numeric(input: number | string | null | undefined): number | null {
  if (input === null || input === undefined || input === "") return null;
  const n = Number(input);
  return Number.isFinite(n) && n >= 0 ? n : null;
}
const digits = (value: number, decimals = 2) => value.toLocaleString("fr-FR", { maximumFractionDigits: decimals });
const energy = (value: number | string | null | undefined) => { const n = numeric(value); return n === null ? "—" : `${digits(n, 3)} kWh`; };
function utcShort(value: string): string {
  const d = new Date(value);
  return Number.isFinite(d.getTime()) ? d.toLocaleString("fr-FR", { day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit", timeZone: "UTC", hour12: false }) : "Date indisponible";
}

function ForecastPlot({ forecasts }: { forecasts: Run[] }) {
  const evaluated = forecasts.filter(run => run.status === "SUCCEEDED" && numeric(run.actual_kwh) !== null && numeric(run.predicted_kwh) !== null);
  const preferred = evaluated.some(run => run.model_id === "lstm-v4") ? "lstm-v4" : evaluated[0]?.model_id;
  const values = evaluated.filter(run => run.model_id === preferred).slice(0, 12).sort((a, b) => Date.parse(a.forecast_for) - Date.parse(b.forecast_for));
  if (values.length === 0) return <div className={styles.blank}><span className={styles.blankGlyph}>∿</span><strong>Pas encore de comparaison disponible</strong><p>Les courbes apparaîtront après l’évaluation des prévisions sur des mesures réelles.</p><Link href="/forecasts">Explorer les prévisions ↗</Link></div>;
  const W = 730, H = 248, left = 52, right = 18, top = 19, bottom = 35;
  const max = Math.max(0.1, ...values.map(row => Math.max(numeric(row.predicted_kwh) ?? 0, numeric(row.actual_kwh) ?? 0))) * 1.14;
  const x = (i: number) => left + i * (W - left - right) / Math.max(1, values.length - 1);
  const y = (v: number) => H - bottom - v / max * (H - top - bottom);
  const path = (key: "actual_kwh" | "predicted_kwh") => values.map((row, i) => `${i === 0 ? "M" : "L"}${x(i).toFixed(1)},${y(numeric(row[key]) ?? 0).toFixed(1)}`).join(" ");
  const area = `${path("predicted_kwh")} L${x(values.length - 1).toFixed(1)},${H - bottom} L${left},${H - bottom} Z`;
  return <figure className={styles.trendFigure}>
    <div className={styles.chartMeta}><span className={styles.legendWarm}>Prévision</span><span className={styles.legendCool}>Observation</span><span className={styles.chartModel}>{modelName(preferred ?? "")}</span></div>
    <svg className={styles.trendSvg} viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`Comparaison des valeurs prédites et observées en kWh pour ${values.length} prévisions évaluées du modèle ${preferred}`}>
      <defs><linearGradient id="et-forecast-fill" x1="0" y1="0" x2="0" y2="1"><stop stopColor="#ff9b54" stopOpacity=".28"/><stop offset="1" stopColor="#ff9b54" stopOpacity="0"/></linearGradient><linearGradient id="et-forecast-line" x1="0" y1="0" x2="1" y2="0"><stop stopColor="#ffb353"/><stop offset="1" stopColor="#f16a67"/></linearGradient></defs>
      {[0,.25,.5,.75,1].map(f => <g key={f}><line x1={left} y1={y(max*f)} x2={W-right} y2={y(max*f)} stroke="#e5eef0" strokeDasharray="5 5"/><text x={left-10} y={y(max*f)+4} fill="#82949d" textAnchor="end" fontSize="11">{digits(max*f,1)}</text></g>)}
      <path d={area} fill="url(#et-forecast-fill)"/><path d={path("predicted_kwh")} fill="none" stroke="url(#et-forecast-line)" strokeWidth="3.5" strokeLinejoin="round" strokeLinecap="round"/>
      <path d={path("actual_kwh")} fill="none" stroke="#08a99f" strokeWidth="3.3" strokeDasharray="7 5" strokeLinejoin="round" strokeLinecap="round"/>
      {values.map((row,i) => <g key={row.id}><circle cx={x(i)} cy={y(numeric(row.actual_kwh) ?? 0)} r="4" fill="#08a99f" stroke="white" strokeWidth="1.5"><title>{utcShort(row.forecast_for)} : observé {energy(row.actual_kwh)}</title></circle><circle cx={x(i)} cy={y(numeric(row.predicted_kwh) ?? 0)} r="3" fill="#ed8358"><title>{utcShort(row.forecast_for)} : prédit {energy(row.predicted_kwh)}</title></circle></g>)}
      {Array.from(new Set([0,Math.floor((values.length-1)/2),values.length-1])).map(i => <text key={i} x={x(i)} y={H-10} textAnchor="middle" fill="#82949d" fontSize="11">{utcShort(values[i].forecast_for)}</text>)}
      <text x="7" y="13" fontSize="11" fill="#82949d">kWh</text>
    </svg><figcaption>Mesures archivées et prévisions évaluées • UTC • Sans interpolation</figcaption>
  </figure>;
}

function ObservationsPlot({ readings, meterName }: { readings: Reading[]; meterName?: string }) {
  const values = readings.flatMap(row => { const n = numeric(row.consumptionKwh); const date = Date.parse(row.intervalStartUtc); return n === null || !Number.isFinite(date) ? [] : [{...row, value:n, date}]; }).sort((a,b) => a.date-b.date).slice(-22);
  if (!values.length) return <div className={styles.blankCompact}>Aucune mesure horaire enregistrée pour ce compteur.</div>;
  const max = Math.max(.01, ...values.map(x=>x.value));
  return <figure className={styles.barFigure}>
    <div className={styles.bars} role="img" aria-label={`${values.length} mesures réelles de ${meterName ?? "ce compteur"}, maximum ${energy(max)}`}>
      {values.map((row,index) => <div className={styles.barColumn} key={row.id} title={`${utcShort(row.intervalStartUtc)} — ${energy(row.value)}`}>
        <span className={styles.bar} style={{height:`${Math.max(3,row.value / max * 100)}%`,opacity:.78 + .22*row.value/max}} />
        {index % Math.max(1,Math.ceil(values.length/6)) === 0 ? <small>{new Date(row.date).toLocaleDateString("fr-FR",{day:"2-digit",month:"2-digit",timeZone:"UTC"})}</small> : <small aria-hidden="true">·</small>}
      </div>)}
    </div><figcaption>Dernières observations disponibles · {meterName} · kWh par heure</figcaption>
  </figure>;
}

function Metric({ label, value, hint, tone, mark }: {label:string;value:string;hint:string;tone:"cool"|"warm"|"indigo"|"green";mark:string}) {
  return <div className={`${styles.metricCard} ${styles[tone]}`}><div className={styles.metricTop}><span>{label}</span><span className={styles.metricIcon} aria-hidden="true">{mark}</span></div><strong>{value}</strong><small>{hint}</small><div className={styles.metricGlow} aria-hidden="true"/></div>;
}

export default async function Home() {
  const session = await getValidSession();
  if (!session) redirect("/login?next=/");
  const [meters, runs, alerts, comparisons] = await Promise.all([
    load<MeterPage>("/api/v1/meters?page=0&size=20"),
    load<RunPage>("/api/v1/forecasts?page=0&size=12"),
    load<AlertPage>("/api/v1/alerts?page=0&size=5&status=OPEN"),
    load<ForecastComparisonResult[]>("/api/v1/forecasts/compare"),
  ]);
  const selectedMeter = meters?.content?.[0];
  const readings = selectedMeter ? await load<ReadingPage>(`/api/v1/meters/${encodeURIComponent(selectedMeter.id)}/observations?page=0&size=48`) : null;
  const compare = comparisons?.[0];
  const counts = { meters: meters ? digits(meters.totalElements, 0) : "—", forecasts: runs ? digits(runs.total_elements, 0) : "—", alerts: alerts ? digits(alerts.total_elements, 0) : "—", mae: compare ? energy(compare.lstm.mae_kwh) : "—" };
  const meterNames = new Map((meters?.content ?? []).map(m=>[m.id,m.displayName]));
  const available = [meters,runs,alerts,comparisons].filter(x=>x !== null).length;
  return <main className={styles.dashboard}>
    <section className={styles.hero} aria-labelledby="dashboard-title">
      <div className={styles.heroCopy}><p className={styles.eyebrow}><span className={styles.eyebrowDot}/> TABLEAU DE BORD / VUE D’ENSEMBLE</p>
        <h1 id="dashboard-title">Votre énergie, <span>en perspective.</span></h1>
        <p>Suivez vos consommations, comparez les prévisions aux mesures enregistrées et surveillez les dépassements de seuil, dans un seul espace.</p>
        <div className={styles.heroActions}><Link className={styles.primaryAction} href="/meters">Explorer les compteurs <span aria-hidden="true">↗</span></Link><Link className={styles.secondaryAction} href="/forecasts">Comparer les modèles <span aria-hidden="true">→</span></Link></div>
      </div><div className={styles.thermalArt} aria-hidden="true"><span className={styles.ringOne}/><span className={styles.ringTwo}/><span className={styles.ringThree}/><span className={styles.thermalLabel}>ÉNERGIE</span></div>
    </section>
    <div className={styles.sectionHeading}><div><p>EN UN COUP D’ŒIL</p><h2>Indicateurs énergétiques</h2></div><span className={styles.dataBadge}><span className={styles.signalDot}/> {available}/4 sources de données disponibles</span></div>
    <section className={styles.metrics} aria-label="Indicateurs de consommation et de prévision">
      <Metric tone="cool" mark="◉" label="Compteurs enregistrés" value={counts.meters} hint={meters ? "Nombre total de compteurs" : "Données des compteurs indisponibles"}/>
      <Metric tone="indigo" mark="∿" label="Prévisions archivées" value={counts.forecasts} hint={runs ? "Nombre de prévisions enregistrées" : "Prévisions momentanément indisponibles"}/>
      <Metric tone="warm" mark="△" label="Alertes ouvertes" value={counts.alerts} hint={alerts ? "Alertes encore en attente de traitement" : "Alertes momentanément indisponibles"}/>
      <Metric tone="green" mark="↘" label="Écart moyen des prévisions" value={counts.mae} hint={compare ? `Calculé sur ${compare.sample_count} cas comparables (LSTM)` : "Comparaison non disponible"}/>
    </section>
    <div className={styles.insightsGrid}>
      <section className={styles.panel} aria-labelledby="forecast-chart-title"><div className={styles.panelHeading}><div><p className={styles.panelEyebrow}>ANALYSE PRÉDICTIVE</p><h2 id="forecast-chart-title">Prévisions vs. réalité</h2><span>Comparaison des valeurs enregistrées et évaluées</span></div><Link href="/forecasts">Voir les modèles ↗</Link></div><ForecastPlot forecasts={runs?.forecasts ?? []}/></section>
      <section className={styles.panel} aria-labelledby="alerts-chart-title"><div className={styles.panelHeading}><div><p className={styles.panelEyebrow}>SURVEILLANCE</p><h2 id="alerts-chart-title">Alertes actives</h2><span>Événements non encore acquittés</span></div><Link href="/alerts">Tout voir ↗</Link></div>
        {alerts === null ? <div className={styles.blankCompact}>Threshold Service est momentanément indisponible.</div> : alerts.content.length===0 ? <div className={styles.blankCompact}>Aucune alerte ouverte dans la sélection actuelle.</div> : <ul className={styles.alertList}>{alerts.content.map(a=><li key={a.id}><div className={styles.alertSymbol} aria-hidden="true">!</div><div className={styles.alertText}><strong>{meterNames.get(a.meter_id) ?? "Compteur"}</strong><span>{energy(a.predicted_kwh)} prévus · seuil {energy(a.threshold_snapshot_kwh)}</span><small>{utcShort(a.forecast_for)} UTC · {modelName(a.model_id)} · {a.timing === "RETROSPECTIVE" ? "rétrospectif" : "anticipé"}</small></div><span className={styles.openPill}>Ouverte</span></li>)}</ul>}
        <Link className={styles.textAction} href="/alerts">Gérer les règles de seuil →</Link>
      </section>
    </div>
    <div className={styles.lowerGrid}>
      <section className={styles.panel} aria-labelledby="readings-chart-title"><div className={styles.panelHeading}><div><p className={styles.panelEyebrow}>CONSOMMATION MESURÉE</p><h2 id="readings-chart-title">Historique horaire</h2><span>{selectedMeter ? `${selectedMeter.displayName} · Mesures enregistrées` : "Sélection automatique du premier compteur disponible"}</span></div><Link href="/meters">Historique complet ↗</Link></div>
        {meters === null ? <div className={styles.blankCompact}>Impossible de charger les compteurs.</div> : !selectedMeter ? <div className={styles.blankCompact}>Ajoutez un compteur pour visualiser les mesures.</div> : readings === null ? <div className={styles.blankCompact}>Les observations sont indisponibles pour ce compteur.</div> : <ObservationsPlot readings={readings.content} meterName={selectedMeter.displayName}/>}
      </section>
      <section className={styles.panel} aria-labelledby="system-title"><div className={styles.panelHeading}><div><p className={styles.panelEyebrow}>INFORMATIONS DISPONIBLES</p><h2 id="system-title">État de vos informations</h2><span>Disponibilité des informations sur cette page</span></div></div>
        <div className={styles.serviceList}>{[{label:"Compteurs et mesures",active:meters!==null},{label:"Prévisions",active:runs!==null},{label:"Alertes et seuils",active:alerts!==null}].map(s=><div className={styles.service} key={s.label}><span className={`${styles.serviceDot} ${s.active?styles.serviceOn:styles.serviceOff}`}/><strong>{s.label}</strong><span>{s.active?"Informations accessibles":"Données indisponibles"}</span></div>)}</div>
        <p className={styles.serviceNote}>Les informations sont actualisées à l’ouverture de la page. Les valeurs indisponibles s’affichent « — », sans être remplacées par des chiffres estimés.</p>
      </section>
    </div>
    <footer className={styles.footer}>EnergyTwin Smart · Données enregistrées · Heures affichées en UTC</footer>
  </main>;
}

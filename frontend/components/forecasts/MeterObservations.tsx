import Link from "next/link";
import { gatewayRequest, type Meter, type ObservationPage } from "../../app/forecasts/gateway";
import { forecastHour, measurement, numericValue } from "./presentation";
import styles from "../../app/forecasts/forecasts.module.css";

type Filters = { meter?: string; from?: string; to?: string; observationPage?: string };

const chartDay = new Intl.DateTimeFormat("fr-FR", { day: "2-digit", month: "2-digit", timeZone: "UTC" });
const chartHour = new Intl.DateTimeFormat("fr-FR", { hour: "2-digit", minute: "2-digit", timeZone: "UTC" });

function utcDay(day: string | undefined, fallback: string): string {
  if (!day || !/^\d{4}-\d{2}-\d{2}$/.test(day)) return fallback;
  const parsed = new Date(`${day}T00:00:00Z`);
  return Number.isNaN(parsed.getTime()) || parsed.toISOString().slice(0, 10) !== day ? fallback : day;
}

export default async function MeterObservations({ meters, unavailable, filters }: { meters: Meter[]; unavailable: boolean; filters: Filters }) {
  const now = new Date();
  const today = now.toISOString().slice(0, 10);
  const tomorrow = new Date(now.getTime() + 86_400_000).toISOString().slice(0, 10);
  const selectedMeter = meters.find((meter) => meter.id === filters.meter) ?? meters[0];
  const from = utcDay(filters.from, today);
  const to = utcDay(filters.to, tomorrow);
  const requestedPage = Number(filters.observationPage ?? 1);
  const page = Number.isSafeInteger(requestedPage) && requestedPage > 0 ? requestedPage : 1;
  let observations: ObservationPage | undefined;
  let problem: string | undefined;

  if (unavailable) problem = "Le service Meter ne fournit pas encore la liste des compteurs dans cet environnement.";
  else if (!selectedMeter) problem = "Aucun compteur disponible.";
  else if (from >= to) problem = "La fin de la période doit être après son début.";
  else {
    const bounds = new URLSearchParams({ from: `${from}T00:00:00Z`, to: `${to}T00:00:00Z`, page: String(page - 1), size: "24" });
    try {
      observations = await gatewayRequest<ObservationPage>(`/api/v1/meters/${encodeURIComponent(selectedMeter.id)}/observations?${bounds}`);
    } catch {
      problem = "Impossible de charger les observations du compteur.";
    }
  }

  const points = (observations?.content ?? []).flatMap((row) => {
    const value = numericValue(row.consumptionKwh);
    const time = Date.parse(row.intervalStartUtc);
    return value !== null && value >= 0 && Number.isFinite(time) ? [{ id: row.id, value, time }] : [];
  }).sort((a, b) => a.time - b.time);
  const max = Math.max(0, ...points.map((point) => point.value));
  const pageHref = (number: number) => `/forecasts?${new URLSearchParams({ meter: selectedMeter.id, from, to, observationPage: String(number) })}`;

  return (
    <section className={styles.panel} aria-labelledby="observations-title">
      <h2 id="observations-title">Consommation observée</h2>
      {selectedMeter && (
        <form action="/forecasts" className={styles.filters}>
          <label htmlFor="meter">Compteur<select id="meter" name="meter" defaultValue={selectedMeter.id}>{meters.map(({ id, displayName }) => <option key={id} value={id}>{displayName}</option>)}</select></label>
          <label htmlFor="from">Depuis (UTC)<input id="from" name="from" type="date" defaultValue={from} required /></label>
          <label htmlFor="to">Avant le (UTC)<input id="to" name="to" type="date" defaultValue={to} required /></label>
          <button className={styles.button} type="submit">Afficher les mesures</button>
        </form>
      )}
      {problem && <p role="status">{problem}</p>}
      {observations && !points.length && <p>Aucune mesure horaire pour cette période.</p>}
      {!!points.length && (
        <>
          <figure className={styles.observationFigure}>
            <figcaption>{selectedMeter.displayName} · Consommation horaire (kWh)</figcaption>
            <div className={styles.plot} aria-hidden="true">
              <div className={styles.scale}><span>{measurement(max, "kWh")}</span><span>0</span></div>
              <div className={styles.columns}>
                {points.map(({ id, time, value }) => (
                  <div className={styles.column} key={id} title={`${forecastHour(new Date(time).toISOString())} · ${measurement(value, "kWh")}`}>
                    <div className={styles.columnTrack}><div style={{ height: `${max ? (value / max) * 100 : 0}%` }} /></div>
                    <small>{chartDay.format(time)}<br />{chartHour.format(time)}</small>
                  </div>
                ))}
              </div>
            </div>
          </figure>
          <details><summary>Afficher les valeurs et heures UTC</summary>
            <table className={styles.table}>
              <thead><tr><th scope="col">Heure</th><th scope="col">Consommation</th></tr></thead>
              <tbody>{points.map(({ id, time, value }) => <tr key={id}><td>{forecastHour(new Date(time).toISOString())}</td><td>{measurement(value, "kWh")}</td></tr>)}</tbody>
            </table>
          </details>
        </>
      )}
      {observations && (page > 1 || page < observations.totalPages) && (
        <nav className={styles.pagination} aria-label="Pages des observations">
          {page > 1 && <Link href={pageHref(page - 1)}>Précédente</Link>}
          <span>Page {page} · {observations.totalElements} mesures</span>
          {page < observations.totalPages && <Link href={pageHref(page + 1)}>Suivante</Link>}
        </nav>
      )}
    </section>
  );
}

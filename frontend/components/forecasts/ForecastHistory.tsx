import Link from "next/link";
import type { Forecast, ForecastList } from "../../app/forecasts/gateway";
import { forecastHour, measurement, modelName, numericValue, runStatuses } from "./presentation";
import styles from "../../app/forecasts/forecasts.module.css";

function measuredForecast(run: Forecast) {
  const observed = numericValue(run.actual_kwh);
  const predicted = numericValue(run.predicted_kwh);
  if (run.status !== "SUCCEEDED" || observed === null || predicted === null || observed < 0 || predicted < 0) return null;
  return { run, observed, predicted };
}

function ObservedChart({ item }: { item: NonNullable<ReturnType<typeof measuredForecast>> }) {
  const maximum = Math.max(item.observed, item.predicted);
  const measurements = [
    { label: "Observée", value: item.observed, className: styles.observed },
    { label: "Prédite", value: item.predicted, className: styles.predicted },
  ];

  return (
    <figure className={styles.chart}>
      <figcaption>{forecastHour(item.run.forecast_for)} · {modelName(item.run.model_id)}</figcaption>
      {measurements.map(({ label, value, className }) => (
        <div className={styles.barRow} key={label}>
          <span>{label}</span>
          <div className={styles.track} aria-hidden="true">
            <div className={className} style={{ width: `${maximum ? (value / maximum) * 100 : 0}%` }} />
          </div>
          <strong>{measurement(value, "kWh")}</strong>
        </div>
      ))}
    </figure>
  );
}

export default function ForecastHistory({ runs, page }: { runs?: ForecastList; page: number }) {
  const forecasts = runs?.forecasts ?? [];
  const measured = forecasts.map(measuredForecast).find((item) => item !== null);

  return (
    <>
      <section className={styles.panel} aria-labelledby="history-title">
        <h2 id="history-title">Historique</h2>
        {!runs && <p role="alert">Impossible de charger l’historique.</p>}
        {runs && !forecasts.length && <p>Aucune prévision enregistrée.</p>}
        {!!forecasts.length && (
          <div className={styles.tableOverflow}>
            <table className={styles.table}>
              <thead><tr><th scope="col">Heure cible</th><th scope="col">Compteur</th><th scope="col">Modèle</th><th scope="col">Prévision</th><th scope="col">Observation</th><th scope="col">Latence</th><th scope="col">Statut</th></tr></thead>
              <tbody>{forecasts.map((run) => (
                <tr key={run.id}>
                  <td>{forecastHour(run.forecast_for)}</td>
                  <td>{run.meter_id ?? "—"}</td>
                  <td>{modelName(run.model_id)}{run.model_version && <small> v{run.model_version}</small>}</td>
                  <td>{measurement(run.predicted_kwh, "kWh")}</td>
                  <td>{measurement(run.actual_kwh, "kWh")}</td>
                  <td>{measurement(run.latency_ms, "ms")}</td>
                  <td>{runStatuses[run.status] ?? run.status}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        )}
        {Boolean(page > 1 || (runs?.total_pages ?? 0) > page) && (
          <nav className={styles.pagination} aria-label="Pages de l’historique">
            {page > 1 && <Link href={`/forecasts?page=${page - 1}`}>Précédente</Link>}
            <span>Page {page}</span>
            {(runs?.total_pages ?? 0) > page && <Link href={`/forecasts?page=${page + 1}`}>Suivante</Link>}
          </nav>
        )}
      </section>
      <section className={styles.panel} aria-labelledby="comparison-title">
        <h2 id="comparison-title">Observé et prédit</h2>
        {measured ? <ObservedChart item={measured} /> : <p>Aucune prévision avec une observation correspondante sur cette page.</p>}
      </section>
    </>
  );
}

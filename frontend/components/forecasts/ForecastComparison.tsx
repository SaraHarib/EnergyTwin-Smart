import type { Forecast } from "../../app/forecasts/gateway";
import { measurement, modelName, numericValue } from "./presentation";
import styles from "../../app/forecasts/forecasts.module.css";

const modelIds = ["lstm-v4", "attention-lstm-v4"] as const;

function compare(runs: Forecast[]) {
  const byModel = modelIds.map((modelId) => {
    const samples = new Map<string, { actual: number; predicted: number; latency: number | null }>();
    for (const run of runs) {
      if (run.model_id !== modelId || run.status !== "SUCCEEDED" || !run.meter_id) continue;
      const actual = numericValue(run.actual_kwh);
      const predicted = numericValue(run.predicted_kwh);
      const time = Date.parse(run.forecast_for);
      if (actual === null || predicted === null || !Number.isFinite(time)) continue;
      const key = JSON.stringify([run.meter_id, time]);
      if (!samples.has(key)) samples.set(key, { actual, predicted, latency: numericValue(run.latency_ms) });
    }
    return samples;
  });
  const paired = [...byModel[0]].flatMap(([key, first]) => {
    const second = byModel[1].get(key);
    return second && first.actual === second.actual ? [[first, second] as const] : [];
  });
  if (!paired.length) return [];

  return modelIds.map((id, index) => {
    const samples = paired.map((pair) => pair[index]);
    const errors = samples.map(({ actual, predicted }) => Math.abs(actual - predicted));
    const latencies = samples.flatMap(({ latency }) => latency === null ? [] : [latency]);
    return {
      id,
      count: samples.length,
      mae: errors.reduce((total, error) => total + error, 0) / samples.length,
      rmse: Math.sqrt(errors.reduce((total, error) => total + error ** 2, 0) / samples.length),
      latency: latencies.length ? latencies.reduce((total, latency) => total + latency, 0) / latencies.length : null,
    };
  });
}

export default function ForecastComparison({ forecasts }: { forecasts: Forecast[] }) {
  const metrics = compare(forecasts);

  return (
    <section className={styles.panel} aria-labelledby="metrics-title">
      <h2 id="metrics-title">Comparaison des modèles</h2>
      {!metrics.length ? <p>Aucune mesure commune à LSTM et LSTM avec attention sur cette page.</p> : (
        <div className={styles.tableOverflow}>
          <table className={styles.table}>
            <caption>Prévisions du même compteur et de la même heure dans l’historique affiché</caption>
            <thead><tr><th scope="col">Modèle</th><th scope="col">Observations</th><th scope="col">MAE</th><th scope="col">RMSE</th><th scope="col">Latence moyenne</th></tr></thead>
            <tbody>{metrics.map((model) => (
              <tr key={model.id}>
                <th scope="row">{modelName(model.id)}</th>
                <td>{model.count}</td>
                <td>{measurement(model.mae, "kWh")}</td>
                <td>{measurement(model.rmse, "kWh")}</td>
                <td>{measurement(model.latency, "ms")}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
    </section>
  );
}

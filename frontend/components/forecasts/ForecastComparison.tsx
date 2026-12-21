import type { ForecastComparisonResult } from "../../app/forecasts/gateway";
import { measurement, modelName } from "./presentation";
import styles from "../../app/forecasts/forecasts.module.css";

export default function ForecastComparison({ results }: { results?: ForecastComparisonResult[] }) {
  return (
    <section className={styles.panel} aria-labelledby="metrics-title">
      <h2 id="metrics-title">Comparaison des modèles</h2>
      {!results && <p>Comparaison indisponible pour ces filtres.</p>}
      {results && !results.length && <p>Aucune mesure commune à LSTM et LSTM avec attention pour cette sélection.</p>}
      {!!results?.length && (
        <div className={styles.tableOverflow}>
          <table className={styles.table}>
            <caption>Mêmes compteurs, heures cibles, fenêtres et observations</caption>
            <thead><tr><th scope="col">Versions comparées</th><th scope="col">Modèle</th><th scope="col">Observations</th><th scope="col">MAE</th><th scope="col">RMSE</th><th scope="col">Latence moyenne</th></tr></thead>
            <tbody>{results.flatMap(({ lstm, lstm_attention: attention, sample_count: count }) => {
              const pair = `${lstm.model_version} / ${attention.model_version}`;
              return [lstm, attention].map((model, index) => (
                <tr key={JSON.stringify([lstm.model_version, attention.model_version, model.model_id])}>
                  {index === 0 && <th scope="rowgroup" rowSpan={2}>{pair}</th>}
                  <th scope="row">{modelName(model.model_id)}</th>
                  <td>{count}</td>
                  <td>{measurement(model.mae_kwh, "kWh")}</td>
                  <td>{measurement(model.rmse_kwh, "kWh")}</td>
                  <td>{measurement(model.average_latency_ms, "ms")}</td>
                </tr>
              ));
            })}</tbody>
          </table>
        </div>
      )}
    </section>
  );
}

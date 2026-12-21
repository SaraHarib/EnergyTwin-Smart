"use client";

import { useActionState, useState } from "react";
import type { ForecastModel, Meter } from "../../app/forecasts/gateway";
import { submitForecast } from "../../app/forecasts/submit";
import styles from "../../app/forecasts/forecasts.module.css";
import { forecastHour, measurement, modelName } from "./presentation";

export default function ForecastForm({ meters, models }: { meters: Meter[]; models: ForecastModel[] }) {
  const [state, action, busy] = useActionState(submitForecast, {});
  const [meter, selectMeter] = useState("");
  const [model, selectModel] = useState("");
  const [hour, selectHour] = useState("");
  if (!models.length) return <p>Les nouvelles prévisions seront proposées dès que les modèles seront prêts.</p>;
  if (!meters.length) return <p>Ajoute un compteur avec des mesures pour lancer une prévision.</p>;

  return (
    <form action={action} aria-busy={busy}>
      <fieldset className={styles.forecastForm} disabled={busy}>
        <label htmlFor="forecast-meter">Compteur
          <select id="forecast-meter" name="meter_id" value={meter} onChange={(e) => selectMeter(e.target.value)} required>
            <option value="" disabled>Choisir un compteur</option>
            {meters.map(({ id, displayName }) => <option key={id} value={id}>{displayName}</option>)}
          </select>
        </label>
        <label htmlFor="forecast-model">Modèle
          <select id="forecast-model" name="model_id" value={model} onChange={(e) => selectModel(e.target.value)} required>
            <option value="" disabled>Choisir un modèle</option>
            {models.map(({ id, lookback }) => <option key={id} value={id}>{modelName(id)} · {lookback} h d’historique</option>)}
          </select>
        </label>
        <label htmlFor="forecast-hour">Heure cible (UTC)
          <input id="forecast-hour" name="forecast_for" value={hour} onChange={(e) => selectHour(e.target.value)} type="datetime-local" step="3600" required />
        </label>
        <button className={styles.button} type="submit" disabled={busy || !meter || !model || !hour}>
          {busy ? "Prévision en cours…" : "Lancer la prévision"}
        </button>
      </fieldset>
      {state.error && <p role="alert">{state.error}</p>}
      {state.forecast && <p role="status"><strong>{measurement(state.forecast.predicted_kwh, "kWh")}</strong>{" · "}
        {modelName(state.forecast.model_id)} · {forecastHour(state.forecast.forecast_for)}
      </p>}
    </form>
  );
}

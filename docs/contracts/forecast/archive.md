# Forecast archive and evaluation reads

Flyway V2 in `energy-forecast-service` creates `forecast_models`, `forecast_runs` and `forecast_evaluations` in `forecast_db`. The existing V1 remains the first migration. Meter and observation identifiers are external UUIDs. `forecast_evaluations.run_id` references the local `forecast_runs` table.

| Route | Response |
| --- | --- |
| `GET /api/v1/forecasts` | `200` with `forecasts`, `page`, `size`, `total_elements`, and `total_pages`. Page numbering starts at 0. The default size is 12 and the maximum is 100. Results sort by target hour, issue time and ID, most recent first. |
| `GET /api/v1/forecasts/{id}` | `200` for an archived UUID and `404` for an unknown UUID. The record carries meter, time, window, status, model version, forecast, latency and observed value when present. |
| `GET /api/v1/forecasts/compare` | `200` with an array of LSTM and LSTM-attention version pairs. Each pair contains `sample_count`, `lstm` and `lstm_attention`, which expose `model_id`, `model_version`, `mae_kwh`, `rmse_kwh`, and `average_latency_ms`. An empty array means there are no matched observed runs. |

The list and comparison accept `meter_id`, `from` (inclusive) and `to` (exclusive). The timestamps filter the UTC forecast target hour. Invalid dates, UUIDs, page sizes and time ranges return `400`. Comparisons pair successful predictions for the same meter, time, input window and observed value. If a source observation UUID is known, both runs must refer to the same observation. Metrics do not combine different model versions. Latency is averaged over recorded latencies.

The creation endpoint continues to return `503` pending validation of the production model artifacts. It is disabled by default and also requires FastAPI to report both LSTM variants available. Empty archives and missing observations stay empty in the API and UI.

The gated implementation uses `meter_id`, `model_id`, `forecast_for`, and `request_key`. It reads the model's exact completed hourly window from Meter through `GET /api/v1/meters/{id}/observations`, ending at the exclusive UTC target hour. The service reads `METER_URL`, defaulting to `http://meter-service:8081` in Compose. Missing or inconsistent readings return `422`. The result is checked and archived with its model version, input fingerprint and latency. Inference failures are archived without a predicted value. Equal request keys and parameters select the same archive row. A reused key with different parameters returns `409`. See [Frozen Household LSTM inference](lstm-runtime.md) for artefact validation and local activation.

## Local verification in CMD

```cmd
docker compose --env-file .env up -d --build --no-deps energy-forecast-service
docker compose --env-file .env logs --tail=80 energy-forecast-service
docker compose --env-file .env exec -T postgres psql -U energytwin -d forecast_db -c "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;"
curl.exe -i "http://127.0.0.1:8090/api/v1/forecasts?page=0&size=12"
curl.exe -i "http://127.0.0.1:8090/api/v1/forecasts/compare"
```

On a fresh archive, expect Flyway versions 1 and 2 with `success = true`, an empty `forecasts` array with `total_elements = 0`, and an empty comparison array. The routes display real rows when archived runs and evaluations are available.

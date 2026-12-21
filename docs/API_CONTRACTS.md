# EnergyTwin REST contracts â€” Sprint 0

All public URLs go through the Gateway on http://localhost:8090.

- `GET /api/v1/meters` returns `{"meters":[],"status":"FOUNDATION_ONLY"}`.
- `GET /api/v1/forecasts` returns `{"forecasts":[],"status":"FOUNDATION_ONLY"}`.
- `POST /api/v1/forecasts` returns HTTP 503 until the actual model artifacts are installed.
- `GET /api/v1/alerts` returns `{"alerts":[],"status":"FOUNDATION_ONLY"}`.
- Internal FastAPI `GET /health`, `GET /v1/models` and `POST /v1/forecast`.
- Example internal FastAPI Persistence request:
```json
{"model_id":"persistence-v1","forecast_for":"2013-06-01T00:00:00Z","history_kwh":[0.6,0.8]}
```
- Response contains `model_id`, `model_version`, `forecast_for`, `prediction_kwh`.
- Models `lstm-v4`, `attention-lstm-v4`, `global-lightgbm-v5` return 503, not fake predictions.
- This is not the historical 26-value API contract. For scientific deployments use versioned, exact model-specific preprocessing, model artifact and window.
- Hours use UTC start timestamps, consumption uses kWh; no access to future observations.
- Individual services may not query another service's private DB. Meter ingestion, versioned prediction persistence and causal alert feedback are Sprint 1 tasks, NOT implemented in Sprint 0.


# Forecast model availability

`GET /api/v1/forecasts/models` returns the model catalog from the internal FastAPI route `GET /v1/models`.

```json
[
  {"id": "persistence-v1", "available": true},
  {"id": "lstm-v4", "available": false}
]
```

The catalog can include other model IDs. An unavailable inference service returns HTTP 503. The Java client uses the internal base URL set by `AI_BASE_URL`.

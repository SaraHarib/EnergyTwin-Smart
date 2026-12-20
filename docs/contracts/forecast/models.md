# Forecast model availability

`GET /api/v1/forecasts/models` returns the model catalog from the internal FastAPI route `GET /v1/models`.

```json
[
  {"id": "persistence-v1", "available": true},
  {"id": "lstm-v4", "available": false}
]
```

The catalog can include other model IDs. An unavailable inference service returns HTTP 503. The Java client uses the internal base URL set by `AI_BASE_URL`.

`POST /v1/forecast` requires an ISO 8601 date-time with an explicit timezone and a nonempty history of finite, nonnegative JSON numbers in kWh. The response expresses the target in UTC. Invalid input returns HTTP 422. A valid request for a model whose artifacts are unavailable returns HTTP 503 with `MODEL_NOT_INSTALLED`.

# Forecast screen and meter measurements

Open `/forecasts` after starting a stack with the Meter endpoints from `feature/sara-meter`. The Next.js server reads the Gateway at `http://api-gateway:8080` in Compose. For a local Next.js process outside Compose, set `ENERGYTWIN_GATEWAY_URL=http://127.0.0.1:8090`.

The meter filter reads `GET /api/v1/meters` from the `content` array and uses `id` and `displayName`. The chart calls `GET /api/v1/meters/{id}/observations` with `from`, `to`, `page` and `size`. The date filters use UTC midnight boundaries. The end date is exclusive. The response uses `content`, `totalElements` and `totalPages`; data points use `intervalStartUtc` and `consumptionKwh`.

The catalog comes from `GET /api/v1/forecasts/models`. Forecast submission stays unavailable while the model weights and preprocessing are awaiting validation. The history and comparison sections display data only if the Forecast API returns stored runs and observed values.

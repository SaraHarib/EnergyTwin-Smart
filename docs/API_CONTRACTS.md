# EnergyTwin REST & Auth Contracts

All client-facing API routes go through `api-gateway` (`http://localhost:8090` or `GATEWAY_PORT` from `.env`).

## Authentication & Authorization (Keycloak OIDC)

- **Realm**: `energytwin` (`${KEYCLOAK_PUBLIC_URL}/realms/energytwin`)
- **Web client**: `energytwin-web` (Authorization Code + PKCE `S256`, Next.js BFF stores tokens server-side behind an `HttpOnly`, `SameSite=Lax`, HMAC-signed `et_session` cookie).
- **Mobile client**: `energytwin-mobile` (Authorization Code + PKCE `S256`, Flutter stores tokens in `flutter_secure_storage`, local journal isolated by `(GATEWAY_URL, sub)`).
- **Internal M2M client**: `energytwin-internal-client` (`client_credentials`, realm role `INTERNAL_SERVICE`).
- **Gateway & Microservice enforcement**:
  - `GET /actuator/health`, `GET /actuator/info` -> public.
  - Missing, malformed, or expired Bearer JWT -> `401 Unauthorized` (`{"status":401,"error":"UNAUTHORIZED",...}`).
  - Insufficient role or accessing another user's meter as `USER` -> `403 Forbidden` (`{"status":403,"error":"FORBIDDEN",...}`).

## Endpoints & Required Roles

| Route | Method | Allowed Roles | Notes |
| --- | --- | --- | --- |
| `/api/v1/meters` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | `USER` receives only meters where `owner_subject = jwt.sub`. |
| `/api/v1/meters` | `POST` | `ADMIN` | Optional `ownerSubject` field supported. |
| `/api/v1/meters/{id}/owner` | `PATCH` | `ADMIN` | Assign or clear `ownerSubject` (`{"ownerSubject":"<sub-uuid>"}`). |
| `/api/v1/meters/{id}` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | `USER` receives `403` for non-owned meters. |
| `/api/v1/meters/{id}/observations` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | `USER` receives `403` for non-owned meters. |
| `/api/v1/meters/{id}/observations` | `POST` | `ADMIN`, `OPERATOR` | Hourly UTC observations in kWh. |
| `/api/v1/meters/{id}/observations/import` | `POST` | `ADMIN`, `OPERATOR` | Multipart CSV preview (`dryRun=true`) / import. |
| `/api/v1/forecasts/requests` | `POST` | `ADMIN`, `OPERATOR`, `USER` | Requires `Idempotency-Key`. Persists to `prediction_requests` + `forecast_outbox` -> RabbitMQ -> `ForecastAsyncWorker` -> FastAPI. `USER` restricted to owned meters. |
| `/api/v1/forecasts/requests` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | Filter by `meter_id`. `USER` restricted to owned meters. |
| `/api/v1/forecasts/requests/{id}` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | Poll by `request_id`. `USER` restricted to owned meters. |
| `/api/v1/forecasts` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | Archived runs. `USER` scoped to owned meters. |
| `/api/v1/forecasts/{id}` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | Archived run detail. `USER` restricted to owned meters. |
| `/api/v1/forecasts/compare` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | Model comparison. `USER` scoped to owned meters. |
| `/api/v1/forecasts/models` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | Model catalog from FastAPI. |
| `/api/v1/forecasts` | `POST` | `ADMIN`, `OPERATOR` | Synchronous technical model execution. |
| `/api/v1/alerts` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | `USER` scoped to owned meters. |
| `/api/v1/alerts/{id}` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | `USER` restricted to owned meters. |
| `/api/v1/alerts/rules` | `GET` | `ADMIN`, `OPERATOR`, `USER`, `INTERNAL_SERVICE` | `USER` scoped to owned meters. |
| `/api/v1/alerts/rules` / `/{id}` / `/{id}/activation` | `POST` / `PUT` / `PATCH` | `ADMIN`, `OPERATOR` | Threshold rule management. |
| `/api/v1/alerts/evaluate` | `POST` | `ADMIN`, `OPERATOR` | Evaluates archived forecast fetched via M2M token. |
| `/api/v1/alerts/{id}/acknowledge`, `/resolve` | `POST` | `ADMIN`, `OPERATOR` | Alert lifecycle transitions. |

## Internal Service-to-Service Authentication

- `energy-forecast-service` (`ForecastAsyncWorker`, `ForecastEvaluationService`, `ForecastExecution`) acquires cached OAuth2 `client_credentials` tokens from Keycloak (`energytwin-internal-client` -> `INTERNAL_SERVICE`) to read observations from `meter-service`.
- `threshold-service` (`MeterClient`, `ForecastClient`) acquires cached `client_credentials` tokens to validate meters and read stored forecasts.
- For `USER` ownership checks in `energy-forecast-service` and `threshold-service`, the incoming user Bearer JWT is forwarded to `meter-service`, keeping `meter-service` as the single authority on meter ownership.
- `ai-inference` (FastAPI) remains strictly on the internal Docker network (`expose: 8000`, not routed through Gateway).

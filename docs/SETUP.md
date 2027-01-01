# Local setup — EnergyTwin Smart

## Prerequisites

- Git and Windows PowerShell.
- JDK 21 and Maven 3.9+ for local Java builds.
- Python 3.11 for FastAPI tests.
- Node.js 22+ and npm for the Next.js build.
- Flutter 3.x for Windows / Android mobile builds.
- Docker Desktop with Docker Compose.

## 1. Configure the local environment

From the repository root in PowerShell:

```powershell
Copy-Item .env.example .env  # Only if .env does not already exist
```

Configure strong local values in `.env` (never commit `.env` or real secrets):

- `POSTGRES_USER`, `POSTGRES_PASSWORD`
- `GATEWAY_PORT` (default `8090`; use `8091` if `8090` is busy)
- `FRONTEND_PORT` (default `3000`)
- `KEYCLOAK_PORT` (default `8085`), `KEYCLOAK_PUBLIC_URL` (`http://localhost:8085`), `WEB_PUBLIC_URL` (`http://localhost:3000`)
- `KEYCLOAK_ADMIN`, `KEYCLOAK_ADMIN_PASSWORD`
- `KEYCLOAK_INTERNAL_CLIENT_SECRET` (secret for `energytwin-internal-client` M2M calls)
- `KEYCLOAK_DEMO_ADMIN_PASSWORD`, `KEYCLOAK_DEMO_OPERATOR_PASSWORD`, `KEYCLOAK_DEMO_USER1_PASSWORD`, `KEYCLOAK_DEMO_USER2_PASSWORD`
- `WEB_SESSION_SECRET` (32+ random characters for Next.js HttpOnly session signing & PKCE cookie encryption)
- Optional overlays: `RABBITMQ_PASSWORD` (`infrastructure/messaging/compose.rabbitmq.yml`), `ENERGYTWIN_MODELS_HOST_DIR` (`infrastructure/models/compose.models.yml`)

The local port configuration is:

| Component | Local address |
| --- | --- |
| Frontend (Next.js) | `http://localhost:3000` |
| API Gateway | `http://localhost:8090` (or `8091`) |
| Keycloak (OIDC / PKCE) | `http://localhost:8085` (realm `energytwin`) |
| RabbitMQ management (optional overlay) | `http://localhost:15672` |

## 2. Architecture

![EnergyTwin Smart microservices architecture](assets/architecture.png)

Keycloak provides OpenID Connect (Authorization Code + PKCE `S256`) for Next.js (`energytwin-web`) and Flutter (`energytwin-mobile`), plus OAuth2 `client_credentials` (`energytwin-internal-client`) for internal service-to-service calls.

### Roles and authorization

| Role | Demo account | Scope and permissions |
| --- | --- | --- |
| `ADMIN` | `admin` | Full access: create meters, assign `owner_subject` (`PATCH /api/v1/meters/{id}/owner`), manage observations, CSV import, forecasts, rules, alerts. |
| `OPERATOR` | `operator` | Read all meters; add observations & CSV import; run forecasts (`POST /api/v1/forecasts` and `/requests`); manage threshold rules, evaluate, acknowledge and resolve alerts. Cannot create meters or reassign owners (`403`). |
| `USER` | `resident1`, `resident2` | Strictly scoped to meters where `meters.owner_subject = jwt.sub` (Flyway `V3__meter_owner.sql`). Read own meters/observations, launch & poll async forecasts (`POST /api/v1/forecasts/requests`) for own meters, read own alerts/rules. Forbidden (`403`) on other users' meters, meter creation, observation ingestion, direct technical runs, rule writes, and alert transitions. |
| `INTERNAL_SERVICE` | `energytwin-internal-client` | Read-only service account (`GET /api/v1/meters/**`, `GET /api/v1/forecasts/**`, `GET /api/v1/alerts/**`) used by `ForecastAsyncWorker`, `ForecastEvaluationService`, `MeterClient`, and `ForecastClient`. |

## 3. Build and test

```powershell
# Java multi-module build & tests (requires Docker running for Testcontainers)
mvn -B -ntp clean verify

# Next.js build & audit
Push-Location frontend
npm ci --no-audit --no-fund
npm run build
npm audit --audit-level=high
Pop-Location

# Flutter analyze & tests
Push-Location mobile
flutter pub get
flutter analyze
flutter test
Pop-Location
```

## 4. Start the stack with Docker Compose

```powershell
docker compose --env-file .env -f compose.yml -f infrastructure/messaging/compose.rabbitmq.yml up -d --build
# Add -f infrastructure/models/compose.models.yml if local ML artifacts are mounted
docker compose --env-file .env ps
```

Stop without losing PostgreSQL, Keycloak, or RabbitMQ volumes:

```powershell
docker compose --env-file .env stop
```

**Never run `docker compose down -v`.**

## 5. Run Flutter on Windows and Galaxy A53

- **Windows Desktop**:
  ```powershell
  Push-Location mobile
  flutter run -d windows --dart-define=GATEWAY_URL=http://localhost:8091 --dart-define=KEYCLOAK_URL=http://localhost:8085
  Pop-Location
  ```
- **Galaxy A53 over USB (ADB reverse)**:
  ```powershell
  adb reverse tcp:8091 tcp:8091
  adb reverse tcp:8085 tcp:8085
  Push-Location mobile
  flutter run -d <device-serial> --dart-define=GATEWAY_URL=http://localhost:8091 --dart-define=KEYCLOAK_URL=http://localhost:8085
  Pop-Location
  ```

# Local setup — EnergyTwin Smart

## Scope

The Sprint 0 technical foundation was **validated locally on December 20, 2026**, on Windows 11. This validation covers the build, existing foundation tests, Docker Compose startup, Gateway health, placeholder REST endpoints, and the Next.js starter page. It does **not** mean the business functionality or advanced AI inference is implemented or production-ready.

## Prerequisites

- Git and Windows PowerShell.
- JDK 21 and Maven 3.9+ for local Java builds.
- Python 3.11 for the FastAPI tests.
- Node.js and npm for the Next.js build (the validated Jenkins host used Node.js 24; the frontend Docker image uses Node.js 22).
- Docker Desktop with Docker Compose.

## 1. Configure the local environment

From the repository root in PowerShell:

```powershell
cd C:\EnergyTwinMicro\EnergyTwin-Smart
Copy-Item .env.example .env  # Only if .env does not already exist
```

Set a strong local `POSTGRES_PASSWORD` in `.env`. Keep the existing `.env` if the stack has already been initialized: changing the password alone does not reset the password stored in an existing PostgreSQL volume. Never commit `.env`, `.env.sonar`, credentials, real meter data, or private model artifacts.

The validated local port configuration is:

| Component | Local address |
| --- | --- |
| API Gateway | `http://localhost:8090` |
| Frontend | `http://localhost:3000` |
| Jenkins (separate Windows service) | `http://localhost:8181` |
| SonarQube (separate Compose project) | `http://localhost:9999` |

## 2. Build and test the foundation

Java multi-module build:

```powershell
mvn -B -ntp clean verify
```

FastAPI tests:

```powershell
Push-Location ai-inference
python -m pip install -r requirements-dev.txt
python -m pytest -q
Pop-Location
```

Next.js build:

```powershell
Push-Location frontend
npm ci --no-audit --no-fund
npm run build
npm audit --audit-level=high
Pop-Location
```

These checks passed on December 20, 2026: four Java foundation tests, two FastAPI tests, Next.js production build, and npm audit with zero reported vulnerabilities at the configured threshold. The FastAPI test run emitted one dependency deprecation warning, not a test failure.

## 3. Start the application with Docker Compose

```powershell
docker compose --env-file .env up -d --build
docker compose --env-file .env ps
```

The application stack contains seven containers: `postgres`, `meter-service`, `energy-forecast-service`, `threshold-service`, `api-gateway`, `ai-inference`, and `frontend`.

The December 20 validation confirmed all seven containers started and PostgreSQL was healthy. If a service is still initializing, check its logs rather than deleting its data:

```powershell
docker compose --env-file .env logs --tail=80 api-gateway
```

## 4. Verify the runtime contracts

```powershell
Invoke-RestMethod http://localhost:8090/actuator/health
Invoke-RestMethod http://localhost:8090/api/v1/meters
Invoke-RestMethod http://localhost:8090/api/v1/forecasts
Invoke-RestMethod http://localhost:8090/api/v1/alerts
(Invoke-WebRequest -UseBasicParsing http://localhost:3000).StatusCode
```

Expected Sprint 0 results:

- Gateway health: `UP`.
- Meter, forecast and alert lists: `FOUNDATION_ONLY` with empty results, by design.
- Frontend response: HTTP `200`.
- Advanced model inference requests must not silently return fabricated predictions. The FastAPI Persistence baseline is the only currently integrated baseline; the advanced model checkpoints and their causal preprocessing require later validation.

The REST contracts are documented in [`API_CONTRACTS.md`](API_CONTRACTS.md).

## 5. Stop without losing database data

```powershell
docker compose --env-file .env stop
```

Restart later with `docker compose --env-file .env up -d`. **Never use `docker compose down -v`**: the `-v` option would remove named volumes, including persisted PostgreSQL data.

## CI/CD status and limitations

On December 20, 2026, the Jenkins `energytwin-ci` build **#8** was automatically triggered by a GitHub push of commit `0059b1d` to `feature/sprint0-foundation`. It passed the Java tests, FastAPI tests, Next.js build, npm audit, SonarQube analysis and Quality Gate. Automatic deployment remained disabled (`ENABLE_DEPLOY=false`).

The current Jenkins job runs on a local Windows host and uses a local ngrok/HMAC gateway for inbound GitHub webhooks; it is **not always-on CI**. Review [`JENKINS_SETUP.md`](JENKINS_SETUP.md) for the actual setup and prerequisites.

SonarQube currently analyzes primarily Java/XML Maven sources. No JaCoCo XML coverage report was imported by the validated build; add coverage reports and more substantial business tests in later sprints.

Authorization, full business CRUD, model integration, real prediction persistence, and alert processing are **not implemented in Sprint 0**. Do not expose the business APIs publicly until their security requirements have been implemented.

# EnergyTwin Smart — Microservices

Java 21 · Spring Boot 4.0.11 · Spring Cloud 2025.1.6 · FastAPI · PostgreSQL · Next.js · Docker Compose · Jenkins / SonarQube.

**Sprint 0 foundation validated locally on December 20, 2026. This is not a completed application or a production-ready deployment.**

## Modules and responsibilities

| Module | Owner | Sprint 0 scope |
|---|---|---|
| `meter-service` | Sara | Spring Boot service, database configuration, health checks, placeholder API |
| `energy-forecast-service` | Houda | Spring Boot service, database configuration, forecast API scaffold; no unvalidated ML predictions |
| `threshold-service` | Othmane | Spring Boot service, database configuration, placeholder alerts API |
| `api-gateway` | Sara | Routes requests to the three business services |
| `ai-inference` | Houda / Othmane | Deterministic Persistence baseline; advanced models unavailable until their artifacts are validated |
| `frontend` | Team | Next.js starter interface |

## Local setup

Prerequisites: JDK 21, Maven 3.9+, Python 3.11, Node.js, Docker Desktop with Docker Compose, and Git.

1. Copy `.env.example` to `.env` and set a strong local PostgreSQL password. Never commit `.env`.
2. Start the application from the repository root:

   ```powershell
   docker compose --env-file .env up -d --build
   ```

3. Check the containers and application endpoints:

   ```powershell
   docker compose --env-file .env ps
   Invoke-RestMethod http://localhost:8090/actuator/health
   Invoke-RestMethod http://localhost:8090/api/v1/meters
   Invoke-RestMethod http://localhost:8090/api/v1/forecasts
   Invoke-RestMethod http://localhost:8090/api/v1/alerts
   (Invoke-WebRequest -UseBasicParsing http://localhost:3000).StatusCode
   ```

Expected Sprint 0 behavior: Gateway health `UP`, the three business endpoints return `FOUNDATION_ONLY`, and the frontend returns HTTP `200`.

To stop the application without deleting its data, use `docker compose --env-file .env stop`. **Never run `docker compose down -v`.**

## Validation — December 20, 2026

The following checks passed on the team's local Windows 11 environment:

- Maven multi-module build: **SUCCESS**; four Java foundation tests passed.
- FastAPI test suite: **2 tests passed**.
- Next.js production build: **SUCCESS**.
- `npm audit --audit-level=high`: **0 vulnerabilities reported**.
- Docker Compose: **7 application containers started**, with PostgreSQL **healthy**.
- API Gateway `/actuator/health`: **UP**.
- Gateway endpoints `/api/v1/meters`, `/api/v1/forecasts`, and `/api/v1/alerts`: **FOUNDATION_ONLY**, as designed for Sprint 0.
- Frontend at `http://localhost:3000`: **HTTP 200**.
- Jenkins build **#8**, triggered automatically by a GitHub push (commit `0059b1d`): **SUCCESS**.
- SonarQube analysis: **SUCCESS**; **Quality Gate OK**.
- Automatic Docker deployment: **disabled** (`ENABLE_DEPLOY=false`).

The current Jenkins job uses **Pipeline script from SCM**, not a Multibranch Pipeline. GitHub push events reach local Jenkins through an **ngrok tunnel and an HMAC-verifying local webhook gateway**. This CI setup depends on the host computer and tunnel being available; it is not an always-on hosted CI service.

SonarQube currently analyzes primarily the Java/XML Maven modules. **No JaCoCo XML coverage report was imported** during the validated build; code-coverage reporting remains to be configured.

## Scope and limitations

This repository provides the technical foundation, **not completed business features**. Meter ingestion, prediction persistence and alerts remain Sprint 1 work. The REST endpoints are placeholders and must not be represented as implemented production functionality.

The scientific notebook is a research record, not a deployable model artifact. The FastAPI service currently provides a deterministic **Persistence** baseline. LSTM, LSTM-Attention and LightGBM inference are **not enabled** until the model checkpoints, preprocessing and validation fixtures have been reviewed and integrated. Do not invent model results or metrics.

Security and production hardening are not complete; do not expose the business services publicly. Keep local secrets, private data, model files and the unreviewed `infrastructure/webhook/` directory out of commits until audited.

## Project documentation

- [Local setup](docs/SETUP.md)
- [API contracts](docs/API_CONTRACTS.md)
- [Jenkins CI/CD setup (TP32)](docs/JENKINS_SETUP.md)
- [Codex working rules](AGENTS.md)

Team workflow: develop features on individual branches, open pull requests to `develop`, and keep `main` for stable presentation milestones.

# EnergyTwin Smart

**A microservices platform for electricity consumption monitoring, hour-ahead forecasting and threshold-based alerts.**

![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.0.11-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-Python-009688?style=flat-square&logo=fastapi&logoColor=white)
![Next.js](https://img.shields.io/badge/Next.js-16-000000?style=flat-square&logo=nextdotjs)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-green?style=flat-square)

## Overview

EnergyTwin Smart brings hourly electricity measurements, machine-learning forecasts and energy threshold monitoring into a single web application. It separates data ingestion, forecasting, alert management and model inference into independently organized services, connected through REST APIs.

The platform supports retrospective analysis of residential electricity consumption: users can register meters, import hourly measurements, generate forecasts using validated local model artifacts, compare predictions with observed values, and manage alerts triggered by configurable consumption thresholds.

Developed as an academic project at the École Marocaine des Sciences de l'Ingénieur (EMSI), Morocco, the software connects an experimental energy-forecasting workflow with a containerized application. Model training is performed outside the runtime.

## Table of contents

- [Features](#features)
- [Software architecture](#software-architecture)
- [Technical stack](#technical-stack)
- [Project structure](#project-structure)
- [Getting started](#getting-started)
- [Usage](#usage)
- [REST API](#rest-api)
- [Testing and CI/CD](#testing-and-cicd)
- [Research scope and limitations](#research-scope-and-limitations)
- [Contributors and contact](#contributors-and-contact)
- [License](#license)

## Features

| Feature | Description |
| --- | --- |
| Energy dashboard | Overview of registered meters, archived forecasts, open alerts and available model-comparison metrics. |
| Meter management | Register electricity meters and explore their hourly consumption history in kWh. |
| CSV ingestion | Preview and validate imported hourly measurements before confirming the import. |
| Forecasting | Request point forecasts from the supported local inference models, subject to artifact and history validation. |
| Forecast archive | Store the model ID and version, target hour, input window, run status, prediction and inference latency. |
| Model evaluation | Match archived predictions to actual observations and compare LSTM and attention LSTM on matched samples (MAE, RMSE and latency). |
| Threshold monitoring | Create and revise threshold rules; evaluate an archived forecast against active rules. |
| Alert lifecycle | Consult alerts and their event history, acknowledge alerts and mark them as resolved. |

## Software architecture

```mermaid
flowchart TB
    User["Web browser"]
    subgraph Compose["Docker Compose — private service network"]
        UI["Frontend<br/>Next.js · :3000"]
        GW["API Gateway<br/>Spring Cloud Gateway · :8080"]
        M["Meter Service<br/>Spring Boot · :8081"]
        F["Energy Forecast Service<br/>Spring Boot · :8082"]
        T["Threshold Service<br/>Spring Boot · :8083"]
        AI["AI Inference<br/>FastAPI · :8000"]
        Art["Validated local model artifacts"]
        subgraph PG["PostgreSQL 17 · one instance"]
            MDB[("meter_db")]
            FDB[("forecast_db")]
            TDB[("threshold_db")]
        end
        UI -->|REST / JSON| GW
        GW -->|/meters| M
        GW -->|/forecasts| F
        GW -->|/alerts| T
        F -->|Hourly observations| M
        F -->|Model catalog and inference| AI
        T -->|Archived forecast| F
        T -->|Meter validation| M
        M --> MDB
        F --> FDB
        T --> TDB
        Art -. Read-only mount .-> AI
    end
    User -->|HTTP :3000| UI
    classDef frontend fill:#E0F2F1,stroke:#157C80,color:#13464B
    classDef service fill:#E9F1FA,stroke:#4276A6,color:#123852
    classDef inference fill:#F0EBFA,stroke:#8062AA,color:#493771
    class UI,GW frontend
    class M,F,T service
    class AI,Art inference
```

The web interface communicates with the API Gateway, which routes requests to the three Spring Boot business services. The forecast service retrieves observations from Meter Service and delegates inference to the Python service. Threshold Service reads a stored forecast before evaluating active rules.

Each business service owns its logical PostgreSQL database. The databases share one PostgreSQL container in the local deployment; cross-service access goes through APIs rather than direct cross-database queries. Model artifacts are mounted separately and read-only when scientific inference is enabled.

## Technical stack

| Layer | Technologies |
| --- | --- |
| Web application | Next.js 16.5.3, React 19.3.1, TypeScript 5.8.3 |
| Backend | Java 21, Spring Boot 4.0.11, Maven |
| API routing | Spring Cloud Gateway, Spring Cloud 2025.1.6 |
| Model inference | Python 3.11, FastAPI, Uvicorn, PyTorch CPU and LightGBM (optional scientific image) |
| Persistence | PostgreSQL 17, Flyway, Spring Data / JDBC |
| Testing | JUnit, Testcontainers, pytest, JaCoCo |
| DevOps | Docker Compose, Jenkins, SonarQube |

## Project structure

```text
EnergyTwin-Smart/
├── api-gateway/              # Public API routing
├── meter-service/            # Meter registry and hourly observations
├── energy-forecast-service/  # Forecast orchestration, archive and evaluation
├── threshold-service/        # Threshold rules and alert lifecycle
├── ai-inference/             # Python inference and isolated research functions
├── frontend/                 # Next.js dashboard, meters, forecasts and alerts
├── infrastructure/           # Dockerfiles, PostgreSQL and SonarQube configuration
│   ├── models/               # Optional scientific inference configuration
│   ├── postgres/
│   └── sonarqube/
├── scripts/models/           # Local model staging and verification
├── docs/                     # Setup, contracts and CI documentation
├── compose.yml               # Application stack
├── Jenkinsfile              # CI pipeline
├── pom.xml                  # Maven multi-module configuration
└── LICENSE
```

## Getting started

### Prerequisites

- Git
- Docker Desktop or Docker Engine with Docker Compose v2
- Sufficient disk space for the container images

Java 21, Maven 3.9+, Python 3.11 and Node.js/npm are additionally required when running the development tools and tests directly on the host.

### 1. Clone and configure

```bash
git clone https://github.com/SaraHarib/EnergyTwin-Smart.git
cd EnergyTwin-Smart
```

Create a local environment file from the template if one does not already exist.

```powershell
# Windows PowerShell
Copy-Item .env.example .env
```

```bash
# Linux / macOS
cp .env.example .env
```

Edit the local `.env` and replace the example PostgreSQL password with a strong password. The example environment defines the following settings:

| Variable | Purpose |
| --- | --- |
| `POSTGRES_USER` | PostgreSQL username |
| `POSTGRES_PASSWORD` | Local database password |
| `GATEWAY_PORT` | Host API Gateway port (8090 in the example) |
| `FRONTEND_PORT` | Host frontend port (3000 in the example) |

Never commit `.env`, credentials, private meter data or model checkpoints. If a PostgreSQL volume already exists, keep the credentials associated with that volume.

### 2. Build and start the application

```bash
docker compose --env-file .env up -d --build
docker compose --env-file .env ps
```

Seven application containers are started: PostgreSQL, API Gateway, Meter Service, Energy Forecast Service, Threshold Service, AI Inference and the frontend. Wait until PostgreSQL is healthy and the Java services have finished starting.

| Component | Local address |
| --- | --- |
| Web application | [localhost:3000](http://localhost:3000) |
| API Gateway | [localhost:8090](http://localhost:8090) |
| Gateway health | [localhost:8090/actuator/health](http://localhost:8090/actuator/health) |
| Forecast model catalog | [localhost:8090/api/v1/forecasts/models](http://localhost:8090/api/v1/forecasts/models) |

These addresses assume the ports from `.env.example`. The internal service ports are not published by the base Compose file.

### 3. Enable scientific inference (optional)

The default FastAPI image exposes a persistence baseline. Public forecast submission is disabled unless the scientific execution profile is enabled **and** both recurrent model slots pass validation.

| Model ID | Model | Requirements |
| --- | --- | --- |
| `persistence-v1` | Last observed value | One preceding hourly value; baseline available internally |
| `lstm-v4` | Household LSTM | Accepted model checkpoint, preprocessing and reference checks |
| `attention-lstm-v4` | Household LSTM with attention | Accepted model checkpoint, preprocessing and reference checks |
| `global-lightgbm-v5` | Normalized global LightGBM regression | Validated model artifact; 1,800 initial Train hours and 72 preceding observed hours |

Prepare the private artifacts using the [model staging scripts](scripts/models/) and the [LSTM runtime guide](docs/contracts/forecast/lstm-runtime.md). The checkpoint files are not distributed with this repository.

Once the validated model directory exists, provide its **absolute local path**. For example, in PowerShell:

```powershell
$env:ENERGYTWIN_MODELS_HOST_DIR = "$HOME\EnergyTwin_Models"
docker compose --env-file .env -f compose.yml -f infrastructure/models/compose.models.yml up -d --build
Invoke-RestMethod http://localhost:8090/api/v1/forecasts/models
```

On Linux/macOS, set the same variable using `export ENERGYTWIN_MODELS_HOST_DIR=/absolute/path/to/models`, then run the Compose command above.

This configuration builds the CPU inference image, mounts the model directory at `/models` in read-only mode and enables the forecast execution gate. A model must be reported available and the relevant measurements must exist before requesting a prediction. Missing or invalid artifacts and incomplete histories are rejected rather than replaced with invented results.

### 4. Restart, inspect or stop

```bash
# Restart existing containers
docker compose --env-file .env start

# Inspect service logs
docker compose --env-file .env logs --tail=100 energy-forecast-service ai-inference

# Stop while retaining database data
docker compose --env-file .env stop
```

Use the same Compose files when updating or recreating the scientific deployment. Avoid `docker compose down -v`, which deletes the persisted database volumes.

## Usage

After starting the application, open [http://localhost:3000](http://localhost:3000).

| Screen | Workflow |
| --- | --- |
| Dashboard | Inspect energy indicators and recent archived activity. |
| [Meters](http://localhost:3000/meters) | Register a meter, select it and preview/confirm a CSV import. |
| [AI Forecasts](http://localhost:3000/forecasts) | Choose a meter, a validated model and an eligible UTC target hour; review history and comparisons. |
| [Alerts & thresholds](http://localhost:3000/alerts) | Define a threshold rule, evaluate a stored forecast and follow its alert lifecycle. |

Hourly CSV imports use UTF-8 and the following column names (illustrative row):

```csv
interval_start_utc,consumption_kwh,source_name
2009-12-01T13:00:00Z,0.665,example
```

For a forecast demonstration, import the original hourly measurements covering the model's required history. Use historical targets on UTC hour boundaries; the current forecast API rejects targets in the future. Once the actual measurement is available, the evaluation scheduler can associate it with the archived prediction. Model comparisons use only matched observations.

The alert evaluation compares a stored predicted kWh value with active threshold rules, preserving the model version and threshold snapshot in the alert record. Alerts progress from **OPEN** to **ACKNOWLEDGED** to **RESOLVED**.

## REST API

The public API is accessed through the Gateway at `http://localhost:8090`.

| Method | Endpoint | Description |
| --- | --- | --- |
| GET / POST | `/api/v1/meters` | List / register meters |
| GET / POST | `/api/v1/meters/{id}/observations` | Read / add observations |
| GET | `/api/v1/forecasts/models` | Model catalog and availability |
| GET / POST | `/api/v1/forecasts` | List / request forecasts |
| GET | `/api/v1/forecasts/{id}` | Archived forecast detail |
| GET | `/api/v1/forecasts/compare` | Matched LSTM model comparison |
| GET / POST | `/api/v1/alerts/rules` | List / create threshold rules |
| PUT | `/api/v1/alerts/rules/{id}` | Update a rule |
| PATCH | `/api/v1/alerts/rules/{id}/activation` | Activate or deactivate a rule |
| POST | `/api/v1/alerts/evaluate` | Evaluate an archived forecast |
| GET | `/api/v1/alerts` | List alerts |
| GET | `/api/v1/alerts/{id}` | Alert details and event history |
| POST | `/api/v1/alerts/{id}/acknowledge` | Acknowledge an alert |
| POST | `/api/v1/alerts/{id}/resolve` | Resolve an acknowledged alert |

The internal FastAPI service exposes `GET /health`, `GET /v1/models` and `POST /v1/forecast`. Refer to the [forecast archive contract](docs/contracts/forecast/archive.md) and [alert contract](docs/contracts/alerts/README.md) for request schemas and error behavior.

## Testing and CI/CD

The `Jenkinsfile` defines a Windows-agent pipeline for source checkout, Java build and tests, FastAPI tests, frontend build, npm dependency audit, optional SonarQube analysis and the Quality Gate. Deployment is disabled by default.

```mermaid
flowchart LR
    A["GitHub checkout"] --> B["Maven verify"]
    B --> C["FastAPI pytest"]
    C --> D["Next.js build & audit"]
    D --> E["SonarQube analysis"]
    E --> F["Quality Gate"]
```

Run the checks independently from the project root:

```powershell
mvn -B -ntp clean verify

Push-Location ai-inference
python -m pip install -r requirements-dev.txt
python -m pytest -q
Pop-Location

Push-Location frontend
npm ci
npm run build
npm audit --audit-level=high
Pop-Location
```

Keep Docker running for PostgreSQL integration tests using Testcontainers. JaCoCo is configured in the parent Maven POM. Consult the actual build and scanner report for current test and coverage results.

The local CI environment uses Jenkins at [localhost:8181](http://localhost:8181) and an isolated SonarQube Compose project at [localhost:9999](http://localhost:9999). Configuration, credentials, the webhook and branch selection are described in the [Jenkins CI/CD setup guide](docs/JENKINS_SETUP.md).

## Research scope and limitations

- The application implements the point-forecasting and threshold-monitoring workflow. The research functions for adaptive conformal calibration and cost-sensitive peak decisions remain separate from the active REST workflow. The global LightGBM regression model is not the binary peak classifier.
- Scientific model training, original datasets and private checkpoints are external to the repository. Available models and reproduced results depend on the accepted artifacts and valid historical observations supplied by the user.
- Empty measurements, forecasts and comparisons are displayed as empty states; they are not filled with simulated results.
- The local deployment is an academic prototype. Authentication, production authorization, high availability and internet-facing deployment hardening are outside its current scope.

## Documentation and contributions

- [Local setup](docs/SETUP.md)
- [Forecast model availability](docs/contracts/forecast/models.md)
- [Forecast archive and evaluation](docs/contracts/forecast/archive.md)
- [Scientific inference setup](docs/contracts/forecast/lstm-runtime.md)
- [Threshold rules guide](threshold-service/RULES_GUIDE.md)
- [Scientific risk module](docs/contracts/alerts/risk-module.md)
- [Jenkins CI/CD setup](docs/JENKINS_SETUP.md)

The older setup and foundation documentation records Sprint 0 validation; the application source and service contracts describe the implemented runtime. Contributions should be submitted through a feature branch and reviewed pull request.

## Contributors and contact

**École Marocaine des Sciences de l'Ingénieur (EMSI), Morocco**

| Contributor | Main contribution |
| --- | --- |
| [Sara Harib](https://github.com/SaraHarib) | Meter Service, integration and application interface |
| [Houda El Amrani](https://github.com/houdaelamrani) | Energy Forecast Service and model integration |
| Othmane Alami Merrouni | Threshold Service and scientific decision functions |

Contact: [saraharib12@gmail.com](mailto:saraharib12@gmail.com)

## License

EnergyTwin Smart is distributed under the [MIT License](LICENSE).


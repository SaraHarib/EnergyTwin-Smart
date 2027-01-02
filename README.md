<div align="center">

# EnergyTwin Smart

**Residential electricity monitoring, intelligent hourly forecasting and consumption alerts**

A microservices-based platform connecting Deep Learning, energy monitoring and accessible web and mobile applications.

![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![Python](https://img.shields.io/badge/Python-3.11-3776AB?style=flat-square&logo=python&logoColor=white)
![PyTorch](https://img.shields.io/badge/PyTorch-EE4C2C?style=flat-square&logo=pytorch&logoColor=white)
![Flutter](https://img.shields.io/badge/Flutter-02569B?style=flat-square&logo=flutter&logoColor=white)
![Next.js](https://img.shields.io/badge/Next.js-000000?style=flat-square&logo=nextdotjs&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white)
[![MIT License](https://img.shields.io/badge/License-MIT-0F766E?style=flat-square)](LICENSE)

[![Watch the demonstration](https://img.shields.io/badge/WATCH%20THE%20DEMO-GOOGLE%20DRIVE-0F766E?style=for-the-badge&logo=googledrive&logoColor=white)](https://drive.google.com/file/d/1Aw-eh6iGD9hxHi3xqJ3UY0ISQxoxBg1i/view?usp=sharing)

[Overview](#overview) · [Features](#features) · [Architecture](#architecture) · [Getting started](#getting-started) · [Results](#validation-and-results) · [Contributors](#contributors)

</div>

---

## Overview

EnergyTwin Smart is an academic engineering project developed at **EMSI Marrakech**, combining Deep Learning and JEE microservices. It helps households understand their electricity consumption in kWh, anticipate hourly usage and identify estimated consumption exceeding a configured limit.

The application hides the complexity of model selection from non-specialist users: they request an estimate and receive a single retained prediction, while technical model runs remain traceable in the backend.

## Demonstration

[**Watch the complete demonstration video**](https://drive.google.com/file/d/1Aw-eh6iGD9hxHi3xqJ3UY0ISQxoxBg1i/view?usp=sharing)

The recorded demo uses a synthetic residential meter, **DEMO Maison Marrakech**, to illustrate monitoring, automatic forecasting, forecast history and threshold-based alerts.

### Mobile application

<p align="center">
  <img src="docs/assets/mobile-home.webp" alt="Home and measured consumption summary" height="400">
  <img src="docs/assets/mobile-consumption.webp" alt="Hourly consumption chart" height="400">
  <img src="docs/assets/mobile-estimate.webp" alt="Automatically selected consumption estimate" height="400">
  <img src="docs/assets/mobile-alert.webp" alt="Threshold-based consumption alert" height="400">
</p>

## Features

| Capability | Description |
| --- | --- |
| Energy monitoring | Meter management, hourly measurements, CSV import with validation and consumption charts. |
| Intelligent forecasting | Estimates for the current or a past hour using causal historical data and automatic model selection. |
| Forecast history | Displays the retained result per completed request, rather than both model candidates. |
| Threshold alerts | Configurable kWh limits, explicit evaluation of stored forecasts, acknowledgement and resolution. |
| Web application | Next.js dashboard for measurements, predictions and alerts. |
| Mobile application | French-language Flutter interface with consumption charts, estimates and alerts. |
| Network resilience | Local pending-request journal, idempotent submission, polling and recovery following network interruption. |
| Engineering quality | Parallel CI builds and tests, static analysis, Docker Compose and versioned database migrations. |

## Architecture

![EnergyTwin Smart microservices architecture with RabbitMQ producer, consumer and FastAPI inference](docs/assets/architecture-rabbitmq.webp)

The Docker Compose deployment contains eight containers when the model and messaging overlays are enabled. Flutter runs separately on a device, emulator or Windows desktop. The business services own separate logical PostgreSQL databases; the gateway exposes REST interfaces and RabbitMQ transports asynchronous forecast work.

| Component | Responsibility |
| --- | --- |
| API Gateway | Central client-facing REST entry point. |
| Meter Service | Meter registration, historical observations and CSV ingestion. |
| Forecast Service | Forecast requests, candidate runs, automatic selection, transactional outbox and worker. |
| Threshold Service | Threshold rules, alert evaluation and alert lifecycle. |
| FastAPI | Model registry, input validation and inference. |
| PostgreSQL | Persistent data in three service-owned logical databases. |
| RabbitMQ | Asynchronous request delivery and retry support. |
| Next.js / Flutter | Web and mobile user interfaces. |

### Forecast request lifecycle

```mermaid
flowchart LR
    A["Web or mobile client"] -->|Request + idempotency key| B["Forecast API"]
    B --> C["Request + transactional outbox"]
    C --> D["RabbitMQ"]
    D --> E["Forecast worker"]
    E --> F["48 prior hourly readings"]
    F --> G["LSTM and Attention LSTM"]
    G --> H["Historical RMSE selection / fallback"]
    H --> I["Retained forecast"]
    I --> J["User history"]
    I --> K["Explicit threshold evaluation"]
    K --> L["Alert if rule matches"]
```

The accepted request is persisted before broker delivery. The client polls its status. Retries use the original idempotency key; if neither candidate produces a valid result, failure is reported instead of returning a fabricated estimate.

## Technology stack

| Layer | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot, Spring Cloud Gateway, Spring Data JPA, Flyway |
| Machine learning | Python 3.11, FastAPI, PyTorch, LSTM, Attention LSTM, LightGBM |
| Frontend | Next.js, React, TypeScript |
| Mobile | Flutter, Dart |
| Data and messaging | PostgreSQL 17, RabbitMQ 4 |
| Infrastructure | Docker, Docker Compose |
| Quality and CI | Jenkins, Maven, JUnit, JaCoCo, Pytest, Flutter tests, SonarQube |

## Machine learning

The inference catalog includes a persistence baseline, two recurrent models and a separately configured global regression model.

| Model | Historical input | Role |
| --- | --- | --- |
| Persistence | Latest prior value | Baseline |
| LSTM (`lstm-v4`) | 48 consecutive hourly readings | Automatic selection candidate |
| Attention LSTM (`attention-lstm-v4`) | 48 consecutive hourly readings | Automatic selection candidate |
| Global LightGBM (`global-lightgbm-v5`) | 1,872 hours | Separate inference contract, outside recurrent AUTO selection |

In automatic mode, the system compares the two compatible candidates on at least 30 comparable paired historical cases, choosing the lower RMSE (MAE breaks ties). With insufficient historical feedback, plain LSTM is the deterministic default. If only one candidate succeeds, the valid result can be retained.

The user-facing estimate is **not** a guarantee of actual future consumption. The offline scientific evaluation and the deployed threshold rules serve different purposes.

## Repository structure

```text
EnergyTwin-Smart/
├── api-gateway/                 # Spring Cloud Gateway
├── meter-service/               # Meters and observations
├── energy-forecast-service/      # Forecast orchestration and selection
├── threshold-service/           # Thresholds and alerts
├── ai-inference/                # FastAPI inference
├── frontend/                    # Next.js web client
├── mobile/                      # Flutter application
├── infrastructure/
│   ├── messaging/               # RabbitMQ overlay
│   └── models/                  # Local model overlay
├── scripts/models/              # Model staging tools
├── docs/                        # Documentation and screenshots
├── compose.yml                  # Base local deployment
├── Jenkinsfile                  # CI pipeline
└── pom.xml                      # Maven parent
```

## Getting started

### Prerequisites

- Git and Docker with the Docker Compose plugin.
- Compatible validated local model artifacts for learned inference; they are not distributed in this repository.
- For development or testing outside containers: Java 21, Maven, Python 3.11 and Node.js.
- For mobile development: Flutter SDK (3.38.1 was used in the validated environment), Android SDK and an emulator or device.

### 1. Clone the project

```bash
git clone https://github.com/SaraHarib/EnergyTwin-Smart.git
cd EnergyTwin-Smart
```

### 2. Configure the environment

Copy `.env.example` to `.env`:

```powershell
Copy-Item .env.example .env
```

On Linux/macOS, use `cp .env.example .env`.

Edit the local file and set your own strong passwords and absolute path to validated model artifacts. For example:

```dotenv
POSTGRES_USER=energytwin
POSTGRES_PASSWORD=replace_with_a_strong_local_password
GATEWAY_PORT=8090
FRONTEND_PORT=3000
RABBITMQ_PASSWORD=replace_with_another_strong_local_password
ENERGYTWIN_MODELS_HOST_DIR=C:/path/to/validated/models
```

Replace the example values before starting. Do not commit credentials or learned model artifacts. The [model staging tools](scripts/models/) validate compatible local checkpoints; inspect their `--help` and prerequisites before use. The model directory must contain the accepted inference artifacts and preprocessing metadata, not arbitrary model files.

### 3. Start the full local stack

With PowerShell:

```powershell
$stack = @(
    "--env-file", ".env",
    "-f", "compose.yml",
    "-f", "infrastructure/models/compose.models.yml",
    "-f", "infrastructure/messaging/compose.rabbitmq.yml"
)
docker compose @stack config --quiet
docker compose @stack up -d --build
docker compose @stack ps
```

Linux/macOS equivalent:

```bash
docker compose --env-file .env -f compose.yml -f infrastructure/models/compose.models.yml -f infrastructure/messaging/compose.rabbitmq.yml up -d --build
```

The base Compose file can be used for infrastructure development without model artifacts, but the model and messaging overlays are required for the full learned asynchronous workflow demonstrated here.

### 4. Access and verify the services

| Service | Local URL |
| --- | --- |
| Web application | [http://localhost:3000](http://localhost:3000) |
| API Gateway health | [http://localhost:8090/actuator/health](http://localhost:8090/actuator/health) |
| Meter API | [http://localhost:8090/api/v1/meters](http://localhost:8090/api/v1/meters) |
| Model catalog | [http://localhost:8090/api/v1/forecasts/models](http://localhost:8090/api/v1/forecasts/models) |
| RabbitMQ management | [http://localhost:15672](http://localhost:15672) |

The ports depend on your `.env` configuration. The recorded deployment used a custom frontend port. Verify model readiness before requesting an estimate.

```powershell
Invoke-RestMethod http://localhost:8090/actuator/health
Invoke-RestMethod http://localhost:8090/api/v1/forecasts/models
docker compose @stack logs --tail=100 energy-forecast-service ai-inference
```

This is a local development deployment. Keep the services bound to the local machine; release mobile builds require an appropriately secured HTTPS gateway.

### 5. Run the mobile application

Start the backend and open an Android emulator, then:

```powershell
cd mobile
flutter pub get
flutter devices
flutter run -d emulator-5554 --dart-define=GATEWAY_URL=http://10.0.2.2:8090
```

Replace the device ID with the one returned by `flutter devices`. The emulator host alias `10.0.2.2` and local HTTP are for debug development. For Windows desktop:

```powershell
flutter run -d windows --dart-define=GATEWAY_URL=http://localhost:8090
```

See the [mobile setup guide](mobile/README.md) for more details.

### 6. Reproduce the functional demo

1. Register a demo meter from the web interface.
2. Import at least 48 consecutive hourly observations strictly preceding the requested target hour (96 were used in the demo). The CSV format is:

   ```csv
   interval_start_utc,consumption_kwh,source_name
   2026-12-30T00:00:00Z,0.2400,DEMO_SYNTHETIC
   2026-12-30T01:00:00Z,0.2100,DEMO_SYNTHETIC
   ```

   This snippet illustrates the format only. Use a complete consecutive window ending immediately before your chosen target hour.

3. Open the mobile application, select the meter and inspect the measured consumption.
4. Request an estimate and wait for the completed result.
5. Open **Mes estimations** to view the retained prediction.
6. Configure a limit and explicitly evaluate the stored forecast through the alert workflow; open **Alertes** to see the matching alert.

To stop the local stack while preserving its persisted data (from the repository root):

```powershell
docker compose @stack stop
```

## API overview

All routes below are relative to the gateway's `/api/v1` prefix.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/meters` | Register a meter |
| GET | `/meters/{id}/observations` | Retrieve hourly readings |
| POST | `/meters/{id}/observations/import?dryRun=false` | Import CSV (multipart file; use true to validate only) |
| GET | `/forecasts/models` | List inference models |
| POST | `/forecasts/requests` | Submit asynchronous forecast; include `Idempotency-Key` |
| GET | `/forecasts/requests/{id}` | Poll request status and retained result |
| GET | `/forecasts/requests?meter_id=...` | Retrieve selected forecast history |
| GET | `/forecasts/compare` | Inspect technical model comparison |
| POST | `/alerts/rules` | Configure a threshold rule |
| POST | `/alerts/evaluate` | Evaluate a stored prediction |
| POST | `/alerts/{id}/acknowledge` | Acknowledge an alert |
| POST | `/alerts/{id}/resolve` | Resolve an alert |

## Validation and results

### CI pipeline

The Jenkins pipeline executes backend modules, FastAPI, Next.js and Flutter in parallel, followed by SonarQube analysis and the Quality Gate. Deployment is an optional stage, not a requirement for CI validation.

![Successful Jenkins pipeline on the merged main revision](docs/assets/jenkins-main.webp)

| Test suite | Passing tests |
| --- | ---: |
| Meter Service | 27 |
| Forecast Service | 49 |
| Threshold Service | 23 |
| API Gateway | 1 |
| FastAPI | 23 |
| Flutter | 10 |
| **Total** | **133** |

The merged main revision [`909e70c`](https://github.com/SaraHarib/EnergyTwin-Smart/commit/909e70cd826189f3b1de3a9854d799c5f47ecd53) was validated with the Next.js production build, automated test suites and a passed local Quality Gate. Docker deployment was not enabled in that CI run.

### Code quality

![SonarQube Quality Gate on the integration branch](docs/assets/sonar-develop.webp)

| Metric | Integration-branch analysis |
| --- | ---: |
| Quality Gate | **Passed** |
| New-code coverage (analyzed scope) | **84.7%** |
| New-code duplication | **0.0%** |
| New issues | **0** |
| Security hotspots | **0** |

These are recorded validation snapshots, not live badges or a guarantee of production security. Coverage applies to the scope analyzed by the local SonarQube instance.

### Demonstration results

| Functional check | Observed result |
| --- | --- |
| Synthetic readings imported | **96/96** |
| Automatically retained estimate | **0.250776 kWh** |
| Configured demo threshold | **0.20 kWh** |
| Threshold evaluation | **Alert displayed** |

The synthetic demo confirms the functional flow, not real-world prediction accuracy. Numerical forecasting performance is assessed separately using historical datasets.

### Offline forecasting benchmark

The companion study reports the following macro RMSE (kWh) across four retrospective expanding-prefix folds on the UCI datasets:

| Model | Appliances RMSE (kWh) | Household RMSE (kWh) |
| --- | ---: | ---: |
| Persistence | 0.4327 | 0.6705 |
| LightGBM | 0.3636 | **0.5320** |
| LSTM | **0.3548** | 0.5384 |
| Attention LSTM | 0.3568 | 0.5454 |

Lower RMSE is better. All learned families improve on persistence in these experiments; attention does not provide a consistent advantage. These are offline benchmark results, not measurements from the synthetic mobile demonstration or guarantees for new households.

## Scientific work

The software is accompanied by two academic manuscripts:

- *EnergyTwin Smart: Hour-Ahead Load Forecasting, Adaptive Calibration, and Cost-Sensitive Peak Alerts* — experimental evaluation of forecasting models and peak-alert policies.
- *EnergyTwin Smart: A Containerized Microservices Platform for Residential Electricity Forecasting and Threshold-Based Alerts* — software design, integration and validation.

The offline study uses historical electricity datasets and time-aware evaluation protocols. It separates forecasting accuracy and calibration from operational threshold decisions. The manuscripts are academic companion work, not a claim of publication or peer review.

## Documentation

- [Mobile application guide](mobile/README.md)
- [Model staging scripts](scripts/models/)
- [Docker Compose configuration](compose.yml)
- [Jenkins pipeline](Jenkinsfile)
- [Additional project documentation](docs/)

Earlier setup and API notes in `docs/` were written during the initial project phases; use this README and the current source configuration for the final deployment.

## Contributors

| Contributor | Main contributions |
| --- | --- |
| **Sara Harib** | Meter service, integration, asynchronous forecast orchestration, CI/CD, web interface and quality validation |
| **Houda El Amrani** | Forecast service and model integration |
| **Othmane Alami Merrouni** | Threshold service, Flutter application and mobile network resilience |

**EMSI Marrakech — Engineering project, Deep Learning & JEE Microservices**

## Support

For installation questions, bugs or suggestions, open an [issue on GitHub](https://github.com/SaraHarib/EnergyTwin-Smart/issues).

## License

Distributed under the [MIT License](LICENSE).


# EnergyTwin Smart â€” Microservices

Java 21 Â· Spring Boot 4.0.11 Â· Spring Cloud 2025.1.6 Â· FastAPI Â· PostgreSQL Â· Next.js Â· Docker Compose Â· Jenkins/SonarQube.

**Sprint 0 technical skeleton â€” NOT a completed application.**

| Module | Owner | Scope now |
|---|---|---|
| meter-service | Sara | Spring service, DB configuration, health, placeholder API |
| energy-forecast-service | Houda | Spring service, DB configuration, no fake ML output |
| threshold-service | Othmane | Spring service, DB configuration, placeholder API |
| api-gateway | Sara | Routes three business services |
| ai-inference | Houda/Othmane | Real Persistence baseline; other models unavailable until artifact audit |
| frontend | Team | Next.js landing page |

See [setup instructions](docs/SETUP.md), [API contracts](docs/API_CONTRACTS.md), [Jenkins TP32](docs/JENKINS_SETUP.md) and [Codex working rules](AGENTS.md).

Copy `.env.example` to `.env`, set a strong local PostgreSQL password, then run `docker compose --env-file .env up -d --build`. Test http://localhost:8090/actuator/health and http://localhost:3000.

The scientific notebook is a research record and does not itself install validated ML inference models. Spring endpoints are scaffolds for the team's separate development.

**Not yet tested on the team's local environment.** Review Maven/npm/Python builds and Compose startup before merging into develop.


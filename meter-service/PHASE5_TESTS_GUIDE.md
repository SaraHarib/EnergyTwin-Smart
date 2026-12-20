# Meter Service — Phase 5: integrated PostgreSQL and HTTP-negative tests

## Goal and limits

The existing 12 Java unit tests and the CSV smoke workflow have passed locally. This patch adds six integration tests using **an isolated, disposable PostgreSQL 17 Testcontainer** with Flyway and Spring Boot 4; it never connects to the existing Compose `meter_db` and does not edit V1/V2 migrations.

The tests cover: Flyway schema creation; real JDBC persistence; HTTP validation and statuses 400/404/409; dry-run without writes; CSV confirm / invalid rows / idempotence; invalid header, UTF-8, >1000 rows; PostgreSQL unique meter/hour constraint.

Important: These are data-integrity and input-validation tests, **not authentication or authorization**. This service still has no authenticated users or access policies; do not expose the API publicly. Input-size and concurrency protection should be reviewed again before production. The tests do not simulate concurrent imports under load.

## Dependencies (test scope only)

- `spring-boot-starter-webmvc-test` for `MockMvc` on Spring Boot 4.
- `org.testcontainers:testcontainers-postgresql` and `testcontainers-junit-jupiter` (versions managed by Spring Boot 4). PostgreSQL is launched in a separate ephemeral Docker container.

## Validation on Windows PowerShell

```powershell
cd C:\EnergyTwinMicro\EnergyTwin-Smart
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:Path = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:Path
docker info --format '{{.ServerVersion}}'
mvn -B -ntp -pl meter-service -am clean verify
```

Expected: all 12 existing tests and 6 new integration tests pass. First run may download the PostgreSQL image and Maven test dependencies. Do NOT run `docker compose down -v`.

If Maven fails, share the first `Caused by:` in the logs (not just the last line). Container runtime must be accessible from local Maven / Jenkins. Do not commit the patch until green.

## Safe HTTP negative checks against the running local Gateway

The optional `TEST_PHASE5_HTTP_NEGATIVE.ps1` checks HTTP 400 and 404 without creating test data. It does not require changing PostgreSQL content, but assumes the Gateway is already running.

```powershell
& "$env:TEMP\EnergyTwinMeterPhase5\TEST_PHASE5_HTTP_NEGATIVE.ps1"
```

## Git/CI scope

Commit only changed `meter-service/pom.xml`, added `meter-service/src/test/java/ma/energytwin/meter/MeterIntegrationTest.java`, and this guide. Keep `infrastructure/webhook/` untracked. If Jenkins still follows `feature/sprint0-foundation`, a push on `feature/sara-meter` will not trigger its job until the branch configuration is changed.

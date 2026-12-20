# Threshold rules

`POST /api/v1/alerts/rules` creates a rule after `GET /api/v1/meters/{meterId}` confirms the internal UUID. Body: `meter_id` (UUID), `threshold_kwh` (nonnegative decimal, up to 8 integer and 6 fractional digits), `comparison` (`GT` or `GTE`). The response is 201 with `Location` and the rule view.

`GET /api/v1/alerts/rules/{id}` returns one rule. `GET /api/v1/alerts/rules?meter_id={uuid}&page=0&size=50` lists rules, including inactive rules, as a Spring `Page` sorted by creation time descending. Pages start at zero; size is 1–200.

`PUT /api/v1/alerts/rules/{id}` requires `threshold_kwh`, `comparison`, `active`, and the current `version`. `PATCH /api/v1/alerts/rules/{id}/activation` requires `active` and `version`. Both return the updated rule. A stale version returns 409, invalid values 422, and a missing rule 404. The meter UUID cannot be changed. Historical alert snapshots are unaffected by rule changes.

Threshold connects to Meter using `METER_URL`, default `http://localhost:8081`, with 2-second connection and 3-second read timeouts. A missing meter returns 404, a Meter failure or timeout returns 503, and a mismatched UUID response returns 502. This URL must be supplied to the threshold container by Sara in `compose.yml` for deployed interservice validation.

## Local tests and CI prerequisite

Unit and API tests need no database:

```powershell
mvn -pl threshold-service -am '-Dtest=RuleApiTest,MeterClientTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

The existing PostgreSQL/Flyway test requires an isolated PostgreSQL database and these environment variables:

```powershell
$env:THRESHOLD_TEST_DB_URL='jdbc:postgresql://localhost:5432/threshold_test'
$env:THRESHOLD_TEST_DB_USER='threshold_test'
$env:THRESHOLD_TEST_DB_PASSWORD='<local-test-password>'
mvn -pl threshold-service -am '-Dtest=AlertPersistenceTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

Sara's Meter integration tests use a disposable PostgreSQL 17 Testcontainer. Jenkins currently runs `mvn -B -ntp clean verify` without setting `THRESHOLD_TEST_DB_*`; therefore the Threshold persistence test needs either a disposable PostgreSQL test database with these variables or an agreed Testcontainers migration. Do not point this test at production `threshold_db`.

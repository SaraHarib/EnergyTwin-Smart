# Jenkins CI/CD setup — EnergyTwin Smart (TP32)

## Validated architecture — December 20, 2026

GitHub push → public ngrok tunnel → local HMAC-verifying gateway → Jenkins (`energytwin-ci`) → Java/FastAPI/Next.js checks → SonarQube analysis → Quality Gate.

The complete path was validated by the automatic Jenkins **build #8**, triggered by the push of commit `0059b1d` on `feature/sprint0-foundation`. The build finished **SUCCESS**, with SonarQube analysis successful and **Quality Gate OK**. Deployment was intentionally skipped.

This is a **local development CI setup**, not an always-on or production-hardened CI service. The Windows host, Jenkins, SonarQube, the HMAC gateway, and ngrok must be available for automatic GitHub triggers.

## Current Jenkins job

| Setting | Validated value |
| --- | --- |
| Jenkins URL | `http://localhost:8181` |
| Job | `energytwin-ci` |
| Job type | **Pipeline** with **Pipeline script from SCM** (not Multibranch Pipeline yet) |
| Repository | `https://github.com/SaraHarib/EnergyTwin-Smart.git` |
| Current branch specifier | `*/feature/sprint0-foundation` |
| Pipeline file | `Jenkinsfile` |
| Git credential | `github-energytwin-readonly` (configured in Jenkins) |
| Push trigger | GitHub hook trigger for GITScm polling |
| `ENABLE_SONAR` default | `true` |
| `ENABLE_DEPLOY` default | `false` |

The agent used JDK 21, Maven 3.9+, Python 3.11, Git and Node.js/npm. The `Jenkinsfile` is the authoritative pipeline definition.

## SonarQube

SonarQube is run in an isolated Docker Compose project with a separate PostgreSQL database. Its configuration file is `infrastructure/sonarqube/compose.yml`. Start Docker Desktop first and verify that the existing, local `.env.sonar` file is available:

```powershell
cd C:\EnergyTwinMicro\EnergyTwin-Smart
Test-Path .env.sonar
docker compose --env-file .env.sonar -f infrastructure/sonarqube/compose.yml up -d
docker compose --env-file .env.sonar -f infrastructure/sonarqube/compose.yml ps
(Invoke-RestMethod http://localhost:9999/api/system/status).status
```

The SonarQube status must be `UP` before running an analysis. Do not recreate or overwrite `.env.sonar` with a different database password while retaining the existing PostgreSQL volume.

Jenkins uses the SonarQube server configuration `EnergyTwin-SonarQube` and the Jenkins credential ID `sonarqube-energytwin-v2`. The project key is `energytwin-smart`. Store tokens in Jenkins Credentials, not in Git or command-line arguments.

The SonarQube webhook for Jenkins Quality Gate callbacks is configured as:

```text
http://host.docker.internal:8181/sonarqube-webhook/
```

The trailing slash matters. The Docker-to-Windows address must be allowed in the SonarQube webhook security configuration as narrowly as possible; recheck its resolved IP if Docker networking changes.

## GitHub webhook — local HMAC gateway

The GitHub webhook sends `push` events to an HTTPS ngrok URL ending with `/github-webhook/`. Ngrok forwards to `localhost:8787`, where a local Python gateway checks the GitHub HMAC signature and passes authenticated requests to `http://127.0.0.1:8181/github-webhook/`.

**Do not expose the Jenkins administrator UI or port 8181 directly through ngrok.** Do not publish GitHub webhook secrets or SonarQube tokens.

The gateway file `infrastructure/webhook/secure_gateway.py` exists **locally on the maintainer's machine**, but `infrastructure/webhook/` is currently **untracked and not included in the Sprint 0 PR**. Before adding it to Git, audit the code and every file in that directory for secrets and document any dependencies. A fresh clone will not include this gateway yet.

On the machine where the audited local gateway file already exists, run in a dedicated PowerShell terminal:

```powershell
cd C:\EnergyTwinMicro\EnergyTwin-Smart\infrastructure\webhook
$secure = Read-Host 'GitHub webhook secret' -AsSecureString
$env:JENKINS_WEBHOOK_SECRET = (New-Object System.Net.NetworkCredential('', $secure)).Password
py -3 .\secure_gateway.py
```

In a separate terminal:

```powershell
ngrok http 8787
```

Use the active ngrok HTTPS forwarding URL as the GitHub repository webhook payload URL, followed by `/github-webhook/`. Select JSON content type, `push` events, and the same HMAC secret expected by the gateway. Keep both terminals running. Verify a GitHub delivery succeeds and that the Jenkins log begins with `Started by GitHub push`.

For the current implementation, use the same stored webhook secret configuration already validated locally. Never copy the secret into Markdown, screenshots, source files, or chat.

## Pipeline stages and verified results

1. Check out the GitHub branch and verify CI tools.
2. Run `mvn -B -ntp clean verify`: **four Java foundation tests passed**.
3. Run FastAPI pytest: **two tests passed**.
4. Run Next.js production build and `npm audit --audit-level=high`: **SUCCESS, zero reported vulnerabilities**.
5. Validate SonarQube credentials and run Maven SonarScanner: **ANALYSIS SUCCESSFUL**.
6. Run `waitForQualityGate abortPipeline: true`: **Quality Gate OK**.
7. Skip local Docker Compose deployment while `ENABLE_DEPLOY=false`.

These results are evidenced by the automatic Jenkins build **#8** on December 20, 2026, commit `0059b1d`.

**Limitation:** SonarQube did not import a JaCoCo XML coverage report; test coverage is not yet reported by this pipeline. The analysis currently centers on the Maven Java/XML sources rather than the entire Next.js/FastAPI codebase. Do not describe the build as production-ready or claim unmeasured coverage.

## After the Sprint 0 merge into `develop`

Before expecting automatic CI on `develop` and team branches, update the Jenkins SCM branch configuration. The existing single-branch Pipeline still follows `*/feature/sprint0-foundation`; it does not automatically build all feature branches.

Choose and document a supported strategy (for example, reconfigure the existing job to follow `*/develop` and add separate branch jobs, or intentionally migrate to a Multibranch Pipeline). Confirm GitHub webhook triggering and the Quality Gate on the new configuration. Keep `ENABLE_DEPLOY=false` until deployment controls, roles, credentials and target environments have been reviewed.

Do not replace Jenkins with GitHub Actions for the professor's TP32 workflow, and **never run `docker compose down -v`** on persisted databases.

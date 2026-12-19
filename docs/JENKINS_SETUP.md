# CI/CD according to professor TP32

Jenkins, GitHub webhook, Ngrok, SonarQube and Docker Compose form the primary CI/CD. GitHub Actions is not used.

1. Configure Jenkins Multibranch Pipeline from SCM, with `Jenkinsfile` in repository, installed Git/Pipeline/GitHub Branch Source/SonarQube plugins.
2. Jenkins build agent must have JDK 21, Maven 3.9+, Python 3.11, Node 22, Docker Compose. Use a dedicated account with Docker permissions.
3. Run SonarQube using `SONAR_DB_PASSWORD=<local-secret> docker compose -f infrastructure/sonarqube/compose.yml up -d`; configure Sonar server `EnergyTwin-SonarQube` and credentials in Jenkins (not code).
4. Configure Sonar webhook `http://<reachable-Jenkins-host>/sonarqube-webhook/` for Quality Gate callbacks.
5. With authenticated Jenkins, expose only controlled webhook traffic through Ngrok. Configure GitHub webhook to `https://<ngrok-host>/github-webhook/`; do not expose an unsecured Jenkins administrator interface to the internet.
6. First run with `ENABLE_SONAR=false`, `ENABLE_DEPLOY=false` until prerequisites are verified; then turn Sonar on and confirm Quality Gate, then enable deployment for `develop` or `main` only.
7. Test a commit/push, inspect Jenkins logs, Sonar quality report, Docker health endpoints; redact tokens from screenshots.

This initial pipeline does not yet configure code-coverage thresholds or supply authentication. Do not treat it as production-ready.

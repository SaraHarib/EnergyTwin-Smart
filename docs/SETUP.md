# Local setup â€” Sprint 0

Requirements: Git, JDK 21, Maven 3.9+, Docker Desktop + Compose, Node.js 22, Python 3.11.

1. Checkout `feature/sprint0-foundation` (or `develop` after PR merge).
2. `Copy-Item .env.example .env` on Windows PowerShell, then replace password with a strong local value. Never commit `.env`.
3. `mvn -B -ntp clean verify`
4. `cd ai-inference`; `python -m pip install -r requirements-dev.txt`; `python -m pytest -q`; go back to root.
5. `cd frontend`; `npm install`; `npm run build`; go back to root.
6. `docker compose --env-file .env up -d --build`.
7. Verify `docker compose ps`, http://localhost:8090/actuator/health and http://localhost:3000. Gateway REST lists should return FOUNDATION_ONLY.
8. Stop using `docker compose stop` so database data is preserved. Never use `docker compose down -v`.

This is an UNVERIFIED scaffold until built and tested on the team's machine. Never expose it publicly: authorization is not yet implemented. Spring modules do NOT yet implement their business CRUD or AI orchestration.

The first model served by FastAPI is the actual deterministic Persistence baseline. Neural/LightGBM checkpoints are not yet integrated. Do not claim scientific reproduction.

Review proposed version pins and create dependency lockfiles before production use.


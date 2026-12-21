# EnergyTwin Smart — Codex instructions

This project belongs to Sara (meter + gateway + foundation), Houda (forecast + FastAPI forecasting) and Othmane (threshold + risk/calibration).

Do NOT retrain or invent model metrics, checkpoints, test observations or alert policies.
Only real Persistence is available in Sprint 0. LSTM/Attention/LightGBM require archived weights, causal preprocessors and golden test vectors.
Keep API contracts updated. Never mix timezones, kW/kWh or reference future target data.
No direct reads of another service's DB. Never commit secrets, real meter identifiers, private data or unapproved model weights.
Jenkins is primary CI/CD (TP32): compile/tests, SonarQube, Quality Gate, Docker Compose.
Do not add GitHub Actions in place of Jenkins. Never run docker compose down -v.
Commit to feature branches, PR to develop. main is the stable presentation branch.

# Frozen Household LSTM inference

This profile runs existing Phase 3 checkpoints on CPU. Training is outside this workflow. The two production slots are `lstm-v4` and `attention-lstm-v4`. Each slot uses a separate accepted Household run directory. Checkpoints and scientific input data stay outside Git.

## Prepare and validate an attempt

From `ai-inference`, run:

```cmd
python -m app.forecast.preparation "PATH_TO_ACCEPTED_ATTEMPT.zip" "PATH_TO_Household_hourly.csv" "PRIVATE_MODEL_DIRECTORY"
```

Preparation verifies the accepted archive's fingerprints, matches every archived evaluation target to the exact source series by both time and value, and selects complete hourly windows without using their forecasting error. The archive provides the expected predictions. `golden.json` contains the matched input windows and UTC target hours.

FastAPI reads `ENERGYTWIN_MODEL_DIR` and loads only the two known model slots. It uses PyTorch with `weights_only=True`, strict layer matching and archived normalization. At least one golden input must reproduce its archived evaluation prediction within absolute and relative tolerance `1e-5`. A missing or inconsistent slot stays unavailable and its forecast requests return `503`. The current version identifies the accepted run and its checkpoint fingerprint.

## Run with Docker Compose

The standard image continues to serve Persistence. For a local scientific demo, tag the working standard image as `energytwin-smart-ai-base:local` before building the CPU image. Use `ai-inference/app/forecast/Dockerfile.cpu` as the `ai-inference` build Dockerfile via the `compose.forecast-models.yml` override. Set `ENERGYTWIN_LOCAL_MODELS` to the private host model directory, then use `docker compose -f compose.yml -f compose.forecast-models.yml up -d --build`. It inherits the already installed FastAPI dependencies and adds PyTorch CPU. Bind the private model directory read-only at `/models` and set `ENERGYTWIN_MODEL_DIR=/models` for `ai-inference`. Enable the Java submission gate with `FORECAST_EXECUTION_ENABLED=true`. Java still keeps submission unavailable until both scientific slots report that their reference checks passed.

The scientific API requires a complete hourly history of the number of values in the model's catalogue `lookback`. Meter supplies these measurements over the exclusive UTC window ending at `forecast_for`. The Java service rejects missing or duplicate hours, calls the selected version, and archives the result in `forecast_db`. The UI shows the submission form once the backend advertises `submission_enabled` for a model. Forecast attempts use a unique request key and repeated requests return the saved entry.

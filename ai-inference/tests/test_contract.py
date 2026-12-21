import pytest
from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)

BASELINE = {
    "model_id": "persistence-v1",
    "forecast_for": "2013-06-01T00:00:00Z",
    "history_kwh": [0.8, 1.1],
}


def test_persistence_is_last_hour():
    response = client.post("/v1/forecast", json=BASELINE)

    assert response.status_code == 200
    assert response.json()["prediction_kwh"] == 1.1


@pytest.mark.parametrize("model_id", ["lstm-v4", "attention-lstm-v4", "global-lightgbm-v5"])
def test_missing_weights_return_service_unavailable(model_id):
    response = client.post("/v1/forecast", json={**BASELINE, "model_id": model_id})

    assert response.status_code == 503
    assert response.json()["detail"]["code"] == "MODEL_NOT_INSTALLED"


def test_explicit_offset_is_normalized_to_utc():
    response = client.post("/v1/forecast", json={**BASELINE, "forecast_for": "2013-06-01T01:00:00+01:00"})

    assert response.status_code == 200
    assert response.json()["forecast_for"] in {"2013-06-01T00:00:00Z", "2013-06-01T00:00:00+00:00"}


@pytest.mark.parametrize("timestamp", ["2013-06-01T00:00:00", 1370044800, "1370044800"])
def test_timestamp_requires_explicit_timezone(timestamp):
    response = client.post("/v1/forecast", json={**BASELINE, "forecast_for": timestamp})

    assert response.status_code == 422


@pytest.mark.parametrize("history", [[], [-0.8], [True], ["0.8"], ["NaN"]])
def test_history_requires_nonnegative_finite_numbers(history):
    response = client.post("/v1/forecast", json={**BASELINE, "history_kwh": history})

    assert response.status_code == 422


@pytest.mark.parametrize("token", ["NaN", "Infinity", "-Infinity"])
def test_nonfinite_json_token_returns_422_without_echoing_history(token):
    response = client.post(
        "/v1/forecast",
        content=(
            '{"model_id":"persistence-v1","forecast_for":"2013-06-01T00:00:00Z",'
            f'"history_kwh":[{token}]}}'
        ),
        headers={"Content-Type": "application/json"},
    )

    assert response.status_code == 422
    assert "input" not in response.json()["detail"][0]


def test_model_directory_without_a_verified_attempt_stays_unavailable(tmp_path, monkeypatch):
    monkeypatch.setenv("ENERGYTWIN_MODEL_DIR", str(tmp_path))

    catalog = client.get("/v1/models").json()
    assert next(row for row in catalog if row["id"] == "attention-lstm-v4")["available"] is False
    response = client.post("/v1/forecast", json={**BASELINE, "model_id": "attention-lstm-v4"})
    assert response.status_code == 503
    assert response.json()["detail"]["code"] == "MODEL_NOT_INSTALLED"

from fastapi.testclient import TestClient
from app.main import app
client=TestClient(app)
def test_persistence_is_last_hour():
    r=client.post("/v1/forecast",json={"model_id":"persistence-v1","forecast_for":"2013-06-01T00:00:00Z","history_kwh":[0.8,1.1]})
    assert r.status_code==200 and r.json()["prediction_kwh"]==1.1
def test_missing_ml_weights_never_fake_prediction():
    r=client.post("/v1/forecast",json={"model_id":"attention-lstm-v4","forecast_for":"2013-06-01T00:00:00Z","history_kwh":[1.1]})
    assert r.status_code==503

from datetime import datetime
from math import isfinite
from typing import Annotated
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
app = FastAPI(title="EnergyTwin AI Inference — Foundation", version="0.1.0")
class ForecastRequest(BaseModel):
    model_id: str = Field(min_length=1)
    forecast_for: datetime
    history_kwh: list[Annotated[float, Field(ge=0, allow_inf_nan=False)]] = Field(min_length=1)
@app.get("/health")
def health():
    return {"status":"UP"}
@app.get("/v1/models")
def models():
    return [{"id":"persistence-v1","available":True},
            {"id":"lstm-v4","available":False},
            {"id":"attention-lstm-v4","available":False},
            {"id":"global-lightgbm-v5","available":False}]
@app.post("/v1/forecast")
def forecast(request: ForecastRequest):
    if request.model_id!="persistence-v1":
        raise HTTPException(status_code=503,detail={"code":"MODEL_NOT_INSTALLED"})
    if not all(isfinite(v) for v in request.history_kwh):
        raise HTTPException(status_code=422,detail="Nonfinite history")
    return {"model_id":request.model_id,"model_version":"1.0.0",
            "forecast_for":request.forecast_for,"prediction_kwh":request.history_kwh[-1]}

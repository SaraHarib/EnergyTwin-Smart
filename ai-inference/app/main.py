from datetime import timezone
from typing import Annotated

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import AwareDatetime, BaseModel, Field, field_validator

from .forecast.registry import FAMILIES, configured_model
from .forecast.global_lightgbm import configured_global

app = FastAPI(title="EnergyTwin AI Inference — Foundation", version="0.1.0")


@app.exception_handler(RequestValidationError)
async def invalid_request(_request: Request, error: RequestValidationError):
    detail = [
        {"type": item["type"], "loc": item["loc"], "msg": item["msg"]}
        for item in error.errors()
    ]
    return JSONResponse(status_code=422, content={"detail": detail})


class ForecastRequest(BaseModel):
    model_id: str = Field(min_length=1)
    forecast_for: AwareDatetime
    history_kwh: list[Annotated[float, Field(ge=0, allow_inf_nan=False, strict=True)]] = Field(min_length=1)
    train_start_utc: AwareDatetime | None = None

    @field_validator("forecast_for", mode="before")
    @classmethod
    def require_iso_8601(cls, value: object) -> object:
        if not isinstance(value, str) or "T" not in value:
            raise ValueError("forecast_for must be an ISO 8601 date-time with a timezone")
        return value


@app.get("/health")
def health():
    return {"status": "UP"}


@app.get("/v1/models")
def models():
    entries = [{"id": "persistence-v1", "available": True, "version": "1.0.0", "lookback": 1}]
    for model_id in FAMILIES:
        model = configured_model(model_id)
        entry = {"id": model_id, "available": model is not None}
        if model:
            entry.update(version=model.version, lookback=model.lookback)
        entries.append(entry)
    global_model = configured_global()
    entries.append({"id": "global-lightgbm-v5", "available": global_model is not None,
                    **({"version": global_model.version, "lookback": 1872} if global_model else {})})
    return entries


@app.post("/v1/forecast")
def forecast(request: ForecastRequest):
    if request.model_id == "persistence-v1":
        version, prediction = "1.0.0", request.history_kwh[-1]
    elif request.model_id == "global-lightgbm-v5":
        model = configured_global()
        if model is None:
            raise HTTPException(status_code=503, detail={"code": "MODEL_NOT_INSTALLED"})
        if request.train_start_utc is None:
            raise HTTPException(status_code=422, detail={"code": "MISSING_TRAIN_REFERENCE"})
        try:
            prediction = model.predict(request.forecast_for, request.history_kwh, request.train_start_utc)
        except ValueError as error:
            raise HTTPException(status_code=422, detail={"code": "INVALID_MODEL_INPUT"}) from error
        version = model.version
    else:
        model = configured_model(request.model_id)
        if model is None:
            raise HTTPException(status_code=503, detail={"code": "MODEL_NOT_INSTALLED"})
        try:
            prediction = model.predict(request.forecast_for, request.history_kwh)
        except ValueError as error:
            raise HTTPException(status_code=422, detail={"code": "INVALID_MODEL_INPUT"}) from error
        except RuntimeError as error:
            raise HTTPException(status_code=503, detail={"code": "INFERENCE_FAILED"}) from error
        version = model.version
    return {
        "model_id": request.model_id,
        "model_version": version,
        "forecast_for": request.forecast_for.astimezone(timezone.utc),
        "prediction_kwh": prediction,
    }

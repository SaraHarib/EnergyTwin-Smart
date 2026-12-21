from __future__ import annotations

import ast
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from functools import lru_cache
from hashlib import sha256
from io import BytesIO
import json
import logging
from math import cos, isclose, isfinite, sin, tau
from os import environ
from pathlib import Path
from pickle import UnpicklingError
import struct
from typing import Any
from zipfile import BadZipFile, ZipFile


FAMILIES = {"lstm-v4": "LSTM", "attention-lstm-v4": "LSTM_Attention"}
CHANNELS = ["energy_kWh", "hour_sin", "hour_cos", "weekday_sin", "weekday_cos", "missing"]
LOG = logging.getLogger(__name__)


@dataclass(frozen=True)
class VerifiedModel:
    version: str
    lookback: int
    preprocessing: dict
    network: Any

    def predict(self, forecast_for: datetime, history_kwh: list[float]) -> float:
        import torch

        matrix = hourly_inputs(forecast_for, history_kwh, self.preprocessing)
        with torch.inference_mode():
            output = self.network(torch.tensor([matrix], dtype=torch.float32)).item()
        physical = output * self.preprocessing["y_scale"] + self.preprocessing["y_mean"]
        if not isfinite(physical):
            raise RuntimeError("Invalid inference output")
        return max(0.0, physical)


def hourly_inputs(forecast_for: datetime, history_kwh: list[float], prep: dict) -> list[list[float]]:
    if forecast_for.tzinfo is None or forecast_for.utcoffset() is None:
        raise ValueError("Forecast target must include its timezone")
    end = forecast_for.astimezone(timezone.utc)
    if end.minute or end.second or end.microsecond:
        raise ValueError("Forecast target must be on a UTC hour boundary")
    if len(history_kwh) != prep["lookback"] or any(
        type(value) not in (int, float) or value < 0 or not isfinite(value) for value in history_kwh
    ):
        raise ValueError("A complete hourly history of the model window is required")

    start = end - timedelta(hours=len(history_kwh))
    matrix = []
    for offset, kwh in enumerate(history_kwh):
        hour = start + timedelta(hours=offset)
        h, weekday = tau * hour.hour / 24, tau * hour.weekday() / 7
        values = (kwh, sin(h), cos(h), sin(weekday), cos(weekday), 0.0)
        matrix.append([(x - mean) / scale for x, mean, scale in zip(values, prep["x_mean"], prep["x_scale"], strict=True)])
    return matrix


def verify_artifact_files(folder: Path) -> dict[str, bytes]:
    accepted = json.loads((folder / "ACCEPTED.json").read_text(encoding="utf-8"))
    result = {}
    for name in ("model.pt", "spec.json", "result.json", "preprocess.json", "predictions.npz"):
        data = (folder / name).read_bytes()
        if sha256(data).hexdigest() != accepted.get(name):
            raise ValueError(f"Invalid archive fingerprint: {name}")
        result[name] = data
    return result


def read_vector(archive: ZipFile, name: str, descriptor: str, format_code: str) -> tuple:
    with archive.open(f"{name}.npy") as stream:
        if stream.read(8) != b"\x93NUMPY\x01\x00":
            raise ValueError("Unexpected evaluation array format")
        length, = struct.unpack("<H", stream.read(2))
        if not 0 < length <= 8192:
            raise ValueError("Unexpected evaluation array header")
        header = ast.literal_eval(stream.read(length).decode("latin-1").strip())
        count, = header["shape"]
        if (header["descr"] != descriptor or header["fortran_order"] is not False
                or type(count) is not int or not 0 < count < 1_000_000):
            raise ValueError("Unexpected evaluation array type or dimensions")
        layout = struct.Struct(f"<{count}{format_code}")
        values = layout.unpack(stream.read(layout.size))
        if stream.read(1):
            raise ValueError("Unexpected trailing array data")
        return values


def load_verified(folder: Path, model_id: str) -> VerifiedModel:
    files = verify_artifact_files(folder)
    spec = json.loads(files["spec.json"])
    report = json.loads(files["result.json"])
    prep = json.loads(files["preprocess.json"])
    family = FAMILIES[model_id]
    checkpoint_digest = sha256(files["model.pt"]).hexdigest()
    lookback = prep["lookback"]
    hp = spec["hp"]

    if (report["row"] != spec or report["synthetic_only"] is not False
            or report["model_sha256"] != checkpoint_digest or report["checkpoint"] != "model.pt"
            or spec["model"] != family or spec["dataset"] != "Household" or spec["campaign"] != "main"
            or lookback not in (12, 24, 48, 72) or spec["window"] != lookback
            or prep["channels"] != CHANNELS or prep["horizon_hours"] != 1):
        raise ValueError("Incompatible model identity or preprocessing")
    if (len(prep["x_mean"]) != len(CHANNELS) or len(prep["x_scale"]) != len(CHANNELS)
            or not all(isfinite(x) for x in (*prep["x_mean"], *prep["x_scale"], prep["y_mean"], prep["y_scale"]))
            or min(prep["x_scale"]) <= 0 or prep["y_scale"] <= 0):
        raise ValueError("Invalid normalization parameters")
    if (hp["window"] != lookback or hp["heads"] != 1 or not 1 <= hp["layers"] <= 8
            or not 1 <= hp["units"] <= 512 or not 0 <= hp["dropout"] < 1):
        raise ValueError("Invalid network parameters")

    # Golden inputs stay separate from the accepted archive. Their targets are
    # matched against the archived evaluation, rather than entered by hand.
    golden = json.loads((folder / "golden.json").read_text(encoding="utf-8"))
    if not isinstance(golden, list) or not golden:
        raise ValueError("At least one verified evaluation window is required")

    import torch

    from .sequence import SequenceModel

    network = SequenceModel(attention=family == "LSTM_Attention", units=hp["units"],
                            layers=hp["layers"], dropout=hp["dropout"])
    weights = torch.load(BytesIO(files["model.pt"]), map_location="cpu", weights_only=True)
    network.load_state_dict(weights, strict=True)
    network.eval()
    model = VerifiedModel(f"{spec['id']}-{checkpoint_digest[:10]}", lookback, prep, network)
    with ZipFile(BytesIO(files["predictions.npz"])) as predictions:
        times = read_vector(predictions, "evaluation_time_ns", "<i8", "q")
        values = read_vector(predictions, "evaluation_pred", "<f8", "d")
    expected = dict(zip(times, values, strict=True))
    if len(expected) != len(times):
        raise ValueError("Duplicate archived evaluation timestamps")
    for entry in golden:
        target = datetime.fromisoformat(entry["forecast_for"])
        prediction = model.predict(target, entry["history_kwh"])
        reference = expected.get(int(target.timestamp()) * 1_000_000_000)
        if reference is None or not isclose(prediction, reference, rel_tol=1e-5, abs_tol=1e-5):
            raise ValueError("Forecast differs from the archived evaluation")
    return model


@lru_cache(maxsize=4)
def _load_configured(directory: str, model_id: str) -> VerifiedModel | None:
    try:
        return load_verified(Path(directory) / model_id, model_id)
    except (OSError, ValueError, TypeError, KeyError, OverflowError, RuntimeError, ImportError,
            UnpicklingError, EOFError, BadZipFile, struct.error, SyntaxError) as error:
        LOG.warning("Model %s remains unavailable: %s", model_id, type(error).__name__)
        return None


def configured_model(model_id: str) -> VerifiedModel | None:
    directory = environ.get("ENERGYTWIN_MODEL_DIR")
    if model_id not in FAMILIES or not directory:
        return None
    return _load_configured(directory, model_id)

"""Validated 200-household normalized L2 LightGBM regression (not V5 peak classifier).

The input contract is 1800 observations from the site's fixed initial Train period
followed by the 72 observed hours before target. Both blocks must be checked for
hourly continuity by the Meter client. No fabricated readings or site scales.
"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from functools import lru_cache
from hashlib import sha256
import json
import logging
from math import cos, isfinite, pi, sin
from os import environ
from pathlib import Path
from zoneinfo import ZoneInfo

LOG = logging.getLogger(__name__)
GLOBAL_ID = "global-lightgbm-v5"
TRAIN_HOURS = 1800
LOOKBACK = 72
INPUT_LENGTH = TRAIN_HOURS + LOOKBACK
FILE_SET = {"model.txt", "result.json", "history.json"}
LONDON = ZoneInfo("Europe/London")


def _digest(data: bytes) -> str:
    return sha256(data).hexdigest()


def _channels(times: list[datetime], loads, np):
    rows = []
    for instant, load in zip(times, loads, strict=True):
        local = instant.astimezone(LONDON)
        hour = 2 * pi * local.hour / 24
        weekday = 2 * pi * local.weekday() / 7
        rows.append((float(load), sin(hour), cos(hour), sin(weekday), cos(weekday), 0.0))
    return np.asarray(rows, dtype=np.float64)


@dataclass(frozen=True)
class GlobalModel:
    booster: object
    version: str

    def predict(self, forecast_for: datetime, history_kwh: list[float], train_start_utc: datetime) -> float:
        import numpy as np

        if forecast_for.tzinfo is None or train_start_utc.tzinfo is None:
            raise ValueError("Les dates doivent contenir un fuseau UTC")
        target = forecast_for.astimezone(timezone.utc)
        start = train_start_utc.astimezone(timezone.utc)
        if (target.minute or target.second or target.microsecond
                or start.minute or start.second or start.microsecond
                or start + timedelta(hours=TRAIN_HOURS) > target):
            raise ValueError("La période d'apprentissage doit précéder la prévision")
        if len(history_kwh) != INPUT_LENGTH:
            raise ValueError("LightGBM global nécessite 1 800 heures initiales et 72 heures récentes")
        values = np.asarray(history_kwh, dtype=np.float64)
        if not np.isfinite(values).all() or (values < 0).any():
            raise ValueError("Les consommations doivent être finies et positives ou nulles")
        train_mean = float(np.mean(values[:TRAIN_HOURS]))
        if not isfinite(train_mean) or train_mean <= 0:
            raise ValueError("La consommation de référence est nulle ou invalide")

        # Exact original recipe: normalized site load -> Train z-score channels
        # -> W72 engineered features -> dimensionless LightGBM output * site mean.
        train_times = [start + timedelta(hours=i) for i in range(TRAIN_HOURS)]
        train_raw = _channels(train_times, values[:TRAIN_HOURS] / train_mean, np)
        means = train_raw.mean(axis=0)
        deviations = train_raw.std(axis=0)
        scales = np.where(deviations > 1e-10, deviations, 1.0)
        tail_times = [target - timedelta(hours=LOOKBACK - i) for i in range(LOOKBACK)]
        tail_raw = _channels(tail_times, values[TRAIN_HOURS:] / train_mean, np)
        window = np.asarray((tail_raw - means) / scales, dtype=np.float32)
        energy = window[:, 0]
        components = [window[-1], window[-6:, 1:].mean(axis=0)]
        for lag in (2, 3, 6, 12, 24, 48, 72):
            components.append(np.asarray([energy[-lag]], dtype=np.float32))
        for length in (3, 6, 12, 24, 48, 72):
            segment = energy[-length:]
            components.extend(np.asarray([value], dtype=np.float32)
                              for value in (segment.mean(), segment.std(), segment.min(), segment.max()))
        features = np.concatenate(components).astype(np.float32)
        if features.shape != (42,) or not np.isfinite(features).all():
            raise ValueError("Les 42 variables du modèle global sont invalides")
        raw_prediction = float(self.booster.predict(features.reshape(1, -1), num_threads=1)[0])
        predicted_kwh = max(0.0, raw_prediction * train_mean)
        if not isfinite(predicted_kwh) or predicted_kwh >= 99_999_999.999999:
            raise ValueError("Prédiction hors limites physiques acceptées")
        return predicted_kwh


@lru_cache(maxsize=1)
def configured_global() -> GlobalModel | None:
    root = environ.get("ENERGYTWIN_MODEL_DIR")
    if not root:
        return None
    directory = Path(root) / GLOBAL_ID
    try:
        manifest = json.loads((directory / "MANIFEST.json").read_text(encoding="utf-8"))
        if not isinstance(manifest, dict) or set(manifest) != FILE_SET:
            raise ValueError("Modèle global : manifeste inattendu")
        for filename in FILE_SET:
            data = (directory / filename).read_bytes()
            if _digest(data) != manifest[filename]:
                raise ValueError(f"Modèle global : empreinte différente pour {filename}")
        result = json.loads((directory / "result.json").read_text(encoding="utf-8"))
        if not (result.get("arm") == "global" and result.get("feature_count") == 42
                and result.get("n_train") == 345517 and result.get("n_stop") == 0
                and result.get("serialized_trees") == 600 and result.get("best_iteration") == 600
                and result.get("config", {}).get("objective") == "regression"):
            raise ValueError("Métadonnées d'entraînement global incompatibles")
        from lightgbm import Booster
        booster = Booster(model_file=str(directory / "model.txt"))
        if booster.num_feature() != 42 or booster.num_trees() != 600:
            raise ValueError("La structure LightGBM n'est pas conforme")
        version = "global-l2-s42-" + manifest["model.txt"][:12]
        return GlobalModel(booster, version)
    except (OSError, ImportError, ValueError, TypeError, KeyError, RuntimeError) as exc:
        LOG.warning("Global LightGBM indisponible : %s", type(exc).__name__)
        return None

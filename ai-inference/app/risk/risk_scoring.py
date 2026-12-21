"""V5 score definitions and a fail-closed binary artifact gate."""
from dataclasses import dataclass
from hashlib import sha256
from math import isfinite
from pathlib import Path
from typing import Sequence


def point_score(predicted_kwh: float, train_p90_kwh: float) -> float:
    if not all(isfinite(v) and v >= 0 for v in (predicted_kwh, train_p90_kwh)):
        raise ValueError("Point score requires finite nonnegative kWh")
    return predicted_kwh - train_p90_kwh


def upper_score(upper_kwh: float, train_p90_kwh: float) -> float:
    return point_score(upper_kwh, train_p90_kwh)


def binary_score(probability: float) -> float:
    if not isfinite(probability) or not 0 <= probability <= 1:
        raise ValueError("Binary probability must be finite and within [0, 1]")
    return probability


def score_grid_row(points: Sequence[float], bounds: Sequence[Sequence[float]],
                   tau90: float, intervals_available: bool) -> tuple[float, ...]:
    """V5 5H/streams.py order: frozen point, global upper, PA upper,
    quantile, binary probability, tuned L2 point.
    """
    if len(points) < 8 or len(bounds) < 3 or any(len(pair) != 2 for pair in bounds[:3]):
        raise ValueError("V5 point and interval schema is required")
    return (point_score(points[0], tau90),
            upper_score(bounds[1][1], tau90) if intervals_available else float("nan"),
            upper_score(bounds[2][1], tau90) if intervals_available else float("nan"),
            point_score(points[6], tau90), binary_score(points[7]),
            point_score(points[1], tau90))


@dataclass(frozen=True)
class BinaryArtifact:
    meter_id: str
    model_id: str
    model_version: str
    feature_schema_sha256: str
    preprocessing_sha256: str
    model_sha256: str
    policy_version: str
    feature_count: int


def verify_binary_artifact(metadata: BinaryArtifact, model_file: Path,
                           expected_meter: str, expected_model: str,
                           feature_schema_sha256: str, preprocessing_sha256: str) -> Path:
    """Validate provenance without loading a model or replacing it with UCI weights."""
    if metadata.meter_id != expected_meter or metadata.model_id != expected_model or metadata.feature_count < 1 or not all(
        (metadata.model_version, metadata.policy_version)):
        raise ValueError("Artifact scope or version differs")
    if metadata.feature_schema_sha256 != feature_schema_sha256 or metadata.preprocessing_sha256 != preprocessing_sha256:
        raise ValueError("Feature or preprocessing manifest differs")
    if model_file.name != "model.txt" or not model_file.is_file() or not model_file.stat().st_size:
        raise FileNotFoundError("Approved V5 binary model.txt is unavailable")
    if sha256(model_file.read_bytes()).hexdigest() != metadata.model_sha256:
        raise ValueError("Model checksum differs")
    header = model_file.read_text(encoding="utf-8", errors="strict")
    if "objective=binary" not in header or "feature_names=" not in header or "\nTree=0\n" not in header:
        raise ValueError("Artifact is not a V5 LightGBM binary checkpoint")
    try:
        import lightgbm as lgb
    except ImportError as exc:
        raise RuntimeError("LightGBM 4.6.0 is required to activate the binary policy") from exc
    if lgb.__version__ != "4.6.0" or lgb.Booster(model_file=str(model_file)).num_feature() != metadata.feature_count:
        raise ValueError("LightGBM runtime or feature count differs from the frozen manifest")
    return model_file

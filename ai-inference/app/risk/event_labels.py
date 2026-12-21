"""Train-only physical peak thresholds, matching numpy's linear quantile."""
from dataclasses import dataclass
from math import floor, isfinite
from typing import Sequence


def linear_quantile(values: Sequence[float], fraction: float) -> float:
    clean = sorted(float(v) for v in values if v is not None and isfinite(float(v)))
    if not clean or any(v < 0 for v in clean) or not 0 <= fraction <= 1:
        raise ValueError("A nonempty, nonnegative Train prefix and valid quantile are required")
    position = (len(clean) - 1) * fraction
    lower = floor(position)
    return clean[lower] + (clean[min(lower + 1, len(clean) - 1)] - clean[lower]) * (position - lower)


@dataclass(frozen=True)
class PeakThresholds:
    meter_id: str
    train_end: int
    p90_kwh: float
    p95_kwh: float
    version: str

    def label(self, observed_kwh: float, quantile: int) -> bool:
        if not isfinite(observed_kwh) or observed_kwh < 0:
            raise ValueError("A finite observed kWh value is required")
        if quantile not in (90, 95):
            raise ValueError("Only P90 and P95 are defined")
        return observed_kwh >= (self.p90_kwh if quantile == 90 else self.p95_kwh)


def fit_train_thresholds(meter_id: str, observed: Sequence[float], train_end: int, version: str) -> PeakThresholds:
    if not meter_id or not version or not 0 < train_end <= len(observed):
        raise ValueError("Train boundary, meter and version are required")
    prefix = observed[:train_end]
    return PeakThresholds(meter_id, train_end, linear_quantile(prefix, .90),
                          linear_quantile(prefix, .95), version)

"""V4 PA-ACP equations used by V5, with explicit emission and feedback."""
from collections import deque
from dataclasses import dataclass
from math import ceil, isfinite
from typing import Sequence

ALPHA = .10
GAMMA = .01
MIN_SUPPORT = 100
MAX_BANK = 720


def radius(scores: Sequence[float], alpha: float) -> float | None:
    if not 0 < alpha < 1 or any(not isfinite(v) or v < 0 for v in scores):
        raise ValueError("Invalid residual bank or alpha")
    rank = ceil((len(scores) + 1) * (1 - alpha))
    return sorted(scores)[rank - 1] if 1 <= rank <= len(scores) else None


def bounds(point: float, radius_kwh: float) -> tuple[float, float]:
    if not all(isfinite(v) and v >= 0 for v in (point, radius_kwh)):
        raise ValueError("Invalid point or radius")
    return max(0., point - radius_kwh), point + radius_kwh


def update_alpha(alpha: float, miss: bool) -> float:
    return min(.30, max(.02, alpha + GAMMA * (ALPHA - int(miss))))


@dataclass(frozen=True)
class IntervalEmission:
    forecast_id: str
    target_hour: int
    predicted_kwh: float
    risk_group: int
    fallback_global: bool
    fixed_bounds: tuple[float, float]
    global_bounds: tuple[float, float]
    pa_bounds: tuple[float, float]
    bank_support: int
    group_support: int


class PaAcpState:
    """One meter and one model version. Persist snapshot after every accepted feedback."""

    def __init__(self, meter_id: str, model_id: str, model_version: str, policy_version: str, risk_cut: float,
                 fixed_radius: float, bank: Sequence[tuple[int, float]],
                 global_alpha: float = ALPHA, group_alpha: Sequence[float] = (ALPHA, ALPHA),
                 last_feedback_hour: int = -1, emitted: Sequence[IntervalEmission] = (),
                 received: Sequence[str] = ()):
        if not all((meter_id, model_id, model_version, policy_version)) or not isfinite(risk_cut) or risk_cut < 0:
            raise ValueError("Calibration scope and C1 risk cutoff are required")
        if len(bank) < MIN_SUPPORT or len(bank) > MAX_BANK or radius([r for _, r in bank], ALPHA) is None:
            raise ValueError("Authenticated C1 residual bank is insufficient")
        if any(g not in (0, 1) for g, _ in bank) or len(group_alpha) != 2 or not all(.02 <= x <= .30 for x in (global_alpha, *group_alpha)):
            raise ValueError("Invalid calibration state")
        bounds(0., fixed_radius)
        self.meter_id, self.model_id, self.model_version, self.policy_version = meter_id, model_id, model_version, policy_version
        self.risk_cut, self.fixed_radius = risk_cut, fixed_radius
        self.bank = deque(bank, maxlen=MAX_BANK)
        self.global_alpha, self.group_alpha = global_alpha, list(group_alpha)
        self.last_feedback_hour = last_feedback_hour
        self.emitted = {e.forecast_id: e for e in emitted}
        self.received = set(received)

    def require_scope(self, meter_id: str, model_id: str, model_version: str, policy_version: str) -> None:
        if (meter_id, model_id, model_version, policy_version) != (self.meter_id, self.model_id, self.model_version, self.policy_version):
            raise ValueError("Calibration state belongs to another meter, model or policy")

    def emit(self, forecast_id: str, target_hour: int, point_kwh: float,
             meter_id: str, model_id: str, model_version: str, policy_version: str) -> IntervalEmission:
        self.require_scope(meter_id, model_id, model_version, policy_version)
        if forecast_id in self.emitted:
            prior = self.emitted[forecast_id]
            if (prior.target_hour, prior.predicted_kwh) != (target_hour, point_kwh):
                raise ValueError("Forecast identity reused with different inputs")
            return prior
        bounds(point_kwh, 0)
        group = int(point_kwh >= self.risk_cut)
        scores = [r for _, r in self.bank]
        global_radius = radius(scores, self.global_alpha)
        if len(scores) < MIN_SUPPORT or global_radius is None:
            raise ValueError("Global bank is insufficient")
        local = [r for g, r in self.bank if g == group]
        group_radius = radius(local, self.group_alpha[group]) if len(local) >= MIN_SUPPORT else None
        result = IntervalEmission(forecast_id, target_hour, point_kwh, group, group_radius is None,
                                  bounds(point_kwh, self.fixed_radius), bounds(point_kwh, global_radius),
                                  bounds(point_kwh, global_radius if group_radius is None else group_radius),
                                  len(scores), len(local))
        self.emitted[forecast_id] = result
        return result

    def receive(self, forecast_id: str, observed_kwh: float, available_hour: int,
                meter_id: str, model_id: str, model_version: str, policy_version: str) -> None:
        self.require_scope(meter_id, model_id, model_version, policy_version)
        if forecast_id in self.received:
            raise ValueError("Feedback already applied")
        record = self.emitted.get(forecast_id)
        if record is None or not isfinite(observed_kwh) or observed_kwh < 0:
            raise ValueError("Emission and finite observation are required")
        if available_hour < record.target_hour + 1 or available_hour < self.last_feedback_hour:
            raise ValueError("Feedback has not arrived or is out of order")
        global_miss = not record.global_bounds[0] <= observed_kwh <= record.global_bounds[1]
        self.global_alpha = update_alpha(self.global_alpha, global_miss)
        if not record.fallback_global:
            miss = not record.pa_bounds[0] <= observed_kwh <= record.pa_bounds[1]
            self.group_alpha[record.risk_group] = update_alpha(self.group_alpha[record.risk_group], miss)
        self.bank.append((record.risk_group, abs(observed_kwh - record.predicted_kwh)))
        self.last_feedback_hour = available_hour
        self.received.add(forecast_id)

    def snapshot(self) -> dict:
        return dict(meter_id=self.meter_id, model_id=self.model_id, model_version=self.model_version, policy_version=self.policy_version,
                    risk_cut=self.risk_cut, fixed_radius=self.fixed_radius, bank=list(self.bank),
                    global_alpha=self.global_alpha, group_alpha=list(self.group_alpha),
                    last_feedback_hour=self.last_feedback_hour,
                    emitted=[vars(e) for e in self.emitted.values()], received=sorted(self.received))

    @classmethod
    def restore(cls, snapshot: dict) -> "PaAcpState":
        data = dict(snapshot)
        data["emitted"] = [IntervalEmission(**{**item,
            "fixed_bounds": tuple(item["fixed_bounds"]),
            "global_bounds": tuple(item["global_bounds"]),
            "pa_bounds": tuple(item["pa_bounds"])}) for item in data["emitted"]]
        return cls(**data)


def initialize_from_c1(meter_id: str, model_id: str, model_version: str, policy_version: str,
                       point: Sequence[float], observed: Sequence[float]) -> PaAcpState:
    """C1 initialization from previously observed pairs only."""
    from .event_labels import linear_quantile
    if len(point) != len(observed) or len(point) < MIN_SUPPORT or any(
        not isfinite(p) or p < 0 or not isfinite(y) or y < 0 for p, y in zip(point, observed)
    ):
        raise ValueError("C1 requires observed, finite paired values")
    cut = linear_quantile(point, .80)
    bank = [(int(p >= cut), abs(p - y)) for p, y in zip(point, observed)]
    fixed = radius([r for _, r in bank], ALPHA)
    if fixed is None:
        raise ValueError("C1 radius unavailable")
    return PaAcpState(meter_id, model_id, model_version, policy_version, cut, fixed, bank[-MAX_BANK:])

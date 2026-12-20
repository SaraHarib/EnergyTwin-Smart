"""V5 cost-sensitive fixed and UTC-midnight decision policy."""
from dataclasses import dataclass
from math import isfinite
from typing import Sequence

RHO = 5
WINDOW = 720  # Thirty UTC days on an hourly grid.


def cutoff(scores: Sequence[float], labels: Sequence[bool], *, allow_infinity: bool) -> float | None:
    if not scores or len(scores) != len(labels) or any(not isfinite(x) for x in scores):
        raise ValueError("Finite aligned scores and labels are required")
    ordered = sorted(zip(scores, labels), key=lambda row: -row[0])
    positives = sum(labels)
    candidates = []
    hits = 0
    for i, (score, event) in enumerate(ordered):
        hits += event
        if i + 1 == len(ordered) or ordered[i + 1][0] != score:
            cost = i + 1 - hits + RHO * (positives - hits)
            candidates.append((cost, score))
    best_cost, best_score = min(candidates, key=lambda row: row[0])
    return None if allow_infinity and RHO * positives <= best_cost else best_score


def fixed(scores: Sequence[float], observed: Sequence[float | None], tau90: float,
          arrival_hour: Sequence[int], start: int, end: int, initial: float) -> dict:
    if not (len(scores) == len(observed) == len(arrival_hour) and 0 <= start <= end <= len(scores)
            and isfinite(tau90) and tau90 >= 0 and isfinite(initial)
            and all(arrival_hour[i] >= i + 1 for i in range(len(arrival_hour)))):
        raise ValueError("Invalid calibration grid")
    pairs = [(scores[i], observed[i] >= tau90) for i in range(start, end)
             if observed[i] is not None and isfinite(observed[i]) and isfinite(scores[i])
             and arrival_hour[i] <= end and arrival_hour[i] >= i + 1]
    if not pairs or all(label for _, label in pairs) or not any(label for _, label in pairs):
        return dict(c=initial, calibrable=False, n=len(pairs), events=sum(label for _, label in pairs))
    return dict(c=cutoff([s for s, _ in pairs], [v for _, v in pairs], allow_infinity=True),
                calibrable=True, n=len(pairs), events=sum(v for _, v in pairs))


@dataclass(frozen=True)
class Decision:
    forecast_id: str
    hour: int
    score: float
    cutoff: float
    alert: bool
    policy_version: str


class DailyPolicy:
    """Feedback may change future midnights. Existing decisions remain immutable."""

    def __init__(self, meter_id: str, model_id: str, model_version: str, policy_version: str,
                 tau90: float, initial_cutoff: float, start_hour: int, history_start: int):
        if not all((meter_id, model_id, model_version, policy_version)) or not all(
            isfinite(v) for v in (tau90, initial_cutoff)) or tau90 < 0 or start_hour % 24:
            raise ValueError("Versioned policy, Train threshold and UTC midnight are required")
        if history_start > start_hour or history_start < 0:
            raise ValueError("Invalid calibration history boundary")
        self.meter_id, self.model_id, self.model_version, self.policy_version = (
            meter_id, model_id, model_version, policy_version)
        self.tau90, self.current_cutoff = tau90, initial_cutoff
        self.start_hour, self.history_start = start_hour, history_start
        self.last_midnight = start_hour - 24
        self.feedback: dict[int, tuple[float, float, int]] = {}
        self.decisions: dict[str, Decision] = {}
        self.last_emitted_hour = start_hour - 1
        self.updates: list[dict] = []

    def require_scope(self, meter: str, model: str, version: str, policy: str) -> None:
        if (meter, model, version, policy) != (self.meter_id, self.model_id, self.model_version, self.policy_version):
            raise ValueError("Decision state scope differs")

    def receive(self, target_hour: int, score: float, actual_kwh: float, available_hour: int) -> None:
        if target_hour in self.feedback or not all(isfinite(v) for v in (score, actual_kwh)) or actual_kwh < 0:
            raise ValueError("Duplicate or invalid feedback")
        if available_hour < target_hour + 1 or available_hour <= self.last_midnight:
            raise ValueError("Feedback was not available at the current policy state")
        self.feedback[target_hour] = score, actual_kwh, available_hour

    def emit(self, forecast_id: str, target_hour: int, score: float,
             meter: str, model: str, version: str, policy: str) -> Decision:
        self.require_scope(meter, model, version, policy)
        if forecast_id in self.decisions:
            old = self.decisions[forecast_id]
            if (old.hour, old.score) != (target_hour, score):
                raise ValueError("Forecast identity reused")
            return old
        if not isfinite(score) or target_hour < self.start_hour or target_hour < self.last_emitted_hour:
            raise ValueError("Invalid score or emission order")
        midnight = target_hour - target_hour % 24
        for day in range(self.last_midnight + 24, midnight + 1, 24):
            lo = max(self.history_start, day - WINDOW)
            pairs = [(s, y >= self.tau90) for hour, (s, y, arrived) in sorted(self.feedback.items())
                     if lo <= hour < day and arrived <= day]
            peaks = sum(v for _, v in pairs)
            if peaks:
                self.current_cutoff = cutoff([s for s, _ in pairs], [v for _, v in pairs], allow_infinity=False)
            self.updates.append(dict(hour=day, cutoff=self.current_cutoff,
                                     observed=len(pairs), peaks=peaks, optimized=bool(peaks)))
            self.last_midnight = day
        result = Decision(forecast_id, target_hour, score, self.current_cutoff,
                          score >= self.current_cutoff, self.policy_version)
        self.decisions[forecast_id] = result
        self.last_emitted_hour = target_hour
        return result

    def snapshot(self) -> dict:
        return dict(meter_id=self.meter_id, model_id=self.model_id, model_version=self.model_version,
                    policy_version=self.policy_version, tau90=self.tau90,
                    initial_cutoff=self.current_cutoff, start_hour=self.start_hour,
                    history_start=self.history_start, last_midnight=self.last_midnight,
                    feedback={str(k): v for k, v in self.feedback.items()},
                    decisions={k: vars(v) for k, v in self.decisions.items()},
                    last_emitted_hour=self.last_emitted_hour, updates=self.updates)

    @classmethod
    def restore(cls, snapshot: dict) -> "DailyPolicy":
        d = dict(snapshot)
        state = cls(*(d[k] for k in ("meter_id", "model_id", "model_version", "policy_version",
                                     "tau90", "initial_cutoff", "start_hour", "history_start")))
        state.last_midnight = d["last_midnight"]
        state.feedback = {int(k): tuple(v) for k, v in d["feedback"].items()}
        state.decisions = {k: Decision(**v) for k, v in d["decisions"].items()}
        state.last_emitted_hour = d["last_emitted_hour"]
        state.updates = list(d["updates"])
        return state


def activate_binary_daily(metadata, model_file, thresholds, feature_schema_sha256: str,
                          preprocessing_sha256: str, start_hour: int, history_start: int) -> DailyPolicy:
    """Fail closed until the approved V5 binary checkpoint and Train threshold exist."""
    from .risk_scoring import verify_binary_artifact
    if metadata.meter_id != thresholds.meter_id or not thresholds.version:
        raise ValueError("Train threshold and model belong to different scopes")
    verify_binary_artifact(metadata, model_file, metadata.meter_id, metadata.model_id,
                           feature_schema_sha256, preprocessing_sha256)
    return DailyPolicy(metadata.meter_id, metadata.model_id, metadata.model_version,
                       metadata.policy_version, thresholds.p90_kwh, .5, start_hour, history_start)

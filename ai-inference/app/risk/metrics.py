"""Descriptive metrics over actually observed, aligned outcomes only."""
from math import isfinite, sqrt
from typing import Sequence


def decision_metrics(labels: Sequence[bool], alerts: Sequence[bool], rho: int = 5) -> dict:
    if len(labels) != len(alerts) or not labels or rho < 0:
        raise ValueError("Nonempty matched labels and decisions are required")
    tp = sum(y and a for y, a in zip(labels, alerts))
    tn = sum(not y and not a for y, a in zip(labels, alerts))
    fp = sum(not y and a for y, a in zip(labels, alerts))
    fn = sum(y and not a for y, a in zip(labels, alerts))
    return dict(TP=tp, TN=tn, FP=fp, FN=fn,
                precision=tp / (tp + fp) if tp + fp else None,
                recall=tp / (tp + fn) if tp + fn else None,
                simulated_cost=(fp + rho * fn) / len(labels), observed_hours=len(labels))


def interval_metrics(observed: Sequence[float], intervals: Sequence[tuple[float, float]]) -> dict:
    if len(observed) != len(intervals) or not observed:
        raise ValueError("Nonempty matched observations and intervals are required")
    if any(not isfinite(y) or y < 0 or not all(isfinite(x) for x in pair) or
           pair[0] < 0 or pair[0] > pair[1] for y, pair in zip(observed, intervals)):
        raise ValueError("Invalid observed load or bounds")
    hits = sum(lo <= y <= hi for y, (lo, hi) in zip(observed, intervals))
    return dict(n=len(observed), hits=hits, coverage=hits / len(observed),
                mean_width_kwh=sum(hi - lo for lo, hi in intervals) / len(intervals))

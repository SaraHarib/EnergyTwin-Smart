"""Synthetic fixtures only. These are not historical EnergyTwin observations."""
import json
from hashlib import sha256
from pathlib import Path

import pytest

from app.risk.calibration import MIN_SUPPORT, PaAcpState, initialize_from_c1, radius
from app.risk.decision_policy import DailyPolicy, activate_binary_daily, cutoff, fixed
from app.risk.event_labels import fit_train_thresholds
from app.risk.metrics import decision_metrics, interval_metrics
from app.risk.risk_scoring import BinaryArtifact, binary_score, point_score, verify_binary_artifact


def test_train_only_quantiles_and_peak_labels():
    values = [float(i) for i in range(10)] + [9999.]
    thresholds = fit_train_thresholds("meter-A", values, 10, "train-v1")
    assert thresholds.p90_kwh == pytest.approx(8.1)
    assert thresholds.p95_kwh == pytest.approx(8.55)
    assert thresholds.label(8.55, 95)
    assert not thresholds.label(8.54, 95)
    assert point_score(9, thresholds.p90_kwh) == pytest.approx(.9)
    assert binary_score(.5) == .5
    with pytest.raises(ValueError):
        binary_score(1.1)


def test_binary_activation_fails_without_verified_v5_artifact(tmp_path):
    thresholds = fit_train_thresholds("meter-A", list(range(100)), 100, "train-v1")
    metadata = BinaryArtifact("meter-A", "binary-v5", "1", "a" * 64, "b" * 64, "c" * 64, "policy-v1", 42)
    with pytest.raises(FileNotFoundError):
        activate_binary_daily(metadata, tmp_path / "model.txt", thresholds, "a" * 64, "b" * 64, 24, 0)
    (tmp_path / "model.txt").write_bytes(b"synthetic-test-model-not-a-real-checkpoint")
    with pytest.raises(ValueError, match="checksum"):
        verify_binary_artifact(metadata, tmp_path / "model.txt", "meter-A", "binary-v5", "a" * 64, "b" * 64)
    matching = BinaryArtifact("meter-A", "binary-v5", "1", "a" * 64, "b" * 64,
                              sha256((tmp_path / "model.txt").read_bytes()).hexdigest(), "policy-v1", 42)
    with pytest.raises(ValueError, match="not a V5"):
        verify_binary_artifact(matching, tmp_path / "model.txt", "meter-A", "binary-v5", "a" * 64, "b" * 64)
    with pytest.raises(ValueError, match="scope"):
        activate_binary_daily(matching, tmp_path / "model.txt",
                              fit_train_thresholds("other", list(range(100)), 100, "train-v1"),
                              "a" * 64, "b" * 64, 24, 0)


def test_pa_fallback_delayed_feedback_and_snapshot():
    point = [1.0] * (MIN_SUPPORT // 2) + [2.0] * (MIN_SUPPORT // 2)
    observed = [1.1] * (MIN_SUPPORT // 2) + [2.1] * (MIN_SUPPORT // 2)
    state = initialize_from_c1("meter-A", "point-v4", "1", "pa-v1", point, observed)
    emitted = state.emit("f1", 100, 2.0, "meter-A", "point-v4", "1", "pa-v1")
    assert emitted.fallback_global
    assert emitted.group_support == MIN_SUPPORT // 2
    assert emitted.fixed_bounds[0] >= 0
    before = state.snapshot()
    with pytest.raises(ValueError, match="not arrived"):
        state.receive("f1", 3.0, 100, "meter-A", "point-v4", "1", "pa-v1")
    assert state.snapshot() == before
    state.receive("f1", 3.0, 101, "meter-A", "point-v4", "1", "pa-v1")
    assert state.global_alpha < .10
    assert state.group_alpha == [.10, .10]
    restored = PaAcpState.restore(json.loads(json.dumps(state.snapshot())))
    assert restored.emit("f1", 100, 2.0, "meter-A", "point-v4", "1", "pa-v1").pa_bounds == emitted.pa_bounds
    with pytest.raises(ValueError, match="already"):
        restored.receive("f1", 3.0, 102, "meter-A", "point-v4", "1", "pa-v1")
    with pytest.raises(ValueError, match="another"):
        restored.emit("f2", 102, 2.0, "other", "point-v4", "1", "pa-v1")


def test_pa_group_update_when_support_is_sufficient():
    state = initialize_from_c1("meter-A", "point-v4", "1", "pa-v1",
                               [1.] * 100 + [2.] * 100, [1.1] * 100 + [2.1] * 100)
    rec = state.emit("f1", 200, 2., "meter-A", "point-v4", "1", "pa-v1")
    assert not rec.fallback_global
    state.receive("f1", 9., 201, "meter-A", "point-v4", "1", "pa-v1")
    assert state.group_alpha[1] < .10
    assert len(state.bank) == 201
    assert radius([0.1] * 100, .10) == pytest.approx(.1)


def test_cutoff_ties_single_class_and_causal_daily_state():
    assert cutoff([.9, .9, .1], [True, False, False], allow_infinity=True) == .9
    assert cutoff([.1, .2], [False, False], allow_infinity=True) is None
    result = fixed([.8, .1], [1., 0.], .5, [3, 3], 0, 2, .5)
    assert result["n"] == 0  # Neither observed outcome has arrived by hour 2.
    policy = DailyPolicy("meter-A", "binary-v5", "1", "policy-v1", 2., .5, 24, 0)
    first = policy.emit("f24", 24, .6, "meter-A", "binary-v5", "1", "policy-v1")
    assert first.alert
    assert policy.updates[0]["cutoff"] == .5
    with pytest.raises(ValueError, match="not available"):
        policy.receive(24, .6, 4., 24)
    policy.receive(24, .6, 4., 25)
    second = policy.emit("f48", 48, .4, "meter-A", "binary-v5", "1", "policy-v1")
    assert second.cutoff == .6
    assert policy.emit("f24", 24, .6, "meter-A", "binary-v5", "1", "policy-v1") == first
    restored = DailyPolicy.restore(json.loads(json.dumps(policy.snapshot())))
    assert restored.emit("f48", 48, .4, "meter-A", "binary-v5", "1", "policy-v1") == second
    with pytest.raises(ValueError, match="state"):
        restored.receive(25, .6, 4., 48)


def test_metrics_only_matched_observations():
    actual = decision_metrics([True, False, True], [True, True, False])
    assert (actual["TP"], actual["FP"], actual["FN"]) == (1, 1, 1)
    assert actual["precision"] == actual["recall"] == .5
    assert actual["simulated_cost"] == 2.
    assert decision_metrics([False], [False])["precision"] is None
    intervals = interval_metrics([1., 3.], [(0., 2.), (2., 4.)])
    assert intervals["coverage"] == 1.
    assert intervals["mean_width_kwh"] == 2.

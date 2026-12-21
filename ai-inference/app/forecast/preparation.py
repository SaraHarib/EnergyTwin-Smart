"""Prepare a private inference directory from an accepted Phase 3 attempt."""

import argparse
import csv
from datetime import datetime, timedelta, timezone
from hashlib import sha256
from io import BytesIO
import json
from math import isclose, isfinite
from pathlib import Path, PurePosixPath
from zipfile import ZipFile

from .registry import FAMILIES, read_vector


FILES = ("ACCEPTED.json", "model.pt", "spec.json", "result.json", "preprocess.json", "predictions.npz")
HOUR = timedelta(hours=1)


def attempts_files(archive_path: Path) -> dict[str, bytes]:
    with ZipFile(archive_path) as archive:
        entries = [n for n in archive.namelist() if PurePosixPath(n).name == "ACCEPTED.json"]
        if len(entries) != 1:
            raise ValueError("Supply one accepted training attempt")
        prefix = entries[0].removesuffix("ACCEPTED.json")
        files = {name: archive.read(prefix + name) for name in FILES}
    accepted = json.loads(files["ACCEPTED.json"])
    for name in FILES[1:]:
        if sha256(files[name]).hexdigest() != accepted.get(name):
            raise ValueError(f"Invalid archive fingerprint: {name}")
    return files


def golden_windows(hourly_csv: Path, predictions: bytes, lookback: int) -> list[dict]:
    with hourly_csv.open(encoding="utf-8-sig", newline="") as source:
        rows = []
        for row in csv.DictReader(source):
            stamp = datetime.fromisoformat(row["timestamp"])
            stamp = stamp.replace(tzinfo=timezone.utc) if stamp.tzinfo is None else stamp.astimezone(timezone.utc)
            rows.append((stamp, float(row["energy_kWh"]) if row["energy_kWh"] else None))

    with ZipFile(BytesIO(predictions)) as archive:
        origins = read_vector(archive, "evaluation_origin", "<i8", "q")
        stamps = read_vector(archive, "evaluation_time_ns", "<i8", "q")
        observed = read_vector(archive, "evaluation_y", "<f8", "d")
    usable = []
    for index, stamp_ns, expected in zip(origins, stamps, observed, strict=True):
        if not lookback <= index < len(rows):
            raise ValueError("The source CSV does not cover the archived evaluation")
        stamp, actual = rows[index]
        if (int(stamp.timestamp()) * 1_000_000_000 != stamp_ns or actual is None
                or not isclose(expected, actual, rel_tol=1e-12, abs_tol=1e-12)):
            raise ValueError("CSV timestamps or observations differ from the archived evaluation")
        window = rows[index - lookback:index]
        if all(t == stamp - HOUR * (lookback - i) and x is not None and isfinite(x) and x >= 0
               for i, (t, x) in enumerate(window)):
            usable.append({"forecast_for": stamp.isoformat(), "history_kwh": [x for _, x in window]})
    if not usable:
        raise ValueError("No complete hourly evaluation window")
    return [usable[i] for i in sorted({0, len(usable) // 2, len(usable) - 1})]


def prepare(archive: Path, hourly_csv: Path, output: Path) -> Path:
    files = attempts_files(archive)
    spec = json.loads(files["spec.json"])
    model_id = next((model_id for model_id, family in FAMILIES.items() if family == spec["model"]), None)
    if model_id is None or spec["dataset"] != "Household" or spec["campaign"] != "main":
        raise ValueError("Expected a Household LSTM or LSTM-attention attempt")
    plan = golden_windows(hourly_csv, files["predictions.npz"], spec["window"])
    destination = output / model_id
    destination.mkdir(parents=True, exist_ok=False)
    for name, data in files.items():
        (destination / name).write_bytes(data)
    (destination / "golden.json").write_text(json.dumps(plan, indent=2), encoding="utf-8")
    return destination


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("attempt_zip", type=Path)
    parser.add_argument("household_hourly_csv", type=Path)
    parser.add_argument("output_directory", type=Path)
    args = parser.parse_args()
    print(prepare(args.attempt_zip, args.household_hourly_csv, args.output_directory))

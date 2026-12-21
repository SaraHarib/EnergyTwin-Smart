#!/usr/bin/env python3
"""Stage locally trained EnergyTwin artifacts without modifying the repository or databases.

Validates the archived hashes and uses historical observations already present in Meter
Service to produce a truly independent golden inference input. This tool does not
execute or unpickle model files. The FastAPI registry validates the CPU replay later.
"""
from __future__ import annotations

import argparse
import ast
import hashlib
import io
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path
import shutil
import struct
import tempfile
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from zipfile import ZipFile, BadZipFile

REQUIRED = ("model.pt", "spec.json", "result.json", "preprocess.json", "predictions.npz", "ACCEPTED.json")
FAMILIES = (
    ("lstm-v4", "LSTM", "lstm"),
    ("attention-lstm-v4", "LSTM_Attention", "attention"),
)


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def get_json(url: str):
    req = Request(url, headers={"Accept": "application/json", "User-Agent": "EnergyTwin-model-auditor/1.0"})
    with urlopen(req, timeout=12) as response:
        if response.status != 200:
            raise ValueError(f"HTTP {response.status} for {url}")
        return json.load(response)


def accepted_zip(z: ZipFile, prefix: str, index_name: str) -> dict[str, bytes]:
    names = [name for name in z.namelist() if not name.endswith("/")]
    if len(names) > 35 or sum(z.getinfo(name).file_size for name in names) > 8_000_000:
        raise ValueError("Archive unexpectedly large or complex")
    if len(names) != len(set(names)):
        raise ValueError("Duplicate filenames in archive")
    manifest = json.loads(z.read(f"{prefix}{index_name}"))
    if not isinstance(manifest, dict):
        raise ValueError("Invalid manifest")
    verified = {}
    for filename, expect in manifest.items():
        if not isinstance(filename, str) or "/" in filename or "\\" in filename or filename.startswith("."):
            raise ValueError("Unexpected manifest path")
        data = z.read(f"{prefix}{filename}")
        if digest(data) != expect:
            raise ValueError(f"SHA-256 mismatch in {filename}")
        verified[filename] = data
    return verified


def read_npy_vector(npz_data: bytes, name: str, descriptor: str, fmt: str):
    """Read numerical vectors without importing/executing third-party archive code."""
    with ZipFile(io.BytesIO(npz_data)) as z:
        stream = io.BytesIO(z.read(f"{name}.npy"))
        if stream.read(8) != b"\x93NUMPY\x01\x00":
            raise ValueError("Unsupported numpy array format")
        (length,) = struct.unpack("<H", stream.read(2))
        if not (0 < length <= 8192):
            raise ValueError("Invalid numpy header length")
        header = ast.literal_eval(stream.read(length).decode("latin-1").strip())
        if header["descr"] != descriptor or header["fortran_order"] is not False:
            raise ValueError("Unexpected numpy dtype/order")
        shape = header["shape"]
        if len(shape) != 1 or not (0 < shape[0] <= 100000):
            raise ValueError("Unexpected numpy shape")
        count = shape[0]
        vector = struct.unpack(f"<{count}{fmt}", stream.read(8 * count))
        if stream.read(1):
            raise ValueError("Unexpected numpy trailer")
        return vector


def validate_neural_archive(path: Path, expected_model: str):
    with ZipFile(path) as z:
        verified = accepted_zip(z, "attempt_001/", "ACCEPTED.json")
        if any(name not in verified for name in REQUIRED[:-1]):
            raise ValueError(f"Missing required files in {path.name}")
        spec = json.loads(verified["spec.json"])
        result = json.loads(verified["result.json"])
        prep = json.loads(verified["preprocess.json"])
        if (spec.get("model") != expected_model or spec.get("dataset") != "Household"
                or spec.get("campaign") != "main" or result.get("row") != spec
                or result.get("synthetic_only") is not False
                or result.get("model_sha256") != digest(verified["model.pt"])
                or result.get("checkpoint") != "model.pt"
                or prep.get("lookback") != spec.get("window") or prep.get("lookback") != 48
                or prep.get("horizon_hours") != 1):
            raise ValueError(f"Incompatible scientific checkpoint in {path.name}")
        times = read_npy_vector(verified["predictions.npz"], "evaluation_time_ns", "<i8", "q")
        predicted = read_npy_vector(verified["predictions.npz"], "evaluation_pred", "<f8", "d")
        persistence = read_npy_vector(verified["predictions.npz"], "evaluation_persistence", "<f8", "d")
        actual = read_npy_vector(verified["predictions.npz"], "evaluation_y", "<f8", "d")
        if not (len(times) == len(predicted) == len(persistence) == len(actual)) or len(set(times)) != len(times):
            raise ValueError("Inconsistent archived evaluation series")
        return verified, spec, prep, dict(zip(times, zip(predicted, persistence, actual)))


def load_meter_observations(base_url: str, meter_external_id: str, first_ns: int) -> dict[datetime, float]:
    base = base_url.rstrip("/")
    meters = get_json(f"{base}/api/v1/meters?" + urlencode({"page": 0, "size": 200})).get("content", [])
    matches = [meter for meter in meters if meter.get("externalId") == meter_external_id]
    if len(matches) != 1:
        raise ValueError(f"Expected exactly one UCI meter ({meter_external_id}); got {len(matches)}")
    meter = matches[0]
    first = datetime.fromtimestamp(first_ns // 1_000_000_000, tz=timezone.utc)
    beginning = first - timedelta(hours=96)
    end = first + timedelta(hours=120)
    rows = []
    page = 0
    while True:
        params = urlencode({"from": beginning.isoformat().replace("+00:00", "Z"),
                            "to": end.isoformat().replace("+00:00", "Z"),
                            "page": page, "size": 200})
        batch = get_json(f"{base}/api/v1/meters/{meter['id']}/observations?{params}")
        rows.extend(batch.get("content", []))
        page += 1
        if page >= int(batch.get("totalPages", 0)):
            break
        if page > 10:
            raise ValueError("Unexpected observation page count")
    result = {}
    for row in rows:
        key = datetime.fromisoformat(row["intervalStartUtc"].replace("Z", "+00:00"))
        if key in result:
            raise ValueError("Duplicate observation timestamp")
        result[key] = float(row["consumptionKwh"])
    print(f"  UCI compteur : {meter['displayName']}; observations dans la fenêtre : {len(result)}")
    return result


def find_golden(first_reference: dict[int, tuple[float, float]], second_reference,
                observations: dict[datetime, float], max_candidates: int = 120):
    one_hour = timedelta(hours=1)
    for ns in sorted(set(first_reference) & set(second_reference))[:max_candidates]:
        if ns % 1_000_000_000:
            continue
        target = datetime.fromtimestamp(ns // 1_000_000_000, tz=timezone.utc)
        expected_times = [target - (48 - i) * one_hour for i in range(48)]
        if any(time not in observations for time in expected_times):
            continue
        window = [observations[time] for time in expected_times]
        # A strong precondition: the last observed hour must match the archived,
        # independently computed persistence for BOTH model runs.
        if any(abs(window[-1] - reference[ns][1]) > 0.000001
               for reference in (first_reference, second_reference)):
            continue
        if target in observations and any(abs(observations[target] - reference[ns][2]) > 0.000001
                                          for reference in (first_reference, second_reference)):
            continue
        return {"forecast_for": target.isoformat(), "history_kwh": window}
    raise ValueError("Aucune fenêtre UCI complète de 48 h n'a correspondu aux archives scientifiques. "
                     "Il faut importer les observations originales correspondantes; ne pas créer de preuve fictive.")


def main():
    parser = argparse.ArgumentParser(description="Stage EnergyTwin scientific model archives with SHA-256 and golden UCI observations")
    parser.add_argument("--lstm", required=True, type=Path)
    parser.add_argument("--attention", required=True, type=Path)
    parser.add_argument("--lightgbm", required=True, type=Path)
    parser.add_argument("--meter-api", default="http://127.0.0.1:8090")
    parser.add_argument("--meter-external-id", default="uci-household-forecast-demo-2009")
    parser.add_argument("--destination", default=str(Path.home() / "EnergyTwin_Models"), type=Path)
    args = parser.parse_args()

    destination = args.destination.resolve()
    if destination.exists():
        raise ValueError(f"Destination already exists: {destination}. No files overwritten.")

    records = []
    for key, family, arg_name in FAMILIES:
        archive = getattr(args, arg_name).resolve(strict=True)
        files, spec, prep, reference = validate_neural_archive(archive, family)
        records.append((key, files, spec, prep, reference))
        print(f"OK {family}: {spec['id']}, 48 h, SHA-256 validé, {len(reference)} prévisions archivées")
    if records[0][3] != records[1][3]:
        raise ValueError("Preprocessing differs between LSTM and LSTM-Attention")

    with ZipFile(args.lightgbm.resolve(strict=True)) as light_zip:
        light_files = accepted_zip(light_zip, "payload/", "MANIFEST.json")
        outcome = json.loads(light_files["result.json"])
        if outcome.get("arm") != "binary" or outcome.get("feature_count") != 42:
            raise ValueError("LightGBM is not the expected 42-feature peak classifier")
    print("OK LightGBM V5: classifieur de pics, pas une prévision de kWh (conservé séparément)")

    first_time = min(records[0][4])
    observations = load_meter_observations(args.meter_api, args.meter_external_id, first_time)
    golden = find_golden(records[0][4], records[1][4], observations)
    print("OK Fenêtre historique indépendante:", golden["forecast_for"], "48 observations horaires")

    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="energytwin_models_", dir=destination.parent) as td:
        root = Path(td) / "models"
        root.mkdir()
        for key, files, spec, prep, ref in records:
            sub = root / key
            sub.mkdir()
            for name in REQUIRED[:-1]:
                (sub / name).write_bytes(files[name])
            (sub / "ACCEPTED.json").write_text(
                json.dumps({name: digest(files[name]) for name in REQUIRED[:-1]}, indent=2) + "\n", encoding="utf-8")
            (sub / "golden.json").write_text(json.dumps([golden], indent=2) + "\n", encoding="utf-8")
        sub = root / "lightgbm-v5-peak-research-only"
        sub.mkdir()
        for name, value in light_files.items():
            (sub / name).write_bytes(value)
        (sub / "MANIFEST.json").write_text(
            json.dumps({name: digest(value) for name, value in light_files.items()}, indent=2) + "\n", encoding="utf-8")
        root.rename(destination)
    print("\nSTAGING SUCCESS :", destination)
    print("Les fichiers ne sont PAS dans Git et n'ont PAS été chargés dans l'application.")
    print("L'activation reste conditionnée au test de reproduction CPU par le registre FastAPI.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, KeyError, ValueError, BadZipFile, json.JSONDecodeError) as exc:
        raise SystemExit(f"MODEL STAGING FAILED (no activation): {exc}")

#!/usr/bin/env python3
"""Integrity-check and stage the genuine global regression checkpoint, without Git writes."""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tempfile
from zipfile import ZipFile, BadZipFile

FILES = ("history.json", "model.txt", "result.json")

def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()

def stage(archive: Path, destination: Path):
    archive = archive.resolve(strict=True)
    destination = destination.expanduser().resolve()
    if destination.exists():
        raise ValueError(f"Destination already exists; no overwrite: {destination}")
    with ZipFile(archive) as z:
        names = [x.filename for x in z.infolist() if not x.is_dir()]
        if set(names) != {f"payload/{n}" for n in (*FILES, "MANIFEST.json")}:
            raise ValueError("Unexpected zip contents or duplicate files")
        if len(names) != 4 or sum(z.getinfo(n).file_size for n in names) > 7_000_000:
            raise ValueError("Unexpected archive size")
        manifest = json.loads(z.read("payload/MANIFEST.json"))
        if not isinstance(manifest, dict) or set(manifest) != set(FILES):
            raise ValueError("Invalid MANIFEST.json")
        verified = {}
        for name in FILES:
            verified[name] = z.read("payload/" + name)
            if sha(verified[name]) != manifest[name]:
                raise ValueError(f"SHA-256 mismatch in {name}")
        info = json.loads(verified["result.json"])
        if not (info.get("arm") == "global"
                and info.get("config", {}).get("objective") == "regression"
                and info.get("feature_count") == 42
                and info.get("n_train") == 345517
                and info.get("n_stop") == 0
                and info.get("serialized_trees") == 600
                and info.get("best_iteration") == 600
                and info.get("status") == "fit"):
            raise ValueError("Archive does not match expected global regression fit")
        model = verified["model.txt"].decode("utf-8")
        if (not model.startswith("tree\n") or "\nobjective=regression\n" not in model
                or "\nmax_feature_idx=41\n" not in model or model.count("\nTree=") != 600):
            raise ValueError("LightGBM text model structure mismatch")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="energytwin_global_", dir=destination.parent) as root:
        staged = Path(root) / "global-lightgbm-v5"
        staged.mkdir()
        for name, contents in verified.items():
            (staged / name).write_bytes(contents)
        (staged / "MANIFEST.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        staged.rename(destination)
    print("GLOBAL LIGHTGBM STAGING : SUCCESS")
    print("Modele : regression 42 variables / 600 arbres / 345517 lignes Train")
    print("Emplacement local (hors Git) :", destination)
    print("Le runtime doit encore valider le chargement LightGBM et les donnees de chaque compteur.")

if __name__ == "__main__":
    try:
        p=argparse.ArgumentParser()
        p.add_argument("--archive", required=True, type=Path)
        p.add_argument("--destination", default=Path.home()/"EnergyTwin_Models"/"global-lightgbm-v5", type=Path)
        a=p.parse_args()
        stage(a.archive,a.destination)
    except (OSError, ValueError, KeyError, BadZipFile, json.JSONDecodeError) as err:
        raise SystemExit(f"GLOBAL LIGHTGBM STAGING FAILED : {err}")

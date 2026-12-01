#!/usr/bin/env python3
"""Verify that each bundled OSM gzip seed matches its checked-in row/hash manifest."""
from __future__ import annotations

import gzip
import hashlib
from pathlib import Path
import sys


ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
MANIFEST = ASSETS / "e87_speed_limits_manifest.tsv"


def main() -> int:
    lines = MANIFEST.read_text(encoding="utf-8").splitlines()
    if not lines or not lines[0].startswith("# asset\trows\tsha256"):
        raise ValueError("Cabecera del manifiesto OSM no reconocida")
    failures = []
    for line in lines[1:]:
        if not line.strip():
            continue
        name, expected_rows, expected_hash = line.split("\t")
        payload = gzip.open(ASSETS / name, "rb").read()
        actual_hash = hashlib.sha256(payload).hexdigest()
        actual_rows = max(0, len(payload.decode("utf-8").splitlines()) - 1)
        ok = actual_rows == int(expected_rows) and actual_hash == expected_hash
        print(f"{'OK' if ok else 'ERROR'} {name}: filas {actual_rows}/{expected_rows}; "
              f"sha256 {'coincide' if actual_hash == expected_hash else 'DISTINTO'}")
        if not ok:
            failures.append(name)
    if failures:
        print("Manifiesto OSM no coincide: " + ", ".join(failures), file=sys.stderr)
        return 1
    print("Todas las semillas OSM están verificadas.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

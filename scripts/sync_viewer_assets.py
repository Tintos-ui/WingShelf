"""Synchronise the canonical browser frontend with Android's offline assets."""
from pathlib import Path
import argparse
import shutil
import sys
ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "plugins/mobile-connect/viewer/public"
TARGET = ROOT / "apps/mobile-viewer/app/src/main/assets/viewer"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--check", action="store_true", help="Verify copies without modifying files")
args = parser.parse_args()
source = {p.relative_to(SOURCE): p for p in SOURCE.rglob("*") if p.is_file()}
target = {p.relative_to(TARGET): p for p in TARGET.rglob("*") if p.is_file()}
extra = target.keys()-source.keys()
changed = [p for p, f in source.items() if p not in target or target[p].read_bytes() != f.read_bytes()]
if args.check:
    if extra or changed:
        print("Assets out of date:", *map(str, sorted(set(changed)|extra)), sep="\n")
        sys.exit(1)
    print(f"OK: {len(source)} viewer assets match")
else:
    # Do not silently remove unfamiliar files; explicitly review obsolete assets.
    if extra:
        sys.exit("Unexpected Android assets; review/remove explicitly: " + ", ".join(map(str, sorted(extra))))
    for rel in changed:
        out = TARGET / rel
        out.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source[rel], out)
    print(f"Synchronized {len(changed)} assets")

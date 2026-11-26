#!/usr/bin/env python3
"""Builds app/src/main/assets/exercises.json, Vigore's exercise library, from free-exercise-db.

Source (public domain, the Unlicense): https://github.com/yuhonas/free-exercise-db -> dist/exercises.json

Usage:
  python3 tools/build_exercises.py exercises.json [out.json]

Keeps what can be logged with weight and reps (strength, powerlifting, olympic weightlifting, strongman,
plyometrics); stretching and cardio are left out. Images aren't shipped. Ids stay the dataset's, so a later
version of the dataset keeps logged history pointing at the same exercises.
"""
import json
import sys

KEEP = {"strength", "powerlifting", "olympic weightlifting", "strongman", "plyometrics"}


def build(source):
    out = []
    for e in source:
        if e.get("category") not in KEEP or not e.get("primaryMuscles"):
            continue
        out.append({
            "id": e["id"],
            "name": " ".join(e["name"].split()),
            "equipment": e.get("equipment") or "other",
            "primary": e["primaryMuscles"],
            "secondary": e.get("secondaryMuscles") or [],
            "mechanic": e.get("mechanic") or "",
            "instructions": [" ".join(s.split()) for s in e.get("instructions") or [] if s.strip()],
        })
    out.sort(key=lambda e: e["name"].lower())
    if len({e["id"] for e in out}) != len(out):
        raise SystemExit("duplicate ids")
    return out


def main(argv):
    if len(argv) < 2:
        raise SystemExit(__doc__)
    with open(argv[1], encoding="utf-8") as f:
        exercises = build(json.load(f))
    target = argv[2] if len(argv) > 2 else "app/src/main/assets/exercises.json"
    with open(target, "w", encoding="utf-8") as f:
        json.dump(exercises, f, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(exercises)} exercises -> {target}")


if __name__ == "__main__":
    main(sys.argv)

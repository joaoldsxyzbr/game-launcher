"""Summarize repeated Android gfxinfo runs. Percentiles are reported per run, not pooled."""
import argparse
import re
import statistics
from pathlib import Path


def parse(path):
    data = path.read_text(encoding="utf-8")
    patterns = (
        r"^Total frames rendered:\s*(\d+)\s*$",
        r"^Janky frames:\s*(\d+)\s*\(",
        r"^95th percentile:\s*(\d+)ms\s*$",
    )
    matches = [re.findall(pattern, data, re.M) for pattern in patterns]
    if any(len(values) != 1 for values in matches):
        raise ValueError(f"{path}: expected a single gfxinfo process summary")
    frames, jank, p95 = [int(values[0]) for values in matches]
    if frames <= 0 or jank > frames or p95 <= 0:
        raise ValueError(f"{path}: invalid or empty sample")
    return (frames, 100 * jank / frames, p95)


def describe(name, paths):
    rows = [parse(p) for p in paths]
    print(f"{name}: {len(rows)} runs")
    for path, (frames, jank, p95) in zip(paths, rows):
        print(f"  {path.name}: {frames} frames, {jank:.2f}% jank, p95 {p95} ms")
    for label, index, unit in (("jank", 1, "%"), ("p95", 2, " ms")):
        values = [row[index] for row in rows]
        print(f"  {label}: median {statistics.median(values):.2f}{unit}, "
              f"range {min(values):.2f}–{max(values):.2f}{unit}")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--baseline", nargs="+", type=Path, required=True)
    cli.add_argument("--candidate", nargs="+", type=Path)
    args = cli.parse_args()
    describe("Baseline", args.baseline)
    if args.candidate:
        describe("Candidate", args.candidate)
    if len(args.baseline) < 5 or not args.candidate or len(args.candidate) < 5:
        print("Exploratory data only; use >=5 alternating runs per APK on the same device.")

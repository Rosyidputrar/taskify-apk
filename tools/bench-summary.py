#!/usr/bin/env python3
"""Ringkas hasil Macrobenchmark (*-benchmarkData.json) menjadi tabel Markdown.

frameOverrunMs: negatif = frame selesai sebelum tenggat (mulus); positif = terlambat (jank).
Pakai: bench-summary.py <direktori-output> [direktori-pembanding]
"""
import glob
import json
import os
import sys


def load(root):
    rows = {}
    for path in glob.glob(os.path.join(root, "**", "*benchmarkData.json"), recursive=True):
        with open(path) as f:
            data = json.load(f)
        for b in data.get("benchmarks", []):
            name = b["name"]
            metrics = {**b.get("metrics", {}), **b.get("sampledMetrics", {})}
            rows[name] = metrics
    return rows


def pct(m, key, p):
    v = m.get(key)
    if not v:
        return None
    return v.get(p) if isinstance(v, dict) else None


def fmt(x):
    return "–" if x is None else f"{x:.1f}"


def main():
    cur = load(sys.argv[1])
    base = load(sys.argv[2]) if len(sys.argv) > 2 else {}
    if not cur:
        print("Tidak ada hasil benchmark.")
        return
    print("### Macrobenchmark — FrameTimingMetric (ms)\n")
    head = "| Alur | durasi CPU P50 | P90 | P99 | overrun P90 | overrun P99 |"
    if base:
        head += " overrun P99 sebelumnya |"
    print(head)
    print("|" + "---|" * (head.count("|") - 1))
    for name in sorted(cur):
        m = cur[name]
        line = f"| {name} | {fmt(pct(m, 'frameDurationCpuMs', 'P50'))} | {fmt(pct(m, 'frameDurationCpuMs', 'P90'))} | {fmt(pct(m, 'frameDurationCpuMs', 'P99'))} | {fmt(pct(m, 'frameOverrunMs', 'P90'))} | {fmt(pct(m, 'frameOverrunMs', 'P99'))} |"
        if base:
            line += f" {fmt(pct(base.get(name, {}), 'frameOverrunMs', 'P99'))} |"
        print(line)


if __name__ == "__main__":
    main()

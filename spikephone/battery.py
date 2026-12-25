"""THROWAWAY. Compares watch battery drain with and without the link, using only the part of each block before a screen was left. Usage: python battery.py <folder>"""
import glob, os, re, sys
from statistics import mean, stdev
tot = {}
for f in sorted(glob.glob(os.path.join(sys.argv[1], "battery-*.csv")), key=os.path.getmtime):
    t = open(f, encoding="utf-8").read(); left = [int(x) for x in re.findall(r"# (?:phone app )?left the screen at (\d+)", t)]
    stop = min(left + [9000]) / 20; kind = "with link" if "battery-link" in f else "without"
    pw = [tuple(map(int, m)) for m in re.findall(r"# power,(\d+),uAh=(-?\d+) uA=(-?\d+) pct=(\d+) plugged=(\d+) tempC10=(\d+)", t)]
    c = [p for p in pw if 10 <= p[0] <= stop and p[4] == 0]
    if "started off the screen" in t or len(c) < 12: print(os.path.basename(f), "unusable"); continue
    ma = [-p[2] / 1000 for p in c]; b = [mean(ma[i:i + 6]) for i in range(0, len(ma) - 5, 6)] # Half-minute averages, because neighbouring readings are alike.
    se = stdev(b) / len(b) ** .5; tot.setdefault(kind, []).append((mean(ma), se, stop / 60))
    print(f"{os.path.basename(f)}: {kind}, clean {stop / 60:.1f} min, mean {mean(ma):.1f} mA +/- {2 * se:.1f}, {c[0][3]}% to {c[-1][3]}%, {c[0][5] / 10:.1f} to {c[-1][5] / 10:.1f} C, half-minutes {[round(x) for x in b]}")
for k, v in tot.items():
    w = sum(x[2] for x in v); m = sum(x[0] * x[2] for x in v) / w; print(f"{k}: {m:.1f} mA over {w:.1f} clean min = {m / 4:.1f} mAh per 15 min = {m / 4 / 4.15:.1f}% of a 415 mAh battery, {m / 4.15:.0f}% an hour")

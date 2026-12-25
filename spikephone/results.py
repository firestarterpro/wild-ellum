"""THROWAWAY. Turns the watch's CSV files into the results table. Usage: python results.py <folder>"""
import glob, os, re, sys
print("| Run | Median | Slowest 5% start at | Worst | Lost | Screen left | uAh used | Minutes |\n| --- | --- | --- | --- | --- | --- | --- | --- |")
for f in sorted(glob.glob(os.path.join(sys.argv[1], "*.csv")), key=os.path.getmtime):
    t = open(f, encoding="utf-8").read(); rows = [l.split(",") for l in t.splitlines() if re.match(r"\d+,", l)]
    all_ms = [int(r[2]) / 1000 for r in rows]; ms = sorted(x for x in all_ms if x >= 0)
    power = [(int(a), int(u)) for a, u in re.findall(r"# power,(\d+),uAh=(-?\d+)", t)]; near = re.findall(r"nearby=(\w+)", t); left = re.search(r"paused (\d+)", t).group(1)
    at = lambda q: (lambda k: f"{ms[k]:.0f} ms" if k < len(ms) else "lost")(int((len(all_ms) - 1) * q)) # Lost messages count as the slowest.
    cell = [at(.5), at(.95), f"{ms[-1]:.0f} ms"] if ms else ["-"] * 3
    radio = {r[3] for r in rows if len(r) > 3 and r[2] != "-1"}
    lost = f"{len(all_ms) - len(ms)} of {len(all_ms)} ({re.search(r'failed (\d+)', t).group(1)} never sent)" if rows else "-"
    use = [str(power[0][1] - power[-1][1]), f"{(power[-1][0] - power[0][0]) / 60:.1f}"] if len(power) > 1 else ["-", "-"]
    pw = [tuple(map(int, m)) for m in re.findall(r"# power,(\d+),uAh=(-?\d+) uA=(-?\d+) pct=-?\d+ plugged=(-?\d+)", t)]
    steps = [abs(y[1] - x[1]) for x, y in zip(pw, pw[1:]) if y[1] != x[1]]
    if steps: use[0] += f" (smallest step {min(steps)}, mean current {sum(p[2] for p in pw) / len(pw):.0f} uA)"
    void = [w for w, b in (("plugged in", any(p[3] > 0 for p in pw)), ("no counter", any(p[1] <= 0 for p in pw)), ("left screen", int(left) > 0)) if b]
    if pw and void: use[0] = "VOID: " + ", ".join(void)
    print("| " + " | ".join([os.path.basename(f)[:-4] + f" (nearby {'/'.join(near)}, phone Bluetooth {'/'.join({'1': 'on', '2': 'off'}.get(x, '?') for x in sorted(radio)) or 'not recorded'})", *cell, lost, left, *use]) + " |")

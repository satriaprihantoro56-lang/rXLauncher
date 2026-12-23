#!/usr/bin/env python3
"""Ranks what goes to ARMSX2's GS instead of the native renderer, from a run log (build/run.log or adb logcat).

Reads two kinds of lines that hl_native.cpp already prints:
  [native] v250: 12 flushes, ... 456 to the GS frame buffer=400 DATE=56; 10 uploads, ...      (every logStats)
  [native-ui] v250 fbp=1c0 fbw=4 fpsm=0 prim=6 tme=1 zte=0 x12                                (HL_NATIVE_UI_DIAG=1, patch 0004)

  [survey] v250 fbp=70 fbw=8 fpsm=0 prim=6 tme=1 tpsm=0 zte=0 ztst=0 abe=1 ate=0 fge=0 n=900       (on with the native renderer)
    = vertices the game drew OUTSIDE a fight, per draw state: what to draw natively first for menu/HUD/campaign.

  [gsown] v250 fbp=70 fbw=8 ... n=900     same fields as [survey], from the own GS front end (recomp/android/gsown, HL_GS_OWN=survey).
    With --compare the two are put side by side: both count the vertices drawn outside a fight per draw state, from the same
    stream, by two different readers (hl_native::observe and hlgs::Frontend). Where they differ, one of them is wrong.

Usage: hl_fallback_report.py run.log [--scene NAME] [--compare]   |   hl_fallback_report.py --selftest
Use one log per scene (menu, HUD, campaign), so the numbers say which fallback to replace first.
"""
import re
import sys
from collections import Counter

NATIVE = re.compile(r"\[native\] v(\d+): .*? (\d+) to the GS((?: [^;]*?=\d+)*);")
ENTRY = re.compile(r"\s*([^=]+?)=(\d+)")
UI = re.compile(r"\[native-ui\] v(\d+) fbp=([0-9a-f]+) fbw=(\d+) fpsm=([0-9a-f]+) prim=(\d+) tme=(\d+) zte=(\d+) x(\d+)")


SURVEY = re.compile(r"\[survey\] v\d+ (fbp=[0-9a-f]+ fbw=\d+ fpsm=[0-9a-f]+ prim=\d+ tme=\d+ tpsm=[0-9a-f]+ zte=\d+ ztst=\d+ abe=\d+ ate=\d+ fge=\d+) n=(\d+)")


GSOWN = re.compile(SURVEY.pattern.replace(r"\[survey\]", r"\[gsown\]"))


def parse_survey(lines, pattern=SURVEY):
    states = Counter()
    for line in lines:
        m = pattern.search(line)
        if m:
            states[m.group(1)] += int(m.group(2))
    return states


def parse(lines):
    reasons, ui, total = Counter(), Counter(), 0
    for line in lines:
        m = NATIVE.search(line)
        if m:
            total += int(m.group(2))
            for name, n in ENTRY.findall(m.group(3)):
                reasons[name.strip()] += int(n)
            continue
        m = UI.search(line)
        if m:
            _, fbp, fbw, fpsm, prim, tme, zte, n = m.groups()
            ui[(fbp, int(fbw), fpsm, int(prim), int(tme), int(zte))] += int(n)
    return total, reasons, ui


def report_survey(states, out=sys.stdout):
    if not states:
        return
    whole = sum(states.values())
    print(f"draw states outside a fight ({whole} vertices):", file=out)
    for key, n in states.most_common(15):
        print(f"  {n:>9}  {100.0 * n / whole:5.1f}%  {key}", file=out)


def compare(lines, out=sys.stdout, tolerance=0.01):
    """hl_native's survey against the own front end's, per draw state. Returns the worst relative difference."""
    a, b = parse_survey(lines), parse_survey(lines, GSOWN)
    if not a or not b:
        print("compare: need both [survey] and [gsown] lines (run with HL_GS_OWN=survey and the native renderer on)", file=out)
        return None
    keys = set(a) | set(b)
    ta, tb = sum(a.values()), sum(b.values())
    print(f"outside a fight: [survey] {ta} vertices, [gsown] {tb} ({100.0 * (tb - ta) / max(ta, 1):+.2f}%)", file=out)
    rows = sorted(keys, key=lambda k: -abs(a[k] - b[k]))
    worst = 0.0
    shown = 0
    for k in rows:
        d = abs(a[k] - b[k]) / max(a[k], b[k], 1)
        worst = max(worst, d)
        if d > tolerance and shown < 15:
            print(f"  differs {100.0 * d:5.1f}%  survey={a[k]:>8} gsown={b[k]:>8}  {k}", file=out)
            shown += 1
    print(f"states: {len(keys)}, worst relative difference {100.0 * worst:.2f}% (tolerance {100.0 * tolerance:.0f}%): "
          + ("same reading" if worst <= tolerance else "READERS DISAGREE"), file=out)
    return worst


def report(total, reasons, ui, out=sys.stdout):
    print(f"tags to the GS: {total}", file=out)
    for name, n in reasons.most_common():
        print(f"  {name:<28} {n:>9}  {100.0 * n / max(total, 1):5.1f}%", file=out)
    if ui:
        print("by frame buffer (fbp fbw fpsm prim tme zte):", file=out)
        for key, n in ui.most_common(15):
            print("  fbp=%s fbw=%d fpsm=%s prim=%d tme=%d zte=%d  %d" % (*key, n), file=out)


SAMPLE = [
    "[native] v250: 100 flushes, 40 draws/f, 900 verts/f, 300 tris/f, 12 tags dropped, 500 to the GS frame buffer=400 prim type=60 DATE=40; 10 uploads, 2 new textures (7)",
    "[native] v500: 100 flushes, 40 draws/f, 900 verts/f, 300 tris/f, 12 tags dropped, 100 to the GS frame buffer=100; 10 uploads, 2 new textures (7)",
    "[native-ui] v250 fbp=1c0 fbw=4 fpsm=0 prim=6 tme=1 zte=0 x12",
    "[native-ui] v500 fbp=1c0 fbw=4 fpsm=0 prim=6 tme=1 zte=0 x8",
    "[native-ui] v500 fbp=70 fbw=8 fpsm=2 prim=6 tme=1 zte=0 x3",
    "[survey] v250 fbp=70 fbw=8 fpsm=0 prim=6 tme=1 tpsm=0 zte=0 ztst=0 abe=1 ate=0 fge=0 n=900",
    "[survey] v500 fbp=70 fbw=8 fpsm=0 prim=6 tme=1 tpsm=0 zte=0 ztst=0 abe=1 ate=0 fge=0 n=300",
    "[survey] v500 fbp=0 fbw=8 fpsm=0 prim=3 tme=1 tpsm=13 zte=1 ztst=2 abe=0 ate=0 fge=1 n=100",
    "unrelated line",
]


def selftest():
    total, reasons, ui = parse(SAMPLE)
    assert total == 600, total
    assert reasons["frame buffer"] == 500 and reasons["prim type"] == 60 and reasons["DATE"] == 40, reasons
    assert reasons.most_common(1)[0][0] == "frame buffer"
    assert ui[("1c0", 4, "0", 6, 1, 0)] == 20 and len(ui) == 2, ui
    st = parse_survey(SAMPLE)
    assert st.most_common(1)[0][1] == 1200 and sum(st.values()) == 1300, st
    both = SAMPLE + [l.replace("[survey]", "[gsown]") for l in SAMPLE if "[survey]" in l]
    import io
    buf = io.StringIO()
    assert compare(both, buf) == 0.0 and "same reading" in buf.getvalue(), buf.getvalue()
    skew = both[:-1] + ["[gsown] v500 fbp=0 fbw=8 fpsm=0 prim=3 tme=1 tpsm=13 zte=1 ztst=2 abe=0 ate=0 fge=1 n=50"]
    buf = io.StringIO()
    assert compare(skew, buf) == 0.5 and "READERS DISAGREE" in buf.getvalue(), buf.getvalue()
    assert compare(SAMPLE, io.StringIO()) is None
    print("hl_fallback_report: selftest OK")


if __name__ == "__main__":
    if "--selftest" in sys.argv:
        selftest()
        sys.exit(0)
    paths = [a for a in sys.argv[1:] if not a.startswith("--")]
    if not paths:
        sys.exit(__doc__)
    with open(paths[0], errors="replace") as f:
        lines = f.readlines()
    report(*parse(lines))
    report_survey(parse_survey(lines))
    if "--compare" in sys.argv:
        compare(lines)

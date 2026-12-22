"""How late the pattern film's poses are, and what leading them brings, from the PuckPose log (see PoseRecord.kt).

    adb shell setprop log.tag.PuckPose DEBUG     (then start PuckPhone and move the puck about)
    adb logcat -d -s PuckPose > pose.log
    python tools/pose_lag.py pose.log
"""
import argparse
import re
import sys
from pathlib import Path

import numpy as np

LINE = re.compile(r"PuckPose\s*(?:\(\s*\d+\))?\s*:\s+(\d+) ([01]) (.+)$")
GRID_MS = 10
SPAN_MS, MAX_GAP_MS, MAX_LEAD_MS = 60, 200, 150  # as PoseLead.kt
SLOW, FAST = 0.02, 0.06
SLOW_TURN, FAST_TURN = np.radians(8), np.radians(25)
MAX_M_PER_S, MAX_TURN_PER_S = 4.0, np.radians(1500)
LEADS_MS = (None, 50, 70, 100)
MOVING_M_PER_S, TURNING_PER_S = 0.08, np.radians(30)
# At rest: within this over the time around the frame, so that the poses' shake itself counts as rest
STILL_M, STILL_AROUND_MS = 0.003, 250


def read(path: Path) -> tuple[np.ndarray, np.ndarray]:
    """New poses (ms, x y z, quaternion) and the gyro's turns (ms, quaternion)."""
    poses, gyro = [], []
    raw = path.read_bytes()
    # Windows PowerShell's > writes UTF-16
    encoding = "utf-16" if raw[:2] in (b"\xff\xfe", b"\xfe\xff") else "utf-8"
    for line in raw.decode(encoding, errors="replace").splitlines():
        m = LINE.search(line)
        if not m:
            continue
        t, values = float(m[1]), [float(v) for v in m[3].split()]
        if m[2] == "1":
            poses.append([t, *values[:7]])
        if len(values) == 11:
            gyro.append([t, *values[7:]])
    return np.array(poses).reshape(-1, 8), np.array(gyro).reshape(-1, 5)


def multiply(a: np.ndarray, b: np.ndarray) -> np.ndarray:
    ax, ay, az, aw = np.moveaxis(a, -1, 0)
    bx, by, bz, bw = np.moveaxis(b, -1, 0)
    return np.stack([aw * bx + ax * bw + ay * bz - az * by, aw * by - ax * bz + ay * bw + az * bx,
                     aw * bz + ax * by - ay * bx + az * bw, aw * bw - ax * bx - ay * by - az * bz], axis=-1)


def turn_between(a: np.ndarray, b: np.ndarray) -> np.ndarray:
    """From a to b, as axis times angle (rad) in a's own axes."""
    q = multiply(a * [-1, -1, -1, 1], b)
    q = q * np.where(q[..., 3:] < 0, -1, 1)
    sine = np.linalg.norm(q[..., :3], axis=-1, keepdims=True)
    return q[..., :3] * 2 * np.arctan2(sine, q[..., 3:]) / np.maximum(sine, 1e-9)


def turned(q: np.ndarray, v: np.ndarray) -> np.ndarray:
    angle = np.linalg.norm(v, axis=-1, keepdims=True)
    return multiply(q, np.concatenate([v * np.sin(angle / 2) / np.maximum(angle, 1e-9), np.cos(angle / 2)], axis=-1))


def turn_speed(t: np.ndarray, q: np.ndarray, grid: np.ndarray) -> np.ndarray:
    """rad/s over about SPAN_MS around each moment of the grid; NaN across gaps."""
    before = np.clip(np.searchsorted(t, grid - SPAN_MS / 2, "right") - 1, 0, len(t) - 1)
    after = np.clip(np.searchsorted(t, grid + SPAN_MS / 2), 0, len(t) - 1)
    dt = t[after] - t[before]
    speed = np.linalg.norm(turn_between(q[before], q[after]), axis=-1) / np.maximum(dt, 1) * 1000
    return np.where((dt > 0) & (dt < MAX_GAP_MS), speed, np.nan)


def lag_to_gyro(poses: np.ndarray, gyro: np.ndarray) -> None:
    if len(gyro) < 100:
        return print("gyro: not recorded")
    grid = np.arange(poses[0, 0], poses[-1, 0], GRID_MS)
    film = turn_speed(poses[:, 0], poses[:, 4:], grid)
    scores = []
    for lag in range(-50, 251, GRID_MS):
        puck = turn_speed(gyro[:, 0], gyro[:, 1:], grid - lag)
        ok = np.isfinite(film) & np.isfinite(puck)
        varied = ok.sum() > 100 and film[ok].std() > 0 and puck[ok].std() > 0
        scores.append((np.corrcoef(film[ok], puck[ok])[0, 1] if varied else 0.0, lag))
    best, lag = max(scores)
    print(f"gyro: the poses arrive {lag} ms after the puck turned (correlation {best:.2f})"
          if best > 0.8 else f"gyro: does not turn with the film (best correlation {best:.2f}): the film is not on the puck?")


def broken(poses: np.ndarray) -> np.ndarray:
    """Between each pose and the next: too long, or too far to be the hand's movement."""
    dt = np.diff(poses[:, 0])
    metres = np.linalg.norm(np.diff(poses[:, 1:4], axis=0), axis=-1)
    radians = np.linalg.norm(turn_between(poses[:-1, 4:], poses[1:, 4:]), axis=-1)
    return (dt > MAX_GAP_MS) | (metres * 1000 / dt > MAX_M_PER_S) | (radians * 1000 / dt > MAX_TURN_PER_S)


def drawn(poses: np.ndarray, at: np.ndarray, lead_ms: float | None) -> tuple[np.ndarray, np.ndarray]:
    """What the app would draw at each moment, as PoseLead does; lead None: the last pose as it is."""
    t = poses[:, 0]
    i = np.searchsorted(t, at, "right") - 1
    place, turn = poses[i, 1:4], poses[i, 4:]
    if lead_ms is None:
        return place, turn
    j = np.maximum(np.searchsorted(t, t[i] - SPAN_MS, "right") - 1, 0)
    dt = np.maximum(t[i] - t[j], 1)[:, None] / 1000
    # PoseLead starts again after a gap or a jump
    breaks = np.cumsum(np.concatenate([[False], broken(poses)]))
    usable = (breaks[i] == breaks[j])[:, None]
    velocity = np.where(usable, (place - poses[j, 1:4]) / dt, 0)
    spin = np.where(usable, turn_between(poses[j, 4:], turn) / dt, 0)
    ahead = np.clip(at + lead_ms - t[i], 0, MAX_LEAD_MS)[:, None] / 1000
    share = lambda v, slow, fast: np.clip((np.linalg.norm(v, axis=-1, keepdims=True) - slow) / (fast - slow), 0, 1)
    return (place + velocity * share(velocity, SLOW, FAST) * ahead,
            turned(turn, spin * share(spin, SLOW_TURN, FAST_TURN) * ahead))


def is_still(poses: np.ndarray, at: np.ndarray) -> np.ndarray:
    first = np.searchsorted(poses[:, 0], at - STILL_AROUND_MS)
    last = np.searchsorted(poses[:, 0], at + STILL_AROUND_MS)
    return np.array([b - a > 5 and np.linalg.norm(np.ptp(poses[a:b, 1:4], axis=0)) < STILL_M for a, b in zip(first, last)])


def compare(poses: np.ndarray) -> None:
    """If what is seen at a moment is the pose that arrives `late` ms after it: how far off is what is drawn then."""
    t = poses[:, 0]
    speeds = np.linalg.norm(np.diff(poses[:, 1:4], axis=0), axis=-1) / np.diff(t) * 1000
    turns = np.linalg.norm(turn_between(poses[:-1, 4:], poses[1:, 4:]), axis=-1) / np.diff(t) * 1000
    breaks = broken(poses)
    frames = np.arange(t[0] + 300, t[-1] - 300, 1000 / 72)
    i = np.searchsorted(t, frames, "right") - 1
    at_rest = is_still(poses, frames)
    print("late ms  lead ms   moving mm (worst 5%)   turning deg   stopping mm   at rest mm: off / from frame to frame")
    for late in (50, 70, 90, 110):
        k = np.searchsorted(t, frames + late)
        w = ((frames + late - t[k - 1]) / (t[k] - t[k - 1]))[:, None]
        truth = poses[k - 1, 1:4] * (1 - w) + poses[k, 1:4] * w
        truth_turn = turned(poses[k - 1, 4:], turn_between(poses[k - 1, 4:], poses[k, 4:]) * w)
        ok = ~breaks[k - 1] & (t[k] - t[k - 1] < 100) & (frames - t[i] < 100)
        groups = {"moving": ok & (speeds[k - 1] > MOVING_M_PER_S), "turning": ok & (turns[k - 1] > TURNING_PER_S),
                  "stopping": ok & (speeds[i - 1] > 0.15) & (speeds[k - 1] < 0.05), "rest": ok & at_rest}
        if late == 50:
            print("frames: " + ", ".join(f"{name} {g.sum()}" for name, g in groups.items()))
        for lead in LEADS_MS:
            place, turn = drawn(poses, frames, lead)
            off = np.linalg.norm(place - truth, axis=-1) * 1000
            deg = np.degrees(np.linalg.norm(turn_between(turn, truth_turn), axis=-1))
            steps = np.concatenate([[0], np.linalg.norm(np.diff(place, axis=0), axis=-1)]) * 1000
            mean = lambda values, group: f"{values[groups[group]].mean():.2f}" if groups[group].any() else "-"
            worst = f"{np.percentile(off[groups['moving']], 95):.1f}" if groups["moving"].any() else "-"
            print(f"{late:7d}  {'none' if lead is None else lead:>7}   {mean(off, 'moving'):>9} ({worst:>5})   {mean(deg, 'turning'):>13}"
                  f"   {mean(off, 'stopping'):>11}   {mean(off, 'rest'):>10} / {mean(steps, 'rest')}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("log", type=Path)
    poses, gyro = read(parser.parse_args().log)
    if len(poses) < 50:
        print(f"only {len(poses)} poses in the log", file=sys.stderr)
        return 1
    gaps = np.diff(poses[:, 0])
    print(f"{len(poses)} poses over {(poses[-1, 0] - poses[0, 0]) / 1000:.0f} s, every {np.median(gaps):.0f} ms (median)")
    lag_to_gyro(poses, gyro)
    compare(poses)
    return 0


if __name__ == "__main__":
    sys.exit(main())

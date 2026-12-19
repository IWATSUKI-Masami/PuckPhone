"""Original patterns for the puck film, to be tracked as they are (no ArUco).

Shapes are in mm on a FRAME_W x FRAME_H frame (the largest film outline). A smaller outline shows
the middle of the same frame, so one reference image serves every size. The same shapes draw the
PDF (make_puck_film.py) and the reference images to match camera frames against (render()).

What a pattern needs to be trackable: different everywhere (no repeats), not the same turned
180 degrees, high-contrast spots or corners spread over the whole face, and big enough parts for
the glasses' camera to resolve at arm's length (about 1.5 mm and up).
"""
import math
import random
from dataclasses import dataclass

import numpy as np
import cv2

FRAME_W, FRAME_H = 60.0, 133.0


@dataclass(frozen=True)
class Circle:
    x: float
    y: float
    r: float
    grey: float


@dataclass(frozen=True)
class Polygon:
    points: tuple[tuple[float, float], ...]
    grey: float


@dataclass(frozen=True)
class Pattern:
    name: str
    title: str
    background: float  # grey, 0 black .. 1 white
    shapes: tuple


def _scatter(rng: random.Random, count: int, gap: float, sizes: list[float]) -> list[tuple[float, float, float]]:
    """Spots that keep at least `gap` mm of background between them (dart throwing)."""
    spots: list[tuple[float, float, float]] = []
    for _ in range(count * 60):
        if len(spots) >= count:
            break
        r = rng.choice(sizes)
        x = rng.uniform(r + 1, FRAME_W - r - 1)
        y = rng.uniform(r + 1, FRAME_H - r - 1)
        if all(math.hypot(x - sx, y - sy) >= r + sr + gap for sx, sy, sr in spots):
            spots.append((x, y, r))
    return spots


def starry(seed: int = 11) -> Pattern:
    """White dots of four sizes and a few four-point sparkles on black."""
    rng = random.Random(seed)
    shapes: list = []
    for x, y, r in _scatter(rng, 170, gap=1.6, sizes=[0.8, 1.1, 1.5, 2.0, 2.6]):
        if r >= 2.6 and rng.random() < 0.5:
            a, b = r * 1.5, r * 0.38  # a sparkle: long arms, narrow waist
            t = rng.uniform(0, math.pi / 4)
            pts = []
            for i in range(8):
                rad = a if i % 2 == 0 else b
                ang = t + i * math.pi / 4
                pts.append((x + rad * math.cos(ang), y + rad * math.sin(ang)))
            shapes.append(Polygon(tuple(pts), 1.0))
        else:
            shapes.append(Circle(x, y, r, 1.0))
    return Pattern("starry", "Starry (white dots on black)", 0.0, tuple(shapes))


def terrazzo(seed: int = 23) -> Pattern:
    """Black and dark grey chips, irregular polygons, on white."""
    rng = random.Random(seed)
    shapes: list = []
    for x, y, r in _scatter(rng, 120, gap=1.4, sizes=[1.4, 1.9, 2.5, 3.2, 4.0]):
        n = rng.randint(4, 7)
        t = rng.uniform(0, 2 * math.pi)
        pts = tuple(
            (x + r * rng.uniform(0.55, 1.0) * math.cos(t + i * 2 * math.pi / n),
             y + r * rng.uniform(0.55, 1.0) * math.sin(t + i * 2 * math.pi / n))
            for i in range(n)
        )
        shapes.append(Polygon(pts, rng.choice([0.0, 0.0, 0.3])))
    return Pattern("terrazzo", "Terrazzo (dark chips on white)", 1.0, tuple(shapes))


PATTERNS = (starry(), terrazzo())


def render(pattern: Pattern, px_per_mm: float, w: float = FRAME_W, h: float = FRAME_H) -> np.ndarray:
    """The middle w x h mm of the pattern as a grey image, for matching (white = 255)."""
    ox, oy = (FRAME_W - w) / 2, (FRAME_H - h) / 2
    img = np.full((round(h * px_per_mm), round(w * px_per_mm)), round(pattern.background * 255), np.uint8)
    shift = 4  # sub-pixel drawing
    f = px_per_mm * (1 << shift)
    for s in pattern.shapes:
        grey = round(s.grey * 255)
        if isinstance(s, Circle):
            cv2.circle(img, (round((s.x - ox) * f), round((s.y - oy) * f)), round(s.r * f), grey, -1, cv2.LINE_AA, shift)
        else:
            pts = np.array([[round((x - ox) * f), round((y - oy) * f)] for x, y in s.points], np.int32)
            cv2.fillPoly(img, [pts], grey, cv2.LINE_AA, shift)
    return img

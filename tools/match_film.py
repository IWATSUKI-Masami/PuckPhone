"""Finds the puck film in camera images, to compare the original patterns with the ArUco film.

    python tools/match_film.py simulate            # synthetic camera views, all films, a table
    python tools/match_film.py image <file> <film>  # one real frame; film = aruco, starry or terrazzo
    python tools/match_film.py video <file> <film>  # every 5th frame of a recording: how often found

Original patterns are found by matching SIFT features against the reference image
(docs/film_patterns/<name>.png, from film_patterns.render) and fitting a homography with RANSAC.
The ArUco film is found by its markers; every corner found feeds one homography (as a board).
Either way the result is the film's four corners in the image.
"""
import math
import sys
from dataclasses import dataclass

import cv2
import numpy as np

import film_patterns as fp

PX_PER_MM = 10.0  # reference images
FILM_W, FILM_H = 58.0, 131.0
ARUCO_COLUMNS, ARUCO_ROWS, ARUCO_SIZE, ARUCO_FIRST = 2, 5, 21.0, 24
MIN_INLIERS = 12


@dataclass
class Found:
    corners: np.ndarray | None  # 4 x 2, film's top-left, top-right, bottom-right, bottom-left
    support: int  # inlier matches, or marker corners used


def film_corners_mm() -> np.ndarray:
    return np.array([[0, 0], [FILM_W, 0], [FILM_W, FILM_H], [0, FILM_H]], np.float32)


# --- ArUco film

def aruco_board() -> dict[int, np.ndarray]:
    """Each marker's corners on the film, mm (same layout as make_puck_film.MAIN)."""
    gap = ARUCO_SIZE / 6
    width = ARUCO_COLUMNS * ARUCO_SIZE + (ARUCO_COLUMNS - 1) * gap
    height = ARUCO_ROWS * ARUCO_SIZE + (ARUCO_ROWS - 1) * gap
    left, top = (FILM_W - width) / 2, (FILM_H - height) / 2
    board = {}
    for i in range(ARUCO_COLUMNS * ARUCO_ROWS):
        row, col = divmod(i, ARUCO_COLUMNS)
        x, y = left + col * (ARUCO_SIZE + gap), top + row * (ARUCO_SIZE + gap)
        s = ARUCO_SIZE
        board[ARUCO_FIRST + i] = np.array([[x, y], [x + s, y], [x + s, y + s], [x, y + s]], np.float32)
    return board


def render_aruco() -> np.ndarray:
    dictionary = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_100)
    img = np.full((round(FILM_H * PX_PER_MM), round(FILM_W * PX_PER_MM)), 255, np.uint8)
    for marker_id, c in aruco_board().items():
        side = round(ARUCO_SIZE * PX_PER_MM)
        m = cv2.aruco.generateImageMarker(dictionary, marker_id, side)
        x, y = round(c[0][0] * PX_PER_MM), round(c[0][1] * PX_PER_MM)
        img[y:y + side, x:x + side] = m
    return img


class ArucoFinder:
    def __init__(self) -> None:
        params = cv2.aruco.DetectorParameters()
        params.cornerRefinementMethod = cv2.aruco.CORNER_REFINE_SUBPIX
        self.detector = cv2.aruco.ArucoDetector(cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_100), params)
        self.board = aruco_board()

    def find(self, grey: np.ndarray) -> Found:
        corners, ids, _ = self.detector.detectMarkers(grey)
        if ids is None:
            return Found(None, 0)
        src, dst = [], []
        for c, i in zip(corners, ids.flatten()):
            if int(i) in self.board:
                src.append(self.board[int(i)])
                dst.append(c.reshape(4, 2))
        if len(src) < 1:
            return Found(None, 0)
        h, _ = cv2.findHomography(np.concatenate(src), np.concatenate(dst))
        if h is None:
            return Found(None, 0)
        return Found(cv2.perspectiveTransform(film_corners_mm()[None], h)[0], 4 * len(src))


# --- original patterns

class PatternFinder:
    def __init__(self, reference: np.ndarray) -> None:
        self.sift = cv2.SIFT_create(nfeatures=3000)
        self.ref_points, self.ref_desc = self.sift.detectAndCompute(reference, None)
        self.matcher = cv2.BFMatcher(cv2.NORM_L2)

    def find(self, grey: np.ndarray) -> Found:
        points, desc = self.sift.detectAndCompute(grey, None)
        if desc is None or len(points) < MIN_INLIERS:
            return Found(None, 0)
        pairs = self.matcher.knnMatch(self.ref_desc, desc, k=2)
        good = [m for m, n in (p for p in pairs if len(p) == 2) if m.distance < 0.8 * n.distance]
        if len(good) < MIN_INLIERS:
            return Found(None, len(good))
        src = np.float32([self.ref_points[m.queryIdx].pt for m in good]) / PX_PER_MM
        dst = np.float32([points[m.trainIdx].pt for m in good])
        h, mask = cv2.findHomography(src, dst, cv2.RANSAC, 3.0)
        inliers = int(mask.sum()) if mask is not None else 0
        if h is None or inliers < MIN_INLIERS:
            return Found(None, inliers)
        return Found(cv2.perspectiveTransform(film_corners_mm()[None], h)[0], inliers)


def reference(film: str) -> np.ndarray:
    if film == "aruco":
        return render_aruco()
    pattern = next(p for p in fp.PATTERNS if p.name == film)
    return fp.render(pattern, PX_PER_MM, FILM_W, FILM_H)


def finder(film: str):
    return ArucoFinder() if film == "aruco" else PatternFinder(reference(film))


# --- synthetic camera views

@dataclass(frozen=True)
class View:
    film_px: float  # how tall the film looks, px (about 210 px at 40 cm for a 1280 px, 90 degree camera)
    tilt_x: float  # degrees
    tilt_y: float
    roll: float
    thumb: bool


def synthesize(ref: np.ndarray, view: View, rng: np.random.Generator) -> tuple[np.ndarray, np.ndarray]:
    """A 640 x 480 camera frame of the film, and where its corners truly are."""
    w, h = 640, 480
    f = 500.0
    z = f * FILM_H / view.film_px
    rx, ry, rz = (math.radians(a) for a in (view.tilt_x, view.tilt_y, view.roll))
    rot = cv2.Rodrigues(np.array([rx, ry, rz]))[0]
    mm = film_corners_mm() - [FILM_W / 2, FILM_H / 2]
    pts3 = np.c_[mm, np.zeros(4)] @ rot.T + [0, 0, z]
    img_pts = (pts3[:, :2] / pts3[:, 2:3] * f + [w / 2, h / 2]).astype(np.float32)
    src = film_corners_mm() * PX_PER_MM
    hom = cv2.getPerspectiveTransform(src.astype(np.float32), img_pts)
    film = ref.copy()
    if view.thumb:  # a thumb over the lower middle of the film
        cv2.ellipse(film, (round(FILM_W * 0.55 * PX_PER_MM), round(FILM_H * 0.68 * PX_PER_MM)),
                    (round(11 * PX_PER_MM), round(16 * PX_PER_MM)), 20, 0, 360, 150, -1)
    frame = np.full((h, w), 70, np.uint8)  # the room and the hand, dim
    warped = cv2.warpPerspective(film, hom, (w, h), flags=cv2.INTER_AREA)
    mask = cv2.warpPerspective(np.full_like(film, 255), hom, (w, h))
    frame = np.where(mask > 127, warped, frame)
    frame = cv2.GaussianBlur(frame, (0, 0), 1.0)
    frame = np.clip(frame.astype(np.float32) * 0.85 + 15 + rng.normal(0, 6, frame.shape), 0, 255).astype(np.uint8)
    return frame, img_pts


def simulate() -> None:
    views = [
        View(film_px, tx, ty, roll, thumb)
        for film_px in (300, 210, 150, 110)
        for tx, ty, roll in ((0, 0, 0), (35, 0, 15), (20, 30, -25))
        for thumb in (False, True)
    ]
    rng = np.random.default_rng(1)
    print(f"{'film':10} {'film px':>7}  found      corner error px (median, worst)")
    for film in ("aruco", "starry", "terrazzo"):
        ref = reference(film)
        find = finder(film)
        for film_px in (300, 210, 150, 110):
            errors, found = [], 0
            subset = [v for v in views if v.film_px == film_px]
            for v in subset:
                frame, truth = synthesize(ref, v, rng)
                r = find.find(frame)
                if r.corners is not None:
                    e = float(np.linalg.norm(r.corners - truth, axis=1).max())
                    if e < 0.2 * film_px:  # a wild homography counts as not found
                        found += 1
                        errors.append(e)
            med = f"{np.median(errors):5.2f}, {max(errors):5.2f}" if errors else "  -"
            print(f"{film:10} {film_px:>7}  {found:>2}/{len(subset):<2}       {med}")


def main() -> None:
    mode = sys.argv[1] if len(sys.argv) > 1 else "simulate"
    if mode == "simulate":
        simulate()
    elif mode == "image":
        grey = cv2.imread(sys.argv[2], cv2.IMREAD_GRAYSCALE)
        r = finder(sys.argv[3]).find(grey)
        print("not found" if r.corners is None else f"found, support {r.support}, corners {r.corners.round(1).tolist()}")
    elif mode == "video":
        find = finder(sys.argv[3])
        cap = cv2.VideoCapture(sys.argv[2])
        n = hits = 0
        i = 0
        while True:
            ok, frame = cap.read()
            if not ok:
                break
            if i % 5 == 0:
                n += 1
                hits += find.find(cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)).corners is not None
            i += 1
        print(f"found in {hits}/{n} frames")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()

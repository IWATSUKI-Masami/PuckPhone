"""Finds the puck film in camera images, to compare the original patterns with the ArUco film.

    python tools/match_film.py simulate                     # synthetic camera views, all films, a table
    python tools/match_film.py image <file> <film> [lens]    # one frame; film = aruco, back, starry or terrazzo
    python tools/match_film.py frames <folder> <film> [lens] # the host's saved frames: found, error, jitter
    python tools/match_film.py video <file> <film> [lens]    # every 5th frame of a video

With a lens (lens.json from the AuraCalib app, or its tools/calibrate_lens.py) it also gives the puck's 3D pose (solvePnP on every
point found), the reprojection error, and how much the pose jumps between frames while the puck is
held still: the jitter the screen drawn on the puck would show.

Original patterns are found by matching SIFT features against the reference image
(docs/film_patterns/<name>.png, from film_patterns.render) and fitting a homography with RANSAC.
The ArUco films are found by their markers; every corner found feeds one homography (as a board).
"aruco" is the front film (make_puck_film.MAIN, 58 x 131 mm), "back" the back face's (make_puck_film.BACK,
the middle size, 63 x 138 mm; only the markers' places matter for the pose, not the outline cut).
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
MIN_INLIERS = 12


@dataclass(frozen=True)
class ArucoLayout:
    """Markers in a grid centred on a film of w x h mm (as make_puck_film.Tiling places them)."""
    w: float
    h: float
    columns: int
    rows: int
    size: float
    first_id: int


ARUCO_LAYOUTS = {
    "aruco": ArucoLayout(FILM_W, FILM_H, 2, 5, 21.0, 24),
    "back": ArucoLayout(63.0, 138.0, 2, 4, 24.0, 80),
}


def film_size(film: str) -> tuple[float, float]:
    layout = ARUCO_LAYOUTS.get(film)
    return (layout.w, layout.h) if layout else (FILM_W, FILM_H)


@dataclass
class Found:
    corners: np.ndarray | None  # 4 x 2, film's top-left, top-right, bottom-right, bottom-left
    support: int  # inlier matches, or marker corners used
    film_mm: np.ndarray | None = None  # N x 2, the points used, on the film
    image_px: np.ndarray | None = None  # N x 2, where they are in the image
    size_mm: tuple[float, float] = (FILM_W, FILM_H)  # the film's, for its middle


@dataclass
class Pose:
    rvec: np.ndarray
    tvec: np.ndarray  # mm, of the film's top-left corner
    rms_px: float
    size_mm: tuple[float, float] = (FILM_W, FILM_H)

    @property
    def distance_mm(self) -> float:
        centre = cv2.Rodrigues(self.rvec)[0] @ [self.size_mm[0] / 2, self.size_mm[1] / 2, 0] + self.tvec.ravel()
        return float(np.linalg.norm(centre))


def load_lens(path: str) -> tuple[np.ndarray, np.ndarray]:
    import json
    lens = json.load(open(path, encoding="utf-8"))
    return np.array(lens["cameraMatrix"], float), np.array(lens["distortion"], float)


def pose(found: Found, k: np.ndarray, dist: np.ndarray) -> Pose | None:
    """The film's pose from every point found, and how well it reprojects."""
    if found.film_mm is None or len(found.film_mm) < 6:
        return None
    obj = np.c_[found.film_mm, np.zeros(len(found.film_mm))].astype(np.float64)
    img = found.image_px.astype(np.float64)
    ok, rvec, tvec = cv2.solvePnP(obj, img, k, dist, flags=cv2.SOLVEPNP_IPPE)
    if not ok:
        return None
    rvec, tvec = cv2.solvePnPRefineLM(obj, img, k, dist, rvec, tvec)
    proj, _ = cv2.projectPoints(obj, rvec, tvec, k, dist)
    rms = float(np.sqrt(np.mean(np.sum((proj.reshape(-1, 2) - img) ** 2, axis=1))))
    return Pose(rvec, tvec, rms, found.size_mm)


def angle_deg(a: np.ndarray, b: np.ndarray) -> float:
    r = cv2.Rodrigues(a)[0].T @ cv2.Rodrigues(b)[0]
    return float(np.degrees(np.arccos(np.clip((np.trace(r) - 1) / 2, -1, 1))))


def film_corners_mm(w: float = FILM_W, h: float = FILM_H) -> np.ndarray:
    return np.array([[0, 0], [w, 0], [w, h], [0, h]], np.float32)


# --- ArUco film

def aruco_board(layout: ArucoLayout) -> dict[int, np.ndarray]:
    """Each marker's corners on the film, mm (same layout as make_puck_film's tilings)."""
    s = layout.size
    gap = s / 6
    width = layout.columns * s + (layout.columns - 1) * gap
    height = layout.rows * s + (layout.rows - 1) * gap
    left, top = (layout.w - width) / 2, (layout.h - height) / 2
    board = {}
    for i in range(layout.columns * layout.rows):
        row, col = divmod(i, layout.columns)
        x, y = left + col * (s + gap), top + row * (s + gap)
        board[layout.first_id + i] = np.array([[x, y], [x + s, y], [x + s, y + s], [x, y + s]], np.float32)
    return board


def render_aruco(layout: ArucoLayout) -> np.ndarray:
    dictionary = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_100)
    img = np.full((round(layout.h * PX_PER_MM), round(layout.w * PX_PER_MM)), 255, np.uint8)
    for marker_id, c in aruco_board(layout).items():
        side = round(layout.size * PX_PER_MM)
        m = cv2.aruco.generateImageMarker(dictionary, marker_id, side)
        x, y = round(c[0][0] * PX_PER_MM), round(c[0][1] * PX_PER_MM)
        img[y:y + side, x:x + side] = m
    return img


class ArucoFinder:
    def __init__(self, layout: ArucoLayout) -> None:
        params = cv2.aruco.DetectorParameters()
        params.cornerRefinementMethod = cv2.aruco.CORNER_REFINE_SUBPIX
        self.detector = cv2.aruco.ArucoDetector(cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_100), params)
        self.board = aruco_board(layout)
        self.corners = film_corners_mm(layout.w, layout.h)
        self.size = (layout.w, layout.h)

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
        film, image = np.concatenate(src), np.concatenate(dst)
        h, _ = cv2.findHomography(film, image)
        if h is None:
            return Found(None, 0)
        return Found(cv2.perspectiveTransform(self.corners[None], h)[0], 4 * len(src), film, image, self.size)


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
        keep = mask.ravel().astype(bool)
        return Found(cv2.perspectiveTransform(film_corners_mm()[None], h)[0], inliers, src[keep], dst[keep])


def reference(film: str) -> np.ndarray:
    if film in ARUCO_LAYOUTS:
        return render_aruco(ARUCO_LAYOUTS[film])
    pattern = next(p for p in fp.PATTERNS if p.name == film)
    return fp.render(pattern, PX_PER_MM, FILM_W, FILM_H)


def finder(film: str):
    return ArucoFinder(ARUCO_LAYOUTS[film]) if film in ARUCO_LAYOUTS else PatternFinder(reference(film))


# --- synthetic camera views

@dataclass(frozen=True)
class View:
    film_px: float  # how tall the film looks, px (about 210 px at 40 cm for a 1280 px, 90 degree camera)
    tilt_x: float  # degrees
    tilt_y: float
    roll: float
    thumb: bool


SIM_K = np.array([[500.0, 0, 320], [0, 500.0, 240], [0, 0, 1]])


def synthesize(ref: np.ndarray, view: View, rng: np.random.Generator,
               film_w: float = FILM_W, film_h: float = FILM_H) -> tuple[np.ndarray, np.ndarray, Pose]:
    """A 640 x 480 camera frame of the film, where its corners truly are, and its true pose."""
    w, h = 640, 480
    f = 500.0
    z = f * film_h / view.film_px
    rx, ry, rz = (math.radians(a) for a in (view.tilt_x, view.tilt_y, view.roll))
    rot = cv2.Rodrigues(np.array([rx, ry, rz]))[0]
    mm = film_corners_mm(film_w, film_h) - [film_w / 2, film_h / 2]
    pts3 = np.c_[mm, np.zeros(4)] @ rot.T + [0, 0, z]
    img_pts = (pts3[:, :2] / pts3[:, 2:3] * f + [w / 2, h / 2]).astype(np.float32)
    src = film_corners_mm(film_w, film_h) * PX_PER_MM
    hom = cv2.getPerspectiveTransform(src.astype(np.float32), img_pts)
    film = ref.copy()
    if view.thumb:  # a thumb over the lower middle of the film
        cv2.ellipse(film, (round(film_w * 0.55 * PX_PER_MM), round(film_h * 0.68 * PX_PER_MM)),
                    (round(11 * PX_PER_MM), round(16 * PX_PER_MM)), 20, 0, 360, 150, -1)
    frame = np.full((h, w), 70, np.uint8)  # the room and the hand, dim
    warped = cv2.warpPerspective(film, hom, (w, h), flags=cv2.INTER_AREA)
    mask = cv2.warpPerspective(np.full_like(film, 255), hom, (w, h))
    frame = np.where(mask > 127, warped, frame)
    frame = cv2.GaussianBlur(frame, (0, 0), 1.0)
    frame = np.clip(frame.astype(np.float32) * 0.85 + 15 + rng.normal(0, 6, frame.shape), 0, 255).astype(np.uint8)
    truth = Pose(cv2.Rodrigues(rot)[0], (rot @ [-film_w / 2, -film_h / 2, 0] + [0, 0, z]).reshape(3, 1), 0.0)
    return frame, img_pts, truth


def simulate() -> None:
    views = [
        View(film_px, tx, ty, roll, thumb)
        for film_px in (300, 210, 150, 110)
        for tx, ty, roll in ((0, 0, 0), (35, 0, 15), (20, 30, -25))
        for thumb in (False, True)
    ]
    rng = np.random.default_rng(1)
    no_dist = np.zeros(5)
    print(f"{'film':10} {'film px':>7} {'dist mm':>7}  found   corner px (median, worst)   pose: mm, deg (median, worst)")
    for film in ("aruco", "back", "starry", "terrazzo"):
        ref = reference(film)
        find = finder(film)
        fw, fh = film_size(film)
        for film_px in (300, 210, 150, 110):
            errors, moves, turns, found = [], [], [], 0
            subset = [v for v in views if v.film_px == film_px]
            for v in subset:
                frame, corners, truth = synthesize(ref, v, rng, fw, fh)
                r = find.find(frame)
                if r.corners is None:
                    continue
                e = float(np.linalg.norm(r.corners - corners, axis=1).max())
                if e >= 0.2 * film_px:  # a wild homography counts as not found
                    continue
                found += 1
                errors.append(e)
                p = pose(r, SIM_K, no_dist)
                if p is not None:
                    moves.append(float(np.linalg.norm(p.tvec - truth.tvec)))
                    turns.append(angle_deg(p.rvec, truth.rvec))
            z = SIM_K[0, 0] * fh / film_px
            med = f"{np.median(errors):5.2f}, {max(errors):5.2f}" if errors else "    -       "
            pz = f"{np.median(moves):5.1f}, {max(moves):5.1f};  {np.median(turns):4.2f}, {max(turns):4.2f}" if moves else "-"
            print(f"{film:10} {film_px:>7} {z:7.0f}  {found:>2}/{len(subset):<2}   {med}              {pz}")


def frames_of(path: str, is_video: bool):
    if not is_video:
        import glob
        for f in sorted(glob.glob(f"{path}/frame_*.jpg")):
            yield f.replace("\\", "/").split("/")[-1], cv2.imread(f, cv2.IMREAD_GRAYSCALE)
        return
    cap = cv2.VideoCapture(path)
    i = 0
    while True:
        ok, frame = cap.read()
        if not ok:
            return
        if i % 5 == 0:
            yield f"frame {i}", cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
        i += 1


def track(path: str, film: str, lens: str | None, is_video: bool) -> None:
    """Every frame: found or not, support, and with a lens the pose, its error and the jump from the last frame."""
    find = finder(film)
    k, dist = load_lens(lens) if lens else (None, None)
    rows, last = [], None
    for name, grey in frames_of(path, is_video):
        r = find.find(grey)
        row = {"frame": name, "found": r.corners is not None, "support": r.support}
        p = pose(r, k, dist) if (r.corners is not None and k is not None) else None
        if p is not None:
            row.update(distance_mm=p.distance_mm, rms_px=p.rms_px)
            if last is not None:
                row.update(jump_mm=float(np.linalg.norm(p.tvec - last.tvec)), jump_deg=angle_deg(p.rvec, last.rvec))
        last = p
        rows.append(row)
    if not rows:
        raise SystemExit(f"no frames in {path}")
    out = f"{path.rstrip('/')}_{film}.csv" if is_video else f"{path.rstrip('/')}/track_{film}.csv"
    keys = ["frame", "found", "support", "distance_mm", "rms_px", "jump_mm", "jump_deg"]
    with open(out, "w", encoding="utf-8") as f:
        f.write(",".join(keys) + "\n")
        for row in rows:
            f.write(",".join(str(row.get(key, "")) for key in keys) + "\n")
    found = [row for row in rows if row["found"]]
    print(f"{film}: found in {len(found)}/{len(rows)} frames ({100 * len(found) / len(rows):.0f} %), median support "
          f"{np.median([row['support'] for row in found]) if found else 0:.0f}")
    if k is not None and any("rms_px" in row for row in rows):
        def med(key):
            values = [row[key] for row in rows if key in row]
            return (np.median(values), np.percentile(values, 90)) if values else (float("nan"), float("nan"))
        print("  reprojection px  median %.2f, 90%% %.2f" % med("rms_px"))
        print("  distance mm      median %.0f" % med("distance_mm")[0])
        print("  jump per frame   median %.2f mm / %.2f deg, 90%% %.2f mm / %.2f deg  (hold the puck still to read jitter)"
              % (*med("jump_mm")[:1], *med("jump_deg")[:1], med("jump_mm")[1], med("jump_deg")[1]))
    print(f"  wrote {out}")


def main() -> None:
    mode = sys.argv[1] if len(sys.argv) > 1 else "simulate"
    if mode == "simulate":
        simulate()
    elif mode == "image":
        grey = cv2.imread(sys.argv[2], cv2.IMREAD_GRAYSCALE)
        r = finder(sys.argv[3]).find(grey)
        print("not found" if r.corners is None else f"found, support {r.support}, corners {r.corners.round(1).tolist()}")
        if r.corners is not None and len(sys.argv) > 4:
            p = pose(r, *load_lens(sys.argv[4]))
            if p is not None:
                print(f"pose: {p.distance_mm:.0f} mm away, reprojection rms {p.rms_px:.2f} px")
    elif mode in ("frames", "video"):
        track(sys.argv[2], sys.argv[3], sys.argv[4] if len(sys.argv) > 4 else None, mode == "video")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()

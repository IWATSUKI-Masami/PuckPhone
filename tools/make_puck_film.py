"""Print patterns for the film on the puck's trackpad face (A-One 31023, laser), as an A4 PDF.

    python tools/make_puck_film.py docs/PuckPhone_Film_A4.pdf
    python tools/make_puck_film.py back docs/PuckPhone_Film_Back_A4.pdf    # the back face (a trial)
    python tools/make_puck_film.py folio docs/PuckPhone_Film_Folio_A4.pdf  # a folio case's cover (a trial)
    python tools/make_puck_film.py spread docs/PuckPhone_Film_Spread_A4.pdf  # patterns for the puck and a folio's cover

The face is tiled with ArUco markers, as large and as many as fit: a thumb on the trackpad hides
only a few, the pose is solved from every corner in view (as a board), and the dark film makes the
screen drawn over it easier to see on see-through glasses. Markers are one module apart (the white
the detector needs between them) and one module in from the film's edge (the puck's rim is dark).

Dictionary ArUco 4x4_100. Its first 50 codes are 4x4_50's, so one detector reads these and
TekkyuAR's boxes (ids 0..23) alike; the ids here never overlap those.
  Page 1 (main): 2 x 5 markers of 21 mm, ids 24..33, in three outline sizes (56x129, 58x131, 60x133).
  Page 2 (more, smaller): 3 x 7 markers of 15 mm, ids 50..70.
  Page 3 (touch points): page 2's film with five markers (50, 52, 60, 68, 70) replaced by numbered
  targets, for measuring the tracking against the glasses' hand tracking: touch each target with the
  index fingertip. Each target's cross is at its marker's centre, so the face coordinates are known:
  (-17.5, -52.5), (17.5, -52.5), (0, 0), (-17.5, 52.5), (17.5, 52.5) mm (x right, y down, TOP up).
  The other 16 markers track the face; the finger rests where there is no marker to hide.
  Pages 4-5: original patterns (film_patterns.py), to try tracking the design itself, no ArUco.
  Back (a separate sheet, a trial of tracking both faces): 2 x 4 markers of 24 mm, ids 80..87. No thumb
  covers the back, so the markers are larger; the ids tell the faces apart.
  Folio (a separate sheet, a trial of a book-style case): the cover's inside, 2 x 4 markers of 24 mm,
  ids 88..95. Opened beside the puck it is a second screen, and its pose against the puck's gives the
  opening angle. The cover's outside is the back film (ids 80..87), which faces out when closed.
  Spread (a separate sheet): the puck's film (starry), a spare, and a folio cover's inside (terrazzo). The
  system tells the two patterns apart; no ArUco. The mostly white one is on the right, where the black printed badly.
Ids run left to right, top to bottom, with the "TOP" mark (above the outline) up.
Only the trackpad size (about 58 x 131 mm) is known, so the sheet has sizes to choose from.
Everything is vector, so it prints sharp at 100 %.
"""
import sys

import cv2

from film_patterns import FRAME_H, FRAME_W, PATTERNS, Circle, Pattern

DICTIONARY = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_100)
MODULES = 6  # 4x4 bits and a one-module black border
A4 = (210.0, 297.0)
CORNER_RADIUS_MM = 6.0
TARGET_RADIUS_MM = 5.0  # about a fingertip


def pt(mm: float) -> str:
    return f"{mm * 72 / 25.4:.3f}"


class Page:
    """Drawing in mm with the origin at the top left, written as PDF operators."""

    def __init__(self) -> None:
        self.ops: list[str] = []

    def y(self, mm: float) -> float:
        return A4[1] - mm

    def rect(self, x: float, y: float, w: float, h: float, grey: float = 0.0) -> None:
        self.ops.append(f"{grey:.2f} g {pt(x)} {pt(self.y(y + h))} {pt(w)} {pt(h)} re f")

    def line(self, x0: float, y0: float, x1: float, y1: float, grey: float = 0.0, width_mm: float = 0.2) -> None:
        self.ops.append(f"{grey:.2f} G {pt(width_mm)} w {pt(x0)} {pt(self.y(y0))} m {pt(x1)} {pt(self.y(y1))} l S")

    def rounded(self, x: float, y: float, w: float, h: float, r: float, grey: float = 0.55) -> None:
        """A cut line: a thin dashed rounded rectangle."""
        self.ops.append(f"{grey:.2f} G {pt(0.25)} w [{pt(1.5)} {pt(1.0)}] 0 d " + self.rounded_path(x, y, w, h, r) + " S [] 0 d")

    def rounded_path(self, x: float, y: float, w: float, h: float, r: float) -> str:
        k = 0.5523 * r  # Bezier handle for a quarter circle
        X, Y, W, H = x, self.y(y + h), w, h
        p = lambda a, b: f"{pt(a)} {pt(b)}"  # noqa: E731
        return " ".join([
            f"{p(X + r, Y)} m",
            f"{p(X + W - r, Y)} l",
            f"{p(X + W - r + k, Y)} {p(X + W, Y + r - k)} {p(X + W, Y + r)} c",
            f"{p(X + W, Y + H - r)} l",
            f"{p(X + W, Y + H - r + k)} {p(X + W - r + k, Y + H)} {p(X + W - r, Y + H)} c",
            f"{p(X + r, Y + H)} l",
            f"{p(X + r - k, Y + H)} {p(X, Y + H - r + k)} {p(X, Y + H - r)} c",
            f"{p(X, Y + r)} l",
            f"{p(X, Y + r - k)} {p(X + r - k, Y)} {p(X + r, Y)} c",
        ]) + " h"

    def patterned(self, x: float, y: float, w: float, h: float, pattern: Pattern) -> None:
        """The middle w x h mm of the pattern, clipped to the film's rounded outline."""
        ox, oy = x - (FRAME_W - w) / 2, y - (FRAME_H - h) / 2
        self.ops.append("q " + self.rounded_path(x, y, w, h, CORNER_RADIUS_MM) + " W n")
        self.rect(x, y, w, h, pattern.background)
        for s in pattern.shapes:
            if isinstance(s, Circle):
                self.circle(ox + s.x, oy + s.y, s.r, s.grey)
            else:
                pts = [(ox + px, self.y(oy + py)) for px, py in s.points]
                path = f"{pt(pts[0][0])} {pt(pts[0][1])} m " + " ".join(f"{pt(a)} {pt(b)} l" for a, b in pts[1:])
                self.ops.append(f"{s.grey:.2f} g {path} h f")
        self.ops.append("Q")

    def circle(self, cx: float, cy: float, r: float, grey: float) -> None:
        k = 0.5523 * r
        X, Y = cx, self.y(cy)
        p = lambda a, b: f"{pt(a)} {pt(b)}"  # noqa: E731
        self.ops.append(
            f"{grey:.2f} g {p(X + r, Y)} m "
            f"{p(X + r, Y + k)} {p(X + k, Y + r)} {p(X, Y + r)} c "
            f"{p(X - k, Y + r)} {p(X - r, Y + k)} {p(X - r, Y)} c "
            f"{p(X - r, Y - k)} {p(X - k, Y - r)} {p(X, Y - r)} c "
            f"{p(X + k, Y - r)} {p(X + r, Y - k)} {p(X + r, Y)} c f"
        )

    def ring(self, cx: float, cy: float, r: float, grey: float = 0.0, width_mm: float = 0.3) -> None:
        """A circle's outline."""
        k = 0.5523 * r
        X, Y = cx, self.y(cy)
        p = lambda a, b: f"{pt(a)} {pt(b)}"  # noqa: E731
        self.ops.append(
            f"{grey:.2f} G {pt(width_mm)} w {p(X + r, Y)} m "
            f"{p(X + r, Y + k)} {p(X + k, Y + r)} {p(X, Y + r)} c "
            f"{p(X - k, Y + r)} {p(X - r, Y + k)} {p(X - r, Y)} c "
            f"{p(X - r, Y - k)} {p(X - k, Y - r)} {p(X, Y - r)} c "
            f"{p(X + k, Y - r)} {p(X + r, Y - k)} {p(X + r, Y)} c S"
        )

    def target(self, x: float, y: float, size: float, number: int) -> None:
        """A touch point in a marker's place (top left at x, y): a ring, a cross at the centre, its number."""
        cx, cy = x + size / 2, y + size / 2
        self.ring(cx, cy, TARGET_RADIUS_MM)
        arm = size / 2 - 0.5
        self.line(cx - arm, cy, cx + arm, cy, width_mm=0.25)
        self.line(cx, cy - arm, cx, cy + arm, width_mm=0.25)
        self.text(x + 0.6, y + 3.2, 7, str(number))

    def text(self, x: float, y: float, size_pt: float, s: str, grey: float = 0.0) -> None:
        s = s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        self.ops.append(f"BT {grey:.2f} g /F1 {size_pt} Tf {pt(x)} {pt(self.y(y))} Td ({s}) Tj ET")

    def marker(self, x: float, y: float, size: float, marker_id: int) -> None:
        """The black square of the marker, its top left at (x, y)."""
        bits = cv2.aruco.generateImageMarker(DICTIONARY, marker_id, MODULES)
        m = size / MODULES
        for row in range(MODULES):
            col = 0
            while col < MODULES:
                if bits[row, col] != 0:
                    col += 1
                    continue
                start = col
                while col < MODULES and bits[row, col] == 0:
                    col += 1
                # a hair wider, so neighbouring black runs print without white seams
                self.rect(x + start * m, y + row * m, (col - start) * m + 0.02, m + 0.02)

    def scale_bar(self, x: float, y: float) -> None:
        self.rect(x, y, 100, 1.2)
        for i in range(11):
            self.line(x + i * 10, y - (2.5 if i % 5 == 0 else 1.5), x + i * 10, y, width_mm=0.25)
        self.text(x + 103, y + 1.2, 8, "100 mm: check it with a ruler. Print at 100% (actual size, no fit to page).")


class Tiling:
    """Markers in a grid: columns x rows of size mm, from first_id."""

    def __init__(self, columns: int, rows: int, size: float, first_id: int) -> None:
        self.columns, self.rows, self.size, self.first_id = columns, rows, size, first_id
        self.gap = size / MODULES  # one module of white between markers

    @property
    def width(self) -> float:
        return self.columns * self.size + (self.columns - 1) * self.gap

    @property
    def height(self) -> float:
        return self.rows * self.size + (self.rows - 1) * self.gap

    def fits(self, w: float, h: float) -> bool:
        """Leaves at least one module of white to the film's edge."""
        return self.width + 2 * self.gap <= w and self.height + 2 * self.gap <= h

    @property
    def ids(self) -> range:
        return range(self.first_id, self.first_id + self.columns * self.rows)


MAIN = Tiling(columns=2, rows=5, size=21.0, first_id=24)
MANY = Tiling(columns=3, rows=7, size=15.0, first_id=50)
STRIP = Tiling(columns=2, rows=2, size=21.0, first_id=24)
BACK = Tiling(columns=2, rows=4, size=24.0, first_id=80)
BACK_STRIP = Tiling(columns=2, rows=2, size=24.0, first_id=80)
BACK_SIZES = ((60, 133), (63, 138), (66, 143))
BACK_CORNER_RADIUS_MM = 8.0
PATTERNS_BY_NAME = {p.name: p for p in PATTERNS}
FLAP = Tiling(columns=2, rows=4, size=24.0, first_id=88)
# MANY's corners and centre, numbered in the order to touch them
TOUCH_POINTS = {50: 1, 52: 2, 60: 3, 68: 4, 70: 5}


def film(
    page: Page, x: float, y: float, w: float, h: float, tiling: Tiling,
    radius: float = CORNER_RADIUS_MM, touch: dict[int, int] | None = None,
) -> None:
    """A film outline tiled with markers, centred in it; the ids in touch become numbered targets."""
    touch = touch or {}
    assert set(touch) <= set(tiling.ids), "touch points must replace markers of this tiling"
    assert tiling.fits(w, h), f"{tiling.columns}x{tiling.rows} of {tiling.size} mm does not fit {w} x {h}"
    page.rounded(x, y, w, h, radius)
    left = x + (w - tiling.width) / 2
    top = y + (h - tiling.height) / 2
    for i, marker_id in enumerate(tiling.ids):
        row, col = divmod(i, tiling.columns)
        mx, my = left + col * (tiling.size + tiling.gap), top + row * (tiling.size + tiling.gap)
        if marker_id in touch:
            page.target(mx, my, tiling.size, touch[marker_id])
        else:
            page.marker(mx, my, tiling.size, marker_id)
    page.text(x + w / 2 - 4, y - 1.5, 6.5, "TOP ^", grey=0.45)
    page.text(x, y + h + 4, 6.5, f"{w:g} x {h:g} mm", grey=0.45)
    first, last = tiling.ids[0], tiling.ids[-1]
    without = f" without {', '.join(map(str, touch))}" if touch else ""
    page.text(x, y + h + 7.5, 6.5, f"{tiling.size:g} mm, ids {first}-{last}{without}", grey=0.45)


def page_main() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - main: 2 x 5 markers of 21 mm (ArUco 4x4_100, ids 24-33).")
    page.text(12, 17, 8, "Three sizes: try which fits the trackpad face. Cut on the dashed line; stick it with TOP toward the end you choose.")
    x = 12.0
    for w, h in ((56, 129), (58, 131), (60, 133)):
        film(page, x, 26, w, h, MAIN)
        x += w + 7
    page.scale_bar(12, 180)
    page.text(12, 193, 9, "Fit check: the film should cover the trackpad face with about 1 mm to spare on each side.")
    page.text(12, 199, 9, "If none fits, measure the face (width x height, corner radius) and remake the sheet.")
    page.text(12, 211, 9, "Short strip, to try the tracking before cutting a full film (hold it on the puck):")
    film(page, 12, 218, 58, 54, STRIP)
    return page


def page_many() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - more, smaller: 3 x 7 markers of 15 mm (ArUco 4x4_100, ids 50-70).")
    page.text(12, 17, 8, "More markers stay in view under a thumb; smaller ones need the puck a little closer to the glasses.")
    film(page, 12, 26, 58, 131, MANY)
    film(page, 77, 26, 56, 129, MANY)
    film(page, 140, 26, 60, 133, MANY)
    page.scale_bar(12, 180)
    return page


def page_touch() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - touch points: page 2's 15 mm film with five numbered targets.")
    page.text(12, 17, 8, "Markers 50, 52, 60, 68 and 70 are targets here. The other 16 track the puck while a finger rests on a target.")
    film(page, 12, 26, 58, 131, MANY, touch=TOUCH_POINTS)
    film(page, 77, 26, 56, 129, MANY, touch=TOUCH_POINTS)
    film(page, 140, 26, 60, 133, MANY, touch=TOUCH_POINTS)
    page.scale_bar(12, 180)
    lines = [
        "To touch: hold the puck still about 40 cm away, TOP up, and keep your head still.",
        "Touch the targets in order, 1 to 5, with the index fingertip of the other hand: the tip of the nail",
        "on the cross, the finger pointing toward TOP, laid at the same angle each time. Touch lightly:",
        "the trackpad is under the film, so a press is a click.",
        "Each cross is at its marker's centre: (-17.5, -52.5), (17.5, -52.5), (0, 0), (-17.5, 52.5), (17.5, 52.5) mm",
        "from the face's centre (x right, y down), on all three sizes.",
    ]
    for i, s in enumerate(lines):
        page.text(12, 193 + 6 * i, 9, s)
    return page


def page_back() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - BACK (trial): 2 x 4 markers of 24 mm (ArUco 4x4_100, ids 80-87).")
    page.text(12, 17, 8, "For the puck's back face, so it is tracked when turned over. Three sizes: measure the back and cut the one that fits.")
    # The three sizes take nearly the page's width: 7 mm in from the left, 4 mm apart, 6 mm to the right edge
    x = 7.0
    for w, h in BACK_SIZES:
        film(page, x, 26, w, h, BACK, BACK_CORNER_RADIUS_MM)
        x += w + 4
    assert x - 4 <= A4[0] - 6, "the back films do not fit across the page"
    page.scale_bar(12, 186)
    page.text(12, 199, 9, "Stick it with TOP toward the same end of the puck as the front film's TOP (keep the cable port clear).")
    page.text(12, 205, 9, "Centre it on the back, square to the sides: the two faces' films are then placed as the app assumes.")
    page.text(12, 211, 9, "Note the puck's thickness and how far each film sits from the edges: they place the faces against each other.")
    page.text(12, 223, 9, "Short strip, to try before cutting a full film (hold it on the back):")
    film(page, 12, 230, 63, 60, BACK_STRIP, BACK_CORNER_RADIUS_MM)
    return page


def page_folio() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone folio cover - INSIDE (trial): 2 x 4 markers of 24 mm (ArUco 4x4_100, ids 88-95).")
    page.text(12, 17, 8, "Opened, the cover lies beside the puck as a second screen. Three sizes: cut the one as large as the puck's back.")
    x = 7.0
    for w, h in BACK_SIZES:
        film(page, x, 26, w, h, FLAP, BACK_CORNER_RADIUS_MM)
        x += w + 4
    page.scale_bar(12, 186)
    lines = [
        "To build: stick this film on a stiff card (about 1 mm, the size of the puck's back) and the back film",
        "(PuckPhone_Film_Back_A4.pdf) on the card's other side, both with TOP to the same end.",
        "Hinge the card to the puck's LEFT long edge with tape (as a book, the puck is the right page), the inside",
        "film facing the puck's face when closed. Leave a gap as wide as the puck is thick, so it closes flat.",
        "",
        "Opened flat: both films face up, the cover on the left. Closed: the back film faces out.",
        "Record opening and closing slowly; tools/match_film.py folio <video> <lens> gives the angle per frame.",
    ]
    for i, s in enumerate(lines):
        page.text(12, 199 + 6 * i, 9, s)
    return page


def page_spread() -> Page:
    cover, puck = PATTERNS_BY_NAME["terrazzo"], PATTERNS_BY_NAME["starry"]
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - spread: the puck's face (starry) and the folio cover's inside (terrazzo).")
    page.text(12, 17, 8, "Whole-face patterns, tracked by the glasses' system. Cut on the dashed lines. No ArUco, no calibration.")
    pieces = ((puck, 58, 131, "1. Puck, trackpad face"), (puck, 58, 131, "2. Spare for the puck"), (cover, 60, 133, "3. Cover, inside"))
    x, gap = 12.0, 5.0
    for pattern, w, h, use in pieces:
        page.patterned(x, 28, w, h, pattern)
        page.rounded(x, 28, w, h, CORNER_RADIUS_MM)
        page.text(x + w / 2 - 4, 26.5, 6.5, "TOP ^", grey=0.45)
        page.text(x, 28 + h + 5, 8, use)
        page.text(x, 28 + h + 9, 6.5, f"{w:g} x {h:g} mm, {pattern.name}", grey=0.45)
        x += w + gap
    assert x - gap <= A4[0] - 12, "the spread does not fit across the page"
    page.scale_bar(12, 184)
    lines = [
        "Puck: stick 1 on the trackpad face, TOP to the same end as the film it replaces.",
        "Cover: stick 3 on a stiff card (about 1 mm, the size of the puck's back), TOP to the same end as the puck's.",
        "Hinge the card to the puck's LEFT long edge with tape, 3 facing the puck's face when closed.",
        "Leave a gap at the hinge as wide as the puck is thick, so it closes flat.",
        "Do not swap the two patterns: the starry one is the puck's. Keep the spare out of the glasses' view.",
    ]
    for i, s in enumerate(lines):
        page.text(12, 197 + 6 * i, 9, s)
    return page


def page_pattern(pattern: Pattern) -> Page:
    page = Page()
    page.text(12, 12, 11, f"PuckPhone film - original pattern, no ArUco: {pattern.title}.")
    page.text(12, 17, 8, "A trial of tracking the design itself. The same pattern in three sizes (the middle of one frame).")
    x = 12.0
    for w, h in ((56, 129), (58, 131), (60, 133)):
        page.patterned(x, 26, w, h, pattern)
        page.rounded(x, 26, w, h, CORNER_RADIUS_MM)
        page.text(x + w / 2 - 4, 24.5, 6.5, "TOP ^", grey=0.45)
        page.text(x, 26 + h + 4, 6.5, f"{w:g} x {h:g} mm, {pattern.name}", grey=0.45)
        x += w + 7
    page.scale_bar(12, 180)
    page.text(12, 193, 9, "To compare with the ArUco film: record the AURA camera with the puck in hand,")
    page.text(12, 199, 9, f"then match the frames on a PC against docs/film_patterns/{pattern.name}.png (tools/match_film.py).")
    return page


def write_pdf(path: str, pages: list[Page]) -> None:
    objects: list[bytes] = []

    def add(body: bytes) -> int:
        objects.append(body)
        return len(objects)

    font = add(b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    pages_id = len(objects) + 2 * len(pages) + 1
    kids = []
    for page in pages:
        stream = "\n".join(page.ops).encode()
        content = add(b"<< /Length %d >>\nstream\n" % len(stream) + stream + b"\nendstream")
        kids.append(add(
            f"<< /Type /Page /Parent {pages_id} 0 R /MediaBox [0 0 {pt(A4[0])} {pt(A4[1])}] "
            f"/Resources << /Font << /F1 {font} 0 R >> >> /Contents {content} 0 R >>".encode()
        ))
    assert add(f"<< /Type /Pages /Kids [{' '.join(f'{k} 0 R' for k in kids)}] /Count {len(kids)} >>".encode()) == pages_id
    catalog = add(f"<< /Type /Catalog /Pages {pages_id} 0 R >>".encode())

    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for i, body in enumerate(objects, 1):
        offsets.append(len(out))
        out += f"{i} 0 obj\n".encode() + body + b"\nendobj\n"
    xref = len(out)
    out += f"xref\n0 {len(objects) + 1}\n0000000000 65535 f \n".encode()
    out += b"".join(f"{o:010d} 00000 n \n".encode() for o in offsets)
    out += f"trailer\n<< /Size {len(objects) + 1} /Root {catalog} 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    with open(path, "wb") as f:
        f.write(out)


if __name__ == "__main__":
    # 4x4_100 must extend 4x4_50, so TekkyuAR's detector and ids stay valid
    small = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50)
    assert (DICTIONARY.bytesList[:50] == small.bytesList).all()
    sheets = {"back": page_back, "folio": page_folio, "spread": page_spread}
    if sys.argv[1] in sheets:
        write_pdf(sys.argv[2], [sheets[sys.argv[1]]()])
        print(sys.argv[2])
    else:
        write_pdf(sys.argv[1], [page_main(), page_many(), page_touch(), *map(page_pattern, PATTERNS)])
        print(sys.argv[1])

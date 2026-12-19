"""Print patterns for the film on the puck's trackpad face (A-One 31023, laser), as an A4 PDF.

    python tools/make_puck_film.py docs/PuckPhone_Film_A4.pdf

ArUco 4x4_50 like TekkyuAR, ids 30..33 so a TekkyuAR box (ids 0..23) is never taken for the puck:
30 top-left, 31 top-right, 32 bottom-left, 33 bottom-right, seen from the front with "TOP" up.
Only the trackpad size (about 58 x 131 mm) is known, so the sheet has a few sizes to choose from
on the device. Everything is vector, so it prints sharp at 100 %.

Page 1: film outlines in three sizes (56x129, 58x131, 60x133 mm), 15 mm markers in the corners.
Page 2: 58x131 with 12 mm markers (two copies), and loose markers (12, 15, 20 mm) to place by hand.
"""
import sys

import cv2

DICTIONARY = cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50)
IDS = (30, 31, 32, 33)  # top-left, top-right, bottom-left, bottom-right
MODULES = 6  # 4x4 bits and a one-module black border
A4 = (210.0, 297.0)
CORNER_RADIUS_MM = 6.0
EDGE_INSET_MM = 4.0  # from the film's edge to the black square: white quiet zone on the film side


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
        k = 0.5523 * r  # Bezier handle for a quarter circle
        X, Y, W, H = x, self.y(y + h), w, h
        p = lambda a, b: f"{pt(a)} {pt(b)}"  # noqa: E731
        path = [
            f"{p(X + r, Y)} m",
            f"{p(X + W - r, Y)} l",
            f"{p(X + W - r + k, Y)} {p(X + W, Y + r - k)} {p(X + W, Y + r)} c",
            f"{p(X + W, Y + H - r)} l",
            f"{p(X + W, Y + H - r + k)} {p(X + W - r + k, Y + H)} {p(X + W - r, Y + H)} c",
            f"{p(X + r, Y + H)} l",
            f"{p(X + r - k, Y + H)} {p(X, Y + H - r + k)} {p(X, Y + H - r)} c",
            f"{p(X, Y + r)} l",
            f"{p(X, Y + r - k)} {p(X + r - k, Y)} {p(X + r, Y)} c",
        ]
        self.ops.append(f"{grey:.2f} G {pt(0.25)} w [{pt(1.5)} {pt(1.0)}] 0 d " + " ".join(path) + " h S [] 0 d")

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


def film(page: Page, x: float, y: float, w: float, h: float, marker_mm: float) -> None:
    """A film outline with a marker in each corner, ids as in IDS."""
    page.rounded(x, y, w, h, CORNER_RADIUS_MM)
    left, right = x + EDGE_INSET_MM, x + w - EDGE_INSET_MM - marker_mm
    top, bottom = y + EDGE_INSET_MM, y + h - EDGE_INSET_MM - marker_mm
    for (mx, my), marker_id in zip(((left, top), (right, top), (left, bottom), (right, bottom)), IDS):
        page.marker(mx, my, marker_mm, marker_id)
    page.text(x + w / 2 - 3.2, y + EDGE_INSET_MM + 3, 7, "TOP", grey=0.6)
    page.text(x + w / 2 - 9, y + h / 2, 6, f"{w:g} x {h:g} mm", grey=0.75)
    page.text(x + w / 2 - 9, y + h / 2 + 3, 6, f"markers {marker_mm:g} mm", grey=0.75)


def page_sizes() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - ArUco 4x4_50, ids 30-33. Cut on the dashed line; stick on the trackpad face.")
    page.text(12, 17, 8, "Three sizes: try which fits the trackpad. 15 mm markers. 30 top-left, 31 top-right, 32 bottom-left, 33 bottom-right.")
    x = 12.0
    for w, h in ((56, 129), (58, 131), (60, 133)):
        film(page, x, 26, w, h, 15)
        x += w + 7
    page.scale_bar(12, 172)
    page.text(12, 185, 9, "Fit check: the film should cover the trackpad with about 1 mm to spare on each side.")
    page.text(12, 191, 9, "If none fits, measure the trackpad face (width x height, corner radius) and remake the sheet.")
    page.text(12, 203, 9, "Short test strip, to try the tracking before cutting a full film:")
    film(page, 12, 208, 58, 131 - 50, 15)  # the short one: for a quick tracking test before cutting a full film
    page.text(75, 215, 8, "58 x 81 mm: only to test the tracking (hold it on the puck),", grey=0.3)
    page.text(75, 220, 8, "not to keep on it.", grey=0.3)
    return page


def page_small() -> Page:
    page = Page()
    page.text(12, 12, 11, "PuckPhone film - 12 mm markers, and loose markers to place by hand (ArUco 4x4_50).")
    page.text(12, 17, 8, "Smaller markers leave more of the trackpad clear, but need the puck closer to the glasses.")
    film(page, 12, 24, 58, 131, 12)
    film(page, 77, 24, 58, 131, 12)
    page.scale_bar(12, 166)
    page.text(12, 182, 9, "Loose markers: cut on the dashed squares (ids 30 top-left, 31 top-right, 32 bottom-left, 33 bottom-right).")
    x = 12.0
    for size in (20, 15, 12):
        page.text(x, 191, 8, f"{size} mm")
        cell = size + 8  # 4 mm of white around the black square
        for i, marker_id in enumerate(IDS):
            cx, cy = x + 4 + (i % 2) * (cell + 3), 198 + (i // 2) * (cell + 7)
            page.rounded(cx - 4, cy - 4, cell, cell, 1.5, grey=0.75)
            page.marker(cx, cy, size, marker_id)
            page.text(cx - 3, cy + size + 6.5, 6, f"id {marker_id}", grey=0.5)
        x += 2 * (cell + 3) + 8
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
    write_pdf(sys.argv[1], [page_sizes(), page_small()])
    print(sys.argv[1])

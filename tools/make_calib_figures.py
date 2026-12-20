"""Draws the figures of docs/film-only-calibration.md (Japanese) as SVG, with AuraCalib's figure helpers.

    python tools/make_calib_figures.py    # writes docs/figures/<name>.ja.svg; AuraCalib must sit beside PuckPhone
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "..", "AuraCalib", "tools"))
import make_figures as m  # noqa: E402
import figures3d as f3  # noqa: E402
import numpy as np  # noqa: E402
from matplotlib.patches import Circle  # noqa: E402

m.OUT = os.path.join(HERE, "..", "docs", "figures")
FINGER = "#b8860b"


def fig_touch(lang):
    """Touching a target: the same point is known in the camera's axes (film) and the head's (fingertip)."""
    fig, ax = m.blank(9.6, 6.6)
    ax.set_xlim(-0.6, 11.4)
    ax.set_ylim(-3.0, 5.4)
    puck_c = np.array([7.6, 0.9, 1.6])
    centre = np.array([2.4, 3.3, 0.0])
    ahead = f3.unit(puck_c - centre)
    head, camera, _, _ = f3.glasses(ax, centre, ahead, scale=2.1)
    h = f3.head_axes(ahead)
    f3.triad(ax, head, h, ["$X_H$", "$Y_H$", "$Z_H$"], m.HEAD, length=0.55)
    f3.text(ax, head, "頭 $H$", m.HEAD, dx=-1.45, dy=0.9, size=10)
    f3.triad(ax, camera, f3.camera_axes(ahead), ["$X_C$", "$Y_C$", "$Z_C$"], m.CAMERA, length=0.5, size=8.5)
    f3.text(ax, camera, "カメラ $C$", m.CAMERA, dx=0.75, dy=0.75)
    # The puck, held tilted toward the face, with its film and the targets
    right = f3.unit([1.0, 0.0, -0.35])
    down = f3.unit(np.cross(-ahead, right))
    down = f3.unit(down - right * down.dot(right))
    f3.quad(ax, f3.rectangle(puck_c, right, down, 1.25, 0.8), m.LIGHT, m.INK, lw=1.4)
    film = f3.rectangle(puck_c, right, down, 1.05, 0.62)
    f3.quad(ax, film, "#dff0e6", m.BOARD, lw=1.2)
    normal = f3.unit(np.cross(right, down))
    f3.triad(ax, film[0], np.column_stack([right, down, normal]), ["$X_F$", "$Y_F$", "$Z_F$"], m.BOARD, length=0.5, size=8.5)
    f3.text(ax, film[1], "フィルム $F$（パックの面）", m.BOARD, dx=0.2, dy=0.35, ha="left")
    for u, v in [(-0.6, -0.3), (0.0, -0.35), (0.55, 0.3), (-0.4, 0.35), (0.6, -0.3)]:
        q = puck_c + right * u + down * v
        ax.plot(*f3.flat(q), "o", mfc="white", mec=m.BOARD, ms=6)
    target = puck_c
    ax.plot(*f3.flat(target), "o", color=FINGER, ms=9)
    f3.text(ax, target, "印 $k$：$\\mathbf{q}_k$（フィルム上で既知）", m.BOARD, dx=0.35, dy=-0.95, ha="left")
    # The finger, from below, touching the target
    tip = f3.flat(target)
    ax.plot([tip[0] + 0.05, tip[0] + 0.9], [tip[1] - 0.05, tip[1] - 1.5], color=FINGER, lw=9, alpha=0.45, solid_capstyle="round")
    f3.text(ax, target, "指先", FINGER, dx=1.15, dy=-1.45)
    # The two ways to the same point
    f3.arrow(ax, target + np.array([-0.2, 0.25, 0]), camera, m.BOARD, "$B_k$（マーカーで PnP）", (0.9, 0.35), rad=-0.15)
    f3.arrow(ax, camera, head + h[:, 1] * 0.2, m.CAMERA, "$X$", (0.3, 0.25), rad=-0.4)
    f3.arrow(ax, target + np.array([-0.3, -0.1, 0]), head - h[:, 1] * 0.3, FINGER, "$\\mathbf{h}_k$（手の追跡：頭の座標で直接）",
             (-0.6, -0.75), rad=0.45, ls="--")
    f3.write_lines(ax, -0.5, -1.25, [
        ("カメラから：$\\mathbf{c}_k = B_k\\, \\mathbf{q}_k$（カメラの座標）　指先から：$\\mathbf{h}_k$（頭の座標）　→　同じ点なので $\\mathbf{h}_k = X\\, \\mathbf{c}_k$", m.INK),
        ("・手眼校正（AuraCalib の解説の図 8a）は、カメラからしか見えないボードを使うので、頭を動かして「動きどうし」を比べる（$AX = XB$）。", m.INK),
        ("・指で触ると、1 点が頭の座標でも分かる。15 組の点を直接重ねれば $X$ が決まる（Horn の方法）。頭は動かさなくてよい。", m.INK),
        ("・焦点距離がずれていると $\\mathbf{c}_k$ の奥行きだけが伸び縮みする（図 4）。その倍率も同時に求める。", m.INK),
    ], step=0.4, size=9.2)
    m.save(fig, "touch", lang)


def fig_focal(lang):
    """Seen from the side: with a focal length too long, the same pixel and the same marker size put the puck farther along z."""
    fig, ax = m.blank(9.0, 4.6)
    ax.set_xlim(-0.8, 10.2)
    ax.set_ylim(-2.1, 3.4)
    o = np.array([0.0, 0.0])
    ax.add_patch(Circle(tuple(o), 0.09, fc=m.CAMERA, ec=m.CAMERA))
    ax.text(-0.15, -0.3, "カメラの中心", ha="center", va="top", fontsize=9, color=m.CAMERA)
    m.arrow(ax, (0.1, 0), (9.9, 0), m.GREY, lw=0.9)
    ax.text(9.9, -0.2, "$z$（奥行き）", ha="right", va="top", fontsize=9, color=m.GREY)
    f, eps = 1.0, 0.35
    for x, name, colour in [(f, "$f$（本当）", m.BOARD), (f * (1 + eps), "$f' = (1+\\varepsilon) f$（思い込み）", m.HEAD)]:
        ax.plot([x, x], [-0.2, 2.0], color=colour, lw=2.2, alpha=0.7)
    ax.text(f - 0.05, 2.15, "$f$", ha="right", fontsize=10, color=m.BOARD)
    ax.text(f * (1 + eps) + 0.05, 2.15, "$f' = (1+\\varepsilon) f$", ha="left", fontsize=10, color=m.HEAD)
    ax.text(1.15, -0.55, "像の面", ha="center", va="top", fontsize=8.5, color=m.INK)
    z, x, half = 5.0, 1.6, 0.45
    z2 = z * (1 + eps)
    pix = x * f / z
    ax.plot([f, f * (1 + eps)], [pix, pix], color=m.INK, lw=0.8, ls=":")
    ax.plot([f], [pix], "o", color=m.BOARD, ms=6)
    ax.plot([f * (1 + eps)], [pix], "o", color=m.HEAD, ms=6)
    ax.text(1.6, pix - 0.3, "同じ画素 $u$", ha="left", va="top", fontsize=9, color=m.INK)
    ax.plot([0, z], [0, x], color=m.BOARD, lw=1.0, ls="--")
    ax.plot([0, z2], [0, x], color=m.HEAD, lw=1.0, ls="--")
    for zz, colour, word, dy in [(z, m.BOARD, "本当のパック $(x, z)$", 0.75), (z2, m.HEAD, "カメラの答え $(x, (1+\\varepsilon) z)$", 0.2)]:
        ax.plot([zz, zz], [x - half, x + half], color=colour, lw=5, solid_capstyle="butt")
        ax.text(zz, x + half + dy, word, ha="center", fontsize=9, color=colour)
    ax.text(z - 0.45, x, "大きさ $L$", ha="right", va="center", fontsize=8.5, color=m.BOARD)
    ax.annotate("", (z2, x - half - 0.25), (z, x - half - 0.25), arrowprops=dict(arrowstyle="->", color=m.HEAD, lw=1.2))
    ax.text((z + z2) / 2, x - half - 0.5, "$\\varepsilon z$", ha="center", va="top", fontsize=9, color=m.HEAD)
    ax.text(4.6, -1.05, "画素の位置 $u = f\\, x / z$ と写る大きさ $f\\, L / z$ がどちらも同じになるのは、$z$ だけを $(1+\\varepsilon)$ 倍した点。横の位置 $x$ は変わらない。\n"
                        "25・40・55 cm の 3 か所で指先 $\\mathbf{h}_k$ と比べると、遠い点ほど大きくずれるので、倍率 $s \\approx 1/(1+\\varepsilon)$ が分かる（図は誇張）。",
            ha="center", va="top", fontsize=9, color=m.INK, linespacing=1.6)
    m.save(fig, "focal", lang)


def main():
    m.setup("ja")
    fig_touch("ja")
    fig_focal("ja")
    # The same as AuraCalib's (Figures 2b, 2c, 2d and 8a of its theory), drawn here so this repository holds its figures
    for make in (f3.fig_projection, f3.fig_camera_eye, f3.fig_camera_model, f3.fig_handeye_scene):
        make("ja")
    print("wrote", os.path.normpath(m.OUT))


if __name__ == "__main__":
    main()

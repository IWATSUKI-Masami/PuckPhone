"""Draws the figures of docs/film-only-calibration.md (Japanese) as SVG, with AuraCalib's figure helpers.

    python tools/make_calib_figures.py    # writes docs/figures/<name>.ja.svg; AuraCalib must sit beside PuckPhone
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "..", "AuraCalib", "tools"))
import make_figures as m  # noqa: E402
from matplotlib.patches import Circle, Polygon, Rectangle  # noqa: E402

m.OUT = os.path.join(HERE, "..", "docs", "figures")
FINGER = "#b8860b"


def fig_touch(lang):
    """Touching a target: the same point is known in the camera's axes (film) and the head's (fingertip)."""
    fig, ax = m.blank(9.2, 4.9)
    ax.set_xlim(-0.3, 9.9)
    ax.set_ylim(-1.55, 4.0)
    head, camera = m.head_shape(ax, 1.6, 2.2, m.HEAD, "頭")
    # The puck with the film, held in the other hand, and its target
    ax.add_patch(Polygon([(6.3, 1.0), (7.2, 0.75), (7.6, 3.1), (6.7, 3.35)], closed=True, fc=m.LIGHT, ec=m.INK, lw=1.4))
    ax.add_patch(Polygon([(6.4, 1.15), (7.1, 0.95), (7.45, 2.95), (6.75, 3.15)], closed=True, fc="#dff0e6", ec=m.BOARD, lw=1.2))
    for k, (x, y) in enumerate([(6.75, 1.4), (7.0, 1.33), (6.97, 2.05), (7.05, 2.75), (7.3, 2.68)]):
        ax.add_patch(Circle((x, y), 0.07, fc="white", ec=m.BOARD, lw=1.2))
    target = (6.97, 2.05)
    ax.add_patch(Circle(target, 0.12, fc=FINGER, ec=FINGER, alpha=0.85))
    ax.text(7.75, 3.25, "パックとフィルム", fontsize=9, color=m.BOARD)
    ax.text(7.85, 1.75, "印 $k$（フィルム上の\n位置 $\\mathbf{q}_k$ は既知）", fontsize=9, color=m.BOARD, va="center")
    # The two ways to the same point
    m.arrow(ax, (6.85, 2.15), (camera[0] + 0.15, camera[1] + 0.05), m.BOARD,
            "カメラから：$\\mathbf{c}_k = B_k\\,\\mathbf{q}_k$（マーカーで PnP）", (0.1, 0.32))
    m.arrow(ax, (camera[0] - 0.15, camera[1]), (head[0] - 0.05, head[1]), m.CAMERA, "$X$", (0.0, 0.25))
    m.arrow(ax, (6.85, 1.95), (head[0] + 0.1, head[1] - 0.45), FINGER,
            "指先から：$\\mathbf{h}_k$（手の追跡、頭の座標で直接）", (0.25, -0.45), rad=-0.15, ls="--")
    ax.text(4.6, 3.75, "同じ点が 2 通りに分かる：$\\mathbf{h}_k = X\\,\\mathbf{c}_k$", ha="center", fontsize=11, color=m.INK)
    lines = [
        "・手眼校正（AuraCalib の解説の図 8a）は、カメラからしか見えないボードを使うので、頭を動かして「動きどうし」を比べる（$AX = XB$）。",
        "・指で触ると、1 点が頭の座標でも分かる。15 組の点を直接重ねれば $X$ が決まる（Horn の方法）。頭は動かさなくてよい。",
        "・焦点距離がずれていると $\\mathbf{c}_k$ の奥行きだけが伸び縮みする（図 B）。その倍率も同時に求める。",
    ]
    for k, text in enumerate(lines):
        ax.text(-0.2, -0.35 - k * 0.38, text, fontsize=9.3, color=m.INK, va="center")
    m.save(fig, "touch", lang)


def fig_focal(lang):
    """A focal length too long puts every point farther along the camera's axis: depth stretches, the place across stays."""
    fig, ax = m.blank(8.2, 3.7)
    ax.set_xlim(-0.6, 9.2)
    ax.set_ylim(-1.2, 3.1)
    ax.add_patch(Rectangle((-0.45, 0.75), 0.4, 0.5, fc=m.CAMERA, ec=m.CAMERA))
    ax.text(-0.25, 0.55, "カメラ", ha="center", va="top", fontsize=9, color=m.CAMERA)
    m.arrow(ax, (-0.05, 1.0), (8.9, 1.0), m.GREY, lw=0.9)
    ax.text(8.9, 0.8, "カメラの軸（$z$、奥行き）", ha="right", va="top", fontsize=8.5, color=m.GREY)
    for z, y, name in [(2.5, 1.9, "25 cm"), (4.0, 0.3, "40 cm"), (5.5, 2.4, "55 cm")]:
        far = z * 1.2
        ax.plot([z], [y], "o", color=m.BOARD, ms=7)
        ax.plot([far], [y], "o", mfc="white", mec=m.HEAD, ms=7, mew=1.6)
        m.arrow(ax, (z + 0.12, y), (far - 0.12, y), m.HEAD, lw=1.1)
        ax.text(z, y - 0.3, name, ha="center", fontsize=8.5, color=m.BOARD)
        ax.text((z + far) / 2, y + 0.22, "+%.0f cm" % (z * 2), ha="center", fontsize=8, color=m.HEAD)
    ax.plot([], [], "o", color=m.BOARD, label="本当の位置（指先と一致）")
    ax.plot([], [], "o", mfc="white", mec=m.HEAD, mew=1.6, label="焦点距離が 20% 長いときのカメラの答え")
    ax.legend(loc="upper left", bbox_to_anchor=(0.0, 1.06), fontsize=8.8, frameon=False)
    ax.text(4.3, -0.65, "写る画素は同じで、横の位置はそのまま、奥行きだけが一様に伸びる（遠い点ほど大きくずれる）。\n"
                        "距離の違う 3 か所の点を指と比べると、伸びの倍率 = 焦点距離の誤差が分かる（図の誇張は 20%）。",
            ha="center", va="center", fontsize=9, color=m.INK)
    m.save(fig, "focal", lang)


def main():
    m.setup("ja")
    fig_touch("ja")
    fig_focal("ja")
    # The same as AuraCalib's (Figures 2b and 8a of its theory), drawn here so this repository holds its figures
    m.fig_projection("ja")
    m.fig_handeye_scene("ja")
    print("wrote", os.path.normpath(m.OUT))


if __name__ == "__main__":
    main()

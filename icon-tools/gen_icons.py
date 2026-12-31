"""Build AETHER launcher icons and in-app logo from aether-logo.jpg (1.9).

Adaptive icon: 108dp canvas, logo drawn at 66dp in the centre so the robot
and the letter A stay inside the 66dp safe zone, on the logo's own dark
background colour (#000005). Legacy square and round PNGs for older use.
"""
import sys

try:
    from PIL import Image, ImageDraw
except ImportError:
    # Pillow was installed to /tmp/py in the build sandbox.
    sys.path.insert(0, "/tmp/py")
    from PIL import Image, ImageDraw

SRC = "aether-logo.jpg"
RES = "app/src/main/res/"
BG = (0, 0, 5)
FILL_DP = 66.0
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}

src = Image.open(SRC).convert("RGB")


def adaptive_fg(px):
    """Transparent 108dp foreground with the logo at 66dp in the centre."""
    canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    side = round(px * FILL_DP / 108.0)
    logo = src.resize((side, side), Image.LANCZOS).convert("RGBA")
    off = (px - side) // 2
    canvas.paste(logo, (off, off))
    return canvas


def circle_mask(px):
    m = Image.new("L", (px * 4, px * 4), 0)
    ImageDraw.Draw(m).ellipse((0, 0, px * 4 - 1, px * 4 - 1), fill=255)
    return m.resize((px, px), Image.LANCZOS)


def round_icon(px):
    """Round legacy icon: logo at 88% inside a solid dark circle."""
    base = Image.new("RGB", (px, px), BG)
    side = round(px * 0.88)
    logo = src.resize((side, side), Image.LANCZOS)
    off = (px - side) // 2
    base.paste(logo, (off, off))
    out = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    out.paste(base, (0, 0), circle_mask(px))
    return out


for name, scale in DENSITIES.items():
    folder = RES + "mipmap-" + name + "/"
    # Legacy square launcher icon.
    side = round(48 * scale)
    src.resize((side, side), Image.LANCZOS).save(folder + "ic_launcher.webp", quality=92, method=6)
    # Legacy round launcher icon.
    round_icon(round(48 * scale)).save(folder + "ic_launcher_round.webp", quality=92, method=6)

    # Adaptive foreground (referenced by mipmap-anydpi-v26).
    fg_px = round(108 * scale)
    drawable = RES + "drawable-" + name + "/"
    adaptive_fg(fg_px).save(drawable + "ic_launcher_foreground.webp", quality=92, method=6)

# In-app logo: one 360px WebP (120dp at xxhdpi) used for small and large spots.
logo_px = 360
src.resize((logo_px, logo_px), Image.LANCZOS).save(
    RES + "drawable-xxhdpi/ic_logo.webp", quality=92, method=6
)
print("icons generated")

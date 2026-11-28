"""Writes Haze's Android launcher icon (adaptive icon layers) as vector drawables.

The same picture as the desktop icon (assets/icon.png): a pink-to-violet square with a music
note and a sparkle. Run from the android/ folder; pass --preview PATH to also draw a PNG.
"""
import math
import sys
from pathlib import Path

RES = Path("app/src/main/res")
START, END = "#F5589A", "#8A3EE6"

# The note, in Lucide's 24-unit space ("music"): two heads and the stems with their beam.
SCALE, TX, TY = 2.05, 31.9, 32.4
HEADS = [(5.9, 18, 3.8), (17.9, 16, 3.8)]
STEMS = "M9,18V5l12,-2v13"
STEM_WIDTH = 2.7
# A four-pointed sparkle, in the 108-unit icon space.
SPARKLE = (35.5, 36.0, 8.0)


def sparkle_path(cx, cy, r):
    return (f"M{cx},{cy - r}Q{cx},{cy} {cx + r},{cy}Q{cx},{cy} {cx},{cy + r}"
            f"Q{cx},{cy} {cx - r},{cy}Q{cx},{cy} {cx},{cy - r}Z")


def circle_path(cx, cy, r):
    return f"M{cx - r},{cy}a{r},{r} 0,1 1,{2 * r},0a{r},{r} 0,1 1,{-2 * r},0Z"


def glyph(color):
    heads = "".join(circle_path(x, y, r) for x, y, r in HEADS)
    return f"""    <group android:scaleX="{SCALE}" android:scaleY="{SCALE}" android:translateX="{TX}" android:translateY="{TY}">
        <path android:fillColor="{color}" android:pathData="{heads}" />
        <path android:pathData="{STEMS}" android:strokeColor="{color}" android:strokeWidth="{STEM_WIDTH}"
            android:strokeLineCap="round" android:strokeLineJoin="round" />
    </group>
    <path android:fillColor="{color}" android:pathData="{sparkle_path(*SPARKLE)}" />
"""


def vector(body, extra_ns=""):
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by android/tools/make_icon.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"{extra_ns}
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
{body}</vector>
"""


def gradient_fill(path):
    return f"""    <path android:pathData="{path}">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="18" android:startY="18" android:endX="90" android:endY="90">
                <item android:offset="0" android:color="#FF{START[1:]}" />
                <item android:offset="1" android:color="#FF{END[1:]}" />
            </gradient>
        </aapt:attr>
    </path>
"""


AAPT = '\n    xmlns:aapt="http://schemas.android.com/aapt"'


def write():
    (RES / "drawable").mkdir(parents=True, exist_ok=True)
    (RES / "mipmap-anydpi").mkdir(parents=True, exist_ok=True)
    (RES / "drawable/ic_launcher_background.xml").write_text(vector(gradient_fill("M0,0h108v108h-108z"), AAPT))
    (RES / "drawable/ic_launcher_foreground.xml").write_text(vector(glyph("#FFFFFFFF")))
    (RES / "drawable/ic_launcher_monochrome.xml").write_text(vector(glyph("#FFFFFFFF")))
    (RES / "drawable/ic_splash.xml").write_text(vector(gradient_fill(circle_path(54, 54, 40)) + glyph("#FFFFFFFF"), AAPT))
    (RES / "mipmap-anydpi/ic_launcher.xml").write_text("""<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
""")


def preview(path, size=432):
    """A rough drawing of the masked icon, to check the composition."""
    from PIL import Image, ImageDraw
    k = size / 108
    hexrgb = lambda h: tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))
    a, b = hexrgb(START), hexrgb(END)
    img = Image.new("RGBA", (size, size))
    px = img.load()
    for y in range(size):
        for x in range(size):
            t = min(max(((x + y) / k / 2 - 18) / 72, 0), 1)
            px[x, y] = tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3)) + (255,)
    d = ImageDraw.Draw(img)
    for cx, cy, r in HEADS:
        X, Y, R = (TX + cx * SCALE) * k, (TY + cy * SCALE) * k, r * SCALE * k
        d.ellipse([X - R, Y - R, X + R, Y + R], fill="white")
    pts = [(9, 18), (9, 5), (21, 3), (21, 16)]
    w = STEM_WIDTH * SCALE * k
    P = [((TX + x * SCALE) * k, (TY + y * SCALE) * k) for x, y in pts]
    d.line(P, fill="white", width=round(w), joint="curve")
    for X, Y in (P[0], P[-1]):
        d.ellipse([X - w / 2, Y - w / 2, X + w / 2, Y + w / 2], fill="white")
    cx, cy, r = SPARKLE
    star = []
    for i in range(64):
        t = i / 64 * 2 * math.pi
        c, s = math.cos(t), math.sin(t)
        # Astroid-like: the quadratic-curve sparkle.
        star.append(((cx + r * c ** 3) * k, (cy + r * s ** 3) * k))
    d.polygon(star, fill="white")
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([18 * k, 18 * k, 90 * k, 90 * k], radius=16 * k, fill=255)
    out = Image.new("RGBA", (size, size), (15, 15, 20, 255))
    out.paste(img, (0, 0), mask)
    ImageDraw.Draw(out).ellipse([21 * k, 21 * k, 87 * k, 87 * k], outline=(255, 255, 0, 90), width=2)
    out.save(path)


if __name__ == "__main__":
    write()
    if "--preview" in sys.argv:
        preview(sys.argv[sys.argv.index("--preview") + 1])

"""Turns Lucide SVG icons (https://lucide.dev, ISC licence) into Compose ImageVectors.

Usage: python3 make_icons.py <folder of lucide .svg files> > shared/.../ui/icons/Lucide.kt
Each icon becomes a list of SVG path strings, drawn with Lucide's 2-unit round stroke.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

# Extra shapes that aren't in Lucide (or were renamed there), in the same 24-unit style.
EXTRA = {
    "music": ["M9 18V5l12-2v13", "M3 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0"],
    "triangle-alert": ["m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3", "M12 9v4", "M12 17h.01"],
}


def num(v):
    return float(v) if v is not None else 0.0


def f(v):
    s = f"{v:.3f}".rstrip("0").rstrip(".")
    return s if s not in ("-0", "") else "0"


def element_path(el):
    tag = el.tag.split("}")[-1]
    a = el.attrib
    if tag == "path":
        return a["d"]
    if tag == "circle":
        cx, cy, r = num(a.get("cx")), num(a.get("cy")), num(a.get("r"))
        return f"M{f(cx - r)} {f(cy)}a{f(r)} {f(r)} 0 1 0 {f(2 * r)} 0a{f(r)} {f(r)} 0 1 0 {f(-2 * r)} 0"
    if tag == "ellipse":
        cx, cy, rx, ry = num(a.get("cx")), num(a.get("cy")), num(a.get("rx")), num(a.get("ry"))
        return f"M{f(cx - rx)} {f(cy)}a{f(rx)} {f(ry)} 0 1 0 {f(2 * rx)} 0a{f(rx)} {f(ry)} 0 1 0 {f(-2 * rx)} 0"
    if tag == "line":
        return f"M{f(num(a.get('x1')))} {f(num(a.get('y1')))}L{f(num(a.get('x2')))} {f(num(a.get('y2')))}"
    if tag in ("polyline", "polygon"):
        pts = [float(p) for p in re.split(r"[\s,]+", a["points"].strip()) if p]
        pairs = list(zip(pts[::2], pts[1::2]))
        d = "M" + "L".join(f"{f(x)} {f(y)}" for x, y in pairs)
        return d + ("Z" if tag == "polygon" else "")
    if tag == "rect":
        x, y, w, h = num(a.get("x")), num(a.get("y")), num(a.get("width")), num(a.get("height"))
        rx = num(a.get("rx", a.get("ry")))
        ry = num(a.get("ry", a.get("rx")))
        rx, ry = min(rx, w / 2), min(ry, h / 2)
        if rx == 0:
            return f"M{f(x)} {f(y)}h{f(w)}v{f(h)}h{f(-w)}Z"
        return (f"M{f(x + rx)} {f(y)}h{f(w - 2 * rx)}a{f(rx)} {f(ry)} 0 0 1 {f(rx)} {f(ry)}v{f(h - 2 * ry)}"
                f"a{f(rx)} {f(ry)} 0 0 1 {f(-rx)} {f(ry)}h{f(-(w - 2 * rx))}a{f(rx)} {f(ry)} 0 0 1 {f(-rx)} {f(-ry)}"
                f"v{f(-(h - 2 * ry))}a{f(rx)} {f(ry)} 0 0 1 {f(rx)} {f(-ry)}Z")
    raise ValueError(f"unsupported element {tag}")


def camel(name):
    return "".join(p.capitalize() for p in name.split("-"))


def main():
    folder = Path(sys.argv[1])
    icons = {}
    for svg in sorted(folder.glob("*.svg")):
        root = ET.parse(svg).getroot()
        icons[svg.stem] = [element_path(el) for el in root.iter() if el is not root]
    icons.update(EXTRA)
    out = ["// Made by android/tools/make_icons.py from Lucide (https://lucide.dev, ISC licence).",
           "package haze.ui.icons", "", "import androidx.compose.ui.graphics.vector.ImageVector", "",
           "object Lucide {"]
    for name in sorted(icons):
        paths = ", ".join('"' + p.replace('"', '') + '"' for p in icons[name])
        out.append(f"    val {camel(name)}: ImageVector by lazy {{ strokeIcon(\"{name}\", {paths}) }}")
    out.append("}")
    print("\n".join(out))


main()

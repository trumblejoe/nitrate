#!/usr/bin/env python3
"""Draws every app's icon and the TV app's banner, so they all look alike.

The icon is a cracked letter R, deep red to ember on near black; the banner is a black feather on
deep red with the name beside it. Mock-ups: https://claude.ai/artifact/76Ppb2hgTDXVY86ZD98G19
("Raven, quieter": Quiet R and Black feather).

Needs cairosvg and Pillow (pip install cairosvg pillow). Run from the repository root:
python3 tools/generate-icons.py
"""
import io
import json
import math
import random
from pathlib import Path

import cairosvg
from PIL import Image

# ---- The icon, in the Android launcher's 108 units (18 to 90 shows; a circle of 33 is always seen) ----

STEM = "M35.5,28H47.5V77C47.5,79 48.8,80 51,80.3V81.5H35.5V80.3C38,80 39.5,79 39.5,77V32.5C39.5,30.5 38,29.5 35.5,29.2Z"
BOWL = "M46,28H56C69,28 74.5,34 74.5,42C74.5,50.5 68,56.3 56,56.6H46V54.2H54C62.5,54.2 66,49.5 66,42.2C66,35 62.5,30.5 54.5,30.5H46Z"
LEG = "M52,55.5C58,55.5 61,57 64.5,62L71,71.5C75,77.3 78,80 83,80.3V81.5H75C70,81.5 67.5,79 64.5,74.5L57,63C54.8,59.5 53,57.5 50,57Z"
CRACK = "M31,63.5L39.5,60.5L44,62L51,58L57,59.5L61,52L68.5,50L74,45L80,44"
R_SCALE, R_X, R_Y = 0.88, 1.48, 6.48
R_FILL = [(0, "#7E1418"), (0.55, "#B3261E"), (1, "#E2622B")]
BACK = [(0, "#1B1819"), (1, "#0A090A")]
CRACK_FILL = "#100E0F"

# ---- The banner, 320 by 180 ----

RED = [(0, "#A3231C"), (0.55, "#6E1214"), (1, "#33080B")]
# "RAVEN" as outlines, drawn from Cormorant SC Medium (SIL Open Font License 1.1).
NAME = (
    "M11.56 -12.54 14.22 -13.38Q17.6 -8.44 19.88 -5.68Q22.17 -2.93 23.95 -1.69Q25.74 -0.46 27.41 -0.46Q27.53 -0.46 27.53 -0.23Q27.53 0 27.41 0H21.73Q20.74 0 18.07 -3.31Q15.41 -6.61 11.56 -12.54Z"
    "M18.47 -19.08Q18.47 -17.21 17.3 -15.58Q16.13 -13.95 14.18 -12.96Q12.23 -11.97 10.05 -11.97Q9.22 -11.97 8.1 -12.05V-3.08Q8.1 -1.94 8.34 -1.39Q8.58 -0.84 9.24 -0.65Q9.89 -0.46 11.32 -0.46Q11.44 -0.46 11.44 -0.23Q11.44 0 11.32 0Q10.09 0 9.37 -0.04L6.51 -0.08L3.73 -0.04Q2.98 0 1.71 0Q1.59 0 1.59 -0.23Q1.59 -0.46 1.71 -0.46Q3.14 -0.46 3.81 -0.65Q4.49 -0.84 4.73 -1.39Q4.97 -1.94 4.97 -3.08V-20.67Q4.97 -21.81 4.73 -22.34Q4.49 -22.88 3.83 -23.09Q3.18 -23.29 1.75 -23.29Q1.67 -23.29 1.67 -23.52Q1.67 -23.75 1.75 -23.75L3.73 -23.71Q5.48 -23.64 6.51 -23.64Q7.23 -23.64 7.87 -23.67Q8.5 -23.71 8.98 -23.75Q10.29 -23.86 11.44 -23.86Q14.82 -23.86 16.64 -22.59Q18.47 -21.32 18.47 -19.08Z"
    "M10.69 -23.22Q9.65 -23.22 9.12 -23.03Q8.58 -22.84 8.34 -22.29Q8.1 -21.74 8.1 -20.6V-13.03Q9.61 -12.88 10.45 -12.88Q12.99 -12.88 14.08 -13.96Q15.17 -15.05 15.17 -17.71Q15.17 -20.71 13.98 -21.96Q12.79 -23.22 10.69 -23.22Z"
    "M36.19 -13.07H44.37L44.65 -12.2H35.59Z"
    "M55.02 0Q54.26 0 52.67 -0.08Q51 -0.15 50.29 -0.15Q49.38 -0.15 48.03 -0.08Q46.67 0 46 0Q45.84 0 45.84 -0.23Q45.84 -0.46 46 -0.46Q47.35 -0.46 47.95 -0.7Q48.54 -0.95 48.54 -1.6Q48.54 -2.24 47.95 -3.38L39.41 -20.37L40.68 -22.19L32.93 -5.02Q32.37 -3.72 32.37 -2.89Q32.37 -1.67 33.37 -1.06Q34.36 -0.46 36.23 -0.46Q36.43 -0.46 36.43 -0.23Q36.43 0 36.23 0Q35.51 0 34.16 -0.08Q32.65 -0.15 31.54 -0.15Q30.51 -0.15 29.08 -0.08Q27.81 0 27.01 0Q26.85 0 26.85 -0.23Q26.85 -0.46 27.01 -0.46Q28.12 -0.46 28.9 -0.87Q29.67 -1.29 30.39 -2.32Q31.1 -3.34 32.02 -5.36L40.48 -24.02Q40.52 -24.13 40.76 -24.15Q40.99 -24.17 41.03 -24.02L50.57 -5.21Q51.96 -2.43 52.89 -1.44Q53.82 -0.46 55.02 -0.46Q55.22 -0.46 55.22 -0.23Q55.22 0 55.02 0Z"
    "M81.63 -23.29Q78.77 -23.29 77.34 -19.84L69.24 -0.04Q69.2 0.11 68.8 0.11Q68.4 0.11 68.36 -0.04L58.39 -20.6Q57.68 -22.04 56.94 -22.67Q56.21 -23.29 55.14 -23.29Q55.02 -23.29 55.02 -23.52Q55.02 -23.75 55.14 -23.75L56.37 -23.71Q57.4 -23.64 58.31 -23.64Q60.46 -23.64 62.44 -23.71Q63.08 -23.75 64.07 -23.75Q64.19 -23.75 64.19 -23.52Q64.19 -23.29 64.07 -23.29Q61.61 -23.29 61.61 -21.85Q61.61 -21.24 62.01 -20.48L70.15 -3.53L68.72 -1.33L76.39 -20.03Q76.71 -20.86 76.71 -21.43Q76.71 -23.29 73.69 -23.29Q73.57 -23.29 73.57 -23.52Q73.57 -23.75 73.69 -23.75L75.47 -23.71Q76.98 -23.64 78.1 -23.64Q78.93 -23.64 79.96 -23.71L81.63 -23.75Q81.75 -23.75 81.75 -23.52Q81.75 -23.29 81.63 -23.29Z"
    "M83.18 -0.46Q84.61 -0.46 85.27 -0.65Q85.92 -0.84 86.16 -1.39Q86.4 -1.94 86.4 -3.08V-20.67Q86.4 -21.81 86.16 -22.34Q85.92 -22.88 85.27 -23.09Q84.61 -23.29 83.18 -23.29Q83.06 -23.29 83.06 -23.52Q83.06 -23.75 83.18 -23.75H99.39Q99.78 -23.75 99.78 -23.41L99.86 -18.62Q99.86 -18.51 99.65 -18.49Q99.43 -18.47 99.39 -18.58Q99.11 -20.67 97.84 -21.77Q96.57 -22.88 94.5 -22.88H92.48Q90.73 -22.88 90.13 -22.38Q89.54 -21.89 89.54 -20.52V-3.23Q89.54 -1.86 90.07 -1.37Q90.61 -0.87 92.24 -0.87H94.86Q97.08 -0.87 98.57 -2.15Q100.06 -3.42 100.62 -5.78Q100.62 -5.85 100.78 -5.85Q100.9 -5.85 101 -5.79Q101.1 -5.74 101.1 -5.7Q100.7 -2.96 100.7 -0.57Q100.7 -0.27 100.58 -0.13Q100.46 0 100.1 0H83.18Q83.06 0 83.06 -0.23Q83.06 -0.46 83.18 -0.46Z"
    "M93.83 -11.93H88.03V-12.81H93.91Q95.93 -12.81 96.88 -13.47Q97.84 -14.14 97.84 -15.54Q97.84 -15.62 98.06 -15.62Q98.28 -15.62 98.28 -15.54L98.24 -12.35L98.28 -10.64Q98.35 -9.42 98.35 -8.74Q98.35 -8.66 98.12 -8.66Q97.88 -8.66 97.88 -8.74Q97.88 -10.37 96.9 -11.15Q95.93 -11.93 93.83 -11.93Z"
    "M107.85 -22.88 108.88 -22.8V-4.33Q108.88 -2.36 109.66 -1.41Q110.43 -0.46 112.02 -0.46Q112.1 -0.46 112.1 -0.23Q112.1 0 112.02 0Q110.99 0 110.43 -0.04L108.4 -0.08L106.26 -0.04Q105.66 0 104.51 0Q104.43 0 104.43 -0.23Q104.43 -0.46 104.51 -0.46Q106.22 -0.46 107.03 -1.41Q107.85 -2.36 107.85 -4.33Z"
    "M127.51 0.57 108.8 -20.63Q107.49 -22.12 106.46 -22.7Q105.43 -23.29 104.39 -23.29Q104.31 -23.29 104.31 -23.52Q104.31 -23.75 104.39 -23.75L105.94 -23.71Q106.42 -23.67 107.29 -23.67L109.32 -23.71Q109.72 -23.75 110.23 -23.75Q110.55 -23.75 110.71 -23.6Q110.87 -23.45 111.19 -22.99L112.14 -21.77L127.63 -3.91L127.95 0.49Q127.95 0.57 127.77 0.61Q127.59 0.65 127.51 0.57Z"
    "M127.95 0.49 126.96 -0.68V-19.38Q126.96 -21.36 126.2 -22.32Q125.45 -23.29 123.86 -23.29Q123.78 -23.29 123.78 -23.52Q123.78 -23.75 123.86 -23.75L125.45 -23.71Q126.64 -23.64 127.47 -23.64Q128.19 -23.64 129.54 -23.71L131.21 -23.75Q131.28 -23.75 131.28 -23.52Q131.28 -23.29 131.21 -23.29Q127.95 -23.29 127.95 -19.38Z"
)


def stops(colours):
    return "".join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in colours)


def icon_svg(size, corner=0.0, window=72):
    """The icon as the launcher shows it: the middle [window] units, corners rounded by [corner] (0 to 0.5)."""
    at = 54 - window / 2
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="{at} {at} {window} {window}">
<defs><radialGradient id="g" gradientUnits="userSpaceOnUse" cx="54" cy="50" r="70">{stops(BACK)}</radialGradient>
<linearGradient id="r" gradientUnits="userSpaceOnUse" x1="50" y1="26" x2="56" y2="84">{stops(R_FILL)}</linearGradient></defs>
<rect x="{at}" y="{at}" width="{window}" height="{window}" rx="{window * corner}" fill="url(#g)"/>
<g transform="translate({R_X} {R_Y}) scale({R_SCALE})">
<path fill="#000" fill-opacity="0.6" transform="translate(-0.8 -0.9)" d="{STEM}{BOWL}{LEG}"/>
<path fill="url(#r)" d="{STEM}{BOWL}{LEG}"/>
<path fill="none" stroke="{CRACK_FILL}" stroke-width="1.3" stroke-linejoin="bevel" d="{CRACK}"/></g></svg>"""


def feather():
    """A feather as its barbs, from the quill (bottom left) to the tip, with three splits."""
    random.seed(2)
    a, b, c = (34, 87), (46, 58), (73, 23)
    splits = ((0.36, 1), (0.6, -1), (0.74, 1))
    start, count, width = 0.2, 64, 17.5
    barbs = []
    for i in range(count):
        u = i / (count - 1)
        t = start + (1 - start) * u
        x, y = ((1 - t) ** 2 * a[k] + 2 * t * (1 - t) * b[k] + t * t * c[k] for k in (0, 1))
        dx, dy = (2 * (1 - t) * (b[k] - a[k]) + 2 * t * (c[k] - b[k]) for k in (0, 1))
        n = math.hypot(dx, dy)
        dx, dy = dx / n, dy / n
        shape = min(1, (u / 0.22) ** 0.7) * (1 - u ** 3.2) ** 0.8
        for side in (1, -1):
            length = width * shape * (1 if side == 1 else 0.72)
            if length < 0.6 or any(s == side and 0 <= t - at < 0.028 for at, s in splits):
                continue
            if any(s == side and -0.07 < t - at < 0 for at, s in splits):
                length *= 0.9
            length *= random.uniform(0.97, 1.02)
            px, py = -dy * side, dx * side
            ex, ey = x + px * length * 0.62 + dx * length * 0.95, y + py * length * 0.62 + dy * length * 0.95
            cx, cy = x + px * length * 0.5 + dx * length * 0.25, y + py * length * 0.5 + dy * length * 0.25
            colour = "#0D090A" if side == 1 else "#1A0D0E"
            barbs.append(f'<path stroke="{colour}" d="M{x:.2f},{y:.2f}Q{cx:.2f},{cy:.2f} {ex:.2f},{ey:.2f}"/>')
    return (
        f'<g fill="none" stroke-width="1.5" stroke-linecap="round">{"".join(barbs)}'
        f'<path stroke="#8E1D1A" stroke-width="1" d="M{a[0]},{a[1]}Q{b[0]},{b[1]} {c[0]},{c[1]}"/></g>'
    )


def banner_svg(width):
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{width * 9 // 16}" viewBox="0 0 320 180">
<defs><radialGradient id="g" gradientUnits="userSpaceOnUse" cx="86.2" cy="70.6" r="136.8">{stops(RED)}</radialGradient>
<linearGradient id="v" gradientUnits="userSpaceOnUse" x1="110" y1="0" x2="230" y2="0">
<stop offset="0" stop-color="#050506" stop-opacity="0"/><stop offset="1" stop-color="#050506" stop-opacity="0.82"/></linearGradient></defs>
<rect width="320" height="180" fill="url(#g)"/>
<g transform="translate(-24 -13) scale(1.9)"><g transform="translate(6.98 5.48) scale(0.88)">{feather()}</g></g>
<rect width="320" height="180" fill="url(#v)"/>
<path fill="#F0E4D6" transform="translate(174 103.3)" d="{NAME}"/></svg>"""


def image(svg):
    return Image.open(io.BytesIO(cairosvg.svg2png(svg.encode()))).convert("RGBA")


def write(path, text):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text(text)


HEAD = "<!-- Drawn by tools/generate-icons.py: change it there. -->\n"
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'


def android_gradient(kind, where, colours):
    items = "\n".join(f'                <item android:offset="{o}" android:color="{c}" />' for o, c in colours)
    return f"""        <aapt:attr name="android:fillColor">
            <gradient android:type="{kind}" {where}>
{items}
            </gradient>
        </aapt:attr>"""


def android(app):
    res = f"{app}/src/main/res/drawable"
    size = 'android:width="108dp" android:height="108dp"\n    android:viewportWidth="108" android:viewportHeight="108"'
    back = android_gradient("radial", 'android:centerX="54" android:centerY="50" android:gradientRadius="70"', BACK)
    write(f"{res}/ic_launcher_background.xml", f"""{HEAD}<vector {NS}
    xmlns:aapt="http://schemas.android.com/aapt"
    {size}>
    <path android:pathData="M0,0h108v108h-108z">
{back}
    </path>
</vector>
""")
    letter = android_gradient("linear", 'android:startX="50" android:startY="26" android:endX="56" android:endY="84"', R_FILL)
    write(f"{res}/ic_launcher_foreground.xml", f"""{HEAD}<vector {NS}
    xmlns:aapt="http://schemas.android.com/aapt"
    {size}>
    <group android:translateX="{R_X}" android:translateY="{R_Y}" android:scaleX="{R_SCALE}" android:scaleY="{R_SCALE}">
        <group android:translateX="-0.8" android:translateY="-0.9">
            <path android:fillColor="#000000" android:fillAlpha="0.6"
                android:pathData="{STEM}{BOWL}{LEG}" />
        </group>
        <path android:pathData="{STEM}{BOWL}{LEG}">
{letter}
        </path>
        <path android:strokeColor="{CRACK_FILL}" android:strokeWidth="1.3" android:strokeLineJoin="bevel"
            android:pathData="{CRACK}" />
    </group>
</vector>
""")
    # Android 7, before adaptive icons: the same two layers, square.
    write(f"{app}/src/main/res/mipmap/ic_launcher.xml", f"""{HEAD}<layer-list {NS}>
    <item android:drawable="@drawable/ic_launcher_background" />
    <item android:drawable="@drawable/ic_launcher_foreground" />
</layer-list>
""")


def main():
    for app in ("tv", "mobile"):
        android(app)
    # The banner is 160 by 90 dp: 320 by 180 on a 1080p TV, twice that on a 4K one.
    for density, width in (("xhdpi", 320), ("xxxhdpi", 640)):
        out = Path(f"tv/src/main/res/drawable-{density}/banner.webp")
        out.parent.mkdir(parents=True, exist_ok=True)
        image(banner_svg(width * 2)).convert("RGB").resize((width, width * 9 // 16), Image.LANCZOS).save(out, quality=95, method=6)

    # Corners rounded like Windows 11's app icons.
    pc = image(icon_svg(1024, corner=0.18))
    pc.resize((512, 512), Image.LANCZOS).save("desktop/icons/nitrate.png")
    pc.save("desktop/icons/nitrate.ico", sizes=[(n, n) for n in (16, 24, 32, 48, 64, 128, 256)])
    pc.resize((256, 256), Image.LANCZOS).save("desktop/src/main/resources/nitrate-icon.png")

    # iOS rounds the corners itself and refuses transparency; Xcode makes the smaller sizes.
    assets = Path("iosApp/Nitrate/Assets.xcassets")
    info = {"author": "xcode", "version": 1}
    write(assets / "Contents.json", json.dumps({"info": info}, indent=2) + "\n")
    write(assets / "AppIcon.appiconset/Contents.json", json.dumps({
        "images": [{"filename": "icon.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}],
        "info": info,
    }, indent=2) + "\n")
    image(icon_svg(1024)).convert("RGB").save(assets / "AppIcon.appiconset/icon.png")


if __name__ == "__main__":
    main()

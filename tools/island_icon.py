"""Renders the compact Glassify island (glass pill with equalizer bars) on a transparent PNG.

Pure standard library, no Pillow or numpy needed:
    python tools/island_icon.py                      -> build/modrinth_icon.png, 512 x 512
    python tools/island_icon.py --size 1024 --out icon.png --opacity 0.35 --no-shadow

The shapes and lighting follow island_body.glsl (MODE_LIQUID): a pill of dark tint with a rim highlight
facing LIGHT_DIR, a top sheen and an inner glow; only the backdrop is left out, so the glass stays see-through.
"""
import argparse
import math
import os
import struct
import zlib

TINT = (0.043, 0.043, 0.051)
LIGHT_DIR = (-0.55, -0.83)

# Compact island without a cover, in island units (DynamicIsland).
PILL_W, PILL_H = 30.0, 18.0
BARS, BAR_W, BAR_GAP, BAR_H = 5, 2.0, 1.0, 10.0


def rounded_box(px, py, hx, hy, r):
    qx, qy = abs(px) - hx + r, abs(py) - hy + r
    return math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - r


def smoothstep(a, b, x):
    t = min(max((x - a) / (b - a), 0.0), 1.0)
    return t * t * (3 - 2 * t)


def over(dst, src):
    """Straight-alpha "source over destination"."""
    sr, sg, sb, sa = src
    dr, dg, db, da = dst
    a = sa + da * (1 - sa)
    if a <= 0:
        return (0.0, 0.0, 0.0, 0.0)
    k = da * (1 - sa)
    return ((sr * sa + dr * k) / a, (sg * sa + dg * k) / a, (sb * sa + db * k) / a, a)


def render(size, opacity, shadow, bar_level, gloss_k=1.0):
    k = size * 0.84 / PILL_W                 # pixels per island unit
    cx, cy = size / 2, size / 2 - k * 0.4     # leave a little more room for the shadow below
    hx, hy = PILL_W * k / 2, PILL_H * k / 2
    radius = hy
    rim_w = k * 0.9
    glow_w = min(radius, 40.0 * k / 3) * 0.6

    bars_w = BARS * BAR_W + (BARS - 1) * BAR_GAP
    bar_h = BAR_H * bar_level * k
    bar_hw = BAR_W * k / 2
    bar_x0 = cx - bars_w * k / 2 + bar_hw
    bar_step = (BAR_W + BAR_GAP) * k

    shadow_dy, shadow_m = k * 0.9, k * 1.6

    rows = []
    for j in range(size):
        y = j + 0.5
        row = bytearray()
        for i in range(size):
            x = i + 0.5
            px, py = x - cx, y - cy
            pixel = (0.0, 0.0, 0.0, 0.0)

            d = rounded_box(px, py, hx, hy, radius)
            coverage = min(max(0.5 - d, 0.0), 1.0)

            if shadow:
                # Only outside the pill: under see-through glass it would darken the glass itself.
                ds = rounded_box(px, py - shadow_dy, hx, hy, radius)
                a = 0.32 * (1 - smoothstep(-shadow_m * 0.6, shadow_m, ds)) * (1 - coverage)
                if a > 0.001:
                    pixel = (0.0, 0.0, 0.0, a)
            if coverage > 0:
                nx = rounded_box(px + 1, py, hx, hy, radius) - rounded_box(px - 1, py, hx, hy, radius)
                ny = rounded_box(px, py + 1, hx, hy, radius) - rounded_box(px, py - 1, hx, hy, radius)
                nl = math.hypot(nx, ny) + 1e-5
                nx, ny = nx / nl, ny / nl
                v = (py + hy) / (2 * hy)

                bend = (1 - min(max(-d / radius, 0.0), 1.0)) ** 3
                rim = 1 - smoothstep(0.0, rim_w, -d)
                facing = max(nx * LIGHT_DIR[0] + ny * LIGHT_DIR[1], 0.0)
                away = max(-(nx * LIGHT_DIR[0] + ny * LIGHT_DIR[1]), 0.0)
                highlight = rim * (0.30 + 0.70 * facing ** 2 + 0.35 * away ** 3) * gloss_k
                sheen = max(1 - v * 1.6, 0.0) ** 2.5 * 0.06 * gloss_k
                glow = (1 - smoothstep(0.0, glow_w, -d)) * (0.06 + facing ** 3 * 0.30) * gloss_k
                light = highlight + sheen + glow

                # Light is white added on top of the tint; on see-through glass it also makes the pixel less clear.
                alpha = min(opacity + bend * 0.10 + light * 0.9, 1.0)
                rgb = [min(TINT[c] * opacity / alpha + light / alpha, 1.0) for c in range(3)]
                rgb = [c * (1 - bend * 0.12) for c in rgb]
                pixel = over(pixel, (rgb[0], rgb[1], rgb[2], alpha * coverage))

                for b in range(BARS):
                    # Tallest on the left, down to a dot on the right.
                    h = max(bar_h * (1 - b / BARS), 2 * bar_hw)
                    db = rounded_box(px - (bar_x0 - cx + b * bar_step), py, bar_hw, h / 2, bar_hw)
                    ca = min(max(0.5 - db, 0.0), 1.0)
                    if ca > 0:
                        pixel = over(pixel, (1.0, 1.0, 1.0, 0.96 * ca))
                        break

            r, g, bl, a = pixel
            row += bytes((round(r * 255), round(g * 255), round(bl * 255), round(a * 255)))
        rows.append(bytes(row))
    return rows


def write_png(path, size, rows):
    def chunk(tag, data):
        return struct.pack('>I', len(data)) + tag + data + struct.pack('>I', zlib.crc32(tag + data) & 0xFFFFFFFF)

    raw = b''.join(b'\x00' + r for r in rows)
    png = (b'\x89PNG\r\n\x1a\n'
           + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0))
           + chunk(b'IDAT', zlib.compress(raw, 9))
           + chunk(b'IEND', b''))
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, 'wb') as fh:
        fh.write(png)


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--size', type=int, default=512, help='width and height in pixels (default 512)')
    ap.add_argument('--out', default='build/modrinth_icon.png', help='output PNG path')
    ap.add_argument('--opacity', type=float, default=0.22, help='glass tint opacity, 0 clear .. 1 solid (default 0.22)')
    ap.add_argument('--bars', type=float, default=1.0,
                    help='height of the tallest (left) bar as a share of the full 10 units (default 1.0)')
    ap.add_argument('--gloss', type=float, default=1.0, help='strength of the rim light and highlights (default 1.0)')
    ap.add_argument('--no-shadow', action='store_true', help='leave out the soft shadow under the pill')
    args = ap.parse_args()

    rows = render(args.size, args.opacity, not args.no_shadow, args.bars, args.gloss)
    write_png(args.out, args.size, rows)
    print(f'{args.out}: {args.size}x{args.size}')


if __name__ == '__main__':
    main()

#!/usr/bin/env python3
"""Builds feature-foldable-1024x500.png: the app icon + name on the left and the
foldable screenshot in a device frame on the right, in the style of
feature.svg (dark radial gradient, faint map grid, GEEPS green)."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).resolve().parent
ICON = HERE / "icon-512.png"
SHOT = HERE.parent / "screenshots" / "foldable-1-pin.png"
OUT = HERE / "feature-foldable-1024x500.png"

W, H = 1024, 500
GREEN = (0x2E, 0xE6, 0xA6)
FONT_BOLD = "/usr/share/fonts/liberation/LiberationSans-Bold.ttf"
FONT_REG = "/usr/share/fonts/liberation/LiberationSans-Regular.ttf"
S = 2  # draw at 2x, downsample at the end for smooth edges


def radial_bg(w, h):
    # Same gradient as feature.svg: #14332C at the focus -> #0E1116.
    inner, outer = (0x14, 0x33, 0x2C), (0x0E, 0x11, 0x16)
    cx, cy, r = 0.74 * w, 0.5 * h, 0.6 * w
    small = Image.new("RGB", (w // 8, h // 8))
    px = small.load()
    for y in range(small.height):
        for x in range(small.width):
            d = min(1.0, (((x * 8 - cx) ** 2 + (y * 8 - cy) ** 2) ** 0.5) / r)
            px[x, y] = tuple(round(a + (b - a) * d) for a, b in zip(inner, outer))
    return small.resize((w, h), Image.BICUBIC)


def rounded(img, radius):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, *img.size), radius, fill=255)
    out = Image.new("RGBA", img.size)
    out.paste(img, (0, 0), mask)
    return out


def main():
    w, h = W * S, H * S
    img = radial_bg(w, h).convert("RGBA")
    d = ImageDraw.Draw(img)
    for y in range(100, H, 100):
        d.line((0, y * S, w, y * S), fill=(0x1B, 0x2A, 0x2A), width=3)
    for x in range(100, W, 100):
        d.line((x * S, 0, x * S, h), fill=(0x1B, 0x2A, 0x2A), width=3)

    # Left: icon, name, tagline, features.
    icon = rounded(Image.open(ICON).convert("RGB").resize((132 * S, 132 * S), Image.LANCZOS), 30 * S)
    ring = Image.new("RGBA", (icon.width + 4 * S, icon.height + 4 * S))
    ImageDraw.Draw(ring).rounded_rectangle((0, 0, *ring.size), 32 * S, fill=(0x2E, 0xE6, 0xA6, 90))
    img.alpha_composite(ring, (58 * S, 78 * S))
    img.alpha_composite(icon, (60 * S, 80 * S))

    # Letter-spaced like feature.svg.
    big = ImageFont.truetype(FONT_BOLD, 92 * S)
    x = 58 * S
    for ch in "GEEPS":
        d.text((x, 242 * S), ch, font=big, fill=GREEN)
        x += d.textlength(ch, font=big) + 11 * S
    d.text((62 * S, 352 * S), "GPS location emulator", font=ImageFont.truetype(FONT_REG, 30 * S), fill=(0xE8, 0xED, 0xF3))
    d.text((62 * S, 398 * S), "Works on phones, foldables and tablets", font=ImageFont.truetype(FONT_REG, 21 * S), fill=(0x8B, 0x96, 0xA3))

    # Right: the unfolded device.
    sw, sh = 444, 370  # screen, same 1.2 aspect as the Pixel Fold inner display
    bez = 12
    fx, fy = 1024 - 46 - (sw + 2 * bez), (H - (sh + 2 * bez)) // 2
    fw, fh = sw + 2 * bez, sh + 2 * bez

    shadow = Image.new("RGBA", (w, h))
    ImageDraw.Draw(shadow).rounded_rectangle(
        ((fx + 6) * S, (fy + 14) * S, (fx + fw + 6) * S, (fy + fh + 14) * S), 34 * S, fill=(0, 0, 0, 170))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(18 * S)))

    d.rounded_rectangle((fx * S, fy * S, (fx + fw) * S, (fy + fh) * S), 34 * S, fill=(0x22, 0x26, 0x2D))
    d.rounded_rectangle((fx * S, fy * S, (fx + fw) * S, (fy + fh) * S), 34 * S, outline=(0x3A, 0x41, 0x4B), width=3 * S)
    shot = Image.open(SHOT).convert("RGB").resize((sw * S, sh * S), Image.LANCZOS)
    img.alpha_composite(rounded(shot, 22 * S), ((fx + bez) * S, (fy + bez) * S))

    # Fold crease down the middle of the inner screen: a soft shade band.
    crease = Image.new("RGBA", (w, h))
    cxm = (fx + fw / 2) * S
    cd = ImageDraw.Draw(crease)
    cd.rectangle((cxm - 5 * S, (fy + bez) * S, cxm + 5 * S, (fy + bez + sh) * S), fill=(0, 0, 0, 38))
    img.alpha_composite(crease.filter(ImageFilter.GaussianBlur(4 * S)))

    img.convert("RGB").resize((W, H), Image.LANCZOS).save(OUT, optimize=True)
    print(OUT)


if __name__ == "__main__":
    main()

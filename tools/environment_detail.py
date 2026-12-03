#!/usr/bin/env python3
"""Bake toroidal stylized marks for grass, woodland litter, gravel and sand."""
from pathlib import Path
from random import Random

from PIL import Image, ImageDraw

SIDE = 256
ROOT = Path(__file__).resolve().parents[1] / "core/src/main/resources/materials/landscape"


def marks(seed, count, shape):
    rng = Random(seed)
    tile = Image.new("L", (SIDE * 3, SIDE * 3), 123)
    draw = ImageDraw.Draw(tile)
    for _ in range(count):
        x, y = rng.randrange(SIDE), rng.randrange(SIDE)
        form, points, tone = shape(rng)
        for dx in (0, SIDE, SIDE * 2):
            for dy in (0, SIDE, SIDE * 2):
                at = [(x + dx + px, y + dy + py) for px, py in points]
                getattr(draw, form)(at, fill=tone)
    return tile.crop((SIDE, SIDE, SIDE * 2, SIDE * 2))


def tuft(rng):
    w, h = rng.randint(1, 4), rng.randint(2, 7)
    return "polygon", [(-w, 0), (1, -h), (w, 1), (0, 2)], rng.randint(72, 179)


def litter(rng):
    w, h = rng.randint(1, 5), rng.randint(1, 3)
    return "polygon", [(-w, h), (-1, -h), (w, -h), (w + 1, 0), (0, h + 1)], rng.randint(63, 180)


def gravel(rng):
    w, h = rng.randint(1, 7), rng.randint(1, 6)
    return "polygon", [(-w, 1), (-w // 2, -h), (w - 1, -h), (w, 1), (2, h), (-2, h)], rng.randint(62, 187)


def sand(rng):
    return "ellipse", [(0, 0), (rng.randint(2, 7), 1)], rng.randint(87, 160)


Image.merge("RGBA", (marks(11, 1450, tuft), marks(344, 910, litter),
                    marks(93, 500, gravel), marks(22, 690, sand))).save(ROOT / "environment-detail.png")

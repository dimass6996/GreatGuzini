#!/usr/bin/env python3
"""Build original seamless stylized albedo/height tiles for the regional renderer."""
from pathlib import Path

import numpy as np
from PIL import Image

SIZE = 256
ROOT = Path(__file__).resolve().parents[1] / "core/src/main/resources/materials/landscape"
Z, X = np.mgrid[0:SIZE, 0:SIZE] / SIZE
RNG = np.random.default_rng(41309)


def field(columns, rows, x=X, z=Z):
    lattice = RNG.uniform(-1, 1, (rows, columns))
    u, v = (x % 1) * columns, (z % 1) * rows
    i, j = np.floor(u).astype(int) % columns, np.floor(v).astype(int) % rows
    u, v = u % 1, v % 1
    u, v = u * u * (3 - 2 * u), v * v * (3 - 2 * v)
    a = lattice[j, i] * (1 - u) + lattice[j, (i + 1) % columns] * u
    b = lattice[(j + 1) % rows, i] * (1 - u) + lattice[(j + 1) % rows, (i + 1) % columns] * u
    return a * (1 - v) + b * v


def steep(lo, hi, value):
    u = np.clip((value - lo) / (hi - lo), 0, 1)
    return u * u * (3 - 2 * u)


def material(name, tone, height, warmth=0):
    channels = [tone + warmth, tone, tone - warmth * .75, height]
    values = np.uint8(np.clip(np.stack(channels, axis=-1), 0, 1) * 255 + .5)
    Image.fromarray(values).save(ROOT / (name + ".png"), optimize=True)


def main():
    ROOT.mkdir(parents=True, exist_ok=True)
    grass_warp = field(4, 5)
    meadow = field(7, 9, X + .044 * grass_warp, Z + .032 * field(5, 6))
    grass_bunches = steep(-.2, .7, field(23, 31))
    grass = .686 + .051 * meadow + .033 * grass_bunches + .024 * field(46, 63)
    material("grass", grass, .4 + .19 * grass_bunches + .10 * meadow, .011 * meadow)

    drift = field(6, 8)
    clay = field(9, 25, X + drift * .03, Z + drift * .06)
    grit = steep(.35, .9, field(50, 67))
    soil = .690 + .047 * drift + .044 * clay - .038 * grit
    material("soil", soil, .48 + .18 * clay + .16 * grit, .027 + .027 * drift)

    warp = field(4, 4)
    stratified = field(6, 17, X + .04 * warp, Z + .07 * warp + X)
    blocks = field(7, 7, X + .044 * warp, Z + .036 * field(5, 5))
    veins = np.abs(field(10, 4, X + .04 * warp, Z + .03 * stratified))
    fissure = (1 - steep(.018, .10, veins)) * steep(-.18, .64, blocks)
    panels = steep(-.05, .25, blocks + .22 * stratified)
    stone = .697 + .054 * stratified + .039 * panels - .053 * fissure + .014 * field(36, 41)
    material("stone", stone, .49 + .13 * panels + .095 * stratified - .12 * fissure, .012 * blocks)


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Draw review maps from the terrain and tree positions exported by auditForest."""
import argparse
import csv
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parents[2]
FORESTS = {
    "spruce": ("Еловый лес", "#1a553b"),
    "pine": ("Сосновый бор", "#428c61"),
    "birch": ("Берёзовая роща", "#9ebf52"),
    "mixed": ("Смешанный лес", "#758359"),
    "mountain": ("Горный лес", "#45415d"),
    "riparian": ("Прибрежный лес", "#248f9a"),
}
LOCAL_DENSITY = [(0, (237, 232, 210)), (0.25, (193, 214, 168)), (0.55, (125, 172, 125)),
                 (0.8, (61, 127, 93)), (1, (23, 74, 56))]
VIEWS = [
    ("silver-cascade", "Серебряный каскад"),
    ("canyon-floor", "Каменный каньон"),
    ("forest-study-interior", "Густой ельник"),
    ("forest-road", "Лесная дорога"),
    ("cliff-road", "Дорога под скалами"),
    ("estate-terrace", "Скальная усадьба R6"),
    ("estate-clearing", "Лесная поляна R9"),
    ("plateau-valley", "Панорама с плато"),
    ("river-eye", "Берег западной реки"),
    ("panorama", "Панорамный холм R1"),
]


def interpolate(values, palette):
    channels = [np.interp(values, [x for x, _ in palette], [rgb[c] for _, rgb in palette]) for c in range(3)]
    return np.stack(channels, axis=-1)


class ReviewMaps:
    def __init__(self, source):
        self.source = source
        self.plan = json.loads((ROOT / "core/src/main/resources/region/master-plan.json").read_text())
        self.world_width, self.world_depth = self.plan["size"]
        self.scale = 0.30
        self.width = round(self.world_width * self.scale)
        self.height = round(self.world_depth * self.scale)
        self.margin = 20
        self.top = 76
        self.small = ImageFont.truetype("DejaVuSans.ttf", 16)
        self.large = ImageFont.truetype("DejaVuSans-Bold.ttf", 27)
        self.terrain = np.loadtxt(source / "terrain.tsv", delimiter="\t", skiprows=1)[:, 2]
        self.terrain = self.terrain.reshape((self.world_depth // 10 + 1, self.world_width // 10 + 1))
        with (source / "trees.tsv").open() as stream:
            self.trees = list(csv.DictReader(stream, delimiter="\t"))
        gz, gx = np.gradient(self.terrain, 10)
        self.shade = np.clip(0.94 + (gx - gz) * 0.19, 0.64, 1.16)

    def screen(self, x, z):
        return (round(self.margin + x * self.scale), round(self.top + z * self.scale))

    def canvas(self, background, title, caption):
        page = Image.new("RGB", (self.width + 337, self.height + 129), "#f1efe6")
        layer = Image.fromarray(np.uint8(np.clip(background * self.shade[..., None], 0, 255)))
        page.paste(layer.resize((self.width, self.height), Image.Resampling.BILINEAR), (self.margin, self.top))
        draw = ImageDraw.Draw(page)
        draw.text((self.margin, 12), title, font=self.large, fill="#223331")
        draw.text((self.margin, 47), caption, font=self.small, fill="#465554")
        legend_left = self.margin + self.width + 18
        draw.text((legend_left, 86), "СЕВЕР ↑", font=self.small, fill="#223331")
        x, y = self.margin, self.top + self.height + 19
        draw.line((x, y, x + 500 * self.scale, y), fill="#263834", width=4)
        draw.text((x + 161, y - 10), "500 м", font=self.small, fill="#223331")
        return page, draw, legend_left

    def landmarks(self, draw, roads=False):
        for river in self.plan["water"]:
            draw.line([self.screen(x, z) for x, z, *_ in river["points"]], fill="#74adbd", width=3, joint="curve")
        draw.polygon([self.screen(x, z) for x, z in self.plan["bay"]["outline"]], fill="#74adbd")
        if roads:
            for road in self.plan["roads"]:
                draw.line([self.screen(x, z) for x, z, _ in road["points"]], fill="#d2bd8c", width=2, joint="curve")

    def forest_biomes(self):
        palette = [(0, (200, 202, 177)), (340, (227, 229, 224))]
        page, draw, x = self.canvas(interpolate(self.terrain, palette), "Лесные биомы", "Каждая точка обозначает размещённое дерево")
        self.landmarks(draw)
        for tree in self.trees:
            px, py = self.screen(float(tree["x"]), float(tree["z"]))
            draw.point((px, py), fill=FORESTS[tree["type"]][1])
        self.legend(draw, x, list(FORESTS.values()))
        return page

    def density(self):
        x = [float(t["x"]) for t in self.trees]
        z = [float(t["z"]) for t in self.trees]
        count, _, _ = np.histogram2d(z, x, bins=(68, 73), range=((0, self.world_depth), (0, self.world_width)))
        colors = [(0, (223, 225, 203)), (80, (186, 206, 166)), (180, (127, 175, 130)),
                  (320, (65, 133, 87)), (500, (22, 79, 58))]
        density = Image.fromarray(np.uint8(interpolate(count * 6.25, colors))).resize(
            (self.width, self.height), Image.Resampling.NEAREST)
        field = interpolate(self.terrain, [(0, (218, 223, 213)), (340, (232, 236, 228))])
        page, draw, left = self.canvas(field, "Плотность деревьев", "Ячейка 40 × 40 м, шкала в деревьях на гектар")
        page.paste(density, (self.margin, self.top))
        self.landmarks(draw)
        self.legend(draw, left, [(str(n), color) for n, color in colors])
        return page

    def local_density(self):
        samples = np.loadtxt(self.source / "density.tsv", delimiter="\t", skiprows=1)[:, 2]
        page, draw, left = self.canvas(interpolate(samples.reshape(self.terrain.shape), LOCAL_DENSITY),
            "Локальная плотность леса", "Плавное поле вероятности размещения от 0 до 1")
        self.landmarks(draw, roads=True)
        self.legend(draw, left, [(f"{n:g}", color) for n, color in LOCAL_DENSITY])
        return page

    def study_density(self):
        samples = np.loadtxt(self.source / "study-density.tsv", delimiter="\t", skiprows=1)
        xs, zs = np.unique(samples[:, 0]), np.unique(samples[:, 1])
        size = 660
        x0, z0 = 20, 75
        scale = size / (xs[-1] - xs[0])

        def place(x, z):
            return (round(x0 + (x - xs[0]) * scale), round(z0 + (z - zs[0]) * scale))

        page = Image.new("RGB", (946, 795), "#f1efe6")
        base = interpolate(samples[:, 2].reshape((len(zs), len(xs))), LOCAL_DENSITY)
        layer = Image.fromarray(np.uint8(base)).resize((size, size), Image.Resampling.BILINEAR)
        page.paste(layer, (x0, z0))
        draw = ImageDraw.Draw(page)
        draw.text((x0, 15), "Контрольный ельник", font=self.large, fill="#223331")
        draw.text((x0, 50), "150 × 150 м · точки стволов и проверенный проход", font=self.small, fill="#465554")
        for tree in self.trees:
            x, z = float(tree["x"]), float(tree["z"])
            if not (xs[0] <= x <= xs[-1] and zs[0] <= z <= zs[-1]):
                continue
            px, py = place(x, z)
            radius = float(tree["trunk"]) * scale
            fill = "#ccaf71" if tree["species"] == "young" else "#362f2a"
            draw.ellipse((px - radius, py - radius, px + radius, py + radius), fill=fill)
        walk = np.loadtxt(self.source / "forest-walk.tsv", delimiter="\t", skiprows=1)
        line = [place(x, z) for x, z in walk]
        draw.line(line, fill="#fae393", width=4, joint="curve")
        for px, py in (line[0], line[-1]):
            draw.ellipse((px - 6, py - 6, px + 6, py + 6), fill="#fae393", outline="#362f2a", width=2)
        self.legend(draw, 704, [(f"{n:g}", color) for n, color in LOCAL_DENSITY])
        draw.text((704, 294), "● Взрослый ствол", font=self.small, fill="#362f2a")
        draw.text((704, 324), "● Молодая группа", font=self.small, fill="#89651d")
        draw.text((704, 354), "━ Проверенный проход", font=self.small, fill="#89651d")
        px, py = x0, z0 + size + 22
        draw.line((px, py, px + 20 * scale, py), fill="#263834", width=4)
        draw.text((px + 20 * scale + 12, py - 10), "20 м", font=self.small, fill="#223331")
        return page

    def elevation(self):
        colors = [(10, (111, 158, 130)), (60, (160, 177, 121)), (120, (195, 176, 128)),
                  (200, (177, 146, 122)), (300, (218, 217, 208)), (360, (247, 248, 240))]
        page, draw, x = self.canvas(interpolate(self.terrain, colors), "Высоты рельефа", "Метры в координатах региона")
        self.landmarks(draw, roads=True)
        self.legend(draw, x, [(f"{n} м", color) for n, color in colors])
        return page

    def compositions(self):
        colors = [(10, (161, 199, 144)), (140, (197, 194, 139)), (340, (215, 216, 203))]
        page, draw, x = self.canvas(interpolate(self.terrain, colors), "Пространственные композиции",
                                    "Точки съёмки и направления взгляда")
        self.landmarks(draw, roads=True)
        views = {v["id"]: v for v in self.plan["views"]}
        for number, (view, label) in enumerate(VIEWS, 1):
            shot = views[view]
            sx, sy = self.screen(*shot["position"][:2])
            tx, ty = self.screen(*shot["target"][:2])
            draw.line((sx, sy, tx, ty), fill="#35464d", width=2)
            draw.ellipse((sx - 10, sy - 10, sx + 10, sy + 10), fill="#35464d", outline="#f2eedd")
            draw.text((sx, sy), str(number), font=self.small, anchor="mm", fill="#ffffff")
            draw.text((x, 130 + (number - 1) * 29), f"{number}. {label}", font=self.small, fill="#263834")
        return page

    def legend(self, draw, x, entries):
        for i, (label, col) in enumerate(entries):
            y = 130 + i * 30
            draw.rectangle((x, y, x + 18, y + 18), fill=tuple(col) if isinstance(col, tuple) else col)
            draw.text((x + 25, y - 1), label, font=self.small, fill="#263834")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("audit_directory", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    maps = ReviewMaps(args.audit_directory)
    args.destination.mkdir(parents=True, exist_ok=True)
    names = ["forest_biomes", "density", "elevation", "compositions"]
    if (args.audit_directory / "density.tsv").is_file():
        names.append("local_density")
    if (args.audit_directory / "study-density.tsv").is_file():
        names = ["study_density"]
    for name in names:
        getattr(maps, name)().save(args.destination / f"{name.replace('_', '-')}.png")


if __name__ == "__main__":
    main()

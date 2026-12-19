"""Derive the Countryside detail maps and material recipes from the local CC0 library."""
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
LIB = ROOT / "game/assets/unpacked"
OUT = ROOT / "core/src/main/resources/countryside/detail"
WIDTH, HEIGHT = 512, 256
v, u = np.mgrid[0:HEIGHT, 0:WIDTH] / np.array([HEIGHT, WIDTH])[:, None, None]
TAU = np.pi * 2

bark = next(LIB.glob("Stylized Nature*/Textures/Bark_NormalTree.png"))
rocks = next(LIB.glob("Stylized Nature*/Textures/Rocks_Diffuse.png"))
wood_atlas = next(LIB.glob("KayKit_Furniture*/**/texture/furniturebits_texture.png"))
metal_atlas = next(LIB.glob("kenney_city-kit-industrial*/Models/GLB format/Textures/colormap.png"))


def gray(image):
    return np.asarray(image.convert("L"), dtype=float) / 255


def signal(value):
    return (value - value.mean()) / max(value.std(), .001)


def save(name, value):
    image = np.uint8(np.round(np.clip(value, 0, 1) * 255))
    if image.ndim == 2:
        image = np.repeat(image[:, :, None], 3, axis=2)
    Image.fromarray(image).save(OUT / (name + ".png"), optimize=True)


def normal(name, height, strength):
    # U/V derivatives are pixel-scale. Wrapping makes the derivative continuous at the borders.
    du = (np.roll(height, -1, 1) - np.roll(height, 1, 1)) * -.5 * strength
    dv = (np.roll(height, -1, 0) - np.roll(height, 1, 0)) * -.5 * strength
    tangent = np.stack((du, dv, np.ones_like(height)), axis=2)
    save(name, .5 + .5 * tangent / np.linalg.norm(tangent, axis=2, keepdims=True))


def metal_roughness(name, roughness, metallic):
    save(name, np.stack((np.ones_like(roughness), roughness, np.full_like(roughness, metallic)), axis=2))


def loop_dist(coordinate, center):
    return (coordinate - center + .5) % 1 - .5


def timber():
    # The bark contributes a softened low-frequency fiber field. The cut-wood contours and knots are authored.
    source = Image.open(bark).convert("L").rotate(90).resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS)
    fibers = signal(gray(source.filter(ImageFilter.GaussianBlur(2))))
    window = np.sin(np.pi*u)**2 * np.sin(np.pi*v)**2
    grain_warp = v + .017*np.sin(TAU*(1*u + 2*v)) + .009*np.sin(TAU*(2*u - 5*v))
    knot = np.zeros_like(u)
    for x, y, width, height in [(.21, .29, .039, .048), (.71, .72, .033, .051), (.83, .11, .018, .029)]:
        dx, dy = loop_dist(u,x)/width, loop_dist(v,y)/height
        distance = np.hypot(dx, dy)
        grain_warp += .021*dy*np.exp(-.4*distance**2)
        knot += (.11*np.exp(-3.2*distance**2) + .038*np.exp(-(distance-1.04)**2*5.2))
    grain = .032*np.sin(TAU*11*grain_warp) + .017*np.cos(TAU*23*grain_warp)
    grain += .017*fibers*window
    save("timber", .91 + grain - knot)
    normal("timber-normal", grain - knot, 4)
    metal_roughness("timber-mr", .79 + .10*np.sin(TAU*3*grain_warp) + .45*knot, 0)


def boards():
    row = np.floor(6*v)
    distance = np.minimum((v*6) % 1, 1-(v*6) % 1)
    seam = np.clip(distance*38, 0, 1)
    butt_joint = np.clip(np.abs(loop_dist(u+row*.379, 0))*260, 0, 1)
    fiber = .018*np.sin(TAU*(18*v + .22*np.sin(TAU*2*u))) + .012*np.sin(TAU*(31*v - .12*np.cos(TAU*u)))
    surface = .87 + .055*np.sin(row*3.1) + fiber
    save("boards", surface - (1-seam)*.29 - (1-butt_joint)*.19)
    normal("boards-normal", .62*seam + .32*butt_joint + fiber, 2.2)


def stone():
    row = np.floor(v*4)
    column = np.floor(4*u + .5*(row % 2))
    local_u = (4*u + .5*(row % 2)) % 1
    local_v = v*4 % 1
    # Slightly asymmetric, rounded masonry arrises. Stagger continues across UV repeats.
    asym = .023*np.sin(TAU*(u*12+v*4))
    corner = np.hypot(np.maximum(abs(local_u-.5)-.38+asym, 0), np.maximum(abs(local_v-.5)-.31, 0))
    mortar = np.clip((.118-corner)*29, 0, 1)
    atlas = Image.open(rocks)
    crop = atlas.crop((790, 151, 990, 284)).resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS)
    mineral = signal(gray(crop.filter(ImageFilter.GaussianBlur(4)))) * np.sin(np.pi*u)**2*np.sin(np.pi*v)**2
    color = .70 + .078*np.sin(((column%4)+row*4)*2.4) + .033*mineral
    save("stone", (.44*(1-mortar)+color*mortar)[:, :, None] * np.array([1, .99, .95]))
    normal("stone-normal", mortar*.75 + mineral*.04, 2.3)


def plaster_and_roof():
    broad = np.sin(TAU*(2*u+3*v))*.006 + np.sin(TAU*(3*u-2*v))*.009
    trowel = np.sin(TAU*(4*u+9*v+.22*np.sin(TAU*3*u)))*.005
    save("plaster", .96 + broad + trowel)
    brushed = np.sin(TAU*(12*u+v))*.012 + np.cos(TAU*(3*u-7*v))*.009
    folded = .93 + .04*np.sin(TAU*(4*u)) + brushed
    save("metal", folded)
    metal_roughness("metal-mr", .63 + brushed * 2.5, .76)


def tint(path, uv, custom, amount):
    image = Image.open(path).convert("RGB")
    sample = np.array(image.getpixel((int(uv[0]*image.width), int(uv[1]*image.height))))
    base = np.array(list(bytes.fromhex(custom)))
    return bytes(np.rint(base*(1-amount) + sample*amount).astype(np.uint8)).hex()


def manifest():
    rows = [
        ("natural", "Natural ash", "D6BA99", "B58A61", "C89F75", "A77952", "EAD1AD", "A87354"),
        ("honey", "Honey pine", "DCAB74", "986743", "B98555", "A57752", "E4BB8B", "81583D"),
        ("dark", "Dark walnut", "9C7458", "70503B", "8A6048", "80624B", "C4A88B", "654736"),
    ]
    variants = []
    for key, name, timber_color, frame, trim, deck, ceiling, end in rows:
        variants.append(dict(id=f"countryside.wood.{key}", label=name,
            timber=tint(wood_atlas, (.45, .16), timber_color, .09),
            frame=frame, trim=trim, deck=deck, ceiling=ceiling, end=end))
    def relative(path):
        return path.relative_to(ROOT).as_posix()
    material_data = {
        "woodVariants": variants,
        "stone": {"tint": "a9a69a", "source": relative(rocks)},
        "roof": {"tint": tint(metal_atlas, (.595,.51), "79473c", .14), "source": relative(metal_atlas)},
        "plaster": {"tint": tint(wood_atlas, (.595,.38), "e7d8be", .10)},
        "sourcePalette": relative(wood_atlas),
        "sourceFibers": relative(bark),
        "sourceLicenses": "CC0 1.0",
    }
    (OUT / "materials.json").write_text(json.dumps(material_data, indent=2) + "\n")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    timber()
    boards()
    stone()
    plaster_and_roof()
    manifest()

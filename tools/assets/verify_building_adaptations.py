"""Ray-check the exported wall openings with the Core's exact clear rectangle."""
import json
from pathlib import Path

import bpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

ROOT = Path(__file__).resolve().parents[2]
STANDARD = json.loads((ROOT / 'core/src/main/resources/building-core/standard.json').read_text())
WIDTH = STANDARD['doorWidthTicks'] * STANDARD['tickMm'] / 1000
DOOR = STANDARD['doorHeightMm'] / 1000

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(ROOT / 'core/src/main/resources/imported-architecture/kit.glb'))
depsgraph = bpy.context.evaluated_depsgraph_get()

for theme in ('timber', 'brick'):
    for part, sill, head, half in [('door_wall', 0, DOOR, 1.5),
                                   ('narrow_door_wall', 0, DOOR, .75),
                                   ('window_wall', .780, 2.570, 1.5)]:
        key = f'{theme}-{part}'
        rays = BVHTree.FromObject(bpy.data.objects[key], depsgraph)
        for i in range(1, 20):
            for j in range(1, 28):
                x = WIDTH * (i / 20 - .5)
                z = sill + (head - sill) * j / 28
                hit = rays.ray_cast(Vector((x, -1, z)), Vector((0, 1, 0)), 3)[0]
                if hit is not None:
                    raise ValueError(f'{key}: model intrudes into the Core aperture at x={x}, height={z}')
        for x in (-half + .13, half - .13):
            for z in (.22, 1.1, 2.6):
                hit = rays.ray_cast(Vector((x, -1, z)), Vector((0, 1, 0)), 3)[0]
                if hit is None:
                    raise ValueError(f'{key}: unintended hole at x={x}, height={z}')
        print(f'{key}: 513 clear aperture rays and 6 closed jamb checks')

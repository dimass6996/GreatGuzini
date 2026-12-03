"""Reimport artistic GLBs and ray-check the clear door and garage rectangles."""
import json
from pathlib import Path
import sys

import bpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

ROOT=Path(__file__).resolve().parents[2]
KIT=ROOT/"core/src/main/resources/building"
PARTS=("frame-ext-door","frame-ext-garage")
SAMPLES=31


def rays(path, width, height):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(path),import_pack_images=False)
    points=[]
    polygons=[]
    for obj in bpy.context.scene.objects:
        if obj.type!="MESH": continue
        offset=len(points)
        points.extend(obj.matrix_world @ v.co for v in obj.data.vertices)
        polygons.extend(tuple(offset+i for i in p.vertices) for p in obj.data.polygons)
    surface=BVHTree.FromPolygons(points,polygons)
    clear=0
    for i in range(SAMPLES):
        x=.06+(i+.5)*width/SAMPLES
        for j in range(SAMPLES):
            y=(j+.5)*height/SAMPLES
            if surface.ray_cast(Vector((x,1,y)),Vector((0,-1,0)),3)[0] is None:
                clear+=1
    return clear


def main():
    variants={"baseline":{part:f"modules/{part}.glb" for part in PARTS}}
    for style in json.loads((KIT/"art/presets.json").read_text())["styles"]:
        id_=style["id"]
        payload=json.loads((KIT/"art"/id_/"variants.json").read_text())
        variants[id_]={p["id"]:p["model"] for p in payload["variants"] if p["id"] in PARTS}
    checks=[]
    for style, files in variants.items():
        for part,width,height in zip(PARTS,(1,3),(2.1,2.5)):
            clear=rays(KIT/files[part],width,height)
            result={"style":style,"part":part,"openingMeters":[width,height],
                    "clearRays":clear,"rays":SAMPLES*SAMPLES}
            print(result)
            checks.append(result)
            if clear!=SAMPLES*SAMPLES: raise RuntimeError(f"Door clearance changed: {result}")
    target=ROOT/"game/captures/building-art/clearances.json"
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(json.dumps(checks,indent=2)+"\n")


if __name__=="__main__":
    main()

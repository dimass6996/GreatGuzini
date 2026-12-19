"""Fit authored source mesh pieces to the gameplay contract without building new art geometry.

Blender: -b -t 3 --python-exit-code 1 -P tools/assets/integrate_building_packs.py
"""
import json
import re
import zipfile
from pathlib import Path

import bmesh
import bpy
from mathutils import Vector

ROOT = Path(__file__).resolve().parents[2]
PACKS = ROOT / 'game/assets/unpacked/architecture-packs'
DEST = ROOT / 'core/src/main/resources/imported-architecture'
PACK_NAMES = {
    'sea': 'Seahill_Towns_Complete_v1.1.0',
    'qua': 'Medieval Village MegaKit[Standard]',
    'ken': 'kenney_building-kit',
    'low': 'LowPolyMedievalVillage_v1.0',
}
STANDARD = json.loads((ROOT / 'core/src/main/resources/building-core/standard.json').read_text())
CLEAR = (STANDARD['storeyMm'] - STANDARD['slabMm']) / 1000
DOOR = STANDARD['doorHeightMm'] / 1000
WINDOW_BASE, WINDOW_TOP = .780, 2.570


def unpack():
    for name in PACK_NAMES.values():
        folder = PACKS / name
        if folder.is_dir():
            continue
        with zipfile.ZipFile(ROOT / 'game/building assets' / (name + '.zip')) as archive:
            for info in archive.infolist():
                target = (folder / info.filename).resolve()
                if not target.is_relative_to(folder.resolve()):
                    raise ValueError(f'Unsafe archive path {info.filename}')
            archive.extractall(folder)


def path(pack, name):
    fmt = '.gltf' if pack == 'qua' else '.glb'
    candidates = sorted((PACKS / PACK_NAMES[pack]).rglob(name + fmt))
    if len(candidates) != 1:
        raise ValueError((pack, name, candidates))
    return candidates[0]


def interpolate(x, pairs):
    for (a, b), (c, d) in zip(pairs, pairs[1:]):
        if x <= c or c == pairs[-1][0]:
            return b + (x-a)/(c-a)*(d-b)
    raise AssertionError(pairs)


def clip(obj, point, normal, clear_inner=False, clear_outer=True):
    mesh = bmesh.new()
    mesh.from_mesh(obj.data)
    bmesh.ops.bisect_plane(mesh, geom=[*mesh.verts, *mesh.edges, *mesh.faces], dist=1e-6,
                         plane_co=point, plane_no=normal, clear_outer=clear_outer, clear_inner=clear_inner)
    mesh.to_mesh(obj.data)
    mesh.free()


def shape(obj, mapping):
    for v in obj.data.vertices:
        v.co = mapping(*v.co)
    obj.data.update()


def bounds(objects):
    vertices = [v.co for obj in objects for v in obj.data.vertices]
    return [[min(p[a] for p in vertices) for a in range(3)], [max(p[a] for p in vertices) for a in range(3)]]


def normalize(objects, minimum, maximum):
    low, high = bounds(objects)
    for obj in objects:
        shape(obj, lambda *p: tuple(
            minimum[a] + (p[a] - low[a]) * (maximum[a] - minimum[a]) / max(high[a] - low[a], 1e-8)
            for a in range(3)))


materials = {}
provenance = {}
created = []


def take(pack, name):
    source = path(pack, name)
    bpy.ops.import_scene.gltf(filepath=str(source))
    imported = list(bpy.context.selected_objects)
    bpy.context.view_layer.update()
    objects = [o for o in imported if o.type == 'MESH']
    world = {o: o.matrix_world.copy() for o in objects}
    for obj in objects:
        obj.parent = None
        obj.matrix_world.identity()
        obj.data = obj.data.copy()
        obj.data.transform(world[obj])
        obj.matrix_world.identity()
        for i, material in enumerate(obj.data.materials):
            key = (pack, re.sub(r'\.\d{3}$', '', material.name))
            obj.data.materials[i] = materials.setdefault(key, material)
    for obj in imported:
        if obj not in objects:
            bpy.data.objects.remove(obj, do_unlink=True)
    return objects, source.relative_to(PACKS).as_posix()


def component(key, sources, operation):
    objects, inputs = [], []
    for pack, donor, transform in sources:
        imported, source = take(pack, donor)
        if transform is not None:
            transform(imported)
        for obj in imported:
            if len(obj.data.polygons) == 0:
                bpy.data.objects.remove(obj, do_unlink=True)
            else:
                objects.append(obj)
        if source not in inputs:
            inputs.append(source)
    if not objects:
        raise ValueError(key)
    bpy.ops.object.select_all(action='DESELECT')
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    bpy.ops.object.join()
    obj = bpy.context.object
    obj.name = key
    created.append(obj)
    obj.data.calc_loop_triangles()
    low, high = bounds([obj])
    provenance[key] = dict(sources=inputs, operation=operation,
                          triangles=len(obj.data.loop_triangles),
                          boundsBlender=[[round(float(v), 5) for v in p] for p in [low, high]],
                          materials=sorted({re.sub(r'\.\d{3}$', '', m.name) for m in obj.data.materials if m}))
    return obj


def tile(width, center=0, height=CLEAR):
    return lambda objects: [shape(o, lambda x, y, z: (width*x+center, (y-.125)*1.20, z*height/1.5))
                            for o in objects]


def aperture(kind, span):
    # Preserve the silhouette of the author's head above the rectangular clear aperture.
    if kind == 'door':
        xs = [(-.5,-span/2),(-.303,-.5),(.287,.5),(.5,span/2)]
        zs = [(0,0),(.93,DOOR),(1.198,2.50),(1.5,CLEAR)]
    else:
        xs = [(-.5,-span/2),(-.248,-.5),(.248,.5),(.5,span/2)]
        zs = [(0,0),(.54,WINDOW_BASE),(1.104,WINDOW_TOP),(1.5,CLEAR)]
    return lambda objects: [shape(o, lambda x, y, z: (interpolate(x,xs), (y-.125)*1.20, interpolate(z,zs)))
                            for o in objects]


def stone(objects):
    normalize(objects, (-.5,-.5,-1),(.5,.5,0))


def deck(objects):
    normalize(objects, (-.5,-.5,-.25),(.5,.5,0))


def indoor_deck(objects):
    deck(objects)
    # Keep authored seams, but keep the plank crown nearly flush with the walking plane.
    vertical = [(-.25,-.25),(-.19,-.015),(0,0)]
    for obj in objects:
        shape(obj, lambda x,y,z: (x,y,interpolate(z,vertical)))


def extracted_window(objects):
    for obj in objects:
        mesh=bmesh.new()
        mesh.from_mesh(obj.data)
        rejected = []
        for face in mesh.faces:
            material = obj.data.materials[face.material_index].name
            frame = 'out_glass' in material or 'out_painted_wood' in material
            # The lead lattice uses the shared sculpt atlas, unlike the glass and outer frame.
            lattice = 'SculptAtlas' in material and all(
                abs(v.co.x) < .253 and .085 < v.co.y < .133 and .495 < v.co.z < 1.216
                for v in face.verts)
            if not (frame or lattice):
                rejected.append(face)
        bmesh.ops.delete(mesh, geom=rejected, context='FACES')
        mesh.to_mesh(obj.data)
        mesh.free()
    normalize(objects, (-.507,-.052,0),(.507,.056,1.832))


def door_leaf(objects):
    # Author's round planks and fittings, on the Core hinge line.
    normalize(objects, (0,-.021,0),(.969,.021,2.49))


def roof_patch(objects):
    # The donor has 45-degree pitch, top surface at z=-y. Retain the stamped relief.
    for obj in objects:
        clip(obj,(0,.5,0),(0,1,0))
        shape(obj,lambda x,y,z: (x,y,(z+y+.125)*.94))


def gable_triangle(donor):
    def cut(objects):
        tile(1,height=1)(objects)
        for obj in objects:
            clip(obj,(0,0,.5),(-1,0,1))
    return ('sea', donor, cut)


def rail(objects):
    normalize(objects, (-.5,-.048,0),(.5,.048,1.0))


def stair_tread(objects):
    for obj in objects:
        clip(obj,(.489,0,0),(1,0,0))
        clip(obj,(-.489,0,0),(-1,0,0))
        clip(obj,(0,.6,0),(0,1,0))
        clip(obj,(0,.33,0),(0,-1,0))
        clip(obj,(0,0,.32),(0,0,-1))
    normalize(objects,(-.5,-.5,-1),(.5,.5,0))


def main():
    unpack()
    bpy.ops.wm.read_factory_settings(use_empty=True)
    DEST.mkdir(parents=True,exist_ok=True)
    for theme in ('timber','brick'):
        donor = 'wall_out_' + theme
        for kind,count,height in [('wall',3,CLEAR),('narrow_wall',2,CLEAR),
                                  ('half_wall',3,1.5),('small_wall',2,1.5)]:
            wide = 1.5 if kind in ('narrow_wall','small_wall') else 3
            component(f'{theme}-{kind}',
                      [('sea',donor,tile(wide/count,wide*((i+.5)/count-.5),height)) for i in range(count)],
                      'Repeat and fit full height source wall; painted UVs and vertex colors retained')
        for kind, variant, width in [('window','window_open',3), ('door','doorway',3), ('door','doorway',1.5)]:
            panel = 'narrow_door_wall' if width==1.5 else f'{kind}_wall'
            sources=[('sea',donor+'_'+variant,aperture(kind,1.5))]
            if width==3:
                sources += [('sea',donor,tile(.75,x)) for x in (-1.125,1.125)]
            component(f'{theme}-{panel}',sources,'Preserve authored aperture and reveals; fit jamb/sill/head intervals and join donor wall wings')
        component(f'{theme}-window',[('sea',donor+'_window',extracted_window)],'Extract the original painted frame, glazing and lead lattice by material and source aperture bounds')
        component(f'{theme}-infill',[gable_triangle(donor)],'Trim an authored timber or masonry wall to the matching roof diagonal')
        component(f'{theme}-infill-flat',[('sea',donor,tile(1,height=1))],'Unit authored wall for the constant-height region of the separately placed panel')

    for key,donor,operation in [
            ('plinth','floor_foundation_stone',stone),('planks','floor_in_planks_light',indoor_deck),
            ('parquet','floor_in_parquet',indoor_deck),('clay','roof_clay',roof_patch),('slate','roof_slate',roof_patch),
            ('clay-cap','roof_ridge_clay',None),('slate-cap','roof_ridge_slate',None),
            ('door','door_round',door_leaf),('rail','prop_fence_rail',rail),
            ('column','post_timber',lambda o:normalize(o,(-.12,-.12,0),(.12,.12,1)))]:
        component(key,[('sea',donor,operation)],'Fit donor to the module montage axes, retaining the source art and UVs')
    component('flat',[('ken','roof-flat-patch-large',deck)],'Fit the original flat panel to the standard tile')
    component('roof-liner',[('qua','Floor_WoodLight',lambda o:normalize(o,(-.5,-.5,-.015),(.5,.5,0)))],
              'Reuse authored boards for the weatherproof underside of a sloped roof')
    component('corner-wood',[('sea','post_timber',lambda o:normalize(o,(-.15,-.15,0),(.15,.15,1)))],
              'Fit the original timber post to a validated exterior corner seat')
    component('corner-stone',[('sea','post_pillar_stone',lambda o:normalize(o,(-.15,-.15,0),(.15,.15,1)))],
              'Fit the original cut-stone post to a validated exterior corner seat')
    component('stair-tread',[('qua','Stair_Interior_Solid',stair_tread)],'Extract the original straight timber tread; attach each reused tread to an existing Core step')
    for key,pack,donor in [
            ('original-timber','sea','wall_out_timber_window'),('original-brick','sea','wall_out_brick_doorway'),
            ('original-seahill-roof','sea','roof_clay'),('original-quaternius','qua','Wall_Plaster_Window_Wide_Flat'),
            ('original-quaternius-stair','qua','Stair_Interior_Solid'),('original-kenney','ken','wall-window-square-detailed'),
            ('quaternius-wall','qua','Wall_Plaster_Straight'),('quaternius-doorway','qua','Wall_Plaster_Door_Flat'),
            ('quaternius-clay','qua','Roof_RoundTile_2x1'),('quaternius-floor','qua','Floor_WoodLight'),
            ('kenney-wall','ken','wall'),('kenney-doorway','ken','wall-doorway-square'),
            ('kenney-floor','ken','floor'),('kenney-roof','ken','roof-flat-square')]:
        component(key,[(pack,donor,None)],'Original donor in meter scale and orientation; inspection specimen')

    grout=materials[('sea','town_floor_in_joint')]
    grout_shader=next(node for node in grout.node_tree.nodes if node.type=='BSDF_PRINCIPLED')
    grout_shader.inputs['Base Color'].default_value=(.105,.056,.027,1)
    for image in bpy.data.images:
        if max(image.size)>1024 and image.name.startswith('T_'):
            ratio=1024/max(image.size)
            image.scale(round(image.size[0]*ratio),round(image.size[1]*ratio))
            image.pack()
    bpy.ops.object.select_all(action='DESELECT')
    for obj in created:
        obj.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(DEST/'kit.glb'), export_format='GLB', use_selection=True,
                              export_apply=True, export_materials='EXPORT', export_normals=True)
    (DEST/'provenance.json').write_text(json.dumps(provenance,indent=2,ensure_ascii=False)+'\n')


if __name__ == '__main__':
    main()

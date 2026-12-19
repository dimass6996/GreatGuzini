"""Bake the High-Tech catalogue to reusable glTF nodes and an editable Blender file."""
import argparse
import json
import math
from pathlib import Path
import sys
import tempfile
from zipfile import ZipFile

import bpy

sys.path.insert(0, str(Path(__file__).resolve().parent))
import create_brick_collection as geometry

ROOT = geometry.ROOT
OUT = ROOT / 'core/src/main/resources/high-tech'
SOURCE = ROOT / 'game/assets/source/high-tech'
CLEAR = geometry.CLEAR
DOOR_HEAD = geometry.DOOR_HEAD
WALLS = {
    'wall': (3, CLEAR, None),
    'narrow_wall': (1.5, CLEAR, None),
    'half_wall': (3, 1.5, None),
    'small_wall': (1.5, 1.5, None),
    'window_wall': (3, CLEAR, (.78, 2.57, .5)),
    'panorama_wall': (3, CLEAR, (.26, 2.46, 1)),
    'door_wall': (3, CLEAR, (0, DOOR_HEAD, .5)),
    'narrow_door_wall': (1.5, CLEAR, (0, DOOR_HEAD, .5)),
    'garage_wall': (6, CLEAR, (0, 2.5, 1.5)),
}
FINISHES = {
    'graphite': ('Graphite', 'Graphite', 'ffffff', '3b4144'),
    'warm-timber': ('Warm Timber', 'Timber', 'ffffff', 'a2784b'),
    'architectural-stone': ('Architectural Stone', 'Stone', 'ffffff', '6e716e'),
    'ivory-concrete': ('Ivory Concrete', 'Ivory', 'ffffff', 'e2d9c7'),
    'architectural-glass': ('Architectural Glass', 'Glass', 'ffffff', '434e51'),
}
PALETTES = {
    'Graphite': ('454c50', '4b5357', '444c50', '50575a', '485154'),
    'Timber': ('deb17c', 'd4a674', 'dcb887', 'dfb481', 'cca775'),
    'Stone': ('898b82', '7b7f7a', '85877f', '777b75', '909087'),
    'Ivory': ('ece2ce', 'e9dfcc', 'ede5d4', 'e8ded0'),
    'Lining': ('e4dac9', 'ded3bf', 'e9dfcf'),
    'Frame': ('353e43', '404d52', '30373c', '51595b'),
    'Base': ('5b6362', '69716e', '737a75', '626b67'),
    'Paver': ('a5a395', 'aeb0a4', '969c97', 'b4b1a3'),
    'Cap': ('7a8181', '747b7b', '6a7274'),
    'Fascia': ('4b5459', '596366', '333f43', '778284'),
}

for material in bpy.data.materials:
    bpy.data.materials.remove(material)
geometry.MATERIALS = {name: geometry.material(name, rough=.78 if name!='Frame' else .51)
                      for name in PALETTES}
geometry.MATERIALS['Glass'] = geometry.material('Glass', 'c5dcd9', .23, .04, .27)
geometry.MATERIALS['Hardware'] = geometry.material('Hardware', 'a2a3a0', .38, .52)
geometry.MATERIALS['Seal'] = geometry.material('Seal', '444948', .91)
geometry.CPALETTE = {name: tuple(map(geometry.linear, tones)) for name, tones in PALETTES.items()}
color = geometry.color


def texture_wood():
    material = geometry.MATERIALS['Timber']
    tree = material.node_tree
    color_map = tree.nodes.new('ShaderNodeTexImage')
    color_map.image = bpy.data.images.load(str(OUT.parent/'countryside/detail/timber.png'), check_existing=True)
    color_map.image.pack()
    shader=tree.nodes.get('Principled BSDF')
    tree.links.new(color_map.outputs['Color'],shader.inputs['Base Color'])
    normal_texture=tree.nodes.new('ShaderNodeTexImage')
    normal_texture.image=bpy.data.images.load(str(OUT.parent/'countryside/detail/timber-normal.png'),check_existing=True)
    normal_texture.image.colorspace_settings.name='Non-Color'
    normal_texture.image.pack()
    normal=tree.nodes.new('ShaderNodeNormalMap')
    normal.inputs['Strength'].default_value=.22
    tree.links.new(normal_texture.outputs['Color'],normal.inputs['Color'])
    tree.links.new(normal.outputs['Normal'],shader.inputs['Normal'])


class Mesh(geometry.Mesh):
    def create(self, name):
        obj = super().create(name)
        data = obj.data
        uv = data.uv_layers.new(name='Surface scale')
        for face in data.polygons:
            normal = face.normal
            for index in face.loop_indices:
                p = data.vertices[data.loops[index].vertex_index].co
                if abs(normal.z) > .6:
                    uv.data[index].uv = p.x/.85, p.y/1.5
                else:
                    u = p.y if abs(normal.x)>abs(normal.y) else p.x
                    uv.data[index].uv = u/.85, p.z/1.5
        return obj


def box(mesh, x, X, y, Y, z, Z, slot, tone=0):
    mesh.solid([(x,z),(X,z),(X,Z),(x,Z)],y,Y,slot,color(slot,tone))


def band(mesh, rect, near, far, slot, tone=0, bevel=.015):
    mesh.cut_block(rect,near,far,min(bevel,(far-near)*.75),bevel,slot,
                   color(slot,tone) if slot in PALETTES else (1,1,1))


def cladding(mesh, field, slot, width):
    x,z,X,Z = field
    pitch_x,pitch_z,gap = {
        'Timber': (.125, 3, .007),
        'Stone': (.75, .55, .012),
        'Graphite': (1.5, 1.375, .009),
        'Ivory': (1.5, 1.375, .006),
    }[slot]
    for iz in range(math.floor(z/pitch_z), math.ceil(Z/pitch_z)):
        left=-width/2+(pitch_x/2 if slot=='Stone' and iz%2 else 0)
        for ix in range(math.floor((x-left)/pitch_x),math.ceil((X-left)/pitch_x)):
            a,b=left+ix*pitch_x,left+(ix+1)*pitch_x
            lo,hi=iz*pitch_z,(iz+1)*pitch_z
            u,v=max(a+gap,x+.004),min(b-gap,X-.004)
            h,H=max(lo+gap,z+.004),min(hi-gap,Z-.004)
            if v-u<.017 or H-h<.02:
                continue
            tone=0 if slot=='Ivory' else (iz*3+ix*7+ix*iz)%5
            near=-.149 if slot in ('Ivory','Graphite') else -.158
            mesh.cut_block((u,h,v,H),near,-.119,.010,.009 if slot=='Timber' else .022,
                           slot,color(slot,tone),True)


def wall(key, finish, dims):
    w,h,opening = dims
    slot=FINISHES[finish][1]
    mesh=Mesh()
    for x,z,X,Z in geometry.wall_fields(w,h,opening):
        mesh.solid([(x,z),(X,z),(X,Z),(x,Z)],-.122,.149,'Seal',lining=('Lining',color('Lining',0)))
        cladding(mesh,(x,z,X,Z),slot,w)
        if z==0:
            band(mesh,(x+.005,.006,X-.005,.102),.151,.165,'Frame',1,.007)
    if opening:
        sill,head,jamb=opening
        surround='Ivory' if slot=='Ivory' else 'Frame'
        for a,b in [(-jamb-.102,-jamb-.002),(jamb+.002,jamb+.102)]:
            band(mesh,(a,sill+.002,b,head-.002),-.180,-.110,surround,1,.014)
        band(mesh,(-jamb-.108,head+.002,jamb+.108,min(head+.128,h-.006)),-.185,-.112,surround,1,.016)
        if sill:
            band(mesh,(-jamb-.124,sill-.074,jamb+.124,sill-.002),-.208,-.111,surround,1,.016)
            band(mesh,(-jamb-.019,sill-.037,jamb+.019,sill-.004),.151,.181,'Lining',2,.007)
    return mesh.create(f'{finish}-{key}')


def window(name,w,h,panorama=False,light=False):
    mesh=Mesh()
    x=w/2-.004
    rim=.071 if panorama else .066
    frame=1 if light else 0
    for a,b in [(-x,-x+rim),(x-rim,x)]:
        band(mesh,(a,.004,b,h-.004),-.096,.057,'Frame',frame,.011)
    for a,b in [(.004,rim),(h-rim,h-.004)]:
        band(mesh,(-x+rim,a,x-rim,b),-.096,.057,'Frame',frame,.011)
    cuts=[-.343,.343] if panorama else [0]
    left=-x+rim
    for c in cuts:
        pane(mesh,left,c-.023,rim,h-rim)
        band(mesh,(c-.023,rim,c+.023,h-rim),-.081,.043,'Frame',frame,.007)
        left=c+.023
    pane(mesh,left,x-rim,rim,h-rim)
    return mesh.create(name)


def pane(mesh,a,b,low,high,depth=0):
    face=[(a,depth,low),(b,depth,low),(b,depth,high),(a,depth,high)]
    # One two-sided glass sheet, with no overlapping back face.
    mesh.surface(face,'Glass')


DONOR = 'Models/GLB format/door-rotate-square-a.glb'


def load_handle():
    with tempfile.TemporaryDirectory() as work:
        path=Path(work)/'door.glb'
        with ZipFile(ROOT/'game/building assets/kenney_building-kit.zip') as archive:
            path.write_bytes(archive.read(DONOR))
        previous=set(bpy.data.objects)
        bpy.ops.import_scene.gltf(filepath=str(path))
        imported=set(bpy.data.objects)-previous
        handle=next(obj for obj in imported if obj.name=='handle')
        coords=[handle.matrix_world@v.co for v in handle.data.vertices]
        coords=[(v.z,v.y,v.x) for v in coords]
        stats=[(min(v[i] for v in coords),max(v[i] for v in coords)) for i in range(3)]
        # Rotate the donor latch into a vertical pull and normalize its local seat.
        positions=[tuple((v[i]-stats[i][0])/(stats[i][1]-stats[i][0]) for i in range(3)) for v in coords]
        faces=[list(p.vertices)[::-1] for p in handle.data.polygons]
        for obj in imported:
            bpy.data.objects.remove(obj,do_unlink=True)
        return positions,faces


def entry(name, glazed, handle):
    m=Mesh()
    left,right,low,high=.004,.967,.009,2.088
    if glazed:
        for a,b in ((left,.105),(.875,right)):
            band(m,(a,low,b,high),-.030,.030,'Frame',0,.009)
        for a,b in ((low,.138),(1.014,1.065),(1.989,high)):
            band(m,(.105,a,.875,b),-.030,.030,'Frame',0,.009)
        pane(m,.105,.875,.138,1.014)
        pane(m,.105,.875,1.065,1.989)
    else:
        band(m,(left,low,right,high),-.029,.029,'Graphite',0,.021)
        band(m,(.071,.058,.298,2.040),-.043,-.021,'Timber',0,.014)
        band(m,(.756,.55,.909,1.51),-.035,-.028,'Frame',2,.016)
    points,faces=handle
    for sign in (-1,1):
        for face in faces:
            pts=[(.847+points[i][0]*.046,sign*(.031+points[i][1]*.050),.87+points[i][2]*.266)
                 for i in face]
            m.surface(pts if sign>0 else pts[::-1],'Hardware')
    return m.create(name)


def garage():
    m=Mesh()
    band(m,(-1.477,.004,1.477,2.489),-.025,.025,'Frame',2,.009)
    for index in range(5):
        h=.013+index*.493
        band(m,(-1.47,h,1.47,h+.476),-.040,-.017,'Graphite',index,.019)
    band(m,(-.12,.14,.12,.19),-.052,-.030,'Frame',1,.008)
    return m.create('graphite-gate')


def slab(name, surface, depth=.25):
    m=Mesh()
    box(m,-.5,.5,-.5,.5,-depth,-.014,'Lining' if surface=='Timber' else 'Base')
    count=8 if surface=='Timber' else 2
    for j in range(count):
        x=j/count-.5
        box(m,x+.002,x+1/count-.002,-.499,.499,-.015,0,surface,j)
    return m.create(name)


def footing():
    m=Mesh()
    box(m,-.5,.5,-.5,.5,-1,-.002,'Base',0)
    return m.create('stone-footing')


def roof_field():
    m=Mesh()
    box(m,-.5,.5,-.5,.5,-.180,-.021,'Lining',0)
    box(m,-.5,.5,-.5,.5,-.021,0,'Cap',0)
    return m.create('flat-roof-field')


def fascia(name, slot):
    m=Mesh()
    # Dimensions: 1 m along the edge; face at the contact line, depth goes inward.
    box(m,-.5,.5,-.026,.129,-.198,.123,slot,0)
    box(m,-.5,.5,-.020,.129,.123,.157,'Fascia',1)
    box(m,-.5,.5,-.028,.13,.157,.181,'Fascia',0)
    box(m,-.5,.5,-.019,.015,-.234,-.198,'Fascia',2)
    return m.create(name)


def corner():
    m=Mesh()
    # Dedicated bent return seated at an external corner, independent of both panels.
    profile=[(-.053,-.160),(.143,-.160),(.162,-.141),(.162,.053),
             (.143,.053),(.143,-.140),(-.053,-.140)]
    lower=[(x,y,0) for x,y in profile]
    upper=[(x,y,1) for x,y in profile]
    m.surface(lower[::-1],'Frame',color('Frame',1))
    m.surface(upper,'Frame',color('Frame',1))
    for i in range(len(profile)):
        j=(i+1)%len(profile)
        m.surface([lower[i],lower[j],upper[j],upper[i]],'Frame',color('Frame',1))
    return m.create('graphite-corner')


def column(finish):
    m=Mesh()
    slot=FINISHES[finish][1]
    box(m,-.113,.113,-.113,.113,0,1,'Frame',0)
    # The stone column reads in architectural blocks. Others have one uninterrupted shaft.
    for j in range(4 if slot=='Stone' else 1):
        count=4 if slot=='Stone' else 1
        z,Z=j/count+.006,(j+1)/count-.006
        for direction in range(4):
            start=len(m.vertices)
            band(m,(-.119,z,.119,Z),-.119,-.104,slot,j,.015)
            angle=math.pi*direction/2
            m.transform(lambda x,y,h:(x*math.cos(angle)-y*math.sin(angle),
                                      x*math.sin(angle)+y*math.cos(angle),h),start)
    return m.create(f'{finish}-column')


def railing(name,glass=True):
    m=Mesh()
    for x in (-.475,.475):
        band(m,(x-.019,.015,x+.019,1.006),-.033,.033,'Frame',0,.009)
    band(m,(-.5,.974,.5,1.020),-.039,.039,'Frame',1,.007)
    band(m,(-.456,.117,.456,.151),-.022,.022,'Frame',0,.006)
    if glass:
        pane(m,-.456,.456,.151,.974)
    else:
        for x in (-.33,-.165,0,.165,.33):
            band(m,(x-.012,.15,x+.012,.974),-.017,.017,'Frame',0,.006)
    return m.create(name)


def tread(name,finish):
    m=Mesh()
    box(m,-.5,.5,-.5,.5,-1,-.12,'Frame',2)
    box(m,-.5,.5,-.5,.498,-.121,0,finish,0)
    box(m,-.5,.5,.443,.5,-.085,-.002,'Fascia',1)
    return m.create(name)


def manifest(objects, destination):
    def offer(type_, finish):
        p=type_.lower()
        if p in WALLS:
            return [f'{finish}-{p}']
        if p=='gate':
            return ['graphite-gate']
        if p in ('window','panorama','door'):
            return [f'{finish}-{p}']
        if p in ('flat','half_flat'):
            return ['flat-roof-field',f'{finish}-fascia']
        if p in ('foundation','half_foundation','small_foundation'):
            return ['stone-deck' if finish=='architectural-stone' else 'ivory-deck','stone-footing']
        if p in ('floor','half_floor','small_floor'):
            return [{'graphite':'graphite-deck','warm-timber':'timber-deck',
                     'architectural-stone':'stone-deck','ivory-concrete':'ivory-deck'}[finish]]
        if 'column' in p:
            return [f'{finish}-column']
        if 'rail' in p:
            return ['graphite-rail' if finish=='graphite' else 'architectural-glass-rail']
        if p in ('steps','ramp'):
            return ['access-tread']
        return ['timber-tread','timber-deck','graphite-column']
    groups=json.loads((OUT.parent/'building-catalog/catalog.json').read_text())['categories']
    all_types=[part for cat in groups for part in cat['types'] if part not in ('SHED','HALF_SHED','RIDGE','GABLE_PANEL')]
    selection={
        'graphite': all_types,
        'warm-timber': [*map(str.upper,WALLS),'FLOOR','HALF_FLOOR','SMALL_FLOOR','COLUMN','HALF_COLUMN'],
        'architectural-stone': [*map(str.upper,WALLS),'FOUNDATION','HALF_FOUNDATION','SMALL_FOUNDATION','FLOOR','HALF_FLOOR','SMALL_FLOOR','COLUMN','HALF_COLUMN'],
        'ivory-concrete': [*map(str.upper,WALLS),'FOUNDATION','HALF_FOUNDATION','SMALL_FOUNDATION','FLOOR','HALF_FLOOR','SMALL_FLOOR','FLAT','HALF_FLAT','COLUMN','HALF_COLUMN'],
        'architectural-glass': ['WINDOW','PANORAMA','DOOR','RAIL','SHORT_RAIL'],
    }
    names={o.name for o in objects}
    catalog={'id':'high-tech','name':'High-Tech Collection','geometry':'MODERN','default':'graphite','styles':[]}
    for finish,(name,slot,interior,roof) in FINISHES.items():
        fittings={key:offer(key,finish) for key in selection[finish] if all(n in names for n in offer(key,finish))}
        if fittings:
            catalog['styles'].append(dict(id=finish,name=name,material=f'high-tech.{finish}',interior=interior,
                                          roof=roof,types=list(fittings),fittings=fittings))
    (destination/'catalog.json').write_text(json.dumps(catalog,indent=2)+'\n')


def export(prototype):
    texture_wood()
    handle=load_handle()
    objects=[wall(key,finish,dims) for finish in list(FINISHES)[:4] for key,dims in WALLS.items()
             if not prototype or key=='wall']
    objects.extend([window('graphite-panorama',2,2.2,True),entry('graphite-door',False,handle),
                    column('graphite'),roof_field(),fascia('graphite-fascia','Fascia')])
    if not prototype:
        objects.extend([window('graphite-window',1,1.79),window('architectural-glass-window',1,1.79,light=True),
                        window('architectural-glass-panorama',2,2.2,True,True),
                        entry('architectural-glass-door',True,handle),garage(),
                        slab('graphite-deck','Graphite'),slab('timber-deck','Timber'),
                        slab('stone-deck','Paver'),slab('ivory-deck','Ivory'),
                        footing(),corner(),fascia('ivory-concrete-fascia','Ivory'),railing('graphite-rail',False),
                        railing('architectural-glass-rail'),tread('timber-tread','Timber'),tread('access-tread','Paver')])
        objects.extend(column(finish) for finish in list(FINISHES)[1:4])
    destination=ROOT/'build/high-tech-prototype/assets' if prototype else OUT
    destination.mkdir(parents=True,exist_ok=True)
    bpy.context.scene.unit_settings.system='METRIC'
    for obj in objects:
        obj.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(destination/'kit.glb'),
                             export_format='GLB',use_selection=True,export_vertex_color='ACTIVE')
    stats={}
    for i,obj in enumerate(objects):
        data=obj.data
        data.calc_loop_triangles()
        coords=[list(v.co) for v in data.vertices]
        stats[obj.name]={
            'triangles':len(data.loop_triangles),
            'boundsBlender':[[round(fn(values),5) for values in zip(*coords)] for fn in (min,max)],
            'materials':[m.name for m in data.materials],
            'source':f'Kenney Building Kit / {DONOR} / handle (CC0), original leaf'
                     if obj.name.endswith('-door') else 'VILLAGE / High-Tech authored mesh'
        }
        obj.location=((i%7)*7,(i//7)*4,0)
    (destination/'models.json').write_text(json.dumps(stats,indent=2)+'\n')
    manifest(objects,destination)
    if not prototype:
        SOURCE.mkdir(parents=True,exist_ok=True)
        bpy.context.preferences.filepaths.save_version=0
        bpy.ops.wm.save_as_mainfile(filepath=str(SOURCE/'high-tech-modules.blend'),compress=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--prototype',action='store_true')
    export(parser.parse_args(sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []).prototype)

"""Reimport and check the Hearth mesh envelopes and unobstructed empty apertures."""
import json
from pathlib import Path
import bpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

BASE=Path(__file__).resolve().parents[2] / 'core/src/main/resources'
s=json.loads((BASE/'building-core/standard.json').read_text())
clear=(s['storeyMm']-s['slabMm'])/1000
half=s['doorWidthTicks']*s['tickMm']/2000
door=s['doorHeightMm']/1000
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(BASE/'brick-collection/kit.glb'))
depsgraph=bpy.context.evaluated_depsgraph_get()
for name,width,sill,head,aperture in [('window_wall',3,.78,2.57,half),('door_wall',3,0,door,half),
                                      ('narrow_door_wall',1.5,0,door,half),('panorama_wall',3,.26,2.46,1)]:
    obj=bpy.data.objects['hearth-'+name]
    assert abs(obj.dimensions.x-width)<1e-5 and abs(obj.dimensions.z-clear)<1e-5, (name,obj.dimensions)
    tree=BVHTree.FromObject(obj,depsgraph)
    for i in range(1,32):
        for j in range(1,44):
            x=-aperture+2*aperture*i/32
            z=sill+(head-sill)*j/44
            contact=tree.ray_cast(Vector((x,-1,z)),Vector((0,1,0)),3)[0]
            assert contact is None,(name,x,z,contact)
    for x in (-width/2+.065,width/2-.065):
        for z in (.11,1.08,clear-.025):
            assert tree.ray_cast(Vector((x,-1,z)),Vector((0,1,0)),3)[0] is not None
    print(name,'1333 unobstructed aperture samples, 6 solid jamb samples')
for name,width,height in [('wall',3,clear),('narrow_wall',1.5,clear),('half_wall',3,1.5),('small_wall',1.5,1.5)]:
    obj=bpy.data.objects['hearth-'+name]
    assert abs(obj.dimensions.x-width)<1e-5 and abs(obj.dimensions.z-height)<1e-5
    print(name, f'{width:g} m × {height:g} m')

a=BVHTree.FromObject(bpy.data.objects['hearth-wall'],depsgraph)
b=BVHTree.FromObject(bpy.data.objects['hearth-narrow_wall'],depsgraph)
for z in (.224,.524,.824,1.124,1.424,1.724,2.024,2.324,2.624):
    left=a.ray_cast(Vector((1.499,-1,z)),Vector((0,1,0)),3)[0]
    right=b.ray_cast(Vector((-.749,-1,z)),Vector((0,1,0)),3)[0]
    assert left is not None and right is not None and abs(left.y-right.y)<.001,(z,left,right)
print('full / narrow wall: matched relief across 9 split courses')

# Cast across each jamb and count every face on the exact opening plane. A
# normal first-hit BVH query alone cannot distinguish the two old coplanar skins.
from mathutils.geometry import intersect_ray_tri

for part,aperture,sill,head in [('window_wall',half,.78,2.57),('panorama_wall',1,.26,2.46)]:
    data=bpy.data.objects['hearth-'+part].data
    data.calc_loop_triangles()
    for side in (-1,1):
        x=aperture*side
        coplanar=[]
        for triangle in data.loop_triangles:
            points=[data.vertices[k].co for k in triangle.vertices]
            if all(abs(p.x-x)<1e-6 for p in points):
                coplanar.append(points)
        for depth in (-.118,.032,.091):
            z=sill+(head-sill)*.37
            origin=Vector((x-side*.04,depth,z))
            axis=Vector((side,0,0))
            count=sum(intersect_ray_tri(*points,axis,origin,True) is not None for points in coplanar)
            assert count==1,(part,side,depth,count)
    print(part, 'one reveal surface at all six tested jamb points')

"""Inspect native scene geometry for each supplied building-pack model. Run inside Blender."""
import bpy
import csv
import json
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from integrate_building_packs import PACKS, unpack

ROOT=Path(__file__).resolve().parents[2]
options=sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []
selected=set(options[1:])
output=Path(options[0]) if options else ROOT/'docs/architecture-assets/pack-inventory.csv'

def inspect(path):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(path))
    deps=bpy.context.evaluated_depsgraph_get()
    meshes=[]
    for o in bpy.context.scene.objects:
        if o.type!='MESH': continue
        model=o.evaluated_get(deps)
        data=model.to_mesh()
        if not data.vertices:
            model.to_mesh_clear()
            continue
        data.calc_loop_triangles()
        points=[model.matrix_world@v.co for v in data.vertices]
        bounds=[[round(method(p[axis] for p in points),5) for axis in range(3)] for method in (min,max)]
        parents=list(range(len(data.vertices)))
        def root(i):
            while parents[i]!=i:
                parents[i]=parents[parents[i]]
                i=parents[i]
            return i
        for e in data.edges:
            a,b=e.vertices
            parents[root(a)]=root(b)
        islands={}
        for tri in data.loop_triangles:
            key=root(tri.vertices[0])
            group=islands.setdefault(key,{'triangles':0,'materials':set(),'min':[float('inf')]*3,'max':[float('-inf')]*3})
            group['triangles']+=1
            group['materials'].add(data.materials[tri.material_index].name if data.materials and data.materials[tri.material_index] else '')
            for i in tri.vertices:
                for a,p in enumerate(points[i]):
                    group['min'][a]=min(group['min'][a],p)
                    group['max'][a]=max(group['max'][a],p)
        ranked=sorted(islands.values(),key=lambda g:-g['triangles'])
        for group in ranked[:16]:
            group['materials']=sorted(group['materials'])
            for dim in ('min','max'): group[dim]=[round(v,5) for v in group[dim]]
        meshes.append(dict(name=o.name,bounds=bounds,triangles=len(data.loop_triangles),
           materials=[m.name for m in data.materials if m], islands=len(islands), largest=ranked[:16]))
        model.to_mesh_clear()
    return dict(path=path.relative_to(PACKS).as_posix(),meshes=meshes,triangles=sum(m['triangles'] for m in meshes),
       textures=[i.name for i in bpy.data.images if i.type=='IMAGE'])

unpack()
items=[]
for path in sorted(PACKS.rglob('*')):
    if path.suffix.lower() not in ('.glb','.gltf') or selected and path.stem not in selected: continue
    try:
        row=inspect(path)
        items.append(row)
        print('AUDIT',path.stem,row['triangles'],[(m['name'],m['bounds']) for m in row['meshes']], flush=True)
    except Exception as exc:
        items.append(dict(path=path.relative_to(PACKS).as_posix(),error=str(exc)))
        print('AUDIT_ERROR',path,exc,flush=True)
output.parent.mkdir(parents=True,exist_ok=True)
if output.suffix=='.csv':
    with output.open('w',newline='',encoding='utf-8') as stream:
        writer=csv.writer(stream)
        writer.writerow(['source_file','x_m','depth_m','height_m','triangles','meshes','materials','textures','license','inspection_error'])
        for item in items:
            meshes=item.get('meshes',[])
            dims=[round(max(m['bounds'][1][a] for m in meshes)-min(m['bounds'][0][a] for m in meshes),5)
                  for a in range(3)] if meshes else ['','','']
            materials=sorted({m for mesh in meshes for m in mesh['materials']})
            license_id='Local README (commercial use, restricted redistribution)' if item['path'].startswith('LowPoly') else 'CC0-1.0'
            writer.writerow([item['path'],*dims,item.get('triangles',''),len(meshes),'; '.join(materials),
                             '; '.join(item.get('textures',[])),license_id,item.get('error','')])
else:
    output.write_text(json.dumps(items,ensure_ascii=False,separators=(',',':'))+'\n')

"""Check exported clothing and the unmodified body payload against the approved desktop model."""
from collections import Counter
import json
from pathlib import Path
import struct
import numpy as np
root=Path(__file__).resolve().parents[2]
assets=root/'core/src/main/resources/character-lab'
original=root/'game/Person model/Rigged/village-character.glb'
def glb(path):
    raw=path.read_bytes()
    sig,version,size,n,chunk=struct.unpack_from('<4sIII4s',raw)
    assert (sig, version, size, chunk)==(b'glTF',2,len(raw),b'JSON')
    return json.loads(raw[20:20+n]),raw[28+n:]
def acc(doc,data,i):
    a=doc['accessors'][i]; view=doc['bufferViews'][a['bufferView']]
    dim={'SCALAR':1,'VEC2':2,'VEC3':3,'VEC4':4,'MAT4':16}[a['type']]
    dtype=np.dtype({5121:'u1',5123:'<u2',5125:'<u4',5126:'<f4'}[a['componentType']])
    return np.ndarray((a['count'],dim),dtype,data,view.get('byteOffset',0)+a.get('byteOffset',0),
                      (view.get('byteStride',dim*dtype.itemsize),dtype.itemsize))
def tris(doc,data):
    result=Counter()
    for mesh in doc['meshes']:
        for p in mesh['primitives']:
            idx=acc(doc,data,p['indices']).reshape(-1,3)
            vertices=np.concatenate([acc(doc,data,i) for i in p['attributes'].values()],axis=1)
            result.update(t.tobytes() for t in vertices[idx])
    return result

def verify_closed_fabric(surface,path):
    triangles=np.concatenate(surface)
    points=np.rint(triangles.reshape((-1,3)).astype(float)*1_000_000).astype(np.int32)
    _,ids=np.unique(points,axis=0,return_inverse=True)
    ids=ids.reshape((-1,3))
    edges=Counter(tuple(sorted((a,b))) for face in ids for a,b in zip(face,np.roll(face,-1)))
    assert set(edges.values())=={2},(path,Counter(edges.values()))
    area=np.linalg.norm(np.cross(triangles[:,1]-triangles[:,0],triangles[:,2]-triangles[:,0]),axis=1)
    assert np.all(area>1e-10),path

def connected_bands(surface):
    points=np.rint(np.concatenate(surface).reshape((-1,3)).astype(float)*1_000_000).astype(np.int32)
    _,ids=np.unique(points,axis=0,return_inverse=True)
    graph=[set() for _ in range(ids.max()+1)]
    for a,b,c in ids.reshape((-1,3)):
        graph[a].update((b,c))
        graph[b].update((a,c))
        graph[c].update((a,b))
    pending=set(range(len(graph)))
    count=0
    while pending:
        frontier=[pending.pop()]
        count+=1
        for vertex in frontier:
            unvisited=graph[vertex]&pending
            pending.difference_update(unvisited)
            frontier.extend(unvisited)
    return count

a,ab=glb(original)
b,bb=glb(assets/'display-body.glb')
assert a['animations']==b['animations']
for anim in a['animations']:
    for sam in anim['samplers']:
        for c in ('input','output'):
            assert acc(a,ab,sam[c]).tobytes()==acc(b,bb,sam[c]).tobytes()
assert tris(a,ab)==tris(b,bb)
assert acc(a,ab,a['skins'][0]['inverseBindMatrices']).tobytes()==acc(b,bb,b['skins'][0]['inverseBindMatrices']).tobytes()
print("Body vertices, normals, UVs, weights, triangle winding, 6 animation clips and bind matrices match the original.")
index=json.loads((assets/'catalog.json').read_text())
parts={entry['files'][0]:entry['triangles'] for entry in index if not entry['bones']}
parts.update({entry['liner']:entry['linerTriangles'] for entry in index if 'liner' in entry})
masks={material['name'] for material in b['materials']}
assert all(set(entry['hides'])<=masks for entry in index)
for name,triangles in parts.items():
    path=assets/'parts'/name
    doc,data=glb(path)
    old_skin=a['skins'][0]
    new_skin=doc['skins'][0]
    old_matrices=acc(a,ab,old_skin['inverseBindMatrices'])
    new_matrices=acc(doc,data,new_skin['inverseBindMatrices'])
    old_indices={a['nodes'][n]['name']:i for i,n in enumerate(old_skin['joints'])}
    for i,n in enumerate(new_skin['joints']):
        joint=doc['nodes'][n]['name']
        assert np.allclose(old_matrices[old_indices[joint]],new_matrices[i],atol=1e-6),(path,joint)
    assert 'animations' not in doc
    prim=[p for mesh in doc['meshes'] for p in mesh['primitives']]
    total=0
    faces=[]
    white=[]
    for p in prim:
        attr=p['attributes']
        v=acc(doc,data,attr['POSITION'])
        ind=acc(doc,data,p['indices']).reshape(-1,3)
        w=acc(doc,data,attr['WEIGHTS_0'])
        assert np.isfinite(v).all() and (ind<len(v)).all() and np.allclose(w.sum(axis=1),1,atol=1e-5),path
        assert np.all(w>=0) and np.all(acc(doc,data,attr['JOINTS_0'])<len(new_skin['joints'])),path
        total+=len(ind)
        faces.append(v[ind])
        if doc['materials'][p['material']]['name']=='Trim':
            white.append(v[ind])
    assert total==triangles,(path,total,triangles)
    if name!='shoe-liners.glb':
        assert any(material['name']=='Lining' for material in doc['materials']),path
        verify_closed_fabric(faces,path)
    if name in {'jacket.glb','trousers.glb'}:
        assert connected_bands(white)==6,path
    print(name,total,len(prim),len(new_skin['joints']))

for entry in (part for part in index if part['slot']=='shoes'):
    assert entry['bones']==['foot.L','foot.R'],entry['id']
    left,right=[],[]
    total=0
    for name,positions in zip(entry['files'],(left,right)):
        path=assets/'parts'/name
        doc,data=glb(path)
        assert 'skins' not in doc and 'animations' not in doc,path
        finishes=[material['pbrMetallicRoughness']['roughnessFactor'] for material in doc['materials']]
        assert len(finishes)==3 and max(finishes)-min(finishes)>.025,path
        for mesh in doc['meshes']:
            for primitive in mesh['primitives']:
                attr=primitive['attributes']
                p=acc(doc,data,attr['POSITION'])
                ix=acc(doc,data,primitive['indices'])
                assert np.isfinite(p).all() and (ix<len(p)).all() and 'COLOR_0' in attr,path
                positions.extend(p)
                total+=len(ix)//3
    assert total==entry['triangles'],entry['id']
    left_grid=np.rint(np.asarray(left,dtype=float)*100_000).astype(np.int32)
    reflected=np.asarray(right,dtype=float)*[-1,1,1]
    right_grid=np.rint(reflected*100_000).astype(np.int32)
    assert np.array_equal(np.unique(left_grid,axis=0),np.unique(right_grid,axis=0)),entry['id']
    print(entry['id'],total,"triangles in a mirrored pair")

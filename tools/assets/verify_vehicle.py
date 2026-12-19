"""Read back the Rodin input and the prepared GLBs, checking mesh counts and assembly pivots."""
from pathlib import Path
import hashlib
from io import BytesIO
import json
import struct
import numpy as np
from PIL import Image

ROOT=Path(__file__).resolve().parents[2]
OUT=ROOT/"core/src/main/resources/vehicle-lab"
DEFINITION=json.loads((OUT/"vaz2106.json").read_text())
INVENTORY=json.loads((OUT/"inventory.json").read_text())


def read(path):
    payload=path.read_bytes()
    size=struct.unpack_from("<I",payload,12)[0]
    return payload,json.loads(payload[20:20+size]),payload[28+size:]


def float_accessor(doc,raw,index,components):
    accessor=doc["accessors"][index]
    assert accessor["componentType"]==5126
    view=doc["bufferViews"][accessor["bufferView"]]
    return np.ndarray((accessor["count"],components),dtype="<f4",buffer=raw,
        offset=accessor.get("byteOffset",0)+view.get("byteOffset",0),
        strides=(view.get("byteStride",4*components),4))


def measure_source():
    files=[]
    for p in (ROOT/"game/Car model").glob("*/base_basic_*.glb"):
        payload,doc,raw=read(p)
        primitive=doc["meshes"][0]["primitives"][0]
        uvs=float_accessor(doc,raw,primitive["attributes"]["TEXCOORD_0"],2)
        assert np.isfinite(uvs).all()
        index=doc["accessors"][primitive["indices"]]
        images=[]
        for image in doc["images"]:
            view=doc["bufferViews"][image["bufferView"]]
            start=view.get("byteOffset",0); end=start+view["byteLength"]
            with Image.open(BytesIO(raw[start:end])) as texture:
                images.append([image["name"],*texture.size])
        files.append(dict(file=str(p.relative_to(ROOT)),sha256=hashlib.sha256(payload).hexdigest(),
            triangles=index["count"]//3,vertices=len(uvs),uv_min=uvs.min(axis=0).round(5).tolist(),
            uv_max=uvs.max(axis=0).round(5).tolist(),
            nodes=len(doc["nodes"]),materials=len(doc["materials"]),images=images))
    assert next(f["sha256"] for f in files if f["file"]==INVENTORY["source"])==INVENTORY["sha256"]
    return sorted(files,key=lambda x:x["file"])


def local_matrix(node):
    if "matrix" in node: return np.asarray(node["matrix"]).reshape(4,4).T
    x,y,z,w=node.get("rotation",[0,0,0,1])
    matrix=np.eye(4)
    matrix[:3,:3]=np.array([
        [1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],
        [2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],
        [2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])@np.diag(node.get("scale",[1,1,1]))
    matrix[:3,3]=node.get("translation",[0,0,0])
    return matrix


def validate_level(entry):
    p=OUT/entry["file"]
    _,doc,raw=read(p)
    materials={m["name"]:m for m in doc["materials"]}
    assert materials["Glass"]["alphaMode"]=="BLEND"
    assert 0<materials["Glass"]["pbrMetallicRoughness"]["baseColorFactor"][3]<.70
    assert DEFINITION["paintMaterial"] in materials
    assert not doc.get("images"),"Prepared car should use authored material factors"
    nodes=doc["nodes"]
    by_id={node["name"]:node for node in nodes}
    for id,pivot in INVENTORY["pivots"].items():
        node=by_id[id]
        assert node.get("children"),id
        assert np.allclose(local_matrix(node)[:3,3],pivot,atol=.00002),id
    for joint in DEFINITION["joints"]:
        assert np.allclose(local_matrix(by_id[joint["node"]])[:3,3],joint["pivot"],atol=.00002),joint["node"]
    for wheel in DEFINITION["wheels"]:
        assert np.allclose(local_matrix(by_id[wheel["node"]])[:3,3],wheel["center"],atol=.00002),wheel["node"]
    assert {"Body","Roof","Headliner","CargoLiner","Dashboard","RearBench","Headlamps","TailLights"}<=by_id.keys()
    triangles=0
    vertices=0
    parts=0
    maximum=np.full(3,-np.inf)
    minimum=np.full(3,np.inf)
    for scene in doc["scenes"][:1]:
        stack=[(i,np.eye(4)) for i in scene["nodes"]]
        while stack:
            index,parent=stack.pop()
            node=nodes[index]
            mat=parent@local_matrix(node)
            stack.extend((child,mat) for child in node.get("children",[]))
            if "mesh" not in node: continue
            for primitive in doc["meshes"][node["mesh"]]["primitives"]:
                parts+=1
                xyz=float_accessor(doc,raw,primitive["attributes"]["POSITION"],3)
                assert np.isfinite(xyz).all()
                world=xyz@mat[:3,:3].T+mat[:3,3]
                maximum=np.maximum(maximum,world.max(axis=0))
                minimum=np.minimum(minimum,world.min(axis=0))
                triangles+=doc["accessors"][primitive["indices"]]["count"]//3
                vertices+=len(xyz)
    assert triangles==entry["triangles"]
    return dict(file=p.name,triangles=triangles,vertices=vertices,draw_parts=parts,materials=len(materials),
        bounds_min=minimum.round(4).tolist(),bounds_max=maximum.round(4).tolist(),dimensions=(maximum-minimum).round(4).tolist())


if __name__=="__main__":
    report={"originals":measure_source(),"levels":[validate_level(lod) for lod in INVENTORY["levels"]]}
    _,preview,_=read(OUT/"source-preview.glb")
    report["source_preview_triangles"]=sum(preview["accessors"][part["indices"]]["count"]//3
        for mesh in preview["meshes"] for part in mesh["primitives"])
    assert 20000<=report["levels"][0]["triangles"]<=40000
    assert all(a["triangles"]>b["triangles"] for a,b in zip(report["levels"],report["levels"][1:]))
    assert np.allclose(report["levels"][0]["dimensions"],DEFINITION["dimensions"],atol=.005)
    (OUT/"audit.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2))

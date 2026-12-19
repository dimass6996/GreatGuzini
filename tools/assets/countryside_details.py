"""Export the adapted joinery for the Countryside detail pass."""
import sys
from pathlib import Path

import bpy
from mathutils import Matrix

sys.path.insert(0, str(Path(__file__).resolve().parent))
import countryside_phase_a as base

base.DEST /= "detail"


def wood_uv(obj):
    uv = obj.data.uv_layers.active or obj.data.uv_layers.new(name="Grain")
    for face in obj.data.polygons:
        for index in face.loop_indices:
            p = obj.data.vertices[obj.data.loops[index].vertex_index].co
            if abs(face.normal.z) > .55:
                uv.data[index].uv = (p.x/1.8, p.y/.5)
            else:
                uv.data[index].uv = (p.z/1.8, p.x/.5+p.y/.5)


def molding(name, width, top, inside, color, use_sill=False):
    depth = (.146, .177, .195, .226, .237, .212, .196, .162, .146)
    span = (0, 0, .012, .023, .054, .069, .082, .095, .097)
    direction = 1 if inside else -1
    # The outer shoulder is rounded. The inner return starts marginally behind the wall plane.
    shells = [[(-width/2-s, direction*d, 0), (width/2+s, direction*d, 0),
               (width/2+s, direction*d, top+s), (-width/2-s, direction*d, top+s)]
              for s, d in zip(span,depth)]
    points = [p for shell in shells for p in shell]
    faces = []
    for i in range(len(shells)):
        j = (i+1) % len(shells)
        for side in range(1,4):
            q = (side+1)%4
            faces.append((i*4+side, i*4+q, j*4+q, j*4+side))
    faces.extend([tuple(range(0,len(points),4)), tuple(range(1,len(points),4))[::-1]])
    main = base.material("interior-trim" if inside else "casing", color, .72)
    obj = base.authored(name, points, faces, main, .004)
    inset = base.material("interior-bead" if inside else "molding-bead", "BE926B", .66)
    obj.data.materials.append(inset)
    for polygon in obj.data.polygons:
        if all((vertex//4) in (2,3,4) for vertex in polygon.vertices):
            polygon.material_index = 1
    wood_uv(obj)
    if use_sill:
        profile = [(0.131, -.036), (.218, -.036), (.239, -.021), (.240, .006),
                   (.217, .018), (.133, .018), (.117, .008)]
        points = [(x, y*direction, z) for x in (-width/2-.095,width/2+.095) for y,z in profile]
        n = len(profile)
        faces = [(i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n)]
        faces.extend([tuple(range(n))[::-1], tuple(range(n,2*n))])
        obj = base.authored("Oak stool with underside drip", points, faces,
                            base.material("interior-stool" if inside else "sill", "D0A476", .62), .006)
        wood_uv(obj)


def window(name, width, height, panoramic=False, depth=.30):
    source = base.SOURCES["kenney"]+"wallWindowSlide.glb"
    parts = base.import_parts(source, ["windowBottom", "windowTop"])
    bpy.data.materials["glass"].name = "donor-glass"
    variants = {"wood": base.material("frame", "584030", .68),
                "donor-glass": base.material("glass", "A6C6C1", .21, opacity=.36)}
    if panoramic:
        # Keep the frame profiles on each sash at their existing thickness. Two repeated sashes fill the wider opening.
        groups = [list(parts.values())]
        copy = []
        for obj in groups[0]:
            next_pane = obj.copy()
            next_pane.data = obj.data.copy()
            bpy.context.collection.objects.link(next_pane)
            copy.append(next_pane)
        groups.append(copy)
    else:
        groups = [list(parts.values())]
    pane = width / len(groups)
    for i, group in enumerate(groups):
        offset = (i+.5)*pane-width/2
        for obj in group:
            base.remap(obj, lambda x,y,z: ((x-.5)*(pane-.006)/.37458+offset, (y-.025)*2.22-.020,
                                          (z-.392708)*(height-.018)/.66411+.008), variants)
            wood_uv(obj)
    molding("Exterior mitered architrave", width-.002, height, False, "AF7C52", True)
    molding("Room-side casing and stool", width-.002, height, True, "BF9066", True)
    shift_casings(depth)
    base.export(name, "panorama" if panoramic else "window", source, [width,height,depth])


def door(name, depth, right=False):
    source = base.SOURCES["kenney"]+"doorway.glb"
    parts = base.import_parts(source, ["doorway(Clone)", "door"])
    # The interior partition uses the same profile at a shallower mounting depth.
    depth_scale = depth/.30
    base.remap(parts["doorway(Clone)"], lambda x,y,z: ((x-.243)*.976/.4293, (y-.04455)*2*depth_scale, z*2.05/.98118),
               {"wood": base.material("frame", "68462D", .67)})
    leaf = parts["door"]
    base.remap(leaf, lambda x,y,z: ((x-.243)*.962/.4293, (y-.04455)*1.5, z*2.08/.98118+.012),
               {"wood": base.material("leaf", "7B5033", .62), "metal": base.material("hardware", "B28B5B", .37,.74)})
    for obj in parts.values():
        wood_uv(obj)
    leaf.data.transform(Matrix.Translation((.47, 0, 0)))
    leaf.location.x = -.47
    for side in (False,True):
        molding("Room-side casing" if side else "Exterior architrave", .993,2.1,side,
                "B88B62" if side else "A9754C")
    shift_casings(depth)
    if right:
        for obj in bpy.context.scene.objects:
            if obj.type != "MESH":
                continue
            obj.data.transform(Matrix.Scale(-1,4,(1,0,0)))
            obj.data.flip_normals()
            obj.location.x *= -1
    base.export(name, "door", source, [1,2.1,depth])
    base.catalog[-1]["hinge"] = "right" if right else "left"


def shift_casings(depth):
    if depth >= .30:
        return
    for obj in bpy.context.scene.objects:
        if obj.type != "MESH":
            continue
        if not any(key in obj.name.lower() for key in ("casing","architrave","stool")):
            continue
        for vertex in obj.data.vertices:
            vertex.co.y += (-1 if vertex.co.y > 0 else 1)*(.30-depth)/2


def gate():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    slat = base.material("leaf", "8A6040", .70)
    strap = base.material("hardware", "675653", .52, .69)
    handle = base.material("gate-pull", "AD875F", .46, .71)
    group = bpy.data.objects.new("Lift leaf", None)
    bpy.context.collection.objects.link(group)
    # Continuous segmented lift leaf with eased boards, dark rails and inset pulls.
    for i in range(5):
        h = i*.495
        profile = [(0.064, h+.008), (0.079, h+.016), (0.079, h+.075), (0.065, h+.092),
                   (0.065, h+.446), (0.077, h+.463), (0.074, h+.485), (-.045, h+.485), (-.045,h+.008)]
        points = [(x,y,z) for x in (-1.477,1.477) for y,z in profile]
        n = len(profile)
        faces = [(j,(j+1)%n,(j+1)%n+n,j+n) for j in range(n)]
        faces.extend([tuple(range(n))[::-1], tuple(range(n,2*n))])
        obj = base.authored(f"Lift panel {i+1}", points, faces, slat, .006)
        obj.parent = group
        wood_uv(obj)
    shutter = box("Continuous inset backing", (0,.056,1.247), (2.976,.021,2.491), slat, group)
    wood_uv(shutter)
    seal = base.material("frame", "634636", .78)
    for x in (-1.486,1.486):
        obj = box("Rebated guide", (x,.102,1.25), (.027,.067,2.5), seal, None)
        wood_uv(obj)
    obj = box("Head rebate", (0,.102,2.485), (2.946,.067,.028), seal, None)
    wood_uv(obj)
    for x in (-1.34,1.34):
        box("Stile", (x,-.078,1.245), (.08,.034,2.45), strap, group)
    for x in (-.59,.59):
        box("Recess pull", (x,-.113,.78), (.16,.075,.046), handle, group)
    molding("Garage outer architrave",2.99,2.50,False,"AE7851")
    molding("Garage inside casing",2.99,2.50,True,"B68A61")
    base.export("gate", "garage", None, [3,2.5,.30])
    base.catalog[-1].update(license="VILLAGE original", original="tools/assets/countryside_details.py")


def box(name, middle, size, material, parent):
    cx,cy,cz = middle
    x,y,z = [dimension/2 for dimension in size]
    points = [(cx+dx*x,cy+dy*y,cz+dz*z) for dx,dy,dz in [
        (-1,-1,-1),(1,-1,-1),(1,1,-1),(-1,1,-1),(-1,-1,1),(1,-1,1),(1,1,1),(-1,1,1)]]
    obj = base.authored(name,points,[(0,3,2,1),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)],material,.009)
    obj.parent = parent
    return obj


def support(name, height):
    source = base.SOURCES["kaykit"]+"pillar_A.gltf"
    obj = base.import_parts(source, ["pillar_A"])["pillar_A"]
    base.remap(obj, lambda x,y,z: (x*.47,y*.47,z*height/4.1), {"*": base.material("structure","906546",.77)})
    obj.data.materials.append(base.material("iron-cap","675B52",.68,.37))
    for face in obj.data.polygons:
        if face.center.z < height*.06 or face.center.z > height*.94:
            face.material_index = 1
    wood_uv(obj)
    base.export(name,"column",source,[.24,height,.24])


if __name__ == "__main__":
    base.DEST.mkdir(parents=True, exist_ok=True)
    window("window",1,1.79)
    window("panorama",2,2.20,True)
    window("partition-window",1,1.79,depth=.10)
    window("partition-panorama",2,2.20,True,.10)
    door("door",.30)
    door("door-right",.30,True)
    door("partition-door",.10)
    door("partition-door-right",.10,True)
    gate()
    support("post",2.75)
    support("low-post",1.5)
    (base.DEST / "models.json").write_text(base.json.dumps(base.catalog, indent=2)+"\n")

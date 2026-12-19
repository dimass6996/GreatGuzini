"""Rig the supplied Village character and bake the selected Quaternius clips in Blender 4.5."""
from pathlib import Path
import math

import bpy
import numpy as np
from mathutils import Quaternion, Vector

FPS = 30
Y = Vector((0, 1, 0))
ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "game" / "Person model"
OUTPUT = ASSETS / "Rigged"
TARGET_TRIANGLES = 40000


def active(obj):
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj


def import_model():
    source = next(ASSETS.glob("*/base_basic_pbr.glb"))
    bpy.ops.import_scene.gltf(filepath=str(source), merge_vertices=True)
    obj = bpy.context.selected_objects[0]
    obj.name = "Village Character · Textured mesh"
    active(obj)
    bpy.ops.object.transform_apply(location=True, rotation=True, scale=True)
    limit = obj.modifiers.new("Game mesh simplification", "DECIMATE")
    limit.ratio = min(1.0, TARGET_TRIANGLES / len(obj.data.polygons))
    bpy.ops.object.modifier_apply(modifier=limit.name)
    for polygon in obj.data.polygons:
        polygon.use_smooth = True
    obj.data.name = "Village Character · Reduced mesh with source UVs"
    obj["Source"] = str(source.relative_to(ROOT))
    return obj


def create_armature():
    data = bpy.data.armatures.new("Village Humanoid")
    rig = bpy.data.objects.new("Village Character · Rig", data)
    bpy.context.collection.objects.link(rig)
    active(rig)
    rig.show_in_front = True
    bpy.ops.object.mode_set(mode="EDIT")
    sources = {}

    def add(name, head, tail, parent=None, source=None, deform=True, roll_axis=(0, 1, 0)):
        bone = data.edit_bones.new(name)
        bone.head, bone.tail = head, tail
        if parent:
            bone.parent = data.edit_bones[parent]
            bone.use_connect = (bone.head - bone.parent.tail).length < .00001
        bone.use_deform = deform
        bone.align_roll(Vector(roll_axis))
        sources[name] = source

    add("root", (0, 0, 0), (0, 0, .23), deform=False)
    add("pelvis", (0, .065, .43), (0, .045, .59), "root", "pelvis")
    add("spine", (0, .045, .59), (0, .022, .76), "pelvis", "spine_01")
    add("chest", (0, .022, .76), (0, .026, 1.026), "spine", "spine_03")
    add("neck", (0, .026, 1.026), (0, .018, 1.148), "chest", "neck_01")
    add("head", (0, .018, 1.148), (0, -.024, 1.66), "neck", "Head")

    for suffix, sign, src in (("L", 1, "l"), ("R", -1, "r")):
        def bone(name, head, tail, parent, source, roll=(0, 1, 0)):
            add(f"{name}.{suffix}", (head[0]*sign, *head[1:]), (tail[0]*sign, *tail[1:]),
                parent if parent in ("chest", "pelvis") else f"{parent}.{suffix}", f"{source}_{src}", roll_axis=roll)

        shoulder = (.412, .082, 1.027)
        elbow = (.581, .052, .937)
        wrist = (.735, .014, .826)
        hand = (.843, -.011, .776)
        hip, knee, ankle = (.229, .072, .451), (.232, .039, .272), (.248, .072, .105)
        ball, toe = (.255, -.082, .045), (.258, -.214, .041)
        bone("clavicle", (.055, .019, 1.013), shoulder, "chest", "clavicle")
        bone("upper_arm", shoulder, elbow, "clavicle", "upperarm")
        bone("forearm", elbow, wrist, "upper_arm", "lowerarm")
        bone("hand", wrist, hand, "forearm", "hand")
        bone("thigh", hip, knee, "pelvis", "thigh")
        bone("shin", knee, ankle, "thigh", "calf")
        bone("foot", ankle, ball, "shin", "foot", (0, 0, 1))
        bone("toe", ball, toe, "foot", "ball", (0, 0, 1))
    bpy.ops.object.mode_set(mode="OBJECT")
    for bone in rig.pose.bones:
        bone.rotation_mode = "QUATERNION"
    data.display_type = "OCTAHEDRAL"
    for label, prefixes in (("Root", ("root",)), ("Body", ("pelvis", "spine", "chest", "neck", "head")),
                            ("Arms", ("clavicle", "upper_arm", "forearm", "hand")),
                            ("Legs", ("thigh", "shin", "foot", "toe"))):
        collection = data.collections.new(label)
        for bone in data.bones:
            if bone.name.split(".")[0] in prefixes:
                collection.assign(bone)
    return rig, sources


def smooth(a, b, values):
    t = np.clip((values-a)/(b-a), 0, 1)
    return t*t*(3-2*t)


def bind_weights(obj, rig):
    coords = np.empty(len(obj.data.vertices)*3, dtype=np.float32)
    obj.data.vertices.foreach_get("co", coords)
    coords = coords.reshape((-1, 3))
    x, y, z = coords.T
    width = np.abs(x)
    names = [b.name for b in rig.data.bones if b.use_deform]
    weights = np.zeros((len(z), len(names)), dtype=np.float32)

    def set_weight(name, values):
        weights[:, names.index(name)] += values

    # Restrict the arm/torso blend to the anatomical shoulder seam. Abdominal and face vertices never
    # inherit the opposite arm. Feet and mittens retain their volume away from the narrow joint blends.
    boundary = np.interp(z, [.57, .68, .80, .90, .99, 1.07, 1.14, 1.21],
                         [.55, .536, .50, .448, .385, .35, .375, .41])
    arm = smooth(boundary-.02, boundary+.072, width)
    arm *= smooth(.55, .66, z)*(1-smooth(1.10, 1.18, z))
    arm *= 1-smooth(.20, .33, abs(y-.045))
    leg = (1-smooth(.285, .48, z)) * smooth(.035, .162, width)
    leg = np.maximum(leg, (1-smooth(.255, .335, z))*smooth(.034, .08, width))
    central = 1-arm-leg

    neck_cut = 1.085 + np.clip(y+.09, -.16, .17)*.18
    head = smooth(neck_cut, neck_cut+.094, z)
    neck = smooth(.997, 1.103, z)*(1-head)
    spine = smooth(.45, .68, z)
    chest = smooth(.64, .90, z)
    trunk = central*(1-head)*(1-neck)
    set_weight("head", central*head)
    set_weight("neck", central*(1-head)*neck)
    set_weight("pelvis", trunk*(1-spine))
    set_weight("spine", trunk*spine*(1-chest))
    set_weight("chest", trunk*spine*chest)

    for suffix, sign in (("L", 1), ("R", -1)):
        mask = (x*sign >= 0)
        arm_here = arm*mask
        progress = width - .42*(z-.95)
        clavicle = 1-smooth(.39, .475, progress)
        elbow = smooth(.52, .693, progress)
        wrist = smooth(.748, .830, progress)
        set_weight(f"clavicle.{suffix}", arm_here*clavicle)
        set_weight(f"upper_arm.{suffix}", arm_here*(1-clavicle)*(1-elbow))
        set_weight(f"forearm.{suffix}", arm_here*(1-clavicle)*elbow*(1-wrist))
        set_weight(f"hand.{suffix}", arm_here*(1-clavicle)*elbow*wrist)
        leg_here = leg*mask
        shin = 1-smooth(.225, .315, z)
        foot = 1-smooth(.09, .165, z)
        toe = (1-smooth(-.157, -.075, y))*(1-smooth(.06, .115, z))
        set_weight(f"thigh.{suffix}", leg_here*(1-shin))
        set_weight(f"shin.{suffix}", leg_here*shin*(1-foot))
        set_weight(f"foot.{suffix}", leg_here*shin*foot*(1-toe))
        set_weight(f"toe.{suffix}", leg_here*shin*foot*toe)

    # Relax the analytic weights along the actual mesh around bends and UV seams.
    # Fully rigid face and sole regions keep their original binding.
    ends = np.empty(2*len(obj.data.edges), dtype=np.int32)
    obj.data.edges.foreach_get("vertices", ends)
    a, b = ends[::2], ends[1::2]
    neighbors = np.concatenate((a, b))
    by_vertex = np.concatenate((b, a))
    counts = np.maximum(1, np.bincount(by_vertex, minlength=len(z)))
    transition = smooth(.013, .21, 1-weights.max(axis=1))*0.72
    for _ in range(8):
        mean = np.stack([np.bincount(by_vertex, weight[neighbors], minlength=len(z))/counts
                         for weight in weights.T], axis=1)
        weights = weights*(1-transition[:, None])+mean*transition[:, None]

    groups = [obj.vertex_groups.new(name=n) for n in names]
    strongest = np.argsort(weights, axis=1)[:, -4:]
    for i, joints in enumerate(strongest):
        influences = [(j, weights[i, j]) for j in joints if weights[i, j] > .0001]
        total = sum(v for _, v in influences)
        if total <= 0:
            raise RuntimeError(f"No skin weights for vertex {i}")
        for joint, value in influences:
            groups[joint].add([i], float(value/total), "REPLACE")

    mod = obj.modifiers.new("Village Humanoid deformation", "ARMATURE")
    mod.object = rig
    mod.use_deform_preserve_volume = False  # glTF uses linear blend skinning.
    obj.parent = rig
    return coords


def donor_armature():
    before = set(bpy.data.objects)
    src = next((ROOT / "game" / "animations").rglob("UAL1_Standard.glb"))
    bpy.ops.import_scene.gltf(filepath=str(src), bone_heuristic="TEMPERANCE")
    imported = set(bpy.data.objects) - before
    obj = next(o for o in imported if o.type == "ARMATURE")
    for track in obj.animation_data.nla_tracks:
        track.mute = True
    return obj, imported


def assign_action(obj, action):
    obj.animation_data_create()
    obj.animation_data.action = action
    obj.animation_data.action_slot = action.slots[0]


def smooth_scalar(x):
    x = max(0, min(1, x))
    return x*x*(3-2*x)


class Retarget:
    def __init__(self, src, rig, mapping):
        self.src, self.rig, self.mapping = src, rig, mapping
        self.scene = bpy.context.scene
        self.rest = {b.name: b.bone.matrix_local.to_quaternion() for b in rig.pose.bones}
        self.local = {
            b.name: self.rest[b.parent.name].inverted() @ self.rest[b.name] if b.parent else self.rest[b.name]
            for b in rig.pose.bones
        }
        self.adjust = {}
        self.source_rest = {}
        for name, source in mapping.items():
            if not source:
                continue
            donor = src.data.bones[source]
            self.source_rest[name] = donor.matrix_local.to_quaternion()
            axis_target = self.rest[name] @ Y
            axis_donor = self.source_rest[name] @ Y
            retarget_axis = name.startswith(("upper_arm", "forearm", "hand", "thigh", "shin"))
            self.adjust[name] = axis_target.rotation_difference(axis_donor) if retarget_axis else Quaternion()

    def sample(self, action, frame, style):
        assign_action(self.src, action)
        self.scene.frame_set(int(frame), subframe=frame-int(frame))
        def source_delta(name):
            return self.src.pose.bones[self.mapping[name]].matrix.to_quaternion() @ self.source_rest[name].inverted()

        # A rounded torso has less room to fold than the donor mannequin's long abdomen.
        # Keep its three sections coordinated, with restrained secondary rotations.
        torso = Quaternion().slerp(source_delta("pelvis").slerp(source_delta("chest"), .56), .85)
        torso_flex = {"pelvis": .08, "spine": .06, "chest": .12}
        dst = {}
        for name, rotation in self.rest.items():
            source = self.mapping[name]
            if not source:
                dst[name] = rotation
                continue
            delta = source_delta(name)
            ratio = {"neck": .72, "head": .77}.get(name, 1.0)
            if name.startswith(("thigh", "shin")):
                ratio = {"Jump": .59, "Run": .76, "Walk": .84}.get(style, .91)
            delta = torso.slerp(delta, torso_flex[name]) if name in torso_flex else Quaternion().slerp(delta, ratio)
            desired = delta @ self.adjust[name] @ rotation

            if name.startswith(("upper_arm", "forearm", "thigh", "shin")):
                sign = 1 if name.endswith(".L") else -1
                axis = desired @ Y
                lateral = sign*axis.x
                if name.startswith("upper_arm"):
                    lateral = max(.44 if style == "Run" else .40, lateral)
                elif name.startswith("forearm"):
                    lateral = max(.08 if axis.y < -.67 else .24, lateral)
                else:
                    lateral = min(.22, max(-.13, lateral))
                yz = math.hypot(axis.y, axis.z)
                if abs(axis.x-sign*lateral) > .00001 and yz > .0001:
                    k = math.sqrt(max(0, 1-lateral*lateral))/yz
                    direction = Vector((sign*lateral, axis.y*k, axis.z*k))
                    desired = axis.rotation_difference(direction) @ desired

            # Use a compact foot roll and leave exaggerated shoulder twist to the pose review.
            if name.startswith(("foot", "toe")):
                desired = rotation.slerp(desired, .61 if style == "Jump" else .70)
            if name.startswith("clavicle"):
                desired = rotation.slerp(desired, .45)
            dst[name] = desired

        pelvis = self.src.pose.bones["pelvis"].head-self.src.data.bones["pelvis"].head_local
        translation = Vector((pelvis.x*.65, (pelvis.y-.035)*.42, pelvis.z*.43))
        foot_hint = min(self.src.pose.bones[f"ball_{suffix}"].head.z for suffix in ("l", "r"))
        return dst, translation, max(0, foot_hint-.035)*.38

    def apply(self, sample):
        rotations, shift, _ = sample
        for b in self.rig.pose.bones:
            q = rotations[b.name]
            if b.parent:
                q = (rotations[b.parent.name] @ self.local[b.name]).inverted() @ q
            else:
                q = self.rest[b.name].inverted() @ q
            b.rotation_quaternion = q.normalized()
            b.location = (0, 0, 0)
        self.rig.pose.bones["pelvis"].location = self.rest["pelvis"].inverted() @ shift

    @staticmethod
    def blend(a, b, amount):
        qa, pa, lift_a = a
        qb, pb, lift_b = b
        return {name: qa[name].slerp(qb[name], amount) for name in qa}, pa.lerp(pb, amount), lift_a*(1-amount)+lift_b*amount


def bake(obj, rig, mapping, coords, src):
    transfer = Retarget(src, rig, mapping)
    source = {a.name: a for a in bpy.data.actions}
    for name, action in source.items():
        action.name = f"Donor · {name}"
    scene = bpy.context.scene
    depsgraph = bpy.context.evaluated_depsgraph_get()
    evaluated = np.empty(len(coords)*3, dtype=np.float32)
    sole = coords[:, 2] < .052
    result = {}
    specs = [
        ("Idle", "Idle_Loop", True),
        ("Walk", "Walk_Loop", True),
        ("Run", "Jog_Fwd_Loop", True),
        ("Interact", "Interact", False),
    ]

    def source_frames(clip, style, loop):
        action = source[clip]
        end = round(float(action.frame_range[1]))
        samples = [transfer.sample(action, f, style) for f in range(end+1)]
        if loop:
            # Close the seam gently when the endpoints in the donor differ slightly.
            for f in range(end-3, end+1):
                samples[f] = transfer.blend(samples[f], samples[0], smooth_scalar((f-end+3)/3))
        return samples

    def make_jump(idle):
        start, air, land = (source[n] for n in ("Jump_Start", "Jump_Loop", "Jump_Land"))
        start_poses = [transfer.sample(start, f*.85, "Jump") for f in range(19)]
        air_poses = [transfer.sample(air, f*1.53, "Jump") for f in range(18)]
        land_poses = [transfer.sample(land, f*1.34, "Jump") for f in range(29)]
        samples = [transfer.blend(idle, s, smooth_scalar(i/7)) for i, s in enumerate(start_poses)]
        for i, sample in enumerate(air_poses):
            samples.append(transfer.blend(start_poses[-1], sample, smooth_scalar(i/4)))
        for i, sample in enumerate(land_poses):
            amount = smooth_scalar(i/5)
            recovery = transfer.blend(air_poses[-1], sample, amount)
            samples.append(transfer.blend(recovery, idle, smooth_scalar((i-20)/8)))
        return [(q, p, .34*math.sin(math.pi*(i-14)/27) if 14 < i < 41 else 0)
                for i, (q, p, _) in enumerate(samples)]

    def make_wave(idle):
        sequence = []
        for f in range(57):
            envelope = smooth_scalar(f/12)*smooth_scalar((56-f)/13)
            rotations, pos, lift = idle
            rotations = rotations.copy()
            side = "R"
            for name, aim in [
                ("upper_arm.R", (-.76, -.32, .56)),
                ("forearm.R", (-.30+.24*math.sin(f*.54), -.12, .94)),
                ("hand.R", (-.22+.42*math.sin(f*.54+.35), -.13, .94)),
            ]:
                q = rotations[name]
                desired = (q @ Y).rotation_difference(Vector(aim).normalized()) @ q
                rotations[name] = q.slerp(desired, envelope)
            rotations["head"] = (Quaternion(Vector((0, 1, 0)), .09*envelope) @ rotations["head"]).normalized()
            sequence.append((rotations, pos, lift))
        return sequence

    samples = [(name, source_frames(clip, name, loop), loop, clip) for name, clip, loop in specs]
    idle = samples[0][1][0]
    samples.append(("Jump", make_jump(idle), False, "Jump_Start, Jump_Loop, Jump_Land"))
    samples.append(("Wave", make_wave(idle), False, "Authored on the retargeted idle pose"))
    for name, clip, loop, provenance in samples:
        rig.animation_data_clear()
        act = bpy.data.actions.new(name)
        act.use_fake_user = True
        act.use_frame_range = True
        act.frame_start, act.frame_end = 0, len(clip)-1
        act.use_cyclic = loop
        act["Source"] = provenance
        act["Loop"] = loop
        rig.animation_data_create()
        rig.animation_data.action = act
        previous = {}
        for f, sample in enumerate(clip):
            scene.frame_set(f)
            transfer.apply(sample)
            bpy.context.view_layer.update()
            obj.evaluated_get(depsgraph).data.vertices.foreach_get("co", evaluated)
            min_z = float(evaluated.reshape((-1, 3))[sole, 2].min())
            lift = sample[2] if name in ("Jump", "Run") else 0
            root_bone = rig.pose.bones["root"]
            root_bone.location = transfer.rest["root"].inverted() @ Vector((0, 0, lift-min_z))
            for b in rig.pose.bones:
                q = b.rotation_quaternion
                if b.name in previous and q.dot(previous[b.name]) < 0:
                    q.negate()
                previous[b.name] = q.copy()
                b.keyframe_insert("rotation_quaternion", frame=f, group=b.name)
                if b.name in ("root", "pelvis"):
                    b.keyframe_insert("location", frame=f, group=b.name)
        for channel in act.layers[0].strips[0].channelbag(act.slots[0]).fcurves:
            for key in channel.keyframe_points:
                key.interpolation = "LINEAR"
        result[name] = act
        print(f"BAKED {name} 0–{len(clip)-1} @ {FPS}fps ({provenance})", flush=True)
    rig.animation_data_clear()
    for name, action in result.items():
        track = rig.animation_data_create().nla_tracks.new()
        track.name = name
        track.strips.new(name, 0, action)
        track.mute = True
    assign_action(rig, result["Idle"])
    return result


def lights_and_camera(scene):
    stage = bpy.data.collections.new("Review lighting and camera")
    scene.collection.children.link(stage)
    def move(obj):
        for c in list(obj.users_collection):
            c.objects.unlink(obj)
        stage.objects.link(obj)

    bpy.ops.mesh.primitive_plane_add(size=200, location=(0, 0, -.013))
    floor = bpy.context.object
    floor.name = "Preview ground"
    move(floor)
    mat = bpy.data.materials.new("Ground")
    mat.diffuse_color = (.099, .134, .18, 1)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = mat.diffuse_color
    shader.inputs["Roughness"].default_value = .88
    floor.data.materials.append(mat)

    bpy.ops.object.camera_add(location=(2.65, -5.7, 2.26))
    camera = bpy.context.object
    move(camera)
    camera.data.type = "ORTHO"
    camera.data.ortho_scale = 2.55
    camera.rotation_euler = (Vector((0, 0, .98))-camera.location).to_track_quat("-Z", "Y").to_euler()
    scene.camera = camera
    for name, location, energy, size, color in [
        ("Key", (-3.4, -4.4, 5), 680, 4.5, (1, .88, .78)),
        ("Fill", (4, -1.7, 3.2), 410, 4.0, (.78, .88, 1)),
        ("Rim", (1.3, 3.0, 4), 660, 3.2, (.91, .94, 1)),
    ]:
        bpy.ops.object.light_add(type="AREA", location=location)
        light = bpy.context.object
        light.name = name
        light.data.energy = energy
        light.data.shape = "DISK"
        light.data.size = size
        light.data.color = color
        light.rotation_euler = (Vector((0, 0, .95))-light.location).to_track_quat("-Z", "Y").to_euler()
        move(light)
    scene.world = bpy.data.worlds.new("Review world")
    scene.world.use_nodes = True
    scene.world.node_tree.nodes["Background"].inputs[0].default_value = (.20, .24, .30, 1)
    scene.world.node_tree.nodes["Background"].inputs[1].default_value = .36
    return stage


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.context.preferences.filepaths.save_version = 0
    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.render.fps = FPS
    scene.render.engine = "BLENDER_EEVEE_NEXT"
    scene.render.resolution_x = 600
    scene.render.resolution_y = 600
    scene.eevee.taa_render_samples = 18
    obj = import_model()
    rig, mapping = create_armature()
    coords = bind_weights(obj, rig)
    src, imported = donor_armature()
    actions = bake(obj, rig, mapping, coords, src)
    for disposable in imported:
        bpy.data.objects.remove(disposable, do_unlink=True)
    for action in list(bpy.data.actions):
        if action not in list(actions.values()):
            bpy.data.actions.remove(action)

    OUTPUT.mkdir(parents=True, exist_ok=True)
    lights_and_camera(scene)
    scene.frame_start = 0
    scene.frame_end = round(actions["Idle"].frame_range[1])
    scene.frame_set(10)
    active(rig)
    obj.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(OUTPUT / "village-character.glb"), use_selection=True,
                              export_animation_mode="ACTIONS", export_skins=True, export_force_sampling=True,
                              export_def_bones=False, export_optimize_animation_size=True)
    active(rig)
    for area in bpy.context.screen.areas:
        if area.type == "VIEW_3D":
            area.spaces.active.region_3d.view_distance = 3.5
            area.spaces.active.region_3d.view_location = (0, 0, .9)
            area.spaces.active.region_3d.view_rotation = scene.camera.rotation_euler.to_quaternion()
            area.spaces.active.shading.color_type = "TEXTURE"
    bpy.ops.wm.save_as_mainfile(filepath=str(OUTPUT / "village-character.blend"), compress=True)
    print("MESH", len(obj.data.vertices), len(obj.data.polygons), "BONES", len(rig.pose.bones), flush=True)


if __name__ == "__main__":
    main()

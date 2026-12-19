"""Author the Hearth brick modules on Building Core's metre contract.

Run in background Blender. The saved source lays out the separate meshes for editing.
The GLB bakes their own local axes and contains no building assembly.
"""
import json
import math
from pathlib import Path

import bpy

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'core/src/main/resources/brick-collection'
SOURCE = ROOT / 'game/assets/source/brick-collection'
STANDARD = json.loads((ROOT / 'core/src/main/resources/building-core/standard.json').read_text())
STOREY = STANDARD['storeyMm']/1000
CLEAR = STOREY - STANDARD['slabMm']/1000
HALF = 1.5
WALL = STANDARD['outerMm']/2000
WINDOW_BOTTOM, WINDOW_TOP = .78, 2.57
DOOR_HEAD = STANDARD['doorHeightMm']/1000
PANORAMA_BOTTOM, PANORAMA_TOP = .26, 2.46
OPEN = STANDARD['tickMm']*STANDARD['doorWidthTicks']/2000


def linear(hexcolor):
    values = [int(hexcolor[i:i+2],16)/255 for i in (0,2,4)]
    return tuple(s/12.92 if s < .04045 else ((s+.055)/1.055)**2.4 for s in values)


def material(name, color='ffffff', rough=.78, metallic=0, alpha=1):
    m = bpy.data.materials.new(name)
    m.diffuse_color = (*linear(color), alpha)
    m.use_nodes = True
    pbr = m.node_tree.nodes.get('Principled BSDF')
    pbr.inputs['Base Color'].default_value = m.diffuse_color
    pbr.inputs['Roughness'].default_value = rough
    pbr.inputs['Metallic'].default_value = metallic
    pbr.inputs['Alpha'].default_value = alpha
    return m


bpy.ops.wm.read_factory_settings(use_empty=True)
MATERIALS = {
    'Brick': material('Brick', rough=.87),
    'Stone': material('Stone', rough=.78),
    'Mortar': material('Mortar','9d775a',.91),
    'Plaster': material('Plaster', rough=.92),
    'Wood': material('Wood', rough=.69),
    'Metal': material('Metal','846037',.47,.38),
    'Glass': material('Glass','a6c4bd',.25,0,.39),
    'Roof': material('Roof', rough=.72),
}
CPALETTE = {
    'Brick': list(map(linear,['bd694b','b35c43','b96043','c77351','ad563e','bd6746','c16d49','ba6345'])),
    'Stone': list(map(linear,['dec095','e3c39b','d7b184','dabb91','e5c9a1'])),
    'FoundationStone': list(map(linear,['a39887','a99e8d','968a7e','b0a393','9c8b7b'])),
    'Wood': list(map(linear,['8c502c','9f6137','ad7043','9a592f','ac673c','955c36'])),
    'Plaster': list(map(linear,['e7ceb0','ead5b9','ede0c5'])),
    'Roof': list(map(linear,['435c56','4a6259','496059','42564f','50675e','435853'])),
}


class Mesh:
    def __init__(self):
        self.vertices, self.faces, self.styles, self.colors = [], [], [], []

    def surface(self, points, slot, color=(1,1,1), shading=1):
        first = len(self.vertices)
        self.vertices.extend(points)
        self.faces.append(tuple(range(first, first+len(points))))
        self.styles.append(slot)
        self.colors.append(tuple(c*shading for c in color))

    def solid(self, polygon, near, far, slot, color=(1,1,1), lining=None):
        front = [(x,near,z) for x,z in polygon]
        back = [(x,far,z) for x,z in polygon]
        self.surface(front,slot,color)
        back_slot, back_color = lining or (slot,color)
        self.surface(back[::-1],back_slot,back_color)
        for i in range(len(polygon)):
            j=(i+1)%len(polygon)
            self.surface([front[j],front[i],back[i],back[j]],back_slot,back_color,.93)

    def cut_block(self, rect, near, far, depth, bevel, slot, color, omit_rear=False,
                  square_left=False, square_right=False):
        x,z,X,Z = rect
        radius=min(bevel,(X-x)*.18,(Z-z)*.18)
        if radius<=1e-5:
            return
        # The silhouette ring and inset crown make the masonry read by highlight and shadow.
        outer = [(X,z),(X,Z)] if square_right else [
            (X-radius,z),(X,z+radius),(X,Z-radius),(X-radius,Z)]
        outer += [(x,Z),(x,z)] if square_left else [
            (x+radius,Z),(x,Z-radius),(x,z+radius),(x+radius,z)]
        inset = radius*.65
        left=x if square_left else x+inset
        right=X if square_right else X-inset
        inner = [(min(max(h,left),right),min(max(v,z+inset),Z-inset)) for h,v in outer]
        front = [(h,near,v) for h,v in inner]
        shoulder = [(h,near+depth,v) for h,v in outer]
        back = [(h,far,v) for h,v in outer]
        self.surface(front,slot,color)
        for i in range(len(outer)):
            j=(i+1)%len(outer)
            if square_left and outer[i][0]==x and outer[j][0]==x or square_right and outer[i][0]==X and outer[j][0]==X:
                continue
            self.surface([front[j],front[i],shoulder[i],shoulder[j]],slot,color,
                         .92 if outer[i][1]+outer[j][1]<z+Z else 1.02)
            if far>near+depth+.0001:
                self.surface([shoulder[j],shoulder[i],back[i],back[j]],slot,color,.87)
        if not omit_rear:
            self.surface(back[::-1],slot,color,.92)

    def transform(self, f, start=0):
        self.vertices[start:] = [f(*point) for point in self.vertices[start:]]

    def create(self, name):
        data = bpy.data.meshes.new(name)
        data.from_pydata(self.vertices,[],self.faces)
        data.update()
        material_ids = {name:i for i,name in enumerate(dict.fromkeys(self.styles))}
        for slot in material_ids:
            data.materials.append(MATERIALS[slot])
        colors = data.color_attributes.new(name='finish',type='FLOAT_COLOR',domain='CORNER')
        for face,style,tone in zip(data.polygons,self.styles,self.colors):
            face.material_index=material_ids[style]
            for loop in face.loop_indices:
                colors.data[loop].color=(*tone,1)
        data.color_attributes.active_color=colors
        obj = bpy.data.objects.new(name, data)
        bpy.context.scene.collection.objects.link(obj)
        return obj


def color(name, index=0):
    palette=CPALETTE[name]
    return palette[index%len(palette)]


def band(mesh, rect, near, far, slot, tone, bevel=.018):
    mesh.cut_block(rect,near,far,min(bevel,(far-near)*.75),bevel,slot,tone)


def wall_fields(width, height, aperture):
    half=width/2
    if aperture is None:
        return [(-half,0,half,height)]
    sill,head,opening=aperture
    out=[(-half,0,-opening,height),(opening,0,half,height),(-opening,head,opening,height)]
    if sill>0:
        out.append((-opening,0,opening,sill))
    return out


def masonry(mesh, fields, facing=WALL, anchor=0):
    pitch_x,pitch_z=.30,.15
    for x,z,X,Z in fields:
        mesh.solid([(x,z),(X,z),(X,Z),(x,Z)],-facing+.021,facing,'Mortar',
                   lining=('Plaster',color('Plaster',0)))
        for row in range(math.floor((z+1e-6)/pitch_z),math.ceil((Z-1e-6)/pitch_z)):
            phase=(row%2)*pitch_x*.5-anchor
            z0,z1=row*pitch_z,(row+1)*pitch_z
            for column in range(math.floor((x-phase)/pitch_x),math.ceil((X-phase)/pitch_x)):
                a,b=column*pitch_x+phase,(column+1)*pitch_x+phase
                # Continue the bond through 1.5 m and 3 m seams, including sliced half-bricks.
                u,v,h,H=max(x,a+.006),min(X,b-.006),max(z,z0+.005),min(Z,z1-.005)
                if v-u<.022 or H-h<.019:
                    continue
                key=column%5
                tone=(row*5+key*3+row*key)%8
                variation=((row*19+key*11)%7)*.0015
                joint_left=abs(u+anchor)<1e-6 and u>a+.006
                joint_right=abs(v-anchor)<1e-6 and v<b-.006
                mesh.cut_block((u,h,v,H),-facing-variation,-facing+.025,.020,.013,
                               'Brick',color('Brick',tone),True,joint_left,joint_right)


def stone_casing(mesh, sill, head, opening):
    seat_clearance=.003
    if sill>0:
        band(mesh,(-opening-.146,sill-.125,opening+.146,sill-seat_clearance),-.246,-.05,'Stone',color('Stone',1),.027)
        band(mesh,(-opening-.066,sill-.166,opening+.066,sill-.125),-.193,-.06,'Stone',color('Stone',2),.016)
    for i,sign in enumerate((-1,1)):
        x,X=(opening+seat_clearance,opening+.125) if sign>0 else (-opening-.125,-opening-seat_clearance)
        segments=4 if sill==0 or opening>.75 else 3
        for j in range(segments):
            bottom=sill+(head-sill)*j/segments+.003
            top=sill+(head-sill)*(j+1)/segments-.003
            band(mesh,(x,bottom,X,top),-.204,-.105,'Stone',color('Stone',j+i),.019)
    count=9 if opening>.75 else 5
    block=(2*opening+.25)/count
    for j in range(count):
        x=-opening-.125+j*block
        rise=.04*(1-abs(2*j/(count-1)-1))
        band(mesh,(x+.004,head+seat_clearance,x+block-.004,min(CLEAR-.008,head+.139+rise)),
             -.198,-.097,'Stone',color('Stone',j+1),.021)


def wall_panel(name,width,height,aperture=None):
    mesh=Mesh()
    masonry(mesh,wall_fields(width,height,aperture),anchor=width/2)
    # Profiled baseboard faces the room and remains clear of passage.
    for a,z,b,h in wall_fields(width,height,aperture):
        if z!=0:
            continue
        band(mesh,(a,.012,b,.135),WALL+.001,WALL+.032,'Wood',color('Wood',2),.010)
    if aperture:
        sill,head,opening=aperture
        stone_casing(mesh,sill,head,opening)
    return mesh.create(name)


def juncture():
    mesh=Mesh()
    for i in range(11):
        z=i*.25+.008
        # Larger staggered quoins turn the two outside faces at one shared grid node.
        lengths=(.44,.37) if i%2==0 else (.37,.44)
        for side,length in enumerate(lengths):
            first=len(mesh.vertices)
            band(mesh,(-length*.48,z,length*.52,z+.231),-.225,-.116,'Stone',color('Stone',i+side),.024)
            if side:
                mesh.transform(lambda x,y,z:(y,-x,z),first)
    return mesh.create('hearth-corner')


def window_frame(name,width=1,height=WINDOW_TOP-WINDOW_BOTTOM):
    mesh=Mesh()
    # Keep one surface per face: the rails butt into the stiles, and the panes
    # fill the individual bays behind the timber instead of crossing the dividers.
    edge=width/2-.003
    stile=.082
    left,right=-edge+stile,edge-stile
    bottom,top=.003,height-.003
    for j,(x,X) in enumerate(((-edge,left),(right,edge))):
        band(mesh,(x,bottom,X,top),-.084,.056,'Wood',color('Wood',j+1),.010)
    rail=.080
    yy= [(bottom,bottom+rail),
         (height*.365-.026,height*.365+.026),
         (height*.700-.026,height*.700+.026),
         (top-rail,top)]
    for j,(z,Z) in enumerate(yy):
        band(mesh,(left,z,right,Z),-.084,.056,'Wood',color('Wood',j+2),.010)
    verticals=[(x-.026,x+.026) for x in ((-width/6,width/6) if width>1.5 else (0,))]
    x_edges=[(left,left),*verticals,(right,right)]
    for (_,z),(Z,_) in zip(yy,yy[1:]):
        for x,X in verticals:
            band(mesh,(x,z,X,Z),-.065,.040,'Wood',color('Wood',2),.008)
        for (_,x),(X,_) in zip(x_edges,x_edges[1:]):
            mesh.surface([(x,0,z),(X,0,z),(X,0,Z),(x,0,Z)],'Glass')
    return mesh.create(name)


def door_leaf():
    mesh=Mesh()
    width=.968
    # Swing origin is the hinge axis on the left jamb.
    band(mesh,(0,.018,width,DOOR_HEAD-.018),-.019,.019,'Wood',color('Wood',0),.016)
    for side in (-1,1):
        start=len(mesh.vertices)
        for a,b in ((.022,.155),(.812,.948)):
            band(mesh,(a,.042,b,2.053),-.036,-.018,'Wood',color('Wood',2),.018)
        for z,h in ((.05,.20),(.85,1.015),(1.884,2.04)):
            band(mesh,(.147,z,.826,h),-.035,-.017,'Wood',color('Wood',3),.015)
        for j in range(4):
            a=.159+j*.164
            for z,h in ((.211,.84),(1.027,1.867)):
                band(mesh,(a,z,a+.153,h),-.026,-.018,'Wood',color('Wood',j+3),.010)
        band(mesh,(.823,.83,.917,1.125),-.047,-.034,'Metal',(1,1,1),.022)
        mesh.solid([(x*.043+.867,z*.043+1.018) for x,z in
                    [(math.cos(i*math.tau/10),math.sin(i*math.tau/10)) for i in range(10)]],
                   -.097,-.039,'Metal')
        if side>0:
            mesh.transform(lambda x,y,z:(x,-y,z),start)
            for i,face in enumerate(mesh.faces):
                if face[0]>=start:
                    mesh.faces[i]=face[::-1]
    return mesh.create('hearth-door')


def deck_mesh(name, plinth=False):
    mesh=Mesh()
    for j in range(8):
        x=j/8-.5+.0015
        a=len(mesh.vertices)
        band(mesh,(x,-.5+.001,x+.122,.499),-.005,.073,'Wood',color('Wood',j+1),.005)
        mesh.transform(lambda x,y,z:(x,z,-y),a)
    # Deep perimeter beams and underside joists read clearly when looking up from a room.
    for j in range(4):
        z=-.475+j*.315
        a=len(mesh.vertices)
        band(mesh,(-.5,-.102,.5,.006),z,z+.055,'Wood',color('Wood',j+3),.007)
        mesh.transform(lambda x,y,z:(x,y,z-.139),a)
    base=-.248 if plinth else -.123
    mesh.solid([(-.5,base),(.5,base),(.5,-.077),(-.5,-.077)],-.5,.5,
               'Stone' if plinth else 'Wood',color('FoundationStone',0) if plinth else color('Wood',0))
    if not plinth:
        for i in range(4):
            first=len(mesh.vertices)
            band(mesh,(-.5,-.244,.5,-.071),-.5,-.442,'Wood',color('Wood',i),.009)
            for k in range(i):
                mesh.transform(lambda x,y,z:(-y,x,z),first)
    if plinth:
        for i in range(4):
            for j in range(4):
                first=len(mesh.vertices)
                x=j*.25-.5+.003
                band(mesh,(x,-.246,x+.244,-.044),-.501,-.467,'Stone',color('FoundationStone',j+i),.022)
                mesh.transform(lambda x,y,z:(x*math.cos(i*math.pi/2)-y*math.sin(i*math.pi/2),
                                              x*math.sin(i*math.pi/2)+y*math.cos(i*math.pi/2),z),first)
    return mesh.create(name)


def footing():
    mesh=Mesh()
    mesh.solid([(-.5,-1),(.5,-1),(.5,0),(-.5,0)],-.5,.5,'Stone',color('FoundationStone',2))
    for i in range(4):
        for row in range(3):
            for j in range(4):
                first=len(mesh.vertices)
                a=-.5+j*.25+.004
                z=-1+row/3+.008
                band(mesh,(a,z,a+.242,z+.318),-.501,-.464,'Stone',color('FoundationStone',3*j+5*row+i),.021)
                for k in range(i):
                    mesh.transform(lambda x,y,z:(-y,x,z),first)
    return mesh.create('hearth-footing')


def gable_mesh(triangle):
    mesh=Mesh()
    if not triangle:
        # A 3 m strip is normalized only after authoring its masonry bond.
        masonry(mesh,[(-1.5,0,1.5,1.0)])
        mesh.transform(lambda x,y,z:(x/3,y,z))
        return mesh.create('hearth-gable-fill')
    # Clip each authored course against the rake, then place the decorative rake independently.
    mesh.solid([(-.5,0),(.5,0),(.5,1)],-WALL+.016,WALL,'Mortar')
    mesh.solid([(-.5,0),(.5,0),(.5,1)],WALL,WALL+.0005,'Plaster',color('Plaster',1))
    for i in range(7):
        z=i*.14+.006
        Z=min(.996,z+.125)
        for j in range(10):
            x=-.5 +(j+(i%2)*.5)*.10+.003
            X=min(x+.094,.5)
            if X<=x+.01 or X+.5<z+.025:
                continue
            x=max(x,z-.5+.007)
            high=min(Z,X+.5-.008)
            poly=[(x,z),(X,z),(X,high)]
            turn=high-.5+.008
            if turn>x:
                poly += [(turn,high),(x,x+.5-.008)]
            else:
                poly += [(x,high)]
            mesh.solid(poly,-WALL,-WALL+.029,'Brick',color('Brick',i*3+j))
    mesh.solid([(-.5,0),(.5,.925),(.5,1)],-.179,-.094,'Wood',color('Wood',2))
    return mesh.create('hearth-gable-rake')


def roof_tiles():
    mesh=Mesh()
    for j in range(4):
        for i in range(4):
            a=-.5+i*.25+.002
            b=-.50+j*.25
            X=a+.246
            Z=min(.5,b+.256)
            tone=color('Roof',i*3+j*5)
            # Five longitudinal lanes form the individual clay tile's crowned profile.
            xs=(a,a+.022,a+.104,X-.025,X)
            crown=(.141,.163,.183,.166,.142)
            for k in range(4):
                x,x1=xs[k:k+2]
                y=b+.005
                mesh.surface([(x,y,crown[k]+.020),(x1,y,crown[k+1]+.020),
                              (x1,Z,crown[k+1]),(x,Z,crown[k])],'Roof',tone)
                mesh.surface([(x1,y,crown[k+1]+.020),(x,y,crown[k]+.020),
                              (x,y,.121),(x1,y,.121)],'Roof',tone,.85)
    mesh.solid([(-.5,.092),(.5,.092),(.5,.138),(-.5,.138)],-.5,.5,'Roof',color('Roof',0))
    for j in range(5):
        a=-.5+j*.2
        mesh.solid([(a,.002),(a+.2,.002),(a+.2,.093),(a,.093)],-.5,.5,'Wood',color('Wood',j))
    return mesh.create('hearth-roof')


def ridge():
    mesh=Mesh()
    for i in range(4):
        a,b=i*.25-.498,(i+1)*.25-.502
        for n in range(8):
            u,v=n*math.pi/8,(n+1)*math.pi/8
            y0,z0=math.cos(u)*.195,.012+math.sin(u)*.119
            y1,z1=math.cos(v)*.195,.012+math.sin(v)*.119
            mesh.surface([(a,y1,z1),(b,y1,z1),(b,y0,z0),(a,y0,z0)],'Roof',color('Roof',i),1.02)
            mesh.surface([(a,0,.012),(a,y1,z1),(a,y0,z0)],'Roof',color('Roof',i),.86)
            mesh.surface([(b,0,.012),(b,y0,z0),(b,y1,z1)],'Roof',color('Roof',i),.87)
    return mesh.create('hearth-ridge')


def fascia():
    mesh=Mesh()
    for a,b,z,h in ((-.50,.50,-.148,.070),(-.5,.5,-.032,.048)):
        band(mesh,(a,z,b,h),-.051,.050,'Wood',color('Wood',1 if z<-.05 else 4),.012)
    for x in (-.43,-.14,.14,.42):
        band(mesh,(x-.021,-.177,x+.021,-.061),-.070,.054,'Wood',color('Wood',0),.009)
    return mesh.create('hearth-fascia')


def stringcourse():
    mesh=Mesh()
    for j in range(3):
        x=j/3-.5+.002
        band(mesh,(x,.018,x+.329,.196),-.084,.019,'Stone',color('Stone',j+1),.019)
        band(mesh,(x,.197,x+.329,.246),-.106,.020,'Stone',color('Stone',2),.010)
    return mesh.create('hearth-stringcourse')


def truss():
    mesh=Mesh()
    beam=color('Wood',2)
    mesh.solid([(-.50,.006),(.50,.006),(.50,.125),(-.50,.125)],-.095,.095,'Wood',beam)
    for sign in (-1,1):
        first=len(mesh.vertices)
        mesh.solid([(0,.864),(.499,.006),(.499,.163),(0,.998)],-.088,.084,'Wood',beam)
        mesh.solid([(.062,.238),(.320,.323),(.357,.397),(.067,.330)],-.064,.064,'Wood',color('Wood',1))
        if sign<0:
            mesh.transform(lambda x,y,z:(-x,-y,z),first)
    band(mesh,(-.025,.115,.025,.889),-.092,.089,'Wood',color('Wood',3),.015)
    return mesh.create('hearth-truss')


def export():
    objects=[
        wall_panel('hearth-wall',3,CLEAR),wall_panel('hearth-narrow_wall',HALF,CLEAR),
        wall_panel('hearth-half_wall',3,HALF),wall_panel('hearth-small_wall',HALF,HALF),
        wall_panel('hearth-window_wall',3,CLEAR,(WINDOW_BOTTOM,WINDOW_TOP,OPEN)),
        wall_panel('hearth-panorama_wall',3,CLEAR,(PANORAMA_BOTTOM,PANORAMA_TOP,1)),
        wall_panel('hearth-door_wall',3,CLEAR,(0,DOOR_HEAD,OPEN)),
        wall_panel('hearth-narrow_door_wall',HALF,CLEAR,(0,DOOR_HEAD,OPEN)),
        window_frame('hearth-window'),window_frame('hearth-panorama',2,2.2),door_leaf(),juncture(),deck_mesh('hearth-plinth',True),footing(),
        deck_mesh('hearth-deck'),roof_tiles(),ridge(),gable_mesh(True),gable_mesh(False),fascia(),
        stringcourse(),truss(),
    ]
    OUT.mkdir(parents=True,exist_ok=True)
    SOURCE.mkdir(parents=True,exist_ok=True)
    scene=bpy.context.scene
    scene.unit_settings.system='METRIC'
    for obj in objects:
        obj.select_set(True)
    bpy.ops.export_scene.gltf(filepath=str(OUT/'kit.glb'),export_format='GLB',use_selection=True,
                              export_materials='EXPORT',export_vertex_color='ACTIVE')
    stats={}
    for i,obj in enumerate(objects):
        data=obj.data
        data.calc_loop_triangles()
        coords=[[float(v.co[j]) for v in data.vertices] for j in range(3)]
        stats[obj.name]=dict(triangles=len(data.loop_triangles),
                             extentsBlender=[[round(f(values),5) for values in coords] for f in (min,max)],
                             materials=[m.name for m in data.materials])
        obj.location = ((i%5)*4, (i//5)*4, 0)
    (OUT/'models.json').write_text(json.dumps(stats,indent=2)+'\n')
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.wm.save_as_mainfile(filepath=str(SOURCE/'hearth-modules.blend'),compress=True)


if __name__=='__main__':
    export()

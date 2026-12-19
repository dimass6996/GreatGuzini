"""Connected cloth panels fitted to the approved body's rest-pose sections.

Coordinates are metres in Blender space. Ring grids share the same vertices at
the armholes and the trouser fork. Material seams follow those grids.
"""
from math import atan2, cos, pi, sin

import numpy as np
from mathutils import Vector

FABRIC, WHITE, RIB = range(3)
TURN=2*pi
TORSO_STEPS=64


def ring(g,points):
    start=len(g.points)
    g.points.extend(Vector(p) for p in points)
    return list(range(start,len(g.points)))


def stitch(g,a,b,material=FABRIC,band=()):
    for i,j in enumerate(a):
        following=(i+1)%len(a)
        g.add((j,a[following],b[following],b[i]),WHITE if i in band else material)


def torso_plane(width,front,back,z,angle,lift=0):
    c=cos(angle)
    x=width*sin(angle)
    y=(front+back)*.5-(back-front)*.5*c
    # The collar profile rises over the shoulders and falls gently at the front.
    return Vector((x,y,z+lift*(1-c)*.5))


def jacket_torso(kind):
    if kind=="jacket":
        lower=[(.486,.529,-.454,.490,0),(.495,.536,-.465,.500,0),
               (.516,.544,-.481,.510,0),(.536,.552,-.492,.518,0),(.559,.558,-.499,.526,0)]
    elif kind=="shirt":
        lower=[(.526,.478,-.440,.466,0),(.536,.490,-.450,.477,0),
               (.554,.510,-.472,.491,0),(.576,.534,-.485,.510,0),(.598,.543,-.490,.515,0)]
    else:
        lower=[(.505,.523,-.470,.510,0),(.511,.537,-.484,.523,0),
               (.530,.545,-.492,.531,0),(.561,.552,-.502,.535,0),(.598,.557,-.506,.534,0)]
    shoulder=[(.650,.567,-.515,.533,0),(.713,.565,-.515,.531,0),
              (.778,.545,-.501,.517,0),(.823,.528,-.483,.500,0),
              (.865,.514,-.466,.489,.004),(.912,.498,-.439,.473,.009),
              (.956,.476,-.405,.457,.014),(.999,.452,-.362,.435,.022),
              (1.037,.432,-.332,.420,.033),(1.058,.417,-.320,.413,.050)]
    if kind=="jacket":
        collar=[(1.075,.405,-.314,.404,.058),(1.085,.385,-.305,.387,.059)]
    else:
        collar=[(1.065,.400,-.312,.398,.050),(1.071,.383,-.302,.385,.049)]
    return lower+shoulder+collar


def hole_at(rows,first,last,left,right):
    return [*rows[first][left:right+1],
            *(rows[i][right] for i in range(first+1,last+1)),
            *reversed(rows[last][left:right]),
            *(rows[i][left] for i in range(last-1,first,-1))]


def ordered_angles(g,loop,cy,cz):
    return np.unwrap([atan2(g.points[i].y-cy,g.points[i].z-cz) for i in loop])


def start_ring(g,loop,cy,cz,target):
    # Rotate the same boundary indices. Its winding determines the direction of sewing.
    angles=ordered_angles(g,loop,cy,cz)
    reverse=angles[-1]<angles[0]
    distance=lambda a: abs((a-target+pi)%TURN-pi)
    start=min(range(len(loop)),key=lambda i: distance(angles[i]))
    if reverse:
        loop=list(reversed(loop))
        start=len(loop)-1-start
    return loop[start:]+loop[:start]


def striped_angles(total,ry,rz,start,width=.017,gap=.010,tilt=0):
    """Sample a physical arc around three stripes before interpolating the regular section."""
    around=np.linspace(start,start+TURN,1025)
    perpendicular=np.stack((tilt*rz*np.cos(around),ry*np.sin(around),rz*np.cos(around)),axis=1)
    lengths=np.r_[0,np.cumsum(np.linalg.norm(np.diff(perpendicular,axis=0),axis=1))]
    total_length=lengths[-1]
    # The arc origin is the first white edge. The first six vertices place three
    # equal strips with two equal gaps. The rest of the ring is regular fabric.
    first=[0,width,width+gap,2*width+gap,2*width+2*gap,3*width+2*gap]
    onward=np.linspace(first[-1],total_length,total-5,endpoint=False)[1:]
    return np.interp([*first,*onward],lengths,around)


def arc_angles(g,loop,cy,cz):
    angles=ordered_angles(g,loop,cy,cz)
    stop=angles[0]+TURN
    linear=np.linspace(angles[0],stop,len(loop),endpoint=False)
    return .57*linear+.43*angles


def attach_sleeve(g,opening,sign,short):
    cy,cz=.078,.946
    # The top of the armhole and the first sleeve section are aligned before the bracing rings.
    start= -.70 if g.kind=="jacket" else -.45
    opening=start_ring(g,opening,cy,cz,start)
    angles=arc_angles(g,opening,cy,cz)
    if short:
        profiles=[
            (.551,.070,.946,.166,.146,.05),
            (.573,.069,.934,.164,.145,.10),
            (.590,.066,.920,.160,.140,.19),
            (.599,.064,.911,.158,.138,.26),
            (.614,.062,.901,.157,.137,.29),
            (.623,.062,.900,.151,.131,.28),
        ]
    else:
        profiles=[
            (.549,.075,.955,.166,.145,.06),
            (.576,.066,.943,.164,.148,.12),
            (.598,.062,.927,.163,.148,.18),
            (.616,.055,.908,.161,.147,.22),
            (.651,.052,.884,.153,.143,.27),
            (.684,.046,.855,.147,.135,.30),
            (.709,.036,.830,.141,.129,.33),
            (.726,.034,.816,.137,.127,.35),
            (.740,.033,.807,.145,.131,.37),
            (.750,.033,.801,.139,.124,.37),
        ]
    previous=opening
    striped=g.kind=="jacket"
    for row,(x,y,z,ry,rz,tilt) in enumerate(profiles):
        if striped:
            stripe_angles=striped_angles(len(opening),ry,rz,start,tilt=tilt)
            blend=.70 if row==0 else 1
            polar = angles*(1-blend)+stripe_angles*blend
        else:
            polar=angles
        points=[(sign*max(x+tilt*rz*cos(a),abs(g.points[previous[i]].x)+.003),
                 y+ry*sin(a),z+rz*cos(a)) for i,a in enumerate(polar)]
        current=ring(g,points)
        rib=row>=len(profiles)-2
        # The cuff itself is ribbing. White material stops on its first sewn edge.
        band=(0,2,4) if striped and 1<=row<len(profiles)-2 else ()
        stitch(g,previous,current,RIB if rib else FABRIC,band)
        previous=current
    return previous


def upper_pattern(g,short):
    holes=[(11,21),(43,53)]
    # Hole rows span from below the armpit to above the upper arm. Both sleeves
    # share the armhole vertices with the torso rather than crossing its surface.
    first,last=8,14
    rows=[]
    for z,width,front,back,lift in jacket_torso(g.kind):
        rows.append(ring(g,[torso_plane(width,front,back,z,a,lift)
                            for a in np.linspace(0,TURN,TORSO_STEPS,endpoint=False)]))
    for row,(a,b) in enumerate(zip(rows,rows[1:])):
        for j in range(TORSO_STEPS):
            if first<=row<last and any(l<=j<r for l,r in holes):
                continue
            k=(j+1)%TORSO_STEPS
            material=RIB if row<2 and g.kind!="shirt" or row>=len(rows)-3 else FABRIC
            g.add((a[j],a[k],b[k],b[j]),material)
    for (left,right),sign in zip(holes,(1,-1)):
        attach_sleeve(g,hole_at(rows,first,last,left,right),sign,short)


def lower_profiles(kind):
    if kind=="garden-shorts":
        return [(.236,.229,.165,-.127,.280),(.243,.228,.176,-.141,.288),
                (.268,.224,.183,-.151,.298),(.292,.219,.182,-.159,.304),
                (.319,.214,.185,-.172,.306),(.341,.211,.185,-.195,.318)]
    if kind=="slacks":
        return [(.178,.232,.149,-.139,.271),(.185,.232,.153,-.142,.278),
                (.204,.232,.155,-.147,.281),(.244,.229,.164,-.159,.289),
                (.278,.224,.172,-.164,.296),(.313,.218,.178,-.175,.305),
                (.341,.212,.184,-.197,.319)]
    return [(.173,.238,.143,-.126,.264),(.181,.238,.154,-.141,.276),
            (.202,.235,.159,-.146,.284),(.230,.230,.171,-.161,.292),
            (.268,.226,.173,-.171,.302),(.300,.219,.178,-.178,.307),
            (.321,.214,.185,-.185,.311),(.343,.210,.184,-.197,.321)]


def hip_angles(width,depth):
    arc=np.linspace(0,pi,1025)
    xy=np.stack((width*np.sin(arc),-depth*np.cos(arc)),axis=1)
    length=np.r_[0,np.cumsum(np.linalg.norm(np.diff(xy,axis=0),axis=1))]
    start=(length[-1]-.071)*.5
    strips=start+np.array((0,.017,.027,.044,.054,.071))
    samples=[*np.linspace(0,start,13,endpoint=False),*strips,
             *np.linspace(strips[-1],length[-1],15)[1:]]
    half=np.interp(samples,length,arc)
    return [*half[:-1],*(TURN-half[:0:-1])]


def pants(g):
    trunk=[(.361,.423,-.224,.335),(.388,.433,-.274,.375),
           (.417,.451,-.328,.404),(.449,.472,-.373,.429),(.477,.488,-.409,.453),
           (.500,.501,-.428,.470),(.521,.505,-.442,.480),(.548,.519,-.457,.490),
           (.555,.513,-.453,.487)]
    track=g.kind=="trousers"
    rings=[]
    for z,width,front,back in trunk:
        angles=hip_angles(width,(back-front)*.5) if track else np.linspace(0,TURN,64,endpoint=False)
        rings.append(ring(g,[torso_plane(width,front,back,z,a) for a in angles]))
    for j,(a,b) in enumerate(zip(rings,rings[1:])):
        waistband=j>=len(rings)-3
        stitch(g,a,b,RIB if waistband else FABRIC,(13,15,17,46,48,50) if track and not waistband else ())
    joint=rings[0]
    divide=ring(g,[(0,-.224+(.335+.224)*t,.361-.038*sin(t*pi)**.65)
                   for t in np.linspace(0,1,13)[1:-1]])
    for half,sign in ((joint[:33],1),([joint[0],*reversed(joint[32:])],-1)):
        bridge=half+list(reversed(divide))
        cy=.052
        angles=np.unwrap([atan2(g.points[i].y-cy,sign*g.points[i].x-.211) for i in bridge])
        # Start a few degrees toward the front of the outside seam.
        target=-.135
        if angles[-1]<angles[0]:
            bridge=list(reversed(bridge))
            angles=list(reversed(angles))
        near=bridge.index(half[13]) if track else min(range(len(bridge)),
                key=lambda i: abs((angles[i]-target+pi)%TURN-pi))
        bridge=bridge[near:]+bridge[:near]
        guide=np.unwrap([atan2(g.points[i].y-cy,sign*g.points[i].x-.211) for i in bridge])
        previous=bridge
        profiles=list(reversed(lower_profiles(g.kind)))
        for row,(z,x,rx,front,back) in enumerate(profiles):
            count=len(bridge)
            depth=(back-front)*.5
            if track:
                angles=striped_angles(count,depth,rx,target)
            else:
                angles=np.linspace(target,target+TURN,count,endpoint=False)
            if row==0:
                # The tightly spaced stripe edges stay at a fixed width. Blend
                # the rest of the leg section toward the fork from the waist.
                angles=angles.copy()
                start=6 if track else 0
                angles[start:]=.46*angles[start:]+.54*guide[start:]
            hip_width=.030 if row==0 else .015 if row==1 else 0
            points=[(sign*(x+rx*cos(a)+hip_width*max(0,cos(a))**4),
                     (back+front)*.5+depth*sin(a),z) for a in angles]
            current=ring(g,points)
            rib=(row>=len(profiles)-2 and g.kind!="slacks")
            stripe=(0,2,4) if track and not rib else ()
            stitch(g,previous,current,RIB if rib else FABRIC,stripe)
            previous=current


def create_pattern(garment,upper,short):
    garment.points=[]
    garment.faces=[]
    garment.materials=[]
    if upper:
        upper_pattern(garment,short)
    else:
        pants(garment)

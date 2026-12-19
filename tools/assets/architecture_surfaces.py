"""Generate neutral, tileable PBR maps. Color palettes are layered in the catalog."""
from pathlib import Path
import numpy as np
from PIL import Image

OUT=Path(__file__).resolve().parents[2]/"core/src/main/resources/countryside/architecture"
U,V=np.meshgrid(np.arange(512)/512,np.arange(256)/256)
TAU=np.pi*2

def save(name,array):
    if array.ndim==2:
        array=np.stack([array]*3,axis=-1)
    Image.fromarray(np.uint8(np.round(np.clip(array,0,1)*255))).save(OUT/(name+".png"),optimize=True)

def normal(name,value,strength):
    du=(np.roll(value,-1,1)-np.roll(value,1,1))*-.5*strength
    dv=(np.roll(value,-1,0)-np.roll(value,1,0))*-.5*strength
    n=np.stack((du,dv,np.ones_like(du)),axis=-1)
    save(name,.5+.5*n/np.linalg.norm(n,axis=-1,keepdims=True))

def wave(u,v,a,b):
    return np.sin(TAU*(u*a+v*b+.06*np.cos(TAU*(3*u-2*v))))

def architecture():
    base=.83+.040*wave(U,V,4,0)+.022*wave(U,V,11,7)
    base+=.014*wave(U,V,16,-14)+.008*wave(U,V,41,23)
    save("brick",base)
    normal("brick-normal",base,2.7)

    trowel=.86+.033*wave(U,V,3,2)+.016*wave(U,V,-5,9)+.012*wave(U,V,17,-11)
    save("concrete",trowel)
    normal("concrete-normal",trowel,2.4)

    # Tile tone varies slowly within each modeled lap.
    enamel=.90+.042*wave(U,V,5,4)+.021*wave(U,V,14,9)+.013*wave(U,V,23,-14)
    save("clay",enamel)
    normal("clay-normal",enamel,1.9)

    tracks=.91+.047*np.sin(TAU*6*U)+.018*wave(U,V,31,3)+.019*wave(U,V,8,-9)
    save("industrial-metal",tracks)
    save("industrial-roughness",np.stack((np.ones_like(U),.64+.07*wave(U,V,9,2),np.full_like(U,.64)),axis=-1))

    boards=.91+.039*wave(U,V,5,3)+.018*wave(U,V,21,5)
    grout=np.clip(np.minimum((V*6)%1,1-(V*6)%1)*22,0,1)
    butt=np.clip(np.abs((U+np.floor(V*6)*.347+.5)%1-.5)*122,0,1)
    save("porcelain-floor",boards-.23*(1-grout)-.18*(1-butt))
    normal("porcelain-normal",grout*.57+butt*.30,1.4)

if __name__=="__main__":
    OUT.mkdir(parents=True,exist_ok=True)
    architecture()

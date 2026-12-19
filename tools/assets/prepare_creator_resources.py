"""Pack the creator's bitmap display face and a skin-space iris mask from the approved GLB."""
from io import BytesIO
from pathlib import Path
import json
import struct
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "core/src/main/resources/character-creator"


def bitmap_font(name, path, size):
    font = ImageFont.truetype(path, size)
    atlas = Image.new("RGBA", (1024, 1024))
    draw = ImageDraw.Draw(atlas)
    chars = list(range(32, 127)) + [0x401] + list(range(0x410, 0x450)) + [0x451, 0x2013, 0x2212, 0x2026, 0xB7]
    ascent, descent = font.getmetrics()
    rows = [f'info face="{name}" size={size} bold=0 italic=0 unicode=1 padding=0,0,0,0 spacing=0,0',
            f'common lineHeight={ascent+descent} base={ascent} scaleW=1024 scaleH=1024 pages=1 packed=0',
            f'page id=0 file="{name}.png"', f'chars count={len(chars)}']
    for i, codepoint in enumerate(chars):
        glyph = chr(codepoint)
        box = font.getbbox(glyph, anchor="ls")
        px = (i % 16) * 64 + 2
        py = (i // 16) * 72 + 2
        draw.text((px-box[0], py-box[1]), glyph, font=font, anchor="ls", fill="white")
        width, height = box[2]-box[0], box[3]-box[1]
        rows.append(f"char id={codepoint} x={px} y={py} width={width} height={height} "
                    f"xoffset={box[0]} yoffset={ascent+box[1]} xadvance={round(font.getlength(glyph))} page=0 chnl=15")
    atlas.save(OUT/f"{name}.png", optimize=True)
    (OUT/f"{name}.fnt").write_text("\n".join(rows)+"\n")


def iris_mask():
    body=ROOT/"core/src/main/resources/character-lab/display-body.glb"
    raw=body.read_bytes()
    length=struct.unpack_from("<I",raw,12)[0]
    doc=json.loads(raw[20:20+length])
    data=raw[28+length:]

    def array(i,dim):
        a=doc["accessors"][i]
        view=doc["bufferViews"][a["bufferView"]]
        dtype=np.dtype({5126:"<f4",5123:"<u2",5125:"<u4"}[a["componentType"]])
        stride=dtype.itemsize
        return np.ndarray((a["count"],dim),dtype,data,view.get("byteOffset",0)+a.get("byteOffset",0),
                          (view.get("byteStride",dim*stride),stride))

    albedo=doc["materials"][0]["pbrMetallicRoughness"]["baseColorTexture"]["index"]
    view=doc["bufferViews"][doc["images"][doc["textures"][albedo]["source"]]["bufferView"]]
    image=Image.open(BytesIO(data[view["byteOffset"]:view["byteOffset"]+view["byteLength"]])).convert("RGB")
    texture=np.asarray(image).astype(float)
    height,width=texture.shape[:2]
    p=doc["meshes"][0]["primitives"][0]
    pos=array(p["attributes"]["POSITION"],3)
    uv=array(p["attributes"]["TEXCOORD_0"],2)*[width,height]
    mask=np.zeros((height,width),np.float32)
    for tri in array(p["indices"],1).reshape((-1,3)):
        geom=pos[tri]
        if (geom[:,1].min()>1.534 or geom[:,1].max()<1.420 or geom[:,2].max()<.209
                or np.abs(geom[:,0]).min()>.134):
            continue
        uv_tri=uv[tri]
        lo=np.maximum(0,np.floor(uv_tri.min(0))).astype(int)
        hi=np.minimum([width,height],np.ceil(uv_tri.max(0))).astype(int)
        if np.any(hi<=lo):
            continue
        u,v=np.meshgrid(np.arange(lo[0],hi[0])+.5,np.arange(lo[1],hi[1])+.5)
        ax,ay=uv_tri[1]-uv_tri[0]
        bx,by=uv_tri[2]-uv_tri[0]
        denom=ax*by-ay*bx
        if abs(denom)<1e-8:
            continue
        x,y=u-uv_tri[0,0],v-uv_tri[0,1]
        i=(x*by-y*bx)/denom
        j=(ax*y-ay*x)/denom
        p0=geom[0]+i[...,None]*(geom[1]-geom[0])+j[...,None]*(geom[2]-geom[0])
        distance=((np.abs(p0[...,0])-.075)/.042)**2+((p0[...,1]-1.476)/.045)**2
        rgb=texture[lo[1]:hi[1],lo[0]:hi[0]]
        pigments=np.clip((rgb[...,0]-rgb[...,2]-4)/28,0,1)*np.clip((140-rgb.mean(axis=-1))/50,0,1)
        shape=np.clip((1.05-distance)*5,0,1)
        valid=(i>=-.015)&(j>=-.015)&((i+j)<=1.015)&(p0[...,2]>.211)
        block=mask[lo[1]:hi[1],lo[0]:hi[0]]
        np.maximum(block,valid*shape*pigments,out=block)
    assert np.count_nonzero(mask)>200
    iris=Image.new("RGBA",(width,height),"white")
    iris.putalpha(Image.fromarray((mask*255).astype(np.uint8)))
    iris.save(OUT/"iris-mask.png",optimize=True)
    print("Tinted iris texels",np.count_nonzero(mask))


if __name__=="__main__":
    OUT.mkdir(exist_ok=True,parents=True)
    bitmap_font("title", "/usr/share/fonts/stix-fonts/STIXTwoText-SemiBold.otf", 48)
    bitmap_font("text", "/usr/share/fonts/abattis-cantarell-fonts/Cantarell-Regular.otf", 36)
    iris_mask()

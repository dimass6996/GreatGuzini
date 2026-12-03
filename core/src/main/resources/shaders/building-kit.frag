#ifdef GL_ES
precision highp float;
#endif
uniform sampler2D u_palette;
uniform sampler2D u_shadowmap;
uniform sampler2D u_image;
uniform sampler2D u_roomMap;
uniform int u_roomEnabled;
uniform vec4 u_roomBounds;
uniform float u_roomSlice;
uniform float u_artScale;
uniform float u_paletteWidth;
uniform float u_shadowPixel;
uniform vec3 u_sun;
uniform vec3 u_eye;
uniform int u_glass;
uniform int u_ground;
uniform int u_layerCount;
uniform vec4 u_zone[8];
uniform vec4 u_basis[8];
uniform vec4 u_ink[8];
uniform float u_repeat[8];

varying vec3 v_point;
varying vec3 v_normal;
varying vec2 v_style;
varying vec4 v_shadow;

float rand(vec2 p) {
    return fract(sin(dot(mod(p, 200.), vec2(12.9898, 78.233))) * 43758.5453);
}

float inside(float coord, float inset, float aa) {
    return smoothstep(inset-aa,inset+aa,coord) * (1.-smoothstep(1.-inset-aa,1.-inset+aa,coord));
}

float physicalPattern(float kind, vec3 point, vec3 n) {
    if (kind < .5) return 1.;
    bool artistic=u_artScale>0.;
    float size=artistic?u_artScale:1.;
    bool horizontal = abs(n.y) > .53;
    vec2 uv = horizontal ? point.xz : vec2(abs(n.z) > .65 ? point.x : point.z,point.y);
    // Fade metric joints before they become subpixel. Broad color changes stay visible.
    vec2 detail = abs(dFdx(uv)) + abs(dFdy(uv));
    if (kind < 1.5 || (kind > 4.5 && kind < 5.5)) {
        bool siding = kind < 1.5;
        float rate = (siding ? 5.55 : 5.4)/size;
        float row = (siding ? uv.y : uv.x)*rate;
        float line = inside(fract(row), .027, min(.25,max(.009,rate*(siding ? detail.y : detail.x))));
        float fade = 1.-smoothstep(.035,.13,siding ? detail.y : detail.x);
        float grain=rand(vec2(floor(row),0.));
        if (artistic) return .98 + .052*(grain-.5) - .13*(1.-line)*fade;
        return .97 + .08*grain - .21*(1.-line)*fade;
    }
    if (kind < 3.5 || kind > 5.5) {
        vec2 scale = kind < 2.5 ? vec2(2.98,7.85) : kind < 3.5 ? vec2(1.38,3.8) :
                     kind < 6.5 ? vec2(3.12,2.7) : vec2(1.8,1.8);
        if (artistic) scale/=vec2(size,size*1.10);
        vec2 p = uv * scale;
        p.x += .5*mod(floor(p.y),2.);
        vec2 cell = fract(p);
        vec2 aa = clamp(detail*scale,vec2(.004),vec2(.30));
        float tile = inside(cell.x,.035,aa.x)*inside(cell.y,.043,aa.y);
        float fill = artistic ? .93+.12*rand(floor(p)) : .88+.23*rand(floor(p));
        float joint = kind < 2.5 ? (artistic?1.13:1.26) : (artistic?.78:.70);
        float fade = 1.-smoothstep(.09,.24,max(aa.x,aa.y));
        return mix(fill,mix(joint,fill,tile),fade);
    }
    float p = uv.x * 2.6 / (artistic?1.23:1.);
    float seam = inside(fract(p),.034,min(.23,max(.01,detail.x*2.6)));
    return .82+.21*seam+.04*rand(vec2(floor(p),3.));
}

float shadow(vec3 n) {
    vec3 uv = v_shadow.xyz/v_shadow.w*.5 + .5;
    if (uv.x < .002 || uv.x > .998 || uv.y < .002 || uv.y > .998 || uv.z > 1.) return 1.;
    float depth = uv.z - (.00085+.0012*(1.-max(0.,dot(n,u_sun))));
    float visible = 0.;
    for (int y=-1; y<=1; y++) {
        for (int x=-1; x<=1; x++) {
            vec3 packedDepth = texture2D(u_shadowmap,uv.xy+vec2(float(x),float(y))*u_shadowPixel).rgb;
            float stored = dot(packedDepth,vec3(1.,1./255.,1./65025.));
            visible += step(depth,stored);
        }
    }
    return visible/9.;
}

vec3 facade(vec3 base, vec3 n) {
    if (v_style.y < .5 || v_style.y > 1.5) return base;
    for (int i=0; i<8; i++) {
        if (i>=u_layerCount) break;
        vec4 b=u_basis[i];
        float side = b.z;
        vec3 outward = side < .5 ? vec3(0.,0.,-1.) : side < 1.5 ? vec3(1.,0.,0.) :
                       side < 2.5 ? vec3(0.,0.,1.) : vec3(-1.,0.,0.);
        float plane = abs(outward.x)*v_point.x+abs(outward.z)*v_point.z;
        if (abs(plane-b.w)>.012 || dot(n,outward)<.8) continue;
        vec2 axis = vec2(v_point.x*(-outward.z)+v_point.z*outward.x,v_point.y);
        vec4 zone=u_zone[i];
        vec2 d = axis-zone.xy;
        vec2 xy=mat2(b.x,-b.y,b.y,b.x)*d/zone.zw+.5;
        if (min(xy.x,xy.y)<0. || max(xy.x,xy.y)>1.) continue;
        vec3 ink=u_ink[i].rgb;
        float mode=u_ink[i].a;
        float coverage=1.;
        if (mode<.5) {
            float band=fract(xy.y*u_repeat[i]);
            coverage=inside(band,.17,clamp(fwidth(xy.y*u_repeat[i]),.007,.14));
        } else if (mode>2.5) {
            vec4 image=texture2D(u_image,vec2(xy.x,1.-xy.y));
            ink*=image.rgb;
            coverage=image.a;
        } else if (mode>1.5) {
            coverage=1.-smoothstep(.46,.51,length(xy-.5));
        }
        base=mix(base,ink,coverage);
    }
    return base;
}

void main() {
    vec3 n=normalize(v_normal);
    if (!gl_FrontFacing) n=-n;
    vec4 material = texture2D(u_palette,vec2((v_style.x+.5)/u_paletteWidth,.5));
    float materialKind=floor(material.a*255.+.5);
    float detail=physicalPattern(materialKind,v_point,n);
    vec3 base=facade(material.rgb*detail,n);
    float sun=max(dot(n,u_sun),0.);
    float shade=shadow(n);
    vec3 diffuse = vec3(.55,.58,.61)+vec3(.49,.43,.32)*sun*mix(.19,1.,shade);
    diffuse += .10*max(n.y,0.);
    if (v_style.y>1.5 && u_ground==0) {
        diffuse+=vec3(.18,.151,.111)*(.81+.19*max(0.,-n.y));
        diffuse+=vec3(.07,.053,.033)*exp(-abs(v_point.y-1.6)*.52);
    }
    if (u_roomEnabled!=0 && u_ground==0 && v_style.y>1.5) {
        vec2 st=(v_point.xz-u_roomBounds.xy)/u_roomBounds.zw;
        if (min(st.x,st.y)>.001 && max(st.x,st.y)<.999) {
            float floorIndex=clamp(floor((v_point.y+.035)/3.),0.,u_roomSlice-1.);
            vec3 room=texture2D(u_roomMap,vec2(st.x,(floorIndex+st.y)/u_roomSlice)).rgb;
            float sheltered=smoothstep(.15,.80,room.b);
            float atFoot=1.-smoothstep(.15,1.8,mod(max(0.,v_point.y),3.));

            float ao=room.r*(.19+.26*atFoot);
            float towardRoom=.77+.23*max(n.y,0.);
            vec3 bounce=(vec3(.12,.15,.19)*room.g+vec3(.17,.115,.058)*room.g*room.g)*towardRoom;
            diffuse=mix(diffuse,diffuse*(1.-ao)-vec3(.065,.060,.052)+bounce,sheltered);
        }
    }
    if (u_ground!=0) {
        float flecks = sin(v_point.x*.32+sin(v_point.z*.47))*sin(v_point.z*.62) +
                       .32*sin(v_point.x*3.1)*cos(v_point.z*2.8);
        if (materialKind<.5) base *= 1.+.065*flecks;
        vec2 off = v_point.xz-vec2(7.,4.);
        base=mix(base,vec3(.64,.69,.52),smoothstep(25.,57.,length(off))*.34);
    }
    vec3 color=base*diffuse;
    float alpha=1.;
    if (u_glass!=0) {
        vec3 view = normalize(u_eye-v_point);
        float grazing=pow(1.-clamp(abs(dot(n,view)),0.,1.),2.);
        float reflection=pow(max(0.,dot(reflect(-view,n),u_sun)),9.);
        color=mix(material.rgb*.62,vec3(.73,.86,.89),.24+.61*grazing);
        color+=.20*reflection+ .075*smoothstep(-.55,.55,sin(v_point.y*2.8+v_point.x*.16));
        alpha=.35+.44*grazing;
    }
    gl_FragColor=vec4(clamp(color,0.,1.),alpha);
}

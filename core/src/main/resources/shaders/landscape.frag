#ifdef GL_ES
#extension GL_OES_standard_derivatives : enable
precision highp float;
#endif
uniform sampler2D u_grass;
uniform sampler2D u_soil;
uniform sampler2D u_stone;
uniform sampler2D u_shadow;
uniform vec3 u_eye;
uniform vec3 u_sun;
uniform vec3 u_lightColor;
uniform float u_shadowPixel;
uniform float u_atmosphere;
varying vec3 v_world;
varying vec3 v_normal;
varying vec3 v_tint;
varying vec2 v_weights;
varying vec4 v_shadow;

float shadowAt(vec3 uv) {
    vec4 encodedDepth = texture2D(u_shadow, uv.xy);
    return step(uv.z - .0011, dot(encodedDepth, vec4(1., .00392157, .0000153787, .0000000603)));
}

float daylight() {
    vec3 uv = v_shadow.xyz / v_shadow.w * .5 + .5;
    float margin = min(min(uv.x, uv.y), min(1. - uv.x, 1. - uv.y));
    if (margin <= .003 || uv.z < 0. || uv.z > 1.) return 1.;
    vec2 d = vec2(u_shadowPixel * .8, 0.);
    float detail = (shadowAt(uv + vec3(d.xy, 0.)) + shadowAt(uv - vec3(d.xy, 0.))
                  + shadowAt(uv + vec3(d.yx, 0.)) + shadowAt(uv - vec3(d.yx, 0.))) * .25;
    return mix(1., detail, smoothstep(.003, .075, margin));
}

vec3 surfaceNormal(vec3 nominal, float relief) {
    vec3 dx = dFdx(v_world), dz = dFdy(v_world);
    vec3 a = cross(dz, nominal), b = cross(nominal, dx);
    float area = dot(dx, a);
    vec3 gradient = dFdx(relief) * a + dFdy(relief) * b;
    return normalize(max(abs(area), .0000002) * nominal - sign(area) * gradient);
}

void main() {
    vec3 normal = normalize(v_normal);
    float distanceToEye = length(v_world - u_eye);
    float fine = 1. - smoothstep(25., 175., distanceToEye);
    float large = 1. - smoothstep(110., 610., distanceToEye);
    vec2 landUV = v_world.xz / 11.6 + v_world.zx / vec2(87., -87.);
    vec4 grasses = texture2D(u_grass, landUV);
    vec4 loam = texture2D(u_soil, v_world.xz / 9.2);
    vec3 p = vec3(v_world.x, v_world.y + .063 * v_world.x - .047 * v_world.z, v_world.z);
    vec3 weights = pow(abs(normal), vec3(5.));
    weights /= max(.001, weights.x + weights.y + weights.z);
    vec4 rock = texture2D(u_stone, p.xz / vec2(31., 26.)) * weights.y
        + texture2D(u_stone, p.xy / vec2(34., 23.)) * weights.z
        + texture2D(u_stone, p.zy / vec2(28., 24.)) * weights.x;
    float breakUp = .15 * (grasses.a - .45) + .13 * (rock.a - .52);
    float stone = clamp(v_weights.x + breakUp * sin(3.14159 * v_weights.x), 0., 1.);
    float soil = min(1. - stone, clamp(v_weights.y, 0., 1.));
    float grass = 1. - stone - soil;
    vec3 tone = 1. + ((grasses.rgb - .70) * grass + (loam.rgb - .70) * soil) * fine / .70
        + (rock.rgb - .70) * stone * large / .70;
    float relief = (grasses.a - .5) * grass * .12 * fine + (loam.a - .5) * soil * .085 * fine
        + (rock.a - .5) * stone * .72 * large;
    normal = surfaceNormal(normal, relief);
    float sun = max(0., dot(normal, u_sun)) * daylight();
    vec3 light = vec3(.43, .49, .55) + (sun * .70 + .13) * u_lightColor;
    vec3 linearColor = v_tint * tone * tone * light;
    vec3 color = pow(clamp(linearColor, 0., 1.), vec3(.454545));
    float haze = smoothstep(560., 3950., distanceToEye) * .66 * u_atmosphere;
    color = mix(color, vec3(.69, .77, .77), haze);
    gl_FragColor = vec4(color, 1.);
}

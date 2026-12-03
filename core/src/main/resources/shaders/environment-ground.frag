#ifdef GL_ES
precision highp float;
#endif
uniform sampler2D u_detail;
uniform sampler2D u_shadow;
uniform vec3 u_eye;
uniform vec3 u_sun;
uniform vec3 u_lightColor;
uniform float u_shadowPixel;
uniform float u_atmosphere;
uniform vec3 u_stone;
uniform vec3 u_gravel;
uniform vec3 u_litter;
uniform vec3 u_wet;
uniform vec3 u_sand;
uniform vec3 u_field;
varying vec3 v_world;
varying vec3 v_normal;
varying vec3 v_tint;
varying vec2 v_rockGravel;
varying vec2 v_litterWet;
varying vec2 v_sandField;
varying vec4 v_shadow;

float depthAt(vec2 where) {
    return dot(texture2D(u_shadow, where), vec4(1., .00392157, .0000153787, .0000000603));
}
float visibility(vec3 n) {
    vec3 uv = v_shadow.xyz / v_shadow.w * .5 + .5;
    float margin = min(min(uv.x, uv.y), min(1. - uv.x, 1. - uv.y));
    if (margin <= .005 || uv.z < 0. || uv.z > 1.) return 1.;
    vec2 d = vec2(u_shadowPixel * 1.6, u_shadowPixel * .65);
    float z = uv.z - mix(.00045, .0011, 1. - max(0., dot(n, u_sun)));
    float taps = .25 * (step(z, depthAt(uv.xy + d)) + step(z, depthAt(uv.xy - d))
                      + step(z, depthAt(uv.xy + vec2(d.y, -d.x))) + step(z, depthAt(uv.xy - vec2(d.y, -d.x))));
    return mix(1., taps, smoothstep(.005, .075, margin));
}

void main() {
    vec3 n = normalize(v_normal);
    float distanceToEye = length(v_world - u_eye);
    float grain = 1. - smoothstep(13., 100., distanceToEye);
    vec4 marks = texture2D(u_detail, v_world.xz / 5.7);
    float stone = clamp(v_rockGravel.x, 0., 1.);
    float gravel = clamp(v_rockGravel.y, 0., 1.);
    float litter = clamp(v_litterWet.x, 0., 1.);
    float wet = clamp(v_litterWet.y, 0., 1.);
    float sand = clamp(v_sandField.x, 0., 1.);
    float field = clamp(v_sandField.y, 0., 1.);
    vec3 base = v_tint * (1. + (marks.r - .48) * .26 * grain);
    base = mix(base, u_litter * (1. + (marks.g - .5) * .48 * grain), litter);
    base = mix(base, u_gravel * (1. + (marks.b - .5) * .39 * grain), gravel);
    base = mix(base, u_wet * (1. + (marks.a - .5) * .21 * grain), wet);
    base = mix(base, u_sand * (1. + (marks.a - .5) * .16 * grain), sand);
    float furrows = smoothstep(-.8, .70, cos((v_world.x * .89 + v_world.z * .45) * 2.85));
    base = mix(base, u_field * (1. + (.19 * furrows - .09) * grain), field);
    // Mineral pigment follows the face colour. Directional light is the large-scale detail.
    vec3 rock = mix(u_stone, v_tint * .57, .37);
    base = mix(base, rock, stone);
    float light = max(0., dot(n, u_sun)) * visibility(n);
    vec3 sky = mix(vec3(.33, .351, .40), vec3(.55, .565, .62), n.y * .5 + .5);
    vec3 rgb = pow(max(base * (sky + light * .84 * u_lightColor), vec3(0.)), vec3(.454545));
    float haze = smoothstep(220., 2050., distanceToEye) * .80 * u_atmosphere;
    gl_FragColor = vec4(mix(rgb, vec3(.68, .767, .81), haze), 1.);
}

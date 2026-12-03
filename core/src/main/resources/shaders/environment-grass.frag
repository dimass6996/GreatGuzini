#version 150
uniform sampler2D u_shadow;
uniform vec3 u_grass;
uniform vec3 u_sun;
in vec4 v_shadow;
in float v_tip;
in float v_tone;
in float v_wind;
in float v_seed;
out vec4 fragColor;

void main() {
    vec3 uv = v_shadow.xyz / v_shadow.w * .5 + .5;
    float margin = min(min(uv.x, uv.y), min(1. - uv.x, 1. - uv.y));
    float sun = 1.;
    if (margin > .005 && uv.z > 0. && uv.z < 1.) {
        vec4 depthSample = texture(u_shadow, uv.xy);
        float depth = dot(depthSample, vec4(1., .00392157, .0000153787, .0000000603));
        sun = mix(1., step(uv.z - .001, depth), smoothstep(.005, .08, margin));
    }
    float blade = smoothstep(0., .95, v_tip);
    float diffuse = (.75 + .25 * u_sun.y) * sun;
    vec3 lighting = vec3(.38, .44, .44) + vec3(.66, .59, .42) * diffuse;
    vec3 root = u_grass * .54;
    vec3 ends = u_grass * vec3(1.36, 1.19, .93);
    vec3 color = mix(root, ends, blade) * lighting * v_tone * (1. + blade * v_wind * .045);
    color = mix(color, vec3(.19,.084,.032) * lighting * v_tone, v_seed);
    fragColor = vec4(pow(color, vec3(.454545)), 1.0);
}

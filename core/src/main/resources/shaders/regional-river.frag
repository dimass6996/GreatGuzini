#ifdef GL_ES
#extension GL_OES_standard_derivatives : enable
precision highp float;
#endif
uniform vec3 u_eye;
uniform vec3 u_sun;
uniform float u_time;
uniform float u_atmosphere;
uniform int u_art;
uniform int u_wakeCount;
uniform vec3 u_wakes[12];
uniform sampler2D u_shadow;
uniform mat4 u_sunMatrix;
varying vec3 v_world;
varying vec2 v_flow;
varying vec2 v_water;
varying float v_wash;

void main() {
    float depth = v_water.x;
    float bay = 1. - step(0., v_water.y);
    float grade = max(0., v_water.y);
    float cascade = smoothstep(.34, 1.35, grade);
    float rough = smoothstep(.045, .28, grade);
    float downstream = v_flow.x - u_time * (1.85 + 2.45 * rough + 4.8 * cascade);
    vec2 p = v_world.xz;
    float distanceToEye = length(v_world - u_eye);
    float smallRipples = 1. - smoothstep(26., 225., distanceToEye);
    float broadRipples = 1. - smoothstep(150., 690., distanceToEye);
    float ripple = sin(p.x * .91 + p.y * 1.32 + .75 * sin(p.x * .81 - p.y * .37) + u_time * 1.7)
          + .52 * sin(p.x * 2.43 - p.y * 1.67 - u_time * 2.1);
    ripple *= smallRipples * (1. - cascade * .7);
    float braided = sin(downstream * .82 + v_flow.y * 13. + 2.6 * sin(v_flow.y * 19. - .19 * downstream));
    float spray = sin(downstream * .52 + v_flow.y * 41.
        + 1.6 * sin(v_world.y * .24 + downstream * .21 + v_flow.y * 27.));
    float broadFlow = sin(v_flow.y * 12. + .85 * sin(v_world.y * .13 + downstream * .31));
    float strands = smoothstep(-.43, .71, broadFlow + .43 * spray + .14 * braided);
    float streak = smoothstep(.35, 1.0, braided * .61 + spray * .40);
    vec3 surface = normalize(cross(dFdx(v_world), dFdy(v_world)));
    if (surface.y < 0.) surface = -surface;
    surface = normalize(surface + vec3(ripple * .065, 0., braided * .040 * broadRipples * (1. - bay)));
    vec3 eye = normalize(u_eye - v_world);
    float rim = pow(1. - max(0., dot(surface, eye)), 3.1);
    float sheen = pow(max(0., dot(reflect(-u_sun, surface), eye)), 45.);
    float deep = smoothstep(.25, 4.8, depth);
    vec3 color = mix(vec3(.40, .72, .66), vec3(.16, .43, .52), deep);
    color += ripple * vec3(.009, .019, .015);
    color = mix(color, vec3(.55, .74, .83), rim * .55);
    float shallowFoam = (1. - smoothstep(.3, 1.4, depth)) * smoothstep(.42, 1.0, braided)
        * (.17 + .53 * rough) * (1. - bay);
    float crossPool = sin(v_flow.y * 28. + sin(downstream * .76) * 1.35);
    float wash = v_wash * (.34 + .52 * smoothstep(-.13, .80, .64 * crossPool + .36 * braided));
    float foam = max(cascade * (.23 + .66 * strands), rough * streak * .42);
    color = mix(color, vec3(.89, .96, .94), min(.96, foam + shallowFoam + wash));
    color += sheen * .25;
    float haze = smoothstep(560., 3950., distanceToEye) * .64 * u_atmosphere;
    color = mix(color, vec3(.69, .77, .77), haze);
    float edge = abs(v_flow.y) + cascade * (.045 * crossPool + .024 * sin(downstream * 1.9));
    float shoreline = 1. - smoothstep(.87, 1.005, edge);
    float alpha = mix(.62, .99, deep) * (.80 + .20 * shoreline) * smoothstep(.02, .44, depth);
    alpha = mix(alpha, (.67 + .31 * strands) * shoreline, cascade);
    if (u_art == 1) {
        float slow = sin(p.x * .27 + p.y * .38 + .9 * sin(p.x * .18 - p.y * .29) - u_time * 1.07);
        float glints = smoothstep(.47, .96, slow * .49 + ripple * .43 + braided * .15);
        float lengthened = sin(downstream * .34 + v_flow.y * 19. + sin(p.x * .31 + p.y * .23) * 1.5);
        float softBands = smoothstep(-.86, .86, slow * .63 + braided * .22);
        float delta = smoothstep(.04, 2.45, depth);
        vec3 teal = mix(vec3(.26, .76, .64), vec3(.066, .40, .49), delta);
        teal += vec3(.035,.076,.073) * softBands * broadRipples;
        float angle = pow(1. - max(0., dot(surface, eye)), 2.16);
        vec3 sky = mix(vec3(.66,.80,.85), vec3(.36,.64,.78), smoothstep(.21,.69,abs(eye.y)));
        teal = mix(teal, sky, angle * .43 + .06);
        vec4 projected = u_sunMatrix * vec4(v_world, 1.);
        vec3 sm = projected.xyz / projected.w * .5 + .5;
        float visibility = 1.;
        if (min(sm.x, sm.y) > .005 && max(sm.x, sm.y) < .995 && sm.z > 0. && sm.z < 1.) {
            float received = dot(texture2D(u_shadow, sm.xy), vec4(1.,.00392157,.0000153787,.0000000603));
            visibility = mix(.70,1.,step(sm.z - .001, received));
        }
        teal *= vec3(visibility, visibility * .95 + .05, visibility * .86 + .14);
        float sparkle = glints * (sheen * .52 + .08 * angle) * smallRipples * visibility;
        teal += sparkle * vec3(1., .94, .72);
        float leadingEdge = (1. - smoothstep(.05, .34, depth)) * smoothstep(.48, .93, lengthened) * .27;
        float rings = 0.;
        for (int i = 0; i < 12; i++) {
            if (i >= u_wakeCount) break;
            vec3 stone = u_wakes[i];
            float d = length(p - stone.xy) / stone.z;
            float line = .5 + .5 * sin(d * 10.1 - u_time * 2.9);
            rings = max(rings, smoothstep(.37,.91,line) * smoothstep(.3,.72,d) * (1.-smoothstep(.76,2.1,d)));
        }
        float crests = smoothstep(.83, .985, lengthened) * smoothstep(.66, .91, slow)
            * smoothstep(.09,.55, depth) * smallRipples * .17;
        float whiteWater = max(max(leadingEdge, rings * .49), crests) * broadRipples;
        teal = mix(teal, vec3(.75,.91,.86), whiteWater);
        teal = mix(teal, color, max(cascade, wash) * .95);
        color = mix(teal, vec3(.68, .767, .81), haze);
        float edgeAlpha = smoothstep(.025,.43,depth);
        float transparency = mix(.28 + .24 * angle, .96, delta);
        alpha = mix(transparency * edgeAlpha, alpha, cascade);
    }
    gl_FragColor = vec4(color, alpha);
}

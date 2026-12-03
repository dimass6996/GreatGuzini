uniform float u_time;
uniform vec3 u_eye;
uniform vec3 u_sun;
varying vec3 v_world;
varying vec2 v_flow;
varying vec2 v_water;

void main() {
    float run = v_flow.x;
    float crossRiver = v_flow.y;
    float fall = smoothstep(0.25, 1.1, v_water.y);
    float speed = mix(1.5, 6.0, fall);
    float wave = sin(1.25 * (run - u_time * speed) + 10.0 * crossRiver
        + sin(15.0 * crossRiver + run * 0.28) * 1.8);
    float ripple = sin(run * 3.7 - u_time * speed * 2.0 + crossRiver * 29.0);
    float depth = smoothstep(0.1, 1.9, v_water.x);
    vec3 shallow = vec3(0.36, 0.74, 0.66);
    vec3 deep = vec3(0.075, 0.44, 0.55);
    vec3 water = mix(shallow, deep, depth);
    vec3 surface = normalize(vec3(wave * 0.065, 1.0, ripple * 0.05 + fall * 0.5));
    vec3 view = normalize(u_eye - v_world);
    float fresnel = pow(1.0 - max(0.0, dot(surface, view)), 3.0);
    vec3 reflectedSky = vec3(0.59, 0.80, 0.90);
    water = mix(water, reflectedSky, fresnel * 0.45);
    float specular = pow(max(0.0, dot(surface, normalize(u_sun + view))), 35.0);
    water += vec3(0.26, 0.22, 0.17) * specular;

    float flowLines = smoothstep(0.71, 0.99, wave * 0.78 + ripple * 0.22);
    float foam = fall * (0.25 + 0.55 * flowLines);
    float edge = smoothstep(0.74, 0.97, abs(crossRiver));
    foam = max(foam, edge * flowLines * 0.31);
    water += 0.047 * flowLines + 0.022 * wave;
    water = mix(water, vec3(0.88, 0.97, 0.96), foam);
    float distanceFog = clamp((distance(v_world, u_eye) - 65.0) / 400.0, 0.0, 0.60);
    water = mix(water, vec3(0.72, 0.82, 0.83), distanceFog);
    float alpha = mix(0.73, 1.0, max(depth, fall));
    alpha *= 1.0 - 0.37 * smoothstep(0.93, 1.0, abs(crossRiver));
    alpha *= 1.0 - smoothstep(166.0, 211.0, max(abs(v_world.x), abs(v_world.z)));
    gl_FragColor = vec4(water, alpha);
}

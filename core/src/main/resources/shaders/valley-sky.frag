uniform mat4 u_inverseCamera;
uniform vec3 u_eye;
uniform vec3 u_sun;
varying vec2 v_clip;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}
float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
        mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0)), f.x), f.y);
}

void main() {
    vec4 farPoint = u_inverseCamera * vec4(v_clip, 1.0, 1.0);
    vec3 ray = normalize(farPoint.xyz / farPoint.w - u_eye);
    vec3 sky = mix(vec3(0.76, 0.86, 0.87), vec3(0.28, 0.58, 0.79),
        sqrt(max(0.0, ray.y)));
    float glow = pow(max(0.0, dot(ray, u_sun)), 17.0);
    sky += vec3(0.18, 0.13, 0.07) * glow;
    vec2 cloudUV = ray.xz * (2.1 / max(0.08, ray.y)) + vec2(38.0, 13.0);
    float broad = noise2(cloudUV * vec2(0.7, 1.2));
    float edge = noise2(cloudUV * 2.8);
    float coverage = smoothstep(0.56, 0.73, broad * 0.8 + edge * 0.2)
        * smoothstep(0.12, 0.43, ray.y);
    vec3 cloud = mix(vec3(0.82, 0.87, 0.92), vec3(1.0, 0.98, 0.92), edge);
    gl_FragColor = vec4(mix(sky, cloud, coverage * 0.94), 1.0);
}

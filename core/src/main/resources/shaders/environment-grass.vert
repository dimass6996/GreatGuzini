#version 150
in vec3 a_position;
in float a_seed;
in vec4 i_patch;
in vec4 i_blade;
uniform mat4 u_camera;
uniform mat4 u_sunMatrix;
uniform vec3 u_eye;
uniform float u_time;
uniform float u_far;
uniform float u_lod;
out vec4 v_shadow;
out float v_tip;
out float v_tone;
out float v_wind;
out float v_seed;

void main() {
    float tip = a_position.y;
    float phase = dot(i_patch.xz, vec2(.43, .29)) + u_time * 1.8;
    float gust = sin(phase) * .67 + sin(phase * 2.13 + i_blade.w) * .33;
    float distanceToEye = length(i_patch.xyz - u_eye);
    float fade = 1. - smoothstep(u_far - 10., u_far + 2., distanceToEye);
    float width = i_blade.z * (1. + u_lod * .17);
    vec2 local = a_position.xz * width;
    vec2 rotation = vec2(local.x * i_blade.y + local.y * i_blade.x, local.y * i_blade.y - local.x * i_blade.x);
    vec3 world = i_patch.xyz + vec3(rotation.x, tip * i_patch.w * fade, rotation.y);
    world.xz += vec2(.78,.32) * (gust + .26) * tip * tip * i_patch.w * .31;
    v_shadow = u_sunMatrix * vec4(world, 1.);
    v_tip = tip;
    v_tone = i_blade.w;
    v_wind = gust;
    v_seed = a_seed;
    gl_Position = u_camera * vec4(world, 1.);
}

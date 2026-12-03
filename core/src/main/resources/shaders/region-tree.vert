#version 150
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 i_location;
in vec4 i_appearance;
uniform mat4 u_camera;
uniform mat4 u_shadow;
uniform vec3 u_eye;
uniform int u_impostor;
out vec3 v_world;
out vec3 v_normal;
out vec2 v_uv;
out vec4 v_shadow;
out float v_tint;
void main() {
    vec3 local = a_position * i_location.w;
    float s = i_appearance.x, c = i_appearance.y;
    if (u_impostor == 1) {
        vec2 toward = u_eye.xz - i_location.xz;
        toward /= max(length(toward), 0.0001);
        s = toward.x;
        c = toward.y;
    }
    local.xz *= i_appearance.z;
    vec3 world = i_location.xyz + vec3(c * local.x + s * local.z, local.y, c * local.z - s * local.x);
    v_world = world;
    v_uv = a_texCoord0;
    v_normal = vec3(c * a_normal.x + s * a_normal.z, a_normal.y, c * a_normal.z - s * a_normal.x);
    v_shadow = u_shadow * vec4(world, 1.0);
    v_tint = i_appearance.w;
    gl_Position = u_camera * vec4(world, 1);
}

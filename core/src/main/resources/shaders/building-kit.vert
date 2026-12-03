attribute vec3 a_position;
attribute vec3 a_normal;
attribute vec2 a_style;
uniform mat4 u_camera;
uniform mat4 u_model;
uniform mat4 u_sunCamera;
varying vec3 v_point;
varying vec3 v_normal;
varying vec2 v_style;
varying vec4 v_shadow;

void main() {
    vec4 world = u_model * vec4(a_position, 1.0);
    v_point = world.xyz;
    v_normal = (u_model * vec4(a_normal, 0.)).xyz;
    v_style = a_style;
    v_shadow = u_sunCamera * world;
    gl_Position = u_camera * world;
}

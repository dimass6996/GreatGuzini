attribute vec3 a_position;
attribute vec3 a_normal;
attribute vec4 a_color;
attribute vec2 a_texCoord0;
uniform mat4 u_camera;
uniform mat4 u_sunMatrix;
varying vec3 v_world;
varying vec3 v_normal;
varying vec3 v_tint;
varying vec2 v_weights;
varying vec4 v_shadow;

void main() {
    vec4 point = vec4(a_position, 1.0);
    v_world = a_position;
    v_normal = a_normal;
    v_tint = a_color.rgb;
    v_weights = a_texCoord0;
    v_shadow = u_sunMatrix * point;
    gl_Position = u_camera * point;
}

attribute vec3 a_position;
attribute vec3 a_normal;
attribute vec4 a_color;
attribute vec2 a_texCoord0;
attribute vec2 a_texCoord1;
attribute vec2 a_texCoord2;
uniform mat4 u_camera;
uniform mat4 u_sunMatrix;
varying vec3 v_world;
varying vec3 v_normal;
varying vec3 v_tint;
varying vec2 v_rockGravel;
varying vec2 v_litterWet;
varying vec2 v_sandField;
varying vec4 v_shadow;

void main() {
    vec4 world = vec4(a_position, 1.0);
    v_world = a_position;
    v_normal = a_normal;
    v_tint = a_color.rgb;
    v_rockGravel = a_texCoord0;
    v_litterWet = a_texCoord1;
    v_sandField = a_texCoord2;
    v_shadow = u_sunMatrix * world;
    gl_Position = u_camera * world;
}

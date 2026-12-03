attribute vec3 a_position;
attribute vec2 a_texCoord0;
attribute vec2 a_texCoord1;
attribute vec2 a_texCoord2;
uniform mat4 u_camera;
varying vec3 v_world;
varying vec2 v_flow;
varying vec2 v_water;
varying float v_wash;

void main() {
    v_world = a_position;
    v_flow = a_texCoord0;
    v_water = a_texCoord1;
    v_wash = a_texCoord2.x;
    gl_Position = u_camera * vec4(a_position, 1.);
}

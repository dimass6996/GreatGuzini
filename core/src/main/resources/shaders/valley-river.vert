attribute vec3 a_position;
attribute vec2 a_texCoord0;
attribute vec2 a_texCoord1;
uniform mat4 u_camera;
varying vec3 v_world;
varying vec2 v_flow;
varying vec2 v_water;
void main() {
    v_world = a_position;
    v_flow = a_texCoord0;
    v_water = a_texCoord1;
    gl_Position = u_camera * vec4(a_position, 1.0);
}

attribute vec2 a_position;
varying vec2 v_clip;
void main() {
    v_clip = a_position;
    gl_Position = vec4(a_position, 0.99999, 1.0);
}

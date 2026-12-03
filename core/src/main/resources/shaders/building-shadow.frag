#ifdef GL_ES
precision highp float;
#endif
void main() {
    vec3 packedDepth = fract(gl_FragCoord.z * vec3(1.,255.,65025.));
    packedDepth -= packedDepth.yzz * vec3(1./255.,1./255.,0.);
    gl_FragColor = vec4(packedDepth,1.);
}

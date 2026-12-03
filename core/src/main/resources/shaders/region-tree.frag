#version 150
uniform sampler2D u_texture;
uniform sampler2D u_shadowDepth;
uniform int u_depthOnly;
uniform int u_useShadow;
uniform int u_impostor;
uniform int u_fog;
uniform int u_art;
uniform vec3 u_eye;
uniform vec3 u_sun;
uniform vec4 u_factor;
uniform float u_cutout;
uniform float u_texel;
uniform float u_foliage;
in vec3 v_world;
in vec3 v_normal;
in vec2 v_uv;
in vec4 v_shadow;
in float v_tint;
out vec4 fragColor;

float readDepth(vec2 uv) {
    return dot(texture(u_shadowDepth, uv), vec4(1, 1.0/255.0, 1.0/65025.0, 1.0/16581375.0));
}

float sunVisibility() {
    if (u_useShadow == 0) return 1.0;
    vec3 p = v_shadow.xyz / v_shadow.w * 0.5 + 0.5;
    if (min(min(p.x, p.y), p.z) < 0.005 || max(max(p.x, p.y), p.z) > 0.995) return 1.0;
    float d = p.z - 0.00115;
    vec2 shift = vec2(u_texel * 1.25, 0.0);
    return 0.25 * (step(d, readDepth(p.xy + shift)) + step(d, readDepth(p.xy - shift))
        + step(d, readDepth(p.xy + shift.yx)) + step(d, readDepth(p.xy - shift.yx)));
}

void main() {
    vec4 texel = texture(u_texture, v_uv);
    if (texel.a * u_factor.a < u_cutout) discard;
    if (u_depthOnly == 1) {
        float depth = gl_FragCoord.z;
        vec4 depthBytes = vec4(depth, fract(depth * 255.0), fract(depth * 65025.0), fract(depth * 16581375.0));
        fragColor = depthBytes - depthBytes.yzww * vec4(1.0/255.0, 1.0/255.0, 1.0/255.0, 0.0);
        return;
    }
    if (u_foliage == 2.0) {
        float wood = smoothstep(0.01, 0.12, texel.r - texel.g);
        texel.rgb *= mix(vec3(0.94, 0.96, 1.02), vec3(0.79, 0.94, 1.10), wood);
    }
    vec3 n = normalize(gl_FrontFacing ? v_normal : -v_normal);
    float lit = max(dot(n, u_sun), 0.0) * sunVisibility();
    vec3 linear = pow(texel.rgb, vec3(2.2)) * u_factor.rgb * v_tint;
    float luminance = dot(linear, vec3(0.2126, 0.7152, 0.0722));
    linear = mix(linear, luminance * vec3(0.65, 1.10, 0.83), u_foliage == 1.0 ? 0.29 : 0.0);
    if (u_art == 1) {
        float bark = smoothstep(.015, .18, texel.r - texel.g);
        linear = mix(linear * vec3(.91,.97,.90), luminance * vec3(.66, 1.08, .68), (.28 * (1.-bark)));
    }
    vec3 color = pow(linear * (vec3(0.39, 0.47, 0.47) + vec3(0.94, 0.84, 0.65) * lit), vec3(1.0/2.2));
    if (u_impostor != 0) color = texel.rgb * (0.85 + 0.15 * sunVisibility()) * v_tint;
    if (u_fog == 1) {
        float fog = pow(clamp((distance(u_eye, v_world) - 1040.0) / 3240.0, 0.0, 1.0), 1.12);
        if (u_art == 1) {
            fog = smoothstep(220., 2050., length(u_eye - v_world)) * .80;
            color = mix(color, vec3(.68, .767, .81), fog);
        } else {
            color = mix(color, vec3(0.78, 0.87, 0.88), fog);
        }
    }
    fragColor = vec4(color, 1.0);
}

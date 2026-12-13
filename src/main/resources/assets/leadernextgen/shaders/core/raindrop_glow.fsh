#version 330

uniform sampler2D MaskSampler;
in vec2 texCoord;
out vec4 fragColor;

float maskAt(vec2 uv) {
    vec4 mask = texture(MaskSampler, uv);
#ifdef HAND_DEPTH
    return step(0.00001, mask.r);
#else
    // Vanilla's outline pass preserves tint, including the pale blue of the local silhouette.
    float tint = min(mask.r, mask.g) / max(0.0001, mask.b);
    return mask.a * smoothstep(0.86, 0.94, tint);
#endif
}

const vec2 directions[8] = vec2[8](
    vec2(1.0, 0.0), vec2(-1.0, 0.0), vec2(0.0, 1.0), vec2(0.0, -1.0),
    vec2(0.707, 0.707), vec2(-0.707, 0.707), vec2(0.707, -0.707), vec2(-0.707, -0.707)
);

void main() {
    vec2 size = vec2(textureSize(MaskSampler, 0));
    vec2 pixel = clamp(size.y / 1080.0, 0.75, 2.0) / size;
    float center = maskAt(texCoord);
#ifdef HAND_DEPTH
    if (center > 0.5) discard;
#endif
    float edge = 0.0;
    float halo = 0.0;
    for (int i = 0; i < 8; i++) {
        vec2 offset = directions[i] * pixel;
        edge = max(edge, maskAt(texCoord + offset * 1.4));
        halo += maskAt(texCoord + offset * 4.0) + 0.5 * maskAt(texCoord + offset * 8.0);
    }
#ifdef HAND_DEPTH
    float alpha = min(0.92, edge * 0.75 + halo * 0.056);
#else
    float alpha = min(0.86, max(center, edge * 0.85) * 0.76 + halo * 0.044);
#endif
    if (alpha < 0.004) discard;
    fragColor = vec4(mix(vec3(0.66, 0.81, 1.0), vec3(0.98, 0.99, 1.0), edge), alpha);
}

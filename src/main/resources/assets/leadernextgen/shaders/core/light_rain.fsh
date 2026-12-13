#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    // Preserve tapered ends below the usual 0.1 particle cutoff.
    vec4 drop = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    // The tall weather quads can straddle the camera; their interpolated vertex distances
    // exaggerate the distance near eye level. Use fragment depth for the near and far fades.
    float depth = 1.0 / max(gl_FragCoord.w, 0.0001);
    drop.a *= smoothstep(0.85, 2.25, depth) * (1.0 - smoothstep(4.0, 7.5, depth));
    if (drop.a < 0.006) discard;
    fragColor = apply_fog(drop, sphericalVertexDistance, cylindricalVertexDistance,
                          FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}

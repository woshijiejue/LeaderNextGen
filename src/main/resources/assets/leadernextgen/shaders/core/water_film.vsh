#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <leadernextgen:water_film.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec3 viewPosition;
out vec2 surfacePosition;
flat out vec2 surfaceLight;
flat out ivec4 waveSlots;

void main() {
    waveSlots = ivec4(round(Color * 255.0));
    surfacePosition = Position.xz;
    surfaceLight = UV0;

    float displacement = 0.0;
    for (int i = 0; i < 4; ++i) {
        int slot = waveSlots[i];
        if ((slot & 128) == 0) continue;
        WaterWave wave = FilmWaves[(slot & 127) - 1];
        float radius = distanceFromImpact(Position.xz - wave.originFrontSpread.xy);
        displacement += waveProfile(wave, radius).x;
    }

    vec3 displaced = Position + vec3(0.0, clamp(displacement, -0.013, 0.085), 0.0);
    vec4 view = ModelViewMat * vec4(displaced, 1.0);
    viewPosition = view.xyz;
    gl_Position = ProjMat * view;
}

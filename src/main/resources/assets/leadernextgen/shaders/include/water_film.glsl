#version 330

const float TAU = 6.28318530718;
const int MAX_WATER_IMPACTS = 96;

struct WaterWave {
    vec4 originFrontSpread;
    vec4 shape;
};

layout(std140) uniform WaterFilm {
    vec4 FilmSettings; // opacity, range, time phase, zero-to-one depth
    vec4 FilmOrigin; // wrapped world XZ, player XZ relative to the camera
    vec4 FilmLight; // world-space direction and intensity
    vec4 FilmLightColor;
    vec4 FilmSky; // sky color and rain strength
    WaterWave FilmWaves[MAX_WATER_IMPACTS];
};

float distanceFromImpact(vec2 offset) {
    // Smooth the derivative at the exact impact point.
    return sqrt(dot(offset, offset) + 0.0004);
}

// Height and its first two radial derivatives.
vec3 waveProfile(WaterWave wave, float radius) {
    float distanceFromFront = radius - wave.originFrontSpread.z;
    float inverseSpread = wave.originFrontSpread.w;
    float x = distanceFromFront * inverseSpread;
    if (abs(x) >= 3.0) return vec3(0.0);

    float taper = clamp(abs(x) - 2.0, 0.0, 1.0);
    float window = 1.0 - taper * taper * (3.0 - 2.0 * taper);
    float windowSlope = -6.0 * taper * (1.0 - taper) * sign(x);
    float windowCurve = abs(x) > 2.0 ? 12.0 * taper - 6.0 : 0.0;
    float gaussian = exp(-0.5 * x * x);
    float envelope = gaussian * window;
    float envelopeSlope = gaussian * (windowSlope - x * window) * inverseSpread;
    float envelopeCurve = gaussian * (windowCurve - 2.0 * x * windowSlope + (x * x - 1.0) * window)
            * inverseSpread * inverseSpread;
    float number = wave.shape.y;
    float phase = distanceFromFront * number;
    float cosine = cos(phase);
    float sine = sin(phase);
    return wave.shape.x * vec3(envelope * cosine,
            envelopeSlope * cosine - envelope * number * sine,
            (envelopeCurve - envelope * number * number) * cosine - 2.0 * envelopeSlope * number * sine);
}

#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:fog.glsl>
#moj_import <leadernextgen:water_film.glsl>

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

in vec3 viewPosition;
in vec2 surfacePosition;
flat in vec2 surfaceLight;
flat in ivec4 waveSlots;

out vec4 fragColor;

const float WATER_F0 = 0.0204;
const float AIR_TO_WATER = 1.0 / 1.333;
const vec3 LUMINANCE = vec3(0.2126, 0.7152, 0.0722);
const vec3 OVERCAST_TONE = vec3(0.82, 0.93, 1.0);

struct ScreenProjection {
    vec2 uv;
    vec2 ndc;
    vec2 scale;
};

vec3 project(vec3 position) {
    vec4 clip = ProjMat * vec4(position, 1.0);
    return clip.xyz / clip.w;
}

vec2 projectUv(vec3 position, ScreenProjection screen) {
    return screen.uv + (project(position).xy - screen.ndc) * screen.scale;
}

float screenEdge(vec2 uv) {
    vec2 border = min(uv, 1.0 - uv);
    return min(border.x, border.y);
}

float sceneDepth(vec2 uv) {
    float raw = textureLod(Sampler1, uv, 0.0).r;
    if (raw <= 0.0) return 1e6;
    float ndc = mix(raw * 2.0 - 1.0, raw, FilmSettings.w);
    return (ProjMat[3][2] - ndc * ProjMat[3][3]) / max(1e-7, ProjMat[2][2] - ndc * ProjMat[2][3]);
}

vec3 toLinear(vec3 color) {
    return pow(max(color, vec3(0.0)), vec3(2.2));
}

vec3 readScene(vec2 uv) {
    return toLinear(textureLod(Sampler0, uv, 0.0).rgb);
}

vec4 traceReflection(vec3 ray, vec3 up, ScreenProjection screen) {
    vec3 origin = viewPosition + up * 0.028;
    float stride = clamp(-viewPosition.z * 0.023, 0.11, 0.23);
    float distanceAlongRay = stride;
    float previous = 0.0;
    float gap = -0.028;
    for (int i = 0; i < 11 && distanceAlongRay < 13.0; ++i) {
        vec3 point = origin + ray * distanceAlongRay;
        if (point.z >= -0.04) break;
        vec2 uv = projectUv(point, screen);
        if (screenEdge(uv) <= 0.001) break;
        float depth = sceneDepth(uv);
        float nextGap = -point.z - depth;
        if (nextGap >= 0.0 && gap < 0.0) {
            float lo = previous;
            float hi = distanceAlongRay;
            for (int j = 0; j < 3; ++j) {
                float distanceToMiddle = (lo + hi) * 0.5;
                vec3 middle = origin + ray * distanceToMiddle;
                float middleGap = -middle.z - sceneDepth(projectUv(middle, screen));
                if (middleGap >= 0.0) hi = distanceToMiddle;
                else lo = distanceToMiddle;
            }
            point = origin + ray * hi;
            uv = projectUv(point, screen);
            depth = sceneDepth(uv);
            vec3 hit = point * (depth / -point.z);
            float thickness = 0.07 + 0.012 * depth + stride * 0.15;
            if (abs(-point.z - depth) < thickness && dot(hit - viewPosition, up) > 0.025) {
                float confidence = smoothstep(0.002, 0.08, screenEdge(uv)) * (1.0 - smoothstep(8.0, 13.0, hi));
                return vec4(readScene(uv), confidence);
            }
        }
        gap = nextGap;
        previous = distanceAlongRay;
        stride *= 1.42;
        distanceAlongRay += stride;
    }
    return vec4(0.0);
}

vec2 windSlope(vec2 position) {
    vec2 a = (TAU / 64.0) * vec2(16.0, 9.0);
    vec2 b = (TAU / 64.0) * vec2(-24.0, 31.0);
    vec2 c = (TAU / 64.0) * vec2(57.0, -38.0);
    float time = FilmSettings.z;
    return 0.009 * a * cos(dot(a, position) - 81.0 * time)
         + 0.005 * b * cos(dot(b, position) - 133.0 * time)
         + 0.002 * c * cos(dot(c, position) - 170.0 * time);
}

float fresnelWater(float cosine) {
    return WATER_F0 + (1.0 - WATER_F0) * pow(1.0 - clamp(cosine, 0.0, 1.0), 5.0);
}

float specularLight(vec3 normal, vec3 view, vec3 light, float roughness) {
    float lightCos = max(dot(normal, light), 0.0);
    if (lightCos <= 0.0) return 0.0;

    vec3 halfVector = normalize(view + light);
    float viewCos = max(dot(normal, view), 0.025);
    float halfCos = max(dot(normal, halfVector), 0.0);
    float alpha = roughness * roughness;
    float alphaSquared = alpha * alpha;
    float denominator = 1.0 + halfCos * halfCos * (alphaSquared - 1.0);
    float distribution = alphaSquared / (3.14159265 * denominator * denominator);
    float masking = 0.5 / (lightCos * sqrt(viewCos * viewCos * (1.0 - alphaSquared) + alphaSquared)
            + viewCos * sqrt(lightCos * lightCos * (1.0 - alphaSquared) + alphaSquared));
    return min(1.5, distribution * masking * lightCos * fresnelWater(dot(view, halfVector)));
}

void main() {
    vec2 ndc = project(viewPosition).xy;
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(Sampler0, 0));
    // The framebuffer's Y direction depends on the rendering backend.
    float yScale = dFdy(ndc.y) * dFdy(gl_FragCoord.y) < 0.0 ? -0.5 : 0.5;
    ScreenProjection screen = ScreenProjection(uv, ndc, vec2(0.5, yScale));
    float footprint = length(fwidth(surfacePosition));
    float rangeFade = 1.0 - smoothstep(FilmSettings.y - 4.0, FilmSettings.y,
            length(surfacePosition - FilmOrigin.zw));
    if (rangeFade <= 0.0) discard;

    float height = 0.0;
    float curvature = 0.0;
    vec2 slope = windSlope(surfacePosition + FilmOrigin.xy);
    for (int i = 0; i < 4; ++i) {
        int index = (waveSlots[i] & 127) - 1;
        if (index < 0) continue;
        WaterWave wave = FilmWaves[index];
        vec2 offset = surfacePosition - wave.originFrontSpread.xy;
        float radius = distanceFromImpact(offset);
        float wavelength = TAU / wave.shape.y;
        float sampleWeight = 1.0 - smoothstep(wavelength * 0.25, wavelength * 0.80, footprint);
        vec3 profile = waveProfile(wave, radius) * sampleWeight;
        vec2 radial = offset / radius;
        float radialLengthSquared = dot(radial, radial);
        height += profile.x;
        slope += profile.y * radial;
        curvature += profile.z * radialLengthSquared + profile.y * (2.0 - radialLengthSquared) / radius;
    }

    mat3 viewRotation = mat3(ModelViewMat);
    vec3 up = normalize(viewRotation * vec3(0.0, 1.0, 0.0));
    vec3 normal = normalize(viewRotation * vec3(-slope.x, 1.0, -slope.y));
    vec3 view = normalize(-viewPosition);
    vec3 reflectedRay = reflect(-view, normal);
    vec3 refractedRay = refract(-view, normal, AIR_TO_WATER);
    float fresnel = fresnelWater(dot(normal, view));
    float depth = clamp(0.035 + height * 1.25, 0.008, 0.14);
    float travel = depth / max(0.20, -dot(refractedRay, up));
    vec3 bed = viewPosition + refractedRay * travel;
    vec2 bedUv = projectUv(bed, screen);
    float bedDepth = sceneDepth(bedUv);
    float refraction = smoothstep(0.001, 0.025, screenEdge(bedUv));
    refraction *= 1.0 - smoothstep(0.07, 0.16 + 0.01 * -viewPosition.z, abs(-bed.z - bedDepth));

    vec3 ground = readScene(uv);
    vec3 transmitted = mix(ground, readScene(bedUv), refraction);
    float rain = clamp(FilmSky.w, 0.0, 1.0);
    vec3 absorption = mix(vec3(1.35, 0.66, 0.32), vec3(1.07, 0.76, 0.50), rain);
    transmitted *= exp(-absorption * travel);
    float upward = dot(reflectedRay, up);
    float skyAccess = surfaceLight.x;
    float skyWeight = smoothstep(0.0, 0.7, upward) * mix(1.0, 0.38, rain);
    vec3 sky = mix(toLinear(FogColor.rgb), toLinear(FilmSky.rgb), skyWeight);
    vec3 ambient = ground * mix(0.40, 0.82, surfaceLight.y);
    vec3 reflected = mix(ambient, sky, skyAccess * smoothstep(-0.03, 0.18, upward));
    float raindrop = FilmLightColor.w;
    if (fresnel > mix(0.032, 0.019, raindrop) && upward > 0.01) {
        vec4 hit = traceReflection(reflectedRay, up, screen);
        reflected = mix(reflected, hit.rgb, hit.a);
        fresnel += min(max(0.82 - fresnel, 0.0), 0.25 * hit.a * raindrop);
    }
    // Keep the reflection's light and dark shapes while muting its color in rain.
    reflected = mix(reflected, dot(reflected, LUMINANCE) * OVERCAST_TONE, rain * 0.72);

    vec3 light = normalize(viewRotation * FilmLight.xyz);
    float exposure = FilmLight.w * smoothstep(0.0, 0.18, FilmLight.y) * smoothstep(0.65, 1.0, skyAccess);
    float roughness = mix(0.18, 0.38, rain);
    float glint = exposure > 0.0 ? specularLight(normal, view, light, roughness) * exposure : 0.0;
    // The refracted rays converge under crests and diverge under troughs.
    float focus = 1.0 / max(0.65, 1.0 + depth * (1.0 - AIR_TO_WATER) * curvature);
    float incidentLight = clamp(exposure * FilmLight.y, 0.0, 1.0);
    transmitted *= mix(1.0, clamp(focus, 0.74, 1.35), incidentLight);
    vec3 water = mix(transmitted, reflected, fresnel) + toLinear(FilmLightColor.rgb) * glint;
    float fog = total_fog_value(fog_spherical_distance(viewPosition), fog_cylindrical_distance(viewPosition),
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    float alpha = FilmSettings.x * rangeFade * (1.0 - 0.92 * fog * FogColor.a);
    fragColor = vec4(pow(max(water, vec3(0.0)), vec3(1.0 / 2.2)), alpha);
}

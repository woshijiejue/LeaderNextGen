#version 330

layout(std140) uniform SkyEffects {
    vec4 SkyParams; // time, intensity, preset, padding
    vec4 HorizonColor;
    vec4 CameraOffset; // relative position in blocks, distance from origin
};

in vec3 skyDirection;
out vec4 fragColor;

const float PI = 3.14159265;

float hash21(vec2 p) {
    vec3 h = fract(vec3(p.xyx) * 0.1031);
    h += dot(h, h.yzx + 33.33);
    return fract((h.x + h.y) * h.z);
}

float noise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash21(cell), hash21(cell + vec2(1, 0)), f.x),
               mix(hash21(cell + vec2(0, 1)), hash21(cell + 1.0), f.x), f.y);
}

float fbm(vec2 p) {
    const mat2 turn = mat2(1.6, 1.2, -1.2, 1.6);
    float cloud = 0.0;
    float weight = 0.52;
    for (int i = 0; i < 5; ++i) {
        cloud += weight * noise(p);
        p = turn * p + vec2(3.1, 7.8);
        weight *= 0.48;
    }
    return cloud;
}

vec2 cloudPlane(vec3 dir, float horizon, float depth) {
    float heightScale = 1.0 - CameraOffset.y / (depth + 2.0 * abs(CameraOffset.y));
    return dir.xz * heightScale / (horizon + dir.y) + CameraOffset.xz / depth;
}

vec3 layerDirection(vec3 dir, float depth) {
    // Limit the angular shift smoothly so long journeys keep the layer in view.
    return normalize(dir + CameraOffset.xyz / (depth + 4.0 * CameraOffset.w));
}

vec3 storm(vec3 dir, float time, float strength) {
    float height = max(0.0, dir.y);
    vec2 wind = time * vec2(0.048, -0.029);
    vec2 p = cloudPlane(dir, 0.23, 92.0) * vec2(3.8, 4.5) + wind;
    vec2 warp = vec2(noise(p * 0.62), noise(p * 0.62 + 13.7)) - 0.5;
    vec2 clouds = p + warp * 1.45;
    float body = fbm(clouds);
    float relief = body - fbm(clouds + vec2(0.22, -0.08));
    float thickness = smoothstep(0.26, 0.72, body);
    vec3 litCloud = mix(vec3(0.55, 0.65, 0.71), vec3(0.36, 0.45, 0.52), pow(height, 0.55));
    vec3 shadow = mix(vec3(0.38, 0.46, 0.52), vec3(0.18, 0.23, 0.29), height);
    vec3 cloudColor = mix(litCloud, shadow, thickness) + clamp(relief, -0.2, 0.2) * 0.23;
    return mix(litCloud, cloudColor, 0.62 + 0.38 * strength);
}

float starField(vec2 uv, vec2 count, float seed, float threshold) {
    vec2 field = uv * count;
    vec2 cell = floor(field);
    vec2 id = vec2(mod(cell.x, count.x), cell.y) + seed;
    float size = hash21(id);
    vec2 offset = vec2(hash21(id + 11.8), hash21(id + 23.6));
    vec2 delta = (fract(field) - mix(vec2(0.24), vec2(0.76), offset));
    float radius = mix(0.056, 0.20, size * size);
    vec2 aa = abs(dFdx(field)) + abs(dFdy(field));
    float fade = 1.0 - smoothstep(0.17, 0.75, max(aa.x, aa.y));
    return (1.0 - smoothstep(0.0, radius, length(delta))) * step(threshold, size) * fade;
}

vec3 nightStars(vec3 dir) {
    vec2 uv = vec2(atan(dir.z, dir.x) / (2.0 * PI) + 0.5, asin(clamp(dir.y, -1.0, 1.0)) / PI + 0.5);
    float fine = starField(uv, vec2(690.0, 344.0), 7.0, 0.94);
    float bright = starField(uv, vec2(287.0, 144.0), 53.0, 0.97);
    return fine * vec3(0.36, 0.47, 0.67) + bright * vec3(0.80, 0.87, 1.0);
}

vec3 auroraCurtain(float azimuth, float height, float time, float offset) {
    float fold = azimuth + offset + 0.21 * sin(azimuth * 3.0 + offset);
    float crest = 0.30 + offset * 0.082
            + 0.084 * sin(azimuth * 2.0 + time * 0.24 + offset)
            + 0.038 * sin(azimuth * 5.0 - time * 0.18 + offset * 2.0);
    float above = height - crest;
    float curtain = smoothstep(-0.018, 0.018, above)
            * exp(-max(above, 0.0) * 10.0) * (1.0 - smoothstep(0.09, 0.35, above));
    float folds = 0.54 + 0.46 * sin(fold * 33.0 + 2.4 * sin(fold * 8.0 - time * 0.20));
    float veil = 0.30 + 0.70 * pow(0.5 + 0.5 * sin(azimuth * 2.0 + offset + time * 0.07), 2.0);
    float glow = exp(-abs(above) * 21.0) * 0.10;
    vec3 color = mix(vec3(0.15, 0.87, 0.52), vec3(0.42, 0.28, 0.95), smoothstep(0.01, 0.23, above));
    return color * (curtain * (0.35 + 0.65 * folds) + glow) * veil;
}

vec3 aurora(vec3 dir, float time, float strength) {
    vec3 base = vec3(0.018, 0.046, 0.086) + nightStars(dir) * 0.80;
    vec3 curtains = layerDirection(dir, 145.0);
    float azimuth = atan(curtains.z, curtains.x);
    vec3 ribbons = auroraCurtain(azimuth, curtains.y, time, 0.0)
                 + 0.61 * auroraCurtain(azimuth, curtains.y, time * 0.78, 1.26)
                 + 0.34 * auroraCurtain(azimuth, curtains.y, time * 0.65, 2.25);
    return base + ribbons * strength;
}

vec3 sunset(vec3 dir, float time, float strength) {
    // Keep the sun bank near the western horizon and in the world as the camera turns.
    vec3 sun = normalize(vec3(-1.0, 0.072, 0.17));
    float sunFacing = max(0.0, dot(dir, sun));
    float halo = pow(sunFacing, 12.0);
    float disk = smoothstep(0.99947, 0.99959, sunFacing);
    vec3 zenith = vec3(0.16, 0.20, 0.37);
    vec3 warm = mix(vec3(0.60, 0.33, 0.40), vec3(0.99, 0.59, 0.35), halo);
    vec3 base = mix(warm, zenith, smoothstep(0.0, 0.71, dir.y));
    vec2 p = cloudPlane(dir, 0.45, 165.0) * 4.5 + time * vec2(0.021, 0.009);
    float clouds = smoothstep(0.44, 0.72, fbm(p));
    vec3 shade = mix(vec3(0.31, 0.25, 0.37), vec3(0.93, 0.41, 0.23), halo);
    return mix(base, shade, clouds * strength * 0.66)
         + vec3(0.97, 0.70, 0.41) * (pow(sunFacing, 75.0) * 0.22 + disk) * strength;
}

vec3 milkyWay(vec3 dir, float time, float strength) {
    vec3 dustDirection = layerDirection(dir, 420.0);
    vec3 normal = normalize(vec3(0.31, 0.77, 0.56));
    float latitude = dot(dustDirection, normal);
    float band = exp(-latitude * latitude * 26.0);
    vec2 detail = vec2(dot(dustDirection, vec3(0.91, -0.36, 0.19)), dot(dustDirection, vec3(-0.25, -0.39, 0.89)));
    float dust = fbm(detail * 13.0);
    float structure = fbm(detail * 31.0 + vec2(6.1, 18.4));
    float lane = 1.0 - exp(-abs(latitude + 0.10 * (structure - 0.5)) * 28.0);
    float heart = pow(max(0.0, dot(dustDirection, normalize(vec3(-0.73, 0.60, -0.33)))), 8.0);
    vec3 nebula = mix(vec3(0.21, 0.32, 0.55), vec3(0.49, 0.34, 0.47), smoothstep(0.24, 0.67, dust));
    vec3 galaxy = band * nebula * dust * (0.28 + 0.72 * lane) * (0.55 + 0.80 * heart);
    return vec3(0.027, 0.036, 0.072) + strength * galaxy
         + nightStars(dir) * (0.74 + 0.11 * sin(time * 0.55 + 46.0 * dir.x + 27.0 * dir.z));
}

void main() {
    vec3 dir = normalize(skyDirection);
    if (dir.y < 0.0) {
        fragColor = vec4(HorizonColor.rgb, 1.0);
        return;
    }

    float time = SkyParams.x;
    float strength = SkyParams.y;
    int preset = int(SkyParams.z);
    vec3 color;
    if (preset == 0) color = storm(dir, time, strength);
    else if (preset == 1) color = aurora(dir, time, strength);
    else if (preset == 2) color = sunset(dir, time, strength);
    else color = milkyWay(dir, time, strength);

    float haze = smoothstep(0.0, preset == 0 ? 0.25 : 0.16, dir.y);
    fragColor = vec4(mix(HorizonColor.rgb, clamp(color, 0.0, 1.0), haze), 1.0);
}

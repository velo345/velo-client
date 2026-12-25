#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 (renderpearl) copy of the lobby shader: the same code with the explicit locations 26.3 compiles against.

layout(std140) uniform VeloLobby {
    mat4 ViewProj;
    vec4 Camera;      // position, seconds
    vec4 Light;       // direction to the sun or moon, strength
    vec4 LightColor;  // colour, 1 = shadow map present
    vec4 Ambient;     // colour of the open sky light, lowest light
    vec4 Horizon;     // colour, distance where the haze starts
    vec4 Zenith;      // colour, distance where it is full
    vec4 Glow;        // colour around a low sun, amount
    vec4 Lamp;        // colour of block light, strength
    vec4 ShadowU;
    vec4 ShadowV;
    vec4 ShadowS;     // light axis, map scale
    vec4 Right;       // camera axes scaled to the picture; w: lens shift
    vec4 Up;
    vec4 Forward;     // w: stars
    vec4 Kind;        // dimension, shadow samples per side, clouds, moon phase
    vec4 Person0;     // feet, 1 = someone stands there
    vec4 Person1;
    vec4 Person2;
    vec4 Reveal;      // x: how far from your feet the world exists (the intro)
};

layout(location = 0) in vec3 viewRay;

layout(location = 0) out vec4 fragColor;

vec3 veloSky(vec3 d) {
    float up = clamp(d.y, 0.0, 1.0);
    vec3 c = mix(Horizon.rgb, Zenith.rgb, pow(up, 0.55));
    vec2 flatDir = d.xz / max(length(d.xz), 0.0001);
    vec2 flatSun = Light.xz / max(length(Light.xz), 0.0001);
    float toward = clamp(dot(flatDir, flatSun) * 0.5 + 0.5, 0.0, 1.0);
    return c + Glow.rgb * Glow.w * (0.25 + 0.75 * toward * toward * toward) * exp(-abs(d.y) * 5.0);
}

float cellNoise(ivec3 c) {
    uint h = uint(c.x) * 374761393u + uint(c.y) * 668265263u + uint(c.z) * 2246822519u;
    h = (h ^ (h >> 13u)) * 1274126177u;
    h = h ^ (h >> 16u);
    return float(h & 65535u) / 65535.0;
}

// one flat, blocky cloud field like the game's: 12 block cells, joined into groups
float cloudAt(vec2 p) {
    ivec2 c = ivec2(floor(p));
    float big = cellNoise(ivec3(c.x >> 3, c.y >> 2, 1)) * 0.45 + cellNoise(ivec3(c.x >> 2, c.y >> 1, 2)) * 0.35 + cellNoise(ivec3(c.x, c.y, 3)) * 0.2;
    return step(0.60, big);
}

float squareDisc(vec3 d, vec3 axis, float size, out vec2 uv) {
    vec3 side = normalize(cross(axis, vec3(0.0, 0.0, 1.0)));
    vec3 top = cross(side, axis);
    float ahead = dot(d, axis);
    uv = vec2(dot(d, side), dot(d, top)) / max(ahead, 0.0001) / size;
    vec2 e = step(abs(uv), vec2(1.0));
    return ahead > 0.0 ? e.x * e.y : 0.0;
}

void main() {
    vec3 d = normalize(viewRay);
    vec3 c = veloSky(vec3(d.x, max(d.y, 0.0), d.z));
    if (Kind.x > 1.5) {
        // the End: a still, dark speckle
        ivec3 cell = ivec3(floor(d * 90.0));
        c = Zenith.rgb + (cellNoise(cell) - 0.5) * 0.025;
    } else if (Kind.x < 0.5) {
        if (Forward.w > 0.01 && d.y > 0.0) {
            vec3 grid = d * 150.0;
            ivec3 cell = ivec3(floor(grid));
            float n = cellNoise(cell);
            vec3 mid = abs(grid - vec3(cell) - 0.5);
            float dotted = step(max(mid.x, max(mid.y, mid.z)), 0.34);
            c += vec3(0.85, 0.9, 1.0) * step(0.9965, n) * dotted * Forward.w * smoothstep(0.0, 0.25, d.y) * (0.45 + 0.55 * cellNoise(cell + 7));
        }
        vec2 uv;
        float disc = squareDisc(d, Light.xyz, Kind.w < 0.0 ? 0.075 : 0.055, uv);
        if (Kind.w < 0.0) {
            float halo = pow(max(dot(d, Light.xyz), 0.0), 90.0);
            c += LightColor.rgb * halo * 0.35;
            c = mix(c, vec3(1.0, 0.97, 0.86), disc);
        } else {
            // moon phase: the lit side shrinks in steps
            vec2 px = floor((uv * 0.5 + 0.5) * 8.0);
            float lit = abs(Kind.w - 4.0) * 2.0;
            float show = Kind.w < 4.0 ? step(px.x, lit - 0.5) : step(8.0 - lit, px.x);
            float mark = cellNoise(ivec3(ivec2(px), 5)) * 0.14;
            c = mix(c, vec3(0.86, 0.89, 0.96) - mark, disc * mix(0.06, 1.0, show));
        }
        if (Kind.z > 0.5 && d.y > 0.015) {
            float reach = 95.0 / d.y;
            vec2 p = (Camera.xz + d.xz * reach) / 12.0 + vec2(Camera.w * 0.02, 0.0);
            float cover = cloudAt(p) * (1.0 - smoothstep(500.0, 1500.0, reach));
            vec3 cloud = Ambient.rgb * 0.95 + LightColor.rgb * Light.w * 0.28 + Glow.rgb * Glow.w * 0.35;
            c = mix(c, min(cloud, vec3(1.0)), cover * 0.72);
        }
    }
    fragColor = vec4(c, 1.0);
}

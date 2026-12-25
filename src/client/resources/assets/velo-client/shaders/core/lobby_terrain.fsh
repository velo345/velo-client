#version 330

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

uniform sampler2D Atlas;
uniform sampler2D ShadowMap;

in vec3 worldPos;
in vec4 vertexColor;
in vec2 texCoord0;
in vec4 baked;
in vec3 worldNormal;

out vec4 fragColor;

vec3 veloSky(vec3 d) {
    float up = clamp(d.y, 0.0, 1.0);
    vec3 c = mix(Horizon.rgb, Zenith.rgb, pow(up, 0.55));
    vec2 flatDir = d.xz / max(length(d.xz), 0.0001);
    vec2 flatSun = Light.xz / max(length(Light.xz), 0.0001);
    float toward = clamp(dot(flatDir, flatSun) * 0.5 + 0.5, 0.0, 1.0);
    return c + Glow.rgb * Glow.w * (0.25 + 0.75 * toward * toward * toward) * exp(-abs(d.y) * 5.0);
}

// Sharp texels up close, smooth edges between them, mip levels far away.
vec4 crisp(vec2 uv) {
    vec2 size = vec2(textureSize(Atlas, 0));
    vec2 px = uv * size;
    vec2 wide = max(fwidth(px), vec2(0.00001));
    vec2 seam = floor(px + 0.5);
    vec2 at = (seam + clamp((px - seam) / wide, -0.5, 0.5)) / size;
    return textureGrad(Atlas, at, dFdx(uv) * 0.7, dFdy(uv) * 0.7);
}

// The height stored for a texel. 26.1 has no float textures: the pipeline defines SHADOW_RGBA8 and the heights are 24 bit
// fixed point over -4096 .. 4096 in R, G, B.
float shadowHeight(ivec2 at) {
#ifdef SHADOW_RGBA8
    vec3 c = floor(texelFetch(ShadowMap, at, 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 16777215.0 * 8192.0 - 4096.0;
#else
    return texelFetch(ShadowMap, at, 0).r;
#endif
}

float mapLit(ivec2 at, float height) {
    ivec2 size = textureSize(ShadowMap, 0);
    if (at.x < 0 || at.y < 0 || at.x >= size.x || at.y >= size.y) {
        return 1.0;
    }
    return shadowHeight(at) > height ? 0.0 : 1.0;
}

float sunlight(vec3 p, vec3 n) {
    if (LightColor.w < 0.5) {
        return 1.0;
    }
    p += n * 0.07;
    float height = dot(p, ShadowS.xyz) + 0.06;
    // each texel is compared with the height of THIS surface under it, else flat ground shades itself in slanted bands
    vec2 slope = vec2(dot(n, ShadowU.xyz), dot(n, ShadowV.xyz)) / (max(dot(n, ShadowS.xyz), 0.2) * ShadowS.w * vec2(textureSize(ShadowMap, 0)));
    vec2 at = (vec2(dot(p, ShadowU.xyz) - ShadowU.w, dot(p, ShadowV.xyz) - ShadowV.w) * ShadowS.w + 0.5) * vec2(textureSize(ShadowMap, 0));
    int span = int(Kind.y);
    if (span < 2) {
        return mapLit(ivec2(floor(at)), height - dot(floor(at) + 0.5 - at, slope));
    }
    // a box of texels with weighted edges: soft and free of steps
    vec2 base = floor(at - 0.5);
    vec2 part = at - 0.5 - base;
    float sum = 0.0;
    for (int y = -1; y <= 2; y++) {
        float wy = y == -1 ? 1.0 - part.y : y == 2 ? part.y : 1.0;
        for (int x = -1; x <= 2; x++) {
            float wx = x == -1 ? 1.0 - part.x : x == 2 ? part.x : 1.0;
            sum += wx * wy * mapLit(ivec2(base) + ivec2(x, y), height - dot(base + vec2(x, y) + 0.5 - at, slope));
        }
    }
    return sum / 9.0;
}

// A player as an upright capsule: how much sun it takes away here, and the dark contact under the feet.
vec2 personShade(vec4 who, vec3 p) {
    if (who.w < 0.5) {
        return vec2(1.0);
    }
    vec3 rel = p - who.xyz;
    float contact = 1.0 - 0.5 * exp(-dot(rel.xz, rel.xz) * 7.0) * clamp(1.0 - abs(rel.y) * 1.5, 0.0, 1.0);
    float sun = 1.0;
    if (rel.y < 1.7) {
        vec3 l = Light.xyz;
        float flatLen = max(dot(l.xz, l.xz), 0.0001);
        float t = max(-dot(rel.xz, l.xz) / flatLen, 0.0);
        vec3 near = rel + l * t;
        float side = length(near.xz);
        float body = near.y < 1.4 ? 0.30 : 0.24;
        float soft = 0.05 + t * 0.03;
        sun = 1.0 - (1.0 - smoothstep(body - soft, body + soft, side)) * smoothstep(-0.05, 0.05, near.y) * (1.0 - smoothstep(1.8, 1.9, near.y));
    }
    return vec2(sun, contact);
}

void main() {
    vec4 tex = crisp(texCoord0);
    // the intro builds block by block: every block has its own moment, a little out of step with its neighbours
    vec3 cell = floor(worldPos - normalize(worldNormal) * 0.01);
    float built = distance(cell + 0.5, Person0.xyz) + 7.0 * fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
    if (built > Reveal.x) {
        discard;
    }
#ifdef CUTOUT
    if (tex.a < 0.5) {
        discard;
    }
#endif
#if defined(CUTOUT) && !defined(FIGURE)
    // a plant or leaf block right in front of the lens is only a wall of giant texels: the whole block of it goes
    if (distance(cell + 0.5, Camera.xyz) < 3.5) {
        discard;
    }
#endif
    vec3 n = normalize(worldNormal);
    vec3 toEye = Camera.xyz - worldPos;
    float dist = length(toEye);
    float skyLight = baked.y * baked.y * (3.0 - 2.0 * baked.y);
#ifdef FIGURE
    vec2 a = vec2(1.0); // a player doesn't stand in their own shade
#else
    vec2 a = personShade(Person0, worldPos) * personShade(Person1, worldPos) * personShade(Person2, worldPos);
#endif

    float facing = clamp(dot(n, Light.xyz), 0.0, 1.0);
    float sun = facing * smoothstep(0.35, 0.8, baked.y);
    if (sun > 0.001) {
        sun *= sunlight(worldPos, n) * a.x;
    }
    // the open sky lights upward faces most, a little bounce comes from below
    float dome = 0.78 + 0.22 * n.y + 0.05 * abs(n.x);
    vec3 light = Ambient.rgb * (Ambient.w + (1.0 - Ambient.w) * skyLight) * dome * a.y;
    light += LightColor.rgb * Light.w * sun;
    float lamp = baked.x * baked.x;
    light += Lamp.rgb * Lamp.w * (lamp * 0.55 + lamp * lamp * 0.65) * (0.9 + 0.1 * a.y);

    vec3 albedo = tex.rgb * vertexColor.rgb;
    float alpha = 1.0;
    vec3 c = albedo * light;
    float shine = max(tex.r, max(tex.g, tex.b));
    c += albedo * baked.z * smoothstep(0.4, 0.95, shine) * 0.9;

#ifdef WATERY
    alpha = tex.a * vertexColor.a;
#endif
    if (baked.w > 0.5) {
        // water: slow ripples, the sky mirrored at a flat angle
        vec3 v = toEye / max(dist, 0.001);
        float w1 = sin(worldPos.x * 1.7 + worldPos.z * 0.9 + Camera.w * 1.1);
        float w2 = sin(worldPos.z * 2.3 - worldPos.x * 1.3 - Camera.w * 0.8);
        float calm = 1.0 / (1.0 + dist * 0.05);
        vec3 wave = normalize(vec3(w1 * 0.05 * calm, 1.0, w2 * 0.05 * calm));
        vec3 r = reflect(-v, wave);
        r.y = abs(r.y);
        float fresnel = 0.04 + 0.72 * pow(1.0 - clamp(dot(v, wave), 0.0, 1.0), 4.0);
        float spark = pow(max(dot(r, Light.xyz), 0.0), 260.0) * Light.w * step(0.5, baked.y);
        c = mix(c, veloSky(r), fresnel * skyLight) + LightColor.rgb * spark * 1.6;
        alpha = max(alpha, fresnel);
#ifndef WATERY
        alpha = 1.0;
#endif
    }

    // bright parts roll off instead of clipping
    c = c * (1.0 + 0.10 * c) / (1.0 + 0.32 * c * c);
    vec3 dir = -toEye / max(dist, 0.001);
    float haze = smoothstep(Horizon.w, Zenith.w, dist);
    c = mix(c, veloSky(vec3(dir.x, max(dir.y, 0.0), dir.z)), haze);
    alpha = mix(alpha, 1.0, haze);
    float fresh = clamp(1.0 - (Reveal.x - built) / 5.0, 0.0, 1.0);
    c = mix(c, vec3(1.0), 0.75 * fresh * fresh);
    fragColor = vec4(c, alpha);
}

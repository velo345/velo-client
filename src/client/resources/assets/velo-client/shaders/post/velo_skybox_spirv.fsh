#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Custom Skybox: wherever the depth buffer still holds its clear value (nothing was drawn there - the sky), the
// pixel becomes the skybox panorama (equirectangular, 2:1) seen in that direction. Terrain, clouds, water, entities and
// the hand stay in front. Per-frame values (camera axes, fov, rotation, opacity...) come from the 14x1 ParamsSampler.

uniform sampler2D InSampler;
uniform sampler2D InDepthSampler;
uniform sampler2D SkySampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float s16(vec2 hl) {
    return (floor(hl.x * 255.0 + 0.5) * 256.0 + floor(hl.y * 255.0 + 0.5)) / 65535.0 * 2.0 - 1.0;
}

// the per-frame values, read once per pixel (each texel holds two) - it was one texelFetch per value
vec4 P[14];

float val(int i) {
    vec4 p = P[i / 2];
    return (i % 2 == 0) ? s16(p.rg) : s16(p.ba);
}

const float PI = 3.14159265;

vec3 hash3(vec3 p) {
    p = fract(p * vec3(443.897, 441.423, 437.195));
    p += dot(p, p.yzx + 19.19);
    return fract((p.xxy + p.yzz) * p.zyx);
}

float hash2(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash2(i), hash2(i + vec2(1.0, 0.0)), f.x), mix(hash2(i + vec2(0.0, 1.0)), hash2(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm2(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 5; i++) {
        v += a * vnoise(p);
        p = p * 2.03 + 7.1;
        a *= 0.5;
    }
    return v;
}

// The moon as a lit sphere: soft maria and craters, the phase's terminator, a darker limb (Velo Shaders' moon).
vec3 moon(vec3 dir, vec3 moonDir, float radius, float phase01, out float coverage) {
    coverage = 0.0;
    // nearly every pixel is far from the moon: one dot product says so before any of the work below
    if (dot(dir, moonDir) < cos(radius * 1.05)) {
        return vec3(0.0);
    }
    vec3 right = normalize(cross(moonDir, vec3(0.0, 0.0, 1.0)));
    vec3 upv = cross(right, moonDir);
    vec2 uv = vec2(dot(dir, right), dot(dir, upv)) / sin(radius);
    float r = length(uv);
    if (r >= 1.0 || dot(dir, moonDir) < 0.0) {
        return vec3(0.0);
    }
    vec3 sphere = vec3(uv, sqrt(1.0 - r * r));
    float phase = phase01 * 2.0 * PI;
    vec3 sunSide = vec3(sin(phase), 0.0, cos(phase));
    float lit = smoothstep(-0.06, 0.12, dot(sphere, sunSide));
    float maria = fbm2(uv * 2.2 + 3.0);
    float craters = fbm2(uv * 7.0 + 11.0);
    float surface = 0.62 + 0.25 * smoothstep(0.35, 0.65, maria) + 0.13 * craters;
    float limb = mix(0.75, 1.0, sphere.z);
    coverage = smoothstep(1.0, 0.94, r);
    return vec3(0.93, 0.95, 1.0) * surface * limb * (lit * 1.2 + 0.035);
}

// Stars drawn per pixel (a panorama can't hold sharp ones): the sky is split like a cube's six faces, each into a grid of
// cells with at most one star, sitting in the middle half of its cell - so no other cell can reach this pixel and only
// one cell is tested (it was 8 cells of a 3D grid: the sky was the most expensive part of a frame, 2026-11-28, as the pass
// covers the whole screen before the world is drawn over it). Each star is a disc about one or two screen pixels wide.
float stars(vec3 dir, float cells, float density, float pxAngle, float time) {
    vec3 a = abs(dir);
    vec2 uv;
    float face;
    if (a.x >= a.y && a.x >= a.z) {
        uv = dir.yz / a.x;
        face = dir.x > 0.0 ? 0.0 : 1.0;
    } else if (a.y >= a.z) {
        uv = dir.xz / a.y;
        face = dir.y > 0.0 ? 2.0 : 3.0;
    } else {
        uv = dir.xy / a.z;
        face = dir.z > 0.0 ? 4.0 : 5.0;
    }
    vec2 cell = floor((uv * 0.5 + 0.5) * cells);
    vec3 h = hash3(vec3(cell, face * 1013.0 + cells));
    if (h.x > density) {
        return 0.0;
    }
    vec3 o = hash3(vec3(cell + 17.0, face * 977.0 + cells));
    vec2 suv = (cell + 0.25 + 0.5 * o.xy) / cells * 2.0 - 1.0;
    vec3 sp;
    if (face < 2.0) {
        sp = vec3(face < 1.0 ? 1.0 : -1.0, suv);
    } else if (face < 4.0) {
        sp = vec3(suv.x, face < 3.0 ? 1.0 : -1.0, suv.y);
    } else {
        sp = vec3(suv, face < 5.0 ? 1.0 : -1.0);
    }
    float ang = length(dir - normalize(sp)); // chord = angle for tiny angles, no acos
    float size = pxAngle * (0.45 + 0.55 * h.y * h.y);
    float b = 0.22 + 0.78 * h.z * h.z * h.z;
    b *= 0.8 + 0.2 * sin(time * (1.5 + 3.0 * h.x) + h.y * 40.0);
    return b * smoothstep(size, size * 0.35, ang);
}

void main() {
    for (int i = 0; i < 14; i++) {
        P[i] = texelFetch(ParamsSampler, ivec2(i, 0), 0);
    }
    vec4 orig = texture(InSampler, texCoord);
    float depth = texture(InDepthSampler, texCoord).r;
    // the clear value is exactly 0 (reversed Z) or 1 - real geometry never lands exactly there
    if (depth > 0.0 && depth < 1.0) {
        fragColor = orig;
        return;
    }
    vec3 right = vec3(val(0), val(1), val(2));
    vec3 up = vec3(val(3), val(4), val(5));
    vec3 fwd = vec3(val(6), val(7), val(8));
    float tanHalf = (val(9) + 1.0) * 2.0;
    float aspect = (val(10) + 1.0) * 2.0;
    float turn = (val(11) + 1.0) * 0.5;
    float opacity = (val(12) + 1.0) * 0.5;
    float keep = (val(13) + 1.0) * 0.5;
    float bright = (val(14) + 1.0) * 0.5;
    float flipY = val(15) > 0.0 ? -1.0 : 1.0;

    vec2 ndc = texCoord * 2.0 - 1.0;
    ndc.y *= flipY;
    vec3 dir = normalize(fwd + ndc.x * tanHalf * aspect * right + ndc.y * tanHalf * up);
    float lon = atan(dir.x, -dir.z) / (2.0 * PI) + 0.5 + turn;
    float lat = asin(clamp(dir.y, -1.0, 1.0));
    vec2 uv = vec2(fract(lon), 0.5 - lat / PI);
    // derivatives of the continuous longitude: fract() jumps 1 -> 0 at one meridian, and the hardware read that jump as a
    // huge texel step there - a thin vertical line through the sky (owner, 2026-11-25)
    vec2 smoothUv = vec2(lon, uv.y);
    vec3 sky = textureGrad(SkySampler, uv, dFdx(smoothUv), dFdy(smoothUv)).rgb;
    // saturation (0..2, 1 = as painted) and tint of the panorama itself - stars, sun and moon keep their own colours
    float saturation = val(23) + 1.0;
    vec3 tint = vec3(val(24), val(25), val(26)) * 0.5 + 0.5;
    sky = max(mix(vec3(dot(sky, vec3(0.299, 0.587, 0.114))), sky, saturation), 0.0) * tint * bright;
    float starAmount = (val(17) + 1.0) * 0.5;
    if (starAmount > 0.0) {
        float time = (val(16) + 1.0) * 30.0;
        float starBright = (val(18) + 1.0) * 0.5;
        // the panorama's turn applies to the stars too
        float a = turn * 2.0 * PI;
        vec3 sd = vec3(dir.x * cos(a) - dir.z * sin(a), dir.y, dir.x * sin(a) + dir.z * cos(a));
        float pxAngle = 2.0 * tanHalf / float(textureSize(InSampler, 0).y);
        float lum = dot(sky, vec3(0.299, 0.587, 0.114));
        float vis = (1.0 - smoothstep(0.12, 0.42, lum)) * smoothstep(-0.08, 0.06, sd.y) * starBright;
        if (vis > 0.0) {
            // probability per cell: a few percent (bright, sparse grid) and a little more on the fine grid (faint)
            float s = stars(sd, 130.0, 0.011 * starAmount, pxAngle, time) + stars(sd, 260.0, 0.0045 * starAmount, pxAngle * 0.7, time) * 0.55;
            vec3 tint = mix(vec3(1.0, 0.9, 0.78), vec3(0.8, 0.88, 1.0), hash3(floor(sd * 220.0)).x);
            sky += tint * s * vis;
        }
    }
    // Sun and moon drawn here, where the game has them (vanilla's are hidden under the panorama; letting their bright
    // pixels through left a ragged, broken moon).
    if (keep > 0.5) {
        vec3 sunDir = normalize(vec3(val(19), val(20), 0.0));
        float above = smoothstep(-0.04, 0.03, dir.y);
        float mu = dot(dir, sunDir);
        // sun disc and glow only near the sun: below mu 0.6 the glow is under 0.0002 (invisible) - skipping it saves two pow()
        if (mu > 0.6) {
            float low = 1.0 - smoothstep(0.0, 0.38, abs(sunDir.y + 0.04));
            vec3 sunColor = mix(vec3(1.0, 0.96, 0.88), vec3(1.0, 0.62, 0.36), low * 0.7);
            float disc = smoothstep(cos(0.045), cos(0.036), mu);
            float glow = pow(mu, 260.0) * 0.32 + pow(mu, 12.0) * 0.06 * (0.4 + low);
            sky += sunColor * (disc * 1.5 + glow) * above;
        }
        vec3 moonDir = -sunDir;
        float cover;
        vec3 m = moon(dir, moonDir, 0.034, (val(21) + 1.0) * 0.5, cover);
        sky = mix(sky, m, cover * above);
        float halo = dot(dir, moonDir);
        if (halo > 0.6) {   // the halo is invisible further out
            sky += vec3(0.55, 0.65, 1.0) * (pow(halo, 180.0) * 0.18 + pow(halo, 24.0) * 0.05) * above * smoothstep(-0.1, 0.2, moonDir.y);
        }
    }
    fragColor = vec4(mix(orig.rgb, sky, opacity), 1.0);
}

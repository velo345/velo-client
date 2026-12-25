#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio, look: color grading, shading, lens and on-screen filters in one pass. The values come from
// ParamsSampler in the order of Look.PARAMS (24 bits per value, -2048..2048; colors as they are).

uniform sampler2D InSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// 0 time (s), 1 seed 0..1 (changes every frame), 2 scale (output height / 1080), 4..7 the video's part of the window
#define AMOUNT P(8)
#define EXPOSURE P(9)
#define CONTRAST P(10)
#define SATURATION P(11)
#define VIBRANCE P(12)
#define TEMP P(13)
#define TINT P(14)
#define HUE P(15)
#define SHADOWS P(16)
#define HIGHLIGHTS P(17)
#define BLACKS P(18)
#define WHITES P(19)
#define GAMMA P(20)
#define FADE P(21)
#define SHADOW_COLOR rgb(22)
#define SHADOW_AMOUNT P(23)
#define MID_COLOR rgb(24)
#define MID_AMOUNT P(25)
#define HIGH_COLOR rgb(26)
#define HIGH_AMOUNT P(27)
#define SHADING P(28)
#define SHADING_SIZE P(29)
#define CLARITY P(30)
#define SHARPEN P(31)
#define BLOOM P(32)
#define BLOOM_FROM P(33)
#define BLOOM_SIZE P(34)
#define RAYS P(35)
#define RAYS_X P(36)
#define RAYS_Y P(37)
#define VIGNETTE P(38)
#define VIGNETTE_SIZE P(39)
#define VIGNETTE_COLOR rgb(40)
#define SPLIT P(41)
#define BULGE P(42)
#define BLUR P(43)
#define FOCUS P(44)
#define BARS P(45)
#define GRAIN P(46)
#define DUST P(47)
#define SCAN P(48)
#define VHS P(49)
#define GLITCH P(50)
#define PIXEL P(51)
#define POSTER P(52)
#define DOTS P(53)
#define OUTLINE P(54)
#define OUTLINE_COLOR rgb(55)
#define INVERT P(56)
#define DUOTONE P(57)
#define DUO_DARK rgb(58)
#define DUO_LIGHT rgb(59)
#define MIRROR P(60)
#define ZOOM P(61)
#define MOVE_X P(62)
#define MOVE_Y P(63)
#define ROTATE P(64)
#define SHAKE P(65)

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

float P(int i) {
    vec3 c = floor(texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 4096.0 - 2048.0;
}

vec3 rgb(int i) {
    return texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb;
}

float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

vec2 origin;
vec2 extent;
float aspect;
vec2 px;

// the picture at a place of the video frame, y down
vec3 at(vec2 uv) {
    vec2 w = origin + clamp(uv, 0.0005, 0.9995) * extent;
    return texture(InSampler, vec2(w.x, 1.0 - w.y)).rgb;
}

vec3 splitAt(vec2 uv, float s) {
    if (s <= 0.0) {
        return at(uv);
    }
    vec2 o = (uv - 0.5) * s;
    return vec3(at(uv + o).r, at(uv).g, at(uv - o).b);
}

vec3 hueTurn(vec3 c, float degrees) {
    float a = radians(degrees);
    vec3 k = vec3(0.57735);
    return c * cos(a) + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - cos(a));
}

vec3 grade(vec3 c) {
    c *= exp2(EXPOSURE);
    c *= vec3(1.0 + TEMP * 0.22, 1.0 - TINT * 0.16, 1.0 - TEMP * 0.26);
    c = c * (1.0 + WHITES * 0.35) + BLACKS * 0.12 * (1.0 - c);
    float l = dot(max(c, 0.0), LUMA);
    float dark = 1.0 - smoothstep(0.0, 0.55, l);
    float light = smoothstep(0.45, 1.0, l);
    c *= 1.0 + SHADOWS * 0.7 * dark + HIGHLIGHTS * 0.45 * light;
    c = max(c, 0.0);
    // contrast as an S curve around middle grey: it can't clip as harshly as a straight line
    vec3 s = clamp(c, 0.0, 1.0);
    if (CONTRAST >= 0.0) {
        c = mix(c, s * s * (3.0 - 2.0 * s), min(CONTRAST * 1.2, 1.0));
        c = (c - 0.45) * (1.0 + CONTRAST * 0.35) + 0.45;
    } else {
        c = mix(c, vec3(0.45), -CONTRAST * 0.7);
    }
    c = pow(max(c, 0.0), vec3(1.0 / max(GAMMA, 0.05)));
    l = dot(c, LUMA);
    float top = max(c.r, max(c.g, c.b));
    float low = min(c.r, min(c.g, c.b));
    float sat = top <= 0.0 ? 0.0 : (top - low) / top;
    c = mix(vec3(l), c, max(0.0, 1.0 + SATURATION + VIBRANCE * (1.0 - sat)));
    if (HUE != 0.0) {
        c = hueTurn(c, HUE);
    }
    c = max(c, 0.0);
    l = clamp(dot(c, LUMA), 0.0, 1.0);
    float wd = (1.0 - l) * (1.0 - l);
    float wh = l * l;
    c = mix(c, c * 0.45 + SHADOW_COLOR * 0.55, wd * SHADOW_AMOUNT);
    c = mix(c, c * (MID_COLOR * 1.6 + 0.2), 4.0 * l * (1.0 - l) * MID_AMOUNT);
    c = mix(c, c * (HIGH_COLOR * 0.8 + 0.35), wh * HIGH_AMOUNT);
    c = mix(c, c * 0.78 + 0.13, FADE);
    return c;
}

void main() {
    origin = vec2(P(4), P(5));
    extent = vec2(P(6), P(7));
    vec2 full = vec2(textureSize(InSampler, 0));
    vec2 uv = (vec2(texCoord.x, 1.0 - texCoord.y) - origin) / extent;
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
        fragColor = vec4(texture(InSampler, texCoord).rgb, 1.0);
        return;
    }
    aspect = full.x * extent.x / (full.y * extent.y);
    float scale = P(2);
    px = scale / (full * extent);
    float time = P(0);
    float seed = P(1);
    vec2 screen = uv;

    // ---- where to look
    if (SHAKE > 0.0) {
        uv += vec2(sin(time * 31.0) + sin(time * 47.3 + 1.0), cos(time * 37.0) + sin(time * 53.1)) * SHAKE * 0.012;
    }
    vec2 c0 = (uv - 0.5) * vec2(aspect, 1.0);
    float turnBy = radians(-ROTATE);
    c0 = vec2(cos(turnBy) * c0.x - sin(turnBy) * c0.y, sin(turnBy) * c0.x + cos(turnBy) * c0.y);
    c0 /= max(ZOOM, 0.05) * (1.0 + SHAKE * 0.05);
    if (BULGE != 0.0) {
        c0 *= 1.0 + BULGE * (dot(c0, c0) - 0.35);
    }
    uv = c0 / vec2(aspect, 1.0) + 0.5 - vec2(MOVE_X, MOVE_Y);
    if (MIRROR > 0.5) {
        uv.x = 1.0 - uv.x;
    }
    bool outside = uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0;
    float split = SPLIT * 0.02;
    if (VHS > 0.0) {
        float roll = fract(time * 0.13);
        float band = smoothstep(0.06, 0.0, abs(uv.y - roll));
        uv.x += (hash(vec2(floor(uv.y * 240.0), floor(time * 24.0))) - 0.5) * VHS * (0.003 + band * 0.035);
        uv.x += sin(uv.y * 9.0 + time * 2.0) * VHS * 0.0012;
        split += VHS * 0.004;
    }
    if (GLITCH > 0.0) {
        float beat = floor(time * 14.0);
        float row = floor(uv.y * 22.0 + hash(vec2(beat, 1.0)) * 9.0);
        float h = hash(vec2(row, beat));
        float on = step(1.0 - GLITCH * 0.45, h) * step(0.35, hash(vec2(beat, 7.0)));
        uv.x += on * (hash(vec2(row, beat + 3.0)) - 0.5) * 0.22 * GLITCH;
        split += on * 0.02 * GLITCH;
    }
    if (PIXEL > 1.01) {
        vec2 cell = px * PIXEL;
        uv = (floor(uv / cell) + 0.5) * cell;
    }

    // ---- the picture and its surroundings
    vec3 raw = at(uv);
    vec3 c = splitAt(uv, split);
    float edge = smoothstep(0.25, 0.75, length((screen - 0.5) * vec2(aspect, 1.0)) / (0.5 * max(aspect, 1.0)));
    float blur = max(BLUR, FOCUS * edge);
    float jitter = hash(gl_FragCoord.xy + seed * 61.0);
    if (blur > 0.002) {
        vec3 sum = c;
        for (int i = 0; i < 28; i++) {
            float a = (float(i) + jitter) * 2.39996;
            sum += splitAt(uv + vec2(cos(a), sin(a)) * sqrt((float(i) + 0.5) / 28.0) * blur * 34.0 * px, split);
        }
        c = sum / 29.0;
        raw = c;
    }
    if (SHADING > 0.0 || CLARITY != 0.0) {
        // brightness against the surroundings: corners, folds and undersides sink, edges facing the light come out
        float mid = dot(raw, LUMA);
        float near = 0.0;
        float occ = 0.0;
        for (int i = 0; i < 20; i++) {
            float a = (float(i) + jitter) * 2.39996;
            float l = dot(at(uv + vec2(cos(a), sin(a)) * sqrt((float(i) + 0.5) / 20.0) * SHADING_SIZE * px), LUMA);
            near += l;
            occ += clamp((l - mid) * 3.0, 0.0, 1.0);
        }
        near /= 20.0;
        occ /= 20.0;
        float lower = dot(at(uv + vec2(0.35, 0.8) * SHADING_SIZE * 0.4 * px), LUMA);
        float relief = clamp((mid - lower) * 1.5, -0.35, 0.35);
        c *= 1.0 - SHADING * occ * 0.75;
        c *= 1.0 + SHADING * relief;
        c *= 1.0 - SHADING * 0.28 * (1.0 - smoothstep(0.0, 0.5, mid));
        c += c * CLARITY * clamp((mid - near) * 2.2, -0.5, 0.5);
    }
    if (SHARPEN > 0.0) {
        vec3 round = (at(uv + vec2(px.x, 0.0)) + at(uv - vec2(px.x, 0.0)) + at(uv + vec2(0.0, px.y)) + at(uv - vec2(0.0, px.y))) * 0.25;
        c += clamp((raw - round) * SHARPEN * 1.6, -0.25, 0.25);
    }
    if (BLOOM > 0.0) {
        vec3 sum = vec3(0.0);
        float weight = 0.0;
        for (int i = 0; i < 40; i++) {
            float f = (float(i) + jitter) / 40.0;
            float a = (float(i) + jitter) * 2.39996;
            vec3 s = at(uv + vec2(cos(a), sin(a)) * f * BLOOM_SIZE * px);
            float w = exp(-f * f * 2.5) * (0.3 + f);
            float l = max(s.r, max(s.g, s.b));
            sum += s * smoothstep(BLOOM_FROM - 0.12, BLOOM_FROM + 0.2, l) * w;
            weight += w;
        }
        vec3 glow = sum / weight * BLOOM * 1.5;
        c = 1.0 - (1.0 - clamp(c, 0.0, 1.0)) * (1.0 - clamp(glow, 0.0, 1.0));
    }
    if (RAYS > 0.0) {
        vec2 from = vec2(RAYS_X, RAYS_Y);
        vec3 sum = vec3(0.0);
        for (int i = 0; i < 32; i++) {
            float f = (float(i) + jitter) / 32.0;
            vec3 s = at(mix(uv, from, f * 0.85));
            sum += s * smoothstep(0.6, 1.0, dot(s, LUMA)) * (1.0 - f);
        }
        c += sum / 16.0 * RAYS;
    }

    vec3 plain = c;
    c = grade(c);
    if (INVERT > 0.0) {
        c = mix(c, 1.0 - clamp(c, 0.0, 1.0), INVERT);
    }
    if (POSTER > 1.0) {
        c = floor(clamp(c, 0.0, 1.0) * (POSTER - 0.01)) / max(1.0, POSTER - 1.0);
        c = min(c, 1.0);
    }
    if (DUOTONE > 0.0) {
        c = mix(c, mix(DUO_DARK, DUO_LIGHT, clamp(dot(c, LUMA), 0.0, 1.0)), DUOTONE);
    }
    if (OUTLINE > 0.0) {
        vec2 o = px * 1.4;
        vec3 gx = at(uv + vec2(o.x, 0.0)) - at(uv - vec2(o.x, 0.0));
        vec3 gy = at(uv + vec2(0.0, o.y)) - at(uv - vec2(0.0, o.y));
        float e = sqrt(dot(gx, gx) + dot(gy, gy));
        c = mix(c, OUTLINE_COLOR, smoothstep(0.12, 0.4, e) * OUTLINE);
    }
    if (DOTS > 0.0) {
        vec2 g = mat2(0.7071, -0.7071, 0.7071, 0.7071) * (screen / px) / 6.0;
        float r = length(fract(g) - 0.5);
        float want = sqrt(1.0 - clamp(dot(c, LUMA), 0.0, 1.0)) * 0.62;
        c *= 1.0 - DOTS * 0.55 * smoothstep(want, want - 0.12, r);
    }
    c = mix(plain, c, AMOUNT);

    // ---- on top of the picture
    if (SCAN > 0.0) {
        c *= 1.0 - SCAN * 0.45 * (0.5 + 0.5 * cos(screen.y / px.y * 3.14159265 * 0.66));
    }
    if (GRAIN > 0.0) {
        float n = hash(floor(screen / px * 0.75) + vec2(seed * 913.0, seed * 377.0)) - 0.5;
        c += n * GRAIN * 0.42 * (1.0 - 0.6 * clamp(dot(c, LUMA), 0.0, 1.0));
    }
    if (VHS > 0.0) {
        float line = hash(vec2(floor(screen.y * 300.0), floor(time * 30.0)));
        c += step(0.9975, line) * VHS * 0.5 * hash(vec2(floor(screen.x * 60.0), line));
    }
    if (DUST > 0.0) {
        float beat = floor(time * 12.0);
        float x = hash(vec2(beat, 3.0));
        c += DUST * 0.3 * smoothstep(1.6 * px.x, 0.0, abs(screen.x - x)) * step(0.55, hash(vec2(beat, 5.0)));
        for (int i = 0; i < 5; i++) {
            vec2 spot = vec2(hash(vec2(beat, float(i) + 11.0)), hash(vec2(beat, float(i) + 29.0)));
            float r = length((screen - spot) * vec2(aspect, 1.0)) / (0.0015 + 0.004 * hash(spot));
            c = mix(c, vec3(hash(spot * 3.0) > 0.5 ? 0.9 : 0.05), DUST * smoothstep(1.0, 0.6, r));
        }
    }
    if (VIGNETTE > 0.0) {
        float d = length((screen - 0.5) * vec2(mix(1.0, aspect, 0.5), 1.0)) * 1.25;
        c = mix(c, VIGNETTE_COLOR, VIGNETTE * smoothstep(VIGNETTE_SIZE * 0.75, VIGNETTE_SIZE * 0.75 + 0.6, d));
    }
    if (outside) {
        c = vec3(0.0);
    }
    if (screen.y < BARS * 0.5 || screen.y > 1.0 - BARS * 0.5) {
        c = vec3(0.0);
    }
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}

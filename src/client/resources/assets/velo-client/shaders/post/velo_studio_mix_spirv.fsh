#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio, mixing: puts one layer (a picture, a text, another video) over the frame, or runs a transition
// between two pictures. Values come from ParamsSampler, one per pixel (StudioPass.put): 24 bits, -2048..2048.

uniform sampler2D InSampler;
uniform sampler2D LayerASampler;
uniform sampler2D LayerBSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;

float P(int i) {
    vec3 c = floor(texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 4096.0 - 2048.0;
}

vec3 rgb(int i) {
    return texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb;
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

vec2 turn(vec2 p, float degrees) {
    float a = radians(degrees);
    return vec2(cos(a) * p.x - sin(a) * p.y, sin(a) * p.x + cos(a) * p.y);
}

float aspect;

// ---- transition: side 0 = outgoing, 1 = incoming; source 0 = the frame, 1 = layer A, 2 = layer B, 3 / 4 = the same
// two, but holding copies of the whole window

vec3 source(int src, vec2 uv, float mirror) {
    if (mirror > 0.5) {
        uv = 1.0 - abs(1.0 - mod(uv, 2.0));
    } else if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
        return vec3(0.0);
    }
    if (src == 0 || src > 2) {
        vec2 w = vec2(P(4), P(5)) + clamp(uv, 0.0005, 0.9995) * vec2(P(6), P(7));
        w.y = 1.0 - w.y;
        return src == 0 ? texture(InSampler, w).rgb : src == 3 ? texture(LayerASampler, w).rgb : texture(LayerBSampler, w).rgb;
    }
    return src == 1 ? texture(LayerASampler, uv).rgb : texture(LayerBSampler, uv).rgb;
}

vec3 side(int src, int at, vec2 uv, float mirror, float split, float whip, vec2 whipDir) {
    vec2 c = (uv - 0.5 - vec2(P(at), P(at + 1))) * vec2(aspect, 1.0);
    c = turn(c, -P(at + 3)) / max(0.01, P(at + 2));
    float warp = P(at + 6);
    if (warp != 0.0) {
        c = turn(c, degrees(warp * exp(-dot(c, c) * 3.0)));
    }
    vec2 q = c / vec2(aspect, 1.0) + 0.5;
    float blur = P(at + 4);
    vec3 sum = vec3(0.0);
    if (blur > 0.003 || whip > 0.003) {
        float jitter = hash(gl_FragCoord.xy) - 0.5;
        for (int i = 0; i < 20; i++) {
            float f = (float(i) + 0.5 + jitter) / 20.0;
            float a = float(i) * 2.39996 + jitter;
            vec2 o = vec2(cos(a), sin(a)) * sqrt(f) * blur * 0.05 / vec2(aspect, 1.0) + whipDir * (f - 0.5) * whip * 0.5;
            sum += vec3(source(src, q + o + vec2(split, 0.0), mirror).r, source(src, q + o, mirror).g, source(src, q + o - vec2(split, 0.0), mirror).b);
        }
        sum /= 20.0;
    } else {
        sum = vec3(source(src, q + vec2(split, 0.0), mirror).r, source(src, q, mirror).g, source(src, q - vec2(split, 0.0), mirror).b);
    }
    return sum * P(at + 5);
}

// 0..1 for every pixel: the progress at which the incoming picture shows there
float shape(int wipe, vec2 uv, float angle, float count) {
    vec2 c = (uv - 0.5) * vec2(aspect, 1.0);
    float corner = length(vec2(aspect, 1.0)) * 0.5;
    if (wipe == 1) {
        vec2 d = vec2(cos(radians(angle)), sin(radians(angle)));
        float reach = (abs(d.x) + abs(d.y)) * 0.5;
        return dot(uv - 0.5, d) / (2.0 * reach) + 0.5;
    }
    if (wipe == 2) {
        return length(c) / corner;
    }
    if (wipe == 3) {
        return fract(atan(c.x, -c.y) / (2.0 * PI) + 1.0 - angle / 360.0);
    }
    if (wipe == 4) {
        vec2 d = vec2(cos(radians(angle)), sin(radians(angle)));
        return fract(dot(uv, d) * count);
    }
    if (wipe == 5) {
        vec2 cell = floor(uv * vec2(floor(count * aspect), count));
        return mod(cell.x + cell.y, 2.0) * 0.5 + fract(uv.x * floor(count * aspect)) * 0.5;
    }
    if (wipe == 6) {
        return hash(floor(gl_FragCoord.xy / 2.0));
    }
    if (wipe == 7) {
        return (abs(c.x) + abs(c.y)) / (0.5 * aspect + 0.5);
    }
    if (wipe == 8) {
        return hash(floor(uv * vec2(floor(count * aspect), count)) + 3.7);
    }
    if (wipe == 9) {
        float a = atan(c.x, -c.y);
        float k = abs(fract(a * 5.0 / (2.0 * PI) + 0.5) - 0.5) * 2.0;
        return length(c) * mix(0.42, 1.0, k) / corner;
    }
    if (wipe == 10) {
        vec2 h = vec2(abs(c.x), -c.y + 0.12) * 1.1;
        float a = atan(h.x, h.y) / PI;
        float r = (13.0 * a - 22.0 * a * a + 10.0 * a * a * a) / (6.0 - 5.0 * a);
        return length(h) / max(0.12, r) * 0.22 / corner;
    }
    if (wipe == 11) {
        float n = noise(c * count) * 0.6 + noise(c * count * 2.7) * 0.3 + noise(c * count * 7.0) * 0.1;
        return clamp(length(c) / corner * 0.55 + n * 0.5, 0.0, 1.0);
    }
    return 0.5;
}

vec3 transition(vec2 uv) {
    int at = 12;
    int wipe = int(P(at) + 0.5);
    float progress = P(at + 1);
    float soft = P(at + 2);
    float angle = P(at + 3);
    float count = max(1.0, P(at + 4));
    int fx = at + 19;
    float split = P(fx) * 0.03;
    float glitch = P(fx + 1);
    float shake = P(fx + 2);
    float pixel = P(fx + 3);
    float seed = P(3);
    if (pixel > 0.001) {
        float n = mix(400.0, 9.0, pow(pixel, 0.35));
        vec2 grid = vec2(n * aspect, n);
        uv = (floor(uv * grid) + 0.5) / grid;
    }
    uv += vec2(sin(seed * 71.0), cos(seed * 53.0)) * shake * 0.03;
    if (glitch > 0.001) {
        float row = floor(uv.y * 26.0 + floor(seed * 20.0) * 7.0);
        float h = hash(vec2(row, floor(seed * 20.0)));
        uv.x += step(1.0 - glitch * 0.6, h) * (hash(vec2(row, 9.0)) - 0.5) * glitch * 0.35;
        split += step(0.7, h) * glitch * 0.02;
    }
    float whip = P(fx + 6);
    float mirror = P(fx + 7);
    vec2 dir = vec2(cos(radians(angle)), sin(radians(angle)));
    float m;
    if (wipe == 0) {
        m = progress;
    } else {
        float edge = max(soft, 0.0015);
        float s = clamp(shape(wipe, uv, angle, count), 0.0, 1.0);
        m = clamp((progress * (1.0 + edge) - s) / edge, 0.0, 1.0);
    }
    vec3 c = vec3(0.0);
    if (m < 0.999) {
        c += side(int(P(1) + 0.5), at + 5, uv, mirror, split, whip, dir) * (1.0 - m);
    }
    if (m > 0.001) {
        c += side(int(P(2) + 0.5), at + 12, uv, mirror, split, whip, dir) * m;
    }
    return mix(c, rgb(fx + 5), clamp(P(fx + 4), 0.0, 1.0));
}

// ---- one layer over the frame

vec3 blend(vec3 under, vec3 over, int mode) {
    if (mode == 1) return min(under + over, 1.0);
    if (mode == 2) return under * over;
    if (mode == 3) return 1.0 - (1.0 - under) * (1.0 - over);
    if (mode == 4) return mix(2.0 * under * over, 1.0 - 2.0 * (1.0 - under) * (1.0 - over), step(0.5, under));
    if (mode == 5) return abs(under - over);
    return over;
}

vec3 layer(vec2 uv, vec3 under) {
    // 12 centre x, 13 centre y, 14 width, 15 height (of the frame's height), 16 rotation, 17 opacity, 18 blend,
    // 19 corner radius, 20 crop left, 21 top, 22 right, 23 bottom, 24 green screen, 25 its color, 26 brightness,
    // 27 saturation, 28 flip, 29 tilt x, 30 tilt y, 31 premultiplied, 32 blur (of the frame's height)
    vec2 c = (uv - vec2(P(12), P(13))) * vec2(aspect, 1.0);
    c = turn(c, -P(16));
    vec2 size = vec2(P(14), P(15));
    // tilt: a cheap perspective, the far side gets smaller
    float persp = 1.0 + dot(c / max(size, vec2(0.0001)), vec2(P(29), P(30)));
    if (persp < 0.05) {
        return under;
    }
    vec2 q = c * persp / size + 0.5;
    if (P(28) > 0.5) {
        q.x = 1.0 - q.x;
    }
    vec2 lo = vec2(P(20), P(21));
    vec2 hi = 1.0 - vec2(P(22), P(23));
    // rounded box in units of the frame's height, one pixel of smoothing
    vec2 half_ = (hi - lo) * size * 0.5;
    vec2 d = abs((q - (lo + hi) * 0.5) * size) - half_;
    float r = min(P(19), min(half_.x, half_.y));
    vec2 k = d + r;
    float dist = length(max(k, 0.0)) + min(max(k.x, k.y), 0.0) - r;
    float px = 1.0 / float(textureSize(InSampler, 0).y);
    float cover = clamp(0.5 - dist / px, 0.0, 1.0);
    if (cover <= 0.0) {
        return under;
    }
    vec4 t = texture(LayerASampler, clamp(q, 0.0, 1.0));
    if (P(31) < 0.5) {
        t.rgb *= t.a;
    }
    float blur = P(32);
    if (blur > 0.0005) {
        float jitter = hash(gl_FragCoord.xy);
        t = vec4(0.0);
        for (int i = 0; i < 28; i++) {
            float turnBy = (float(i) + jitter) * 2.39996;
            vec2 o = q + vec2(cos(turnBy), sin(turnBy)) * sqrt((float(i) + 0.5) / 28.0) * blur / size;
            vec4 s = texture(LayerASampler, clamp(o, 0.0, 1.0));
            if (P(31) < 0.5) {
                s.rgb *= s.a;
            }
            t += s / 28.0;
        }
    }
    float a = t.a;
    vec3 col = a > 0.0 ? min(t.rgb / a, 1.0) : vec3(0.0);
    float key = P(24);
    if (key > 0.0) {
        vec3 kc = rgb(25);
        float kd = length((col - dot(col, vec3(0.333))) - (kc - dot(kc, vec3(0.333))));
        a *= smoothstep(key * 0.7, key * 0.7 + 0.12, kd);
    }
    col = mix(vec3(dot(col, vec3(0.2126, 0.7152, 0.0722))), col, P(27)) * P(26);
    col = clamp(col, 0.0, 1.0);
    return mix(under, blend(under, col, int(P(18) + 0.5)), a * cover * clamp(P(17), 0.0, 1.0));
}

// The editor: the finished frame shrunk into its preview (12 x, 13 y, 14 width, 15 height in the window), 16 the colour around it
vec3 fit(vec2 uv) {
    vec2 q = (uv - vec2(P(12), P(13))) / vec2(P(14), P(15));
    if (q.x < 0.0 || q.x > 1.0 || q.y < 0.0 || q.y > 1.0) {
        return rgb(16);
    }
    vec2 px = 0.25 * vec2(P(6), P(7)) / vec2(P(14), P(15)) / vec2(textureSize(InSampler, 0));
    vec2 w = vec2(P(4), P(5)) + clamp(q, 0.001, 0.999) * vec2(P(6), P(7));
    w.y = 1.0 - w.y;
    return (texture(InSampler, w + px).rgb + texture(InSampler, w - px).rgb + texture(InSampler, w + vec2(px.x, -px.y)).rgb
            + texture(InSampler, w + vec2(-px.x, px.y)).rgb) * 0.25;
}

void main() {
    vec2 size = vec2(textureSize(InSampler, 0));
    aspect = size.x / size.y;
    vec2 uv = vec2(texCoord.x, 1.0 - texCoord.y);
    // the part of the window that ends up in the video: 4 x, 5 y, 6 width, 7 height
    vec2 f = (uv - vec2(P(4), P(5))) / vec2(P(6), P(7));
    vec3 under = texture(InSampler, texCoord).rgb;
    aspect = aspect * P(6) / P(7);
    if (P(0) > 1.5) {
        fragColor = vec4(fit(uv), 1.0);
    } else if (P(0) < 0.5) {
        fragColor = vec4(layer(f, under), 1.0);
    } else if (f.x < 0.0 || f.x > 1.0 || f.y < 0.0 || f.y > 1.0) {
        fragColor = vec4(under, 1.0);
    } else {
        fragColor = vec4(transition(f), 1.0);
    }
}

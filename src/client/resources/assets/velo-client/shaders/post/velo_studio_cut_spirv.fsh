#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio: lifts players off the world - a new background, layers behind them, an outline, glow and shadow.
// Stages: 0 who is it (from the depth with and without them), 1 and 2 how far to their edge (along the rows, then the
// columns), 3 the background, 4 everything together. Values as in velo_studio_mix, lengths in pixels.

uniform sampler2D InSampler;
uniform sampler2D FrameSampler;
uniform sampler2D DataSampler;
uniform sampler2D DepthSampler;
uniform sampler2D BeforeSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float P(int i) {
    vec3 c = floor(texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 4096.0 - 2048.0;
}

vec3 C(int i) {
    return texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb;
}

vec3 V(int i) {
    return vec3(P(i), P(i + 1), P(i + 2));
}

float far24(vec3 rgb) {
    vec3 c = floor(rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 16777215.0 * 1024.0;
}

vec3 pack2(vec2 v) {
    vec2 n = floor(clamp(v, 0.0, 1.0) * 4095.0 + 0.5);
    float hi = floor(n.x / 16.0);
    float lo = n.x - hi * 16.0;
    float up = floor(n.y / 256.0);
    return vec3(hi, lo * 16.0 + up, n.y - up * 256.0) / 255.0;
}

vec2 unpack2(vec3 rgb) {
    vec3 c = floor(rgb * 255.0 + 0.5);
    float lo = floor(c.g / 16.0);
    return vec2(c.r * 16.0 + lo, (c.g - lo * 16.0) * 256.0 + c.b) / 4095.0;
}

ivec2 size;
float reach;

// signed: how far outside the edge (below 0: inside)
float edgeAt(ivec2 at) {
    vec2 d = unpack2(texelFetch(DataSampler, clamp(at, ivec2(0), size - 1), 0).rgb) * reach;
    return d.x > 0.0 ? d.x - 0.5 : 0.5 - d.y;
}

float edge(ivec2 at) {
    float m = edgeAt(at);
    if (abs(m) > 4.0) {
        return m;
    }
    return m * 0.25 + (edgeAt(at + ivec2(1, 0)) + edgeAt(at - ivec2(1, 0)) + edgeAt(at + ivec2(0, 1)) + edgeAt(at - ivec2(0, 1))) * 0.125
        + (edgeAt(at + ivec2(1, 1)) + edgeAt(at - ivec2(1, 1)) + edgeAt(at + ivec2(1, -1)) + edgeAt(at - ivec2(1, -1))) * 0.0625;
}

float grey(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// 0..1 along a direction over the frame
float along(float degrees) {
    vec2 f = (vec2(texCoord.x, 1.0 - texCoord.y) - vec2(P(4), P(5))) / vec2(P(6), P(7)) - 0.5;
    float a = radians(degrees);
    vec2 d = vec2(cos(a), sin(a));
    return clamp(dot(f, d) / (abs(d.x) + abs(d.y)) + 0.5, 0.0, 1.0);
}

void who(ivec2 at) {
    float after = far24(texelFetch(DepthSampler, at, 0).rgb);
    float before = P(1) > 0.5 ? far24(texelFetch(BeforeSampler, at, 0).rgb) : 1024.0;
    bool is = after < 1000.0 && after < before * 0.998 - 0.01;
    int n = int(P(2) + 0.5);
    if (is && n > 0) {
        vec2 q = vec2(texCoord.x, 1.0 - texCoord.y) * 2.0 - 1.0;
        vec3 p = (V(79) + q.x * V(73) - q.y * V(76)) / 256.0 * after;
        is = false;
        for (int i = 0; i < 32; i++) {
            if (i >= n) {
                break;
            }
            vec3 b = p - V(88 + i * 5);
            if (length(b.xz) < P(91 + i * 5) && b.y > -0.35 && b.y < P(92 + i * 5)) {
                is = true;
                break;
            }
        }
    }
    fragColor = vec4(is ? vec3(1.0) : vec3(0.0), 1.0);
}

// every pixel close by, further away with growing gaps
float gap(int i) {
    float k = float(i);
    float more = max(0.0, k - 32.0) / 64.0;
    return floor(k + max(0.0, reach - 96.0) * more * more);
}

void rows(ivec2 at) {
    bool is = texelFetch(InSampler, at, 0).r > 0.5;
    float d = reach;
    for (int i = 1; i <= 96; i++) {
        float k = gap(i);
        if (k >= reach) {
            break;
        }
        int o = int(k);
        bool a = texelFetch(InSampler, ivec2(max(0, at.x - o), at.y), 0).r > 0.5;
        bool b = texelFetch(InSampler, ivec2(min(size.x - 1, at.x + o), at.y), 0).r > 0.5;
        if (a != is || b != is) {
            d = k;
            break;
        }
    }
    fragColor = vec4(pack2((is ? vec2(0.0, d) : vec2(d, 0.0)) / reach), 1.0);
}

void columns(ivec2 at) {
    vec2 best = unpack2(texelFetch(InSampler, at, 0).rgb) * reach;
    vec2 sq = best * best;
    for (int i = 1; i <= 96; i++) {
        float k = gap(i);
        if (k >= reach || k * k >= max(sq.x, sq.y)) {
            break;
        }
        int o = int(k);
        vec2 a = unpack2(texelFetch(InSampler, ivec2(at.x, max(0, at.y - o)), 0).rgb) * reach;
        vec2 b = unpack2(texelFetch(InSampler, ivec2(at.x, min(size.y - 1, at.y + o)), 0).rgb) * reach;
        sq = min(sq, min(a * a, b * b) + k * k);
    }
    fragColor = vec4(pack2(sqrt(sq) / reach), 1.0);
}

vec3 behind(ivec2 at) {
    vec2 px = 1.0 / vec2(size);
    if (P(17) > 1.5) {
        // see-through: the usual checks
        vec2 q = floor(vec2(at) / (P(7) * float(size.y) / 54.0));
        return vec3(mod(q.x + q.y, 2.0) < 0.5 ? 0.24 : 0.3);
    }
    if (P(17) > 0.5) {
        return mix(C(18), C(19), along(P(20)));
    }
    float r = P(11);
    if (r < 0.5) {
        return texelFetch(InSampler, at, 0).rgb;
    }
    // spread over the disc like sunflower seeds; the ones who are cut out never smear into it
    bool aware = P(12) > 0.5;
    vec3 sum = vec3(0.0);
    float n = 0.0001;
    float turn = fract(sin(dot(vec2(at), vec2(12.9898, 78.233))) * 43758.5453) * 6.2832;
    for (int i = 0; i < 110; i++) {
        float k = (float(i) + 0.5) / 110.0;
        float a = float(i) * 2.39996 + turn;
        vec2 to = texCoord + vec2(cos(a), sin(a)) * sqrt(k) * r * px;
        float w = 1.0 - k * 0.7;
        if (aware && edgeAt(ivec2(to * vec2(size))) < 1.5) {
            w *= 0.0005;
        }
        sum += textureLod(InSampler, clamp(to, px, 1.0 - px), 0.0).rgb * w;
        n += w;
    }
    return sum / n;
}

vec3 own(ivec2 at) {
    // the closest pixel that is really theirs
    vec3 c = texelFetch(FrameSampler, at, 0).rgb;
    if (edgeAt(at) < 0.0) {
        return c;
    }
    float best = 100.0;
    for (int y = -3; y <= 3; y++) {
        for (int x = -3; x <= 3; x++) {
            float d = float(x * x + y * y);
            ivec2 p = clamp(at + ivec2(x, y), ivec2(0), size - 1);
            if (d < best && edgeAt(p) < 0.0) {
                best = d;
                c = texelFetch(FrameSampler, p, 0).rgb;
            }
        }
    }
    return c;
}

float cover(float d, float soft) {
    return smoothstep(0.0, 1.0, clamp(0.5 - d / max(1.0, soft), 0.0, 1.0));
}

void together(ivec2 at) {
    vec3 c = texelFetch(InSampler, at, 0).rgb;
    float d = edge(at) - P(9);
    float line = P(21);
    float ring = P(26);
    float end = line + ring;
    if (P(31) > 0.001) {
        float s = edge(at - ivec2(floor(vec2(P(32), -P(33)) + 0.5))) - P(9) - end;
        c = mix(c, C(35), cover(s - P(34) * 0.3, P(34) * 1.6) * P(31));
    }
    if (P(28) > 0.001) {
        float g = clamp(1.0 - max(0.0, d - end) / P(29), 0.0, 1.0);
        g = g * g * (0.35 + 0.65 * g) * P(28);
        c = mix(c, C(30), min(1.0, g));
        // the brightest part goes towards white, as light does
        c += (1.0 - c) * C(30) * clamp(g - 0.8, 0.0, 1.0) * 0.6;
    }
    if (ring > 0.05) {
        c = mix(c, C(27), cover(d - end, 1.0) * min(1.0, ring));
    }
    if (line > 0.05) {
        c = mix(c, mix(C(22), C(23), along(P(24))), cover(d - line, 1.0 + P(25) * 2.0) * min(1.0, line));
    }
    float a = cover(d, max(1.4, P(10) * 2.0));
    if (a > 0.0) {
        vec3 o = own(at);
        o = mix(vec3(grey(o)), o, P(38));
        o = (o - 0.5) * P(37) + 0.5;
        o = max(vec3(0.0), o * P(36));
        o += C(40) * P(39) * exp(min(0.0, d) / P(41) * 2.5);
        c = mix(c, clamp(o, 0.0, 1.0), a);
    }
    fragColor = vec4(c, 1.0);
}

void main() {
    size = textureSize(InSampler, 0);
    ivec2 at = ivec2(clamp(texCoord * vec2(size), vec2(0.0), vec2(size) - 1.0));
    reach = P(8);
    int stage = int(P(0) + 0.5);
    if (stage == 0) {
        who(at);
    } else if (stage == 1) {
        rows(at);
    } else if (stage == 2) {
        columns(at);
    } else if (stage == 3) {
        vec3 c = behind(at);
        c = max(vec3(0.0), mix(vec3(grey(c)), c, P(14)) * P(13));
        c = mix(c, C(16) * (0.25 + grey(c) * 1.1), P(15));
        fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
    } else {
        together(at);
    }
}

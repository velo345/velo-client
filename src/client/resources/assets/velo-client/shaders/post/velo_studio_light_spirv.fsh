#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio: light from something the studio put into the world (a glowing 3D text, a lamp of any kind) on everything
// around it, its beam in the air, and a text's shadow. Values as in velo_studio_mix.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D ShapeSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float P(int i) {
    vec3 c = floor(texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 4096.0 - 2048.0;
}

vec3 V(int i) {
    return vec3(P(i), P(i + 1), P(i + 2));
}

float away(vec2 w) {
    vec2 size = vec2(textureSize(DepthSampler, 0));
    ivec2 at = ivec2(clamp(vec2(w.x, 1.0 - w.y) * size, vec2(0.0), size - 1.0));
    vec3 c = floor(texelFetch(DepthSampler, at, 0).rgb * 255.0 + 0.5);
    return max(0.05, (c.r * 65536.0 + c.g * 256.0 + c.b) / 16777215.0 * 1024.0);
}

vec3 right;
vec3 up;
vec3 forward;

vec3 seen(vec2 w) {
    vec2 q = w * 2.0 - 1.0;
    return (forward + q.x * right - q.y * up) * away(w);
}

// the side whose neighbour is closest: right up to an edge
vec3 slope(vec3 at, vec3 a, vec3 b) {
    vec3 u = a - at;
    vec3 v = at - b;
    return dot(u, u) < dot(v, v) ? u : v;
}

vec3 middle;
vec3 normal;
vec3 across;
vec3 upward;
float scale;
float deep;

float shape(vec3 at) {
    vec2 q = (vec2(dot(at - middle, across), dot(at - middle, upward)) / scale - vec2(P(25), P(26))) / vec2(P(27), P(28));
    if (abs(q.x) > 1.0 || abs(q.y) > 1.0) {
        return 0.0;
    }
    return texture(ShapeSampler, vec2(q.x * 0.5 + 0.5, 0.5 - q.y * 0.5) * vec2(P(33), P(34))).a;
}

// ---- lamps: 0 point (or a line, with half_), 1 spot, 2 area, 3 tube, 4 sun ----

float kind;
float reach;
float core;

float hash(vec2 q) {
    return fract(sin(dot(q, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 q) {
    vec2 i = floor(q);
    vec2 f = fract(q);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

// what is in front of a spot; q = -1..1 across its cone
vec3 pattern(vec2 q) {
    float which = P(44);
    if (which < 0.5) {
        return vec3(1.0);
    }
    float a = P(45);
    q = mat2(cos(a), -sin(a), sin(a), cos(a)) * q / max(0.05, P(46));
    if (which < 1.5) {
        if (abs(q.x) > 1.0 || abs(q.y) > 1.0) {
            return vec3(0.0);
        }
        vec4 c = textureLod(ShapeSampler, vec2(q.x * 0.5 + 0.5, 0.5 - q.y * 0.5) * vec2(P(33), P(34)), 0.0);
        return c.rgb * c.a;
    }
    float v;
    if (which < 2.5) {
        vec2 b = abs(q);
        v = (1.0 - smoothstep(0.66, 0.7, max(b.x, b.y))) * smoothstep(0.04, 0.08, min(b.x, b.y));
    } else if (which < 3.5) {
        v = smoothstep(0.2, 0.3, abs(fract(q.y * 4.0) - 0.5) * 2.0 * 0.8);
    } else if (which < 4.5) {
        v = 1.0 - smoothstep(0.24, 0.32, length(fract(q * 3.0) - 0.5));
    } else if (which < 5.5) {
        float w = atan(q.x, q.y) * 5.0 / 6.2831853;
        w = abs(fract(w + 0.5) - 0.5) * 2.0;
        v = 1.0 - smoothstep(-0.02, 0.03, length(q) - mix(0.75, 0.3, w));
    } else if (which < 6.5) {
        v = smoothstep(0.35, 0.55, abs(fract(length(q) * 3.0) - 0.5) * 2.0);
    } else {
        v = smoothstep(0.42, 0.6, noise(q * 4.0 + 7.0) * 0.65 + noise(q * 9.0) * 0.35);
    }
    return vec3(v);
}

// what a lamp sends to a place in the air, and where from
vec3 sent(vec3 at, out vec3 to) {
    if (kind > 3.5) {
        to = -normal * 1000.0;
        return vec3(1.0);
    }
    vec3 v = at - middle;
    vec3 from = middle;
    if (kind > 1.5 && kind < 2.5) {
        from += across * clamp(dot(v, across), -P(39), P(39)) + upward * clamp(dot(v, upward), -P(40), P(40));
    } else {
        vec3 half_ = V(12);
        float l2 = dot(half_, half_);
        from += half_ * (l2 < 1.0e-6 ? 0.0 : clamp(dot(v, half_) / l2, -1.0, 1.0));
    }
    to = from - at;
    float d = length(to);
    float edge = clamp(1.0 - pow(d / reach, 4.0), 0.0, 1.0);
    vec3 fall = vec3(edge * edge / (1.0 + d * d / (core * core)));
    if (kind > 0.5 && kind < 1.5) {
        float along = dot(v, normal);
        fall *= smoothstep(P(37), P(38), along / max(d, 1.0e-3));
        if (fall.r > 0.0) {
            fall *= pattern(vec2(dot(v, across), dot(v, upward)) / max(1.0e-3, along * P(47)));
        }
    } else if (kind > 1.5 && kind < 2.5) {
        fall *= smoothstep(0.0, 0.6, -dot(to, normal) / max(d, 1.0e-3));
    }
    return fall;
}

// how much of the way from a surface to the lamp is free, as far as the picture knows
float free(vec3 at, vec3 n, vec3 dir, float far, float grain) {
    float r2 = dot(right, right);
    float u2 = dot(up, up);
    float f2 = dot(forward, forward);
    far = min(far, 24.0);
    vec3 p0 = at + n * (0.03 + 0.004 * length(at));
    for (int k = 0; k < 32; k++) {
        float s = (float(k) + grain) / 32.0;
        s = s * s * far;
        vec3 p = p0 + dir * s;
        float z = dot(p, forward) / f2;
        if (z < 0.06) {
            break;
        }
        vec2 q = vec2(dot(p, right) / r2, -dot(p, up) / u2) / z * 0.5 + 0.5;
        if (q.x < 0.0 || q.y < 0.0 || q.x > 1.0 || q.y > 1.0) {
            break;
        }
        float behind = z - away(q);
        if (behind > 0.02 + z * 0.004 && behind < 0.5 + s * 0.15) {
            return smoothstep(0.75, 1.0, s / far);
        }
    }
    return 1.0;
}

// the light in the air between the camera and what is seen
vec3 beam(vec3 at, float grain) {
    float far = length(at);
    vec3 dir = at / far;
    float size = reach + (kind > 1.5 ? length(vec2(P(39), P(40))) + length(V(12)) : 0.0);
    float b = dot(dir, middle);
    float h = b * b - dot(middle, middle) + size * size;
    if (h <= 0.0) {
        return vec3(0.0);
    }
    h = sqrt(h);
    float lo = max(0.0, b - h);
    float hi = min(far, b + h);
    if (kind > 0.5 && kind < 1.5 && P(37) > 0.05) {
        // only through the cone
        float k = P(37) * P(37);
        float dn = dot(dir, normal);
        float cn = -dot(middle, normal);
        float qa = dn * dn - k;
        float qb = dn * cn + dot(dir, middle) * k;
        float qc = cn * cn - dot(middle, middle) * k;
        float disc = qb * qb - qa * qc;
        if (disc > 0.0 && abs(qa) > 1.0e-6) {
            disc = sqrt(disc);
            float r1 = (-qb - disc) / qa;
            float r2 = (-qb + disc) / qa;
            float e[4] = float[4](lo, clamp(min(r1, r2), lo, max(lo, hi)), clamp(max(r1, r2), lo, max(lo, hi)), hi);
            float from = hi;
            float till = lo;
            for (int i = 0; i < 3; i++) {
                if (e[i + 1] - e[i] < 1.0e-4) {
                    continue;
                }
                vec3 v = dir * (e[i] + e[i + 1]) * 0.5 - middle;
                if (dot(v, normal) > P(37) * length(v)) {
                    from = min(from, e[i]);
                    till = max(till, e[i + 1]);
                }
            }
            lo = from;
            hi = till;
        } else if (qa < 0.0) {
            return vec3(0.0);
        }
    }
    if (hi <= lo) {
        return vec3(0.0);
    }
    vec3 sum = vec3(0.0);
    vec3 to;
    for (int k = 0; k < 28; k++) {
        sum += sent(dir * mix(lo, hi, (float(k) + grain) / 28.0), to);
    }
    return sum * (hi - lo) / 28.0 / (core * 2.0 + 1.0);
}

// the shine around the lamp itself
float glare(vec3 at) {
    float far = length(at);
    vec3 dir = at / far;
    vec3 lamp = middle;
    vec3 half_ = V(12);
    float l2 = dot(half_, half_);
    if (l2 > 1.0e-6) {
        // where the tube is closest to the line of sight
        float b = dot(half_, dir);
        float under = l2 - b * b;
        float s = under < 1.0e-6 ? 0.0 : (b * dot(middle, dir) - dot(half_, middle)) / under;
        lamp += half_ * clamp(s, -1.0, 1.0);
    }
    float along = dot(lamp, dir);
    if (along < 0.02) {
        return 0.0;
    }
    vec3 off = lamp - dir * along;
    if (P(39) > 0.0) {
        off -= across * clamp(dot(off, across), -P(39), P(39)) + upward * clamp(dot(off, upward), -P(40), P(40));
    }
    float r = clamp(1.0 - length(off) / P(49), 0.0, 1.0);
    return (0.25 * r * r + 0.75 * pow(r, 7.0)) * smoothstep(-0.4, 0.1, far - along);
}

// more light on a colour, which keeps its hue and never burns out hard
vec3 onto(vec3 c, vec3 add) {
    vec3 sum = c + add;
    float most = max(sum.r, max(sum.g, sum.b));
    float was = max(c.r, max(c.g, c.b));
    float knee = max(was, 0.6);
    if (most <= knee) {
        return sum;
    }
    float room = 1.02 - min(knee, 1.0);
    float to = knee + room * (1.0 - exp(-(most - knee) / (room * 2.2)));
    vec3 even = sum * to / most;
    return mix(even, vec3(to), 0.35 * smoothstep(1.5, 5.0, most));
}

// ---- fire: a ring (or, with a small radius, a heap) of flames; middle = on the ground, 39 radius, 40 half its thickness,
// 45 time, 46 how much of the circle burns, 47 height ----

vec3 toss(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.xxy + p.yxx) * p.zyx) * 2.0 - 1.0;
}

// -1..1, smooth in space
float swell(vec3 p) {
    vec3 i = floor(p);
    vec3 f = p - i;
    vec3 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec2 o = vec2(0.0, 1.0);
    return 1.25 * mix(mix(mix(dot(toss(i), f), dot(toss(i + o.yxx), f - o.yxx), u.x),
                   mix(dot(toss(i + o.xyx), f - o.xyx), dot(toss(i + o.yyx), f - o.yyx), u.x), u.y),
               mix(mix(dot(toss(i + o.xxy), f - o.xxy), dot(toss(i + o.yxy), f - o.yxy), u.x),
                   mix(dot(toss(i + o.xyy), f - o.xyy), dot(toss(i + o.yyy), f - o.yyy), u.x), u.y), u.z);
}

float fireR;
float fireW;
float fireH;
float fireT;

// 1 where the circle burns; it stands up a little at the end that runs
float burning(vec3 p) {
    float lit = P(46);
    if (lit > 0.999) {
        return 1.0;
    }
    float a = fract(atan(dot(p, across), dot(p, normal)) / 6.2831853 + 1.0);
    float round_ = 6.2831853 * max(fireR, 0.5);
    float left = (lit * 1.04 - a) * round_;
    return smoothstep(0.0, 0.8, left) * smoothstep(0.0, 0.8, a * round_) * (1.0 + 0.55 * exp(-left * left * 0.12));
}

// how much burns at a place (relative to the middle), and how hot it is
vec2 flame(vec3 p) {
    float h = p.y / fireH;
    float part = burning(p);
    if (h < -0.02 || part < 0.01) {
        return vec2(0.0);
    }
    // gusts: some places burn high, others low, and it wanders
    float gust = swell(vec3(p.xz * 0.55, fireT * 0.55)) * 0.5 + swell(vec3(p.xz * 1.7 + 9.0, fireT * 1.1)) * 0.28;
    float tall = part * (0.62 + 0.75 * gust);
    float rise = fireT * 2.6;
    // the air rolls the flames up: more the higher they are
    vec3 q = vec3(p.x, p.y * 0.55 - rise * 0.55, p.z);
    vec3 roll = vec3(swell(q * 1.15 + 3.1), swell(q * 1.15 + 17.7), swell(q * 1.15 + 41.3));
    float up = clamp(h, 0.0, 1.4);
    vec3 b = p;
    b.xz += roll.xz * (0.10 + 0.62 * up) * min(1.0, fireH * 0.45);
    b.y += roll.y * 0.35 * up;
    float r = length(b.xz) - fireR;
    float wide = fireW * (1.15 - 0.55 * clamp(up / max(tall, 0.2), 0.0, 1.0));
    float side = r / max(0.05, wide);
    q = vec3(b.x, b.y * 0.42 - rise * 0.72, b.z) * 2.1;
    float n = swell(q);
    n += 0.5 * swell(q * 2.13 + vec3(0.0, -fireT * 0.9, 0.0) + n * 0.35);
    // thin bright sheets, as real flames have them
    float fine = swell(q * 4.4 + vec3(5.2, -fireT * 1.9, 1.3) + n * 0.6);
    n += 0.30 * fine + 0.20 * (0.45 - abs(fine) * 2.0);
    n += 0.16 * swell(q * 9.1 + vec3(1.7, -fireT * 3.1, 8.3) + n * 0.5);
    float body = 1.0 - side * side - up / max(0.05, tall) * 0.92;
    float v = body + n * (0.85 + 0.65 * up) - 0.10;
    float d = smoothstep(0.02, 0.26, v) * smoothstep(-0.02, 0.05, h);
    // hottest inside and low; the tips cool down to red
    float hot = clamp(v * 0.78 + 0.16 - 0.34 * up / max(0.3, tall) + n * 0.16, 0.0, 1.0);
    return vec2(d, hot);
}

vec3 burn(float hot, vec3 tint) {
    vec3 c = pow(max(tint, vec3(0.004)), vec3(mix(2.3, 0.62, smoothstep(0.1, 0.95, hot))));
    return c * (0.10 + 5.2 * hot * hot);
}

// light of the flames on a surface: from all around the circle, each part with its own flicker
vec3 warm(vec3 at, vec3 n, float grain) {
    float sum = 0.0;
    for (int k = 0; k < 14; k++) {
        float a = (float(k) + 0.5) / 14.0 * 6.2831853;
        vec3 o = (normal * cos(a) + across * sin(a)) * fireR;
        float flick = 0.8 + 0.5 * swell(vec3(o.xz * 0.7, fireT * 2.2));
        vec3 to = middle + o + vec3(0.0, fireH * 0.33, 0.0) - at;
        float d = length(to);
        float edge = clamp(1.0 - pow(d / reach, 4.0), 0.0, 1.0);
        float facing = clamp((dot(n, to / max(d, 0.001)) + 0.2) / 1.2, 0.0, 1.0);
        sum += min(1.4, burning(o)) * flick * facing * edge * edge / (0.8 + d * d * 0.55);
    }
    return vec3(sum * (0.35 + 0.12 * fireR));
}

// where the ray is inside the upright cylinder with this radius (from > to: nowhere)
vec2 inside(vec3 o, vec3 d, float r) {
    float a = dot(d.xz, d.xz);
    float b = dot(o.xz, d.xz);
    float c = dot(o.xz, o.xz) - r * r;
    float h = b * b - a * c;
    if (a < 1.0e-7) {
        return c < 0.0 ? vec2(0.0, 1.0e4) : vec2(1.0, -1.0);
    }
    if (h < 0.0) {
        return vec2(1.0, -1.0);
    }
    h = sqrt(h);
    return vec2(-b - h, -b + h) / a;
}

vec3 fire(vec2 w, vec3 at, vec3 n, bool sky, vec3 tint, float strength, float grain) {
    fireR = P(39);
    fireW = P(40);
    fireT = P(45);
    fireH = P(47);
    float far = length(at);
    vec3 dir = at / far;
    vec3 o = -middle;
    float pad = fireW * 1.2 + 0.75 * min(1.0, fireH * 0.45);
    float top = fireH * 1.55;
    // the slab the flames are in
    float y0 = (-0.02 * fireH - o.y) / (abs(dir.y) < 1.0e-5 ? 1.0e-5 : dir.y);
    float y1 = (top - o.y) / (abs(dir.y) < 1.0e-5 ? 1.0e-5 : dir.y);
    vec2 slab = vec2(max(0.0, min(y0, y1)), min(far, max(y0, y1)));
    vec2 outer = inside(o, dir, fireR + pad);
    vec2 inner = fireR - pad > 0.0 ? inside(o, dir, fireR - pad) : vec2(1.0, -1.0);
    vec2 a = vec2(max(slab.x, outer.x), min(slab.y, outer.y));
    vec2 b = vec2(1.0, 0.0);
    if (inner.x < inner.y) {
        b = vec2(max(a.x, inner.y), a.y);
        a.y = min(a.y, inner.x);
    }
    vec3 c = texture(InSampler, texCoord).rgb;
    // hot air: what is behind it swims
    float hazy = max(a.x < a.y ? a.x : 1.0e4, 0.0);
    hazy = min(hazy, b.x < b.y ? b.x : 1.0e4);
    float air = P(41);
    if (air > 0.001 && hazy < far) {
        vec3 p = o + dir * (hazy + pad);
        float s = air * 0.010 * smoothstep(0.0, 0.25, p.y / fireH) * smoothstep(1.55, 0.8, p.y / fireH);
        vec3 q = vec3(p.x, p.y - fireT * 2.4, p.z) * 2.6;
        vec2 off = vec2(swell(q), swell(q + 31.0)) * s / (1.0 + hazy * 0.08);
        if (away(w + off * vec2(1.0, -1.0)) > hazy) {
            c = texture(InSampler, texCoord + off).rgb;
        }
    }
    if (!sky) {
        vec3 light = warm(at, n, grain) * mix(tint, vec3(1.0), 0.12) * strength;
        vec3 add = (c * 1.5 + sqrt(max(c, vec3(0.0))) * 0.30) * light * 1.5 + light * 0.012;
        add += light * P(43) * 0.5 * pow(max(0.0, 1.0 + dot(n, dir)), 3.0);
        c = onto(c, add);
    }
    vec3 sum = vec3(0.0);
    float clear = 1.0;
    for (int part = 0; part < 2; part++) {
        vec2 s = part == 0 ? a : b;
        if (s.x >= s.y || clear < 0.02) {
            continue;
        }
        int count = int(clamp((s.y - s.x) / 0.04, 12.0, 72.0));
        float step_ = (s.y - s.x) / float(count);
        for (int k = 0; k < count; k++) {
            vec2 f = flame(o + dir * (s.x + (float(k) + grain) * step_));
            if (f.x < 0.003) {
                continue;
            }
            float solid = 1.0 - exp(-f.x * (1.6 + 2.6 * f.y) * step_ / max(0.12, fireW) * 1.5);
            sum += clear * solid * burn(f.y, tint);
            clear *= 1.0 - solid * 0.82;
            if (clear < 0.02) {
                break;
            }
        }
    }
    // sparks: they start in the flames, swirl up and go out
    vec3 dots = vec3(0.0);
    float many = P(49);
    for (int k = 0; k < 110; k++) {
        if (float(k) >= many * 110.0) {
            break;
        }
        vec3 r = toss(vec3(float(k) * 1.37 + 3.0, 7.7, 2.1)) * 0.5 + 0.5;
        float life = fireT * (0.28 + 0.3 * r.x) + r.y * 7.0;
        vec3 r2 = toss(vec3(float(k) * 2.11, floor(life), 5.5)) * 0.5 + 0.5;
        float age = fract(life);
        float ang = r2.x * 6.2831853 + (r2.y - 0.5) * age * 1.6;
        float rad = fireR + (r2.z - 0.5) * 2.0 * fireW * (1.0 + 3.0 * age) + sin(age * 9.0 + r.z * 6.0) * 0.22;
        vec3 way = normal * cos(ang) + across * sin(ang);
        vec3 p = way * rad;
        if (burning(p) < 0.5) {
            continue;
        }
        p.y = fireH * (0.15 + (1.3 + 1.4 * r.z) * age * (1.35 - 0.35 * age));
        vec3 v = p - o;
        float along = dot(v, dir);
        if (along < 0.15 || along > far) {
            continue;
        }
        // a short streak along the way it flies
        vec3 fly = normalize(vec3(way.z * (r2.y - 0.5), 1.0, -way.x * (r2.y - 0.5)) + 0.35 * cos(age * 9.0 + r.z * 6.0) * way);
        vec3 miss = dir * along - v;
        miss -= fly * clamp(dot(miss, fly), -0.05, 0.05);
        float size = 0.010 + 0.012 * r.y + along * 0.0007;
        float d = length(miss) / size;
        float g = exp(-d * d) * 2.6 + 0.10 / (1.0 + d * d * 0.35) * smoothstep(9.0, 3.0, d);
        float glim = 0.55 + 0.45 * sin(fireT * 23.0 + float(k));
        dots += g * glim * smoothstep(0.0, 0.06, age) * smoothstep(1.0, 0.55, age) * pow(tint, vec3(mix(0.6, 1.5, age)));
    }
    sum = (sum + dots * mix(clear, 1.0, 0.35)) * strength;
    // film-like: burns out to yellow and white, never to a flat edge
    vec3 glow = 1.0 - exp(-sum * 1.05);
    float white = max(0.0, max(sum.r, max(sum.g, sum.b)) - 2.2);
    glow = mix(glow, vec3(1.0, 0.98, 0.92), 0.45 * (1.0 - exp(-white * 0.5)));
    c *= mix(1.0, clear, 0.75);
    return c + glow * (1.0 - c * 0.7);
}

void main() {
    vec4 was = texture(InSampler, texCoord);
    vec2 w = vec2(texCoord.x, 1.0 - texCoord.y);
    fragColor = was;
    bool text = P(0) < 1.5;
    float air = text ? 0.0 : P(41);
    bool sky = away(w) > 900.0;
    bool blaze = !text && P(35) > 4.5;
    float halo = text ? 0.0 : P(48);
    if (sky && air < 0.001 && halo < 0.001 && !blaze) {
        return;
    }
    right = V(73) / 256.0;
    up = V(76) / 256.0;
    forward = V(79) / 256.0;
    vec2 px = 1.0 / vec2(textureSize(DepthSampler, 0));
    vec3 at = seen(w);
    vec3 dx = slope(at, seen(w + vec2(px.x, 0.0)), seen(w - vec2(px.x, 0.0)));
    vec3 dy = slope(at, seen(w - vec2(0.0, px.y)), seen(w + vec2(0.0, px.y)));
    vec3 n = cross(dx, dy);
    float len = length(n);
    n = len < 1.0e-12 ? -normalize(at) : n / len;
    n = dot(n, at) > 0.0 ? -n : n;

    middle = V(9);
    float own = 0.0;
    vec3 c = was.rgb;
    normal = V(15) / 256.0;
    across = V(18) / 256.0;
    upward = V(21) / 256.0;
    if (text) {
        scale = P(24);
        deep = P(29) * scale;
        // the text is neither lit nor shaded by itself
        vec3 d = at - middle;
        vec2 q = abs(vec2(dot(d, across), dot(d, upward)) / scale - vec2(P(25), P(26))) - vec2(P(27), P(28));
        float slab = abs(dot(d, normal)) - deep * 0.5;
        own = max(q.x, q.y) < 0.0 ? 1.0 - smoothstep(0.02, 0.05, slab) : 0.0;
        float dark = P(2);
        vec3 sun = V(30) / 256.0;
        float along = dot(sun, normal);
        float facing = smoothstep(0.02, 0.25, dot(n, sun));
        if (dark > 0.001 && own < 0.999 && facing > 0.0 && abs(along) > 0.01) {
            float most = 0.0;
            for (int k = 0; k < 5; k++) {
                float s = (float(k) * 0.25 - 0.5) * deep;
                float t = (dot(middle - at, normal) + s) / along;
                if (t < 0.01) {
                    continue;
                }
                vec3 hit = at + sun * t;
                float soft = min(0.5, 0.012 + t * 0.012);
                float sum = 0.0;
                for (int j = 0; j < 8; j++) {
                    float a = float(j) * 2.39996;
                    float r = soft * sqrt((float(j) + 0.5) / 8.0);
                    sum += shape(hit + across * cos(a) * r + upward * sin(a) * r);
                }
                most = max(most, sum / 8.0 * (1.0 - smoothstep(40.0, 90.0, t)));
            }
            c *= 1.0 - dark * most * facing * (1.0 - own);
        }
    }

    float strength = P(1);
    reach = P(3);
    kind = text ? 0.0 : P(35);
    core = reach * (text ? 0.22 : P(36));
    vec3 glow = texelFetch(ParamsSampler, ivec2(8, 0), 0).rgb;
    float grain = fract(52.9829189 * fract(dot(floor(gl_FragCoord.xy), vec2(0.06711056, 0.00583715))));
    if (blaze) {
        fragColor = vec4(clamp(fire(w, at, n, sky, glow, strength, grain), 0.0, 1.0), was.a);
        return;
    }
    if (strength > 0.001 && own < 0.999 && !sky) {
        vec3 to;
        vec3 got = sent(at, to) * strength * (1.0 - own);
        float d = max(length(to), 1.0e-3);
        to /= d;
        got *= kind > 3.5 ? max(0.0, dot(n, to)) * 0.6 : clamp((dot(n, to) + 0.25) / 1.25, 0.0, 1.0);
        float most = max(got.r, max(got.g, got.b));
        if (!text && most > 0.004 && P(42) > 0.001) {
            got *= 1.0 - P(42) * (1.0 - free(at, n, to, d - 0.15, grain));
        }
        vec3 light = got * glow;
        // the surface's own colour also where it is nearly dark
        vec3 surface = c * 1.3 + sqrt(max(c, vec3(0.0))) * 0.35;
        vec3 add = surface * light * 1.6 + light * 0.03;
        if (!text && P(43) > 0.001) {
            add += light * P(43) * 1.5 * pow(max(0.0, dot(n, normalize(to - normalize(at)))), 60.0);
        }
        c = text ? c + add * (1.0 - 0.55 * clamp(c, 0.0, 1.0)) : onto(c, add);
    }
    if (air > 0.001 && strength > 0.001 && kind < 3.5) {
        vec3 add = beam(at, grain) * glow * strength * air;
        c = onto(c, add);
    }
    if (halo > 0.001 && kind < 3.5) {
        c = onto(c, glare(at) * halo * mix(glow, vec3(1.0), 0.15));
    }
    fragColor = vec4(clamp(c, 0.0, 1.0), was.a);
}

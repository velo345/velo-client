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

// ---- more things made of energy; all of them: 39 radius, 40 half the thickness, 41 how much the air swims, 45 time, 46 how
// much of it is there, 47 height, 49 details ----

// burns out to white, never to a flat edge
vec3 shine(vec3 c, vec3 sum) {
    vec3 glow = 1.0 - exp(-sum);
    float white = max(0.0, max(sum.r, max(sum.g, sum.b)) - 1.6);
    glow = mix(glow, vec3(1.0), 0.85 * (1.0 - exp(-white * 0.35)));
    return c + glow * (1.0 - c * 0.7);
}

// light of one glowing point on a surface
float lights(vec3 at, vec3 n, vec3 from, float size) {
    vec3 to = from - at;
    float d = length(to);
    float edge = clamp(1.0 - pow(d / reach, 4.0), 0.0, 1.0);
    return clamp((dot(n, to / max(d, 0.001)) + 0.2) / 1.2, 0.0, 1.0) * edge * edge / (size + d * d * 0.35);
}

vec3 litUp(vec3 c, vec3 light) {
    return onto(c, (c * 1.5 + sqrt(max(c, vec3(0.0))) * 0.30) * light * 1.5 + light * 0.012);
}

// where a direction from the camera is on the picture
vec2 seenAt(vec3 d) {
    float k = dot(d, forward) / dot(forward, forward);
    if (k < 0.001) {
        return vec2(-1.0);
    }
    vec2 q = vec2(dot(d, right) / dot(right, right), -dot(d, up) / dot(up, up)) / k;
    return vec2(q.x * 0.5 + 0.5, 0.5 - q.y * 0.5);
}

// the ray's distance to a line, and how far along the ray that is
vec2 miss(vec3 o, vec3 d, vec3 a, vec3 b, float far) {
    vec3 u = b - a;
    vec3 w = o - a;
    float e = dot(u, u);
    float f = dot(d, u);
    float g = dot(d, w);
    float h = dot(u, w);
    float m = max(e - f * f, 1.0e-6);
    float s = clamp((h - f * g) / m, 0.0, 1.0);
    float t = clamp(dot(a + u * s - o, d), 0.0, far);
    s = clamp(dot(o + d * t - a, u) / max(e, 1.0e-6), 0.0, 1.0);
    return vec2(length(o + d * t - a - u * s), t);
}

// a point of a bolt: k 0 (sky) .. 1 (where it hits)
vec3 bolt(float k, vec3 top, vec3 end, float seed) {
    float wild = sin(3.1415927 * pow(k, 0.75)) * length(end - top);
    vec3 a = vec3(swell(vec3(k * 3.1, seed, 1.5)), 0.0, swell(vec3(k * 3.1, seed, 8.5)));
    vec3 b = toss(vec3(floor(k * 31.0 + 0.5), seed, 4.0));
    return mix(top, end, k) + a * wild * 0.24 + vec3(b.x, b.y * 0.4, b.z) * wild * 0.028;
}

vec3 storm(vec3 at, vec3 n, bool sky, vec3 tint, float strength) {
    float r = P(39);
    float w = P(40) * 0.06;
    float t = P(45);
    float tall = P(47);
    float far = length(at);
    vec3 dir = at / far;
    vec3 o = -middle;
    vec3 c = texture(InSampler, texCoord).rgb;
    vec3 sum = vec3(0.0);
    vec3 warmth = vec3(0.0);
    float light = 0.0;
    int many = int(1.5 + P(46) * 6.0);
    for (int b = 0; b < many; b++) {
        float life = t * (0.9 + 0.23 * fract(float(b) * 0.618)) + float(b) * 0.37;
        float seed = floor(life) * 7.0 + float(b) * 31.0;
        float age = fract(life);
        // strikes, flickers twice, fades
        float on = exp(-age * 4.5) * (0.55 + 0.45 * step(0.0, sin(age * 70.0))) + 0.9 * exp(-pow((age - 0.17) * 16.0, 2.0));
        if (on < 0.01) {
            continue;
        }
        vec3 x = toss(vec3(seed, 3.3, 9.1));
        float turn = (float(b) + 0.4 * x.x) / float(many) * 6.2831853;
        vec3 way = normal * cos(turn) + across * sin(turn);
        vec3 end = way * r;
        vec3 top = end * 0.55 + vec3(x.y * tall * 0.18, tall, x.z * tall * 0.18);
        if (!sky) {
            light += on * (lights(at, n, middle + end + vec3(0.0, 0.7, 0.0), 0.5) * 2.2 + lights(at, n, middle + mix(end, top, 0.4), 3.0) * 1.2);
        }
        vec3 mid = (end + top) * 0.5;
        vec2 near = miss(o, dir, top, end, far);
        if (near.x > tall * 0.42) {
            continue;
        }
        float glow = 0.0;
        float core_ = 0.0;
        vec3 last = top;
        for (int k = 1; k <= 22; k++) {
            float q = float(k) / 22.0;
            vec3 p = bolt(q, top, end, seed);
            vec2 m = miss(o, dir, last, p, far);
            float width = w * (1.0 + m.y * 0.03);
            core_ = max(core_, exp(-m.x * m.x / (width * width)));
            glow = max(glow, width * 2.2 / (m.x + width * 2.2));
            last = p;
        }
        for (int j = 0; j < 4; j++) {
            float from = 0.18 + 0.19 * float(j);
            vec3 a = bolt(from, top, end, seed);
            vec3 z = toss(vec3(seed, float(j) * 5.0, 2.7));
            vec3 stop = a + vec3(z.x, -0.55 - 0.3 * abs(z.y), z.z) * tall * 0.24;
            last = a;
            for (int k = 1; k <= 7; k++) {
                float q = float(k) / 7.0;
                vec3 p = k == 7 ? stop : bolt(q, a, stop, seed + float(j) + 2.0);
                vec2 m = miss(o, dir, last, p, far);
                float width = w * 0.5 * (1.15 - q) * (1.0 + m.y * 0.03);
                core_ = max(core_, 0.7 * (1.0 - 0.6 * q) * exp(-m.x * m.x / (width * width)));
                glow = max(glow, 0.7 * (1.0 - 0.6 * q) * width * 2.2 / (m.x + width * 2.2));
                last = p;
            }
        }
        sum += on * (core_ * mix(tint, vec3(1.0), 0.75) * 7.0 + tint * (pow(glow, 1.7) * 2.6 + 0.05 * exp(-near.x * 1.1)));
        // where it hits the ground
        vec3 hit = end - o;
        float along = clamp(dot(hit, dir), 0.0, far);
        float d = length(hit - dir * along);
        sum += on * tint * 0.10 / (0.02 + d * d) * smoothstep(1.6, 0.2, d);
    }
    if (!sky) {
        c = litUp(c, mix(tint, vec3(1.0), 0.25) * light * strength * 2.4);
    }
    // small arcs run over the ground inside the circle
    if (!sky && P(49) > 0.001) {
        vec3 p = at - middle;
        float d = length(p.xz);
        float in_ = smoothstep(r * 1.5 + 0.8, r * 0.4, d) * smoothstep(0.18, 0.02, abs(p.y));
        if (in_ > 0.001) {
            float a = swell(vec3(p.xz * 1.3, floor(t * 9.0) * 0.37));
            float b = swell(vec3(p.xz * 3.7, floor(t * 14.0) * 0.61));
            float line = abs(a + 0.35 * b);
            sum += P(49) * in_ * tint * (0.020 / (0.012 + line) - 0.10) * step(line, 0.19) * (0.4 + 0.6 * step(0.0, sin(t * 21.0 + a * 9.0)));
        }
    }
    return shine(c, sum * strength);
}

// the glowing disk around the hole: colour and how solid
vec4 disk(vec3 p, vec3 way, float rs, float r, float t, vec3 axisX, vec3 axisZ, vec3 tint) {
    float d = length(p);
    float f = (d - rs * 2.4) / (r - rs * 2.4);
    if (f < 0.0 || f > 1.0) {
        return vec4(0.0);
    }
    float a = atan(dot(p, axisZ), dot(p, axisX));
    // the inside turns faster; two layers that take turns, so that it never winds itself up
    float n = 0.0;
    float whole = 0.0;
    for (int k = 0; k < 2; k++) {
        float cycle = fract(t * 0.12 + float(k) * 0.5);
        float b = a + (cycle * 8.0 + 3.0) * 2.4 / pow(d / rs, 1.5) * 2.6 + float(k) * 2.0;
        vec3 q = vec3(cos(b) * 2.2, sin(b) * 2.2, d / rs * 2.6 + float(k) * 7.0);
        float m = 0.55 + 0.75 * swell(q) + 0.45 * swell(vec3(q.xy * 2.3, q.z * 3.1)) + 0.28 * swell(vec3(q.xy * 4.1, q.z * 8.3));
        float part = 0.5 - 0.5 * cos(6.2831853 * cycle);
        n += m * part;
        whole += part;
    }
    n = max(0.0, n / whole);
    float body = smoothstep(0.0, 0.05, f) * pow(1.0 - f, 1.5) * n * n * 1.6;
    // the side that comes towards you is brighter
    vec3 fly = normalize(axisZ * dot(p, axisX) - axisX * dot(p, axisZ));
    float towards = 1.0 + 0.62 * dot(fly, way);
    float hot = clamp(1.05 - f * 1.25 + 0.25 * (n - 0.6), 0.0, 1.0);
    vec3 col = pow(max(tint, vec3(0.004)), vec3(mix(2.0, 0.42, hot))) * (0.35 + 4.6 * hot * hot) * towards * towards * towards;
    return vec4(col * body, clamp(body * 1.1, 0.0, 0.94));
}

vec3 hole(vec2 w, vec3 at, vec3 n, bool sky, vec3 tint, float strength, float grain) {
    float r = P(39) * max(P(46), 0.001);
    float rs = r * 0.20;
    float t = P(45);
    float far = length(at);
    vec3 dir = at / far;
    vec3 c = texture(InSampler, texCoord).rgb;
    if (P(46) < 0.004) {
        return c;
    }
    if (!sky) {
        c = litUp(c, mix(tint, vec3(1.0), 0.1) * strength * P(46) * (lights(at, n, middle, r * r * 0.35 + 0.4) * 2.6 * (1.0 + r * 0.35)));
    }
    float big = r * 1.75;
    vec3 o = -middle;
    float b = dot(o, dir);
    float h = b * b - dot(o, o) + big * big;
    if (h < 0.0) {
        return c;
    }
    h = sqrt(h);
    float start = max(0.0, -b - h);
    if (start > far || -b + h < 0.0) {
        return c;
    }
    vec3 p = o + dir * start;
    vec3 v = dir;
    float gone = 0.0;
    float clear = 1.0;
    vec3 sum = vec3(0.0);
    float path = start;
    float ring_ = 1.0e4;
    bool stopped = false;
    // light falls towards the hole: follow the ray in small steps
    for (int k = 0; k < 96; k++) {
        float d = length(p);
        if (d < rs) {
            gone = 1.0;
            break;
        }
        if (d > big && dot(p, v) > 0.0) {
            break;
        }
        ring_ = min(ring_, d);
        float s = clamp((d - rs) * 0.20, rs * 0.045, big * 0.07);
        if (k == 0) {
            s *= 0.3 + 0.7 * grain;
        }
        vec3 turn = cross(p, v);
        vec3 pull = -1.5 * rs * dot(turn, turn) * p / pow(d, 5.0) * smoothstep(big, big * 0.62, d);
        v = normalize(v + pull * s);
        vec3 q = p + v * s;
        path += s;
        if (path > far && start < far && !sky && far < dot(-o, dir) + r) {
            stopped = true;
            break;
        }
        float u0 = dot(p, upward);
        float u1 = dot(q, upward);
        if (u0 * u1 < 0.0) {
            vec4 f = disk(mix(p, q, u0 / (u0 - u1)), -v, rs, r, t, normal, across, tint);
            sum += clear * f.rgb;
            clear *= 1.0 - f.a;
        }
        // thin glowing gas over the disk
        float over = length(q - upward * u1);
        float gas = exp(-abs(u1) / (rs * 0.22)) * smoothstep(rs * 2.2, rs * 3.2, over) * smoothstep(r, r * 0.35, over);
        sum += clear * gas * s / r * tint * 0.9;
        p = q;
    }
    vec3 behind = c;
    if (gone < 0.5 && !stopped) {
        vec2 q = seenAt(v);
        if (q.x > -0.5 && dot(v - dir, v - dir) > 1.0e-8) {
            q = 1.0 - abs(1.0 - abs(q));
            if (away(vec2(q.x, 1.0 - q.y)) > max(start, dot(-o, dir))) {
                behind = texture(InSampler, q).rgb;
            }
        }
        // the ring of light right at the edge of the dark
        float e = (ring_ - rs * 1.5) / (rs * 0.16);
        sum += clear * mix(tint, vec3(1.0), 0.6) * exp(-e * e) * 1.6;
    }
    c = mix(behind, vec3(0.0), gone) * clear;
    // a soft glow all around
    float side = length(o + dir * -b);
    sum += tint * 0.16 * smoothstep(big, 0.0, side) * (1.0 - gone * 0.9);
    return shine(c, sum * strength);
}

float hexes(vec2 p, out vec2 cell) {
    const vec2 s = vec2(1.0, 1.7320508);
    vec4 h = floor(vec4(p, p - vec2(0.5, 1.0)) / s.xyxy) + 0.5;
    vec4 q = vec4(p - h.xy * s, p - (h.zw + 0.5) * s);
    bool a = dot(q.xy, q.xy) < dot(q.zw, q.zw);
    cell = a ? h.xy : h.zw + 0.5;
    vec2 d = abs(a ? q.xy : q.zw);
    return 0.5 - max(dot(d, s * 0.5), d.x);
}

vec3 shield(vec3 at, vec3 n, bool sky, vec3 tint, float strength) {
    float r = P(39);
    float t = P(45);
    float far = length(at);
    vec3 dir = at / far;
    vec3 o = -middle;
    vec3 c = texture(InSampler, texCoord).rgb;
    float there = P(46);
    float line = mix(-1.05, 1.08, there);
    if (!sky && there > 0.004) {
        c = litUp(c, tint * strength * there * (lights(at, n, middle, r * r * 0.5 + 0.5) * 1.8 * (1.0 + 0.3 * r)));
    }
    float b = dot(o, dir);
    float h = b * b - dot(o, o) + r * r;
    vec3 sum = vec3(0.0);
    if (h > 0.0) {
        h = sqrt(h);
        for (int side = 1; side >= 0; side--) {
            float s = side == 0 ? -b - h : -b + h;
            if (s < 0.05 || s > far) {
                continue;
            }
            vec3 p = (o + dir * s) / r;
            float grown = line - p.y;
            if (grown < 0.0) {
                continue;
            }
            float slant = 1.0 - abs(dot(p, dir));
            float rim = pow(slant, 2.6);
            if (side == 0 && P(41) > 0.001) {
                // it bends what is behind it at its edge
                vec3 bent = normalize(dir - p * P(41) * 0.10 * pow(slant, 2.0));
                vec2 q = seenAt(bent);
                if (q.x > 0.0 && q.x < 1.0 && q.y > 0.0 && q.y < 1.0 && away(vec2(q.x, 1.0 - q.y)) > s) {
                    c = mix(c, texture(InSampler, q).rgb, 0.85);
                }
            }
            vec2 cell;
            vec2 flat_ = p.xz / (1.0 + abs(p.y)) * 7.0;
            float edge = hexes(flat_, cell);
            float lines = smoothstep(0.075, 0.015, edge) + 0.25 * smoothstep(0.25, 0.0, edge);
            vec3 x = toss(vec3(cell, 3.0)) * 0.5 + 0.5;
            float pulse = pow(0.5 + 0.5 * sin(t * (0.8 + 1.8 * x.x) + x.y * 6.2831853), 6.0);
            // waves from where something hit it
            float waves = 0.0;
            for (int k = 0; k < 3; k++) {
                float life = t * 0.8 + float(k) * 0.333;
                vec3 q = toss(vec3(floor(life) * 3.0, float(k) * 7.0, 1.0));
                q.y = abs(q.y) * 0.8;
                float d = acos(clamp(dot(normalize(q + 0.001), p), -1.0, 1.0));
                float age = fract(life);
                float ring_ = (d - age * 1.7) / 0.10;
                waves += (exp(-ring_ * ring_) + 0.9 * exp(-d * d * 60.0) * exp(-age * 9.0)) * (1.0 - age) * (1.0 - age);
            }
            waves *= P(49);
            float touch = sky ? 0.0 : exp(-max(0.0, far - s) * 5.0);
            float front = exp(-grown * 14.0) * step(there, 0.995);
            float flow = 0.75 + 0.6 * swell(vec3(p * 3.0 + vec3(0.0, -t * 0.6, 0.0)));
            float bright = rim * 1.7 * flow + lines * (0.10 + 0.55 * rim + 1.5 * waves + 1.6 * front) + pulse * 0.16 * smoothstep(0.0, 0.2, edge)
                    + waves * 0.35 + touch * 1.5 + front * 1.2 + 0.035;
            sum += (side == 0 ? 1.0 : 0.45) * bright * mix(tint, vec3(1.0), clamp(waves * 0.4 * lines + front * 0.5 + touch * 0.35, 0.0, 1.0));
        }
    }
    return shine(c, sum * strength);
}

vec3 slash(vec3 at, vec3 n, bool sky, vec3 tint, float strength, float grain) {
    float r = P(39);
    float wide = P(40) * 2.0;
    float t = P(45);
    float far = length(at);
    vec3 dir = at / far;
    vec3 o = -middle;
    vec3 c = texture(InSampler, texCoord).rgb;
    float go = P(46);
    float span = 1.9;
    float head = mix(-span - 0.1, span + 0.9, go);
    vec3 sum = vec3(0.0);
    float light = 0.0;
    if (!sky) {
        for (int k = 0; k < 7; k++) {
            float a = (float(k) / 6.0 * 2.0 - 1.0) * span * 0.85;
            float on = smoothstep(0.0, 0.25, head - a) * exp(-max(0.0, head - a) * 0.9);
            light += on * lights(at, n, middle + (normal * cos(a) + across * sin(a)) * r * 0.95, 0.7);
        }
        c = litUp(c, mix(tint, vec3(1.0), 0.15) * light * strength * 0.9);
    }
    float down = dot(dir, upward);
    // a few thin sheets make it a body
    for (int k = 0; k < 9; k++) {
        float lift = (float(k) + grain - 4.5) / 4.5;
        float s = (lift * wide * 0.10 - dot(o, upward)) / (abs(down) < 1.0e-4 ? 1.0e-4 : down);
        if (s < 0.05 || s > far) {
            continue;
        }
        vec3 p = o + dir * s;
        vec2 q = vec2(dot(p, normal), dot(p, across));
        float d = length(q);
        float a = atan(q.y, q.x);
        float behind = head - a;
        if (abs(a) > span || behind < -0.05) {
            continue;
        }
        float taper = pow(max(0.0, 1.0 - pow(abs(a) / span, 2.4)), 0.8);
        float in_ = (r - d) / max(0.02, wide * taper);
        if (in_ > 1.6 || in_ < -0.8) {
            continue;
        }
        float streak = 0.55 + 0.75 * swell(vec3(d * 9.0 / max(0.3, wide), a * 1.6 - t * 3.0, 2.0)) + 0.45 * swell(vec3(d * 26.0 / max(0.3, wide), a * 2.3 - t * 5.0, 7.0));
        float tear = swell(vec3(q * 2.4, t * 1.5)) * 0.35;
        float edge = exp(-pow(max(0.0, abs(in_ - 0.04) - 0.015) * 17.0, 2.0));
        float body = smoothstep(-0.03, 0.03, in_) * pow(max(0.0, 1.0 - clamp(in_ + tear * in_, 0.0, 1.0)), 1.7) * max(0.0, streak);
        float haze = exp(-abs(in_) * 4.2) * 0.22;
        float tail = smoothstep(-0.05, 0.02, behind) * exp(-max(0.0, behind) * 0.55) * (1.0 + 2.2 * exp(-behind * behind * 14.0));
        float sheet = exp(-lift * lift * 2.2) / 5.0;
        sum += sheet * tail * taper * (tint * (body * 3.6 + haze) + mix(tint, vec3(1.0), 0.8) * edge * 5.0 + mix(tint, vec3(1.0), 0.5) * pow(body, 3.0) * 3.0);
    }
    // sparks fly off the edge
    for (int k = 0; k < 60; k++) {
        if (float(k) >= P(49) * 60.0) {
            break;
        }
        vec3 x = toss(vec3(float(k) * 1.7, 4.4, 9.2)) * 0.5 + 0.5;
        float a = (x.x * 2.0 - 1.0) * span * 0.9;
        float age = (head - a) * 0.55 - x.y * 0.2;
        if (age < 0.0 || age > 1.0) {
            continue;
        }
        vec3 way = normal * cos(a) + across * sin(a);
        vec3 fly = normalize(way + (across * cos(a) - normal * sin(a)) * 1.2 + upward * (x.z - 0.5) * 1.6);
        vec3 p = way * r + fly * (1.0 - exp(-age * 3.0)) * (0.5 + 1.1 * x.z) * wide - vec3(0.0, age * age * 0.7, 0.0);
        vec2 m = miss(o, dir, p - fly * 0.10 * (1.0 - age), p, far);
        float size = 0.012 + m.y * 0.0008;
        sum += (exp(-m.x * m.x / (size * size)) * 2.8 + 0.12 / (1.0 + m.x * m.x / (size * size) * 0.3) * smoothstep(size * 8.0, size * 2.0, m.x)) * (1.0 - age) * mix(tint, vec3(1.0), 0.45);
    }
    return shine(c, sum * strength);
}

vec3 energy(vec2 w, vec3 at, vec3 n, bool sky, vec3 tint, float strength, float grain) {
    float k = P(35);
    return k < 5.5 ? fire(w, at, n, sky, tint, strength, grain) : k < 6.5 ? storm(at, n, sky, tint, strength)
            : k < 7.5 ? hole(w, at, n, sky, tint, strength, grain) : k < 8.5 ? shield(at, n, sky, tint, strength) : slash(at, n, sky, tint, strength, grain);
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
        fragColor = vec4(clamp(energy(w, at, n, sky, glow, strength, grain), 0.0, 1.0), was.a);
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

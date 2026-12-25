#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio, mixing: puts one layer (a picture, a text, another video) over the frame, or runs a transition
// between two pictures. Values come from ParamsSampler, one per pixel (StudioPass.put): 24 bits, -2048..2048.

uniform sampler2D InSampler;
uniform sampler2D LayerASampler;
uniform sampler2D LayerBSampler;
uniform sampler2D ParamsSampler;
// how far away everything in the window was (velo_studio_depth), for A and B
uniform sampler2D DepthASampler;
uniform sampler2D DepthBSampler;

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

float hash3(vec3 p) {
    p = mod(p, 289.0);
    return hash(p.xz + p.y * vec2(3.71, 1.93) + 0.5);
}

float noise3(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = mix(mix(hash3(i), hash3(i + vec3(1, 0, 0)), f.x), mix(hash3(i + vec3(0, 1, 0)), hash3(i + vec3(1, 1, 0)), f.x), f.y);
    float b = mix(mix(hash3(i + vec3(0, 0, 1)), hash3(i + vec3(1, 0, 1)), f.x), mix(hash3(i + vec3(0, 1, 1)), hash3(i + vec3(1, 1, 1)), f.x), f.y);
    return mix(a, b, f.z);
}

float aspect;

// ---- the world behind a picture. g = where its camera is in the values (72 = A, 88 = B): 0 what there is (0 nothing,
// 1 real depth, 2 a wall 20 blocks away), then right, up and forward (x 256), the camera, the subject seen from it

vec3 V(int i) {
    return vec3(P(i), P(i + 1), P(i + 2));
}

float away(int g, vec2 uv) {
    if (P(g) > 1.5) {
        return 20.0;
    }
    vec2 w = vec2(P(4), P(5)) + clamp(uv, 0.0005, 0.9995) * vec2(P(6), P(7));
    ivec2 at = ivec2(vec2(w.x, 1.0 - w.y) * vec2(textureSize(InSampler, 0)));
    vec3 c = floor((g == 72 ? texelFetch(DepthASampler, at, 0) : texelFetch(DepthBSampler, at, 0)).rgb * 255.0 + 0.5);
    return max(0.05, (c.r * 65536.0 + c.g * 256.0 + c.b) / 16777215.0 * 1024.0);
}

vec3 seen(int g, vec2 uv) {
    vec2 w = (vec2(P(4), P(5)) + uv * vec2(P(6), P(7))) * 2.0 - 1.0;
    return (V(g + 7) + w.x * V(g + 1) - w.y * V(g + 4)) / 256.0 * away(g, uv);
}

vec3 place(int g, vec3 rel) {
    float d = length(rel);
    return V(g + 10) + rel + rel / d * (0.02 + d * d * 2.0e-6);
}

// pieces far away are bigger, or the sky would be nothing but noise
float piece(float cell, vec3 rel) {
    return cell * exp2(floor(log2(max(1.0, length(rel) / 40.0 / cell))));
}

vec3 facing(int g, vec2 uv) {
    vec2 px = 1.0 / (vec2(textureSize(InSampler, 0)) * vec2(P(6), P(7)));
    vec3 a = seen(g, uv);
    vec3 n = abs(cross(seen(g, uv + vec2(px.x, 0.0)) - a, seen(g, uv + vec2(0.0, px.y)) - a));
    return n / max(1.0e-9, length(n));
}

float worldShape(int wipe, int g, vec2 uv, float angle, float reach, float cell) {
    vec3 rel = seen(g, uv);
    vec3 at = place(g, rel);
    cell = wipe == 24 ? cell : piece(cell, rel);
    vec3 block = floor(at / cell);
    float full = log(1.0 + reach);
    float near = log(1.0 + min(length(rel), reach)) / full;
    if (wipe == 12) return near;
    if (wipe == 13) return 1.0 - near;
    if (wipe == 14) return 0.5 + atan(rel.y / (reach * 0.15)) / PI;
    if (wipe == 15) return 0.5 - atan(rel.y / (reach * 0.15)) / PI;
    if (wipe == 16) return log(1.0 + min(length(rel - V(g + 13)), reach)) / full;
    if (wipe == 17) return hash3(block) * 0.75 + near * 0.25;
    if (wipe == 18) {
        vec3 o = abs((block + 0.5) * cell - V(g + 10) - V(g + 13));
        return log(1.0 + min(max(o.x, max(o.y, o.z)), reach)) / full * 0.96 + hash3(block) * 0.04;
    }
    if (wipe == 19) return clamp(noise3(at * 0.35 / cell) * 1.5 - 0.25, 0.0, 1.0) * 0.65 + near * 0.35;
    if (wipe == 20) return (length(rel) < 500.0 && facing(g, uv).y > 0.7 ? 0.0 : 0.55) + near * 0.45;
    if (wipe == 21) return hash(mod(block.xz, 289.0) + 0.5) * 0.7 + (0.5 + atan(rel.y / (reach * 0.15)) / PI) * 0.3;
    if (wipe == 22) {
        vec3 o = rel - V(g + 13);
        return 0.6 * fract(atan(o.z, o.x) / (2.0 * PI) + near * 1.5) + 0.4 * near;
    }
    if (wipe == 23) {
        vec3 to = cos(radians(angle)) * normalize(V(g + 1)) + sin(radians(angle)) * normalize(V(g + 7));
        return 0.5 + atan(dot(rel, to) / (reach * 0.2)) / PI;
    }
    float layerOf = floor(at.y / cell) - floor(V(g + 10).y / cell);
    return clamp(0.5 + atan(layerOf * cell / (reach * 0.15)) / PI + (hash3(block) - 0.5) * 0.05, 0.0, 1.0);
}

// the edges of the blocks
float outlines(int g, vec2 uv, float cell) {
    vec3 rel = seen(g, uv);
    float d = length(rel);
    if (d > 300.0) {
        return 0.0;
    }
    vec3 f = fract((V(g + 10) + rel) / cell);
    vec3 e = min(f, 1.0 - f) * cell;
    vec3 n = facing(g, uv);
    e += step(0.6, n) * 9.0;
    float thick = max(0.025, d * length(V(g + 4)) / 256.0 / float(textureSize(InSampler, 0).y) * 2.0);
    return (1.0 - smoothstep(thick * 0.6, thick * 1.4, min(e.x, min(e.y, e.z)))) * exp(-d * 0.012);
}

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

vec3 side(int src, int at, int g, vec2 uv, float mirror, float split, float whip, vec2 whipDir) {
    vec2 c = (uv - 0.5 - vec2(P(at), P(at + 1))) * vec2(aspect, 1.0);
    c = turn(c, -P(at + 3)) / max(0.01, P(at + 2));
    float warp = P(at + 6);
    if (warp != 0.0) {
        c = turn(c, degrees(warp * exp(-dot(c, c) * 3.0)));
    }
    vec2 q = c / vec2(aspect, 1.0) + 0.5;
    int own = g == 72 ? 0 : 1;
    float burst = P(12 + 39 + own);
    if (burst > 0.001) {
        vec3 rel = seen(g, q);
        vec3 block = P(g) > 0.5 ? floor(place(g, rel) / piece(max(1.0, P(12 + 32)), rel)) : vec3(floor(q * vec2(16.0 * aspect, 16.0)), 0.0);
        q += (vec2(hash3(block), hash3(block + 31.0)) - 0.5) * burst * 0.6;
    }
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
    sum *= P(at + 5);
    float fog = P(12 + 35 + own);
    if (fog > 0.001) {
        float d = P(g) > 0.5 ? length(seen(g, q)) : 20.0;
        sum = mix(sum, rgb(12 + 37), max(1.0 - exp(-d * fog * fog * 0.6), smoothstep(0.8, 1.0, fog)));
    }
    return sum;
}

// ---- the two pictures as things in space: the eye is at z = -EYE, the screen at z = 0, y is 1 high

const float EYE = 1.6;
float hitT;
int hitPic;
vec2 hitQ;
float hitLight;

// a rectangle, upright, turned by phi around its own middle; r = which part of the picture is on it
void face(vec3 d, vec3 mid, float phi, vec2 size, int pic, vec4 r, bool both) {
    vec3 n = vec3(sin(phi), 0.0, -cos(phi));
    float dn = dot(d, n);
    if (abs(dn) < 1.0e-5 || !both && dn > 0.0) {
        return;
    }
    vec3 o = vec3(0.0, 0.0, -EYE);
    float t = dot(mid - o, n) / dn;
    if (t < 0.05 || t >= hitT) {
        return;
    }
    vec3 p = o + d * t - mid;
    vec2 k = vec2(p.x * cos(phi) + p.z * sin(phi), p.y) / size + 0.5;
    if (k.x < 0.0 || k.x > 1.0 || k.y < 0.0 || k.y > 1.0) {
        return;
    }
    hitT = t;
    hitPic = pic;
    hitQ = mix(r.xy, r.zw, k);
    hitLight = 0.4 + 0.6 * abs(cos(phi));
}

const vec4 ALL = vec4(0.0, 0.0, 1.0, 1.0);

vec2 shard(vec2 cell, vec2 size) {
    return (cell + 0.5 + (vec2(hash(cell + 2.3), hash(cell + 7.9)) - 0.5) * 0.8) / vec2(9.0, 5.0) * size - size * 0.5;
}

vec3 spin(vec3 v, vec3 k, float a) {
    return v * cos(a) + cross(k, v) * sin(a) + k * dot(k, v) * (1.0 - cos(a));
}

void inSpace(int kind, vec2 uv, float p, float angle, float count) {
    hitT = 1.0e6;
    hitPic = -1;
    hitQ = uv;
    hitLight = 1.0;
    vec2 full = vec2(aspect, 1.0);
    vec2 c = (uv - 0.5) * full;
    if (p <= 0.0 || p >= 1.0) {
        hitPic = p <= 0.0 ? 0 : 1;
        return;
    }
    if (kind == 9) { // shatter
        hitPic = 1;
        hitT = 1.0005;
        for (int k = 0; k < 45; k++) {
            vec2 cell = vec2(float(k % 9), float(k / 9));
            vec2 m = shard(cell, full);
            float t = clamp((p - 0.3 * length(m) / length(full * 0.5)) / 0.7, 0.0, 1.0);
            float h = hash(cell + 13.1);
            vec3 axis = normalize(vec3(hash(cell + 4.4) - 0.5, hash(cell + 5.5) - 0.5, h - 0.5) + 0.001);
            float a = -t * (2.0 + 4.0 * h);
            vec3 from = spin(vec3(-m - m * 1.2 * t - vec2(0.0, 3.5 * t * t), -EYE + (0.3 + h) * t), axis, a);
            vec3 to = spin(vec3(c, EYE), axis, a);
            float s = -from.z / to.z;
            if (s < 0.05 || s >= hitT) {
                continue;
            }
            vec2 l = from.xy + to.xy * s;
            if (dot(l, l) > 0.12) {
                continue;
            }
            l += m;
            if (abs(l.x) > full.x * 0.5 || abs(l.y) > 0.5) {
                continue;
            }
            vec2 home = floor((l / full + 0.5) * vec2(9.0, 5.0));
            float own = distance(l, m);
            bool mine = true;
            for (int j = 0; j < 9; j++) {
                vec2 o = home + vec2(float(j % 3) - 1.0, float(j / 3) - 1.0);
                if (o != cell && o.x >= 0.0 && o.y >= 0.0 && o.x < 9.0 && o.y < 5.0 && distance(l, shard(o, full)) < own) {
                    mine = false;
                    break;
                }
            }
            if (mine) {
                hitT = s;
                hitPic = 0;
                hitQ = l / full + 0.5;
                hitLight = 0.45 + 0.55 * abs(cos(a)) + smoothstep(0.0, 0.1, t) * 0.25 * h;
            }
        }
        return;
    }
    if (kind == 11) { // page
        vec2 dir = vec2(cos(radians(angle)), sin(radians(angle)));
        float half_ = (abs(dir.x) * full.x + abs(dir.y)) * 0.5;
        float rho = 0.12;
        float line = mix(half_, -half_ - rho, p);
        float x = dot(c, dir);
        float d = x - line;
        float s = d > rho ? -1.0 : d >= 0.0 ? rho * (PI - asin(d / rho)) : PI * rho - d;
        for (int k = 0; k < 2 && s >= 0.0; k++) {
            vec2 l = c + dir * (line + s - x);
            if (abs(l.x) <= full.x * 0.5 && abs(l.y) <= 0.5) {
                hitPic = k == 0 ? 2 : 0;
                hitQ = l / full + 0.5;
                hitLight = d >= 0.0 ? 0.55 + 0.45 * sqrt(max(0.0, 1.0 - d * d / rho / rho)) : 1.0;
                return;
            }
            s = d >= 0.0 ? rho * asin(d / rho) : d;
        }
        hitPic = 1;
        hitLight = 1.0 - 0.55 * exp(-max(0.0, d) / 0.12);
        return;
    }
    if (kind == 12) { // tunnel
        vec3 d = vec3(c, EYE);
        float far = 9.0 * (1.0 - p) * (1.0 - p);
        float e = min(1.0, p * 1.5);
        for (int k = 0; k < 4 && e < 1.0; k++) {
            vec2 s = vec2(float(k % 2), float(k / 2));
            vec2 m = (s - 0.5) * full * (0.5 + e * 1.3);
            face(d, vec3(m, -0.7 * e), 0.0, full * 0.5, 0, vec4(s * 0.5, s * 0.5 + 0.5), true);
        }
        if (hitPic >= 0) {
            return;
        }
        float tx = full.x * 0.5 / max(1.0e-5, abs(d.x));
        float ty = 0.5 / max(1.0e-5, abs(d.y));
        float t = min(tx, ty);
        if (t * EYE - EYE < far) {
            vec3 w = d * t;
            float z = w.z - EYE;
            hitPic = 0;
            hitQ = tx < ty ? vec2(1.0 - abs(1.0 - mod(z / full.x, 2.0)), w.y + 0.5) : vec2(w.x / full.x + 0.5, 1.0 - abs(1.0 - mod(z, 2.0)));
            hitLight = 0.7 * exp(-z * 0.22);
        } else {
            t = (far + EYE) / EYE;
            hitPic = 1;
            hitQ = d.xy * t / full + 0.5;
            hitLight = exp(-far * 0.12);
        }
        return;
    }
    if (kind == 13) { // globe
        float k = smoothstep(0.0, 0.3, p) * (1.0 - smoothstep(0.7, 1.0, p));
        float size = mix(length(full) * 0.62, 0.4, k);
        vec2 b = c / size;
        float l = dot(b, b);
        if (l >= 1.0) {
            return;
        }
        float lat = asin(clamp(b.y, -1.0, 1.0));
        float lon = asin(clamp(b.x / max(1.0e-4, cos(lat)), -1.0, 1.0));
        vec2 q = mix(uv, vec2(lon / PI + 0.5, lat / PI + 0.5), k);
        q.x += 4.0 * smoothstep(0.0, 1.0, p);
        float cell = floor(q.x);
        hitPic = cell < 2.0 ? 0 : 1;
        q.x -= cell;
        hitQ = vec2(mod(cell, 2.0) > 0.5 ? 1.0 - q.x : q.x, q.y);
        hitLight = mix(1.0, 0.25 + 0.85 * sqrt(1.0 - l), k);
        return;
    }
    // the others go to the left; the picture is turned for the other ways
    float a = radians(angle);
    bool lying = abs(sin(a)) > 0.7;
    bool back = (lying ? sin(a) : cos(a)) < 0.0;
    if (lying) {
        c = c.yx;
        full = full.yx;
    }
    if (back) {
        c.x = -c.x;
    }
    float w = full.x;
    vec3 d = vec3(c, EYE);
    if (kind == 1) { // cube
        float r = p * PI * 0.5;
        float z = w * 0.5 * (cos(r) + sin(r));
        face(d, vec3(-sin(r) * w * 0.5, 0.0, z - cos(r) * w * 0.5), -r, full, 0, ALL, false);
        face(d, vec3(cos(r) * w * 0.5, 0.0, z - sin(r) * w * 0.5), PI * 0.5 - r, full, 1, ALL, false);
    } else if (kind == 2) { // from inside the cube
        float r = p * PI * 0.5;
        face(d, vec3(-sin(r), 0.0, cos(r) - 1.0) * w * 0.5, r, full, 0, ALL, false);
        face(d, vec3(cos(r), 0.0, sin(r) - 1.0) * w * 0.5, r - PI * 0.5, full, 1, ALL, false);
    } else if (kind == 3) { // flip
        float r = p * PI;
        vec3 m = vec3(0.0, 0.0, sin(r) * w * 0.4);
        face(d, m, -r, full, 0, ALL, false);
        face(d, m, PI - r, full, 1, ALL, false);
    } else if (kind == 4 || kind == 5) { // doors
        float r = p * (kind == 4 ? 2.1 : 1.95);
        float part = kind == 4 ? 0.5 : 1.0;
        vec2 size = vec2(w * part, full.y);
        vec3 arm = vec3(cos(r), 0.0, -sin(r)) * size.x * 0.5;
        face(d, vec3(-w * 0.5, 0.0, 0.0) + arm, -r, size, 0, vec4(0.0, 0.0, part, 1.0), true);
        if (kind == 4) {
            face(d, vec3(w * 0.5 - arm.x, 0.0, arm.z), r, size, 0, vec4(0.5, 0.0, 1.0, 1.0), true);
        }
        float hold = hitT;
        face(d, vec3(0.0, 0.0, (1.0 - p) * 0.8 + 0.0005), 0.0, full, 1, ALL, true);
        if (hitT < hold) {
            hitLight = 0.35 + 0.65 * p;
        }
    } else if (kind >= 6 && kind <= 8) { // strips, tiles, cubes
        float n = max(1.0, kind == 6 ? count : floor(count * w / full.y + 0.5));
        float m = kind == 6 ? 1.0 : max(1.0, count);
        vec2 s = full / vec2(n, m);
        vec2 home = floor((c + full * 0.5) / s);
        for (int k = 0; k < 9; k++) {
            vec2 cell = home + vec2(float(k % 3) - 1.0, float(k / 3) - 1.0);
            if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= n || cell.y >= m) {
                continue;
            }
            float late = kind == 6 ? cell.x / max(1.0, n - 1.0) : (cell.x + cell.y) / max(1.0, n + m - 2.0);
            float own = clamp(p * 1.7 - 0.7 * late, 0.0, 1.0);
            vec3 mid = vec3((cell + 0.5) * s - full * 0.5, 0.0);
            vec4 part = vec4(cell / vec2(n, m), (cell + 1.0) / vec2(n, m));
            if (kind < 8) {
                face(d, mid, -own * PI, s, 0, part, false);
                face(d, mid, PI - own * PI, s, 1, part, false);
            } else {
                float r = own * PI * 0.5;
                mid.z = s.x * 0.5 * (cos(r) + sin(r));
                face(d, mid + vec3(-sin(r), 0.0, -cos(r)) * s.x * 0.5, -r, s, 0, part, false);
                face(d, mid + vec3(cos(r), 0.0, -sin(r)) * s.x * 0.5, PI * 0.5 - r, s, 1, part, false);
            }
        }
    } else if (kind == 10) { // cards
        float s = sin(PI * p);
        face(d, vec3(-w * 0.62 * s, 0.0, s * (0.7 + p) + 0.002 * p), 0.85 * s, full, 0, ALL, true);
        face(d, vec3(w * 0.62 * s, 0.0, s * (1.7 - p) + 0.002 * (1.0 - p)), -0.85 * s, full, 1, ALL, true);
    } else { // folded up
        vec2 q = c / full + 0.5;
        bool first = q.x < 1.0 - p;
        float squeeze = first ? p : 1.0 - p;
        q.x = first ? q.x / (1.0 - p) : (q.x - 1.0 + p) / p;
        float strip = q.x * count;
        q.y = 0.5 + (q.y - 0.5) * (1.0 + abs(fract(strip * 0.5) * 2.0 - 1.0) * squeeze * 0.35);
        if (q.y >= 0.0 && q.y <= 1.0) {
            hitPic = first ? 0 : 1;
            hitLight = 1.0 - squeeze * (mod(floor(strip), 2.0) > 0.5 ? 0.6 : 0.15);
        }
        hitQ = q;
    }
    if (back) {
        hitQ.x = 1.0 - hitQ.x;
    }
    if (lying) {
        hitQ = hitQ.yx;
    }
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
    int kind = int(P(at + 27) + 0.5);
    if (kind > 0) {
        inSpace(kind, uv, clamp(P(at + 28), 0.0, 1.0), angle, count);
        vec3 seenThere = rgb(at + 29);
        if (hitPic >= 0) {
            bool b = hitPic == 1;
            seenThere = side(int(P(b ? 2 : 1) + 0.5), at + (b ? 12 : 5), b ? 88 : 72, hitQ, mirror, split, whip, dir);
            if (hitPic == 2) {
                seenThere = mix(seenThere, vec3(0.93), 0.72);
            }
            seenThere *= hitLight;
        }
        return mix(seenThere, rgb(fx + 5), clamp(P(fx + 4), 0.0, 1.0));
    }
    float m;
    int g = P(at + 30) > 0.5 ? 88 : 72;
    if (P(g) < 0.5) {
        g = 160 - g;
    }
    bool world = P(g) > 0.5;
    float behind = 0.0; // how far the front has already gone past here
    if (wipe == 0) {
        m = progress;
    } else {
        float edge = max(soft, 0.0015);
        float s = clamp(wipe < 12 ? shape(wipe, uv, angle, count) : world ? worldShape(wipe, g, uv, angle, P(at + 31), max(1.0, P(at + 32)))
                : shape(8, uv, angle, 16.0), 0.0, 1.0);
        behind = progress * (1.0 + edge) - s - edge * 0.5;
        m = clamp((progress * (1.0 + edge) - s) / edge, 0.0, 1.0);
    }
    vec3 c = vec3(0.0);
    if (m < 0.999) {
        c += side(int(P(1) + 0.5), at + 5, 72, uv, mirror, split, whip, dir) * (1.0 - m);
    }
    if (m > 0.001) {
        c += side(int(P(2) + 0.5), at + 12, 88, uv, mirror, split, whip, dir) * m;
    }
    float during = smoothstep(0.0, 0.05, progress) * (1.0 - smoothstep(0.95, 1.0, progress));
    float grid = P(at + 38);
    if (grid > 0.001 && world) {
        float lines = outlines(g, uv, max(1.0, P(at + 32))) * grid;
        c = mix(c, rgb(at + 34) * 1.3, clamp(lines * (wipe == 0 ? 1.0 : during * exp(-abs(behind) * 7.0)), 0.0, 1.0));
    }
    if (wipe > 0 && P(at + 33) > 0.001) {
        float k = behind / 0.022;
        float shine = P(at + 33) * during * (exp(-k * k) + 0.25 * exp(-abs(k) * 0.35));
        c = mix(c, rgb(at + 34), clamp(shine, 0.0, 1.0)) + rgb(at + 34) * shine * 0.5;
    }
    return mix(min(c, 1.0), rgb(fx + 5), clamp(P(fx + 4), 0.0, 1.0));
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

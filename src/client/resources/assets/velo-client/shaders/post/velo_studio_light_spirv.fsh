#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio: light from something the studio put into the world (a glowing 3D text, a lamp) on everything around
// it, and a text's shadow. Values as in velo_studio_mix.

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

void main() {
    vec4 was = texture(InSampler, texCoord);
    vec2 w = vec2(texCoord.x, 1.0 - texCoord.y);
    fragColor = was;
    if (away(w) > 900.0) {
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
    bool text = P(0) < 1.5;
    float own = 0.0;
    vec3 c = was.rgb;
    if (text) {
        normal = V(15) / 256.0;
        across = V(18) / 256.0;
        upward = V(21) / 256.0;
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
    float reach = P(3);
    if (strength > 0.001 && own < 0.999) {
        vec3 half_ = V(12);
        float l2 = dot(half_, half_);
        float s = l2 < 1.0e-6 ? 0.0 : clamp(dot(at - middle, half_) / l2, -1.0, 1.0);
        vec3 to = middle + half_ * s - at;
        float d = length(to);
        float edge = clamp(1.0 - pow(d / reach, 4.0), 0.0, 1.0);
        float core = reach * 0.22;
        float fall = edge * edge / (1.0 + d * d / (core * core));
        float facing = clamp((dot(n, to / max(d, 1.0e-3)) + 0.25) / 1.25, 0.0, 1.0);
        float light = strength * fall * facing * (1.0 - own);
        vec3 glow = texelFetch(ParamsSampler, ivec2(8, 0), 0).rgb;
        // the surface's own colour also where it is nearly dark
        vec3 surface = c * 1.3 + sqrt(max(c, vec3(0.0))) * 0.35;
        vec3 add = surface * glow * light * 1.6 + glow * light * 0.03;
        c = c + add * (1.0 - 0.55 * clamp(c, 0.0, 1.0));
    }
    fragColor = vec4(clamp(c, 0.0, 1.0), was.a);
}

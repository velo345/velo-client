#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio, the glass editor: the finished frame in its place with round corners and a shadow, and around it
// the same frame very soft and dark, which the editor's panels lie on.

uniform sampler2D InSampler;
uniform sampler2D NearSampler;
uniform sampler2D SoftSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float P(int i) {
    vec3 c = floor(texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 4096.0 - 2048.0;
}

vec3 rgb(int i) {
    return texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb;
}

// 4-7 the part of the window that is the video, 12-15 where it goes, 16 accent, 17 darkness, 18 accent's strength,
// 19 corner radius in window heights, 20 blur
void main() {
    vec2 size = vec2(textureSize(InSampler, 0));
    vec2 uv = vec2(texCoord.x, 1.0 - texCoord.y);
    vec2 at = vec2(P(12), P(13));
    vec2 wide = vec2(P(14), P(15));
    vec2 q = (uv - at) / wide;
    // distance to the picture's round edge in pixels
    float r = P(19) * size.y;
    vec2 half_ = wide * size * 0.5;
    vec2 d = abs((q - 0.5) * wide * size) - half_ + r;
    float edge = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;

    vec3 soft = mix(texture(NearSampler, texCoord).rgb, texture(SoftSampler, texCoord).rgb, clamp(P(20), 0.0, 1.0));
    float lum = dot(soft, vec3(0.2126, 0.7152, 0.0722));
    // a bit more colour, and bright places (snow, sky) are pressed down so that white text stays readable
    soft = max(mix(vec3(lum), soft, 1.25), 0.0);
    soft *= P(17) / (0.14 + lum);
    vec3 accent = rgb(16);
    vec2 a = (uv - vec2(0.08, 0.0)) * vec2(size.x / size.y, 1.0);
    vec2 b = (uv - vec2(0.95, 1.05)) * vec2(size.x / size.y, 1.0);
    soft += accent * P(18) * (exp(-dot(a, a) * 2.2) + 0.7 * exp(-dot(b, b) * 2.0));
    // the picture's shadow
    float e = max(edge - 0.0, 0.0) / size.y;
    soft *= 1.0 - 0.5 * exp(-e * 55.0);
    // no steps in the soft gradients
    soft += (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;

    vec2 in_ = clamp(q, 0.001, 0.999);
    vec2 px = 0.25 * vec2(P(6), P(7)) / wide / size;
    vec2 w = vec2(P(4), P(5)) + in_ * vec2(P(6), P(7));
    w.y = 1.0 - w.y;
    vec3 sharp = (texture(InSampler, w + px).rgb + texture(InSampler, w - px).rgb + texture(InSampler, w + vec2(px.x, -px.y)).rgb
            + texture(InSampler, w + vec2(-px.x, px.y)).rgb) * 0.25;
    fragColor = vec4(mix(sharp, soft, clamp(edge + 0.5, 0.0, 1.0)), 1.0);
}

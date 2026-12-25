#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio: writes how far away everything in the window is (along the view, 0..1024 blocks) into the colour,
// 24 bits. Values as in velo_studio_mix: 0 near, 1 the far plane (1000 / far), 2 whether the depth runs from 1 down to 0.

uniform sampler2D InSampler;
uniform sampler2D InDepthSampler;
uniform sampler2D ParamsSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float P(int i) {
    vec3 c = floor(texelFetch(ParamsSampler, ivec2(i, 0), 0).rgb * 255.0 + 0.5);
    return (c.r * 65536.0 + c.g * 256.0 + c.b) / 4096.0 - 2048.0;
}

void main() {
    float d = texture(InDepthSampler, texCoord).r;
    float left = P(2) > 0.5 ? d : 1.0 - d;
    float farPart = P(1) / 1000.0;
    float z = left <= 0.0 ? 1024.0 : 1.0 / (left * (1.0 / P(0) - farPart) + farPart);
    float n = floor(clamp(z / 1024.0, 0.0, 1.0) * 16777215.0);
    float r = floor(n / 65536.0);
    float g = floor((n - r * 65536.0) / 256.0);
    fragColor = vec4(r / 255.0, g / 255.0, (n - r * 65536.0 - g * 256.0) / 255.0, 1.0);
}

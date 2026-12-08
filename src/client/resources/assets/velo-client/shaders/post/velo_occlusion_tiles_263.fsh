#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Turbo hidden sections: each output pixel covers 8x8 pixels of the depth buffer and keeps the farthest and the
// nearest value of them (reversed depth: smaller is farther, 0 = nothing drawn). With the explicit location 26.3 compiles against.

uniform sampler2D DepthSampler;

layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 size = textureSize(DepthSampler, 0);
    ivec2 base = ivec2(gl_FragCoord.xy) * 8;
    float farthest = 1.0;
    float nearest = 0.0;
    for (int y = 0; y < 8; y++) {
        for (int x = 0; x < 8; x++) {
            float depth = texelFetch(DepthSampler, min(base + ivec2(x, y), size - 1), 0).r;
            farthest = min(farthest, depth);
            nearest = max(nearest, depth);
        }
    }
    fragColor = vec4(farthest, nearest, 0.0, 1.0);
}

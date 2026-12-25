#version 330

// Velo Turbo hidden sections on 1.21.11: two output pixels per 8x8 tile of the depth buffer, each carrying the bits of one
// float - the farthest value in the left one, the nearest in the right one, both as reversed depth (smaller is farther,
// 0 = nothing drawn). The buffer here holds ordinary depth, 1 = nothing drawn.

uniform sampler2D DepthSampler;

out vec4 fragColor;

void main() {
    ivec2 size = textureSize(DepthSampler, 0);
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    ivec2 base = ivec2(pixel.x / 2, pixel.y) * 8;
    float lowest = 1.0;
    float highest = 0.0;
    for (int y = 0; y < 8; y++) {
        for (int x = 0; x < 8; x++) {
            float depth = texelFetch(DepthSampler, min(base + ivec2(x, y), size - 1), 0).r;
            lowest = min(lowest, depth);
            highest = max(highest, depth);
        }
    }
    // the farthest one leans a hair farther, for the rounding of depth values close to 1
    float value = (pixel.x & 1) == 0 ? max(1.0 - highest - 6.0e-8, 0.0) : 1.0 - lowest;
    uint bits = floatBitsToUint(value);
    fragColor = vec4(uvec4(bits, bits >> 8u, bits >> 16u, bits >> 24u) & 255u) / 255.0;
}

#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo GPU particles on 26.3 (GpuParticles): vanilla's core/particle vertex shader for particles whose quad is built
// here instead of on the CPU. The two uniform blocks are the game's own per-particle arrays, copied as they are
// (QuadParticleRenderState$Storage), a window of VELO_WINDOW particles per draw:
//   VeloQuads  3 vec4 per particle: x, y, z, qx | qy, qz, qw, size | u0, u1, v0, v1
//   VeloExtra  2 ints per particle: colour (ARGB), light (block | sky << 16)
// Four vertices per particle through the sequential quad indices: gl_VertexIndex / 4 is the particle, % 4 the corner.

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(std140) uniform VeloQuads {
    vec4 Quads[VELO_WINDOW * 3];
};
layout(std140) uniform VeloExtra {
    ivec4 Extra[VELO_WINDOW / 2];
};

layout(location = 0) in vec3 Position; // a buffer of zeros: the pipeline wants a vertex buffer

uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec2 texCoord0;
layout(location = 3) out vec4 vertexColor;

void main() {
    int particle = gl_VertexIndex >> 2;
    int corner = gl_VertexIndex & 3;
    vec4 a = Quads[particle * 3];
    vec4 b = Quads[particle * 3 + 1];
    vec4 uv = Quads[particle * 3 + 2];

    // vanilla's corners (1,-1), (1,1), (-1,1), (-1,-1) turned by the particle's quaternion
    float side = corner < 2 ? 1.0 : -1.0;
    float up = corner == 1 || corner == 2 ? 1.0 : -1.0;
    float qx = a.w;
    float qy = b.x;
    float qz = b.y;
    float qw = b.z;
    float k = 1.0 / (qx * qx + qy * qy + qz * qz + qw * qw);
    vec3 right = vec3(qx * qx - qy * qy - qz * qz + qw * qw, 2.0 * (qx * qy + qz * qw), 2.0 * (qx * qz - qy * qw)) * k;
    vec3 above = vec3(2.0 * (qx * qy - qz * qw), qy * qy - qx * qx - qz * qz + qw * qw, 2.0 * (qy * qz + qx * qw)) * k;
    vec3 world = (right * side + above * up) * b.w + a.xyz + Position;

    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);

    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);
    texCoord0 = vec2(corner < 2 ? uv.y : uv.x, up > 0.0 ? uv.z : uv.w);

    ivec4 pair = Extra[particle >> 1];
    ivec2 colorLight = (particle & 1) == 0 ? pair.xy : pair.zw;
    int c = colorLight.x;
    vec4 color = vec4((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >> 24) & 255) / 255.0;
    ivec2 light = ivec2(colorLight.y & 65535, (colorLight.y >> 16) & 65535);
    vertexColor = color * sample_lightmap(Sampler2, light);
}

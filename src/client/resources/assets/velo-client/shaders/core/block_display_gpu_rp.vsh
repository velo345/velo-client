#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 (renderpearl) version of block_display_gpu.vsh - same instance layout (see there), written like vanilla 26.3's
// core/item.vsh: #include, explicit locations matching vanilla's item fragment shader, the OIT_ALPHA_ONLY guards.
// Per display 4 texels in VeloInstances (RGBA32F): three rows of the pose, then the display's light (block x, sky y).
// UV2 of a vertex is the quad's own captured light; vanilla writes the per-component maximum of it and the display's.

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

uniform samplerBuffer VeloInstances;

layout(std140) uniform VeloBatch {
    ivec4 Batch;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 6) in vec3 Normal;

#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif
layout(location = 2) out vec4 vertexColor;
#ifndef OIT_ALPHA_ONLY
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec4 overlayColor;
#endif

layout(location = 5) out vec2 texCoord0;

void main() {
    int base = Batch.x + gl_InstanceIndex * 4;
    vec4 r0 = texelFetch(VeloInstances, base);
    vec4 r1 = texelFetch(VeloInstances, base + 1);
    vec4 r2 = texelFetch(VeloInstances, base + 2);
    vec4 head = texelFetch(VeloInstances, base + 3);
    vec4 local = vec4(Position, 1.0);
    vec3 world = vec3(dot(r0, local), dot(r1, local), dot(r2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);

    #ifndef OIT_ALPHA_ONLY
    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);
    #endif

    // normal matrix = inverse transpose of the pose's 3x3 (cofactors; the sign keeps mirrored poses right), normalised,
    // then stored the way the vertex buffer stores a normal (signed byte, truncated) - what vanilla's shader would read
    mat3 m = transpose(mat3(r0.xyz, r1.xyz, r2.xyz));
    vec3 c0 = cross(m[1], m[2]);
    vec3 c1 = cross(m[2], m[0]);
    vec3 c2 = cross(m[0], m[1]);
    float det = dot(m[0], c0);
    vec3 normal = normalize(mat3(c0, c1, c2) * Normal * (det < 0.0 ? -1.0 : 1.0));
    // (a hair away from zero first: a GPU's normalize may land one ulp under 1.0 where the CPU's gives exactly 1.0)
    vec3 q = clamp(normal, -1.0, 1.0) * 127.0;
    normal = trunc(q + sign(q) * 0.002) / 127.0;
    if (det == 0.0) {
        // a flattened display (a scale of 0): vanilla's normal matrix is singular, its normals are stored as 0
        normal = vec3(0.0);
    }

    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, Color);
    #ifndef OIT_ALPHA_ONLY
    lightMapColor = sample_lightmap(Sampler2, max(UV2, ivec2(int(head.x), int(head.y))));
    overlayColor = texelFetch(Sampler1, UV1, 0);
    #endif

    texCoord0 = UV0;
}

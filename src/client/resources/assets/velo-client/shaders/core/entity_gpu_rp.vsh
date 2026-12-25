#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 (renderpearl) version of entity_gpu.vsh - same instance layout (see there), written like vanilla 26.3's
// core/entity.vsh: #include, explicit locations matching vanilla's entity / glint fragment shaders, the OIT_ALPHA_ONLY
// guards of the order-independent transparency stages and the GLINT (single-pass glint) output.
// VELO_GLINT = the twin of a core/glint pipeline (glint.vsh's outputs).

#ifndef VELO_GLINT
#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)
#include <minecraft:light.glsl>
#endif
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

uniform samplerBuffer VeloInstances;

layout(std140) uniform VeloBatch {
    ivec4 Batch;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

// the base layer and an EQUAL-depth layer over it must produce bit-identical depth
invariant gl_Position;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;

#ifdef VELO_GLINT
layout(location = 2) out vec2 texCoord0;
#else

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler1;
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler2;
#endif

#ifdef PER_FACE_LIGHTING
layout(location = 2) out vec4 vertexPerFaceColorBack;
layout(location = 3) out vec4 vertexPerFaceColorFront;
#else
layout(location = 2) out vec4 vertexColor;
#endif

#ifndef EMISSIVE
layout(location = 4) out vec4 lightMapColor;
#endif

#ifndef NO_OVERLAY
layout(location = 5) out vec4 overlayColor;
#endif

layout(location = 6) out vec2 texCoord0;
#ifdef GLINT
layout(location = 7) out vec2 texCoordGlint;
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
// vanilla's sample_lightmap (inlined: no dependency on a version-specific include)
vec4 velo_sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}
#endif
#endif

void main() {
    int base = Batch.x + gl_InstanceIndex * UV1.y;
    int part = base + 3 + UV1.x * 3;
    vec4 r0 = texelFetch(VeloInstances, part);
    vec4 r1 = texelFetch(VeloInstances, part + 1);
    vec4 r2 = texelFetch(VeloInstances, part + 2);
    vec4 local = vec4(Position, 1.0);
    vec3 world = vec3(dot(r0, local), dot(r1, local), dot(r2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);

    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

    vec4 uvTransform = texelFetch(VeloInstances, base + 2);
    vec2 uv = uvTransform.zw + UV0 * uvTransform.xy;

#ifdef VELO_GLINT
    texCoord0 = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
#else
    vec4 head = texelFetch(VeloInstances, base);
    vec4 color = Color * texelFetch(VeloInstances, base + 1);

    // normal matrix = inverse transpose of the part's 3x3 (cofactors; the sign keeps mirrored parts right)
    mat3 m = transpose(mat3(r0.xyz, r1.xyz, r2.xyz));
    vec3 c0 = cross(m[1], m[2]);
    vec3 c1 = cross(m[2], m[0]);
    vec3 c2 = cross(m[0], m[1]);
    float det = dot(m[0], c0);
    vec3 normal = normalize(mat3(c0, c1, c2) * Normal * (det < 0.0 ? -1.0 : 1.0));

#ifdef PER_FACE_LIGHTING
    vec2 light = minecraft_compute_light(Light0_Direction, Light1_Direction, normal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-light, color);
    vertexPerFaceColorFront = minecraft_mix_light_separate(light, color);
#elif defined(NO_CARDINAL_LIGHTING)
    vertexColor = color;
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, color);
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
    lightMapColor = velo_sample_lightmap(Sampler2, ivec2(int(head.x), int(head.y)));
#endif

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
    overlayColor = texelFetch(Sampler1, ivec2(int(head.z), int(head.w)), 0);
#endif

    texCoord0 = uv;
#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
#endif

#ifdef GLINT
    texCoordGlint = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
#endif
#endif
}

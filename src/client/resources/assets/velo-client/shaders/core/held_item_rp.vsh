#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Turbo GPU item meshes on 26.3 (GpuHeldMeshes): vanilla's core/item vertex shader for cut-out items, except that the
// mesh is stored once in the model's own space:
//   ModelViewMat = view * pose, TextureMat = pose (for normals and fog), ModelOffset = (block light, sky light, overlay)

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 6) in vec3 Normal;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec4 overlayColor;
layout(location = 5) out vec2 texCoord0;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vec3 world = (TextureMat * vec4(Position, 1.0)).xyz;
    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normalize(mat3(TextureMat) * Normal), Color);
    lightMapColor = sample_lightmap(Sampler2, ivec2(int(ModelOffset.x), int(ModelOffset.y)));
    int overlay = int(ModelOffset.z);
    overlayColor = texelFetch(Sampler1, ivec2(overlay & 0xFFFF, overlay >> 16), 0);

    texCoord0 = UV0;
}

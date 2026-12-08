#version 330

// Velo Turbo GPU item meshes on 1.21.10 / 1.21.11 (GpuHeldMeshes): vanilla's rendertype_item_entity_translucent_cull
// vertex shader, except that the mesh is stored once in the model's own space:
//   ModelViewMat = view * pose, TextureMat = pose (for normals and fog), ModelOffset = (block light, sky light, overlay)

#moj_import <minecraft:light.glsl>
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in vec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
out vec2 texCoord1;
out vec2 texCoord2;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vec3 world = (TextureMat * vec4(Position, 1.0)).xyz;
    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

    int overlay = int(ModelOffset.z);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normalize(mat3(TextureMat) * Normal), Color)
            * texelFetch(Sampler2, ivec2(ModelOffset.xy) / 16, 0);
    texCoord0 = UV0;
    texCoord1 = vec2(overlay & 15, overlay >> 4);
    texCoord2 = ModelOffset.xy;
}

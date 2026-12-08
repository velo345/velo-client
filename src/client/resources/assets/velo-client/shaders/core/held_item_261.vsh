#version 330

// Velo Turbo GPU item meshes on 26.1 (GpuHeldMeshes): vanilla's core/item vertex shader, except that the mesh is stored
// once in the model's own space:
//   ModelViewMat = view * pose, TextureMat = pose (for normals and fog), ModelOffset = (block light, sky light, -)

#moj_import <minecraft:light.glsl>
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vec3 world = (TextureMat * vec4(Position, 1.0)).xyz;
    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normalize(mat3(TextureMat) * Normal), Color)
            * sample_lightmap(Sampler2, ivec2(int(ModelOffset.x), int(ModelOffset.y)));

    texCoord0 = UV0;
}

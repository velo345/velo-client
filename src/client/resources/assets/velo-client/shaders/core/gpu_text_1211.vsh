#version 330

// Velo Turbo GPU text on 1.21.11 (GpuTextMeshes): vanilla's rendertype_text* vertex shaders, except that the text is
// stored once in its own space instead of being re-posed and re-written on the CPU every frame:
//   ModelViewMat = view * pose   (positions)
//   TextureMat   = pose          (camera-relative world space, what vanilla's CPU-posed vertices carried: fog distances)
// VELO_BACKGROUND: the background quads (no texture); VELO_SEE_THROUGH: no fog, no lightmap. Vanilla's fragment shaders.

#ifndef VELO_SEE_THROUGH
#moj_import <minecraft:fog.glsl>
#endif
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
#ifndef VELO_BACKGROUND
in vec2 UV0;
#endif
#ifndef VELO_SEE_THROUGH
in ivec2 UV2;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
#endif

out vec4 vertexColor;
#ifndef VELO_BACKGROUND
out vec2 texCoord0;
#endif

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

#ifndef VELO_SEE_THROUGH
    vec3 world = (TextureMat * vec4(Position, 1.0)).xyz;
    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);
    vertexColor = Color * texelFetch(Sampler2, UV2 / 16, 0);
#else
    vertexColor = Color;
#endif
#ifndef VELO_BACKGROUND
    texCoord0 = UV0;
#endif
}

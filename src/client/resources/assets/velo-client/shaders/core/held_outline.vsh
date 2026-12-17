#version 330

// Velo Turbo GPU item meshes (GpuHeldMeshes), glowing outlines: vanilla's core/rendertype_outline vertex shader on the
// item's own mesh (ENTITY vertices in the model's space):
//   ModelViewMat   = view * pose
//   ColorModulator = the outline colour (vanilla wrote it into every vertex)
// The fragment shader is vanilla's core/rendertype_outline.

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = vec4(1.0);
    texCoord0 = UV0;
}

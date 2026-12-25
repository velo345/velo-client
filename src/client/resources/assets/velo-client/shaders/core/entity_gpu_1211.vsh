#version 330

// Velo GPU entities on 1.21.11 (GpuModelMeshes): vanilla's 1.21.11 entity vertex shader (core/entity, same switches; with
// VELO_GLINT its core/glint) for models whose cubes are stored once on the graphics card, each vertex tagged with its
// model part (UV1.x) and the model's per-instance stride in vec4s (UV1.y). Per frame only the instances' data is
// uploaded; every draw reads a 64 KiB window of it (VeloInstances) that starts at the draw's first instance:
//   vec4 0       block light, sky light, overlay u, overlay v   (what vanilla wrote into UV2 / UV1 of every vertex)
//   vec4 1       tint colour (what vanilla wrote into Color)
//   vec4 2       uv scale (xy) + offset (zw): atlas sprites (armour trims, banner patterns), identity otherwise
//   vec4 3 + 3p  the part's pose as three rows of an affine matrix (camera-relative world space - exactly the matrix
//                vanilla's ModelPart walk multiplied every vertex with on the CPU); zero = part not drawn
// DynamicTransforms is vanilla's own for the render layer, so the fragment shader (vanilla's, unchanged) sees what it
// always sees.

#ifndef VELO_GLINT
#moj_import <minecraft:light.glsl>
#endif
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

layout(std140) uniform VeloInstances {
    vec4 Inst[4096];
};

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

// the base layer and its glint / trim layer (EQUAL depth test) must produce bit-identical depth
invariant gl_Position;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec2 texCoord0;

#ifndef VELO_GLINT
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

#ifdef PER_FACE_LIGHTING
out vec4 vertexPerFaceColorBack;
out vec4 vertexPerFaceColorFront;
#else
out vec4 vertexColor;
#endif
out vec4 lightMapColor;
out vec4 overlayColor;
#endif

void main() {
    int base = gl_InstanceID * UV1.y;
    int part = base + 3 + UV1.x * 3;
    vec4 r0 = Inst[part];
    vec4 r1 = Inst[part + 1];
    vec4 r2 = Inst[part + 2];
    vec4 local = vec4(Position, 1.0);
    vec3 world = vec3(dot(r0, local), dot(r1, local), dot(r2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);

    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

    vec4 uvTransform = Inst[base + 2];
    vec2 uv = uvTransform.zw + UV0 * uvTransform.xy;

#ifdef VELO_GLINT
    texCoord0 = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
#else
    vec4 head = Inst[base];
    vec4 color = Color * Inst[base + 1];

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
#ifndef EMISSIVE
    lightMapColor = texelFetch(Sampler2, ivec2(int(head.x), int(head.y)) / 16, 0);
#endif
    overlayColor = texelFetch(Sampler1, ivec2(int(head.z), int(head.w)), 0);

    texCoord0 = uv;
#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
#endif
#endif
}

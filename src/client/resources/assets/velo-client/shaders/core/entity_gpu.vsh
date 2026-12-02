#version 330

// Velo GPU entities (GpuModelMeshes): vanilla's entity vertex shader (core/entity, same switches) for models whose cubes
// are stored once on the graphics card, each vertex tagged with its model part (UV1.x) and the model's per-instance
// stride (UV1.y). Per frame only the instances' data is uploaded, in the texel buffer VeloInstances (RGBA32F):
//   texel 0      block light, sky light, overlay u, overlay v   (what vanilla wrote into UV2 / UV1 of every vertex)
//   texel 1      tint colour (what vanilla wrote into Color)
//   texel 2      uv scale (xy) + offset (zw): atlas sprites (armour trims), identity otherwise
//   texel 3 + 3p the part's pose as three rows of an affine matrix (camera-relative world space - exactly the
//                matrix vanilla's ModelPart walk multiplied every vertex with on the CPU); zero = part not drawn
// VeloBatch.x is the first texel of the draw's first instance (instanced draws: + gl_InstanceID * stride).
// DynamicTransforms is vanilla's own for the render type (ModelViewMat, ColorModulator, TextureMat), so the fragment
// shader (vanilla's, unchanged) sees what it always sees. VELO_GLINT = the enchantment glint variant (core/glint).

#ifndef VELO_GLINT
#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)
#moj_import <minecraft:light.glsl>
#endif
#endif
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

uniform samplerBuffer VeloInstances;

layout(std140) uniform VeloBatch {
    ivec4 Batch;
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
#ifndef NO_OVERLAY
uniform sampler2D Sampler1;
#endif

#ifndef EMISSIVE
uniform sampler2D Sampler2;
#endif

#ifdef PER_FACE_LIGHTING
out vec4 vertexPerFaceColorBack;
out vec4 vertexPerFaceColorFront;
#else
out vec4 vertexColor;
#endif

#ifndef EMISSIVE
out vec4 lightMapColor;
#endif

#ifndef NO_OVERLAY
out vec4 overlayColor;
#endif
#endif

#if !defined(VELO_GLINT) && !defined(EMISSIVE)
// vanilla's sample_lightmap (inlined: no dependency on a version-specific include)
vec4 velo_sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}
#endif

void main() {
    int base = Batch.x + gl_InstanceID * UV1.y;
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

#ifndef EMISSIVE
    lightMapColor = velo_sample_lightmap(Sampler2, ivec2(int(head.x), int(head.y)));
#endif

#ifndef NO_OVERLAY
    overlayColor = texelFetch(Sampler1, ivec2(int(head.z), int(head.w)), 0);
#endif

    texCoord0 = uv;
#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
#endif
#endif
}

#version 330

// Velo GPU block displays on 26.1 (GpuBlockDisplays): vanilla's 26.1 entity vertex shader (core/entity, same switches)
// for block meshes stored once on the graphics card in their own model space (captured through the block feature
// renderer's own quad writer with an identity pose and light 0). Per frame only the instances are uploaded; 26.1 has no
// float texel buffers, so every draw reads a 64 KiB uniform window of them (VeloInstances) that starts at the draw's first
// instance, 4 vec4s per block:
//   vec4 0..2  the block's pose as three rows of an affine matrix (camera-relative, exactly what vanilla multiplied every
//              vertex with on the CPU)
//   vec4 3     its light: block (x) and sky (y) as vanilla wrote them into UV2
// UV2 of a vertex is the quad's own light (emission, else 0); vanilla writes the per-component maximum of that and the
// submit's light. DynamicTransforms is vanilla's own for the render type.

#moj_import <minecraft:light.glsl>
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

layout(std140) uniform VeloInstances {
    vec4 Inst[4096];
};

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

#ifndef NO_OVERLAY
uniform sampler2D Sampler1;
#endif

#ifndef EMISSIVE
uniform sampler2D Sampler2;
#endif

out float sphericalVertexDistance;
out float cylindricalVertexDistance;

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

out vec2 texCoord0;

void main() {
    int base = gl_InstanceID * 4;
    vec4 r0 = Inst[base];
    vec4 r1 = Inst[base + 1];
    vec4 r2 = Inst[base + 2];
    vec4 head = Inst[base + 3];
    vec4 local = vec4(Position, 1.0);
    vec3 world = vec3(dot(r0, local), dot(r1, local), dot(r2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);

    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

    // normal matrix = inverse transpose of the 3x3 (cofactors; the sign keeps mirrored poses right), normalised, then
    // stored the way the vertex buffer stores a normal (signed byte, truncated); a flattened block (scale 0) has a
    // singular matrix - vanilla's normals come out NaN and are stored as 0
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
        normal = vec3(0.0);
    }

#ifdef PER_FACE_LIGHTING
    vec2 light = minecraft_compute_light(Light0_Direction, Light1_Direction, normal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-light, Color);
    vertexPerFaceColorFront = minecraft_mix_light_separate(light, Color);
#elif defined(NO_CARDINAL_LIGHTING)
    vertexColor = Color;
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, Color);
#endif

#ifndef EMISSIVE
    lightMapColor = sample_lightmap(Sampler2, max(UV2, ivec2(int(head.x), int(head.y))));
#endif

#ifndef NO_OVERLAY
    overlayColor = texelFetch(Sampler1, UV1, 0);
#endif

    texCoord0 = UV0;

#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
#endif
}

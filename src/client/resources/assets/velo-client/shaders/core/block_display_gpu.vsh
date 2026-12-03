#version 330

// Velo GPU block displays (GpuBlockDisplays, 26.2 only): vanilla's item vertex shader (core/item) for block display meshes
// stored once on the graphics card in their own model space (captured with an identity pose and no light). Per frame only
// the instances are uploaded, in the texel buffer VeloInstances (RGBA32F), 4 texels per display:
//   texel 0..2  the display's pose as three rows of an affine matrix (camera-relative, exactly the matrix vanilla's
//               block model writer multiplied every vertex with on the CPU)
//   texel 3     the display's light: block (x) and sky (y) as vanilla wrote them into UV2
// UV2 of a vertex is the quad's own light (emissive / light emission, else 0); vanilla writes the per-component maximum of
// that and the display's light. VeloBatch.x is the first texel of the draw's first instance (+ gl_InstanceID * 4).
// DynamicTransforms is vanilla's own for the render type, so the fragment shader (vanilla's, unchanged) sees what it always sees.

#moj_import <minecraft:light.glsl>
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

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

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec4 lightMapColor;
out vec4 overlayColor;

out vec2 texCoord0;

void main() {
    int base = Batch.x + gl_InstanceID * 4;
    vec4 r0 = texelFetch(VeloInstances, base);
    vec4 r1 = texelFetch(VeloInstances, base + 1);
    vec4 r2 = texelFetch(VeloInstances, base + 2);
    vec4 head = texelFetch(VeloInstances, base + 3);
    vec4 local = vec4(Position, 1.0);
    vec3 world = vec3(dot(r0, local), dot(r1, local), dot(r2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);

    sphericalVertexDistance = fog_spherical_distance(world);
    cylindricalVertexDistance = fog_cylindrical_distance(world);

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
        // a flattened display (a scale of 0): vanilla's normal matrix is the inverse of a singular matrix, its normals
        // come out NaN and are stored as 0 - lit by the ambient term only
        normal = vec3(0.0);
    }

    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, Color);
    lightMapColor = sample_lightmap(Sampler2, max(UV2, ivec2(int(head.x), int(head.y))));
    overlayColor = texelFetch(Sampler1, UV1, 0);

    texCoord0 = UV0;
}

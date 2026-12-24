#version 330 core

#moj_import <sodium:globals.glsl>
#moj_import <sodium:fog.glsl>
#moj_import <sodium:chunk_vertex.glsl>
#define VELO_VERTEX
#moj_import <minecraft:velo_lib.glsl>

out vec4 v_Color;
out vec2 v_TexCoord;

// always written: the fragment shader reads both (Sodium 0.9.4 no longer defines USE_FOG)
out vec2 v_FragDistance;
out float fadeFactor;

out vec3 v_VeloPos;
out vec2 v_VeloLight;
out float v_VeloWater;
out vec4 v_VeloTint;
out float v_VeloLava;
out float v_VeloEmissive;
out vec2 v_VeloFlow;
// Velo's light of an axis-aligned face, worked out per vertex (rgb light, a: sunlight share); a < 0: the fragment
// shader lights it (plants and other quads that aren't axis-aligned, or meshes without face codes)
out vec4 v_VeloShade;

uniform isamplerBuffer u_SectionTimeInfo;

#ifdef VULKAN
layout(push_constant) uniform PC {
    vec3 u_RegionOffset;
    int u_CurrentTime;
    uint u_RegionID;
};
#else
uniform vec3 u_RegionOffset;
uniform int u_CurrentTime;
uniform uint u_RegionID;
#endif

uniform sampler2D u_LightTex; // The light map texture sampler

uvec3 _get_relative_chunk_coord(uint pos) {
    // Packing scheme is defined by LocalSectionIndex
    return uvec3(pos) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
}

vec3 _get_draw_translation(uint pos) {
    return _get_relative_chunk_coord(pos) * vec3(16.0);
}

void main() {
    _vert_init();

    // Transform the chunk-local vertex position into world model space
    vec3 translation = u_RegionOffset + _get_draw_translation(_draw_id);
    vec3 position = _vert_position + translation;
#ifndef USE_FOG
    position -= u_CameraOffset; // Sodium 0.9.4+, the first without USE_FOG, draws relative to a camera offset
#endif

    // Sway code in the colour's alpha (255 = rigid): decode, then back to opaque.
    int veloRaw = int(255.0 - floor(_vert_color.a * 255.0 + 0.5));
    int veloCode = veloRaw & 31;
    int veloFace = veloRaw >> 5;
    if (veloFace > 0) {
        _vert_color.a = 1.0;
    }
    v_VeloLava = veloCode == 6 ? 1.0 : 0.0;
    // material: 1 light source, 2 powered redstone, 3 glass, 4 leaves, 5 plants (light shines through those two)
    v_VeloEmissive = veloCode >= 7 && veloCode <= 9 ? float(veloCode - 6) : veloCode == 2 ? 4.0 : veloCode == 3 || veloCode == 4 ? 5.0 : 0.0;
    // 16..31: flowing water, direction (veloCode - 16) / 16 of a turn
    bool veloFlowing = veloCode >= 16 && veloCode <= 31;
    float flowAngle = float(veloCode - 16) / 16.0 * 6.2831853;
    v_VeloFlow = veloFlowing ? vec2(cos(flowAngle), sin(flowAngle)) : vec2(0.0);
    if ((veloCode >= 5 && veloCode <= 9) || veloFlowing) {
        _vert_color.a = 1.0;
    }
    if (veloCode >= 2 && veloCode <= 4) {
        _vert_color.a = 1.0;
        if (velo_on()) {
            position += velo_sway(position, veloCode);
        }
    }

    v_VeloWater = 0.0;
    if (velo_on() && velo_flag(VELO_WATER) && (veloCode == 5 || veloFlowing || velo_water_tint(_vert_color.rgb))) {
        v_VeloWater = 1.0;
        if (!veloFlowing) {
            position.y += velo_water_offset(position, _vert_position.y); // still water only: flowing surfaces tore apart
        }
    }

    v_FragDistance = getFragDistance(position);

    int chunkId = int(_draw_id);
    int chunkFade = texelFetch(u_SectionTimeInfo, int((u_RegionID * 256u) + uint(chunkId))).r;
    int fadeTime = u_CurrentTime - chunkFade;
    float elapsed = float(fadeTime);
    float fade = clamp(float(u_CurrentTime - chunkFade) * u_FadePeriodInv, 0.0, 1.0);
    fadeFactor = (chunkFade < 0) ? 1.0 : fade;

    // Transform the vertex position into model-view-projection space
    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0);

    // Add the light color to the vertex color, and pass the texture coordinates to the fragment shader
    v_Color = _vert_color * texture(u_LightTex, _vert_tex_light_coord);
    v_TexCoord = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord; // FMA for precision
    v_VeloPos = position;
    v_VeloLight = clamp(_vert_tex_light_coord * (256.0 / 240.0), 0.0, 1.0);
    v_VeloTint = _vert_color;
    v_VeloShade = vec4(0.0, 0.0, 0.0, -1.0);
    if (veloFace > 0 && velo_on() && !velo_ab_flat()) {
        // The light only depends on the face, the light levels and the sun: per vertex instead of per pixel (cheaper,
        // and the light levels interpolate across the face just the same).
        vec3 n = velo_face_dir(veloFace);
        float ndl = dot(n, velo_light_dir());
        if (v_VeloEmissive > 3.5) {
            ndl = velo_foliage_ndl(ndl, position, v_VeloEmissive > 4.5 ? 0.75 : 1.0);
        }
        v_VeloShade = velo_shade(vec3(1.0), v_VeloLight, ndl);
        v_VeloTint.rgb = velo_unshade(_vert_color.rgb, n);
    }
}

#version 330 core

#moj_import <sodium:globals.glsl>
#moj_import <sodium:fog.glsl>
#moj_import <sodium:chunk_material.glsl>
#moj_import <minecraft:velo_lib.glsl>

in vec4 v_Color; // The interpolated vertex color
in vec2 v_TexCoord; // The interpolated block texture coordinates
in vec2 v_FragDistance; // The fragment's distance from the camera (cylindrical and spherical)
in float fadeFactor;
in vec3 v_VeloPos;
in vec2 v_VeloLight;
in float v_VeloWater;
in vec4 v_VeloTint;
in float v_VeloLava;
in float v_VeloEmissive;
in vec2 v_VeloFlow;
in vec4 v_VeloShade;

uniform sampler2D u_BlockTex; // The block texture

out vec4 fragColor; // The output fragment for the color framebuffer

vec4 sampleNearest(sampler2D source, vec2 uv, vec2 pixelSize, vec2 du, vec2 dv, vec2 texelScreenSize) {
    // Convert our UV back up to texel coordinates and find out how far over we are from the center of each pixel
    vec2 uvTexelCoords = uv / pixelSize;
    vec2 texelCenter = round(uvTexelCoords) - 0.5f;
    vec2 texelOffset = uvTexelCoords - texelCenter;

    // Move our offset closer to the texel center based on texel size on screen
    texelOffset = (texelOffset - 0.5f) * pixelSize / texelScreenSize + 0.5f;
    texelOffset = clamp(texelOffset, 0.0f, 1.0f);

    uv = (texelCenter + texelOffset) * pixelSize;
    return textureGrad(source, uv, du, dv);
}

vec4 sampleNearest(sampler2D source, vec2 uv, vec2 pixelSize) {
    vec2 du = dFdx(uv);
    vec2 dv = dFdy(uv);
    vec2 texelScreenSize = sqrt(du * du + dv * dv);
    return sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);
}

// Rotated Grid Super-Sampling
vec4 sampleRGSS(sampler2D source, vec2 uv, vec2 pixelSize) {
    vec2 du = dFdx(uv);
    vec2 dv = dFdy(uv);

    vec2 texelScreenSize = sqrt(du * du + dv * dv);
    float maxTexelSize = max(texelScreenSize.x, texelScreenSize.y);

    float minPixelSize = min(pixelSize.x, pixelSize.y);

    float transitionStart = minPixelSize * 1.0;
    float transitionEnd = minPixelSize * 2.0;
    float blendFactor = smoothstep(transitionStart, transitionEnd, maxTexelSize);

    float duLength = length(du);
    float dvLength = length(dv);
    float minDerivative = min(duLength, dvLength);
    float maxDerivative = max(duLength, dvLength);

    float effectiveDerivative = sqrt(minDerivative * maxDerivative);

    float mipLevelExact = max(0.0, log2(effectiveDerivative / minPixelSize));

    const vec2 offsets[4] = vec2[](
    vec2(0.125, 0.375),
    vec2(-0.125, -0.375),
    vec2(0.375, -0.125),
    vec2(-0.375, 0.125)
    );

    vec4 rgssColor = vec4(0.0);
    for (int i = 0; i < 4; ++i) {
        vec2 sampleUV = uv + offsets[i] * pixelSize;
        rgssColor += textureLod(source, sampleUV, mipLevelExact);
    }
    rgssColor *= 0.25;

    vec4 nearestColor = sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);

    return mix(nearestColor, rgssColor, blendFactor);
}

void main() {
    vec4 texel = u_UseRGSS ? sampleRGSS(u_BlockTex, v_TexCoord, u_TexelSize) : sampleNearest(u_BlockTex, v_TexCoord, u_TexelSize);
    vec4 color = texel * v_Color; // Apply per-vertex color modulator

    bool veloPassTranslucent = false;
#ifdef ALPHA_CUTOUT
    veloPassTranslucent = ALPHA_CUTOUT < 0.3;
#endif
#if defined(OIT_ACCUMULATE) || defined(OIT_ALPHA_ONLY)
    veloPassTranslucent = true;
#endif
    // Glass (Sodium marks it): thinner streaks for more see-through, and in the translucent pass the clear part
    // stays (it carries the reflection) instead of being cut away.
    bool veloGlass = velo_on() && abs(v_VeloEmissive - 3.0) < 0.5;
    float veloGlassFrame = 1.0;
    if (veloGlass) {
        vec2 local = velo_glass_local(v_VeloPos);
        veloGlassFrame = velo_glass_frame(local);
        float clarity = velo_glass_clarity() * (1.0 - veloGlassFrame);
        if (veloPassTranslucent) {
            color.a *= 1.0 - clarity * 0.8;
        }
#ifdef ALPHA_CUTOUT
        // (glass is never in the solid layer: no discard there, it would cost the solid pass its early depth test)
        else if (velo_hash12(floor(local * 16.0) + 0.5) < clarity) {
            discard;
        }
#endif
    }

#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT && !(veloGlass && veloPassTranslucent)) {
        discard;
    }
#endif

    if (((VeloPack.w >> 24u) & 16u) != 0u) {
        fragColor = color; // Velo Shaders' sun shadow pass: only the depth matters
        return;
    }

    float sunShare = -1.0;
    if (velo_on() && !velo_ab_flat()) {
        // the face normal from screen derivatives only where something needs it (the per-vertex lit faces don't)
        bool veloNeedsNormal = v_VeloShade.a < 0.0 || v_VeloWater > 0.5 || v_VeloLava > 0.5 || veloGlass || VeloSky.a > 0.01;
        vec3 faceNormal = veloNeedsNormal ? velo_face_normal(v_VeloPos) : vec3(0.0, 1.0, 0.0);
        vec4 shaded;
        if (v_VeloShade.a >= 0.0) {
            // lit per vertex (axis-aligned faces; the tint already has vanilla's face shade divided out)
            shaded = vec4(texel.rgb * v_VeloTint.rgb * v_VeloShade.rgb, v_VeloShade.a);
        } else {
            // Velo's own light model on the albedo (texture x biome tint x vanilla face shade/AO)
            float veloNdl = dot(faceNormal, velo_light_dir());
            if (v_VeloEmissive > 3.5) {
                veloNdl = velo_foliage_ndl(veloNdl, v_VeloPos, v_VeloEmissive > 4.5 ? 0.75 : 1.0);
            }
            shaded = velo_shade(texel.rgb * velo_unshade(v_VeloTint.rgb, faceNormal), v_VeloLight, veloNdl);
        }
        float strength = velo_lighting();
        vec3 lit = mix(color.rgb, shaded.rgb, min(strength, 1.0)) * (1.0 + max(strength - 1.0, 0.0) * 0.25);
        if (v_VeloWater > 0.5) {
            vec3 lightColor = v_VeloShade.a >= 0.0 ? v_VeloShade.rgb : velo_shade(vec3(1.0), v_VeloLight, dot(faceNormal, velo_light_dir())).rgb;
            color = velo_water(color.a, lightColor, v_VeloPos, faceNormal, v_VeloLight, u_FogColor.rgb, v_VeloFlow);
        } else if (v_VeloLava > 0.5) {
            color.rgb = velo_lava(v_VeloPos, faceNormal);
            sunShare = 0.0; // it glows by itself: shadows don't darken it
        } else {
            // only real light sources glow (Sodium marks them) - not everything next to a torch
            if (veloGlass) {
                color = velo_glass(vec4(lit, color.a), v_VeloPos, faceNormal, v_VeloLight, u_FogColor.rgb, veloPassTranslucent);
            } else if (abs(v_VeloEmissive - 2.0) < 0.5) {
                color.rgb = velo_redstone(lit, texel.rgb * v_VeloTint.rgb);
                sunShare = shaded.a * 0.5;
            } else {
                color.rgb = abs(v_VeloEmissive - 1.0) < 0.5 ? velo_emissive(lit, texel.rgb, vec2(1.0)) : lit;
            }
            color.rgb = velo_wet(color.rgb, v_VeloPos, faceNormal, v_VeloLight, u_FogColor.rgb);
            if (sunShare < 0.0) {
                sunShare = shaded.a;
            }
        }
        color.rgb = velo_fog(color.rgb, v_VeloPos, u_FogColor.rgb, v_VeloLight.y);
    }

    fragColor = _linearFog(color, v_FragDistance, u_FogColor, u_EnvironmentFog, u_RenderFog, fadeFactor);
#ifdef ALPHA_CUTOUT
    bool velo_translucent = ALPHA_CUTOUT < 0.3;
#else
    bool velo_translucent = false;
#endif
    if (sunShare >= 0.0 && !velo_translucent) {
        fragColor.a = 0.02 + sunShare * 0.9; // for the light pass: how much of this is sunlight
    }
}

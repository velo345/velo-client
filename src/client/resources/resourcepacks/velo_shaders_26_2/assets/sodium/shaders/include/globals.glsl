// Sodium's globals plus Velo Shaders' data in the slot's spare tail (VeloShadersSodiumMixin, offset 192; 200 from Sodium 0.9.4).
layout(std140) uniform u_Globals {
    mat4 u_ProjectionMatrix;
    mat4 u_ModelViewMatrix;

    vec4 u_FogColor;
#ifndef USE_FOG
    vec3 u_CameraOffset; // Sodium 0.9.4+, the first without USE_FOG: Velo's data below starts at offset 200
#endif
    vec2 u_EnvironmentFog;
    vec2 u_RenderFog;

    vec2 u_TexelSize;
    vec2 u_TexCoordShrink;

    float u_FadePeriodInv;
    bool u_UseRGSS;
#ifndef USE_FOG
    // Sodium 0.9.4+ uses 200 of the 256-byte slot, too little for a fourth vec4: sky rgb + rain, 8 bits each
    uint VeloSkyPacked;
#endif

    vec4 VeloSun;   // xyz: direction to the sun (world), w: daylight 0-1
    vec4 VeloCam;   // xyz: camera position (x/z mod 2048), w: seconds
#ifdef USE_FOG
    vec4 VeloSky;   // rgb: vanilla sky colour, a: rain 0-1
#endif
    uvec4 VeloPack; // terrain settings, 8 bits each (see minecraft:velo_lib.glsl)
};
#ifndef USE_FOG
#define VeloSky (vec4((uvec4(VeloSkyPacked) >> uvec4(0u, 8u, 16u, 24u)) & 255u) / 255.0)
#endif

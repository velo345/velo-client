#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 (renderpearl) copy of the lobby shader: the same code with the explicit locations 26.3 compiles against.

// The lobby's captured land (client/lobby/SceneView): one static mesh, everything baked per vertex.

layout(std140) uniform VeloLobby {
    mat4 ViewProj;
    vec4 Camera;      // position, seconds
    vec4 Light;       // direction to the sun or moon, strength
    vec4 LightColor;  // colour, 1 = shadow map present
    vec4 Ambient;     // colour of the open sky light, lowest light
    vec4 Horizon;     // colour, distance where the haze starts
    vec4 Zenith;      // colour, distance where it is full
    vec4 Glow;        // colour around a low sun, amount
    vec4 Lamp;        // colour of block light, strength
    vec4 ShadowU;
    vec4 ShadowV;
    vec4 ShadowS;     // light axis, map scale
    vec4 Right;       // camera axes scaled to the picture; w: lens shift
    vec4 Up;
    vec4 Forward;     // w: stars
    vec4 Kind;        // dimension, shadow samples per side, clouds, moon phase
    vec4 Person0;     // feet, 1 = someone stands there
    vec4 Person1;
    vec4 Person2;
    vec4 Reveal;      // x: how far from your feet the world exists (the intro)
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in vec4 Baked;   // block light, sky light, own glow, 1 = water
layout(location = 4) in vec4 Normal;

layout(location = 0) out vec3 worldPos;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out vec2 texCoord0;
layout(location = 3) out vec4 baked;
layout(location = 4) out vec3 worldNormal;

void main() {
    // while the place builds itself, what is new still rises into place
    float near = clamp((Reveal.x - distance(Position.xz, Person0.xz)) / 16.0, 0.0, 1.0);
    vec3 risen = Position - vec3(0.0, 6.0 * (1.0 - near) * (1.0 - near), 0.0);
    gl_Position = ViewProj * vec4(risen, 1.0);
    worldPos = Position;
    vertexColor = Color;
    texCoord0 = UV0;
    baked = Baked;
    worldNormal = Normal.xyz;
}

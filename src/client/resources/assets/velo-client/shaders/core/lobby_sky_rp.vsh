#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 (renderpearl) copy of the lobby shader: the same code with the explicit locations 26.3 compiles against.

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

layout(location = 0) in vec3 Position; // the four corners, -1 to 1

layout(location = 0) out vec3 viewRay;

void main() {
    gl_Position = vec4(Position.xy, 0.5, 1.0);
    viewRay = Forward.xyz + Right.xyz * (Position.x - Right.w) + Up.xyz * Position.y;
}

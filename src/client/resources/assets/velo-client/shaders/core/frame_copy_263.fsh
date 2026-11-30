#version 330
#extension GL_ARB_separate_shader_objects : require

// frame_copy.fsh with the explicit locations 26.3 compiles against.
uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = vec4(texture(Sampler0, texCoord0).rgb, 1.0);
}

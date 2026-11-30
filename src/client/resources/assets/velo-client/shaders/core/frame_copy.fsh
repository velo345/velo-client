#version 330

// A copy of the frame drawn back as it was (SharpFrame): its alpha is whatever the world and overlays left there (0 under
// vanilla's vignette), so it is ignored - vanilla's textured shader would drop those pixels and the blur showed through.
uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    fragColor = vec4(texture(Sampler0, texCoord0).rgb, 1.0);
}

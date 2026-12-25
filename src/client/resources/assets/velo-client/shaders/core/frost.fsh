#version 330

// Frost behind the glass HUD panels (SharpFrame.frost).
uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    // golden-angle spiral: 24 linear taps within 14 frame pixels - a soft frost for the price of one small quad
    vec2 px = 1.0 / vec2(textureSize(Sampler0, 0));
    vec3 sum = texture(Sampler0, texCoord0).rgb;
    for (int i = 1; i < 24; i++) {
        float r = sqrt(float(i) / 23.0) * 14.0;
        float a = float(i) * 2.39996323;
        sum += texture(Sampler0, texCoord0 + vec2(cos(a), sin(a)) * r * px).rgb;
    }
    fragColor = vec4(sum / 24.0, 1.0);
}

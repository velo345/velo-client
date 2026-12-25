#version 330
#extension GL_ARB_separate_shader_objects : require

// Velo Rewind studio: one step of the soft backdrop behind the glass editor. Run from a big picture into a small one it
// shrinks, the other way round it grows; a few of each make a wide, smooth blur for almost nothing.

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 px = 1.0 / vec2(textureSize(InSampler, 0));
    // how many of its pixels end up in one of ours
    vec2 step = max(abs(vec2(dFdx(texCoord.x), dFdy(texCoord.y))), px) * 0.5;
    vec3 c = texture(InSampler, texCoord).rgb * 4.0;
    c += texture(InSampler, texCoord + step * vec2(1.0, 1.0)).rgb * 2.0;
    c += texture(InSampler, texCoord + step * vec2(-1.0, 1.0)).rgb * 2.0;
    c += texture(InSampler, texCoord + step * vec2(1.0, -1.0)).rgb * 2.0;
    c += texture(InSampler, texCoord + step * vec2(-1.0, -1.0)).rgb * 2.0;
    c += texture(InSampler, texCoord + step * vec2(2.0, 0.0)).rgb;
    c += texture(InSampler, texCoord + step * vec2(-2.0, 0.0)).rgb;
    c += texture(InSampler, texCoord + step * vec2(0.0, 2.0)).rgb;
    c += texture(InSampler, texCoord + step * vec2(0.0, -2.0)).rgb;
    fragColor = vec4(c / 16.0, 1.0);
}

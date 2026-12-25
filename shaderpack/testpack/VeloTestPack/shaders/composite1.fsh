#version 330 compatibility
/* Velo test pack - composite1: a light sharpen (#version 330 style outputs). */

in vec2 texcoord;

uniform sampler2D colortex0;
uniform float viewWidth;
uniform float viewHeight;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 outColor;

void main() {
	vec2 px = 1.0 / vec2(viewWidth, viewHeight);
	vec3 c = texture(colortex0, texcoord).rgb;
	vec3 n = texture(colortex0, texcoord + vec2(px.x, 0.0)).rgb + texture(colortex0, texcoord - vec2(px.x, 0.0)).rgb
		+ texture(colortex0, texcoord + vec2(0.0, px.y)).rgb + texture(colortex0, texcoord - vec2(0.0, px.y)).rgb;
	outColor = vec4(max(c + (c * 4.0 - n) * 0.15, 0.0), 1.0);
}

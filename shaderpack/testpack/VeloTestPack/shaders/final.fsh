#version 120
/* Velo test pack - final: output with a tiny contrast curve. */

varying vec2 texcoord;

uniform sampler2D colortex0;

const int colortex0Format = RGBA16F;

void main() {
	vec3 c = texture2D(colortex0, texcoord).rgb;
	c = mix(c, c * c * (3.0 - 2.0 * c), 0.2);
	gl_FragColor = vec4(c, 1.0);
}

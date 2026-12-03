#version 120
/* Velo test pack - composite: depth fog, warm grade and vignette (#version 120 style). */

#include "/lib/settings.glsl"

varying vec2 texcoord;

uniform sampler2D colortex0;
uniform sampler2D depthtex0;
uniform mat4 gbufferProjectionInverse;
uniform vec3 sunPosition;
uniform float frameTimeCounter;
uniform float far;
uniform float velo_pulse;

vec3 viewPos(vec2 uv, float depth) {
	vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
	return p.xyz / p.w;
}

void main() {
	vec3 color = texture2D(colortex0, texcoord).rgb;
	float depth = texture2D(depthtex0, texcoord).r;
	vec3 pos = viewPos(texcoord, depth);
	float dist = length(pos);

	// fog towards a sun-tinted colour; the sky (depth 1) stays untouched
	float sunUp = clamp(normalize(sunPosition).y * 0.5 + 0.5, 0.0, 1.0);
	vec3 fogColor = mix(vec3(0.55, 0.45, 0.6), vec3(0.75, 0.8, 0.9), sunUp);
	float fog = depth < 1.0 ? 1.0 - exp(-dist / far * 3.0 * FOG_STRENGTH) : 0.0;
	color = mix(color, fogColor, fog);

	// warm grade with a slow breathing pulse (custom uniform from shaders.properties)
	color *= vec3(1.08, 1.0, 0.88) * (1.0 + 0.03 * velo_pulse);
	color += 0.01 * sin(frameTimeCounter);

	#ifdef VIGNETTE
	vec2 c = texcoord - 0.5;
	color *= 1.0 - dot(c, c) * 0.9;
	#endif

	#ifdef DEBUG_DEPTH
	color = vec3(dist / far);
	#endif

/* DRAWBUFFERS:0 */
	gl_FragData[0] = vec4(color, 1.0);
}

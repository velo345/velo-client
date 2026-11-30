// Snow Globe - a glass globe on a mahogany stand with a snowman, a lamp-lit cottage and snow-laden pines inside; the
// highlights glide over the glass and the Velo plate on the stand catches the light. The picture is calm: the snow is
// stirred up by the game when the wearer jumps (SnowGlobeCapes), so none falls here.

const vec3 GLOW = vec3(2.2, 1.5, 0.55);
const vec3 HOT = vec3(2.7, 2.3, 1.6);
const vec3 FACE0 = vec3(0.0);
const vec3 FACE1 = vec3(0.0);
const vec3 AMB0 = vec3(0.02, 0.012, 0.01);
const vec3 AMB1 = vec3(0.12, 0.14, 0.2);
const vec3 FABRIC = vec3(0.006, 0.009, 0.02);
const vec2 LOGO_C = vec2(0.0, 1.0);
const float LOGO_S = 8.8;
const float LOGO_TH = 0.36;
const float LOGO_CH = 0.13;
#define NO_LOGO

#include "kit.glsl"

float extraD(vec3 p) { return 1e9; }
vec3 shadeExtra(vec3 p, vec3 n, vec3 v) { return vec3(0.0); }

const vec2 C = vec2(0.0, 1.45);
const float R = 4.4;

float cover(float d) { return 1.0 - smoothstep(-0.018, 0.018, d); }
float sdBox2(vec2 p, vec2 b, float r) { vec2 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }

vec3 lightDir() { return normalize(vec3(-0.55, 0.65, 0.6)); }

// A lit ball drawn in 2D: composite it over `c`.
vec3 ball(vec3 c, vec2 q, float r, vec3 col, float gloss) {
	float d = length(q) - r;
	if (d > 0.03) return c;
	vec2 n2 = q / r;
	vec3 n = normalize(vec3(n2, sqrt(max(1.0 - dot(n2, n2), 0.001))));
	float dif = max(dot(n, lightDir()), 0.0);
	vec3 lit = col * (0.28 + 0.8 * dif) + col * vec3(0.1, 0.16, 0.35) * max(-n.y, 0.0);
	lit += spow(dot(n, normalize(lightDir() + vec3(0, 0, 1))), 40.0) * gloss;
	lit += spow(1.0 - n.z, 3.0) * vec3(0.12, 0.2, 0.4) * 0.6;
	return mix(c, lit, cover(d));
}

// A pine with three skirts, lit from the left, snow lying on each skirt.
vec3 pineTree(vec3 c, vec2 q, float h) {
	float trunk = sdBox2(q - vec2(0.0, 0.1 * h), vec2(0.05 * h, 0.12 * h), 0.01);
	c = mix(c, vec3(0.03, 0.015, 0.008), cover(trunk));
	for (int i = 0; i < 4; i++) {
		float fi = float(i);
		float base = h * (0.14 + fi * 0.19);
		float top = base + h * (0.4 - fi * 0.025);
		float w = h * (0.34 - fi * 0.062);
		float y = q.y - base;
		float k = clamp(y / (top - base), 0.0, 1.0);
		float half_ = w * (1.0 - k) * (1.0 - k * 0.15);
		float scallop = 0.045 * h * abs(sin(q.x / w * 9.0));
		float d = max(max(abs(q.x) - half_, -y - 0.03 * h + scallop), y - (top - base));
		if (d > 0.04) continue;
		float side = clamp(q.x / max(half_, 0.05), -1.0, 1.0);
		vec3 green = mix(vec3(0.03, 0.16, 0.09), vec3(0.004, 0.03, 0.025), smoothstep(-0.8, 0.8, side));
		green *= 0.7 + 0.5 * noise3(vec3(q * 14.0 / h, fi));
		float snowEdge = smoothstep(0.09 * h, 0.035 * h, y - scallop + 0.03 * h + 0.025 * h * sin(q.x * 17.0 / h));
		vec3 snow = mix(vec3(0.75, 0.85, 1.0), vec3(0.2, 0.28, 0.5), smoothstep(-0.7, 0.9, side));
		vec3 col = mix(green, snow, snowEdge);
		c = mix(c, col, cover(d));
	}
	return c;
}

vec3 cottage(vec3 c, vec2 q) {
	float flick = 0.88 + 0.12 * sin(TAU * uPhase * 5.0) * sin(TAU * uPhase * 3.0);
	float body = sdBox2(q - vec2(0.0, 0.55), vec2(0.85, 0.6), 0.02);
	c = mix(c, mix(vec3(0.14, 0.05, 0.03), vec3(0.05, 0.016, 0.014), smoothstep(-0.8, 0.8, q.x)) * (0.8 + 0.3 * step(0.5, fract(q.y * 5.0))), cover(body));
	float roof = max(-(q.y - 1.1), abs(q.x) * 0.8 + (q.y - 1.1) - 0.86);
	c = mix(c, vec3(0.03, 0.012, 0.012), cover(roof));
	float chim = sdBox2(q - vec2(0.5, 1.8), vec2(0.13, 0.34), 0.01);
	c = mix(c, vec3(0.09, 0.03, 0.02), cover(chim));
	c = mix(c, vec3(0.75, 0.85, 1.0), cover(sdBox2(q - vec2(0.5, 2.15), vec2(0.18, 0.07), 0.06)));
	float slope = abs(q.x) * 0.8 + (q.y - 1.1) - 0.86;
	float snow = max(max(slope - 0.07, -(slope + 0.24 + 0.05 * sin(q.x * 11.0))), -(q.y - 1.04));
	c = mix(c, mix(vec3(0.8, 0.88, 1.0), vec3(0.28, 0.36, 0.6), smoothstep(-0.6, 0.8, q.x)), cover(snow));
	for (int i = 0; i < 2; i++) {
		vec2 w = q - vec2(i == 0 ? -0.4 : 0.38, i == 0 ? 0.62 : 0.4);
		vec2 size = i == 0 ? vec2(0.22, 0.2) : vec2(0.18, 0.4);
		float win = sdBox2(w, size, i == 0 ? 0.02 : 0.1);
		float bars = i == 0 ? step(0.022, min(abs(w.x), abs(w.y))) : 1.0;
		c = mix(c, vec3(2.4, 1.25, 0.35) * flick * (0.35 + 0.65 * bars), cover(win));
		c += exp(-max(win, 0.0) * 5.0) * vec3(1.0, 0.45, 0.1) * 0.14 * flick;
	}
	// chimney smoke
	float t = TAU * uPhase;
	vec2 sm = q - vec2(0.5, 2.25);
	float sx = sm.x + 0.22 * sin(sm.y * 2.4 - t) * smoothstep(0.0, 1.5, sm.y);
	c += exp(-abs(sx) * (9.0 - 5.0 * smoothstep(0.0, 2.0, sm.y))) * smoothstep(0.0, 0.2, sm.y) * smoothstep(2.4, 0.4, sm.y) * vec3(0.16, 0.19, 0.28);
	return c;
}

vec3 snowman(vec3 c, vec2 q) {
	vec3 white = vec3(0.86, 0.91, 1.0);
	c *= 1.0 - 0.45 * exp(-length((q - vec2(0.45, 0.05)) * vec2(0.9, 3.5)) * 1.6);
	c = ball(c, q - vec2(0.0, 0.62), 0.82, white, 0.15);
	// stick arms, the right one waving once a loop
	float wave = 0.22 * sin(TAU * uPhase * 2.0);
	for (int i = 0; i < 2; i++) {
		float s = i == 0 ? -1.0 : 1.0;
		vec2 a = vec2(s * 0.45, 1.55);
		vec2 b = vec2(s * 1.35, i == 0 ? 1.75 : 2.15 + wave);
		vec2 pa = q - a, ba = b - a;
		float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
		float d = length(pa - ba * h) - 0.04;
		vec2 m = a + ba * 0.72;
		vec2 pc = q - m, cb = vec2(s * 0.12, 0.28);
		float h2 = clamp(dot(pc, cb) / dot(cb, cb), 0.0, 1.0);
		d = min(d, length(pc - cb * h2) - 0.028);
		c = mix(c, vec3(0.09, 0.045, 0.02), cover(d));
	}
	c = ball(c, q - vec2(0.0, 1.52), 0.58, white, 0.15);
	c = ball(c, q - vec2(0.0, 2.3), 0.45, white, 0.2);
	for (int i = 0; i < 3; i++) c = ball(c, q - vec2(0.02, 1.7 - 0.27 * float(i)), 0.065, vec3(0.012, 0.014, 0.02), 0.6);
	// scarf: a band and a tail that flutters
	float band = sdBox2(q - vec2(0.0, 1.93 - 0.08 * q.x * q.x), vec2(0.46, 0.115), 0.1);
	float fl = 0.06 * sin(TAU * uPhase * 3.0 - q.y * 5.0);
	float tail = sdBox2(q - vec2(0.3 + fl * (1.93 - q.y), 1.55), vec2(0.12, 0.37), 0.04);
	float scarf = min(band, tail);
	float stripe = step(0.62, fract((q.x + q.y * 0.35) * 4.2));
	c = mix(c, mix(vec3(0.62, 0.02, 0.03), vec3(0.9, 0.75, 0.6), stripe * 0.55) * (1.1 - 0.55 * smoothstep(-0.45, 0.5, q.x)), cover(scarf));
	c = ball(c, q - vec2(-0.15, 2.4), 0.062, vec3(0.012, 0.014, 0.02), 0.8);
	c = ball(c, q - vec2(0.15, 2.4), 0.062, vec3(0.012, 0.014, 0.02), 0.8);
	// carrot
	vec2 n = q - vec2(0.02, 2.25);
	float nose = max(max(-n.x, n.x - 0.52), abs(n.y + n.x * 0.12) - 0.09 * (1.0 - n.x / 0.52));
	c = mix(c, vec3(1.0, 0.3, 0.02) * (n.y + n.x * 0.12 > 0.0 ? 1.15 : 0.65), cover(nose));
	// top hat
	float brim = sdBox2(q - vec2(0.0, 2.69), vec2(0.5, 0.055), 0.04);
	float crown = sdBox2(q - vec2(0.0, 3.02), vec2(0.32, 0.32), 0.04);
	float hx = q.x / 0.34;
	vec3 felt = vec3(0.016, 0.018, 0.03) + spow(1.0 - abs(hx + 0.45), 8.0) * vec3(0.09, 0.11, 0.16);
	c = mix(c, felt, cover(min(brim, crown)));
	c = mix(c, vec3(0.55, 0.02, 0.03) * (1.1 - 0.4 * hx), cover(sdBox2(q - vec2(0.0, 2.81), vec2(0.32, 0.065), 0.01)));
	c = ball(c, q - vec2(0.18, 2.83), 0.07, vec3(0.05, 0.3, 0.1), 0.5);
	return c;
}

// The little world inside the glass, q relative to the globe's centre.
vec3 world(vec2 q) {
	float t = TAU * uPhase;
	vec3 c = mix(vec3(0.05, 0.16, 0.34), vec3(0.003, 0.01, 0.05), smoothstep(-1.8, 3.6, q.y));
	float band = q.y - 1.7 - 0.5 * sin(q.x * 0.8 + t) - 0.2 * sin(q.x * 2.1 - 2.0 * t);
	c += smoothstep(-0.2, 0.2, band) * exp(-max(band, 0.0) * 1.1) * mix(vec3(0.05, 0.5, 0.35), vec3(0.2, 0.12, 0.55), smoothstep(0.0, 1.4, band)) * 0.45;
	c += sparkles(q, 2.2, 0.0, 0.1) * vec3(0.8, 0.9, 1.0) * 0.5 * smoothstep(0.2, 1.8, q.y);
	// moon
	vec2 m = q - vec2(-2.0, 2.35);
	float moon = max(length(m) - 0.45, -(length(m - vec2(0.22, 0.13)) - 0.4));
	c = mix(c, vec3(2.0, 1.85, 1.35), cover(moon));
	c += exp(-length(m) * 2.2) * vec3(0.25, 0.22, 0.14);
	// distant ridge
	float ridge = q.y - (-0.75 + 0.55 * sin(q.x * 0.9 + 1.0) + 0.2 * sin(q.x * 2.6));
	c = mix(c, vec3(0.06, 0.12, 0.27), cover(ridge));
	c = pineTree(c, q - vec2(-3.25, -1.5), 2.3);
	c = cottage(c, q - vec2(-1.85, -1.75));
	c = pineTree(c, q - vec2(2.05, -1.8), 4.2);
	c = pineTree(c, q - vec2(3.3, -1.9), 2.7);
	// the snow ground, rolling, with blue shadows
	float gy = -1.95 + 0.28 * sin(q.x * 0.9 + 2.4) + 0.08 * sin(q.x * 2.3);
	float g = q.y - gy;
	vec3 snow = mix(vec3(0.8, 0.88, 1.05), vec3(0.15, 0.24, 0.52), smoothstep(0.0, 1.8, -g));
	snow *= 0.88 + 0.22 * fbm3(vec3(q * vec2(1.2, 2.5), 3.0), 3);
	snow += sparkles(q, 3.5, 0.0, 0.3) * vec3(1.0, 1.1, 1.3) * 0.5;
	snow += exp(-length((q - vec2(-1.55, -1.95)) * vec2(0.9, 2.0)) * 1.7) * vec3(1.0, 0.5, 0.12) * 0.55;
	c = mix(c, snow, cover(g));
	c = snowman(c, q - vec2(0.35, -2.9));
	return c;
}

// Out-of-focus fairy lights in the room behind.
vec3 room(vec2 P) {
	float t = TAU * uPhase;
	vec3 c = mix(vec3(0.016, 0.009, 0.018), vec3(0.002, 0.004, 0.014), smoothstep(-7.0, 7.0, P.y));
	for (int i = 0; i < 24; i++) {
		float fi = float(i);
		vec2 h = hash22(vec2(fi, 3.7));
		vec2 pos = vec2((h.x - 0.5) * 11.0, (h.y - 0.5) * 17.0);
		float r = 0.2 + 0.38 * hash11(fi * 1.7);
		float d = length(P - pos) - r;
		float k = mod(fi, 4.0);
		vec3 col = k < 1.0 ? vec3(1.0, 0.12, 0.08) : k < 2.0 ? vec3(0.08, 0.7, 0.28) : k < 3.0 ? vec3(1.0, 0.65, 0.18) : vec3(0.18, 0.4, 1.0);
		float tw = 0.65 + 0.35 * sin(t * (1.0 + mod(fi, 2.0)) + fi * 2.4);
		c += col * tw * ((1.0 - smoothstep(-0.08, 0.08, d)) * 0.09 + exp(-abs(d) * 9.0) * 0.025);
	}
	return c;
}

// The stand: a turned wooden foot seen slightly from above, drawn as lit cylinders.
float halfWidth(float y) {
	// from the neck (y = -2.55) down to the foot (y = -6.45)
	float w = 3.05;
	w = mix(w, 2.75, smoothstep(-3.1, -3.7, y));
	w = mix(w, 3.95, smoothstep(-4.2, -5.9, y));
	return w;
}

vec3 goldMetal(vec3 n) {
	vec3 gold = vec3(0.95, 0.6, 0.16);
	vec3 r = reflect(vec3(0.0, 0.0, -1.0), n);
	float sweep = spow(0.5 + 0.5 * cos(r.x * 3.0 - TAU * uPhase), 14.0);
	return gold * (0.1 + 0.55 * max(dot(n, lightDir()), 0.0)) + gold * smoothstep(-0.2, 1.0, r.y) * 0.35 + sweep * vec3(1.6, 1.25, 0.6) * 0.55;
}

vec3 stand(vec3 c, vec2 P) {
	float w = halfWidth(P.y);
	float nx = clamp(P.x / w, -0.999, 0.999);
	float curve = sqrt(1.0 - nx * nx);
	// the front of each rim hangs lower than its ends
	float yy = P.y + 0.42 * curve;
	float wy = halfWidth(yy);
	nx = clamp(P.x / wy, -0.999, 0.999);
	curve = sqrt(1.0 - nx * nx);
	float yTop = -2.35, yBot = -6.15;
	float d = max(abs(P.x) - wy, max(yy - yTop, yBot - yy));
	if (d > 0.05) {
		// shadow on the table
		c *= 1.0 - 0.55 * exp(-length((P - vec2(0.2, -6.75)) * vec2(0.28, 1.5)) * 1.8);
		return c;
	}
	vec3 n = normalize(vec3(nx, 0.0, curve));
	float dif = max(dot(n, lightDir()), 0.0);
	float grain = fbm3(vec3(nx * 2.0 + asin(nx) * 3.0, yy * 9.0, 1.0), 4);
	vec3 wood = mix(vec3(0.05, 0.008, 0.004), vec3(0.19, 0.045, 0.018), grain);
	vec3 col = wood * (0.35 + 1.1 * dif) + spow(dot(n, normalize(lightDir() + vec3(0, 0, 1))), 30.0) * vec3(0.45, 0.35, 0.3);
	// turned grooves
	col *= 1.0 - 0.45 * exp(-abs(yy + 3.65) * 14.0) - 0.45 * exp(-abs(yy + 5.55) * 14.0);
	// gold bands
	float b1 = abs(yy + 2.62) - 0.27;
	float b2 = abs(yy + 5.87) - 0.17;
	float b = min(b1, b2);
	float round_ = clamp((yy + (b1 < b2 ? 2.62 : 5.87)) / (b1 < b2 ? 0.27 : 0.17), -1.0, 1.0);
	vec3 gn = normalize(vec3(nx, round_ * 0.7, curve));
	col = mix(col, goldMetal(gn), cover(b));
	if (b1 < 0.0) col *= 0.75 + 0.25 * step(0.35, fract(asin(nx) * 9.0)) + 0.1;
	return mix(c, col, cover(d));
}

vec3 plate(vec3 c, vec2 P) {
	vec2 q = P - vec2(0.0, -4.92);
	float d = sdBox2(q, vec2(1.15, 0.72), 0.28);
	if (d > 0.1) return c;
	c *= 1.0 - 0.5 * exp(-abs(d) * 14.0);
	vec3 n = normalize(vec3(q.x * 0.22, q.y * 0.25, 1.0));
	vec3 col = goldMetal(n) * 0.95;
	col = mix(col, goldMetal(normalize(vec3(q * 0.9, 0.5))), smoothstep(-0.11, -0.02, d));
	float inner = sdBox2(q, vec2(1.0, 0.57), 0.2);
	col = mix(col, vec3(0.03, 0.012, 0.006), cover(inner));
	float logo = logo2(q / 1.12) * 1.12;
	float sweep = spow(0.5 + 0.5 * cos((q.x + q.y) * 2.2 - TAU * uPhase), 10.0);
	col = mix(col, vec3(1.5, 1.05, 0.35) + sweep * vec3(1.4), cover(logo));
	col += exp(-max(logo, 0.0) * 12.0) * vec3(0.5, 0.3, 0.08) * 0.5 * (1.0 - cover(logo)) * cover(inner);
	return mix(c, col, cover(d));
}

vec3 capeBackground(vec2 P, float halo) {
	float t = TAU * uPhase;
	vec3 c = room(P);
	vec2 q = P - C;
	float r = length(q);
	// the globe's own light spilling into the room
	c += exp(-max(r - R, 0.0) * 1.3) * vec3(0.04, 0.1, 0.22) * step(R, r);
	if (r < R + 0.03) {
		float k = clamp(r / R, 0.0, 0.9995);
		float z = sqrt(1.0 - k * k);
		// the glass magnifies the middle and squeezes the rim
		vec2 wq = q * (0.9 + 0.14 * k * k * k);
		vec3 in_ = world(wq);
		float fr = spow(1.0 - z, 2.2);
		in_ = in_ * (1.0 - 0.35 * fr) + fr * vec3(0.22, 0.42, 0.75) * 0.75;
		// a long curved window reflection, gliding a little
		vec2 a = q / R;
		float sh = 0.04 * sin(t);
		float arc = abs(length(a) - 0.86) - 0.028;
		float where = smoothstep(0.35, 0.0, abs(atan(a.y, a.x) - 2.35 - sh) - 0.3);
		in_ += (1.0 - smoothstep(-0.015, 0.03, arc)) * where * vec3(1.0, 1.1, 1.3) * 0.75;
		in_ += exp(-length(a - vec2(-0.37 - sh, 0.71)) * 34.0) * vec3(1.8);
		float arc2 = abs(length(a) - 0.9) - 0.012;
		float where2 = smoothstep(0.3, 0.0, abs(atan(a.y, a.x) + 0.75 + sh) - 0.22);
		in_ += (1.0 - smoothstep(-0.01, 0.02, arc2)) * where2 * vec3(0.5, 0.65, 0.9) * 0.5;
		in_ += smoothstep(0.55, 1.0, -a.y) * smoothstep(0.7, 1.0, k) * vec3(0.35, 0.2, 0.06) * 0.4;
		c = mix(c, in_, cover(r - R));
	}
	// the glass edge
	c += exp(-abs(r - R) * 28.0) * vec3(0.45, 0.65, 1.0) * (0.5 + 0.35 * max(dot(q / max(r, 0.01), normalize(vec2(-0.6, 0.8))), 0.0));
	c = stand(c, P);
	c = plate(c, P);
	return c;
}

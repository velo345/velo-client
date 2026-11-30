// Cozy Hearth - a brick fireplace on Christmas Eve: a live fire over stacked logs, embers rising, three stockings
// swaying from the mantel, a garland with fairy lights, candles, a wreath and the Velo plate on the keystone.

const vec3 GLOW = vec3(2.4, 1.35, 0.4);
const vec3 HOT = vec3(2.8, 2.2, 1.4);
const vec3 FACE0 = vec3(0.0);
const vec3 FACE1 = vec3(0.0);
const vec3 AMB0 = vec3(0.03, 0.012, 0.006);
const vec3 AMB1 = vec3(0.16, 0.12, 0.1);
const vec3 FABRIC = vec3(0.022, 0.006, 0.004);
const vec2 LOGO_C = vec2(0.0, 1.0);
const float LOGO_S = 8.8;
const float LOGO_TH = 0.36;
const float LOGO_CH = 0.13;
#define NO_LOGO

#include "kit.glsl"

float extraD(vec3 p) { return 1e9; }
vec3 shadeExtra(vec3 p, vec3 n, vec3 v) { return vec3(0.0); }

float cover(float d) { return 1.0 - smoothstep(-0.018, 0.018, d); }
float sdBox2(vec2 p, vec2 b, float r) { vec2 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
float sdSeg(vec2 p, vec2 a, vec2 b) { vec2 pa = p - a, ba = b - a; return length(pa - ba * clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0)); }

const float MANTEL = 1.55;
const vec2 FIRE = vec2(0.0, -4.3);

float flicker() {
	float t = TAU * uPhase;
	return 0.9 + 0.06 * sin(t * 5.0) + 0.04 * sin(t * 9.0 + 1.3) + 0.03 * sin(t * 13.0 + 4.0);
}

// warm light from the fire on anything at P
vec3 firelight(vec2 P) {
	float d = length((P - FIRE) * vec2(1.0, 0.85));
	return vec3(1.0, 0.45, 0.14) * (1.5 / (1.0 + d * d * 0.11)) * flicker();
}

vec3 ball(vec3 c, vec2 q, float r, vec3 col, float gloss) {
	float d = length(q) - r;
	if (d > 0.03) return c;
	vec2 n2 = q / r;
	vec3 n = normalize(vec3(n2, sqrt(max(1.0 - dot(n2, n2), 0.001))));
	vec3 L = normalize(vec3(-0.4, 0.5, 0.7));
	vec3 lit = col * (0.25 + 0.8 * max(dot(n, L), 0.0)) + col * vec3(1.0, 0.4, 0.1) * max(-n.y, 0.0) * 0.8;
	lit += spow(dot(n, normalize(L + vec3(0, 0, 1))), 45.0) * gloss;
	return mix(c, lit, cover(d));
}

// a flat shape with a rounded, lit edge; d = its signed distance, g = gradient direction of d
vec3 bevel(vec3 col, vec2 g, float d, float width) {
	float k = clamp(1.0 + d / width, 0.0, 1.0);
	float side = dot(g, normalize(vec2(-0.5, 0.8)));
	return col * (1.0 + side * k * 0.9) * (1.0 - 0.25 * k * k);
}

vec3 wallpaper(vec2 P) {
	float stripe = 0.5 + 0.5 * cos(P.x * 7.0);
	vec3 c = mix(vec3(0.022, 0.003, 0.006), vec3(0.04, 0.006, 0.01), smoothstep(0.4, 0.6, stripe));
	vec2 g = P / 1.35;
	g.x += mod(floor(g.y), 2.0) * 0.5;
	vec2 f = abs(fract(g) - 0.5) * 1.35;
	c += (1.0 - smoothstep(0.06, 0.09, f.x + f.y * 0.7)) * vec3(0.05, 0.028, 0.006);
	return c * (0.35 + firelight(P) * 1.5);
}

vec3 bricks(vec2 P) {
	vec2 g = vec2(P.x / 1.25, P.y / 0.62);
	g.x += mod(floor(g.y), 2.0) * 0.5;
	vec2 id = floor(g);
	vec2 f = (fract(g) - 0.5) * vec2(1.25, 0.62);
	float d = sdBox2(f, vec2(0.58, 0.27), 0.07);
	float h = hash21(id + 11.0);
	float rough = fbm3(vec3(P * 6.0, h * 9.0), 4);
	vec3 brick = mix(vec3(0.15, 0.025, 0.012), vec3(0.27, 0.07, 0.028), h) * (0.7 + 0.6 * rough);
	vec2 dir = normalize(vec2(f.x * 0.5, f.y) + 1e-4);
	brick = bevel(brick, dir, d, 0.13);
	vec3 mortar = vec3(0.12, 0.085, 0.065) * (0.7 + 0.5 * rough);
	vec3 c = mix(mortar, brick, cover(d));
	return c * (0.22 + firelight(P) * 1.25);
}

// the arched opening: negative inside
float opening(vec2 P) {
	vec2 q = P - vec2(0.0, -3.0);
	float rect = sdBox2(q - vec2(0.0, -1.05), vec2(2.65, 1.65), 0.02);
	float arch = max(length(q * vec2(1.0, 1.55) - vec2(0.0, 0.0)) - 2.65, -q.y + 0.4);
	arch = max(length(vec2(q.x, (q.y - 0.5) * 1.5)) - 2.65, 0.45 - q.y);
	return min(rect, arch);
}

float flameShape(vec2 q, float seed, float width, float height) {
	float n = flowNoise(vec3(q.x * 1.9 + seed, q.y * 1.35, seed), vec3(0.0, 3.4, 0.0), 4) - 0.5;
	float k = q.y / height;
	float x = q.x + n * 1.35 * clamp(k + 0.15, 0.0, 1.0);
	float w = width * sqrt(clamp(1.0 - k, 0.0, 1.0)) * smoothstep(-0.45, 0.15, k);
	float body = 1.0 - smoothstep(w * 0.35, w + 0.05, abs(x));
	return body * smoothstep(1.05, 0.55, k + n * 0.9);
}

vec3 inside_(vec2 P) {
	float fl = flicker();
	// sooty back wall, faint bricks lit from below
	vec3 c = bricks(P * 1.35) * 0.07 + vec3(0.006, 0.002, 0.001);
	c += vec3(1.0, 0.28, 0.04) * exp(-length((P - vec2(0.0, -4.5)) * vec2(0.55, 0.62))) * 0.55 * fl;
	// flames: back tongues first, the bright core last
	vec2 base = P - vec2(0.0, -4.9);
	float f = 0.0, core = 0.0;
	for (int i = 0; i < 5; i++) {
		float fi = float(i);
		float x = (fi - 2.0) * 0.72;
		float h = 2.9 - abs(fi - 2.0) * 0.55;
		float s = flameShape(base - vec2(x, 0.0), fi * 7.3, 0.62, h);
		f = max(f, s);
		core = max(core, flameShape(base - vec2(x * 0.8, 0.0), fi * 7.3 + 2.0, 0.34, h * 0.62));
	}
	c += vec3(1.35, 0.24, 0.015) * f * 1.15;
	c += vec3(1.6, 0.85, 0.08) * spow(f, 2.5) * 0.9;
	c += vec3(2.0, 1.55, 0.55) * spow(core, 2.0) * 0.65;
	// logs: two lying, one across, glowing where the bark has cracked
	for (int i = 0; i < 3; i++) {
		vec2 a = i == 0 ? vec2(-2.15, -5.25) : i == 1 ? vec2(2.15, -5.28) : vec2(-1.5, -4.72);
		vec2 b = i == 0 ? vec2(0.7, -5.02) : i == 1 ? vec2(-0.6, -5.05) : vec2(1.55, -4.98);
		float r = i == 2 ? 0.27 : 0.31;
		float d = sdSeg(P, a, b) - r;
		if (d > 0.03) continue;
		vec2 dir = normalize(b - a);
		float across = dot(P - a, vec2(-dir.y, dir.x)) / r;
		float along = dot(P - a, dir);
		float bark = fbm3(vec3(along * 2.2, across * 5.0, float(i) * 3.0), 4);
		vec3 wood = mix(vec3(0.016, 0.006, 0.003), vec3(0.09, 0.032, 0.012), bark) * (0.7 + 0.6 * clamp(1.0 - abs(across), 0.0, 1.0));
		wood += vec3(1.0, 0.35, 0.05) * spow(clamp(across, 0.0, 1.0), 2.0) * 0.2 * fl;
		float crack = 1.0 - smoothstep(0.0, 0.045, abs(bark - 0.52));
		wood += vec3(2.2, 0.6, 0.05) * crack * (0.5 + 0.5 * sin(TAU * uPhase * 2.0 + along * 4.0)) * 0.45;
		// the cut end
		vec2 end = P - (i == 1 ? a : b - vec2(0.0, 0.0));
		if (i != 1) end = P - a;
		float rings = length(end) / r;
		if (rings < 0.9) wood = mix(vec3(0.3, 0.14, 0.05), vec3(0.12, 0.05, 0.02), step(0.5, fract(rings * 3.2))) * (0.6 + 0.5 * fl);
		c = mix(c, wood, cover(d));
	}
	// ember bed and sparks
	float bed = max(abs(P.x) - 2.3, abs(P.y + 5.55) - 0.14);
	c += (1.0 - smoothstep(-0.1, 0.12, bed)) * vec3(1.6, 0.35, 0.02) * (0.3 + 1.1 * spow(noise3(vec3(P * 8.0, 0.0)), 3.0)) * fl;
	float inFire = exp(-abs(P.x) * 0.75) * smoothstep(-5.2, -4.2, P.y);
	c += motes(P, 3.2, 4.0, 0.2, 0.08) * vec3(2.6, 1.2, 0.2) * inFire * 1.6;
	c += motes(P + 5.0, 2.0, 3.0, 0.16, 0.07) * vec3(2.6, 0.8, 0.1) * inFire;
	return c;
}

vec3 stocking(vec3 c, vec2 P, vec2 hang, vec3 colour, float seed) {
	float a = 0.07 * sin(TAU * uPhase + seed);
	vec2 q = P - hang;
	q = vec2(q.x * cos(a) + q.y * sin(a), -q.x * sin(a) + q.y * cos(a));
	// cord
	c = mix(c, vec3(0.45, 0.3, 0.08), cover(sdSeg(q, vec2(0.0), vec2(0.0, -0.3)) - 0.03));
	float leg = sdBox2(q - vec2(0.0, -1.15), vec2(0.45, 0.8), 0.12);
	float foot = sdSeg(q, vec2(0.02, -1.8), vec2(0.62, -2.05)) - 0.4;
	float d = min(leg, foot);
	// shadow on the bricks
	c *= 1.0 - 0.45 * exp(-max(sdBox2(q - vec2(0.2, -1.45), vec2(0.55, 0.95), 0.3), 0.0) * 5.0) * step(0.0, d);
	if (d < 0.03) {
		float knit = 0.85 + 0.3 * sin(q.y * 48.0 + 2.0 * abs(sin(q.x * 26.0)));
		float round_ = 1.0 - 0.45 * smoothstep(0.1, 0.55, q.x - max(-q.y - 1.6, 0.0)) + 0.25 * smoothstep(0.1, -0.45, q.x);
		vec3 col = colour * knit * round_;
		// a white snowflake knitted into the leg
		vec2 s = q - vec2(0.0, -1.15);
		float r = length(s), an = atan(s.y, s.x);
		float arm = abs(mod(an + PI / 6.0, PI / 3.0) - PI / 6.0) * r;
		float flake = max(min(arm - 0.025, abs(r - 0.15) - 0.022), r - 0.28);
		col = mix(col, vec3(0.8, 0.76, 0.68), cover(flake));
		// toe and heel patches
		float patch_ = min(length(q - vec2(0.82, -2.12)) - 0.34, length(q - vec2(-0.36, -2.0)) - 0.34);
		col = mix(col, vec3(0.7, 0.66, 0.58) * round_, cover(patch_));
		col *= 0.45 + firelight(P) * 0.75;
		c = mix(c, col, cover(d));
	}
	// fluffy cuff
	float fluff = fbm3(vec3(q * 11.0, seed), 4);
	float cuff = sdBox2(q - vec2(0.0, -0.47), vec2(0.55, 0.22), 0.16) - (fluff - 0.5) * 0.12;
	c = mix(c, vec3(0.78, 0.75, 0.7) * (0.55 + 0.7 * fluff) * (0.55 + firelight(P) * 0.45), cover(cuff));
	return c;
}

vec3 candle(vec3 c, vec2 P, vec2 at, float h, float seed) {
	float t = TAU * uPhase;
	float body = sdBox2(P - at - vec2(0.0, h * 0.5), vec2(0.23, h * 0.5), 0.05);
	float nx = (P.x - at.x) / 0.23;
	vec3 wax = vec3(0.75, 0.62, 0.45) * (0.75 - 0.35 * nx * nx) + vec3(1.2, 0.6, 0.2) * smoothstep(h - 0.5, h, P.y - at.y) * 0.5;
	c = mix(c, wax, cover(body));
	c = mix(c, vec3(0.5, 0.32, 0.07) * (1.2 - 0.5 * nx), cover(sdBox2(P - at - vec2(0.0, 0.05), vec2(0.36, 0.08), 0.06)));
	vec2 f = P - at - vec2(0.0, h + 0.28);
	f.x += 0.05 * sin(t * 6.0 + seed) * smoothstep(-0.2, 0.3, f.y);
	float flame = length(f * vec2(1.0, 0.5 + 0.12 * step(0.0, f.y) * (1.0 + 0.4 * sin(t * 8.0 + seed)))) - 0.12;
	c += exp(-length(f) * 2.6) * vec3(1.0, 0.55, 0.15) * 0.3;
	c = mix(c, vec3(3.2, 2.1, 0.7), cover(flame));
	return c;
}

// needles: short strokes in clumps, darker below; q in the garland's own space
vec3 needles(vec2 q, float shade) {
	float n = noise3(vec3(q.x * 17.0 + q.y * 9.0, q.y * 5.0, 1.0));
	float m = noise3(vec3(q.x * 5.0 - q.y * 15.0, q.x * 4.0, 5.0));
	return mix(vec3(0.003, 0.025, 0.012), vec3(0.04, 0.22, 0.07), spow(max(n, m), 2.0)) * shade;
}

vec3 garland(vec3 c, vec2 P) {
	float t = TAU * uPhase;
	float sag = MANTEL - 0.12 - 0.42 * abs(sin(P.x * 1.05));
	float fuzz = (fbm3(vec3(P * 7.0, 2.0), 4) - 0.5) * 0.45;
	float d = abs(P.y - sag) - 0.3 - fuzz;
	d = max(d, abs(P.x) - 4.55);
	if (d < 0.03) c = mix(c, needles(P, 1.25 - clamp((sag - P.y) * 1.6, -0.2, 0.8)) * (0.8 + firelight(P)), cover(d));
	for (int i = 0; i < 17; i++) {
		float x = -4.2 + 0.525 * float(i);
		float y = MANTEL - 0.12 - 0.42 * abs(sin(x * 1.05)) + 0.12 * sin(float(i) * 2.7);
		float k = mod(float(i), 3.0);
		vec3 col = k < 1.0 ? vec3(2.6, 1.7, 0.5) : k < 2.0 ? vec3(2.6, 0.35, 0.15) : vec3(2.4, 2.0, 1.2);
		float tw = 0.45 + 0.55 * spow(0.5 + 0.5 * sin(t * 2.0 - float(i) * 1.9), 2.0);
		float l = length(P - vec2(x, y));
		c += exp(-l * 8.0) * col * 0.22 * tw;
		c = mix(c, col * tw, cover(l - 0.075));
	}
	return c;
}

vec3 wreath(vec3 c, vec2 P) {
	float t = TAU * uPhase;
	vec2 q = P - vec2(0.0, 4.75);
	float r = length(q), a = atan(q.y, q.x);
	float fuzz = (fbm3(vec3(q * 6.5, 4.0), 4) - 0.5) * 0.55;
	float d = abs(r - 1.7) - 0.52 - fuzz;
	c *= 1.0 - 0.5 * exp(-max(abs(length(q - vec2(0.15, -0.28)) - 1.7) - 0.45, 0.0) * 4.0) * step(0.0, d);
	if (d < 0.03) {
		vec2 swirl = vec2(a * 1.7 + (r - 1.7) * 1.5, r);
		float light = 0.75 + 0.5 * dot(normalize(q), normalize(vec2(-0.4, 0.8))) * sign(r - 1.7) + 0.3;
		c = mix(c, needles(swirl, light) * (0.9 + firelight(P) * 0.8), cover(d));
	}
	for (int i = 0; i < 11; i++) {
		float an = 0.35 + float(i) * TAU / 11.0;
		vec2 at = vec2(cos(an), sin(an)) * (1.7 + 0.2 * sin(float(i) * 5.0));
		c = ball(c, q - at, 0.14, vec3(0.7, 0.012, 0.02), 1.4);
		c = ball(c, q - at - vec2(0.19, -0.09), 0.1, vec3(0.7, 0.012, 0.02), 1.0);
		float tw = spow(0.5 + 0.5 * sin(t * 2.0 + float(i) * 2.3), 8.0);
		vec2 l = q - vec2(cos(an + 0.29), sin(an + 0.29)) * 1.78;
		c += exp(-length(l) * 11.0) * vec3(2.2, 1.6, 0.6) * (0.15 + 0.6 * tw);
	}
	// the bow at the bottom
	vec2 b = q - vec2(0.0, -1.7);
	for (int i = 0; i < 2; i++) {
		float side = i == 0 ? -1.0 : 1.0;
		vec2 tail = b - vec2(side * 0.1, 0.0);
		float dt = sdSeg(tail, vec2(0.0), vec2(side * 0.62, -1.05)) - 0.19;
		dt = max(dt, -(length(tail - vec2(side * 0.7, -1.18)) - 0.22));
		c = mix(c, vec3(0.55, 0.012, 0.025) * (0.8 + 0.35 * side * -1.0), cover(dt));
		vec2 loop_ = b - vec2(side * 0.6, 0.1);
		float an = side * 0.3;
		loop_ = vec2(loop_.x * cos(an) + loop_.y * sin(an), -loop_.x * sin(an) + loop_.y * cos(an));
		float ld = (length(loop_ * vec2(1.0, 1.65)) - 0.62) * 0.7;
		vec3 satin = vec3(0.7, 0.018, 0.03) * (0.7 + 0.6 * smoothstep(-0.3, 0.35, loop_.y));
		satin += spow(0.5 + 0.5 * cos((loop_.x + loop_.y) * 5.0 - t), 10.0) * vec3(0.5, 0.15, 0.1);
		satin *= 1.0 - 0.55 * (1.0 - smoothstep(0.0, 0.18, length((loop_ - vec2(-side * 0.1, 0.0)) * vec2(1.0, 2.6)) - 0.18));
		c = mix(c, satin, cover(ld));
	}
	c = ball(c, b - vec2(0.0, 0.05), 0.26, vec3(0.7, 0.02, 0.03), 0.8);
	return c;
}

vec3 goldMetal(vec3 n) {
	vec3 gold = vec3(0.95, 0.6, 0.16);
	vec3 r = reflect(vec3(0.0, 0.0, -1.0), n);
	float sweep = spow(0.5 + 0.5 * cos(r.x * 3.0 - TAU * uPhase), 14.0);
	return gold * (0.18 + 0.5 * max(dot(n, normalize(vec3(-0.4, 0.5, 0.7))), 0.0)) + gold * smoothstep(-0.2, 1.0, r.y) * 0.35 + sweep * vec3(1.6, 1.25, 0.6) * 0.55;
}

vec3 plate(vec3 c, vec2 P) {
	vec2 q = P - vec2(0.0, -0.45);
	float d = sdBox2(q, vec2(0.92, 0.68), 0.26);
	if (d > 0.12) return c;
	c *= 1.0 - 0.5 * exp(-abs(d) * 12.0);
	vec3 col = goldMetal(normalize(vec3(q.x * 0.25, q.y * 0.3, 1.0)));
	col = mix(col, goldMetal(normalize(vec3(q, 0.55))), smoothstep(-0.11, -0.02, d));
	float inner = sdBox2(q, vec2(0.78, 0.54), 0.18);
	col = mix(col, vec3(0.035, 0.012, 0.006), cover(inner));
	float logo = logo2(q / 0.98) * 0.98;
	float sweep = spow(0.5 + 0.5 * cos((q.x + q.y) * 2.2 - TAU * uPhase), 10.0);
	col = mix(col, vec3(1.5, 1.05, 0.35) + sweep * vec3(1.4), cover(logo));
	col += exp(-max(logo, 0.0) * 12.0) * vec3(0.5, 0.3, 0.08) * 0.5 * (1.0 - cover(logo)) * cover(inner);
	return mix(c, col, cover(d));
}

vec3 capeBackground(vec2 P, float halo) {
	float fl = flicker();
	vec3 c = wallpaper(P);
	// the chimney breast and its hearth stone
	float breast = sdBox2(P - vec2(0.0, -2.4), vec2(4.25, 3.9), 0.05);
	c *= 1.0 - 0.5 * exp(-max(breast, 0.0) * 3.0);
	c = mix(c, bricks(P), cover(breast));
	// stone arch around the opening, then the fire itself
	float o = opening(P);
	float ring = max(o - 0.46, -o);
	float ang = atan(P.x, P.y + 3.4);
	float joint = step(0.035, abs(fract(ang * 3.4) - 0.5) * 0.3);
	vec3 stone = vec3(0.2, 0.16, 0.13) * (0.65 + 0.7 * fbm3(vec3(P * 5.0, 7.0), 4)) * (0.55 + 0.45 * joint);
	stone *= 1.0 + 0.7 * smoothstep(0.2, 0.0, o);
	c = mix(c, stone * (0.35 + firelight(P)), cover(ring));
	if (o < 0.03) c = mix(c, inside_(P), cover(o));
	// hearth slab
	float slab = sdBox2(P - vec2(0.0, -6.15), vec2(4.7, 0.36), 0.08);
	vec3 slate = vec3(0.12, 0.095, 0.085) * (0.7 + 0.6 * fbm3(vec3(P * vec2(3.0, 8.0), 1.0), 4));
	slate *= 1.0 + 0.8 * smoothstep(0.1, 0.36, P.y + 6.15);
	c = mix(c, slate * (0.3 + firelight(P) * 1.3), cover(slab));
	// floor boards
	float floor_ = P.y + 6.5;
	float board = step(0.03, abs(fract((P.x + 0.6 * P.y * P.x / 6.0) / 1.5) - 0.5));
	vec3 planks = vec3(0.09, 0.03, 0.01) * (0.6 + 0.8 * fbm3(vec3(P.x * 1.5, P.y * 14.0, 3.0), 4)) * (0.5 + 0.5 * board);
	c = mix(c, planks * (0.35 + firelight(P) * 1.4), cover(floor_));
	// light spilling out of the opening
	c += vec3(1.0, 0.4, 0.08) * exp(-length((P - vec2(0.0, -4.6)) * vec2(0.42, 0.7))) * 0.16 * fl;
	// mantel: a thick wooden shelf
	float shelf = sdBox2(P - vec2(0.0, MANTEL + 0.1), vec2(4.75, 0.3), 0.07);
	float under = sdBox2(P - vec2(0.0, MANTEL - 0.32), vec2(4.35, 0.16), 0.04);
	c *= 1.0 - 0.55 * exp(-max(P.y > MANTEL - 0.48 ? 1.0 : MANTEL - 0.48 - P.y, 0.0) * 4.0) * step(abs(P.x), 4.4);
	float grain = fbm3(vec3(P.x * 1.2, P.y * 17.0, 9.0), 4);
	vec3 wood = mix(vec3(0.07, 0.016, 0.006), vec3(0.24, 0.07, 0.022), grain);
	c = mix(c, wood * 0.55 * (0.5 + firelight(P)), cover(under));
	c = mix(c, wood * (1.0 + 0.8 * smoothstep(0.08, 0.3, P.y - MANTEL - 0.1)) * (0.6 + firelight(P) * 0.7), cover(shelf));
	// on the shelf
	c = wreath(c, P);
	c = candle(c, P, vec2(-3.65, MANTEL + 0.4), 1.5, 0.0);
	c = candle(c, P, vec2(-3.0, MANTEL + 0.4), 0.9, 2.0);
	c = candle(c, P, vec2(3.65, MANTEL + 0.4), 1.5, 4.0);
	c = candle(c, P, vec2(3.0, MANTEL + 0.4), 0.9, 1.0);
	c = garland(c, P);
	c = stocking(c, P, vec2(-3.7, MANTEL - 0.3), vec3(0.55, 0.012, 0.02), 0.0);
	c = stocking(c, P, vec2(-2.2, MANTEL - 0.4), vec3(0.015, 0.2, 0.07), 2.1);
	c = stocking(c, P, vec2(2.75, MANTEL - 0.3), vec3(0.55, 0.012, 0.02), 4.2);
	c = plate(c, P);
	// a vignette keeps the eye on the fire
	c *= 1.0 - 0.4 * smoothstep(4.5, 9.5, length(P * vec2(1.3, 1.0) - vec2(0.0, -1.0)));
	return c;
}

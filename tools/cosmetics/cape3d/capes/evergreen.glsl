// Evergreen - a decorated Christmas tree in true 3D, turning: five snow-dusted tiers, glass baubles, rings of fairy
// lights that chase each other, a burning gold star, presents underneath and slow snow.
// Everything on the tree repeats every 72 degrees, so a fifth of a turn per loop runs on seamlessly.

const vec3 GLOW = vec3(2.2, 1.55, 0.5);
const vec3 HOT = vec3(2.7, 2.3, 1.5);
const vec3 FACE0 = vec3(0.0);
const vec3 FACE1 = vec3(0.0);
const vec3 AMB0 = vec3(0.01, 0.015, 0.02);
const vec3 AMB1 = vec3(0.12, 0.16, 0.25);
const vec3 FABRIC = vec3(0.004, 0.014, 0.011);
const vec2 LOGO_C = vec2(0.0, 1.0);
const float LOGO_S = 8.8;
const float LOGO_TH = 0.36;
const float LOGO_CH = 0.13;
#define NO_LOGO
#define CUSTOM_COLOR

#include "kit.glsl"

float extraD(vec3 p) { return 1e9; }
vec3 shadeExtra(vec3 p, vec3 n, vec3 v) { return vec3(0.0); }
vec3 capeBackground(vec2 P, float halo) { return vec3(0.0); }

const float SECTOR = TAU / 5.0;
const float TILT = 0.2;

// tiers, bottom to top: base height, tip height, base radius
vec3 tier(int i) {
	if (i == 0) return vec3(-4.0, -0.6, 4.05);
	if (i == 1) return vec3(-2.05, 1.0, 3.45);
	if (i == 2) return vec3(-0.1, 2.55, 2.8);
	if (i == 3) return vec3(1.75, 3.95, 2.15);
	return vec3(3.45, 5.25, 1.45);
}

vec3 spin(vec3 p) {
	p = rotX(-TILT) * p;
	return rotY(SECTOR * uPhase) * p;
}

// angle folded into one of the five identical sectors
vec3 fold(vec3 p, float offset, float sector) {
	float a = atan(p.z, p.x) + offset;
	a = mod(a + sector * 0.5, sector) - sector * 0.5;
	float r = length(p.xz);
	return vec3(r * cos(a), p.y, r * sin(a));
}

float foliage(vec3 p) {
	float a = atan(p.z, p.x);
	float r = length(p.xz);
	float d = 1e9;
	for (int i = 0; i < 5; i++) {
		vec3 t = tier(i);
		float h = t.y - t.x;
		// the rim droops into ten boughs, with finer needle tufts between
		float bough = 0.5 + 0.5 * cos(a * 10.0 + float(i) * 2.0);
		float tuft = 0.5 + 0.5 * cos(a * 35.0 + p.y * 7.0);
		float base = t.x - 0.28 * bough;
		float k = clamp((p.y - base) / (t.y - base), 0.0, 1.0);
		float rad = t.z * pow(1.0 - k + 1e-4, 1.15) * (0.86 + 0.14 * bough) + 0.09 * tuft * (1.0 - k) + 0.05;
		float cone = (r - rad) * 0.72;
		float under = base + 0.3 * (1.0 - r / t.z) - p.y;
		d = min(d, max(max(cone, under), p.y - t.y));
	}
	return d;
}

// the baubles: five or ten round each tier
vec2 bauble(vec3 p) {
	float d = 1e9;
	float id = 0.0;
	for (int i = 0; i < 4; i++) {
		vec3 t = tier(i);
		float sector = i < 2 ? SECTOR * 0.5 : SECTOR;
		vec3 q = fold(p, float(i) * 0.47, sector);
		float y = t.x + 0.12;
		float s = length(q - vec3(t.z * 0.9, y, 0.0)) - (0.33 - 0.025 * float(i));
		if (s < d) {
			d = s;
			float ang = atan(p.z, p.x) + float(i) * 0.47;
			float idx = floor((ang + sector * 0.5) / sector);
			// two colours alternate on the tiers with ten (the pattern repeats every sector of five)
			id = float(i) + (i < 2 ? mod(idx, 2.0) * 2.0 : 0.0);
		}
	}
	return vec2(d, id);
}

float lights(vec3 p, out float which) {
	float d = 1e9;
	which = 0.0;
	for (int i = 0; i < 5; i++) {
		vec3 t = tier(i);
		float h = t.y - t.x;
		float count = i < 2 ? 25.0 : (i < 4 ? 15.0 : 10.0);
		float sector = TAU / count;
		float a = atan(p.z, p.x);
		float idx = floor(a / sector + 0.5);
		float aa = a - idx * sector;
		float r = length(p.xz);
		float m = mod(idx, 5.0);
		// a garland that sags between its hooks
		float y = t.x + h * 0.34 - 0.2 * sin(PI * m / 5.0);
		float k = clamp((y - t.x) / h, 0.0, 1.0);
		float rad = t.z * pow(1.0 - k, 1.15) * 0.98 + 0.12;
		float s = length(vec3(r * cos(aa) - rad, p.y - y, r * sin(aa))) - 0.085;
		if (s < d) {
			d = s;
			which = mod(idx, 5.0) + float(i);
		}
	}
	return d;
}

float trunk(vec3 p) { return max(length(p.xz) - 0.55, max(p.y + 3.6, -5.6 - p.y)); }

float boxD(vec3 p, vec3 b) { vec3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - 0.05; }

// presents stand still while the tree turns
vec2 presents(vec3 w) {
	vec3 p = rotX(-TILT) * w;
	float a = boxD(rotY(0.5) * (p - vec3(-2.5, -5.05, 2.2)), vec3(0.85, 0.7, 0.7));
	float b = boxD(rotY(-0.35) * (p - vec3(2.35, -5.2, 2.4)), vec3(1.05, 0.55, 0.65));
	float c = boxD(rotY(0.2) * (p - vec3(0.35, -5.35, 3.1)), vec3(0.5, 0.42, 0.45));
	float d = min(a, min(b, c));
	return vec2(d, d == a ? 0.0 : (d == b ? 1.0 : 2.0));
}

// material: 1 foliage, 2 bauble, 3 light, 4 trunk, 5 present
vec2 map(vec3 w) {
	vec3 p = spin(w);
	vec2 res = vec2(foliage(p), 1.0);
	float b = bauble(p).x;
	if (b < res.x) res = vec2(b, 2.0);
	float n;
	float l = lights(p, n);
	if (l < res.x) res = vec2(l, 3.0);
	float t = trunk(p);
	if (t < res.x) res = vec2(t, 4.0);
	float g = presents(w).x;
	if (g < res.x) res = vec2(g, 5.0);
	return res;
}

vec3 normalAt(vec3 p) {
	const vec2 e = vec2(0.004, -0.004);
	return normalize(e.xyy * map(p + e.xyy).x + e.yyx * map(p + e.yyx).x + e.yxy * map(p + e.yxy).x + e.xxx * map(p + e.xxx).x);
}

vec3 lampColour(float which) {
	float k = mod(which, 4.0);
	return k < 1.0 ? vec3(2.6, 1.7, 0.5) : k < 2.0 ? vec3(2.6, 0.35, 0.2) : k < 3.0 ? vec3(2.4, 1.9, 0.8) : vec3(0.4, 1.2, 2.6);
}

float chase(float which) { return 0.35 + 0.65 * spow(0.5 + 0.5 * sin(TAU * (uPhase * 2.0 - which / 5.0)), 2.0); }

const vec3 STAR_AT = vec3(0.0, 5.75, 0.0);

vec3 shade(vec3 w, vec3 v, float mat) {
	vec3 n = normalAt(w);
	vec3 p = spin(w);
	vec3 L = normalize(vec3(-0.55, 0.55, 0.65));
	float dif = max(dot(n, L), 0.0);
	float rim = spow(1.0 - max(dot(n, v), 0.0), 3.0);
	// light from the star above and from the garlands nearby
	float which;
	float ld = lights(p, which);
	vec3 spill = lampColour(which) * chase(which) * exp(-max(ld, 0.0) * 4.5) * 0.18;
	if (mat < 1.5) {
		float a = atan(p.z, p.x);
		float needle = noise3(vec3(a * 28.0, p.y * 11.0, length(p.xz) * 9.0));
		vec3 green = mix(vec3(0.004, 0.036, 0.024), vec3(0.025, 0.2, 0.085), needle);
		float ao = 0.45 + 0.55 * clamp(foliage(p + vec3(0.0, 0.35, 0.0)) * 3.0 + 0.35, 0.0, 1.0);
		vec3 col = green * (0.2 + 1.25 * dif) * ao;
		// snow lies on the tips of the boughs and on top
		float tip = 0.0;
		for (int i = 0; i < 5; i++) {
			vec3 t = tier(i);
			float bough = 0.5 + 0.5 * cos(a * 10.0 + float(i) * 2.0);
			float edge = abs(p.y - (t.x - 0.28 * bough + 0.2));
			tip = max(tip, smoothstep(0.34, 0.1, edge + 0.24 * (needle - 0.5) + 0.12 * (1.0 - bough)) * step(t.z * 0.62, length(p.xz)));
		}
		col = mix(col, vec3(0.55, 0.65, 0.9) * (0.3 + 0.75 * dif), tip * 0.92);
		col += rim * vec3(0.03, 0.12, 0.16);
		return col + spill * (green * 6.0 + 0.12);
	}
	if (mat < 2.5) {
		float id = bauble(p).y;
		vec3 base = id < 0.5 ? vec3(0.75, 0.02, 0.03) : id < 1.5 ? vec3(0.95, 0.55, 0.07) : id < 2.5 ? vec3(0.9, 0.62, 0.1) : id < 3.5 ? vec3(0.75, 0.02, 0.03) : vec3(0.04, 0.18, 0.7);
		vec3 refl = env(reflect(-v, n));
		vec3 col = base * (0.14 + 0.55 * dif) + refl * base * 1.4 + rim * base * 0.8;
		col += spow(dot(n, normalize(L + v)), 90.0) * vec3(3.0);
		col += spow(dot(n, normalize(vec3(0.7, -0.2, 0.7) + v)), 40.0) * HOT * 0.3;
		return col + spill * base * 2.0;
	}
	if (mat < 3.5) {
		return lampColour(which) * chase(which) * 1.2 + vec3(0.08);
	}
	if (mat < 4.5) {
		return vec3(0.09, 0.04, 0.018) * (0.25 + 0.8 * dif) * (0.7 + 0.5 * noise3(vec3(p.x * 14.0, p.y * 2.0, p.z * 14.0)));
	}
	float id = presents(w).y;
	vec3 q = rotX(-TILT) * w;
	vec3 centre = id < 0.5 ? vec3(-2.5, -5.05, 2.2) : id < 1.5 ? vec3(2.35, -5.2, 2.4) : vec3(0.35, -5.35, 3.1);
	vec3 local = rotY(id < 0.5 ? 0.5 : id < 1.5 ? -0.35 : 0.2) * (q - centre);
	vec3 paper = id < 0.5 ? vec3(0.5, 0.015, 0.025) : id < 1.5 ? vec3(0.025, 0.11, 0.5) : vec3(0.82, 0.84, 0.9);
	vec3 ribbon = id < 1.5 ? vec3(0.95, 0.62, 0.15) : vec3(0.6, 0.02, 0.04);
	float band = max(step(abs(local.x), 0.14), step(abs(local.z), 0.14));
	vec3 base = mix(paper, ribbon, band);
	vec3 col = base * (0.22 + 0.9 * dif) + spow(dot(n, normalize(L + v)), 40.0) * (0.25 + band * 0.9) + rim * base * 0.4;
	return col + spill * base;
}

// a five-pointed star, flat but bevelled
float star5(vec2 p, float r) {
	const vec2 k1 = vec2(0.809016994, -0.587785252);
	const vec2 k2 = vec2(-0.809016994, -0.587785252);
	p.x = abs(p.x);
	p -= 2.0 * max(dot(k1, p), 0.0) * k1;
	p -= 2.0 * max(dot(k2, p), 0.0) * k2;
	p.x = abs(p.x);
	p.y -= r;
	vec2 ba = 0.45 * vec2(-k1.y, k1.x) - vec2(0.0, 1.0);
	float h = clamp(dot(p, ba) / dot(ba, ba), 0.0, r);
	return length(p - ba * h) * sign(p.y * ba.x - p.x * ba.y);
}

vec3 night(vec2 P) {
	float t = TAU * uPhase;
	vec3 c = mix(vec3(0.004, 0.022, 0.026), vec3(0.002, 0.004, 0.012), smoothstep(-5.0, 7.0, P.y));
	c += exp(-length((P - vec2(0.0, 0.0)) * vec2(0.32, 0.2)) * 1.6) * vec3(0.015, 0.09, 0.075);
	c += sparkles(P, 1.8, 0.0, 0.06) * vec3(0.7, 0.85, 1.0) * 0.35;
	c += motes(P, 2.4, -2.0, 0.22, 0.05) * vec3(0.4, 0.5, 0.6) * 0.5;
	// snow floor
	float g = P.y + 5.55 - 0.18 * sin(P.x * 0.7);
	if (g < 0.1) {
		vec3 snow = mix(vec3(0.14, 0.2, 0.34), vec3(0.01, 0.018, 0.04), smoothstep(0.0, 2.4, -g));
		snow *= 0.85 + 0.3 * fbm3(vec3(P * vec2(1.3, 3.0), 0.0), 3);
		snow += exp(-length((P - vec2(0.0, -5.7)) * vec2(0.28, 1.1))) * vec3(0.18, 0.12, 0.04);
		snow *= 1.0 - 0.6 * exp(-length((P - vec2(0.0, -6.25)) * vec2(0.3, 1.8)) * 1.6);
		snow += sparkles(P, 3.2, 0.0, 0.18) * vec3(0.8, 0.9, 1.1) * 0.5;
		c = mix(c, snow, 1.0 - smoothstep(-0.03, 0.03, g));
	}
	return c;
}

vec3 outsideTree(vec2 uv) {
	float t = TAU * uPhase;
	vec2 P = vec2((uv.x - 0.5) * 10.0, (uv.y - 0.5) * 16.0);
	vec3 ro = vec3(0.0, 0.0, 40.0);
	vec3 rd = normalize(vec3(P, 0.0) - ro);
	float dist = (40.0 - 6.0) / -rd.z;
	vec3 glow = vec3(0.0);
	float hit = -1.0;
	for (int i = 0; i < 220; i++) {
		vec3 p = ro + rd * dist;
		vec2 m = map(p);
		float which;
		float l = lights(spin(p), which);
		float stepLen = max(m.x, 0.004) * 0.6;
		glow += lampColour(which) * chase(which) * exp(-max(l, 0.0) * 9.0) * stepLen * 0.16;
		if (m.x < 0.002) { hit = m.y; break; }
		dist += stepLen;
		if (p.z < -6.0) break;
	}
	vec3 col = hit < 0.0 ? night(P) : shade(ro + rd * dist, -rd, hit);
	col += glow;
	// the star: projected from its place on the tip
	vec3 sw = rotX(TILT) * STAR_AT;
	vec2 sp = P - sw.xy * (40.0 / (40.0 - sw.z));
	float beat = 0.9 + 0.1 * sin(t * 3.0);
	float sr = length(sp);
	float ang = atan(sp.y, sp.x) + TAU / 10.0 * uPhase;
	float rays = spow(abs(cos(ang * 5.0)), 60.0) * exp(-sr * 1.5);
	col += (exp(-sr * 2.0) * 0.35 + rays * 0.45) * vec3(1.5, 1.05, 0.4) * beat;
	float s = star5(sp, 0.98) - 0.03;
	if (s < 0.05) {
		float a = atan(sp.x, sp.y);
		float facet = step(0.0, sin(a * 5.0));
		vec3 gold = mix(vec3(1.5, 0.85, 0.18), vec3(3.0, 2.4, 1.1), facet) * beat;
		gold += exp(-sr * 5.0) * vec3(1.5);
		col = mix(col, gold, 1.0 - smoothstep(-0.018, 0.018, s));
	}
	// twinkles on the baubles and near snow in front of everything
	col += motes(P + 3.0, 1.1, -2.0, 0.2, 0.06) * vec3(0.85, 0.92, 1.05) * 0.6;
	col += motes(P + 8.0, 0.65, -1.0, 0.18, 0.06) * vec3(1.1) * 0.7;
	return kitFrame(uv, col);
}

vec3 capeColor(vec2 uv, int face) {
	if (face == 0) return outsideTree(uv);
	if (face == 1) return kitInside(uv);
	return kitEdge(uv, face == 2 || face == 3);
}

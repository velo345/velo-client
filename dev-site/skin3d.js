/*
 * Try-on viewer for velo-client.com: a Minecraft player with 3D skin layers (every overlay pixel a small voxel, like
 * the launcher), wearing a cape (animated GIF, frame by frame), real 3D wings from their .vmesh (flapping around the
 * hinge, like in game), an aura or an emote (the player does it, with its effects). three.js, self-hosted. Exposes
 * window.velo.player3d(container, options).
 */
import * as THREE from "./vendor/three.module.min.js";

const reduceMotion = matchMedia("(prefers-reduced-motion: reduce)").matches;

function loadImage(url) {
	return new Promise((resolve, reject) => {
		const img = new Image();
		img.crossOrigin = "anonymous";
		img.onload = () => resolve(img);
		img.onerror = () => reject(new Error("image " + url));
		img.src = url;
	});
}

function pixelTexture(source) {
	const t = new THREE.Texture(source);
	t.magFilter = THREE.NearestFilter;
	t.minFilter = THREE.NearestFilter;
	t.generateMipmaps = false;
	t.colorSpace = THREE.SRGBColorSpace;
	t.needsUpdate = true;
	return t;
}

/** Sets a BoxGeometry's UVs from skin-pixel rectangles ({x0, y0, x1, y1} per face: +x, -x, +y, -y, +z, -z). */
function mapBox(geo, rects, texW, texH) {
	const uv = geo.attributes.uv;
	rects.forEach((r, face) => {
		const [x0, y0, x1, y1] = r;
		const u0 = x0 / texW, u1 = x1 / texW, v0 = 1 - y0 / texH, v1 = 1 - y1 / texH;
		const i = face * 4;
		uv.setXY(i, u0, v0);
		uv.setXY(i + 1, u1, v0);
		uv.setXY(i + 2, u0, v1);
		uv.setXY(i + 3, u1, v1);
	});
	uv.needsUpdate = true;
}

/** The six face rectangles of a skin box at (u, v) sized w x h x d - BoxGeometry order. */
function skinRects(u, v, w, h, d) {
	return [
		[u + d + w, v + d, u + 2 * d + w, v + d + h], // +x: the character's left side
		[u, v + d, u + d, v + d + h], // -x: right side
		[u + d, v, u + d + w, v + d], // +y: top
		[u + d + w, v, u + d + 2 * w, v + d], // -y: bottom
		[u + d, v + d, u + d + w, v + d + h], // +z: front
		[u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h], // -z: back
	];
}

/** Every opaque overlay pixel of a part as a thin voxel on the outside of its box (3D skin layers). */
function overlayVoxels(pixels, size, u, v, w, h, d, out) {
	const scale = size / 64;
	const px = (x, y) => {
		const i = (Math.floor(y * scale) * size + Math.floor(x * scale)) * 4;
		return pixels[i + 3] > 100 ? [pixels[i], pixels[i + 1], pixels[i + 2]] : null;
	};
	const t = 0.55, gap = 0.04;
	const faces = [
		// [region x, y, width, height, (i, j) -> [x, y, z, sx, sy, sz]]
		[u + d, v + d, w, h, (i, j) => [-w / 2 + i + 0.5, h / 2 - j - 0.5, d / 2 + gap + t / 2, 1, 1, t]],
		[u + 2 * d + w, v + d, w, h, (i, j) => [w / 2 - i - 0.5, h / 2 - j - 0.5, -d / 2 - gap - t / 2, 1, 1, t]],
		[u, v + d, d, h, (i, j) => [-w / 2 - gap - t / 2, h / 2 - j - 0.5, -d / 2 + i + 0.5, t, 1, 1]],
		[u + d + w, v + d, d, h, (i, j) => [w / 2 + gap + t / 2, h / 2 - j - 0.5, d / 2 - i - 0.5, t, 1, 1]],
		[u + d, v, w, d, (i, j) => [-w / 2 + i + 0.5, h / 2 + gap + t / 2, -d / 2 + j + 0.5, 1, t, 1]],
		[u + d + w, v, w, d, (i, j) => [-w / 2 + i + 0.5, -h / 2 - gap - t / 2, d / 2 - j - 0.5, 1, t, 1]],
	];
	for (const [rx, ry, fw, fh, place] of faces) {
		for (let j = 0; j < fh; j++) {
			for (let i = 0; i < fw; i++) {
				const c = px(rx + i, ry + j);
				if (c) out.push([place(i, j), c]);
			}
		}
	}
}

/** Reads a .vmesh (big-endian): "VMSH", version, halves, then per half hinge xyz, span, vertices, indices. */
function parseVmesh(buffer) {
	const dv = new DataView(buffer);
	if (String.fromCharCode(dv.getUint8(0), dv.getUint8(1), dv.getUint8(2), dv.getUint8(3)) !== "VMSH") throw new Error("not a wing mesh");
	let o = 8;
	const count = dv.getInt32(o); o += 4;
	const halves = [];
	for (let hIdx = 0; hIdx < count; hIdx++) {
		const hx = dv.getFloat32(o), hy = dv.getFloat32(o + 4), hz = dv.getFloat32(o + 8), span = dv.getFloat32(o + 12); o += 16;
		const n = dv.getInt32(o); o += 4;
		const pos = new Float32Array(n * 3), nrm = new Float32Array(n * 3), uv = new Float32Array(n * 2);
		let side = 0;
		for (let i = 0; i < n; i++) {
			pos[i * 3] = dv.getFloat32(o) - hx; pos[i * 3 + 1] = dv.getFloat32(o + 4) - hy; pos[i * 3 + 2] = dv.getFloat32(o + 8) - hz;
			nrm[i * 3] = dv.getFloat32(o + 12); nrm[i * 3 + 1] = dv.getFloat32(o + 16); nrm[i * 3 + 2] = dv.getFloat32(o + 20);
			uv[i * 2] = dv.getFloat32(o + 24); uv[i * 2 + 1] = dv.getFloat32(o + 28);
			side += pos[i * 3];
			o += 32;
		}
		const ic = dv.getInt32(o); o += 4;
		const idx = new Uint32Array(ic);
		for (let i = 0; i < ic; i++) { idx[i] = dv.getInt32(o); o += 4; }
		halves.push({ pos, nrm, uv, idx, span: Math.max(1e-3, span), side: Math.sign(side) || (hIdx === 0 ? -1 : 1) });
	}
	return halves;
}

/**
 * The animated texture at the end of a .vmesh (the pixel wings): "VFR1", frames, ms per frame, length, a PNG with the frames
 * below each other; a frame's upper half is the picture, its lower half what glows over it. Null without one. The textures
 * only hold one half, so the mesh's v doubles.
 */
async function loadWingFrames(buffer) {
	const b = new Uint8Array(buffer), dv = new DataView(buffer);
	let at = b.length - 16;
	while (at >= 0 && !(b[at] === 86 && b[at + 1] === 70 && b[at + 2] === 82 && b[at + 3] === 49 && dv.getInt32(at + 12) === b.length - at - 16)) at--;
	if (at < 0) return null;
	const count = dv.getInt32(at + 4), millis = dv.getInt32(at + 8);
	if (count < 2 || count > 64 || millis < 20) return null;
	try {
		const strip = await createImageBitmap(new Blob([b.subarray(at + 16)], { type: "image/png" }));
		const w = strip.width, h = strip.height / count / 2;
		if (!Number.isInteger(h)) return null;
		const cut = (y) => {
			const c = document.createElement("canvas");
			c.width = w; c.height = h;
			c.getContext("2d").drawImage(strip, 0, y, w, h, 0, 0, w, h);
			const t = new THREE.CanvasTexture(c);
			t.flipY = false;
			t.colorSpace = THREE.SRGBColorSpace;
			t.magFilter = THREE.NearestFilter;
			return t;
		};
		return { millis, pictures: Array.from({ length: count }, (_, i) => ({ body: cut(i * h * 2), glow: cut(i * h * 2 + h) })) };
	} catch (e) {
		return null;
	}
}

/** Pairs with grey art, coloured by the wearer: their own colour (the game's WingRigs.ownTint). */
const WING_TINTS = { soulfire: 0x2c7cff };

/*
 * Wing effects: the game's WingRigs (src/client/.../cosmetics/wings/WingRigs.java, ported number for number to the
 * Rust launcher in launcher-rs/velo-ui/src/wings3d/rigs.rs - this follows that port). Arms that move one by one
 * (tentacles writhe, flames lick, feathers flutter, blades fan, shards float, claws flex), glows over parts of the
 * texture in the pair's pattern, particles coming off the wing, polished glints and clockwork gears. Everything is
 * worked out from the time alone. Geometry here is the game's body space (blocks, y down, +z backwards).
 */
const WR = (() => {
	const TAU = Math.PI * 2;
	const LOOP = 4, SEGMENTS = 8;
	const glow = (pattern, hueDeg, hueWidthDeg, minSat, minVal, a, b, strength) => ({ pattern, hue: hueDeg < 0 ? -1 : hueDeg / 360, hueWidth: hueWidthDeg / 360,
		minSat, maxSat: 1, minVal, maxVal: 1, a, b, strength });
	const rawGlow = (pattern, minSat, maxSat, minVal, maxVal, a, b, strength) => ({ pattern, hue: -1, hueWidth: 0, minSat, maxSat, minVal, maxVal, a, b, strength });
	const p = (kind, color, count) => ({ kind, color, count });
	const fx = (motion, billow, g, source, particles = []) => ({ motion, billow, glow: g, source, particles });
	const neon = (c) => fx("fan", 0, glow("chase", -1, 0, 0, 0.15, c, 0xffffff, 0.95), "tips", [p("spark", c, 6)]);
	const EFFECTS = {
		phoenix: fx("flicker", 0, glow("flame", 28, 34, 0.5, 0.45, 0xffd848, 0xff3a0a, 0.85), "glow", [p("ember", 0xff9a30, 14), p("flame", 0xffb040, 8)]),
		angelic: fx("flutter", 0, glow("halo", 47, 14, 0.35, 0.5, 0xffe9a0, 0xffffff, 0.9), "any", [p("feather", 0xffffff, 5), p("glitter", 0xffe38a, 8)]),
		raven: fx("flutter", 0, rawGlow("sheen", 0, 1, 0, 0.45, 0x3a7bff, 0x9a4bff, 0.7), "any", [p("feather", 0x1a1a24, 4)]),
		shadowfang: fx("flex", 1.8, glow("pulse", 280, 30, 0.35, 0.35, 0xc070ff, 0x8030ff, 0.9), "glow"),
		bonedragon: fx("flex", 0, glow("pulse", 105, 40, 0.3, 0.35, 0x9cff6a, 0x3aff40, 0.9), "glow"),
		cobweb: fx("flutter", 1, glow("ember", 22, 20, 0.55, 0.45, 0xffb040, 0xff3a00, 0.9), "glow", [p("ember", 0xff7a20, 10)]),
		frost: fx("float", 0, glow("frost", 195, 30, 0.15, 0.6, 0xe0f8ff, 0x8fe4ff, 0.85), "any", [p("snow", 0xffffff, 14), p("glitter", 0xc8f0ff, 6)]),
		wraith: fx("wave", 0, glow("pulse", 275, 40, 0.3, 0.45, 0xd49bff, 0x9b4dff, 0.6), "tips"),
		candycane: fx("flutter", 0, glow("blink", 48, 22, 0.5, 0.6, 0xffe060, 0xff3030, 0.95), "any", [p("snow", 0xffffff, 12)]),
		snowdrift: fx("flutter", 0, rawGlow("frost", 0, 0.25, 0.82, 1, 0xffffff, 0xcfefff, 0.8), "any", [p("snow", 0xffffff, 18), p("glitter", 0xe0f6ff, 6)]),
		neon: neon(0xffffff), neon_white: neon(0xffffff), neon_cyan: neon(0x40f0ff), neon_pink: neon(0xff5ac8), neon_purple: neon(0xb45aff), neon_red: neon(0xff4040),
		scifi_circuit: fx("fan", 0, glow("circuit", 188, 26, 0.35, 0.4, 0x5cf4ff, 0xffffff, 0.95), "glow", [p("spark", 0x5cf4ff, 5)]),
		ice_star: fx("float", 0, rawGlow("frost", 0, 0.35, 0.78, 1, 0xe6f8ff, 0xa8e6ff, 0.8), "any", [p("glitter", 0xd8f4ff, 12), p("snow", 0xffffff, 6)]),
		nebula: fx("float", 0, glow("swirl", -1, 0, 0, 0, 0xa060ff, 0x4a8cff, 0.55), "any", [p("glitter", 0xe0d0ff, 10)]),
		katana: fx("fan", 0, null, "tips", [p("spark", 0xffffff, 3)]),
	};
	const SHINE = { gold: 0xfff0c4, silver: 0xe8f2ff, katana: 0xf4f8ff };
	const RIGS = {
		clockwork: { gears: [{ x: 0.18, y: 0.053, z: -0.075, radius: 0.17, teeth: 14, ratio: 1 }, { x: 0.39, y: 0.255, z: -0.07, radius: 0.148, teeth: 12, ratio: -14 / 12 }],
			faceUv: [0.2015, 0.6265], edgeUv: [0.1373, 0.1441], hubUv: [0.7188, 0.6328] },
	};

	const ramp = (value, edge, soft) => { const x = Math.min(1, Math.max(0, (value - edge) / soft + 0.5)); return x * x * (3 - 2 * x); };
	/** How much (0..1) a texture colour belongs to the glow's parts. */
	function mask(g, r, gg, b) {
		r /= 255; gg /= 255; b /= 255;
		const max = Math.max(r, gg, b), min = Math.min(r, gg, b);
		const sat = max <= 0 ? 0 : (max - min) / max;
		let hue = 0;
		if (max > min) {
			hue = max === r ? (gg - b) / (max - min) / 6 : max === gg ? (2 + (b - r) / (max - min)) / 6 : (4 + (r - gg) / (max - min)) / 6;
			if (hue < 0) hue += 1;
		}
		let m = ramp(sat, g.minSat, 0.08) * ramp(g.maxSat, sat, 0.08) * ramp(max, g.minVal, 0.08) * ramp(g.maxVal, max, 0.08);
		if (g.hue >= 0) { let d = Math.abs(hue - g.hue); d = Math.min(d, 1 - d); m *= ramp(g.hueWidth, d, 0.03); }
		return m;
	}
	const hash = (x, y, z) => { const h = Math.sin(Math.round(x * 997) * 12.9898 + Math.round(y * 997) * 78.233 + Math.round(z * 997) * 37.719) * 43758.5453; return h - Math.floor(h); };
	const band = (x, y, side) => Math.min(1, Math.max(0, (side * x * 0.8 - y * 0.6 + 0.35) / 1.45));
	function glowKey(pattern, x, y, z, side, reach) {
		switch (pattern) {
			case "flame": case "ember": case "frost": case "blink": return hash(x, y, z);
			case "sheen": return band(x, y, side);
			case "swirl": { const a = Math.atan2(y, side * x) / TAU + reach * 0.8; return a - Math.floor(a); }
			default: return reach;
		}
	}
	/** The glow [r, g, b, a] (0..255) for a vertex with key and mask after seconds. */
	function glowColor(g, key, m, s, out) {
		out[3] = 0;
		if (m <= 0.01) return out;
		let a, mix;
		switch (g.pattern) {
			case "flame": { const f = (0.5 + 0.5 * Math.sin(s * 9 + key * 40)) * (0.55 + 0.45 * Math.sin(s * 5.3 + key * 23)); a = 0.3 + 0.7 * f; mix = 1 - f; break; }
			case "pulse": { const f = 0.5 + 0.5 * Math.sin(s * 3.2 - key * 7); a = 0.3 + 0.7 * f * f; mix = 1 - f; break; }
			case "halo": { const f = 0.5 + 0.5 * Math.sin(s * 1.6 - key * 1.5); a = 0.35 + 0.5 * f; mix = f; break; }
			case "chase": {
				const head = (s % 1.4) / 1.4 * 1.3 - 0.1, d = key - head;
				const spot = Math.exp(-(d / 0.05) * (d / 0.05)), trail = d < 0 ? Math.exp(d / 0.18) * 0.55 : 0;
				const buzz = Math.sin(s * 37) * Math.sin(s * 11.3) > 0.82 ? 0.35 : 1;
				a = (0.3 + spot + trail) * buzz; mix = Math.min(spot, 1); break;
			}
			case "sheen": { const front = (s % 4.2) / 4.2 * 1.6 - 0.3, d = (key - front) / 0.14; a = Math.exp(-d * d); mix = key; break; }
			case "ember": { const f = 0.5 + 0.5 * Math.sin(s * 1.7 + key * 50) * Math.sin(s * 2.9 + key * 31); a = 0.2 + 0.8 * f * f; mix = 1 - f; break; }
			case "swirl": { const f = 0.5 + 0.5 * Math.sin(key * TAU * 3 - s * 1.4); a = 0.25 + 0.55 * f; mix = f; break; }
			case "blink": { const step = Math.floor(s * 1.8 + key * 7); a = ((step + Math.trunc(key * 13)) & 1) === 0 ? 1 : 0.12; mix = (step % 3) / 2; break; }
			case "circuit": { let q = key * 3 - s * 0.9; q -= Math.floor(q); const spot = Math.exp(-((q - 0.5) / 0.05) * ((q - 0.5) / 0.05)); a = 0.25 + spot; mix = spot; break; }
			case "frost": { const v = Math.sin(s * 2.1 + key * 60); const f = v > 0 ? Math.pow(v, 24) : 0; a = 0.12 + 0.88 * f; mix = f; break; }
			default: return out;
		}
		a = Math.min(a, 1) * m * g.strength;
		if (a < 0.01) return out;
		mix = Math.min(1, Math.max(0, mix));
		for (let i = 0; i < 3; i++) { const sh = 16 - i * 8, from = (g.a >> sh) & 255; out[i] = from + (((g.b >> sh) & 255) - from) * mix; }
		out[3] = a * 255;
		return out;
	}
	const billow = (amount0, amount, weight, time) => (amount0 <= 0 ? 0 : amount0 * amount * 0.09 * weight * Math.sqrt(weight) * Math.sin(TAU * (3 / LOOP) * time - weight * 5));
	const LIFE = { ember: 1.6, flame: 0.55, snow: 2.6, feather: 3.2, spark: 0.6, glitter: 0.9 };
	const KIND_NO = { ember: 0, flame: 1, snow: 2, feather: 3, spark: 4, glitter: 5 };
	/** Particle `index` of `p` on half `half` at `s`: out = [source index, dx, dy, dz, size, alpha, turn]. */
	function particle(pt, index, half, s, sources, out) {
		const t = s / LIFE[pt.kind] + (index + 0.5) / pt.count + half * 0.37;
		const slot = Math.floor(t), l = t - slot;
		let h1 = Math.sin(slot * 127.1 + index * 311.7 + half * 74.7 + KIND_NO[pt.kind] * 19.3) * 43758.5453; h1 -= Math.floor(h1);
		let h2 = Math.sin(slot * 269.5 + index * 183.3 + half * 246.1) * 43758.5453; h2 -= Math.floor(h2);
		out[0] = Math.floor(h1 * sources);
		const wobble = Math.sin(l * 9 + h2 * 20), rise = Math.sin(Math.PI * l);
		const set = (dx, dy, dz, size, alpha, turn) => { out[1] = dx; out[2] = dy; out[3] = dz; out[4] = size; out[5] = alpha; out[6] = turn; };
		switch (pt.kind) {
			case "ember": set(wobble * 0.04, -0.38 * l, 0.12 * l, 0.04 * (1 - 0.5 * l), rise, 0); break;
			case "flame": set(0, -0.12 * l, 0.02, 0.1 * (1 - l * 0.6), rise, (h2 - 0.5) * 0.6); break;
			case "snow": set(0.06 * Math.sin(l * 6 + h2 * 9), 0.55 * l, 0.08 * l, 0.03 + 0.015 * h2, rise, 0); break;
			case "feather": set(0.14 * Math.sin(l * 5 + h2 * 9), 0.5 * l, 0.12 * l, 0.09, rise, 0.8 * Math.sin(l * 4 + h2 * 7)); break;
			case "spark": { const a = h2 * TAU; set(Math.cos(a) * 0.28 * l, Math.sin(a) * 0.28 * l, 0.1 * l, 0.035 * (1 - l), 1 - l, a); break; }
			default: set(0, 0, 0.03, 0.05 * rise * rise, rise, l * 2);
		}
		return out;
	}
	const GLINT_CYCLE = 3.2, GLINT_SWEEP = 0.45;
	const glintFront = (s) => -0.15 + 1.3 * ((s % GLINT_CYCLE) / GLINT_CYCLE) / GLINT_SWEEP;
	const glint = (b, s) => { const d = (b - glintFront(s)) / 0.09; return Math.exp(-d * d); };
	const glintCore = (b, s) => { const f = glintFront(s), d = (b - f) / 0.022, e = (b - f + 0.07) / 0.012; return Math.min(1, Math.exp(-d * d) + 0.6 * Math.exp(-e * e)); };

	/** Finds the arms of a half (x y z per vertex, body space): a merge tree over the surface distance from the shoulder. */
	function arms(pos, tris, motion) {
		const count = pos.length / 3;
		const weld = new Map(), node = new Int32Array(count), positions = [];
		for (let v = 0; v < count; v++) {
			const key = Math.round(pos[v * 3] * 1e4) + "," + Math.round(pos[v * 3 + 1] * 1e4) + "," + Math.round(pos[v * 3 + 2] * 1e4);
			let id = weld.get(key);
			if (id === undefined) { id = positions.length; weld.set(key, id); positions.push([pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2]]); }
			node[v] = id;
		}
		const n = positions.length;
		const links = Array.from({ length: n }, () => new Set());
		for (let t = 0; t + 2 < tris.length; t += 3) {
			for (let c = 0; c < 3; c++) {
				const a = node[tris[t + c]], b = node[tris[t + (c + 1) % 3]];
				if (a !== b) { links[a].add(b); links[b].add(a); }
			}
		}
		const len = (q) => Math.hypot(q[0], q[1], q[2]);
		const dist = new Float64Array(n).fill(Infinity);
		// a binary heap of [distance, node]
		const heap = [];
		const push = (e) => { heap.push(e); let k = heap.length - 1; while (k > 0) { const pa = (k - 1) >> 1; if (heap[pa][0] <= e[0]) break; heap[k] = heap[pa]; k = pa; } heap[k] = e; };
		const pop = () => { const top = heap[0], last = heap.pop(); if (heap.length) { let k = 0; const m = heap.length; for (;;) { let c = 2 * k + 1; if (c >= m) break; if (c + 1 < m && heap[c + 1][0] < heap[c][0]) c++; if (heap[c][0] >= last[0]) break; heap[k] = heap[c]; k = c; } heap[k] = last; } return top; };
		const byReach = [...Array(n).keys()].sort((a, b) => len(positions[a]) - len(positions[b]));
		for (const i of byReach.slice(0, 3)) { dist[i] = len(positions[i]); push([dist[i], i]); }
		for (;;) {
			while (heap.length) {
				const [d0, u] = pop();
				if (d0 > dist[u]) continue;
				const pu = positions[u];
				for (const w of links[u]) {
					const pw = positions[w];
					const d = d0 + Math.hypot(pu[0] - pw[0], pu[1] - pw[1], pu[2] - pw[2]);
					if (d < dist[w]) { dist[w] = d; push([d, w]); }
				}
			}
			const loose = byReach.find((i) => dist[i] === Infinity);
			if (loose === undefined) break;
			dist[loose] = len(positions[loose]);
			push([dist[loose], loose]);
		}
		let longest = 0;
		for (let i = 0; i < n; i++) if (dist[i] < Infinity) longest = Math.max(longest, dist[i]);
		if (longest <= 0) return null;
		const order = [...Array(n).keys()].sort((a, b) => dist[b] - dist[a]);
		const parent = Int32Array.from({ length: n }, (_, i) => i);
		const find = (x) => { while (parent[x] !== x) { parent[x] = parent[parent[x]]; x = parent[x]; } return x; };
		const label = new Int32Array(n), birth = new Float64Array(n), death = new Float64Array(n), absorbedBy = new Int32Array(n).fill(-1), swept = new Uint8Array(n);
		for (const u of order) {
			if (dist[u] === Infinity) { label[u] = -1; continue; }
			const roots = [];
			for (const w of links[u]) if (swept[w]) { const r = find(w); if (!roots.includes(r)) roots.push(r); }
			swept[u] = 1;
			if (!roots.length) { birth[u] = dist[u]; label[u] = u; continue; }
			let survivor = roots[0];
			for (const r of roots) if (birth[r] > birth[survivor]) survivor = r;
			for (const r of roots) if (r !== survivor) { death[r] = dist[u]; absorbedBy[r] = survivor; parent[r] = survivor; }
			parent[u] = survivor;
			label[u] = survivor;
		}
		const min = 0.06 * longest;
		const significant = new Uint8Array(n);
		for (let i = 0; i < n; i++) significant[i] = label[i] === i && birth[i] - death[i] > min ? 1 : 0;
		const resolve = (root) => { let x = root; while (!significant[x]) { if (absorbedBy[x] < 0) break; x = absorbedBy[x]; } return significant[x] ? x : -1; };
		const base = new Float64Array(n);
		for (let i = 0; i < n; i++) { const r = find(i); if (absorbedBy[r] < 0) base[r] = base[r] === 0 ? dist[i] : Math.min(base[r], dist[i]); }
		for (let i = 0; i < n; i++) if (label[i] === i && absorbedBy[i] >= 0) base[i] = 0;
		for (let i = 0; i < n; i++) {
			if (!significant[i]) continue;
			base[i] = Math.max(base[i], death[i]);
			if (absorbedBy[i] >= 0) { const into = resolve(absorbedBy[i]); if (into >= 0) base[into] = Math.max(base[into], death[i]); }
		}
		const armOfRoot = new Int32Array(n).fill(-1);
		let armCount = 0;
		for (let i = 0; i < n; i++) if (significant[i]) armOfRoot[i] = armCount++;
		if (armCount < 2) return null;
		const nodeArm = new Int32Array(n).fill(-1), nodeAlong = new Float32Array(n);
		for (let i = 0; i < n; i++) {
			if (label[i] < 0) continue;
			const root = resolve(label[i]);
			if (root < 0 || dist[i] < base[root]) continue;
			nodeArm[i] = armOfRoot[root];
			nodeAlong[i] = Math.min(1, (dist[i] - base[root]) / Math.max(1e-6, birth[root] - base[root]));
		}
		const k = SEGMENTS;
		const joints = new Float32Array(armCount * (k + 1) * 3), weights = new Float32Array(armCount * (k + 1));
		for (let i = 0; i < n; i++) {
			if (nodeArm[i] < 0) continue;
			const at = nodeArm[i] * (k + 1) + Math.round(nodeAlong[i] * k);
			for (let c = 0; c < 3; c++) joints[at * 3 + c] += positions[i][c];
			weights[at]++;
		}
		const swingAxis = new Float32Array(armCount * 3), direction = new Float32Array(armCount * 3), heading = new Float32Array(armCount);
		let sideSum = 0;
		for (const q of positions) sideSum += q[0];
		const side = sideSum < 0 ? -1 : 1;
		for (let a = 0; a < armCount; a++) {
			for (let j = 0; j <= k; j++) { const at = a * (k + 1) + j; if (weights[at] > 0) for (let c = 0; c < 3; c++) joints[at * 3 + c] /= weights[at]; }
			for (let j = 0; j <= k; j++) {
				const at = a * (k + 1) + j;
				if (weights[at] > 0) continue;
				let lo = -1, hi = -1;
				for (let l = j - 1; l >= 0; l--) if (weights[a * (k + 1) + l]) { lo = l; break; }
				for (let h = j + 1; h <= k; h++) if (weights[a * (k + 1) + h]) { hi = h; break; }
				for (let c = 0; c < 3; c++) {
					const value = (x) => joints[(a * (k + 1) + x) * 3 + c];
					const from = lo >= 0 ? value(lo) : hi >= 0 ? value(hi) : 0, to = hi >= 0 ? value(hi) : from;
					joints[at * 3 + c] = from + (to - from) * (lo >= 0 && hi >= 0 ? (j - lo) / (hi - lo) : 0);
				}
			}
			const end = (a * (k + 1) + k) * 3, start = a * (k + 1) * 3;
			const dx = joints[end] - joints[start], dy = joints[end + 1] - joints[start + 1], dz = joints[end + 2] - joints[start + 2];
			const l2 = Math.hypot(dx, dy), l3 = Math.hypot(dx, dy, dz);
			swingAxis[a * 3] = l2 > 1e-6 ? dy / l2 : 1;
			swingAxis[a * 3 + 1] = l2 > 1e-6 ? -dx / l2 : 0;
			if (l3 > 1e-6) { direction[a * 3] = dx / l3; direction[a * 3 + 1] = dy / l3; direction[a * 3 + 2] = dz / l3; }
			heading[a] = Math.atan2(dy, side * dx);
		}
		const rank = new Float32Array(armCount);
		for (let a = 0; a < armCount; a++) {
			let below = 0;
			for (let b = 0; b < armCount; b++) if (heading[b] < heading[a] || heading[b] === heading[a] && b < a) below++;
			rank[a] = armCount > 1 ? below / (armCount - 1) : 0;
		}
		const arm = new Int32Array(count), along = new Float32Array(count);
		for (let v = 0; v < count; v++) { arm[v] = nodeArm[node[v]]; along[v] = nodeAlong[node[v]]; }
		const frequency = new Float32Array(armCount), phase = new Float32Array(armCount), strength = new Float32Array(armCount);
		for (let a = 0; a < armCount; a++) {
			let g = a * 0.6180339887; g -= Math.floor(g);
			frequency[a] = (3 + a % 3) / LOOP;
			phase[a] = g * TAU;
			strength[a] = 0.8 + 0.4 * ((a * 0.3819660113) % 1);
		}
		return { motion, arm, along, arms: armCount, rank, direction, joints, swingAxis, frequency, phase, strength };
	}

	/** Turns v around arm a's in-plane axis by swing, then around z by curl. */
	function turn(v, curl, swing, axes, a) {
		const ax = axes[a * 3], ay = axes[a * 3 + 1], cs = Math.cos(swing), ss = Math.sin(swing);
		const dot = ax * v[0] + ay * v[1];
		const x = v[0] * cs + ay * v[2] * ss + ax * dot * (1 - cs);
		const y = v[1] * cs - ax * v[2] * ss + ay * dot * (1 - cs);
		const z = v[2] * cs + (ax * v[1] - ay * v[0]) * ss;
		const cc = Math.cos(curl), sc = Math.sin(curl);
		v[0] = x * cc - y * sc; v[1] = x * sc + y * cc; v[2] = z;
	}

	/** The bone chains for `time`: per arm and joint the turn so far (curl, swing) and where it went. */
	function chain(rig, amount, time, side) {
		const k = SEGMENTS, kf = k;
		const curl = new Float32Array(rig.arms * (k + 1)), swing = new Float32Array(rig.arms * (k + 1)), moved = new Float32Array(rig.arms * (k + 1) * 3);
		const shared = TAU * (2 / LOOP) * time, tmp = [0, 0, 0];
		for (let a = 0; a < rig.arms; a++) {
			const w = TAU * rig.frequency[a] * time + rig.phase[a];
			const slow = TAU * (0.5 / LOOP) * time + rig.phase[a] * 1.7;
			const s = amount * rig.strength[a], rank = rig.rank[a], at0 = a * (k + 1);
			let stretch = 0, c = 0, sw = 0;
			for (let j = 0; j <= k; j++) {
				if (j > 0) {
					const along = (j - 0.5) / kf;
					let dc = 0, ds = 0;
					switch (rig.motion) {
						case "flicker": { const f = TAU * rig.frequency[a] * 3 * time + rig.phase[a]; dc = s * (1.6 / kf) * (0.2 + along) * Math.sin(f - 4 * along); ds = s * (0.7 / kf) * (0.2 + along) * Math.cos(f - 3 * along + 1); stretch = 0.22 * s * Math.sin(f + 0.7); break; }
						case "flutter": { const f = TAU * rig.frequency[a] * 2 * time + rig.phase[a]; dc = s * (0.9 / kf) * (0.3 + along) * Math.sin(f - 2 * along); ds = s * (0.6 / kf) * (0.3 + along) * Math.sin(f + 1.3 - 2 * along); break; }
						case "fan": { const open = 0.5 - 0.5 * Math.cos(shared - rank * 0.6); if (j === 1) { dc = s * 0.55 * (rank - 0.5) * open; ds = s * 0.06 * open; } break; }
						case "float": if (j === 1) { dc = s * 0.18 * Math.sin(w + 1); ds = s * 0.12 * Math.cos(w + 2); } break;
						case "flex": { const grip = 0.5 + 0.5 * Math.sin(shared - rank * 2); dc = s * (2.4 / kf) * along * grip; ds = s * (0.3 / kf) * Math.sin(w - along); break; }
						case "wave": dc = s * (1 / kf) * (0.3 + along) * Math.sin(w - 3 * along); ds = s * (1.8 / kf) * (0.3 + along) * Math.sin(w - 3.5 * along + 1); break;
						default: dc = s * (2.2 / kf) * (0.3 + along) * Math.sin(w - 2.8 * along) + s * (0.8 / kf) * Math.sin(slow); ds = s * (1.4 / kf) * (0.3 + along) * Math.sin(w + 1.9 - 2.2 * along);
					}
					const pc = c, ps = sw;
					c += side * dc;
					sw += ds;
					const prev = (at0 + j - 1) * 3, here = (at0 + j) * 3;
					tmp[0] = rig.joints[here] - rig.joints[prev]; tmp[1] = rig.joints[here + 1] - rig.joints[prev + 1]; tmp[2] = rig.joints[here + 2] - rig.joints[prev + 2];
					turn(tmp, (pc + c) / 2, (ps + sw) / 2, rig.swingAxis, a);
					const grow = 1 + stretch * along;
					for (let r = 0; r < 3; r++) moved[here + r] = moved[prev + r] + tmp[r] * grow;
				} else for (let r = 0; r < 3; r++) moved[at0 * 3 + r] = rig.joints[at0 * 3 + r];
				curl[at0 + j] = c;
				swing[at0 + j] = sw;
			}
			if (rig.motion === "float") {
				const off = s * 0.18 * (0.5 + 0.5 * Math.sin(w));
				for (let j = 0; j <= k; j++) for (let r = 0; r < 3; r++) moved[(at0 + j) * 3 + r] += rig.direction[a * 3 + r] * off;
			}
		}
		return { curl, swing, moved };
	}

	/** Bends every arm: src positions / normals (3 floats per vertex) posed into dst. */
	function pose(rig, amount, time, srcP, srcN, dstP, dstN, side) {
		const k = SEGMENTS, { curl, swing, moved } = chain(rig, amount, time, side), tmp = [0, 0, 0];
		const J = rig.joints;
		for (let v = 0, n = srcP.length / 3; v < n; v++) {
			const i = v * 3, a = rig.arm[v];
			if (a < 0) { dstP[i] = srcP[i]; dstP[i + 1] = srcP[i + 1]; dstP[i + 2] = srcP[i + 2]; dstN[i] = srcN[i]; dstN[i + 1] = srcN[i + 1]; dstN[i + 2] = srcN[i + 2]; continue; }
			const t = rig.along[v] * k, j = Math.min(k - 1, Math.trunc(t)), f = t - j, at = a * (k + 1) + j, b = at * 3;
			const cx = J[b] + (J[b + 3] - J[b]) * f, cy = J[b + 1] + (J[b + 4] - J[b + 1]) * f, cz = J[b + 2] + (J[b + 5] - J[b + 2]) * f;
			const mx = moved[b] + (moved[b + 3] - moved[b]) * f, my = moved[b + 1] + (moved[b + 4] - moved[b + 1]) * f, mz = moved[b + 2] + (moved[b + 5] - moved[b + 2]) * f;
			const c = curl[at] + (curl[at + 1] - curl[at]) * f, s = swing[at] + (swing[at + 1] - swing[at]) * f;
			tmp[0] = srcP[i] - cx; tmp[1] = srcP[i + 1] - cy; tmp[2] = srcP[i + 2] - cz;
			turn(tmp, c, s, rig.swingAxis, a);
			dstP[i] = mx + tmp[0]; dstP[i + 1] = my + tmp[1]; dstP[i + 2] = mz + tmp[2];
			tmp[0] = srcN[i]; tmp[1] = srcN[i + 1]; tmp[2] = srcN[i + 2];
			turn(tmp, c, s, rig.swingAxis, a);
			dstN[i] = tmp[0]; dstN[i + 1] = tmp[1]; dstN[i + 2] = tmp[2];
		}
	}

	/** One gear: a toothed rim, spokes and a raised hub, mirrored for side -1. Returns positions, normals, uvs (flat shaded). */
	function gearMesh(gear, rig, side, scale) {
		const r = gear.radius * scale, t = 0.018 * scale, n = gear.teeth, root = r * 0.8, inner = r * 0.6, step = Math.PI / n;
		const P = [], N = [], U = [];
		const tri = (p, nx, ny, nz, uv) => {
			const ux = p[3] - p[0], uy = p[4] - p[1], uz = p[5] - p[2], vx = p[6] - p[0], vy = p[7] - p[1], vz = p[8] - p[2];
			const dot = (uy * vz - uz * vy) * nx + (uz * vx - ux * vz) * ny + (ux * vy - uy * vx) * nz;
			let order = dot >= 0 ? [0, 1, 2] : [0, 2, 1];
			if (side < 0) order = [order[0], order[2], order[1]];
			for (const kk of order) { P.push(p[kk * 3] * side, p[kk * 3 + 1], p[kk * 3 + 2]); N.push(nx * side, ny, nz); U.push(uv[0], uv[1]); }
		};
		const prism = (poly, z0, z1, hub) => {
			const m = poly.length / 2;
			let mx = 0, my = 0;
			for (let i = 0; i < m; i++) { mx += poly[i * 2] / m; my += poly[i * 2 + 1] / m; }
			const face = hub ? rig.hubUv : rig.faceUv, edge = hub ? rig.hubUv : rig.edgeUv;
			for (let i = 1; i < m - 1; i++) {
				tri([poly[0], poly[1], z1, poly[i * 2], poly[i * 2 + 1], z1, poly[i * 2 + 2], poly[i * 2 + 3], z1], 0, 0, 1, face);
				tri([poly[0], poly[1], z0, poly[i * 2], poly[i * 2 + 1], z0, poly[i * 2 + 2], poly[i * 2 + 3], z0], 0, 0, -1, face);
			}
			for (let i = 0; i < m; i++) {
				const j = (i + 1) % m, ax = poly[i * 2], ay = poly[i * 2 + 1], bx = poly[j * 2], by = poly[j * 2 + 1];
				let nx = by - ay, ny = ax - bx;
				if (nx * ((ax + bx) / 2 - mx) + ny * ((ay + by) / 2 - my) < 0) { nx = -nx; ny = -ny; }
				const l = Math.hypot(nx, ny);
				if (l < 1e-7) continue;
				nx /= l; ny /= l;
				tri([ax, ay, z0, bx, by, z0, bx, by, z1], nx, ny, 0, edge);
				tri([ax, ay, z0, bx, by, z1, ax, ay, z1], nx, ny, 0, edge);
			}
		};
		const polar = (radius, angle) => [radius * Math.cos(angle), radius * Math.sin(angle)];
		for (let k = 0; k < 2 * n; k++) prism([...polar(inner, k * step), ...polar(root, k * step), ...polar(root, (k + 1) * step), ...polar(inner, (k + 1) * step)], -t / 2, t / 2, false);
		for (let i = 0; i < n; i++) {
			const c = TAU * i / n;
			prism([...polar(root * 0.97, c - step * 0.55), ...polar(r, c - step * 0.3), ...polar(r, c + step * 0.3), ...polar(root * 0.97, c + step * 0.55)], -t / 2, t / 2, false);
		}
		const hub = r * 0.28, w = r * 0.07;
		for (let i = 0; i < 4; i++) {
			const c = Math.PI / 2 * i + Math.PI / 4, cx = Math.cos(c), cy = Math.sin(c), px = -cy * w, py = cx * w, h0 = hub * 0.8, h1 = inner * 1.03;
			prism([cx * h0 - px, cy * h0 - py, cx * h1 - px, cy * h1 - py, cx * h1 + px, cy * h1 + py, cx * h0 + px, cy * h0 + py], -t * 0.4, t * 0.4, false);
		}
		const ring = [];
		for (let i = 0; i < 10; i++) ring.push(...polar(hub, TAU * i / 10));
		prism(ring, -t * 0.7, t * 1.2, true);
		return { pos: new Float32Array(P), nrm: new Float32Array(N), uv: new Float32Array(U) };
	}

	return { LOOP, effect: (id) => EFFECTS[id] || null, shine: (id) => SHINE[id] ?? null, rig: (id) => RIGS[id] || null, mask, glowKey, glowColor, billow,
		particle, band, glint, glintCore, arms, pose, gearMesh };
})();

/** The particles' pictures, drawn once (white, tinted by the sprite): a soft dot, a flame, a feather, a four-point sparkle. */
const particleSprites = {};
function particleSprite(kind) {
	const shape = kind === "ember" || kind === "snow" ? "dot" : kind === "spark" || kind === "glitter" ? "star" : kind;
	if (particleSprites[shape]) return particleSprites[shape];
	const c = document.createElement("canvas");
	c.width = c.height = 64;
	const g = c.getContext("2d");
	g.translate(32, 32);
	if (shape === "dot") {
		const r = g.createRadialGradient(0, 0, 0, 0, 0, 30);
		r.addColorStop(0, "rgba(255,255,255,1)"); r.addColorStop(0.35, "rgba(255,255,255,.7)"); r.addColorStop(1, "rgba(255,255,255,0)");
		g.fillStyle = r; g.fillRect(-32, -32, 64, 64);
	} else if (shape === "star") {
		const r = g.createRadialGradient(0, 0, 0, 0, 0, 30);
		r.addColorStop(0, "rgba(255,255,255,1)"); r.addColorStop(1, "rgba(255,255,255,0)");
		g.fillStyle = r;
		g.beginPath();
		for (let i = 0; i < 8; i++) { const a = i * Math.PI / 4, l = i % 2 ? 6 : 30; g.lineTo(Math.cos(a) * l, Math.sin(a) * l); }
		g.closePath(); g.fill();
	} else if (shape === "flame") {
		const r = g.createRadialGradient(0, 8, 0, 0, 4, 28);
		r.addColorStop(0, "rgba(255,255,255,1)"); r.addColorStop(0.5, "rgba(255,255,255,.6)"); r.addColorStop(1, "rgba(255,255,255,0)");
		g.fillStyle = r;
		g.beginPath(); g.moveTo(0, -30); g.bezierCurveTo(18, -6, 20, 14, 0, 28); g.bezierCurveTo(-20, 14, -18, -6, 0, -30); g.fill();
	} else {
		g.fillStyle = "#fff";
		g.beginPath(); g.ellipse(0, 0, 9, 28, 0.5, 0, Math.PI * 2); g.fill();
		g.strokeStyle = "rgba(0,0,0,.35)"; g.lineWidth = 2;
		g.beginPath(); g.moveTo(-14, 24); g.lineTo(13, -24); g.stroke();
	}
	const t = new THREE.CanvasTexture(c);
	t.colorSpace = THREE.SRGBColorSpace;
	return (particleSprites[shape] = t);
}

/**
 * "Living" wing pairs (the game's LivingWings): energy waves run out through the blades while the chrome crown at the root
 * keeps the pair's texture with a glint passing over it. The data is the game's own (tools/cosmetics/living_wings.py:
 * <id>_living.bin "VLW5" - per half and vertex how far along its blade, its gloss row and its glint phase, per triangle
 * crown or blade), next to this file in wings-living/. Null when the pair isn't living or anything doesn't fit the mesh -
 * then it simply stays still (also on dev.velo-client.com, which has no wings-living/).
 */
const LIVING_WINGS = new Set(["hellblade", "voidcleaver", "emerald_reaper", "eclipse", "frostblade"]);
async function loadLivingWings(itemId, halves) {
	const id = String(itemId || "").replace(/^wings_/, "");
	if (!LIVING_WINGS.has(id)) return null;
	try {
		const base = new URL("wings-living/" + id, import.meta.url).href;
		const [buf, energyImg, crownImg] = await Promise.all([
			fetch(base + "_living.bin").then((r) => (r.ok ? r.arrayBuffer() : Promise.reject(new Error("HTTP " + r.status)))),
			loadImage(base + "_energy.webp"), loadImage(base + "_crown.webp")]);
		const dv = new DataView(buf);
		if (dv.getInt32(0) !== 0x564c5735 || dv.getInt32(4) !== halves.length) return null;
		let o = 8;
		const floats = (n) => { const a = new Float32Array(n); for (let i = 0; i < n; i++) { a[i] = dv.getFloat32(o); o += 4; } return a; };
		const out = [];
		for (let h = 0; h < halves.length; h++) {
			const vertices = dv.getInt32(o), triangles = dv.getInt32(o + 4); o += 8;
			const hf = halves[h];
			if (vertices !== hf.pos.length / 3 || triangles * 3 !== hf.idx.length) return null; // made for another mesh
			const along = floats(vertices), row = floats(vertices), glint = floats(vertices);
			const crown = [], blade = [];
			for (let t = 0; t < triangles; t++) {
				const list = dv.getUint8(o++) ? crown : blade;
				list.push(hf.idx[t * 3], hf.idx[t * 3 + 1], hf.idx[t * 3 + 2]);
			}
			const uv = new Float32Array(vertices * 2);
			for (let v = 0; v < vertices; v++) uv[v * 2 + 1] = row[v];
			out.push({ along, glint, crownIdx: new Uint32Array(crown), bladeIdx: new Uint32Array(blade),
				bladeUv: new THREE.BufferAttribute(uv, 2).setUsage(THREE.DynamicDrawUsage),
				glintColor: new THREE.BufferAttribute(new Float32Array(vertices * 3).fill(1), 3).setUsage(THREE.DynamicDrawUsage) });
		}
		const texture = (img, repeat) => {
			const t = new THREE.Texture(img);
			t.flipY = false;
			t.colorSpace = THREE.SRGBColorSpace;
			if (repeat) t.wrapS = THREE.RepeatWrapping; // the energy strip holds 3 identical tiles: whole-tile shifts look the same
			t.anisotropy = 4;
			t.needsUpdate = true;
			return t;
		};
		const TILES = 3;
		return {
			halves: out,
			crownMat: new THREE.MeshLambertMaterial({ map: texture(crownImg), vertexColors: true, side: THREE.DoubleSide }),
			bladeMat: new THREE.MeshLambertMaterial({ map: texture(energyImg, true), side: THREE.DoubleSide }),
			tick(seconds) {
				// where the waves are (in tiles): always forward, faster and slower in surges - the game's phase()
				let phase = 1.6 * seconds + 0.35 * Math.sin(1.1 * seconds) + 0.12 * Math.sin(2.3 * seconds);
				phase -= Math.floor(phase);
				for (const L of out) {
					const uv = L.bladeUv.array, col = L.glintColor.array;
					for (let v = 0; v < L.along.length; v++) {
						uv[v * 2] = (phase - L.along[v]) / TILES;
						let s = L.glint[v] - seconds * 0.35;
						s = s - Math.floor(s) - 0.5;
						const shine = 0.85 + 0.15 * Math.exp(-s * s * 60);
						col[v * 3] = col[v * 3 + 1] = col[v * 3 + 2] = shine;
					}
					L.bladeUv.needsUpdate = true;
					L.glintColor.needsUpdate = true;
				}
			},
		};
	} catch (e) {
		return null;
	}
}

/** Frames of an animated GIF as canvases + delays (ImageDecoder where the browser has it; else the first frame). */
async function gifFrames(url) {
	if ("ImageDecoder" in window) {
		try {
			const res = await fetch(url);
			// Whole file first: with a stream the track's frame count only covers what has arrived so far, so the loop
			// used to cut off early and jump back.
			const decoder = new ImageDecoder({ data: await res.arrayBuffer(), type: "image/gif" });
			await decoder.tracks.ready;
			if (decoder.completed) await decoder.completed;
			const count = decoder.tracks.selectedTrack.frameCount;
			const frames = [];
			for (let i = 0; i < Math.min(count, 120); i++) {
				const { image } = await decoder.decode({ frameIndex: i });
				// The HD art is 2048 wide: uploading (and mipmapping) that every frame made the cloak hitch. 512 is more
				// than the cloak ever covers on screen.
				const k = Math.min(1, 512 / image.displayWidth);
				const c = document.createElement("canvas");
				c.width = Math.round(image.displayWidth * k); c.height = Math.round(image.displayHeight * k);
				const g = c.getContext("2d");
				g.imageSmoothingQuality = "high";
				g.drawImage(image, 0, 0, c.width, c.height);
				frames.push({ canvas: c, delay: Math.max(20, (image.duration || 100000) / 1000) });
				image.close();
			}
			if (frames.length) return frames;
		} catch (e) { /* falls back below */ }
	}
	const img = await loadImage(url);
	const c = document.createElement("canvas");
	c.width = img.naturalWidth; c.height = img.naturalHeight;
	c.getContext("2d").drawImage(img, 0, 0);
	return [{ canvas: c, delay: 1e9 }];
}

/**
 * Mounts a viewer in {@code container}. options: skin (url), slim, item (a cosmetic catalog item or null),
 * fileUrl(hash), auraUrl(id). Returns {setItem(item), setSkin(url, slim), restartEmote(), dispose()}.
 */
async function player3d(container, options) {
	const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
	renderer.setPixelRatio(Math.min(2, devicePixelRatio || 1));
	renderer.outputColorSpace = THREE.SRGBColorSpace;
	const canvas = renderer.domElement;
	canvas.className = "skin3d";
	canvas.setAttribute("role", "img");
	canvas.setAttribute("aria-label", "Your skin in 3D");
	// Aura: the particles behind the player go under the canvas (the real body covers them), the rest over it.
	const auraBack = document.createElement("img");
	auraBack.className = "skin3d-aura back";
	auraBack.alt = "";
	auraBack.hidden = true;
	const aura = document.createElement("img");
	aura.className = "skin3d-aura";
	aura.alt = "";
	aura.hidden = true;
	container.append(auraBack, canvas, aura);

	const scene = new THREE.Scene();
	const camera = new THREE.PerspectiveCamera(30, 1, 1, 400);
	camera.position.set(0, 19, 96);
	camera.lookAt(0, 15.5, 0);
	scene.add(new THREE.AmbientLight(0xffffff, 1.6));
	const sun = new THREE.DirectionalLight(0xffffff, 1.5);
	sun.position.set(-30, 50, 60);
	scene.add(sun);
	const rim = new THREE.DirectionalLight(0xff5560, 0.7);
	rim.position.set(40, 20, -50);
	scene.add(rim);

	const root = new THREE.Group();
	scene.add(root);
	let player = null, limbs = {}, worn = null, wornTick = null, emote = null;
	/** Extra pieces worn at once (setItems - the owner panel's NPC designer, like the Locker). */
	let extras = [];

	async function buildPlayer(skinUrl, slim) {
		const img = await loadImage(skinUrl);
		const size = img.naturalWidth;
		const legacy = img.naturalHeight * 2 === size;
		const can = document.createElement("canvas");
		can.width = size; can.height = img.naturalHeight;
		const ctx = can.getContext("2d", { willReadFrequently: true });
		ctx.drawImage(img, 0, 0);
		const pixels = ctx.getImageData(0, 0, can.width, can.height).data;
		const tex = pixelTexture(can);
		const texH = legacy ? 32 : 64;
		const mat = new THREE.MeshLambertMaterial({ map: tex, transparent: true, alphaTest: 0.5 });
		const aw = slim ? 3 : 4;
		const group = new THREE.Group();
		const voxels = [];
		const part = (name, w, h, d, u, v, ou, ov, pivot, offset) => {
			const pivotGroup = new THREE.Group();
			pivotGroup.position.set(...pivot);
			const geo = new THREE.BoxGeometry(w, h, d);
			mapBox(geo, skinRects(u, v, w, h, d), 64, texH);
			const mesh = new THREE.Mesh(geo, mat);
			mesh.position.set(...offset);
			pivotGroup.add(mesh);
			if (ou !== null && !legacy) {
				const list = [];
				overlayVoxels(pixels, size, ou, ov, w, h, d, list);
				list.forEach(([p, c]) => voxels.push({ group: pivotGroup, offset, p, c }));
			} else if (ou !== null && name === "head") {
				const list = [];
				overlayVoxels(pixels, size, ou, ov, w, h, d, list);
				list.forEach(([p, c]) => voxels.push({ group: pivotGroup, offset, p, c }));
			}
			group.add(pivotGroup);
			return pivotGroup;
		};
		limbs = {
			head: part("head", 8, 8, 8, 0, 0, 32, 0, [0, 24, 0], [0, 4, 0]),
			body: part("body", 8, 12, 4, 16, 16, 16, 32, [0, 18, 0], [0, 0, 0]),
			rArm: part("arm", aw, 12, 4, 40, 16, 40, 32, [-(4 + aw / 2), 22, 0], [0, -4, 0]),
			lArm: part("arm", aw, 12, 4, legacy ? 40 : 32, legacy ? 16 : 48, 48, 48, [4 + aw / 2, 22, 0], [0, -4, 0]),
			rLeg: part("leg", 4, 12, 4, 0, 16, 0, 32, [-2, 12, 0], [0, -6, 0]),
			lLeg: part("leg", 4, 12, 4, legacy ? 0 : 16, legacy ? 16 : 48, 0, 48, [2, 12, 0], [0, -6, 0]),
		};
		// For emotes: how far each group's origin sits from Minecraft's joint for that part (in the part's own frame).
		limbs.offsets = [[0, 0, 0], [0, -6, 0], [1 - aw / 2, 0, 0], [aw / 2 - 1, 0, 0], [-0.1, 0, 0], [0.1, 0, 0]];
		for (const k of ["head", "body", "rArm", "lArm", "rLeg", "lLeg"]) limbs[k].userData.rest = limbs[k].position.clone();
		// All voxels of one limb in one instanced mesh.
		const byGroup = new Map();
		voxels.forEach((vx) => { if (!byGroup.has(vx.group)) byGroup.set(vx.group, []); byGroup.get(vx.group).push(vx); });
		const cube = new THREE.BoxGeometry(1, 1, 1);
		const vmat = new THREE.MeshLambertMaterial();
		const m4 = new THREE.Matrix4(), q = new THREE.Quaternion(), color = new THREE.Color();
		for (const [g, list] of byGroup) {
			const inst = new THREE.InstancedMesh(cube, vmat, list.length);
			list.forEach((vx, i) => {
				const [x, y, z, sx, sy, sz] = vx.p;
				m4.compose(new THREE.Vector3(x + vx.offset[0], y + vx.offset[1], z + vx.offset[2]), q, new THREE.Vector3(sx, sy, sz));
				inst.setMatrixAt(i, m4);
				inst.setColorAt(i, color.setRGB(vx.c[0] / 255, vx.c[1] / 255, vx.c[2] / 255, THREE.SRGBColorSpace));
			});
			g.add(inst);
		}
		return group;
	}

	async function buildCape(item) {
		const frames = await gifFrames(options.fileUrl(item.files.gif));
		const first = frames[0].canvas;
		const tex = pixelTexture(first);
		if (first.width >= 512) {
			// HD art (16 texels per cape pixel) is painted, not pixel art: filter it smoothly and mipmap it, so it
			// neither turns blocky up close nor shimmers small.
			tex.magFilter = THREE.LinearFilter;
			tex.minFilter = THREE.LinearMipmapLinearFilter;
			tex.generateMipmaps = true;
			tex.anisotropy = 8;
		}
		const tw = 64, th = 64 * first.height / first.width;
		const geo = new THREE.BoxGeometry(10, 16, 1);
		// Outside of the cape (template 1,1-11,17) faces away from the body (-z).
		mapBox(geo, [[11, 1, 12, 17], [0, 1, 1, 17], [1, 0, 11, 1], [11, 0, 21, 1], [12, 1, 22, 17], [1, 1, 11, 17]], tw, th);
		const mesh = new THREE.Mesh(geo, new THREE.MeshLambertMaterial({ map: tex, transparent: true, alphaTest: 0.3 }));
		mesh.position.set(0, -8, -0.5);
		const hinge = new THREE.Group();
		hinge.position.set(0, 24, -2.2);
		hinge.add(mesh);
		// The frame comes from the clock (not "next frame when due"), so a slow render frame never stretches the loop.
		const starts = [], total = frames.reduce((sum, f) => (starts.push(sum), sum + f.delay), 0);
		let index = 0;
		const tick = (t) => {
			hinge.rotation.x = 0.16 + Math.sin(t / 900) * 0.06 + Math.sin(t / 370) * 0.015;
			if (frames.length > 1) {
				const at = t % total;
				let i = frames.length - 1;
				while (i > 0 && starts[i] > at) i--;
				if (i !== index) {
					index = i;
					tex.image = frames[i].canvas;
					tex.needsUpdate = true;
				}
			}
		};
		return { object: hinge, tick };
	}

	async function buildWings(item) {
		const [buf, img] = await Promise.all([
			fetch(options.fileUrl(item.files.mesh)).then((r) => r.arrayBuffer()),
			loadImage(options.fileUrl(item.files.texture)),
		]);
		const halves = parseVmesh(buf);
		const frames = await loadWingFrames(buf);
		if (frames) for (const hf of halves) for (let i = 1; i < hf.uv.length; i += 2) hf.uv[i] *= 2;
		const living = await loadLivingWings(item.id, halves);
		const id = String(item.id || "").replace(/^wings_/, "");
		// what the pair does on top of its beat (the game's WingRigs); living pairs only run their energy
		const effect = living ? null : WR.effect(id);
		const motion = living ? null : item.style === "tentacle" ? "writhe" : effect ? effect.motion : null;
		const shineColor = living ? null : WR.shine(id);
		const rig = living ? null : WR.rig(id);
		const tex = new THREE.Texture(img);
		tex.flipY = false;
		tex.colorSpace = THREE.SRGBColorSpace;
		tex.needsUpdate = true;
		// neon pairs glow at full brightness; polished ones get a tight highlight that slides over the feathers
		const mat = item.glow ? new THREE.MeshBasicMaterial({ map: tex, side: THREE.DoubleSide, transparent: true, alphaTest: 0.4 })
			: shineColor !== null ? new THREE.MeshPhongMaterial({ map: tex, side: THREE.DoubleSide, transparent: true, alphaTest: 0.4, specular: shineColor, shininess: 22 })
				: new THREE.MeshLambertMaterial({ map: tex, side: THREE.DoubleSide, transparent: true, alphaTest: 0.4 });
		if (WING_TINTS[id] !== undefined) mat.color.setHex(WING_TINTS[id]);
		// what glows in the current frame, unlit and untinted over the same faces
		const frameGlow = frames ? new THREE.MeshBasicMaterial({ map: frames.pictures[0].glow, transparent: true, depthWrite: false, side: THREE.DoubleSide,
			polygonOffset: true, polygonOffsetFactor: -1, polygonOffsetUnits: -4 }) : null;
		if (frames) mat.map = frames.pictures[0].body;
		const span = Math.max(...halves.map((hf) => hf.span));
		const scale = (13 * (item.scale || 1)) / span;
		const typeScale = item.scale || 1;
		const back = new THREE.Group();
		back.position.set(0, 21 + (item.offsetY || 0) * 16, -2.6);
		// the texture's pixels, for picking the parts that glow
		let pixels = null;
		if (effect && effect.glow) {
			const c = document.createElement("canvas");
			c.width = img.naturalWidth || img.width; c.height = img.naturalHeight || img.height;
			const g = c.getContext("2d", { willReadFrequently: true });
			g.drawImage(img, 0, 0);
			try { pixels = { w: c.width, h: c.height, data: g.getImageData(0, 0, c.width, c.height).data }; } catch (e) { pixels = null; }
		}
		const GLOW_W = 256, GLOW_H = 16, SHINE_W = 256;
		const glowTex = pixels ? new THREE.DataTexture(new Uint8Array(GLOW_W * GLOW_H * 4), GLOW_W, GLOW_H) : null;
		const shineTex = shineColor !== null ? new THREE.DataTexture(new Uint8Array(SHINE_W * 4), SHINE_W, 1) : null;
		for (const t of [glowTex, shineTex]) {
			if (!t) continue;
			t.magFilter = t.minFilter = THREE.LinearFilter;
			t.colorSpace = THREE.SRGBColorSpace;
			t.needsUpdate = true;
		}
		const overlay = (map) => new THREE.MeshBasicMaterial({ map, transparent: true, blending: THREE.AdditiveBlending, depthWrite: false, side: THREE.DoubleSide,
			polygonOffset: true, polygonOffsetFactor: -1, polygonOffsetUnits: -4 });
		const glowMat = glowTex ? overlay(glowTex) : null, shineMat = shineTex ? overlay(shineTex) : null;
		const few = matchMedia("(pointer: coarse)").matches; // phones: half the particles
		const sprites = [];
		const gears = [];
		const posed = [];
		const pivots = halves.map((hf, h) => {
			const pivot = new THREE.Group();
			pivot.position.x = hf.side * 0.6;
			pivot.userData.side = hf.side;
			back.add(pivot);
			if (living) {
				// A living pair, like the game: the crown keeps the pair's own texture with a glint passing over it, the
				// blades show the energy texture with their coordinates moved every frame.
				const L = living.halves[h];
				const pos = new THREE.BufferAttribute(hf.pos, 3), nrm = new THREE.BufferAttribute(hf.nrm, 3);
				const part = (uv, idx, material, color) => {
					const geo = new THREE.BufferGeometry();
					geo.setAttribute("position", pos);
					geo.setAttribute("normal", nrm);
					geo.setAttribute("uv", uv);
					if (color) geo.setAttribute("color", color);
					geo.setIndex(new THREE.BufferAttribute(idx, 1));
					const mesh = new THREE.Mesh(geo, material);
					mesh.scale.setScalar(scale);
					pivot.add(mesh);
				};
				part(new THREE.BufferAttribute(hf.uv, 2), L.crownIdx, living.crownMat, L.glintColor);
				part(L.bladeUv, L.bladeIdx, living.bladeMat);
				return pivot;
			}
			// The game's body space (blocks, y down, +z backwards); the group turns it back into the viewer's pixels.
			const body = new THREE.Group();
			body.scale.set(scale / typeScale, -scale / typeScale, -scale / typeScale);
			pivot.add(body);
			const n = hf.pos.length / 3;
			const restP = new Float32Array(n * 3), restN = new Float32Array(n * 3), weight = new Float32Array(n);
			let far = 1e-4;
			for (let v = 0; v < n; v++) {
				restP[v * 3] = hf.pos[v * 3] * typeScale; restP[v * 3 + 1] = -hf.pos[v * 3 + 1] * typeScale; restP[v * 3 + 2] = -hf.pos[v * 3 + 2] * typeScale;
				restN[v * 3] = hf.nrm[v * 3]; restN[v * 3 + 1] = -hf.nrm[v * 3 + 1]; restN[v * 3 + 2] = -hf.nrm[v * 3 + 2];
				weight[v] = Math.min(1, Math.abs(hf.pos[v * 3]) / hf.span);
				far = Math.max(far, Math.hypot(restP[v * 3], restP[v * 3 + 1], restP[v * 3 + 2]));
			}
			const side = restP.reduce((s, x, i) => (i % 3 === 0 ? s + x : s), 0) < 0 ? -1 : 1;
			const arms = motion ? WR.arms(restP, hf.idx, motion) : null;
			const posAttr = new THREE.BufferAttribute(arms ? restP.slice() : restP, 3), nrmAttr = new THREE.BufferAttribute(arms ? restN.slice() : restN, 3);
			if (arms) { posAttr.setUsage(THREE.DynamicDrawUsage); nrmAttr.setUsage(THREE.DynamicDrawUsage); }
			const geometry = (uv) => {
				const geo = new THREE.BufferGeometry();
				geo.setAttribute("position", posAttr);
				geo.setAttribute("normal", nrmAttr);
				geo.setAttribute("uv", uv);
				geo.setIndex(new THREE.BufferAttribute(hf.idx, 1));
				return geo;
			};
			const add = (geo, material) => { const m = new THREE.Mesh(geo, material); m.frustumCulled = !arms; body.add(m); return m; };
			add(geometry(new THREE.BufferAttribute(hf.uv, 2)), mat);
			if (frameGlow) add(geometry(new THREE.BufferAttribute(hf.uv, 2)), frameGlow).renderOrder = 1;
			let glowMask = null;
			if (glowMat) {
				// per vertex: u = its glow key, v = how much it glows - the strip redrawn every frame does the rest
				const guv = new Float32Array(n * 2);
				glowMask = new Float32Array(n);
				for (let v = 0; v < n; v++) {
					const x = Math.min(pixels.w - 1, Math.max(0, Math.floor(hf.uv[v * 2] * pixels.w)));
					const y = Math.min(pixels.h - 1, Math.max(0, Math.floor(hf.uv[v * 2 + 1] * pixels.h)));
					const o = (y * pixels.w + x) * 4;
					const m = pixels.data[o + 3] > 0 ? WR.mask(effect.glow, pixels.data[o], pixels.data[o + 1], pixels.data[o + 2]) : 0;
					const key = WR.glowKey(effect.glow.pattern, restP[v * 3], restP[v * 3 + 1], restP[v * 3 + 2], side, Math.hypot(restP[v * 3], restP[v * 3 + 1], restP[v * 3 + 2]) / far);
					glowMask[v] = m;
					guv[v * 2] = (key * (GLOW_W - 1) + 0.5) / GLOW_W;
					guv[v * 2 + 1] = (m * (GLOW_H - 1) + 0.5) / GLOW_H;
				}
				add(geometry(new THREE.BufferAttribute(guv, 2)), glowMat);
			}
			if (shineMat) {
				const suv = new Float32Array(n * 2);
				for (let v = 0; v < n; v++) { suv[v * 2] = (WR.band(restP[v * 3], restP[v * 3 + 1], side) * (SHINE_W - 1) + 0.5) / SHINE_W; suv[v * 2 + 1] = 0.5; }
				add(geometry(new THREE.BufferAttribute(suv, 2)), shineMat);
			}
			if (arms) posed.push({ arms, restP, restN, posAttr, nrmAttr, weight, side });
			if (effect && effect.particles.length) {
				// where particles start: the glowing parts, the tips or anywhere (all of it when that's too few)
				let sources = [];
				for (let v = 0; v < n; v++) {
					const ok = effect.source === "glow" ? glowMask !== null && glowMask[v] > 0.5 : effect.source === "tips" ? Math.hypot(restP[v * 3], restP[v * 3 + 1], restP[v * 3 + 2]) / far > 0.6 : true;
					if (ok) sources.push(v);
				}
				if (sources.length < 8) sources = [...Array(n).keys()];
				for (const kind of effect.particles) {
					const map = particleSprite(kind.kind);
					for (let k = 0; k < (few ? Math.ceil(kind.count / 2) : kind.count); k++) {
						const sm = new THREE.SpriteMaterial({ map, color: kind.color, transparent: true, depthWrite: false,
							blending: kind.kind === "feather" ? THREE.NormalBlending : THREE.AdditiveBlending });
						const sp = new THREE.Sprite(sm);
						sp.visible = false;
						body.add(sp);
						sprites.push({ sp, kind: few ? { ...kind, count: Math.ceil(kind.count / 2) } : kind, index: k, half: h, sources, posAttr });
					}
				}
			}
			if (rig) {
				for (const gear of rig.gears) {
					const g = WR.gearMesh(gear, rig, hf.side, typeScale);
					const geo = new THREE.BufferGeometry();
					geo.setAttribute("position", new THREE.BufferAttribute(g.pos, 3));
					geo.setAttribute("normal", new THREE.BufferAttribute(g.nrm, 3));
					geo.setAttribute("uv", new THREE.BufferAttribute(g.uv, 2));
					const turn = new THREE.Group();
					turn.position.set(hf.side * gear.x * typeScale, -gear.y * typeScale, -gear.z * typeScale);
					turn.add(new THREE.Mesh(geo, mat));
					body.add(turn);
					gears.push({ turn, ratio: gear.ratio, side: hf.side });
				}
			}
			return pivot;
		});
		const rgba = [0, 0, 0, 0], out = new Float32Array(7);
		let last = -1;
		const tick = (t) => {
			// Like the game: the beat opens and closes the pair (turn about the shoulder, tips backwards - the other way
			// round swung them through the player) and lifts the tips on the way out, so it reads from behind too.
			const ph = t / 420;
			const sweep = 0.3 + Math.sin(ph) * 0.38;
			const lift = 0.06 + Math.cos(ph) * 0.2;
			pivots.forEach((p) => { p.rotation.set(0, p.userData.side * sweep, p.userData.side * lift, "YZX"); });
			const seconds = t / 1000;
			if (living) living.tick(seconds);
			if (seconds === last) return;
			last = seconds;
			if (frames) {
				const now = frames.pictures[Math.floor(seconds * 1000 / frames.millis) % frames.pictures.length];
				mat.map = now.body;
				frameGlow.map = now.glow;
			}
			// arms: bent one by one along their chains, membranes billowing (the game's 0.45 writhe at the idle pace)
			const writhe = (seconds * 0.55) % WR.LOOP;
			for (const P of posed) {
				WR.pose(P.arms, 0.45, writhe, P.restP, P.restN, P.posAttr.array, P.nrmAttr.array, P.side);
				if (effect && effect.billow > 0) for (let v = 0; v < P.weight.length; v++) P.posAttr.array[v * 3 + 2] += WR.billow(effect.billow, 0.45, P.weight[v], writhe);
				P.posAttr.needsUpdate = true;
				P.nrmAttr.needsUpdate = true;
			}
			if (glowTex) {
				const d = glowTex.image.data;
				for (let y = 0; y < GLOW_H; y++) {
					for (let x = 0; x < GLOW_W; x++) {
						WR.glowColor(effect.glow, x / (GLOW_W - 1), y / (GLOW_H - 1), seconds, rgba);
						const o = (y * GLOW_W + x) * 4, a = rgba[3] / 255; // nothing to add where nothing glows
						d[o] = rgba[0] * a; d[o + 1] = rgba[1] * a; d[o + 2] = rgba[2] * a; d[o + 3] = rgba[3];
					}
				}
				glowTex.needsUpdate = true;
			}
			if (shineTex) {
				const d = shineTex.image.data;
				for (let x = 0; x < SHINE_W; x++) {
					const b = x / (SHINE_W - 1), hot = WR.glintCore(b, seconds), a = Math.min(1, hot + WR.glint(b, seconds) * 0.45) * 235 / 255;
					const white = Math.min(1, hot * 1.4); // tinted at the edges, white-hot in the core
					for (let i = 0; i < 3; i++) { const c = (shineColor >> (16 - i * 8)) & 255; d[x * 4 + i] = (c + (255 - c) * white) * a; }
					d[x * 4 + 3] = a * 255;
				}
				shineTex.needsUpdate = true;
			}
			for (const s of sprites) {
				WR.particle(s.kind, s.index, s.half, seconds, s.sources.length, out);
				const v = s.sources[out[0]];
				if (out[5] < 0.02 || out[4] <= 0 || v === undefined) { s.sp.visible = false; continue; }
				const p = s.posAttr.array;
				const size = out[4] * (0.35 + 0.65 * Math.min(1, out[5])) * 2;
				s.sp.visible = true;
				s.sp.position.set(p[v * 3] + out[1], p[v * 3 + 1] + out[2], p[v * 3 + 2] + out[3]);
				s.sp.scale.set(size, size, size);
				s.sp.material.rotation = out[6];
				s.sp.material.opacity = Math.min(1, out[5]);
			}
			for (const g of gears) g.turn.rotation.z = g.side * seconds * 1.18 * g.ratio;
		};
		return { object: back, tick };
	}

	// Bodywear: a .vprop mesh in its bone's space (Minecraft model space: skin pixels, y down, the face towards -z), put
	// where that bone's joint is here (y up, the face towards the camera at +z): (x, y, z) -> joint + (x, -y, -z).
	const WEAR_JOINTS = { head: [0, 24, 0], body: [0, 24, 0], rightArm: [-5, 22, 0], leftArm: [5, 22, 0], rightLeg: [-1.9, 12, 0], leftLeg: [1.9, 12, 0] };
	let currentSlim = false;
	async function readVprop(url) {
		const view = new DataView(await (await fetch(url)).arrayBuffer());
		let o = 8;
		const n = view.getInt32(o); o += 4;
		const pos = new Float32Array(n * 3), nrm = new Float32Array(n * 3), uv = new Float32Array(n * 2);
		for (let i = 0; i < n; i++) {
			for (let k = 0; k < 3; k++) pos[i * 3 + k] = view.getFloat32(o + k * 4);
			for (let k = 0; k < 3; k++) nrm[i * 3 + k] = view.getFloat32(o + 12 + k * 4);
			uv[i * 2] = view.getFloat32(o + 24);
			uv[i * 2 + 1] = view.getFloat32(o + 28);
			o += 32;
		}
		const count = view.getInt32(o); o += 4;
		const index = new Uint32Array(count);
		for (let i = 0; i < count; i++) index[i] = view.getInt32(o + i * 4);
		return { pos, nrm, uv, index };
	}
	// Bodywear rides on its bone like in the game: every piece sits in a group that copies its limb's pivot and turn
	// each frame, so a mask stays on the face while the head looks around (it used to hang in front of it).
	const LIMB_OF = { head: "head", body: "body", rightArm: "rArm", leftArm: "lArm", rightLeg: "rLeg", leftLeg: "lLeg" };
	async function buildWear(item) {
		const group = new THREE.Group();
		const texture = await new THREE.TextureLoader().loadAsync(options.fileUrl(item.files.texture));
		texture.colorSpace = THREE.SRGBColorSpace;
		texture.flipY = false;
		const mat = new THREE.MeshLambertMaterial({ map: texture, side: THREE.DoubleSide });
		const model = item.model || { bone: "head" };
		const parts = [[model.bone, item.files.mesh]];
		if (model.mirror && item.files.mesh_l) parts.push([model.mirror, item.files.mesh_l]);
		const riders = [];
		for (const [bone, sha] of parts) {
			const m = await readVprop(options.fileUrl(sha));
			const joint = WEAR_JOINTS[bone] || WEAR_JOINTS.head;
			const limbKey = LIMB_OF[bone] || "head";
			const limb = limbs[limbKey];
			const rest = limb && limb.userData.rest ? limb.userData.rest : new THREE.Vector3(joint[0], joint[1], joint[2]);
			// Slim arms are 3 wide: squeeze arm items towards the arm's inner edge, like the game.
			const squeeze = currentSlim ? (bone === "leftArm" ? -1 : bone === "rightArm" ? 1 : 0) : 0;
			const pos = new Float32Array(m.pos.length), nrm = new Float32Array(m.nrm.length);
			for (let i = 0; i < m.pos.length; i += 3) {
				let x = m.pos[i];
				if (squeeze) x = squeeze + (x - squeeze) * 0.75;
				// model space (y up, front +z) relative to the limb's pivot
				pos[i] = joint[0] + x - rest.x;
				pos[i + 1] = joint[1] - m.pos[i + 1] - rest.y;
				pos[i + 2] = joint[2] - m.pos[i + 2] - rest.z;
				nrm[i] = m.nrm[i];
				nrm[i + 1] = -m.nrm[i + 1];
				nrm[i + 2] = -m.nrm[i + 2];
			}
			const geo = new THREE.BufferGeometry();
			geo.setAttribute("position", new THREE.BufferAttribute(pos, 3));
			geo.setAttribute("normal", new THREE.BufferAttribute(nrm, 3));
			geo.setAttribute("uv", new THREE.BufferAttribute(m.uv, 2));
			geo.setIndex(new THREE.BufferAttribute(m.index, 1));
			const rider = new THREE.Group();
			rider.position.copy(rest);
			rider.add(new THREE.Mesh(geo, mat));
			group.add(rider);
			riders.push([rider, limbKey]);
		}
		const follow = () => {
			for (const [rider, key] of riders) {
				const limb = limbs[key];
				if (!limb) continue;
				rider.position.copy(limb.position);
				rider.quaternion.copy(limb.quaternion);
			}
		};
		follow();
		return { object: group, tick: follow };
	}

	async function setItem(item) {
		if (worn) { player.remove(worn); worn = null; wornTick = null; }
		if (emote) {
			emote.sprites.forEach((sp) => player && player.remove(sp));
			emote = null;
			for (const k of ["head", "body", "rArm", "lArm", "rLeg", "lLeg"]) {
				if (limbs[k]) { limbs[k].position.copy(limbs[k].userData.rest); limbs[k].rotation.set(0, 0, 0, "XYZ"); }
			}
		}
		aura.hidden = true;
		auraBack.hidden = true;
		if (!item) return;
		try {
			if (item.type === "cape" && item.files && item.files.gif) {
				const c = await buildCape(item);
				worn = c.object; wornTick = c.tick; player.add(worn);
			} else if (item.type === "wings" && item.files && item.files.mesh && item.files.texture) {
				const w = await buildWings(item);
				worn = w.object; wornTick = w.tick; player.add(worn);
			} else if (item.type === "wear" && item.files && item.files.mesh && item.files.texture) {
				const w = await buildWear(item);
				worn = w.object; wornTick = w.tick; player.add(worn);
			} else if (item.type === "emote" && options.emoteAnim) {
				emote = { anim: await options.emoteAnim(item), start: performance.now(), fired: -1, sprites: [], pose: new Float32Array(36) };
			} else if (item.type === "aura") {
				aura.src = options.auraUrl(item.id, "front");
				auraBack.src = options.auraUrl(item.id, "back");
				aura.hidden = false;
				auraBack.hidden = false;
			}
		} catch (e) {
			console.warn("try-on", e);
		}
	}

	async function setSkin(url, slim) {
		currentSlim = !!slim;
		const next = await buildPlayer(url, slim);
		if (player) {
			if (worn) { player.remove(worn); next.add(worn); }
			extras.forEach((x) => { player.remove(x.object); next.add(x.object); });
			root.remove(player);
		}
		player = next;
		root.add(player);
	}

	await setSkin(options.skin, options.slim);
	await setItem(options.item);
	const facesBack = options.item && (options.item.type === "cape" || options.item.type === "wings" || options.item.type === "wear" && options.item.slot === "back");
	let yaw = facesBack ? Math.PI * 0.85 : 0.45, dragging = false, lastX = 0, lastT = 0, running = true;
	canvas.addEventListener("pointerdown", (e) => { dragging = true; lastX = e.clientX; canvas.setPointerCapture(e.pointerId); });
	canvas.addEventListener("pointermove", (e) => { if (dragging) { yaw += (e.clientX - lastX) * 0.012; lastX = e.clientX; } });
	canvas.addEventListener("pointerup", () => (dragging = false));
	canvas.addEventListener("pointercancel", () => (dragging = false));

	const resize = () => {
		const w = container.clientWidth, h = container.clientHeight;
		if (!w || !h) return;
		renderer.setSize(w, h, false);
		camera.aspect = w / h;
		camera.updateProjectionMatrix();
	};
	const ro = new ResizeObserver(resize);
	ro.observe(container);
	resize();

	let paused = false, turnTarget = null;
	const frame = (t) => {
		if (!running) return;
		if (paused) { lastT = 0; return; }
		if (!container.isConnected) { dispose(); return; }
		const dt = lastT ? (t - lastT) / 1000 : 0;
		lastT = t;
		if (dragging) turnTarget = null;
		if (turnTarget !== null) {
			// ease towards the pose the page asked for, then sway gently around it
			const goal = turnTarget + (reduceMotion ? 0 : Math.sin(t / 1600) * 0.35);
			yaw += (goal - yaw) * Math.min(1, dt * 3);
		} else if (!dragging && !reduceMotion) yaw += dt * 0.35;
		root.rotation.y = yaw;
		const walk = reduceMotion ? 0 : Math.sin(t / 380) * 0.35;
		if (emote && limbs.rArm) {
			playEmote(t);
		} else if (limbs.rArm) {
			limbs.rArm.rotation.x = walk; limbs.lArm.rotation.x = -walk;
			limbs.rLeg.rotation.x = -walk; limbs.lLeg.rotation.x = walk;
			limbs.head.rotation.y = Math.sin(t / 2300) * 0.25;
			limbs.head.rotation.x = Math.sin(t / 3100) * 0.08;
		}
		if (wornTick) wornTick(reduceMotion ? 0 : t);
		for (const x of extras) if (x.tick) x.tick(reduceMotion ? 0 : t);
		renderer.render(scene, camera);
		requestAnimationFrame(frame);
	};
	requestAnimationFrame(frame);

	// ---- Emotes ----
	const REST = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -5, 2, 0, 0, 0, 0, 5, 2, 0, 0, 0, 0, -1.9, 12, 0, 0, 0, 0, 1.9, 12, 0, 0, 0, 0];
	const glyphTextures = new Map();
	const glyphTexture = (g, color) => {
		const key = g + color;
		if (!glyphTextures.has(key)) {
			const c = document.createElement("canvas");
			c.width = c.height = 64;
			const x = c.getContext("2d");
			x.font = "bold 46px system-ui, sans-serif";
			x.textAlign = "center";
			x.textBaseline = "middle";
			x.shadowColor = "rgba(0,0,0,.45)";
			x.shadowBlur = 4;
			x.fillStyle = color;
			x.fillText(g, 32, 34);
			const tex = new THREE.CanvasTexture(c);
			tex.colorSpace = THREE.SRGBColorSpace;
			glyphTextures.set(key, tex);
		}
		return glyphTextures.get(key);
	};
	const euler = new THREE.Euler(0, 0, 0, "ZYX");
	const offset = new THREE.Vector3();

	/** Poses the six parts from the emote (Minecraft model space: y down, front -z) and lets its particles rise. */
	function playEmote(t) {
		const a = emote.anim;
		const sec = reduceMotion ? 1.2 : (t - emote.start) / 1000;
		const cycle = a.duration + (a.loop ? 0 : 0.6);
		const local = sec % cycle;
		const p = emote.pose;
		for (let i = 0; i < 36; i++) p[i] = REST[i];
		if (local <= a.duration) options.emotePose(a, local * a.fps, p);
		["head", "body", "rArm", "lArm", "rLeg", "lLeg"].forEach((k, i) => {
			const o = i * 6;
			euler.set(p[o + 3], -p[o + 4], -p[o + 5], "ZYX");
			limbs[k].rotation.copy(euler);
			offset.set(...limbs.offsets[i]).applyEuler(euler);
			limbs[k].position.set(p[o] + offset.x, 24 - p[o + 1] + offset.y, -p[o + 2] + offset.z);
		});
		if (!reduceMotion) {
			for (let k = Math.floor(Math.max(0, emote.fired) / cycle); k <= Math.floor(sec / cycle); k++) {
				for (const e of a.events) {
					const at = k * cycle + e.t;
					if (!e.particle || at <= emote.fired || at > sec) continue;
					const q = options.emoteAnchor(p, e.at);
					for (let i = 0; i < Math.min(6, Math.max(1, Math.floor((e.count || 3) / 3))); i++) {
						const [g, col] = options.emoteGlyph(e.particle, e.color, e.text);
						const sp = new THREE.Sprite(new THREE.SpriteMaterial({ map: glyphTexture(g, col), transparent: true, depthWrite: false }));
						const spread = Math.max(0.5, (e.spread || 0.3) * 16);
						sp.position.set(q[0] + (Math.random() - 0.5) * spread, 24 - q[1] + (Math.random() - 0.5) * spread, -q[2] + (Math.random() - 0.5) * spread);
						sp.scale.set(3.2, 3.2, 1);
						sp.userData = { born: t, life: 900 + Math.random() * 500, vx: (Math.random() - 0.5) * 2, vy: 3 + (e.up || 0.05) * 20 + Math.random() * 2 };
						player.add(sp);
						emote.sprites.push(sp);
					}
				}
			}
			emote.fired = sec;
		}
		for (let i = emote.sprites.length - 1; i >= 0; i--) {
			const sp = emote.sprites[i];
			const age = t - sp.userData.born;
			if (age > sp.userData.life) { player.remove(sp); sp.material.dispose(); emote.sprites.splice(i, 1); continue; }
			sp.position.x += (sp.userData.vx * 16) / 1000;
			sp.position.y += (sp.userData.vy * 16) / 1000;
			sp.material.opacity = 1 - age / sp.userData.life;
		}
	}

	function dispose() {
		running = false;
		ro.disconnect();
		renderer.dispose();
	}
	/** Turns the player to face a yaw (0 = front, PI = back) by the nearest way round; null spins freely again. */
	function turnTo(target) {
		if (target === null || target === undefined) { turnTarget = null; return; }
		const full = Math.PI * 2;
		turnTarget = target + Math.round((yaw - target) / full) * full;
	}
	/** Stops drawing while the viewer is off screen (the home page's stage); false starts it again. */
	function pause(on) {
		if (on === paused) return;
		paused = on;
		if (!paused && running) requestAnimationFrame(frame);
	}
	/** Plays the emote from its start again (so its music, started now, is on the beat). */
	function restartEmote() {
		if (emote) { emote.start = performance.now(); emote.fired = -1; }
	}
	/** Several pieces at once: a cloak, wings, any bodywear and an aura (no emotes). */
	async function setItems(items) {
		const token = (setItems.token = (setItems.token || 0) + 1);
		await setItem(null);
		extras.forEach((x) => player && player.remove(x.object));
		extras = [];
		for (const item of items || []) {
			if (!item) continue;
			if (item.type === "aura") { await setItem(item); continue; }
			try {
				const built = item.type === "cape" && item.files && item.files.gif ? await buildCape(item)
					: item.type === "wings" && item.files && item.files.mesh ? await buildWings(item)
					: item.type === "wear" && item.files && item.files.mesh ? await buildWear(item) : null;
				if (token !== setItems.token) return; // a newer call replaced this one
				if (built) { extras.push(built); player.add(built.object); }
			} catch (e) {
				console.warn("try-on", e);
			}
		}
	}
	return { setItem, setItems, setSkin, restartEmote, dispose, pause, turnTo };
}

window.velo = window.velo || {};
window.velo.player3d = player3d;
window.dispatchEvent(new Event("velo:skin3d"));

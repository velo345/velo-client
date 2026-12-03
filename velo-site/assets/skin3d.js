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
		const living = await loadLivingWings(item.id, halves);
		const tex = new THREE.Texture(img);
		tex.flipY = false;
		tex.colorSpace = THREE.SRGBColorSpace;
		tex.needsUpdate = true;
		const mat = new THREE.MeshLambertMaterial({ map: tex, side: THREE.DoubleSide, transparent: true, alphaTest: 0.4 });
		const span = Math.max(...halves.map((hf) => hf.span));
		const scale = (13 * (item.scale || 1)) / span;
		const back = new THREE.Group();
		back.position.set(0, 21 + (item.offsetY || 0) * 16, -2.6);
		const pivots = halves.map((hf, h) => {
			const pivot = new THREE.Group();
			pivot.position.x = hf.side * 0.6;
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
			if (living) {
				// A living pair, like the game: the crown keeps the pair's own texture with a glint passing over it, the
				// blades show the energy texture with their coordinates moved every frame.
				const L = living.halves[h];
				part(new THREE.BufferAttribute(hf.uv, 2), L.crownIdx, living.crownMat, L.glintColor);
				part(L.bladeUv, L.bladeIdx, living.bladeMat);
			} else part(new THREE.BufferAttribute(hf.uv, 2), hf.idx, mat);
			pivot.userData.side = hf.side;
			back.add(pivot);
			return pivot;
		});
		const tick = (t) => {
			// Like the game: the beat opens and closes the pair (turn about the shoulder, tips backwards - the other way
			// round swung them through the player) and lifts the tips on the way out, so it reads from behind too.
			const ph = t / 420;
			const sweep = 0.3 + Math.sin(ph) * 0.38;
			const lift = 0.06 + Math.cos(ph) * 0.2;
			pivots.forEach((p) => { p.rotation.set(0, p.userData.side * sweep, p.userData.side * lift, "YZX"); });
			if (living) living.tick(t / 1000);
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

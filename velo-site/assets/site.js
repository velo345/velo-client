/* velo-client.com - motion and the bits of live data. No dependencies. Everything degrades to a static page. */
"use strict";
document.documentElement.classList.add("js");

const reduceMotion = matchMedia("(prefers-reduced-motion: reduce)").matches;
const finePointer = matchMedia("(pointer: fine)").matches;
const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

/** Small DOM builder - values from the API always go in as text. */
function el(tag, attrs, ...children) {
	const n = document.createElement(tag);
	for (const [k, v] of Object.entries(attrs || {})) {
		if (v === null || v === undefined || v === false) continue;
		if (k === "class") n.className = v;
		else if (k === "style") n.style.cssText = v;
		else if (k.startsWith("on")) n.addEventListener(k.slice(2), v);
		else n.setAttribute(k, v === true ? "" : v);
	}
	for (const c of children.flat(Infinity)) if (c !== null && c !== undefined && c !== false) n.append(c instanceof Node ? c : document.createTextNode(String(c)));
	return n;
}
window.velo = { el, $, $$ };

// ---- One frame loop for the whole site ----
// Scroll effects register with velo.onFrame(fn); they run in a single requestAnimationFrame after a scroll or resize.
// The page height comes from a ResizeObserver (called after layout, so reading it there is free) - reading scrollHeight
// in the scroll handler or a rAF forced a layout of its own (PageSpeed "forced reflow").
const nav = $("#nav");
const progress = $(".scroll-progress");
const frameFns = [];
let maxScroll = 0, dirty = true, raf = 0, worldOn = false, lastWorld = 0;
const tick = () => {
	raf = 0;
	if (dirty) {
		dirty = false;
		const y = scrollY;
		for (const fn of frameFns) fn(y);
	}
	if (worldOn && drawWorld) {
		const now = performance.now();
		if (now - lastWorld > 32) { lastWorld = now; drawWorld(); } // ~30 fps is plenty for a drifting grid
		raf = requestAnimationFrame(tick);
	}
};
const kick = () => { dirty = true; if (!raf) raf = requestAnimationFrame(tick); };
window.velo.onFrame = (fn) => { frameFns.push(fn); kick(); };
window.velo.kick = kick;
addEventListener("scroll", kick, { passive: true });
addEventListener("resize", kick);
let navScrolled = null;
// The pill sits under the sale bar until the page scrolls; the bar wraps to more lines on phones.
const saleBar = $(".sale-bar");
if (saleBar && nav) {
	const fit = () => nav.style.setProperty("--sale-h", `${saleBar.offsetHeight}px`);
	fit();
	addEventListener("resize", fit);
}
frameFns.push((y) => {
	const s = y > 8;
	if (nav && s !== navScrolled) { navScrolled = s; nav.classList.toggle("scrolled", s); }
	if (progress) progress.style.transform = `scaleX(${maxScroll > 0 ? Math.min(1, y / maxScroll) : 0})`;
});
if ("ResizeObserver" in window) {
	new ResizeObserver((entries) => {
		const box = entries[0].borderBoxSize && entries[0].borderBoxSize[0];
		maxScroll = (box ? box.blockSize : entries[0].contentRect.height) - innerHeight;
		kick();
	}).observe(document.body);
}

// ---- Backdrop on every page: a fine dot grid that drifts with the scroll, a slow soft light wave passing through it, and the
// dots near the cursor brighten, grow a little and turn Velo red. One canvas (DPR <= 2), ~30 fps, nothing when hidden. ----
let drawWorld = null;
(() => {
	const c = $("[data-px]");
	if (!c || !c.getContext) return;
	const x = c.getContext("2d");
	const G = 26;
	let W = 0, H = 0, T = 0, mx = -1e4, my = -1e4, tx = -1e4, ty = -1e4;
	const size = () => {
		const dpr = Math.min(2, devicePixelRatio || 1);
		W = innerWidth; H = innerHeight;
		c.width = Math.round(W * dpr); c.height = Math.round(H * dpr);
		x.setTransform(dpr, 0, 0, dpr, 0, 0);
	};
	if (finePointer) {
		addEventListener("pointermove", (e) => { tx = e.clientX; ty = e.clientY; }, { passive: true });
		document.addEventListener("pointerleave", () => { tx = ty = -1e4; });
	}
	drawWorld = () => {
		mx += (tx - mx) * 0.18;
		my += (ty - my) * 0.18;
		if (Math.abs(tx - mx) > 4000) { mx = tx; my = ty; }
		x.clearRect(0, 0, W, H);
		const sy = scrollY, off = (sy * 0.3) % G, t = T * 0.012;
		let last = "";
		for (let y = -off; y < H + G; y += G) {
			for (let i = G / 2; i < W; i += G) {
				const wave = Math.pow(Math.max(0, Math.sin((i * 0.6 + y + sy * 0.3) * 0.004 - t)), 6) * 0.08;
				const dx = i - mx, dy = y - my;
				const n = dx * dx + dy * dy < 36100 ? Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy) / 190) : 0;
				const a = (0.11 + wave + n * n * 0.6).toFixed(2);
				const style = n > 0.02 ? `rgba(255,${Math.round(255 - n * 215)},${Math.round(255 - n * 212)},${a})` : `rgba(255,255,255,${a})`;
				if (style !== last) { x.fillStyle = style; last = style; }
				const s = 1.6 + n * 1.4;
				x.fillRect(i - s / 2, y - s / 2, s, s);
			}
		}
		if (!reduceMotion) T++;
	};
	size();
	addEventListener("resize", () => { size(); drawWorld(); });
	drawWorld();
	if (reduceMotion) frameFns.push(() => drawWorld()); // still: follows the scroll only
	else { worldOn = true; kick(); }
})();

const toggle = $(".nav-toggle");
if (toggle) {
	toggle.addEventListener("click", () => {
		const open = document.body.classList.toggle("nav-open");
		toggle.setAttribute("aria-expanded", String(open));
	});
	$$(".nav-links a").forEach((a) => a.addEventListener("click", () => document.body.classList.remove("nav-open")));
}

// Signed in on the Store? The nav shows the name instead of "Sign in".
try {
	const name = localStorage.getItem("velo.web.username");
	const acct = $("[data-account]");
	if (name && acct && localStorage.getItem("velo.web.token")) {
		acct.href = "/store#account";
		acct.querySelector("span").textContent = name;
	}
} catch (e) { /* storage blocked - stays "Sign in" */ }

// ---- Reveal on scroll ----
const reveal = new IntersectionObserver((entries) => {
	for (const e of entries) {
		if (e.isIntersecting) {
			e.target.classList.add("in");
			reveal.unobserve(e.target);
		}
	}
}, { rootMargin: "0px 0px -8% 0px", threshold: 0.08 });
const observeReveals = (root = document) => $$(".reveal, .reveal-left, .reveal-right", root).forEach((n) => reveal.observe(n));
observeReveals();
window.velo.observeReveals = observeReveals;

// ---- Hero headline: words rise in one after another ----
$$("[data-split]").forEach((h) => {
	let i = 0;
	const walk = (node) => {
		for (const child of [...node.childNodes]) {
			if (child.nodeType === 3) {
				const frag = document.createDocumentFragment();
				child.textContent.split(/(\s+)/).forEach((part) => {
					if (!part) return;
					if (/^\s+$/.test(part)) frag.append(part);
					else frag.append(el("span", { class: "word", style: `--w:${i++}` }, part));
				});
				child.replaceWith(frag);
			} else if (child.nodeType === 1) {
				walk(child);
			}
		}
	};
	walk(h);
});

// ---- Pointer effects: spotlight on cards, magnetic buttons, ripple on click ----
if (finePointer && !reduceMotion) {
	document.addEventListener("pointermove", (e) => {
		const card = e.target.closest && e.target.closest(".spot");
		if (card) {
			const r = card.getBoundingClientRect();
			card.style.setProperty("--mx", e.clientX - r.left + "px");
			card.style.setProperty("--my", e.clientY - r.top + "px");
		}
	}, { passive: true });
	$$(".magnetic").forEach((b) => {
		b.addEventListener("pointermove", (e) => {
			const r = b.getBoundingClientRect();
			b.style.translate = `${(e.clientX - r.left - r.width / 2) * 0.18}px ${(e.clientY - r.top - r.height / 2) * 0.3}px`;
		});
		b.addEventListener("pointerleave", () => (b.style.translate = ""));
	});
	// Cards that lean towards the pointer.
	document.addEventListener("pointermove", (e) => {
		const t = e.target.closest && e.target.closest(".tilt");
		$$(".tilt.tilting").forEach((n) => { if (n !== t) { n.classList.remove("tilting"); n.style.transform = ""; } });
		if (!t) return;
		const r = t.getBoundingClientRect();
		const x = (e.clientX - r.left) / r.width - 0.5;
		const y = (e.clientY - r.top) / r.height - 0.5;
		t.classList.add("tilting");
		t.style.transform = `perspective(900px) rotateX(${(-y * 6).toFixed(2)}deg) rotateY(${(x * 8).toFixed(2)}deg) translateY(-4px)`;
	}, { passive: true });
}
document.addEventListener("click", (e) => {
	const b = e.target.closest && e.target.closest(".btn");
	if (!b || reduceMotion) return;
	const r = b.getBoundingClientRect();
	const size = Math.max(r.width, r.height);
	const dot = el("span", { class: "ripple", style: `width:${size}px;height:${size}px;left:${e.clientX - r.left - size / 2}px;top:${e.clientY - r.top - size / 2}px` });
	b.append(dot);
	setTimeout(() => dot.remove(), 650);
});

// ---- 3D hero stack: leans with the pointer, spreads apart as you scroll ----
const stage = $(".stage");
if (stage && !reduceMotion) {
	let tx = 0, ty = 0, cx = 0, cy = 0, spread = 0, raf = 0;
	const tick = () => {
		cx += (tx - cx) * 0.08;
		cy += (ty - cy) * 0.08;
		const rect = stage.getBoundingClientRect();
		const progress = Math.min(1, Math.max(0, 1 - rect.bottom / (innerHeight + rect.height)));
		spread += (progress - spread) * 0.12;
		stage.style.setProperty("--rx", (18 - spread * 16 - cy * 6).toFixed(2) + "deg");
		stage.style.setProperty("--ry", (cx * 8).toFixed(2) + "deg");
		stage.style.setProperty("--spread", spread.toFixed(3));
		raf = Math.abs(tx - cx) + Math.abs(ty - cy) + Math.abs(progress - spread) > 0.001 ? requestAnimationFrame(tick) : 0;
	};
	const kick = () => { if (!raf) raf = requestAnimationFrame(tick); };
	if (finePointer) {
		addEventListener("pointermove", (e) => {
			tx = e.clientX / innerWidth - 0.5;
			ty = e.clientY / innerHeight - 0.5;
			kick();
		}, { passive: true });
	}
	addEventListener("scroll", kick, { passive: true });
	kick();
}

// ---- Sticky showcase: the screen on the right follows the step you're reading ----
$$("[data-showcase]").forEach((box) => {
	const imgs = $$(".device img", box);
	const label = $(".device-label", box);
	const steps = $$(".step", box);
	const show = (i) => {
		steps.forEach((s, j) => s.classList.toggle("active", i === j));
		imgs.forEach((img, j) => img.classList.toggle("on", i === j));
		if (label && steps[i]) label.textContent = steps[i].dataset.label || "";
	};
	const io = new IntersectionObserver((entries) => {
		for (const e of entries) if (e.isIntersecting) show(steps.indexOf(e.target));
	}, { rootMargin: "-45% 0px -45% 0px" });
	steps.forEach((s) => io.observe(s));
	show(0);
});

// ---- Numbers that count up when they come into view ----
const counter = new IntersectionObserver((entries) => {
	for (const e of entries) {
		if (!e.isIntersecting) continue;
		counter.unobserve(e.target);
		const target = Number(e.target.dataset.count);
		if (reduceMotion || !target) { e.target.textContent = target.toLocaleString("en-US"); continue; }
		const start = performance.now();
		const step = (t) => {
			const p = Math.min(1, (t - start) / 1400);
			e.target.textContent = Math.round(target * (1 - Math.pow(1 - p, 4))).toLocaleString("en-US");
			if (p < 1) requestAnimationFrame(step);
		};
		requestAnimationFrame(step);
	}
}, { threshold: 0.4 });
$$("[data-count]").forEach((n) => counter.observe(n));

// ---- News filters ----
$$("[data-filters]").forEach((bar) => {
	const grid = $(bar.dataset.filters);
	bar.addEventListener("click", (e) => {
		const b = e.target.closest("button");
		if (!b) return;
		$$("button", bar).forEach((x) => x.setAttribute("aria-pressed", String(x === b)));
		const tag = b.dataset.tag;
		$$(".news-card", grid).forEach((c) => {
			const t = (c.querySelector(".tag") || {}).textContent || "";
			c.hidden = tag !== "all" && t.toLowerCase() !== tag;
		});
	});
});

// ---- Cosmetics: live 3D capes, aura animations, wing renders (shared with the Store) ----
const API = "";
const fileUrl = (hash) => `${API}/v1/cosmetics/file/${hash}`;

/** A cape as a small 3D model: its animated GIF mapped onto the cape template's six faces. Drag to turn it. */
// Cards load their art only when they come near the screen: CSS backgrounds don't lazy-load, so a cloak page fetched and
// decoded every cloak's animation at once.
const capeLazy = "IntersectionObserver" in window ? new IntersectionObserver((entries) => {
	for (const e of entries) {
		if (!e.isIntersecting) continue;
		capeLazy.unobserve(e.target);
		for (const face of e.target.querySelectorAll(".face")) face.style.backgroundImage = `url("${e.target.dataset.art}")`;
	}
}, { rootMargin: "300px 0px" }) : null;

function cape3d(url, k = 12, draggable = false) {
	const rig = el("div", { class: "rig" });
	const lazy = capeLazy && !draggable;
	for (const f of ["in", "l", "r", "t", "b", "out"]) {
		const face = el("div", { class: "face " + f });
		if (!lazy) face.style.backgroundImage = `url("${url}")`;
		rig.append(face);
	}
	const box = el("div", { class: "cape3d", role: "img", "aria-label": "3D cloak preview" }, rig);
	if (lazy) { box.dataset.art = url; capeLazy.observe(box); }
	box.style.setProperty("--k", k + "px");
	if (draggable) {
		let dragging = false, startX = 0, yaw = -20;
		const surface = box;
		surface.addEventListener("pointerdown", (e) => { dragging = true; startX = e.clientX; box.classList.add("drag"); surface.setPointerCapture(e.pointerId); });
		surface.addEventListener("pointermove", (e) => {
			if (!dragging) return;
			rig.style.transform = `rotateX(6deg) rotateY(${yaw + (e.clientX - startX) * 0.6}deg)`;
		});
		surface.addEventListener("pointerup", (e) => { dragging = false; yaw += (e.clientX - startX) * 0.6; });
	}
	return box;
}

/** The right picture for any cosmetic, like in the launcher. */
// ---- Emotes: a small shaded player doing the emote on a canvas, its particles as glyphs (like the game's Store cards) ----
const EMOTE_BOXES = [[-4, -8, -4, 8, 8, 8], [-4, 0, -2, 8, 12, 4], [-3, -2, -2, 4, 12, 4], [-1, -2, -2, 4, 12, 4], [-2, 0, -2, 4, 12, 4], [-2, 0, -2, 4, 12, 4]];
const EMOTE_FACES = [[0, 1, 3, 2], [4, 5, 7, 6], [0, 1, 5, 4], [2, 3, 7, 6], [0, 2, 6, 4], [1, 3, 7, 5]];
const EMOTE_REST = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -5, 2, 0, 0, 0, 0, 5, 2, 0, 0, 0, 0, -1.9, 12, 0, 0, 0, 0, 1.9, 12, 0, 0, 0, 0];
// the game's effect sprites (EmoteFx atlas cells) as text glyphs
const EMOTE_GLYPHS = {
	heart: "❤", note: "♪", notes: "♫", smoke: "●", glow: "●", snowflake: "❄", bat: "ᴥ", ghost: "☁", z: "Z", drop: "•", flame: "▲",
	square: "■", skull: "☠", bolt: "⚡", anger: "✖", ring: "○", bubble: "○", candy: "✚", sparkle: "✦", star: "✧",
};

/** An effect of the emote's track reduced to what the previews draw (sounds, music and props only play in game). */
function emoteParticle(e) {
	if (!e.fx) return null;
	const first = (v) => (Array.isArray(v) ? v[0] : v);
	const speed = e.speed || 1;
	return { t: e.t, particle: first(e.shape) || "glow", color: first(e.color) || null, text: e.text || null, count: e.count || 4,
		spread: Math.min(1.2, (e.radius || 0) + speed * 0.12), up: speed * 0.04,
		at: !e.at || e.at[0] === "@" ? "chest" : e.at === "ground" || e.at === "front" ? "feet" : e.at === "above" ? "head" : e.at };
}
const emoteAnims = new Map();

/** The emote's animation (downloaded once per page): frames as one Float32Array (36 numbers each), fps, loop, events. */
function emoteAnim(item) {
	const sha = item && item.files && item.files.anim;
	if (!sha) return Promise.reject(new Error("no animation"));
	if (!emoteAnims.has(sha)) {
		emoteAnims.set(sha, fetch(fileUrl(sha)).then((r) => (r.ok ? r.json() : Promise.reject(new Error("HTTP " + r.status)))).then((j) => {
			const frames = new Float32Array(j.frames.length * 36);
			j.frames.forEach((f, i) => f.forEach((part, p) => part.forEach((v, k) => { frames[i * 36 + p * 6 + k] = v; })));
			return { fps: j.fps, loop: !!j.loop, count: j.frames.length, frames, duration: Math.max(1, j.frames.length - 1) / j.fps,
				events: (j.events || []).map(emoteParticle).filter(Boolean).sort((a, b) => a.t - b.t), credit: j.credit || null };
		}));
	}
	return emoteAnims.get(sha);
}

function emotePose(anim, frame, out) {
	const a = Math.max(0, Math.min(anim.count - 1, Math.floor(frame)));
	const b = Math.min(anim.count - 1, a + 1);
	const f = frame - a;
	for (let i = 0; i < 36; i++) {
		const va = anim.frames[a * 36 + i];
		let d = anim.frames[b * 36 + i] - va;
		if (i % 6 >= 3) d = Math.atan2(Math.sin(d), Math.cos(d));
		out[i] = va + d * f;
	}
	return out;
}

/** A point of a part's own frame into model space (y down; rotation Z * Y * X around the pivot, like ModelPart). */
function emoteTransform(p, part, lx, ly, lz) {
	const o = part * 6;
	const cx = Math.cos(p[o + 3]), sx = Math.sin(p[o + 3]);
	const y1 = ly * cx - lz * sx, z1 = ly * sx + lz * cx;
	const cy = Math.cos(p[o + 4]), sy = Math.sin(p[o + 4]);
	const x2 = lx * cy + z1 * sy, z2 = -lx * sy + z1 * cy;
	const cz = Math.cos(p[o + 5]), sz = Math.sin(p[o + 5]);
	return [x2 * cz - y1 * sz + p[o], x2 * sz + y1 * cz + p[o + 1], z2 + p[o + 2]];
}

function emoteAnchor(p, at) {
	switch (at) {
		case "head": return emoteTransform(p, 0, 0, -10, 0);
		case "rhand": return emoteTransform(p, 2, -1, 10, 0);
		case "lhand": return emoteTransform(p, 3, 1, 10, 0);
		case "feet": return [(p[24] + p[30]) / 2, 23, (p[26] + p[32]) / 2];
		case "ring": return emoteTransform(p, 1, 0, 10, 0);
		default: return emoteTransform(p, 1, 0, 4, 0);
	}
}

function emoteGlyph(particle, color, text) {
	const g = EMOTE_GLYPHS[particle] || (particle.length === 1 ? particle : text ? text[0] : "✧");
	const col = !color || color === "rainbow" ? `hsl(${Math.random() * 360} 90% 70%)` : color;
	return [g, col];
}

function drawEmotePose(ctx, p, cx, footY, s, yaw, accent) {
	const cos = Math.cos(yaw), sin = Math.sin(yaw);
	const colors = ["#e3b08e", accent, "#e3b08e", "#e3b08e", "#3d3f86", "#3d3f86"];
	const faces = [];
	for (let part = 0; part < 6; part++) {
		const b = EMOTE_BOXES[part];
		const c = [];
		for (let i = 0; i < 2; i++) for (let j = 0; j < 2; j++) for (let l = 0; l < 2; l++) {
			const q = emoteTransform(p, part, b[0] + b[3] * i, b[1] + b[4] * j, b[2] + b[5] * l);
			c.push([q[0] * cos + q[2] * sin, q[1], -q[0] * sin + q[2] * cos]);
		}
		const m = c.reduce((acc, q) => [acc[0] + q[0] / 8, acc[1] + q[1] / 8, acc[2] + q[2] / 8], [0, 0, 0]);
		for (const f of EMOTE_FACES) {
			const a = c[f[0]], bb = c[f[1]], d = c[f[3]], e = c[f[2]];
			const u = [bb[0] - a[0], bb[1] - a[1], bb[2] - a[2]], v = [d[0] - a[0], d[1] - a[1], d[2] - a[2]];
			let n = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]];
			const len = Math.hypot(...n);
			if (len < 1e-6) continue;
			n = n.map((x) => x / len);
			const out = [(a[0] + e[0]) / 2 - m[0], (a[1] + e[1]) / 2 - m[1], (a[2] + e[2]) / 2 - m[2]];
			if (n[0] * out[0] + n[1] * out[1] + n[2] * out[2] < 0) n = n.map((x) => -x);
			if (n[2] > 0.02) continue;
			const light = 0.55 + 0.45 * Math.max(0, -0.45 * n[0] - 0.6 * n[1] - 0.65 * n[2]);
			faces.push({ depth: (a[2] + bb[2] + d[2] + e[2]) / 4, pts: f.map((k) => [cx + c[k][0] * s, footY + (c[k][1] - 24) * s]), color: colors[part], light });
		}
	}
	faces.sort((x, y) => y.depth - x.depth);
	for (const f of faces) {
		ctx.beginPath();
		f.pts.forEach(([x, y], i) => (i ? ctx.lineTo(x, y) : ctx.moveTo(x, y)));
		ctx.closePath();
		const shaded = emoteShade(f.color, f.light);
		ctx.fillStyle = shaded;
		ctx.fill();
		ctx.strokeStyle = shaded;
		ctx.lineWidth = 0.6;
		ctx.stroke();
	}
}

/** "#rrggbb" (or "#rgb") times a light factor, as rgb(). */
function emoteShade(hex, light) {
	let h = hex.replace("#", "");
	if (h.length === 3) h = h.split("").map((c) => c + c).join("");
	const n = parseInt(h.slice(0, 6), 16);
	const ch = (shift) => Math.min(255, Math.round(((n >> shift) & 255) * light));
	return `rgb(${ch(16)},${ch(8)},${ch(0)})`;
}

/** A canvas looping the emote (one-shot emotes rest a moment between plays); animates only while on screen. */
function emoteFigure(item) {
	const canvas = el("canvas", { class: "emote-fig", role: "img", "aria-label": item.name + " emote" });
	const ctx = canvas.getContext("2d");
	const accent = item.accent && /^#[0-9a-f]{3,8}$/i.test(item.accent) ? item.accent : "#8b7cf6";
	let anim = null, visible = false, start = performance.now(), fired = -1, raf = 0;
	const sprites = [];
	const pose = EMOTE_REST.slice();
	const draw = (now) => {
		raf = 0;
		const dpr = Math.min(2, devicePixelRatio || 1);
		const w = canvas.clientWidth || 200, h = canvas.clientHeight || 200;
		if (canvas.width !== Math.round(w * dpr)) { canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr); }
		ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
		ctx.clearRect(0, 0, w, h);
		const s = Math.min((h - 14) / 40, w / 30), cx = w / 2, footY = h - 8;
		const t = reduceMotion ? 1.2 : (now - start) / 1000;
		for (let i = 0; i < 36; i++) pose[i] = EMOTE_REST[i];
		if (anim) {
			const cycle = anim.duration + (anim.loop ? 0 : 0.9);
			const local = t % cycle;
			if (local <= anim.duration) emotePose(anim, local * anim.fps, pose);
			if (!reduceMotion) {
				for (let k = Math.floor(Math.max(0, fired) / cycle); k <= Math.floor(t / cycle); k++) {
					for (const e of anim.events) {
						const at = k * cycle + e.t;
						if (!e.particle || at <= fired || at > t) continue;
						const q = emoteAnchor(pose, e.at);
						for (let i = 0; i < Math.min(6, Math.max(1, Math.floor((e.count || 3) / 3))); i++) {
							const [g, col] = emoteGlyph(e.particle, e.color, e.text);
							const spread = Math.max(2, (e.spread || 0.3) * 16 * s);
							sprites.push({ g, col, x: cx + q[0] * s + (Math.random() - 0.5) * spread, y: footY + (q[1] - 24) * s + (Math.random() - 0.5) * spread,
								vx: (Math.random() - 0.5) * 10, vy: -12 - (e.up || 0.05) * 60 - Math.random() * 8, born: now, life: 900 + Math.random() * 500 });
						}
					}
				}
				fired = t;
			}
		}
		drawEmotePose(ctx, pose, cx, footY, s, ((28 + Math.sin(t * 0.6) * 12) * Math.PI) / 180, accent);
		ctx.textAlign = "center";
		ctx.font = `bold ${Math.max(10, s * 3.2)}px system-ui, sans-serif`;
		for (let i = sprites.length - 1; i >= 0; i--) {
			const sp = sprites[i], age = now - sp.born;
			if (age > sp.life) { sprites.splice(i, 1); continue; }
			ctx.globalAlpha = 1 - age / sp.life;
			ctx.fillStyle = sp.col;
			ctx.fillText(sp.g, sp.x + (sp.vx * age) / 1000, sp.y + (sp.vy * age) / 1000);
		}
		ctx.globalAlpha = 1;
		if (visible && !reduceMotion && canvas.isConnected) raf = requestAnimationFrame(draw);
	};
	new IntersectionObserver(([entry]) => {
		visible = entry.isIntersecting;
		if (visible && !raf) raf = requestAnimationFrame(draw);
	}).observe(canvas);
	emoteAnim(item).then((a) => { anim = a; if (!raf) raf = requestAnimationFrame(draw); }).catch(() => {});
	return canvas;
}
window.velo.emoteAnim = emoteAnim;
window.velo.emotePose = emotePose;
window.velo.emoteAnchor = emoteAnchor;
window.velo.emoteGlyph = emoteGlyph;

// Pets: a turntable sprite sheet (8 x 6 frames, 16 fps). Cards show the still preview and only fetch + play the
// sheet while hovered (or while on screen on touch devices); one shared timer drives every playing pet.
const PET_COLS = 8, PET_FRAMES = 48;
const petsPlaying = new Set();
let petTimer = 0;
const petTick = () => {
	const f = Math.floor((performance.now() * 16) / 1000) % PET_FRAMES;
	for (const n of petsPlaying) {
		if (!n.isConnected) { petsPlaying.delete(n); continue; }
		n.style.backgroundPosition = `${((f % PET_COLS) / (PET_COLS - 1)) * 100}% ${(Math.floor(f / PET_COLS) / (PET_FRAMES / PET_COLS - 1)) * 100}%`;
	}
	if (!petsPlaying.size) { clearInterval(petTimer); petTimer = 0; }
};
function petArt(item, always) {
	const files = item.files || {};
	const n = el("span", { class: "pet-art", role: "img", "aria-label": item.name });
	if (files.preview) n.style.backgroundImage = `url("${fileUrl(files.preview)}")`;
	if (!files.sheet || reduceMotion) return n;
	let sheet = null;
	const play = () => {
		if (!sheet) {
			sheet = new Image();
			sheet.decoding = "async";
			sheet.src = fileUrl(files.sheet);
		}
		const go = () => {
			if (!n.dataset.want) return;
			n.classList.add("sheet");
			n.style.backgroundImage = `url("${sheet.src}")`;
			petsPlaying.add(n);
			if (!petTimer) petTimer = setInterval(petTick, 1000 / 16);
			petTick();
		};
		n.dataset.want = "1";
		if (sheet.complete && sheet.naturalWidth) go(); else sheet.decode().then(go, () => {});
	};
	const stop = () => {
		delete n.dataset.want;
		if (!petsPlaying.delete(n)) return;
		n.classList.remove("sheet");
		n.style.backgroundPosition = "";
		if (files.preview) n.style.backgroundImage = `url("${fileUrl(files.preview)}")`;
	};
	if (always || !matchMedia("(pointer: fine)").matches) {
		new IntersectionObserver(([e]) => (e.isIntersecting ? play() : stop()), { threshold: 0.4 }).observe(n);
	} else {
		requestAnimationFrame(() => {
			const host = n.closest(".item, button") || n;
			host.addEventListener("pointerenter", play);
			host.addEventListener("pointerleave", stop);
		});
	}
	return n;
}

/**
 * Auras and kill effects: a still frame (~15 KB) in the grids, the animation (0.3-1 MB) only while it's hovered - or, on
 * touch screens, while the card is on screen. The detail view (always) plays right away.
 */
function liveArt(dir, name, alt, always) {
	const anim = `/assets/${dir}/${name}.webp`;
	const still = `/assets/${dir}/still/${name}.webp`;
	const img = el("img", { class: "aura-img", src: always || reduceMotion ? (always ? anim : still) : still, alt, width: 300, height: 300, loading: "lazy", decoding: "async" });
	if (always || reduceMotion) return img;
	let wanted = false;
	const play = () => {
		wanted = true;
		const pre = new Image();
		pre.decoding = "async";
		pre.src = anim;
		(pre.decode ? pre.decode() : Promise.resolve()).then(() => { if (wanted) img.src = anim; }, () => {});
	};
	const stop = () => {
		wanted = false;
		if (img.src.endsWith(anim)) img.src = still;
	};
	const whileVisible = () => new IntersectionObserver(([e]) => (e.isIntersecting ? play() : stop()), { threshold: 0.6 }).observe(img);
	requestAnimationFrame(() => {
		// Touch screens, and the home page's showcase cards, play while on screen; Store grids on hover.
		if (!matchMedia("(pointer: fine)").matches || img.closest(".cos-card")) return whileVisible();
		const host = img.closest(".item, button, .card") || img;
		host.addEventListener("pointerenter", play);
		host.addEventListener("pointerleave", stop);
	});
	return img;
}

function cosmeticArt(item, k = 12, draggable = false) {
	if (item.type === "emote") return emoteFigure(item);
	if (item.type === "pet" || item.type === "shield") return petArt(item, draggable);   // shields ship the same turntable sheet
	// Cards get the small "card" art (768 px, ~1 MB) when there is one - the full 2048 px GIF (~8 MB, 40 frames) per card made
	// the cloak pages crawl; the detail view (draggable) still shows the full art.
	if (item.type === "cape" && item.files && item.files.gif) return cape3d(fileUrl(!draggable && item.files.card ? item.files.card : item.files.gif), k, draggable);
	if (item.type === "aura") return liveArt("auras", item.id.replace(/^aura_/, ""), item.name + " aura", draggable);
	if (item.type === "killfx") return liveArt("killfx", item.id.replace(/^killfx_/, ""), item.name + " kill effect", draggable);
	if (item.files && item.files.preview) return el("img", { src: fileUrl(item.files.preview), alt: item.name, width: 384, height: 288, loading: "lazy", decoding: "async" });
	return el("span", {}, item.name);
}
window.velo.cosmeticArt = cosmeticArt;
window.velo.fileUrl = fileUrl;

let catalogPromise = null;
window.velo.cosmetics = () => (catalogPromise = catalogPromise || fetch(`${API}/v1/cosmetics/catalog`).then((r) => (r.ok ? r.json() : Promise.reject(new Error("HTTP " + r.status)))));

// Home page: one of each kind, live.
$$("[data-cosmetic]").forEach(async (slot) => {
	try {
		const cat = await window.velo.cosmetics();
		const want = slot.dataset.cosmetic.split(",");
		const item = want.map((id) => cat.items.find((i) => i.id === id)).find((i) => i && (i.status || "released") === "released") || cat.items.find((i) => i.type === slot.dataset.type && i.inStore);
		if (!item) return;
		slot.replaceChildren(cosmeticArt(item, 13));
		const label = slot.closest(".cos-card") && slot.closest(".cos-card").querySelector("[data-name]");
		if (label) label.textContent = item.name;
		if (item.accent && /^#[0-9a-f]{3,8}$/i.test(item.accent)) slot.style.setProperty("--accent", item.accent + "66");
	} catch (e) { /* keeps the static fallback picture */ }
});

// ---- Player skins (served by the Velo server, so browsers never talk to Mojang) ----
/** A player's face (with hat layer), served by the Velo server. */
window.velo.headUrl = (who) => `${API}/v1/skins/${encodeURIComponent(who)}/head.png`;
window.velo.skinUrl = (who) => `${API}/v1/skins/${encodeURIComponent(who)}/skin.png`;
window.velo.skinMeta = (who) => fetch(`${API}/v1/skins/${encodeURIComponent(who)}/meta`).then((r) => (r.ok ? r.json() : null)).catch(() => null);

// ---- Signing in with Microsoft (Store, Advent calendar, Library) ----
// The server makes the Microsoft link (state + PKCE stay on the server); this browser keeps the state so the callback page can
// tell the answer is for a sign-in it started itself. Microsoft sends the browser back to /auth/microsoft/callback.
window.velo.microsoftEnabled = () => fetch(`${API}/v1/web/microsoft/config`, { cache: "no-store" }).then((r) => (r.ok ? r.json() : { enabled: false }))
	.then((c) => !!c.enabled).catch(() => false);
window.velo.signInMicrosoft = async (returnTo) => {
	const back = returnTo || location.pathname + location.search + location.hash;
	const res = await fetch(`${API}/v1/web/microsoft/start`, { method: "POST", headers: { "Content-Type": "application/json", Accept: "application/json" },
		body: JSON.stringify({ returnTo: back.replace(/#signin$/, "") }), credentials: "omit", cache: "no-store" });
	const data = await res.json().catch(() => ({}));
	if (!res.ok || !data.url) throw new Error(data.error || "Microsoft sign-in isn't available right now - try again in a moment.");
	// localStorage (not sessionStorage): phones sometimes come back from Microsoft in a new tab. Ten minutes, like the server's.
	try { localStorage.setItem("velo.ms.state", JSON.stringify({ state: data.state, until: Date.now() + 600000 })); } catch (e) { /* the callback then asks to start again */ }
	location.assign(data.url);
};

// ---- R-Shift showcase leans towards the pointer ----
$$(".tilt-big").forEach((frame) => {
	if (!finePointer || reduceMotion) return;
	const host = frame.parentElement;
	host.addEventListener("pointermove", (e) => {
		const r = host.getBoundingClientRect();
		host.style.setProperty("--try", (((e.clientX - r.left) / r.width - 0.5) * 8).toFixed(2) + "deg");
		host.style.setProperty("--trx", (4 - ((e.clientY - r.top) / r.height - 0.5) * 6).toFixed(2) + "deg");
	});
	host.addEventListener("pointerleave", () => { host.style.removeProperty("--try"); host.style.removeProperty("--trx"); });
});

// ---- Welcome coins for new players: hidden once the server says the offer is over ----
(async () => {
	const boxes = $$("[data-launch-gift]");
	if (!boxes.length) return;
	try {
		const r = await fetch(`${API}/v1/store/catalog`);
		if (!r.ok) return;
		const cat = await r.json();
		if (!cat.launchBonus) boxes.forEach((b) => (b.hidden = true));
	} catch (e) { /* offline: keep the static text */ }
})();

// ---- Closing CTA + footer wordmark: rise in with the scroll (transform/opacity only, geometry cached on resize) ----
(() => {
	const cta = $("[data-cta]");
	const bg = $("[data-cta-bg]");
	const inner = $("[data-cta-in]");
	const word = $("[data-footer-word]");
	// A red glow follows the pointer inside the letters.
	if (word && finePointer) {
		word.addEventListener("pointermove", (e) => {
			const r = word.getBoundingClientRect();
			word.style.setProperty("--mx", `${(e.clientX - r.left).toFixed(0)}px`);
			word.style.setProperty("--my", `${(e.clientY - r.top).toFixed(0)}px`);
		}, { passive: true });
		word.addEventListener("pointerleave", () => word.style.setProperty("--mx", "-999px"));
	}
	if (reduceMotion) { if (word) word.style.transform = "none"; return; }
	let ctaTop = 0, ctaH = 1, wordTop = 0, docH = 0;
	const measure = () => {
		const y = scrollY;
		if (cta) { const r = cta.getBoundingClientRect(); ctaTop = r.top + y; ctaH = r.height || 1; }
		if (word) wordTop = word.parentNode.getBoundingClientRect().top + y;
		docH = document.documentElement.scrollHeight;
	};
	measure();
	if ("ResizeObserver" in window) new ResizeObserver(() => { measure(); kick(); }).observe(document.body);
	else addEventListener("resize", measure);
	const cl = (v) => Math.max(0, Math.min(1, v));
	window.velo.onFrame((y) => {
		const vh = innerHeight;
		if (cta && ctaH > 1) {
			const k = cl((y + vh - ctaTop) / (ctaH * 0.9));
			if (bg) { bg.style.opacity = (0.15 + k * 0.6).toFixed(3); bg.style.transform = `scale(${(1.25 - k * 0.25).toFixed(4)})`; }
			if (inner) inner.style.transform = `translate3d(0,${((1 - k) * 80).toFixed(1)}px,0)`;
		}
		if (word) {
			const f = cl((y + vh - wordTop) / Math.max(1, Math.min(docH - wordTop, vh * 0.6)));
			word.style.transform = `translate3d(0,${((1 - f) * 40).toFixed(1)}%,0)`;
		}
	});
})();

// ---- Download buttons that pick the visitor's system ([data-dl-auto]) ----
(() => {
	let ua = (navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || navigator.userAgent || "";
	ua = ua.toLowerCase();
	const os = /mac|iphone|ipad/.test(ua) ? "mac" : /linux|x11|cros/.test(ua) && !/android/.test(ua) ? "linux" : "win";
	document.documentElement.dataset.os = os; // CSS hides the detected system from the "other systems" choices
	$$("[data-dl-auto]").forEach((a) => {
		const href = a.getAttribute(`data-dl-${os}`);
		if (href) a.href = href;
		a.setAttribute("data-download", os === "win" ? "windows" : os);
		const label = a.querySelector("[data-dl-label]");
		if (label) label.textContent = `Download for ${os === "mac" ? "macOS" : os === "linux" ? "Linux" : "Windows"}`;
	});
})();

// ---- Windows download: the download starts as usual, and a short guide opens for when Smart App Control blocks the
// installer (the owner's 16 s screen recording, muted, looping). Every link to a Windows .exe gets it. ----
(() => {
	let dlg = null;
	const build = () => {
		const video = el("video", { class: "sac-video", muted: true, loop: true, playsinline: true, controls: true, preload: "metadata",
			poster: "/assets/guides/smart-app-control-poster.webp", width: "1280", height: "720", "aria-label": "Turning off Smart App Control in Windows Security" },
		el("source", { src: "/assets/guides/smart-app-control.webm", type: "video/webm" }),
		el("source", { src: "/assets/guides/smart-app-control.mp4", type: "video/mp4" }));
		video.muted = true;
		const again = el("a", { class: "btn btn-sm", href: "#" }, "Download again");
		const close = () => dlg.close();
		dlg = el("dialog", { class: "sac", "aria-labelledby": "sac-h" },
			el("button", { type: "button", class: "sac-x", "aria-label": "Close", onclick: close }, "×"),
			el("div", { class: "sac-copy" },
				el("span", { class: "eyebrow" }, "Your download has started"),
				el("h2", { id: "sac-h" }, "Windows blocked the installer?"),
				el("p", {}, "Smart App Control on Windows 11 can stop new apps that aren't in Microsoft's list yet. If it blocks Velo Client, switch it off like in the video:"),
				el("ol", { class: "sac-steps" },
					el("li", {}, el("span", {}, "Open ", el("b", {}, "Windows Security"), " from the Start menu.")),
					el("li", {}, el("span", {}, el("b", {}, "App & browser control"), " → ", el("b", {}, "Smart App Control settings"), ".")),
					el("li", {}, el("span", {}, "Choose ", el("b", {}, "Off"), " and confirm with ", el("b", {}, "Yes"), ".")),
					el("li", {}, el("span", {}, "Run the installer again."))),
				el("p", { class: "sac-note" }, "Velo Client is open source and every release is scanned on ", el("a", { href: "/#safety" }, "VirusTotal"), "."),
				el("div", { class: "sac-acts" }, el("button", { type: "button", class: "btn btn-primary btn-sm", onclick: close }, "Got it"), again)),
			el("div", { class: "sac-media" }, video));
		dlg.addEventListener("click", (e) => { if (e.target === dlg) close(); }); // the backdrop
		dlg.addEventListener("close", () => { video.pause(); document.documentElement.classList.remove("sac-open"); });
		dlg._again = again;
		dlg._video = video;
		document.body.append(dlg);
	};
	document.addEventListener("click", (e) => {
		const a = e.target.closest && e.target.closest("a[href]");
		if (!a || e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
		if (!/\.exe(?:$|[?#])/i.test(a.href) || (dlg && dlg.contains(a))) return;
		// let the navigation start the download first, then show the guide
		setTimeout(() => {
			if (!dlg) build();
			dlg._again.href = a.href;
			if (dlg.open) return;
			dlg.showModal();
			document.documentElement.classList.add("sac-open");
			if (!reduceMotion) dlg._video.play().catch(() => {});
		}, 120);
	});
})();

// ---- Zoom: [data-zoom] screenshots fly from their card to a large view; a click, Esc or Enter flies them back ----
(() => {
	const items = $$("[data-zoom]");
	if (!items.length) return;
	let openBox = null;
	const open = (item) => {
		if (openBox) return;
		const src = item.tagName === "IMG" ? item : $("img", item);
		if (!src) return;
		const from = (item.querySelector(".m-shot") || src).getBoundingClientRect();
		const box = el("div", { class: "zoom", role: "dialog", "aria-modal": "true", "aria-label": src.alt || "Screenshot" });
		const img = el("img", { src: src.currentSrc || src.src, alt: src.alt || "" });
		const cap = item.querySelector("figcaption");
		const text = cap ? [...cap.children].map((n) => n.textContent.trim().replace(/\.$/, "")).join(": ") : src.alt || "";
		box.append(img, el("p", {}, text));
		document.body.append(box);
		window.velo.lockScroll(true);
		const ar = src.naturalWidth && src.naturalHeight ? src.naturalWidth / src.naturalHeight : from.width / from.height;
		const W = Math.min(innerWidth * 0.92, innerHeight * 0.84 * ar);
		const H = W / ar;
		const L = (innerWidth - W) / 2, T = (innerHeight - H) / 2 - 12;
		Object.assign(img.style, { left: `${L}px`, top: `${T}px`, width: `${W}px`, height: `${H}px` });
		const back = () => `translate(${from.left - L}px,${from.top - T}px) scale(${from.width / W},${from.height / H})`;
		img.style.transform = back();
		const full = item.getAttribute("data-full");
		if (full) { const hi = new Image(); hi.onload = () => { img.src = full; }; hi.src = full; }
		requestAnimationFrame(() => requestAnimationFrame(() => { box.classList.add("open"); img.style.transform = "none"; }));
		const close = () => {
			removeEventListener("keydown", key);
			box.classList.remove("open");
			img.style.transform = back();
			window.velo.lockScroll(false);
			setTimeout(() => { box.parentNode && box.parentNode.removeChild(box); openBox = null; item.focus({ preventScroll: true }); }, reduceMotion ? 0 : 480);
		};
		const key = (e) => { if (e.key === "Escape" || e.key === "Enter" || e.key === " ") { e.preventDefault(); close(); } };
		box.addEventListener("click", close);
		setTimeout(() => addEventListener("keydown", key), 0); // not the keydown that opened it
		openBox = box;
	};
	items.forEach((item) => {
		item.tabIndex = 0;
		item.setAttribute("role", "button");
		const label = item.querySelector("h3") || $("img", item);
		if (label) item.setAttribute("aria-label", `Enlarge: ${label.textContent || label.alt || "screenshot"}`);
		item.addEventListener("click", () => { if (!item.closest(".dragging")) open(item); });
		item.addEventListener("keydown", (e) => { if ((e.key === "Enter" || e.key === " ") && !openBox) { e.preventDefault(); open(item); } });
	});
})();

// ---- Smooth wheel scrolling (desktop mouse wheels only): each notch glides to its target with an expo-out curve (~1.1 s).
// Trackpads and touch keep their own native momentum; reduced motion keeps the plain scroll. The page really scrolls
// (window.scrollTo), so every scroll-linked effect reads the smoothed position in the same frame loop. ----
(() => {
	if (reduceMotion || !finePointer) return;
	const DURATION = 1100;
	let from = 0, to = 0, start = 0, running = false, lastSet = -1;
	const maxY = () => document.documentElement.scrollHeight - innerHeight;
	const ease = (t) => (t >= 1 ? 1 : 1 - Math.pow(2, -10 * t));
	const stop = () => { running = false; };
	const step = (now) => {
		if (!running) return;
		if (lastSet >= 0 && Math.abs(scrollY - lastSet) > 3) { running = false; return; } // something else scrolled (keys, anchors)
		const t = Math.min(1, (now - start) / DURATION);
		const y = Math.round(from + (to - from) * ease(t));
		if (y !== Math.round(scrollY)) window.scrollTo({ top: y, behavior: "instant" });
		lastSet = scrollY;
		if (t < 1) requestAnimationFrame(step); else running = false;
	};
	// A real mouse wheel: line mode, or big integer steps with nothing sideways. Trackpads send small fractional deltas.
	const isWheel = (e) => e.deltaMode === 1 || (e.deltaX === 0 && Math.abs(e.deltaY) >= 50 && Number.isInteger(e.deltaY));
	// Anything under the pointer that scrolls by itself keeps the wheel (rails, dialogs, the video row's sideways wheel).
	const scrollsItself = (node, dy) => {
		for (let n = node; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
			if (n.matches && n.matches("[role=dialog], dialog, .zoom, .m-vbox, textarea, select, [data-native-scroll]")) return true;
			const st = getComputedStyle(n);
			if (/(auto|scroll)/.test(st.overflowY) && n.scrollHeight > n.clientHeight + 1) {
				if ((dy > 0 && n.scrollTop < n.scrollHeight - n.clientHeight - 1) || (dy < 0 && n.scrollTop > 0)) return true;
			}
		}
		return false;
	};
	addEventListener("wheel", (e) => {
		if (e.defaultPrevented || e.ctrlKey || e.shiftKey || e.metaKey || !isWheel(e)) return;
		if (document.documentElement.classList.contains("scroll-locked")) { e.preventDefault(); return; }
		const dy = e.deltaMode === 1 ? e.deltaY * 40 : e.deltaY;
		if (scrollsItself(e.target, dy)) return;
		e.preventDefault();
		const base = running ? to : scrollY;
		to = Math.max(0, Math.min(maxY(), base + dy));
		from = scrollY;
		start = performance.now();
		lastSet = scrollY;
		if (!running) { running = true; requestAnimationFrame(step); }
	}, { passive: false });
	for (const ev of ["keydown", "pointerdown", "touchstart"]) addEventListener(ev, stop, { passive: true });
})();

// Lightboxes lock the page scroll while open (window.velo.lockScroll(true/false)).
window.velo.lockScroll = (on) => {
	const r = document.documentElement;
	r.classList.toggle("scroll-locked", on);
	r.style.overflow = on ? "hidden" : "";
};

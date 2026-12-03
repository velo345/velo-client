/* Home "Monolith": the VELO intro, the launcher that lifts apart, the sideways game gallery, the video carousel and the
   Velo+ tabs. Scroll effects run in site.js's single frame loop (velo.onFrame) and write transform/opacity only. */
"use strict";
(() => {
	const $ = (s, r = document) => r.querySelector(s);
	const $$ = (s, r = document) => [...r.querySelectorAll(s)];
	const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
	const cl = (v) => Math.max(0, Math.min(1, v));
	const root = document.documentElement;
	const onFrame = (fn) => (window.velo && window.velo.onFrame ? window.velo.onFrame(fn) : addEventListener("scroll", () => fn(scrollY), { passive: true }));

	// ---- Intro, once per session (~2.5 s): dark blocks break away in a wave, VELO filled with the render shows, then the
	// camera flies into the letters. intro-gate.js (in <head>) sets intro-play before the first paint. ----
	const word = $("[data-hero-word]");
	const heroImg = $("[data-hero-img]");
	const shade = $(".m-hero-shade");
	const copy = $("[data-hero-copy]");
	try { sessionStorage.setItem("velo.intro", "1"); } catch (e) { /* storage blocked */ }
	if (root.classList.contains("intro-play") && word && !reduce) {
		const D = 1500, FLY = 600; // the fly-in starts while the last blocks are still falling
		const ease = (x) => (x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2);
		const paint = (p) => {
			word.style.transform = `scale(${(1 + Math.pow(p / 0.55, 3) * 14).toFixed(3)})`;
			word.style.opacity = (1 - cl((p - 0.38) / 0.22)).toFixed(3);
			const o = cl((p - 0.38) / 0.22);
			heroImg.style.opacity = o.toFixed(3);
			heroImg.style.transform = `scale(${(1.12 - o * 0.12).toFixed(4)})`;
			shade.style.opacity = o.toFixed(3);
			const c = cl((p - 0.6) / 0.2);
			copy.style.opacity = c.toFixed(3);
			copy.style.transform = `translate3d(0,${((1 - c) * 30).toFixed(1)}px,0)`;
		};
		paint(0);
		const intro = $("[data-intro]");
		const grid = $("[data-intro-grid]");
		if (grid) {
			// Read the viewport once, before any style is written.
			// Only the letters break in: the blocks cover just the word's box, black on the black hero, so the ones over
			// empty space never show and the rest of the page is there at once.
			// The band spans the full width (the web font may not be in yet, so the word's own width can't be trusted)
			// and one block above and below the line box.
			const box = word.firstElementChild.getBoundingClientRect();
			const cell = Math.max(14, Math.round(box.height / 7));
			const cols = Math.ceil(innerWidth / cell), rows = Math.ceil(box.height / cell) + 2;
			const top = box.top + box.height / 2 - (rows * cell) / 2, left = (innerWidth - cols * cell) / 2;
			Object.assign(grid.style, { left: `${left}px`, top: `${top}px`, width: `${cols * cell}px`, height: `${rows * cell}px`, right: "auto", bottom: "auto" });
			grid.style.gridTemplateColumns = `repeat(${cols}, 1fr)`;
			grid.style.gridTemplateRows = `repeat(${rows}, 1fr)`;
			const ox = cols / 2, oy = rows / 2, far = Math.hypot(ox, oy);
			const frag = document.createDocumentFragment();
			for (let y = 0; y < rows; y++) for (let x = 0; x < cols; x++) {
				const i = document.createElement("i");
				i.style.setProperty("--t", `${((Math.hypot(x + 0.5 - ox, y + 0.5 - oy) / far) * 0.5 + Math.random() * 0.08).toFixed(3)}s`);
				i.style.setProperty("--r", `${(Math.random() * 20 - 10).toFixed(1)}deg`);
				i.style.setProperty("--fy", `${(Math.random() * cell * 0.4).toFixed(0)}px`);
				i.style.animationPlayState = "paused";
				frag.append(i);
			}
			grid.append(frag);
		}
		const finish = () => {
			root.classList.remove("intro-play");
			if (intro && intro.parentNode) intro.parentNode.removeChild(intro);
			for (const n of [word, heroImg, shade, copy]) { n.style.opacity = ""; n.style.transform = ""; }
		};
		let t0 = 0;
		const run = (now) => {
			if (!t0) t0 = now + FLY;
			const t = cl((now - t0) / D);
			paint(ease(t) * 0.9 + 0.1 * t);
			if (t < 1) requestAnimationFrame(run); else finish();
		};
		// Start once the render and the display font are in (capped), so the letters never fly into a half-loaded picture or change width mid-ripple.
		const ready = heroImg.complete && heroImg.naturalWidth ? Promise.resolve() : new Promise((r) => { heroImg.addEventListener("load", r, { once: true }); heroImg.addEventListener("error", r, { once: true }); });
		Promise.race([Promise.all([ready, document.fonts ? document.fonts.ready : null]), new Promise((r) => setTimeout(r, 1500))]).then(() => requestAnimationFrame(() => {
			if (intro) intro.classList.add("run");
			if (grid) for (const i of grid.children) i.style.animationPlayState = "";
			requestAnimationFrame(run);
		}));
	} else {
		root.classList.remove("intro-play");
	}

	// ---- Section geometry, measured on resize only ----
	const ex = $("[data-ex]");
	const stack = $("[data-stack]");
	const cuts = $$("[data-cut]");
	const lbls = $$("[data-lbl] li");
	const hz = $("[data-hz]");
	const track = $("[data-track]");
	const cards = $$(".m-card", track || document);
	const cols = cards.map((c) => $(".m-col", c));
	if (reduce) {
		document.querySelectorAll("[data-rs-steps] li, [data-rs-cats] li").forEach((l) => l.classList.add("on"));
		lbls.forEach((l) => l.classList.add("on"));
		cols.forEach((c) => c && (c.style.opacity = "1"));
		return;
	}
	let exTop = 0, exH = 1, hzTop = 0, hzH = 1, vh = innerHeight, vw = innerWidth, trackMax = 0, cardMid = [], cardW = 1;
	const measure = () => {
		const y = scrollY;
		vh = innerHeight; vw = innerWidth;
		if (ex) { const r = ex.getBoundingClientRect(); exTop = r.top + y; exH = r.height; }
		if (hz) { const r = hz.getBoundingClientRect(); hzTop = r.top + y; hzH = r.height; }
		if (track) {
			trackMax = Math.max(0, track.scrollWidth - vw);
			cardMid = cards.map((c) => c.offsetLeft + c.offsetWidth / 2);
			cardW = cards[0] ? cards[0].offsetWidth : 1;
		}
	};
	measure();
	if ("ResizeObserver" in window) new ResizeObserver(() => { measure(); if (window.velo && window.velo.kick) window.velo.kick(); }).observe(document.body);
	else addEventListener("resize", measure);
	const prog = (top, h, y) => cl((y - top) / Math.max(1, h - vh));

	// ---- Launcher: tilts in, then the layer that matches the text lifts out; the base dims under it ----
	let li = -1, lifted = null, lastE = -1;
	const exFrame = (y) => {
		if (!ex || !stack) return;
		if (y + vh < exTop - vh || y > exTop + exH + vh) return; // far away: nothing to do
		const e = prog(exTop, exH, y);
		const ee = cl(e * 3) - cl((e - 0.86) * 7);
		if (Math.abs(ee - lastE) > 0.0005) {
			lastE = ee;
			stack.style.transform = `rotateX(${(ee * 32).toFixed(2)}deg) rotateZ(${(ee * -12).toFixed(2)}deg) scale(${(1 - ee * 0.1).toFixed(4)})`;
		}
		const i = Math.min(3, Math.floor(cl((e - 0.15) / 0.7) * 4));
		const on = ee > 0.6;
		if (i !== li || on !== lifted) {
			li = i; lifted = on;
			stack.classList.toggle("lift", on);
			cuts.forEach((c, k) => c.classList.toggle("hl", on && k === i));
			lbls.forEach((l, k) => l.classList.toggle("on", k === i));
		}
	};

	// ---- In game: the vertical scroll moves the card row sideways; cards lean and gain colour towards the middle ----
	let lastX = -1;
	const hzFrame = (y) => {
		if (!hz || !track) return;
		if (y + vh < hzTop - vh || y > hzTop + hzH + vh) return;
		const x = -prog(hzTop, hzH, y) * trackMax;
		if (Math.abs(x - lastX) < 0.5) return;
		lastX = x;
		track.style.transform = `translate3d(${x.toFixed(1)}px,0,0)`;
		const mid = vw / 2;
		cards.forEach((c, k) => {
			const d = (cardMid[k] + x - mid) / vw;
			c.style.transform = `rotate(${(d * 6).toFixed(2)}deg)`;
			if (cols[k]) cols[k].style.opacity = cl(1 - Math.abs(d) * 2.2).toFixed(2);
		});
	};
	// ---- Right Shift: the clip (open, search, HUD editor), its step and one category at a time follow the scroll ----
	const rs = $("[data-rs]");
	const rsClips = $$("[data-rs-clip]");
	const rsSteps = $$("[data-rs-steps] li");
	const rsCats = $$("[data-rs-cats] li");
	const rsCount = $("[data-rs-count]");
	const rsTotal = rsCount ? Number(rsCount.textContent) || 0 : 0;
	let rsTop = 0, rsH = 1, rsStep = -1, rsCat = -1, rsNear = false, rsShown = -1;
	const rsMeasure = () => { if (rs) { const r = rs.getBoundingClientRect(); rsTop = r.top + scrollY; rsH = r.height; } };
	rsMeasure();
	if ("ResizeObserver" in window && rs) new ResizeObserver(rsMeasure).observe(document.body);
	// A clip's video loads when its step comes up and plays only while it is the one on screen.
	const rsPlay = () => {
		rsClips.forEach((c, k) => {
			const v = c.querySelector("video");
			if (!v || !v.querySelector("source")) return;
			if (k === rsStep && rsNear) {
				if (!v.dataset.loaded) {
					v.dataset.loaded = "1";
					v.querySelectorAll("source[data-src]").forEach((src) => { src.src = src.dataset.src; });
					v.load();
					v.addEventListener("playing", () => v.setAttribute("data-ready", ""), { once: true });
				}
				const pr = v.play();
				if (pr && pr.catch) pr.catch(() => {});
			} else if (!v.paused) v.pause();
		});
	};
	const rsFrame = (y) => {
		if (!rs) return;
		const near = y + vh > rsTop - vh * 0.5 && y < rsTop + rsH + vh * 0.5;
		if (near !== rsNear) { rsNear = near; rsPlay(); }
		if (!near) return;
		const e = prog(rsTop, rsH, y);
		if (rsCount) {
			const n = Math.round(rsTotal * cl(e / 0.12 + 0.05));
			if (n !== rsShown) { rsShown = n; rsCount.textContent = String(n); }
		}
		const step = Math.min(rsClips.length - 1, Math.floor(e * rsClips.length));
		if (step !== rsStep) {
			rsStep = step;
			rsClips.forEach((c, k) => c.classList.toggle("on", k === step));
			rsSteps.forEach((c, k) => c.classList.toggle("on", k === step));
			rsPlay();
		}
		const cat = Math.min(rsCats.length - 1, Math.floor(cl(e * 1.05) * rsCats.length));
		if (cat !== rsCat) { rsCat = cat; rsCats.forEach((c, k) => c.classList.toggle("on", k === cat)); }
	};
	onFrame((y) => { exFrame(y); hzFrame(y); rsFrame(y); });

})();


// ---- Velo+ tabs: [data-tabs] holds the panes, [data-tabs-control] of the same name the buttons ----
(() => {
	const $ = (q, r = document) => r.querySelector(q);
	const $$ = (q, r = document) => [...r.querySelectorAll(q)];
	$$("[data-tabs]").forEach((box) => {
		const control = $(`[data-tabs-control="${box.dataset.tabs}"]`) || box;
		const tabs = $$("[role=tab]", control);
		const panes = $$("[data-pane]", box);
		new IntersectionObserver((es, o) => {
			if (es.some((x) => x.isIntersecting)) { panes.forEach((p) => { p.loading = "eager"; }); o.disconnect(); }
		}, { rootMargin: "600px 0px" }).observe(box);
		let current = 0;
		const show = (i, focus) => {
			if (i === current || !panes[i]) return;
			tabs.forEach((t, k) => t.setAttribute("aria-selected", String(k === i)));
			if (focus) tabs[i].focus();
			panes[current].classList.remove("on");
			panes[i].classList.add("on");
			current = i;
		};
		tabs.forEach((t, i) => {
			t.addEventListener("click", () => show(i));
			t.addEventListener("keydown", (e) => {
				const step = e.key === "ArrowRight" || e.key === "ArrowDown" ? 1 : e.key === "ArrowLeft" || e.key === "ArrowUp" ? -1 : 0;
				if (step) { e.preventDefault(); show((current + step + tabs.length) % tabs.length, true); }
			});
		});
	});
})();

// ---- Videos: live from /v1/videos (the HTML carries a fallback list), snap scroller, arrows, keys, mouse drag, embed lightbox ----
(() => {
	const box = document.querySelector("[data-vids]");
	if (!box) return;
	const prev = document.querySelector("[data-vids-prev]");
	const next = document.querySelector("[data-vids-next]");
	const v = window.velo || {};
	const el = v.el;
	const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
	const fmtViews = (n) => {
		n = Number(n) || 0;
		if (n >= 1e6) return `${(n / 1e6).toFixed(n >= 1e7 ? 0 : 1).replace(/\.0$/, "")}M views`;
		if (n >= 1e3) return `${(n / 1e3).toFixed(n >= 1e4 ? 0 : 1).replace(/\.0$/, "")}K views`;
		return `${n} view${n === 1 ? "" : "s"}`;
	};
	const fmtAge = (iso) => {
		const t = typeof iso === "number" ? iso : Date.parse(iso);
		if (!t) return "";
		const d = Math.max(0, (Date.now() - t) / 864e5);
		if (d < 1) return "today";
		if (d < 2) return "yesterday";
		if (d < 30) return `${Math.floor(d)} days ago`;
		if (d < 365) { const m = Math.floor(d / 30); return `${m} month${m > 1 ? "s" : ""} ago`; }
		const y = Math.floor(d / 365); return `${y} year${y > 1 ? "s" : ""} ago`;
	};
	const fmtDur = (s) => {
		s = Math.round(Number(s) || 0);
		if (!s) return "";
		const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, ss = String(s % 60).padStart(2, "0");
		return h ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`;
	};
	// A thumbnail that can't load (art proxy not there yet) leaves the dark card face with its play button.
	const guard = (img) => {
		const bad = () => img.classList.add("gone");
		if (img.complete && !img.naturalWidth && img.src) bad();
		img.addEventListener("error", bad, { once: true });
	};
	box.querySelectorAll("img").forEach(guard);
	const isShort = (x) => (typeof x.isShort === "boolean" ? x.isShort : /\/shorts\//.test(x.url || "") || (Number(x.duration) > 0 && Number(x.duration) <= 61));
	const cleanTitle = (t) => String(t || "Video").replace(/\s*#shorts?\b/gi, "").trim();
	const card = (x) => {
		const long = !isShort(x);
		const url = x.url || (long ? `https://www.youtube.com/watch?v=${encodeURIComponent(x.id)}` : `https://www.youtube.com/shorts/${encodeURIComponent(x.id)}`);
		const img = x.thumb ? el("img", { src: x.thumb, alt: "", loading: "lazy", decoding: "async", width: long ? 480 : 270, height: long ? 270 : 480 }) : null;
		if (img) guard(img);
		const play = el("span", { class: "m-vc-pl", "aria-hidden": "true" });
		play.innerHTML = '<svg width="20" height="20" viewBox="0 0 24 24" fill="#fff"><path d="M7 4.5v15l13-7.5z"/></svg>';
		const meta = [x.channel, x.views != null ? fmtViews(x.views) : "", fmtAge(x.published)].filter(Boolean).join(" · ");
		return el("a", { class: long ? "m-vc long" : "m-vc", href: url, target: "_blank", rel: "noopener", "data-yt": x.id },
			el("span", { class: "m-vc-th" }, img, play, long ? (fmtDur(x.duration) ? el("span", { class: "m-vc-dur" }, fmtDur(x.duration)) : null) : el("span", { class: "m-vc-tag" }, "Short")),
			el("span", { class: "m-vc-t" }, cleanTitle(x.title)),
			meta ? el("span", { class: "m-vc-m" }, meta) : null);
	};
	const bar = document.querySelector("[data-vids-prog]");
	const arrows = () => {
		const m = box.scrollWidth - box.clientWidth;
		if (prev) prev.disabled = box.scrollLeft < 4;
		if (next) next.disabled = box.scrollLeft > m - 4;
		if (bar) {
			const view = box.clientWidth / Math.max(1, box.scrollWidth);
			const w = Math.max(0.18, Math.min(1, view));
			bar.style.transform = `translate3d(${((m > 0 ? box.scrollLeft / m : 0) * (1 - w) / w * 100).toFixed(1)}%,0,0)`;
			bar.style.width = `${(w * 100).toFixed(1)}%`;
		}
	};
	addEventListener("resize", arrows);
	const load = () => fetch("/v1/videos", { headers: { Accept: "application/json" } })
		.then((r) => (r.ok ? r.json() : Promise.reject(r.status)))
		.then((data) => {
			let list = ((data && data.videos) || []).filter((x) => x && x.id && /^[\w-]{6,20}$/.test(x.id));
			// Our own channel, plus creators' videos only when their title is about Velo.
			list = list.filter((x) => x.own || /velo/i.test(x.title || ""));
			if (!list.length || !el) return;
			box.replaceChildren(...list.map(card));
			box.scrollLeft = 0;
			arrows();
		})
		.catch(() => { /* the fallback list in the HTML stays */ });
	if ("IntersectionObserver" in window) {
		new IntersectionObserver((es, o) => { if (es.some((e) => e.isIntersecting)) { o.disconnect(); load(); } }, { rootMargin: "800px 0px" }).observe(box);
	} else load();
	const step = (dir) => box.scrollBy({ left: dir * Math.max(240, box.clientWidth * 0.8), behavior: reduce ? "auto" : "smooth" });
	if (prev) prev.addEventListener("click", () => step(-1));
	if (next) next.addEventListener("click", () => step(1));
	let arrowQueued = false;
	box.addEventListener("scroll", () => { if (!arrowQueued) { arrowQueued = true; requestAnimationFrame(() => { arrowQueued = false; arrows(); }); } }, { passive: true });
	arrows();
	box.addEventListener("keydown", (e) => {
		if (e.target !== box) return;
		if (e.key === "ArrowRight") { e.preventDefault(); step(1); } else if (e.key === "ArrowLeft") { e.preventDefault(); step(-1); }
	});
	// Mouse drag (touch scrolls natively). A drag never opens the video under the pointer.
	let down = null, moved = false;
	box.addEventListener("pointerdown", (e) => {
		if (e.pointerType !== "mouse" || e.button !== 0) return;
		down = { x: e.clientX, left: box.scrollLeft };
		moved = false;
	});
	addEventListener("pointermove", (e) => {
		if (!down) return;
		const dx = e.clientX - down.x;
		if (!moved && Math.abs(dx) > 6) { moved = true; box.classList.add("dragging"); }
		if (moved) box.scrollLeft = down.left - dx;
	});
	addEventListener("pointerup", () => {
		if (!down) return;
		down = null;
		if (moved) requestAnimationFrame(() => box.classList.remove("dragging"));
	});
	box.addEventListener("dragstart", (e) => e.preventDefault());
	// Click: the video plays right here in a lightbox (youtube-nocookie embed). Ctrl/Cmd/middle click still opens YouTube.
	box.addEventListener("click", (e) => {
		const a = e.target.closest && e.target.closest("a[data-yt]");
		if (!a) return;
		if (moved) { e.preventDefault(); moved = false; return; }
		if (e.ctrlKey || e.metaKey || e.shiftKey || e.button !== 0) return;
		e.preventDefault();
		const id = a.getAttribute("data-yt");
		if (!/^[\w-]{6,20}$/.test(id)) return;
		const z = document.createElement("div");
		z.className = "m-vbox";
		z.setAttribute("role", "dialog");
		z.setAttribute("aria-modal", "true");
		z.setAttribute("aria-label", (a.querySelector(".m-vc-t") || a).textContent.trim());
		z.style.setProperty("--ar", a.classList.contains("long") ? "16/9" : "9/16");
		const f = document.createElement("iframe");
		f.src = `https://www.youtube-nocookie.com/embed/${id}?autoplay=1&rel=0&playsinline=1`;
		f.title = z.getAttribute("aria-label");
		f.allow = "autoplay; encrypted-media; picture-in-picture; fullscreen";
		f.allowFullscreen = true;
		const x = document.createElement("button");
		x.type = "button";
		x.className = "m-vbox-x";
		x.setAttribute("aria-label", "Close video");
		x.textContent = "×";
		z.append(f, x);
		document.body.append(z);
		if (window.velo.lockScroll) window.velo.lockScroll(true);
		requestAnimationFrame(() => z.classList.add("open"));
		x.focus();
		const close = () => {
			z.classList.remove("open");
			if (window.velo.lockScroll) window.velo.lockScroll(false);
			removeEventListener("keydown", esc);
			setTimeout(() => { if (z.parentNode) z.parentNode.removeChild(z); a.focus({ preventScroll: true }); }, reduce ? 0 : 300);
		};
		const esc = (ev) => { if (ev.key === "Escape") close(); };
		z.addEventListener("click", (ev) => { if (ev.target !== f) close(); });
		addEventListener("keydown", esc);
	});
})();

// ---- Cosmetics: a live 3D stage (the Store's own try-on renderer) wearing the newest Store items ----
// three.js + skin3d.js load only when the section comes near. No WebGL / a weak device: the item's picture instead.
(() => {
	const sec = document.querySelector("[data-cos]");
	if (!sec) return;
	const v = window.velo || {};
	const stage = sec.querySelector("[data-cos-stage]");
	const box3d = sec.querySelector("[data-cos-3d]");
	const pic = sec.querySelector("[data-cos-pic]");
	const rail = sec.querySelector("[data-cos-rail]");
	const nameEl = sec.querySelector("[data-cos-name]");
	const typeEl = sec.querySelector("[data-cos-type]");
	const emoteBtn = sec.querySelector("[data-cos-emote]");
	const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
	const kind = (it) => it.type === "wings" ? "Wings" : it.type === "cape" ? "Cloak" : it.type === "emote" ? "Emote"
		: it.slot === "mask" ? "Mask" : it.slot === "neck" ? "Chain" : it.slot === "head" ? "Hat" : "Bodywear";
	const art = (it) => it.files && (it.files.card || it.files.preview) ? v.fileUrl(it.files.card || it.files.preview) : "";
	const webgl = (() => {
		try {
			const c = document.createElement("canvas");
			return !!(c.getContext("webgl2") || c.getContext("webgl"));
		} catch (e) { return false; }
	})();
	const weak = (navigator.deviceMemory && navigator.deviceMemory <= 2) || (navigator.connection && navigator.connection.saveData);
	const use3d = webgl && !weak;
	let items = [], emote = null, current = -1, viewer = null, auto = 0, touched = false, visible = false, emoting = false;

	const loadSkin3d = () => (v.player3d ? Promise.resolve() : new Promise((resolve, reject) => {
		addEventListener("velo:skin3d", resolve, { once: true });
		const s = document.createElement("script");
		s.type = "module";
		s.src = sec.dataset.lazyScript || "/assets/skin3d.js";
		s.onerror = reject;
		document.head.append(s);
	}));

	const show = async (i, user) => {
		if (!items[i]) return;
		if (user) stopAuto();
		current = i;
		const it = items[i];
		rail.querySelectorAll("button").forEach((b, k) => b.setAttribute("aria-selected", String(k === i)));
		nameEl.textContent = it.name;
		typeEl.textContent = kind(it);
		emoting = false;
		if (emoteBtn) emoteBtn.setAttribute("aria-pressed", "false");
		if (viewer) {
			stage.classList.add("swap");
			await new Promise((r) => setTimeout(r, reduce ? 0 : 220));
			if (current !== i) return;
			// cloaks and wings are worn on the back: show the back; masks, chains and hats from the front
			if (viewer.turnTo) viewer.turnTo(it.type === "cape" || it.type === "wings" || (it.type === "wear" && it.slot === "back") ? Math.PI : 0.3);
			await viewer.setItems([it]);
			if (current === i) stage.classList.remove("swap");
		} else if (pic) {
			const url = art(it);
			if (!url) return;
			stage.classList.add("swap");
			const img = new Image();
			img.onload = img.onerror = () => { if (current !== i) return; pic.src = url; pic.alt = it.name; stage.classList.remove("swap"); };
			img.src = url;
		}
	};
	const stopAuto = () => { touched = true; clearInterval(auto); auto = 0; };
	const startAuto = () => {
		if (touched || auto || reduce || items.length < 2) return;
		auto = setInterval(() => { if (visible && !emoting) show((current + 1) % items.length); }, 4200);
	};

	const init = async () => {
		let cat;
		try { cat = await v.cosmetics(); } catch (e) { return; }
		const all = (cat && cat.items) || [];
		const ok = (it) => it && it.inStore !== false && it.files && (
			(it.type === "wings" && it.files.mesh && it.files.texture) || (it.type === "cape" && it.files.gif) || (it.type === "wear" && it.files.mesh && it.files.texture));
		// The catalog lists items oldest first: the newest are at the end.
		const newest = all.filter(ok).reverse();
		items = newest.slice(0, 12);
		// the newest chains too, they sit a little further back in the list
		newest.filter((it) => it.slot === "neck" && !items.includes(it)).slice(0, 2).forEach((it) => items.push(it));
		emote = all.filter((it) => it.type === "emote" && it.files && it.files.anim).pop() || null;
		if (!items.length) return;
		rail.replaceChildren(...items.map((it, i) => {
			const b = v.el("button", { type: "button", role: "option", "aria-selected": "false" },
				v.el("b", {}, it.name), v.el("small", {}, kind(it)));
			b.addEventListener("click", () => show(i, true));
			return v.el("li", {}, b);
		}));
		sec.classList.add("live");
		if (use3d) {
			try {
				await loadSkin3d();
				const meta = v.skinMeta ? await v.skinMeta("Velo2k") : null;
				viewer = await v.player3d(box3d, { skin: v.skinUrl(meta && meta.uuid ? meta.uuid : "Velo2k"), slim: !!(meta && meta.slim), item: null,
					fileUrl: v.fileUrl, emoteAnim: v.emoteAnim, emoteAnchor: v.emoteAnchor, emotePose: v.emotePose, emoteGlyph: v.emoteGlyph,
					auraUrl: (id, layer) => `/assets/auras/${id.replace(/^aura_/, "")}${layer ? "-" + layer : ""}.webp` });
				stage.classList.add("is3d");
				box3d.addEventListener("pointerdown", stopAuto);
				if (!visible) viewer.pause(true);
			} catch (e) {
				viewer = null;
			}
		}
		if (emoteBtn && emote) {
			emoteBtn.hidden = false;
			emoteBtn.querySelector("span").textContent = emote.name;
			if (!viewer) emoteBtn.hidden = true;
			emoteBtn.addEventListener("click", async () => {
				stopAuto();
				if (!viewer) return;
				emoting = !emoting;
				emoteBtn.setAttribute("aria-pressed", String(emoting));
				if (emoting && viewer.turnTo) viewer.turnTo(0.3);
				await viewer.setItem(emoting ? emote : null);
				if (emoting) viewer.restartEmote();
			});
		}
		await show(0);
		startAuto();
	};

	let started = false;
	new IntersectionObserver((es) => {
		visible = es.some((e) => e.isIntersecting);
		if (visible && !started) { started = true; init(); }
		if (viewer) viewer.pause(!visible);
	}, { rootMargin: "300px 0px" }).observe(sec);
})();

/* The web Store: sign in with Microsoft (or a code from the launcher), buy with Velo Coins, coin packs and Velo+ through Tebex. */
"use strict";
(() => {
	const { el, $, $$, cosmeticArt, observeReveals } = window.velo;
	const TOKEN = "velo.web.token";
	const NAME = "velo.web.username";
	const UUID = "velo.web.uuid";
	const LAST = "velo.web.lastName";
	const DEMO_SKIN = "Velo2k";
	const store = { token: null, username: null, uuid: null, wallet: null, catalog: null, cosmetics: null, byId: {} };
	// The WebGL try-on viewer (skin3d.js + three.js, ~700 KB) isn't part of the page load: it's fetched the first time the
	// visitor moves, taps or scrolls (so it's there by the time they open an item), or right away when something needs it.
	let skin3dLoading = null;
	window.velo.loadSkin3d = () => skin3dLoading || (skin3dLoading = window.velo.player3d ? Promise.resolve() : new Promise((resolve) => {
		addEventListener("velo:skin3d", resolve, { once: true });
		const host = document.getElementById("store");
		const s = document.createElement("script");
		s.type = "module";
		s.src = (host && host.dataset.lazyScript) || "/assets/skin3d.js";
		document.head.append(s);
	}));
	const warm = () => {
		for (const ev of ["pointermove", "pointerdown", "keydown", "scroll", "touchstart"]) removeEventListener(ev, warm);
		setTimeout(window.velo.loadSkin3d, 400);
	};
	for (const ev of ["pointermove", "pointerdown", "keydown", "scroll", "touchstart"]) addEventListener(ev, warm, { passive: true, once: true });
	const remember = (k, v) => { try { v === null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch (e) { /* storage blocked */ } };
	const recall = (k) => { try { return localStorage.getItem(k); } catch (e) { return null; } };
	const head = (who, size = 32) => el("img", { class: "head-img", src: window.velo.headUrl(who), alt: "", width: size, height: size, style: `width:${size}px;height:${size}px`,
		onerror: (e) => { e.target.replaceWith(el("span", { class: "avatar", "aria-hidden": "true", style: `width:${size}px;height:${size}px` }, String(who || "?").slice(0, 1).toUpperCase())); } });
	const nf = new Intl.NumberFormat("en-US");
	const coins = (n) => nf.format(n);

	try {
		store.token = localStorage.getItem(TOKEN);
		store.username = localStorage.getItem(NAME);
		store.uuid = localStorage.getItem(UUID);
	} catch (e) { /* private mode: sign-in lasts for this page only */ }

	// ---- API ----
	async function api(path, opts = {}) {
		const headers = { Accept: "application/json" };
		if (opts.body !== undefined) headers["Content-Type"] = "application/json";
		if (store.token && opts.auth !== false) headers.Authorization = "Bearer " + store.token;
		const res = await fetch(path, { method: opts.method || (opts.body !== undefined ? "POST" : "GET"), headers,
			body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined, credentials: "omit", cache: "no-store" });
		const data = await res.json().catch(() => ({}));
		if (res.status === 401 && store.token && opts.auth !== false) {
			signOut(true);
			throw new Error("You were signed out - please sign in again.");
		}
		if (!res.ok) throw Object.assign(new Error(data.error || "Something went wrong (HTTP " + res.status + ")"), { status: res.status });
		return data;
	}

	function toast(text, kind = "ok") {
		const box = $("#toasts");
		const t = el("div", { class: "toast " + kind, role: kind === "err" ? "alert" : "status" }, text);
		box.append(t);
		setTimeout(() => t.remove(), kind === "err" ? 7000 : 4000);
	}

	function confetti(x, y) {
		if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
		const colors = ["#f0353d", "#ff6b73", "#f4b82e", "#ffffff", "#ff9aa0"];
		for (let i = 0; i < 46; i++) {
			const a = Math.random() * Math.PI * 2;
			const d = 120 + Math.random() * 220;
			const p = el("i", { class: "confetti", style: `left:${x}px;top:${y}px;background:${colors[i % colors.length]};--x:${Math.cos(a) * d}px;--y:${Math.sin(a) * d - 120}px;--r:${Math.random() * 720 - 360}deg;animation-delay:${Math.random() * 80}ms` });
			document.body.append(p);
			setTimeout(() => p.remove(), 1600);
		}
	}

	async function busy(button, fn) {
		const old = [...button.childNodes];
		button.disabled = true;
		button.replaceChildren(el("span", { class: "spin" }), "Working…");
		try {
			return await fn();
		} finally {
			button.disabled = false;
			button.replaceChildren(...old);
		}
	}

	function dialog(content, small) {
		const close = el("button", { class: "dlg-close", type: "button", "aria-label": "Close" },
			el("span", { "aria-hidden": "true" }, "✕"));
		const d = el("dialog", { class: small ? "small" : "" }, close, content);
		close.addEventListener("click", () => d.close());
		d.addEventListener("click", (e) => { if (e.target === d) d.close(); });
		d.addEventListener("close", () => d.remove());
		document.body.append(d);
		d.showModal();
		return d;
	}

	// ---- Sign-in (code from the launcher + the invisible bot check) ----
	async function solveChallenge() {
		const c = await api("/v1/web/challenge", { auth: false });
		const enc = new TextEncoder();
		for (let n = 0; n <= c.maxnumber; n++) {
			const digest = await crypto.subtle.digest("SHA-256", enc.encode(c.salt + n));
			const hex = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
			if (hex === c.challenge) return { salt: c.salt, number: n, challenge: c.challenge, signature: c.signature };
		}
		throw new Error("The security check didn't finish - reload the page.");
	}

	function msLogo() {
		const sq = (x, y, c) => { const r = document.createElementNS("http://www.w3.org/2000/svg", "rect"); r.setAttribute("x", x); r.setAttribute("y", y); r.setAttribute("width", "9"); r.setAttribute("height", "9"); r.setAttribute("fill", c); return r; };
		const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
		svg.setAttribute("width", "18"); svg.setAttribute("height", "18"); svg.setAttribute("viewBox", "0 0 19 19"); svg.setAttribute("aria-hidden", "true");
		svg.append(sq(0, 0, "#f25022"), sq(10, 0, "#7fba00"), sq(0, 10, "#00a4ef"), sq(10, 10, "#ffb900"));
		return svg;
	}

	function openSignIn(then) {
		let pow = null;
		const proof = async () => (await (pow || (pow = solveChallenge().catch(() => null)))) || (await solveChallenge());
		const name = el("input", { class: "field-input", placeholder: "Your Minecraft name", autocomplete: "username", maxlength: "16", value: recall(LAST) || "", "aria-label": "Minecraft name" });
		const send = el("button", { class: "btn btn-primary", type: "submit" }, "Send code to my launcher");
		const sent = el("div", { class: "notice", hidden: true });
		const input = el("input", { class: "code-input", inputmode: "numeric", autocomplete: "one-time-code", maxlength: "7", placeholder: "000 000", "aria-label": "Sign-in code", required: true });
		const err = el("div", { class: "error", hidden: true });
		const submit = el("button", { class: "btn btn-primary btn-lg", type: "submit" }, "Sign in");
		const sendForm = el("form", { class: "send-row" }, el("span", { class: "send-head" }, name.value ? head(name.value, 36) : el("span", { class: "avatar", style: "width:36px;height:36px" }, "?")), name, send);
		const codeForm = el("form", { style: "display:grid;gap:12px" }, el("label", { class: "field" }, "The 6-digit code from your launcher", input), submit);
		const launcherBox = el("div", { class: "signin-launcher", hidden: true },
			el("div", { class: "signin-step" }, el("b", {}, "1 · Get a code"),
				el("p", { class: "small" }, "Open the Velo launcher (or keep it open) and send the code there - it pops up right away."),
				sendForm, sent,
				el("p", { class: "mono", style: "font-size:12px" }, "Or in the launcher: Settings › Account › Website sign-in › Get a code.")),
			el("div", { class: "signin-step" }, el("b", {}, "2 · Type it here"), codeForm));
		const msButton = el("button", { class: "btn btn-lg ms-btn", type: "button" }, msLogo(), "Sign in with Microsoft");
		const msBox = el("div", { class: "signin-ms" }, msButton,
			el("p", { class: "small" }, "Use the Microsoft account you play Minecraft with. You sign in on Microsoft's own page - Velo never sees your password."));
		const toLauncher = el("button", { class: "link-btn", type: "button" }, "Sign in with the launcher instead");
		const showLauncher = () => {
			launcherBox.hidden = false;
			msBox.hidden = true;
			toLauncher.hidden = true;
			if (!pow) pow = solveChallenge().catch(() => null);
			setTimeout(() => (name.value ? input : name).focus(), 30);
		};
		toLauncher.addEventListener("click", showLauncher);
		msButton.addEventListener("click", async () => {
			err.hidden = true;
			try {
				await busy(msButton, () => window.velo.signInMicrosoft(location.pathname + location.search));
			} catch (x) {
				err.textContent = x.message;
				err.hidden = false;
			}
		});
		const box = el("div", { class: "dlg-pad" },
			el("h2", {}, "Sign in"),
			el("p", {}, "Purchases and Advent calendar rewards go to the Minecraft account you play with."),
			msBox, launcherBox, err, toLauncher,
			el("p", { class: "mono", style: "font-size:12px" }, "You stay signed in on this browser for 14 days. No cookies, no tracking."));
		window.velo.microsoftEnabled().then((on) => { if (!on) showLauncher(); });
		const d = dialog(box, true);
		setTimeout(() => msButton.focus(), 50);
		let headTimer = 0;
		name.addEventListener("input", () => {
			clearTimeout(headTimer);
			headTimer = setTimeout(() => {
				if (/^[A-Za-z0-9_]{3,16}$/.test(name.value.trim())) sendForm.querySelector(".send-head").replaceChildren(head(name.value.trim(), 36));
			}, 450);
		});
		sendForm.addEventListener("submit", async (e) => {
			e.preventDefault();
			err.hidden = true;
			try {
				await busy(send, async () => {
					const r = await api("/v1/web/request", { auth: false, body: { name: name.value.trim(), pow: await proof() } });
					remember(LAST, r.username);
					sent.textContent = `Sent! Your launcher shows the code now${"\u00a0"}- or as soon as you open it (within 5 minutes). Signed in as ${r.username} there?`;
					sent.hidden = false;
				});
				pow = solveChallenge().catch(() => null);
				input.focus();
			} catch (x) {
				err.textContent = x.message;
				err.hidden = false;
				pow = solveChallenge().catch(() => null);
			}
		});
		input.addEventListener("input", () => {
			const digits = input.value.replace(/\D/g, "").slice(0, 6);
			input.value = digits.length > 3 ? digits.slice(0, 3) + " " + digits.slice(3) : digits;
			if (digits.length === 6) codeForm.requestSubmit();
		});
		codeForm.addEventListener("submit", async (e) => {
			e.preventDefault();
			err.hidden = true;
			try {
				await busy(submit, async () => {
					const r = await api("/v1/web/login", { auth: false, body: { code: input.value.replace(/\s/g, ""), pow: await proof() } });
					store.token = r.token;
					store.username = r.username;
					store.uuid = r.uuid;
					remember(TOKEN, r.token);
					remember(NAME, r.username);
					remember(UUID, r.uuid);
					remember(LAST, r.username);
				});
				d.close();
				toast("Signed in as " + store.username);
				await loadWallet();
				render();
				if (then) then();
			} catch (x) {
				err.textContent = x.message;
				err.hidden = false;
				pow = solveChallenge().catch(() => null);
			}
		});
	}

	function signOut(quiet) {
		const token = store.token;
		store.token = null;
		store.username = null;
		store.uuid = null;
		store.wallet = null;
		remember(TOKEN, null);
		remember(NAME, null);
		remember(UUID, null);
		if (token && !quiet) fetch("/v1/web/logout", { method: "POST", headers: { Authorization: "Bearer " + token } }).catch(() => {});
		renderWallet();
		render();
		const acct = $("[data-account]");
		if (acct) { acct.href = "/store#signin"; acct.querySelector("span").textContent = "Sign in"; }
	}

	async function loadWallet() {
		if (!store.token) return;
		try {
			store.wallet = await api("/v1/store/wallet");
		} catch (e) {
			store.wallet = null;
		}
		try {
			// Velo+ status says whether this account can still start the free trial (never had Velo+).
			store.plusStatus = await api("/v1/plus/status");
		} catch (e) {
			store.plusStatus = null;
		}
		renderWallet();
		renderPlus();
	}

	function renderWallet() {
		const box = $("#wallet");
		if (!store.token || !store.wallet) {
			box.replaceChildren(el("button", { class: "btn btn-primary magnetic", type: "button", onclick: () => openSignIn() }, "Sign in to buy"));
			return;
		}
		const w = store.wallet;
		box.replaceChildren(
			el("span", { class: "coins", title: "Your Velo Coins" }, coins(w.balance)),
			el("button", { class: "who", type: "button", title: "Account", onclick: openAccount },
				head(store.uuid || store.username, 32),
				store.username, w.plus ? el("span", { class: "plus-badge", style: "padding:2px 6px;font-size:10px" }, "+") : null));
		const acct = $("[data-account]");
		if (acct) { acct.href = "/store#account"; acct.querySelector("span").textContent = store.username; }
	}

	function openAccount() {
		const w = store.wallet || { owned: [], balance: 0 };
		const owned = w.owned.map((id) => store.byId[id]).filter(Boolean);
		const out = el("button", { class: "btn", type: "button" }, "Sign out");
		const d = dialog(el("div", { class: "dlg-pad" },
			el("div", { style: "display:flex;gap:14px;align-items:center" }, head(store.uuid || store.username, 56), el("h2", {}, store.username)),
			el("p", {}, `${coins(w.balance)} Velo Coins · ${owned.length} items` + (w.plus ? ` · Velo+ until ${new Date(w.plusUntil).toLocaleDateString()}` : "")),
			owned.length ? el("div", { class: "items", style: "grid-template-columns:repeat(auto-fill,minmax(130px,1fr))" }, owned.map((i) => itemCard(i, 7))) : el("p", {}, "Nothing yet - everything you buy shows up in the Locker in game and in the launcher."),
			el("div", { class: "detail-actions" }, out)), false);
		out.addEventListener("click", () => { signOut(); d.close(); toast("Signed out"); });
	}

	// ---- Catalog ----
	const owns = (id) => !!(store.wallet && store.wallet.owned.includes(id));
	const priceOf = (id) => {
		const c = store.catalog.items.find((i) => i.id === id);
		return c ? { price: c.price, full: c.fullPrice } : null;
	};

	function itemCard(item, k = 9) {
		const p = priceOf(item.id);
		const art = el("span", { class: "art" }, cosmeticArt(item, k));
		if (item.accent && /^#[0-9a-f]{3,8}$/i.test(item.accent)) art.style.setProperty("--accent", item.accent + "55");
		if (owns(item.id)) art.append(el("span", { class: "ribbon owned" }, "OWNED"));
		else if (p && p.full) art.append(el("span", { class: "ribbon" }, "-" + Math.round((1 - p.price / p.full) * 100) + "%"));
		if (item.isNew && !owns(item.id)) art.append(el("span", { class: "ribbon new" + (p && p.full ? " right" : "") }, "NEW"));
		const card = el("button", { class: "card item tilt", type: "button" },
			art,
			el("span", { class: "body" },
				el("b", {}, item.name),
				el("span", { class: "meta" },
					el("span", { class: "kind" }, item.type === "cape" ? "Animated cloak" : item.type === "killfx" ? "Kill effect" : item.type === "wear" ? wearGroup(item) : item.type === "pet" ? "Pet" : item.type === "shield" ? "Shield" : item.type),
					p ? el("span", { class: "price-tag" }, el("i", { class: "coin-dot" }), coins(p.price), p.full ? el("s", {}, coins(p.full)) : null)
						: item.unlock === "discord" ? el("span", { class: "kind" }, "Link Discord") : el("span", { class: "kind" }, "Not for sale"))));
		card.addEventListener("click", () => openItem(item));
		return card;
	}

	function openItem(item) {
		const p = priceOf(item.id);
		const art = el("div", { class: "detail-art" });
		if (item.accent && /^#[0-9a-f]{3,8}$/i.test(item.accent)) art.style.setProperty("--accent", item.accent + "66");
		const stage = el("div", { class: "tryon-stage" });
		const who = el("input", { placeholder: "Any Minecraft name", maxlength: "16", "aria-label": "Try it on another player's skin" });
		const modes = el("div", { class: "seg-mini", role: "group", "aria-label": "Preview" });
		let viewer = null;
		const showArt = () => { if (viewer) { viewer.dispose(); viewer = null; } stage.replaceChildren(cosmeticArt(item, 20, true)); };
		const showSkin = async (name) => {
			const target = name || store.uuid || store.username || DEMO_SKIN;
			stage.replaceChildren(el("span", { class: "hint", style: "position:static" }, "Loading your skin…"));
			try {
				await window.velo.loadSkin3d();
				const meta = await window.velo.skinMeta(target);
				if (!meta || !meta.hasSkin) throw new Error("no skin");
				if (viewer) viewer.dispose();
				stage.replaceChildren();
				viewer = await window.velo.player3d(stage, { skin: window.velo.skinUrl(meta.uuid), slim: meta.slim, item,
					fileUrl: window.velo.fileUrl, emoteAnim: window.velo.emoteAnim, emoteAnchor: window.velo.emoteAnchor,
					emotePose: window.velo.emotePose, emoteGlyph: window.velo.emoteGlyph, auraUrl: (id, layer) => `/assets/auras/${id.replace(/^aura_/, "")}${layer ? "-" + layer : ""}.webp` });
			} catch (e) {
				stage.replaceChildren(el("span", { class: "hint", style: "position:static" }, "Couldn't load that skin - try another name."));
			}
		};
		const mode = (label, fn) => {
			const b = el("button", { type: "button", "aria-pressed": "false" }, label);
			b.addEventListener("click", () => { modes.querySelectorAll("button").forEach((x) => x.setAttribute("aria-pressed", String(x === b))); fn(); });
			modes.append(b);
			return b;
		};
		const killFx = item.type === "killfx";
		const pet = item.type === "pet";
		const shield = item.type === "shield";
		const noSkin = killFx || pet || shield;
		const skinBtn = noSkin ? null : mode(store.token ? "On my skin" : "On a skin", () => showSkin(who.value.trim()));
		const artBtn = mode(killFx ? "Play" : pet || shield ? "Turn around" : "Item", showArt);
		who.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); if (skinBtn) skinBtn.click(); } });
		const bar = el("div", { class: "tryon-bar" }, pet || shield ? null : modes, noSkin ? null : who);
		art.append(stage, bar, noSkin ? null : el("span", { class: "hint tryon-hint" }, "Drag to turn"));
		// dances come with music: play it here too (the game plays it at the dancer, for everyone around)
		let music = null;
		const credit = el("p", { class: "mono", style: "font-size:12px" });
		if (item.type === "emote") {
			window.velo.emoteAnim(item).then((a) => {
				if (!a.credit) return;
				credit.textContent = "♪ " + a.credit;
				const btn = el("button", { type: "button", class: "music-btn", "aria-pressed": "false" }, "♪ Music");
				btn.addEventListener("click", () => {
					if (music && !music.paused) {
						music.pause();
						btn.setAttribute("aria-pressed", "false");
						return;
					}
					if (!music) {
						music = new Audio(`/assets/emotes/music/${item.id.replace(/^emote_/, "")}.mp3`);
						music.loop = a.loop;
						music.volume = 0.6;
					}
					music.currentTime = 0;
					music.play().then(() => { if (viewer) viewer.restartEmote(); }).catch(() => {});
					btn.setAttribute("aria-pressed", "true");
				});
				bar.append(btn);
			}).catch(() => {});
		}
		// kill effects: the animation from the start, with its sound
		let sound = null;
		let hideSound = null;
		if (killFx) {
			const btn = el("button", { type: "button", class: "music-btn", "aria-pressed": "false" }, "♪ With sound");
			let start = 0;
			btn.addEventListener("click", async () => {
				if (!sound) {
					sound = new Audio(`/assets/killfx/${item.id.replace(/^killfx_/, "")}.mp3`);
					sound.preload = "auto";
				}
				sound.pause();
				const mine = ++start;
				showArt();
				// a fresh copy, so the animation starts from its first frame - and the sound with it, once it's decoded
				const img = stage.querySelector("img");
				if (img) {
					img.src = img.src.split("?")[0] + "?r=" + Date.now();
					try { await img.decode(); } catch (e) { /* plays anyway */ }
				}
				if (mine !== start) return;
				sound.currentTime = 0;
				sound.volume = 0.7;
				// the preview shows the figure for a third of a second before the hit
				setTimeout(() => { if (mine === start && !document.hidden) sound.play().catch(() => {}); }, 330);
			});
			// leaving the tab stops it
			hideSound = () => { if (document.hidden && sound) sound.pause(); };
			document.addEventListener("visibilitychange", hideSound);
			bar.append(btn);
		}
		(skinBtn || artBtn).click();
		const buy = el("button", { class: "btn btn-primary btn-lg", type: "button" });
		const gift = el("button", { class: "btn btn-lg", type: "button" }, "Gift to a friend");
		const coll = (store.cosmetics.collections || []).find((c) => c.id === item.collection);
		const update = () => {
			if (owns(item.id)) {
				buy.replaceChildren(item.type === "emote" ? "Owned - it's on your emote wheel (B)" : killFx ? "Owned - equip it in the Store, in game or in the launcher" : pet ? "Owned - take it out in the Locker" : "Owned - equip it in the Locker");
				buy.disabled = true;
			} else if (!p) {
				buy.replaceChildren(item.unlock === "discord" ? "Free when you link Discord" : "Not for sale right now");
				buy.disabled = true;
			} else {
				buy.disabled = false;
				buy.replaceChildren(store.token ? `Buy for ${coins(p.price)} coins` : "Sign in to buy");
			}
			gift.hidden = !p;
		};
		update();
		const d = dialog(el("div", { class: "detail" }, art, el("div", { class: "detail-body" },
			el("span", { class: "eyebrow" }, item.type === "cape" ? "Animated cloak" : item.type === "aura" ? "Aura" : item.type === "emote" ? "Emote" : killFx ? "Kill effect" : item.type === "wear" ? wearGroup(item) : pet ? "Pet" : shield ? "Shield" : "3D wings"),
			el("h2", {}, item.name),
			coll ? el("span", { class: "pill" }, coll.name) : null,
			el("p", {}, item.description || ""),
			p ? el("span", { class: "price", style: "font-size:34px" }, el("i", { class: "coin-dot", style: "width:22px;height:22px;margin-right:10px;vertical-align:-2px" }), coins(p.price), p.full ? el("s", { style: "font-size:18px;color:var(--text-3);margin-left:10px" }, coins(p.full)) : null) : null,
			item.availableUntil ? el("p", { class: "mono" }, "Leaves the Store " + new Date(item.availableUntil).toLocaleDateString()) : null,
			el("div", { class: "detail-actions" }, buy, gift),
			el("p", { class: "mono", style: "font-size:12px" }, killFx ? "Plays where your kills fall, with its own sound. Cosmetic only - no gameplay advantage."
				: pet ? "Follows you, does tricks, sits on your shoulder - and you can ride it. Every Velo player sees it. Cosmetic only - no gameplay advantage."
				: shield ? "A skin for the shield you hold and block with. Every Velo player sees it. Cosmetic only - no gameplay advantage."
				: "Every Velo player sees it on you. Cosmetic only - no gameplay advantage."), credit)));
		d.addEventListener("close", () => {
			if (viewer) viewer.dispose();
			if (music) music.pause();
			if (sound) sound.pause();
			if (hideSound) document.removeEventListener("visibilitychange", hideSound);
		});
		const url = new URL(location.href);
		url.searchParams.set("item", item.id);
		history.replaceState(null, "", url);
		d.addEventListener("close", () => { const u = new URL(location.href); u.searchParams.delete("item"); history.replaceState(null, "", u); });
		buy.addEventListener("click", async (e) => {
			if (!store.token) return openSignIn(() => openItem(item));
			const { clientX: x, clientY: y } = e;
			try {
				await busy(buy, async () => {
					store.wallet = await api("/v1/store/buy", { body: { itemId: item.id } });
				});
				confetti(x, y);
				toast(item.name + (item.type === "emote" ? " is yours - hold B in game to play it." : " is yours. Equip it in the Locker."));
				renderWallet();
				render();
				update();
			} catch (x) {
				toast(x.status === 402 ? x.message + ". Get more below." : x.message, "err");
			}
		});
		gift.addEventListener("click", () => {
			if (!store.token) return openSignIn(() => openItem(item));
			d.close();
			openGift(item, p);
		});
	}

	function openGift(item, p) {
		const to = el("input", { placeholder: "Their Minecraft name", "aria-label": "Friend's Minecraft name", required: true, maxlength: "16" });
		const send = el("button", { class: "btn btn-primary btn-lg", type: "submit" }, `Send for ${coins(p.price)} coins`);
		const err = el("div", { class: "error", hidden: true });
		const face = el("span", { class: "send-head" }, el("span", { class: "avatar" }, "?"));
		let t = 0;
		to.addEventListener("input", () => { clearTimeout(t); t = setTimeout(() => { if (/^[A-Za-z0-9_]{3,16}$/.test(to.value.trim())) face.replaceChildren(head(to.value.trim(), 36)); }, 450); });
		const form = el("form", { class: "dlg-pad" }, el("h2", {}, "Gift " + item.name),
			el("p", {}, "It goes straight to their Locker. They need to have used Velo Client before."),
			el("label", { class: "field" }, "Minecraft name", el("span", { class: "send-row", style: "grid-template-columns:auto 1fr" }, face, to)), err, send);
		const d = dialog(form, true);
		form.addEventListener("submit", async (e) => {
			e.preventDefault();
			err.hidden = true;
			try {
				await busy(send, async () => { store.wallet = await api("/v1/store/gift", { body: { itemId: item.id, to: to.value.trim() } }); });
				d.close();
				confetti(innerWidth / 2, innerHeight / 2);
				toast("Gift sent to " + to.value.trim());
				renderWallet();
			} catch (x) {
				err.textContent = x.message;
				err.hidden = false;
			}
		});
	}

	// ---- Rendering ----
	const ui = { search: $("#store-search"), sort: $("#store-sort"), owned: $("#store-owned") };

	function sorted(list) {
		const q = ui.search.value.trim().toLowerCase();
		let out = list.filter((i) => !q || i.name.toLowerCase().includes(q) || (i.description || "").toLowerCase().includes(q) || (i.collection || "").includes(q));
		if (ui.owned.value === "owned") out = out.filter((i) => owns(i.id));
		if (ui.owned.value === "unowned") out = out.filter((i) => !owns(i.id));
		const price = (i) => (priceOf(i.id) || { price: 1e9 }).price;
		if (ui.sort.value === "low") out.sort((a, b) => price(a) - price(b));
		else if (ui.sort.value === "high") out.sort((a, b) => price(b) - price(a));
		else if (ui.sort.value === "name") out.sort((a, b) => a.name.localeCompare(b.name));
		return out;
	}

	// Built in small steps (on-screen parts first, one section per task) so the page never freezes while ~2000 elements
	// go in; a newer render() (search, sort) cancels an unfinished one.
	const HEAD_SLOTS = ["head", "ears", "face", "mask", "headband"];
	const headwear = (item) => HEAD_SLOTS.includes(item.slot);
	const wearGroup = (item) => headwear(item) ? "Headwear" : "Bodywear";
	let renderRun = 0;
	const nextTask = () => new Promise((r) => setTimeout(r, 0));
	async function render() {
		if (!store.catalog) return;
		const run = ++renderRun;
		const shown = store.cosmetics.items.filter((i) => i.inStore || owns(i.id) || i.unlock === "discord");
		// Daily picks
		const daily = $('[data-grid="daily"]');
		daily.replaceChildren(...store.catalog.daily.items.map((id) => store.byId[id]).filter(Boolean).map((i) => itemCard(i, 10)));
		renderCodeBox();
		renderPacks();
		renderPlus();
		// the wearables are two sections: what sits on the head (Headwear) and the other slots (Bodywear)
		for (const type of ["wings", "cape", "aura", "emote", "killfx", "headwear", "wear", "pet", "shield"]) {
			await nextTask();
			if (run !== renderRun) return;
			const grid = $(`[data-grid="${type}"]`);
			if (!grid) continue;
			const list = sorted(shown.filter((i) => type === "headwear" ? i.type === "wear" && headwear(i) : i.type === type && !(type === "wear" && headwear(i))));
			grid.replaceChildren(...(list.length ? list.map((i) => itemCard(i, type === "cape" ? 10 : 9)) : [el("p", { class: "kind" }, "Nothing matches.")]));
		}
		// pets arrive in waves - no empty section (or tab) before the first one is out
		const anyPets = shown.some((i) => i.type === "pet");
		$("#pets").hidden = !anyPets;
		const petTab = $('#store-tabs a[href="#pets"]');
		if (petTab) petTab.hidden = !anyPets;
		// shields the same: nothing shown until the first one is released
		const anyShields = shown.some((i) => i.type === "shield");
		$("#shields").hidden = !anyShields;
		const shieldTab = $('#store-tabs a[href="#shields"]');
		if (shieldTab) shieldTab.hidden = !anyShields;
		await nextTask();
		if (run !== renderRun) return;
		// Bundles
		const bundles = $('[data-grid="bundles"]');
		bundles.replaceChildren(...(store.catalog.bundles.length ? store.catalog.bundles.map(bundleCard) : [el("p", { class: "kind" }, "No bundles right now - check back soon.")]));
		$("#bundles").hidden = !store.catalog.bundles.length;
		store.rendered = true;
	}

	function bundleCard(b) {
		const items = b.items.map((id) => store.byId[id]).filter(Boolean);
		const full = items.reduce((a, i) => a + ((priceOf(i.id) || {}).price || 0), 0);
		const allOwned = items.every((i) => owns(i.id));
		// owning part of it lowers the price by their share (server StoreService.buyBundle: rounded to 10, at least 10)
		const base = (i) => { const p = priceOf(i.id) || {}; return p.full || p.price || 0; };
		const baseAll = items.reduce((a, i) => a + base(i), 0);
		const missing = items.filter((i) => !owns(i.id)).reduce((a, i) => a + base(i), 0);
		const yours = baseAll > 0 && missing > 0 && missing < baseAll ? Math.max(10, Math.round(b.price * missing / baseAll / 10) * 10) : b.price;
		const partly = yours !== b.price;
		const buy = el("button", { class: "btn btn-primary", type: "button", disabled: allOwned }, allOwned ? "Owned" : partly ? `Buy the rest · ${coins(yours)}` : `Buy bundle · ${coins(b.price)}`);
		buy.addEventListener("click", async (e) => {
			if (!store.token) return openSignIn();
			const { clientX: x, clientY: y } = e;
			try {
				await busy(buy, async () => { store.wallet = await api("/v1/store/buy", { body: { itemId: "bundle:" + b.id } }); });
				confetti(x, y);
				toast(b.name + " is yours.");
				renderWallet();
				render();
			} catch (x) { toast(x.message, "err"); }
		});
		return el("article", { class: "card bundle spot" },
			el("span", { class: "eyebrow" }, `Bundle · ${items.length} items`),
			el("h3", { style: "font-size:22px" }, b.name),
			el("p", { style: "margin:0;color:var(--text-2)" }, b.description),
			el("div", { class: "bundle-items" }, items.map((i) => { const a = el("button", { class: "art", type: "button", "aria-label": i.name, style: "border:0;cursor:pointer" }, cosmeticArt(i, 6)); a.onclick = () => openItem(i); return a; })),
			el("div", { style: "display:flex;flex-wrap:wrap;gap:12px;align-items:center;justify-content:space-between" },
				partly ? el("span", { class: "price-tag", style: "font-size:20px" }, el("i", { class: "coin-dot" }), coins(yours), el("s", {}, coins(b.price)))
				: el("span", { class: "price-tag", style: "font-size:20px" }, el("i", { class: "coin-dot" }), coins(b.price), full > b.price ? el("s", {}, coins(full)) : null,
					full > b.price ? el("span", { class: "pill", style: "height:24px;color:#8fe3b6" }, "Save " + Math.round((1 - b.price / full) * 100) + "%") : null),
				buy));
	}

	// Partner codes: ?code=XYZ links or typed in; a valid one takes a few percent off every coin pack (never Velo+).
	const CODE_KEY = "velo.partnerCode";
	function storedCode() {
		try { return localStorage.getItem(CODE_KEY); } catch { return null; }
	}
	function keepCode(code) {
		try { code ? localStorage.setItem(CODE_KEY, code) : localStorage.removeItem(CODE_KEY); } catch { /* private mode */ }
	}
	async function checkCode(input) {
		const code = String(input || "").trim().toUpperCase();
		if (!code) return null;
		return api("/v1/store/code?c=" + encodeURIComponent(code), { auth: false });
	}

	function renderCodeBox() {
		const box = $("[data-code-box]");
		if (!box || store.catalog.partnerCodePercent == null || !store.catalog.checkoutEnabled || (store.catalog.sale && store.catalog.sale.active && store.catalog.sale.coins)) { if (box) box.hidden = true; store.code = null; return; }
		const off = (c) => c.percent > 0 ? c.percent + "% off every coin pack" : "your purchase supports them";
		box.hidden = false;
		const input = el("input", { type: "text", placeholder: "Partner code", maxlength: "24", autocomplete: "off", spellcheck: "false", "aria-label": "Partner code" });
		const apply = el("button", { class: "btn btn-sm", type: "button" }, "Apply");
		const info = el("span", { class: "code-info" });
		const show = () => {
			if (store.code) {
				input.value = store.code.code;
				input.disabled = true;
				apply.textContent = "Remove";
				info.className = "code-info ok";
				info.replaceChildren(el("b", {}, store.code.partner), " · " + off(store.code));
				box.classList.add("applied");
			} else {
				input.disabled = false;
				apply.textContent = "Apply";
				info.className = "code-info";
				info.textContent = "Got a code from a partner server or creator? Enter it here.";
				box.classList.remove("applied");
			}
		};
		const submit = async () => {
			if (store.code) { store.code = null; keepCode(null); input.value = ""; show(); renderPacks(); return; }
			try {
				await busy(apply, async () => { store.code = await checkCode(input.value); });
				keepCode(store.code.code);
				show();
				renderPacks();
				toast(store.code.partner + "'s code applied" + (store.code.percent > 0 ? ": " + store.code.percent + "% off" : ""));
			} catch (x) {
				info.className = "code-info bad";
				info.textContent = x.status === 404 || /exist/.test(x.message) ? "That code doesn't exist." : x.message;
			}
		};
		input.addEventListener("input", () => { input.value = input.value.toUpperCase().replace(/[^A-Z0-9_-]/g, ""); });
		input.addEventListener("keydown", (e) => { if (e.key === "Enter") submit(); });
		apply.addEventListener("click", submit);
		box.replaceChildren(el("span", { class: "code-tag", "aria-hidden": "true" }, "%"), input, apply, info);
		show();
	}

	function renderPacks() {
		const grid = $('[data-grid="packs"]');
		const on = store.catalog.checkoutEnabled;
		const cur = store.catalog.currency || "EUR";
		const money = new Intl.NumberFormat(undefined, { style: "currency", currency: cur });
		const sale = store.catalog.sale && store.catalog.sale.active && store.catalog.sale.coins ? store.catalog.sale : null;
		const percent = !sale && store.code ? store.code.percent || 0 : 0; // a sale and a partner code don't stack
		const priceOf = (pack) => percent ? Math.round(pack.price * (100 - percent)) / 100 : pack.price;
		grid.replaceChildren(...store.catalog.coinPacks.map((pack, i) => {
			const b = el("button", { class: "btn " + (i === 2 ? "btn-primary" : ""), type: "button", disabled: !on }, on ? money.format(priceOf(pack)) : "Opens soon");
			b.addEventListener("click", async () => {
				if (!store.token) return openSignIn();
				try {
					await busy(b, async () => {
						const r = await api("/v1/store/checkout", { body: { packId: pack.id, code: store.code ? store.code.code : null } });
						location.href = r.checkoutUrl;
					});
				} catch (x) { toast(x.message, "err"); }
			});
			return el("article", { class: "card pack spot" + (i === 2 ? " popular" : "") },
				i === 2 ? el("span", { class: "plus-badge", style: "font-size:11px;padding:4px 8px" }, "MOST POPULAR") : null,
				el("i", { class: "coin-dot", style: "width:34px;height:34px" }),
				el("span", { class: "big" }, coins(pack.coins + (pack.bonus || 0))),
				pack.bonus ? el("span", { class: "bonus" }, "+" + coins(pack.bonus) + " bonus") : el("span", { class: "kind" }, "Velo Coins"),
				sale && pack.fullPrice ? el("span", { class: "sale-ribbon" }, "-" + sale.percent + "%") : null,
				el("span", { class: "kind" }, sale && pack.fullPrice ? [el("s", { class: "sale-was" }, money.format(pack.fullPrice)), el("span", { class: "sale-now" }, money.format(pack.price))]
					: percent ? [el("s", {}, money.format(pack.price)), " ", el("span", { class: "code-price" }, money.format(priceOf(pack)))] : money.format(pack.price)), b);
		}));
		$("[data-checkout-note]").textContent = on
			? "Secure checkout by Tebex (our reseller). Coins land on your account right after payment."
			: "Coin purchases open here soon. Until then you can earn coins for free below.";
	}

	function renderPlus() {
		const plus = store.catalog.plus;
		const cur = store.catalog.currency || "EUR";
		if (plus) {
			const fmt = new Intl.NumberFormat(undefined, { style: "currency", currency: cur });
			const price = fmt.format(plus.price);
			$$("[data-plus-price]").forEach((n) => n.replaceChildren(...(plus.fullPrice
				? [el("s", { class: "sale-was" }, fmt.format(plus.fullPrice)), price, el("small", {}, " first month")]
				: [price, el("small", {}, " / month")])));
		}
		const btn = $("[data-plus-buy]");
		const state = $("[data-plus-state]");
		const yearly = $("[data-plus-yearly]");
		const member = store.wallet && store.wallet.plus;
		if (yearly) {
			const show = plus && plus.yearlyPrice > 0 && store.catalog.checkoutEnabled && !member;
			yearly.hidden = !show;
			if (show) {
				const yp = new Intl.NumberFormat(undefined, { style: "currency", currency: cur }).format(plus.yearlyPrice);
				const saved = Math.round(100 - plus.yearlyPrice / ((plus.fullPrice || plus.price) * 12) * 100);
				yearly.textContent = "Yearly · " + yp + (saved > 0 ? " (save " + saved + "%)" : "");
			}
		}
		const w = store.wallet;
		const trialDays = (plus && plus.trialDays) || 0;
		const trial = store.plusStatus && store.plusStatus.trialAvailable;
		if (w && w.plus) {
			btn.textContent = "You have Velo+";
			btn.disabled = true;
			state.textContent = "Active until " + new Date(w.plusUntil).toLocaleDateString();
		} else if (trial || (!store.token && trialDays > 0)) {
			btn.textContent = store.token ? "Start " + trialDays + "-day free trial" : "Sign in for " + trialDays + " days free";
			btn.disabled = false;
			state.textContent = "Free for " + trialDays + " days, once per account · no payment, nothing renews by itself";
		} else if (!store.catalog.checkoutEnabled) {
			btn.textContent = "Opens soon";
			btn.disabled = true;
			state.textContent = "Velo+ checkout opens here soon. Cancel any time once it's live.";
		} else {
			btn.textContent = store.token ? "Get Velo+" : "Sign in to get Velo+";
			btn.disabled = false;
			state.textContent = "Billed monthly by Tebex · cancel any time";
		}
	}
	$("[data-plus-buy]").addEventListener("click", async (e) => {
		if (!store.token) return openSignIn();
		const b = e.currentTarget;
		try {
			if (store.plusStatus && store.plusStatus.trialAvailable && !(store.wallet && store.wallet.plus)) {
				await busy(b, async () => { await api("/v1/plus/trial", { body: {} }); });
				toast("Velo+ is on - restart the game to use it everywhere");
				await loadWallet();
				return;
			}
			await busy(b, async () => { const r = await api("/v1/plus/checkout", { body: {} }); location.href = r.checkoutUrl; });
		} catch (x) { toast(x.message, "err"); }
	});

	const yearlyBtn = $("[data-plus-yearly]");
	if (yearlyBtn) yearlyBtn.addEventListener("click", async (e) => {
		if (!store.token) return openSignIn();
		const b = e.currentTarget;
		try {
			await busy(b, async () => { const r = await api("/v1/plus/checkout", { body: { period: "year" } }); location.href = r.checkoutUrl; });
		} catch (x) { toast(x.message, "err"); }
	});

	// ---- Featured: the top of the Store. A live 3D player wears the featured collection (or, when that one has left the
	// Store, the newest items), with a switcher, the price, Try on and Buy. ----
	let featViewer = null;
	function renderFeatured() {
		const box = $("#featured");
		const all = store.cosmetics.items || [];
		const live = (i) => i.inStore && priceOf(i.id);
		const wearable = (i) => (i.type === "wings" && i.files && i.files.mesh && i.files.texture) || (i.type === "cape" && i.files && i.files.gif)
			|| (i.type === "wear" && i.files && i.files.mesh && i.files.texture) || i.type === "aura" || (i.type === "emote" && i.files && i.files.anim)
			|| i.type === "shield" || i.type === "pet";
		// shields and pets aren't worn by the 3D player: a featured collection of them turns on its own (the item art)
		const onTurntable = (i) => i.type === "shield" || i.type === "pet";
		let coll = (store.cosmetics.collections || []).find((c) => c.id === store.cosmetics.featured);
		let items = coll ? all.filter((i) => i.collection === coll.id && live(i) && wearable(i)) : [];
		if (items.length < 2) {
			// the featured collection is over: the collection of the newest item in the Store instead
			const newest = all.filter((i) => live(i) && wearable(i)).pop();
			coll = newest ? (store.cosmetics.collections || []).find((c) => c.id === newest.collection) || coll : coll;
			items = coll ? all.filter((i) => i.collection === coll.id && live(i) && wearable(i)) : [];
		}
		// newest first, at most eight
		let shown = (items.length ? items : all.filter((i) => live(i) && wearable(i))).slice(-8).reverse();
		// all on the turntable, or all on the player - a mixed list keeps only what the player can wear
		if (!shown.every(onTurntable)) shown = shown.filter((i) => !onTurntable(i));
		if (!shown.length) { box.hidden = true; return; }
		const flat = shown.every(onTurntable);
		const kindOf = (i) => i.type === "shield" ? "Shield" : i.type === "pet" ? "Pet" : i.type === "cape" ? "Cloak" : i.type === "wear" ? wearGroup(i) : i.type === "aura" ? "Aura" : i.type === "emote" ? "Emote" : "Wings";
		const stage = el("div", { class: "feat-stage" });
		const pic = el("div", { class: "feat-pic" });
		stage.append(pic, el("span", { class: "hint feat-hint" }, "Drag to turn"));
		const name = el("h2", { class: "feat-name" });
		const kind = el("span", { class: "feat-kind" });
		const desc = el("p", { class: "feat-desc" });
		const price = el("span", { class: "feat-price" });
		const tryBtn = el("button", { class: "btn", type: "button" }, "Try on");
		const buyBtn = el("button", { class: "btn btn-red feat-buy", type: "button" }, "Buy");
		const rail = el("div", { class: "feat-rail", role: "listbox", "aria-label": "Items in this collection" });
		let current = 0, auto = 0, touched = false;
		const stop = () => { touched = true; clearInterval(auto); };
		const show = async (k, user) => {
			if (user) stop();
			current = k;
			const it = shown[k];
			const p = priceOf(it.id);
			rail.querySelectorAll("button").forEach((b, j) => b.setAttribute("aria-selected", String(j === k)));
			name.textContent = it.name;
			kind.replaceChildren(it.isNew ? el("b", { class: "new-chip" }, "NEW") : "", kindOf(it));
			desc.textContent = it.description || "";
			price.replaceChildren(owns(it.id) ? "Owned" : p ? el("span", {}, el("i", { class: "coin-dot" }), " ", coins(p.price), p.full ? el("s", {}, " " + coins(p.full)) : null) : "");
			buyBtn.textContent = owns(it.id) ? "Owned" : "Buy";
			buyBtn.disabled = owns(it.id);
			if (featViewer) {
				stage.classList.add("swap");
				await new Promise((r) => setTimeout(r, 200));
				if (current !== k) return;
				if (featViewer.turnTo) featViewer.turnTo(it.type === "cape" || it.type === "wings" ? Math.PI : 0.3);
				if (it.type === "emote" || it.type === "aura") { await featViewer.setItems([]); await featViewer.setItem(it); if (it.type === "emote") featViewer.restartEmote(); }
				else await featViewer.setItems([it]);
				if (current === k) stage.classList.remove("swap");
			} else {
				pic.replaceChildren(cosmeticArt(it, 14, true));
			}
		};
		shown.forEach((it, k) => {
			const p = priceOf(it.id);
			const b = el("button", { type: "button", role: "option", "aria-selected": "false" },
				el("span", { class: "feat-thumb" }, cosmeticArt(it, 4)),
				el("span", { class: "feat-rail-text" }, el("b", {}, it.isNew ? el("i", { class: "new-chip" }, "NEW") : null, it.name), el("small", {}, p ? coins(p.price) : kindOf(it))));
			b.addEventListener("click", () => show(k, true));
			rail.append(b);
		});
		tryBtn.addEventListener("click", () => openItem(shown[current]));
		buyBtn.addEventListener("click", () => {
			const it = shown[current];
			if (!store.token) return openSignIn(() => openItem(it));
			openItem(it);
		});
		const anchor = (t) => t === "shield" ? "#shields" : t === "pet" ? "#pets" : t === "cape" ? "#capes" : t === "aura" ? "#auras" : t === "emote" ? "#emotes" : t === "wear" ? "#wear" : "#wings";
		box.replaceChildren(el("div", { class: "feat" },
			stage,
			el("div", { class: "feat-info" },
				el("span", { class: "eyebrow" }, coll ? (coll.tag || "Featured collection") : "New in the Store"),
				el("p", { class: "feat-coll" }, coll ? coll.name : "Newest"),
				el("div", { class: "feat-now" }, name, kind),
				desc,
				el("div", { class: "feat-buyrow" }, price, el("div", { class: "feat-btns" }, tryBtn, buyBtn)),
				rail,
				el("a", { class: "feat-all", href: anchor(shown[0].type) }, "Shop the whole collection →"))));
		show(0);
		if (flat) {
			if (!matchMedia("(prefers-reduced-motion: reduce)").matches && shown.length > 1) {
				pic.addEventListener("pointerdown", stop);
				auto = setInterval(() => { if (!document.hidden && !touched) show((current + 1) % shown.length); }, 4500);
			}
			return;
		}
		// The 3D player: loaded when the Store is open anyway (skin3d is already warming up), the item art until then.
		(async () => {
			try {
				const c = document.createElement("canvas");
				if (!(c.getContext("webgl2") || c.getContext("webgl"))) return;
				await window.velo.loadSkin3d();
				const meta = await window.velo.skinMeta(store.uuid || store.username || DEMO_SKIN);
				if (!meta || !meta.hasSkin) return;
				pic.replaceChildren();
				featViewer = await window.velo.player3d(pic, { skin: window.velo.skinUrl(meta.uuid), slim: meta.slim, item: null,
					fileUrl: window.velo.fileUrl, emoteAnim: window.velo.emoteAnim, emoteAnchor: window.velo.emoteAnchor,
					emotePose: window.velo.emotePose, emoteGlyph: window.velo.emoteGlyph, auraUrl: (id, layer) => `/assets/auras/${id.replace(/^aura_/, "")}${layer ? "-" + layer : ""}.webp` });
				stage.classList.add("is3d");
				pic.addEventListener("pointerdown", stop);
				new IntersectionObserver((es) => featViewer && featViewer.pause && featViewer.pause(!es.some((e) => e.isIntersecting))).observe(stage);
				await show(current);
				if (!touched && !matchMedia("(prefers-reduced-motion: reduce)").matches && shown.length > 1) auto = setInterval(() => { if (!document.hidden) show((current + 1) % shown.length); }, 4500);
			} catch (e) { /* keeps the item art */ }
		})();
	}

	function dailyCountdown() {
		const n = $("[data-daily-ends]");
		const tick = () => {
			const ms = store.catalog.daily.endsAt - Date.now();
			if (ms <= 0) { n.textContent = "new picks are here - refresh"; return; }
			const hrs = Math.floor(ms / 3.6e6), m = Math.floor((ms % 3.6e6) / 6e4), s = Math.floor((ms % 6e4) / 1000);
			n.textContent = `refreshes in ${hrs}h ${String(m).padStart(2, "0")}m ${String(s).padStart(2, "0")}s`;
		};
		tick();
		setInterval(tick, 1000);
	}

	// Tabs follow the section you're looking at.
	const tabs = [...$$("#store-tabs a")];
	const tabBar = $("#store-tabs");
	const edge = () => {
		tabBar.classList.toggle("overflows", tabBar.scrollWidth > tabBar.clientWidth + 1);
		tabBar.classList.toggle("at-end", tabBar.scrollLeft + tabBar.clientWidth >= tabBar.scrollWidth - 2);
	};
	tabBar.addEventListener("scroll", edge, { passive: true });
	addEventListener("resize", edge);
	new MutationObserver(edge).observe(tabBar, { subtree: true, attributes: true, attributeFilter: ["hidden"] });
	edge();
	const spy = new IntersectionObserver((entries) => {
		for (const e of entries) {
			if (!e.isIntersecting) continue;
			tabs.forEach((t) => t.classList.toggle("on", t.getAttribute("href") === "#" + e.target.id));
			// keep the active tab visible when the bar scrolls (only the bar moves, never the page)
			const on = tabs.find((t) => t.classList.contains("on"));
			if (on && tabBar.scrollWidth > tabBar.clientWidth) {
				const left = on.offsetLeft - tabBar.offsetLeft, right = left + on.offsetWidth;
				if (left < tabBar.scrollLeft || right > tabBar.scrollLeft + tabBar.clientWidth) tabBar.scrollTo({ left: left - 24, behavior: "smooth" });
			}
		}
	}, { rootMargin: "-30% 0px -60% 0px" });
	$$(".store-section").forEach((s) => spy.observe(s));
	if (tabs[0]) tabs[0].classList.add("on");

	ui.search.addEventListener("input", () => render());
	ui.sort.addEventListener("change", () => render());
	ui.owned.addEventListener("change", () => render());

	// ---- Start ----
	(async () => {
		try {
			const [catalog, cosmetics] = await Promise.all([api("/v1/store/catalog", { auth: false }), window.velo.cosmetics()]);
			store.catalog = catalog;
			store.cosmetics = cosmetics;
			cosmetics.items.forEach((i) => (store.byId[i.id] = i));
			const linked = new URLSearchParams(location.search).get("code") || storedCode();
			if (linked && catalog.partnerCodePercent != null) {
				try { store.code = await checkCode(linked); keepCode(store.code.code); } catch { keepCode(null); }
			}
			await loadWallet();
			renderWallet();
			renderFeatured();
			render();
			dailyCountdown();
			const params = new URLSearchParams(location.search);
			if (params.get("item") && store.byId[params.get("item")]) openItem(store.byId[params.get("item")]);
			if (location.hash === "#signin" && !store.token) openSignIn();
			if (location.hash === "#account" && store.token) openAccount();
			if (params.get("checkout") === "done") toast("Thanks! Your purchase is on its way to your account.");
		} catch (e) {
			$("#featured").replaceChildren(el("div", { class: "error" }, "The Store couldn't load right now (" + e.message + "). Try again in a minute - or buy in the launcher."));
		}
	})();
	// Section tabs: the grids are still being built (and sections off screen are only placeholders until drawn), so a
	// plain #anchor jump lands where the section *was*. Jump, then keep correcting until it has stayed put for a moment.
	let jumpRun = 0;
	function jumpTo(id, smooth) {
		const target = document.getElementById(id);
		if (!target || target.hidden) return false;
		const run = ++jumpRun;
		// everything above the target gets its real height now (a skipped section only counts as a 720px placeholder and
		// grows when the scroll passes it - on phones by thousands of pixels, so the target ran away)
		for (let n = target.previousElementSibling; n; n = n.previousElementSibling) if (n.classList.contains("store-section")) n.classList.add("cv-off");
		const pad = parseFloat(getComputedStyle(target).scrollMarginTop) || 140;
		const want = () => Math.max(0, scrollY + target.getBoundingClientRect().top - pad);
		scrollTo({ top: want(), behavior: smooth ? "smooth" : "auto" });
		let still = 0, frames = 0, last = -1;
		const settle = () => {
			if (run !== jumpRun || ++frames > 240) return;
			const off = target.getBoundingClientRect().top - pad;
			const moving = Math.abs(scrollY - last) > 0.5;
			last = scrollY;
			if (!moving) {
				if (Math.abs(off) > 2) { scrollTo({ top: want(), behavior: "auto" }); still = 0; }
				else if (++still > 20) return;
			}
			requestAnimationFrame(settle);
		};
		requestAnimationFrame(settle);
		return true;
	}
	// the person scrolling themselves ends any correction
	const cancelJump = () => { jumpRun++; };
	addEventListener("wheel", cancelJump, { passive: true });
	addEventListener("touchstart", cancelJump, { passive: true });
	// until the first full render the grids are empty: wait for it, then go (and stay) there
	let waitTimer = 0;
	function goWhenReady(id, smooth) {
		clearInterval(waitTimer);
		if (store.rendered) return jumpTo(id, smooth);
		const started = Date.now();
		waitTimer = setInterval(() => {
			if (store.rendered) { clearInterval(waitTimer); jumpTo(id, false); }
			else if (Date.now() - started > 15000) clearInterval(waitTimer);
		}, 100);
		return true;
	}
	$$("#store-tabs a").forEach((a) => a.addEventListener("click", (e) => {
		const id = a.getAttribute("href").slice(1);
		if (!goWhenReady(id, true)) return;
		e.preventDefault();
		history.replaceState(null, "", "#" + id);
	}));
	{
		const id = location.hash.slice(1);
		if (/^[a-z]+$/.test(id) && document.querySelector(`#store-tabs a[href="#${id}"]`)) goWhenReady(id, false);
	}
	$$("[data-signin]").forEach((b) => b.addEventListener("click", () => openSignIn()));
	addEventListener("hashchange", () => {
		if (location.hash === "#signin" && !store.token) openSignIn();
		if (location.hash === "#account" && store.token) openAccount();
	});
})();

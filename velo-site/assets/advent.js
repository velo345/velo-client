/* /advent: the Velo Advent calendar. The server decides which door is today and what is behind it (/v1/advent); a door
   opens once per account and day, whether in the launcher, here or in another tab. */
"use strict";
(() => {
	const { el, $ } = window.velo;
	const DOORS = 24;
	const TOKEN = "velo.web.token";
	const SIGNAL = "velo.advent.opened";
	const grid = $("[data-advent-grid]");
	const side = $("[data-advent-side]");
	const status = $("[data-advent-status]");
	const nf = new Intl.NumberFormat("en-US");
	let calendar = null;
	let opening = false;
	let cosmetics = null;

	const token = () => { try { return localStorage.getItem(TOKEN); } catch (e) { return null; } };
	const userName = () => { try { return localStorage.getItem("velo.web.username"); } catch (e) { return null; } };
	const userUuid = () => { try { return localStorage.getItem("velo.web.uuid"); } catch (e) { return null; } };
	function forget() {
		try { for (const k of [TOKEN, "velo.web.username", "velo.web.uuid"]) localStorage.removeItem(k); } catch (e) { /* storage blocked */ }
	}

	async function api(path, method = "GET") {
		const t = token();
		const res = await fetch(path, { method, headers: Object.assign({ Accept: "application/json" }, t ? { Authorization: "Bearer " + t } : {}),
			credentials: "omit", cache: "no-store" });
		const data = await res.json().catch(() => ({}));
		if (!res.ok) throw Object.assign(new Error(data.error || "Something went wrong (HTTP " + res.status + ")"), { status: res.status });
		return data;
	}

	// The doors hang in a fixed shuffled order (like a real calendar), the same on every visit.
	const order = (() => {
		const a = Array.from({ length: DOORS }, (_, i) => i + 1);
		let s = 24;
		const rnd = () => { s = (s + 0x6d2b79f5) | 0; let t = Math.imul(s ^ (s >>> 15), 1 | s); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
		for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(rnd() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; }
		return a;
	})();

	/** Today's date in Germany (the server's calendar zone) - only used before the server answers or if it can't. */
	function berlinNow() {
		const parts = Object.fromEntries(new Intl.DateTimeFormat("en-GB", { timeZone: "Europe/Berlin", year: "numeric", month: "numeric", day: "numeric",
			hour: "numeric", minute: "numeric", second: "numeric", hourCycle: "h23" }).formatToParts(new Date()).map((p) => [p.type, Number(p.value)]));
		return parts;
	}
	function untilMidnight() {
		const p = berlinNow();
		return 86400 - (p.hour * 3600 + p.minute * 60 + p.second);
	}
	const clock = (secs) => {
		const h = Math.floor(secs / 3600), m = Math.floor((secs % 3600) / 60), s = secs % 60;
		return `${h}h ${String(m).padStart(2, "0")}m ${String(s).padStart(2, "0")}s`;
	};

	// ---- Rewards ----
	const coinArt = () => el("span", { class: "adv-coin", "aria-hidden": "true" });
	const plusArt = () => el("span", { class: "adv-plus", "aria-hidden": "true" }, "+");
	function rewardArt(reward, k = 7) {
		if (!reward) return null;
		if (reward.type === "item") {
			const item = cosmetics && cosmetics.items.find((i) => i.id === reward.id);
			if (item) return el("span", { class: "adv-art" }, window.velo.cosmeticArt(item, k));
			return el("span", { class: "adv-art adv-art-name" }, reward.name);
		}
		return reward.type === "plus" ? plusArt() : coinArt();
	}
	function rewardLine(reward) {
		if (!reward) return "";
		if (reward.type === "coins" && reward.instead) return `${nf.format(reward.amount)} Coins (you already own ${reward.instead})`;
		if (reward.type === "coins") return `${nf.format(reward.amount)} Coins${reward.mystery ? " (mystery)" : ""}`;
		return reward.name;
	}

	// ---- Drawing ----
	function door(day, state, reward) {
		const isToday = state === "today";
		const label = isToday ? `Door ${day}: today - open it` : state === "opened" ? `Door ${day}: ${rewardLine(reward)}` : state === "missed" ? `Door ${day}: missed` : state === "past" ? `Door ${day}` : `Door ${day}: locked`;
		const inside = el("span", { class: "adv-inside" },
			state === "opened" ? [rewardArt(reward), el("span", { class: "adv-reward" }, rewardLine(reward))] : null);
		const leaf = el("span", { class: "adv-leaf", "aria-hidden": "true" },
			el("span", { class: "adv-num" }, String(day)),
			state === "missed" ? el("span", { class: "adv-tag" }, "Missed") : null,
			isToday ? el("span", { class: "adv-tag adv-tag-today" }, "Today") : null);
		const classes = { opened: "adv-door adv-opened", today: "adv-door adv-today", missed: "adv-door adv-missed", past: "adv-door adv-past", locked: "adv-door adv-locked" };
		const node = el(isToday ? "button" : "div", { class: classes[state] || classes.locked, type: isToday ? "button" : null, "aria-label": label, "data-day": day }, inside, leaf);
		if (isToday) node.addEventListener("click", () => openToday(node));
		return el("li", { class: "adv-cell" }, node);
	}

	function stateOf(day, today, opened) {
		if (opened[day]) return "opened";
		if (!today) return "locked";
		if (day === today) return "today";
		return day < today ? "missed" : "locked";
	}

	function drawGrid() {
		const days = {};
		const opened = {};
		let today = 0;
		if (calendar) {
			today = calendar.today || 0;
			for (const d of calendar.days || []) {
				days[d.day] = d;
				if (d.state === "opened") opened[d.day] = d.reward;
			}
		}
		const signedOut = !calendar || calendar.signedOut;
		grid.replaceChildren(...order.map((day) => {
			if (calendar && !signedOut && days[day]) return door(day, days[day].state, days[day].reward);
			// signed out: today's door is shown, but it needs an account to open
			const st = stateOf(day, today, opened);
			return door(day, signedOut && st === "today" ? "today" : st === "missed" && signedOut ? "past" : st, null);
		}));
	}

	function signInButton(text = "Sign in to open") {
		const b = el("button", { class: "btn btn-primary btn-lg", type: "button" }, text);
		b.addEventListener("click", () => signIn(b));
		return b;
	}

	async function signIn(button) {
		if (!(await window.velo.microsoftEnabled())) { location.href = "/store#signin"; return; }
		button.disabled = true;
		try {
			await window.velo.signInMicrosoft("/advent");
		} catch (e) {
			button.disabled = false;
			setStatus(e.message, "err");
		}
	}

	function setStatus(text, kind) {
		status.className = "advent-status" + (kind === "err" ? " advent-status-err" : kind === "ok" ? " advent-status-ok" : "");
		status.textContent = text || "";
	}

	let tick = 0;
	function drawSide() {
		clearInterval(tick);
		const c = calendar || {};
		const name = userName();
		const who = token() && name ? el("div", { class: "adv-who" },
			el("img", { class: "head-img", src: window.velo.headUrl(userUuid() || name), alt: "", width: 28, height: 28 }), el("span", {}, name)) : null;
		const countdown = el("span", { class: "adv-count" });
		const runCountdown = () => {
			const draw = () => { countdown.textContent = clock(untilMidnight()); };
			draw();
			countdownOn = draw;
		};
		if (!c.running) {
			const p = berlinNow();
			const over = p.month === 12 && p.day > 24;
			side.replaceChildren(el("div", { class: "adv-panel" },
				el("b", { class: "adv-big" }, over ? "That's a wrap" : "Opens December 1"),
				el("p", {}, over ? "The 2026 calendar is over - thanks for opening it with us. See you next December." : "The first door opens on December 1 at midnight (German time)."), who));
			return;
		}
		const parts = [];
		// at midnight (German time) the next door becomes today's - whatever this panel shows, redraw from the server
		let countdownOn = null;
		tick = setInterval(() => { if (untilMidnight() >= 86398) refresh(); else if (countdownOn) countdownOn(); }, 1000);
		if (c.signedOut) {
			parts.push(el("b", { class: "adv-big" }, `Door ${c.today} is open today`),
				el("p", {}, "Sign in with the Microsoft account you play Minecraft with to open it."), signInButton(),
				el("a", { class: "link-btn", href: "/store#signin" }, "Sign in with the launcher instead"));
		} else if (c.openedToday) {
			const mine = (c.days || []).find((d) => d.day === c.today);
			parts.push(el("b", { class: "adv-big" }, "Today's door is open"),
				mine && mine.reward ? el("p", {}, "Behind door " + c.today + ": ", el("strong", {}, rewardLine(mine.reward))) : null,
				c.today < DOORS ? el("p", { class: "adv-next" }, "Next door in ", countdown) : el("p", {}, "That was the last door. Merry Christmas!"));
			if (c.today < DOORS) runCountdown();
		} else {
			const open = el("button", { class: "btn btn-primary btn-lg adv-open", type: "button" }, `Open door ${c.today}`);
			open.addEventListener("click", () => openToday(grid.querySelector(".adv-today")));
			parts.push(el("b", { class: "adv-big" }, `Door ${c.today} is waiting`), el("p", {}, "Open it before midnight - missed doors stay shut."), open);
		}
		if (c.preview) parts.push(el("p", { class: "adv-preview" }, "Test calendar (owners only): nothing is granted."));
		const openedCount = (c.days || []).filter((d) => d.state === "opened").length;
		if (!c.signedOut) parts.push(el("p", { class: "adv-streak" }, `${openedCount} of ${DOORS} opened` + (c.perfect && openedCount ? " · no day missed" : "")));
		side.replaceChildren(el("div", { class: "adv-panel" }, who, ...parts));
	}

	function draw() {
		drawGrid();
		drawSide();
	}

	// ---- Loading ----
	async function refresh() {
		if (opening) return;
		if (token()) {
			try {
				calendar = await api("/v1/advent");
				draw();
				return;
			} catch (e) {
				if (e.status === 401) forget();
				else { setStatus("The calendar couldn't load right now (" + e.message + ").", "err"); return; }
			}
		}
		let pub = null;
		try {
			pub = await api("/v1/advent/public");
		} catch (e) {
			// an older server: work it out from the date
			const p = berlinNow();
			pub = p.year === 2026 && p.month === 12 && p.day <= DOORS ? { running: true, today: p.day } : { running: false, today: 0 };
		}
		calendar = { running: !!pub.running, today: pub.today || 0, signedOut: true, days: [] };
		draw();
	}

	// ---- Opening today's door ----
	async function openToday(node) {
		if (!calendar || !calendar.running) return;
		if (calendar.signedOut) {
			const b = side.querySelector(".btn-primary");
			if (b) signIn(b);
			return;
		}
		// one request at a time: double clicks and the side button share this guard; the server does the rest
		if (opening || calendar.openedToday) return;
		opening = true;
		const buttons = [...document.querySelectorAll(".adv-open, .adv-today")];
		buttons.forEach((b) => { b.disabled = true; });
		if (node) node.classList.add("adv-wiggle");
		setStatus("");
		try {
			const res = await api("/v1/advent/open", "POST");
			calendar = res;
			opening = false;
			try { localStorage.setItem(SIGNAL, String(Date.now())); } catch (e) { /* other tabs refresh on focus instead */ }
			draw();
			const opened = grid.querySelector(`[data-day="${res.today}"]`);
			if (opened) {
				opened.classList.add("adv-just");
				const r = opened.getBoundingClientRect();
				confetti(r.left + r.width / 2, r.top + r.height / 2);
			}
			reveal(res.reward);
		} catch (e) {
			opening = false;
			if (e.status === 409) {
				setStatus("Today's door is already open - maybe in the launcher or another tab.", "ok");
				await refresh();
			} else if (e.status === 401) {
				forget();
				setStatus("You were signed out - please sign in again.", "err");
				await refresh();
			} else {
				setStatus(e.message, "err");
				buttons.forEach((b) => { b.disabled = false; });
				if (node) node.classList.remove("adv-wiggle");
			}
		}
	}

	function reveal(reward) {
		if (!reward) return;
		const close = el("button", { class: "dlg-close", type: "button", "aria-label": "Close" }, el("span", { "aria-hidden": "true" }, "✕"));
		const bonus = reward.bonus ? el("div", { class: "adv-bonus" }, el("b", {}, "Perfect calendar bonus"), el("span", {}, rewardLine(reward.bonus))) : null;
		const where = reward.type === "item" ? "It's in your Locker now - in the launcher and in game." : reward.type === "plus" ? "Velo+ is active on your account." : "The coins are in your wallet.";
		const d = el("dialog", { class: "small adv-dialog" }, close, el("div", { class: "dlg-pad adv-reveal" },
			el("span", { class: "eyebrow" }, "Door " + reward.day),
			el("div", { class: "adv-reveal-art" }, rewardArt(reward, 10)),
			el("h2", {}, rewardLine(reward)), el("p", {}, where), bonus,
			el("div", { class: "adv-reveal-actions" }, el("a", { class: "btn", href: "/store" }, "Go to the Store"), el("button", { class: "btn btn-primary", type: "button", onclick: () => d.close() }, "Nice"))));
		close.addEventListener("click", () => d.close());
		d.addEventListener("click", (e) => { if (e.target === d) d.close(); });
		d.addEventListener("close", () => d.remove());
		document.body.append(d);
		d.showModal();
	}

	function confetti(x, y) {
		if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
		const colors = ["#f0353d", "#ff6b73", "#f4b82e", "#ffffff", "#2fbf71"];
		for (let i = 0; i < 46; i++) {
			const a = Math.random() * Math.PI * 2;
			const dist = 120 + Math.random() * 220;
			const p = el("i", { class: "confetti", style: `left:${x}px;top:${y}px;background:${colors[i % colors.length]};--x:${Math.cos(a) * dist}px;--y:${Math.sin(a) * dist - 120}px;--r:${Math.random() * 720 - 360}deg;animation-delay:${Math.random() * 80}ms` });
			document.body.append(p);
			setTimeout(() => p.remove(), 1600);
		}
	}

	// another tab opened the door, or the visitor comes back from the launcher: show what's true now
	addEventListener("storage", (e) => { if (e.key === SIGNAL || e.key === TOKEN) refresh(); });
	document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") refresh(); });

	drawGrid();
	window.velo.cosmetics().then((c) => { cosmetics = c; if (calendar) drawGrid(); }).catch(() => {});
	refresh();
})();

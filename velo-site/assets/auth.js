/* /auth/microsoft/callback: Microsoft sends the browser here with ?code&state (or ?error). The code goes to the Velo server
   (which finishes the Microsoft -> Xbox -> Minecraft sign-in and hands back a web session), then back to where the sign-in began. */
"use strict";
(() => {
	const $ = (s) => document.querySelector(s);
	const params = new URLSearchParams(location.search);
	const code = params.get("code");
	const state = params.get("state");
	const error = params.get("error");
	// the code is one-time, but it still has no business in the history, a bookmark or a screenshot
	history.replaceState(null, "", location.pathname);
	let mine = null;
	try {
		const kept = JSON.parse(localStorage.getItem("velo.ms.state") || "null");
		if (kept && kept.until > Date.now()) mine = kept.state;
		localStorage.removeItem("velo.ms.state");
	} catch (e) { /* storage blocked */ }

	const TITLES = {
		cancelled: "Sign-in cancelled",
		no_minecraft: "No Minecraft on this account",
		child: "Child account",
		no_xbox: "No Xbox profile yet",
		region: "Not available in your region",
		adult_check: "Age check needed",
		banned: "Account banned",
		expired: "This sign-in expired",
	};
	function show(which) {
		for (const s of document.querySelectorAll(".auth-state")) s.hidden = true;
		$(which).hidden = false;
	}
	function fail(kind, message) {
		$("[data-auth-title]").textContent = TITLES[kind] || "That didn't work";
		$("[data-auth-message]").textContent = message;
		// "Try again" with the same Microsoft account makes no sense for these - a different account does
		$("[data-auth-retry]").textContent = kind === "no_minecraft" || kind === "child" ? "Use another account" : "Try again";
		show("[data-auth-error]");
	}
	$("[data-auth-retry]").addEventListener("click", async (e) => {
		const b = e.currentTarget;
		b.disabled = true;
		try {
			await window.velo.signInMicrosoft("/store");
		} catch (x) {
			b.disabled = false;
			$("[data-auth-message]").textContent = x.message;
		}
	});

	if (error) {
		const cancelled = error === "access_denied" || /AADSTS65004|cancel/i.test(params.get("error_description") || "");
		return fail(cancelled ? "cancelled" : "microsoft", cancelled
			? "You closed or declined the Microsoft sign-in. Nothing was changed."
			: "Microsoft couldn't sign you in (" + error.replace(/[^a-z_]/gi, "").slice(0, 40) + "). Try again, or use the launcher instead.");
	}
	if (!code || !state) return fail("expired", "This page only works right after signing in with Microsoft. Start again from the Store.");
	// A callback this tab didn't start (someone sent you a link): never sign in with somebody else's code.
	if (!mine || mine !== state) return fail("expired", "This sign-in wasn't started in this browser. Please start again.");

	(async () => {
		let data = {};
		let ok = false;
		try {
			const res = await fetch("/v1/web/microsoft/finish", { method: "POST", headers: { "Content-Type": "application/json", Accept: "application/json" },
				body: JSON.stringify({ code, state }), credentials: "omit", cache: "no-store" });
			data = await res.json().catch(() => ({}));
			ok = res.ok && data.token;
		} catch (e) {
			data = { error: "Couldn't reach Velo - check your connection and try again." };
		}
		if (!ok) return fail(data.code || "error", data.error || "Something went wrong - please try again.");
		try {
			localStorage.setItem("velo.web.token", data.token);
			localStorage.setItem("velo.web.username", data.username);
			localStorage.setItem("velo.web.uuid", data.uuid);
			localStorage.setItem("velo.web.lastName", data.username);
		} catch (e) {
			return fail("error", "Your browser blocks site storage, so it can't stay signed in. Allow it for velo-client.com and try again.");
		}
		const head = $("[data-auth-head]");
		head.src = "/v1/skins/" + encodeURIComponent(data.uuid) + "/head.png";
		$("[data-auth-name]").textContent = "Signed in as " + data.username;
		show("[data-auth-done]");
		const back = typeof data.returnTo === "string" && data.returnTo.startsWith("/") && !data.returnTo.startsWith("//") ? data.returnTo : "/store";
		setTimeout(() => location.replace(back), 700);
	})();
})();

package net.veloclient.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WebMicrosoftLoginTest {

	/** Microsoft, Xbox Live and Mojang as the happy path answers them; single steps can be swapped for errors. */
	static final class FakeHttp implements WebMicrosoftLogin.Http {
		final List<String> forms = new ArrayList<>();
		WebMicrosoftLogin.Reply token = reply(200, "{\"access_token\":\"ms-at\",\"refresh_token\":\"ms-rt\"}");
		WebMicrosoftLogin.Reply xsts = reply(200, "{\"Token\":\"xsts\",\"DisplayClaims\":{\"xui\":[{\"uhs\":\"hash\"}]}}");
		WebMicrosoftLogin.Reply profile = reply(200, "{\"id\":\"0123456789ABCDEF0123456789abcdef\",\"name\":\"Velo2k\"}");

		static WebMicrosoftLogin.Reply reply(int status, String json) {
			return new WebMicrosoftLogin.Reply(status, JsonParser.parseString(json).getAsJsonObject());
		}

		@Override
		public WebMicrosoftLogin.Reply postForm(String url, String form) {
			forms.add(form);
			return token;
		}

		@Override
		public WebMicrosoftLogin.Reply postJson(String url, JsonObject body) {
			return switch (url) {
				case WebMicrosoftLogin.XBOX_AUTH_URL -> reply(200, "{\"Token\":\"xbl\",\"DisplayClaims\":{\"xui\":[{\"uhs\":\"hash\"}]}}");
				case WebMicrosoftLogin.XSTS_AUTH_URL -> xsts;
				case WebMicrosoftLogin.MC_LOGIN_URL -> reply(200, "{\"access_token\":\"mc-at\"}");
				default -> reply(404, "{}");
			};
		}

		@Override
		public WebMicrosoftLogin.Reply get(String url, String bearer) {
			assertEquals("mc-at", bearer);
			return profile;
		}
	}

	private static Map<String, String> query(String url) {
		Map<String, String> out = new HashMap<>();
		for (String pair : URI.create(url).getRawQuery().split("&")) {
			String[] kv = pair.split("=", 2);
			out.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
		}
		return out;
	}

	private static WebMicrosoftLogin login(FakeHttp http) {
		return new WebMicrosoftLogin(null, null, null, true, http);
	}

	@Test
	void startUsesTheLauncherAppAsPublicClientWithPkce() {
		FakeHttp http = new FakeHttp();
		WebMicrosoftLogin ms = login(http);
		Map<String, String> started = ms.start("/advent");
		assertTrue(started.get("url").startsWith(WebMicrosoftLogin.AUTHORIZE_URL + "?"));
		Map<String, String> q = query(started.get("url"));
		assertEquals(WebMicrosoftLogin.LAUNCHER_CLIENT_ID, q.get("client_id"));
		assertEquals("https://velo-client.com/auth/microsoft/callback", q.get("redirect_uri"));
		assertEquals("XboxLive.signin offline_access", q.get("scope"));
		assertEquals("S256", q.get("code_challenge_method"));
		assertEquals(started.get("state"), q.get("state"));
		assertEquals("/advent", ms.returnOf(started.get("state")));
	}

	@Test
	void finishRedeemsWithTheVerifierAndGivesTheLauncherUuidForm() throws Exception {
		FakeHttp http = new FakeHttp();
		WebMicrosoftLogin ms = login(http);
		Map<String, String> started = ms.start("/store#account");
		String challenge = query(started.get("url")).get("code_challenge");
		var done = ms.finish("the-code", started.get("state"));
		// Same uuid as a launcher/game session for that account (VeloServerApp.normalizeUuid): same wallet, same Advent doors.
		assertEquals(VeloServerApp.normalizeUuid("01234567-89ab-cdef-0123-456789ABCDEF"), done.getKey().uuid());
		assertEquals("Velo2k", done.getKey().username());
		assertEquals("/store#account", done.getValue());
		Map<String, String> form = new HashMap<>();
		for (String pair : http.forms.get(0).split("&")) {
			String[] kv = pair.split("=", 2);
			form.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
		}
		assertEquals("authorization_code", form.get("grant_type"));
		assertEquals("the-code", form.get("code"));
		assertEquals("https://velo-client.com/auth/microsoft/callback", form.get("redirect_uri"));
		assertEquals(challenge, WebMicrosoftLogin.challengeOf(form.get("code_verifier")), "the verifier matches the challenge sent to Microsoft");
		assertFalse(form.containsKey("client_secret"), "public client: no secret");
	}

	@Test
	void aStateWorksOnceEvenWhenTheSignInFailed() throws Exception {
		FakeHttp http = new FakeHttp();
		http.profile = FakeHttp.reply(404, "{\"error\":\"NOT_FOUND\"}");
		WebMicrosoftLogin ms = login(http);
		String state = ms.start("/store").get("state");
		WebMicrosoftLogin.LoginException e = assertThrows(WebMicrosoftLogin.LoginException.class, () -> ms.finish("c", state));
		assertEquals("no_minecraft", e.code);
		http.profile = new FakeHttp().profile;
		assertEquals("expired", assertThrows(WebMicrosoftLogin.LoginException.class, () -> ms.finish("c", state)).code);
		assertEquals("expired", assertThrows(WebMicrosoftLogin.LoginException.class, () -> ms.finish("c", "made-up")).code);
		assertEquals(0, ms.pendingCount());
	}

	@Test
	void xboxAccountProblemsGetTheirOwnMessages() {
		Map<String, String> cases = Map.of("2148916238", "child", "2148916233", "no_xbox", "2148916235", "region", "2148916236", "adult_check", "1", "xbox");
		cases.forEach((xerr, code) -> {
			FakeHttp http = new FakeHttp();
			http.xsts = FakeHttp.reply(401, "{\"Identity\":\"0\",\"XErr\":" + xerr + ",\"Message\":\"\"}");
			WebMicrosoftLogin ms = login(http);
			String state = ms.start("/store").get("state");
			assertEquals(code, assertThrows(WebMicrosoftLogin.LoginException.class, () -> ms.finish("c", state)).code, "XErr " + xerr);
		});
	}

	@Test
	void anUsedOrExpiredCodeAtMicrosoftAsksToStartAgain() {
		FakeHttp http = new FakeHttp();
		http.token = FakeHttp.reply(400, "{\"error\":\"invalid_grant\",\"error_description\":\"AADSTS70008: The code has expired.\"}");
		WebMicrosoftLogin ms = login(http);
		String state = ms.start("/store").get("state");
		assertEquals("expired", assertThrows(WebMicrosoftLogin.LoginException.class, () -> ms.finish("c", state)).code);
	}

	@Test
	void returnPathsStayOnTheSite() {
		assertEquals("/store", WebMicrosoftLogin.safeReturn("https://evil.example/"));
		assertEquals("/store", WebMicrosoftLogin.safeReturn("//evil.example/"));
		assertEquals("/store", WebMicrosoftLogin.safeReturn("/\\evil.example"));
		assertEquals("/store", WebMicrosoftLogin.safeReturn(null));
		assertEquals("/advent", WebMicrosoftLogin.safeReturn("/advent"));
	}

	@Test
	void aSecretAndOwnRedirectComeFromTheEnvironmentWhenSet() throws Exception {
		FakeHttp http = new FakeHttp();
		WebMicrosoftLogin ms = new WebMicrosoftLogin("web-app", "s3cret", "https://example.test/cb", true, http);
		Map<String, String> started = ms.start("/");
		assertEquals("web-app", query(started.get("url")).get("client_id"));
		assertEquals("https://example.test/cb", query(started.get("url")).get("redirect_uri"));
		ms.finish("c", started.get("state"));
		assertTrue(http.forms.get(0).contains("client_secret=s3cret"));
	}
}

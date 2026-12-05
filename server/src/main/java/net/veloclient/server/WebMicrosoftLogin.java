package net.veloclient.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Sign in with Microsoft" on velo-client.com: the OAuth 2.0 authorization-code flow with PKCE against the consumers
 * tenant, finished on the server (Xbox Live -> XSTS -> Minecraft services -> profile), which then opens the same web
 * session the launcher-code sign-in gives.
 *
 * <p>By default it reuses the launcher's Azure app (already approved by Mojang for the Minecraft API) as a public
 * client - no secret: the redirect URI is registered under "Mobile and desktop applications". {@code WEB_MS_CLIENT_ID},
 * {@code WEB_MS_REDIRECT} and (for a confidential web app) {@code WEB_MS_CLIENT_SECRET} override that;
 * {@code WEB_MS_LOGIN=off} turns the button off.
 *
 * <p>Nothing Microsoft or Minecraft hands out is kept: the tokens live only inside {@link #finish} (the refresh token is
 * never read). The state + PKCE verifier sit in memory for 10 minutes and work once.
 */
final class WebMicrosoftLogin {

	static final String LAUNCHER_CLIENT_ID = "6cc50134-1c8d-43dc-9265-e107d0540248";
	static final String DEFAULT_REDIRECT = "https://velo-client.com/auth/microsoft/callback";
	static final String AUTHORIZE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
	static final String TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
	static final String XBOX_AUTH_URL = "https://user.auth.xboxlive.com/user/authenticate";
	static final String XSTS_AUTH_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
	static final String MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
	static final String MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";
	static final String SCOPE = "XboxLive.signin offline_access";
	static final long STATE_TTL_MILLIS = 10 * 60 * 1000;
	private static final int MAX_PENDING = 5000;

	/** A sign-in that went wrong: {@code code} tells the page what to show, {@code message} is for people. */
	static final class LoginException extends Exception {
		final int status;
		final String code;

		LoginException(int status, String code, String message) {
			super(message);
			this.status = status;
			this.code = code;
		}
	}

	/** Who signed in: the Minecraft profile (uuid in the lowercase, dashless form every other session uses). */
	record Profile(String uuid, String username) {
	}

	/** One HTTP answer: status + parsed JSON body (empty object if there was none or it wasn't JSON). */
	record Reply(int status, JsonObject body) {
	}

	/** The outgoing calls, so tests can stand in for Microsoft, Xbox Live and Mojang. */
	interface Http {
		Reply postForm(String url, String form) throws Exception;

		Reply postJson(String url, JsonObject body) throws Exception;

		Reply get(String url, String bearer) throws Exception;
	}

	private record Pending(String verifier, String returnTo, long expiresAtMillis) {
	}

	private final String clientId;
	private final String clientSecret;
	private final String redirectUri;
	private final boolean enabled;
	private final Http http;
	private final SecureRandom random = new SecureRandom();
	private final Map<String, Pending> pending = new ConcurrentHashMap<>();

	WebMicrosoftLogin(String clientId, String clientSecret, String redirectUri, boolean enabled, Http http) {
		this.clientId = clientId == null || clientId.isBlank() ? LAUNCHER_CLIENT_ID : clientId.trim();
		this.clientSecret = clientSecret == null || clientSecret.isBlank() ? null : clientSecret.trim();
		this.redirectUri = redirectUri == null || redirectUri.isBlank() ? DEFAULT_REDIRECT : redirectUri.trim();
		this.enabled = enabled;
		this.http = http;
	}

	/** From the server's environment ({@code /etc/velo/server.env}). */
	static WebMicrosoftLogin fromEnv() {
		String toggle = System.getenv("WEB_MS_LOGIN");
		boolean enabled = toggle == null || !(toggle.equalsIgnoreCase("off") || toggle.equals("0") || toggle.equalsIgnoreCase("false"));
		return new WebMicrosoftLogin(System.getenv("WEB_MS_CLIENT_ID"), System.getenv("WEB_MS_CLIENT_SECRET"), System.getenv("WEB_MS_REDIRECT"),
				enabled, new JdkHttp());
	}

	boolean enabled() {
		return enabled;
	}

	/** A new sign-in: where to send the browser, and the state the page keeps to check the callback is its own. */
	Map<String, String> start(String returnTo) {
		sweep();
		String state = randomToken(32);
		String verifier = randomToken(48);
		pending.put(state, new Pending(verifier, safeReturn(returnTo), System.currentTimeMillis() + STATE_TTL_MILLIS));
		String url = AUTHORIZE_URL
				+ "?client_id=" + enc(clientId)
				+ "&response_type=code"
				+ "&redirect_uri=" + enc(redirectUri)
				+ "&response_mode=query"
				+ "&scope=" + enc(SCOPE)
				+ "&state=" + enc(state)
				+ "&code_challenge=" + enc(challengeOf(verifier))
				+ "&code_challenge_method=S256"
				+ "&prompt=select_account";
		return Map.of("url", url, "state", state);
	}

	/** Where the page goes after signing in: a path on the site, nothing else. */
	static String safeReturn(String returnTo) {
		if (returnTo == null || !returnTo.startsWith("/") || returnTo.startsWith("//") || returnTo.contains("\\") || returnTo.length() > 200
				|| returnTo.chars().anyMatch(c -> c < 0x20 || c == 0x7f)) {
			return "/store";
		}
		return returnTo;
	}

	/** The return path of a sign-in that hasn't finished yet (tests). */
	String returnOf(String state) {
		Pending p = pending.get(state);
		return p == null ? null : p.returnTo();
	}

	/**
	 * Finishes a sign-in with the code Microsoft sent back. The state works once - whatever happens here, it's gone.
	 * Returns the profile and the page to go back to.
	 */
	Map.Entry<Profile, String> finish(String code, String state) throws LoginException {
		Pending p = state == null ? null : pending.remove(state);
		if (p == null || p.expiresAtMillis() < System.currentTimeMillis()) {
			throw new LoginException(400, "expired", "This sign-in expired or was already used - please start again.");
		}
		if (code == null || code.isBlank() || code.length() > 4096) {
			throw new LoginException(400, "bad_request", "Microsoft didn't send a sign-in code - please start again.");
		}
		try {
			String msToken = redeem(code, p.verifier());
			String[] xbl = xboxLive(msToken);
			String[] xsts = xsts(xbl[0]);
			String mcToken = minecraftLogin(xsts[1], xsts[0]);
			return Map.entry(profile(mcToken), p.returnTo());
		} catch (LoginException e) {
			throw e;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new LoginException(503, "network", "The sign-in was interrupted - please try again.");
		} catch (Exception e) {
			System.out.println("[web-ms] sign-in failed: " + e.getClass().getSimpleName());
			throw new LoginException(502, "network", "Couldn't reach Microsoft or Mojang - please try again in a moment.");
		}
	}

	private String redeem(String code, String verifier) throws Exception {
		StringBuilder form = new StringBuilder("grant_type=authorization_code")
				.append("&client_id=").append(enc(clientId))
				.append("&code=").append(enc(code))
				.append("&redirect_uri=").append(enc(redirectUri))
				.append("&code_verifier=").append(enc(verifier))
				.append("&scope=").append(enc(SCOPE));
		if (clientSecret != null) {
			form.append("&client_secret=").append(enc(clientSecret));
		}
		Reply reply = http.postForm(TOKEN_URL, form.toString());
		JsonObject body = reply.body();
		if (reply.status() != 200 || !body.has("access_token")) {
			String error = body.has("error") ? body.get("error").getAsString() : "HTTP " + reply.status();
			String description = body.has("error_description") ? body.get("error_description").getAsString() : "";
			// The AADSTS number says what's wrong without anything secret in it.
			String aadsts = description.matches("(?s)^AADSTS\\d+.*") ? description.substring(0, description.indexOf(':') > 0 ? description.indexOf(':') : Math.min(12, description.length())) : "";
			System.out.println("[web-ms] code redemption failed: " + error + " " + aadsts);
			if ("invalid_grant".equals(error)) {
				throw new LoginException(400, "expired", "This sign-in expired or was already used - please start again.");
			}
			throw new LoginException(502, "microsoft", "Microsoft didn't accept the sign-in (" + (aadsts.isEmpty() ? error : aadsts) + ") - please try again.");
		}
		return body.get("access_token").getAsString();
	}

	/** {token, userHash} from Xbox Live. */
	private String[] xboxLive(String msToken) throws Exception {
		JsonObject properties = new JsonObject();
		properties.addProperty("AuthMethod", "RPS");
		properties.addProperty("SiteName", "user.auth.xboxlive.com");
		properties.addProperty("RpsTicket", "d=" + msToken);
		JsonObject payload = new JsonObject();
		payload.add("Properties", properties);
		payload.addProperty("RelyingParty", "http://auth.xboxlive.com");
		payload.addProperty("TokenType", "JWT");
		Reply reply = http.postJson(XBOX_AUTH_URL, payload);
		if (reply.status() != 200) {
			throw xboxError(reply);
		}
		return xboxToken(reply.body());
	}

	/** {token, userHash} for Minecraft from XSTS - where account problems (no Xbox profile, child account) show up. */
	private String[] xsts(String xblToken) throws Exception {
		JsonObject properties = new JsonObject();
		properties.addProperty("SandboxId", "RETAIL");
		JsonArray tokens = new JsonArray();
		tokens.add(xblToken);
		properties.add("UserTokens", tokens);
		JsonObject payload = new JsonObject();
		payload.add("Properties", properties);
		payload.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
		payload.addProperty("TokenType", "JWT");
		Reply reply = http.postJson(XSTS_AUTH_URL, payload);
		if (reply.status() != 200) {
			throw xboxError(reply);
		}
		return xboxToken(reply.body());
	}

	static LoginException xboxError(Reply reply) {
		long xerr = 0;
		try {
			xerr = reply.body().has("XErr") ? reply.body().get("XErr").getAsLong() : 0;
		} catch (RuntimeException ignored) {
			// not a number
		}
		if (xerr == 2148916233L) {
			return new LoginException(403, "no_xbox", "This Microsoft account has no Xbox profile yet. Sign in once at xbox.com to create it, then try again.");
		}
		if (xerr == 2148916238L) {
			return new LoginException(403, "child", "This is a child account. An adult needs to add it to a Microsoft Family group before it can sign in.");
		}
		if (xerr == 2148916235L) {
			return new LoginException(403, "region", "Xbox Live isn't available in this account's country.");
		}
		if (xerr == 2148916236L || xerr == 2148916237L) {
			return new LoginException(403, "adult_check", "This account needs age verification at xbox.com before it can sign in.");
		}
		System.out.println("[web-ms] Xbox Live answered HTTP " + reply.status() + (xerr != 0 ? " XErr " + xerr : ""));
		return new LoginException(502, "xbox", "Xbox Live didn't accept the sign-in - please try again in a moment.");
	}

	private static String[] xboxToken(JsonObject body) throws LoginException {
		try {
			String token = body.get("Token").getAsString();
			String uhs = body.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject().get("uhs").getAsString();
			return new String[] {token, uhs};
		} catch (RuntimeException e) {
			throw new LoginException(502, "xbox", "Xbox Live didn't accept the sign-in - please try again in a moment.");
		}
	}

	private String minecraftLogin(String userHash, String xstsToken) throws Exception {
		JsonObject payload = new JsonObject();
		payload.addProperty("identityToken", "XBL3.0 x=" + userHash + ";" + xstsToken);
		Reply reply = http.postJson(MC_LOGIN_URL, payload);
		if (reply.status() != 200 || !reply.body().has("access_token")) {
			String raw = reply.body().toString();
			System.out.println("[web-ms] Minecraft login answered HTTP " + reply.status() + (raw.contains("Invalid app registration") ? " (app not approved by Mojang)" : ""));
			throw new LoginException(502, "minecraft", "Minecraft's sign-in service didn't answer properly - please try again in a moment.");
		}
		return reply.body().get("access_token").getAsString();
	}

	private Profile profile(String mcToken) throws Exception {
		Reply reply = http.get(MC_PROFILE_URL, mcToken);
		JsonObject body = reply.body();
		if (reply.status() == 404 || (reply.status() == 200 && !body.has("id"))) {
			throw new LoginException(403, "no_minecraft", "This Microsoft account doesn't own Minecraft: Java Edition. Sign in with the account you play with.");
		}
		if (reply.status() != 200) {
			throw new LoginException(502, "minecraft", "Couldn't load your Minecraft profile - please try again in a moment.");
		}
		String uuid = VeloServerApp.normalizeUuid(body.get("id").getAsString());
		String name = body.has("name") ? body.get("name").getAsString() : null;
		if (uuid == null || name == null || !name.matches("[A-Za-z0-9_]{1,16}")) {
			throw new LoginException(502, "minecraft", "Couldn't load your Minecraft profile - please try again in a moment.");
		}
		return new Profile(uuid, name);
	}

	private void sweep() {
		long now = System.currentTimeMillis();
		pending.values().removeIf(p -> p.expiresAtMillis() < now);
		// A flood of starts can't grow this without bound: the oldest go first.
		if (pending.size() >= MAX_PENDING) {
			Iterator<Map.Entry<String, Pending>> it = pending.entrySet().stream()
					.sorted(Map.Entry.comparingByValue(java.util.Comparator.comparingLong(Pending::expiresAtMillis))).iterator();
			int drop = pending.size() - MAX_PENDING + MAX_PENDING / 10;
			while (it.hasNext() && drop-- > 0) {
				pending.remove(it.next().getKey());
			}
		}
	}

	int pendingCount() {
		return pending.size();
	}

	private String randomToken(int bytes) {
		byte[] b = new byte[bytes];
		random.nextBytes(b);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
	}

	static String challengeOf(String verifier) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static String enc(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	/** The real calls. No Origin header: the code belongs to a public (mobile/desktop) client, redeemed server to server. */
	static final class JdkHttp implements Http {
		private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

		@Override
		public Reply postForm(String url, String form) throws Exception {
			return send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/x-www-form-urlencoded")
					.header("Accept", "application/json").POST(HttpRequest.BodyPublishers.ofString(form)));
		}

		@Override
		public Reply postJson(String url, JsonObject body) throws Exception {
			return send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
					.header("Accept", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())));
		}

		@Override
		public Reply get(String url, String bearer) throws Exception {
			return send(HttpRequest.newBuilder(URI.create(url)).header("Authorization", "Bearer " + bearer).header("Accept", "application/json").GET());
		}

		/** One retry on 429 / 5xx / a dropped connection (Xbox Live and Mojang have the odd hiccup). */
		private Reply send(HttpRequest.Builder builder) throws Exception {
			HttpRequest request = builder.timeout(Duration.ofSeconds(12)).build();
			Exception last = null;
			for (int attempt = 0; attempt < 2; attempt++) {
				if (attempt > 0) {
					Thread.sleep(1200);
				}
				try {
					HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
					if ((response.statusCode() == 429 || response.statusCode() >= 500) && attempt == 0) {
						continue;
					}
					JsonObject json;
					try {
						String body = response.body();
						json = body == null || body.isBlank() ? new JsonObject() : JsonParser.parseString(body).getAsJsonObject();
					} catch (RuntimeException notJson) {
						json = new JsonObject();
					}
					return new Reply(response.statusCode(), json);
				} catch (java.io.IOException e) {
					last = e;
				}
			}
			if (last != null) {
				throw last;
			}
			return new Reply(503, new JsonObject());
		}
	}
}

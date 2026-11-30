import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

/**
 * The Java side of gate/system/run.py: runs the real launcher classes on a scenario and prints what they did.
 * Run it only with a throwaway -Duser.home, inside "unshare -rn" (no network) - see run.py.
 */
public class SystemGate {

	static final Gson GSON = new Gson();
	static final String L = "net.veloclient.launcher.";
	static final List<String> REQUESTS = new ArrayList<>();
	static JsonObject scenario;
	static final Map<String, Deque<JsonObject>> ROUTES = new java.util.HashMap<>();

	public static void main(String[] args) throws Exception {
		scenario = JsonParser.parseString(Files.readString(Path.of(args[1]))).getAsJsonObject();
		if (scenario.has("properties")) {
			scenario.getAsJsonObject("properties").entrySet().forEach(e -> System.setProperty(e.getKey(), e.getValue().getAsString()));
		}
		if (scenario.has("routes")) {
			for (var e : scenario.getAsJsonObject("routes").entrySet()) {
				Deque<JsonObject> queue = new ArrayDeque<>();
				e.getValue().getAsJsonArray().forEach(r -> queue.add(r.getAsJsonObject()));
				ROUTES.put(e.getKey(), queue);
			}
		}
		JsonObject out = new JsonObject();
		try {
			run(args[0], out);
		} catch (java.lang.reflect.InvocationTargetException e) {
			out.addProperty("error", String.valueOf(e.getCause().getMessage()));
		} catch (Exception e) {
			out.addProperty("error", String.valueOf(e.getMessage()));
		}
		if (!REQUESTS.isEmpty()) {
			out.add("requests", GSON.toJsonTree(REQUESTS));
		}
		System.out.println("@@" + GSON.toJson(out));
		System.exit(0);
	}

	static Class<?> type(String name) throws Exception {
		return Class.forName(L + name);
	}

	static Object call(Class<?> owner, Object target, String name, Object... args) throws Exception {
		for (Method m : owner.getDeclaredMethods()) {
			if (m.getName().equals(name) && m.getParameterCount() == args.length) {
				m.setAccessible(true);
				try {
					return m.invoke(target, args);
				} catch (IllegalArgumentException wrongOverload) {
					// next
				}
			}
		}
		throw new NoSuchMethodException(name);
	}

	static Object call(String cls, String name, Object... args) throws Exception {
		return call(type(cls), null, name, args);
	}

	static Object read(Object record, String name) throws Exception {
		Method m = record.getClass().getMethod(name);
		m.setAccessible(true);
		return m.invoke(record);
	}

	/** Replaces a class's static final HttpClient with the scripted one. */
	static void fakeHttp(String cls) throws Exception {
		Class<?> c = Class.forName(L + cls, true, SystemGate.class.getClassLoader());
		Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
		Field http = c.getDeclaredField("HTTP");
		unsafe.putObject(unsafe.staticFieldBase(http), unsafe.staticFieldOffset(http), new Fake());
	}

	static void run(String command, JsonObject out) throws Exception {
		switch (command) {
			case "compare" -> {
				JsonArray results = new JsonArray();
				for (JsonElement pair : scenario.getAsJsonArray("pairs")) {
					int r = (int) call("launch.UpdateService", "compare", pair.getAsJsonArray().get(0).getAsString(), pair.getAsJsonArray().get(1).getAsString());
					results.add(Integer.signum(r));
				}
				out.add("results", results);
			}
			case "check", "modupdate" -> {
				fakeHttp("launch.UpdateService");
				Class<?> service = type("launch.UpdateService");
				service.getField("testChannel").setBoolean(null, scenario.has("testChannel") && scenario.get("testChannel").getAsBoolean());
				Object release = call("launch.UpdateService", "check");
				describeRelease(release, out);
				if (command.equals("modupdate")) {
					List<String> statuses = new ArrayList<>();
					java.util.function.Consumer<String> status = statuses::add;
					java.util.function.DoubleConsumer progress = f -> { };
					call(service, null, "installModUpdates", release, status, progress);
					out.add("statuses", GSON.toJsonTree(statuses));
					cacheState(out);
					REQUESTS.clear();
				}
			}
			case "policy" -> {
				fakeHttp("launch.UpdateService");
				Object policy = call("launch.UpdateService", "policy");
				out.addProperty("minimum", (String) read(policy, "minimum"));
				out.addProperty("message", (String) read(policy, "message"));
				out.addProperty("required", (boolean) read(policy, "required"));
			}
			case "download" -> {
				fakeHttp("launch.UpdateService");
				JsonObject a = scenario.getAsJsonObject("asset");
				var ctor = type("launch.UpdateService$Asset").getDeclaredConstructors()[0];
				Object asset = ctor.newInstance(a.get("name").getAsString(), a.get("url").getAsString(), a.get("size").getAsLong(),
						a.has("sha256") ? a.get("sha256").getAsString() : null, 0L, 1L);
				Path target = Path.of(System.getProperty("user.home"), "target.bin");
				if (scenario.has("partial")) {
					Files.write(target, Base64.getDecoder().decode(scenario.get("partial").getAsString()));
				}
				try {
					java.util.function.Consumer<Object> progress = t -> { };
					call("launch.UpdateService", "downloadAsset", asset, target.resolveSibling("done.bin"), progress);
					out.addProperty("sha", (String) call("launch.UpdateService", "sha256", (Object) Files.readAllBytes(target.resolveSibling("done.bin"))));
				} catch (java.lang.reflect.InvocationTargetException e) {
					out.addProperty("error", e.getCause().getMessage());
				}
			}
			case "scripts" -> {
				JsonArray results = new JsonArray();
				for (JsonElement element : scenario.getAsJsonArray("cases")) {
					JsonObject c = element.getAsJsonObject();
					Path dir = c.has("dir") ? Path.of(c.get("dir").getAsString()) : null;
					Path exe = c.has("exe") ? Path.of(c.get("exe").getAsString()) : null;
					String[] texts = (String[]) call("launch.UpdateService", "windowsUpdateScripts", Path.of(c.get("installer").getAsString()), dir, exe,
							c.get("elevate").getAsBoolean(), c.get("pid").getAsLong(), Path.of(c.get("script").getAsString()), Path.of("/u/started.txt"),
							Path.of("/u/update.log"), Path.of("/u/installer.log"), Path.of("/u/installer-exit.txt"), c.get("repair").getAsBoolean());
					JsonObject r = new JsonObject();
					r.addProperty("cmd", texts[0]);
					r.addProperty("ps", texts[1]);
					r.addProperty("encoded", Base64.getEncoder().encodeToString(texts[1].getBytes(StandardCharsets.UTF_16LE)));
					results.add(r);
				}
				out.add("results", results);
			}
			case "after" -> {
				String message = (String) call("launch.UpdateService", "afterRestart");
				out.addProperty("message", message == null ? null : message.replace(System.getProperty("user.home"), "HOME"));
				Path updates = Path.of(System.getProperty("user.home"), ".velo-client-dev", "updates");
				try (var files = Files.list(updates)) {
					out.add("files", GSON.toJsonTree(files.map(f -> f.getFileName().toString()).filter(n -> !n.startsWith("update.log")).sorted().toList()));
				}
				Thread.sleep(500); // the (refused) report thread
			}
			case "install" -> {
				fakeHttp("launch.UpdateService");
				Object release = call("launch.UpdateService", "check");
				List<String> statuses = new ArrayList<>();
				java.util.function.Consumer<String> status = s -> statuses.add(s);
				java.util.function.Consumer<Object> progress = t -> { };
				try {
					boolean repair = scenario.has("repair");
					Object result = repair
							? call("launch.UpdateService", "repair", scenario.get("repair").getAsBoolean(), status, progress)
							: call("launch.UpdateService", "runInstallerTracked", release, status, progress);
					out.addProperty("result", (Boolean) result);
				} catch (java.lang.reflect.InvocationTargetException e) {
					out.addProperty("error", e.getCause().getMessage().replace(System.getProperty("user.home"), "HOME"));
				}
				if (scenario.has("relaunch")) {
					call("launch.UpdateService", "relaunch");
				}
				out.add("statuses", GSON.toJsonTree(statuses));
				out.addProperty("pending", Files.exists(Path.of(System.getProperty("user.home"), ".velo-client-dev", "updates", "pending-update.properties")));
				Thread.sleep(700); // let the spawned fake programs write their lines
				REQUESTS.clear();
			}
			case "errors" -> {
				JsonArray results = new JsonArray();
				for (JsonElement element : scenario.getAsJsonArray("cases")) {
					Object explained = call("launch.LaunchErrors", "explain", throwable(element.getAsJsonObject()));
					JsonObject r = new JsonObject();
					r.addProperty("title", (String) read(explained, "title"));
					r.addProperty("message", (String) read(explained, "message"));
					r.addProperty("ours", (boolean) read(explained, "ours"));
					results.add(r);
				}
				out.add("results", results);
			}
			case "connectivity" -> {
				JsonArray results = new JsonArray();
				for (JsonElement element : scenario.getAsJsonArray("cases")) {
					Throwable t = throwable(element.getAsJsonObject());
					JsonArray r = new JsonArray();
					for (String m : new String[] {"isNetwork", "accountDead", "keepAccount"}) {
						r.add((boolean) call("Connectivity", m, t));
					}
					results.add(r);
				}
				out.add("results", results);
			}
			case "redact" -> {
				JsonArray results = new JsonArray();
				for (JsonElement e : scenario.getAsJsonArray("cases")) {
					results.add((String) call("ui.BugReportDialog", "redactSecrets", e.getAsString()));
				}
				out.add("results", results);
			}
			case "describe" -> {
				JsonArray results = new JsonArray();
				var ctor = type("launch.UpdateService$Transfer").getDeclaredConstructors()[0];
				for (JsonElement e : scenario.getAsJsonArray("cases")) {
					JsonArray c = e.getAsJsonArray();
					Object t = ctor.newInstance("f", c.get(0).getAsLong(), c.get(1).getAsLong(), c.get(2).getAsDouble(), c.get(3).getAsInt());
					results.add((String) call("ui.UpdateDialog", "describe", t));
				}
				out.add("results", results);
			}
			case "health" -> {
				Class<?> instances = type("instance.InstanceStore");
				List<?> all = (List<?>) call(instances, null, "loadAll");
				JsonArray results = new JsonArray();
				List<Object> targets = new ArrayList<>();
				targets.add(null);
				targets.addAll(all);
				for (Object instance : targets) {
					JsonArray r = new JsonArray();
					Method check = type("launch.SystemHealth").getMethod("check", type("instance.Instance"));
					List<?> findings = (List<?>) check.invoke(null, instance);
					for (Object f : findings) {
						r.add(read(f, "level") + " | " + read(f, "title") + " | " + read(f, "detail"));
					}
					List<?> warnings = (List<?>) call("launch.SystemHealth", "warnings", findings);
					r.add("warnings " + warnings.size());
					results.add(r);
				}
				out.add("results", results);
			}
			case "addons" -> {
				fakeHttp("social.StoreApi");
				Path mods = Path.of(scenario.get("mods").getAsString());
				Object version = call("launch.GameVersion", "byId", scenario.get("mc").getAsString());
				if (scenario.get("action").getAsString().equals("install")) {
					out.addProperty("problem", (String) call("launch.PlusAddons", "installNow", mods, version));
				} else if (scenario.get("action").getAsString().equals("sync")) {
					call("launch.PlusAddons", "sync", mods, version);
				} else if (scenario.get("action").getAsString().equals("disable")) {
					call("launch.PlusAddons", "setEnabled", mods, false);
				}
				out.addProperty("state", String.valueOf(call("launch.PlusAddons", "state", mods)));
				String[] mismatch = (String[]) call("launch.PlusAddons", "mismatch", mods);
				out.add("mismatch", GSON.toJsonTree(mismatch));
				folder(mods, out);
				Path proof = Path.of(System.getProperty("user.home"), ".velo-client-dev", "config", "velo-plus.json");
				out.addProperty("proof", Files.exists(proof) ? Files.readString(proof) : null);
				REQUESTS.clear();
			}
			case "jars" -> {
				fakeHttp("social.StoreApi");
				call("launch.GameJars", "refreshProfiles");
				try (var dirs = Files.list(Path.of(System.getProperty("user.home"), ".velo-client-dev", "instances"))) {
					for (Path dir : dirs.sorted().toList()) {
						JsonObject one = new JsonObject();
						folder(dir.resolve("mods"), one);
						out.add(dir.getFileName().toString(), one);
					}
				}
				out.addProperty("bundledAt", (Long) call("launch.GameJars", "bundledAt"));
				REQUESTS.clear();
			}
			case "firststart" -> {
				fakeHttp("social.StoreApi");
				Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
				unsafeField.setAccessible(true);
				Class<?> app = type("LauncherApp");
				// the private startup method needs no window; the instance is never started
				Object launcher = ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(app);
				out.addProperty("first", (Boolean) call(app, launcher, "ensureDefaultProfile"));
				out.addProperty("second", (Boolean) call(app, launcher, "ensureDefaultProfile"));
				REQUESTS.clear();
			}
			case "fingerprint" -> {
				Class<?> instances = type("instance.InstanceStore");
				List<?> all = (List<?>) call(instances, null, "loadAll");
				out.addProperty("fingerprint", (String) call("launch.InstantPlay", "fingerprint", all.get(0)));
				out.addProperty("supported", (Boolean) call("launch.InstantPlay", "supported", all.get(0)));
			}
			case "single" -> {
				// "hold": take the lock, say so, report what a second launcher sends. "try": be the second one.
				Class<?> single = type("SingleInstance");
				single.getField("message").set(null, scenario.get("message").getAsString());
				boolean got = (boolean) call("SingleInstance", "acquire");
				if (scenario.get("role").getAsString().equals("hold")) {
					CompletableFuture<String> received = new CompletableFuture<>();
					Runnable activate = () -> received.complete("show");
					java.util.function.Consumer<String> launch = id -> received.complete("launch " + id);
					call("SingleInstance", "onActivate", activate);
					call("SingleInstance", "onLaunch", launch);
					System.out.println("held " + got);
					System.out.flush();
					out.addProperty("received", received.get(20, java.util.concurrent.TimeUnit.SECONDS));
				}
				out.addProperty("got", got);
			}
			default -> throw new IllegalArgumentException(command);
		}
	}

	static void describeRelease(Object release, JsonObject out) throws Exception {
		out.addProperty("version", (String) read(release, "version"));
		out.addProperty("notes", (String) read(release, "notes"));
		out.addProperty("page", (String) read(release, "pageUrl"));
		out.addProperty("launcherNewer", (boolean) read(release, "launcherNewer"));
		Object installer = read(release, "installer");
		out.addProperty("installer", installer == null ? null : (String) read(installer, "name"));
		JsonArray mods = new JsonArray();
		for (var e : ((Map<?, ?>) read(release, "modAssets")).entrySet()) {
			mods.add(e.getKey() + ":" + read(e.getValue(), "name") + ":" + read(e.getValue(), "id") + ":" + read(e.getValue(), "updatedAt"));
		}
		out.add("mods", mods);
		out.addProperty("anything", (boolean) read(release, "anything"));
	}

	static void cacheState(JsonObject out) throws IOException {
		Path dir = Path.of(System.getProperty("user.home"), ".velo-client-dev", "updates", "gamejars");
		java.util.Properties p = new java.util.Properties();
		try (var reader = Files.newBufferedReader(dir.resolve("cache.properties"))) {
			p.load(reader);
		}
		out.addProperty("cacheVersion", p.getProperty("version"));
		out.addProperty("cacheAssets", p.getProperty("assets"));
		out.addProperty("cacheText", Files.readString(dir.resolve("cache.properties")).replaceAll("(?m)^#\\w{3} .*$", "#DATE"));
		folder(dir, out);
	}

	static void folder(Path dir, JsonObject out) throws IOException {
		JsonArray files = new JsonArray();
		if (Files.isDirectory(dir)) {
			try (var list = Files.list(dir)) {
				for (Path f : list.sorted().toList()) {
					String name = f.getFileName().toString();
					files.add(name.equals("cache.properties") ? name : name + ":" + Files.size(f));
				}
			}
		}
		out.add("files", files);
	}

	/** {"kind": ..., "message": ..., "file": ..., "cause": {...}} as the Java exception it stands for. */
	static Throwable throwable(JsonObject c) {
		String message = c.has("message") ? c.get("message").getAsString() : null;
		Throwable cause = c.has("cause") ? throwable(c.getAsJsonObject("cause")) : null;
		Throwable t = switch (c.get("kind").getAsString()) {
			case "oom" -> new OutOfMemoryError(message);
			case "dns" -> new java.net.UnknownHostException(message);
			case "refused" -> new java.net.ConnectException(message);
			case "noroute" -> new java.net.NoRouteToHostException(message);
			case "timeout" -> new java.net.SocketTimeoutException(message);
			case "reset" -> new java.net.SocketException(message);
			case "tls" -> new javax.net.ssl.SSLException(message);
			case "denied" -> new java.nio.file.AccessDeniedException(c.get("file").getAsString());
			case "fs" -> new java.nio.file.FileSystemException(c.get("file").getAsString(), null, message);
			case "io" -> new IOException(message);
			default -> new RuntimeException(message);
		};
		if (cause != null) {
			t.initCause(cause);
		}
		return t;
	}

	static final class Fake extends HttpClient {
		@Override
		public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) throws IOException {
			String url = request.uri().toString();
			String range = request.headers().firstValue("Range").orElse("");
			REQUESTS.add(url + (range.isEmpty() ? "" : " " + range));
			Deque<JsonObject> queue = ROUTES.get(url);
			if (queue == null) {
				throw new IOException("no route");
			}
			JsonObject answer = queue.size() > 1 ? queue.poll() : queue.peek();
			if (answer.has("fail")) {
				throw new IOException(answer.get("fail").getAsString());
			}
			int status = answer.has("status") ? answer.get("status").getAsInt() : 200;
			byte[] body = answer.has("base64") ? Base64.getDecoder().decode(answer.get("base64").getAsString())
					: answer.has("body") ? answer.get("body").getAsString().getBytes(StandardCharsets.UTF_8) : new byte[0];
			if (answer.has("honourRange") && !range.isEmpty() && status == 200) {
				int from = Integer.parseInt(range.substring(6, range.length() - 1));
				int to = answer.has("cut") ? Math.min(body.length, from + answer.get("cut").getAsInt()) : body.length;
				body = java.util.Arrays.copyOfRange(body, from, to);
				status = 206;
			} else if (answer.has("cut")) {
				body = java.util.Arrays.copyOf(body, answer.get("cut").getAsInt());
			}
			HttpHeaders headers = HttpHeaders.of(Map.of(), (a, b) -> true);
			int code = status;
			HttpResponse.BodySubscriber<T> subscriber = handler.apply(new HttpResponse.ResponseInfo() {
				@Override
				public int statusCode() {
					return code;
				}

				@Override
				public HttpHeaders headers() {
					return headers;
				}

				@Override
				public Version version() {
					return Version.HTTP_1_1;
				}
			});
			byte[] data = body;
			AtomicBoolean sent = new AtomicBoolean();
			subscriber.onSubscribe(new Flow.Subscription() {
				@Override
				public void request(long n) {
					if (sent.compareAndSet(false, true)) {
						Thread.ofPlatform().daemon().start(() -> {
							subscriber.onNext(List.of(ByteBuffer.wrap(data)));
							subscriber.onComplete();
						});
					}
				}

				@Override
				public void cancel() {
				}
			});
			T value = subscriber.getBody().toCompletableFuture().join();
			return new HttpResponse<T>() {
				public int statusCode() {
					return code;
				}

				public HttpRequest request() {
					return request;
				}

				public Optional<HttpResponse<T>> previousResponse() {
					return Optional.empty();
				}

				public HttpHeaders headers() {
					return headers;
				}

				public T body() {
					return value;
				}

				public Optional<SSLSession> sslSession() {
					return Optional.empty();
				}

				public URI uri() {
					return request.uri();
				}

				public Version version() {
					return Version.HTTP_1_1;
				}
			};
		}

		@Override
		public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
			throw new UnsupportedOperationException();
		}

		@Override
		public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler,
				HttpResponse.PushPromiseHandler<T> push) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Optional<CookieHandler> cookieHandler() {
			return Optional.empty();
		}

		@Override
		public Optional<Duration> connectTimeout() {
			return Optional.empty();
		}

		@Override
		public Redirect followRedirects() {
			return Redirect.NORMAL;
		}

		@Override
		public Optional<ProxySelector> proxy() {
			return Optional.empty();
		}

		@Override
		public SSLContext sslContext() {
			return null;
		}

		@Override
		public SSLParameters sslParameters() {
			return null;
		}

		@Override
		public Optional<Authenticator> authenticator() {
			return Optional.empty();
		}

		@Override
		public Version version() {
			return Version.HTTP_1_1;
		}

		@Override
		public Optional<Executor> executor() {
			return Optional.empty();
		}
	}
}

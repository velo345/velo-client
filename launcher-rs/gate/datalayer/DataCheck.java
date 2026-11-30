package net.veloclient.launcher.data;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.veloclient.launcher.instance.BuiltinIcons;
import net.veloclient.launcher.instance.Instance;
import net.veloclient.launcher.instance.InstanceIcon;
import net.veloclient.launcher.instance.InstancePaths;
import net.veloclient.launcher.instance.InstanceStore;
import net.veloclient.launcher.instance.ProfileArchive;
import net.veloclient.launcher.modpack.ModpackInstaller;
import net.veloclient.launcher.modrinth.ModrinthClient;
import net.veloclient.launcher.schematic.PhantomMarketClient;
import net.veloclient.launcher.schematic.SchematicMatch;
import net.veloclient.launcher.schematic.SchematicMatchCache;
import net.veloclient.launcher.social.LauncherSocial;
import net.veloclient.launcher.theme.LauncherCustomThemeStore;
import net.veloclient.launcher.theme.LauncherTheme;
import net.veloclient.launcher.theme.LauncherThemePresets;
import net.veloclient.launcher.theme.ThemeStore;
import net.veloclient.launcher.theme.ThemeTokens;
import net.veloclient.launcher.world.NbtReader;
import net.veloclient.launcher.world.WorldImporter;
import net.veloclient.launcher.world.WorldInfo;
import net.veloclient.launcher.world.WorldScanner;
import net.veloclient.launcher.media.MjpegAvi;
import net.veloclient.velo.client.clips.core.ClipTools;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.killfx.KillFxEffects;
import net.veloclient.velo.client.cosmetics.wear.WearTint;
import net.veloclient.velo.client.namestyle.NameStyle;

/** The Java side of the data-layer gate: the same scenarios as velo-core/examples/datacheck.rs, on the real classes. */
public class DataCheck {

	static StringBuilder out = new StringBuilder();
	static Path home;
	static String port;

	interface Scenario {
		void run() throws Exception;
	}

	static void p(String label, Object value) {
		out.append(label).append('=').append(value).append('\n');
	}

	static String f(float v) {
		return Float.toString(v);
	}

	static String d(double v) {
		return Double.toString(v);
	}

	static String rel(Path path) {
		return home.relativize(path).toString();
	}

	static String sha(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	static String sha(String s) {
		return sha(s.getBytes(StandardCharsets.UTF_8));
	}

	static <T> String list(Collection<T> items) {
		return items.stream().map(String::valueOf).collect(Collectors.joining(", ", "[", "]"));
	}

	static List<Path> walk(Path dir) throws IOException {
		try (Stream<Path> s = Files.walk(dir)) {
			return s.sorted(Comparator.comparing(x -> x.toString().getBytes(StandardCharsets.UTF_8), Arrays::compareUnsigned)).toList();
		}
	}

	static String pixels(byte[] png) throws IOException {
		var img = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
		if (img == null) {
			return "";
		}
		int[] argb = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
		ByteBuffer bb = ByteBuffer.allocate(argb.length * 4);
		for (int v : argb) {
			bb.put((byte) (v >> 16)).put((byte) (v >> 8)).put((byte) v).put((byte) (v >>> 24));
		}
		return img.getWidth() + "x" + img.getHeight() + ":" + sha(bb.array());
	}

	static void tree(Path dir) throws Exception {
		boolean isDir = Files.isDirectory(dir);
		List<Path> all = walk(dir);
		for (Path path : all.subList(isDir ? 1 : 0, all.size())) {
			String r = rel(path);
			if (Files.isDirectory(path)) {
				p("D", r);
				continue;
			}
			byte[] bytes = Files.readAllBytes(path);
			String name = path.getFileName().toString();
			if (name.endsWith(".zip") || name.endsWith(".velocape") || name.endsWith(".mrpack")) {
				try (ZipFile zip = new ZipFile(path.toFile())) {
					Map<String, String> entries = new TreeMap<>();
					var e = zip.entries();
					while (e.hasMoreElements()) {
						ZipEntry entry = e.nextElement();
						byte[] b = zip.getInputStream(entry).readAllBytes();
						entries.put(entry.getName(), entry.getName().endsWith(".png") ? pixels(b) : entry.getName().endsWith(".json") ? new String(b, StandardCharsets.UTF_8).replace("\n", "\\n") : b.length + ":" + sha(b));
					}
					p("F", r + " zip " + entries);
					continue;
				} catch (IOException notAZip) {
					// plain file then
				}
			}
			boolean text = bytes.length < 100_000;
			String decoded = null;
			if (text) {
				for (byte b : bytes) {
					if (b == 0) {
						text = false;
					}
				}
			}
			if (text) {
				try {
					decoded = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
				} catch (CharacterCodingException bad) {
					text = false;
				}
			}
			if (text) {
				p("F", r + " " + decoded.replace("\n", "\\n").replace("\r", "\\r"));
			} else {
				p("F", r + " bin " + bytes.length + ":" + sha(bytes));
			}
		}
	}

	public static void main(String[] args) throws Exception {
		home = Path.of(System.getProperty("user.home"));
		port = args[0];
		Map<String, Scenario> all = new LinkedHashMap<>();
		all.put("paths", DataCheck::paths);
		all.put("assets", DataCheck::assets);
		all.put("small", DataCheck::small);
		all.put("themes", DataCheck::themes);
		all.put("namestyle", DataCheck::namestyle);
		all.put("catalogs", DataCheck::catalogs);
		all.put("cosmetics", DataCheck::cosmetics);
		all.put("capes", DataCheck::capes);
		all.put("skins", DataCheck::skins);
		all.put("instances", DataCheck::instances);
		all.put("serverprofiles", DataCheck::serverprofiles);
		all.put("worlds", DataCheck::worlds);
		all.put("modpack", DataCheck::modpack);
		all.put("schematic", DataCheck::schematic);
		all.put("media", DataCheck::media);
		all.put("sqlite", DataCheck::sqlite);
		all.put("clientimport", DataCheck::clientimport);
		all.put("purefns", DataCheck::purefns);
		all.put("clips", DataCheck::clips);
		all.put("online", DataCheck::online);
		List<String> wanted = Arrays.asList(args).subList(1, args.length);
		for (var e : all.entrySet()) {
			if (wanted.isEmpty() || wanted.contains(e.getKey())) {
				p("##", e.getKey());
				e.getValue().run();
			}
		}
		System.out.print(out);
		System.out.flush();
		System.exit(0);
	}

	// ---------------------------------------------------------------------------------------------------------

	static void paths() throws Exception {
		VeloPaths.setAccount(null);
		p("global", rel(VeloPaths.accountConfig("x.json")));
		Files.writeString(VeloPaths.config().resolve("legacy.json"), "{}");
		VeloPaths.setAccount("AB-CD-Ef");
		p("a", rel(VeloPaths.accountConfig("legacy.json")));
		p("a-exists", Files.exists(VeloPaths.accountConfig("legacy.json")));
		VeloPaths.setAccount("0000-1");
		p("b", rel(VeloPaths.accountConfig("legacy.json")));
		p("b-exists", Files.exists(VeloPaths.accountConfig("legacy.json")));
		VeloPaths.setAccount("  ");
		p("blank", VeloPaths.account());
		VeloPaths.setAccount(null);
		p("base-url", LauncherSocial.baseUrl());
		tree(VeloPaths.config());
	}

	static String asset(InstalledAsset a) {
		return a.projectId() + "|" + a.versionId() + "|" + a.filename() + "|" + a.title() + "|" + a.description() + "|" + a.iconUrl() + "|" + a.versionNumber() + "|" + a.projectType();
	}

	static void assets() throws Exception {
		for (InstalledAssetStore.Kind kind : InstalledAssetStore.Kind.values()) {
			for (InstalledAsset a : InstalledAssetStore.loadAll("inst-one", kind)) {
				p(kind.name(), asset(a));
			}
		}
		p("none", InstalledAssetStore.loadAll("nothing", InstalledAssetStore.Kind.MOD).size());
		var K = InstalledAssetStore.Kind.MOD;
		InstalledAssetStore.record("inst-one", K, new InstalledAsset("N", null, "loose.jar", "Loose", null, null, null, null));
		InstalledAssetStore.record("inst-one", K, new InstalledAsset("N2", null, "a.jar", "Alpha 2", null, null, null, null));
		InstalledAssetStore.forget("inst-one", K, "c.jar");
		InstalledAssetStore.forget("inst-one", K, "nothere.jar");
		for (var e : InstalledAssetStore.asMap(InstalledAssetStore.loadAll("inst-one", K)).entrySet()) {
			p("map", e.getKey() + " " + asset(e.getValue()));
		}
		AppliedModpack m = AppliedModpackStore.load("inst-one").orElseThrow();
		p("modpack", m.projectId() + "|" + m.versionId() + "|" + m.title() + "|" + m.versionNumber() + "|" + m.iconUrl());
		AppliedModpackStore.save("inst-two", new AppliedModpack(m.projectId(), m.versionId(), "T <&>", m.versionNumber(), m.iconUrl()));
		p("modpack-none", AppliedModpackStore.load("inst-two2").isEmpty());
		Path dp = InstancePaths.dir("inst-one").resolve("saves/World A/datapacks");
		for (DatapackAsset a : DatapackRegistry.loadAll(dp)) {
			p("dp", a.filename() + "|" + a.title());
		}
		DatapackRegistry.record(dp, new DatapackAsset(null, null, "n.zip", "N", null, null, null));
		DatapackRegistry.forget(dp, "x.zip");
		p("dp-map", String.join(",", DatapackRegistry.asMap(DatapackRegistry.loadAll(dp)).keySet()));
		tree(InstancePaths.root());
	}

	static void small() throws Exception {
		var i = InterfacePrefs.get();
		p("interface", i.sounds + " " + i.titleMusic + " " + i.guides);
		i.guides = false;
		InterfacePrefs.save(i);
		p("interface-default", new InterfacePrefs.Data().sounds);
		List<ProfileData> ps = new ArrayList<>(ProfileStore.loadAll());
		ps.sort(Comparator.comparing(ProfileData::name));
		for (ProfileData x : ps) {
			p("profile", x.name() + "|" + x.addressPatterns() + "|" + x.safeMode() + "|" + x.moduleStates());
		}
		ProfileStore.save(new ProfileData("Foo Bar!! 1", List.of("a"), true, new LinkedHashMap<>(Map.of("m", false))));
		ProfileStore.delete(ps.get(0));
		for (ModuleInfo m : ManifestReader.read()) {
			p("module", m.id() + "|" + m.displayName() + "|" + m.description() + "|" + m.category() + "|" + m.safetyTag() + "|" + m.defaultEnabled());
		}
		p("og", OgBadgeSetting.use() + " " + OgBadgeSetting.eligible() + " " + OgBadgeSetting.thanked());
		OgBadgeSetting.setEligible(true);
		OgBadgeSetting.setThanked();
		OgBadgeSetting.setUse(false);
		p("og2", OgBadgeSetting.use() + " " + OgBadgeSetting.eligible() + " " + OgBadgeSetting.thanked());
		p("plus", PlusBadgeSetting.show());
		PlusBadgeSetting.set(true);
		p("plus2", PlusBadgeSetting.show());
		String[][] features = {{"xaeros-minimap", null}, {null, "My Zoomify Mod"}, {"nothing", "nothing"}, {"FLASHBACK", null}, {null, null}};
		for (String[] f : features) {
			p("builtin", VeloBuiltins.featureFor(f[0], f[1]));
		}
		try {
			p("bg", rel(HomeBackground.set(home.resolve("skin-same.png"))));
		} catch (IOException e) {
			p("bg-err", e.getMessage());
		}
		p("bg-file", HomeBackground.file() == null ? "null" : rel(HomeBackground.file()));
		String bad = "";
		try {
			HomeBackground.set(home.resolve("world.zip"));
		} catch (IOException e) {
			bad = e.getMessage();
		}
		p("bg-bad", bad);
		HomeBackground.clear();
		p("bg-cleared", HomeBackground.file() == null);
		QuickLaunchStore.recordLaunch("inst-one", null);
		QuickLaunchStore.recordLaunch("inst-one", "mc.example.com:25566");
		SavedServer s = SavedServerStore.add("My <S>", "mc://play.example.net:25566/", 0, "inst-one");
		SavedServerStore.update(new SavedServer(s.id(), "Renamed", s.host(), s.port(), s.instanceId()));
		PlayTimeStore.record("inst-one", 500);
		PlayTimeStore.record("inst-one", 20_000);
		PlayTimeStore.record("inst-one", 30_000);
		var pt = PlayTimeStore.get();
		p("play", PlayTimeStore.totalMillis() + " " + PlayTimeStore.totalSessions() + " " + pt.longestSessionMillis);
		SavedServerStore.remove(new SavedServer("no-such", "x", "h", 1));
		String c = Files.readString(VeloPaths.config().resolve("playtime.json"));
		c = c.replace(String.valueOf(pt.firstRecordedEpochMillis), "T");
		p("playtime.json", c.replace("\n", "\\n"));
		tree(VeloPaths.config());
	}

	static String css(int argb) {
		return LauncherTheme.toCssRgba(argb);
	}

	static void themes() throws Exception {
		LauncherTheme t = ThemeStore.load();
		p("loaded", t.name() + " " + t.cornerRadius() + " " + f(t.blurIntensity()));
		List<LauncherTheme> presets = new ArrayList<>(LauncherThemePresets.all().values());
		for (LauncherTheme x : presets) {
			p("preset", x.name() + " " + x.background() + " " + x.accentStart() + " " + css(x.onAccent()));
		}
		var created = LauncherCustomThemeStore.create("Fresh", presets.get(1));
		p("created", created.isPresent());
		p("dup", LauncherCustomThemeStore.create("Fresh", presets.get(1)).isPresent());
		p("builtin-name", LauncherCustomThemeStore.create("Nord", presets.get(1)).isPresent());
		p("blank", LauncherCustomThemeStore.create("   ", presets.get(1)).isPresent());
		LauncherTheme e = created.get();
		e = new LauncherTheme(e.name(), e.background(), e.surface(), e.accentStart(), e.accentEnd(), e.text(), 3, e.blurIntensity(), e.animationSpeed(), 0.35f);
		ThemeStore.save(e);
		p("after-save", ThemeStore.load().name());
		ThemeStore.save(presets.get(2));
		p("after-save2", ThemeStore.load().name());
		LauncherCustomThemeStore.delete("Mine");
		for (LauncherTheme x : LauncherCustomThemeStore.load()) {
			p("custom", x.name() + " " + x.cornerRadius() + " " + f(x.panelOpacity()) + " " + x.accentStart());
		}
		p("builtin?", LauncherCustomThemeStore.isBuiltIn("Sunset") + " " + LauncherCustomThemeStore.isBuiltIn("Fresh"));
		List<LauncherTheme> every = new ArrayList<>(presets);
		every.addAll(LauncherCustomThemeStore.load());
		for (LauncherTheme x : every) {
			p("style", x.name() + ": " + ThemeTokens.style(x));
		}
		p("glass", ThemeTokens.glass(10, 200, 33, 0.45));
		p("glass2", ThemeTokens.glass(255, 255, 255, 0.99));
		p("glass3", ThemeTokens.glass(0, 0, 0, 0.05));
		for (int argb : new int[] {0, -1, 0x80FF0000, 0x01234567, 0x7F000000}) {
			p("css", css(argb) + " " + LauncherTheme.toCssHex(argb));
		}
		for (int rgb : new int[] {0, 0xFFFFFF, 0x888888, 0x1234AB, 0xE6E6E6}) {
			p("lum", d(LauncherTheme.luminance(rgb)));
		}
		String css = "/* c */ .a { -fx-background-radius: 10; -fx-border-radius: 6 3 0 0; color: red; } @media x { .z {-fx-background-radius: 5;} } .b,.c{-fx-background-radius:50px;-fx-border-radius:1.5px 100px}\n.d { -fx-background-radius : 12 ; }";
		Class<?> radii = Class.forName("net.veloclient.launcher.theme.ThemeRadii");
		Field rules = radii.getDeclaredField("rules");
		rules.setAccessible(true);
		rules.set(null, css.replaceAll("(?s)/\\*.*?\\*/", ""));
		Method scaled = radii.getDeclaredMethod("scaled", double.class);
		scaled.setAccessible(true);
		for (int r : new int[] {3, 14, 25, 0, 100}) {
			p("radii", r + ": " + ((String) scaled.invoke(null, r / 10.0)).replace("\n", "\\n").replace("\t", "\\t"));
		}
		String real;
		try (var in = DataCheck.class.getResourceAsStream("/net/veloclient/launcher/launcher.css")) {
			real = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
		}
		rules.set(null, real);
		for (int r : new int[] {4, 14, 30}) {
			p("real-radii", sha((String) scaled.invoke(null, r / 10.0)));
		}
		StringBuilder sweep = new StringBuilder();
		for (int i = 0; i <= 2000; i++) {
			sweep.append(ThemeTokens.glass(1, 2, 3, i / 2000.0));
		}
		p("glass-sweep", sha(sweep.toString()));
		tree(VeloPaths.config());
	}

	static String styleLine(NameStyle s) {
		return s.effect().id + " " + s.speed() + " " + s.spread() + " " + s.font() + " " + (s.bold() ? 1 : 0) + (s.italic() ? 1 : 0) + (s.underline() ? 1 : 0) + (s.glow() ? 1 : 0)
				+ (s.reverse() ? 1 : 0) + " " + Arrays.toString(s.colors()) + " " + s.icon() + " " + (s.chat() ? 1 : 0) + (s.tab() ? 1 : 0) + (s.nameTag() ? 1 : 0);
	}

	static void namestyle() throws Exception {
		for (var preset : NameStyle.PRESETS) {
			p("preset", preset.name() + ": " + preset.style().encode() + " => " + styleLine(preset.style()));
		}
		String[] texts = {"1|wave|10|bg|ff2d3c,ff7a7e|1|ctn", "1|solid|99|bu3Dxx|abcdef|40|", "1|rainbow|0|b|000000|-3|c", "2|wave|1||ffffff|0|c", "1|nope|1||ffffff|0|c",
				"1|wave|x||ffffff|0|c", "1|wave|1||fffff|0|c", "1|wave|1||ffffff,|0|c", "1|wave|1||ffffff,000000,111111,222222,333333,444444,555555|0|c",
				"1|wave|1||ffffff|0", "1|wave|1|1239Z|ffffff|99|n", "1|wave|1||ffffff||c", "1|wave|1||,|0|c", "1|wave|5|||0|", "1|wave|1|b|ABCDEF|0|ctnx"};
		for (String text : texts) {
			NameStyle s = NameStyle.decode(text);
			p("decode", text + " => " + (s == null ? "null" : styleLine(s) + " / " + s.encode()));
		}
		p("equal", NameStyle.decode("1|wave|10|bg|ff2d3c|1|ctn").equals(NameStyle.decode("1|wave|10|gb|ff2d3c|1|ntc")));
		for (var e : NameStyle.Effect.values()) {
			p("effect", e.id + " " + e.label + " " + e.blurb + " " + e.animated() + " " + e.usesColors() + " " + e.usesSpread());
		}
		VeloPaths.setAccount("1111-2222");
		p("default", styleLine(NameStyleSetting.style()) + " " + NameStyleSetting.enabled());
		NameStyleSetting.save(NameStyle.decode("1|aurora|7|gi|ff0000,00ff00|3|cn"), true);
		p("saved", styleLine(NameStyleSetting.style()) + " " + NameStyleSetting.enabled());
		Files.writeString(VeloPaths.accountConfig("name-style.json"), "{broken");
		p("broken", styleLine(NameStyleSetting.style()) + " " + NameStyleSetting.enabled());
		VeloPaths.setAccount(null);
		tree(VeloPaths.config());
	}

	static String json(JsonElement e) {
		return e.toString();
	}

	static <T> String sortedMap(Map<String, T> m) {
		return new TreeMap<>(m).toString();
	}

	static void catalogs() throws Exception {
		p("server-loaded", WingsCatalog.serverLoaded());
		for (var w : WingsCatalog.all()) {
			p("wing", w.id() + "|" + w.name() + "|" + w.description() + "|" + w.style() + "|" + f(w.scale()) + "|" + f(w.offsetY()) + "|" + w.price() + "|" + w.collection() + "|" + w.accent() + "|" + w.glow()
					+ "|" + w.bundled() + "|" + w.inStore() + "|" + w.availableUntil() + "|" + sortedMap(w.files()));
		}
		for (var c : WingsCatalog.collections()) {
			p("collection", c.id() + "|" + c.name() + "|" + c.tag() + "|" + c.description());
		}
		p("featured", WingsCatalog.featured().map(WingsCatalog.Collection::id).orElse("null"));
		p("collection-c0", WingsCatalog.collection("c0").map(c -> c.name() + "|" + c.tag() + "|" + c.description()).orElse("null"));
		p("in-c1", WingsCatalog.inCollection("c1").size());
		p("sale", WingsCatalog.forSale().stream().map(WingsCatalog.WingType::id).collect(Collectors.joining(",")));
		for (var i : StoreCatalog.all()) {
			p("cape", i.id() + "|" + i.name() + "|" + i.description() + "|" + i.priceCoins() + "|" + i.inStore() + "|" + (i.gifResourcePath() != null) + "|" + i.gifResourcePath() + "|" + i.gifSha());
		}
		p("cards", StoreCatalog.cardSha("cape_black_pattern") + " " + StoreCatalog.cardSha("cape_new"));
		for (var a : AuraCatalog.all()) {
			p("aura", a.id() + "|" + a.name() + "|" + a.description() + "|" + a.price() + "|" + a.inStore() + "|" + a.accent());
		}
		for (var a : KillFxCatalog.all()) {
			p("killfx", a.id() + "|" + a.name() + "|" + a.description() + "|" + a.price() + "|" + a.inStore() + "|" + a.accent());
		}
		p("killfx-names", KillFxCatalog.name(null) + " " + KillFxCatalog.name("free_burst") + " " + KillFxCatalog.name("shatter") + " " + KillFxCatalog.name("zzz"));
		p("killfx-owns", KillFxCatalog.owns("free_void") + " " + KillFxCatalog.owns("shatter"));
		for (var e : EmoteCatalog.all()) {
			p("emote", e.id() + "|" + e.name() + "|" + e.description() + "|" + e.price() + "|" + e.inStore() + "|" + e.accent() + "|" + e.animSha());
		}
		for (var w : WearCatalog.all()) {
			p("wear", w.id() + "|" + w.name() + "|" + w.description() + "|" + w.slot() + "|" + w.bone() + "|" + w.mirrorBone() + "|" + w.price() + "|" + w.inStore() + "|" + w.accent() + "|"
					+ sortedMap(w.files()) + "|" + w.tintable());
		}
		for (var pet : PetsSetting.storePets()) {
			p("pet", pet.pet().id() + "|" + pet.pet().name() + "|" + pet.itemId() + "|" + pet.price() + "|" + pet.inStore() + "|" + pet.description() + "|" + pet.sheetSha() + "|" + pet.previewSha());
		}
		p("pets-all", PetsSetting.ALL.stream().map(PetsSetting.Pet::id).collect(Collectors.joining(",")));
		p("pet-name", PetsSetting.name("owl") + " " + PetsSetting.name(null));
		p("art", len(WingsCatalog.open("textures/foo_preview.png")) + " " + len(WingsCatalog.open("textures/nothing_preview.png")));
		p("art-bundled", sha(WingsCatalog.open("textures/angelic_preview.png").readAllBytes()));
		p("file-cached", WingsCatalog.file(sha("preview")) != null);
		p("file-bad", (WingsCatalog.file("xyz") == null) + " " + (WingsCatalog.file(null) == null));
		p("open-file", sha(WingsCatalog.openFile(sha("card")).readAllBytes()));
		Method parse = EmoteCatalog.class.getDeclaredMethod("parse", String.class, JsonObject.class);
		parse.setAccessible(true);
		var anim = (EmoteCatalog.Animation) parse.invoke(null, "wave", JsonParser.parseString(Files.readString(VeloPaths.root().resolve("cache/cosmetics/files").resolve(sha("anim")))).getAsJsonObject());
		p("anim", anim.fps() + " " + anim.loop() + " " + anim.frameCount() + " " + anim.frames().length + " " + d(anim.duration()) + " " + anim.events().size());
		for (var e : anim.events()) {
			p("event", d(e.t()) + " " + e.particle() + " " + e.at() + " " + e.count() + " " + d(e.spread()) + " " + d(e.up()) + " " + e.color() + " " + e.text());
		}
		float[] pose = new float[36];
		for (double frame : new double[] {0.0, 0.5, 1.25, 1.99, 2.0, 7.5, -3.0}) {
			anim.pose(frame, pose);
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < 36; i += 5) {
				sb.append(sb.length() > 0 ? "," : "").append(f(pose[i]));
			}
			p("pose", frame + " " + sb);
		}
		p("ready", EmoteCatalog.ready(EmoteCatalog.all().get(0)) == null);
		for (String id : AuraCatalog.IDS) {
			AuraEffects.Kind k = AuraEffects.kind(id);
			p("aura-accent", id + " " + AuraEffects.accent(k, AuraEffects.Settings.DEFAULT) + " " + AuraEffects.accent(k, new AuraEffects.Settings(1, 1, 1, AuraEffects.custom(0x123456)))
					+ " " + AuraEffects.accent(k, new AuraEffects.Settings(1, 1, 1, AuraEffects.RAINBOW)) + " " + AuraEffects.accent(k, new AuraEffects.Settings(1, 1, 1, 3)));
		}
		for (String id : KillFxCatalog.IDS) {
			p("kill-accent", id + " " + KillFxEffects.accent(KillFxEffects.kind(id), AuraEffects.Settings.DEFAULT));
		}
		for (var s : new AuraEffects.Settings[] {new AuraEffects.Settings(9f, -1f, Float.NaN, 99), new AuraEffects.Settings(1.2f, 0.3f, 1.9f, -4), new AuraEffects.Settings(0.5f, 2.5f, 0.25f, AuraEffects.custom(0xABCDEF))}) {
			p("settings", f(s.size()) + " " + f(s.speed()) + " " + f(s.density()) + " " + s.color());
		}
		for (int code : new int[] {0, 1, 90, 360, 361, -5, WearTint.ofRgb(0xFF8800), 0x2000000, 0x1000000}) {
			p("tint", code + " " + WearTint.valid(code) + " " + WearTint.rgb(code) + " " + WearTint.encode(code));
		}
		for (String t : new String[] {null, "ff8800", "12", "400", "zzzzzz", "", "1234567"}) {
			p("tint-decode", (t == null ? "null" : t) + " " + WearTint.decode(t));
		}
		int[] px = new int[64];
		int[] mask = new int[64];
		for (int i = 0; i < 64; i++) {
			px[i] = 0xFF000000 | ((i * 4) << 16) | ((255 - i * 3) << 8) | (i * 2);
			mask[i] = i % 5 == 0 ? 0 : i * 4;
		}
		WearTint.colorize(px, mask, 0x2F6FE0);
		ByteBuffer bb = ByteBuffer.allocate(256);
		for (int v : px) {
			bb.putInt(v);
		}
		p("colorize", sha(bb.array()));
	}

	static String len(InputStream in) throws IOException {
		return in == null ? "null" : String.valueOf(in.readAllBytes().length);
	}

	static String wingSet(WingsCatalog.Settings s) {
		return f(s.scale()) + " " + f(s.offsetY()) + " " + f(s.offsetZ()) + " " + f(s.spread()) + " " + f(s.flapSpeed()) + " " + f(s.flapStrength()) + " " + s.color();
	}

	static String fxSet(AuraEffects.Settings s) {
		return f(s.size()) + " " + f(s.speed()) + " " + f(s.density()) + " " + s.color();
	}

	static void cosmetics() throws Exception {
		VeloPaths.setAccount(null);
		p("wings-before", WingsCatalog.equipped());
		WingsCatalog.equip("foo");
		WingsCatalog.setSettings("foo", new WingsCatalog.Settings(1.3f, -0.5f, 0.1f, 7.5f, 0.7f, 1.1f, 42));
		WingsCatalog.setSettings("bar", WingsCatalog.Settings.DEFAULT.withColor(7));
		WingsCatalog.setSettings("baz", WingsCatalog.Settings.DEFAULT);
		var s = WingsCatalog.settings("foo");
		p("wings", WingsCatalog.equipped() + " " + f(s.scale()) + " " + f(s.offsetY()) + " " + f(s.offsetZ()) + " " + f(s.spread()) + " " + f(s.flapSpeed()) + " " + s.color());
		WingsCatalog.setSettings("bar", null);
		p("wings-default", wingSet(WingsCatalog.settings("zzz")));
		AuraCatalog.equip("orbit");
		AuraCatalog.setSettings("orbit", new AuraEffects.Settings(1.5f, 0.5f, 2.0f, AuraEffects.custom(0xFF00FF)));
		AuraCatalog.setSettings("ember", new AuraEffects.Settings(1f, 1f, 1f, 4));
		AuraCatalog.setSettings("frost", AuraEffects.Settings.DEFAULT);
		var a = AuraCatalog.settings("orbit");
		p("aura", AuraCatalog.equipped() + " " + f(a.size()) + " " + f(a.speed()) + " " + f(a.density()) + " " + a.color() + " " + fxSet(AuraCatalog.settings("ember")));
		AuraCatalog.equip(null);
		p("aura-off", AuraCatalog.equipped());
		KillFxCatalog.equip("free_burst");
		KillFxCatalog.setColor("free_burst", 0x123456);
		KillFxCatalog.setColor("shatter", 7);
		KillFxCatalog.setColor("shatter", 0);
		KillFxCatalog.setVolume(3.0f);
		KillFxCatalog.setFreeColor(0xFF00AA11);
		p("killfx", KillFxCatalog.equipped() + " " + KillFxCatalog.color("free_burst") + " " + KillFxCatalog.color("shatter") + " " + f(KillFxCatalog.volume()) + " " + KillFxCatalog.freeColor());
		KillFxCatalog.setVolume(0.7f);
		p("killfx-vol", f(KillFxCatalog.volume()));
		String[][] slots = {{"0", "wave"}, {"3", "dance"}, {"3", "wave"}, {"7", "wave"}};
		for (String[] x : slots) {
			EmoteCatalog.setSlot(Integer.parseInt(x[0]), x[1]);
		}
		EmoteCatalog.setSlot(5, null);
		p("wheel", EmoteCatalog.slotOf("wave") + " " + EmoteCatalog.slotOf("dance") + " " + EmoteCatalog.slotOf("nope"));
		p("slot", EmoteCatalog.slot(0) + " " + EmoteCatalog.owns("wave"));
		EmoteCatalog.placeOnWheel("wave");
		PetsSetting.equip("owl");
		p("pet", PetsSetting.equipped());
		WearCatalog.equip("head", "cap");
		WearCatalog.setColor("cap", WearTint.ofRgb(0x112233));
		WearCatalog.setColor("glasses", 77);
		WearCatalog.setColor("x", 9999);
		for (String id : new String[] {"b1", "a2", "zz", "cap", "k9", "Aa", "BB", "xylophone", "m", "n1", "o", "p2", "q", "r", "s", "t3", "u", "v", "w", "yy", "z1", "ab", "cd", "ef", "gh"}) {
			WearCatalog.setOffset(id, 3);
			WearCatalog.setPlacement(id, -2, 5);
			WearCatalog.setColor(id, 5);
		}
		WearCatalog.setOffset("b1", 0);
		WearCatalog.setPlacement("a2", 99, -99);
		WearCatalog.setPreview("head", "cap");
		p("wear-shown", WearCatalog.shown().stream().map(w -> w.id() + ":" + w.color() + ":" + w.offset() + ":" + w.depth()).collect(Collectors.joining(",")));
		WearCatalog.clearPreview();
		p("wear-shown2", WearCatalog.shown().size());
		p("wear-eq", WearCatalog.equipped("head") + " " + WearCatalog.color("cap") + " " + WearCatalog.offset("a2") + " " + WearCatalog.depth("a2"));
		WearCatalog.equip("head", null);
		p("wear-flags", WearCatalog.adjustable("back") + " " + WearCatalog.depthAdjustable("back") + " " + WearCatalog.depthAdjustable("mask"));
		tree(VeloPaths.config());
		VeloPaths.setAccount("deadbeef-0000");
		WingsCatalog.equip("other");
		WearCatalog.setColor("cap", 5);
		p("acct-wings", WingsCatalog.equipped());
		VeloPaths.setAccount(null);
		tree(VeloPaths.config().resolve("accounts"));
	}

	static String capeLine(CapeEntry c) {
		var q = c.physicsPreset();
		return c.id() + "|" + c.name() + "|" + c.bundleFile().getFileName() + "|" + c.animated() + "|" + f(q.stiffness()) + " " + f(q.gravityMultiplier()) + " " + f(q.damping()) + " " + f(q.windResponsiveness()) + " " + q.segments();
	}

	static String err(Scenario s) {
		try {
			s.run();
			return "";
		} catch (Exception e) {
			return e.getMessage().replace(home.toString(), "HOME");
		}
	}

	static void setStore(Set<String> owned, boolean loaded) throws Exception {
		Class<?> c = Class.forName("net.veloclient.launcher.social.StoreApi");
		Field o = c.getDeclaredField("owned");
		o.setAccessible(true);
		o.set(null, owned);
		Field w = c.getDeclaredField("walletLoaded");
		w.setAccessible(true);
		w.set(null, loaded);
	}

	static void capes() throws Exception {
		var preset = new CapePhysicsPresetData(0.25f, 1.0f, 0.9f, 0.5f, 6);
		var def = CapePhysicsPresetData.defaults();
		var a = CapeLibrary.importPng("My <Cloak> 1!", home.resolve("cape128.png"), preset);
		p("import-bad", err(() -> CapeLibrary.importPng("bad", home.resolve("cape-bad.png"), preset)));
		p("import-nofile", err(() -> CapeLibrary.importPng("bad", home.resolve("nope.png"), preset)));
		var t = CapeLibrary.importTexture("Square", javax.imageio.ImageIO.read(home.resolve("cape-square.png").toFile()), def);
		CapeLibrary.importTexture("Flat", javax.imageio.ImageIO.read(home.resolve("cape128.png").toFile()), def);
		p("texture-bad", err(() -> CapeLibrary.importTexture("x", javax.imageio.ImageIO.read(home.resolve("cape-bad.png").toFile()), def)));
		byte[] gif = Files.exists(home.resolve("anim.gif")) ? Files.readAllBytes(home.resolve("anim.gif")) : "GIF89a".getBytes();
		var g = CapeLibrary.importAnimatedGif("Mine Gif", new ByteArrayInputStream(gif), def, null);
		var s = CapeLibrary.importAnimatedGif("Store Cloak", new ByteArrayInputStream(gif), def, "cape_new");
		var s2 = CapeLibrary.importAnimatedGif("Store Cloak 2", new ByteArrayInputStream(gif), def, "cape_new");
		List<CapeEntry> all = new ArrayList<>(CapeLibrary.listAllBundles());
		all.sort(Comparator.comparing(CapeEntry::name));
		for (CapeEntry c : all) {
			p("bundle", capeLine(c).replaceFirst(java.util.regex.Pattern.quote(c.id()), "ID") + " src=" + CapeLibrary.sourceItemId(c));
		}
		CapeLibrary.equip(s2.id());
		List<String> listed = new ArrayList<>(CapeLibrary.listAll().stream().map(CapeEntry::name).toList());
		listed.sort(null);
		p("listed", String.join(",", listed));
		p("equipped", CapeLibrary.equippedCapeId().map(i -> String.valueOf(i.equals(s2.id()))).orElse("null"));
		p("sha", CapeLibrary.gifSha(g) + " " + CapeLibrary.gifSha(a));
		p("texture", sha(CapeLibrary.textureBytes(a)));
		p("texture-elytra", pixels(CapeLibrary.textureBytes(t)).split(":")[1]);
		p("texture-missing", err(() -> CapeLibrary.textureBytes(g)));
		p("gif-bytes", sha(CapeLibrary.gifBytes(g)));
		CapeLibrary.replaceGif(s, new ByteArrayInputStream("GIF89a-replaced".getBytes()));
		p("replaced", sha("GIF89a-replaced").equals(CapeLibrary.gifSha(s)) + " " + sha("GIF89a-replaced").equals(sha(CapeLibrary.gifBytes(s))));
		p("export-anim", err(() -> CapeLibrary.exportBundle(g, home.resolve("out.velocape"))));
		CapeLibrary.exportBundle(a, home.resolve("out.velocape"));
		CapeLibrary.delete(s2);
		p("equipped-after-delete", CapeLibrary.equippedCapeId().orElse(null));
		setStore(Set.of("cape_new", "cape_black_pattern"), true);
		listed = new ArrayList<>(CapeLibrary.listAll().stream().map(CapeEntry::name).toList());
		listed.sort(null);
		p("listed-shop", String.join(",", listed));
		p("buy-owned", StorePurchase.buy(StoreCatalog.byId("cape_new").orElseThrow()));
		StorePurchase.restoreMissing();
		List<String> after = new ArrayList<>(CapeLibrary.listAll().stream().map(c -> c.name() + ":" + CapeLibrary.sourceItemId(c)).toList());
		after.sort(null);
		p("restored", list(after));
		CapeEntry ns = all.stream().filter(c -> c.name().equals("Store Cloak")).findFirst().orElseThrow();
		String art;
		try {
			art = new String(CapeLibrary.gifBytes(ns), StandardCharsets.UTF_8);
		} catch (IOException e) {
			art = "null";
		}
		p("art-after-restore", art);
		setStore(Set.of(), false);
		tree(VeloPaths.capes());
		tree(VeloPaths.config().resolve("cosmetics-cape.json"));
	}

	static void skins() throws Exception {
		for (var s : SkinLibrary.all()) {
			p("skin", s.id() + "|" + s.name() + "|" + s.slim() + "|" + s.added());
		}
		p("equipped", SkinLibrary.equippedId());
		byte[] same = Files.readAllBytes(home.resolve("skin-same.png"));
		p("same", Optional.ofNullable(SkinLibrary.findSame(same)).map(SkinLibrary.Skin::id).orElse("null"));
		byte[] fresh = Files.readAllBytes(home.resolve("skin-new.png"));
		p("same-new", SkinLibrary.findSame(fresh) != null);
		var added = SkinLibrary.addPng("  New Skin ", fresh, true);
		p("added", added.name() + " " + added.slim() + " " + added.id().length());
		p("add-blank", SkinLibrary.addPng("  ", same, false).name());
		p("add-bad", err(() -> SkinLibrary.addPng("x", Files.readAllBytes(home.resolve("skin-bad.png")), false)));
		p("add-junk", err(() -> SkinLibrary.addPng("x", "nope".getBytes(), false)));
		SkinLibrary.rename(added, " Renamed ");
		SkinLibrary.markEquipped(added);
		p("same-new2", Optional.ofNullable(SkinLibrary.findSame(fresh)).map(SkinLibrary.Skin::name).orElse("null"));
		SkinLibrary.delete(SkinLibrary.all().get(1));
		for (var s : SkinLibrary.all()) {
			p("skin2", s.name() + "|" + s.slim());
		}
		p("equipped2", SkinLibrary.equippedId());
		SkinLibrary.delete(added);
		p("equipped3", SkinLibrary.equippedId());
		tree(SkinLibrary.dir());
		var d = java.util.Base64.getDecoder();
		p("b64", b64(d, "aGk=") + " " + b64(d, "aGk") + " " + b64(d, "a$"));
	}

	static String b64(java.util.Base64.Decoder d, String s) {
		try {
			return Arrays.toString(d.decode(s));
		} catch (IllegalArgumentException e) {
			return "null";
		}
	}

	static String guide(String id) throws IOException {
		return Files.readString(InstancePaths.gameDir(id).resolve("velo/active-profile.json"));
	}

	static void instances() throws Exception {
		for (Instance i : InstanceStore.loadAll()) {
			p("loaded", i.id() + " " + i.name() + " " + i.mcVersion() + " " + (i.icon() == null ? "null" : i.icon().kind() + "/" + i.icon().value()) + " " + i.createdAtEpochMillis() + " " + i.ramMinMb()
					+ " " + i.ramMaxMb() + " " + i.extraJvmArgs());
		}
		var a = InstanceStore.createNew("Taken", "1.21.11", InstanceIcon.builtin("sword"));
		var b = InstanceStore.createNew("  ", "26.2", InstanceIcon.custom());
		var c = InstanceStore.createNew("Taken", "26.2", InstanceIcon.builtin("diamond"));
		p("marker", guide(a.id()));
		p("marker-b", guide(b.id()));
		Files.createDirectories(VeloPaths.root().resolve("saved-profiles"));
		Files.writeString(VeloPaths.root().resolve("saved-profiles").resolve("taken.json"), "{}");
		var dd = InstanceStore.createNew("Taken", "26.2", InstanceIcon.builtin("diamond"));
		p("marker-d", guide(dd.id()));
		InstanceStore.skipGuide(c.id());
		p("guide", Files.exists(InstancePaths.gameDir(a.id()).resolve("velo/guide-pending")) + " " + Files.exists(InstancePaths.gameDir(c.id()).resolve("velo/guide-pending")));
		String g = Files.readString(InstancePaths.gameDir(a.id()).resolve("velo/guide-pending"));
		p("guide-text-shape", g.length() >= 20 && g.endsWith("Z"));
		Instance src = InstanceStore.loadAll().stream().filter(i -> i.id().equals("inst-one")).findFirst().orElseThrow();
		var dup = InstanceStore.duplicate(src, "Copy of One");
		p("dup", dup.name() + " " + dup.mcVersion() + " " + dup.ramMaxMb() + " " + (dup.icon() == null ? "null" : dup.icon().value()));
		Path dupDir = InstancePaths.dir(dup.id());
		for (Path x : walk(dupDir).subList(1, walk(dupDir).size())) {
			p("dup-file", dupDir.relativize(x));
		}
		Path zip = home.resolve("export.zip");
		Instance inst = src.withSettings(512, src.ramMaxMb(), "-Dx=<1>");
		ProfileArchive.export(inst, zip);
		var imported = ProfileArchive.importFrom(zip, "Imported", "1.8.9");
		p("imported", imported.mcVersion() + " " + imported.ramMinMb() + " " + imported.ramMaxMb() + " " + imported.extraJvmArgs());
		var generic = ProfileArchive.importFrom(home.resolve("generic.zip"), "Generic", "1.8.9");
		p("generic", generic.mcVersion() + " " + generic.ramMinMb());
		for (Instance i : List.of(imported, generic)) {
			Path dir = InstancePaths.dir(i.id());
			for (Path x : walk(dir)) {
				if (Files.isRegularFile(x)) {
					p("imported-file", dir.relativize(x));
				}
			}
		}
		for (Instance i : List.of(a, b, c, dd, dup, imported, generic)) {
			InstanceStore.delete(i);
		}
		p("deleted", InstanceStore.loadAll().size());
		tree(InstancePaths.root());
		tree(home.resolve("export.zip"));
	}

	static String rules(List<ServerProfiles.Rule> rules) {
		return list(rules.stream().map(r -> r.match() + ":" + r.value() + ":" + r.label()).toList());
	}

	static void serverprofiles() throws Exception {
		var all = ServerProfiles.all();
		for (var pr : all) {
			p("profile", pr.id() + "|" + pr.name() + "|" + list(pr.addresses()) + "|" + rules(pr.recommend()) + "|" + rules(pr.forbid()) + "|" + pr.note());
		}
		for (String addr : new String[] {"play.hypixel.net:25565", "HYPIXEL.NET", "xhypixel.net", "play.test:25566", "play.test", "  mc.hypixel.net ", ""}) {
			var found = ServerProfiles.forAddress(addr);
			p("addr", addr + " " + (found == null ? "null" : found.id()));
		}
		p("addr-none", ServerProfiles.forAddress(null) == null);
		Instance inst = InstanceStore.loadAll().stream().filter(i -> i.id().equals("inst-one")).findFirst().orElseThrow();
		var check = ServerProfiles.check(inst, all.get(0));
		List<String> hits = new ArrayList<>(check.forbidden().stream().map(h -> h.file().getFileName() + " " + h.modName() + " " + h.rule()).toList());
		hits.sort(null);
		p("forbidden", list(hits));
		p("missing", rules(check.missing()) + " clean=" + check.clean());
		SavedServerStore.saveAll(List.of(new SavedServer("s", "S", "mc.hypixel.net", 25565, null)));
		var asset = new InstalledAsset("p9", null, null, "Alpha", null, null, null, null);
		p("badges", list(ServerProfiles.badgesFor(InstancePaths.modsDir("inst-one").resolve("a.jar"), asset)));
		p("hidden", ServerProfiles.hidden("hy"));
		ServerProfiles.hide("hy");
		ServerProfiles.hide("other");
		p("hidden2", ServerProfiles.hidden("hy"));
		ServerProfiles.hide("hy");
		tree(VeloPaths.config().resolve("server-warnings-hidden.json"));
		Method parse = ServerProfiles.class.getDeclaredMethod("parse", String.class);
		parse.setAccessible(true);
		boolean threw = false;
		try {
			parse.invoke(null, "{\"profiles\":[{\"id\":\"x\"}]}");
		} catch (java.lang.reflect.InvocationTargetException e) {
			threw = true;
		}
		p("matches", threw);
	}

	static String nbt(Object o) {
		if (o == null) {
			return "null";
		}
		if (o instanceof Byte v) {
			return "b" + v;
		} else if (o instanceof Short v) {
			return "s" + v;
		} else if (o instanceof Integer v) {
			return "i" + v;
		} else if (o instanceof Long v) {
			return "l" + v;
		} else if (o instanceof Float v) {
			return "f" + v;
		} else if (o instanceof Double v) {
			return "d" + v;
		} else if (o instanceof byte[] v) {
			return "B" + Arrays.toString(v);
		} else if (o instanceof String v) {
			return "S'" + v + "'";
		} else if (o instanceof List<?> v) {
			return v.stream().map(DataCheck::nbt).collect(Collectors.joining(",", "[", "]"));
		} else if (o instanceof Map<?, ?> v) {
			return v.entrySet().stream().map(e -> e.getKey() + ":" + nbt(e.getValue())).collect(Collectors.joining(",", "{", "}"));
		} else if (o instanceof int[] v) {
			return "I" + Arrays.toString(v);
		} else if (o instanceof long[] v) {
			return "L" + Arrays.toString(v);
		}
		return "?";
	}

	static void worlds() throws Exception {
		for (WorldInfo w : WorldScanner.list(InstancePaths.dir("inst-one").resolve("saves"))) {
			p("world", w.folderName() + "|" + w.levelName() + "|" + w.gamemode().displayName() + "|" + w.hardcore() + "|" + (w.iconFile() == null ? "null" : w.iconFile().getFileName()) + "|" + w.lastPlayedEpochMillis());
		}
		p("none", WorldScanner.list(home.resolve("nothing")).size());
		Method from = WorldInfo.Gamemode.class.getDeclaredMethod("fromId", int.class);
		from.setAccessible(true);
		for (int id : new int[] {0, 1, 2, 3, 4, -1}) {
			p("mode", ((WorldInfo.Gamemode) from.invoke(null, id)).displayName());
		}
		p("datapacks", rel(WorldScanner.datapacksDir(home.resolve("w"))));
		try (var in = Files.newInputStream(InstancePaths.dir("inst-one").resolve("saves/World A/level.dat"))) {
			p("nbt", nbt(NbtReader.readGzipCompound(in)));
		}
		boolean bad = false;
		try (var in = Files.newInputStream(InstancePaths.dir("inst-one").resolve("saves/Broken/level.dat"))) {
			NbtReader.readGzipCompound(in);
		} catch (IOException e) {
			bad = true;
		}
		p("nbt-bad", bad);
		Path saves = home.resolve("saves-out");
		for (String src : new String[] {"import-src/My World", "world.zip", "flat.zip", "world.zip", "import-src", "evil.zip", "generic.zip", "import-src/My World/level.dat"}) {
			String r;
			try {
				r = WorldImporter.importWorld(home.resolve(src), saves);
			} catch (IOException e) {
				r = ("ERR " + e.getMessage()).replace(home.toString(), "HOME");
			}
			p("import", src + " -> " + r);
		}
		p("escape", Files.exists(home.resolve("escape.txt")) || Files.exists(saves.getParent().resolve("escape.txt")));
		tree(saves);
		WorldImporter.deleteTree(saves.resolve("My World"));
		WorldImporter.deleteTree(home.resolve("nothing"));
		p("deleted", Files.exists(saves.resolve("My World")));
	}

	static void modpack() throws Exception {
		Method read = ModpackInstaller.class.getDeclaredMethod("readIndex", Path.class);
		read.setAccessible(true);
		var idx = (net.veloclient.launcher.modpack.MrpackIndex) read.invoke(null, home.resolve("pack.mrpack"));
		p("index", idx.name() + " " + idx.game() + " " + idx.versionId() + " " + idx.summary() + " " + idx.files().size() + " " + idx.minecraftVersion());
		for (var fl : idx.files()) {
			p("file", fl.path() + " " + fl.clientSupported() + " " + (fl.downloads() == null ? 0 : fl.downloads().size()) + " " + fl.fileSize());
		}
		String noIndex = "";
		try {
			read.invoke(null, home.resolve("world.zip"));
		} catch (java.lang.reflect.InvocationTargetException e) {
			noIndex = e.getCause().getMessage();
		}
		p("no-index", noIndex);
		String sha1 = sha1(home.resolve("pack.mrpack"));
		var file = new ModrinthClient.VersionFile("http://127.0.0.1:" + port + "/files/pack.mrpack", "pack.mrpack", new ModrinthClient.FileHashes(sha1, null), true, Files.size(home.resolve("pack.mrpack")));
		var version = new ModrinthClient.ProjectVersion(null, null, null, null, null, null, List.of(file), null, null, null, null);
		var inst = InstanceStore.createNew("Pack Target", "1.21.11", InstanceIcon.builtin("diamond"));
		List<String> progress = new ArrayList<>();
		var r = ModpackInstaller.apply(inst.id(), version, f -> progress.add(d(f)));
		p("applied", r.packName() + " " + r.minecraftVersion() + " " + r.filesInstalled());
		p("progress", String.join(",", progress));
		Path dir = InstancePaths.dir(inst.id());
		for (String rp : new String[] {"mods/real.jar", "config/nested/real.txt", "config/over.txt", "options.txt", "mods/serveronly.jar", "mods/nodownload.jar"}) {
			p("pack-file", rp + " " + (Files.exists(dir.resolve(rp)) ? Files.readString(dir.resolve(rp)) : "null"));
		}
		p("escape", Files.exists(home.resolve(".velo-client-dev/escape.jar")) || Files.exists(dir.getParent().resolve("escape.jar")) || Files.exists(dir.resolve("../evil.txt")));
		var empty = new ModrinthClient.ProjectVersion(null, null, null, null, null, null, List.of(), null, null, null, null);
		p("no-file", err(() -> ModpackInstaller.apply(inst.id(), empty, f -> { })));
		InstanceStore.delete(inst);
	}

	static String sha1(Path file) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(file)));
	}

	static void schematic() throws Exception {
		for (String n : new String[] {"Kelpinator_V6.litematic", "a-b.c_d  e.nbt", "  Weird!! Name #1.schem", "noext", ".hidden", "UPPER.CASE.file.x", "ünï.litematic", ""}) {
			p("normalize", n + " => " + SchematicMatchCache.normalize(n));
		}
		String body = "{\"posts\":[{\"title\":\"A <b>\",\"slug\":\"a-b\",\"thumbnail\":\"t/1.png\",\"authorUsername\":\"me\",\"downloadCount\":5,\"viewCount\":9,\"displayType\":\"x\",\"tags\":[{\"name\":\"n\",\"slug\":\"s\",\"colorHex\":\"#fff\"}]},{\"title\":\"B\",\"thumbnail\":\" \"},{\"slug\":\"c\",\"thumbnail\":null}]}";
		Gson gson = new Gson();
		JsonObject response = JsonParser.parseString(body).getAsJsonObject();
		for (var el : response.getAsJsonArray("posts")) {
			var h = gson.fromJson(el, PhantomMarketClient.SearchHit.class);
			p("hit", h.title() + " " + h.slug() + " " + h.thumbnailUrl() + " " + h.authorUsername() + " " + h.downloadCount() + " " + h.viewCount() + " " + h.displayType() + " " + (h.tags() == null ? "null" : h.tags().size()));
		}
		p("no-posts", JsonParser.parseString("{}").getAsJsonObject().has("posts") ? 1 : 0);
		p("post-url", PhantomMarketClient.postUrl("abc"));
		Path dir = home.resolve("schem");
		Files.createDirectories(dir);
		Map<String, SchematicMatch> m = SchematicMatchCache.load(dir);
		p("fresh", m.isEmpty());
		for (String k : new String[] {"Kelp.litematic", "b.nbt", "zeta.schem", "alpha.schem", "m1", "m2", "m3", "m4", "m5", "m6", "m7", "m8", "m9", "m10", "m11", "m12", "m13"}) {
			m.put(k, new SchematicMatch("T <" + k + ">", null, "https://x/post/1", k.length() % 2 == 0));
		}
		m.put("none", SchematicMatch.none());
		SchematicMatchCache.save(dir, m);
		Map<String, SchematicMatch> again = SchematicMatchCache.load(dir);
		p("loaded", "false " + again.size());
		again.put("late.schem", SchematicMatch.none());
		SchematicMatchCache.save(dir, again);
		Files.writeString(dir.resolve(".velo-schematic-matches.json"), "{broken");
		p("broken", SchematicMatchCache.load(dir).isEmpty());
		SchematicMatchCache.save(dir, m);
		tree(dir);
	}

	static void media() throws Exception {
		List<byte[]> jpegs = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			byte[] full = {(byte) 0xFF, (byte) 0xD8, (byte) i, (byte) i, (byte) i, (byte) 0xFF, (byte) 0xD9};
			jpegs.add(Arrays.copyOf(full, 5 + i % 3));
		}
		Path file = home.resolve("clip.avi");
		MjpegAvi.write(file, jpegs, 29.97, 640, 360);
		p("avi", sha(Files.readAllBytes(file)));
		var clip = MjpegAvi.read(file);
		p("clip", clip.frames().size() + " " + d(clip.fps()) + " " + clip.width() + " " + clip.height() + " " + d(clip.seconds()));
		for (int i = 0; i < clip.frames().size(); i++) {
			p("frame", sha(clip.frames().get(i)));
		}
		MjpegAvi.write(file, List.of(), 15.0, 2, 3);
		p("avi-empty", sha(Files.readAllBytes(file)));
		var e = MjpegAvi.read(file);
		p("clip-empty", e.frames().size() + " " + d(e.seconds()));
		Files.writeString(file, "RIFF\0\0\0\0AVI garbage garbage");
		p("clip-garbage", MjpegAvi.read(file).frames().size());
		Method fmt = ClipTools.class.getDeclaredMethod("fmt", double.class);
		fmt.setAccessible(true);
		for (double v : new double[] {0.0, 1.5, 0.0005, 62.12345, 119.9995}) {
			p("fmt", fmt.invoke(null, v));
		}
		for (String u : new String[] {"https://velo-client.com/c/AbCdEfGh12", "see velo-client.com/c/AbCdEfGh123", "velo-client.com/c/short", "velo-client.com/c/AbCdEfGh12 more", ""}) {
			p("share-id", u + " " + (ClipTools.shareId(u) == null ? "null" : ClipTools.shareId(u)));
		}
		JsonObject meta = JsonParser.parseString("{\"shareUrl\":\"https://velo-client.com/c/x\",\"shareExpires\":99999999999999}").getAsJsonObject();
		p("shared-url", net.veloclient.launcher.media.ClipSharing.sharedUrl(meta));
		var old = JsonParser.parseString("{\"shareUrl\":\"u\",\"shareExpires\":5}").getAsJsonObject();
		var forever = JsonParser.parseString("{\"shareUrl\":\"u\"}").getAsJsonObject();
		p("shared-url2", net.veloclient.launcher.media.ClipSharing.sharedUrl(old) + " " + net.veloclient.launcher.media.ClipSharing.sharedUrl(forever) + " " + net.veloclient.launcher.media.ClipSharing.sharedUrl(null));
		for (String name : new String[] {"anim.gif", "big.gif"}) {
			if (!Files.exists(home.resolve(name))) {
				continue;
			}
			byte[] bytes = Files.readAllBytes(home.resolve(name));
			String[] labels = {"full", "128", "37", "cape", "cape1"};
			for (String label : labels) {
				var dec = switch (label) {
					case "full" -> GifFrames.decode(new ByteArrayInputStream(bytes));
					case "128" -> GifFrames.decode(new ByteArrayInputStream(bytes), 128);
					case "37" -> GifFrames.decode(new ByteArrayInputStream(bytes), 37);
					case "cape" -> GifFrames.decodeCape(new ByteArrayInputStream(bytes), 4);
					default -> GifFrames.decodeCape(new ByteArrayInputStream(bytes), 1);
				};
				p("gif", name + " " + label + " " + dec.width() + "x" + dec.height() + " " + dec.frames().size());
				for (var fr : dec.frames()) {
					var img = fr.image();
					int[] argb = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
					ByteBuffer bb = ByteBuffer.allocate(argb.length * 4);
					for (int v : argb) {
						// the same bytes as RGBA, with colour channels zeroed where the pixel is clear (Java's compositing keeps them)
						bb.put((byte) (v >> 16)).put((byte) (v >> 8)).put((byte) v).put((byte) (v >>> 24));
					}
					p("gif-frame", fr.delayMillis() + " " + img.getWidth() + "x" + img.getHeight() + " " + sha(bb.array()));
				}
				if (!dec.frames().isEmpty()) {
					p("cape-region", GifFrames.isCapeRegion(dec.frames().get(0).image()));
				}
			}
		}
	}

	static String show(Object v) {
		if (v == null) {
			return "null";
		} else if (v instanceof Long l) {
			return "i" + l;
		} else if (v instanceof Double r) {
			return "r" + r;
		} else if (v instanceof String s) {
			return "s" + s;
		} else if (v instanceof byte[] b) {
			return "b" + Arrays.toString(b);
		}
		return "?";
	}

	static void sqlite() throws Exception {
		for (String sql : new String[] {"CREATE TABLE t (a INT, b TEXT, PRIMARY KEY (a))", "CREATE TABLE \"q\" ([x] INT, `y` TEXT, \"z w\" X, UNIQUE (x, y), CONSTRAINT c CHECK (x > (1)))", "", "no parens", "CREATE TABLE t ()", "CREATE TABLE t (a, , b)"}) {
			p("columns", sql + " => " + SqliteReader.columns(sql));
		}
		Path root = home.resolve(".local/share/noriskclientv3");
		var db = new SqliteReader(root.resolve("meta/app.db"));
		for (String table : new String[] {"profiles", "profile_disabled_norisk_mods", "nope"}) {
			for (var row : db.table(table)) {
				p(table, row.entrySet().stream().map(e -> e.getKey() + "=" + show(e.getValue())).collect(Collectors.joining(";")));
			}
		}
		var mods = db.table("profile_mods");
		p("profile_mods", mods.size() + " " + mods.stream().map(r -> show(r.get("file_name"))).limit(3).collect(Collectors.joining(",")));
		p("profile_mods-last", show(mods.get(mods.size() - 1).get("file_name")));
		boolean notSqlite = false;
		try {
			new SqliteReader(home.resolve("world.zip"));
		} catch (IOException e) {
			notSqlite = true;
		}
		p("not-sqlite", notSqlite);
		for (var pr : NoRiskMods.profiles(root)) {
			p("profile", pr.id() + " " + pr.name() + " " + root.relativize(pr.dir()) + " " + pr.mcVersion() + " " + pr.loader() + " " + pr.pack());
			List<String> missing = new ArrayList<>();
			var jars = NoRiskMods.profileJars(root, pr, missing);
			p("jars", list(jars.stream().map(j -> root.relativize(j).toString()).toList()) + " missing=" + list(missing));
			p("count", NoRiskMods.count(NoRiskMods.sourceModsDir(pr)));
			p("via-marker", list(NoRiskMods.jars(NoRiskMods.sourceModsDir(pr)).stream().map(j -> root.relativize(j).toString()).toList()));
		}
		Path r = NoRiskMods.rootOf(root.resolve("profiles/p1/mods"));
		p("root-of", r == null ? "null" : home.relativize(r).toString());
		p("root-of-none", NoRiskMods.rootOf(home.resolve("nothing")));
		p("last-played", NoRiskMods.lastPlayedVersion(root.resolve("profiles/p1")) + " " + NoRiskMods.lastPlayedVersion(root.resolve("profiles/p2")));
		Files.createDirectories(root.resolve("profiles/p1/mods/nrc-26.2-fabric"));
		Files.writeString(root.resolve("profiles/p1/mods/nrc-26.2-fabric/inner.jar"), "x");
		p("plain", list(NoRiskMods.jars(root.resolve("profiles/p1/mods")).stream().map(j -> root.relativize(j).toString()).toList()));
	}

	static String relOrNull(Path p) {
		return p == null ? "null" : rel(p);
	}

	static String srcLine(ClientImport.Source s) {
		return s.client() + " | " + s.name() + " | game=" + relOrNull(s.gameDir()) + " mods=" + relOrNull(s.modsDir()) + " " + s.mcVersion() + " " + s.loader() + " rp=" + relOrNull(s.resourcePacksDir())
				+ " sp=" + relOrNull(s.shaderPacksDir()) + " | opt=" + s.hasOptions() + " srv=" + s.hasServers() + " mods#" + s.modCount() + " rp#" + s.resourcePackCount() + " sp#" + s.shaderPackCount()
				+ " w#" + s.worldCount() + " cfg=" + s.hasConfig() + " saves=" + relOrNull(s.savesDir()) + " cfgdir=" + relOrNull(s.configDir());
	}

	static void clientimport() throws Exception {
		List<ClientImport.Source> sources = new ArrayList<>(ClientImport.detect());
		sources.sort(Comparator.comparing(ClientImport.Source::client).thenComparing(ClientImport.Source::name));
		for (var s : sources) {
			p("source", srcLine(s));
		}
		p("clients", String.join(",", ClientImport.CLIENTS));
		int shown = 0;
		for (var s : sources) {
			if (shown < 3 && (s.client().equals("Minecraft Launcher") || s.client().equals("Prism / MultiMC"))) {
				shown++;
				for (var m : ClientImport.listMods(s)) {
					p("mod", m.name() + " " + rel(m.jar()));
				}
			}
		}
		Object[][] libs = {{"/m/dependencies/fabric-x-v1-1.0+abcdef0123456789.jar", null}, {"/m/a.jar", "fabric-api-base"}, {"/m/a.jar", "mixinextras"}, {"/m/a.jar", "sodium"},
				{"/m/dependencies/x-ABCDEF0123456789.jar", null}, {"/m/dependencies/x-0123456789abcdef.jar", null}};
		for (Object[] l : libs) {
			p("library", l[0] + " " + l[1] + " " + ClientImport.bundledLibrary(Path.of((String) l[0]), (String) l[1]));
		}
		for (String id : new String[] {"OneConfig", "polyplus-x", "sodium", null, "oneclient"}) {
			p("own", id + " " + ClientImport.otherClientsOwnMod(id));
		}
		var target = InstanceStore.createNew("Import Target", "1.21.11", InstanceIcon.builtin("diamond"));
		Files.writeString(InstancePaths.gameDir(target.id()).resolve("options.txt"), "fov:0.1\nkeep:me\n");
		for (var pick : sources) {
			if (!List.of(".minecraft", "My Prism", "CF Pack", "NoRisk Profile One").contains(pick.name())) {
				continue;
			}
			String result = ClientImport.importInto(pick, new ClientImport.Options(true, true, true, true, true, true, true), target.id(), "1.21.11", s -> { }, fr -> { });
			p("import", pick.name() + " => " + result);
		}
		Path dir = InstancePaths.dir(target.id());
		for (Path x : walk(dir)) {
			if (!Files.isRegularFile(x)) {
				continue;
			}
			String r = dir.relativize(x).toString();
			if (r.startsWith("velo/")) {
				continue;
			}
			p("imported", r + " " + (r.endsWith(".txt") || r.endsWith(".before-import") ? Files.readString(x).replace("\n", "\\n") : ""));
		}
		InstanceStore.delete(target);
	}

	static String fixed(double v, int d) {
		return String.format(java.util.Locale.ROOT, "%." + d + "f", v);
	}

	static void purefns() throws Exception {
		double[][] fx = {{0.0, 3}, {1.0, 3}, {0.12345, 3}, {0.0005, 3}, {0.0015, 3}, {1.0, 3}, {2.5, 0}, {0.125, 2}, {1e-7, 3}, {62.12345, 3}, {123456.789, 1}, {-0.5, 0}, {0.995, 2}};
		for (double[] x : fx) {
			p("fixed", x[0] + " " + (int) x[1] + " " + fixed(x[0], (int) x[1]));
		}
		for (double v : new double[] {0.0, -0.0, 1.0, 0.1, 100.0, 1234567.0, 12345678.0, 1.0e7, 0.001, 0.0001, 3.14159e-5, 1.0 / 3.0, 1.7976931348623157e308}) {
			p("double", d(v));
		}
		for (float v : new float[] {0.0f, 1.0f, 0.6f, 16777216.0f, 1.0e10f, 3.4028235e38f, 0.1f, 100.5f}) {
			p("float", f(v));
		}
		for (String s : new String[] {"  hi  ", "\u00a0x\u00a0", "\tx\n", "\u2003y\u2003"}) {
			p("strip", s.strip() + " " + s.trim());
		}
		for (String s : new String[] {"My Cloak!", "A--B__C  d", "ÄÖ", "", "---", "x y"}) {
			p("sanitize", s + " " + s.toLowerCase().replaceAll("[^a-z0-9_-]+", "-"));
		}
	}

	static void clips() throws Exception {
		Path tools = home.resolve("fake-tools");
		Path found = ClipTools.findFfmpeg(tools);
		p("find", found == null ? "null" : rel(found));
		p("find-none", ClipTools.findFfmpeg(home.resolve("nothing")) == null ? "null" : "found");
		p("tools-dir", ".velo-client-dev/tools/ffmpeg");
		Path ff = tools.resolve("ffmpeg");
		Path old = tools.resolve("ffmpeg-old");
		Path none = tools.resolve("ffmpeg-none");
		for (var x : new Object[][] {{"full", ff}, {"old", old}, {"none", none}}) {
			Path pth = (Path) x[1];
			p("encoders", x[0] + " " + ClipTools.hasEncoder(pth, "libx264") + " " + ClipTools.hasEncoder(pth, "libsvtav1") + " " + ClipTools.hasEncoder(pth, "libopus"));
		}
		for (String src : new String[] {"x.mp4", "missing.mp4", "audio.mp3"}) {
			try {
				var i = ClipTools.probe(ff, src);
				p("probe", d(i.seconds()) + " " + i.width() + " " + i.height() + " " + d(i.fps()) + " " + i.audio());
			} catch (IOException e) {
				p("probe", "ERR " + e.getMessage());
			}
		}
		for (var x : new Object[][] {{"full", ff}, {"old", old}, {"none", none}}) {
			Path pth = (Path) x[1];
			String n = (String) x[0];
			Path dir = home.resolve("clip-out");
			Files.createDirectories(dir);
			ClipTools.trim(pth, Path.of("in.mp4"), dir.resolve("trim-" + n + ".mp4"), 1.5, 4.0);
			ClipTools.trim(pth, Path.of("in.mp4"), dir.resolve("trim2-" + n + ".mp4"), 3.0, 3.0);
			ClipTools.thumbnail(pth, Path.of("in.mp4"), -5.0, dir.resolve("thumb-" + n + ".jpg"));
			ClipTools.compressForSharing(pth, Path.of("in.mp4"), dir.resolve("share-" + n + ".mp4"), 0.0, 4);
			ClipTools.compressForSharing(pth, Path.of("in.mp4"), dir.resolve("share-last-" + n + ".mp4"), 120.0, 2);
		}
		// FFFAIL is set for the whole child process by the gate script's second pass; the failure text comes from a script flag file
		String failed;
		try {
			Files.writeString(tools.resolve("plain/fail"), "1");
			ClipTools.trim(tools.resolve("plain/ffmpeg"), Path.of("in.mp4"), home.resolve("clip-out/fail.mp4"), 0.0, 1.0);
			failed = "ok";
		} catch (IOException e) {
			failed = e.getMessage();
		}
		p("fail", failed);
		String text = Files.exists(home.resolve("ffmpeg.log")) ? Files.readString(home.resolve("ffmpeg.log")).replace(home.toString(), "HOME") : "";
		p("ffmpeg-log", text.replace("\n", "\\n"));
	}

	static void online() throws Exception {
		String base = "http://127.0.0.1:" + port;
		Files.writeString(VeloPaths.config().resolve("network.json"), "{\"serverUrl\": \"" + base + "/\"}");
		p("base", LauncherSocial.baseUrl().replace(base, "BASE"));
		Files.deleteIfExists(VeloPaths.root().resolve("cache/cosmetics/launcher-catalog.json"));
		int before = WingsCatalog.all().size();
		p("refresh-anon", WingsCatalog.refresh());
		p("refresh-again", WingsCatalog.refresh());
		p("wings", before + " " + WingsCatalog.all().size());
		try (Stream<Path> s = Files.list(VeloPaths.root().resolve("cache/cosmetics/files"))) {
			p("cached", list(s.map(x -> x.getFileName().toString()).sorted().toList()));
		}
		Path mismatch = WingsCatalog.file(sha("gifnew"));
		p("file-mismatch", mismatch == null ? "null" : mismatch.getFileName());
		Field fetched = ServerProfiles.class.getDeclaredField("fetchedAt");
		fetched.setAccessible(true);
		fetched.setLong(null, 0);
		List<String> first = ServerProfiles.all().stream().map(ServerProfiles.Profile::id).toList();
		Thread.sleep(1500);
		List<String> second = ServerProfiles.all().stream().map(ServerProfiles.Profile::id).toList();
		p("profiles", list(first) + " -> " + list(second));
		p("cache-file", Files.readString(VeloPaths.root().resolve("cache/server-profiles.json")).length());
		Field token = LauncherSocial.class.getDeclaredField("token");
		token.setAccessible(true);
		token.set(null, "tok");
		Instance inst = InstanceStore.loadAll().stream().filter(i -> i.id().equals("inst-one")).findFirst().orElseThrow();
		var shared = ProfileShare.share(inst, true);
		p("share", shared.code() + " " + shared.skipped());
		shared = ProfileShare.share(inst, false);
		p("share2", shared.code() + " " + shared.skipped());
		for (String code : new String[] {"velo-abc234", "VELO ABC-234", "ABC234", "abc23", "VELO-ZZZZZZ", "  Velo-ABC234  "}) {
			String r;
			try {
				r = ProfileShare.fetch(code).toString();
			} catch (IOException e) {
				r = "ERR " + e.getMessage();
			}
			p("fetch", "\"" + code + "\" " + r);
		}
		var v = ProfileShare.fetch("ABC234");
		List<String> progress = new ArrayList<>();
		var made = ProfileShare.install(v, "From Code", (s, fr) -> progress.add(s + "@" + d(fr)));
		p("install", list(progress));
		Path dir = InstancePaths.dir(made.id());
		p("installed", made.mcVersion() + " " + (Files.exists(dir.resolve("options.txt")) ? Files.readString(dir.resolve("options.txt")).replace("\n", "\\n") : "null"));
		p("guide", Files.exists(dir.resolve("velo/guide-pending")));
		InstanceStore.delete(made);
		Path mp4 = home.resolve("up.mp4");
		Files.writeString(mp4, "not really a video");
		Path thumb = home.resolve("up.jpg");
		Files.writeString(thumb, "jpg");
		var http = java.net.http.HttpClient.newHttpClient();
		Map<String, String> meta = new LinkedHashMap<>();
		meta.put("seconds", "12.5");
		meta.put("width", "1920");
		meta.put("trigger", "a b&c");
		var r = ClipTools.upload(http, base, "tok", mp4, thumb, meta);
		p("upload", r.id() + " " + r.url() + " " + r.expiresAt());
		p("upload-denied", err(() -> ClipTools.upload(http, base, "badtoken", mp4, thumb, meta)));
		p("upload-nothumb", ClipTools.upload(http, base, "tok", mp4, home.resolve("nothing.jpg"), Map.of()).id());
		boolean ok = true;
		ClipTools.report(http, base, "tok", "AbCdEfGh12", "spam", "line\n\"two\"");
		p("report", ok);
		ClipTools.report(http, base, null, "x", "c", "");
		p("report-anon", ok);
		p("report-denied", err(() -> ClipTools.report(http, base, "badtoken", "x", "c", "r")));
	}
}

package net.veloclient.velo.client.cosmetics.aura;

import net.veloclient.velo.client.cosmetics.CosmeticsCatalog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Auras: animated effects around the player ({@link AuraEffects}), Velo Store items {@code aura_<id>}.
 * The animations are code, so only the known ones exist; the server's catalog says which are
 * for sale and at what price. Which one is equipped and how each is worn ({@link AuraEffects.Settings})
 * is saved in {@code config/cosmetics-aura.json} and goes out with the Velo Network heartbeat, so
 * other Velo Client players see it too.
 */
public final class AuraManager {

	public static final String ITEM_PREFIX = "aura_";

	/** The auras, in the order the Store shows them. */
	public static final List<String> IDS = List.of("orbit", "ember", "frost", "void", "storm", "matrix", "inferno", "bloom", "heartbeat", "aurora", "hologram", "festive",
			"seraph", "sakura", "galaxy", "crystal", "soul", "butterfly", "bass", "firework", "dragon", "ribbon",
			"raincloud", "koi", "blades", "lantern", "chrono", "pyjama", "lucky",
			"payday", "cosmos", "runes", "toxic", "stacker", "satellite", "dominoes", "isles",
			"bees", "coaster", "library", "hearts", "bubbles", "reef", "blaze", "snowflakes",
			"gems", "wyrm", "armory", "monarchs", "imperial", "jukebox", "levelup",
			"wildfire", "riptide", "overgrowth", "voltage", "spiritfire", "crescent", "cyclone", "shade", "frostbite", "starburst",
			"blackhole", "planets", "nebula", "nightwing", "jellyfish", "ufo", "glitch", "ghosts", "arcade", "tempest");

	public record AuraType(String id, String name, String description, int price, boolean inStore, int accent) {
		public String itemId() {
			return ITEM_PREFIX + id;
		}

		public AuraEffects.Kind kind() {
			return AuraEffects.kind(id);
		}
	}

	public record Worn(String id, AuraEffects.Settings settings) {
	}

	private record EquipState(String auraId, Map<String, AuraEffects.Settings> perAura) {
	}

	private static final Map<String, String[]> FALLBACK = Map.ofEntries(
			Map.entry("orbit", new String[] {"Celestial Orbit", "Three tilted rings of stars circle you, each trailing a comet tail."}),
			Map.entry("ember", new String[] {"Ember Spiral", "Embers spiral up from your feet in a double helix and drift away as you move."}),
			Map.entry("frost", new String[] {"Frost Halo", "A crown of glittering ice above your head and soft snow falling all around you."}),
			Map.entry("void", new String[] {"Void Rift", "A pulsing rune circle at your feet pulls dark wisps in from all around."}),
			Map.entry("storm", new String[] {"Storm Sparks", "Lightning arcs crackle around your body and throw off bright sparks."}),
			Map.entry("matrix", new String[] {"Code Rain", "Glowing green code rains down a cylinder of light around you - digits and glyphs flicker as they fall."}),
			Map.entry("inferno", new String[] {"Inferno", "A roaring column of fire licks up around you, white-hot at your feet, throwing sparks into the air."}),
			Map.entry("bloom", new String[] {"Bloom", "Vines spiral up around you, leaf out and burst into glowing flowers while fireflies blink and petals drift down."}),
			Map.entry("heartbeat", new String[] {"Heartbeat", "A ring of hearts pulses to a heartbeat around you as more hearts float up and fade."}),
			Map.entry("aurora", new String[] {"Aurora", "Northern-lights curtains wave around you in green, cyan and violet, with stars rising through them."}),
			Map.entry("hologram", new String[] {"Hologram", "A hexagon plate glows under you while scan rings sweep up your body, data glyphs orbit and bits of light rise."}),
			Map.entry("festive", new String[] {"Festive", "A garland of Christmas lights spirals up around you, baubles circle, a star shines above and snow drifts down."}),
			Map.entry("seraph", new String[] {"Seraph", "A golden halo floats above your head, soft light falls around you and glowing feathers drift down, rocking as they fall."}),
			Map.entry("sakura", new String[] {"Sakura Storm", "Pixel cherry blossom petals drift down round you, tumbling as they fall."}),
			Map.entry("galaxy", new String[] {"Galaxy", "A spiral galaxy turns at your feet - star arms, glowing nebula clouds, rising star dust and shooting stars overhead."}),
			Map.entry("crystal", new String[] {"Amethyst", "Crystals float around you, slowly turning and flashing in the light, shedding sparkles over a ring of small crystals."}),
			Map.entry("soul", new String[] {"Soulfire", "Soul flames circle you like will-o'-wisps, trailing ghostly smoke above a ring of flickering blue flames."}),
			Map.entry("butterfly", new String[] {"Butterflies", "Glowing butterflies flutter around you on looping paths, wings beating, dropping glitter as they fly."}),
			Map.entry("bass", new String[] {"Bass Drop", "An equalizer ring bounces around your feet to a beat - every kick sends a shockwave across the ground."}),
			Map.entry("firework", new String[] {"Fireworks", "Rockets launch around you and burst overhead into peonies, rings and golden willows that crackle as they fall."}),
			Map.entry("dragon", new String[] {"Yin & Yang", "Two spirit dragons, one of light and one of shadow, chase each other around you above a turning yin-yang, breathing sparks."}),
			Map.entry("ribbon", new String[] {"Silk Ribbons", "Ribbons of light twist and ripple around you like a dancer's silk, shedding shimmering dust."}),
			Map.entry("raincloud", new String[] {"Rain Cloud", "A little rain cloud follows you around - rain splashes at your feet and now and then a lightning bolt strikes beside you."}),
			Map.entry("koi", new String[] {"Koi Pond", "A glowing pond spreads at your feet - koi circle through it, lily pads drift and ripples spread across the water."}),
			Map.entry("blades", new String[] {"Spirit Blades", "Spectral swords hover tip-down in a ring around you, and one by one dive into the ground in a burst of sparks."}),
			Map.entry("lantern", new String[] {"Sky Lanterns", "Paper sky lanterns rise glowing around you from a ring of flickering tea lights."}),
			Map.entry("chrono", new String[] {"Timekeeper", "A clock dial turns at your feet with its hands sweeping round, gyroscope rings spin around you and gears turn above your shoulders."}),
			Map.entry("pyjama", new String[] {"Pyjama", "Bedtime: a crescent moon rocks over your head, a ring of stars twinkles round it, sleepy Zzz float up and little clouds drift at your feet - in any colour you like."}),
			Map.entry("lucky", new String[] {"Lucky", "LuckySMP's lucky blocks in the colours of every tier circle you, hopping one by one, throwing out gold coins and turning into the next tier."}),
			Map.entry("payday", new String[] {"Payday", "Banknotes flutter down around you, turning over as they fall, while a few more wind round you - chunky pixel bills, nothing else."}),
			Map.entry("cosmos", new String[] {"Pixel Cosmos", "A tilted band of star dust circles your waist, comets streak round you with tails of little cubes and a small cube moon goes round with them."}),
			Map.entry("runes", new String[] {"Arcane Runes", "Four runes circle you at chest height, motes of light stream in from all around and a rune circle lights up at your feet, sign after sign."}),
			Map.entry("toxic", new String[] {"Toxic Slime", "Little slime cubes hop around you and squash flat where they land in a splash of drops, leaving puddles behind."}),
			Map.entry("stacker", new String[] {"Stacker", "Pieces of four blocks wind round you, turning in quarter steps - one after another they come apart into their blocks and snap back together."}),
			Map.entry("satellite", new String[] {"Satellite", "A little satellite - a body and two solar panels, a light blinking on top - circles you on a tilted orbit and leaves a neat dotted trail."}),
			Map.entry("dominoes", new String[] {"Dominoes", "A ring of dominoes stands round your feet and topples one after another - the wave runs all the way round while a second one stands them up again behind it."}),
			Map.entry("isles", new String[] {"Sky Isles", "Tiny floating islands bob round your feet - grass on earth on a tip of stone, with trees, flowers and a boulder - and crumbs of earth fall from them."}),
			Map.entry("bees", new String[] {"Busy Bees", "Striped little bees buzz round you and dip down to a ring of pixel flowers at your feet, honey dripping behind them."}),
			Map.entry("coaster", new String[] {"Mine Coaster", "Three minecarts race round your legs on floating rails, slow over the top and fast through the valley."}),
			Map.entry("library", new String[] {"Enchanter", "Bookshelves ring your feet while enchanting letters drift to the open book turning over your head."}),
			Map.entry("hearts", new String[] {"Full Health", "Your own ten hearts circle you: they show your real health and flash when you take a hit."}),
			Map.entry("bubbles", new String[] {"Deep Breath", "Breath bar bubbles drift up round you. Under water they line up and pop one by one as your air runs out."}),
			Map.entry("reef", new String[] {"Coral Reef", "Corals and swaying kelp grow round your feet while shoals of pixel fish swim circles round you."}),
			Map.entry("blaze", new String[] {"Little Blazes", "Three little blazes float round you, their rods turning, smoke rising off them."}),
			Map.entry("snowflakes", new String[] {"Snowflakes", "Big pixel snowflakes turn slowly round you while snow falls."}),
			Map.entry("gems", new String[] {"Gemstones", "Diamonds, emeralds and amethysts float round you, turning and glinting."}),
			Map.entry("wyrm", new String[] {"Block Dragon", "A little block dragon winds round you with beating wings and breathes purple sparks."}),
			Map.entry("armory", new String[] {"Armory", "Six iron swords hover round you, flip over one by one, then level out into a star and whirl."}),
			Map.entry("monarchs", new String[] {"Monarchs", "Pixel butterflies in orange, gold and blue flutter round you both ways."}),
			Map.entry("imperial", new String[] {"Chinese Dragon", "A long red and gold Chinese dragon coils round you from your feet to your shoulders, chasing a glowing pearl."}),
			Map.entry("jukebox", new String[] {"Jukebox", "A jukebox and three records circle you, jumping to the beat as pixel notes float out of them."}),
			Map.entry("levelup", new String[] {"Level Up", "Experience orbs wind up round you and stream in until rings of them shoot up."}),
			Map.entry("wildfire", new String[] {"Wildfire", "Pixel flames lick up round your legs, frame by frame, and tear off into little fires."}),
			Map.entry("riptide", new String[] {"Riptide", "Pixel waves roll round your waist, curl over, break into foam and throw drops."}),
			Map.entry("overgrowth", new String[] {"Overgrowth", "Vines climb up round you, unfold their leaves, bud and burst into flower."}),
			Map.entry("voltage", new String[] {"Voltage", "Pixel lightning cracks round you, bolt after bolt, and leaves sparks hanging in the air."}),
			Map.entry("spiritfire", new String[] {"Spirit Fire", "Little ghost flames with faces drift round you, trailing blue fire."}),
			Map.entry("crescent", new String[] {"Crescent", "A pixel sword slash sweeps round you, first one way, then the other."}),
			Map.entry("cyclone", new String[] {"Cyclone", "Pixel gusts of wind whip round you, curl up and blow out."}),
			Map.entry("shade", new String[] {"Shade", "Shadow tendrils sway up round your legs while eyes open and blink in the dark."}),
			Map.entry("frostbite", new String[] {"Frostbite", "Ice crystals grow in the air round you, glint and shatter."}),
			Map.entry("starburst", new String[] {"Starburst", "Little pixel fireworks go off all round you in every colour."}),
			Map.entry("blackhole", new String[] {"Black Hole", "Black holes drift round you with turning disks, swallowing loose pixels."}),
			Map.entry("planets", new String[] {"Planets", "Five little planets turn on their orbits round you, ringed Saturn among them."}),
			Map.entry("nebula", new String[] {"Spiral Galaxy", "Tiny spiral galaxies turn round you while comets shoot past."}),
			Map.entry("nightwing", new String[] {"Bat Swarm", "A swarm of bats flutters round you in both directions."}),
			Map.entry("jellyfish", new String[] {"Jellyfish", "Glossy jellyfish pulse their way up round you between bubbles."}),
			Map.entry("ufo", new String[] {"UFOs", "Flying saucers hover round you and beam up little cows."}),
			Map.entry("glitch", new String[] {"Glitch", "Skulls from a broken screen tear, flicker and jump around you."}),
			Map.entry("ghosts", new String[] {"Ghosts", "Little pixel ghosts float round you, say boo and fall apart into pixels."}),
			Map.entry("arcade", new String[] {"Arcade", "Pixel critters march round you while two little ships circle and shoot them down."}),
			Map.entry("tempest", new String[] {"Thunderstorm", "Thunderclouds gather round your head, pouring rain and flashing."}));

	private static boolean loaded;
	private static String equippedId;
	private static final Map<String, AuraEffects.Settings> SETTINGS = new HashMap<>();
	private static String previewId;
	private static boolean previewActive;
	private static final Map<Object, AuraEffects.Emitter> EMITTERS = new HashMap<>();

	private AuraManager() {
	}

	/** Changed in the launcher's Locker: read it again (never saves - the launcher wrote it). */
	public static synchronized void reloadFromDisk() {
		loaded = false;
		SETTINGS.clear();
		load();
		// changed in the launcher's Locker while playing: other Velo players get the new colour right away too
		net.veloclient.velo.client.network.VeloServerClient.syncSoon();
	}

	private static synchronized void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		EquipState state = net.veloclient.velo.config.ConfigManager.load("cosmetics-aura", EquipState.class, new EquipState(null, null));
		equippedId = state != null && state.auraId() != null && IDS.contains(state.auraId()) ? state.auraId() : null;
		if (state != null && state.perAura() != null) {
			state.perAura().forEach((id, s) -> {
				if (s != null && IDS.contains(id)) {
					SETTINGS.put(id, new AuraEffects.Settings(s.size(), s.speed(), s.density(), s.color()));
				}
			});
		}
	}

	private static void save() {
		net.veloclient.velo.client.network.VeloServerClient.syncSoon();
		net.veloclient.velo.config.ConfigManager.save("cosmetics-aura", new EquipState(equippedId, new HashMap<>(SETTINGS)));
		net.veloclient.velo.client.cosmetics.Loadouts.changed();
	}

	// ---- Catalog ----

	/** Every aura with what the server says about it (name, price, whether it's for sale). */
	public static List<AuraType> catalog() {
		List<AuraType> out = new ArrayList<>();
		for (String id : IDS) {
			var item = CosmeticsCatalog.item(ITEM_PREFIX + id);
			String[] fallback = FALLBACK.get(id);
			int accent = 0xFF000000 | AuraEffects.accent(AuraEffects.kind(id), AuraEffects.Settings.DEFAULT);
			out.add(item.map(i -> new AuraType(id, i.name(), i.description(), i.price(), i.inStore(), i.accent() != null ? i.accent() : accent))
					.orElse(new AuraType(id, fallback[0], fallback[1], 2000, false, accent)));
		}
		return out;
	}

	/** What the Store sells right now. */
	public static List<AuraType> forSale() {
		return catalog().stream().filter(AuraType::inStore).toList();
	}

	public static Optional<AuraType> type(String id) {
		return catalog().stream().filter(t -> t.id().equals(id)).findFirst();
	}

	// ---- Owning and equipping ----

	public static boolean owns(String id) {
		if (id == null) {
			return false;
		}
		load();
		return net.veloclient.velo.client.network.StoreClient.owns(ITEM_PREFIX + id)
				|| !net.veloclient.velo.client.network.StoreClient.walletLoaded() && id.equals(equippedId);
	}

	public static synchronized String equippedId() {
		load();
		return equippedId;
	}

	/** Equips an aura you own (null takes it off); false if you don't own it. */
	public static synchronized boolean equip(String id) {
		// the launcher may have changed this file since the last check: start from its version, not a stale copy
		net.veloclient.velo.client.cosmetics.LockerFileSync.pull("cosmetics-aura.json");
		load();
		if (id != null && (!IDS.contains(id) || !owns(id))) {
			return false;
		}
		equippedId = id;
		save();
		if (id != null) {
			net.veloclient.velo.client.cosmetics.LockerVisibility.show("aura");   // equipped means visible: Auras + Show My Aura on
		}
		return true;
	}

	public static synchronized AuraEffects.Settings settings(String id) {
		load();
		AuraEffects.Settings s = id == null ? null : SETTINGS.get(id);
		return s != null ? s : AuraEffects.Settings.DEFAULT;
	}

	public static synchronized void setSettings(String id, AuraEffects.Settings value) {
		// the launcher may have changed this file since the last check: start from its version, not a stale copy
		net.veloclient.velo.client.cosmetics.LockerFileSync.pull("cosmetics-aura.json");
		load();
		if (id == null) {
			return;
		}
		if (value == null || value.equals(AuraEffects.Settings.DEFAULT)) {
			SETTINGS.remove(id);
		} else {
			SETTINGS.put(id, value);
		}
		save();
	}

	/** Store / Cosmetics screens: show {@code id} (null = none) on you instead of the equipped aura until cleared. */
	public static void setPreview(String id) {
		previewId = id;
		previewActive = true;
		net.veloclient.velo.client.cosmetics.CosmeticPreviews.noteSet();
	}

	public static void clearPreview() {
		previewActive = false;
		previewId = null;
	}

	/** What the local player shows right now. */
	public static Worn wornByLocalPlayer() {
		String id = previewActive ? previewId : net.veloclient.velo.client.cosmetics.CapeManager.moduleOn("aura-cosmetics") ? equippedId() : null;
		if (id == null || !previewActive && !owns(id)) {
			return null;
		}
		return new Worn(id, settings(id));
	}

	/** For the heartbeat: "id;size;speed;density;color", or null. */
	public static String networkValue() {
		String id = equippedId();
		return id == null || !owns(id) ? null : id + ";" + settings(id).encode();
	}

	/** Another player's {@link #networkValue()}. */
	public static Worn parseNetworkValue(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String[] parts = value.split(";");
		if (!IDS.contains(parts[0])) {
			return null;
		}
		return new Worn(parts[0], parts.length >= 5 ? AuraEffects.Settings.decode(parts, 1) : AuraEffects.Settings.DEFAULT);
	}

	// ---- Emitters ----

	/** The running aura for one player (or preview), made new when the aura changes. Render thread only. */
	public static synchronized AuraEffects.Emitter emitter(Object key, AuraEffects.Kind kind) {
		AuraEffects.Emitter emitter = EMITTERS.get(key);
		if (emitter == null || emitter.kind() != kind) {
			emitter = new AuraEffects.Emitter(kind);
			EMITTERS.put(key, emitter);
		}
		// Forget players not drawn for a while.
		if (EMITTERS.size() > 8) {
			long now = net.veloclient.velo.devbuild.rewind.RewindExport.nanos();
			for (Iterator<AuraEffects.Emitter> it = EMITTERS.values().iterator(); it.hasNext(); ) {
				AuraEffects.Emitter e = it.next();
				if (e != emitter && now - e.lastNanos() > 5_000_000_000L) {
					it.remove();
				}
			}
		}
		return emitter;
	}
}

package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.veloclient.velo.client.gui.window.ModuleScenes;
import net.veloclient.velo.client.pvp.PvpCompat;

import java.util.HashMap;
import java.util.Map;

/**
 * Each module's face as a real Minecraft item, so the menus look like the game rather than like an icon set. Only in a
 * world (item components aren't bound on the title screen on newer versions); everywhere else, and for a module without
 * an entry here, {@link ModuleIcons} stands in.
 */
public final class ModuleItems {
	private static final Map<String, String> ITEMS = Map.ofEntries(
			Map.entry("fps-counter", "clock"),
			Map.entry("ping-display", "ender_pearl"),
			Map.entry("coordinates", "filled_map"),
			Map.entry("clock", "clock"),
			Map.entry("armor-durability", "iron_chestplate"),
			Map.entry("potion-timers", "potion"),
			Map.entry("held-item", "stick"),
			Map.entry("keystrokes", "dispenser"),
			Map.entry("actionbar-log", "paper"),
			Map.entry("session-stats", "writable_book"),
			Map.entry("waypoints", "lodestone"),
			Map.entry("toggle-sprint", "golden_boots"),
			Map.entry("toggle-sneak", "leather_boots"),
			Map.entry("zoom", "spyglass"),
			Map.entry("cape-cosmetics", "red_banner"),
			Map.entry("frame-time-graph", "comparator"),
			Map.entry("memory-monitor", "redstone_block"),
			Map.entry("gpu-utilization", "observer"),
			Map.entry("particle-limiter", "gunpowder"),
			Map.entry("performance-boost", "firework_rocket"),
			Map.entry("motion-blur", "feather"),
			Map.entry("full-bright", "glowstone"),
			Map.entry("fov", "ender_eye"),
			Map.entry("mouse-buttons", "dropper"),
			Map.entry("copy-coordinates", "map"),
			Map.entry("entity-count-overlay", "zombie_head"),
			Map.entry("chunk-border-overlay", "iron_bars"),
			Map.entry("hitbox-visualizer", "glass"),
			Map.entry("world-border-visualizer", "barrier"),
			Map.entry("light-level-overlay", "torch"),
			Map.entry("tps-tick-graph", "repeater"),
			Map.entry("packet-traffic-monitor", "hopper"),
			Map.entry("particle-debug-overlay", "blaze_powder"),
			Map.entry("sound-debug-overlay", "note_block"),
			Map.entry("client-log-viewer", "book"),
			Map.entry("resource-reload-hotkeys", "painting"),
			Map.entry("keybind-conflict-checker", "tripwire_hook"),
			Map.entry("looking-at-inspector", "spyglass"),
			Map.entry("command-keybinds", "command_block"),
			Map.entry("scoreboard-hud", "oak_sign"),
			Map.entry("custom-crosshair", "target"),
			Map.entry("minimap", "map"),
			Map.entry("session-auto-fixer", "anvil"),
			Map.entry("tnt-timer", "tnt"),
			Map.entry("block-outline", "glass_pane"),
			Map.entry("time-weather-fog", "daylight_detector"),
			Map.entry("small-caps", "name_tag"),
			Map.entry("kill-effects", "wither_skeleton_skull"),
			Map.entry("input-sampler", "lever"),
			Map.entry("background-queue", "hopper"),
			Map.entry("friends", "player_head"),
			Map.entry("totem-counter", "totem_of_undying"),
			Map.entry("shader-cache", "ender_chest"),
			Map.entry("hearts", "golden_apple"),
			Map.entry("hunger", "cooked_beef"),
			Map.entry("armor-bar", "diamond_chestplate"),
			Map.entry("xp-bar", "experience_bottle"),
			Map.entry("hotbar", "chest"),
			Map.entry("hotbar-layout", "barrel"),
			Map.entry("chat-layout", "writable_book"),
			Map.entry("world-map", "cartography_table"),
			Map.entry("boss-bar", "dragon_head"),
			Map.entry("shulker-preview", "shulker_box"),
			Map.entry("better-f3", "knowledge_book"),
			Map.entry("spawn-radius", "respawn_anchor"),
			Map.entry("simulation-distance", "beacon"),
			Map.entry("old-animations", "wooden_sword"),
			Map.entry("hit-color", "red_dye"),
			Map.entry("hit-particles", "redstone"),
			Map.entry("cooldowns", "ender_pearl"),
			Map.entry("health-indicator", "apple"),
			Map.entry("enemy-effects", "splash_potion"),
			Map.entry("enemy-hunger", "rotten_flesh"),
			Map.entry("opponent-armor", "netherite_chestplate"),
			Map.entry("target-hud", "bow"),
			Map.entry("combo-counter", "diamond_sword"),
			Map.entry("reach-display", "fishing_rod"),
			Map.entry("pot-counter", "splash_potion"),
			Map.entry("anti-farm-lag", "wheat"),
			Map.entry("item-position", "item_frame"),
			Map.entry("damage-numbers", "iron_sword"),
			Map.entry("hit-sounds", "bell"),
			Map.entry("auto-gg", "cake"),
			Map.entry("height-limit", "scaffolding"),
			Map.entry("speed-hud", "sugar"),
			Map.entry("direction-hud", "compass"),
			Map.entry("arrow-counter", "arrow"),
			Map.entry("low-health-warning", "redstone"),
			Map.entry("low-fire", "flint_and_steel"),
			Map.entry("clips", "jukebox"),
			Map.entry("fight-recap", "netherite_sword"),
			Map.entry("party-ping", "goat_horn"),
			Map.entry("server-overlays", "end_crystal"),
			Map.entry("player-levels", "experience_bottle"),
			Map.entry("mode-presets", "crafting_table"),
			Map.entry("chat-tweaks", "oak_sign"),
			Map.entry("hopper-speed", "hopper"),
			Map.entry("fast-grow", "bone_meal"),
			Map.entry("hud-style", "brush"),
			Map.entry("wings-cosmetics", "elytra"),
			Map.entry("aura-cosmetics", "nether_star"),
			Map.entry("attack-indicator", "stone_sword"),
			Map.entry("auto-reconnect", "recovery_compass"),
			Map.entry("chunk-load-profiler", "grass_block"),
			Map.entry("entity-detail", "armor_stand"),
			Map.entry("size-lod", "slime_ball"),
			Map.entry("fly-speed", "phantom_membrane"),
			Map.entry("free-look", "ender_eye"),
			Map.entry("module-profiler", "repeater"),
			Map.entry("nick-hider", "carved_pumpkin"),
			Map.entry("phantom", "phantom_membrane"),
			Map.entry("render-culling", "shears"),
			Map.entry("velo-network", "lightning_rod"),
			Map.entry("screen-stretch", "piston"),
			Map.entry("hide-foliage", "oak_leaves"),
			Map.entry("container-animations", "chest"),
			Map.entry("emoji-chat", "sunflower"),
			Map.entry("anti-coords-leak", "shield"),
			Map.entry("anti-deepslate", "deepslate"),
			Map.entry("velo-shaders", "amethyst_cluster"),
			Map.entry("velo-shaders-info", "amethyst_shard"),
			Map.entry("no-break-particles", "iron_pickaxe"),
			Map.entry("no-texture", "smooth_stone"),
			Map.entry("no-light", "soul_lantern"),
			Map.entry("distant-detail", "spyglass"),
			Map.entry("totem-pops", "totem_of_undying"),
			Map.entry("emotes", "armor_stand"),
			Map.entry("media-player", "music_disc_cat"),
			Map.entry("lyrics", "music_disc_13"),
			Map.entry("tier-tagger", "gold_ingot"),
			Map.entry("sound-volume", "note_block"),
			Map.entry("voice-chat", "goat_horn"),
			Map.entry("low-latency", "redstone_torch"),
			Map.entry("velo-addons", "ender_chest"),
			Map.entry("velo-client", "nether_star"));

	private static final Map<String, ItemStack> STACKS = new HashMap<>();

	private ModuleItems() {
	}

	/** Draws the module's item in a {@code size} square. False (nothing drawn) when there's none to draw here. */
	public static boolean draw(DrawContext context, String moduleId, float x, float y, float size) {
		String id = ITEMS.get(moduleId);
		MinecraftClient client = MinecraftClient.getInstance();
		if (id == null || client.world == null) {
			return false;
		}
		ModuleScenes.push(context);
		ModuleScenes.move(context, x, y);
		ModuleScenes.scale(context, size / 16f, size / 16f);
		context.drawItemWithoutEntity(STACKS.computeIfAbsent(id, key -> PvpCompat.itemStack("minecraft:" + key)), 0, 0);
		ModuleScenes.pop(context);
		return true;
	}
}

package net.veloclient.velo.dev.christmas;

import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Christmas Mode: fake snow on the ground (only where a full block has free space above it - never floating over slabs,
 * chests or fences), snowfall, chests wrapped as presents, and armor stands that become models: one named "christmas" is
 * a decorated tree; "santa"/"weihnachtsmann", "reindeer"/"rentier" and "sleigh"/"schlitten" are Santa, a reindeer and his sleigh; any other name a snowman. All of it is drawn on your screen only; the world and the server never
 * change.
 */
public final class ChristmasModule extends AbstractModule implements Configurable {

	private static ChristmasModule instance;
	private static ChristmasModule winterInstance;
	private final boolean winter;

	boolean snow = false;   // the flat fake layer looked wrong: the texture pack makes the ground snowy
	boolean snowfall = true;
	boolean gifts = false;   // the old geometry cover; the texture pack wraps the chests now
	boolean pack = true;
	boolean stands = true;
	double density = 60;
	int radius = 24;

	public ChristmasModule() {
		this(false);
	}

	/** {@code winter}: Winter Mode, the same snow and snowfall without the presents and the tree/snowman stands. */
	public ChristmasModule(boolean winter) {
		super(winter ? "winter-mode" : "christmas-mode", winter ? "Winter Mode" : "Christmas Mode",
				winter ? "Snow on the ground and snowfall everywhere - on your screen only."
						: "Snow on the ground, snowfall, chests as presents, and armor stands that turn into a Christmas tree "
								+ "(name it \"christmas\") or a snowman (any other name).",
				ModuleCategory.RENDERING, SafetyTag.COSMETIC_ONLY, false);
		this.winter = winter;
		if (winter) {
			gifts = false;
			stands = false;
			winterInstance = this;
		} else {
			instance = this;
		}
	}

	/** The Christmas module when it is on and wants its texture pack selected (else null). */
	static ChristmasModule packWanted() {
		ChristmasModule m = instance;
		return m != null && m.isEnabled() && m.pack ? m : null;
	}

	/** Whether the weather code on the client thread should see snow in every biome. */
	public static boolean snowEverywhere() {
		ChristmasModule m = active();
		if (m == null || !m.snowfall) {
			return false;
		}
		//? if <26.1 {
		return net.minecraft.client.MinecraftClient.getInstance().isOnThread();
		//?} else {
		/*return net.minecraft.client.Minecraft.getInstance().isSameThread();
		*///?}
	}

	/** Called every client tick: keeps the rain level up so the snow falls (the weather renderer fades it by that level). */
	static void tickWeather() {
		ChristmasModule m = active();
		if (m == null || !m.snowfall) {
			return;
		}
		float want = (float) Math.max(0.25, Math.min(1.0, m.density / 100.0)) * 0.75f;
		//? if <26.1 {
		var world = net.minecraft.client.MinecraftClient.getInstance().world;
		if (world != null && world.getRainGradient(1f) < want) {
			world.setRainGradient(want);
		}
		//?} else {
		/*var level = net.minecraft.client.Minecraft.getInstance().level;
		if (level != null && level.getRainLevel(1f) < want) {
			level.setRainLevel(want);
		}
		*///?}
	}

	static ChristmasModule active() {
		ChristmasModule m = instance;
		if (m != null && m.isEnabled()) {
			return m;
		}
		m = winterInstance;
		return m != null && m.isEnabled() ? m : null;
	}

	/** True for an armor stand that is drawn as a model instead (the hide mixin asks this per entity). */
	public static boolean replaces(Object entity) {
		ChristmasModule m = active();
		return m != null && m.stands && ChristmasWorld.isStand(entity) && ChristmasScene.kindOf(entity) != 0;
	}

	@Override
	public List<ConfigField> configFields() {
		if (winter) {
			return List.of(
					new ConfigField.ToggleField("Flat Snow Layer (experimental)", () -> snow, v -> snow = v),
					new ConfigField.SliderField("Snow Distance", 8, 40, () -> radius, v -> radius = (int) Math.round(v), v -> (int) Math.round(v) + " blocks"),
					new ConfigField.ToggleField("Snowfall", () -> snowfall, v -> snowfall = v),
					new ConfigField.SliderField("Snowfall Amount", 5, 100, () -> density, v -> density = Math.round(v), v -> (int) Math.round(v) + "%"));
		}
		return List.of(
				new ConfigField.HeaderField("Snow"),
				new ConfigField.ToggleField("Flat Snow Layer (experimental)", () -> snow, v -> snow = v),
				new ConfigField.SliderField("Snow Distance", 8, 40, () -> radius, v -> radius = (int) Math.round(v), v -> (int) Math.round(v) + " blocks"),
				new ConfigField.ToggleField("Snowfall", () -> snowfall, v -> snowfall = v),
				new ConfigField.SliderField("Snowfall Amount", 5, 100, () -> density, v -> density = Math.round(v), v -> (int) Math.round(v) + "%"),
				new ConfigField.HeaderField("Decorations"),
				new ConfigField.ToggleField("Christmas Texture Pack (snowy blocks, present chests, candy, lights on tools, festive armor and paintings)", () -> pack, v -> pack = v),
				new ConfigField.ToggleField("Chests As Presents (geometry cover, only without the pack)", () -> gifts, v -> gifts = v),
				new ConfigField.ToggleField("Armor Stands (Tree, Santa, Reindeer, Sleigh, Snowman)", () -> stands, v -> stands = v));
	}
}

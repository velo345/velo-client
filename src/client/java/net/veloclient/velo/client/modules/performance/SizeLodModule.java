package net.veloclient.velo.client.modules.performance;

import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

// Size LOD: things that are only a few pixels on screen are not drawn in detail. World text under ~3.5 px is skipped
// (under 8 px it loses its shadow); players past ~20 blocks and mobs past ~24 blocks skip armor, cape, held item and
// cosmetic layers. Rendering only - nothing changes for the server.
public final class SizeLodModule extends AbstractModule implements Configurable {

	private static volatile boolean active = Boolean.getBoolean("velo.sizeLod");
	private static volatile boolean text = true;
	private static volatile boolean layers = true;
	private static volatile double playerBlocks = 20;
	private static volatile double mobBlocks = 24;

	public SizeLodModule() {
		super("size-lod", "Size LOD",
				"Tiny far-away text and the armor, cape and item layers of far-away players and mobs are not drawn - a big FPS gain in crowded places like spawn.",
				ModuleCategory.PERFORMANCE, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public void onEnable() {
		active = true;
	}

	@Override
	public void onDisable() {
		active = false;
	}

	public static boolean textOn() {
		return active && text;
	}

	public static boolean layersOn() {
		return active && layers;
	}

	public static double layerDistanceSq(boolean player) {
		double d = player ? playerBlocks : mobBlocks;
		return d * d;
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ToggleField("Small Text", () -> text, v -> text = v),
				new ConfigField.ToggleField("Far Entity Layers", () -> layers, v -> layers = v),
				new ConfigField.SliderField("Player Layer Distance", 8, 64, () -> playerBlocks,
						v -> playerBlocks = v, v -> Math.round(v) + " blocks"),
				new ConfigField.SliderField("Mob Layer Distance", 8, 64, () -> mobBlocks,
						v -> mobBlocks = v, v -> Math.round(v) + " blocks"));
	}
}

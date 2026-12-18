package net.veloclient.velo.client.modules.performance;

import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Entity level of detail: past a distance, mobs and players are drawn without their extra layers
 * (armor, held items, capes, cosmetics, saddles, overlays...) and their held item models are not
 * even resolved (EntityDetailItemsMixin). Name tags show up to their own distance
 * (EntityDetailNameTagMixin). Each of those is extra work per entity per frame, so in crowded
 * places (server spawns, lobbies, farms) this cuts a lot while the body still shows. Works the
 * same on Vulkan and OpenGL - it only changes what is submitted, not how.
 */
public final class EntityDetailModule extends AbstractModule implements Configurable {

	/** Vanilla's own name tag reach; the slider at its top end means "as vanilla". */
	private static final double VANILLA_NAME_TAG = 64;

	private static volatile double mobDistanceSq = 24 * 24;
	private static volatile double playerDistanceSq = 32 * 32;
	private static volatile double nameTagDistanceSq = 48 * 48;
	private static volatile boolean active;

	public EntityDetailModule() {
		super("entity-detail", "Entity Detail Distance",
				"Far-away mobs and players skip armor, held items, cosmetics and other extra layers, and name tags fade out sooner - big FPS gains in crowded areas.",
				ModuleCategory.PERFORMANCE, SafetyTag.ALWAYS_SAFE, true);
	}

	@Override
	public void onEnable() {
		active = true;
	}

	@Override
	public void onDisable() {
		active = false;
	}

	/** Whether an entity this far away should skip its extra layers. */
	public static boolean skipLayers(boolean player, double distanceSq) {
		return active && distanceSq > (player ? playerDistanceSq : mobDistanceSq) || turboFar(player, distanceSq);
	}

	// Turbo: past ~20 blocks a player is under 70 px tall at 1080p - armor, cape, held item and cosmetic layers are
	// sub-pixel detail there. Same for mobs past ~24 blocks. Independent of the module toggle.
	private static boolean turboFar(boolean player, double distanceSq) {
		boolean off = Boolean.getBoolean("velo.noLayerLod")
				|| Boolean.getBoolean("velo.lodAlternate") && (System.currentTimeMillis() / 7000) % 2 == 0;
		if (Boolean.getBoolean("velo.lodAlternate") && Boolean.getBoolean("velo.noTextLod")) {
			net.veloclient.velo.client.devtools.MoveBench.abState = off ? 0 : 1;
		}
		if (off || !SizeLodModule.layersOn()) {
			return false;
		}
		return distanceSq > SizeLodModule.layerDistanceSq(player);
	}

	/** Whether a name tag this far away is left out. */
	public static boolean hideNameTag(double distanceSq) {
		return active && distanceSq > nameTagDistanceSq;
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.SliderField("Mob Detail Distance", 8, 128, () -> Math.sqrt(mobDistanceSq),
						v -> mobDistanceSq = v * v, v -> Math.round(v) + " blocks"),
				new ConfigField.SliderField("Player Detail Distance", 8, 128, () -> Math.sqrt(playerDistanceSq),
						v -> playerDistanceSq = v * v, v -> Math.round(v) + " blocks"),
				new ConfigField.SliderField("Name Tag Distance", 8, VANILLA_NAME_TAG, () -> Math.min(VANILLA_NAME_TAG, Math.sqrt(nameTagDistanceSq)),
						v -> nameTagDistanceSq = v >= VANILLA_NAME_TAG ? Double.MAX_VALUE : v * v,
						v -> v >= VANILLA_NAME_TAG ? "Vanilla" : Math.round(v) + " blocks"));
	}
}

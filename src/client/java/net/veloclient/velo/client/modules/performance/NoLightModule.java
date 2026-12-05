package net.veloclient.velo.client.modules.performance;

import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/**
 * No Light: the world is drawn flat and fully bright without any lighting work.
 * <ul>
 * <li>Chunk meshes: no smooth lighting / ambient occlusion and no light lookups - every face gets full brightness
 * (vanilla: NoLightBlockMixin + NoLightCoordsMixin; Sodium: NoLightSodiumMixin + NoLightSodiumFlatMixin). Faces keep
 * vanilla's fixed per-direction shade so shapes stay readable.</li>
 * <li>Lightmap: filled white once and then left alone - no lightmap pass per tick (1.21.x: NoLightLightmapMixin; 26.x:
 * LightmapFullBrightMixin), so mobs, block entities and particles are fully bright too.</li>
 * </ul>
 * Turning it on or off rebuilds the chunks once.
 */
public final class NoLightModule extends AbstractModule {

	/** Packed light coordinates for block light 15 + sky light 15. */
	public static final int FULL = 0xF000F0;

	private static volatile boolean active;

	public NoLightModule() {
		super("no-light", "No Light",
				"Skips lighting: no smooth lighting or corner shadows, no light lookups and no lightmap updates - every block is flat and fully bright. +7% FPS in our weak-PC test.",
				ModuleCategory.PERFORMANCE, SafetyTag.CHECK_SERVER_RULES, false);
	}

	/** Read on chunk-builder threads. */
	public static boolean active() {
		return active;
	}

	@Override
	public void onEnable() {
		active = true;
		PerformanceBoostModule.reloadRendering();
	}

	@Override
	public void onDisable() {
		active = false;
		PerformanceBoostModule.reloadRendering();
	}
}

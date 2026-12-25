package net.veloclient.velo.client.util;

import net.fabricmc.loader.api.FabricLoader;

/**
 * A separate motion blur mod the player installed themselves. Velo steps aside for it: its own Motion Blur does
 * nothing, and the present stays on the render thread - Natural Motion Blur with Velo's present worker crashed the
 * Vulkan driver in vkQueuePresentKHR (26.2).
 */
public final class ExternalMotionBlur {

	/** Display name of the installed mod, or null if there is none. */
	public static final String NAME = find();

	private ExternalMotionBlur() {
	}

	private static String find() {
		for (String id : new String[] {"naturalmotionblur", "motionblur", "motionblurx"}) {
			var mod = FabricLoader.getInstance().getModContainer(id);
			if (mod.isPresent()) {
				return mod.get().getMetadata().getName();
			}
		}
		return null;
	}
}

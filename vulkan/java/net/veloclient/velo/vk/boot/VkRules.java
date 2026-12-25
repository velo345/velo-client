package net.veloclient.velo.vk.boot;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

/** 1.21.11's own cases for {@link VkModScan}: Essential by version, and the Sodium builds the renderer was checked with. */
final class VkRules implements VkModScan.Rules {
	@Override
	public VkModScan.Blocker first(FabricLoader loader) {
		if (EssentialSupport.IDS.stream().anyMatch(loader::isModLoaded)) {
			String version = loader.getModContainer("velo-client").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
			String why = EssentialSupport.blocker(loader.getGameDir(), version);
			if (why != null) {
				return new VkModScan.Blocker("essential", "Essential " + why);
			}
		}
		String sodium = loader.getModContainer("sodium").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse(null);
		if (sodium != null && !sodiumChecked(sodium)) {
			return new VkModScan.Blocker("sodium", "Sodium " + sodium + " hasn't been checked with Velo's Vulkan (0.8.14 or a later 0.8 is needed)");
		}
		return null;
	}

	@Override
	public boolean judged(ModContainer mod) {
		return EssentialSupport.on() && EssentialSupport.IDS.contains(VkModScan.outermost(mod).getMetadata().getId());
	}

	/** 1.21.11's Sodium line is 0.8; the renderer drives its terrain through internals checked from 0.8.14 on. */
	static boolean sodiumChecked(String version) {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(?:mc[\\d.]+-)?0\\.8\\.(\\d+)").matcher(version);
		return m.find() && Integer.parseInt(m.group(1)) >= 14;
	}
}

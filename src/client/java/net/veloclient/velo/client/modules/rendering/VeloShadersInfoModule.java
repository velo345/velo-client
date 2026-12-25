package net.veloclient.velo.client.modules.rendering;

import java.util.List;

import net.veloclient.velo.client.social.NotificationOverlay;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/**
 * Stands in for Velo Shaders on game versions where it can't run (registered below 26.2, see VeloClientMod): the
 * shaders and the shader pack loader are built on 26.2/26.3's Vulkan renderer (multiple colour targets per pass, float
 * targets, Sodium 0.9's renderer). Velo's own Vulkan mode on 1.21.11/26.1 and VulkanMod emulate the older single-target
 * render API, so neither can host them as they are (26.1 runs shader packs' screen passes on Velo's Vulkan device, which
 * has float targets and several targets per pass of its own). The entry only explains that; it never turns on.
 */
public final class VeloShadersInfoModule extends AbstractModule implements Configurable {

	// registered on versions older than 1.21.11 only (1.21.11 and newer have VeloShadersModule)
	static final String NOTE = "Velo Shaders need Minecraft 1.21.11 or newer, shader packs Velo's Vulkan renderer on 1.21.11 or 26.1, "
			+ "or Minecraft 26.2 or 26.3 (26.4 is next). This version doesn't have them - also not with VulkanMod.";

	public VeloShadersInfoModule() {
		super("velo-shaders-info", "Velo Shaders", NOTE, ModuleCategory.RENDERING, SafetyTag.ALWAYS_SAFE, false);
	}

	// its own id and never restored: a saved "Velo Shaders on" from a 26.2 profile must not be switched off here
	@Override
	public boolean restoreEnabledStateOnLoad() {
		return false;
	}

	@Override
	public void onEnable() {
		setEnabled(false);
		NotificationOverlay.show(new NotificationOverlay.Toast(null, null, "Velo Shaders unavailable",
				"Velo Shaders need Minecraft 26.2 or 26.3 (26.4 is coming).", 6000, null, null, null));
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(new ConfigField.HeaderField(NOTE));
	}
}

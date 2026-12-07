package net.veloclient.velo.client.modules.performance;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.client.util.GpuInfo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

/**
 * Which graphics API this game runs on and why, for the anonymous performance report. Reads what {@link AutoVulkan}
 * leaves behind (its marker file and the video option) - the one place to change when AutoVulkan can say it itself.
 */
public final class BackendReason {

	/** {@code blocker}: the mod that needs OpenGL, null otherwise. */
	public record Api(String backend, String reason, boolean vulkanCapable, String blocker) {
	}

	/** The same list as AutoVulkan's: mods that need OpenGL. */
	private static final List<String> GL_ONLY_MODS = List.of("iris", "oculus", "optifabric", "canvas", "immersive_portals");

	private BackendReason() {
	}

	public static Api current() {
		var loader = FabricLoader.getInstance();
		String gpu = GpuInfo.describe();
		boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
		boolean capable = !mac && AutoVulkan.goodVulkanGpu(gpu == null ? null : gpu.replaceAll("\\s*\\((Vulkan|OpenGL).*$", ""));
		String blocker = GL_ONLY_MODS.stream().filter(loader::isModLoaded).findFirst().orElse(null);
		if (loader.isModLoaded("vulkanmod")) {
			return new Api("vulkan", "vulkanmod", capable, null);
		}
		boolean vulkan = gpu != null && gpu.toLowerCase(Locale.ROOT).contains("(vulkan");
		String marker = "";
		try {
			marker = Files.readString(loader.getConfigDir().resolve("velo-client").resolve("auto-vulkan.txt"), StandardCharsets.UTF_8).strip();
		} catch (Exception ignored) {
			// never looked at, or not a version with the switch
		}
		//? if >=26.2 {
		/*var chosen = net.minecraft.client.Minecraft.getInstance().options.preferredGraphicsBackend().get();
		if (vulkan) {
			boolean auto = marker.equals("ok") || marker.equals("pending") || marker.equals("trying");
			return new Api("vulkan", auto ? "auto" : "chosen", capable, null);
		}
		String reason;
		if (mac) {
			reason = "macos";
		} else if (marker.equals("pending")) {
			reason = "next-start";
		} else if (marker.equals("failed")) {
			reason = "vulkan-failed";
		} else if (chosen == net.minecraft.client.PreferredGraphicsApi.VULKAN) {
			reason = "vulkan-failed";
		} else if (blocker != null) {
			reason = "blocking-mod";
		} else if (chosen == net.minecraft.client.PreferredGraphicsApi.OPENGL || marker.equals("ok") || marker.equals("declined")) {
			reason = "player-choice";
		} else if (!capable) {
			reason = "gpu-not-accepted";
		} else if (Boolean.getBoolean("velo.noAutoVulkan")) {
			reason = "switched-off";
		} else {
			reason = "not-switched";
		}
		return new Api("opengl", reason, capable, reason.equals("blocking-mod") ? blocker : null);
		*///?} else {
		if (vulkan) {
			return new Api("vulkan", "velo-vulkan", capable, null);
		}
		// 1.21.11 and 26.1 have Velo's own Vulkan renderer behind -Dvelo.vulkan; older versions have none
		boolean has = false;
		//? if >=1.21.11
		has = true;
		String reason = mac ? "macos" : !has ? "no-vulkan-on-version" : blocker != null ? "blocking-mod"
				: Boolean.getBoolean("velo.vulkan") ? "vulkan-failed" : "not-enabled";
		return new Api("opengl", reason, capable, reason.equals("blocking-mod") ? blocker : null);
		//?}
	}
}

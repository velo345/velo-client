package net.veloclient.velo.client.modules.performance;

import net.fabricmc.loader.api.FabricLoader;
import net.veloclient.velo.client.util.GpuInfo;
import net.veloclient.velo.client.util.RendererStatus;

import java.util.Locale;

/**
 * Which graphics API this game runs on and why, for the anonymous performance report: {@link RendererStatus} in the
 * words the owner panel shows.
 */
public final class BackendReason {

	/** {@code blocker}: the mod that needs OpenGL, null otherwise. */
	public record Api(String backend, String reason, boolean vulkanCapable, String blocker) {
	}

	private BackendReason() {
	}

	public static Api current() {
		String gpu = GpuInfo.describe();
		boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
		boolean capable = !mac && AutoVulkan.goodVulkanGpu(gpu == null ? null : gpu.replaceAll("\\s*\\((Vulkan|OpenGL).*$", ""));
		if (FabricLoader.getInstance().isModLoaded("vulkanmod")) {
			return new Api("vulkan", "vulkanmod", capable, null);
		}
		RendererStatus.Status status = RendererStatus.current();
		if (status.api().equals("vulkan") || gpu != null && gpu.toLowerCase(Locale.ROOT).contains("(vulkan")) {
			String how = "velo-vulkan";
			//? if >=26.2 {
			/*how = net.minecraft.client.Minecraft.getInstance().options.preferredGraphicsBackend().get()
					== net.minecraft.client.PreferredGraphicsApi.VULKAN ? "chosen" : "auto";
			*///?}
			return new Api("vulkan", how, capable, null);
		}
		if (status.reason().startsWith("mod:")) {
			return new Api("opengl", "blocking-mod", capable, status.reason().substring(4));
		}
		String reason = switch (status.reason()) {
			case "chosen" -> "player-choice";
			case "gpu" -> "gpu-not-accepted";
			case "driver", "failed", "fallback", "error" -> "vulkan-failed";
			case "property" -> "switched-off";
			case "macos" -> "macos";
			case "unsupported" -> "no-vulkan-on-version";
			default -> "not-switched";
		};
		return new Api("opengl", reason, capable, null);
	}
}

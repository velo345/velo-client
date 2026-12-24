package net.veloclient.velo.client.modules.performance;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

/** Shows GPU utilization percentage, same figure as vanilla's F3 GPU line. */
public final class GpuUtilizationModule extends AbstractModule implements HudModule, net.veloclient.velo.client.hud.Plated {

	private final HudPosition position = new HudPosition(0.98f, 0.12f);
	/** Read by GpuUtilizationTimingMixin: vanilla only measures the GPU while something shows it. */
	public static volatile boolean showing;

	public GpuUtilizationModule() {
		super("gpu-utilization", "GPU Utilization", "Shows current GPU utilization percentage.",
				ModuleCategory.PERFORMANCE, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public void onEnable() {
		showing = true;
	}

	@Override
	public void onDisable() {
		showing = false;
	}

	@Override
	public HudPosition position() {
		return position;
	}

	private double sum;
	private int samples;
	private double shown;
	private long shownAt;

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		MinecraftClient client = MinecraftClient.getInstance();
		// Vanilla's figure is per frame and jumps every frame (70 -> 100 red -> 94 at a high frame rate): averaged over a
		// quarter of a second and shown 4 times a second, like an FPS counter - the number stays readable, no red flashes.
		sum += client.getGpuUtilizationPercentage();
		samples++;
		long now = System.nanoTime();
		if (now - shownAt >= 250_000_000L || shownAt == 0) {
			shown = samples == 0 ? 0 : sum / samples;
			sum = 0;
			samples = 0;
			shownAt = now;
		}
		// Vanilla divides GPU time by the CPU's frame time, so pipelined frames read over 100%: that means
		// the GPU is the limit - shown as 100% in red.
		int color = shown > 100 ? 0xFFFF5555 : 0xFFFFFFFF;
		net.veloclient.velo.client.hud.HudLook.draw(context, "GPU: " + Math.round(Math.min(100, shown)) + "%", x, y, color);
	}

	@Override
	public int width() {
		return net.veloclient.velo.client.hud.HudLook.measure("GPU: 000%");
	}

	@Override
	public int height() {
		return MinecraftClient.getInstance().textRenderer.fontHeight;
	}
}

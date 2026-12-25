package net.veloclient.velo.client.modules.performance;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * JVM heap usage and allocation-rate readout, same data vanilla's own F3
 * memory line shows ({@code MemoryDebugHudEntry}) - useful when running local
 * dev server instances alongside the client (design spec section 6.3).
 */
public final class MemoryMonitorModule extends AbstractModule implements HudModule, net.veloclient.velo.client.hud.Plated,
		net.veloclient.velo.module.Configurable {

	private static final List<GarbageCollectorMXBean> GC_BEANS = ManagementFactory.getGarbageCollectorMXBeans();
	private static final long SAMPLE_INTERVAL_MILLIS = 500;

	private final HudPosition position = new HudPosition(0.98f, 0.17f);
	private long lastSampleMillis;
	private long lastAllocatedBytes = -1;
	private long lastCollectionCount = -1;
	private long allocationRateBytesPerSec;
	private static final List<String> STYLES = List.of("Text", "Detailed", "Live Graph");
	private String style = "Text";
	private final net.veloclient.velo.client.hud.LiveStatCard card = new net.veloclient.velo.client.hud.LiveStatCard();

	public MemoryMonitorModule() {
		super("memory-monitor", "Memory & GC Monitor", "Shows JVM heap usage and allocation rate.",
				ModuleCategory.PERFORMANCE, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public HudPosition position() {
		return position;
	}

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		MinecraftClient client = MinecraftClient.getInstance();
		Runtime runtime = Runtime.getRuntime();
		long max = runtime.maxMemory();
		long total = runtime.totalMemory();
		long free = runtime.freeMemory();
		long used = total - free;

		sampleAllocationRate(used);

		if (live()) {
			card.draw(context, x, y, used * 100f / max, 90f, "% RAM",
					String.format(Locale.ROOT, "%.1f / %.1f GB", used / 1073741824.0, max / 1073741824.0),
					toMb(allocationRateBytesPerSec) + " MB/s");
			return;
		}

		if (style.equals("Text")) {
			net.veloclient.velo.client.hud.HudLook.draw(context, "RAM: " + used * 100 / max + "%", x, y, 0xFFFFFFFF);
			return;
		}

		int lineHeight = client.textRenderer.fontHeight + 1;
		net.veloclient.velo.client.hud.HudLook.draw(context,
				String.format(Locale.ROOT, "Mem: %d%% %dMB/%dMB", used * 100 / max, toMb(used), toMb(max)),
				x, y, 0xFFFFFFFF);
		net.veloclient.velo.client.hud.HudLook.draw(context,
				String.format(Locale.ROOT, "Alloc: %dMB/s", toMb(allocationRateBytesPerSec)),
				x, y + lineHeight, 0xFFC8C8C8);
	}

	private void sampleAllocationRate(long usedBytes) {
		long now = System.currentTimeMillis();
		if (now - lastSampleMillis < SAMPLE_INTERVAL_MILLIS) {
			return;
		}
		long collections = totalCollectionCount();
		if (lastSampleMillis != 0 && collections == lastCollectionCount) {
			double perSecond = (double) TimeUnit.SECONDS.toMillis(1) / (now - lastSampleMillis);
			allocationRateBytesPerSec = Math.round((usedBytes - lastAllocatedBytes) * perSecond);
		}
		lastSampleMillis = now;
		lastAllocatedBytes = usedBytes;
		lastCollectionCount = collections;
	}

	private static long totalCollectionCount() {
		long total = 0;
		for (GarbageCollectorMXBean bean : GC_BEANS) {
			total += bean.getCollectionCount();
		}
		return total;
	}

	private static long toMb(long bytes) {
		return bytes / 1024 / 1024;
	}

	@Override
	public int width() {
		if (live()) {
			return net.veloclient.velo.client.hud.LiveStatCard.WIDTH;
		}
		return style.equals("Text") ? net.veloclient.velo.client.hud.HudLook.measure("RAM: 000%") : 150;
	}

	@Override
	public int height() {
		if (live()) {
			return net.veloclient.velo.client.hud.LiveStatCard.HEIGHT;
		}
		return (style.equals("Text") ? 1 : 2) * (MinecraftClient.getInstance().textRenderer.fontHeight + 1);
	}

	@Override
	public boolean wantsPlate() {
		return !live();
	}

	private boolean live() {
		return style.equals("Live Graph");
	}

	@Override
	public List<net.veloclient.velo.module.ConfigField> configFields() {
		return List.of(new net.veloclient.velo.module.ConfigField.ChoiceField("Style", STYLES, () -> style,
				v -> style = STYLES.contains(v) ? v : "Text"));
	}
}

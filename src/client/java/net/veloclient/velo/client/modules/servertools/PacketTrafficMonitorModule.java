package net.veloclient.velo.client.modules.servertools;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.client.hud.HudPosition;
import net.veloclient.velo.client.util.PacketTrafficTracker;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Packet counts by type, in and out: a header with the totals and packets per second, then the busiest types as rows
 * (name, count, per second, a bar for the share). Useful for diagnosing plugin packet spam on your own server.
 * Purely observational: see {@link net.veloclient.velo.client.mixin.ClientConnectionMixin}.
 */
public final class PacketTrafficMonitorModule extends AbstractModule implements HudModule, Configurable {

	// Sorting the packet-count tables into top-N lists on every frame is wasted work: cached for a short window.
	private static final long CACHE_WINDOW_NANOS = 100_000_000L;
	private static final long RATE_WINDOW_NANOS = 1_000_000_000L;

	private int maxRows = 5;
	private boolean showIn = true;
	private boolean showOut = true;
	private boolean showRates = true;
	private boolean showBars = true;
	private boolean showBackground = true;
	private double panelWidth = 170;
	private int inColor = 0x5CE08A;
	private int outColor = 0x5CA8FF;
	private final HudPosition position = new HudPosition(0.75f, 0.14f);

	private final Side in = new Side();
	private final Side out = new Side();
	private long cachedAtNanos;
	private boolean cacheValid;

	/** One direction: the top rows, the totals and the per-second numbers measured over the last second. */
	private final class Side {
		Map<String, Long> top = Map.of();
		Map<String, Long> previous = Map.of();
		Map<String, Double> rates = Map.of();
		long total;
		double totalRate;
		long previousAt;

		void refresh(Map<String, Long> snapshot, long now) {
			total = 0;
			for (long v : snapshot.values()) {
				total += v;
			}
			if (now - previousAt >= RATE_WINDOW_NANOS) {
				if (previousAt != 0) {
					double seconds = (now - previousAt) / 1.0e9;
					Map<String, Double> r = new java.util.HashMap<>();
					double sum = 0;
					for (Map.Entry<String, Long> e : snapshot.entrySet()) {
						double d = (e.getValue() - previous.getOrDefault(e.getKey(), 0L)) / seconds;
						r.put(e.getKey(), d);
						sum += d;
					}
					rates = r;
					totalRate = sum;
				}
				previous = snapshot;
				previousAt = now;
			}
			top = snapshot.entrySet().stream()
					.sorted(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue).reversed())
					.limit(maxRows)
					.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, java.util.LinkedHashMap::new));
		}
	}

	public PacketTrafficMonitorModule() {
		super("packet-traffic-monitor", "Packet Traffic Monitor",
				"Shows how many packets go in and out - totals, per second and the busiest types - for diagnosing plugin packet spam.",
				ModuleCategory.SERVER_TOOLS, SafetyTag.ALWAYS_SAFE, false);
	}

	@Override
	public void onEnable() {
		PacketTrafficTracker.reset();
		PacketTrafficTracker.setEnabled(true);
		cacheValid = false;
	}

	@Override
	public void onDisable() {
		PacketTrafficTracker.setEnabled(false);
	}

	@Override
	public HudPosition position() {
		return position;
	}

	private int lineHeight() {
		return MinecraftClient.getInstance().textRenderer.fontHeight + 2;
	}

	private int sections() {
		return (showIn ? 1 : 0) + (showOut ? 1 : 0);
	}

	private int rowsOf(Side side) {
		return Math.max(1, Math.min(maxRows, side.top.size()));
	}

	@Override
	public void render(DrawContext context, int x, int y, float tickDelta) {
		refreshCacheIfStale();
		int w = width();
		int h = height();
		if (showBackground) {
			net.veloclient.velo.client.hud.HudLook.stylePanel(context, x, y, w, h);
		}
		int pad = 4;
		int rowY = y + pad;
		if (showIn) {
			rowY = section(context, x + pad, rowY, w - 2 * pad, "IN", inColor, in);
		}
		if (showOut) {
			if (showIn) {
				rowY += 3;
			}
			section(context, x + pad, rowY, w - 2 * pad, "OUT", outColor, out);
		}
	}

	private int section(DrawContext context, int x, int y, int w, String title, int color, Side side) {
		int lh = lineHeight();
		int argb = 0xFF000000 | color;
		// header: direction, total count, packets per second
		net.veloclient.velo.client.hud.HudLook.draw(context, title, x, y, argb);
		String total = compact(side.total) + (showRates ? "  " + rate(side.totalRate) + "/s" : "");
		net.veloclient.velo.client.hud.HudLook.draw(context, total, x + w - net.veloclient.velo.client.hud.HudLook.measure(total), y, 0xFFFFFFFF);
		int rowY = y + lh;
		context.fill(x, rowY - 1, x + w, rowY, 0x33FFFFFF);
		long max = 1;
		for (long v : side.top.values()) {
			max = Math.max(max, v);
		}
		for (Map.Entry<String, Long> e : side.top.entrySet()) {
			if (showBars) {
				int bar = (int) Math.max(1, w * (e.getValue() / (double) max));
				context.fill(x, rowY, x + bar, rowY + lh - 1, 0x22000000 | color);
			}
			String name = clip(prettify(e.getKey()), w - 42 - (showRates ? 46 : 0));
			net.veloclient.velo.client.hud.HudLook.draw(context, name, x + 2, rowY, 0xFFE0E0E0);
			String count = compact(e.getValue());
			int right = x + w - 2;
			net.veloclient.velo.client.hud.HudLook.draw(context, count, right - net.veloclient.velo.client.hud.HudLook.measure(count), rowY, 0xFFFFFFFF);
			if (showRates) {
				String r = rate(side.rates.getOrDefault(e.getKey(), 0.0));
				net.veloclient.velo.client.hud.HudLook.draw(context, r + "/s", right - 38 - net.veloclient.velo.client.hud.HudLook.measure(r + "/s"), rowY, 0xFF9AA0A6);
			}
			rowY += lh;
		}
		if (side.top.isEmpty()) {
			net.veloclient.velo.client.hud.HudLook.draw(context, "waiting for packets...", x + 2, rowY, 0xFF9AA0A6);
			rowY += lh;
		}
		return rowY;
	}

	private static String prettify(String packet) {
		// ClientboundSetEntityMotionPacket -> SetEntityMotion
		String n = packet;
		for (String prefix : new String[] {"Clientbound", "Serverbound", "S2C", "C2S"}) {
			if (n.startsWith(prefix) && n.length() > prefix.length()) {
				n = n.substring(prefix.length());
				break;
			}
		}
		if (n.endsWith("Packet") && n.length() > 6) {
			n = n.substring(0, n.length() - 6);
		}
		if (n.endsWith("S2CPacket") && n.length() > 9) {
			n = n.substring(0, n.length() - 9);
		} else if (n.endsWith("C2SPacket") && n.length() > 9) {
			n = n.substring(0, n.length() - 9);
		}
		return n;
	}

	private static String clip(String s, int maxWidth) {
		if (net.veloclient.velo.client.hud.HudLook.measure(s) <= maxWidth) {
			return s;
		}
		while (s.length() > 3 && net.veloclient.velo.client.hud.HudLook.measure(s + "..") > maxWidth) {
			s = s.substring(0, s.length() - 1);
		}
		return s + "..";
	}

	private static String compact(long v) {
		if (v >= 10_000_000) {
			return (v / 1_000_000) + "M";
		}
		if (v >= 1_000_000) {
			return String.format(java.util.Locale.ROOT, "%.1fM", v / 1.0e6);
		}
		if (v >= 10_000) {
			return (v / 1000) + "k";
		}
		if (v >= 1000) {
			return String.format(java.util.Locale.ROOT, "%.1fk", v / 1000.0);
		}
		return Long.toString(v);
	}

	private static String rate(double perSecond) {
		return perSecond >= 100 ? Long.toString(Math.round(perSecond)) : String.format(java.util.Locale.ROOT, "%.1f", perSecond);
	}

	private void refreshCacheIfStale() {
		long now = System.nanoTime();
		if (cacheValid && now - cachedAtNanos < CACHE_WINDOW_NANOS) {
			return;
		}
		cacheValid = true;
		cachedAtNanos = now;
		in.refresh(PacketTrafficTracker.inboundSnapshot(), now);
		out.refresh(PacketTrafficTracker.outboundSnapshot(), now);
	}

	@Override
	public int width() {
		return (int) panelWidth;
	}

	@Override
	public int height() {
		int lh = lineHeight();
		int h = 8;
		if (showIn) {
			h += lh * (1 + rowsOf(in));
		}
		if (showOut) {
			h += lh * (1 + rowsOf(out));
		}
		if (sections() == 2) {
			h += 3;
		}
		return h;
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ToggleField("Show Incoming", () -> showIn, v -> showIn = v),
				new ConfigField.ToggleField("Show Outgoing", () -> showOut, v -> showOut = v),
				new ConfigField.SliderField("Rows Per Direction", 1, 15, () -> maxRows, v -> maxRows = (int) v, v -> String.valueOf((int) v)),
				new ConfigField.ToggleField("Packets Per Second", () -> showRates, v -> showRates = v),
				new ConfigField.ToggleField("Share Bars", () -> showBars, v -> showBars = v),
				new ConfigField.ToggleField("Background", () -> showBackground, v -> showBackground = v),
				new ConfigField.SliderField("Width", 120, 300, () -> panelWidth, v -> panelWidth = Math.round(v / 5) * 5, v -> String.valueOf((int) Math.round(v))),
				new ConfigField.ColorField("Incoming Color", () -> 0xFF000000 | inColor, v -> inColor = v & 0xFFFFFF, false),
				new ConfigField.ColorField("Outgoing Color", () -> 0xFF000000 | outColor, v -> outColor = v & 0xFFFFFF, false));
	}
}

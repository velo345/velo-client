package net.veloclient.velo.client.modules.performance;

import net.minecraft.client.gui.DrawContext;

import java.lang.management.ManagementFactory;

/** Processor load of the whole PC, with Minecraft's own share beside it. */
public final class CpuUtilizationModule extends StatHudModule {

	private double system;
	private double game;
	private long sampledAt;

	public CpuUtilizationModule() {
		super("cpu-utilization", "CPU Utilization", "Shows how busy your processor is and how much of that is Minecraft.", 0.98f, 0.24f);
	}

	@Override
	void sample() {
		long now = System.nanoTime();
		if (sampledAt != 0 && now - sampledAt < 500_000_000L) {
			return;
		}
		sampledAt = now;
		try {
			if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
				// -1 while the Java runtime has no figure yet
				system = Math.max(0, os.getCpuLoad()) * 100;
				game = Math.max(0, os.getProcessCpuLoad()) * 100;
			}
		} catch (LinkageError e) {
			// a Java runtime without jdk.management: stays at 0
		}
	}

	@Override
	String text() {
		return "CPU: " + Math.round(system) + "%";
	}

	@Override
	String widest() {
		return "CPU: 000%";
	}

	@Override
	void graph(DrawContext context, int x, int y) {
		card.draw(context, x, y, (float) system, 95f, "% CPU", "MC " + Math.round(game) + "%",
				Runtime.getRuntime().availableProcessors() + " threads");
	}
}

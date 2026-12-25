package net.veloclient.velo.client.modules.performance;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.mixin.ConnectionChannelAccessor;

import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;

/**
 * Download or upload speed of the server connection, counted as bytes on the wire: a read-only Netty handler at the
 * socket end of the pipeline, added only while one of the two modules is shown. Singleplayer has no wire.
 */
public final class NetworkTrafficModule extends StatHudModule {

	private static final String HANDLER = "velo_bytes";

	private final boolean down;
	private Counter counter;
	private long sampledAt;
	private long sampledBytes;
	private float rate;
	private float peak;

	public NetworkTrafficModule(boolean down) {
		super(down ? "network-in" : "network-out", down ? "Network In" : "Network Out",
				down ? "Shows how fast data is coming in from the server." : "Shows how fast data is going out to the server.",
				0.98f, down ? 0.31f : 0.38f);
		this.down = down;
	}

	@Override
	void sample() {
		Counter current = counter();
		long now = System.nanoTime();
		long bytes = current == null ? 0 : (down ? current.in : current.out).sum();
		if (current != counter) {
			counter = current;
			sampledAt = now;
			sampledBytes = bytes;
			rate = 0;
			peak = 0;
		} else if (now - sampledAt >= 500_000_000L) {
			rate = (float) ((bytes - sampledBytes) / 1024.0 * 1e9 / (now - sampledAt));
			peak = Math.max(peak, rate);
			sampledAt = now;
			sampledBytes = bytes;
		}
	}

	private static Counter counter() {
		MinecraftClient client = MinecraftClient.getInstance();
		var network = client.getNetworkHandler();
		if (network == null) {
			return null;
		}
		Channel channel = ((ConnectionChannelAccessor) network.getConnection()).velo$channel();
		if (channel == null) {
			return null;
		}
		if (channel.pipeline().get(HANDLER) instanceof Counter existing) {
			return existing;
		}
		Counter added = new Counter();
		channel.pipeline().addFirst(HANDLER, added);
		return added;
	}

	private static String speed(float kilobytes) {
		return kilobytes >= 1024 ? String.format(Locale.ROOT, "%.1f MB/s", kilobytes / 1024)
				: String.format(Locale.ROOT, kilobytes < 10 ? "%.1f KB/s" : "%.0f KB/s", kilobytes);
	}

	@Override
	String text() {
		return (down ? "In: " : "Out: ") + speed(rate);
	}

	@Override
	String widest() {
		return (down ? "In: " : "Out: ") + "000 KB/s";
	}

	@Override
	void graph(DrawContext context, int x, int y) {
		card.drawScaled(context, x, y, rate, 8f, "KB/s", down ? "Download" : "Upload", "max " + speed(peak));
	}

	private static final class Counter extends ChannelDuplexHandler {

		final LongAdder in = new LongAdder();
		final LongAdder out = new LongAdder();

		@Override
		public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
			if (message instanceof ByteBuf buffer) {
				in.add(buffer.readableBytes());
			}
			super.channelRead(context, message);
		}

		@Override
		public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
			if (message instanceof ByteBuf buffer) {
				out.add(buffer.readableBytes());
			}
			super.write(context, message, promise);
		}
	}
}

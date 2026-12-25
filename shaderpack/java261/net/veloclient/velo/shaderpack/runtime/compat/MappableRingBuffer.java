package net.veloclient.velo.shaderpack.runtime.compat;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

import com.mojang.blaze3d.buffers.GpuBuffer;

/** The game's ring of uniform buffers, whose current buffer maps itself as on 26.2 (26.1 maps through the encoder). */
public final class MappableRingBuffer implements AutoCloseable {

	private final net.minecraft.client.renderer.MappableRingBuffer real;

	public MappableRingBuffer(Supplier<String> label, int usage, int size) {
		real = new net.minecraft.client.renderer.MappableRingBuffer(label, usage, size);
	}

	public Current currentBuffer() {
		return new Current(real.currentBuffer());
	}

	public void rotate() {
		real.rotate();
	}

	@Override
	public void close() {
		real.close();
	}

	/** One buffer of the ring. */
	public record Current(GpuBuffer buffer) {

		public GpuBufferSlice.MappedView map(boolean read, boolean write) {
			GpuBuffer.MappedView view = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder()
					.mapBuffer(buffer, read, write);
			return new GpuBufferSlice.MappedView() {
				@Override
				public ByteBuffer data() {
					return view.data();
				}

				@Override
				public void close() {
					view.close();
				}
			};
		}
	}
}

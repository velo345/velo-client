package net.veloclient.velo.shaderpack.runtime.compat;

import java.nio.ByteBuffer;

/** 26.2's mapped-buffer view, for the shader pack runtime on 1.21.11 (there it is GpuBuffer.MappedView from the encoder). */
public final class GpuBufferSlice {

	private GpuBufferSlice() {
	}

	public interface MappedView extends AutoCloseable {
		ByteBuffer data();

		@Override
		void close();
	}
}

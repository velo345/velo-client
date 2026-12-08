package net.veloclient.velo.vk.mc;

import net.caffeinemc.mods.sodium.client.gl.buffer.GlBuffer;
import net.caffeinemc.mods.sodium.client.gl.buffer.GlBufferTarget;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlPrimitiveType;
import net.caffeinemc.mods.sodium.client.gl.tessellation.GlTessellation;
import net.caffeinemc.mods.sodium.client.gl.tessellation.TessellationBinding;

/** Which buffers a region draws from (Vulkan has no vertex array objects). */
final class SodiumTessellation implements GlTessellation {

	private final GlPrimitiveType type;
	final GlBuffer vertices;
	final GlBuffer indices;
	/** Found once, not on every draw (SodiumTerrain). The region's chunk data can be a new buffer: kept with its key. */
	SodiumCommands.Storage vertexStorage;
	SodiumCommands.Storage indexStorage;
	GlBuffer chunkData;
	SodiumCommands.Storage chunkStorage;

	SodiumTessellation(GlPrimitiveType type, TessellationBinding[] bindings) {
		this.type = type;
		GlBuffer vertex = null;
		GlBuffer index = null;
		for (TessellationBinding binding : bindings) {
			if (binding.target() == GlBufferTarget.ELEMENT_BUFFER) {
				index = binding.buffer();
			} else {
				vertex = binding.buffer();
			}
		}
		this.vertices = vertex;
		this.indices = index;
	}

	@Override
	public void delete(CommandList commandList) {
	}

	@Override
	public void bind(CommandList commandList) {
	}

	@Override
	public void unbind(CommandList commandList) {
	}

	@Override
	public GlPrimitiveType getPrimitiveType() {
		return type;
	}
}

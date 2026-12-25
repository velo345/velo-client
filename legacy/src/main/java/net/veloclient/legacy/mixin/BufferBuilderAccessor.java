package net.veloclient.legacy.mixin;

import net.minecraft.client.render.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.nio.IntBuffer;

/** Lets {@link net.veloclient.legacy.ui.Verts} append whole runs of vertices in one copy. */
@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {

	@Accessor("intBuffer")
	IntBuffer velo$intBuffer();

	@Accessor("vertexCount")
	int velo$vertexCount();

	@Accessor("vertexCount")
	void velo$setVertexCount(int count);

	@Invoker("grow")
	void velo$grow(int ints);
}

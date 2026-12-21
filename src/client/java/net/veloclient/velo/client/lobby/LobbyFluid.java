package net.veloclient.velo.client.lobby;

// Vanilla's fluid mesher writes into this: up to 26.3 as a vertex consumer (one vertex at a time, the normal comes last), from
// 26.4 as whole quads. Both end in the Sink, so SceneMesher does not care which.
//? if >=26.4 {
/*final class LobbyFluid implements net.minecraft.client.renderer.block.FluidRenderer.Output {
	// One finished vertex: x, y, z in the world, ARGB colour, uv, light (block | sky << 8, 0 to 255 each), whether the fluid is water.
	interface Sink {
		void vertex(boolean translucent, float x, float y, float z, int color, float u, float v, int light, boolean water);
	}

	private float baseX, baseY, baseZ;
	private boolean water;
	private final Sink sink;

	LobbyFluid(Sink sink) {
		this.sink = sink;
	}

	void begin(int bx, int by, int bz, boolean isWater) {
		baseX = bx & ~15;
		baseY = by & ~15;
		baseZ = bz & ~15;
		water = isWater;
	}

	// 26.4 hands over whole quads: the offset inside the section, the tint, the 0 to 255 shade and the packed light.
	@Override
	public void put(net.minecraft.client.renderer.chunk.ChunkSectionLayer layer, float x, float y, float z,
			net.minecraft.client.resources.model.geometry.BakedQuad quad, int tint, int shade, int packedLight) {
		int alpha = tint >>> 24 == 0 ? 255 : tint >>> 24;
		int color = alpha << 24 | (tint >> 16 & 255) * shade / 255 << 16 | (tint >> 8 & 255) * shade / 255 << 8 | (tint & 255) * shade / 255;
		int light = Math.min(255, (packedLight & 255) * 255 / 240) | Math.min(255, (packedLight >>> 16 & 255) * 255 / 240) << 8;
		for (int i = 0; i < 4; i++) {
			var p = quad.position(i);
			long uv = quad.packedUV(i);
			sink.vertex(layer.translucent(), baseX + x + p.x(), baseY + y + p.y(), baseZ + z + p.z(), color,
					net.minecraft.client.model.geom.builders.UVPair.unpackU(uv), net.minecraft.client.model.geom.builders.UVPair.unpackV(uv), light, water);
		}
	}
}
*///?} else if >=26.2 {
/*final class LobbyFluid implements net.minecraft.client.renderer.block.FluidRenderer.Output, com.mojang.blaze3d.vertex.VertexConsumer {
	// One finished vertex: x, y, z in the world, ARGB colour, uv, light (block | sky << 8, 0 to 255 each), whether the fluid is water.
	interface Sink {
		void vertex(boolean translucent, float x, float y, float z, int color, float u, float v, int light, boolean water);
	}

	private float baseX, baseY, baseZ, x, y, z, u, v;
	private boolean water;
	private int color, light;
	private boolean translucent;
	private final Sink sink;

	LobbyFluid(Sink sink) {
		this.sink = sink;
	}

	// 26.3 added a fourth UV set to the consumer; older versions have no such method (so no @Override)
	public com.mojang.blaze3d.vertex.VertexConsumer setUv3(float a, float b) {
		return this;
	}

	void begin(int bx, int by, int bz, boolean isWater) {
		baseX = bx & ~15;
		baseY = by & ~15;
		baseZ = bz & ~15;
		water = isWater;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer getBuilder(net.minecraft.client.renderer.chunk.ChunkSectionLayer layer) {
		translucent = layer.translucent();
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float px, float py, float pz) {
		x = baseX + px;
		y = baseY + py;
		z = baseZ + pz;
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) {
		color = a << 24 | r << 16 | g << 8 | b;
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setColor(int argb) {
		color = argb;
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setUv(float pu, float pv) {
		u = pu;
		v = pv;
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int a, int b) {
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int block, int sky) {
		light = Math.min(255, block * 255 / 240) | Math.min(255, sky * 255 / 240) << 8;
		return this;
	}

	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setLineWidth(float width) {
		return this;
	}

	// always the last call of a vertex
	@Override
	public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float nx, float ny, float nz) {
		sink.vertex(translucent, x, y, z, color, u, v, light, water);
		return this;
	}
}
*///?} else {
final class LobbyFluid {
	interface Sink {
		void vertex(boolean translucent, float x, float y, float z, int color, float u, float v, int light, boolean water);
	}
}
//?}

package net.veloclient.velo.client.devtools;

/**
 * Dev-only ({@code -Dvelo.renderCheck=true}, 26.2+): once in a world, writes random particle vertices through vanilla's
 * per-vertex {@code addVertex} and through {@code CosmeticVertexWriter.writeParticles} into two ENTITY-format builders and
 * compares the bytes (everything but the pad byte), and logs {@code [renderCheck] ok / MISMATCH}. The sort check is the
 * mixin's own ({@code -Dvelo.sortCheck=true} compares its order with vanilla's on every call).
 */
public final class RenderSelfCheck {

	private RenderSelfCheck() {
	}

	public static void run() {
		//? if >=26.3 {
		/*try (var bytesA = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 16); var bytesB = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 16)) {
			var vanilla = new com.mojang.blaze3d.vertex.BufferBuilder(bytesA, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var bulk = new com.mojang.blaze3d.vertex.BufferBuilder(bytesB, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			compare(vanilla, bulk, bytesA, bytesB);
		}
		*///?} else if >=26.2 {
		/*try (var bytesA = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 16); var bytesB = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 16)) {
			var vanilla = new com.mojang.blaze3d.vertex.BufferBuilder(bytesA, com.mojang.blaze3d.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			var bulk = new com.mojang.blaze3d.vertex.BufferBuilder(bytesB, com.mojang.blaze3d.PrimitiveTopology.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY);
			compare(vanilla, bulk, bytesA, bytesB);
		}
		*///?}
	}

	//? if >=26.2 {
	/*private static void compare(com.mojang.blaze3d.vertex.BufferBuilder vanilla, com.mojang.blaze3d.vertex.BufferBuilder bulk,
			com.mojang.blaze3d.vertex.ByteBufferBuilder bytesA, com.mojang.blaze3d.vertex.ByteBufferBuilder bytesB) {
		java.util.Random random = new java.util.Random(7);
		int count = 400;
		float[] data = new float[count * 6];
		for (int i = 0; i < count; i++) {
			data[i * 6] = random.nextFloat() * 4 - 2;
			data[i * 6 + 1] = random.nextFloat() * 4 - 2;
			data[i * 6 + 2] = random.nextFloat() * 4 - 2;
			data[i * 6 + 3] = random.nextFloat();
			data[i * 6 + 4] = random.nextFloat();
			data[i * 6 + 5] = Float.intBitsToFloat(random.nextInt());
		}
		org.joml.Matrix4f pose = new org.joml.Matrix4f().rotateY(0.7f).translate(3.1f, -2.2f, 5.5f).scale(1.3f);
		int overlay = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
		int light = 0xF000F0;
		org.joml.Vector3f p = new org.joml.Vector3f();
		for (int i = 0; i < data.length; i += 6) {
			pose.transformPosition(data[i], data[i + 1], data[i + 2], p);
			vanilla.addVertex(p.x, p.y, p.z, Float.floatToRawIntBits(data[i + 5]), data[i + 3], data[i + 4], overlay, light, 0, 1, 0);
		}
		boolean bulked = net.veloclient.velo.client.cosmetics.render.CosmeticVertexWriter.writeParticles(bulk, data, data.length, pose, overlay, light);
		java.nio.ByteBuffer a = vanilla.buildOrThrow().vertexBuffer();
		java.nio.ByteBuffer b = bulk.buildOrThrow().vertexBuffer();
		int bad = 0;
		if (!bulked || a.remaining() != b.remaining()) {
			bad = -1;
		} else {
			for (int i = 0; i < a.remaining(); i++) {
				if (i % 36 != 35 && a.get(a.position() + i) != b.get(b.position() + i)) {
					bad++;
				}
			}
		}
		net.veloclient.velo.VeloClient.LOGGER.info("[renderCheck] {} (bulk path taken: {}, {} bytes, {} differing)", bad == 0 ? "ok" : "MISMATCH", bulked, a.remaining(), bad);
	}
	*///?}
}

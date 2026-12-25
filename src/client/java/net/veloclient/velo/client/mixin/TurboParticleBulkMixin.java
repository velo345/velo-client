package net.veloclient.velo.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
//? if >=26.2 {
/*import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Velo Turbo - particle quads written in one go (vanilla vertex builder, i.e. without Sodium's own writer). Vanilla
 * builds every particle quad from four new vectors, four full quaternion rotations and, per vertex, four builder calls
 * (position, uv, colour, light), each with its own begin/validate step: ~12% of the render thread with 9k particles on
 * screen. Here the quad's four vertices are reserved at once and written straight into the buffer in the builder's own
 * layout - the same bytes (the corner positions are bit-identical, see ParticleQuadMath). With Sodium its writer (and
 * Velo's direct write in front of it) takes the call first. Anything unusual (another layout, an unfinished vertex,
 * another thread) takes vanilla's path. 26.2+. Off with {@code -Dvelo.noParticleBulk=true}.
 */
//? if >=26.2 {
/*@Mixin(net.minecraft.client.renderer.state.level.QuadParticleRenderState.class)
public abstract class TurboParticleBulkMixin {

	@Unique
	private static final boolean velo$OFF = Boolean.getBoolean("velo.noParticleBulk");
	@Unique
	private static final boolean velo$AB = net.veloclient.velo.client.util.PerfAB.listed("pbulk");
	@Unique
	private static final float[] velo$C = new float[12];
	// {vertex size in bytes, position, color, uv0, uv2 offsets}; the particle format is the same quad after quad
	@Unique
	private static Object velo$lastFormat;
	@Unique
	private static int[] velo$lastLayout = new int[0];

	@org.spongepowered.asm.mixin.Shadow
	protected abstract void renderRotatedQuad(com.mojang.blaze3d.vertex.VertexConsumer buffer, float x, float y, float z, float rx, float ry,
			float rz, float rw, float size, float u0, float u1, float v0, float v1, int color, int light);

	// -Dvelo.particleBulkVerify=true (dev): every quad is also drawn through vanilla into a scratch builder and the bytes compared
	@Unique
	private static final boolean velo$VERIFY = Boolean.getBoolean("velo.particleBulkVerify");
	@Unique
	private static boolean velo$verifying;
	@Unique
	private static long velo$checked;
	@Unique
	private static long velo$bad;

	@Inject(method = "renderRotatedQuad", at = @At("HEAD"), cancellable = true, require = 0)
	private void velo$bulk(com.mojang.blaze3d.vertex.VertexConsumer buffer, float x, float y, float z, float rx, float ry, float rz, float rw,
			float size, float u0, float u1, float v0, float v1, int color, int light, CallbackInfo ci) {
		if (velo$OFF || velo$verifying || velo$AB && net.veloclient.velo.client.util.PerfAB.offPhase
				|| !(buffer instanceof com.mojang.blaze3d.vertex.BufferBuilder builder)
				|| !(buffer instanceof net.veloclient.velo.client.util.BulkVertexSink sink) || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return;
		}
		if (velo$VERIFY && velo$checked < 200000) {
			velo$verify(builder, x, y, z, rx, ry, rz, rw, size, u0, u1, v0, v1, color, light);
		}
		if (velo$write(builder, sink, x, y, z, rx, ry, rz, rw, size, u0, u1, v0, v1, color, light)) {
			ci.cancel();
		}
	}

	// true = the four vertices are in the buffer; false = nothing written, vanilla draws it
	@Unique
	private static boolean velo$write(com.mojang.blaze3d.vertex.BufferBuilder builder, net.veloclient.velo.client.util.BulkVertexSink sink,
			float x, float y, float z, float rx, float ry, float rz, float rw, float size, float u0, float u1, float v0, float v1, int color, int light) {
		var format = ((TurboGlyphFormatAccessor) builder).velo$format();
		int[] layout;
		if (format == velo$lastFormat) {
			layout = velo$lastLayout;
		} else {
			layout = new int[] {format.getVertexSize(), -1, -1, -1, -1};
			for (var element : format.getElements()) {
				switch (element.name()) {
					case "Position" -> layout[1] = element.offset();
					case "Color" -> layout[2] = element.offset();
					case "UV0" -> layout[3] = element.offset();
					case "UV2" -> layout[4] = element.offset();
					default -> layout = new int[0];
				}
				if (layout.length == 0) {
					break;
				}
			}
			if (layout.length != 0 && (layout[1] < 0 || layout[3] < 0 || layout[2] < 0 || layout[4] < 0)) {
				layout = new int[0];
			}
			velo$lastFormat = format;
			velo$lastLayout = layout;
		}
		if (layout.length == 0) {
			return false;
		}
		long p = sink.velo$reserveRawVertices(4);
		if (p == -1L) {
			return false;
		}
		float[] c = velo$C;
		net.veloclient.velo.client.util.ParticleQuadMath.corners(c, rx, ry, rz, rw, size, x, y, z);
		int abgr = color & 0xFF00FF00 | (color >>> 16) & 0xFF | (color & 0xFF) << 16;
		int stride = layout[0];
		velo$vertex(p, layout, c[0], c[1], c[2], u1, v1, abgr, light);
		velo$vertex(p + stride, layout, c[3], c[4], c[5], u1, v0, abgr, light);
		velo$vertex(p + stride * 2L, layout, c[6], c[7], c[8], u0, v0, abgr, light);
		velo$vertex(p + stride * 3L, layout, c[9], c[10], c[11], u0, v1, abgr, light);
		return true;
	}

	@Unique
	private void velo$verify(com.mojang.blaze3d.vertex.BufferBuilder live, float x, float y, float z, float rx, float ry, float rz, float rw,
			float size, float u0, float u1, float v0, float v1, int color, int light) {
		velo$verifying = true;
		try (var memoryA = new com.mojang.blaze3d.vertex.ByteBufferBuilder(2048); var memoryB = new com.mojang.blaze3d.vertex.ByteBufferBuilder(2048)) {
			var format = ((TurboGlyphFormatAccessor) live).velo$format();
			java.lang.reflect.Field topologyField;
			try {
				topologyField = live.getClass().getDeclaredField("primitiveTopology");
			} catch (NoSuchFieldException e) {
				topologyField = live.getClass().getDeclaredField("mode");
			}
			topologyField.setAccessible(true);
			Object topology = topologyField.get(live);
			var constructor = com.mojang.blaze3d.vertex.BufferBuilder.class.getConstructors()[0];
			var a = (com.mojang.blaze3d.vertex.BufferBuilder) constructor.newInstance(memoryA, topology, format);
			var b = (com.mojang.blaze3d.vertex.BufferBuilder) constructor.newInstance(memoryB, topology, format);
			this.renderRotatedQuad(a, x, y, z, rx, ry, rz, rw, size, u0, u1, v0, v1, color, light);
			boolean wrote = velo$write(b, (net.veloclient.velo.client.util.BulkVertexSink) b, x, y, z, rx, ry, rz, rw, size, u0, u1, v0, v1, color, light);
			try (var meshA = a.buildOrThrow(); var meshB = b.buildOrThrow()) {
				java.nio.ByteBuffer va = meshA.vertexBuffer();
				java.nio.ByteBuffer vb = meshB.vertexBuffer();
				velo$checked++;
				if (!wrote || !va.equals(vb)) {
					velo$bad++;
					if (velo$bad <= 3) {
						net.veloclient.velo.VeloClient.LOGGER.warn("[Turbo] particle bulk verify: MISMATCH wrote={} vanilla {} bytes, bulk {} bytes", wrote, va.remaining(), vb.remaining());
					}
				}
				if (velo$checked % 50000 == 0 || velo$checked == 1000) {
					net.veloclient.velo.VeloClient.LOGGER.info("[Turbo] particle bulk verify: {} quads checked, {} mismatches", velo$checked, velo$bad);
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			velo$checked = Long.MAX_VALUE;
			net.veloclient.velo.VeloClient.LOGGER.warn("[Turbo] particle bulk verify failed to run", e);
		} finally {
			velo$verifying = false;
		}
	}

	@Unique
	private static void velo$vertex(long p, int[] layout, float x, float y, float z, float u, float v, int abgr, int light) {
		long at = p + layout[1];
		MemoryUtil.memPutFloat(at, x);
		MemoryUtil.memPutFloat(at + 4, y);
		MemoryUtil.memPutFloat(at + 8, z);
		MemoryUtil.memPutInt(p + layout[2], abgr);
		MemoryUtil.memPutFloat(p + layout[3], u);
		MemoryUtil.memPutFloat(p + layout[3] + 4, v);
		MemoryUtil.memPutInt(p + layout[4], light);
	}
}
*///?} else {
@Mixin(targets = "net.minecraft.client.MinecraftClient")
public abstract class TurboParticleBulkMixin {
	// 26.2+ only (26.1's vertex format API is another one: vanilla path there).
}
//?}

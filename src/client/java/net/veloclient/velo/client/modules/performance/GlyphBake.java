package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo - baked world text. Every frame each piece of text in the world (holograms, text displays, name tags'
 * sibling features, signs) was walked glyph by glyph: per letter a render type lookup, the glyph's own vertex maths
 * (shadow, bold, italics) and four vertices written through the pose - ~15 % of the render thread at the LuckySMP
 * spawn. The prepared text of an unchanged line is the same object every frame (the prepared-text memo), so it is
 * recorded once - by asking each glyph to draw into a recorder with an identity pose - and from then on written as
 * plain vertex runs: one render type lookup per run, the pose applied in a tight loop, the real light patched in.
 *
 * <p>Safe by construction: text is only baked on its second sighting, only when every piece of it is one of vanilla's
 * own glyph classes (anything else, e.g. a mod's renderable, keeps vanilla's path), and the recorder gives up on
 * anything but plain position / colour / uv / light vertices. A prepared text that changes (new object each frame) never
 * reaches a second sighting. Opt-in with {@code -Dvelo.glyphBake=true}: no measured gain on the LuckySMP spawn yet.
 */
public final class GlyphBake {

	private GlyphBake() {
	}

	//? if >=26.2 && <26.3 {
	/*private static final boolean OFF = !Boolean.getBoolean("velo.glyphBake");
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final net.minecraft.client.gui.Font.DisplayMode[] MODES = net.minecraft.client.gui.Font.DisplayMode.values();
	private static final org.joml.Matrix4f IDENTITY = new org.joml.Matrix4f();
	private static final int[] NONE = new int[0];
	private static final java.util.IdentityHashMap<com.mojang.blaze3d.vertex.VertexFormat, int[]> LAYOUTS = new java.util.IdentityHashMap<>();
	private static com.mojang.blaze3d.vertex.VertexFormat lastFormat;
	private static int[] lastLayout = NONE;

	// What the feature renderer hands out for a render type (RenderTypeFeatureRenderer.getVertexBuilder).
	public interface Builders {
		com.mojang.blaze3d.vertex.VertexConsumer get(net.minecraft.client.renderer.rendertype.RenderType type);
	}

	private static final class Baked {
		boolean bad;
		int runs;
		net.minecraft.client.renderer.rendertype.RenderType[] types = new net.minecraft.client.renderer.rendertype.RenderType[4];
		int[] counts = new int[4];
		int vertices;
		float[] pos = new float[96];
		float[] uv = new float[64];
		int[] argb = new int[32];
	}

	private static final class Slot {
		long last;
		int seen;
		final Baked[] baked = new Baked[3];
	}

	private static final java.util.IdentityHashMap<Object, Slot> SLOTS = new java.util.IdentityHashMap<>();
	private static long frame;
	private static boolean failed;
	private static int statBaked;
	private static int statReplayed;
	private static int statVanilla;
	private static long lastLog;

	private static final class Replayer implements net.minecraft.client.gui.Font.GlyphVisitor {
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		int light = 15728880;
		net.minecraft.client.gui.Font.DisplayMode mode = net.minecraft.client.gui.Font.DisplayMode.NORMAL;
		Builders builders;

		@Override
		public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable renderable) {
			renderable.render(pose, builders.get(renderable.renderType(mode)), light, false);
		}
	}

	// Records what a renderable draws into an identity pose.
	private static final class Recorder implements net.minecraft.client.gui.Font.GlyphVisitor, com.mojang.blaze3d.vertex.VertexConsumer {
		final Baked out = new Baked();
		net.minecraft.client.gui.Font.DisplayMode mode;
		// the vertex being built
		boolean open;
		float x, y, z, u, v;
		int color;
		boolean hasColor, hasUv, hasLight;
		int renderableStart;

		void flush() {
			if (!open) {
				return;
			}
			open = false;
			if (!hasColor || !hasUv || !hasLight) {
				out.bad = true;
				return;
			}
			int n = out.vertices++;
			if (out.pos.length < (n + 1) * 3) {
				out.pos = java.util.Arrays.copyOf(out.pos, out.pos.length * 2);
				out.uv = java.util.Arrays.copyOf(out.uv, out.uv.length * 2);
				out.argb = java.util.Arrays.copyOf(out.argb, out.argb.length * 2);
			}
			out.pos[n * 3] = x;
			out.pos[n * 3 + 1] = y;
			out.pos[n * 3 + 2] = z;
			out.uv[n * 2] = u;
			out.uv[n * 2 + 1] = v;
			out.argb[n] = color;
		}

		@Override
		public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable renderable) {
			if (out.bad) {
				return;
			}
			if (!renderable.getClass().getName().startsWith("net.minecraft.client.gui.font.")) {
				out.bad = true;
				return;
			}
			net.minecraft.client.renderer.rendertype.RenderType type = renderable.renderType(mode);
			renderableStart = out.vertices;
			renderable.render(IDENTITY, this, 0, false);
			flush();
			int count = out.vertices - renderableStart;
			if (out.bad || count == 0 || (count & 3) != 0) {
				out.bad = true;
				return;
			}
			if (out.runs > 0 && out.types[out.runs - 1] == type) {
				out.counts[out.runs - 1] += count;
			} else {
				if (out.runs == out.types.length) {
					out.types = java.util.Arrays.copyOf(out.types, out.runs * 2);
					out.counts = java.util.Arrays.copyOf(out.counts, out.runs * 2);
				}
				out.types[out.runs] = type;
				out.counts[out.runs] = count;
				out.runs++;
			}
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float px, float py, float pz) {
			flush();
			open = true;
			x = px;
			y = py;
			z = pz;
			hasColor = false;
			hasUv = false;
			hasLight = false;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) {
			return setColor((a & 255) << 24 | (r & 255) << 16 | (g & 255) << 8 | b & 255);
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setColor(int argb) {
			color = argb;
			hasColor = true;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setUv(float pu, float pv) {
			u = pu;
			v = pv;
			hasUv = true;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int a, int b) {
			out.bad = true;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int a, int b) {
			hasLight = true;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float a, float b, float c) {
			out.bad = true;
			return this;
		}

		@Override
		public com.mojang.blaze3d.vertex.VertexConsumer setLineWidth(float w) {
			out.bad = true;
			return this;
		}
	}

	private static final Replayer REPLAYER = new Replayer();

	// Draws every text submit of one group, baked where possible. Returns false (nothing drawn) when the feature is off, so
// the caller runs vanilla's loop.

	public static boolean run(net.minecraft.client.gui.Font font, java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits, Builders builders) {
		if (OFF || failed || !PerformanceBoostModule.turbo || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
			return false;
		}
		try {
			frame++;
			if ((frame & 255) == 0) {
				evict();
			}
			Replayer r = REPLAYER;
			r.builders = builders;
			for (net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit submit : submits) {
				r.pose.set(submit.pose());
				r.light = submit.lightCoords();
				if (submit.outlineColor() == 0) {
					net.minecraft.client.gui.Font.PreparedText text = font.prepareText(submit.string(), submit.x(), submit.y(), submit.color(), submit.dropShadow(), false,
							submit.backgroundColor());
					draw(text, submit.displayMode(), r);
				} else {
					net.minecraft.client.gui.Font.PreparedText outline = font.prepare8xTextOutline(submit.string(), submit.x(), submit.y(), submit.outlineColor());
					net.minecraft.client.gui.Font.PreparedText text = font.prepareText(submit.string(), submit.x(), submit.y(), submit.color(), false, false, 0);
					draw(outline, net.minecraft.client.gui.Font.DisplayMode.NORMAL, r);
					draw(text, net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, r);
				}
			}
			r.builders = null;
			if (PROFILE) {
				log();
			}
			return true;
		} catch (Throwable t) {
			failed = true;
			SLOTS.clear();
			net.veloclient.velo.VeloClient.LOGGER.warn("Velo baked text turned itself off for this session", t);
			return false;
		}
	}

	private static void draw(net.minecraft.client.gui.Font.PreparedText text, net.minecraft.client.gui.Font.DisplayMode mode, Replayer r) {
		Slot slot = SLOTS.get(text);
		if (slot == null) {
			slot = new Slot();
			SLOTS.put(text, slot);
		}
		slot.last = frame;
		int m = mode.ordinal();
		Baked baked = slot.baked[m];
		if (baked == null) {
			if (slot.seen++ < 1) {
				r.mode = mode;
				text.visit(r);
				statVanilla++;
				return;
			}
			baked = bake(text, mode);
			slot.baked[m] = baked;
			statBaked++;
		}
		if (baked.bad) {
			r.mode = mode;
			text.visit(r);
			statVanilla++;
			return;
		}
		replay(baked, r);
		statReplayed++;
	}

	private static Baked bake(net.minecraft.client.gui.Font.PreparedText text, net.minecraft.client.gui.Font.DisplayMode mode) {
		Recorder rec = new Recorder();
		rec.mode = mode;
		text.visit(rec);
		rec.flush();
		return rec.out;
	}

	private static void replay(Baked b, Replayer r) {
		org.joml.Matrix4f m = r.pose;
		int light = r.light;
		float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12();
		float m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
		int at = 0;
		for (int run = 0; run < b.runs; run++) {
			int count = b.counts[run];
			com.mojang.blaze3d.vertex.VertexConsumer vc = r.builders.get(b.types[run]);
			int[] layout = NONE;
			long p = -1L;
			if (vc instanceof com.mojang.blaze3d.vertex.BufferBuilder builder && vc instanceof net.veloclient.velo.client.util.BulkVertexSink sink) {
				layout = layout(((net.veloclient.velo.client.mixin.TurboGlyphFormatAccessor) builder).velo$format());
				if (layout.length != 0) {
					p = sink.velo$reserveRawVertices(count);
				}
			}
			if (p != -1L) {
				int size = layout[0];
				int colorAt = layout[2], uvAt = layout[3], lightAt = layout[4], posAt = layout[1];
				for (int i = 0; i < count; i++, at++) {
					float x = b.pos[at * 3], y = b.pos[at * 3 + 1], z = b.pos[at * 3 + 2];
					long q = p + (long) i * size;
					long pa = q + posAt;
					org.lwjgl.system.MemoryUtil.memPutFloat(pa, m00 * x + m10 * y + m20 * z + m30);
					org.lwjgl.system.MemoryUtil.memPutFloat(pa + 4, m01 * x + m11 * y + m21 * z + m31);
					org.lwjgl.system.MemoryUtil.memPutFloat(pa + 8, m02 * x + m12 * y + m22 * z + m32);
					if (colorAt >= 0) {
						int argb = b.argb[at];
						org.lwjgl.system.MemoryUtil.memPutInt(q + colorAt, argb & 0xFF00FF00 | (argb >>> 16) & 0xFF | (argb & 0xFF) << 16);
					}
					org.lwjgl.system.MemoryUtil.memPutFloat(q + uvAt, b.uv[at * 2]);
					org.lwjgl.system.MemoryUtil.memPutFloat(q + uvAt + 4, b.uv[at * 2 + 1]);
					if (lightAt >= 0) {
						org.lwjgl.system.MemoryUtil.memPutInt(q + lightAt, light);
					}
				}
			} else {
				for (int i = 0; i < count; i++, at++) {
					vc.addVertex(m, b.pos[at * 3], b.pos[at * 3 + 1], b.pos[at * 3 + 2]).setColor(b.argb[at]).setUv(b.uv[at * 2], b.uv[at * 2 + 1]).setLight(light);
				}
			}
		}
	}

	private static int[] layout(com.mojang.blaze3d.vertex.VertexFormat format) {
		if (format == lastFormat) {
			return lastLayout;
		}
		int[] hit = LAYOUTS.get(format);
		if (hit == null) {
			int[] layout = {format.getVertexSize(), -1, -1, -1, -1};
			for (com.mojang.blaze3d.vertex.VertexFormatElement element : format.getElements()) {
				switch (element.name()) {
					case "Position" -> layout[1] = element.offset();
					case "Color" -> layout[2] = element.offset();
					case "UV0" -> layout[3] = element.offset();
					case "UV2" -> layout[4] = element.offset();
					default -> layout = null;
				}
				if (layout == null) {
					break;
				}
			}
			if (layout != null && (layout[1] < 0 || layout[3] < 0)) {
				layout = null;
			}
			hit = layout == null ? NONE : layout;
			LAYOUTS.put(format, hit);
		}
		lastFormat = format;
		lastLayout = hit;
		return hit;
	}

	private static void evict() {
		long cutoff = frame - 900;
		SLOTS.values().removeIf(s -> s.last < cutoff);
	}

	// Fonts reloaded: every baked glyph points into the old atlas.
	public static void clear() {
		SLOTS.clear();
	}

	private static void log() {
		long now = System.nanoTime();
		if (now - lastLog > 10_000_000_000L) {
			lastLog = now;
			net.veloclient.velo.VeloClient.LOGGER.info("Velo baked text: {} baked, {} replayed, {} vanilla draws, {} kept", statBaked, statReplayed, statVanilla, SLOTS.size());
			statBaked = 0;
			statReplayed = 0;
			statVanilla = 0;
		}
	}
*///?} else {

	/** Fonts reloaded (nothing is baked on this version). */
	public static void clear() {
	}
	//?}
}

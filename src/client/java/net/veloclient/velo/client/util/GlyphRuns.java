package net.veloclient.velo.client.util;

/**
 * Glyph runs for the GUI renderer. For every letter of every text on screen, vanilla creates its own render state
 * and, when the batch is built, works out its pipeline, a brand-new texture setup (two sampler-cache lookups and a
 * record that is then compared field by field with the previous one) and a fresh matrix - per glyph, per frame: with
 * an F3 screen, a full chat or a long tab list that is 1500-3000 letters. Here the letters of one text that share a
 * pipeline and a glyph texture (nearly always the whole line) become ONE render state that does that work once and
 * then writes each letter's vertices in the same order, with the same matrix. The letters, their order and their
 * draw batches are unchanged, so the picture is identical. Off with {@code -Dvelo.noGlyphRuns}. 26.1+.
 */
public final class GlyphRuns {

	public static final boolean ON = !Boolean.getBoolean("velo.noGlyphRuns");
	/** {@code -Dvelo.perfAB=glyphruns}: vanilla's one-state-per-letter in the odd seconds, for the in-run A/B. */
	public static final boolean AB = PerfAB.listed("glyphruns");

	private GlyphRuns() {
	}

	public static boolean active() {
		return ON && !(AB && PerfAB.offPhase);
	}

	//? if >=1.21.11 && <26.1 {
	/** One text's letters that share a pipeline and a glyph texture. */
	public static final class Run implements net.minecraft.client.gui.render.state.SimpleGuiElementRenderState {

		private final net.minecraft.client.gui.render.state.GlyphGuiElementRenderState head;
		private final org.joml.Matrix3x2fc pose;
		private net.minecraft.client.font.TextDrawable[] items = new net.minecraft.client.font.TextDrawable[24];
		private int count;
		private net.minecraft.client.texture.TextureSetup setup;

		Run(org.joml.Matrix3x2fc pose, net.minecraft.client.font.TextDrawable first, net.minecraft.client.gui.ScreenRect scissor) {
			this.pose = pose;
			this.head = new net.minecraft.client.gui.render.state.GlyphGuiElementRenderState(pose, first, scissor);
			add(first);
		}

		void add(net.minecraft.client.font.TextDrawable renderable) {
			if (count == items.length) {
				items = java.util.Arrays.copyOf(items, count * 2);
			}
			items[count++] = renderable;
		}

		@Override
		public void setupVertices(net.minecraft.client.render.VertexConsumer consumer) {
			// the same call vanilla makes for each letter, with one matrix for all of them
			org.joml.Matrix4f matrix = new org.joml.Matrix4f().mul(pose);
			for (int i = 0; i < count; i++) {
				items[i].render(matrix, consumer, 15728880, true);
			}
		}

		@Override
		public com.mojang.blaze3d.pipeline.RenderPipeline pipeline() {
			return head.pipeline();
		}

		@Override
		public net.minecraft.client.texture.TextureSetup textureSetup() {
			net.minecraft.client.texture.TextureSetup known = setup;
			if (known == null) {
				known = setup = head.textureSetup();
			}
			return known;
		}

		@Override
		public net.minecraft.client.gui.ScreenRect scissorArea() {
			return head.scissorArea();
		}

		@Override
		public net.minecraft.client.gui.ScreenRect bounds() {
			return null;
		}
	}

	/** Vanilla's {@code GuiRenderer#prepareTextElements} with runs: each text's prepared letters go into the current layer as few states as possible, in their original order. */
	public static void prepare(net.minecraft.client.gui.render.state.GuiRenderState state) {
		state.forEachTextElement(text -> {
			Collector collector = new Collector(state, text.matrix, text.clipBounds);
			text.prepare().draw(collector);
			collector.finish();
		});
	}

	private static final class Collector implements net.minecraft.client.font.TextRenderer.GlyphDrawer {

		private final net.minecraft.client.gui.render.state.GuiRenderState state;
		private final org.joml.Matrix3x2fc pose;
		private final net.minecraft.client.gui.ScreenRect scissor;
		private Run run;
		private Object pipeline;
		private Object texture;

		Collector(net.minecraft.client.gui.render.state.GuiRenderState state, org.joml.Matrix3x2fc pose, net.minecraft.client.gui.ScreenRect scissor) {
			this.state = state;
			this.pose = pose;
			this.scissor = scissor;
		}

		@Override
		public void drawGlyph(net.minecraft.client.font.TextDrawable.DrawnGlyphRect glyph) {
			accept(glyph);
		}

		@Override
		public void drawRectangle(net.minecraft.client.font.TextDrawable rect) {
			accept(rect);
		}

		private void accept(net.minecraft.client.font.TextDrawable renderable) {
			Object p = renderable.getPipeline();
			Object t = renderable.textureView();
			if (run != null && p == pipeline && t == texture) {
				run.add(renderable);
				return;
			}
			finish();
			run = new Run(pose, renderable, scissor);
			pipeline = p;
			texture = t;
		}

		void finish() {
			if (run != null) {
				state.addPreparedTextElement(run);
				run = null;
			}
		}
	}
	//?} else if >=26.1 {
	/*/^* One text's letters that share a pipeline and a glyph texture. ^/
	public static final class Run implements net.minecraft.client.renderer.state.gui.GuiElementRenderState {

		private final net.minecraft.client.renderer.state.gui.GlyphRenderState head;
		private final org.joml.Matrix3x2fc pose;
		private net.minecraft.client.gui.font.TextRenderable[] items = new net.minecraft.client.gui.font.TextRenderable[24];
		private int count;
		private net.minecraft.client.gui.render.TextureSetup setup;

		Run(org.joml.Matrix3x2fc pose, net.minecraft.client.gui.font.TextRenderable first, net.minecraft.client.gui.navigation.ScreenRectangle scissor) {
			this.pose = pose;
			this.head = new net.minecraft.client.renderer.state.gui.GlyphRenderState(pose, first, scissor);
			add(first);
		}

		void add(net.minecraft.client.gui.font.TextRenderable renderable) {
			if (count == items.length) {
				items = java.util.Arrays.copyOf(items, count * 2);
			}
			items[count++] = renderable;
		}

		@Override
		public void buildVertices(com.mojang.blaze3d.vertex.VertexConsumer consumer) {
			// the same call vanilla makes for each letter, with one matrix for all of them
			org.joml.Matrix4f matrix = new org.joml.Matrix4f().mul(pose);
			for (int i = 0; i < count; i++) {
				items[i].render(matrix, consumer, 15728880, true);
			}
		}

		@Override
		public com.mojang.blaze3d.pipeline.RenderPipeline pipeline() {
			return head.pipeline();
		}

		@Override
		public net.minecraft.client.gui.render.TextureSetup textureSetup() {
			net.minecraft.client.gui.render.TextureSetup known = setup;
			if (known == null) {
				known = setup = head.textureSetup();
			}
			return known;
		}

		@Override
		public net.minecraft.client.gui.navigation.ScreenRectangle scissorArea() {
			return head.scissorArea();
		}

		@Override
		public net.minecraft.client.gui.navigation.ScreenRectangle bounds() {
			return null;
		}
	}

	/^*
	 * Vanilla's {@code GuiRenderer#prepareText} with runs: each text's prepared letters go into the current layer as
	 * few states as possible, in their original order.
	 ^/
	public static void prepare(net.minecraft.client.renderer.state.gui.GuiRenderState state) {
		state.forEachText(text -> {
			org.joml.Matrix3x2fc pose = text.pose;
			net.minecraft.client.gui.navigation.ScreenRectangle scissor = text.scissor;
			Collector collector = new Collector(state, pose, scissor);
			text.ensurePrepared().visit(collector);
			collector.finish();
		});
	}

	private static final class Collector implements net.minecraft.client.gui.Font.GlyphVisitor {

		private final net.minecraft.client.renderer.state.gui.GuiRenderState state;
		private final org.joml.Matrix3x2fc pose;
		private final net.minecraft.client.gui.navigation.ScreenRectangle scissor;
		private Run run;
		private Object pipeline;
		private Object texture;

		Collector(net.minecraft.client.renderer.state.gui.GuiRenderState state, org.joml.Matrix3x2fc pose,
				net.minecraft.client.gui.navigation.ScreenRectangle scissor) {
			this.state = state;
			this.pose = pose;
			this.scissor = scissor;
		}

		// 26.1 has acceptGlyph / acceptEffect only, 26.2+ funnels both into acceptRenderable: handle all three the same way
		@Override
		public void acceptGlyph(net.minecraft.client.gui.font.TextRenderable.Styled glyph) {
			acceptRenderable(glyph);
		}

		@Override
		public void acceptEffect(net.minecraft.client.gui.font.TextRenderable effect) {
			acceptRenderable(effect);
		}

		public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable renderable) {
			Object p = renderable.guiPipeline();
			Object t = renderable.textureView();
			if (run != null && p == pipeline && t == texture) {
				run.add(renderable);
				return;
			}
			finish();
			run = new Run(pose, renderable, scissor);
			pipeline = p;
			texture = t;
		}

		void finish() {
			if (run != null) {
				state.addGlyphToCurrentLayer(run);
				run = null;
			}
		}
	}
	*///?}
}

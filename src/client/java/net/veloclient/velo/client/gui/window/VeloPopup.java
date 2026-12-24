package net.veloclient.velo.client.gui.window;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloAnim;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;

/**
 * A small dialog over the window it was opened from: the window stays where it is (lightly dimmed) and the dialog
 * grows in above it, and shrinks away again on close. Add widgets in {@link #layoutPopup()} relative to
 * {@link #contentX()}/{@link #contentY()}/{@link #contentWidth()}/{@link #contentBottom()}, draw extra things in
 * {@link #renderPopup}, leave with {@link #close()}. A subclass that overrides mouse input calls super for the rest.
 */
public abstract class VeloPopup extends VeloWindow {

	private static final float IN_NANOS = 220_000_000f;
	private static final float OUT_NANOS = 150_000_000f;
	private static final int CLOSE = 20;

	protected final Screen parent;
	private long openedNanos;
	private long closedNanos;
	private boolean done;

	protected VeloPopup(Screen parent, Text title, int width, int height) {
		super(title, width, height);
		this.parent = parent;
		returnTo(parent);
	}

	/** (Re)adds the dialog's widgets; the children are cleared before. */
	protected abstract void layoutPopup();

	/** The dialog's own drawing: over its panel, under its widgets. */
	protected void renderPopup(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected final void layoutContent() {
		this.clearChildren();
		layoutPopup();
	}

	@Override
	protected void init() {
		super.init();
		if (parent != null && (parent.width != this.width || parent.height != this.height)) {
			// the game window was resized underneath the dialog
			int w = MinecraftClient.getInstance().getWindow().getScaledWidth();
			int h = MinecraftClient.getInstance().getWindow().getScaledHeight();
			//? if <1.21.11 {
			/*parent.resize(MinecraftClient.getInstance(), w, h);
			*///?} else {
			parent.resize(w, h);
			//?}
		}
	}

	// the screen behind draws the background itself (see render)
	//? if >=1.21.5 && <26.1 {
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}
	//?} else if >=26.1 {
	/*@Override
	public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
	}
	*///?} else {
	/*@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}
	*///?}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		long now = System.nanoTime();
		if (openedNanos == 0) {
			openedNanos = now;
		}
		float t = closedNanos == 0 ? Math.min(1f, (now - openedNanos) / IN_NANOS)
				: 1f - Math.min(1f, (now - closedNanos) / OUT_NANOS);
		if (closedNanos != 0 && t <= 0f && !done) {
			done = true;
			drawParent(context, delta);   // this frame shows the window too, not the bare world
			markHandoff();
			this.client.setScreen(parent);
			return;
		}
		drawParent(context, delta);
		float eased = 1f - (1f - t) * (1f - t) * (1f - t);
		markHandoff();

		net.veloclient.velo.client.gui.glass.SharpFrame.newLayer(context);
		context.fill(0, 0, this.width, this.height, Math.round(0x66 * eased) << 24);
		float scale = 0.94f + 0.06f * eased;
		context.getMatrices().pushMatrix();
		float cx = windowX + windowWidth / 2f;
		float cy = windowY + windowHeight / 2f;
		context.getMatrices().translate(cx, cy + (1f - eased) * 8f);
		context.getMatrices().scale(scale, scale);
		context.getMatrices().translate(-cx, -cy);
		if (eased > 0.05f) {
			int radius = VeloStyle.classic() ? 12 : 14;
			VeloDraw.shadow(context, windowX, windowY, windowWidth, windowHeight, radius, 3, 3, Math.round(0x70 * eased) << 24);
			int ground = VeloStyle.classic() ? VeloStyle.classicGround() : 0xFF17171B;
			VeloDraw.fillRounded(context, windowX, windowY, windowWidth, windowHeight, radius, VeloUi.withAlpha(ground, Math.round(0xFF * eased)));
			VeloDraw.strokeRounded(context, windowX, windowY, windowWidth, windowHeight, radius, VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x24 * eased)));
		}
		if (eased > 0.4f) {
			MenuKit.text(context, this.textRenderer, MenuKit.title13(this.title.getString()), windowX + PADDING, windowY + 13,
					VeloUi.withAlpha(0xFFFFFFFF, Math.round(255 * eased)));
			boolean hover = overClose(mouseX, mouseY);
			VeloDraw.fillRounded(context, closeX(), closeY(), CLOSE, CLOSE, 6,
					hover ? 0xD0E5484D : VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x14 * eased)));
			VeloDraw.cross(context, closeX() + CLOSE / 2f, closeY() + CLOSE / 2f, 7f, 1.5f, VeloUi.withAlpha(0xFFFFFFFF, Math.round(255 * eased)));
			renderPopup(context, mouseX, mouseY, delta);
			for (var child : this.children()) {
				//? if >=26.1 {
				/*if (child instanceof net.minecraft.client.gui.components.Renderable drawable) {
					drawable.extractRenderState(context, mouseX, mouseY, delta);
				}
				*///?} else {
				if (child instanceof net.minecraft.client.gui.Drawable drawable) {
					drawable.render(context, mouseX, mouseY, delta);
				}
				//?}
			}
			renderPopupOver(context, mouseX, mouseY, delta);
		}
		context.getMatrices().popMatrix();
		net.veloclient.velo.client.gui.widget.VeloContextMenu.render(this, context, mouseX, mouseY);
	}

	/** Drawn over the widgets. */
	protected void renderPopupOver(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	private void drawParent(DrawContext context, float delta) {
		if (parent == null) {
			return;
		}
		boolean rescale = DenseGui.appliesTo(this) && !(parent instanceof VeloWindow);
		if (rescale) {
			context.getMatrices().pushMatrix();
			context.getMatrices().scale(DenseGui.factor(), DenseGui.factor());
		}
		if (parent instanceof VeloWindow window) {
			window.drawBackgroundBehind(context, delta);
		} else if (parent instanceof net.veloclient.velo.client.gui.drawer.VeloDrawerScreen drawer) {
			drawer.drawBackgroundBehind(context, delta);
		}
		//? if >=26.1 {
		/*parent.extractRenderState(context, -10_000, -10_000, delta);
		*///?} else {
		parent.render(context, -10_000, -10_000, delta);
		//?}
		if (rescale) {
			context.getMatrices().popMatrix();
		}
	}

	private int closeX() {
		return windowX + windowWidth - CLOSE - 10;
	}

	private int closeY() {
		return windowY + 8;
	}

	private boolean overClose(double x, double y) {
		return x >= closeX() && x < closeX() + CLOSE && y >= closeY() && y < closeY() + CLOSE;
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (closedNanos != 0) {
			return true;
		}
		if (net.veloclient.velo.client.gui.widget.VeloContextMenu.click(this, click.x(), click.y())) {
			return true;
		}
		boolean outside = click.x() < windowX || click.x() >= windowX + windowWidth || click.y() < windowY || click.y() >= windowY + windowHeight;
		if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT && (overClose(click.x(), click.y()) || outside)) {
			this.close();
			return true;
		}
		for (var child : this.children()) {
			//? if <1.21.5 {
			/*if (child.mouseClicked(click.x(), click.y(), click.button())) {
			*///?} else {
			if (child.mouseClicked(click, doubled)) {
			//?}
				this.setFocused(child);
				if (click.button() == net.veloclient.velo.client.util.Keys.MOUSE_LEFT) {
					this.setDragging(true);
				}
				return true;
			}
		}
		this.setFocused(null);
		return true;
	}

	@Override
	protected void requestClose() {
		if (closedNanos == 0) {
			closedNanos = System.nanoTime();
		}
	}
}

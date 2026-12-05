package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.RemoteTextureLoader;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.network.CloakLibraryClient;

/**
 * One cloak in the Locker's Community tab: the server's front still (never the full GIF in a grid), its name, who made
 * it and how many wear it. Animated ones carry the sparkle; without Velo+ they're locked. Click wears it, right-click
 * reports it.
 */
public final class VeloCommunityCloakTile extends ClickableWidget {

	private final CloakLibraryClient.Community cloak;
	private final boolean worn;
	private final boolean locked;
	private final Runnable onClick;
	private volatile Identifier still;
	private float hover;
	private long lastNanos;

	public VeloCommunityCloakTile(int width, int height, CloakLibraryClient.Community cloak, boolean worn, boolean locked, Runnable onClick) {
		super(0, 0, width, height, Text.literal(cloak.name()));
		this.cloak = cloak;
		this.worn = worn;
		this.locked = locked;
		this.onClick = onClick;
		RemoteTextureLoader.load(CloakLibraryClient.thumbUrl(cloak.hash()), id -> this.still = id);
	}

	@Override
	public void onClick(net.minecraft.client.gui.Click click, boolean doubled) {
		onClick.run();
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		long now = System.nanoTime();
		hover = VeloAnim.step(hover, isHovered() ? 1f : 0f, VeloStyle.frameDelta(lastNanos, now));
		lastNanos = now;
		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();
		int nameH = VeloCapeTile.NAME_H + 9;
		VeloDraw.fillRounded(context, x, y, w, h, 7, VeloStyle.glassOr(VeloAnim.lerpArgb(0xFF16161C, 0xFF1C1C23, hover), VeloAnim.lerpArgb(0x14FFFFFF, 0x24FFFFFF, hover)));
		int area = h - nameH - 4;
		VeloDraw.fillRounded(context, x + 3, y + 3, w - 6, area, 5, VeloStyle.glassOr(VeloAnim.lerpArgb(0xFF1C1C23, 0xFF22222A, hover), VeloAnim.lerpArgb(0x22000000, 0x14000000, hover)));
		VeloDraw.strokeRounded(context, x, y, w, h, 7, worn ? 0xFF3DDC97 : VeloAnim.lerpArgb(0x14FFFFFF, 0x40FFFFFF, hover));
		// the front still is 100x160 (10:16): as tall as the well allows, centred
		int ph = area - 10;
		int pw = ph * 10 / 16;
		if (pw > w - 16) {
			pw = w - 16;
			ph = pw * 16 / 10;
		}
		int px = x + (w - pw) / 2;
		int py = y + 3 + (area - ph) / 2;
		if (still != null) {
			context.drawTexture(RenderPipelines.GUI_TEXTURED, still, px, py, 0f, 0f, pw, ph, pw, ph, pw, ph);
		} else {
			float pulse = 0.5f + 0.5f * (float) Math.sin(System.nanoTime() / 2.5e8);
			VeloDraw.fillRounded(context, px, py, pw, ph, 4, VeloUi.withAlpha(0xFFFFFFFF, Math.round(0x0A + 0x10 * pulse)));
		}
		TextRenderer font = MinecraftClient.getInstance().textRenderer;
		VeloCapeTile.drawBadges(context, font, x, y, w, area, null, 0, cloak.animated(), locked);
		int right = x + w - 7;
		int textY = y + h - nameH + 3;
		if (worn) {
			int cx = right - 6;
			int cy = textY + 4;
			for (int i = 0; i < 3; i++) {
				context.fill(cx + i, cy + i - 1, cx + i + 1, cy + i + 1, 0xFF3DDC97);
			}
			for (int i = 0; i < 5; i++) {
				context.fill(cx + 2 + i, cy + 1 - i, cx + 3 + i, cy + 3 - i, 0xFF3DDC97);
			}
			right -= 12;
		}
		MenuKit.text(context, font, MenuKit.fit(font, MenuKit.uiBold(cloak.name()), right - (x + 7)), x + 7, textY, 0xFFF4F4F6);
		String by = (cloak.uploader() == null || cloak.uploader().isEmpty() ? "" : "by " + cloak.uploader() + "  ·  ") + cloak.worn() + " worn";
		MenuKit.text(context, font, MenuKit.fit(font, MenuKit.small(by.toUpperCase(java.util.Locale.ROOT)), w - 14), x + 7, textY + 11, MenuKit.TEXT_3);
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}

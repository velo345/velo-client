package net.veloclient.velo.client.gui.store;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.title.MenuKit;

/** The pixel art Discord banner over the cloaks: the whole width of the column, a click explains the free cloak. */
public final class DiscordBanner extends ClickableWidget {

	static final Identifier LOGO = Identifier.of("velo-client", "textures/gui/discord.png");
	private static final Identifier ART = Identifier.of("velo-client", "textures/gui/discord_banner.png");
	private static final int ART_W = 320;
	private static final int ART_H = 64;

	private final Runnable open;

	public DiscordBanner(int x, int y, int width, int height, Runnable open) {
		super(x, y, width, height, Text.literal("Free Velo Neon cloak - how to get it"));
		this.open = open;
	}

	@Override
	public void onClick(net.minecraft.client.gui.Click click, boolean doubled) {
		open.run();
	}

	static void logo(DrawContext context, int x, int y, int size) {
		context.drawTexture(RenderPipelines.GUI_TEXTURED, LOGO, x, y, 0f, 0f, size, size, 128, 128, 128, 128, 0xFFFFFFFF);
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		int x = getX();
		int y = getY();
		int w = getWidth();
		int h = getHeight();
		// the art keeps its height and is cut from the left: the hero on the right always shows
		int artW = Math.max(w, ART_W * h / ART_H);
		int artH = artW * ART_H / ART_W;
		context.enableScissor(x, y, x + w, y + h);
		context.drawTexture(RenderPipelines.GUI_TEXTURED, ART, x + w - artW, y + (h - artH) / 2, 0f, 0f, artW, artH, artW, artH, artW, artH, 0xFFFFFFFF);
		if (isHovered()) {
			context.fill(x, y, x + w, y + h, 0x18FFFFFF);
		}
		context.disableScissor();
		TextRenderer font = MinecraftClient.getInstance().textRenderer;
		logo(context, x + 10, y + 9, 14);
		MenuKit.text(context, font, MenuKit.uiBold("Free cloak"), x + 10, y + h - 30, 0xFFFFFFFF);
		MenuKit.text(context, font, MenuKit.ui(isHovered() ? "Show me how  ›" : "Join our Discord  ›"), x + 10, y + h - 18, 0xFFE3E6FF);
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}

package net.veloclient.velo.client.gui.widget;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.screen.narration.NarrationPart;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

/**
 * One schematic file in {@link net.veloclient.velo.client.gui.SchematicsScreen}'s grid: a picture of the build drawn
 * from its blocks, its name, size and block count. Clicking selects it for the large preview.
 */
public final class VeloSchematicTile extends ClickableWidget {

	/** Room under the picture for the two text lines. */
	public static final int TEXT_HEIGHT = 27;

	private final SchematicPreviews.Entry entry;
	private final String name;
	private final boolean selected;
	private final Runnable onSelect;

	public VeloSchematicTile(int width, int height, SchematicPreviews.Entry entry, String name, boolean selected, Runnable onSelect) {
		super(0, 0, width, height, Text.literal(name));
		this.entry = entry;
		this.name = name;
		this.selected = selected;
		this.onSelect = onSelect;
	}

	@Override
	public void onClick(net.minecraft.client.gui.Click click, boolean doubled) {
		onSelect.run();
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		int x = getX();
		int y = getY();
		int w = getWidth();
		int pictureHeight = getHeight() - TEXT_HEIGHT;
		VeloDraw.fillRounded(context, x, y, w, getHeight(), 6, isHovered() || selected ? VeloStyle.cardHover() : VeloStyle.card());
		VeloDraw.fillRounded(context, x + 3, y + 3, w - 6, pictureHeight - 3, 4, VeloStyle.sunken());
		VeloDraw.strokeRounded(context, x, y, w, getHeight(), 6,
				selected ? VeloStyle.accent() : isHovered() ? VeloStyle.borderStrong() : VeloStyle.border());

		TextRenderer font = MinecraftClient.getInstance().textRenderer;
		if (!SchematicPreviews.draw(context, entry, x + 5, y + 5, w - 10, pictureHeight - 7)) {
			String text = entry.failed() ? "No preview" : "Loading...";
			context.drawTextWithShadow(font, text, x + (w - MinecraftClient.getInstance().textRenderer.getWidth(text)) / 2, y + pictureHeight / 2 - 4, VeloStyle.textFaint());
		}
		context.drawTextWithShadow(font, VeloUi.trim(name, w - 10), x + 5, y + pictureHeight + 4, VeloStyle.text());
		SchematicPreviews.Info info = entry.info();
		if (info != null) {
			String line = String.format(java.util.Locale.ROOT, "%,d blocks", info.blocks());
			String size = info.width() + "x" + info.height() + "x" + info.depth();
			if (MinecraftClient.getInstance().textRenderer.getWidth(line + "  " + size) <= w - 10) {
				line = size + "  " + line;
			}
			context.drawTextWithShadow(font, VeloUi.trim(line, w - 10), x + 5, y + pictureHeight + 15, VeloStyle.textMuted());
		}
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		builder.put(NarrationPart.TITLE, getMessage());
	}
}

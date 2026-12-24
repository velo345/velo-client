package net.veloclient.velo.client.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloButton;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloPopup;

import java.util.List;

/** A small "Are you sure?" popup over the page that asked - used before buying and deleting things. */
public final class VeloConfirmScreen extends VeloPopup {

	/** Above and under the message: header, gap to the buttons, buttons, bottom padding. */
	private static final int CHROME = 30 + 16 + 14 + 20 + 16;

	private final String message;
	private final String confirmLabel;
	private final Runnable onConfirm;
	private final String cancelLabel;
	private List<String> lines = List.of();

	public VeloConfirmScreen(Screen parent, String title, String message, String confirmLabel, Runnable onConfirm) {
		this(parent, title, message, "Cancel", confirmLabel, onConfirm, 280, 0);
	}

	/** A bigger notice: its own size and a different label on the dismiss button ("Got it"). */
	public VeloConfirmScreen(Screen parent, String title, String message, String cancelLabel, String confirmLabel, Runnable onConfirm, int width, int height) {
		super(parent, Text.literal(title), widthFor(title, width), Math.max(height, heightFor(message, widthFor(title, width))));
		this.message = message;
		this.cancelLabel = cancelLabel;
		this.confirmLabel = confirmLabel;
		this.onConfirm = onConfirm;
	}

	/** Wide enough for the whole title beside the close button: names are never cut. */
	private static int widthFor(String title, int width) {
		return Math.max(width, MinecraftClient.getInstance().textRenderer.getWidth(MenuKit.title13(title)) + 16 + 46);
	}

	private static int heightFor(String message, int width) {
		return CHROME + VeloUi.wrap(message, width - 32).size() * 11;
	}

	@Override
	protected void layoutPopup() {
		lines = VeloUi.wrap(message, contentWidth());
		int buttonWidth = (contentWidth() - 8) / 2;
		int y = contentBottom() - 20;
		addDrawableChild(new VeloButton(contentX(), y, buttonWidth, 20, Text.literal(cancelLabel), b -> requestClose()));
		addDrawableChild(new VeloButton(contentX() + buttonWidth + 8, y, buttonWidth, 20, Text.literal(confirmLabel), b -> {
			onConfirm.run();
			requestClose();
		}).primary());
	}

	@Override
	protected void renderPopup(DrawContext context, int mouseX, int mouseY, float delta) {
		int y = contentY();
		for (String line : lines) {
			context.drawTextWithShadow(this.textRenderer, line, contentX(), y, VeloStyle.text());
			y += 11;
		}
	}
}

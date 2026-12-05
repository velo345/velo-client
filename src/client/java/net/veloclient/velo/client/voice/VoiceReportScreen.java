package net.veloclient.velo.client.voice;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Report a party member from voice: what it is, an optional note and - ticked by default, untick to leave it out -
 * the last 60 seconds of party voice the Velo relay holds in memory, so staff can hear what happened. Also offers to
 * mute them right away.
 */
public final class VoiceReportScreen extends VeloWindow {

	private static final String[][] CATEGORIES = {
			{"harassment", "Harassment"}, {"inappropriate", "Inappropriate"}, {"spam", "Spam / noise"}, {"scam", "Scam"}, {"other", "Other"}};

	private final String uuid;
	private final String name;
	private String category = "harassment";
	private boolean attach = true;
	private boolean muteToo = true;
	private TextFieldWidget reason;
	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private String status = "";
	private boolean sending;
	private boolean sent;

	public VoiceReportScreen(Screen parent, String uuid, String name) {
		super(Text.literal("Report from voice"), 360, 280);
		returnTo(parent);
		this.uuid = uuid;
		this.name = name;
	}

	@Override
	protected void layoutContent() {
		String keep = reason == null ? "" : reason.getText();
		this.clearChildren();
		if (sent) {
			return;
		}
		reason = new TextFieldWidget(this.textRenderer, contentX(), contentY() + 74, contentWidth(), 18, Text.literal("Note"));
		reason.setPlaceholder(VeloUi.placeholder("What happened? (optional)"));
		reason.setMaxLength(500);
		reason.setText(keep);
		addDrawableChild(reason);
	}

	private void check(DrawContext context, int x, int y, int width, boolean on, String label, Runnable flip) {
		VeloDraw.fillRounded(context, x, y, 12, 12, 3, on ? ThemeManager.active().accentStart() : 0xFF3A3A40);
		if (on) {
			context.drawTextWithShadow(this.textRenderer, "v", x + 3, y + 2, ThemeManager.active().onAccent());
		}
		hits.add(new VeloUi.Hit(x, y - 2, width, 16, flip));
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(label, width - 18), x + 18, y + 2, ThemeManager.active().text());
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		int x = contentX();
		int y = contentY();
		int width = contentWidth();
		if (sent) {
			context.drawTextWithShadow(this.textRenderer, "Thanks - the Velo Client team will look at it.", x, y + 10, ThemeManager.active().text());
			if (muteToo) {
				context.drawTextWithShadow(this.textRenderer, "You won't hear " + name + " any more (Voice Chat > Players).", x, y + 24, VeloUi.muted());
			}
			hits.add(VeloUi.pill(context, x + width - 70, contentBottom() - 20, 70, 20, "Done", 1, mouseX, mouseY, this::requestClose));
			return;
		}
		context.drawTextWithShadow(this.textRenderer, "Reporting " + name + " in party voice", x, y, ThemeManager.active().text());
		y += 14;
		context.drawTextWithShadow(this.textRenderer, "What is it?", x, y, VeloUi.muted());
		int cx = x;
		int cy = y + 11;
		for (String[] c : CATEGORIES) {
			int w = this.textRenderer.getWidth(c[1]) + 14;
			if (cx + w > x + width) {
				cx = x;
				cy += 20;
			}
			boolean on = c[0].equals(category);
			hits.add(VeloUi.pill(context, cx, cy, w, 16, c[1], on ? 1 : 0, mouseX, mouseY, () -> category = c[0]));
			cx += w + 4;
		}
		int boxY = reason.getY() + 26;
		check(context, x, boxY, width, attach, "Attach the last 60 seconds of party voice", () -> attach = !attach);
		check(context, x, boxY + 18, width, muteToo, "Also mute " + name + " for me", () -> muteToo = !muteToo);
		int noteY = boxY + 40;
		for (String line : VeloUi.wrap("Staff listen to the attached minute to decide; it's deleted once the report is handled (at the latest after 30"
				+ " days). Nothing is recorded unless someone reports.", width)) {
			context.drawTextWithShadow(this.textRenderer, line, x, noteY, VeloUi.muted());
			noteY += 10;
		}
		if (!status.isEmpty()) {
			context.drawTextWithShadow(this.textRenderer, VeloUi.trim(status, width - 90), x, contentBottom() - 14, 0xFFFF8A8A);
		}
		hits.add(VeloUi.pill(context, x + width - 80, contentBottom() - 20, 80, 20, sending ? "Sending..." : "Send report", 3, mouseX, mouseY, this::send));
	}

	private void send() {
		if (sending) {
			return;
		}
		sending = true;
		VoiceModeration.report(uuid, category, reason.getText(), attach).thenAccept(reply -> MinecraftClient.getInstance().execute(() -> {
			sending = false;
			if (reply.ok()) {
				sent = true;
				if (muteToo) {
					VoiceConfig c = VoiceConfig.get();
					c.localMuted.put(uuid, true);
					c.save();
					VoiceModeration.setServerMute(uuid, true);
				}
				this.clearChildren();
			} else {
				status = reply.error();
			}
		}));
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		for (VeloUi.Hit hit : List.copyOf(hits)) {
			if (hit.contains(click.x(), click.y())) {
				hit.action().run();
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}
}

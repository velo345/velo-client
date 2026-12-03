package net.veloclient.velo.client.gui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloStyle;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.report.ReportQuestions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The Velo team's questions about one of the player's bug reports, as a small conversation, and a box to answer.
 * Opened from the "The Velo team has a question" toast. The answer lands on the report and its tracker issue.
 */
public final class ReportQuestionsScreen extends VeloWindow {

	private final List<VeloUi.Hit> hits = new ArrayList<>();
	private String currentId;
	private ClickableWidget answerBox;
	private Supplier<String> answerText = () -> "";
	private boolean sending;
	private String status = "";
	private static String draft = "";

	public ReportQuestionsScreen(Screen parent, String reportId) {
		super(Text.literal("Question about your report"), 440, 320);
		this.currentId = reportId;
		returnTo(parent);
		pick();
		ReportQuestions.refresh(() -> {
			pick();
			layoutContent();
		});
	}

	private void pick() {
		List<ReportQuestions.Question> all = ReportQuestions.last();
		if (all.isEmpty()) {
			return;
		}
		if (currentId == null || all.stream().noneMatch(q -> q.id().equals(currentId))) {
			currentId = all.stream().filter(ReportQuestions.Question::unread).findFirst().orElse(all.get(0)).id();
		}
		ReportQuestions.Question q = current();
		if (q != null && q.unread()) {
			ReportQuestions.markRead(q.id());
		}
	}

	private ReportQuestions.Question current() {
		for (ReportQuestions.Question q : ReportQuestions.last()) {
			if (q.id().equals(currentId)) {
				return q;
			}
		}
		return null;
	}

	private int boxTop() {
		return contentBottom() - 24 - 16 - 50;
	}

	@Override
	protected void layoutContent() {
		String previous = answerBox != null ? answerText.get() : draft;
		this.clearChildren();
		answerBox = null;
		if (current() == null) {
			return;
		}
		int x = contentX();
		int w = contentWidth();
		int boxY = boxTop();
		int boxH = 46;
		//? if <26.1 {
		//? if <1.21.5 {
		/*net.minecraft.client.gui.widget.EditBoxWidget box = new net.minecraft.client.gui.widget.EditBoxWidget(this.textRenderer, x + 2, boxY + 2, w - 4, boxH - 4, Text.literal("Your answer"), Text.empty());
		*///?} else {
		net.minecraft.client.gui.widget.EditBoxWidget box = net.minecraft.client.gui.widget.EditBoxWidget.builder().x(x + 2).y(boxY + 2)
				.hasBackground(false).build(this.textRenderer, w - 4, boxH - 4, Text.literal("Your answer"));
		//?}
		box.setMaxLength(4000);
		//?} else {
		/*net.minecraft.client.gui.components.MultiLineEditBox box = net.minecraft.client.gui.components.MultiLineEditBox.builder().setX(x + 2).setY(boxY + 2)
				.setShowBackground(false).build(this.textRenderer, w - 4, boxH - 4, Text.literal("Your answer"));
		box.setCharacterLimit(4000);
		*///?}
		box.setText(previous);
		answerText = () -> box.getText();
		answerBox = box;
		addDrawableChild(box);
	}

	@Override
	protected void renderContentLayer(DrawContext context, int mouseX, int mouseY, float delta) {
		hits.clear();
		int x = contentX();
		int y = contentY();
		int w = contentWidth();
		ReportQuestions.Question q = current();
		if (q == null) {
			context.drawCenteredTextWithShadow(this.textRenderer, "No questions about your reports right now.", x + w / 2, y + 60, VeloStyle.textMuted());
			context.drawCenteredTextWithShadow(this.textRenderer, "When the team needs more details, they show up here.", x + w / 2, y + 74, VeloStyle.textFaint());
			hits.add(VeloUi.pill(context, x + w / 2 - 50, contentBottom() - 18, 100, 18, "Close", 1, mouseX, mouseY, this::requestClose));
			return;
		}
		// header: which report, and switching between several
		List<ReportQuestions.Question> all = ReportQuestions.last();
		int index = all.indexOf(q);
		int navW = all.size() > 1 ? 74 : 0;
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim("Your report: " + q.title(), w - navW - 6), x, y + 4, VeloStyle.text());
		if (all.size() > 1) {
			hits.add(VeloUi.pill(context, x + w - navW, y, 20, 16, "<", 0, mouseX, mouseY, () -> switchTo(all.get((index - 1 + all.size()) % all.size()).id())));
			context.drawCenteredTextWithShadow(this.textRenderer, (index + 1) + "/" + all.size(), x + w - navW / 2, y + 4, VeloStyle.textMuted());
			hits.add(VeloUi.pill(context, x + w - 20, y, 20, 16, ">", 0, mouseX, mouseY, () -> switchTo(all.get((index + 1) % all.size()).id())));
		}

		// the conversation, newest at the bottom, as far up as there's room
		int top = y + 22;
		int bottom = boxTop() - 8;
		int bubbleMax = (int) (w * 0.78f);
		int cursor = bottom;
		context.enableScissor(x, top, x + w, bottom);
		for (int i = q.thread().size() - 1; i >= 0 && cursor > top; i--) {
			ReportQuestions.Message m = q.thread().get(i);
			List<String> lines = VeloUi.wrap(m.text(), bubbleMax - 16);
			int textW = 0;
			for (String line : lines) {
				textW = Math.max(textW, this.textRenderer.getWidth(line));
			}
			String who = m.team() ? (m.name().isBlank() ? "Velo team" : m.name() + " · Velo team") : "You";
			int bw = Math.max(textW, this.textRenderer.getWidth(who)) + 16;
			int bh = lines.size() * 10 + 22;
			cursor -= bh;
			int bx = m.team() ? x : x + w - bw;
			int fill = m.team() ? 0x5A2A2A31 : (net.veloclient.velo.client.gui.title.MenuKit.accent() & 0x00FFFFFF) | 0x66000000;
			VeloDraw.fillRounded(context, bx, cursor, bw, bh, 8, fill);
			VeloDraw.strokeRounded(context, bx, cursor, bw, bh, 8, VeloStyle.border());
			context.drawTextWithShadow(this.textRenderer, who, bx + 8, cursor + 6, VeloStyle.textMuted());
			int ly = cursor + 18;
			for (String line : lines) {
				context.drawTextWithShadow(this.textRenderer, line, bx + 8, ly, VeloStyle.text());
				ly += 10;
			}
			cursor -= 6;
		}
		context.disableScissor();

		if (answerBox != null) {
			boolean hovered = answerBox.isMouseOver(mouseX, mouseY);
			VeloStyle.drawInputField(context, answerBox.getX() - 2, answerBox.getY() - 2, answerBox.getWidth() + 4, answerBox.getHeight() + 4,
					answerBox.isFocused(), hovered);
			if (answerText.get().isEmpty() && !answerBox.isFocused()) {
				context.drawTextWithShadow(this.textRenderer, "Your answer - every detail helps us fix it", answerBox.getX() + 5, answerBox.getY() + 5,
						VeloStyle.textFaint());
			}
		}
		int rowY = contentBottom() - 38;
		String line = status.isEmpty() ? "Your answer goes straight to the team working on it." : status;
		context.drawTextWithShadow(this.textRenderer, VeloUi.trim(line, w), x, rowY, status.startsWith("Couldn't") || status.startsWith("Too")
				|| status.startsWith("Sign") ? 0xFFFF8A8D : VeloStyle.textMuted());
		int buttonY = contentBottom() - 18;
		hits.add(VeloUi.pill(context, x, buttonY, 90, 18, "Close", 0, mouseX, mouseY, this::requestClose));
		hits.add(VeloUi.pill(context, x + w - 120, buttonY, 120, 18, sending ? "Sending..." : "Send answer", 1, mouseX, mouseY, this::send));
	}

	private void switchTo(String id) {
		draft = "";
		if (answerBox != null) {
			answerText = () -> "";
			answerBox = null;
		}
		currentId = id;
		status = "";
		pick();
		layoutContent();
	}

	private void send() {
		ReportQuestions.Question q = current();
		if (sending || q == null) {
			return;
		}
		String text = answerText.get().trim();
		if (text.isEmpty()) {
			status = "Couldn't send: write an answer first.";
			return;
		}
		sending = true;
		status = "Sending...";
		ReportQuestions.reply(q.id(), text, error -> {
			sending = false;
			if (error == null) {
				status = "Sent - thanks! The team sees it right away.";
				draft = "";
				answerText = () -> "";
				answerBox = null;
				layoutContent();
			} else {
				status = "Couldn't send it: " + error;
			}
		});
	}

	@Override
	protected void requestClose() {
		draft = answerBox != null ? answerText.get() : "";
		super.requestClose();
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

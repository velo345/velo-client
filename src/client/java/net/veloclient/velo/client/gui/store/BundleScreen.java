package net.veloclient.velo.client.gui.store;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.StoreCard;
import net.veloclient.velo.client.gui.widget.VeloButton;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.window.VeloWindow;
import net.veloclient.velo.client.network.StoreClient;

import java.util.List;
import java.util.Locale;

/**
 * One bundle, as in the launcher: its name and what it is on the left with the price (struck-through total of the
 * items one by one, and what you save) and Buy; every item in it as a Store card on the right (click for its page).
 * Owning part of a bundle lowers its price - the server works out "the rest".
 */
public final class BundleScreen extends net.veloclient.velo.client.gui.window.VeloPopup {

	private static final int GAP = 10;
	private static final int CARD_W = 140;
	private static final int INFO_W = 210;

	private final StoreClient.Bundle bundle;
	private String status = "";
	private boolean statusError;
	private boolean busy;

	public BundleScreen(Screen parent, StoreClient.Bundle bundle) {
		// the popup is as big as what is in it: up to three cards per row beside the info column
		super(parent, Text.literal(bundle.name()), 16 * 2 + INFO_W + 20 + columns(bundle) * (CARD_W + GAP) - GAP,
				30 + 16 * 2 + Math.max(176, rows(bundle) * (cardHeight(CARD_W) + GAP) - GAP));
		this.bundle = bundle;
	}

	private static int columns(StoreClient.Bundle bundle) {
		return Math.max(1, Math.min(3, bundle.items().size()));
	}

	private static int rows(StoreClient.Bundle bundle) {
		return Math.max(1, Math.min(2, (bundle.items().size() + 2) / 3));
	}

	private static int cardHeight(int cardW) {
		return cardW * 3 / 4 + StoreCard.INFO_H;
	}

	private int infoWidth() {
		return Math.min(INFO_W, contentWidth() * 2 / 5);
	}

	@Override
	protected void layoutPopup() {
		this.clearChildren();
		int cx = contentX();
		int y = contentY();
		int infoW = infoWidth();
		int owned = StoreItems.ownedCount(bundle);
		boolean all = owned == bundle.items().size();
		if (bundle.price() >= 0) {
			Text label = Text.literal(all ? "Owned" : owned > 0 ? "Buy the rest" : "Buy bundle");
			VeloButton buy = new VeloButton(cx, contentBottom() - 24, infoW, 24, label, b -> { if (all) buy(); else PurchaseConfirm.ask(this, bundle.name(), Math.max(0, StoreItems.yourPrice(bundle)), this::buy); });
			buy.active = !all && !busy;
			if (!all) {
				buy.primary();
			}
			addDrawableChild(buy);
		}
		// The items, as cards.
		int gx = cx + infoW + 20;
		int gw = cx + contentWidth() - gx;
		int columns = columns(bundle);
		int cardW = (gw - (columns - 1) * GAP) / columns;
		int cardH = Math.min((contentBottom() - y - (rows(bundle) - 1) * GAP) / rows(bundle), cardHeight(cardW));
		List<String> items = bundle.items();
		for (int i = 0; i < items.size(); i++) {
			ClickableWidget card = StoreItems.card(this, items.get(i), cardW, cardH);
			int row = i / columns;
			int cardY = y + row * (cardH + GAP);
			if (card == null || cardY + cardH > contentBottom()) {
				continue;
			}
			card.setX(gx + i % columns * (cardW + GAP));
			card.setY(cardY);
			addDrawableChild(card);
		}
	}

	private void buy() {
		if (busy) {
			return;
		}
		busy = true;
		status = "Buying...";
		statusError = false;
		layoutContent();
		StoreClient.buy("bundle:" + bundle.id(), () -> {
			busy = false;
			status = bundle.name() + " is in your Locker";
			StoreClient.refresh(true, this::layoutContent);
			layoutContent();
		}, error -> {
			busy = false;
			status = error;
			statusError = true;
			layoutContent();
		});
	}

	@Override
	protected void renderPopup(DrawContext context, int mouseX, int mouseY, float delta) {
		int x = contentX();
		int y = contentY();
		int w = infoWidth();
		Text tag = MenuKit.small("BUNDLE  ·  " + bundle.items().size() + " ITEMS");
		int tagW = this.textRenderer.getWidth(tag) + 10;
		VeloDraw.fillRounded(context, x, y, tagW, 11, 3, (MenuKit.accent() & 0xFFFFFF) | 0x40000000);
		MenuKit.text(context, this.textRenderer, tag, x + 5, y + 3, MenuKit.accentText());
		y += 20;
		List<Text> lines = MenuKit.wrap(this.textRenderer, bundle.description(), MenuKit::ui, w);
		for (int i = 0; i < Math.min((contentBottom() - y - 52) / 11, lines.size()); i++) {
			MenuKit.text(context, this.textRenderer, lines.get(i), x, y, MenuKit.TEXT_2);
			y += 11;
		}
		// Price: today's bundle price, the items' total struck through, and the saving.
		int separate = StoreItems.separatePrice(bundle);
		int py = contentBottom() - 24 - 22;
		int yours = StoreItems.yourPrice(bundle);
		boolean partly = bundle.price() >= 0 && yours != bundle.price();
		if (bundle.price() >= 0) {
			StoreCard.coin(context, x + 5f, py + 4.5f, 5f);
			Text price = MenuKit.displaySm(String.format(Locale.ROOT, "%,d", yours));
			MenuKit.text(context, this.textRenderer, price, x + 14, py, 0xFFFFD56A);
			int after = x + 14 + this.textRenderer.getWidth(price) + 8;
			if (partly) {
				// part of it is owned: the full bundle price struck through
				Text was = MenuKit.ui(String.format(Locale.ROOT, "%,d", bundle.price()));
				MenuKit.text(context, this.textRenderer, was, after, py + 1, MenuKit.TEXT_3);
				context.fill(after - 1, py + 4, after + this.textRenderer.getWidth(was) + 1, py + 5, MenuKit.TEXT_3);
			} else if (separate > bundle.price()) {
				Text was = MenuKit.ui(String.format(Locale.ROOT, "%,d", separate));
				MenuKit.text(context, this.textRenderer, was, after, py + 1, MenuKit.TEXT_3);
				context.fill(after - 1, py + 4, after + this.textRenderer.getWidth(was) + 1, py + 5, MenuKit.TEXT_3);
				after += this.textRenderer.getWidth(was) + 8;
				Text save = MenuKit.small("SAVE " + Math.round(100.0 * (separate - bundle.price()) / separate) + "%");
				int sw = this.textRenderer.getWidth(save) + 10;
				VeloDraw.fillRounded(context, after, py, sw, 11, 3, 0x333DDC97);
				MenuKit.text(context, this.textRenderer, save, after + 5, py + 3, MenuKit.GREEN);
			}
		} else {
			MenuKit.text(context, this.textRenderer, MenuKit.ui(String.format(Locale.ROOT, "%,d coins for all of it, one by one", separate)), x, py, MenuKit.TEXT_2);
		}
		if (!status.isEmpty()) {
			MenuKit.text(context, this.textRenderer, MenuKit.fit(this.textRenderer, MenuKit.ui(status), w), x, py - 14,
					statusError ? MenuKit.RED_TEXT : MenuKit.GREEN);
		}
	}
}

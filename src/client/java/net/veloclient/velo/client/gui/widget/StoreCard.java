package net.veloclient.velo.client.gui.widget;

import net.minecraft.util.Identifier;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;

import java.util.Locale;

/**
 * The launcher's store card, in game: a dark card with the picture on top, a thin line in the item's
 * colour, then a small coloured kicker ("WINGS · AFTERLIFE"), the name and the price - or an "Owned"
 * chip. Wing, aura and cape cards share it so the grids read as one store.
 */
public final class StoreCard {

	/** Height of the text block under the picture. */
	public static final int INFO_H = 32;
	private static final int RADIUS = 7;

	private StoreCard() {
	}

	/** The card body: a flat dark tile, a shade lighter under the mouse; returns how far the picture lifts on hover. */
	public static int frame(DrawContext context, int x, int y, int w, int h, float hover, int accent) {
		VeloDraw.fillRounded(context, x, y, w, h, RADIUS, VeloStyle.classic() ? VeloAnim.lerpArgb(0xFF222327, 0xFF2D2E33, hover)
				: net.veloclient.velo.client.gui.title.TitleKit.floating ? VeloAnim.lerpArgb(0xC011131A, 0xE02A2C36, hover)
				: VeloAnim.lerpArgb(0x14FFFFFF, 0x26FFFFFF, hover));
		return Math.round(2 * hover);
	}

	/**
	 * The text block: name, then the price - or {@code state} ("Owned", "Equipped") in grey, as in the launcher.
	 */
	public static void info(DrawContext context, TextRenderer renderer, int x, int y, int w, int h, int lift, String kicker, int accent,
			String name, String state, int price) {
		int top = y + h - INFO_H + 4;
		// one smaller size for every card, so long names don't shrink on their own
		context.getMatrices().pushMatrix();
		context.getMatrices().translate((float) (x + 6), (float) top);
		context.getMatrices().scale(0.85f, 0.85f);
		MenuKit.fitted(context, renderer, MenuKit.uiBold(name), 0, 0, (int) ((w - 10) / 0.85f), MenuKit.TEXT);
		context.getMatrices().popMatrix();
		int rowY = top + 13;
		if (state != null) {
			MenuKit.text(context, renderer, MenuKit.ui(state), x + 8, rowY, 0xFF9C9DA3);
		} else {
			coin(context, x + 11.5f, rowY + 3.5f, 3.6f);
			MenuKit.text(context, renderer, MenuKit.uiBold(String.format(Locale.ROOT, "%,d", price)), x + 18, rowY, 0xFFF2C14E);
		}
	}

	private static final Identifier COIN = Identifier.of("velo-client", "textures/icon/velo_coin.png");

	/** The Velo Coin: the same art as the launcher's (the Velo logo on gold), drawn at its exact screen size. */
	/** What an item you don't own costs, as a small tag whose right end is at {@code right}: a coin and the number. Returns its width. */
	public static int priceTag(DrawContext context, net.minecraft.client.font.TextRenderer renderer, String itemId, int right, int y) {
		int price = net.veloclient.velo.client.gui.store.StoreItems.price(itemId);
		net.minecraft.text.Text text = net.veloclient.velo.client.gui.title.MenuKit.small(price > 0 ? String.format(java.util.Locale.ROOT, "%,d", price) : "Store");
		int lead = price > 0 ? 13 : 5;
		int w = lead + renderer.getWidth(text) + 5;
		VeloDraw.fillRounded(context, right - w, y, w, 12, 6, 0xCC141418);
		if (price > 0) {
			coin(context, right - w + 7f, y + 6f, 3.5f);
		}
		net.veloclient.velo.client.gui.title.MenuKit.text(context, renderer, text, right - w + lead, y + 3, 0xFFFFD56A);
		return w;
	}

	public static void coin(DrawContext context, float cx, float cy, float r) {
		int px = Math.max(6, Math.round(2 * r * net.veloclient.velo.client.util.ClientCompat.guiScale()));
		Identifier crisp = net.veloclient.velo.client.gui.drawer.CrispIcons.get(COIN, px);
		if (crisp == null) {
			VeloDraw.fillCircle(context, cx, cy, r, 0xFFC9861A);
			VeloDraw.fillCircle(context, cx, cy, r - 0.9f, 0xFFFFD56A);
			return;
		}
		int drawn = Math.min(px, 128);
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(cx - r, cy - r);
		context.getMatrices().scale(2 * r / drawn, 2 * r / drawn);
		context.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, crisp, 0, 0, 0f, 0f, drawn, drawn, drawn, drawn);
		context.getMatrices().popMatrix();
	}
}

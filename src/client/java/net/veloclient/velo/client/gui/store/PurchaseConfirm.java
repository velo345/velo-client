package net.veloclient.velo.client.gui.store;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.veloclient.velo.client.gui.VeloConfirmScreen;
import net.veloclient.velo.client.network.StoreClient;

/** "Buy X for N Velo Coins?" before every store purchase - no more buying something with one stray click. */
public final class PurchaseConfirm {

	private PurchaseConfirm() {
	}

	public static void ask(Screen parent, String name, int price, Runnable buy) {
		boolean gift = StoreClient.welcomeGift();
		String title = gift ? "Claim \"" + name + "\" for free?" : "Buy \"" + name + "\"?";
		MinecraftClient.getInstance().setScreen(new VeloConfirmScreen(parent, title, message(gift, price, StoreClient.balance()), gift ? "Claim" : "Buy", buy));
	}

	/** The question under the title; what is left is only said when the balance is known (it is -1 until then). */
	public static String message(boolean gift, int price, int balance) {
		if (gift) {
			return "This uses your one free welcome gift - you can only pick one item this way.";
		}
		String cost = String.format(java.util.Locale.ROOT, "This costs %,d Velo Coins.", price);
		return balance < 0 ? cost : cost + String.format(java.util.Locale.ROOT, " You have %,d - you'll have %,d left.", balance, Math.max(0, balance - price));
	}
}

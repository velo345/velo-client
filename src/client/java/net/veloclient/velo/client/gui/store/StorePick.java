package net.veloclient.velo.client.gui.store;

import net.minecraft.client.gui.screen.Screen;
import net.veloclient.velo.client.cosmetics.CapeManager;
import net.veloclient.velo.client.cosmetics.CapePhysicsPreset;
import net.veloclient.velo.client.cosmetics.aura.AuraManager;
import net.veloclient.velo.client.cosmetics.killfx.KillFxManager;
import net.veloclient.velo.client.cosmetics.wear.WearManager;
import net.veloclient.velo.client.cosmetics.wings.WingsManager;
import net.veloclient.velo.client.emotes.EmoteCatalog;
import net.veloclient.velo.client.emotes.Emotes;
import net.veloclient.velo.client.network.StoreClient;
import net.veloclient.velo.client.store.StoreAssets;
import net.veloclient.velo.client.store.StoreItem;
import net.veloclient.velo.client.store.StoreOwnership;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * The item picked on a Store page: you try it on in the world and its name and Buy stand under you.
 *
 * @param equip   puts it on once owned (null: that's done on the detail page)
 * @param unequip takes it off again (null together with {@code equip})
 * @param tryOn   shows it on you; returns false while its art is still downloading
 */
public record StorePick(String id, String name, String tagline, String itemId, int price, BooleanSupplier owned,
		BooleanSupplier equipped, Runnable equip, Runnable unequip, BooleanSupplier tryOn, Function<Screen, Screen> details) {

	static StorePick wings(WingsManager.WingType type) {
		return new StorePick("wings:" + type.id(), type.name(), "Wings, they move while you fly", type.itemId(),
				StoreClient.price(type.itemId(), type.price()), () -> WingsManager.owns(type.id()),
				() -> type.id().equals(WingsManager.equippedId()), () -> WingsManager.equip(type.id()), () -> WingsManager.equip(null),
				() -> {
					WingsManager.setPreview(type.id());
					return true;
				}, parent -> new WingDetailScreen(parent, type));
	}

	static StorePick aura(AuraManager.AuraType type) {
		return new StorePick("aura:" + type.id(), type.name(), "Aura around you", type.itemId(),
				StoreClient.price(type.itemId(), type.price()), () -> AuraManager.owns(type.id()),
				() -> type.id().equals(AuraManager.equippedId()), () -> AuraManager.equip(type.id()), () -> AuraManager.equip(null),
				() -> {
					AuraManager.setPreview(type.id());
					return true;
				}, parent -> new AuraDetailScreen(parent, type));
	}

	static StorePick wear(WearManager.WearType type) {
		return new StorePick("wear:" + type.id(), type.name(), WearManager.headwear(type.slot()) ? "Headwear" : "Bodywear", type.itemId(),
				StoreClient.price(type.itemId(), type.price()), () -> WearManager.owns(type.id()),
				() -> type.id().equals(WearManager.equipped(type.slot())), () -> WearManager.equip(type.slot(), type.id()),
				() -> WearManager.equip(type.slot(), null), () -> {
					WearManager.setPreview(type.slot(), type.id());
					return true;
				}, parent -> new WearDetailScreen(parent, type));
	}

	static StorePick emote(EmoteCatalog.EmoteType type) {
		return new StorePick("emote:" + type.id(), type.name(), "Emote", type.itemId(),
				StoreClient.price(type.itemId(), type.price()), () -> EmoteCatalog.owns(type.id()), () -> false, null, null,
				() -> {
					Emotes.setPreview(type.id());
					return true;
				}, parent -> new EmoteDetailScreen(parent, type));
	}

	static StorePick killFx(KillFxManager.KillFxType type) {
		return new StorePick("killfx:" + type.id(), type.name(), "Kill effect", type.itemId(),
				StoreClient.price(type.itemId(), type.price()), () -> KillFxManager.owns(type.id()),
				() -> type.id().equals(KillFxManager.equippedId()), () -> KillFxManager.equip(type.id()), () -> KillFxManager.equip(null),
				() -> true, parent -> new KillFxDetailScreen(parent, type));
	}

	static StorePick cloak(StoreItem item) {
		return new StorePick("cape:" + item.id(), item.name(), "Cloak, it moves with you", item.id(),
				StoreClient.price(item.id(), item.priceCoins()), () -> StoreOwnership.owns(item.id()), () -> false, null, null,
				() -> {
					if (!StoreAssets.readyToTry(item)) {
						return false;
					}
					try {
						CapeManager.setPreviewOverride(CapeManager.previewDefinitionFor(item.id(), item.name(),
								StoreAssets.openToTry(item), CapePhysicsPreset.defaults()));
					} catch (java.io.IOException | RuntimeException e) {
						net.veloclient.velo.VeloClient.LOGGER.warn("No Store preview for {}", item.id(), e);
					}
					return true;
				}, parent -> new StoreItemDetailScreen(parent, item));
	}
}

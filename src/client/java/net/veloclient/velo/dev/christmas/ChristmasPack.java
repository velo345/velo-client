package net.veloclient.velo.dev.christmas;

import net.veloclient.velo.VeloClient;

/**
 * The Christmas texture pack ("Velo Christmas", built from tools/christmas_pack): snowy grass, dirt, leaves, flowers and
 * water, present chests, candy and food, lights on tools and weapons, festive armor and paintings. It ships inside the
 * mod as a built-in pack; Christmas Mode selects it while it is on (and its "Texture Pack" toggle is), and the player can
 * still turn the pack off in the module.
 */
public final class ChristmasPack {

	private static final String NAME = "velo_christmas";
	private static Boolean applied;
	private static int ticks;

	private ChristmasPack() {
	}

	public static void register() {
		try {
			//? if >=26.1 {
			/*net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("velo-client").ifPresent(container ->
					net.fabricmc.fabric.api.resource.v1.ResourceLoader.registerBuiltinPack(
							net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", NAME), container,
							net.minecraft.network.chat.Component.literal("Velo Christmas"),
							net.fabricmc.fabric.api.resource.v1.pack.PackActivationType.NORMAL));
			*///?} else {
			net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("velo-client").ifPresent(container ->
					net.fabricmc.fabric.api.resource.ResourceManagerHelper.registerBuiltinResourcePack(
							net.minecraft.util.Identifier.of("velo-client", NAME), container,
							net.minecraft.text.Text.literal("Velo Christmas"),
							net.fabricmc.fabric.api.resource.ResourcePackActivationType.NORMAL));
			//?}
		} catch (RuntimeException | LinkageError e) {
			VeloClient.LOGGER.warn("Velo Christmas: the built-in texture pack can't be registered ({})", e.toString());
			return;
		}
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
	}

	private static void tick() {
		ChristmasModule.tickWeather();
		if (++ticks % 20 != 0) {
			return;
		}
		ChristmasModule m = ChristmasModule.packWanted();
		boolean want = m != null;
		if (applied != null && applied == want) {
			return;
		}
		if (sync(want)) {
			applied = want;
		}
	}

	/** True once the selection matches (or can't be changed any more). */
	private static boolean sync(boolean on) {
		try {
			//? if >=26.1 {
			/*net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
			if (client == null || client.getResourcePackRepository() == null) {
				return false;
			}
			client.execute(() -> {
				var repository = client.getResourcePackRepository();
				String id = repository.getAvailableIds().stream().filter(p -> p.contains(NAME)).findFirst().orElse(null);
				if (id == null || repository.getSelectedIds().contains(id) == on) {
					return;
				}
				if (on) {
					repository.addPack(id);
				} else {
					repository.removePack(id);
				}
				client.options.updateResourcePacks(repository);
			});
			*///?} else {
			net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
			if (client == null || client.getResourcePackManager() == null) {
				return false;
			}
			client.execute(() -> {
				var manager = client.getResourcePackManager();
				String id = manager.getIds().stream().filter(p -> p.contains(NAME)).findFirst().orElse(null);
				if (id == null || manager.getEnabledIds().contains(id) == on) {
					return;
				}
				if (on) {
					manager.enable(id);
				} else {
					manager.disable(id);
				}
				client.options.refreshResourcePacks(manager);
			});
			//?}
			return true;
		} catch (RuntimeException e) {
			VeloClient.LOGGER.error("Velo Christmas: couldn't switch the texture pack", e);
			return true;
		}
	}
}

package net.veloclient.velo.client.devtools;

/**
 * Dev-only: {@code -Dvelo.portSmoke=true} - the one-run check for a newly ported Minecraft version: title screen shot,
 * Create New World, then shots of the HUD, the R-Shift drawer and third person (with a bundled cloak tried on), a Mixin audit (every
 * mixin target class loaded, so a mixin that doesn't apply shows in the log) and quit. Shots land in the run folder's
 * screenshots/ as smoke-*.png; the audit logs one "[PortSmoke]" line.
 */
public final class PortSmoke {

	private PortSmoke() {
	}

	public static void register() {
		if (!Boolean.getBoolean("velo.portSmoke")) {
			return;
		}
		//? if <26.1 {
		int[] ticks = {0};
		int[] menuTicks = {0};
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				if (client.world == null && client.getOverlay() == null) {
					int m = ++menuTicks[0];
					if (m == 100) {
						shot(client, "smoke-title");
					}
					if (m == 120 && !(client.currentScreen instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen)) {
						net.minecraft.client.gui.screen.Screen title = client.currentScreen;
						//? if >=1.21.10 {
						net.minecraft.client.gui.screen.world.CreateWorldScreen.show(client, () -> client.setScreen(title));
						//?} else if >=1.21.2 {
						/*net.minecraft.client.gui.screen.world.CreateWorldScreen.show(client, title);
						*///?} else {
						/*net.minecraft.client.gui.screen.world.CreateWorldScreen.create(client, title);
						*///?}
					}
					if (m >= 180 && m % 40 == 0 && client.currentScreen instanceof net.minecraft.client.gui.screen.world.CreateWorldScreen create) {
						String label = net.minecraft.client.resource.language.I18n.translate("selectWorld.create");
						for (var child : create.children()) {
							if (child instanceof net.minecraft.client.gui.widget.ButtonWidget button && button.getMessage().getString().equals(label)) {
								//? if >=1.21.10 {
								button.onPress(null);
								//?} else {
								/*button.onPress();
								*///?}
								break;
							}
						}
					}
				}
				return;
			}
			int t = ++ticks[0];
			if (t == 100) {
				shot(client, "smoke-hud");
			}
			if (t == 110) {
				client.setScreen(new net.veloclient.velo.client.gui.drawer.VeloDrawerScreen());
			}
			if (t == 120) {
				// a bundled cloak as a Store try-on, so the third-person shot shows the cloak layer on this version
				try (var gif = PortSmoke.class.getResourceAsStream("/assets/velo-client/textures/store/cape/cape_red_lightning.gif")) {
					if (gif != null) { // store art is fetched from the server now, not bundled
						net.veloclient.velo.client.cosmetics.CapeManager.setPreviewOverride(net.veloclient.velo.client.cosmetics.CapeManager.previewDefinitionFor(
								"cape_red_lightning", "Port smoke", gif, net.veloclient.velo.client.cosmetics.CapePhysicsPreset.defaults()));
					}
				} catch (Exception e) {
					net.veloclient.velo.VeloClient.LOGGER.error("[PortSmoke] cloak try-on failed", e);
				}
			}
			if (t == 160) {
				shot(client, "smoke-rshift");
			}
			if (t == 170) {
				client.setScreen(null);
				client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
			}
			if (t == 210) {
				shot(client, "smoke-f5");
			}
			if (t == 220) {
				client.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON);
				try {
					org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
					net.veloclient.velo.VeloClient.LOGGER.info("[PortSmoke] mixin audit finished");
				} catch (Throwable e) {
					net.veloclient.velo.VeloClient.LOGGER.error("[PortSmoke] mixin audit failed", e);
				}
			}
			if (t == 240) {
				client.scheduleStop();
			}
		});
		//?} else {
		/*// no in-world driver here yet: load every mixin target once, so a mixin that doesn't apply shows in the log
		int[] ticks = {0};
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (++ticks[0] == 300) {
				try {
					org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
					net.veloclient.velo.VeloClient.LOGGER.info("[PortSmoke] mixin audit finished");
				} catch (Throwable e) {
					net.veloclient.velo.VeloClient.LOGGER.error("[PortSmoke] mixin audit failed", e);
				}
				client.stop();
			}
		});
		*///?}
	}

	//? if <26.1 {
	private static void shot(net.minecraft.client.MinecraftClient client, String name) {
		//? if >=1.21.10 {
		net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, name + ".png", client.getFramebuffer(), 1, m -> { });
		//?} else {
		/*net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, name + ".png", client.getFramebuffer(), m -> { });
		*///?}
	}
	//?}
}

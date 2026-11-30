package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only ({@code -Dvelo.benchCosmetics=wings,aura,cloak}, e.g. "phoenix,ember,Velo Neon"; "none" for none): once in a
 * world, holds the camera in third person (F5) and previews those cosmetics on your own player, so a profiling run can
 * compare F5 with and without them. A 4th part tries on bodywear ("head:top_hat+back:jetpack"), a 5th shows a pet.
 * {@code -Dvelo.benchCosmeticsLog=true} logs "[cosbench] fps" once a second, saves one screenshot and quits.
 */
public final class CosmeticsBench {

	private static int ticks;
	/** "off": bodywear hidden too (it has no module switch). */
	public static volatile boolean hideWear;

	private CosmeticsBench() {
	}

	private static void log(
			//? if <26.1 {
			net.minecraft.client.MinecraftClient client
			//?} else {
			/*net.minecraft.client.Minecraft client
			*///?}
	) {
		if (ticks == 20) {
			//? if >=1.21.10 && <26.1 {
			client.options.getInactivityFpsLimit().setValue(net.minecraft.client.option.InactivityFpsLimit.MINIMIZED);
			client.setScreen(null);
			//?}
		}
		if (ticks >= 400 && ticks % 20 == 0) {
			//? if <26.1 {
			int fps = client.getCurrentFps();
			//?} else {
			/*int fps = client.getFps();
			*///?}
			net.veloclient.velo.VeloClient.LOGGER.info("[cosbench] fps {}", fps);
		}
		if (ticks == 690) {
			//? if >=1.21.10 && <26.1 {
			net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(client.runDirectory, "cosbench.png", client.getFramebuffer(), 1, m -> { });
			//?}
		}
		if (ticks == 720) {
			//? if <26.1 {
			client.scheduleStop();
			//?} else {
			/*client.stop();
			*///?}
		}
	}

	public static void register() {
		String spec = System.getProperty("velo.benchCosmetics");
		if (spec == null) {
			return;
		}
		String[] parts = spec.split(",");
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				return;
			}
			if (++ticks == 40 && spec.equals("off")) {
				hideWear = true;
				for (String id : new String[] {"wings-cosmetics", "aura-cosmetics", "cape-cosmetics", "wear-cosmetics", "bodywear", "pets"}) {
					net.veloclient.velo.module.ModuleRegistry.get(id).ifPresent(m -> m.setEnabled(false));
				}
			}
			if (ticks == 40 && !spec.equals("none") && !spec.equals("off")) {
				if (parts.length > 0 && !parts[0].isBlank()) {
					net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(parts[0].trim());
				}
				if (parts.length > 1 && !parts[1].isBlank()) {
					net.veloclient.velo.client.cosmetics.aura.AuraManager.setPreview(parts[1].trim());
				}
				if (parts.length > 2 && !parts[2].isBlank()) {
					net.veloclient.velo.client.cosmetics.CapeManager.loadLibrary();
					net.veloclient.velo.client.cosmetics.CapeManager.library().values().stream()
							.filter(d -> d.name().equalsIgnoreCase(parts[2].trim())).findFirst()
							.ifPresent(net.veloclient.velo.client.cosmetics.CapeManager::setPreviewOverride);
				}
			}
			// -Dvelo.benchShot=<png>: one screenshot in F5 after the cosmetics settled (checks the GPU cosmetics path visually).
			String shot = System.getProperty("velo.benchShot");
			if (shot != null && (ticks == 200 || ticks == 202)) {
				//? if >=26.2 {
				/*java.nio.file.Path file = java.nio.file.Path.of(ticks == 200 ? shot : shot.replace(".png", "-b.png"));
				net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
					try (image) {
						image.writeToFile(file);
					} catch (Exception e) {
						net.veloclient.velo.VeloClient.LOGGER.error("bench screenshot failed", e);
					}
				});
				*///?}
			}
			if (ticks == 40 && parts.length > 3) {
				for (String worn : parts[3].split("\\+")) {
					String[] kv = worn.trim().split(":", 2);
					if (kv.length == 2) {
						net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview(kv[0], kv[1]);
					}
				}
			}
			if (ticks == 40 && parts.length > 4 && !parts[4].isBlank()) {
				net.veloclient.velo.module.ModuleRegistry.get("pets").ifPresent(m -> m.setEnabled(true));
				net.veloclient.velo.dev.pets.PetsModule.preview = parts[4].trim();
			}
			if (Boolean.getBoolean("velo.benchCosmeticsLog")) {
				log(client);
			}
			if (ticks >= 20) {
				//? if <26.1 {
				client.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_BACK);
				//?} else {
				/*client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				*///?}
			}
		});
	}
}

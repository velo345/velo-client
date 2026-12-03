package net.veloclient.velo.client.devtools;

/**
 * Dev-only: {@code -Dvelo.lockerSmoke=<dir>} - the live check of the launcher <-> game Locker sync (1.21.x yarn builds).
 * In a world it: (A) switches Cosmetic Cloaks off and equips a cloak in game - the module must turn on and the account
 * file must hold the cloak; (B) switches cloaks and wings off again, writes {@code <dir>/ready-ext} with a second
 * cloak id and waits while a script outside the game writes the files a launcher writes (equip files +
 * locker-show.json) - the game must show both and turn both modules on; (C) leaves a try-on preview behind by
 * swapping the Locker out without its close animation - back in game the equipped wings must show. One
 * "[LockerSmoke]" line per check, then {@code <dir>/result.txt} and quit.
 */
public final class LockerSmoke {

	private LockerSmoke() {
	}

	public static void register() {
		String dir = System.getProperty("velo.lockerSmoke");
		if (dir == null) {
			return;
		}
		//? if <26.1 {
		java.nio.file.Path out = java.nio.file.Path.of(dir);
		StringBuilder result = new StringBuilder();
		String[] ids = new String[2];
		int[] ticks = {0};
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				return;
			}
			int t = ++ticks[0];
			try {
				if (t == 60) {
					ids[0] = importCloak("Smoke One", 0xFFCC2222).id();
					ids[1] = importCloak("Smoke Two", 0xFF2222CC).id();
					module("cape-cosmetics").setEnabled(false);
					boolean offBefore = !module("cape-cosmetics").isEnabled();
					net.veloclient.velo.client.cosmetics.CapeManager.equip(ids[0]);
					String file = java.nio.file.Files.readString(net.veloclient.velo.config.VeloPaths.accountConfig("cosmetics-cape.json"));
					boolean ok = offBefore && module("cape-cosmetics").isEnabled() && file.contains(ids[0])
							&& ids[0].equals(renderCape());
					check(result, "A in-game equip: module was off=" + offBefore + " now on=" + module("cape-cosmetics").isEnabled()
							+ " file has cloak=" + file.contains(ids[0]) + " drawn=" + renderCape() + " path="
							+ net.veloclient.velo.config.VeloPaths.accountConfig("cosmetics-cape.json"), ok);
				}
				if (t == 100) {
					module("cape-cosmetics").setEnabled(false);
					module("wings-cosmetics").setEnabled(false);
					net.veloclient.velo.client.profile.VeloProfileStore.saveActive();
					java.nio.file.Files.writeString(out.resolve("ready-ext"), ids[1] + "\n" + net.veloclient.velo.config.VeloPaths.accountConfig("x").getParent());
					log("waiting for the outside write");
				}
				if (t > 100 && t < 500 && t % 40 == 0) {
					log("t=" + t + " cloak=" + net.veloclient.velo.client.cosmetics.CapeManager.equipped().map(d -> d.id()).orElse(null)
							+ " cloaksOn=" + module("cape-cosmetics").isEnabled() + " wings=" + net.veloclient.velo.client.cosmetics.wings.WingsManager.equippedId()
							+ " wingsOn=" + module("wings-cosmetics").isEnabled() + " drawnWings=" + net.veloclient.velo.client.cosmetics.wings.WingsManager.renderIdForLocalPlayer());
				}
				if (t == 500) {
					String wings = net.veloclient.velo.client.cosmetics.wings.WingsManager.renderIdForLocalPlayer();
					boolean ok = ids[1].equals(renderCape()) && module("cape-cosmetics").isEnabled() && "phoenix".equals(wings)
							&& module("wings-cosmetics").isEnabled();
					check(result, "B launcher-side write while running: cloak drawn=" + renderCape() + " cloaksOn=" + module("cape-cosmetics").isEnabled()
							+ " wings drawn=" + wings + " wingsOn=" + module("wings-cosmetics").isEnabled(), ok);
				}
				if (t == 520) {
					client.setScreen(new net.veloclient.velo.client.gui.CapeEquipScreen(null));
				}
				if (t == 530) {
					net.veloclient.velo.client.cosmetics.wings.WingsManager.setPreview(null);
					net.veloclient.velo.client.cosmetics.wear.WearManager.setPreview("head", null);
				}
				if (t == 540) {
					client.setScreen(null); // swapped out: no close animation, onClosed never runs
				}
				if (t == 560) {
					String wings = net.veloclient.velo.client.cosmetics.wings.WingsManager.renderIdForLocalPlayer();
					check(result, "C try-on dropped back in game: wings drawn=" + wings, "phoenix".equals(wings));
					java.nio.file.Files.writeString(out.resolve("result.txt"), result.toString());
					client.scheduleStop();
				}
			} catch (Exception e) {
				check(result, "exception at t=" + t + ": " + e, false);
				try {
					java.nio.file.Files.writeString(out.resolve("result.txt"), result.toString());
				} catch (java.io.IOException ignored) {
					// the log has it
				}
				client.scheduleStop();
			}
		});
		//?}
	}

	//? if <26.1 {
	private static net.veloclient.velo.module.Module module(String id) {
		return net.veloclient.velo.module.ModuleRegistry.get(id).orElseThrow();
	}

	private static String renderCape() {
		return net.veloclient.velo.client.cosmetics.CapeManager.renderCape().map(d -> d.id()).orElse(null);
	}

	private static net.veloclient.velo.client.cosmetics.CapeDefinition importCloak(String name, int argb) throws java.io.IOException {
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(64, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 64; x++) {
			for (int y = 0; y < 32; y++) {
				image.setRGB(x, y, argb);
			}
		}
		java.nio.file.Path png = java.nio.file.Files.createTempFile("smoke-cloak", ".png");
		javax.imageio.ImageIO.write(image, "png", png.toFile());
		return net.veloclient.velo.client.cosmetics.CapeManager.importCape(name, png, net.veloclient.velo.client.cosmetics.CapePhysicsPreset.defaults());
	}

	private static void check(StringBuilder result, String line, boolean ok) {
		String text = (ok ? "PASS " : "FAIL ") + line;
		result.append(text).append('\n');
		log(text);
	}

	private static void log(String line) {
		net.veloclient.velo.VeloClient.LOGGER.info("[LockerSmoke] {}", line);
	}
	//?}
}

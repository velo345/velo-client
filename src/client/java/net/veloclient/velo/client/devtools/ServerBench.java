package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only ({@code -Dvelo.benchCommand=spawn}): profiling on a real server. Ten seconds after joining it sends that
 * command once (e.g. {@code /spawn}), ten seconds later MoveBench starts logging frame stats and the camera turns slowly
 * while walking a fixed 12 s loop forward / right / back / left (30 degrees a second) so the whole spawn passes through view. Nothing else is sent.
 */
public final class ServerBench {

	private static int ticks;

	private static final boolean STILL = Boolean.getBoolean("velo.benchStill");

	private ServerBench() {
	}

	public static void register() {
		String command = System.getProperty("velo.benchCommand");
		if (command == null || command.isBlank()) {
			return;
		}
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			//? if >=26.2 {
			/*var player = client.player;
			if (player == null || client.getCurrentServer() == null) {
				ticks = 0;
				return;
			}
			ticks++;
			if (ticks == 200) {
				player.connection.sendCommand(command.startsWith("/") ? command.substring(1) : command);
				net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench: sent /{}", command);
			}
			// -Dvelo.benchPick=A>B: click A in the first menu, then B in the menu that opens (e.g. /rtp: world, region)
			String[] picks = System.getProperty("velo.benchPick", "").split(">");
			if (ticks == 260 || ticks == 300 && picks.length > 1 || ticks == 330) {
				inspect(client, ticks == 260 ? picks[0] : ticks == 300 ? picks[1] : null);
			}
			if (ticks == 450) {
				census(client);
			}
			if (ticks == 460) {
				MoveBench.recordOnly();
			}
			if (ticks > 460) {
				// -Dvelo.benchStill=true: stand and look at one spot (no turning, no walking)
				if (STILL) {
					return;
				}
				player.setYRot(player.getYRot() + 1.5f);
				// -Dvelo.benchInventory=true: the inventory screen is open for the odd 10 s slots (A/B state 1), closed for the even ones
				if (Boolean.getBoolean("velo.benchInventory")) {
					boolean open = ((ticks - 460) / 200) % 2 == 1;
					if (open && client.gui.screen() == null) {
						client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(player));
					} else if (!open && client.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) {
						client.setScreen(null);
					}
					MoveBench.abState = open ? 1 : 0;
				}
				// walk a fixed 12 s loop (forward, right, back, left - ends where it began) so the view really moves through the spawn
				int phase = (ticks - 460) % 240;
				client.options.keyUp.setDown(phase < 60);
				client.options.keyRight.setDown(phase >= 60 && phase < 90);
				client.options.keyDown.setDown(phase >= 90 && phase < 150);
				client.options.keyLeft.setDown(phase >= 150 && phase < 180);
			}
			// a picture every 3 s while turning (the same angles every run: the teleport sets the view) - to compare runs
			if (ticks > 460 && (ticks - 460) % 60 == 0 && ticks <= 460 + 60 * 8) {
				shot(client, "turn-" + (ticks - 460) / 60);
			}
			*///?}
		});
	}

	//? if >=26.2 {
	/*// What the spawn is made of: every entity type with its count per distance band (0-16, 16-32, 32-64, 64+ blocks),
	// and for text displays and named entities the letters per band (what the text renderer has to build every frame).
	private static void census(net.minecraft.client.Minecraft client) {
		var cam = client.gameRenderer.mainCamera().position();
		java.util.Map<String, int[]> types = new java.util.TreeMap<>();
		int[] letters = new int[4];
		int[] tags = new int[4];
		int[] sizes = new int[5];
		double focal = client.getWindow().getHeight() / 2.0 / Math.tan(Math.toRadians(client.options.fov().get()) / 2.0);
		for (var e : client.level.entitiesForRendering()) {
			double d = Math.sqrt(e.distanceToSqr(cam));
			int band = d < 16 ? 0 : d < 32 ? 1 : d < 64 ? 2 : 3;
			types.computeIfAbsent(e.getType().toShortString(), k -> new int[4])[band]++;
			if (e instanceof net.minecraft.world.entity.Display.TextDisplay text) {
				var trs = text.textRenderState();
				if (trs != null) {
					int n = trs.text().getString().length();
					letters[band] += n;
					// how tall a line of it is on screen: 10 px of text = 0.25 block at scale 1
					var rs = text.renderState();
					float scale = 1f;
					if (rs != null) {
						var m = rs.transformation().get(1f).getMatrix();
						scale = (float) Math.sqrt(m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12());
					}
					double px = 0.25 * scale * focal / Math.max(d, 0.1);
					sizes[px < 2 ? 0 : px < 3 ? 1 : px < 5 ? 2 : px < 8 ? 3 : 4] += n;
				}
			}
			if (e.shouldShowName() || e instanceof net.minecraft.world.entity.player.Player) {
				tags[band] += e.getDisplayName().getString().length();
			}
		}
		StringBuilder sb = new StringBuilder("Velo server bench census (count per band 0-16/16-32/32-64/64+):");
		types.forEach((k, v) -> sb.append(String.format(" %s %d/%d/%d/%d;", k, v[0], v[1], v[2], v[3])));
		sb.append(String.format(" | text display letters %d/%d/%d/%d | name tag letters %d/%d/%d/%d",
				letters[0], letters[1], letters[2], letters[3], tags[0], tags[1], tags[2], tags[3]));
		sb.append(String.format(" | text letters by line height on screen <2/2-3/3-5/5-8/8+ px: %d/%d/%d/%d/%d",
				sizes[0], sizes[1], sizes[2], sizes[3], sizes[4]));
		net.veloclient.velo.VeloClient.LOGGER.info(sb.toString());
		dump(client, cam);
	}

	// -Dvelo.benchDump=<dir>: every non-player entity around the camera as a datapack function (summon relative to where
	// the function runs, with the entity's own saved data) - the same spawn, rebuilt offline in a bench world for A/B runs.
	private static void dump(net.minecraft.client.Minecraft client, net.minecraft.world.phys.Vec3 cam) {
		String dir = System.getProperty("velo.benchDump");
		if (dir == null) {
			return;
		}
		StringBuilder out = new StringBuilder();
		int n = 0;
		for (var e : client.level.entitiesForRendering()) {
			if (e instanceof net.minecraft.world.entity.player.Player) {
				continue;
			}
			try {
				var output = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,
						client.level.registryAccess());
				e.saveWithoutId(output);
				var tag = output.buildResult();
				for (String k : new String[] {"UUID", "Pos", "Motion", "OnGround", "FallDistance", "Fire", "Air", "PortalCooldown", "Passengers"}) {
					tag.remove(k);
				}
				var id = net.minecraft.world.entity.EntityType.getKey(e.getType());
				out.append(String.format(java.util.Locale.ROOT, "summon %s ~%.4f ~%.4f ~%.4f %s%n", id, e.getX() - cam.x, e.getY() - cam.y, e.getZ() - cam.z, tag));
				n++;
			} catch (RuntimeException ex) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench dump: skipped {}: {}", e.getType().toShortString(), ex.toString());
			}
		}
		try {
			java.nio.file.Path base = java.nio.file.Path.of(dir);
			java.nio.file.Files.createDirectories(base);
			java.nio.file.Files.writeString(base.resolve("spawn.mcfunction"), out);
			net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench dump: {} entities written", n);
		} catch (java.io.IOException ex) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Velo server bench dump failed", ex);
		}
	}

	// Logs the open screen (title, every container slot with its item name), saves a screenshot and, with
	// -Dvelo.benchPick=<text>, clicks the first slot whose item name contains that text (e.g. a spawn selector).
	private static void inspect(net.minecraft.client.Minecraft client, String pickName) {
		boolean pick = pickName != null;
		var screen = client.gui.screen();
		String tag = !pick ? "after-pick" : ticks == 260 ? "after-command" : "second-menu";
		if (screen == null) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench [{}]: no screen open", tag);
		} else {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench [{}]: screen {} \"{}\"", tag, screen.getClass().getName(), screen.getTitle().getString());
			if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> container) {
				var menu = container.getMenu();
				String want = pick ? pickName.toLowerCase(java.util.Locale.ROOT) : "";
				int picked = -1;
				for (int i = 0; i < menu.slots.size(); i++) {
					var slot = menu.slots.get(i);
					if (slot.container instanceof net.minecraft.world.entity.player.Inventory || !slot.hasItem()) {
						continue;
					}
					String name = slot.getItem().getHoverName().getString();
					net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench   slot {}: {} x{}", i, name, slot.getItem().getCount());
					if (pick && picked < 0 && !want.isEmpty() && name.toLowerCase(java.util.Locale.ROOT).contains(want)) {
						picked = i;
					}
				}
				if (picked >= 0) {
					client.gameMode.handleContainerInput(menu.containerId, picked, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, client.player);
					net.veloclient.velo.VeloClient.LOGGER.info("Velo server bench: clicked slot {}", picked);
				}
			}
		}
		shot(client, tag);
	}

	private static void shot(net.minecraft.client.Minecraft client, String tag) {
		String dir = System.getProperty("velo.benchShotDir");
		if (dir != null) {
			java.nio.file.Path file = java.nio.file.Path.of(dir, System.getProperty("velo.benchShotPrefix", "server-bench") + "-" + tag + ".png");
			net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(file);
				} catch (Exception e) {
					net.veloclient.velo.VeloClient.LOGGER.warn("server bench screenshot failed", e);
				}
			});
		}
	}
	*///?}
}

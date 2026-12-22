package net.veloclient.velo.client.devtools;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Dev-only ({@code -Dvelo.benchCrowd=N}): once in a world, N fake players (client-side only) stand in rings around you,
 * every one wearing wings, an aura, an animated cloak and bodywear (as other Velo users) - a crowded lobby for comparing
 * Cosmetics Quality levels ({@code -Dvelo.cosmeticsQuality=High|Medium|Low}). 1.21.11 and 26.2+.
 */
public final class CrowdBench {

	private static int ticks;

	// -Dvelo.benchCrowdPlain=true: the GPU entities bench - plain players (no Velo cosmetics) walking in circles in front of
	// the camera, a third in diamond armour with a sword, a third in iron armour with an enchanted (glint) chestplate.
	private static final boolean PLAIN = Boolean.getBoolean("velo.benchCrowdPlain");
	private static final boolean FREEZE = Boolean.getBoolean("velo.benchCrowdFreeze");

	private CrowdBench() {
	}

	//? if >=26.1 {
	/*private static net.minecraft.client.player.RemotePlayer[] crowd;
	private static double groundY;

	private static void plainTick(net.minecraft.client.Minecraft client, int n) {
		// default: a floating crowd just above the bench world's mob grid, in the middle of the fixed bench camera's view
		double cx = Double.parseDouble(System.getProperty("velo.benchCrowdX", "24")), cz = Double.parseDouble(System.getProperty("velo.benchCrowdZ", "8.5"));
		if (ticks == 120) {
			String fixedY = System.getProperty("velo.benchCrowdY", "101");
			if (!fixedY.isEmpty()) {
				groundY = Double.parseDouble(fixedY);
			} else {
				// ground below the circle centre
				int y = (int) client.player.getY();
				while (y > client.level.getMinY() && client.level.getBlockState(new net.minecraft.core.BlockPos((int) cx, y, (int) cz)).isAir()) {
					y--;
				}
				groundY = y + 1;
			}
			crowd = new net.minecraft.client.player.RemotePlayer[n];
			for (int i = 0; i < n; i++) {
				java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L | i, i * 31L + 7);
				var player = new net.minecraft.client.player.RemotePlayer(client.level, new com.mojang.authlib.GameProfile(id, "Crowd" + i));
				player.setId(-100_000 - i);
				if (i % 3 == 0) {
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET));
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_LEGGINGS));
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_BOOTS));
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD));
				} else if (i % 3 == 1) {
					var chest = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE);
					chest.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, chest);
					var legs = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_LEGGINGS);
					try {
						// armour trim (atlas sprite layer drawn over the base with an EQUAL depth test)
						var access = client.level.registryAccess();
						legs.set(net.minecraft.core.component.DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(
								access.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL).getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD),
								access.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN).getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.COAST)));
					} catch (RuntimeException e) {
						net.veloclient.velo.VeloClient.LOGGER.warn("bench trim failed", e);
					}
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, legs);
				}
				if (i % 9 == 4) {
					player.setGlowingTag(true); // outline layer stays on vanilla's path
				}
				if (i % 5 == 2) {
					// enchanted shield with a banner pattern (special model renderer: base + pattern sprite layers + glint)
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, benchShield(client));
				}
				if (i % 6 == 1) {
					var trident = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TRIDENT);
					trident.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
					player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, trident);
				}
				crowd[i] = player;
				place(player, i, n, cx, cz, true);
				client.level.addEntity(player);
			}
		}
		if (ticks == 130 && FREEZE) {
			// the bench player's own offhand shield (first-person hand pass)
			client.player.connection.sendCommand("item replace entity @s weapon.offhand with minecraft:shield[minecraft:enchantment_glint_override=true,minecraft:base_color=blue]");
		}
		if (ticks == 250 && Boolean.getBoolean("velo.benchOpenInventory")) {
			client.player.connection.sendCommand("gamemode survival"); // the survival inventory has the 3D player preview
		}
		if (ticks == 262 && Boolean.getBoolean("velo.benchOpenInventory")) {
			// GUI entity preview (offscreen picture-in-picture) over the crowd
			client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));
		}
		if (crowd != null && ticks > 120) {
			for (int i = 0; i < crowd.length; i++) {
				if (i % 7 == 3) {
					crowd[i].hurtTime = 10; // red hurt overlay all the time
				}
				if (FREEZE) {
					continue; // screenshot diffs: everybody stands still
				}
				place(crowd[i], i, crowd.length, cx, cz, false);
				if ((ticks + i * 7) % 40 == 0) {
					crowd[i].swing(net.minecraft.world.InteractionHand.MAIN_HAND);
				}
			}
		}
	}

	private static net.minecraft.world.item.ItemStack benchShield(net.minecraft.client.Minecraft client) {
		var shield = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHIELD);
		shield.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		shield.set(net.minecraft.core.component.DataComponents.BASE_COLOR, net.minecraft.world.item.DyeColor.RED);
		try {
			var patterns = client.level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BANNER_PATTERN);
			shield.set(net.minecraft.core.component.DataComponents.BANNER_PATTERNS, new net.minecraft.world.level.block.entity.BannerPatternLayers.Builder()
					.add(patterns.getOrThrow(net.minecraft.world.level.block.entity.BannerPatterns.STRIPE_BOTTOM), net.minecraft.world.item.DyeColor.YELLOW).build());
		} catch (RuntimeException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("bench banner pattern failed", e);
		}
		return shield;
	}

	// rings of 10 around the centre, every ring walking its own direction at ~walking speed (0.2 block per tick)
	private static void place(net.minecraft.client.player.RemotePlayer p, int i, int n, double cx, double cz, boolean snap) {
		double ring = 1.5 + (i / 10) * 1.3;
		double dir = (i / 10) % 2 == 0 ? 1 : -1;
		double a = (i % 10) / 10.0 * Math.PI * 2 + dir * ticks * 0.2 / ring;
		double x = cx + Math.cos(a) * ring, z = cz + Math.sin(a) * ring;
		float yaw = (float) Math.toDegrees(a) + (dir > 0 ? 0f : 180f);
		var at = new net.minecraft.world.phys.Vec3(x, groundY, z);
		if (snap) {
			p.snapTo(x, groundY, z, yaw, 0f);
		} else {
			p.moveOrInterpolateTo(at, yaw, 0f);
		}
		p.setYHeadRot(yaw);
	}
	*///?} else if >=1.21.9 && <26.1 {
	// the same plain crowd on 1.21.11
	private static net.minecraft.client.network.OtherClientPlayerEntity[] crowd;
	private static double groundY;

	private static void plainTick(net.minecraft.client.MinecraftClient client, int n) {
		double cx = Double.parseDouble(System.getProperty("velo.benchCrowdX", "24")), cz = Double.parseDouble(System.getProperty("velo.benchCrowdZ", "8.5"));
		if (ticks == 120) {
			String fixedY = System.getProperty("velo.benchCrowdY", "101");
			if (!fixedY.isEmpty()) {
				groundY = Double.parseDouble(fixedY);
			} else {
				int y = (int) client.player.getY();
				while (y > client.world.getBottomY() && client.world.getBlockState(new net.minecraft.util.math.BlockPos((int) cx, y, (int) cz)).isAir()) {
					y--;
				}
				groundY = y + 1;
			}
			crowd = new net.minecraft.client.network.OtherClientPlayerEntity[n];
			for (int i = 0; i < n; i++) {
				java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L | i, i * 31L + 7);
				var player = new net.minecraft.client.network.OtherClientPlayerEntity(client.world, new com.mojang.authlib.GameProfile(id, "Crowd" + i));
				player.setId(-100_000 - i);
				if (i % 3 == 0) {
					player.equipStack(net.minecraft.entity.EquipmentSlot.HEAD, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_HELMET));
					player.equipStack(net.minecraft.entity.EquipmentSlot.CHEST, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_CHESTPLATE));
					player.equipStack(net.minecraft.entity.EquipmentSlot.LEGS, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_LEGGINGS));
					player.equipStack(net.minecraft.entity.EquipmentSlot.FEET, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_BOOTS));
					player.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND_SWORD));
				} else if (i % 3 == 1) {
					var chest = new net.minecraft.item.ItemStack(net.minecraft.item.Items.IRON_CHESTPLATE);
					chest.set(net.minecraft.component.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
					player.equipStack(net.minecraft.entity.EquipmentSlot.CHEST, chest);
					var legs = new net.minecraft.item.ItemStack(net.minecraft.item.Items.IRON_LEGGINGS);
					try {
						var access = client.world.getRegistryManager();
						legs.set(net.minecraft.component.DataComponentTypes.TRIM, new net.minecraft.item.equipment.trim.ArmorTrim(
								access.getOrThrow(net.minecraft.registry.RegistryKeys.TRIM_MATERIAL).getOrThrow(net.minecraft.item.equipment.trim.ArmorTrimMaterials.GOLD),
								access.getOrThrow(net.minecraft.registry.RegistryKeys.TRIM_PATTERN).getOrThrow(net.minecraft.item.equipment.trim.ArmorTrimPatterns.COAST)));
					} catch (RuntimeException e) {
						net.veloclient.velo.VeloClient.LOGGER.warn("bench trim failed", e);
					}
					player.equipStack(net.minecraft.entity.EquipmentSlot.LEGS, legs);
				}
				if (i % 9 == 4) {
					player.setGlowing(true);
				}
				if (i % 5 == 2) {
					player.equipStack(net.minecraft.entity.EquipmentSlot.OFFHAND, benchShield(client));
				}
				if (i % 6 == 1) {
					var trident = new net.minecraft.item.ItemStack(net.minecraft.item.Items.TRIDENT);
					trident.set(net.minecraft.component.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
					player.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND, trident);
				}
				crowd[i] = player;
				place(player, i, n, cx, cz, true);
				client.world.addEntity(player);
			}
		}
		if (ticks == 130 && FREEZE) {
			client.player.networkHandler.sendChatCommand("item replace entity @s weapon.offhand with minecraft:shield[minecraft:enchantment_glint_override=true,minecraft:base_color=blue]");
		}
		if (ticks == 250 && Boolean.getBoolean("velo.benchOpenInventory")) {
			client.player.networkHandler.sendChatCommand("gamemode survival");
		}
		if (ticks == 262 && Boolean.getBoolean("velo.benchOpenInventory")) {
			client.setScreen(new net.minecraft.client.gui.screen.ingame.InventoryScreen(client.player));
		}
		if (crowd != null && ticks > 120) {
			for (int i = 0; i < crowd.length; i++) {
				if (i % 7 == 3) {
					crowd[i].hurtTime = 10;
				}
				if (FREEZE) {
					continue;
				}
				place(crowd[i], i, crowd.length, cx, cz, false);
				if ((ticks + i * 7) % 40 == 0) {
					crowd[i].swingHand(net.minecraft.util.Hand.MAIN_HAND);
				}
			}
		}
	}

	private static net.minecraft.item.ItemStack benchShield(net.minecraft.client.MinecraftClient client) {
		var shield = new net.minecraft.item.ItemStack(net.minecraft.item.Items.SHIELD);
		shield.set(net.minecraft.component.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
		shield.set(net.minecraft.component.DataComponentTypes.BASE_COLOR, net.minecraft.util.DyeColor.RED);
		try {
			var patterns = client.world.getRegistryManager().getOrThrow(net.minecraft.registry.RegistryKeys.BANNER_PATTERN);
			shield.set(net.minecraft.component.DataComponentTypes.BANNER_PATTERNS, new net.minecraft.component.type.BannerPatternsComponent.Builder()
					.add(patterns.getOrThrow(net.minecraft.block.entity.BannerPatterns.STRIPE_BOTTOM), net.minecraft.util.DyeColor.YELLOW).build());
		} catch (RuntimeException e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("bench banner pattern failed", e);
		}
		return shield;
	}

	private static void place(net.minecraft.client.network.OtherClientPlayerEntity p, int i, int n, double cx, double cz, boolean snap) {
		double ring = 1.5 + (i / 10) * 1.3;
		double dir = (i / 10) % 2 == 0 ? 1 : -1;
		double a = (i % 10) / 10.0 * Math.PI * 2 + dir * ticks * 0.2 / ring;
		double x = cx + Math.cos(a) * ring, z = cz + Math.sin(a) * ring;
		float yaw = (float) Math.toDegrees(a) + (dir > 0 ? 0f : 180f);
		if (snap) {
			p.refreshPositionAndAngles(x, groundY, z, yaw, 0f);
		} else {
			p.updateTrackedPositionAndAngles(new net.minecraft.util.math.Vec3d(x, groundY, z), yaw, 0f);
		}
		p.setHeadYaw(yaw);
	}
	//?} else {
	/*private static void plainTick(Object client, int n) {
	}
	*///?}

	//? if >=26.2 {
	/*private static void benchShot(net.minecraft.client.Minecraft client) {
		String shot = System.getProperty("velo.benchShot");
		if (shot != null && ticks == 600) {
			java.nio.file.Path file = java.nio.file.Path.of(shot);
			net.minecraft.client.Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(file);
				} catch (Exception e) {
					net.veloclient.velo.VeloClient.LOGGER.error("bench screenshot failed", e);
				}
			});
		}
	}
	*///?} else {
	private static void benchShot(Object client) {
	}
	//?}

	public static void register() {
		int n = Integer.getInteger("velo.benchCrowd", 0);
		if (n <= 0) {
			return;
		}
		String wings = System.getProperty("velo.benchCrowdWings", "phoenix");
		String aura = System.getProperty("velo.benchCrowdAura", "ember");
		String cape = System.getProperty("velo.benchCrowdCape", "cape_red_lightning");
		String wear = System.getProperty("velo.benchCrowdWear", "top_hat,sneakers");
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			//? if >=1.21.9 && <26.1 {
			if (client.player == null || client.world == null) {
				return;
			}
			ticks++;
			if (PLAIN) {
				plainTick(client, n);
				return;
			}
			if (ticks == 60) {
				net.minecraft.util.math.Vec3d at = client.player.getEntityPos();
				for (int i = 0; i < n; i++) {
					java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L | i, i * 31L + 7);
					var player = new net.minecraft.client.network.OtherClientPlayerEntity(client.world, new com.mojang.authlib.GameProfile(id, "Crowd" + i));
					double ring = 4 + (i / 8) * 3, a = (i % 8) / 8.0 * Math.PI * 2 + (i / 8) * 0.4;
					double x = at.x + Math.cos(a) * ring, z = at.z + Math.sin(a) * ring;
					player.setId(-100_000 - i);
					player.refreshPositionAndAngles(x, at.y, z, (float) Math.toDegrees(Math.atan2(at.z - z, at.x - x)) - 90f, 0f);
					client.world.addEntity(player);
				}
			}
			if (ticks >= 60 && ticks % 40 == 0) {
				java.util.Map<String, net.veloclient.velo.client.network.VeloUserRegistry.Entry> entries = new java.util.HashMap<>();
				for (int i = 0; i < n; i++) {
					java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L | i, i * 31L + 7);
					entries.put(id.toString().replace("-", ""), new net.veloclient.velo.client.network.VeloUserRegistry.Entry("Crowd" + i, cape, wings, aura,
							false, null, wear, false, false, null, java.util.List.of()));
				}
				net.veloclient.velo.client.network.VeloUserRegistry.replaceAll(entries);
			}
			//?} else if >=26.1 {
			/*if (client.player == null || client.level == null) {
				return;
			}
			ticks++;
			if (PLAIN) {
				plainTick(client, n);
				return;
			}
			if (ticks == 60) {
				net.minecraft.world.phys.Vec3 at = client.player.position();
				for (int i = 0; i < n; i++) {
					java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L | i, i * 31L + 7);
					var player = new net.minecraft.client.player.RemotePlayer(client.level, new com.mojang.authlib.GameProfile(id, "Crowd" + i));
					double ring = 4 + (i / 8) * 3, a = (i % 8) / 8.0 * Math.PI * 2 + (i / 8) * 0.4;
					double x = at.x + Math.cos(a) * ring, z = at.z + Math.sin(a) * ring;
					player.setId(-100_000 - i);
					player.snapTo(x, at.y, z, (float) Math.toDegrees(Math.atan2(at.z - z, at.x - x)) - 90f, 0f);
					client.level.addEntity(player);
				}
			}
			benchShot(client);
			if (ticks >= 60 && ticks % 40 == 0) {
				// keep them listed as Velo users (a poll from the network would replace the registry)
				java.util.Map<String, net.veloclient.velo.client.network.VeloUserRegistry.Entry> entries = new java.util.HashMap<>();
				for (int i = 0; i < n; i++) {
					java.util.UUID id = new java.util.UUID(0x7e10c0de00000000L | i, i * 31L + 7);
					entries.put(id.toString().replace("-", ""), new net.veloclient.velo.client.network.VeloUserRegistry.Entry("Crowd" + i, cape, wings, aura,
							false, null, wear, false, false, null, java.util.List.of()));
				}
				net.veloclient.velo.client.network.VeloUserRegistry.replaceAll(entries);
			}
			*///?}
		});
	}
}

package net.veloclient.velo.devbuild.rewind;

/** Velo Rewind: the few calls that differ between 26.1, 26.2 and 26.3. */
//? if >=1.21.11 && <26.1 {
final class RewindCompat {

	private RewindCompat() {
	}

	// a private field by its yarn name (dev runs) or its intermediary name (the real game), made accessible
	static java.lang.reflect.Field field(Class<?> owner, String yarn, String intermediary) throws NoSuchFieldException {
		java.lang.reflect.Field f;
		try {
			f = owner.getDeclaredField(intermediary);
		} catch (NoSuchFieldException e) {
			f = owner.getDeclaredField(yarn);
		}
		f.setAccessible(true);
		return f;
	}

	static it.unimi.dsi.fastutil.ints.IntList removedIds(net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket p) {
		return p.getEntityIds();
	}

	static int chunkX(net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket c) {
		return c.getChunkX();
	}

	static int chunkZ(net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket c) {
		return c.getChunkZ();
	}

	static String openPng() {
		return org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Skin picture", "", null, "PNG", false);
	}

	// -1 = not swinging, 0 = main hand, 3 = off hand (the animate packet's ids)
	static net.minecraft.network.packet.s2c.play.CommonPlayerSpawnInfo spectator(net.minecraft.network.packet.s2c.play.CommonPlayerSpawnInfo i) {
		return new net.minecraft.network.packet.s2c.play.CommonPlayerSpawnInfo(i.dimensionType(), i.dimension(), i.seed(),
				net.minecraft.world.GameMode.SPECTATOR, net.minecraft.world.GameMode.SPECTATOR, i.isDebug(), i.isFlat(),
				i.lastDeathLocation(), i.portalCooldown(), i.seaLevel());
	}

	static int swing(net.minecraft.entity.LivingEntity e) {
		return !e.handSwinging ? -1 : e.preferredHand == net.minecraft.util.Hand.MAIN_HAND ? 0 : 3;
	}
}
//?} else if <1.21.11 {
/*final class RewindCompat {

	private RewindCompat() {
	}
}
*///?} else if <26.2 {
/*public final class RewindCompat {

	private RewindCompat() {
	}

	public static it.unimi.dsi.fastutil.ints.IntList removedIds(net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket p) {
		return p.getEntityIds();
	}

	public static int chunkX(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.getX();
	}

	public static int chunkZ(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.getZ();
	}

	public static long dayTicks(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock) {
		return level.clockManager().getTotalTicks(clock);
	}

	public static String openPng() {
		return org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Skin picture", "", null, "PNG", false);
	}

	// -1 = not swinging, 0 = main hand, 3 = off hand (the animate packet's ids)
	public static net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spectator(net.minecraft.network.protocol.game.CommonPlayerSpawnInfo i) {
		return new net.minecraft.network.protocol.game.CommonPlayerSpawnInfo(i.dimensionType(), i.dimension(), i.seed(),
				net.minecraft.world.level.GameType.SPECTATOR, net.minecraft.world.level.GameType.SPECTATOR, i.isDebug(), i.isFlat(),
				i.lastDeathLocation(), i.portalCooldown(), i.seaLevel());
	}

	public static int swing(net.minecraft.world.entity.LivingEntity e) {
		return !e.swinging ? -1 : e.swingingArm == net.minecraft.world.InteractionHand.MAIN_HAND ? 0 : 3;
	}

	public static net.minecraft.client.gui.screens.Screen screen(net.minecraft.client.Minecraft mc) {
		return mc.screen;
	}

	public static net.minecraft.client.Camera camera(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.getMainCamera();
	}

	public static com.mojang.blaze3d.pipeline.RenderTarget renderTarget(net.minecraft.client.Minecraft mc) {
		return mc.getMainRenderTarget();
	}

	public static net.minecraft.client.gui.components.toasts.ToastManager toasts(net.minecraft.client.Minecraft mc) {
		return mc.getToastManager();
	}

	public static net.minecraft.client.gui.components.ChatComponent chat(net.minecraft.client.Minecraft mc) {
		return mc.gui.getChat();
	}

	public static net.minecraft.client.gui.components.BossHealthOverlay bossOverlay(net.minecraft.client.Minecraft mc) {
		return mc.gui.getBossOverlay();
	}

	// F1's state (26.1 keeps it in the options)
	public static boolean hudHidden(net.minecraft.client.Minecraft mc) {
		return mc.options.hideGui;
	}

	public static void hudHidden(net.minecraft.client.Minecraft mc, boolean hidden) {
		mc.options.hideGui = hidden;
	}

	// 26.1's login packet has no online-mode flag
	public static net.minecraft.network.protocol.game.ClientboundLoginPacket login(net.minecraft.network.protocol.game.ClientboundLoginPacket login, int id,
			net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spawn) {
		return new net.minecraft.network.protocol.game.ClientboundLoginPacket(id, login.hardcore(), login.levels(), login.maxPlayers(), login.chunkRadius(),
				login.simulationDistance(), login.reducedDebugInfo(), false, login.doLimitedCrafting(), spawn, false);
	}

	public static net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket loginFinished(com.mojang.authlib.GameProfile profile) {
		return new net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket(profile);
	}
}
*///?} else if <26.3 {
/*public final class RewindCompat {

	private RewindCompat() {
	}

	public static it.unimi.dsi.fastutil.ints.IntList removedIds(net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket p) {
		return p.getEntityIds();
	}

	public static int chunkX(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.getX();
	}

	public static int chunkZ(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.getZ();
	}

	public static long dayTicks(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock) {
		return level.clockManager().getTotalTicks(clock);
	}

	public static String openPng() {
		return org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Skin picture", "", null, "PNG", false);
	}

	// -1 = not swinging, 0 = main hand, 3 = off hand (the animate packet's ids)
	public static net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spectator(net.minecraft.network.protocol.game.CommonPlayerSpawnInfo i) {
		return new net.minecraft.network.protocol.game.CommonPlayerSpawnInfo(i.dimensionType(), i.dimension(), i.seed(),
				net.minecraft.world.level.GameType.SPECTATOR, net.minecraft.world.level.GameType.SPECTATOR, i.isDebug(), i.isFlat(),
				i.lastDeathLocation(), i.portalCooldown(), i.seaLevel());
	}

	public static int swing(net.minecraft.world.entity.LivingEntity e) {
		return !e.swinging ? -1 : e.swingingArm == net.minecraft.world.InteractionHand.MAIN_HAND ? 0 : 3;
	}

	public static net.minecraft.client.gui.screens.Screen screen(net.minecraft.client.Minecraft mc) {
		return mc.gui.screen();
	}

	public static net.minecraft.client.Camera camera(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.mainCamera();
	}

	public static com.mojang.blaze3d.pipeline.RenderTarget renderTarget(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.mainRenderTarget();
	}

	public static net.minecraft.client.gui.components.toasts.ToastManager toasts(net.minecraft.client.Minecraft mc) {
		return mc.gui.toastManager();
	}

	public static net.minecraft.client.gui.components.ChatComponent chat(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.getChat();
	}

	public static net.minecraft.client.gui.components.BossHealthOverlay bossOverlay(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.getBossOverlay();
	}

	// F1's state (private in Hud)
	public static boolean hudHidden(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.isHidden();
	}

	public static void hudHidden(net.minecraft.client.Minecraft mc, boolean hidden) {
		try {
			var f = mc.gui.hud.getClass().getDeclaredField("isHidden");
			f.setAccessible(true);
			f.setBoolean(mc.gui.hud, hidden);
		} catch (ReflectiveOperationException ignored) {
		}
	}

	public static net.minecraft.network.protocol.game.ClientboundLoginPacket login(net.minecraft.network.protocol.game.ClientboundLoginPacket login, int id,
			net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spawn) {
		return new net.minecraft.network.protocol.game.ClientboundLoginPacket(id, login.hardcore(), login.levels(), login.maxPlayers(), login.chunkRadius(),
				login.simulationDistance(), login.reducedDebugInfo(), false, login.doLimitedCrafting(), spawn, login.onlineMode(), false);
	}

	public static net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket loginFinished(com.mojang.authlib.GameProfile profile) {
		return new net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket(profile, java.util.UUID.randomUUID());
	}
}
*///?} else if <26.4 {
/*public final class RewindCompat {

	private RewindCompat() {
	}

	public static net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spectator(net.minecraft.network.protocol.game.CommonPlayerSpawnInfo i) {
		return new net.minecraft.network.protocol.game.CommonPlayerSpawnInfo(i.dimensionType(), i.dimension(), i.seed(),
				net.minecraft.world.level.GameType.SPECTATOR, java.util.Optional.of(net.minecraft.world.level.GameType.SPECTATOR), i.isDebug(), i.isFlat(),
				i.lastDeathLocation(), i.portalCooldown(), i.seaLevel());
	}

	public static it.unimi.dsi.fastutil.ints.IntList removedIds(net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket p) {
		return p.entityIds();
	}

	public static int chunkX(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.x();
	}

	public static int chunkZ(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.z();
	}

	public static long dayTicks(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock) {
		return level.getOverworldClockTime();
	}

	// 26.3 has no tinyfd (SDL3): type the path instead
	public static String openPng() {
		return null;
	}

	public static int swing(net.minecraft.world.entity.LivingEntity e) {
		if (!e.isSwinging() || e.getCurrentSwing() == null) {
			return -1;
		}
		return e.getCurrentSwing().hand() == net.minecraft.world.InteractionHand.MAIN_HAND ? 0 : 3;
	}

	public static net.minecraft.client.gui.screens.Screen screen(net.minecraft.client.Minecraft mc) {
		return mc.gui.screen();
	}

	public static net.minecraft.client.Camera camera(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.mainCamera();
	}

	public static com.mojang.blaze3d.pipeline.RenderTarget renderTarget(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.mainRenderTarget();
	}

	public static net.minecraft.client.gui.components.toasts.ToastManager toasts(net.minecraft.client.Minecraft mc) {
		return mc.gui.toastManager();
	}

	public static net.minecraft.client.gui.components.ChatComponent chat(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.getChat();
	}

	public static net.minecraft.client.gui.components.BossHealthOverlay bossOverlay(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.getBossOverlay();
	}

	// F1's state (private in Hud)
	public static boolean hudHidden(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.isHidden();
	}

	public static void hudHidden(net.minecraft.client.Minecraft mc, boolean hidden) {
		try {
			var f = mc.gui.hud.getClass().getDeclaredField("isHidden");
			f.setAccessible(true);
			f.setBoolean(mc.gui.hud, hidden);
		} catch (ReflectiveOperationException ignored) {
		}
	}

	public static net.minecraft.network.protocol.game.ClientboundLoginPacket login(net.minecraft.network.protocol.game.ClientboundLoginPacket login, int id,
			net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spawn) {
		return new net.minecraft.network.protocol.game.ClientboundLoginPacket(id, login.hardcore(), login.levels(), login.maxPlayers(), login.chunkRadius(),
				login.simulationDistance(), login.reducedDebugInfo(), false, login.doLimitedCrafting(), spawn, login.onlineMode(), false);
	}

	public static net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket loginFinished(com.mojang.authlib.GameProfile profile) {
		return new net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket(profile, java.util.UUID.randomUUID());
	}
}
*///?} else {
/*public final class RewindCompat {

	private RewindCompat() {
	}

	public static net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spectator(net.minecraft.network.protocol.game.CommonPlayerSpawnInfo i) {
		return new net.minecraft.network.protocol.game.CommonPlayerSpawnInfo(i.dimensionType(), i.dimension(),
				net.minecraft.world.level.GameType.SPECTATOR, java.util.Optional.of(net.minecraft.world.level.GameType.SPECTATOR), i.isFlat(),
				i.lastDeathLocation(), i.portalCooldown(), i.seaLevel());
	}

	public static it.unimi.dsi.fastutil.ints.IntList removedIds(net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket p) {
		return p.entityIds();
	}

	public static int chunkX(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.x();
	}

	public static int chunkZ(net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket c) {
		return c.z();
	}

	public static long dayTicks(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock) {
		return level.getOverworldClockTime();
	}

	// 26.3 has no tinyfd (SDL3): type the path instead
	public static String openPng() {
		return null;
	}

	public static int swing(net.minecraft.world.entity.LivingEntity e) {
		if (!e.isSwinging() || e.getCurrentSwing() == null) {
			return -1;
		}
		return e.getCurrentSwing().hand() == net.minecraft.world.InteractionHand.MAIN_HAND ? 0 : 3;
	}

	public static net.minecraft.client.gui.screens.Screen screen(net.minecraft.client.Minecraft mc) {
		return mc.gui.screen();
	}

	public static net.minecraft.client.Camera camera(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.mainCamera();
	}

	public static com.mojang.blaze3d.pipeline.RenderTarget renderTarget(net.minecraft.client.Minecraft mc) {
		return mc.gameRenderer.mainRenderTarget();
	}

	public static net.minecraft.client.gui.components.toasts.ToastManager toasts(net.minecraft.client.Minecraft mc) {
		return mc.gui.toastManager();
	}

	public static net.minecraft.client.gui.components.ChatComponent chat(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.getChat();
	}

	public static net.minecraft.client.gui.components.BossHealthOverlay bossOverlay(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.getBossOverlay();
	}

	// F1's state (private in Hud)
	public static boolean hudHidden(net.minecraft.client.Minecraft mc) {
		return mc.gui.hud.isHidden();
	}

	public static void hudHidden(net.minecraft.client.Minecraft mc, boolean hidden) {
		try {
			var f = mc.gui.hud.getClass().getDeclaredField("isHidden");
			f.setAccessible(true);
			f.setBoolean(mc.gui.hud, hidden);
		} catch (ReflectiveOperationException ignored) {
		}
	}

	public static net.minecraft.network.protocol.game.ClientboundLoginPacket login(net.minecraft.network.protocol.game.ClientboundLoginPacket login, int id,
			net.minecraft.network.protocol.game.CommonPlayerSpawnInfo spawn) {
		return new net.minecraft.network.protocol.game.ClientboundLoginPacket(id, login.hardcore(), login.levels(), login.maxPlayers(), login.chunkRadius(),
				login.simulationDistance(), login.reducedDebugInfo(), false, login.doLimitedCrafting(), spawn, login.onlineMode(), false);
	}

	public static net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket loginFinished(com.mojang.authlib.GameProfile profile) {
		return new net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket(profile, java.util.UUID.randomUUID(), (byte) 0);
	}
}
*///?}

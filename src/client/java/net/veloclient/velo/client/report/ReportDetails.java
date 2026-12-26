package net.veloclient.velo.client.report;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.veloclient.velo.client.hud.FrameSampler;
import net.veloclient.velo.client.modules.performance.BackendReason;
import net.veloclient.velo.client.modules.performance.GpuHeldMeshes;
import net.veloclient.velo.client.modules.performance.GpuMeshesModule;
import net.veloclient.velo.client.modules.performance.HudCacheTuner;
import net.veloclient.velo.client.modules.performance.PerformanceBoostModule;
import net.veloclient.velo.client.modules.rendering.ShaderPackTerrain;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import net.veloclient.velo.client.util.ClientCompat;
import net.veloclient.velo.client.util.IrisPack;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.ModuleRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * The text Velo adds to every bug report by itself: the player's movement state, the held item, how the game is being
 * drawn, frame times and the session's events. Everything goes through {@link ReportScrubber}.
 */
public final class ReportDetails {

	private static final String[] RENDER_MODS = {"sodium", "sodium-extra", "iris", "vulkanmod", "nvidium", "immediatelyfast", "gnetum", "badoptimizations",
			"entityculling", "moreculling", "cull-fewer-leaves", "betterblockentities", "enhancedblockentities", "particle_core", "modernfix", "rescale",
			"ixeris", "distanthorizons", "entity_texture_features", "entity_model_features"};

	private ReportDetails() {
	}

	/** Call on the render thread. */
	public static String collect() {
		StringBuilder b = new StringBuilder("==== Velo diagnostics ====\n");
		section(b, "Player", ReportDetails::player);
		section(b, "Held item", ReportDetails::heldItem);
		section(b, "Frame times", ReportDetails::frames);
		section(b, "Options", GameOptionValues::all);
		section(b, "Graphics", ReportDetails::graphics);
		section(b, "GPU paths", ReportDetails::gpuPaths);
		section(b, "Performance modules", ReportDetails::performanceModules);
		section(b, "Resource packs", ReportDetails::packs);
		section(b, "Session events (oldest first)", () -> String.join("\n", SessionEvents.lines()));
		return ReportScrubber.clean(b.toString());
	}

	private static void section(StringBuilder b, String title, Callable<String> content) {
		String s;
		try {
			s = content.call();
		} catch (Throwable t) {
			// one unreadable part never costs the report
			s = "unreadable: " + t.getClass().getSimpleName();
		}
		b.append("\n-- ").append(title).append(" --\n").append(s == null || s.isEmpty() ? "none" : s).append('\n');
	}

	// ---- the player

	private static String player() {
		MinecraftClient client = MinecraftClient.getInstance();
		var player = client.player;
		if (player == null) {
			return "not in a world, screen " + SessionEvents.screenName(ClientCompat.currentScreen());
		}
		List<String> effects = new ArrayList<>();
		//? if <26.1 {
		Object mode = client.interactionManager == null ? null : client.interactionManager.getCurrentGameMode();
		var abilities = player.getAbilities();
		boolean flying = abilities.flying;
		boolean mayFly = abilities.allowFlying;
		var ridden = player.getVehicle();
		String vehicle = ridden == null ? "none" : String.valueOf(net.minecraft.registry.Registries.ENTITY_TYPE.getId(ridden.getType()));
		boolean sneaking = player.isSneaking();
		for (var effect : player.getStatusEffects()) {
			effects.add(effect.getEffectType().getKey().map(k -> k.getValue().toString()).orElse("?") + " " + (effect.getAmplifier() + 1));
		}
		//?} else {
		/*Object mode = client.gameMode == null ? null : client.gameMode.getPlayerMode();
		var abilities = player.getAbilities();
		boolean flying = abilities.flying;
		boolean mayFly = abilities.mayfly;
		var ridden = player.getVehicle();
		String vehicle = ridden == null ? "none" : String.valueOf(net.minecraft.world.entity.EntityType.getKey(ridden.getType()));
		boolean sneaking = player.isShiftKeyDown();
		for (var effect : player.getActiveEffects()) {
			effects.add(effect.getEffect().unwrapKey().map(k -> k.identifier().toString()).orElse("?") + " " + (effect.getAmplifier() + 1));
		}
		*///?}
		//? if <1.21.4 {
		/*double speed = player.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MOVEMENT_SPEED);
		*///?} else if <26.1 {
		double speed = player.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.MOVEMENT_SPEED);
		//?} else {
		/*double speed = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
		*///?}
		return "game mode " + (mode instanceof Enum<?> e ? e.name().toLowerCase(Locale.ROOT) : "?")
				+ ", flying " + yes(flying) + " (allowed " + yes(mayFly) + ")"
				+ ", sneaking " + yes(sneaking) + ", sprinting " + yes(player.isSprinting())
				+ "\nvehicle " + vehicle + ", movement speed " + Math.round(speed * 10000) / 10000.0 + " (normal 0.1, sprinting 0.13)"
				+ "\neffects " + (effects.isEmpty() ? "none" : String.join(", ", effects))
				+ "\nscreen " + SessionEvents.screenName(ClientCompat.currentScreen())
				+ "\nposition set by the server: " + SessionEvents.corrections();
	}

	private static String heldItem() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null) {
			return "none";
		}
		//? if <26.1 {
		return item("main hand", client.player.getMainHandStack()) + "\n" + item("off hand", client.player.getOffHandStack())
				+ "\nview " + client.options.getPerspective().name().toLowerCase(Locale.ROOT);
		//?} else {
		/*return item("main hand", client.player.getMainHandItem()) + "\n" + item("off hand", client.player.getOffhandItem())
				+ "\nview " + client.options.getCameraType().name().toLowerCase(Locale.ROOT);
		*///?}
	}

	private static String item(String hand, net.minecraft.item.ItemStack stack) {
		if (stack.isEmpty()) {
			return hand + ": empty";
		}
		//? if <26.1 {
		boolean enchanted = stack.hasEnchantments();
		boolean custom = stack.get(net.minecraft.component.DataComponentTypes.CUSTOM_MODEL_DATA) != null;
		//?} else {
		/*boolean enchanted = stack.isEnchanted();
		boolean custom = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA) != null;
		*///?}
		//? if <1.21.4 {
		/*Object model = null;
		*///?} else if <26.1 {
		Object model = stack.get(net.minecraft.component.DataComponentTypes.ITEM_MODEL);
		//?} else {
		/*Object model = stack.get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
		*///?}
		String id = net.veloclient.velo.client.pvp.PvpCompat.itemId(stack);
		boolean otherModel = model != null && !model.toString().equals(id);
		return hand + ": " + id + ", enchanted " + yes(enchanted) + ", custom model " + (otherModel ? "yes (" + model + ")" : yes(custom));
	}

	// ---- drawing

	private static String frames() {
		float[] worst = FrameTimes.worst();
		return (worst == null ? "" : String.format(Locale.ROOT, "longest frame of the last 60 s: %.1f ms, %d s ago%n", worst[0], (int) worst[1]))
				+ (FrameSampler.fps() == 0 ? "HUD frame times not measured yet" : String.format(Locale.ROOT, "in game: %d FPS, 1%% low %d FPS, typical frame %.1f ms",
						FrameSampler.fps(), FrameSampler.lowFps(), FrameSampler.typicalMs()));
	}

	private static String graphics() {
		BackendReason.Api api = BackendReason.current();
		StringBuilder b = new StringBuilder("graphics API ").append(api.backend());
		if (api.reason() != null && !api.reason().isEmpty()) {
			b.append(" (").append(api.reason()).append(')');
		}
		b.append(", shader pack ").append(shaderPack());
		b.append("\ndriver: ").append(net.veloclient.velo.client.util.GpuInfo.full());
		StringBuilder mods = new StringBuilder();
		// only what is there: the server tags a report by the mod names in it
		for (String id : RENDER_MODS) {
			FabricLoader.getInstance().getModContainer(id).ifPresent(mod ->
					mods.append(mods.isEmpty() ? "" : ", ").append(id).append(' ').append(mod.getMetadata().getVersion().getFriendlyString()));
		}
		b.append("\nrenderer mods: ").append(mods.isEmpty() ? "none" : mods);
		if (FabricLoader.getInstance().isModLoaded("gnetum")) {
			b.append("\nGnetum HUD cache ").append(HudCacheTuner.gnetumCaching() ? "on" : "off");
		}
		return b.toString();
	}

	private static String shaderPack() {
		if (VeloShadersModule.active()) {
			return "Velo Shaders";
		}
		if (IrisPack.inUse()) {
			return IrisPack.name() == null ? "on" : "on: " + SessionEvents.packName(IrisPack.name());
		}
		return ShaderPackTerrain.entities != null ? "on (Velo's Vulkan pack support)"
				: IrisPack.name() != null ? SessionEvents.packName(IrisPack.name()) + " (chosen, not drawing)" : "none";
	}

	private static String gpuPaths() {
		boolean turbo = PerformanceBoostModule.turbo;
		return "Velo Turbo " + (turbo ? "on" : "off")
				+ "\nitem meshes: " + (GpuHeldMeshes.supported() ? path("item meshes", "GpuHeldMeshes", GpuMeshesModule.active) : "not on this Minecraft version")
				+ "\nentities: " + path("entities", "GpuModelMeshes", PerformanceBoostModule.gpuEntities)
				+ "\nblock displays: " + path("block displays", "GpuBlockDisplays", PerformanceBoostModule.gpuBlockDisplays)
				+ "\nstatic displays: " + path("static displays", "StaticDisplays", true)
				+ "\nlabels: " + path("labels", "GpuTextMeshes", turbo && GpuMeshesModule.active)
				+ "\nparticles: " + path("particles", "GpuParticles", turbo && PerformanceBoostModule.gpuParticles)
				+ "\nmulti-core entity prep: " + path("multi-core entity prep", "ParallelExtract", PerformanceBoostModule.parallelExtract)
				+ "\nHUD canvas: " + (SessionEvents.gpuFailure("HUD canvas") != null ? path("HUD canvas", null, true) : PerformanceBoostModule.hudCanvas ? "on" : "off (setting)")
				+ "\ncosmetics: " + (SessionEvents.gpuFailure("cosmetics") != null ? path("cosmetics", null, true) : "no failure");
	}

	/** On, off or failed, and why. {@code wanted}: its settings say on. */
	private static String path(String name, String type, boolean wanted) {
		String failure = SessionEvents.gpuFailure(name);
		if (failure != null) {
			return "FAILED (" + failure + ")";
		}
		if (!wanted) {
			return "off (setting)";
		}
		if (!SessionEvents.worldSeen()) {
			return "not used yet";
		}
		if (IrisPack.inUse() || ShaderPackTerrain.entities != null) {
			return "off (shader pack)";
		}
		// Velo's own classes keep their names, so this is safe on every version; a missing field just says nothing
		if (Boolean.TRUE.equals(read(type, "KILL")) || Boolean.FALSE.equals(read(type, "ON"))) {
			return "off (default or start option)";
		}
		if (Boolean.TRUE.equals(read(type, "failed")) || Boolean.TRUE.equals(read(type, "broken"))) {
			return "FAILED";
		}
		if (Boolean.TRUE.equals(read(type, "packShaders"))) {
			return "off (a resource pack changes the core shaders)";
		}
		String reason = Objects.toString(read(type, "gateReason"), "") + Objects.toString(read(type, "offReason"), "");
		if (!reason.isEmpty()) {
			return "off (" + ReportScrubber.line(reason, 120) + ")";
		}
		return hasField(type, "gateReason") && read(type, "gateReason") == null ? "not used yet" : "on";
	}

	private static Class<?> type(String name) throws ClassNotFoundException {
		return Class.forName("net.veloclient.velo.client.modules.performance." + name);
	}

	private static boolean hasField(String type, String field) {
		try {
			type(type).getDeclaredField(field);
			return true;
		} catch (Throwable t) {
			return false;
		}
	}

	private static Object read(String type, String field) {
		try {
			var f = type(type).getDeclaredField(field);
			f.setAccessible(true);
			return f.get(null);
		} catch (Throwable t) {
			return null;
		}
	}

	private static String performanceModules() {
		StringBuilder b = new StringBuilder();
		for (Module module : ModuleRegistry.byCategory(ModuleCategory.PERFORMANCE)) {
			if (!module.isEnabled()) {
				continue;
			}
			b.append(b.isEmpty() ? "" : "\n").append(module.id());
			if (module instanceof PerformanceBoostModule boost) {
				b.append(" (").append(boost.telemetryPreset()).append(')');
			}
			if (module instanceof Configurable configurable) {
				List<String> values = new ArrayList<>();
				for (ConfigField field : configurable.configFields()) {
					try {
						String value = SettingValues.now(module, field);
						if (value != null) {
							values.add(value);
						}
					} catch (RuntimeException ignored) {
						// this one can't be read right now
					}
				}
				if (!values.isEmpty()) {
					b.append(": ").append(String.join(", ", values));
				}
			}
		}
		return b.toString();
	}

	private static String packs() {
		//? if <26.1 {
		Collection<String> ids = MinecraftClient.getInstance().getResourcePackManager().getEnabledIds();
		//?} else {
		/*Collection<String> ids = net.minecraft.client.Minecraft.getInstance().getResourcePackRepository().getSelectedIds();
		*///?}
		StringBuilder b = new StringBuilder();
		int shown = 0;
		for (String id : ids) {
			if (id.startsWith("fabric-")) {
				continue; // Fabric API's own parts, the same for everyone
			}
			if (++shown > 40) {
				b.append(", ...");
				break;
			}
			b.append(shown == 1 ? "" : ", ").append(ReportScrubber.line(id, 80));
		}
		return b.toString();
	}

	private static String yes(boolean b) {
		return b ? "yes" : "no";
	}
}

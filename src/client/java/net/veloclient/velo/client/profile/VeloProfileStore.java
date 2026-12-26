package net.veloclient.velo.client.profile;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.veloclient.velo.VeloClient;
import net.veloclient.velo.client.report.SessionEvents;
import net.veloclient.velo.client.hud.HudModule;
import net.veloclient.velo.module.Module;
import net.veloclient.velo.module.ModuleRegistry;
import net.veloclient.velo.profile.HudLayoutEntry;
import net.veloclient.velo.profile.ModuleStateStore;
import net.veloclient.velo.profile.VeloProfile;
import net.veloclient.velo.profile.VeloProfileManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client-side glue between {@link VeloProfileManager}'s plain-data
 * {@link VeloProfile} snapshots and this mod's actual live state (module
 * settings plus each {@link HudModule}'s screen position/scale) - kept out
 * of the common sourceset since {@code HudPosition}/{@code HudModule} are
 * client-only types.
 */
public final class VeloProfileStore {

	private static boolean deferredLoadArmed;

	private VeloProfileStore() {
	}

	public static VeloProfile captureCurrent(String name) {
		Map<String, HudLayoutEntry> hudLayout = new LinkedHashMap<>();
		for (HudModule hud : layoutElements()) {
			var pos = hud.position();
			hudLayout.put(hud.id(), new HudLayoutEntry(pos.xFraction(), pos.yFraction(), pos.scale(), pos.placed(), pos.card(),
					pos.card() == null ? null : pos.cardOrder(), pos.card() == null ? null : pos.cardColumn()));
		}
		return new VeloProfile(name, ModuleStateStore.captureAll(), hudLayout);
	}

	public static void applyToLive(VeloProfile profile) {
		SessionEvents.profileStarts();
		try {
			apply(profile);
		} finally {
			SessionEvents.profileApplied(ModuleStateStore.captureAll());
		}
	}

	private static void apply(VeloProfile profile) {
		ModuleStateStore.applyAll(profile.moduleStates());
		for (HudModule hud : layoutElements()) {
			HudLayoutEntry entry = profile.hudLayout().get(hud.id());
			if (entry != null) {
				boolean placed = entry.placed() != null ? entry.placed()
						: !hud.position().isDefault(entry.xFraction(), entry.yFraction());
				hud.position().set(entry.xFraction(), entry.yFraction());
				hud.position().setScale(entry.scale());
				hud.position().setPlaced(placed);
				hud.position().setCard(entry.card(), entry.cardOrder() == null ? 0 : entry.cardOrder(), entry.cardColumn() != null && entry.cardColumn());
			}
		}
	}

	/** Every HUD element with a saved position: HUD modules plus the Better F3 panels. */
	private static java.util.List<HudModule> layoutElements() {
		java.util.List<HudModule> list = new java.util.ArrayList<>();
		for (Module module : ModuleRegistry.all()) {
			if (module instanceof HudModule hud) {
				list.add(hud);
			}
			if (module instanceof net.veloclient.velo.client.modules.debug.BetterF3Module f3) {
				list.addAll(f3.allPanels());
			}
		}
		return list;
	}

	/** Saves the current live state as the active profile - call after any settings/HUD-layout change made through the UI. */
	public static void saveActive() {
		if (System.getProperty("velo.screenshotTour") != null) {
			return; // the dev screenshot tour shares ~/.velo-client with the real game - never persist its demo state
		}
		String name = VeloProfileManager.activeName();
		// captured here (the live modules), written on a background thread
		VeloProfile now = captureCurrent(name);
		SessionEvents.settingsSaved(now.moduleStates());
		VeloProfileManager.saveLater(now);
	}

	/**
	 * Loading the active profile has to wait until the client is past its
	 * own startup sequence - applying a saved "enabled" state this early
	 * calls straight into a module's {@code onEnable()}, and several of
	 * those touch systems (the sound engine, the world renderer) that don't
	 * exist yet during mod init. A one-shot tick listener is the same
	 * pattern already used elsewhere in this codebase for exactly that
	 * class of problem.
	 */
	private static boolean deferredLoadDone;

	/** Every module and HUD element as it ships (captured at startup, before the saved profile was applied). */
	private static VeloProfile defaults;

	/** Puts every module, setting and HUD position of the active profile back to how Velo ships; false if not ready yet. */
	public static boolean resetActiveToDefaults() {
		if (defaults == null) {
			return false;
		}
		applyToLive(defaults);
		saveActive();
		return true;
	}

	public static void loadActiveDeferred() {
		if (deferredLoadArmed) {
			return;
		}
		deferredLoadArmed = true;
		// Fabric API's Event<T> has no unregister - a "have we already
		// fired" guard inside the listener is the standard way to make a
		// registration effectively one-shot instead.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (deferredLoadDone) {
				return;
			}
			deferredLoadDone = true;
			// Before any saved profile is applied every module is still as it ships: that's what "Reset to defaults" restores.
			defaults = captureCurrent("defaults");
			net.veloclient.velo.profile.ModuleStateStore.startingUp(true);
			try {
				String name = VeloProfileManager.activeName();
				VeloProfileManager.loadByName(name).ifPresentOrElse(
						VeloProfileStore::applyToLive,
						() -> {
							VeloClient.LOGGER.info("No saved profile named '{}' yet - starting with module defaults.", name);
							SessionEvents.settingsSaved(defaults.moduleStates());
						});
				// Modules that are on by default and stayed on never went through setEnabled's off->on
				// transition, so their startup (onEnable) still has to run - now that the client is up.
				for (Module module : ModuleRegistry.all()) {
					if (module instanceof net.veloclient.velo.module.AbstractModule abstractModule) {
						abstractModule.startIfEnabled();
					}
				}
			} finally {
				net.veloclient.velo.profile.ModuleStateStore.startingUp(false);
			}
		});
	}
}

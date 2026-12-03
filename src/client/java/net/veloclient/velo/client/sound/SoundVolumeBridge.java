package net.veloclient.velo.client.sound;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every game call Sound Volume makes (one place, per version): the list of sound events the game knows (vanilla, mods and
 * resource packs), their subtitles, a preview player, and re-applying volumes to sounds that are already playing.
 */
public final class SoundVolumeBridge {

	/** One sound event: id like "minecraft:weather.rain", its friendly name and translated subtitle ("" if none). */
	public record Entry(String id, String name, String subtitle, SoundVolumes.Group group, String search) {
	}

	/** Game identifiers by id string, for the preview. */
	private static final Map<String, Object> IDS = new HashMap<>();
	private static Object previewing;

	private SoundVolumeBridge() {
	}

	/** Every sound event the game has loaded right now, sorted by group then name. Render thread. */
	public static List<Entry> list() {
		List<Entry> out = new ArrayList<>();
		IDS.clear();
		try {
			//? if <26.1 {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getSoundManager();
			for (var key : manager.getKeys()) {
				var set = manager.get(key);
				var sub = set == null ? null : set.getSubtitle();
				add(out, key.toString(), key, sub == null ? "" : sub.getString());
			}
			//?} else {
			/*var manager = net.minecraft.client.Minecraft.getInstance().getSoundManager();
			for (var key : manager.getAvailableSounds()) {
				var set = manager.getSoundEvent(key);
				var sub = set == null ? null : set.getSubtitle();
				add(out, key.toString(), key, sub == null ? "" : sub.getString());
			}
			*///?}
		} catch (RuntimeException ignored) {
			// Sound system not ready (reloading): whatever was listed.
		}
		out.sort(Comparator.comparing((Entry e) -> e.group().ordinal()).thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
		return out;
	}

	private static void add(List<Entry> out, String id, Object key, String subtitle) {
		IDS.put(id, key);
		String name = SoundVolumes.friendlyName(id);
		SoundVolumes.Group group = SoundVolumes.groupOf(id);
		String search = (name + " " + id + " " + subtitle + " " + group.label).toLowerCase(java.util.Locale.ROOT);
		out.add(new Entry(id, name, subtitle, group, search));
	}

	/** Plays {@code id} once as an interface sound - Sound Volume's own value applies to it like to any other sound. */
	public static void preview(String id) {
		stopPreview();
		Object key = IDS.get(id);
		if (key == null) {
			return;
		}
		try {
			//? if <1.21.11 {
			/*var event = net.minecraft.sound.SoundEvent.of((net.minecraft.util.Identifier) key);
			var instance = net.minecraft.client.sound.PositionedSoundInstance.master(event, 1f, 1f);
			net.minecraft.client.MinecraftClient.getInstance().getSoundManager().play(instance);
			*///?} else if <26.1 {
			var event = net.minecraft.sound.SoundEvent.of((net.minecraft.util.Identifier) key);
			var instance = net.minecraft.client.sound.PositionedSoundInstance.ui(event, 1f, 1f);
			net.minecraft.client.MinecraftClient.getInstance().getSoundManager().play(instance);
			//?} else {
			/*var event = net.minecraft.sounds.SoundEvent.createVariableRangeEvent((net.minecraft.resources.Identifier) key);
			var instance = net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(event, 1f, 1f);
			net.minecraft.client.Minecraft.getInstance().getSoundManager().play(instance);
			*///?}
			previewing = instance;
		} catch (RuntimeException ignored) {
			// Nothing to play.
		}
	}

	/** Whether the last preview is still playing. */
	public static boolean previewPlaying() {
		Object instance = previewing;
		if (instance == null) {
			return false;
		}
		try {
			//? if <26.1 {
			return net.minecraft.client.MinecraftClient.getInstance().getSoundManager().isPlaying((net.minecraft.client.sound.SoundInstance) instance);
			//?} else {
			/*return net.minecraft.client.Minecraft.getInstance().getSoundManager().isActive((net.minecraft.client.resources.sounds.SoundInstance) instance);
			*///?}
		} catch (RuntimeException e) {
			return false;
		}
	}

	public static void stopPreview() {
		Object instance = previewing;
		previewing = null;
		if (instance == null) {
			return;
		}
		try {
			//? if <26.1 {
			net.minecraft.client.MinecraftClient.getInstance().getSoundManager().stop((net.minecraft.client.sound.SoundInstance) instance);
			//?} else {
			/*net.minecraft.client.Minecraft.getInstance().getSoundManager().stop((net.minecraft.client.resources.sounds.SoundInstance) instance);
			*///?}
		} catch (RuntimeException ignored) {
			// Already gone.
		}
	}

	/** Re-applies the volumes to every sound that's playing right now (music, rain...), like moving a vanilla slider does. */
	public static void refreshPlaying() {
		try {
			//? if <1.21.5 {
			/*// 1.21.1 refreshes every playing sound for any category but the master one.
			net.minecraft.client.MinecraftClient.getInstance().getSoundManager().updateSoundVolume(net.minecraft.sound.SoundCategory.MUSIC, 1f);
			*///?} else if <1.21.11 {
			/*var manager = net.minecraft.client.MinecraftClient.getInstance().getSoundManager();
			for (var category : net.minecraft.sound.SoundCategory.values()) {
				if (category != net.minecraft.sound.SoundCategory.MASTER) {
					manager.updateSoundVolume(category);
				}
			}
			*///?} else if <26.1 {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getSoundManager();
			for (var category : net.minecraft.sound.SoundCategory.values()) {
				if (category != net.minecraft.sound.SoundCategory.MASTER) {
					manager.refreshSoundVolumes(category);
				}
			}
			//?} else {
			/*var manager = net.minecraft.client.Minecraft.getInstance().getSoundManager();
			for (var source : net.minecraft.sounds.SoundSource.values()) {
				if (source != net.minecraft.sounds.SoundSource.MASTER) {
					manager.refreshCategoryVolume(source);
				}
			}
			*///?}
		} catch (RuntimeException ignored) {
			// Sound system restarting - the next sounds pick the values up anyway.
		}
	}
}

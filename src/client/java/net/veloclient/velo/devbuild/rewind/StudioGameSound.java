package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.SoundInstance;
//? if <26.1 {
import net.minecraft.client.sound.TickableSoundInstance;
//?} else {
/*import net.minecraft.client.resources.sounds.TickableSoundInstance;
*///?}
import net.veloclient.velo.devbuild.rewind.studio.StudioMixer;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The game's own sounds in an export: it renders slower or faster than it plays, so the speakers are no use. Every sound
 * the game starts is played here on the video's clock instead (distance, direction and pitch as the game does it).
 */
public final class StudioGameSound {

	private record Wave(short[] data, int channels, int rate) {
		int frames() {
			return data.length / channels;
		}
	}

	private static final class Playing {
		SoundInstance sound;
		Wave wave;
		double at;
		float range;
	}

	private static final Map<String, Wave> WAVES = new HashMap<>();
	private static final List<Playing> LIST = new ArrayList<>();
	private static int lastTick = -1;

	private StudioGameSound() {
	}

	static void clear() {
		LIST.clear();
		WAVES.clear();
		lastTick = -1;
	}

	/** From the game's sound system, before it plays one; true = it is taken care of. */
	public static boolean play(SoundInstance s) {
		if (!StudioExport.active()) {
			return false;
		}
		try {
			MinecraftClient mc = MinecraftClient.getInstance();
			//? if <26.1 {
			if (RewindPlayer.seeking || s.getCategory() == net.minecraft.sound.SoundCategory.MUSIC || s.getSoundSet(mc.getSoundManager()) == null) {
				return true;
			}
			var file = s.getSound().getLocation();
			//?} else {
			/*if (RewindPlayer.seeking || s.getSource() == net.minecraft.sounds.SoundSource.MUSIC || !known(s, mc)) {
				return true;
			}
			var file = s.getSound().getPath();
			*///?}
			Wave w = wave(file);
			if (w != null && LIST.size() < 128) {
				Playing p = new Playing();
				p.sound = s;
				p.wave = w;
				//? if <26.1 {
				p.range = Math.max(s.getVolume(), 1) * s.getSound().getAttenuation();
				//?} else {
				/*p.range = Math.max(s.getVolume(), 1) * s.getSound().getAttenuationDistance();
				*///?}
				LIST.add(p);
			}
		} catch (Exception e) {
			Studio.LOG.debug("Rewind Studio: a sound is missing in the export", e);
		}
		return true;
	}

	private static Wave wave(net.minecraft.util.Identifier file) throws Exception {
		String key = file.toString();
		if (WAVES.containsKey(key)) {
			return WAVES.get(key);
		}
		Wave w = null;
		var res = MinecraftClient.getInstance().getResourceManager().getResource(file);
		if (res.isPresent()) {
			byte[] bytes;
			//? if <26.1 {
			try (var in = res.get().getInputStream()) {
			//?} else {
			/*try (var in = res.get().open()) {
			*///?}
				bytes = in.readAllBytes();
			}
			ByteBuffer ogg = org.lwjgl.system.MemoryUtil.memAlloc(bytes.length);
			try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
				ogg.put(bytes).flip();
				var channels = stack.mallocInt(1);
				var rate = stack.mallocInt(1);
				ShortBuffer pcm = org.lwjgl.stb.STBVorbis.stb_vorbis_decode_memory(ogg, channels, rate);
				if (pcm != null) {
					short[] data = new short[pcm.remaining()];
					pcm.get(0, data); // (absolute: free() takes the address at the position)
					org.lwjgl.system.libc.LibCStdlib.free(pcm);
					w = new Wave(data, channels.get(0), rate.get(0));
				}
			} finally {
				org.lwjgl.system.MemoryUtil.memFree(ogg);
			}
		}
		WAVES.put(key, w);
		return w;
	}

	/** Adds {@code n} stereo frames; {@code speed}: how fast the world runs (0.5 = half). */
	static void mix(float[] out, int n, double speed, int tick) {
		int ticks = lastTick < 0 ? 0 : Math.max(0, Math.min(10, tick - lastTick));
		lastTick = tick;
		for (Iterator<Playing> it = LIST.iterator(); it.hasNext(); ) {
			Playing p = it.next();
			SoundInstance s = p.sound;
			if (s instanceof TickableSoundInstance moving) {
				for (int k = 0; k < ticks; k++) {
					moving.tick();
				}
				//? if <26.1 {
				boolean over = moving.isDone();
				//?} else {
				/*boolean over = moving.isStopped();
				*///?}
				if (over) {
					it.remove();
					continue;
				}
			}
			float volume = Math.max(0, Math.min(1, s.getVolume()));
			double gl = volume;
			double gr = volume;
			//? if <26.1 {
			boolean fades = s.getAttenuationType() == SoundInstance.AttenuationType.LINEAR;
			boolean loop = s.isRepeatable();
			//?} else {
			/*boolean fades = s.getAttenuation() == SoundInstance.Attenuation.LINEAR;
			boolean loop = s.isLooping();
			*///?}
			double dx = s.getX() - (s.isRelative() ? 0 : RewindSound.camX);
			double dy = s.getY() - (s.isRelative() ? 0 : RewindSound.camY);
			double dz = s.getZ() - (s.isRelative() ? 0 : RewindSound.camZ);
			double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (fades) {
				double fade = Math.max(0, 1 - d / Math.max(0.01, p.range));
				gl *= fade;
				gr *= fade;
			}
			if (p.wave.channels() == 1 && d > 0.3 && !s.isRelative()) {
				double side = (dx * -Math.cos(RewindSound.camYaw) + dz * -Math.sin(RewindSound.camYaw)) / d;
				double angle = (side * 0.8 + 1) * Math.PI / 4;
				gl *= Math.cos(angle) * Math.sqrt(2);
				gr *= Math.sin(angle) * Math.sqrt(2);
			}
			// (a method reference: the build renames .getPitch( for entities)
			java.util.function.ToDoubleFunction<SoundInstance> pitch = SoundInstance::getPitch;
			double step = Math.max(0.5, Math.min(2, pitch.applyAsDouble(s))) * speed * p.wave.rate() / StudioMixer.RATE;
			int frames = p.wave.frames();
			int right = p.wave.channels() > 1 ? 1 : 0;
			boolean done = frames < 2;
			for (int k = 0; k < n && !done; k++) {
				int i = (int) p.at;
				if (i >= frames - 1) {
					if (!loop) {
						done = true;
						break;
					}
					p.at %= frames - 1;
					i = (int) p.at;
				}
				double w = p.at - i;
				int a = i * p.wave.channels();
				int b = a + p.wave.channels();
				out[k * 2] += (float) ((p.wave.data()[a] * (1 - w) + p.wave.data()[b] * w) / 32768 * gl);
				out[k * 2 + 1] += (float) ((p.wave.data()[a + right] * (1 - w) + p.wave.data()[b + right] * w) / 32768 * gr);
				p.at += step;
			}
			if (done) {
				it.remove();
			}
		}
	}

	//? if >=26.4 {
	/*private static boolean known(net.minecraft.client.resources.sounds.SoundInstance s, net.minecraft.client.Minecraft mc) {
		return s.resolveAndSelectSound(mc.getSoundManager());
	}
	*///?} else if >=26.3 {
	/*private static boolean known(net.minecraft.client.resources.sounds.SoundInstance s, net.minecraft.client.Minecraft mc) {
		return s.getOrResolve(mc.getSoundManager()) != null;
	}
	*///?} else if >=26.1 {
	/*private static boolean known(net.minecraft.client.resources.sounds.SoundInstance s, net.minecraft.client.Minecraft mc) {
		return s.resolve(mc.getSoundManager()) != null;
	}
	*///?}
}
//?}

package net.veloclient.launcher.sandbox;

import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.spi.MixerProvider;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Runs the real Java mixer thread (ChipAudio.mixLoop) into a fake sound line, which is a javax.sound mixer provider,
 * and records the bytes. The events of a script are applied between two blocks, so the run is deterministic; the
 * Rust side (examples/gate_audio.rs mix) does the same. Usage: MixGate script.txt out.raw
 */
public class MixGate extends MixerProvider {
	static final Mixer.Info INFO = new Mixer.Info("velogate", "velo", "gate", "1") {
	};
	static ChipAudio audio;
	static final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
	static final CountDownLatch go = new CountDownLatch(1);
	static final CountDownLatch done = new CountDownLatch(1);
	static List<String> script;
	static int block;

	@Override
	public Mixer.Info[] getMixerInfo() {
		return new Mixer.Info[] {INFO};
	}

	@Override
	public Mixer getMixer(Mixer.Info info) {
		return (Mixer) Proxy.newProxyInstance(MixGate.class.getClassLoader(), new Class<?>[] {Mixer.class}, (p, m, a) -> switch (m.getName()) {
			case "getMixerInfo" -> INFO;
			case "isLineSupported" -> true;
			case "getMaxLines" -> -1;
			case "getLine" -> line();
			case "getSourceLineInfo", "getTargetLineInfo" -> new javax.sound.sampled.Line.Info[0];
			case "hashCode" -> 1;
			case "equals" -> p == a[0];
			case "toString" -> "velogate";
			default -> null;
		});
	}

	static SourceDataLine line() {
		return (SourceDataLine) Proxy.newProxyInstance(MixGate.class.getClassLoader(), new Class<?>[] {SourceDataLine.class}, (p, m, a) -> {
			switch (m.getName()) {
				case "start" -> go.await();
				case "write" -> {
					bytes.write((byte[]) a[0], (int) a[1], (int) a[2]);
					events(++block);
					return a[2];
				}
				case "close" -> done.countDown();
				case "hashCode" -> {
					return 2;
				}
				case "equals" -> {
					return p == a[0];
				}
				default -> {
				}
			}
			return m.getReturnType() == boolean.class ? false : m.getReturnType() == int.class ? 0 : null;
		});
	}

	static Object get(String name) throws Exception {
		Field f = ChipAudio.class.getDeclaredField(name);
		f.setAccessible(true);
		return f.get(audio);
	}

	/** The script lines "<block> <what> <args>" of this block. */
	static void events(int at) throws Exception {
		for (String line : script) {
			String[] p = line.split(" ");
			if (p.length < 2 || Integer.parseInt(p[0]) != at) {
				continue;
			}
			switch (p[1]) {
				case "play" -> audio.play(p[2], Float.parseFloat(p[3]), Double.parseDouble(p[4]));
				case "music" -> {
					boolean changes = !p[2].equals(get("track"));
					audio.music(p[2]);
					// composed on a helper thread: wait until it has been handed over
					for (int i = 0; changes && get("pendingMusic") == null; i++) {
						if (i > 3000) {
							throw new IllegalStateException("no music " + p[2]);
						}
						Thread.sleep(5);
					}
				}
				case "musicvolume" -> audio.musicVolume = Float.parseFloat(p[2]);
				case "sfxvolume" -> audio.sfxVolume = Float.parseFloat(p[2]);
				case "musicon" -> audio.musicOn = p[2].equals("1");
				case "sfxon" -> audio.sfxOn = p[2].equals("1");
				case "stop" -> audio.stop();
				default -> throw new IllegalArgumentException(line);
			}
		}
	}

	public static void main(String[] args) throws Exception {
		script = Files.readAllLines(Path.of(args[0]));
		audio = new ChipAudio();
		audio.start();
		events(0);
		go.countDown();
		if (!done.await(120, java.util.concurrent.TimeUnit.SECONDS)) {
			throw new IllegalStateException("the script never stopped the mixer (block " + block + ")");
		}
		try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(Path.of(args[1])))) {
			out.write(bytes.toByteArray());
		}
		System.out.println("mixed " + block + " blocks");
		System.exit(0);
	}
}

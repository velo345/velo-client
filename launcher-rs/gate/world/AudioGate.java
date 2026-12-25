package net.veloclient.launcher.sandbox;

import java.io.DataOutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes every sound effect and every music track the Java synth makes (raw big-endian floats) for the Rust side. */
public class AudioGate {
	static final String[] EFFECTS = {"jump", "land", "step", "dig", "break", "place", "pickup", "swing", "hit", "hurt", "mobdie", "craft", "click", "open",
			"close", "death", "hop", "bat", "eat", "turn", "move", "rotate", "drop", "clear", "gameover", "whoosh", "level", "bow", "fire", "orb", "teleport",
			"crumble", "unseal", "roar", "telegraph", "slam", "volley", "erupt", "summon", "dive", "chest", "lever", "rune", "rune_wrong", "potion", "equip",
			"clank", "shatter", "vent", "talk", "trade", "gate", "victory", "nothing"};
	static final String[] TRACKS = {"forest", "world", "ash", "frost", "cave", "crypt", "dungeon", "foundry", "spire", "boss0", "boss1", "boss2", "snake", "blocks"};

	public static void main(String[] args) throws Exception {
		Path dir = Path.of(args[0]);
		Files.createDirectories(dir);
		Method effect = ChipAudio.class.getDeclaredMethod("effect", String.class);
		effect.setAccessible(true);
		Method compose = ChipAudio.class.getDeclaredMethod("compose", String.class);
		compose.setAccessible(true);
		for (String name : EFFECTS) {
			write(dir.resolve("fx-" + name + ".f32"), (float[]) effect.invoke(null, name));
		}
		for (String name : TRACKS) {
			write(dir.resolve("music-" + name + ".f32"), (float[]) compose.invoke(null, name));
		}
	}

	static void write(Path file, float[] data) throws Exception {
		try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))) {
			if (data == null) {
				out.writeInt(-1);
				return;
			}
			out.writeInt(data.length);
			for (float f : data) {
				out.writeFloat(f);
			}
		}
	}
}

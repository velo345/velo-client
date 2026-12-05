package net.veloclient.velo.client.social;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.gui.widget.VeloDraw;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.UUID;

/**
 * The voice-chat ring around a player's head in party lists (pause menu, Friends > Party). Voice lives in its own
 * feature ({@code net.veloclient.velo.client.voice.VoiceState}); it's looked up once by name, so this compiles and
 * merges with or without it - absent, every head simply gets no ring.
 */
public final class VoiceRing {

	private static final MethodHandle RING_COLOR;
	private static final MethodHandle LEVEL;

	static {
		MethodHandle ring = null;
		MethodHandle level = null;
		try {
			Class<?> state = Class.forName("net.veloclient.velo.client.voice.VoiceState");
			MethodHandles.Lookup lookup = MethodHandles.publicLookup();
			ring = lookup.findStatic(state, "ringColor", MethodType.methodType(int.class, UUID.class));
			level = lookup.findStatic(state, "level", MethodType.methodType(float.class, UUID.class));
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			// no voice chat in this build
		}
		RING_COLOR = ring;
		LEVEL = level;
	}

	private VoiceRing() {
	}

	/** Draws the ring (and the speaking glow) around a {@code size} px head at x, y; nothing without voice. */
	public static void draw(DrawContext context, String uuid, int x, int y, int size) {
		if (RING_COLOR == null) {
			return;
		}
		UUID id = parse(uuid);
		if (id == null) {
			return;
		}
		int color;
		float level = 0f;
		try {
			color = (int) RING_COLOR.invokeExact(id);
			if (LEVEL != null) {
				level = (float) LEVEL.invokeExact(id);
			}
		} catch (Throwable t) {
			return;
		}
		if (color == 0) {
			return;
		}
		if (level > 0.02f) {
			// the louder, the wider and brighter the glow
			int spread = 1 + Math.round(Math.min(1f, level) * 2f);
			int alpha = Math.round(0x30 + 0x50 * Math.min(1f, level));
			VeloDraw.strokeRounded(context, x - 1 - spread, y - 1 - spread, size + 2 + spread * 2, size + 2 + spread * 2, 3 + spread, 1f + spread,
					(alpha << 24) | (color & 0xFFFFFF));
		}
		VeloDraw.strokeRounded(context, x - 1, y - 1, size + 2, size + 2, 3, 1f, color);
	}

	private static UUID parse(String uuid) {
		if (uuid == null) {
			return null;
		}
		String hex = uuid.replace("-", "");
		if (hex.length() != 32) {
			return null;
		}
		try {
			return new UUID(Long.parseUnsignedLong(hex.substring(0, 16), 16), Long.parseUnsignedLong(hex.substring(16), 16));
		} catch (NumberFormatException e) {
			return null;
		}
	}
}

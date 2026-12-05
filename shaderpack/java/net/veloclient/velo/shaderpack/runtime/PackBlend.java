package net.veloclient.velo.shaderpack.runtime;

import java.util.Locale;
import java.util.Optional;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.platform.BlendFactor;

import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * The pack's {@code blend.<program>[.colortex<n>] = off | <src> <dst> <srcAlpha> <dstAlpha>} overrides for geometry programs.
 * Packs that pack data into their G-buffers turn blending off there (a blend would mix the packed bits); others ask for
 * their own factors. The per-buffer key wins over the program's.
 */
final class PackBlend {

	private PackBlend() {
	}

	/** null: the pack says nothing (keep the game's blend); empty: off; else the pack's blend. */
	static Optional<BlendFunction> override(LoadedPack pack, String program, int buffer) {
		String v = buffer >= 0 ? pack.properties.get("blend." + program + ".colortex" + buffer) : null;
		if (v == null) {
			v = pack.properties.get("blend." + program);
		}
		if (v == null) {
			return null;
		}
		String[] f = v.trim().split("\\s+");
		if (f.length == 1 && f[0].equalsIgnoreCase("off")) {
			return Optional.empty();
		}
		if (f.length != 4) {
			return null;
		}
		try {
			return Optional.of(new BlendFunction(factor(f[0]), factor(f[1]), factor(f[2]), factor(f[3])));
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static BlendFactor factor(String name) {
		return BlendFactor.valueOf(name.toUpperCase(Locale.ROOT));
	}
}

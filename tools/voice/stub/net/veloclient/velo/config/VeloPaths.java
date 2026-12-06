package net.veloclient.velo.config;

import java.nio.file.Path;

/** Offline bench stub: no config folder (set -Dvelo.bench.config=dir to test live reload). */
public final class VeloPaths {
	public static Path config() {
		return Path.of(System.getProperty("velo.bench.config", "/nonexistent-velo-config"));
	}
}

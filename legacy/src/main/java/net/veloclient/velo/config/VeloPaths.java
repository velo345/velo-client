package net.veloclient.velo.config;

import java.nio.file.Path;

/** The Velo folder, for the sources shared with the modern mod. */
public final class VeloPaths {

	private VeloPaths() {
	}

	public static Path root() {
		return net.veloclient.legacy.VeloPaths.root();
	}
}

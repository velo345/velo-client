package net.veloclient.velo;

import net.veloclient.legacy.VeloLegacy;
import org.apache.logging.log4j.Logger;

/** What the clip sources shared with the modern mod need of its main class (its logger). */
public final class VeloClient {

	public static final Logger LOGGER = VeloLegacy.LOGGER;

	private VeloClient() {
	}
}

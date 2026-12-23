package net.veloclient.velo.client.modules.qol;

/** Counts accepted particles in the current network window. A zero count spawns one. */
final class ParticleBudget {
	private long used;

	void reset() {
		used = 0;
	}

	boolean accept(int count, double packetLimit, double windowLimit) {
		if (count < 0 || count > packetLimit) {
			return false;
		}
		int cost = Math.max(1, count);
		if (used + cost > windowLimit) {
			return false;
		}
		used += cost;
		return true;
	}
}

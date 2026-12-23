package net.veloclient.velo.client.modules.qol;

/** Counts accepted particles in the current network window. A zero count spawns one. */
final class ParticleBudget {
	private long used;
	private long pending;

	void beginPacket() {
		pending = 0;
	}

	void commitPacket() {
		used += pending;
		pending = 0;
	}

	void reset() {
		used = pending = 0;
	}

	boolean accept(int count, double packetLimit, double windowLimit) {
		if (count < 0 || count > packetLimit) {
			return false;
		}
		int cost = Math.max(1, count);
		if (used + pending + cost > windowLimit) {
			return false;
		}
		pending += cost;
		return true;
	}
}

package net.veloclient.velo.module;

/**
 * Velo Client is for Minecraft accounts that own the game. When the game runs on an offline ("cracked") session every
 * module is off and stays off; the game itself keeps running as plain Minecraft. The client decides (AccountCheck) and
 * calls {@link #set}; modules ask {@link #blocked()} before they switch on.
 */
public final class AccountGate {

	private static volatile boolean offline;

	private AccountGate() {
	}

	public static boolean blocked() {
		return offline;
	}

	/** Returns true when the state changed. Turning it on switches every running module off. */
	public static synchronized boolean set(boolean isOffline) {
		if (isOffline == offline) {
			return false;
		}
		offline = isOffline;
		if (isOffline) {
			for (Module module : ModuleRegistry.all()) {
				if (module.isEnabled()) {
					module.setEnabled(false);
				}
			}
		}
		return true;
	}
}

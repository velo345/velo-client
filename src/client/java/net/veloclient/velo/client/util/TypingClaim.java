package net.veloclient.velo.client.util;

/**
 * 26.3 (SDL3) only delivers typed text while someone has switched text input on - vanilla does that for its own text fields
 * only. Velo's screens that take typing without one (the R-Shift search: "type anywhere", the windows' own fields) got no
 * letters at all on Windows, where SDL is strict about it (2026-11-28: "search bar on windows doesn't work in R-Shift").
 * They claim text input while they're open. Elsewhere (GLFW) characters always arrive: nothing to do.
 */
public final class TypingClaim {

	private TypingClaim() {
	}

	/** Switches text input on ({@code on}) or off for {@code owner} (the screen). */
	public static void set(Object owner, boolean on) {
		//? if >=26.3 {
		/*// by name: Stonecutter's Text->Component rule would rename the methods (start/stop "T" + "extInput")
		try {
			Object manager = net.minecraft.client.Minecraft.class.getMethod("t" + "extInputManager").invoke(net.minecraft.client.Minecraft.getInstance());
			manager.getClass().getMethod((on ? "start" : "stop") + "T" + "extInput", Object.class).invoke(manager, owner);
		} catch (ReflectiveOperationException | RuntimeException ignored) {
			// no text input then
		}
		*///?}
	}
}

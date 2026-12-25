package net.veloclient.velo.client.modules.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Velo Turbo - the per-particle frustum check when the Particle Core mod is installed (the launcher's performance set
 * has it). With its default culling setting ("aggressive") that mod's wrapper around the frustum call only passes the
 * call on - but through a boxed argument array, an Operation object and two bridge calls for every particle in every
 * frame (profiled: ~8% of the render thread with 9k particles on screen). While that is all it would do, Velo asks the
 * frustum itself and keeps the mod's one other rule (particles it blacklisted always count as visible). Everything is
 * looked up by reflection once, and any surprise (another version, a third mod hooking the same method, the mod's
 * setting changed) puts the mod's own wrapper back in charge. Off with {@code -Dvelo.noParticleCoreBypass=true}.
 */
public final class ParticleCoreBridge {

	private static final boolean OFF = Boolean.getBoolean("velo.noParticleCoreBypass");
	private static final boolean AB = net.veloclient.velo.client.util.PerfAB.listed("pcore");
	// mods whose merged handlers may sit in the particle group's extract method without making the bypass unsafe
	private static final java.util.Set<String> KNOWN = java.util.Set.of("particle_core", "velo-client");
	private static final Pattern HANDLER = Pattern.compile("^[A-Za-z]+\\$[a-z]{3}\\d{3}\\$([^$]+)\\$");

	/** True for the frame being extracted when Velo's own check may replace the mod's pass-through wrapper. */
	public static boolean bypass;
	private static boolean checked;
	private static boolean usable;
	private static Object config;
	private static Method getImpl;
	private static Method passCull;

	private ParticleCoreBridge() {
	}

	/** Once per particle extraction pass (QuadParticleGroup.extractRenderState head). */
	public static void beginFrame(Class<?> group) {
		if (OFF || AB && net.veloclient.velo.client.util.PerfAB.offPhase) {
			bypass = false;
			return;
		}
		if (!checked) {
			checked = true;
			usable = init(group);
		}
		if (!usable) {
			bypass = false;
			return;
		}
		try {
			bypass = (boolean) passCull.invoke(getImpl.invoke(config));
		} catch (ReflectiveOperationException | RuntimeException e) {
			usable = false;
			bypass = false;
		}
	}

	/** The mod's "never cull this particle" flag. */
	public static boolean blacklisted(Object particle) {
		try {
			return (boolean) Holder.BLACKLISTED.invokeExact(particle);
		} catch (Throwable t) {
			return false;
		}
	}

	private static long compared;
	private static long mismatches;

	/** Dev check ({@code -Dvelo.particleCullVerify=true}): Velo's answer against the mod's own wrapper chain. */
	public static void verified(boolean velo, boolean mod) {
		compared++;
		if (velo != mod) {
			mismatches++;
		}
		if (compared == 1000 || compared % 100000 == 0) {
			net.veloclient.velo.VeloClient.LOGGER.info("[Turbo] particle cull verify: {} particles checked, {} different answers", compared, mismatches);
		}
	}

	private static boolean init(Class<?> group) {
		try {
			ClassLoader loader = ParticleCoreBridge.class.getClassLoader();
			Class<?> pcConfig = Class.forName("me.fzzyhmstrs.particle_core.PcConfig", false, loader);
			config = pcConfig.getField("INSTANCE").get(null);
			getImpl = pcConfig.getMethod("getImpl");
			passCull = getImpl.getReturnType().getMethod("passParticleCull");
			if (!Holder.OK) {
				return false;
			}
			// only Particle Core and Velo itself may have hooks in the group: a third mod's wrapper on the same call would be skipped too
			for (Method m : group.getDeclaredMethods()) {
				Matcher matcher = HANDLER.matcher(m.getName());
				if (matcher.find() && !KNOWN.contains(matcher.group(1))) {
					net.veloclient.velo.VeloClient.LOGGER.info("[Turbo] particle culling stays with the mods' own wrappers ({} hooks the particle group)", matcher.group(1));
					return false;
				}
			}
			net.veloclient.velo.VeloClient.LOGGER.info("[Turbo] particle culling: Velo's direct frustum check replaces Particle Core's pass-through wrapper");
			return true;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return false;
		}
	}

	private static final class Holder {
		static final boolean OK;
		static final MethodHandle BLACKLISTED;

		static {
			MethodHandle handle = null;
			try {
				Class<?> flag = Class.forName("me.fzzyhmstrs.particle_core.interfaces.FrustumBlacklisted", false, ParticleCoreBridge.class.getClassLoader());
				handle = MethodHandles.publicLookup().findVirtual(flag, "particle_core_isBlacklisted", MethodType.methodType(boolean.class))
						.asType(MethodType.methodType(boolean.class, Object.class));
			} catch (ReflectiveOperationException | LinkageError e) {
				handle = null;
			}
			OK = handle != null;
			BLACKLISTED = handle != null ? handle : MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class);
		}
	}
}

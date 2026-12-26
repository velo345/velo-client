package net.veloclient.velo.client.util;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Whether Iris is drawing with a shader pack right now. Having Iris installed changes nothing while no pack is on, so Velo's
 * GPU paths ask this instead (every time: a pack can be switched on mid-game).
 */
public final class IrisPack {

	private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");
	private static final MethodHandle IN_USE = find();
	private static final MethodHandle NAME = findName();

	private IrisPack() {
	}

	/** True with a pack on - and, to stay safe, with an Iris that can't be asked. */
	public static boolean inUse() {
		if (!IRIS) {
			return false;
		}
		if (IN_USE == null) {
			return true;
		}
		try {
			return (boolean) IN_USE.invokeExact();
		} catch (Throwable t) {
			return true;
		}
	}

	/** The pack chosen in Iris, null for none or an Iris that doesn't say. */
	public static String name() {
		if (NAME == null) {
			return null;
		}
		try {
			String name = (String) NAME.invokeExact();
			return "(off)".equals(name) ? null : name;
		} catch (Throwable t) {
			return null;
		}
	}

	private static MethodHandle findName() {
		if (!IRIS) {
			return null;
		}
		try {
			return MethodHandles.publicLookup().findStatic(Class.forName("net.irisshaders.iris.Iris"), "getCurrentPackName",
					MethodType.methodType(String.class));
		} catch (Throwable t) {
			return null;
		}
	}

	private static MethodHandle find() {
		if (!IRIS) {
			return null;
		}
		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			return MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class))
					.bindTo(api.getMethod("getInstance").invoke(null));
		} catch (Throwable t) {
			return null;
		}
	}
}

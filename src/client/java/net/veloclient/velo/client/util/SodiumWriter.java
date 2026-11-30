package net.veloclient.velo.client.util;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Sodium's VertexBufferWriter, found by name at runtime: Sodium 0.9.3-beta.5 renamed {@code tryOf} / {@code push} to
 * {@code sodium$tryOf} / {@code sodium$push}, and a mixin compiled against the old names crashed every 26.3 player
 * (NoSuchMethodError) as soon as particles showed up. Either name works here; when neither exists the direct write just
 * turns itself off and vanilla draws the particles.
 */
public final class SodiumWriter {

	private static final String CLASS = "net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter";
	private static volatile boolean failed;

	private SodiumWriter() {
	}

	/** Looked up once, in final fields: the JIT then inlines the calls (a plain static field it has to load each time). */
	private static final class Api {
		static final MethodHandle TRY_OF;
		static final MethodHandle PUSH;

		static {
			MethodHandle tryOf = null;
			MethodHandle push = null;
			try {
				Class<?> writer = Class.forName(CLASS);
				MethodHandles.Lookup lookup = MethodHandles.publicLookup();
				for (java.lang.reflect.Method m : writer.getMethods()) {
					String n = m.getName();
					if ((n.equals("tryOf") || n.equals("sodium$tryOf")) && m.getParameterCount() == 1
							&& java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
						tryOf = lookup.unreflect(m).asType(MethodType.methodType(Object.class, Object.class));
					} else if ((n.equals("push") || n.equals("sodium$push")) && m.getParameterCount() == 4
							&& !java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
						push = lookup.unreflect(m).asType(
								MethodType.methodType(void.class, Object.class, Object.class, long.class, int.class, Object.class));
					}
				}
			} catch (Throwable ignored) {
				// no Sodium, or no such API: the direct write stays off
			}
			TRY_OF = tryOf != null && push != null ? tryOf : null;
			PUSH = push;
		}
	}

	/** The writer for {@code consumer}, or null (not a Sodium buffer, or this Sodium has no such API). */
	public static Object tryOf(Object consumer) {
		if (Api.TRY_OF == null || failed) {
			return null;
		}
		try {
			return (Object) Api.TRY_OF.invokeExact(consumer);
		} catch (Throwable t) {
			failed = true;
			return null;
		}
	}

	/** Pushes {@code count} vertices from {@code ptr}; false when it failed (the caller then stops using it). */
	public static boolean push(Object writer, Object stack, long ptr, int count, Object format) {
		try {
			Api.PUSH.invokeExact(writer, stack, ptr, count, format);
			return true;
		} catch (Throwable t) {
			failed = true;
			return false;
		}
	}
}

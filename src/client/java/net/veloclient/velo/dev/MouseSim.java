package net.veloclient.velo.dev;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;

/**
 * Dev-only (screenshot tour): real mouse input through the game's own GLFW callbacks (cursor, buttons, wheel), so a
 * scripted drag goes the same way as the player's hand - every mixin, the dense-window mapping and the screen's handlers.
 * Coordinates are in the current screen's units (a dense Velo window's own).
 */
public final class MouseSim {

	private MouseSim() {
	}

	private static Object client() {
		return net.minecraft.client.MinecraftClient.getInstance();
	}

	private static Object mouse() throws ReflectiveOperationException {
		for (Class<?> c = client().getClass(); c != null; c = c.getSuperclass()) {
			for (Field f : c.getDeclaredFields()) {
				String n = f.getType().getSimpleName();
				if (n.equals("Mouse") || n.equals("MouseHandler")) {
					f.setAccessible(true);
					return f.get(client());
				}
			}
		}
		throw new NoSuchFieldException("mouse");
	}

	private static long handle() throws ReflectiveOperationException {
		Object window = client().getClass().getMethod("getWindow").invoke(client());
		for (String name : new String[] {"getHandle", "handle"}) {
			try {
				return (long) window.getClass().getMethod(name).invoke(window);
			} catch (NoSuchMethodException ignored) {
				// other mappings
			}
		}
		throw new NoSuchMethodException("window handle");
	}

	private static Method find(Object target, int params, String... names) {
		for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
			for (Method m : c.getDeclaredMethods()) {
				for (String n : names) {
					if (m.getName().equals(n) && m.getParameterCount() == params) {
						m.setAccessible(true);
						return m;
					}
				}
			}
		}
		return null;
	}

	/** Raw window pixels for a point in the screen's units. */
	private static double raw(double units) {
		return units * net.veloclient.velo.client.gui.window.DenseGui.effectiveScale();
	}

	public static void move(double x, double y) {
		try {
			Object mouse = mouse();
			find(mouse, 3, "onCursorPos", "onMove").invoke(mouse, handle(), raw(x), raw(y));
		} catch (Exception e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("[mousesim] move failed", e);
		}
	}

	/** Left button down (true) or up (false) where the cursor is. */
	public static void button(boolean down) {
		try {
			Object mouse = mouse();
			int action = down ? 1 : 0;
			Method m = find(mouse, 4, "onMouseButton");
			if (m != null) {   // 1.21.1-1.21.8: (window, button, action, mods)
				m.invoke(mouse, handle(), 0, action, 0);
				return;
			}
			m = find(mouse, 3, "onMouseButton", "onButton");
			Class<?> input = m.getParameterTypes()[1];
			RecordComponent[] parts = input.getRecordComponents();
			Class<?>[] types = new Class<?>[parts.length];
			Object[] values = new Object[parts.length];
			for (int i = 0; i < parts.length; i++) {
				types[i] = parts[i].getType();
				values[i] = 0;   // button 0 (left), no modifiers
			}
			var ctor = input.getDeclaredConstructor(types);
			ctor.setAccessible(true);
			m.invoke(mouse, handle(), ctor.newInstance(values), action);
		} catch (Exception e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("[mousesim] button failed", e);
		}
	}

	/** Wheel notches (positive = up / towards the top of a list). */
	public static void wheel(double notches) {
		try {
			Object mouse = mouse();
			find(mouse, 3, "onMouseScroll", "onScroll").invoke(mouse, handle(), 0.0, notches);
		} catch (Exception e) {
			net.veloclient.velo.VeloClient.LOGGER.warn("[mousesim] wheel failed", e);
		}
	}
}

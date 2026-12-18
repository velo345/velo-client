package net.veloclient.velo.client.util;

import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Which mixins change a class - what Velo's safety checks ask before they take over a piece of the game that another mod
 * might have changed. {@code ClassInfo.getAppliedMixins()} stays empty outside Mixin's debug mode, so those checks let
 * every mod through (found 2026-12-09); the mixins registered for the class are read directly.
 *
 * <p>Interface mixins are left out: on a class, Mixin only allows them to add accessors and invokers, which change nothing.
 */
public final class MixinTargets {

	private MixinTargets() {
	}

	public static Collection<IMixinInfo> of(ClassInfo target) {
		Set<IMixinInfo> all = new LinkedHashSet<>(target.getAppliedMixins());
		try {
			var field = ClassInfo.class.getDeclaredField("mixins");
			field.setAccessible(true);
			for (Object mixin : (Collection<?>) field.get(target)) {
				all.add((IMixinInfo) mixin);
			}
		} catch (Throwable ignored) {
			// another Mixin version: only what it reports itself
		}
		Collection<IMixinInfo> out = new ArrayList<>(all.size());
		for (IMixinInfo mixin : all) {
			if (!onlyAccessors(mixin.getClassName())) {
				out.add(mixin);
			}
		}
		return out;
	}

	/** An interface mixin: it can only add accessors / invokers to its target, nothing runs. */
	public static boolean onlyAccessors(String mixin) {
		try {
			ClassInfo info = ClassInfo.forName(mixin.replace('.', '/'));
			return info != null && info.isInterface();
		} catch (Throwable t) {
			return false;
		}
	}
}

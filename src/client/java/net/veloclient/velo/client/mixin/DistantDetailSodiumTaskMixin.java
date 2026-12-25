package net.veloclient.velo.client.mixin;

import net.veloclient.velo.client.modules.performance.DistantDetailModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Detail with Sodium: tells the module which section a chunk-builder thread is meshing, so the block-state and
 * lighting hooks know whether it is a far one. The task's section field is "render" up to Sodium 0.8 and "section" from
 * 0.9, so it is found once by type name (no Sodium classes needed to compile; same code for every Sodium version).
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask", remap = false)
public abstract class DistantDetailSodiumTaskMixin {

	@Unique
	private static java.lang.invoke.MethodHandle velo$section;
	@Unique
	private static java.lang.invoke.MethodHandle velo$x;
	@Unique
	private static java.lang.invoke.MethodHandle velo$y;
	@Unique
	private static java.lang.invoke.MethodHandle velo$z;
	@Unique
	private static boolean velo$failed;

	@Inject(method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
			at = @At("HEAD"), remap = false, require = 0)
	private void velo$begin(CallbackInfoReturnable<Object> cir) {
		if (!DistantDetailModule.terrainOn() || velo$failed) {
			DistantDetailModule.endSection();
			return;
		}
		try {
			if (velo$section == null) {
				velo$resolve();
			}
			Object section = velo$section.invoke((Object) this);
			DistantDetailModule.beginSection((int) velo$x.invoke(section), (int) velo$y.invoke(section), (int) velo$z.invoke(section));
		} catch (Throwable e) {
			velo$failed = true;
			DistantDetailModule.endSection();
			net.veloclient.velo.VeloClient.LOGGER.warn("Distant Detail: Sodium's section could not be read - far terrain stays as it is", e);
		}
	}

	@Inject(method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
			at = @At("RETURN"), remap = false, require = 0)
	private void velo$end(CallbackInfoReturnable<Object> cir) {
		DistantDetailModule.endSection(cir.getReturnValue() != null); // null: cancelled, the old mesh stays
	}

	@Unique
	private static synchronized void velo$resolve() throws ReflectiveOperationException {
		if (velo$section != null) {
			return;
		}
		Class<?> task = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderTask");
		Class<?> renderSection = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSection");
		java.lang.reflect.Field field = null;
		for (java.lang.reflect.Field f : task.getDeclaredFields()) {
			if (f.getType() == renderSection) {
				field = f;
			}
		}
		if (field == null) {
			throw new NoSuchFieldException("RenderSection field of ChunkBuilderTask");
		}
		field.setAccessible(true);
		var lookup = java.lang.invoke.MethodHandles.lookup();
		var asInt = java.lang.invoke.MethodType.methodType(int.class, Object.class);
		velo$x = lookup.unreflect(renderSection.getMethod("getChunkX")).asType(asInt);
		velo$y = lookup.unreflect(renderSection.getMethod("getChunkY")).asType(asInt);
		velo$z = lookup.unreflect(renderSection.getMethod("getChunkZ")).asType(asInt);
		velo$section = lookup.unreflectGetter(field).asType(java.lang.invoke.MethodType.methodType(Object.class, Object.class));
	}
}

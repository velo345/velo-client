package net.veloclient.velo.shaderpack.runtime;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntFunction;

import org.joml.Vector4f;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;

import net.veloclient.velo.shaderpack.LoadedPack;

/**
 * The pack's custom images (image.<name>: 2D or 3D, fixed or screen-relative size), written by programs as storage
 * images and read by their sampler name; and colorimg<n>, the storage view of colortex<n>.
 */
final class PackImages {
	private record Entry(LoadedPack.Image def, GpuFormat format, GpuTexture texture, GpuTextureView view) {
	}

	private final LoadedPack pack;
	private final IntFunction<GpuTextureView> colortex;
	private final Map<String, Entry> byName = new HashMap<>();
	private final Map<String, Entry> bySampler = new HashMap<>();
	private int width = -1;
	private int height = -1;

	/** @param colortex the current view of colortex<n> (for colorimg<n>) */
	PackImages(LoadedPack pack, IntFunction<GpuTextureView> colortex) {
		this.pack = pack;
		this.colortex = colortex;
	}

	boolean any() {
		return !pack.images.isEmpty();
	}

	/** (Re)creates the images; screen-relative ones follow the screen size. */
	void ensure(int screenW, int screenH) {
		if (screenW == width && screenH == height) {
			return;
		}
		boolean first = width < 0;
		width = screenW;
		height = screenH;
		for (LoadedPack.Image im : pack.images) {
			if (!first && !im.relative()) {
				continue;
			}
			Entry old = byName.remove(im.name());
			if (old != null) {
				bySampler.remove(im.sampler());
				old.view.close();
				old.texture.close();
			}
			GpuFormat format = PackFormats.gpuFormat(im.internalFormat().toUpperCase(Locale.ROOT));
			int w = im.relative() ? Math.max(1, Math.round(screenW * im.width())) : (int) im.width();
			int h = im.relative() ? Math.max(1, Math.round(screenH * im.height())) : (int) im.height();
			int d = Math.max(1, im.depth());
			GpuTexture t = PackVk.createTexture("Velo shader pack image " + im.name(), format, w, h, d, true, 0);
			GpuTextureView v = RenderSystem.getDevice().createTextureView(t);
			RenderSystem.getDevice().createCommandEncoder().clearColorTexture(t, new Vector4f(0f));
			Entry e = new Entry(im, format, t, v);
			byName.put(im.name(), e);
			bySampler.put(im.sampler(), e);
		}
	}

	/** Images with clear=true start every frame at zero. */
	void clearForFrame() {
		for (Entry e : byName.values()) {
			if (e.def.clear()) {
				RenderSystem.getDevice().createCommandEncoder().clearColorTexture(e.texture, new Vector4f(0f));
			}
		}
	}

	/** The storage view for a pack image name (custom image or colorimg<n>). */
	GpuTextureView storageView(String name) {
		Entry e = byName.get(name);
		if (e != null) {
			return e.view;
		}
		if (name.startsWith("colorimg")) {
			return colortex.apply(Integer.parseInt(name.substring(8)));
		}
		throw new IllegalStateException("no image " + name);
	}

	/** The view a sampler of that name reads (a custom image's sampler name), or null. */
	GpuTextureView samplerView(String samplerName) {
		Entry e = bySampler.get(samplerName);
		return e == null ? null : e.view;
	}

	GpuFormat samplerFormat(String samplerName) {
		Entry e = bySampler.get(samplerName);
		return e == null ? GpuFormat.RGBA8_UNORM : e.format;
	}

	void close() {
		for (Entry e : byName.values()) {
			e.view.close();
			e.texture.close();
		}
		byName.clear();
		bySampler.clear();
	}
}

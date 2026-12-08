package net.veloclient.velo.vk;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.texture.NativeImage;

/**
 * The Vulkan side of the places {@code EssentialPatch} sends here. Essential's own types are reached by reflection: it is
 * not something this compiles against. Everything runs on the render thread, like the OpenGL code it stands in for.
 */
public final class VkEssential {

	/** Texture numbers Essential asked for, and back. Numbers start far above anything a real driver hands out. */
	private static final Map<GpuTexture, Integer> NUMBERS = new IdentityHashMap<>();
	private static final Map<Integer, GpuTexture> TEXTURES = new HashMap<>();
	private static final Map<GpuTexture, GpuTextureView> VIEWS = new IdentityHashMap<>();
	private static final Map<String, Method> METHODS = new HashMap<>();
	private static int next = 1 << 24;
	private static int sweepAt = 256;
	private static GpuTexture blank;

	private VkEssential() {
	}

	// ---------------------------------------------------------------- texture numbers

	public static int id(Object texture) {
		if (texture instanceof GlTexture gl) {
			return gl.getGlId();
		}
		Integer number = NUMBERS.get((GpuTexture) texture);
		if (number == null) {
			sweep();
			number = next++;
			NUMBERS.put((GpuTexture) texture, number);
			TEXTURES.put(number, (GpuTexture) texture);
		}
		return number;
	}

	/** Essential wraps a number back into an OpenGL texture object: hand out the texture the number stands for. */
	public static GpuTextureView view(GpuDevice device, GpuTexture texture) {
		if (VkBoot.device() == null || !(texture instanceof GlTexture gl)) {
			return device.createTextureView(texture);
		}
		GpuTexture real = TEXTURES.get(gl.getGlId());
		if (real == null || real.isClosed()) {
			if (blank == null) {
				blank = device.createTexture("Velo Essential blank", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
						TextureFormat.RGBA8, 1, 1, 1, 1);
			}
			real = blank;
		}
		GpuTextureView view = VIEWS.get(real);
		if (view == null || view.isClosed()) {
			view = device.createTextureView(real);
			VIEWS.put(real, view);
		}
		return view;
	}

	private static void sweep() {
		if (NUMBERS.size() < sweepAt) {
			return;
		}
		NUMBERS.keySet().removeIf(GpuTexture::isClosed);
		TEXTURES.values().removeIf(GpuTexture::isClosed);
		VIEWS.entrySet().removeIf(entry -> {
			if (!entry.getKey().isClosed()) {
				return false;
			}
			entry.getValue().close();
			return true;
		});
		sweepAt = Math.max(256, NUMBERS.size() * 2);
	}

	// ---------------------------------------------------------------- Essential's textures (gg.essential.util)

	public static void copyFrom(Object self, Iterable<?> operations) {
		GpuTexture target = ofEssential(self);
		for (Object operation : operations) {
			GpuTexture source = ofEssential(get(operation, "getSrc"));
			encoder().copyTextureToTexture(source, target, 0, number(operation, "getDestX"), number(operation, "getDestY"),
					number(operation, "getSrcX"), number(operation, "getSrcY"), number(operation, "getWidth"), number(operation, "getHeight"));
		}
	}

	public static void clearColor(Object self, int color) {
		try {
			Class<?> type = Class.forName("gg.essential.model.util.Color", false, self.getClass().getClassLoader());
			int[] rgba = new int[4];
			for (int i = 0; i < 4; i++) {
				rgba[i] = (byte) type.getMethod("get" + "RGBA".charAt(i) + "-w2LRezQ", int.class).invoke(null, color) & 0xFF;
			}
			encoder().clearColorTexture(ofEssential(self), rgba[3] << 24 | rgba[0] << 16 | rgba[1] << 8 | rgba[2]);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	public static void clearDepth(Object self, float depth) {
		encoder().clearDepthTexture(ofEssential(self), depth);
	}

	public static Object readPixelColors(Object self, int x, int y, int width, int height) {
		ByteBuffer pixels = read(ofEssential(self), x, y, width, height);
		try {
			Constructor<?> bitmap = Class.forName("gg.essential.util.GpuTextureImpl$ByteBufferBitmap", true, self.getClass().getClassLoader())
					.getDeclaredConstructor(int.class, int.class, ByteBuffer.class);
			bitmap.setAccessible(true);
			return bitmap.newInstance(width, height, pixels);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	public static FloatBuffer readPixelDepths(Object self, int x, int y, int width, int height) {
		return read(ofEssential(self), x, y, width, height).asFloatBuffer();
	}

	/** Four bytes a pixel, colour or depth. Waits for the card, as glReadPixels does. */
	private static ByteBuffer read(GpuTexture texture, int x, int y, int width, int height) {
		ByteBuffer out = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
		try (GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Velo Essential read",
				GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) width * height * 4)) {
			CommandEncoder encoder = encoder();
			encoder.copyTextureToBuffer(texture, buffer, 0, () -> {
			}, 0, x, y, width, height);
			try (GpuFence fence = encoder.createFence()) {
				fence.awaitCompletion(1_000_000_000L);
			}
			try (GpuBuffer.MappedView view = encoder.mapBuffer(buffer, true, false)) {
				out.put(view.data());
			}
		}
		return out.flip();
	}

	/** A downscaled screenshot into its texture. */
	public static void upload(Object self, Object image) {
		GpuTexture texture = (GpuTexture) get(self, "getGlTexture");
		encoder().writeToTexture(texture, (ByteBuffer) get(image, "prepareDirectBuffer"), NativeImage.Format.RGBA, 0, 0, 0, 0,
				number(self, "getImageWidth"), number(self, "getImageHeight"));
	}

	// ---------------------------------------------------------------- UniversalCraft's device

	public static void copyBufferToTexture(Object self, Object slice, int sourceX, int sourceY, int rowPixels, int imageHeight,
			Object texture, int x, int y, int width, int height, int level, int layer) {
		GpuTexture target = ofUniversal(texture);
		int texel = target.getFormat().pixelSize();
		long offset = (long) get(slice, "getOffset") + ((long) sourceY * rowPixels + sourceX) * texel;
		GpuBuffer buffer = (GpuBuffer) get(get(slice, "getBuffer"), "getMc");
		VkBoot.device().copyBufferToTexture(buffer, offset, rowPixels, target, level, x, y, width, height);
	}

	public static void clearArea(Object self, Object texture, Object area, Object color) {
		GpuTexture target = ofUniversal(texture);
		int argb = channel(color, "getAlpha") << 24 | channel(color, "getRed") << 16 | channel(color, "getGreen") << 8
				| channel(color, "getBlue");
		encoder().clearColorTexture(target, argb);
	}

	public static void clearDepthArea(Object self, Object texture, Object area, double depth) {
		encoder().clearDepthTexture(ofUniversal(texture), depth);
	}

	private static int channel(Object color, String getter) {
		return Math.round(Math.clamp(((Number) get(color, getter)).floatValue(), 0f, 1f) * 255f);
	}

	/** {@code withDrawFramebuffer}: there is no framebuffer to bind, the block just runs. */
	public static Object run(Object self, Object color, Object depth, Object block) {
		return get(block, "invoke");
	}

	public static TextureFormat format(Object universalFormat) {
		return switch ((int) get(universalFormat, "getInternalFormat")) {
			case 0x8229, 0x1903 -> TextureFormat.RED8; // GL_R8, GL_RED
			case 0x1902, 0x81A5, 0x81A6, 0x81A7, 0x8CAC -> TextureFormat.DEPTH32;
			default -> TextureFormat.RGBA8;
		};
	}

	public static int maxTextureSize(Object self, Object format) {
		return RenderSystem.getDevice().getMaxTextureSize();
	}

	// ---------------------------------------------------------------- reflection

	private static CommandEncoder encoder() {
		return RenderSystem.getDevice().createCommandEncoder();
	}

	private static GpuTexture ofEssential(Object texture) {
		return ofUniversal(get(texture, "getUc"));
	}

	private static GpuTexture ofUniversal(Object texture) {
		return (GpuTexture) get(texture, "getMc");
	}

	private static int number(Object target, String getter) {
		return (int) get(target, getter);
	}

	/** Calls a method without arguments. */
	private static Object get(Object target, String name) {
		try {
			String key = target.getClass().getName() + '#' + name;
			Method method = METHODS.get(key);
			if (method == null) {
				method = target.getClass().getMethod(name);
				method.setAccessible(true);
				METHODS.put(key, method);
			}
			return method.invoke(target);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Essential changed: " + target.getClass().getName() + "." + name, e);
		}
	}
}

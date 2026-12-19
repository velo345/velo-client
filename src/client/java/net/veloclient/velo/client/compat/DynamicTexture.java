package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.function.Supplier;

/^*
 * 26.4 removed vanilla's DynamicTexture/AbstractTexture (textures are TextureHandles registered through providers now).
 * This is the same class with the same methods, so the rest of the client keeps its code: a CPU image that is
 * re-uploaded on upload(), registered through {@link TextureCompat#register}.
 ^/
public class DynamicTexture implements net.minecraft.client.renderer.texture.TextureHandle, AutoCloseable {
	protected GpuTexture texture;
	protected GpuTextureView textureView;
	protected GpuSampler sampler;
	private NativeImage pixels;

	public DynamicTexture(Supplier<String> label, NativeImage pixels) {
		this.pixels = pixels;
		create(label);
		upload();
	}

	public DynamicTexture(String label, int width, int height, boolean zero) {
		this(() -> label, width, height, zero);
	}

	public DynamicTexture(Supplier<String> label, int width, int height, boolean zero) {
		this.pixels = new NativeImage(width, height, zero);
		create(label);
	}

	private void create(Supplier<String> label) {
		var device = RenderSystem.getDevice();
		texture = device.createTexture(label, 5, GpuFormat.RGBA8_UNORM, pixels.getWidth(), pixels.getHeight(), 1, 1);
		sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
		textureView = device.createTextureView(texture);
	}

	public void upload() {
		if (pixels != null && texture != null && !texture.isClosed()) {
			pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture);
		}
	}

	public NativeImage getPixels() {
		return pixels;
	}

	public void setPixels(NativeImage image) {
		if (pixels != null) {
			pixels.close();
		}
		pixels = image;
	}

	public GpuTexture getTexture() {
		return texture;
	}

	public GpuTextureView getTextureView() {
		return textureView;
	}

	public GpuSampler getSampler() {
		return sampler;
	}

	@Override
	public GpuTextureView textureView() {
		return textureView;
	}

	@Override
	public GpuSampler sampler() {
		return sampler;
	}

	@Override
	public void clos\u0065() {
		onClose();
	}

	/^* Stonecutter renames close() in sources, so callers may end up here. ^/
	public void onClose() {
		if (pixels != null) {
			pixels.close();
			pixels = null;
		}
		if (textureView != null) {
			textureView.close();
			textureView = null;
		}
		if (texture != null) {
			texture.close();
			texture = null;
		}
	}
}
*///?}

package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;

/^* 26.4: textures are registered as providers around a TextureHandle; this keeps the old register(id, texture) call. ^/
public final class TextureCompat {
	private TextureCompat() {
	}

	public static void registerFq(Identifier id, TextureHandle handle) {
		register(id, handle);
	}

	public static void registerMc(Identifier id, TextureHandle handle) {
		register(id, handle);
	}

	public static void registerTx(Identifier id, TextureHandle handle) {
		register(id, handle);
	}

	public static void registerClient(Identifier id, TextureHandle handle) {
		register(id, handle);
	}

	public static void register(Identifier id, TextureHandle handle) {
		Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(handle, (id2, path) -> { }));
	}
}
*///?}

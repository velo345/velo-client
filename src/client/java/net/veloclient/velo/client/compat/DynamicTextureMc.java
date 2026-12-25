package net.veloclient.velo.client.compat;

//? if >=26.4 {
/*import java.util.function.Supplier;

/^* Stand-in for vanilla's removed Mojmap DynamicTexture (the build maps its literal name here). ^/
public class DynamicTextureMc extends DynamicTexture {
	public DynamicTextureMc(Supplier<String> label, com.mojang.blaze3d.platform.NativeImage pixels) {
		super(label, pixels);
	}

	public DynamicTextureMc(String label, int width, int height, boolean zero) {
		super(label, width, height, zero);
	}

	public DynamicTextureMc(Supplier<String> label, int width, int height, boolean zero) {
		super(label, width, height, zero);
	}
}
*///?}

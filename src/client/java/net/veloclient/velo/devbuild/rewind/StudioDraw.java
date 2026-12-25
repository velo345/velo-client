package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;
import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Puts the studio's own shapes and pictures into the world. They go through the game's queue, so shader packs light them and give them shadows. */
final class StudioDraw {

	/** Closed, lit surfaces. */
	static final int SOLID = 0;
	/** Lit, with soft edges. */
	static final int SOFT = 1;
	/** With soft edges, bright by itself. */
	static final int SHINING = 2;
	/** Light and shade laid over the world: keeps every faint pixel and never hides what is behind. */
	static final int EYES = 3;

	private static final Map<String, StudioPass.Picture> PICTURES = new HashMap<>();
	private static final Map<String, Identifier> IDS = new HashMap<>();
	private static int made;

	private StudioDraw() {
	}

	/** {@code mesh}: already where it belongs, seen from the camera. */
	static void mesh(Object queue, StudioMesh mesh, String picture, int layer, int light) {
		if (mesh.empty() || picture == null) {
			return;
		}
		Identifier id = Identifier.of(picture);
		//? if <26.1 {
		var type = switch (layer) {
			case SOLID -> net.minecraft.client.render.RenderLayers.entityCutoutNoCull(id);
			case SOFT -> net.minecraft.client.render.RenderLayers.entityTranslucent(id);
			case SHINING -> net.minecraft.client.render.RenderLayers.entityTranslucentEmissive(id);
			default -> net.minecraft.client.render.RenderLayers.eyes(id);
		};
		((net.minecraft.client.render.command.OrderedRenderCommandQueue) queue).submitCustom(new net.minecraft.client.util.math.MatrixStack(), type,
				(entry, consumer) -> mesh.each((x, y, z, color, u, v, nx, ny, nz) ->
						consumer.vertex(x, y, z, color, u, v, net.minecraft.client.render.OverlayTexture.DEFAULT_UV, light, nx, ny, nz)));
		//?} else {
		/*var type = switch (layer) {
			case SOLID -> net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(id);
			case SOFT -> net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucent(id);
			case SHINING -> net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucentEmissive(id);
			default -> net.minecraft.client.renderer.rendertype.RenderTypes.eyes(id);
		};
		((net.minecraft.client.renderer.SubmitNodeCollector) queue).submitCustomGeometry(new com.mojang.blaze3d.vertex.PoseStack(), type,
				(entry, consumer) -> mesh.each((x, y, z, color, u, v, nx, ny, nz) ->
						consumer.addVertex(x, y, z, color, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, light, nx, ny, nz)));
		*///?}
	}

	/** Keeps a picture for the world under a name; the id it is drawn with. */
	static String picture(String key, BufferedImage image) {
		StudioPass.Picture p = PICTURES.get(key);
		if (p == null) {
			p = new StudioPass.Picture();
			PICTURES.put(key, p);
			Identifier id = Identifier.of("velo-client", "textures/effect/velo_studio_world_" + made++ + ".png");
			IDS.put(key, id);
			p.put(plain(image), false);
			StudioPass.gui(id, p);
		} else {
			p.put(plain(image), false);
		}
		return IDS.get(key).toString();
	}

	static void free(String key) {
		StudioPass.Picture p = PICTURES.remove(key);
		if (p != null) {
			p.close();
			MinecraftClient.getInstance().getTextureManager().destroyTexture(IDS.remove(key));
		}
	}

	/** The world wants colours that don't have their transparency in them, and sane ones next to every edge. */
	private static BufferedImage plain(BufferedImage in) {
		int w = in.getWidth();
		int h = in.getHeight();
		int[] px = in.getRGB(0, 0, w, h, null, 0, w);
		int[] out = px.clone();
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int i = y * w + x;
				if (px[i] >>> 24 > 8) {
					continue;
				}
				int best = 0;
				for (int dy = -2; dy <= 2; dy++) {
					for (int dx = -2; dx <= 2; dx++) {
						int qx = x + dx;
						int qy = y + dy;
						if (qx >= 0 && qy >= 0 && qx < w && qy < h && px[qy * w + qx] >>> 24 > best >>> 24) {
							best = px[qy * w + qx];
						}
					}
				}
				out[i] = px[i] & 0xFF000000 | best & 0xFFFFFF;
			}
		}
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		System.arraycopy(out, 0, ((DataBufferInt) img.getRaster().getDataBuffer()).getData(), 0, out.length);
		return img;
	}

	/** The texture an entity is drawn with, or null. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	static String skin(Object renderer, Object state) {
		//? if <26.1 {
		return renderer instanceof net.minecraft.client.render.entity.LivingEntityRenderer r
				? String.valueOf(r.getTexture((net.minecraft.client.render.entity.state.LivingEntityRenderState) state)) : null;
		//?} else {
		/*return renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer r
				? String.valueOf(r.getTextureLocation((net.minecraft.client.renderer.entity.state.LivingEntityRenderState) state)) : null;
		*///?}
	}

	/** The pixels of a texture of the game, or null when they aren't there (yet). */
	static BufferedImage image(String texture) {
		try (InputStream in = TypeRaster.files.open(texture)) {
			if (in != null) {
				return javax.imageio.ImageIO.read(in);
			}
		} catch (java.io.IOException e) {
			// not a file: a skin from the internet
		}
		Object t = MinecraftClient.getInstance().getTextureManager().getTexture(Identifier.of(texture));
		//? if <26.1 {
		var image = t instanceof net.minecraft.client.texture.NativeImageBackedTexture d ? d.getImage() : null;
		//?} else {
		/*var image = t instanceof net.minecraft.client.renderer.texture.DynamicTexture d ? d.getPixels() : null;
		*///?}
		if (image == null) {
			return null;
		}
		BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < out.getHeight(); y++) {
			for (int x = 0; x < out.getWidth(); x++) {
				//? if <26.1 {
				out.setRGB(x, y, image.getColorArgb(x, y));
				//?} else {
				/*out.setRGB(x, y, image.getPixel(x, y));
				*///?}
			}
		}
		return out;
	}

	/** How bright a place is, the way the game packs it. */
	static int light(double x, double y, double z) {
		MinecraftClient client = MinecraftClient.getInstance();
		var world = client.world;
		if (world == null) {
			return bright(15, 15);
		}
		//? if <26.1 {
		var pos = net.minecraft.util.math.BlockPos.ofFloored(x, y, z);
		return bright(world.getLightLevel(net.minecraft.world.LightType.BLOCK, pos), world.getLightLevel(net.minecraft.world.LightType.SKY, pos));
		//?} else {
		/*var pos = net.minecraft.core.BlockPos.containing(x, y, z);
		return bright(world.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos), world.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos));
		*///?}
	}

	static int bright(int block, int sky) {
		return block << 4 | sky << 20;
	}
}
//?}

package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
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
	private static final java.util.List<Clear> CLEAR = new java.util.ArrayList<>();
	private static double far;

	/** Something that shows what is behind it, waiting for its turn. */
	private record Clear(double far, Object type, Shape mesh, int light) {
	}

	private StudioDraw() {
	}

	/** How far the next things are from the camera: see-through ones are drawn from far to near. */
	static void away(double x, double y, double z) {
		far = x * x + y * y + z * z;
	}

	/** A frame that broke off leaves nothing for the next. */
	static void begin() {
		CLEAR.clear();
		far = 0;
	}

	/** Sends the see-through things of this frame, each after what is behind it. */
	static void flush(Object queue) {
		if (CLEAR.isEmpty()) {
			return;
		}
		CLEAR.sort((a, b) -> Double.compare(b.far, a.far));
		int turn = 0;
		Object last = null;
		for (Clear c : CLEAR) {
			if (c.type != last) {
				turn++;
				last = c.type;
			}
			//? if <26.1 {
			send(((net.minecraft.client.render.command.OrderedRenderCommandQueue) queue).getBatchingQueue(turn), (net.minecraft.client.render.RenderLayer) c.type, c.mesh, c.light);
			//?} else {
			/*send(((net.minecraft.client.renderer.SubmitNodeCollector) queue).order(turn), (net.minecraft.client.renderer.rendertype.RenderType) c.type, c.mesh, c.light);
			*///?}
		}
		CLEAR.clear();
	}

	//? if <26.1 {
	private static void send(net.minecraft.client.render.command.RenderCommandQueue queue, net.minecraft.client.render.RenderLayer type, Shape mesh, int light) {
		queue.submitCustom(new net.minecraft.client.util.math.MatrixStack(), type,
				(entry, consumer) -> mesh.each((x, y, z, color, u, v, nx, ny, nz) ->
						consumer.vertex(x, y, z, color, u, v, net.minecraft.client.render.OverlayTexture.DEFAULT_UV, light, nx, ny, nz)));
	}
	//?} else {
	/*private static void send(net.minecraft.client.renderer.OrderedSubmitNodeCollector queue, net.minecraft.client.renderer.rendertype.RenderType type, Shape mesh, int light) {
		queue.submitCustomGeometry(new com.mojang.blaze3d.vertex.PoseStack(), type,
				(entry, consumer) -> mesh.each((x, y, z, color, u, v, nx, ny, nz) ->
						consumer.addVertex(x, y, z, color, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, light, nx, ny, nz)));
	}
	*///?}

	/** {@code mesh}: already where it belongs, seen from the camera. */
	static void mesh(Object queue, StudioMesh mesh, String picture, int layer, int light) {
		if (!mesh.empty()) {
			mesh(queue, mesh::each, picture, layer, light);
		}
	}

	/** Whatever writes its corners when the game asks for them: later in the same frame. */
	interface Shape {
		void each(StudioMesh.Out out);
	}

	static void mesh(Object queue, Shape mesh, String picture, int layer, int light) {
		if (picture == null) {
			return;
		}
		Identifier id = Identifier.tryParse(picture);
		if (id == null) {
			return;
		}
		//? if <26.1 {
		var type = switch (layer) {
			case SOLID -> net.minecraft.client.render.RenderLayers.entityCutoutNoCull(id);
			case SOFT -> net.minecraft.client.render.RenderLayers.entityTranslucent(id);
			case SHINING -> net.minecraft.client.render.RenderLayers.entityTranslucentEmissive(id);
			default -> net.minecraft.client.render.RenderLayers.eyes(id);
		};
		//?} else {
		/*var type = switch (layer) {
			case SOLID -> net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(id);
			case SOFT -> net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucent(id);
			case SHINING -> net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucentEmissive(id);
			default -> net.minecraft.client.renderer.rendertype.RenderTypes.eyes(id);
		};
		*///?}
		if (layer != SOLID) {
			CLEAR.add(new Clear(far, type, mesh, light));
			return;
		}
		//? if <26.1 {
		send((net.minecraft.client.render.command.OrderedRenderCommandQueue) queue, type, mesh, light);
		//?} else {
		/*send((net.minecraft.client.renderer.SubmitNodeCollector) queue, type, mesh, light);
		*///?}
	}

	/** Keeps a picture for the world under a name; the id it is drawn with. It may fill only a part of its texture: {@link #kept}. */
	static String picture(String key, BufferedImage image) {
		StudioPass.Picture p = PICTURES.get(key);
		if (p == null) {
			p = new StudioPass.Picture();
			PICTURES.put(key, p);
			Identifier id = Identifier.of("velo-client", "textures/effect/velo_studio_world_" + made++ + ".png");
			IDS.put(key, id);
			p.put(plain(image), true);
			StudioPass.gui(id, p);
		} else {
			p.put(plain(image), true);
		}
		return IDS.get(key).toString();
	}

	/** A model's picture: exactly as big as it is, it may be repeated, and with hard pixels if it wants. It has to be {@link #plain} already. */
	static String texture(String key, BufferedImage image, boolean pixels) {
		free(key);
		StudioPass.Picture p = new StudioPass.Picture();
		PICTURES.put(key, p);
		Identifier id = Identifier.of("velo-client", "textures/effect/velo_studio_world_" + made++ + ".png");
		IDS.put(key, id);
		p.put(image, false);
		StudioPass.world(id, p, !pixels);
		return id.toString();
	}

	static StudioPass.Picture kept(String key) {
		return PICTURES.get(key);
	}

	/** What {@link #mesh} wants for the picture with this key. */
	static String id(String key) {
		Identifier id = key == null ? null : IDS.get(key);
		return id == null ? null : id.toString();
	}

	static void free(String key) {
		StudioPass.Picture p = PICTURES.remove(key);
		if (p != null) {
			p.close();
			MinecraftClient.getInstance().getTextureManager().destroyTexture(IDS.remove(key));
		}
	}

	/** The world wants colours that don't have their transparency in them, and sane ones next to every edge. */
	static BufferedImage plain(BufferedImage in) {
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

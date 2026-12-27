package net.veloclient.legacy.cosmetics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.entity.layer.EntityRenderLayer;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.entity.Entity;
import net.minecraft.resource.Identifier;
import net.veloclient.legacy.VeloLegacy;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.render.MeshLod;
import net.veloclient.velo.client.cosmetics.wear.HelmetFit;
import net.veloclient.velo.client.cosmetics.wear.WearTint;
import net.veloclient.velo.client.cosmetics.wings.WingAnimator;
import net.veloclient.velo.client.cosmetics.wings.WingModel;
import net.veloclient.velo.client.cosmetics.wings.WingRigs;
import net.veloclient.velo.client.cosmetics.wings.WingsManager;
import net.veloclient.velo.client.emotes.EmoteProps;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Bodywear, wings and auras on 1.8.9, drawn on the player model like on the modern versions. Bodywear meshes are
 * compiled once into display lists (kept on the GPU); wings are re-posed and re-compiled at most 75 times a second; auras
 * run the shared simulation. Cloaks are vanilla's own cape layer ({@code LocalCape}).
 */
public final class LegacyCosmeticsLayer implements EntityRenderLayer<ClientPlayerEntity> {

	private static final float PX = 0.0625f;
	private static final long POSE_NANOS = 1_000_000_000L / 75;

	private final PlayerRenderer renderer;

	public LegacyCosmeticsLayer(PlayerRenderer renderer) {
		this.renderer = renderer;
	}

	@Override
	public boolean colorsWhenDamaged() {
		return false;
	}

	@Override
	public void render(ClientPlayerEntity player, float limbSwing, float limbAmount, float tickDelta, float age, float headYaw, float headPitch,
			float scale) {
		if (player.isInvisible()) {
			return;
		}
		try {
			LegacyWorn worn = LegacyWorn.of(player);
			if (worn == null) {
				return;
			}
			GlStateManager.color4f(1f, 1f, 1f, 1f);
			bodywear(player, worn);
			wings(player, worn, tickDelta);
			aura(player, worn, tickDelta);
		} catch (Throwable t) {
			// a broken item must never take the game down: say so once per kind
			if (REPORTED.putIfAbsent(t.getClass().getName(), Boolean.TRUE) == null) {
				VeloLegacy.LOGGER.warn("Velo cosmetics couldn't be drawn", t);
			}
		} finally {
			GlStateManager.color4f(1f, 1f, 1f, 1f);
		}
	}

	private static final Map<String, Boolean> REPORTED = new HashMap<>();

	// ---------------------------------------------------------------- bodywear

	private record Lists(int full, int mirrored, int slim, int slimMirrored) {
	}

	private static final Map<String, Lists> MESHES = new HashMap<>();
	private static final Map<String, Identifier> TEXTURES = new HashMap<>();

	private void bodywear(ClientPlayerEntity player, LegacyWorn worn) {
		if (worn.wear.isEmpty()) {
			return;
		}
		HelmetFit.Kind helmet = headKind(player.inventory.armor[3]);
		boolean boots = player.inventory.armor[0] != null;
		boolean slim = "slim".equals(player.getModelType());
		PlayerModel model = renderer.getModel();
		for (LegacyWorn.Item item : worn.wear) {
			LegacyCatalog.Item entry = LegacyCatalog.item("wear_" + item.id());
			// hats and ears sit on top of a helmet / pumpkin / skull (hidden only over something they can't sit on)
			if (entry == null || HelmetFit.hides(helmet) && HelmetFit.moves(entry.slot()) || boots && "feet".equals(entry.slot())) {
				continue;
			}
			Identifier texture = texture(entry, item.color());
			Lists lists = meshes(entry);
			if (texture == null || lists == null) {
				continue;
			}
			Minecraft.getInstance().getTextureManager().bind(texture);
			for (int side = 0; side < (entry.mirrorBone() != null ? 2 : 1); side++) {
				String boneName = side == 0 ? entry.bone() == null ? "head" : entry.bone() : entry.mirrorBone();
				ModelPart bone = switch (boneName) {
					case "body" -> model.body;
					case "rightArm" -> model.rightArm;
					case "leftArm" -> model.leftArm;
					case "rightLeg" -> model.rightLeg;
					case "leftLeg" -> model.leftLeg;
					default -> model.head;
				};
				boolean arm = boneName.endsWith("Arm");
				int list = side == 0 ? slim && arm ? lists.slim : lists.full : slim && arm ? lists.slimMirrored : lists.mirrored;
				GlStateManager.pushMatrix();
				if (player.isSneaking()) {
					GlStateManager.translatef(0f, 0.2f, 0f);
				}
				bone.transform(PX);
				if (item.offset() != 0 || item.depth() != 0) {
					GlStateManager.translatef(0f, item.offset() / 64f, -item.depth() / 64f);
				}
				float[] fit = helmet == null || !HelmetFit.moves(entry.slot()) ? null : HelmetFit.transform(entry.slot(), HelmetFit.shell(helmet));
				if (fit != null) {
					GlStateManager.translatef(fit[0], fit[1], fit[2]);
					GlStateManager.scalef(fit[3], fit[4], fit[5]);
				}
				GlStateManager.scalef(PX, PX, PX);
				GlStateManager.enableRescaleNormal();
				GlStateManager.disableCull();
				GlStateManager.callList(list);
				GlStateManager.enableCull();
				GlStateManager.popMatrix();
			}
		}
	}

	/** What's on the head, as far as fitting a hat over it goes (null = nothing). */
	private static HelmetFit.Kind headKind(net.minecraft.item.ItemStack stack) {
		if (stack == null || stack.getItem() == null) {
			return null;
		}
		if (stack.getItem() instanceof net.minecraft.item.ArmorItem) {
			return HelmetFit.Kind.ARMOR;
		}
		Object key = net.minecraft.item.Item.REGISTRY.getKey(stack.getItem());
		String path = key == null ? "" : key.toString().substring(key.toString().indexOf(':') + 1);
		// 1.8.9's mob heads are one plain "skull" item (not a block item)
		return HelmetFit.kind(path, stack.getItem() instanceof net.minecraft.item.BlockItem || "skull".equals(path));
	}

	private static Lists meshes(LegacyCatalog.Item entry) {
		Lists known = MESHES.get(entry.id());
		if (known != null) {
			return known;
		}
		Path meshFile = LegacyCatalog.file(entry.files().get("mesh"));
		Path mirrorFile = entry.mirrorBone() == null ? null : LegacyCatalog.file(entry.files().get("mesh_l"));
		if (meshFile == null || entry.mirrorBone() != null && mirrorFile == null) {
			return null;
		}
		try {
			EmoteProps.Mesh mesh = read(meshFile);
			EmoteProps.Mesh mirrored = mirrorFile == null ? null : read(mirrorFile);
			// slim arms are 3 pixels wide instead of 4: squeezed towards the inner edge, like the modern client
			float edge = "rightArm".equals(entry.bone()) ? 1f : "leftArm".equals(entry.bone()) ? -1f : 0f;
			float mirrorEdge = "rightArm".equals(entry.mirrorBone()) ? 1f : "leftArm".equals(entry.mirrorBone()) ? -1f : 0f;
			Lists lists = new Lists(compile(mesh, 0f), mirrored == null ? 0 : compile(mirrored, 0f),
					edge == 0f ? compile(mesh, 0f) : compile(mesh, edge), mirrored == null ? 0 : compile(mirrored, mirrorEdge));
			MESHES.put(entry.id(), lists);
			return lists;
		} catch (Exception e) {
			VeloLegacy.LOGGER.warn("Couldn't load bodywear {}", entry.id(), e);
			MESHES.put(entry.id(), new Lists(0, 0, 0, 0));
			return null;
		}
	}

	private static EmoteProps.Mesh read(Path file) throws java.io.IOException {
		try (InputStream in = Files.newInputStream(file)) {
			EmoteProps.Mesh mesh = EmoteProps.read(in);
			// the Meshy originals have up to 21k triangles: the same 2000-triangle copy the modern client draws further away
			return mesh.triangles().length / 3 > 6000 ? MeshLod.simplify(mesh, 6000) : mesh;
		}
	}

	/** x y z, normal, uv per vertex (skin pixels), triangles - compiled into one display list. */
	private static int compile(EmoteProps.Mesh mesh, float squeeze) {
		float[] v = mesh.vertices();
		int list = GL11.glGenLists(1);
		GL11.glNewList(list, GL11.GL_COMPILE);
		GL11.glBegin(GL11.GL_TRIANGLES);
		for (int index : mesh.triangles()) {
			int i = index * 8;
			float x = v[i];
			if (squeeze != 0) {
				x = squeeze + (x - squeeze) * 0.75f;
			}
			GL11.glNormal3f(v[i + 3], v[i + 4], v[i + 5]);
			GL11.glTexCoord2f(v[i + 6], v[i + 7]);
			GL11.glVertex3f(x, v[i + 1], v[i + 2]);
		}
		GL11.glEnd();
		GL11.glEndList();
		return list;
	}

	private static Identifier texture(LegacyCatalog.Item entry, int code) {
		int c = entry.files().containsKey("mask") && WearTint.valid(code) ? code : 0;
		String key = entry.id() + ":" + c;
		Identifier known = TEXTURES.get(key);
		if (known != null) {
			return known;
		}
		Path textureFile = LegacyCatalog.file(entry.files().get("texture"));
		Path maskFile = c > 0 ? LegacyCatalog.file(entry.files().get("mask")) : null;
		if (textureFile == null || c > 0 && maskFile == null) {
			return null;
		}
		try {
			BufferedImage image = ImageIO.read(textureFile.toFile());
			if (c > 0) {
				BufferedImage mask = ImageIO.read(maskFile.toFile());
				int w = image.getWidth(), h = image.getHeight();
				int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
				int[] amounts = new int[w * h];
				for (int y = 0; y < h; y++) {
					for (int x = 0; x < w; x++) {
						amounts[y * w + x] = mask.getRGB(x * mask.getWidth() / w, y * mask.getHeight() / h) >> 16 & 0xFF;
					}
				}
				WearTint.colorize(pixels, amounts, WearTint.rgb(c));
				BufferedImage tinted = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
				tinted.setRGB(0, 0, w, h, pixels, 0, w);
				image = tinted;
			}
			Identifier id = Minecraft.getInstance().getTextureManager().register("velo_cosmetic", new DynamicTexture(image));
			TEXTURES.put(key, id);
			return id;
		} catch (Exception e) {
			VeloLegacy.LOGGER.warn("Couldn't load cosmetic texture {}", entry.id(), e);
			return null;
		}
	}

	// ---------------------------------------------------------------- wings

	/** Animated textures (the pixel wings) by item id, one texture per frame; empty: couldn't be read, the still one stays. */
	private static final Map<String, Identifier[]> WING_FRAMES = new HashMap<>();

	private static Identifier[] wingFrames(String id, WingModel model) {
		Identifier[] known = WING_FRAMES.get(id);
		if (known != null) {
			return known;
		}
		Identifier[] frames = new Identifier[0];
		if (model.framesPng != null) {
			try {
				BufferedImage strip = ImageIO.read(new java.io.ByteArrayInputStream(model.framesPng));
				int w = strip.getWidth();
				int h = strip.getHeight() / model.frameCount;
				Identifier[] cut = new Identifier[model.frameCount];
				for (int i = 0; i < cut.length; i++) {
					BufferedImage frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
					frame.setRGB(0, 0, w, h, strip.getRGB(0, i * h, w, h, null, 0, w), 0, w);
					cut[i] = Minecraft.getInstance().getTextureManager().register("velo_wingframe", new DynamicTexture(frame));
				}
				frames = cut;
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Couldn't load the animated texture of {}", id, e);
			}
		}
		WING_FRAMES.put(id, frames);
		return frames;
	}

	private static final class Pose {
		WingModel model;
		float[][] scratch;
		long nanos;
		int list;
	}

	private static final Map<String, WingModel> WING_MODELS = new HashMap<>();
	private static final Map<Integer, Pose> POSES = new HashMap<>();

	private void wings(ClientPlayerEntity player, LegacyWorn worn, float tickDelta) {
		if (worn.wings == null) {
			return;
		}
		LegacyCatalog.Item entry = LegacyCatalog.item("wings_" + worn.wings.id());
		if (entry == null) {
			return;
		}
		Path meshFile = LegacyCatalog.file(entry.files().get("mesh"));
		Identifier texture = texture(entry, 0);
		if (meshFile == null || texture == null) {
			return;
		}
		WingsManager.Style style = switch (entry.style() == null ? "" : entry.style()) {
			case "bat" -> WingsManager.Style.BAT;
			case "crystal" -> WingsManager.Style.CRYSTAL;
			case "tentacle" -> WingsManager.Style.TENTACLE;
			default -> WingsManager.Style.FEATHERED;
		};
		WingModel model = WING_MODELS.get(entry.id());
		if (model == null) {
			try (InputStream in = Files.newInputStream(meshFile)) {
				model = WingModel.read(in, worn.wings.id(), entry.scale()).withRig(worn.wings.id(), entry.scale(), style == WingsManager.Style.TENTACLE, null);
				WING_MODELS.put(entry.id(), model);
			} catch (Exception e) {
				VeloLegacy.LOGGER.warn("Couldn't load wings {}", entry.id(), e);
				return;
			}
		}
		Pose pose = POSES.computeIfAbsent(player.getNetworkId(), k -> new Pose());
		long now = System.nanoTime();
		if (pose.model != model || now - pose.nanos >= POSE_NANOS) {
			double dx = player.x - player.lastX;
			double dz = player.z - player.lastZ;
			WingAnimator.Motion motion = new WingAnimator.Motion(Math.sqrt(dx * dx + dz * dz), player.y - player.lastY, player.onGround, false,
					player.abilities.flying, player.isSneaking(), player.isInWater() && !player.onGround);
			WingAnimator.Pose animated = WingAnimator.pose(player.getNetworkId(), motion, style, worn.wings.settings(), worn.wings.id());
			pose.scratch = WingAnimator.deform(model, animated, worn.wings.settings(), entry.offsetY(), pose.model == model ? pose.scratch : null);
			pose.model = model;
			pose.nanos = now;
			if (pose.list == 0) {
				pose.list = GL11.glGenLists(1);
			}
			GL11.glNewList(pose.list, GL11.GL_COMPILE);
			GL11.glBegin(GL11.GL_TRIANGLES);
			for (int h = 0; h < model.halves.length; h++) {
				WingModel.Half half = model.halves[h];
				float[] g = pose.scratch[h];
				for (int v : half.triangles) {
					int i = v * 6;
					GL11.glNormal3f(g[i + 3], g[i + 4], g[i + 5]);
					GL11.glTexCoord2f(half.uv[v * 2], half.uv[v * 2 + 1]);
					GL11.glVertex3f(g[i], g[i + 1], g[i + 2]);
				}
			}
			GL11.glEnd();
			GL11.glEndList();
		}
		int tint = WingRigs.recolorable(worn.wings.id()) ? WingRigs.tint(worn.wings.id(), worn.wings.settings().color(), now / 1.0e9f) : -1;
		Identifier[] frames = wingFrames(entry.id(), model);
		Minecraft.getInstance().getTextureManager().bind(frames.length == 0 ? texture : frames[model.frameAt(now / 1.0e9)]);
		GlStateManager.pushMatrix();
		if (player.isSneaking()) {
			GlStateManager.translatef(0f, 0.2f, 0f);
		}
		renderer.getModel().body.transform(PX);
		if (tint >= 0) {
			GlStateManager.color4f((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, 1f);
		}
		GlStateManager.disableCull();
		GlStateManager.callList(pose.list);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		if (frames.length > 0) {
			frameGlow(pose.list, player.getLightLevel(tickDelta));
		}
		GlStateManager.enableCull();
		GlStateManager.popMatrix();
	}

	/** The lower half of an animated frame: what glows, over the same faces, unlit and in its own colours. */
	private static void frameGlow(int list, int light) {
		GLX.multiTexCoord2f(GLX.GL_TEXTURE1, 240f, 240f);
		GlStateManager.disableLighting();
		GlStateManager.enableBlend();
		GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.depthMask(false);
		GlStateManager.enablePolygonOffset();
		GlStateManager.polygonOffset(-1f, -4f);
		GlStateManager.matrixMode(GL11.GL_TEXTURE);
		GlStateManager.pushMatrix();
		GlStateManager.translatef(0f, 0.5f, 0f);
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.callList(list);
		GlStateManager.matrixMode(GL11.GL_TEXTURE);
		GlStateManager.popMatrix();
		GlStateManager.matrixMode(GL11.GL_MODELVIEW);
		GlStateManager.polygonOffset(0f, 0f);
		GlStateManager.disablePolygonOffset();
		GlStateManager.depthMask(true);
		GlStateManager.disableBlend();
		GlStateManager.enableLighting();
		GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light & 0xFFFF, light >>> 16);
	}

	// ---------------------------------------------------------------- auras

	private static final Identifier ATLAS = new Identifier("velo-client", "textures/cosmetics/aura/atlas.png");
	private static final Map<Integer, AuraEffects.Emitter> EMITTERS = new HashMap<>();
	private static final AuraMesh MESH = new AuraMesh();
	private static final java.nio.FloatBuffer MODEL_VIEW = org.lwjgl.BufferUtils.createFloatBuffer(16);

	private void aura(ClientPlayerEntity player, LegacyWorn worn, float tickDelta) {
		if (worn.aura == null) {
			return;
		}
		AuraEffects.Kind kind = AuraEffects.kind(worn.aura.id());
		if (kind == null) {
			return;
		}
		AuraEffects.Emitter emitter = EMITTERS.get(player.getNetworkId());
		if (emitter == null || emitter.kind() != kind) {
			if (EMITTERS.size() > 128) {
				EMITTERS.clear();
			}
			emitter = new AuraEffects.Emitter(kind);
			EMITTERS.put(player.getNetworkId(), emitter);
		}
		double x = player.lastX + (player.x - player.lastX) * tickDelta;
		double y = player.lastY + (player.y - player.lastY) * tickDelta;
		double z = player.lastZ + (player.z - player.lastZ) * tickDelta;
		Entity camera = Minecraft.getInstance().getCamera();
		float bodyYaw = player.lastBodyYaw + wrap(player.bodyYaw - player.lastBodyYaw) * tickDelta;
		MESH.size = 0;
		if (camera != null) {
			double cx = camera.x - x, cz = camera.z - z;
			double length = Math.sqrt(cx * cx + cz * cz);
			if (length > 1e-3) {
				MESH.faceX = (float) (cx / length);
				MESH.faceZ = (float) (cz / length);
			}
		}
		GlStateManager.pushMatrix();
		// layer space back to world directions at the feet (the renderer's 1.501 offset, body turn and flip)
		GlStateManager.translatef(0f, 1.501f, 0f);
		GlStateManager.rotatef(180f - bodyYaw, 0f, 1f, 0f);
		GlStateManager.scalef(-1f, -1f, 1f);
		// The viewer in the aura's space (which sides of a box show): the point the model-view matrix sends to the origin.
		MODEL_VIEW.clear();
		GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MODEL_VIEW);
		for (int axis = 0; axis < 3; axis++) {
			float mx = MODEL_VIEW.get(axis * 4), my = MODEL_VIEW.get(axis * 4 + 1), mz = MODEL_VIEW.get(axis * 4 + 2);
			float scale = mx * mx + my * my + mz * mz;
			float at = scale < 1e-6f ? 0f : -(mx * MODEL_VIEW.get(12) + my * MODEL_VIEW.get(13) + mz * MODEL_VIEW.get(14)) / scale;
			if (axis == 0) {
				MESH.camX = at;
			} else if (axis == 1) {
				MESH.camY = at;
			} else {
				MESH.camZ = at;
			}
		}
		emitter.ground(0f);
		float dt = emitter.tick(System.nanoTime());
		emitter.update(dt, worn.aura.settings(), x, y, z);
		emitter.draw(worn.aura.settings(), x, y, z, MESH);
		if (MESH.size == 0) {
			GlStateManager.popMatrix();
			return;
		}
		Minecraft.getInstance().getTextureManager().bind(ATLAS);
		GlStateManager.disableLighting();
		GlStateManager.enableBlend();
		GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.alphaFunc(GL11.GL_GREATER, 0.003f);
		GlStateManager.depthMask(false);
		GlStateManager.disableCull();
		GLX.multiTexCoord2f(GLX.GL_TEXTURE1, 240f, 240f);
		GL11.glBegin(GL11.GL_QUADS);
		float[] d = MESH.data;
		for (int i = 0; i < MESH.size; i += 6) {
			int c = Float.floatToRawIntBits(d[i + 5]);
			GL11.glColor4f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f);
			GL11.glTexCoord2f(d[i + 3], d[i + 4]);
			GL11.glVertex3f(d[i], d[i + 1], d[i + 2]);
		}
		GL11.glEnd();
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		GL11.glColor4f(1f, 1f, 1f, 1f);
		GlStateManager.enableCull();
		GlStateManager.depthMask(true);
		GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
		GlStateManager.disableBlend();
		GlStateManager.enableLighting();
		GlStateManager.popMatrix();
	}

	private static float wrap(float degrees) {
		float d = degrees % 360f;
		return d >= 180f ? d - 360f : d < -180f ? d + 360f : d;
	}
}

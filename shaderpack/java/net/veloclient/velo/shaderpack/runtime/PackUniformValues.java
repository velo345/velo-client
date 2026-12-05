package net.veloclient.velo.shaderpack.runtime;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.HitResult;
import net.veloclient.velo.client.modules.rendering.VeloShadersModule;
import net.veloclient.velo.shaderpack.Expr;
import net.veloclient.velo.shaderpack.LoadedPack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * This frame's values of the pack uniforms, by name (scalars as length 1, vectors, matrices as 16 column-major
 * floats). Unknown names read as zero. Pack conventions (GL style): {@code gbufferProjection} is a -1..1 depth range
 * perspective with near 0.05 and far = render distance - the screen passes get a depth buffer converted to match it
 * ({@link PackRenderer}), so a pack's position reconstruction works unchanged.
 */
final class PackUniformValues {

	static final float NEAR = 0.05f;

	private final Map<String, double[]> values = new HashMap<>();
	private final LoadedPack pack;
	private final Expr.Env env;

	private final Matrix4f prevView = new Matrix4f();
	private final Matrix4f prevProj = new Matrix4f();
	private double prevX, prevY, prevZ;
	private boolean first = true;
	private long lastNanos = System.nanoTime();
	private final long start = System.nanoTime();
	private long frameCounter;
	private double frameTime = 1.0 / 60;
	private double wetness;
	private double eyeBlockSmooth, eyeSkySmooth;
	private double centerDepthSmooth = 0.99;
	private final float sunPathRotation;

	/** MC's projection of this frame (reversed Z), for the depth conversion. */
	final Matrix4f mcProjection = new Matrix4f();
	/** The GL-style projection the pack sees. */
	final Matrix4f glProjection = new Matrix4f();

	PackUniformValues(LoadedPack pack) {
		this.pack = pack;
		float rotation = 0f;
		try {
			String c = pack.constants.get("sunPathRotation");
			if (c != null) {
				rotation = Float.parseFloat(c.replace("f", "").trim());
			}
		} catch (NumberFormatException ignored) {
			// keep 0
		}
		this.sunPathRotation = rotation;
		this.env = new Expr.Env() {
			@Override
			public double[] lookup(String name) {
				double[] v = values.get(name);
				if (v == null && (name.startsWith("BIOME_") || name.startsWith("PPT_"))) {
					String c = net.veloclient.velo.shaderpack.PackOptions.ENVIRONMENT.get(name);
					return c == null ? null : new double[] { Double.parseDouble(c) };
				}
				return v;
			}

			@Override
			public double frameTime() {
				return frameTime;
			}
		};
	}

	double[] get(String name) {
		return values.get(name);
	}

	private void put(String name, double... v) {
		values.put(name, v);
	}

	private void putMat(String name, Matrix4f m) {
		float[] f = new float[16];
		m.get(f);
		double[] d = new double[16];
		for (int i = 0; i < 16; i++) {
			d[i] = f[i];
		}
		values.put(name, d);
	}

	private void putVec(String name, Vector3f v) {
		values.put(name, new double[] {v.x, v.y, v.z});
	}

	void update(Minecraft mc, int width, int height) {
		long now = System.nanoTime();
		frameTime = Math.min(0.25, Math.max(1e-4, (now - lastNanos) / 1e9));
		lastNanos = now;
		frameCounter = (frameCounter + 1) % 720720;
		var cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
		var level = mc.level;
		Matrix4f view = new Matrix4f(cam.viewRotationMatrix);
		mcProjection.set(cam.projectionMatrix);
		// the pack's projection: same field of view and aspect, GL depth range, fixed near and the render distance as far
		float m00 = Math.abs(cam.projectionMatrix.m00());
		float m11 = Math.abs(cam.projectionMatrix.m11());
		float fovY = 2f * (float) Math.atan(1.0 / Math.max(m11, 1e-4f));
		float aspect = m11 / Math.max(m00, 1e-4f);
		float far = Math.max(32f, mc.options.getEffectiveRenderDistance() * 16f);
		glProjection.setPerspective(fovY, aspect, NEAR, far);
		if (first) {
			prevView.set(view);
			prevProj.set(glProjection);
			prevX = cam.pos.x;
			prevY = cam.pos.y;
			prevZ = cam.pos.z;
			first = false;
		}
		putMat("gbufferModelView", view);
		putMat("gbufferModelViewInverse", new Matrix4f(view).invert());
		putMat("gbufferProjection", glProjection);
		putMat("gbufferProjectionInverse", new Matrix4f(glProjection).invert());
		putMat("gbufferPreviousModelView", prevView);
		putMat("gbufferPreviousProjection", prevProj);
		// fullscreen stand-ins (screen passes that use the fixed-function matrices)
		putMat("modelViewMatrix", new Matrix4f());
		putMat("modelViewMatrixInverse", new Matrix4f());
		Matrix4f ortho = new Matrix4f().translate(-1f, -1f, 0f).scale(2f, 2f, 1f);
		putMat("projectionMatrix", ortho);
		putMat("projectionMatrixInverse", new Matrix4f(ortho).invert());
		putMat("textureMatrix", new Matrix4f());
		put("normalMatrix", 1, 0, 0, 0, 1, 0, 0, 0, 1);

		double cx = cam.pos.x, cy = cam.pos.y, cz = cam.pos.z;
		put("cameraPosition", cx, cy, cz);
		put("previousCameraPosition", prevX, prevY, prevZ);
		put("cameraPositionInt", Math.floor(cx), Math.floor(cy), Math.floor(cz));
		put("cameraPositionFract", cx - Math.floor(cx), cy - Math.floor(cy), cz - Math.floor(cz));
		put("previousCameraPositionInt", Math.floor(prevX), Math.floor(prevY), Math.floor(prevZ));
		put("previousCameraPositionFract", prevX - Math.floor(prevX), prevY - Math.floor(prevY), prevZ - Math.floor(prevZ));
		put("eyeAltitude", cy);

		// Sun and moon: the sun moves in the x/y plane (0 rad = noon), tilted by the pack's sunPathRotation.
		double a = VeloShadersModule.sunAngle();
		Vector3f sunWorld = new Vector3f((float) -Math.sin(a), (float) Math.cos(a), 0f).rotateX((float) Math.toRadians(sunPathRotation));
		Vector3f sunView = view.transformDirection(new Vector3f(sunWorld)).mul(100f);
		Vector3f moonView = new Vector3f(sunView).negate();
		Vector3f upView = view.transformDirection(new Vector3f(0f, 1f, 0f)).mul(100f);
		putVec("sunPosition", sunView);
		putVec("moonPosition", moonView);
		putVec("upPosition", upView);
		boolean sunUp = sunWorld.y > 0f;
		putVec("shadowLightPosition", sunUp ? sunView : moonView);
		double celestial = a / (Math.PI * 2);
		celestial -= Math.floor(celestial);
		double sunAngle = celestial < 0.75 ? celestial + 0.25 : celestial - 0.75;
		put("sunAngle", sunAngle);
		put("shadowAngle", sunAngle > 0.5 ? sunAngle - 0.5 : sunAngle);

		// Shadow camera: looks along the light, centred on the player. There is no pack shadow map yet (it reads as
		// lit everywhere), but packs still build coordinates from these.
		Vector3f light = sunUp ? sunWorld : new Vector3f(sunWorld).negate();
		Matrix4f shadowView = new Matrix4f().lookAt(new Vector3f(light).mul(100f), new Vector3f(), Math.abs(light.y) > 0.99f
				? new Vector3f(0, 0, 1) : new Vector3f(0, 1, 0));
		float half = (float) Math.max(16, Math.min(512, constant("shadowDistance", 160)));
		Matrix4f shadowProj = new Matrix4f().setOrtho(-half, half, -half, half, 0.05f, 256f);
		putMat("shadowModelView", shadowView);
		putMat("shadowModelViewInverse", new Matrix4f(shadowView).invert());
		putMat("shadowProjection", shadowProj);
		putMat("shadowProjectionInverse", new Matrix4f(shadowProj).invert());

		double seconds = ((now - start) / 1e9) % 3600.0;
		put("frameTimeCounter", seconds);
		put("frameTime", frameTime);
		put("frameCounter", frameCounter);
		long dayTime = level == null ? 6000 : level.getOverworldClockTime();
		put("worldTime", Math.floorMod(dayTime, 24000L));
		put("worldDay", Math.floorDiv(dayTime, 24000L));
		put("moonPhase", VeloShadersModule.moonPhase());
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		double rain = level == null ? 0 : level.getRainLevel(partial);
		put("rainStrength", rain);
		put("thunderStrength", level == null ? 0 : level.getThunderLevel(partial));
		double wetHalf = rain > wetness ? constant("wetnessHalflife", 600) / 20.0 : constant("drynessHalflife", 200) / 20.0;
		wetness += (rain - wetness) * (1 - Math.pow(0.5, frameTime / Math.max(wetHalf, 0.01)));
		put("wetness", wetness);

		put("viewWidth", width);
		put("viewHeight", height);
		put("aspectRatio", width / (double) Math.max(height, 1));
		put("near", NEAR);
		put("far", far);

		FogType fog = cam.fogType;
		put("isEyeInWater", fog == FogType.WATER ? 1 : fog == FogType.LAVA ? 2 : fog == FogType.POWDER_SNOW ? 3 : 0);
		var fogData = cam.fogData;
		put("fogColor", fogData.color.x, fogData.color.y, fogData.color.z);
		put("fogStart", fogData.renderDistanceStart);
		put("fogEnd", fogData.renderDistanceEnd);
		put("fogDensity", 0.0);
		int sky = VeloShadersModule.skyColorArgb();
		put("skyColor", ((sky >> 16) & 255) / 255.0, ((sky >> 8) & 255) / 255.0, (sky & 255) / 255.0);
		put("screenBrightness", mc.options.gamma().get());

		var player = mc.player;
		double block = 0, skyLight = 15;
		if (player != null && level != null) {
			BlockPos eye = BlockPos.containing(cx, cy, cz);
			block = level.getBrightness(LightLayer.BLOCK, eye);
			skyLight = level.getBrightness(LightLayer.SKY, eye);
			put("nightVision", player.hasEffect(MobEffects.NIGHT_VISION) ? 1 : 0);
			put("blindness", player.hasEffect(MobEffects.BLINDNESS) ? 1 : 0);
			put("darknessFactor", player.hasEffect(MobEffects.DARKNESS) ? player.getEffectBlendFactor(MobEffects.DARKNESS, partial) : 0);
			var held = player.getMainHandItem();
			int lightValue = 0;
			if (held.getItem() instanceof net.minecraft.world.item.BlockItem item) {
				lightValue = item.getBlock().defaultBlockState().getLightEmission();
			}
			put("heldBlockLightValue", lightValue);
			put("heldItemId", -1);
			put("heldItemId2", -1);
			put("heldBlockLightValue2", 0);
		}
		put("eyeBrightness", block * 16, skyLight * 16);
		double k = 1 - Math.pow(0.5, frameTime / 0.5);
		eyeBlockSmooth += (block * 16 - eyeBlockSmooth) * k;
		eyeSkySmooth += (skyLight * 16 - eyeSkySmooth) * k;
		put("eyeBrightnessSmooth", Math.round(eyeBlockSmooth), Math.round(eyeSkySmooth));
		put("hideGUI", mc.gui.hud.isHidden() ? 1 : 0);
		// Biome uniforms: no biome lookup yet. -1 = "no known biome", so a pack's in(biome, BIOME_X) tests (with
		// BIOME_X unknown, i.e. 0) are false - with 0 Complementary believed it was in every nether biome at once.
		int biomeId = -1;
		int precipitation = 1;
		double temperature = 0.8;
		if (level != null) {
			BlockPos at = BlockPos.containing(cx, cy, cz);
			var biome = level.getBiome(at);
			biomeId = biome.unwrapKey().map(bk -> net.veloclient.velo.shaderpack.PackOptions.BIOME_IDS
					.getOrDefault(bk.identifier().getPath().toUpperCase(java.util.Locale.ROOT), -1)).orElse(-1);
			precipitation = biome.value().getPrecipitationAt(at, level.getSeaLevel()).ordinal();
			temperature = biome.value().getBaseTemperature();
		}
		put("biome", biomeId);
		put("biome_category", -1);
		put("biome_precipitation", precipitation);
		put("temperature", temperature);
		put("rainfall", 0.4);
		put("playerMood", 0);

		// World and player state packs read (a 0 here broke packs: cloudHeight 0 put the clouds into the ground).
		boolean overworld = VeloShadersModule.dimension() == 0;
		int dim = VeloShadersModule.dimension();
		put("currentDimension", dim == 1 ? -1 : dim == 2 ? 1 : 0);
		put("hasSkylight", level != null && level.dimensionType().hasSkyLight() ? 1 : 0);
		put("hasCeiling", level != null && level.dimensionType().hasCeiling() ? 1 : 0);
		put("bedrockLevel", level == null ? -64 : level.getMinY());
		put("heightLimit", level == null ? 384 : level.getHeight());
		put("logicalHeightLimit", level == null ? 384 : level.dimensionType().logicalHeight());
		put("ambientLight", level == null ? 0 : level.dimensionType().ambientLight());
		put("cloudHeight", overworld ? 192.33 : Double.NaN);
		put("skyLightLevel", skyLight);
		put("fogShape", 1);
		put("fogMode", 9729);
		put("alphaTestRef", 0.1);
		put("constantMood", 0);
		put("darknessLightFactor", 0);
		put("endFlashIntensity", 0);
		put("endFlashPosition", 0, 0, -100);
		put("lightningBoltPosition", 0, 0, 0, 0);
		put("entityColor", 0, 0, 0, 0);
		put("entityId", -1);
		put("blockEntityId", -1);
		put("currentRenderedItemId", -1);
		put("renderStage", 0);
		var atlas = mc.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
		if (atlas != null && atlas.getTexture() != null) {
			put("atlasSize", atlas.getTexture().getWidth(0), atlas.getTexture().getHeight(0));
			put("terrainTextureSize", atlas.getTexture().getWidth(0), atlas.getTexture().getHeight(0));
		}
		put("firstPersonCamera", mc.options.getCameraType().isFirstPerson() ? 1 : 0);
		put("isRightHanded", mc.options.mainHand().get() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : 0);
		if (player != null) {
			put("eyePosition", player.getX(), player.getEyeY(), player.getZ());
			put("relativeEyePosition", cx - player.getX(), cy - player.getEyeY(), cz - player.getZ());
			var look = player.getViewVector(partial);
			put("playerLookVector", look.x, look.y, look.z);
			double yaw = Math.toRadians(player.getVisualRotationYInDegrees());
			put("playerBodyVector", -Math.sin(yaw), 0, Math.cos(yaw));
			put("isSpectator", player.isSpectator() ? 1 : 0);
			put("is_sneaking", player.isCrouching() ? 1 : 0);
			put("is_sprinting", player.isSprinting() ? 1 : 0);
			put("is_hurt", player.hurtTime > 0 ? 1 : 0);
			put("is_burning", player.isOnFire() ? 1 : 0);
			put("is_on_ground", player.onGround() ? 1 : 0);
			put("is_invisible", player.isInvisible() ? 1 : 0);
			put("invisible", player.isInvisible() ? 1 : 0);
			put("currentPlayerHealth", player.getHealth());
			put("maxPlayerHealth", player.getMaxHealth());
			put("currentPlayerHunger", player.getFoodData().getFoodLevel());
			put("maxPlayerHunger", 20);
			put("currentPlayerAir", player.getAirSupply());
			put("maxPlayerAir", player.getMaxAirSupply());
			put("currentPlayerArmor", player.getArmorValue());
			put("maxPlayerArmor", 20);
		} else {
			put("eyePosition", cx, cy, cz);
		}

		// Focus depth for depth of field: the crosshair target's distance (no GPU read-back), GL depth, eased.
		double dist = far;
		HitResult hit = mc.hitResult;
		if (hit != null && hit.getType() != HitResult.Type.MISS) {
			dist = Math.sqrt(hit.getLocation().distanceToSqr(cx, cy, cz));
		}
		Vector4f clip = glProjection.transform(new Vector4f(0f, 0f, (float) -Math.max(dist, NEAR), 1f));
		double target = Math.min(0.99999, clip.z / clip.w * 0.5 + 0.5);
		double fk = 1 - Math.pow(0.5, frameTime / Math.max(constant("centerDepthHalflife", 1.0) * 0.1, 0.01));
		centerDepthSmooth += (target - centerDepthSmooth) * fk;
		put("centerDepthSmooth", centerDepthSmooth);

		// The pack's own uniforms (shaders.properties), in declaration order: later ones may read earlier ones.
		for (LoadedPack.Custom c : pack.custom) {
			try {
				values.put(c.name(), c.expr().eval(env));
			} catch (RuntimeException e) {
				values.put(c.name(), new double[] {0});
			}
		}

		prevView.set(view);
		prevProj.set(glProjection);
		prevX = cx;
		prevY = cy;
		prevZ = cz;
	}

	/** Dev (-Dvelo.packDumpUniforms): every value of this frame into the log. */
	void dump() {
		StringBuilder b = new StringBuilder("Shader packs: uniform values");
		values.keySet().stream().sorted().forEach(k -> {
			double[] v = values.get(k);
			b.append("\n  ").append(k).append(" = ");
			for (int i = 0; i < v.length; i++) {
				b.append(i == 0 ? "" : ", ").append(String.format(java.util.Locale.ROOT, "%.4g", v[i]));
			}
		});
		net.veloclient.velo.VeloClient.LOGGER.info(b.toString());
	}

	private double constant(String name, double fallback) {
		try {
			String c = pack.constants.get(name);
			return c == null ? fallback : Double.parseDouble(c.replace("f", "").trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}

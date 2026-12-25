package net.veloclient.velo.client.lobby;

//? if >=26.2 {
/*import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

// The captured place on the graphics card: the three meshes of SceneMesher, the baked sun shadows as a height texture, a
// full-screen sky and one uniform block with everything the two lobby shaders need. Render thread only.
final class SceneView {

	// The look of one style: every colour and distance the shaders take from the uniform block.
	record Look(float elevation, float azimuth, float sun, float[] sunColor, float[] ambient, float ambientMin, float[] horizon, float[] zenith,
			float hazeStart, float hazeFull, float[] glow, float glowAmount, float[] lamp, float lampStrength, float stars, boolean shadows) {
	}

	// Clear: a bright morning with a high sun and long sight.
	static final Look CLEAR = new Look(52, -35, 0.85f, new float[] {1.0f, 0.96f, 0.86f}, new float[] {0.60f, 0.70f, 0.88f}, 0.12f,
			new float[] {0.74f, 0.85f, 0.97f}, new float[] {0.32f, 0.55f, 0.92f}, 70, 190, new float[] {1.0f, 0.9f, 0.7f}, 0.12f,
			new float[] {1.0f, 0.82f, 0.55f}, 0.35f, 0, true);
	// Dusk: a low orange sun on the right, long shadows, lamps shining, first stars.
	static final Look DUSK = new Look(7, 50, 1.1f, new float[] {1.0f, 0.55f, 0.25f}, new float[] {0.42f, 0.40f, 0.66f}, 0.10f,
			new float[] {0.98f, 0.55f, 0.32f}, new float[] {0.12f, 0.16f, 0.38f}, 50, 175, new float[] {1.0f, 0.52f, 0.22f}, 0.85f,
			new float[] {1.0f, 0.72f, 0.40f}, 1.0f, 0.4f, true);
	// Misty: overcast and close fog, soft light without cast shadows.
	static final Look MISTY = new Look(60, 0, 0.25f, new float[] {0.9f, 0.92f, 1.0f}, new float[] {0.80f, 0.85f, 0.92f}, 0.20f,
			new float[] {0.70f, 0.76f, 0.80f}, new float[] {0.60f, 0.67f, 0.74f}, 6, 75, new float[] {0.9f, 0.92f, 0.95f}, 0.05f,
			new float[] {1.0f, 0.82f, 0.55f}, 0.5f, 0, false);
	// Other dimensions keep their own air whatever the style says.
	private static final Look NETHER = new Look(60, 0, 0, new float[] {1, 1, 1}, new float[] {1.0f, 0.75f, 0.65f}, 0.35f,
			new float[] {0.20f, 0.05f, 0.03f}, new float[] {0.20f, 0.05f, 0.03f}, 10, 110, new float[] {0, 0, 0}, 0,
			new float[] {1.0f, 0.8f, 0.5f}, 0.9f, 0, false);
	private static final Look END = new Look(60, 30, 0.3f, new float[] {0.8f, 0.75f, 1.0f}, new float[] {0.70f, 0.65f, 0.85f}, 0.30f,
			new float[] {0.05f, 0.03f, 0.09f}, new float[] {0.04f, 0.03f, 0.07f}, 60, 200, new float[] {0, 0, 0}, 0,
			new float[] {1.0f, 0.8f, 0.5f}, 0.8f, 0, false);

	static Look look(int style, int dimension) {
		if (dimension == SceneData.NETHER) {
			return NETHER;
		}
		if (dimension == SceneData.END) {
			return END;
		}
		return style == 2 ? DUSK : style == 3 ? MISTY : CLEAR;
	}

	// Towards the light, in the scene's own coordinates: the look's sun, turned relative to where the camera looks.
	static float[] lightDirection(Look look, float yaw) {
		double elevation = Math.toRadians(look.elevation()), turn = Math.toRadians(yaw + look.azimuth());
		float flat = (float) Math.cos(elevation);
		// positive azimuth lies to the right of the view: the game's yaw grows clockwise seen from above
		return new float[] {(float) -Math.sin(turn) * flat, (float) Math.sin(elevation), (float) Math.cos(turn) * flat};
	}

	private static final int UNIFORM_BYTES = 64 + 19 * 16;
	private static final float NEAR = 0.1f, FAR = 2000f;

	private static com.mojang.blaze3d.pipeline.RenderPipeline sky, solid, cutout, translucent, figurePipeline;

	private static void pipelines() {
		if (sky != null) {
			return;
		}
		var all = LobbyGpu.pipelines();
		sky = all[0];
		solid = all[1];
		cutout = all[2];
		translucent = all[3];
		figurePipeline = all[4];
	}

	// One mesh on the card.
	private record Part(com.mojang.blaze3d.buffers.GpuBuffer buffer, int quads) {
	}

	final SceneData data;
	final float[][] shapes;
	final boolean[] leaves;
	final String name;
	// The style the shadow map was baked for (0: none yet).
	int shadowStyle = -1;
	private final Part[] parts = new Part[3];
	private final com.mojang.blaze3d.buffers.GpuBuffer person;
	private final com.mojang.blaze3d.buffers.GpuBuffer uniforms, skyVertices;
	private final com.mojang.blaze3d.textures.GpuSampler shadowSampler;
	private com.mojang.blaze3d.textures.GpuTexture shadowTexture;
	private com.mojang.blaze3d.textures.GpuTextureView shadowView;
	private SceneShadow shadow;
	private final long created = System.nanoTime();
	private boolean closed;

	SceneView(SceneData data, SceneMesher mesher, float[][] shapes, boolean[] leaves) {
		pipelines();
		this.data = data;
		this.shapes = shapes;
		this.leaves = leaves;
		this.name = data.name;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		parts[0] = upload(device, mesher.solid, "solid");
		parts[1] = upload(device, mesher.cutout, "cutout");
		parts[2] = upload(device, mesher.translucent, "translucent");
		uniforms = device.createBuffer(() -> "Velo lobby uniforms", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, (long) UNIFORM_BYTES);
		ByteBuffer corners = MemoryUtil.memAlloc(48);
		try {
			float[] c = {-1, -1, 0, 1, -1, 0, 1, 1, 0, -1, 1, 0};
			for (float v : c) {
				corners.putFloat(v);
			}
			corners.flip();
			skyVertices = device.createBuffer(() -> "Velo lobby sky", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, corners);
		} finally {
			MemoryUtil.memFree(corners);
		}
		shadowSampler = device.createSampler(com.mojang.blaze3d.textures.AddressMode.CLAMP_TO_EDGE, com.mojang.blaze3d.textures.AddressMode.CLAMP_TO_EDGE,
				com.mojang.blaze3d.textures.FilterMode.NEAREST, com.mojang.blaze3d.textures.FilterMode.NEAREST, 1, java.util.OptionalDouble.empty());
		person = device.createBuffer(() -> "Velo lobby player", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST,
				(long) LobbyPlayer.QUADS * 4 * SceneMesher.STRIDE);
		shadow(null, 0);
	}

	private static Part upload(com.mojang.blaze3d.systems.GpuDevice device, SceneMesher.Mesh mesh, String label) {
		int quads = mesh.quads();
		if (quads == 0) {
			return null;
		}
		ByteBuffer bytes = mesh.bytes.duplicate();
		bytes.flip();
		return new Part(device.createBuffer(() -> "Velo lobby " + label, com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, bytes), quads);
	}

	// Swaps the baked shadow (null: no shadows, a 1 x 1 map that never shades).
	void shadow(SceneShadow baked, int style) {
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (shadowView != null) {
			shadowView.close();
			shadowTexture.close();
		}
		int size = baked == null ? 1 : baked.size;
		shadowTexture = device.createTexture("Velo lobby shadow", com.mojang.blaze3d.textures.GpuTexture.USAGE_TEXTURE_BINDING
				| com.mojang.blaze3d.textures.GpuTexture.USAGE_COPY_DST, com.mojang.blaze3d.GpuFormat.R32_FLOAT, size, size, 1, 1);
		ByteBuffer bytes = MemoryUtil.memAlloc(size * size * 4);
		try {
			for (int i = 0; i < size * size; i++) {
				bytes.putFloat(baked == null ? SceneShadow.NOTHING : baked.map[i]);
			}
			bytes.flip();
			device.createCommandEncoder().writeToTexture(shadowTexture, bytes, 0, 0, 0, 0, size, size);
		} finally {
			MemoryUtil.memFree(bytes);
		}
		shadowView = device.createTextureView(shadowTexture);
		shadow = baked;
		shadowStyle = style;
	}

	// Seconds since the picture was built, for the fade in.
	float age() {
		return (System.nanoTime() - created) / 1e9f;
	}

	private static void put(ByteBuffer b, float... values) {
		for (float v : values) {
			b.putFloat(v);
		}
	}

	private static float[] cross(float[] a, float[] b) {
		return new float[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
	}

	private static float dot(float[] a, float x, float y, float z) {
		return a[0] * x + a[1] * y + a[2] * z;
	}

	private void figure(float[] v) {
		int sky = data.light[light()] & 15, block = data.light[light()] >> 4 & 15;
		ByteBuffer bytes = MemoryUtil.memAlloc(LobbyPlayer.QUADS * 4 * SceneMesher.STRIDE);
		try {
			for (int o = 0; o < v.length; o += LobbyPlayer.FLOATS) {
				bytes.putFloat(v[o]).putFloat(v[o + 1]).putFloat(v[o + 2]);
				bytes.put((byte) -1).put((byte) -1).put((byte) -1).put((byte) -1);
				bytes.putFloat(v[o + 3]).putFloat(v[o + 4]);
				bytes.put((byte) (block * 17)).put((byte) (sky * 17)).put((byte) 0).put((byte) 0);
				bytes.put((byte) Math.round(v[o + 5] * 127)).put((byte) Math.round(v[o + 6] * 127)).put((byte) Math.round(v[o + 7] * 127)).put((byte) 0);
			}
			bytes.flip();
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToBuffer(person.slice(), bytes);
		} finally {
			MemoryUtil.memFree(bytes);
		}
	}

	// the light where your head is
	private int light() {
		int x = Math.max(0, Math.min(SceneData.SIZE - 1, (int) data.x)), y = Math.max(0, Math.min(SceneData.HEIGHT - 1, (int) (data.y + 1.5f)));
		return SceneData.index(x, y, Math.max(0, Math.min(SceneData.SIZE - 1, (int) data.z)));
	}

	boolean full(int x, int y, int z) {
		if (!SceneData.inside(x, y, z)) {
			return false;
		}
		int id = data.blocks[SceneData.index(x, y, z)];
		float[] shape = shapes[id];
		return leaves[id] || shape != null && shape.length == 0;
	}

	// Draws over the whole main picture. {@code seconds}: time since the screen opened; {@code shift}: lens shift, -1..1.
	void draw(int style, float seconds, float shift) {
		if (closed) {
			return;
		}
		var mc = net.minecraft.client.Minecraft.getInstance();
		var target = mc.gameRenderer.mainRenderTarget();
		int width = target.width, height = target.height;
		if (width <= 0 || height <= 0 || target.getDepthTextureView() == null) {
			return;
		}
		Look look = look(style, data.dimension);

		float[] eye = new float[3], to = new float[3];
		LobbyPlayer.shot(data, this::full, seconds, eye, to);
		float cx = eye[0], cy = eye[1], cz = eye[2];
		float[] f = {to[0] - cx, to[1] - cy, to[2] - cz};
		float far = (float) Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]), flat = (float) Math.sqrt(f[0] * f[0] + f[2] * f[2]);
		float[] r = {-f[2] / flat, 0, f[0] / flat};
		f[0] /= far;
		f[1] /= far;
		f[2] /= far;
		float[] u = cross(r, f);

		float aspect = width / (float) height;
		float tanX = Math.min(0.384f * aspect, 1.1f), tanY = tanX / aspect;
		float[] light = lightDirection(look, data.yaw);

		ByteBuffer ubo = MemoryUtil.memAlloc(UNIFORM_BYTES);
		try {
			// ViewProj, column by column: x = right / tanX + shift * depth, y = up / tanY, z = depth for 0..1, w = depth
			float k = FAR / (FAR - NEAR);
			float[][] rows = {
					{r[0] / tanX + shift * f[0], r[1] / tanX + shift * f[1], r[2] / tanX + shift * f[2], 0},
					{u[0] / tanY, u[1] / tanY, u[2] / tanY, 0},
					{f[0] * k, f[1] * k, f[2] * k, -FAR * NEAR / (FAR - NEAR)},
					{f[0], f[1], f[2], 0}};
			for (int row = 0; row < 4; row++) {
				rows[row][3] += row == 2 ? -k * dot(f, cx, cy, cz) : -dot(rows[row], cx, cy, cz);
			}
			for (int col = 0; col < 4; col++) {
				for (int row = 0; row < 4; row++) {
					ubo.putFloat(rows[row][col]);
				}
			}
			put(ubo, cx, cy, cz, seconds);
			put(ubo, light[0], light[1], light[2], look.sun());
			boolean shadowed = shadow != null && look.shadows() && shadowStyle == style;
			put(ubo, look.sunColor()[0], look.sunColor()[1], look.sunColor()[2], shadowed ? 1 : 0);
			put(ubo, look.ambient()[0], look.ambient()[1], look.ambient()[2], look.ambientMin());
			put(ubo, look.horizon()[0], look.horizon()[1], look.horizon()[2], look.hazeStart());
			put(ubo, look.zenith()[0], look.zenith()[1], look.zenith()[2], look.hazeFull());
			put(ubo, look.glow()[0], look.glow()[1], look.glow()[2], look.glowAmount());
			put(ubo, look.lamp()[0], look.lamp()[1], look.lamp()[2], look.lampStrength());
			if (shadowed) {
				put(ubo, shadow.u[0], shadow.u[1], shadow.u[2], shadow.centerU);
				put(ubo, shadow.v[0], shadow.v[1], shadow.v[2], shadow.centerV);
				put(ubo, shadow.s[0], shadow.s[1], shadow.s[2], shadow.scale);
			} else {
				put(ubo, 1, 0, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1);
			}
			put(ubo, r[0] * tanX, r[1] * tanX, r[2] * tanX, shift);
			put(ubo, u[0] * tanY, u[1] * tanY, u[2] * tanY, 0);
			put(ubo, f[0], f[1], f[2], look.stars());
			put(ubo, data.dimension, 2, 1, -1);
			float presence = Lobby.figureOutside() ? 0 : Lobby.presence(this);
			put(ubo, data.x, data.y, data.z, presence > 0.5f ? 1 : 0);
			put(ubo, new float[8]);
			put(ubo, Intro.radius(), 0, 0, 0);
			ubo.flip();

			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(uniforms.slice(), ubo);
			boolean slim = net.veloclient.velo.client.gui.widget.SkinModelPreview.currentSlim();
			var skin = net.veloclient.velo.client.gui.widget.SkinModelPreview.currentTexture();
			mc.getTextureManager().getTexture(skin); // loads it now: an upload is not allowed inside the render pass
			if (presence > 0) {
				figure(LobbyPlayer.placed(data, slim, seconds, presence));
			}
			
			int most = Math.max(1, Math.max(parts[0] == null ? 0 : parts[0].quads(), Math.max(parts[1] == null ? 0 : parts[1].quads(), parts[2] == null ? 0 : parts[2].quads())));
			most = Math.max(most, LobbyPlayer.QUADS);
			var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
			var indexBuffer = indices.getBuffer(Math.max(6, most * 6));
			try (var pass = LobbyGpu.pass(encoder, target)) {
				pass.setIndexBuffer(indexBuffer, indices.type());
				LobbyGpu.setPipeline(pass, sky);
				pass.setUniform("VeloLobby", uniforms);
				pass.setVertexBuffer(0, skyVertices.slice());
				pass.drawIndexed(6, 1, 0, 0, 0);
				com.mojang.blaze3d.pipeline.RenderPipeline[] pipelines = {solid, cutout, translucent};
				for (int i = 0; i < 3; i++) {
					if (i == 2 && presence > 0) {
						LobbyGpu.setPipeline(pass, figurePipeline);
						pass.setUniform("VeloLobby", uniforms);
						LobbyGpu.bindSkin(pass, skin);
						LobbyGpu.bindTexture(pass, "ShadowMap", shadowView, shadowSampler);
						pass.setVertexBuffer(0, person.slice());
						pass.drawIndexed(LobbyPlayer.QUADS * 6, 1, 0, 0, 0);
					}
					if (parts[i] == null) {
						continue;
					}
					LobbyGpu.setPipeline(pass, pipelines[i]);
					pass.setUniform("VeloLobby", uniforms);
					LobbyGpu.bindAtlas(pass);
					LobbyGpu.bindTexture(pass, "ShadowMap", shadowView, shadowSampler);
					pass.setVertexBuffer(0, parts[i].buffer().slice());
					pass.drawIndexed(parts[i].quads() * 6, 1, 0, 0, 0);
				}
			}
			encoder.clearDepthTexture(target.getDepthTexture(), 0.0); // the GUI starts on an empty depth
		} finally {
			MemoryUtil.memFree(ubo);
		}
	}

	void close() {
		if (closed) {
			return;
		}
		closed = true;
		for (Part part : parts) {
			if (part != null) {
				part.buffer().close();
			}
		}
		uniforms.close();
		person.close();
		skyVertices.close();
		shadowView.close();
		shadowTexture.close();
		shadowSampler.close();
	}
}
*///?}

//? if >=26.1 && <26.2 {
/*import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

// The captured place on the graphics card: the three meshes of SceneMesher, the baked sun shadows as a height texture, a
// full-screen sky and one uniform block with everything the two lobby shaders need. Render thread only.
final class SceneView {

	// The look of one style: every colour and distance the shaders take from the uniform block.
	record Look(float elevation, float azimuth, float sun, float[] sunColor, float[] ambient, float ambientMin, float[] horizon, float[] zenith,
			float hazeStart, float hazeFull, float[] glow, float glowAmount, float[] lamp, float lampStrength, float stars, boolean shadows) {
	}

	// Clear: a bright morning with a high sun and long sight.
	static final Look CLEAR = new Look(52, -35, 0.85f, new float[] {1.0f, 0.96f, 0.86f}, new float[] {0.60f, 0.70f, 0.88f}, 0.12f,
			new float[] {0.74f, 0.85f, 0.97f}, new float[] {0.32f, 0.55f, 0.92f}, 70, 190, new float[] {1.0f, 0.9f, 0.7f}, 0.12f,
			new float[] {1.0f, 0.82f, 0.55f}, 0.35f, 0, true);
	// Dusk: a low orange sun on the right, long shadows, lamps shining, first stars.
	static final Look DUSK = new Look(7, 50, 1.1f, new float[] {1.0f, 0.55f, 0.25f}, new float[] {0.42f, 0.40f, 0.66f}, 0.10f,
			new float[] {0.98f, 0.55f, 0.32f}, new float[] {0.12f, 0.16f, 0.38f}, 50, 175, new float[] {1.0f, 0.52f, 0.22f}, 0.85f,
			new float[] {1.0f, 0.72f, 0.40f}, 1.0f, 0.4f, true);
	// Misty: overcast and close fog, soft light without cast shadows.
	static final Look MISTY = new Look(60, 0, 0.25f, new float[] {0.9f, 0.92f, 1.0f}, new float[] {0.80f, 0.85f, 0.92f}, 0.20f,
			new float[] {0.70f, 0.76f, 0.80f}, new float[] {0.60f, 0.67f, 0.74f}, 6, 75, new float[] {0.9f, 0.92f, 0.95f}, 0.05f,
			new float[] {1.0f, 0.82f, 0.55f}, 0.5f, 0, false);
	// Other dimensions keep their own air whatever the style says.
	private static final Look NETHER = new Look(60, 0, 0, new float[] {1, 1, 1}, new float[] {1.0f, 0.75f, 0.65f}, 0.35f,
			new float[] {0.20f, 0.05f, 0.03f}, new float[] {0.20f, 0.05f, 0.03f}, 10, 110, new float[] {0, 0, 0}, 0,
			new float[] {1.0f, 0.8f, 0.5f}, 0.9f, 0, false);
	private static final Look END = new Look(60, 30, 0.3f, new float[] {0.8f, 0.75f, 1.0f}, new float[] {0.70f, 0.65f, 0.85f}, 0.30f,
			new float[] {0.05f, 0.03f, 0.09f}, new float[] {0.04f, 0.03f, 0.07f}, 60, 200, new float[] {0, 0, 0}, 0,
			new float[] {1.0f, 0.8f, 0.5f}, 0.8f, 0, false);

	static Look look(int style, int dimension) {
		if (dimension == SceneData.NETHER) {
			return NETHER;
		}
		if (dimension == SceneData.END) {
			return END;
		}
		return style == 2 ? DUSK : style == 3 ? MISTY : CLEAR;
	}

	// Towards the light, in the scene's own coordinates: the look's sun, turned relative to where the camera looks.
	static float[] lightDirection(Look look, float yaw) {
		double elevation = Math.toRadians(look.elevation()), turn = Math.toRadians(yaw + look.azimuth());
		float flat = (float) Math.cos(elevation);
		// positive azimuth lies to the right of the view: the game's yaw grows clockwise seen from above
		return new float[] {(float) -Math.sin(turn) * flat, (float) Math.sin(elevation), (float) Math.cos(turn) * flat};
	}

	private static final int UNIFORM_BYTES = 64 + 19 * 16;
	private static final float NEAR = 0.1f, FAR = 2000f;

	// Vanilla's elements where they exist; the "Baked" bytes get an element of their own (a free id, from the top).
	private static final com.mojang.blaze3d.vertex.VertexFormatElement BAKED = bakedElement();
	private static final com.mojang.blaze3d.vertex.VertexFormat FORMAT = com.mojang.blaze3d.vertex.VertexFormat.builder()
			.add("Position", com.mojang.blaze3d.vertex.VertexFormatElement.POSITION)
			.add("Color", com.mojang.blaze3d.vertex.VertexFormatElement.COLOR)
			.add("UV0", com.mojang.blaze3d.vertex.VertexFormatElement.UV0)
			.add("Baked", BAKED)
			.add("Normal", com.mojang.blaze3d.vertex.VertexFormatElement.NORMAL)
			.padding(1)
			.build();

	private static com.mojang.blaze3d.vertex.VertexFormatElement bakedElement() {
		for (int id = 31; id >= 8; id--) {
			if (com.mojang.blaze3d.vertex.VertexFormatElement.byId(id) == null) {
				return com.mojang.blaze3d.vertex.VertexFormatElement.register(id, 0, com.mojang.blaze3d.vertex.VertexFormatElement.Type.UBYTE, true, 4);
			}
		}
		throw new IllegalStateException("no free vertex element id");
	}

	private static com.mojang.blaze3d.pipeline.RenderPipeline sky, solid, cutout, translucent, figurePipeline;

	private static com.mojang.blaze3d.pipeline.RenderPipeline.Builder terrain(String name) {
		var id = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_terrain");
		// no float textures here: the shadow heights travel in RGBA8 (the define makes the shader decode them)
		return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_" + name))
				.withVertexShader(id).withFragmentShader(id)
				.withUniform("VeloLobby", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
				.withSampler("Atlas").withSampler("ShadowMap")
				.withShaderDefine("SHADOW_RGBA8")
				.withVertexFormat(FORMAT, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS)
				.withCull(false);
	}

	private static void pipelines() {
		if (sky != null) {
			return;
		}
		var skyId = net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/lobby_sky");
		sky = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
				.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "pipeline/lobby_sky"))
				.withVertexShader(skyId).withFragmentShader(skyId)
				.withUniform("VeloLobby", com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
				.withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS)
				.withCull(false)
				.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.ALWAYS_PASS, false))
				.build();
		var depth = new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL, true);
		solid = terrain("solid").withDepthStencilState(depth).build();
		cutout = terrain("cutout").withShaderDefine("CUTOUT").withDepthStencilState(depth).build();
		figurePipeline = terrain("figure").withShaderDefine("CUTOUT").withShaderDefine("FIGURE").withDepthStencilState(depth).build();
		translucent = terrain("translucent").withShaderDefine("WATERY")
				.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL, false))
				.withColorTargetState(new com.mojang.blaze3d.pipeline.ColorTargetState(com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT)).build();
	}

	// One mesh on the card.
	private record Part(com.mojang.blaze3d.buffers.GpuBuffer buffer, int quads) {
	}

	final SceneData data;
	final float[][] shapes;
	final boolean[] leaves;
	final String name;
	// The style the shadow map was baked for (0: none yet).
	int shadowStyle = -1;
	private final Part[] parts = new Part[3];
	private final com.mojang.blaze3d.buffers.GpuBuffer person;
	private final com.mojang.blaze3d.buffers.GpuBuffer uniforms, skyVertices;
	private final com.mojang.blaze3d.textures.GpuSampler shadowSampler;
	private com.mojang.blaze3d.textures.GpuTexture shadowTexture;
	private com.mojang.blaze3d.textures.GpuTextureView shadowView;
	private SceneShadow shadow;
	private final long created = System.nanoTime();
	private boolean closed;

	SceneView(SceneData data, SceneMesher mesher, float[][] shapes, boolean[] leaves) {
		pipelines();
		this.data = data;
		this.shapes = shapes;
		this.leaves = leaves;
		this.name = data.name;
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		parts[0] = upload(device, mesher.solid, "solid");
		parts[1] = upload(device, mesher.cutout, "cutout");
		parts[2] = upload(device, mesher.translucent, "translucent");
		uniforms = device.createBuffer(() -> "Velo lobby uniforms", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_UNIFORM | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST, (long) UNIFORM_BYTES);
		ByteBuffer corners = MemoryUtil.memAlloc(48);
		try {
			float[] c = {-1, -1, 0, 1, -1, 0, 1, 1, 0, -1, 1, 0};
			for (float v : c) {
				corners.putFloat(v);
			}
			corners.flip();
			skyVertices = device.createBuffer(() -> "Velo lobby sky", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, corners);
		} finally {
			MemoryUtil.memFree(corners);
		}
		shadowSampler = device.createSampler(com.mojang.blaze3d.textures.AddressMode.CLAMP_TO_EDGE, com.mojang.blaze3d.textures.AddressMode.CLAMP_TO_EDGE,
				com.mojang.blaze3d.textures.FilterMode.NEAREST, com.mojang.blaze3d.textures.FilterMode.NEAREST, 1, java.util.OptionalDouble.empty());
		person = device.createBuffer(() -> "Velo lobby player", com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX | com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST,
				(long) LobbyPlayer.QUADS * 4 * SceneMesher.STRIDE);
		shadow(null, 0);
	}

	private static Part upload(com.mojang.blaze3d.systems.GpuDevice device, SceneMesher.Mesh mesh, String label) {
		int quads = mesh.quads();
		if (quads == 0) {
			return null;
		}
		ByteBuffer bytes = mesh.bytes.duplicate();
		bytes.flip();
		return new Part(device.createBuffer(() -> "Velo lobby " + label, com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, bytes), quads);
	}

	// Swaps the baked shadow (null: no shadows, a 1 x 1 map that never shades).
	void shadow(SceneShadow baked, int style) {
		var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
		if (shadowView != null) {
			shadowView.close();
			shadowTexture.close();
		}
		int size = baked == null ? 1 : baked.size;
		shadowTexture = device.createTexture("Velo lobby shadow", com.mojang.blaze3d.textures.GpuTexture.USAGE_TEXTURE_BINDING
				| com.mojang.blaze3d.textures.GpuTexture.USAGE_COPY_DST, com.mojang.blaze3d.textures.TextureFormat.RGBA8, size, size, 1, 1);
		ByteBuffer bytes = MemoryUtil.memAlloc(size * size * 4);
		try {
			for (int i = 0; i < size * size; i++) {
				// 24 bit fixed point over -4096 .. 4096 in R, G, B (the shader decodes the same sum)
				float h = baked == null ? SceneShadow.NOTHING : baked.map[i];
				int q = Math.round(Math.max(0f, Math.min(1f, (h + 4096f) / 8192f)) * 16777215f);
				bytes.put((byte) (q >> 16)).put((byte) (q >> 8)).put((byte) q).put((byte) 255);
			}
			bytes.flip();
			device.createCommandEncoder().writeToTexture(shadowTexture, bytes, com.mojang.blaze3d.platform.NativeImage.Format.RGBA, 0, 0, 0, 0, size, size);
		} finally {
			MemoryUtil.memFree(bytes);
		}
		shadowView = device.createTextureView(shadowTexture);
		shadow = baked;
		shadowStyle = style;
	}

	// Seconds since the picture was built, for the fade in.
	float age() {
		return (System.nanoTime() - created) / 1e9f;
	}

	private static void put(ByteBuffer b, float... values) {
		for (float v : values) {
			b.putFloat(v);
		}
	}

	private static float[] cross(float[] a, float[] b) {
		return new float[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
	}

	private static float dot(float[] a, float x, float y, float z) {
		return a[0] * x + a[1] * y + a[2] * z;
	}

	private void figure(float[] v) {
		int sky = data.light[light()] & 15, block = data.light[light()] >> 4 & 15;
		ByteBuffer bytes = MemoryUtil.memAlloc(LobbyPlayer.QUADS * 4 * SceneMesher.STRIDE);
		try {
			for (int o = 0; o < v.length; o += LobbyPlayer.FLOATS) {
				bytes.putFloat(v[o]).putFloat(v[o + 1]).putFloat(v[o + 2]);
				bytes.put((byte) -1).put((byte) -1).put((byte) -1).put((byte) -1);
				bytes.putFloat(v[o + 3]).putFloat(v[o + 4]);
				bytes.put((byte) (block * 17)).put((byte) (sky * 17)).put((byte) 0).put((byte) 0);
				bytes.put((byte) Math.round(v[o + 5] * 127)).put((byte) Math.round(v[o + 6] * 127)).put((byte) Math.round(v[o + 7] * 127)).put((byte) 0);
			}
			bytes.flip();
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().writeToBuffer(person.slice(), bytes);
		} finally {
			MemoryUtil.memFree(bytes);
		}
	}

	// the light where your head is
	private int light() {
		int x = Math.max(0, Math.min(SceneData.SIZE - 1, (int) data.x)), y = Math.max(0, Math.min(SceneData.HEIGHT - 1, (int) (data.y + 1.5f)));
		return SceneData.index(x, y, Math.max(0, Math.min(SceneData.SIZE - 1, (int) data.z)));
	}

	boolean full(int x, int y, int z) {
		if (!SceneData.inside(x, y, z)) {
			return false;
		}
		int id = data.blocks[SceneData.index(x, y, z)];
		float[] shape = shapes[id];
		return leaves[id] || shape != null && shape.length == 0;
	}

	// Draws over the whole main picture. {@code seconds}: time since the screen opened; {@code shift}: lens shift, -1..1.
	void draw(int style, float seconds, float shift) {
		if (closed) {
			return;
		}
		var mc = net.minecraft.client.Minecraft.getInstance();
		var target = mc.getMainRenderTarget();
		int width = target.width, height = target.height;
		if (width <= 0 || height <= 0 || target.getDepthTextureView() == null) {
			return;
		}
		Look look = look(style, data.dimension);

		float[] eye = new float[3], to = new float[3];
		LobbyPlayer.shot(data, this::full, seconds, eye, to);
		float cx = eye[0], cy = eye[1], cz = eye[2];
		float[] f = {to[0] - cx, to[1] - cy, to[2] - cz};
		float far = (float) Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]), flat = (float) Math.sqrt(f[0] * f[0] + f[2] * f[2]);
		float[] r = {-f[2] / flat, 0, f[0] / flat};
		f[0] /= far;
		f[1] /= far;
		f[2] /= far;
		float[] u = cross(r, f);

		float aspect = width / (float) height;
		float tanX = Math.min(0.384f * aspect, 1.1f), tanY = tanX / aspect;
		float[] light = lightDirection(look, data.yaw);

		ByteBuffer ubo = MemoryUtil.memAlloc(UNIFORM_BYTES);
		try {
			// ViewProj, column by column: x = right / tanX + shift * depth, y = up / tanY, z = depth for 0..1, w = depth
			float k = FAR / (FAR - NEAR);
			float[][] rows = {
					{r[0] / tanX + shift * f[0], r[1] / tanX + shift * f[1], r[2] / tanX + shift * f[2], 0},
					{u[0] / tanY, u[1] / tanY, u[2] / tanY, 0},
					{f[0] * k, f[1] * k, f[2] * k, -FAR * NEAR / (FAR - NEAR)},
					{f[0], f[1], f[2], 0}};
			for (int row = 0; row < 4; row++) {
				rows[row][3] += row == 2 ? -k * dot(f, cx, cy, cz) : -dot(rows[row], cx, cy, cz);
			}
			for (int col = 0; col < 4; col++) {
				for (int row = 0; row < 4; row++) {
					ubo.putFloat(rows[row][col]);
				}
			}
			put(ubo, cx, cy, cz, seconds);
			put(ubo, light[0], light[1], light[2], look.sun());
			boolean shadowed = shadow != null && look.shadows() && shadowStyle == style;
			put(ubo, look.sunColor()[0], look.sunColor()[1], look.sunColor()[2], shadowed ? 1 : 0);
			put(ubo, look.ambient()[0], look.ambient()[1], look.ambient()[2], look.ambientMin());
			put(ubo, look.horizon()[0], look.horizon()[1], look.horizon()[2], look.hazeStart());
			put(ubo, look.zenith()[0], look.zenith()[1], look.zenith()[2], look.hazeFull());
			put(ubo, look.glow()[0], look.glow()[1], look.glow()[2], look.glowAmount());
			put(ubo, look.lamp()[0], look.lamp()[1], look.lamp()[2], look.lampStrength());
			if (shadowed) {
				put(ubo, shadow.u[0], shadow.u[1], shadow.u[2], shadow.centerU);
				put(ubo, shadow.v[0], shadow.v[1], shadow.v[2], shadow.centerV);
				put(ubo, shadow.s[0], shadow.s[1], shadow.s[2], shadow.scale);
			} else {
				put(ubo, 1, 0, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1);
			}
			put(ubo, r[0] * tanX, r[1] * tanX, r[2] * tanX, shift);
			put(ubo, u[0] * tanY, u[1] * tanY, u[2] * tanY, 0);
			put(ubo, f[0], f[1], f[2], look.stars());
			put(ubo, data.dimension, 2, 1, -1);
			float presence = Lobby.figureOutside() ? 0 : Lobby.presence(this);
			put(ubo, data.x, data.y, data.z, presence > 0.5f ? 1 : 0);
			put(ubo, new float[8]);
			put(ubo, Intro.radius(), 0, 0, 0);
			ubo.flip();

			var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
			var encoder = device.createCommandEncoder();
			encoder.writeToBuffer(uniforms.slice(), ubo);
			boolean slim = net.veloclient.velo.client.gui.widget.SkinModelPreview.currentSlim();
			var skin = mc.getTextureManager().getTexture(net.veloclient.velo.client.gui.widget.SkinModelPreview.currentTexture());
			if (presence > 0) {
				figure(LobbyPlayer.placed(data, slim, seconds, presence));
			}
			var atlas = mc.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
			int most = Math.max(1, Math.max(parts[0] == null ? 0 : parts[0].quads(), Math.max(parts[1] == null ? 0 : parts[1].quads(), parts[2] == null ? 0 : parts[2].quads())));
			most = Math.max(most, LobbyPlayer.QUADS);
			var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
			var indexBuffer = indices.getBuffer(Math.max(6, most * 6));
			try (var pass = encoder.createRenderPass(() -> "Velo lobby", target.getColorTextureView(), java.util.OptionalInt.empty(),
					target.getDepthTextureView(), java.util.OptionalDouble.of(1.0))) {
				pass.setIndexBuffer(indexBuffer, indices.type());
				pass.setPipeline(sky);
				pass.setUniform("VeloLobby", uniforms);
				pass.setVertexBuffer(0, skyVertices);
				pass.drawIndexed(0, 0, 6, 1);
				com.mojang.blaze3d.pipeline.RenderPipeline[] pipelines = {solid, cutout, translucent};
				for (int i = 0; i < 3; i++) {
					if (i == 2 && presence > 0) {
						pass.setPipeline(figurePipeline);
						pass.setUniform("VeloLobby", uniforms);
						pass.bindTexture("Atlas", skin.getTextureView(), skin.getSampler());
						pass.bindTexture("ShadowMap", shadowView, shadowSampler);
						pass.setVertexBuffer(0, person);
						pass.drawIndexed(0, 0, LobbyPlayer.QUADS * 6, 1);
					}
					if (parts[i] == null) {
						continue;
					}
					pass.setPipeline(pipelines[i]);
					pass.setUniform("VeloLobby", uniforms);
					pass.bindTexture("Atlas", atlas.getTextureView(), atlas.getSampler());
					pass.bindTexture("ShadowMap", shadowView, shadowSampler);
					pass.setVertexBuffer(0, parts[i].buffer());
					pass.drawIndexed(0, 0, parts[i].quads() * 6, 1);
				}
			}
			encoder.clearDepthTexture(target.getDepthTexture(), 1.0); // the GUI starts on an empty depth
		} finally {
			MemoryUtil.memFree(ubo);
		}
	}

	void close() {
		if (closed) {
			return;
		}
		closed = true;
		for (Part part : parts) {
			if (part != null) {
				part.buffer().close();
			}
		}
		uniforms.close();
		person.close();
		skyVertices.close();
		shadowView.close();
		shadowTexture.close();
		shadowSampler.close();
	}
}
*///?}

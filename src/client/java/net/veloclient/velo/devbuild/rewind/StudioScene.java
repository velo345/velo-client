package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.veloclient.velo.devbuild.rewind.studio.Scene;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** What Rewind Studio adds to the replayed world: posed actors, extra ones, builds, texts and lights. */
public final class StudioScene {

	/** The scene's own actors as they stand in the world, by uuid. */
	private static final Map<String, Entity> EXTRAS = new HashMap<>();
	private static final Map<String, String> KINDS = new HashMap<>();
	private static int nextId = Integer.MIN_VALUE / 2 + 70_000;
	private static final float[] BENDS = new float[net.veloclient.velo.client.emotes.EmoteLibrary.POSE_FLOATS];

	/** Stands at the camera, unseen: what isn't anybody's (texts, builds, lights) is drawn along with it. */
	private static Entity anchor;
	private static final UUID ANCHOR = new UUID(0x76656C6FL, 0x73747564L);
	private static final Object HERE = new Object();

	private StudioScene() {
	}

	// ---- every frame ----

	/** Before the world's entities are looked at: the scene's own things stand where they belong at this moment. */
	static void before() {
		Studio.guard("scene", StudioScene::stand);
	}

	private static void stand() {
		MinecraftClient client = MinecraftClient.getInstance();
		Scene scene = Studio.project == null || !StudioWorld.here() ? null : Studio.scene();
		if (scene == null) {
			clear();
			return;
		}
		double t = Studio.sceneTime();
		anchor(client, scene);
		StudioPictures.tick();
		RewindPlayer.light(); // chunks that just came bring their light along: it would wipe what our blocks give
		StudioGround.changed = false;
		StudioBuilds.update(scene, t);
		StudioModels.update(scene, t);
		StudioEffects.update(scene, t);
		StudioType.update(scene, t);
		if (StudioGround.changed) {
			RewindPlayer.light();
		}
		for (var it = EXTRAS.entrySet().iterator(); it.hasNext(); ) {
			var e = it.next();
			Scene.Actor a = scene.actors.get(e.getKey());
			if (a == null || a.hidden || !a.there(t) || !kind(a).equals(KINDS.get(e.getKey())) || !alive(client, e.getValue())) {
				remove(client, e.getValue());
				it.remove();
			}
		}
		for (Scene.Actor a : scene.actors.values()) {
			if (!a.extra() || a.hidden || !a.there(t)) {
				continue;
			}
			Entity e = EXTRAS.get(a.uuid);
			if (e == null) {
				e = create(client, a);
				if (e == null) {
					continue;
				}
				EXTRAS.put(a.uuid, e);
				KINDS.put(a.uuid, kind(a));
			}
			double[] at = a.at(t);
			stand(e, at[0], at[1], at[2], (float) StudioActors.prop(a, "yaw", t, 0));
		}
	}

	private static void anchor(MinecraftClient client, Scene scene) {
		if (anchor != null && !alive(client, anchor)) {
			anchor = null;
		}
		double[] c = scene.builds.isEmpty() && scene.texts.isEmpty() && scene.lights.isEmpty() && scene.models.isEmpty() && scene.fx.isEmpty() ? null : StudioWorld.camera();
		if (c == null) {
			if (anchor != null) {
				remove(client, anchor);
				anchor = null;
			}
			return;
		}
		if (anchor == null) {
			Scene.Actor a = new Scene.Actor();
			a.type = "minecraft:interaction";
			a.uuid = ANCHOR.toString();
			anchor = create(client, a);
		}
		if (anchor != null) {
			stand(anchor, c[0], c[1], c[2], 0);
		}
	}

	static boolean anchor(Entity e) {
		return e == anchor;
	}

	static void clear() {
		if (anchor != null) {
			remove(MinecraftClient.getInstance(), anchor);
			anchor = null;
		}
		StudioBuilds.clear();
		StudioType.clear();
		StudioModels.clear();
		StudioEffects.clear();
		StudioPictures.clear();
		if (!EXTRAS.isEmpty()) {
			for (Entity e : EXTRAS.values()) {
				remove(MinecraftClient.getInstance(), e);
			}
			EXTRAS.clear();
			KINDS.clear();
		}
	}

	private static String kind(Scene.Actor a) {
		return a.type + "|" + a.skin + "|" + a.baby + a.gear;
	}

	private static Entity create(MinecraftClient client, Scene.Actor a) {
		try {
			Entity e = make(client, a);
			if (e != null) {
				e.setId(nextId++);
				dress(e, a);
				add(client, e, UUID.fromString(a.uuid));
			}
			return e;
		} catch (RuntimeException ex) {
			net.veloclient.velo.VeloClient.LOGGER.warn("Rewind Studio: can't make a {}", a.type, ex);
			a.hidden = true;
			return null;
		}
	}

	//? if <26.1 {
	private static boolean alive(MinecraftClient client, Entity e) {
		return !e.isRemoved() && e.getEntityWorld() == client.world && client.world.getEntityById(e.getId()) == e;
	}

	private static void remove(MinecraftClient client, Entity e) {
		if (client.world != null && client.world.getEntityById(e.getId()) == e) {
			client.world.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
		}
	}

	private static Entity make(MinecraftClient client, Scene.Actor a) {
		if (a.type.equals("minecraft:player")) {
			String source = a.skin;
			return new net.minecraft.client.network.OtherClientPlayerEntity(client.world, new com.mojang.authlib.GameProfile(UUID.fromString(a.uuid), "Actor")) {
				@Override
				public net.minecraft.entity.player.SkinTextures getSkin() {
					return source != null && RewindApply.skin(source) instanceof net.minecraft.entity.player.SkinTextures s ? s : super.getSkin();
				}

				@Override
				public boolean isModelPartVisible(net.minecraft.entity.player.PlayerModelPart part) {
					return true;
				}
			};
		}
		return net.minecraft.registry.Registries.ENTITY_TYPE.get(net.minecraft.util.Identifier.of(a.type)).create(client.world, net.minecraft.entity.SpawnReason.COMMAND);
	}

	private static void dress(Entity e, Scene.Actor a) {
		if (e instanceof net.minecraft.entity.mob.MobEntity m && a.baby) {
			m.setBaby(true);
		}
		if (e instanceof net.minecraft.entity.LivingEntity l) {
			for (var slot : net.minecraft.entity.EquipmentSlot.values()) {
				String id = a.gear.get(slot.getName());
				var key = id == null ? null : net.minecraft.util.Identifier.tryParse(id);
				if (key != null) {
					l.equipStack(slot, new net.minecraft.item.ItemStack(net.minecraft.registry.Registries.ITEM.get(key)));
				}
			}
		}
	}

	/** Every item there is. */
	static List<String> items() {
		TreeSet<String> out = new TreeSet<>();
		for (var i : net.minecraft.registry.Registries.ITEM) {
			out.add(net.minecraft.registry.Registries.ITEM.getId(i).toString());
		}
		out.remove("minecraft:air");
		return new ArrayList<>(out);
	}

	static String group(String type) {
		var g = net.minecraft.registry.Registries.ENTITY_TYPE.get(net.minecraft.util.Identifier.tryParse(type)).getSpawnGroup();
		return g == net.minecraft.entity.SpawnGroup.MONSTER ? "Monsters" : g == net.minecraft.entity.SpawnGroup.MISC ? "Others" : "Animals";
	}

	private static void add(MinecraftClient client, Entity e, UUID id) {
		e.setUuid(id);
		e.setNoGravity(true);
		e.setSilent(true);
		client.world.addEntity(e);
	}

	private static void stand(Entity e, double x, double y, double z, float yaw) {
		e.setPosition(x, y, z);
		e.lastX = e.lastRenderX = x;
		e.lastY = e.lastRenderY = y;
		e.lastZ = e.lastRenderZ = z;
		e.setVelocity(0, 0, 0);
		e.setYaw(yaw);
		e.lastYaw = yaw;
		e.setPitch(0);
		e.lastPitch = 0;
		if (e instanceof net.minecraft.entity.LivingEntity l) {
			l.bodyYaw = l.lastBodyYaw = l.headYaw = l.lastHeadYaw = yaw;
		}
	}
	//?} else {
	/*private static boolean alive(MinecraftClient client, Entity e) {
		return !e.isRemoved() && e.level() == client.level && client.level.getEntity(e.getId()) == e;
	}

	private static void remove(MinecraftClient client, Entity e) {
		if (client.level != null && client.level.getEntity(e.getId()) == e) {
			client.level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
		}
	}

	private static Entity make(MinecraftClient client, Scene.Actor a) {
		if (a.type.equals("minecraft:player")) {
			String source = a.skin;
			return new net.minecraft.client.player.RemotePlayer(client.level, new com.mojang.authlib.GameProfile(UUID.fromString(a.uuid), "Actor")) {
				@Override
				public net.minecraft.world.entity.player.PlayerSkin getSkin() {
					return source != null && RewindApply.skin(source) instanceof net.minecraft.world.entity.player.PlayerSkin s ? s : super.getSkin();
				}

				@Override
				public boolean isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart part) {
					return true;
				}
			};
		}
		return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.parse(a.type)).create(client.level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
	}

	private static void dress(Entity e, Scene.Actor a) {
		if (e instanceof net.minecraft.world.entity.Mob m && a.baby) {
			m.setBaby(true);
		}
		if (e instanceof net.minecraft.world.entity.LivingEntity l) {
			for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
				String id = a.gear.get(slot.getName());
				var key = id == null ? null : net.minecraft.resources.Identifier.tryParse(id);
				if (key != null) {
					l.setItemSlot(slot, new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(key)));
				}
			}
		}
	}

	static List<String> items() {
		TreeSet<String> out = new TreeSet<>();
		for (var i : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
			out.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).toString());
		}
		out.remove("minecraft:air");
		return new ArrayList<>(out);
	}

	static String group(String type) {
		var g = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.tryParse(type)).getCategory();
		return g == net.minecraft.world.entity.MobCategory.MONSTER ? "Monsters" : g == net.minecraft.world.entity.MobCategory.MISC ? "Others" : "Animals";
	}

	private static void add(MinecraftClient client, Entity e, UUID id) {
		e.setUUID(id);
		e.setNoGravity(true);
		e.setSilent(true);
		client.level.addEntity(e);
	}

	private static void stand(Entity e, double x, double y, double z, float yaw) {
		e.setPos(x, y, z);
		e.xo = e.xOld = x;
		e.yo = e.yOld = y;
		e.zo = e.zOld = z;
		e.setDeltaMovement(0, 0, 0);
		e.setYRot(yaw);
		e.yRotO = yaw;
		e.setXRot(0);
		e.xRotO = 0;
		if (e instanceof net.minecraft.world.entity.LivingEntity l) {
			l.yBodyRot = l.yBodyRotO = l.yHeadRot = l.yHeadRotO = yaw;
		}
	}
	*///?}

	// ---- drawing ----

	/** Left out at this moment. */
	static boolean hides(Entity e) {
		Scene scene = Studio.project == null ? null : Studio.scene();
		Scene.Actor a = scene == null ? null : scene.actors.get(StudioWorld.uuid(e).toString());
		return a != null && (a.hidden || !a.there(Studio.sceneTime()));
	}

	/** Has to be drawn even if the game thinks it is out of the picture: it may be elsewhere, bigger or stretched. */
	public static boolean shows(Entity e) {
		return Studio.project != null && e == anchor && e != null || Studio.project != null && StudioActors.find(StudioWorld.uuid(e).toString()) != null && !hides(e);
	}

	/** An entity (or the anchor) is in the queue: what the studio adds to it goes in as well. */
	public static void after(Object renderer, Object state, org.joml.Matrix4fc at, Object queue) {
		if (Studio.project == null || !(state instanceof StudioState s) || s.velo$studio() != HERE) {
			return;
		}
		//? if <26.1 {
		var own = (net.minecraft.client.render.entity.state.EntityRenderState) state;
		//?} else {
		/*var own = (net.minecraft.client.renderer.entity.state.EntityRenderState) state;
		*///?}
		Studio.guard("scene objects", () -> draw(queue, at, own.x, own.y, own.z));
	}

	private static void draw(Object queue, org.joml.Matrix4fc at, double x, double y, double z) {
		StudioDraw.begin();
		if (!StudioCut.replaces()) { // without the world there is no build either
			StudioBuilds.draw(queue, at, x, y, z);
		}
		StudioModels.draw(queue, at, x, y, z);
		StudioType.draw(queue, at, x, y, z);
		StudioEffects.draw(queue, at, x, y, z);
		StudioDraw.flush(queue);
	}

	//? if <26.1 {
	public static void extracted(Entity e, net.minecraft.client.render.entity.state.EntityRenderState s, float partial) {
		StudioActors.Posed p = Studio.project == null || !StudioWorld.here() ? null : StudioActors.of(StudioWorld.uuid(e).toString());
		if ((Object) s instanceof StudioState keep) {
			keep.velo$studio(e == anchor ? HERE : p);
		}
		if (p == null) {
			return;
		}
		Scene.Actor a = p.actor;
		if (a.extra()) {
			double[] at = a.at(p.t);
			s.x = at[0];
			s.y = at[1];
			s.z = at[2];
			s.age = (float) (p.t * 20);
			s.displayName = null;
			p.yaw = StudioActors.prop(a, "yaw", p.t, 0);
			if (s instanceof net.minecraft.client.render.entity.state.LivingEntityRenderState l) {
				l.bodyYaw = (float) p.yaw;
				l.relativeHeadYaw = 0;
				l.pitch = 0;
				double[] w = StudioActors.walked(a, p.t);
				l.limbSwingAnimationProgress = (float) (w[0] * 4);
				l.limbSwingAmplitude = (float) Math.min(1, w[1] * 4);
			}
		} else {
			s.x += StudioActors.prop(a, "dx", p.t, 0);
			s.y += StudioActors.prop(a, "dy", p.t, 0);
			s.z += StudioActors.prop(a, "dz", p.t, 0);
			if (s instanceof net.minecraft.client.render.entity.state.LivingEntityRenderState l) {
				p.yaw = l.bodyYaw;
			}
		}
		s.shadowRadius *= (float) (p.scale * p.wide);
	}

	/** Right after the game posed a model for this state; {@code main}: it is the entity's own, not its armour or an effect. */
	public static void pose(Object model, Object state, org.joml.Matrix4fc m, boolean main) {
		if (Studio.project == null || !(model instanceof net.minecraft.client.model.Model<?> own)) {
			return;
		}
		boolean player = model instanceof net.minecraft.client.render.entity.model.PlayerEntityModel;
		try {
			StudioActors.pose(own.getRootPart(), state, m, main, player ? b -> bend((net.minecraft.client.render.entity.model.BipedEntityModel<?>) model, b) : null);
		} catch (RuntimeException e) {
			Studio.failed("pose", e);
		}
	}

	private static boolean bend(net.minecraft.client.render.entity.model.BipedEntityModel<?> model, double[] b) {
		if (bends(b)) {
			net.veloclient.velo.client.emotes.BendyLimbs.apply(model, BENDS, 1);
		}
		return true;
	}

	/** The parts of an entity's own model, before it was drawn with a pose. */
	static Object root(String uuid) {
		Entity e = StudioWorld.find(UUID.fromString(uuid));
		if (e == null) {
			return null;
		}
		var r = MinecraftClient.getInstance().getEntityRenderDispatcher().getRenderer(e);
		return r instanceof net.minecraft.client.render.entity.LivingEntityRenderer<?, ?, ?> l ? l.getModel().getRootPart() : null;
	}

	/** Every kind of mob there is. */
	static List<String> types() {
		TreeSet<String> out = new TreeSet<>();
		for (EntityType<?> t : net.minecraft.registry.Registries.ENTITY_TYPE) {
			String id = net.minecraft.registry.Registries.ENTITY_TYPE.getId(t).toString();
			if (t.getSpawnGroup() != net.minecraft.entity.SpawnGroup.MISC || more(id)) {
				out.add(id);
			}
		}
		return new ArrayList<>(out);
	}
	//?} else {
	/*public static void extracted(Entity e, net.minecraft.client.renderer.entity.state.EntityRenderState s, float partial) {
		StudioActors.Posed p = Studio.project == null || !StudioWorld.here() ? null : StudioActors.of(StudioWorld.uuid(e).toString());
		if ((Object) s instanceof StudioState keep) {
			keep.velo$studio(e == anchor ? HERE : p);
		}
		if (p == null) {
			return;
		}
		Scene.Actor a = p.actor;
		if (a.extra()) {
			double[] at = a.at(p.t);
			s.x = at[0];
			s.y = at[1];
			s.z = at[2];
			s.ageInTicks = (float) (p.t * 20);
			s.nameTag = null;
			p.yaw = StudioActors.prop(a, "yaw", p.t, 0);
			if (s instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState l) {
				l.bodyRot = (float) p.yaw;
				l.yRot = 0;
				l.xRot = 0;
				double[] w = StudioActors.walked(a, p.t);
				l.walkAnimationPos = (float) (w[0] * 4);
				l.walkAnimationSpeed = (float) Math.min(1, w[1] * 4);
			}
		} else {
			s.x += StudioActors.prop(a, "dx", p.t, 0);
			s.y += StudioActors.prop(a, "dy", p.t, 0);
			s.z += StudioActors.prop(a, "dz", p.t, 0);
			if (s instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState l) {
				p.yaw = l.bodyRot;
			}
		}
		s.shadowRadius *= (float) (p.scale * p.wide);
	}

	public static void pose(Object model, Object state, org.joml.Matrix4fc m, boolean main) {
		if (Studio.project == null || !(model instanceof net.minecraft.client.model.Model<?> own)) {
			return;
		}
		boolean player = model instanceof net.minecraft.client.model.player.PlayerModel;
		try {
			StudioActors.pose(own.root(), state, m, main, player ? b -> bend((net.minecraft.client.model.HumanoidModel<?>) model, b) : null);
		} catch (RuntimeException e) {
			Studio.failed("pose", e);
		}
	}

	private static boolean bend(net.minecraft.client.model.HumanoidModel<?> model, double[] b) {
		if (bends(b)) {
			net.veloclient.velo.client.emotes.BendyLimbs.apply(model, BENDS, 1);
		}
		return true;
	}

	static Object root(String uuid) {
		Entity e = StudioWorld.find(UUID.fromString(uuid));
		if (e == null) {
			return null;
		}
		var r = MinecraftClient.getInstance().getEntityRenderDispatcher().getRenderer(e);
		return r instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?> l ? l.getModel().root() : null;
	}

	static List<String> types() {
		TreeSet<String> out = new TreeSet<>();
		for (EntityType<?> t : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE) {
			String id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(t).toString();
			if (t.getCategory() != net.minecraft.world.entity.MobCategory.MISC || more(id)) {
				out.add(id);
			}
		}
		return new ArrayList<>(out);
	}
	*///?}

	private static boolean more(String id) {
		String s = id.substring(id.indexOf(':') + 1);
		return s.endsWith("boat") || s.endsWith("raft") || s.endsWith("minecart") || s.equals("player") || s.equals("mannequin")
				|| s.equals("villager") || s.equals("iron_golem") || s.equals("snow_golem") || s.equals("copper_golem") || s.equals("armor_stand") || s.equals("end_crystal");
	}

	private static boolean bends(double[] b) {
		boolean any = false;
		for (int k = 0; k < 4; k++) {
			int o = net.veloclient.velo.client.emotes.EmoteLibrary.FLOATS_PER_FRAME + k * 5;
			BENDS[o] = (float) Math.toRadians(k < 2 ? -b[k] : b[k]);
			BENDS[o + 1] = 0;
			any |= Math.abs(b[k]) > 0.01;
		}
		return any;
	}

	// ---- for the editor ----

	/** The scene's own actor behind an entity that isn't in the recording, or null. */
	static Scene.Actor actor(Entity e) {
		String id = StudioWorld.uuid(e).toString();
		if (EXTRAS.get(id) != e) {
			return null;
		}
		Scene s = Studio.scene();
		return s == null ? null : s.actors.get(id);
	}

	static Set<String> parts(Scene.Actor a) {
		return StudioActors.parts(a);
	}

	static boolean bends(Scene.Actor a, String part) {
		return StudioActors.bends(a, part);
	}

	static List<Joint> joints(Scene.Actor a) {
		return StudioActors.joints(a);
	}

	/** What is wrong with a build or still going on, or null. */
	static String state(Scene.Build b) {
		return StudioBuilds.message(b);
	}

	/** Schematic files in the usual folders. */
	static List<Path> schematics() {
		return net.veloclient.velo.client.redstone.SchematicIO.loadable();
	}
}
//?}

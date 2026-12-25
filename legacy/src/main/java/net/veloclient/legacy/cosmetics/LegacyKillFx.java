package net.veloclient.legacy.cosmetics;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.resource.Identifier;
import net.veloclient.legacy.Json;
import net.veloclient.legacy.VeloPaths;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.velo.client.cosmetics.aura.AuraEffects;
import net.veloclient.velo.client.cosmetics.killfx.KillFxEffects;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Store's kill effects on 1.8.9: the shared {@link KillFxEffects} geometry, played where a player you hit dies.
 * What you equipped (and its colour and volume) comes from the Locker's file, shared with the launcher. Same rule as
 * the modern client's default: only your own kills, within 5 s of your last hit.
 */
public final class LegacyKillFx extends LegacyModule {

	private static final int WINDOW_TICKS = 100;
	private static final int MAX_ACTIVE = 6;
	private static final Identifier ATLAS = new Identifier("velo-client", "textures/cosmetics/aura/atlas.png");

	private static final class Active {
		KillFxEffects.Burst burst;
		AuraEffects.Settings settings;
		double x;
		double y;
		double z;
		long lastNanos;
	}

	private static final List<Active> ACTIVE = new ArrayList<>();
	private static final Map<Integer, Integer> HIT_AT = new HashMap<>();
	private static final Map<Integer, Float> HEALTH = new HashMap<>();
	private static final AuraMesh MESH = new AuraMesh();
	private static int ticks;

	private static String equipped;
	private static AuraEffects.Settings settings = AuraEffects.Settings.DEFAULT;
	private static float volume = 1f;
	private static long readAt;

	public LegacyKillFx() {
		super("kill-effects", "Kill Effects", "Visuals", "Plays the kill effect you equipped in the Locker where your victim dies.",
				false, true, 0, 0);
	}

	/** The Locker changed the kill effect: read it again. */
	public static void refresh() {
		readAt = 0;
	}

	/** You attacked this entity (from the interaction manager). */
	public static void onAttack(Entity target) {
		if (target instanceof PlayerEntity) {
			HIT_AT.put(target.getNetworkId(), ticks);
		}
	}

	@Override
	public void tick(Minecraft mc) {
		ticks++;
		if (mc.world == null || mc.player == null) {
			HEALTH.clear();
			HIT_AT.clear();
			ACTIVE.clear();
			return;
		}
		for (PlayerEntity player : mc.world.players) {
			if (player == mc.player) {
				continue;
			}
			float health = player.getHealth();
			Float before = HEALTH.put(player.getNetworkId(), health);
			if (before != null && before > 0f && (health <= 0f || !player.isAlive())) {
				Integer hit = HIT_AT.remove(player.getNetworkId());
				if (hit != null && ticks - hit <= WINDOW_TICKS) {
					playEquipped(mc, player.x, player.y, player.z);
				}
			}
		}
		if (HEALTH.size() > 512) {
			HEALTH.clear();
		}
		HIT_AT.values().removeIf(at -> ticks - at > WINDOW_TICKS);
	}

	@Override
	protected void onToggle(boolean on) {
		if (!on) {
			ACTIVE.clear();
			HEALTH.clear();
			HIT_AT.clear();
		}
	}

	private static void read(Minecraft mc) {
		long now = System.currentTimeMillis();
		if (now - readAt < 2000) {
			return;
		}
		readAt = now;
		String uuid = mc.getSession().getUuid();
		uuid = uuid == null ? null : uuid.replace("-", "").toLowerCase(Locale.ROOT);
		JsonObject state = Json.read(VeloPaths.accountConfig(uuid, "cosmetics-killfx.json"));
		equipped = state == null ? null : Json.string(state, "effectId");
		int color = 0;
		volume = 1f;
		if (state != null) {
			try {
				if (equipped != null && state.has("colors") && state.getAsJsonObject("colors").has(equipped)) {
					color = state.getAsJsonObject("colors").get(equipped).getAsInt();
				}
				if (state.has("volume")) {
					volume = Math.max(0f, Math.min(1.5f, state.get("volume").getAsFloat()));
				}
			} catch (RuntimeException ignored) {
				// a hand-edited file: default colour and volume
			}
		}
		settings = new AuraEffects.Settings(1f, 1f, 1f, color);
	}

	/** Your equipped effect, feet at (x, y, z); nothing for none or one of the free vanilla ones. */
	private static void playEquipped(Minecraft mc, double x, double y, double z) {
		read(mc);
		if (equipped != null) {
			play(mc, equipped, x, y, z);
		}
	}

	/** Plays {@code id} at (x, y, z); also the test tour's entry. */
	public static void play(Minecraft mc, String id, double x, double y, double z) {
		KillFxEffects.Kind kind = KillFxEffects.kind(id);
		if (kind == null) {
			return;
		}
		Entity camera = mc.getCamera();
		Active a = new Active();
		a.burst = new KillFxEffects.Burst(kind, System.nanoTime());
		if (camera != null) {
			a.burst.facing(camera.x - x, camera.z - z);
		}
		a.settings = settings;
		a.x = x;
		a.y = y;
		a.z = z;
		if (ACTIVE.size() >= MAX_ACTIVE) {
			ACTIVE.remove(0);
		}
		ACTIVE.add(a);
		mc.world.playSound(x, y + 1, z, KillFxEffects.sound(kind), 1.6f * volume, 1f, false);
	}

	/** After the world's entities: every playing effect, relative to the interpolated camera entity. */
	public static void render(Entity camera, float tickDelta) {
		if (ACTIVE.isEmpty() || camera == null) {
			return;
		}
		double cx = camera.lastX + (camera.x - camera.lastX) * tickDelta;
		double cy = camera.lastY + (camera.y - camera.lastY) * tickDelta;
		double cz = camera.lastZ + (camera.z - camera.lastZ) * tickDelta;
		long now = System.nanoTime();
		Minecraft.getInstance().getTextureManager().bind(ATLAS);
		GlStateManager.disableLighting();
		GlStateManager.enableBlend();
		GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager.alphaFunc(GL11.GL_GREATER, 0.003f);
		GlStateManager.depthMask(false);
		GlStateManager.disableCull();
		for (Iterator<Active> it = ACTIVE.iterator(); it.hasNext();) {
			Active a = it.next();
			float dt = a.lastNanos == 0 ? 0.001f : Math.min(0.1f, (now - a.lastNanos) / 1e9f);
			a.lastNanos = now;
			a.burst.update(dt, a.settings);
			if (a.burst.done()) {
				it.remove();
				continue;
			}
			MESH.reset();
			double dx = cx - a.x, dz = cz - a.z;
			double length = Math.sqrt(dx * dx + dz * dz);
			if (length > 1e-3) {
				MESH.faceX = (float) (dx / length);
				MESH.faceZ = (float) (dz / length);
			}
			// The viewer from the victim's feet: which sides of a box show, and which box is in front (the voxel effects).
			MESH.camX = (float) dx;
			MESH.camY = (float) (cy - a.y);
			MESH.camZ = (float) dz;
			a.burst.viewer(dx, cy - a.y, dz);
			a.burst.draw(a.settings, MESH);
			GlStateManager.pushMatrix();
			GlStateManager.translatef((float) (a.x - cx), (float) (a.y - cy), (float) (a.z - cz));
			GL11.glBegin(GL11.GL_QUADS);
			float[] d = MESH.data;
			for (int i = 0; i < MESH.size; i += 6) {
				int c = Float.floatToRawIntBits(d[i + 5]);
				GL11.glColor4f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f);
				GL11.glTexCoord2f(d[i + 3], d[i + 4]);
				GL11.glVertex3f(d[i], d[i + 1], d[i + 2]);
			}
			GL11.glEnd();
			GlStateManager.popMatrix();
		}
		GL11.glColor4f(1f, 1f, 1f, 1f);
		GlStateManager.color4f(1f, 1f, 1f, 1f);
		GlStateManager.enableCull();
		GlStateManager.depthMask(true);
		GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
		GlStateManager.disableBlend();
	}
}

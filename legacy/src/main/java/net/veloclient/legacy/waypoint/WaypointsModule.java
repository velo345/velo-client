package net.veloclient.legacy.waypoint;

import net.minecraft.client.Minecraft;
import net.veloclient.legacy.feature.LegacyModule;
import net.veloclient.legacy.feature.Setting;

import java.util.function.BiConsumer;

/** Waypoints: saved places per world, shown in the world, on the maps and in a list. */
public final class WaypointsModule extends LegacyModule {

	private final Setting.Key menuKey = add(new Setting.Key("Open Waypoints", org.lwjgl.input.Keyboard.KEY_P));
	private final Setting.Key newKey = add(new Setting.Key("New Waypoint Here", org.lwjgl.input.Keyboard.KEY_N));
	private final Setting.Toggle deaths = add(new Setting.Toggle("Death Waypoints", true));
	final Setting.Toggle beams = add(new Setting.Toggle("Show Beams", true));
	final Setting.Slider beamOpacity = add(new Setting.Slider("Beam Opacity", 10, 100, 5, 55, "%"));
	final Setting.Slider markerScale = add(new Setting.Slider("Marker Size", 60, 200, 10, 100, "%"));
	final Setting.Toggle showDistance = add(new Setting.Toggle("Show Distance", true));
	final Setting.Toggle arrows = add(new Setting.Toggle("Arrows For Off-Screen", true));
	final Setting.Slider maxDistance = add(new Setting.Slider("Max Distance (0 = any)", 0, 20000, 100, 0, "m"));
	private final Setting.Toggle onMinimap = add(new Setting.Toggle("Show On Minimap", true));

	private static WaypointsModule instance;
	private boolean menuDown;
	private boolean newDown;
	private boolean dead;

	public WaypointsModule() {
		super("waypoints", "Waypoints", "Utility", "Save places per world: beacons, labels, death points and a list.", false, true, 0f, 0f);
		instance = this;
		beamOpacity.visible = () -> beams.value;
	}

	static WaypointsModule get() {
		return instance;
	}

	public static boolean showOnMinimap() {
		return instance != null && instance.enabled() && instance.onMinimap.value;
	}

	@Override
	public void tick(Minecraft mc) {
		if (mc.player == null || mc.world == null) {
			dead = false;
			return;
		}
		boolean isDead = mc.player.getHealth() <= 0f;
		if (isDead && !dead && deaths.value) {
			Waypoints.recordDeath();
			WaypointView.toast("Death waypoint saved");
		}
		dead = isDead;
		boolean menu = menuKey.down();
		boolean create = newKey.down();
		if (mc.screen == null) {
			if (menu && !menuDown) {
				mc.openScreen(new WaypointsScreen(null));
			} else if (create && !newDown) {
				mc.openScreen(new WaypointEditScreen(null, Waypoints.draftHere(), true));
			}
		}
		menuDown = menu;
		newDown = create;
	}

	@Override
	public void actions(BiConsumer<String, Runnable> out) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.world != null) {
			out.accept("Open waypoints", () -> mc.openScreen(new WaypointsScreen(null)));
		}
	}
}

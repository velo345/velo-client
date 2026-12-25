package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.entity.Entity;
import net.veloclient.velo.devbuild.rewind.studio.Cut;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Cuts players (or anybody) out of the recording under the playhead: another background, things behind them, an outline.
 * With the world gone they are simply everything that was drawn; with the world kept, what is nearer than the world was.
 */
public final class StudioCut {

	private static final Cut PLAIN = new Cut();
	/** Transparent thumbnails are drawn on black and on white: the second time. */
	static boolean again;
	/** The layers that were already drawn behind them in this frame. */
	private static final List<Item> BEHIND = new ArrayList<>();
	private static final String[] COLORS = {"tint_color", "color", "color2", "line_color", "line_color2", "ring_color", "glow_color", "shadow_color", "rim_color"};
	private static final int[] COLORS_AT = {16, 18, 19, 22, 23, 27, 30, 35, 40};

	private StudioCut() {
	}

	/** The cut-out of the recording the world shows now, if it is on. */
	private static Cut now() {
		Item i = Studio.project == null ? null : Studio.live();
		return i == null || i.cut == null || !i.cut.on ? null : i.cut;
	}

	static boolean replaces() {
		Cut c = now();
		return c != null && c.replaces() && StudioWorld.here();
	}

	static boolean hides(Entity e) {
		return replaces() && !keeps(now(), e) && !StudioScene.anchor(e);
	}

	private static boolean keeps(Cut c, Entity e) {
		if (c.stay == Cut.CHOSEN) {
			return c.who.contains(StudioWorld.uuid(e).toString());
		}
		if (c.stay == Cut.PLAYERS) {
			String type = StudioWorld.type(e);
			return type.equals("minecraft:player") || type.equals("minecraft:mannequin");
		}
		return true;
	}

	private static List<Item> behind(double t) {
		List<Item> l = new ArrayList<>();
		for (Item i : Studio.project.overlays(t)) {
			if (i.kind.visual() && i.prop("behind", t - i.start) > 0.5) {
				l.add(i);
			}
		}
		return l;
	}

	/** Whether this recording's picture at {@code t} needs to know how far away everything is. */
	static boolean needs(Item live, double t) {
		return live.cut != null && live.cut.on || !behind(t).isEmpty();
	}

	/** Whether the world without anybody in it is needed, too. */
	public static boolean wantsBefore() {
		if (Studio.project == null || !StudioWorld.here()) {
			return false;
		}
		Item live = Studio.live();
		if (live == null || !needs(live, Studio.now())) {
			return false;
		}
		Cut c = live.cut == null ? PLAIN : live.cut;
		return !c.replaces() && c.stay != Cut.SKY;
	}

	/** From StudioCutMixin: the terrain is drawn, nobody is yet. */
	public static void beforeEntities() {
		if (wantsBefore()) {
			StudioPass.keepBefore();
		}
	}

	static boolean drawn(Item i) {
		return BEHIND.contains(i);
	}

	/** Whether the picture at {@code t} has see-through parts. */
	static boolean clear() {
		Cut c = now();
		return c != null && c.back == Cut.CLEAR;
	}

	/** Over the world's finished frame. */
	static void apply(Item live, double t) {
		BEHIND.clear();
		if (!needs(live, t) || StudioPass.geo == null) {
			return;
		}
		Cut c = live.cut == null ? PLAIN : live.cut;
		// layers can be behind somebody without any cut-out
		Cut look = c.on ? c : PLAIN;
		boolean world = !c.replaces() && c.stay != Cut.SKY;
		if (world && !StudioPass.beforeKept) {
			return;
		}
		double at = t - live.start;
		double px = Studio.framePixels() / 1080;
		double[] v = new double[72];
		for (int i = 0; i < COLORS.length; i++) {
			v[COLORS_AT[i]] = (int) look.get(COLORS[i], at) & 0xFFFFFF;
		}
		double line = look.get("line", at) * px;
		double ring = look.get("ring", at) * px;
		double soft = look.get("line_soft", at) * px;
		double grow = look.get("edge", at) * px;
		double feather = look.get("feather", at) * px;
		double glow = look.get("glow", at);
		double glowSize = look.get("glow_size", at) * px;
		double shadow = look.get("shadow", at);
		double shadowBlur = look.get("shadow_blur", at) * px;
		double rim = look.get("rim", at);
		double rimSize = look.get("rim_size", at) * px;
		double blur = look.get("blur", at) * px;
		double end = line + ring + Math.max(0, grow);
		double reach = Math.max(end + soft * 2, Math.max(feather * 2 + Math.abs(grow), Math.max(glow > 0.001 ? end + glowSize : 0,
				Math.max(shadow > 0.001 ? end + shadowBlur * 2 : 0, rim > 0.001 ? rimSize * 2 : 0)))) + 6;
		v[1] = world ? 1 : 0;
		v[8] = Math.ceil(reach);
		v[9] = grow;
		v[10] = feather;
		v[11] = blur;
		v[13] = look.get("bright", at);
		v[14] = look.get("sat", at);
		v[15] = look.get("tint", at);
		v[20] = look.get("angle", at);
		v[21] = line;
		v[24] = look.get("line_angle", at);
		v[25] = soft;
		v[26] = ring;
		v[28] = glow;
		v[29] = Math.max(1, glowSize);
		v[31] = shadow;
		v[32] = look.get("shadow_x", at) * px;
		v[33] = look.get("shadow_y", at) * px;
		v[34] = shadowBlur;
		v[36] = look.get("own_bright", at);
		v[37] = look.get("own_contrast", at);
		v[38] = look.get("own_sat", at);
		v[39] = rim;
		v[41] = Math.max(1, rimSize);
		if (again) {
			StudioPass.putFrame();
		} else {
			StudioPass.keepFrame();
			double[] boxes = world && c.stay != Cut.EVERYONE ? boxes(c) : new double[0];
			if (world && c.stay != Cut.EVERYONE && boxes.length == 0) {
				// nobody there: the layers behind them are drawn with all others
				return;
			}
			v[2] = boxes.length / 5;
			StudioPass.cut(0, v, boxes);
			StudioPass.cut(1, v, null);
			StudioPass.cut(2, v, null);
			StudioPass.keepEdges();
		}
		boolean plain = look.back == Cut.WORLD;
		switch (look.back) {
			case Cut.COLOR -> v[17] = 1;
			case Cut.GREEN -> {
				v[17] = 1;
				v[18] = v[19] = 0x00B140;
			}
			case Cut.BLUE -> {
				v[17] = 1;
				v[18] = v[19] = 0x0047BB;
			}
			case Cut.CLEAR -> {
				if (StudioExport.active()) {
					Studio.flat(again);
				} else {
					v[17] = 2;
				}
			}
			case Cut.MEDIA -> {
				Studio.flat(false);
				if (media(live, t) != null) {
					double long1 = c.media.sourceLength;
					Studio.item(c.media, long1 > 0.1 ? live.start + at % long1 : t);
				}
			}
			default -> {
				StudioPass.putFrame();
				v[12] = 1;
			}
		}
		if (look.back == Cut.GREEN || look.back == Cut.BLUE || look.back == Cut.CLEAR) {
			// keyed out later: as it is
			v[11] = v[15] = 0;
			v[13] = v[14] = 1;
			plain = look.back == Cut.CLEAR && v[17] == 0;
		}
		if (!plain || blur > 0.3 || v[13] != 1 || v[14] != 1 || v[15] > 0) {
			StudioPass.cut(3, v, null);
		}
		for (Item i : behind(t)) {
			BEHIND.add(i);
			Studio.item(i, t);
		}
		StudioPass.cut(4, v, null);
	}

	/** The picture or video behind them as an item of its own, null if there is none. */
	static Item media(Item live, double t) {
		if (live == null || live.cut == null || !live.cut.on || live.cut.back != Cut.MEDIA || live.cut.media == null) {
			return null;
		}
		Item m = live.cut.media;
		m.id = live.id + StudioProject.BACK;
		m.start = live.start;
		m.length = live.length;
		return m;
	}

	// The nearest eight of them, seen from the camera: middle of the feet, reach, height.
	private static double[] boxes(Cut c) {
		double[] cam = StudioWorld.camera();
		double[] g = StudioPass.geo;
		float partial = Studio.partial();
		List<double[]> l = new ArrayList<>();
		for (Entity e : StudioWorld.entities()) {
			if (!keeps(c, e) || StudioCamera.hides(e) || StudioScene.hides(e)) {
				continue;
			}
			double[] p = StudioWorld.pos(e, partial);
			double x = p[0] - cam[0];
			double y = p[1] - cam[1];
			double z = p[2] - cam[2];
			if (x * g[7] + y * g[8] + z * g[9] > -3) {
				l.add(new double[] {x, y, z, Math.max(0.6, StudioWorld.width(e)) / 2 + 0.9, StudioWorld.height(e) + 0.7});
			}
		}
		l.sort(Comparator.comparingDouble(b -> b[0] * b[0] + b[1] * b[1] + b[2] * b[2]));
		double[] out = new double[Math.min(8, l.size()) * 5];
		for (int i = 0; i < out.length; i++) {
			out[i] = l.get(i / 5)[i % 5];
		}
		return out;
	}
}
//?}

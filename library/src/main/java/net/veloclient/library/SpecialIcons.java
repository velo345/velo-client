package net.veloclient.library;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Icons for the items the game draws with a block-entity renderer instead of a model (1.21.4+ "minecraft:special"
 * item models): chests, heads and skulls, banners, the shield, the decorated pot and the copper golem statue. Their
 * pictures come from the entity textures, put together as the small 3D boxes the inventory shows (same isometric view
 * and face shading as the block cubes), or flat where the game shows them flat (banner, shield).
 */
final class SpecialIcons {

	private SpecialIcons() {
	}

	/** A face of a box: a texture region (x, y, w, h in texels), optionally upside down (newer chest textures). */
	record Face(BufferedImage tex, int x, int y, int w, int h, boolean flipV) {
		BufferedImage image() {
			if (tex == null || x < 0 || y < 0 || x + w > tex.getWidth() || y + h > tex.getHeight()) {
				return null;
			}
			BufferedImage sub = tex.getSubimage(x, y, w, h);
			if (!flipV) {
				return sub;
			}
			BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			for (int yy = 0; yy < h; yy++) {
				for (int xx = 0; xx < w; xx++) {
					out.setRGB(xx, h - 1 - yy, sub.getRGB(xx, yy));
				}
			}
			return out;
		}
	}

	/** A box in model units: corner (x, y, z), size (w, h, d); top, the south face (left in the icon) and the east face (right). */
	record Box(double x, double y, double z, double w, double h, double d, Face top, Face south, Face east) {
	}

	static BufferedImage render(Assets assets, String id, int size) {
		List<Box> boxes = boxes(assets, id);
		if (boxes != null) {
			return iso(boxes, size);
		}
		if (id.endsWith("_banner")) {
			return banner(assets, id.substring(0, id.length() - "_banner".length()), size);
		}
		if (id.equals("shield")) {
			BufferedImage tex = assets.texture("entity/shield/shield_base_nopattern");
			return tex == null ? null : flat(new Face(tex, 1, 1, 12, 22, false).image(), size, 0.86);
		}
		return null;
	}

	private static List<Box> boxes(Assets assets, String id) {
		String plain = id.replace("waxed_", "");
		String chest = switch (plain) {
			case "chest" -> "normal";
			case "trapped_chest" -> "trapped";
			case "ender_chest" -> "ender";
			case "copper_chest" -> "copper";
			case "exposed_copper_chest" -> "copper_exposed";
			case "weathered_copper_chest" -> "copper_weathered";
			case "oxidized_copper_chest" -> "copper_oxidized";
			default -> null;
		};
		if (chest != null) {
			BufferedImage t = assets.texture("entity/chest/" + chest);
			if (t == null) {
				return null;
			}
			// entity/chest layout since 1.15 (faces stored upside down): lid 14x5x14 at (0,0), body 14x10x14 at (0,19),
			// latch 2x4x1 at (0,0)
			List<Box> out = new ArrayList<>();
			out.add(new Box(1, 0, 1, 14, 10, 14, new Face(t, 28, 19, 14, 14, true), new Face(t, 42, 33, 14, 10, true), new Face(t, 28, 33, 14, 10, true)));
			out.add(new Box(1, 9, 1, 14, 5, 14, new Face(t, 28, 0, 14, 14, true), new Face(t, 42, 14, 14, 5, true), new Face(t, 28, 14, 14, 5, true)));
			out.add(new Box(7, 7, 15, 2, 4, 1, new Face(t, 1, 0, 2, 1, true), new Face(t, 4, 1, 2, 4, true), new Face(t, 3, 1, 1, 4, true)));
			return out;
		}
		String head = switch (id) {
			case "skeleton_skull" -> "entity/skeleton/skeleton";
			case "wither_skeleton_skull" -> "entity/skeleton/wither_skeleton";
			case "zombie_head" -> "entity/zombie/zombie";
			case "creeper_head" -> "entity/creeper/creeper";
			case "player_head" -> "entity/player/wide/steve";
			case "piglin_head" -> "entity/piglin/piglin";
			default -> null;
		};
		if (head != null) {
			BufferedImage t = assets.texture(head);
			if (t == null) {
				return null;
			}
			int w = id.equals("piglin_head") ? 10 : 8;
			List<Box> out = new ArrayList<>();
			out.add(headBox(t, 0, 0, w, 0));
			if (t.getHeight() >= 64 || id.equals("zombie_head")) {
				out.add(headBox(t, 32, 0, w, 0.5)); // hat layer
			}
			return out;
		}
		if (id.equals("dragon_head")) {
			BufferedImage t = assets.texture("entity/enderdragon/dragon");
			if (t == null) {
				return null;
			}
			// the dragon's skull (16x16x16 at 112,30) and its snout (12x5x16 at 176,44)
			List<Box> out = new ArrayList<>();
			out.add(new Box(0, 0, 0, 16, 16, 16, new Face(t, 128, 30, 16, 16, false), new Face(t, 128, 46, 16, 16, false), new Face(t, 144, 46, 16, 16, false)));
			out.add(new Box(2, 2, 16, 12, 5, 12, new Face(t, 192, 44, 12, 16, false), new Face(t, 192, 60, 12, 5, false), new Face(t, 204, 60, 16, 5, false)));
			return out;
		}
		if (id.equals("decorated_pot")) {
			BufferedImage base = assets.texture("entity/decorated_pot/decorated_pot_base");
			BufferedImage side = assets.texture("entity/decorated_pot/decorated_pot_side");
			if (base == null || side == null) {
				return null;
			}
			Face sideFace = new Face(side, 1, 0, 14, 16, false);
			List<Box> out = new ArrayList<>();
			out.add(new Box(1, 0, 1, 14, 16, 14, new Face(base, 0, 13, 14, 14, false), sideFace, sideFace));
			out.add(new Box(4, 16, 4, 8, 3, 8, new Face(base, 8, 0, 8, 8, false), new Face(base, 8, 8, 8, 3, false), new Face(base, 16, 8, 8, 3, false)));
			return out;
		}
		if (plain.endsWith("copper_golem_statue")) {
			String age = plain.startsWith("exposed") ? "_exposed" : plain.startsWith("weathered") ? "_weathered" : plain.startsWith("oxidized") ? "_oxidized" : "";
			BufferedImage t = assets.texture("entity/copper_golem/copper_golem" + age);
			if (t == null) {
				return null;
			}
			// body 8x6x6 at (0,15), head 8x5x10 at (0,0), legs 4x5x? below the body (front at 4,31 / 20,31)
			List<Box> out = new ArrayList<>();
			out.add(new Box(4, 0, 6, 4, 5, 4, new Face(t, 4, 27, 4, 4, false), new Face(t, 4, 31, 4, 5, false), new Face(t, 8, 31, 4, 5, false)));
			out.add(new Box(8, 0, 6, 4, 5, 4, new Face(t, 20, 27, 4, 4, false), new Face(t, 20, 31, 4, 5, false), new Face(t, 24, 31, 4, 5, false)));
			out.add(new Box(4, 5, 5, 8, 6, 6, new Face(t, 6, 15, 8, 6, false), new Face(t, 6, 21, 8, 6, false), new Face(t, 14, 21, 6, 6, false)));
			out.add(new Box(4, 11, 3, 8, 5, 10, new Face(t, 10, 0, 8, 10, false), new Face(t, 10, 10, 8, 5, false), new Face(t, 18, 10, 10, 5, false)));
			return out;
		}
		return null;
	}

	/** A w x 8 x 8 head (the face 8 high) from its texture at (u, v); {@code grow} makes the hat layer a little larger. */
	private static Box headBox(BufferedImage t, int u, int v, int w, double grow) {
		int d = 8;
		return new Box(4 - (w - 8) / 2.0 - grow, -grow, 4 - grow, w + 2 * grow, 8 + 2 * grow, d + 2 * grow,
				new Face(t, u + d, v, w, d, false), new Face(t, u + d, v + d, w, 8, false), new Face(t, u + d + w, v + d, d, 8, false));
	}

	/** Boxes in the inventory's isometric view, fitted into the icon. */
	static BufferedImage iso(List<Box> boxes, int size) {
		double c = Math.cos(Math.toRadians(30));
		// screen = x * (c, .5) + z * (-c, .5) + y * (0, -1)
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (Box b : boxes) {
			for (int i = 0; i < 8; i++) {
				double x = b.x() + ((i & 1) == 0 ? 0 : b.w()), y = b.y() + ((i & 2) == 0 ? 0 : b.h()), z = b.z() + ((i & 4) == 0 ? 0 : b.d());
				double sx = (x - z) * c, sy = (x + z) * 0.5 - y;
				minX = Math.min(minX, sx);
				maxX = Math.max(maxX, sx);
				minY = Math.min(minY, sy);
				maxY = Math.max(maxY, sy);
			}
		}
		double k = size * 0.94 / Math.max(maxX - minX, maxY - minY);
		double ox = size / 2.0 - (minX + maxX) / 2 * k, oy = size / 2.0 - (minY + maxY) / 2 * k;
		BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		// back to front: farther boxes (smaller x + z) and lower ones first
		List<Box> order = new ArrayList<>(boxes);
		order.sort((a, b) -> Double.compare(a.x() + a.w() / 2 + a.z() + a.d() / 2 + a.y() * 0.01, b.x() + b.w() / 2 + b.z() + b.d() / 2 + b.y() * 0.01));
		for (Box b : order) {
			double x0 = b.x(), y1 = b.y() + b.h(), z0 = b.z(), x1 = b.x() + b.w(), z1 = b.z() + b.d(), y0 = b.y();
			double[][] top = {p(x0, y1, z0, c, k, ox, oy), p(x1, y1, z0, c, k, ox, oy), null, p(x0, y1, z1, c, k, ox, oy)};
			double[][] south = {p(x0, y1, z1, c, k, ox, oy), p(x1, y1, z1, c, k, ox, oy), null, p(x0, y0, z1, c, k, ox, oy)};
			double[][] east = {p(x1, y1, z1, c, k, ox, oy), p(x1, y1, z0, c, k, ox, oy), null, p(x1, y0, z1, c, k, ox, oy)};
			face(g, b.south(), south, 0.8);
			face(g, b.east(), east, 0.62);
			face(g, b.top(), top, 1.0);
		}
		g.dispose();
		return out;
	}

	private static double[] p(double x, double y, double z, double c, double k, double ox, double oy) {
		return new double[] {ox + (x - z) * c * k, oy + ((x + z) * 0.5 - y) * k};
	}

	private static void face(Graphics2D g, Face f, double[][] p, double shade) {
		BufferedImage img = f == null ? null : f.image();
		if (img == null) {
			return;
		}
		int w = img.getWidth(), h = img.getHeight();
		BufferedImage shaded = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int col = img.getRGB(x, y);
				shaded.setRGB(x, y, (col & 0xff000000) | (int) (((col >> 16) & 255) * shade) << 16 | (int) (((col >> 8) & 255) * shade) << 8 | (int) ((col & 255) * shade));
			}
		}
		g.drawImage(shaded, new AffineTransform((p[1][0] - p[0][0]) / w, (p[1][1] - p[0][1]) / w, (p[3][0] - p[0][0]) / h, (p[3][1] - p[0][1]) / h, p[0][0], p[0][1]), null);
	}

	/** A picture standing upright in the middle of the icon, {@code fill} of its height. */
	static BufferedImage flat(BufferedImage img, int size, double fill) {
		if (img == null) {
			return null;
		}
		BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		double k = size * fill / Math.max(img.getWidth(), img.getHeight());
		int w = (int) Math.round(img.getWidth() * k), h = (int) Math.round(img.getHeight() * k);
		g.drawImage(img, (size - w) / 2, (size - h) / 2, w, h, null);
		g.dispose();
		return out;
	}

	/** The banner's cloth in its colour (no patterns) hanging from its bar. */
	private static BufferedImage banner(Assets assets, String dye, int size) {
		int base = -1;
		for (int i = 0; i < McBanner.DYES.length; i++) {
			if (McBanner.DYES[i].equals(dye)) {
				base = i;
			}
		}
		if (base < 0) {
			return null;
		}
		BufferedImage cloth = McBanner.render(assets, base, List.of(), 1);
		if (cloth == null) {
			return null;
		}
		int bar = Math.max(2, cloth.getHeight() / 20);
		BufferedImage whole = new BufferedImage(cloth.getWidth() + 2, cloth.getHeight() + bar, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = whole.createGraphics();
		g.setColor(new java.awt.Color(0x6b4f2e));
		g.fillRect(0, 0, whole.getWidth(), bar);
		g.drawImage(cloth, 1, bar, null);
		g.dispose();
		return flat(whole, size, 0.94);
	}
}

package net.veloclient.legacy.waypoint;

import net.minecraft.client.gui.screen.Screen;
import net.veloclient.legacy.ui.Gfx;

/** Add or edit one waypoint. */
public final class WaypointEditScreen extends PanelScreen {

	private final Waypoint waypoint;
	private final boolean fresh;
	private final Field name;
	private final Field x;
	private final Field y;
	private final Field z;
	private int color;
	private String dimension;

	public WaypointEditScreen(Screen parent, Waypoint waypoint, boolean fresh) {
		super(parent);
		this.waypoint = waypoint;
		this.fresh = fresh;
		name = new Field(waypoint.name, 40, false);
		x = new Field(Integer.toString(waypoint.blockX()), 9, true);
		y = new Field(Integer.toString(waypoint.blockY()), 6, true);
		z = new Field(Integer.toString(waypoint.blockZ()), 9, true);
		color = waypoint.color;
		dimension = waypoint.dimension;
		focused = name;
	}

	@Override
	protected void draw() {
		float w = 340f, h = 262f;
		float left = (canvasWidth() - w) / 2f, top = (canvasHeight() - h) / 2f;
		Gfx.rect(0, 0, canvasWidth(), canvasHeight(), 0x50000000);
		Gfx.round(left, top, w, h, 16f, GLASS);
		float px = left + 16f, inner = w - 32f;
		text(title(), fresh ? "New waypoint" : "Edit waypoint", px, top + 22f, WHITE);

		text(mono(), "NAME", px, top + 46f, TEXT_3);
		field(name, px, top + 54f, inner, 24f);
		float third = (inner - 16f) / 3f;
		text(mono(), "X", px, top + 92f, TEXT_3);
		text(mono(), "Y", px + third + 8f, top + 92f, TEXT_3);
		text(mono(), "Z", px + (third + 8f) * 2, top + 92f, TEXT_3);
		field(x, px, top + 100f, third, 24f);
		field(y, px + third + 8f, top + 100f, third, 24f);
		field(z, px + (third + 8f) * 2, top + 100f, third, 24f);

		text(mono(), "COLOUR", px, top + 138f, TEXT_3);
		float step = inner / Waypoints.PALETTE.length;
		for (int i = 0; i < Waypoints.PALETTE.length; i++) {
			int c = Waypoints.PALETTE[i];
			float sx = px + i * step + step / 2f, sy = top + 156f;
			if (c == color) {
				Gfx.round(sx - 11f, sy - 11f, 22f, 22f, 11f, WHITE);
				Gfx.round(sx - 9.5f, sy - 9.5f, 19f, 19f, 9.5f, 0xFF141418);
			}
			Gfx.round(sx - 8f, sy - 8f, 16f, 16f, 8f, c);
			hit(px + i * step, sy - 11f, step, 22f, () -> color = c);
		}

		text(mono(), "DIMENSION", px, top + 184f, TEXT_3);
		button(Waypoints.dimensionName(dimension), px, top + 192f, 120f, 22f, false, () -> dimension = switch (dimension) {
			case "minecraft:overworld" -> "minecraft:the_nether";
			case "minecraft:the_nether" -> "minecraft:the_end";
			default -> "minecraft:overworld";
		});

		float by = top + h - 36f;
		float bx = left + w - 16f;
		bx -= 74f;
		button("Save", bx, by, 74f, 24f, true, this::enter);
		bx -= 80f;
		button("Cancel", bx, by, 74f, 24f, false, this::close);
		if (!fresh) {
			button("Delete", px, by, 74f, 24f, false, () -> {
				Waypoints.remove(waypoint);
				close();
			});
		}
	}

	private static double parse(Field field, double fallback, double half) {
		try {
			int typed = Integer.parseInt(field.text);
			// an untouched number keeps its exact value
			return typed == (int) Math.floor(fallback) ? fallback : typed + half;
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	@Override
	protected void enter() {
		waypoint.name = name.text.isBlank() ? "Waypoint" : name.text.strip();
		waypoint.x = parse(x, waypoint.x, 0.5);
		waypoint.y = parse(y, waypoint.y, 0);
		waypoint.z = parse(z, waypoint.z, 0.5);
		waypoint.color = color;
		waypoint.dimension = dimension;
		Waypoints.put(waypoint);
		close();
	}
}

package net.veloclient.velo.devbuild.rewind.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Color section: every value of the picture's look, the presets, and the order the shader reads them in. */
public final class Look {

	public static final List<Param> PARAMS = params();

	private Look() {
	}

	private static List<Param> params() {
		List<Param> l = new ArrayList<>();
		// the order is the shader's order (velo_studio_look.fsh)
		l.add(Param.pct("amount", "Strength of the look", "Basic", 1));
		l.add(Param.num("exposure", "Exposure", "Basic", -4, 4, 0.01, 0, ""));
		l.add(Param.both("contrast", "Contrast", "Basic"));
		l.add(Param.both("saturation", "Saturation", "Basic"));
		l.add(Param.both("vibrance", "Vibrance", "Basic"));
		l.add(Param.both("temp", "Warmth", "Basic"));
		l.add(Param.both("tint", "Tint", "Basic"));
		l.add(Param.angle("hue", "Hue", "Basic", 0));
		l.add(Param.both("shadows", "Shadows", "Tones"));
		l.add(Param.both("highlights", "Highlights", "Tones"));
		l.add(Param.both("blacks", "Black point", "Tones"));
		l.add(Param.both("whites", "White point", "Tones"));
		l.add(Param.num("gamma", "Gamma", "Tones", 0.2, 3, 0.01, 1, ""));
		l.add(Param.pct("fade", "Faded film", "Tones", 0));
		l.add(Param.color("shadow_color", "Shadow color", "Color wheels", 0x000000));
		l.add(Param.pct("shadow_amount", "Shadow amount", "Color wheels", 0));
		l.add(Param.color("mid_color", "Midtone color", "Color wheels", 0x808080));
		l.add(Param.pct("mid_amount", "Midtone amount", "Color wheels", 0));
		l.add(Param.color("high_color", "Highlight color", "Color wheels", 0xFFFFFF));
		l.add(Param.pct("high_amount", "Highlight amount", "Color wheels", 0));
		l.add(Param.pct("shading", "Deep shading", "Shading", 0));
		l.add(Param.num("shading_size", "Shading size", "Shading", 1, 60, 1, 18, " px"));
		l.add(Param.both("clarity", "Clarity", "Shading"));
		l.add(Param.pct("sharpen", "Sharpen", "Shading", 0));
		l.add(Param.pct("bloom", "Bloom", "Light", 0));
		l.add(Param.pct("bloom_from", "Bloom from brightness", "Light", 0.7));
		l.add(Param.num("bloom_size", "Bloom size", "Light", 2, 120, 1, 36, " px"));
		l.add(Param.pct("rays", "Light rays", "Light", 0));
		l.add(Param.pct("rays_x", "Rays from X", "Light", 0.5));
		l.add(Param.pct("rays_y", "Rays from Y", "Light", 0.15));
		l.add(Param.pct("vignette", "Vignette", "Lens", 0));
		l.add(Param.pct("vignette_size", "Vignette size", "Lens", 0.6));
		l.add(Param.color("vignette_color", "Vignette color", "Lens", 0));
		l.add(Param.pct("split", "Chromatic split", "Lens", 0));
		l.add(Param.both("bulge", "Fisheye", "Lens"));
		l.add(Param.pct("blur", "Blur", "Lens", 0));
		l.add(Param.pct("focus", "Blurred edges", "Lens", 0));
		l.add(Param.pct("bars", "Cinema bars", "Lens", 0));
		l.add(Param.pct("grain", "Film grain", "Filters", 0));
		l.add(Param.pct("dust", "Dust and scratches", "Filters", 0));
		l.add(Param.pct("scan", "Scanlines", "Filters", 0));
		l.add(Param.pct("vhs", "VHS", "Filters", 0));
		l.add(Param.pct("glitch", "Glitch", "Filters", 0));
		l.add(Param.num("pixel", "Pixelate", "Filters", 1, 80, 1, 1, " px"));
		l.add(Param.num("poster", "Color steps", "Filters", 0, 24, 1, 0, ""));
		l.add(Param.pct("dots", "Comic dots", "Filters", 0));
		l.add(Param.pct("outline", "Drawn outlines", "Filters", 0));
		l.add(Param.color("outline_color", "Outline color", "Filters", 0x101014));
		l.add(Param.pct("invert", "Invert", "Filters", 0));
		l.add(Param.pct("duotone", "Two-color", "Filters", 0));
		l.add(Param.color("duo_dark", "Two-color dark", "Filters", 0x1B0B52));
		l.add(Param.color("duo_light", "Two-color light", "Filters", 0xFFB86B));
		l.add(Param.toggle("mirror", "Mirror image", "Filters", false));
		l.add(Param.num("zoom", "Zoom", "Frame", 0.2, 6, 0.01, 1, "x"));
		l.add(Param.num("move_x", "Move X", "Frame", -1, 1, 0.01, 0, ""));
		l.add(Param.num("move_y", "Move Y", "Frame", -1, 1, 0.01, 0, ""));
		l.add(Param.angle("rotate", "Rotate", "Frame", 0));
		l.add(Param.pct("shake", "Camera shake", "Frame", 0));
		return List.copyOf(l);
	}

	/** Applying a preset replaces the look but leaves the framing (zoom, move, rotate) alone. */
	public static void apply(Anim target, Map<String, Double> preset) {
		for (Param p : PARAMS) {
			if (!p.group().equals("Frame")) {
				target.clear(p.id());
			}
		}
		target.base.putAll(preset);
	}

	public static boolean active(Anim a, double t) {
		for (String id : a.base.keySet()) {
			if (a.base.get(id) != def(id)) {
				return true;
			}
		}
		return !a.keys.isEmpty();
	}

	private static double def(String id) {
		for (Param p : PARAMS) {
			if (p.id().equals(id)) {
				return p.def();
			}
		}
		return 0;
	}

	private static final Map<String, Map<String, Double>> PRESETS = new LinkedHashMap<>();
	private static final Map<String, List<String>> GROUPS = new LinkedHashMap<>();

	public static Map<String, Map<String, Double>> presets() {
		if (PRESETS.isEmpty()) {
			create();
		}
		return PRESETS;
	}

	public static Map<String, List<String>> groups() {
		presets();
		return GROUPS;
	}

	private static void p(String group, String name, Object... kv) {
		Map<String, Double> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], ((Number) kv[i + 1]).doubleValue());
		}
		PRESETS.put(name, m);
		GROUPS.computeIfAbsent(group, x -> new ArrayList<>()).add(name);
	}

	private static void create() {
		p("Clean", "None");
		p("Clean", "Crisp", "contrast", .12, "vibrance", .25, "sharpen", .35, "clarity", .2);
		p("Clean", "Vivid", "contrast", .15, "saturation", .3, "vibrance", .3, "shading", .2, "bloom", .12);
		p("Clean", "Deep shade", "shading", .75, "shading_size", 24, "clarity", .35, "contrast", .12, "vibrance", .2);
		p("Clean", "Short-form pop", "exposure", .15, "contrast", .22, "saturation", .25, "vibrance", .4, "shading", .5, "bloom", .22, "sharpen", .3);
		p("Clean", "Soft morning", "exposure", .2, "contrast", -.12, "temp", .18, "bloom", .3, "bloom_from", .55, "fade", .12);

		p("Cinema", "Teal and orange", "contrast", .18, "shadow_color", 0x0B5563, "shadow_amount", .45, "high_color", 0xFFB067, "high_amount", .35, "vignette", .25, "bars", .24);
		p("Cinema", "Blockbuster", "contrast", .28, "saturation", -.1, "shading", .45, "shadow_color", 0x102A3C, "shadow_amount", .5, "bloom", .18, "vignette", .35, "bars", .24, "grain", .08);
		p("Cinema", "Golden hour", "temp", .45, "exposure", .12, "bloom", .35, "bloom_from", .55, "rays", .35, "high_color", 0xFFC46B, "high_amount", .3);
		p("Cinema", "Moonlight", "exposure", -.7, "temp", -.45, "saturation", -.25, "contrast", .15, "bloom", .25, "vignette", .45);
		p("Cinema", "Horror", "exposure", -.8, "saturation", -.55, "contrast", .35, "shading", .7, "vignette", .75, "grain", .25, "shadow_color", 0x0C2410, "shadow_amount", .35, "shake", .06);
		p("Cinema", "War film", "saturation", -.5, "contrast", .3, "clarity", .5, "grain", .2, "temp", .08, "sharpen", .4);
		p("Cinema", "Fairy tale", "bloom", .6, "bloom_from", .4, "bloom_size", 60, "vibrance", .4, "tint", .15, "fade", .1, "rays", .2);
		p("Cinema", "Desert", "temp", .6, "saturation", -.1, "contrast", .15, "highlights", -.2, "fade", .12);
		p("Cinema", "Matrix", "tint", -.55, "saturation", -.3, "contrast", .3, "shadow_color", 0x002B10, "shadow_amount", .5, "scan", .12);
		p("Cinema", "Nether heat", "temp", .7, "contrast", .25, "bloom", .45, "bloom_from", .5, "shadow_color", 0x3A0508, "shadow_amount", .55, "vignette", .4);
		p("Cinema", "The End", "tint", .35, "temp", -.2, "contrast", .3, "saturation", -.2, "shadow_color", 0x1A0833, "shadow_amount", .5, "vignette", .5, "grain", .1);

		p("Film", "Kodak", "temp", .15, "contrast", .1, "fade", .15, "vibrance", .2, "grain", .14, "high_color", 0xFFE3B0, "high_amount", .2);
		p("Film", "Polaroid", "fade", .3, "temp", .22, "contrast", -.08, "vignette", .35, "tint", .08, "grain", .1);
		p("Film", "Old movie", "saturation", -1, "contrast", .3, "grain", .4, "dust", .7, "vignette", .6, "shake", .05);
		p("Film", "Sepia", "duotone", 1, "duo_dark", 0x24140A, "duo_light", 0xFFE9C4, "vignette", .35, "grain", .15);
		p("Film", "Noir", "saturation", -1, "contrast", .5, "shading", .6, "vignette", .55, "grain", .18);
		p("Film", "Black and white", "saturation", -1, "contrast", .15);
		p("Film", "Bleach bypass", "saturation", -.55, "contrast", .45, "highlights", .15, "clarity", .3);

		p("Retro", "VHS tape", "vhs", .8, "scan", .25, "split", .25, "saturation", .15, "grain", .2, "fade", .12);
		p("Retro", "Security camera", "saturation", -.85, "scan", .45, "grain", .35, "vignette", .5, "bulge", .25, "tint", -.12);
		p("Retro", "Arcade", "pixel", 6, "poster", 8, "saturation", .4, "scan", .4, "bulge", .2);
		p("Retro", "Handheld", "pixel", 6, "poster", 4, "duotone", 1, "duo_dark", 0x0F380F, "duo_light", 0x9BBC0F);
		p("Retro", "Old TV", "bulge", .45, "scan", .6, "split", .2, "vignette", .5, "grain", .2);

		p("Crazy", "Comic", "poster", 6, "outline", .9, "dots", .5, "saturation", .4, "contrast", .15);
		p("Crazy", "Cartoon", "poster", 9, "outline", .7, "saturation", .35, "vibrance", .3);
		p("Crazy", "Sketch", "outline", 1, "saturation", -1, "exposure", 1.4, "contrast", -.4);
		p("Crazy", "Synthwave", "duotone", .55, "duo_dark", 0x1B0B52, "duo_light", 0xFF5FD2, "bloom", .5, "bloom_from", .45, "scan", .15, "contrast", .2);
		p("Crazy", "Cyberpunk", "shadow_color", 0x12003D, "shadow_amount", .6, "high_color", 0x4FF6FF, "high_amount", .4, "bloom", .4, "split", .2, "contrast", .25);
		p("Crazy", "Acid", "hue", 120, "saturation", .8, "contrast", .3, "split", .4);
		p("Crazy", "Broken signal", "glitch", .7, "split", .6, "vhs", .4, "scan", .3);
		p("Crazy", "Negative", "invert", 1);
		p("Crazy", "Heat vision", "duotone", 1, "duo_dark", 0x1500A8, "duo_light", 0xFFE600, "contrast", .4, "blur", .06);
		p("Crazy", "Dream", "bloom", .7, "bloom_from", .3, "focus", .7, "fade", .15, "tint", .12, "vibrance", .3);
		p("Crazy", "Speed", "focus", .9, "split", .5, "shake", .25, "contrast", .15, "bulge", -.3);
	}
}

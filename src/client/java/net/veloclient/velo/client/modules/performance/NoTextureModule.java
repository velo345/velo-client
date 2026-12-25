package net.veloclient.velo.client.modules.performance;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * No Texture: every sprite of the block atlas (optionally also items, particles, chests/signs/beds and mob textures) is
 * filled with its own average colour when the atlases are built (FlatAtlasMixin, FlatEntityTextureMixin) - nothing runs
 * per frame. Alpha stays per pixel, so leaves, glass and plants keep their cut-out shapes and Sodium/vanilla sort them
 * the same way. Flat sprites need no mipmaps, so a flattened atlas gets none (option). Turning it on or off (or changing a setting) reloads the resources once.
 */
public final class NoTextureModule extends AbstractModule implements Configurable {

	public static final String BLOCKS_ONLY = "Blocks only";
	public static final String EVERYTHING = "Blocks, items & mobs";

	private static volatile boolean active;
	// -Dvelo.noTextureAll=true: starts on "Blocks, items & mobs" (dev checks; the saved setting wins)
	private static volatile boolean everything = Boolean.getBoolean("velo.noTextureAll");
	private static volatile boolean noMipmaps = true;
	/** The settings the atlases were last built with (-1: not built yet). */
	private static volatile int built = -1;
	/** The settings a reload was last started for - never twice for the same (no loop if a reload can't apply them). */
	private static int requested = -1;
	private static int quietTicks;
	private static boolean warned;

	public NoTextureModule() {
		super("no-texture", "No Texture",
				"Every block becomes one flat colour (its own average) - far less for the GPU to sample, no mipmaps. +30% FPS in our weak-PC test (software rendering, 2 cores), +12% on 26.2. Can also flatten items and mobs.",
				ModuleCategory.PERFORMANCE, SafetyTag.CHECK_SERVER_RULES, false);
		ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
	}

	/** The settings as one number: 0 = off, else bit 0 on, bit 1 everything, bit 2 no mipmaps. */
	private static int wanted() {
		return active ? 1 | (everything ? 2 : 0) | (noMipmaps ? 4 : 0) : 0;
	}

	/** Called by FlatAtlasMixin when the block atlas is stitched: the settings it was built with. */
	public static void builtWith() {
		built = wanted();
	}

	/** Whether the atlases match the settings (or a reload for them already ran) - the A/B bench waits for this. */
	public static boolean settled() {
		int want = wanted();
		return quietTicks == 0 && (built < 0 || built == want || requested == want);
	}

	public static boolean active() {
		return active;
	}

	/** Whether the atlas with this path ("textures/atlas/blocks.png") is flattened. GUI, map and sky atlases never are. */
	public static boolean flattensAtlas(String path) {
		if (!active) {
			return false;
		}
		String name = path.substring(path.lastIndexOf('/') + 1);
		if (name.equals("blocks.png")) {
			return true;
		}
		return everything && !name.equals("gui.png") && !name.equals("map_decorations.png") && !name.equals("celestials.png")
				&& !name.equals("mob_effects.png") && !name.equals("paintings.png");
	}

	/** Item sprites lived in the block atlas before 1.21.11: kept textured in "Blocks only". */
	public static boolean flattensSprite(String spritePath) {
		return everything || !spritePath.startsWith("item/");
	}

	/** Mob/chest/sign textures that aren't in an atlas ("textures/entity/..."): only with "Blocks, items & mobs". */
	public static boolean flattensTexture(String path) {
		return active && everything && path.startsWith("textures/entity/");
	}

	public static boolean noMipmaps() {
		return active && noMipmaps;
	}

	/**
	 * Fills the image with its alpha-weighted average colour. Alpha stays per pixel (cut-outs, glass), and fully clear
	 * pixels get the colour too so nothing dark bleeds in at the edges. Not an RGBA image: left alone.
	 */
	public static boolean flatten(NativeImage image) {
		try {
			int w = image.getWidth();
			int h = image.getHeight();
			long r = 0;
			long g = 0;
			long b = 0;
			long weight = 0;
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int c = image.getColorArgb(x, y);
					int a = c >>> 24;
					if (a == 0) {
						continue;
					}
					r += (long) ((c >> 16) & 0xFF) * a;
					g += (long) ((c >> 8) & 0xFF) * a;
					b += (long) (c & 0xFF) * a;
					weight += a;
				}
			}
			if (weight == 0) {
				return false;
			}
			int rgb = (int) (r / weight) << 16 | (int) (g / weight) << 8 | (int) (b / weight);
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					image.setColorArgb(x, y, image.getColorArgb(x, y) & 0xFF000000 | rgb);
				}
			}
			return true;
		} catch (RuntimeException e) {
			// not RGBA (or already closed): stays as it is
			if (!warned) {
				warned = true;
				net.veloclient.velo.VeloClient.LOGGER.warn("No Texture: a texture could not be flattened", e);
			}
			return false;
		}
	}

	/** Reloads the resources once the settings and the built atlases differ (after the menus settle, never mid-reload). */
	private static void tick() {
		if (quietTicks > 0) {
			quietTicks--;
			return;
		}
		int want = wanted();
		if (built < 0 || built == want || requested == want) {
			return;
		}
		if (reloading()) {
			return;
		}
		requested = want;
		net.veloclient.velo.client.gui.packs.PackBridge.reloadResources();
	}

	/** Whether a resource reload (its overlay) is running. */
	public static boolean reloading() {
		//? if <26.2 {
		return MinecraftClient.getInstance().getOverlay() != null;
		//?} else {
		/*return MinecraftClient.getInstance().gui.overlay() != null;
		*///?}
	}

	private static void changed() {
		requested = -1;
		// settings clicked in a row: one reload after the last
		quietTicks = 10;
	}

	@Override
	public void onEnable() {
		active = true;
		changed();
	}

	@Override
	public void onDisable() {
		active = false;
		changed();
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(
				new ConfigField.ChoiceField("Flatten", List.of(BLOCKS_ONLY, EVERYTHING), () -> everything ? EVERYTHING : BLOCKS_ONLY,
						v -> { everything = EVERYTHING.equals(v); changed(); }),
				new ConfigField.ToggleField("No mipmaps", () -> noMipmaps, v -> { noMipmaps = v; changed(); }));
	}
}

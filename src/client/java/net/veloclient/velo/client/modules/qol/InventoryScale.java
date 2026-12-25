package net.veloclient.velo.client.modules.qol;

import net.minecraft.client.gui.DrawContext;
import net.veloclient.velo.client.mixin.HandledScreenAccessor;
import net.veloclient.velo.client.util.ClientCompat;

/**
 * Inventory Size. A scaled container screen is told it is {@code window / scale} big, so the game's own layout (recipe
 * book, creative tabs, effect list, buttons) lines up by itself; its drawing is scaled up from the top left corner and
 * the mouse divided back. Only the game's own container screens - other mods' screens may draw around the pose.
 */
public final class InventoryScale {

	/** The factor in use while a scaled screen is being drawn, else 1. */
	private static float drawing = 1f;

	private InventoryScale() {
	}

	/**
	 * The slider value moved to the nearest step where one interface pixel covers a whole number of screen pixels, so
	 * slots and text stay sharp (GUI scale 3: 67, 100, 133, 167, 200%).
	 */
	static double snapped(double wanted) {
		int gui = Math.max(1, ClientCompat.guiScale());
		return Math.max(1, Math.round(wanted * gui)) / (double) gui;
	}

	/** Item lists and inventory sorters draw beside containers in window units: with one of them, sizes stay normal. */
	private static final String[][] BESIDE = {{"jei", "JEI"}, {"roughlyenoughitems", "REI"}, {"emi", "EMI"},
			{"inventoryprofilesnext", "Inventory Profiles"}};

	private static String blocker;
	private static boolean looked;

	/** Why sizes cannot change in this game, or null. */
	static String blocker() {
		if (!looked) {
			looked = true;
			for (String[] mod : BESIDE) {
				if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(mod[0])) {
					blocker = mod[1];
					break;
				}
			}
			//? if <26.1 {
			Object mouse = net.minecraft.client.MinecraftClient.getInstance().mouse;
			//?} else {
			/*Object mouse = net.minecraft.client.Minecraft.getInstance().mouseHandler;
			*///?}
			if (blocker == null && !(mouse instanceof ScaledScreen.Hooked && ScaledScreen.Hooked.class.isAssignableFrom(DrawContext.class))) {
				blocker = "another mod";
			}
			if (blocker != null) {
				net.veloclient.velo.VeloClient.LOGGER.info("[Velo] Inventory Size stays at 100% because of {}", blocker);
			}
		}
		return blocker;
	}

	/** Room left around a container, and the narrowest layout with the recipe book beside the inventory (vanilla's). */
	private static final int MARGIN = 8;
	private static final int BESIDE_RECIPE_BOOK = 379;
	private static final int CREATIVE_TABS = 56;

	/** The factor for a screen that is being laid out in a window of this (scaled) size. */
	public static float forScreen(Object screen, int width, int height) {
		double wanted = InventoryScaleModule.wanted();
		if (wanted == 1.0 || !isVanillaContainer(screen) || blocker() != null) {
			return 1f;
		}
		HandledScreenAccessor container = (HandledScreenAccessor) screen;
		int needWidth = container.velo$width() + MARGIN;
		int needHeight = container.velo$height() + MARGIN;
		//? if <26.1 {
		boolean recipes = screen instanceof net.minecraft.client.gui.screen.recipebook.RecipeBookProvider;
		boolean creative = screen instanceof net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
		//?} else {
		/*boolean recipes = screen instanceof net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
		boolean creative = screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
		*///?}
		if (recipes) {
			needWidth = Math.max(needWidth, BESIDE_RECIPE_BOOK);
		}
		if (creative) {
			needHeight += CREATIVE_TABS;
		}
		return (float) limited(wanted, width, height, needWidth, needHeight);
	}

	/** The largest step up to {@code wanted} at which the screen still holds needWidth x needHeight (never under 100%). */
	private static double limited(double wanted, int width, int height, int needWidth, int needHeight) {
		int gui = Math.max(1, ClientCompat.guiScale());
		double s = snapped(wanted);
		while (s > 1 && (width / s < needWidth || height / s < needHeight)) {
			s = Math.round(s * gui - 1) / (double) gui;
		}
		return s;
	}

	/** The slider's text: the size the player's inventory really gets in this window. */
	static String label(double wanted) {
		if (blocker() != null) {
			return "off with " + blocker();
		}
		var client = net.minecraft.client.MinecraftClient.getInstance();
		double real = limited(wanted, client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight(),
				BESIDE_RECIPE_BOOK, 166 + MARGIN);
		return Math.round(real * 100) + (real < snapped(wanted) ? "% (screen limit)" : "%");
	}

	/**
	 * The factor for a screen that is being given this size: new for the window's real size, kept when a screen passes
	 * its own (already divided) size on, 1 for anything else.
	 */
	public static float forLayout(Object screen, float before, int width, int height) {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		int realWidth = client.getWindow().getScaledWidth();
		int realHeight = client.getWindow().getScaledHeight();
		if (width == realWidth && height == realHeight) {
			return forScreen(screen, width, height);
		}
		return width == virtual(realWidth, before) && height == virtual(realHeight, before) ? before : 1f;
	}

	/** Whether this size still has to be divided: it is the window's own size. */
	public static boolean isWindowSize(int width, int height) {
		var client = net.minecraft.client.MinecraftClient.getInstance();
		return width == client.getWindow().getScaledWidth() && height == client.getWindow().getScaledHeight();
	}

	/** Starts drawing in a scaled screen's units; always paired with {@link #end}. */
	public static void begin(DrawContext context, float s) {
		//? if <1.21.5 {
		/*context.getMatrices().push();
		context.getMatrices().scale(s, s, 1f);
		*///?} else {
		context.getMatrices().pushMatrix();
		context.getMatrices().scale(s, s);
		//?}
		drawing = s;
	}

	public static void end(DrawContext context) {
		drawing = 1f;
		//? if <1.21.5 {
		/*context.getMatrices().pop();
		*///?} else {
		context.getMatrices().popMatrix();
		//?}
	}

	/** Something Velo draws on top of a screen that has to sit on its slots. */
	public static void overlay(Object screen, DrawContext context, Runnable draw) {
		float s = of(screen);
		if (s == 1f) {
			draw.run();
			return;
		}
		begin(context, s);
		try {
			draw.run();
		} finally {
			end(context);
		}
	}

	private static boolean isVanillaContainer(Object screen) {
		//? if <26.1 {
		boolean container = screen instanceof net.minecraft.client.gui.screen.ingame.HandledScreen<?>;
		//?} else {
		/*boolean container = screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>;
		*///?}
		if (!container) {
			return false;
		}
		// The game's own classes only (intermediary names keep the package); mods add subclasses in theirs.
		return screen.getClass().getName().startsWith("net.minecraft.");
	}

	/** The factor of the screen that is open right now. */
	public static float current() {
		return of(ClientCompat.currentScreen());
	}

	public static float of(Object screen) {
		return screen instanceof ScaledScreen scaled ? scaled.velo$inventoryScale() : 1f;
	}

	/** A window size as a screen of factor {@code s} sees it (rounded up, so backgrounds reach the edges). */
	public static int virtual(int size, float s) {
		return s == 1f ? size : (int) Math.ceil(size / s - 1.0e-4f);
	}

	public static float drawing() {
		return drawing;
	}

	/** For the parts of the interface that ignore the pose (the player doll, book and banner pictures). */
	public static int toWindow(int coordinate) {
		return drawing == 1f ? coordinate : Math.round(coordinate * drawing);
	}
}

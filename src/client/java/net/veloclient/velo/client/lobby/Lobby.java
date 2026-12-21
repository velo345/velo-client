package net.veloclient.velo.client.lobby;

import net.minecraft.client.gui.DrawContext;

import java.util.List;
import java.util.UUID;

/**
 * The live 3D place behind the title screen: where you last played, with you (and your party) standing in it.
 * The only class the UI talks to. Everything here is render thread only.
 */
public final class Lobby {

	/** Camera positions; changing one glides there. */
	public enum Pose { HOME, LOCKER }

	/** One place in the picker. {@code id} goes to {@link #select}. */
	public record Scene(String id, String name, boolean server, long savedAt, boolean selected) {
	}

	/** Where a slot's head is on screen, in GUI pixels: x centre, y just above the head. */
	public record Head(float x, float y, boolean visible) {
	}

	public static final int SLOTS = 4;

	private Lobby() {
	}

	/** False: this version or graphics driver can't show the lobby - keep the normal title screen. */
	public static boolean supported() {
		return false;
	}

	/** The scene is built and can be drawn. Until then draw the old background. */
	public static boolean ready() {
		return false;
	}

	/** Starts loading the chosen scene (off-thread). Call from the title screen's init(); calling again is free. */
	public static void open() {
	}

	/** Draws the scene over the whole screen; first thing in the screen's render. Does nothing while not {@link #ready}. */
	public static void draw(DrawContext context, int width, int height) {
	}

	public static void pose(Pose pose) {
	}

	public static Pose pose() {
		return Pose.HOME;
	}

	/** Push-in while joining, 0 (home) to 1 (right before the world appears). */
	public static void join(float progress) {
	}

	/** Where you stand on screen: 0.5 centre, 0.3 further left (makes room for panels). Glides there. */
	public static void focus(float screenX) {
	}

	/** Slot 0 is always you. 1-3: party members; null uuid clears the slot. The skin and Velo cosmetics load by uuid. */
	public static void slot(int slot, UUID uuid, String name) {
	}

	/** Turns a player by a mouse drag (GUI pixels); springs back a few seconds after the last drag. */
	public static void spin(int slot, double dragX) {
	}

	/** The slot under the mouse (GUI pixels), or -1. */
	public static int slotAt(double mouseX, double mouseY) {
		return -1;
	}

	public static Head head(int slot) {
		return new Head(0, 0, false);
	}

	/** Name of the place shown ("LuckySMP", a world's name), or "" for the bundled one. */
	public static String sceneName() {
		return "";
	}

	/** Every stored place, newest first. */
	public static List<Scene> scenes() {
		return List.of();
	}

	/** Shows another place; null = always the last one played. Remembered. */
	public static void select(String id) {
	}

	public static void delete(String id) {
	}

	/** Frees everything on the graphics card. Joining a world does this by itself. */
	public static void dispose() {
	}
}

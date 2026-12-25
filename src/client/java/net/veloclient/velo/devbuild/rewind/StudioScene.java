package net.veloclient.velo.devbuild.rewind;

//? if >=1.21.11 {
import net.minecraft.entity.Entity;
import net.veloclient.velo.devbuild.rewind.studio.Scene;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** What Rewind Studio adds to the replayed world: posed actors, extra ones, builds, texts and lights. */
final class StudioScene {

	private StudioScene() {
	}

	/** The scene's own actor behind an entity that isn't in the recording, or null. */
	static Scene.Actor actor(Entity e) {
		return null;
	}

	static Set<String> parts(Scene.Actor a) {
		return Set.of();
	}

	static boolean bends(Scene.Actor a, String part) {
		return false;
	}

	static List<Joint> joints(Scene.Actor a) {
		return List.of();
	}

	/** What is wrong with a build or still going on, or null. */
	static String state(Scene.Build b) {
		return null;
	}

	/** Every kind of mob there is. */
	static List<String> types() {
		return List.of();
	}

	/** Schematic files in the usual folders. */
	static List<Path> schematics() {
		return List.of();
	}
}
//?}

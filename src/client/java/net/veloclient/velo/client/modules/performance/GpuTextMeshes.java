package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo GPU text: world text that doesn't change (hologram lines, text displays, signs-as-displays) is written once
 * into a GPU buffer and afterwards only drawn with a matrix. Measured at LuckySMP's spawn (2026-12-12): 165 text displays
 * with ~5,000 letters, most of them pixel art; re-laying, re-posing, re-writing and re-uploading every letter every frame
 * was a quarter of the render thread ({@code TextFeatureRenderer.buildGroup} 24%, plus the upload).
 *
 * <p>A block is a run of consecutive text submits with the same pose (one text display = its lines). Its content - every
 * line's text (the same {@code FormattedCharSequence} object: displays cache their split lines), offset, colour, shadow,
 * mode, light and background - is the key. A block seen two frames in a row gets a mesh (vanilla's own glyph writer, in
 * the block's space, one buffer per render type); from then on vanilla skips it and it is drawn right after the text
 * group it was taken from, with {@code ModelViewMat = view * pose} ({@code velo-client:core/text_mesh}, vanilla's
 * core/text vertex shader with the pose on the GPU; vanilla's fragment shader and pipeline state). Blocks are drawn far
 * to near; inside a block the letters keep vanilla's write order.
 *
 * <p>Stays on vanilla's path: outlined text (glowing signs), obfuscated text, offscreen passes, shader packs, resource
 * packs with their own core/text shaders, render types that aren't vanilla's world text. One failure turns it off for the
 * session. Off with {@code -Dvelo.gpuText=false}. 26.2.
 */
public final class GpuTextMeshes {

	public static final boolean ON = !"false".equals(System.getProperty("velo.gpuText"));

	private GpuTextMeshes() {
	}

	//? if >=26.2 && <26.3 {
	/*private static volatile boolean failed;
	// null = not checked since the last reload
	private static Boolean packShaders;
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final int BUILDS_PER_FRAME = 48;
	private static final int MAX_MESHES = 4096;
	private static final long UNUSED_NANOS = 30_000_000_000L;

	// one line of a block, as the submit had it
	private record Line(net.minecraft.util.FormattedCharSequence string, float x, float y, int color, boolean shadow,
			net.minecraft.client.gui.Font.DisplayMode mode, int light, int background) {

		static Line of(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
			return new Line(s.string(), s.x(), s.y(), s.color(), s.dropShadow(), s.displayMode(), s.lightCoords(), s.backgroundColor());
		}

		// identity for the text: the same cached line object; equal text in a new object is a new key (built again once)
		boolean same(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
			return s.string() == string && s.x() == x && s.y() == y && s.color() == color && s.dropShadow() == shadow
					&& s.displayMode() == mode && s.lightCoords() == light && s.backgroundColor() == background;
		}

		static int hash(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
			int h = System.identityHashCode(s.string());
			h = h * 31 + Float.floatToIntBits(s.x());
			h = h * 31 + Float.floatToIntBits(s.y());
			h = h * 31 + s.color();
			h = h * 31 + (s.dropShadow() ? 1 : 0);
			h = h * 31 + s.displayMode().ordinal();
			h = h * 31 + s.lightCoords();
			return h * 31 + s.backgroundColor();
		}

		// the same as hash(submit) for this line
		int hash() {
			int h = System.identityHashCode(string);
			h = h * 31 + Float.floatToIntBits(x);
			h = h * 31 + Float.floatToIntBits(y);
			h = h * 31 + color;
			h = h * 31 + (shadow ? 1 : 0);
			h = h * 31 + mode.ordinal();
			h = h * 31 + light;
			return h * 31 + background;
		}
	}

	private static final class Key {
		final Line[] lines;
		final int hash;

		Key(Line[] lines, int hash) {
			this.lines = lines;
			this.hash = hash;
		}

		@Override
		public boolean equals(Object o) {
			if (o instanceof Probe p) {
				return p.equals(this);
			}
			return o instanceof Key k && java.util.Arrays.equals(k.lines, lines);
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	// lookup without allocating a key: the submits [from, to) of the list being built
	private static final class Probe {
		java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits;
		int from;
		int to;
		int hash;

		@Override
		public boolean equals(Object o) {
			if (!(o instanceof Key k) || k.lines.length != to - from) {
				return false;
			}
			for (int i = from; i < to; i++) {
				if (!k.lines[i - from].same(submits.get(i))) {
					return false;
				}
			}
			return true;
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	private record Part(net.minecraft.client.renderer.rendertype.RenderType type, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.mojang.blaze3d.buffers.GpuBuffer vertices, int quads) {
	}

	private static final class Entry {
		Part[] parts; // null: seen once, not built yet; empty: stays on vanilla's path
		long lastFrame;
		long lastNanos;
		boolean dead; // buffers closed (evicted / reload)
		// player heads in the text ({player:...} objects): the render type (skin texture) each had when the mesh was built.
		// A skin still loading then is drawn with the placeholder - checked now and then, a changed one rebuilds the mesh
		net.minecraft.client.gui.font.TextRenderable[] heads;
		net.minecraft.client.gui.Font.DisplayMode[] headModes;
		net.minecraft.client.renderer.rendertype.RenderType[] headTypes;
		long headCheck;
		boolean stale; // a head's skin changed: vanilla draws it until the next evict() drops it (then it's built again)
	}

	private static final long HEAD_CHECK_NANOS = 1_000_000_000L;

	// false: a player head's skin changed since the mesh was built (marks the entry stale)
	private static boolean headsCurrent(Entry e) {
		if (e.stale) {
			return false;
		}
		if (e.heads == null || frameNanos - e.headCheck < HEAD_CHECK_NANOS) {
			return true;
		}
		e.headCheck = frameNanos;
		for (int i = 0; i < e.heads.length; i++) {
			if (e.heads[i].renderType(e.headModes[i]) != e.headTypes[i]) {
				e.stale = true;
				return false;
			}
		}
		return true;
	}

	private static final Part[] UNSUPPORTED = new Part[0];
	// text that writes nothing (blank lines): taken, nothing to draw
	private static final Part[] NOTHING = new Part[0];
	private static final java.util.HashMap<Object, Entry> ENTRIES = new java.util.HashMap<>();
	private static final Probe PROBE = new Probe();

	private static final class Draw {
		Part[] parts;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		float distance;
		// equal distances (displays stacked at one spot: a background panel and its text) keep one order every frame: the
		// entity id for frozen displays, the submit order otherwise - a list order that changed made them swap (flicker)
		int order;
	}

	// taken blocks per text group (vanilla's group index), drawn when that group executes
	private static final java.util.ArrayList<java.util.ArrayList<Draw>> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static int groupCounter;
	private static long frame;
	private static int buildsLeft;
	private static long lastLog;
	private static long lastEvict;
	private static long frameNanos;
	private static int outlined, waiting, unsupported;
	private static int drawnBlocks;
	private static int builtBlocks;
	private static int vanillaSubmits;

	private static final org.joml.Matrix4f IDENTITY = new org.joml.Matrix4f();
	private static final org.joml.Vector4f WHITE = new org.joml.Vector4f(1f, 1f, 1f, 1f);
	private static final org.joml.Vector3f ZERO = new org.joml.Vector3f();

	private static boolean usable() {
		return ON && !failed && PerformanceBoostModule.turbo && GpuMeshesModule.active
				&& net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities == null
				&& !net.veloclient.velo.client.util.IrisPack.inUse() && !offscreen() && !packShaders();
	}

	// TextFeatureRenderer.buildGroup, before vanilla: returns what vanilla still has to write (all of it when off).
	public static java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> take(net.minecraft.client.gui.Font font,
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits) {
		if (offscreen()) {
			return submits; // no group of this frame: the numbers belong to the outer render
		}
		newFrame();
		int group = groupCounter++;
		if (submits.isEmpty() || !usable()) {
			return submits;
		}
		try {
			int n = submits.size();
			TAKEN.clear();
			java.util.ArrayList<Draw> draws = collect(font, submits, ENTRIES, MAX_MESHES, TAKEN);
			if (draws != null) {
				while (PENDING.size() <= group) {
					PENDING.add(null);
				}
				PENDING.set(group, draws);
			}
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> rest = submits;
			if (!TAKEN.isEmpty()) {
				rest = new java.util.ArrayList<>(n - TAKEN.cardinality());
				for (int i = TAKEN.nextClearBit(0); i < n; i = TAKEN.nextClearBit(i + 1)) {
					rest.add(submits.get(i));
				}
			}
			if (PROFILE) {
				vanillaSubmits += rest.size();
			}
			return rest;
		} catch (Throwable t) {
			fail(t);
			return submits;
		}
	}

	// the first group of a frame (text or name tags) starts the frame
	private static void newFrame() {
		if (groupCounter == 0 && tagGroupCounter == 0) {
			frame++;
			frameNanos = System.nanoTime();
			buildsLeft = BUILDS_PER_FRAME;
		}
	}

	private static final java.util.BitSet TAKEN = new java.util.BitSet();

	// Runs of consecutive submits with one pose that have a mesh: marked in taken, their draws returned (null: none).
	private static java.util.ArrayList<Draw> collect(net.minecraft.client.gui.Font font,
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits,
			java.util.HashMap<Object, Entry> entries, int cap, java.util.BitSet taken) {
		java.util.ArrayList<Draw> draws = null;
		int n = submits.size();
		int from = 0;
		while (from < n) {
			var first = submits.get(from);
			int to = from + 1;
			while (to < n && submits.get(to).pose().equals(first.pose())) {
				to++;
			}
			Part[] parts = lookup(font, submits, from, to, entries, cap);
			if (parts != null && parts != UNSUPPORTED) {
				taken.set(from, to);
				if (parts != NOTHING) {
					if (draws == null) {
						draws = new java.util.ArrayList<>();
					}
					Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
					d.parts = parts;
					d.pose.set(first.pose());
					d.distance = d.pose.m30() * d.pose.m30() + d.pose.m31() * d.pose.m31() + d.pose.m32() * d.pose.m32();
					d.order = draws.size();
					draws.add(d);
				}
			}
			from = to;
		}
		return draws;
	}

	// ---------------------------------------------------------------- name tags: the same meshes for players' names

	// name tags get their own cache: a name built anew every frame (some plugin animating it) only fills this one
	private static final java.util.HashMap<Object, Entry> TAG_ENTRIES = new java.util.HashMap<>();
	private static final int MAX_TAG_MESHES = 1024;
	private static final long TAG_UNSEEN_NANOS = 1_000_000_000L;
	private static final java.util.ArrayList<java.util.ArrayList<Draw>> TAG_PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayList<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> TAG_LINES = new java.util.ArrayList<>();
	private static final java.util.IdentityHashMap<Object, Boolean> TAKEN_TAGS = new java.util.IdentityHashMap<>();
	private static int tagGroupCounter;
	private static final boolean TAGS_ON = !"false".equals(System.getProperty("velo.gpuNameTags"));
	private static long takenTags;

	// NameTagFeatureRenderer.buildGroup, before vanilla: name tags with a mesh are remembered; vanilla still walks every
	// submit (other mods hook that loop - Essential's icon) but gets nothing to write for those (nameTagTaken).
	public static void takeNameTags(net.minecraft.client.gui.Font font, java.util.List<net.minecraft.client.renderer.feature.NameTagFeatureRenderer.Submit> submits) {
		TAKEN_TAGS.clear();
		if (offscreen()) {
			return;
		}
		newFrame();
		int group = tagGroupCounter++;
		if (!TAGS_ON || submits.isEmpty() || !usable()) {
			return;
		}
		try {
			TAG_LINES.clear();
			for (var t : submits) {
				// exactly what vanilla's prepareText writes: no shadow, no outline
				TAG_LINES.add(new net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit(t.pose(), t.x(), t.y(),
						visualOrder(t.text()), false, t.displayMode(), t.lightCoords(), t.color(), t.backgroundColor(), 0));
			}
			TAKEN.clear();
			java.util.ArrayList<Draw> draws = collect(font, TAG_LINES, TAG_ENTRIES, MAX_TAG_MESHES, TAKEN);
			TAG_LINES.clear();
			for (int i = TAKEN.nextSetBit(0); i >= 0; i = TAKEN.nextSetBit(i + 1)) {
				TAKEN_TAGS.put(submits.get(i), Boolean.TRUE);
			}
			if (PROFILE) {
				takenTags += TAKEN_TAGS.size();
			}
			if (draws != null) {
				while (TAG_PENDING.size() <= group) {
					TAG_PENDING.add(null);
				}
				TAG_PENDING.set(group, draws);
			}
		} catch (Throwable t) {
			TAKEN_TAGS.clear();
			fail(t);
		}
	}

	// A player's name tag component is built anew every frame (Entity.getDisplayName), so its visual order was worked out
	// again every frame (bidi reorder) and - being a new object each time - never matched a mesh. Equal components (same
	// content, style and siblings) share one kept sequence per language. Text that changes by itself (obfuscated letters,
	// Velo+ Name Styles) is never kept.
	private static final net.minecraft.network.chat.Component[] VO_KEY = new net.minecraft.network.chat.Component[256];
	private static final net.minecraft.util.FormattedCharSequence[] VO_VAL = new net.minecraft.util.FormattedCharSequence[256];
	private static Object voLanguage;

	private static net.minecraft.util.FormattedCharSequence visualOrder(net.minecraft.network.chat.Component c) {
		Object language = net.minecraft.locale.Language.getInstance();
		if (language != voLanguage) {
			java.util.Arrays.fill(VO_KEY, null);
			java.util.Arrays.fill(VO_VAL, null);
			voLanguage = language;
		}
		int slot = textHash(c) & 255;
		net.minecraft.network.chat.Component kept = VO_KEY[slot];
		if (kept == c || kept != null && kept.equals(c)) {
			return VO_VAL[slot];
		}
		net.minecraft.util.FormattedCharSequence seq = c.getVisualOrderText();
		if (seq.accept((index, style, codePoint) -> !style.isObfuscated() && !net.veloclient.velo.client.namestyle.NameStyles.isMarked(style))) {
			VO_KEY[slot] = c;
			VO_VAL[slot] = seq;
		}
		return seq;
	}

	// Component.hashCode also hashes every Style (and its hover event) and allocates while doing so; the text alone picks
	// the slot well enough, equals() then compares everything
	private static int textHash(net.minecraft.network.chat.Component c) {
		int hash = c.getContents().hashCode();
		var siblings = c.getSiblings();
		for (int i = 0; i < siblings.size(); i++) {
			hash = 31 * hash + textHash(siblings.get(i));
		}
		return hash;
	}

	// whether this name tag submit is drawn from a mesh (vanilla writes nothing for it)
	public static boolean nameTagTaken(Object submit) {
		return !TAKEN_TAGS.isEmpty() && TAKEN_TAGS.containsKey(submit);
	}

	public static final net.minecraft.client.gui.Font.PreparedText NO_TEXT = new net.minecraft.client.gui.Font.PreparedText() {
		@Override
		public void visit(net.minecraft.client.gui.Font.GlyphVisitor visitor) {
		}

		@Override
		public net.minecraft.client.gui.navigation.ScreenRectangle bounds() {
			return null;
		}
	};

	public static void flushNameTags(int group) {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (group >= TAG_PENDING.size()) {
			return;
		}
		var draws = TAG_PENDING.get(group);
		if (draws == null) {
			return;
		}
		TAG_PENDING.set(group, null);
		try {
			if (!failed) {
				draw(draws);
			}
		} catch (Throwable t) {
			fail(t);
		}
		recycle(draws);
	}

	public static void flushAllNameTags() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		for (int i = 0; i < TAG_PENDING.size(); i++) {
			flushNameTags(i);
		}
		TAG_PENDING.clear();
		TAKEN_TAGS.clear();
		tagGroupCounter = 0;
		if (frame - lastTagEvict >= 256) {
			lastTagEvict = frame;
			var it = TAG_ENTRIES.values().iterator();
			while (it.hasNext()) {
				Entry e = it.next();
				long unused = frameNanos - e.lastNanos;
				if (e.stale || unused > UNUSED_NANOS || (e.parts == null && unused > TAG_UNSEEN_NANOS)) {
					close(e);
					it.remove();
				}
			}
		}
	}

	private static long lastTagEvict;

	private static Part[] lookup(net.minecraft.client.gui.Font font, java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits,
			int from, int to, java.util.HashMap<Object, Entry> entries, int cap) {
		int hash = 1;
		for (int i = from; i < to; i++) {
			var s = submits.get(i);
			if (s.outlineColor() != 0) {
				if (PROFILE) {
					outlined++;
				}
				return null; // glowing sign text: vanilla's 8x outline path
			}
			hash = hash * 31 + Line.hash(s);
		}
		PROBE.submits = submits;
		PROBE.from = from;
		PROBE.to = to;
		PROBE.hash = hash;
		Entry e = entries.get(PROBE);
		PROBE.submits = null;
		if (e == null) {
			// first sight: remember it, vanilla draws it this frame (text that changes every frame never gets a mesh)
			if (PROFILE) {
				waiting++;
			}
			if (entries.size() >= cap) {
				return null;
			}
			Line[] lines = new Line[to - from];
			for (int i = from; i < to; i++) {
				lines[i - from] = Line.of(submits.get(i));
			}
			e = new Entry();
			e.lastFrame = frame;
			e.lastNanos = frameNanos;
			entries.put(new Key(lines, hash), e);
			return null;
		}
		if (e.parts == null) {
			if (e.lastFrame != frame - 1 && e.lastFrame != frame) {
				e.lastFrame = frame; // not two frames in a row: keep waiting
				e.lastNanos = frameNanos;
				if (PROFILE) {
					waiting++;
				}
				return null;
			}
			if (buildsLeft <= 0) {
				return null;
			}
			buildsLeft--;
			e.parts = build(font, submits, from, to, e);
			builtBlocks++;
		}
		if (!headsCurrent(e)) {
			return null;
		}
		e.lastFrame = frame;
		e.lastNanos = frameNanos;
		if (PROFILE && e.parts == UNSUPPORTED) {
			unsupported++;
		}
		return e.parts;
	}

	private static final class Collector implements net.minecraft.client.gui.Font.GlyphVisitor {
		final java.util.LinkedHashMap<net.minecraft.client.renderer.rendertype.RenderType, com.mojang.blaze3d.vertex.BufferBuilder> builders =
				new java.util.LinkedHashMap<>();
		final java.util.ArrayList<com.mojang.blaze3d.vertex.ByteBufferBuilder> memory = new java.util.ArrayList<>();
		net.minecraft.client.gui.Font.DisplayMode mode;
		int light;
		boolean unsupported;
		boolean withHeads;
		final java.util.ArrayList<net.minecraft.client.gui.font.TextRenderable> heads = new java.util.ArrayList<>();
		final java.util.ArrayList<net.minecraft.client.gui.Font.DisplayMode> headModes = new java.util.ArrayList<>();
		final java.util.ArrayList<net.minecraft.client.renderer.rendertype.RenderType> headTypes = new java.util.ArrayList<>();

		@Override
		public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable renderable) {
			var type = renderable.renderType(mode);
			var builder = builders.get(type);
			if (builder == null) {
				if (twin(type.pipeline()) == null || type.primitiveTopology() != com.mojang.blaze3d.PrimitiveTopology.QUADS) {
					if (PROFILE && !unsupported) {
						net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: no mesh for render type {}", type);
					}
					unsupported = true;
					return;
				}
				var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096);
				memory.add(bytes);
				builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.PrimitiveTopology.QUADS, type.format());
				builders.put(type, builder);
			}
			if (withHeads && renderable instanceof net.minecraft.client.gui.font.PlainTextRenderable) { // object sprites (heads), not letters
				heads.add(renderable);
				headModes.add(mode);
				headTypes.add(type);
			}
			renderable.render(IDENTITY, builder, light, false);
		}
	}

	private static Part[] build(net.minecraft.client.gui.Font font, java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits,
			int from, int to, Entry entry) {
		Collector c = new Collector();
		for (int i = from; i < to; i++) {
			// obfuscated letters change every frame. Player heads ({player:...} objects) are drawn with the skin loaded at
			// that moment: their render types are kept and checked (headsCurrent) - a skin that loads later rebuilds it
			if (!submits.get(i).string().accept((index, style, codePoint) -> {
				if (style.getFont() instanceof net.minecraft.network.chat.FontDescription.PlayerSprite) {
					c.withHeads = true;
				}
				return !style.isObfuscated();
			})) {
				if (PROFILE) {
					net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: no mesh for obfuscated text");
				}
				return UNSUPPORTED;
			}
		}
		try {
			for (int i = from; i < to; i++) {
				var s = submits.get(i);
				c.mode = s.displayMode();
				c.light = s.lightCoords();
				font.prepareText(s.string(), s.x(), s.y(), s.color(), s.dropShadow(), false, s.backgroundColor()).visit(c);
				if (c.unsupported) {
					return UNSUPPORTED;
				}
			}
			if (c.withHeads && !c.heads.isEmpty()) {
				entry.heads = c.heads.toArray(new net.minecraft.client.gui.font.TextRenderable[0]);
				entry.headModes = c.headModes.toArray(new net.minecraft.client.gui.Font.DisplayMode[0]);
				entry.headTypes = c.headTypes.toArray(new net.minecraft.client.renderer.rendertype.RenderType[0]);
				entry.headCheck = frameNanos;
			}
			java.util.ArrayList<Part> parts = new java.util.ArrayList<>();
			for (var e : c.builders.entrySet()) {
				try (var data = e.getValue().build()) {
					if (data == null) {
						continue;
					}
					int vertices = data.drawState().vertexCount();
					var buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo text mesh",
							com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
					parts.add(new Part(e.getKey(), twin(e.getKey().pipeline()), buffer, vertices / 4));
				}
			}
			return parts.isEmpty() ? NOTHING : parts.toArray(new Part[0]);
		} finally {
			for (var bytes : c.memory) {
				bytes.close();
			}
		}
	}

	// ---------------------------------------------------------------- Velo static displays: frozen text displays

	// A frozen display's meshes: its lines' entry and its background's, drawn in that order.
	private static final class Frozen {
		Entry[] entries;
		Part[] parts;
	}

	private record Background(net.minecraft.client.renderer.rendertype.RenderType type, int color, int light, float x0, float y0, float x1, float y1, float z) {
	}

	// frozen displays of this frame, drawn at one fixed point of the translucent features (flushFrozenLeft)
	private static final java.util.ArrayList<Draw> FROZEN = new java.util.ArrayList<>();

	public static boolean frozenUsable() {
		return usable();
	}

	// One recorded line of a text display, keyed like vanilla's submit of it.
	public static Object line(net.minecraft.util.FormattedCharSequence string, float x, float y, int color, boolean shadow,
			net.minecraft.client.gui.Font.DisplayMode mode, int light, int background) {
		return new Line(string, x, y, color, shadow, mode, light, background);
	}

	// The meshes of a recorded text display: its lines (built by take() when vanilla drew them on two frames in a row) and
	// its background quad (built here). Null while something isn't built (yet) or can't be.
	public static Object resolve(Object[] lineObjects, Object bgObject, float[] bg, int bgColor, int bgLight) {
		if (!usable()) {
			return null;
		}
		var bgType = (net.minecraft.client.renderer.rendertype.RenderType) bgObject;
		try {
			java.util.ArrayList<Entry> entries = new java.util.ArrayList<>(2);
			if (bgType != null) {
				var key = new Background(bgType, bgColor, bgLight, bg[0], bg[1], bg[2], bg[3], bg[4]);
				Entry e = ENTRIES.get(key);
				if (e == null) {
					if (ENTRIES.size() >= MAX_MESHES || buildsLeft <= 0) {
						return null;
					}
					buildsLeft--;
					e = new Entry();
					e.parts = buildBackground(key);
					e.lastFrame = frame;
					e.lastNanos = frameNanos;
					ENTRIES.put(key, e);
				}
				if (e.parts == null || e.parts == UNSUPPORTED) {
					return null;
				}
				entries.add(e);
			}
			if (lineObjects.length > 0) {
				Line[] lines = new Line[lineObjects.length];
				int hash = 1;
				for (int i = 0; i < lines.length; i++) {
					lines[i] = (Line) lineObjects[i];
					hash = hash * 31 + lines[i].hash();
				}
				Entry e = ENTRIES.get(new Key(lines, hash));
				if (e == null || e.parts == null || e.parts == UNSUPPORTED || !headsCurrent(e)) {
					return null;
				}
				entries.add(e);
			}
			Frozen f = new Frozen();
			f.entries = entries.toArray(new Entry[0]);
			java.util.ArrayList<Part> parts = new java.util.ArrayList<>();
			for (Entry e : f.entries) {
				java.util.Collections.addAll(parts, e.parts);
			}
			f.parts = parts.toArray(new Part[0]);
			return f;
		} catch (Throwable t) {
			fail(t);
			return null;
		}
	}

	private static Part[] buildBackground(Background b) {
		var pipeline = twin(b.type().pipeline());
		if (pipeline == null || b.type().primitiveTopology() != com.mojang.blaze3d.PrimitiveTopology.QUADS) {
			return UNSUPPORTED;
		}
		try (var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(256)) {
			var builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.blaze3d.PrimitiveTopology.QUADS, b.type().format());
			// vanilla's quad (TextDisplayRenderer.submitInner): (x0,y0) (x0,y1) (x1,y1) (x1,y0)
			builder.addVertex(b.x0(), b.y0(), b.z()).setColor(b.color()).setLight(b.light());
			builder.addVertex(b.x0(), b.y1(), b.z()).setColor(b.color()).setLight(b.light());
			builder.addVertex(b.x1(), b.y1(), b.z()).setColor(b.color()).setLight(b.light());
			builder.addVertex(b.x1(), b.y0(), b.z()).setColor(b.color()).setLight(b.light());
			try (var data = builder.build()) {
				if (data == null) {
					return NOTHING;
				}
				var buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo text background mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
				return new Part[] {new Part(b.type(), pipeline, buffer, 1)};
			}
		}
	}

	// Draws a resolved frozen display this frame with this (camera-relative) pose. False: its meshes are gone.
	public static boolean drawFrozen(Object handle, org.joml.Matrix4f pose, int order) {
		if (!(handle instanceof Frozen f) || failed) {
			return false;
		}
		for (Entry e : f.entries) {
			if (e.dead || !headsCurrent(e)) {
				return false;
			}
		}
		for (Entry e : f.entries) {
			e.lastFrame = frame;
			e.lastNanos = frameNanos;
		}
		if (f.parts.length == 0) {
			return true;
		}
		Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
		d.parts = f.parts;
		d.pose.set(pose);
		d.distance = pose.m30() * pose.m30() + pose.m31() * pose.m31() + pose.m32() * pose.m32();
		d.order = order;
		FROZEN.add(d);
		return true;
	}

	// PreparedFrame.executeTranslucent, between vanilla's texts and its translucent blocks and items - while the level's view
	// matrix is still set. Always there: drawing with the first text group, or after the blocks in a frame without one, let
	// unrelated text decide whether a hologram behind a translucent block display was visible (a blink).
	public static void flushFrozenLeft() {
		if (!FROZEN.isEmpty()) {
			flushFrozen();
		}
	}

	private static void flushFrozen() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		try {
			if (!failed) {
				draw(FROZEN);
			}
		} catch (Throwable t) {
			fail(t);
		}
		recycle(FROZEN);
		FROZEN.clear();
	}

	// ---------------------------------------------------------------- drawing (render thread, vanilla's text group just executed)

	public static void flush(int group) {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (group >= PENDING.size()) {
			return;
		}
		var draws = PENDING.get(group);
		if (draws == null) {
			return;
		}
		PENDING.set(group, null);
		try {
			if (!failed) {
				draw(draws);
			}
		} catch (Throwable t) {
			fail(t);
		}
		recycle(draws);
	}

	// End of the feature pass: whatever a group didn't draw (it never executed) still gets drawn - never lost.
	public static void flushAll() {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		if (!FROZEN.isEmpty()) {
			flushFrozen();
		}
		for (int i = 0; i < PENDING.size(); i++) {
			flush(i);
		}
		PENDING.clear();
		groupCounter = 0;
		if (PROFILE) {
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: {} blocks drawn, {} built, {} kept, {} submits on vanilla's path (blocks: {} outlined, {} new, {} unsupported), failed {}; name tags: {} taken, {} kept",
						drawnBlocks, builtBlocks, ENTRIES.size(), vanillaSubmits, outlined, waiting, unsupported, failed, takenTags, TAG_ENTRIES.size());
				takenTags = 0;
				outlined = 0;
				waiting = 0;
				unsupported = 0;
				drawnBlocks = 0;
				builtBlocks = 0;
				vanillaSubmits = 0;
			}
		}
		if (frame - lastEvict >= 256) {
			lastEvict = frame;
			evict();
		}
	}

	private static void draw(java.util.ArrayList<Draw> draws) {
		draws.sort((a, b) -> a.distance != b.distance ? Float.compare(b.distance, a.distance) : Integer.compare(a.order, b.order)); // far to near
		var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
		org.joml.Matrix4f view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
		// everything that writes GPU memory happens before the pass opens: transforms, prepared render types, indices
		com.mojang.blaze3d.buffers.GpuBufferSlice[] transforms = new com.mojang.blaze3d.buffers.GpuBufferSlice[draws.size()];
		java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> prepared =
				new java.util.IdentityHashMap<>();
		int maxQuads = 0;
		for (int i = 0; i < draws.size(); i++) {
			Draw d = draws.get(i);
			transforms[i] = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose), WHITE, ZERO, d.pose);
			for (Part p : d.parts) {
				maxQuads = Math.max(maxQuads, p.quads());
				prepared.computeIfAbsent(p.type(), t -> t.prepare());
			}
		}
		if (maxQuads == 0) {
			return;
		}
		var sequential = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
		var indexBuffer = sequential.getBuffer(maxQuads * 6);
		var indexType = sequential.type();
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Object boundPipeline = null;
		Object boundType = null;
		try {
			for (int i = 0; i < draws.size(); i++) {
				Draw d = draws.get(i);
				for (Part p : d.parts) {
					var prep = prepared.get(p.type());
					var target = prep.outputTarget().getRenderTarget();
					if (pass == null || target != passTarget) {
						if (pass != null) {
							pass.close();
						}
						pass = encoder.createRenderPass(() -> "Velo text meshes", target.getColorTextureView(), java.util.Optional.empty(),
								target.useDepth ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty());
						com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
						if (prep.scissorState().enabled()) {
							var s = prep.scissorState();
							pass.enableScissor(s.x(), s.y(), s.width(), s.height());
						}
						pass.setIndexBuffer(indexBuffer, indexType);
						passTarget = target;
						boundPipeline = null;
						boundType = null;
					}
					if (boundPipeline != p.pipeline()) {
						pass.setPipeline(p.pipeline());
						boundPipeline = p.pipeline();
						boundType = null;
					}
					if (boundType != p.type()) {
						for (var texture : prep.textures()) {
							pass.bindTexture(texture.name(), texture.textureView(), texture.sampler());
						}
						boundType = p.type();
					}
					pass.setUniform("DynamicTransforms", transforms[i]);
					pass.setVertexBuffer(0, p.vertices().slice());
					pass.drawIndexed(p.quads() * 6, 1, 0, 0, 0);
				}
				drawnBlocks++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	// LevelExtractor.extractVisibleEntities HEAD: frozen displays the last frame never drew go
	public static void newFrozenFrame() {
		if (!FROZEN.isEmpty()) {
			recycle(FROZEN);
			FROZEN.clear();
		}
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (not the frozen ones, this frame's are already in)
	public static void dropLeftovers() {
		if (groupCounter == 0 && tagGroupCounter == 0) {
			return;
		}
		for (var draws : PENDING) {
			if (draws != null) {
				recycle(draws);
			}
		}
		PENDING.clear();
		groupCounter = 0;
		for (var draws : TAG_PENDING) {
			if (draws != null) {
				recycle(draws);
			}
		}
		TAG_PENDING.clear();
		TAKEN_TAGS.clear();
		tagGroupCounter = 0;
	}

	private static void recycle(java.util.ArrayList<Draw> draws) {
		for (Draw d : draws) {
			d.parts = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
	}

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void evict() {
		var it = ENTRIES.values().iterator();
		while (it.hasNext()) {
			Entry e = it.next();
			if (e.stale || frameNanos - e.lastNanos > UNUSED_NANOS) {
				close(e);
				it.remove();
			}
		}
	}

	private static void close(Entry e) {
		e.dead = true;
		if (e.parts != null) {
			for (Part p : e.parts) {
				p.vertices().close();
			}
		}
	}

	// ---------------------------------------------------------------- pipelines: vanilla's world text pipelines, pose on the GPU

	private static final java.util.IdentityHashMap<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS =
			new java.util.IdentityHashMap<>();

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline vanilla) {
		if (TWINS.containsKey(vanilla)) {
			return TWINS.get(vanilla);
		}
		com.mojang.blaze3d.pipeline.RenderPipeline twin = null;
		String shader = vanilla.getVertexShader().toString();
		String mesh = "minecraft:core/text".equals(shader) ? "core/text_mesh"
				: "minecraft:core/text_background".equals(shader) ? "core/text_background_mesh" : null;
		var defines = vanilla.getShaderDefines();
		// only the plain world text pipelines: flags we know, no valued defines, not the GUI ones
		boolean known = mesh != null && defines.values().isEmpty() && !defines.flags().contains("IS_GUI")
				&& java.util.Set.of("IS_SEE_THROUGH", "IS_GRAYSCALE").containsAll(defines.flags())
				&& vanilla.getLocation().getNamespace().equals("minecraft") && !vanilla.getLocation().getPath().startsWith("pipeline/gui");
		if (known) {
			var builder = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
					.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", vanilla.getLocation().getPath() + "_mesh"))
					.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", mesh))
					.withFragmentShader(vanilla.getFragmentShader())
					.withPolygonMode(vanilla.getPolygonMode())
					.withCull(vanilla.isCull())
					.withPrimitiveTopology(vanilla.getPrimitiveTopology());
			for (String flag : defines.flags()) {
				builder.withShaderDefine(flag);
			}
			for (var layout : vanilla.getBindGroupLayouts()) {
				builder.withBindGroupLayout(layout);
			}
			var colors = vanilla.getColorTargetStates();
			for (int i = 0; i < colors.length; i++) {
				if (colors[i] != null) {
					builder.withColorTargetState(i, colors[i]);
				} else {
					builder.withUnusedColorTargetState(i);
				}
			}
			builder.withDepthStencilState(java.util.Optional.ofNullable(vanilla.getDepthStencilState()));
			var formats = vanilla.getVertexFormatBindings();
			for (int i = 0; i < formats.length; i++) {
				if (formats[i] != null) {
					builder.withVertexBinding(i, formats[i]);
				}
			}
			twin = builder.build();
		}
		TWINS.put(vanilla, twin);
		return twin;
	}

	// A resource pack with its own core/text shaders (special effects in hologram text) keeps vanilla's path.
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/text.vsh", "shaders/core/text.fsh", "shaders/core/text_background.vsh",
					"shaders/core/text_background.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				if (resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId())) {
					replaced = true;
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: a resource pack replaces core/text - text stays on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Compiled on world join: lazily, the first own name tag froze the game for ~0.4 s (shader compile inside the frame).
	public static void warm() {
		if (!usable()) {
			return;
		}
		try {
			for (var vanilla : net.minecraft.client.renderer.RenderPipelines.getStaticPipelines()) {
				var twin = twin(vanilla);
				if (twin != null) {
					com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(twin);
				}
			}
		} catch (Throwable t) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: warm-up skipped: {}", t.toString());
		}
	}
	// Resources reloaded: fonts (glyph atlases) and packs may have changed - start over.
	public static void clear() {
		for (Entry e : ENTRIES.values()) {
			close(e);
		}
		ENTRIES.clear();
		for (Entry e : TAG_ENTRIES.values()) {
			close(e);
		}
		TAG_ENTRIES.clear();
		for (var draws : TAG_PENDING) {
			if (draws != null) {
				recycle(draws);
			}
		}
		TAG_PENDING.clear();
		TAKEN_TAGS.clear();
		tagGroupCounter = 0;
		packShaders = null;
		recycle(FROZEN);
		FROZEN.clear();
		for (var draws : PENDING) {
			if (draws != null) {
				recycle(draws);
			}
		}
		PENDING.clear();
		groupCounter = 0;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("labels", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU text failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.3 && <26.4 {
	/*// (Content.Tex\u0074 is the Text content record - spelled so the build's Yarn->Mojmap "Text" rename leaves it alone.)
	// 26.3 (renderpearl): name tags are text submits here too, so one path covers holograms and names. Blocks are taken
	// while vanilla prepares the frame, their uniforms written when it is done preparing (no pass may be open for that),
	// and drawn into the pass vanilla hands each text group, right after that group. With Improved Transparency on
	// (order-independent transparency stages) text stays on vanilla's path.
	private static volatile boolean failed;
	private static Boolean packShaders;
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final int BUILDS_PER_FRAME = 48;
	private static final int MAX_MESHES = 4096;
	private static final long UNUSED_NANOS = 30_000_000_000L;
	// a block seen only once (a name or counter that changes every frame) is dropped after this
	private static final long UNSEEN_NANOS = 1_000_000_000L;

	private record Line(net.minecraft.util.FormattedCharSequence string, float x, float y, int color, boolean shadow,
			net.minecraft.client.gui.Font.DisplayMode mode, int light, int background) {

		static Line of(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
			var t = (net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Tex\u0074) s.content();
			return new Line(t.string(), t.x(), t.y(), t.color(), t.dropShadow(), s.displayMode(), s.lightCoords(), t.backgroundColor());
		}

		boolean same(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
			var t = (net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Tex\u0074) s.content();
			return t.string() == string && t.x() == x && t.y() == y && t.color() == color && t.dropShadow() == shadow
					&& s.displayMode() == mode && s.lightCoords() == light && t.backgroundColor() == background;
		}

		static int hash(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
			var t = (net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Tex\u0074) s.content();
			int h = System.identityHashCode(t.string());
			h = h * 31 + Float.floatToIntBits(t.x());
			h = h * 31 + Float.floatToIntBits(t.y());
			h = h * 31 + t.color();
			h = h * 31 + (t.dropShadow() ? 1 : 0);
			h = h * 31 + s.displayMode().ordinal();
			h = h * 31 + s.lightCoords();
			return h * 31 + t.backgroundColor();
		}
	}

	// plain text only: outlined (glowing sign) text and lone backgrounds keep vanilla's path
	private static boolean plain(net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit s) {
		return s.content() instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Tex\u0074 t && t.outlineColor() == 0;
	}

	private static final class Key {
		final Line[] lines;
		final int hash;

		Key(Line[] lines, int hash) {
			this.lines = lines;
			this.hash = hash;
		}

		@Override
		public boolean equals(Object o) {
			if (o instanceof Probe p) {
				return p.equals(this);
			}
			return o instanceof Key k && java.util.Arrays.equals(k.lines, lines);
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	private static final class Probe {
		java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits;
		int from;
		int to;
		int hash;

		@Override
		public boolean equals(Object o) {
			if (!(o instanceof Key k) || k.lines.length != to - from) {
				return false;
			}
			for (int i = from; i < to; i++) {
				if (!k.lines[i - from].same(submits.get(i))) {
					return false;
				}
			}
			return true;
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	private record Part(net.minecraft.client.renderer.rendertype.RenderType type, com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,
			com.mojang.renderpearl.api.buffers.GpuBuffer vertices, int quads) {
	}

	private static final class Entry {
		Part[] parts; // null: seen once, not built yet
		long lastFrame;
		long lastNanos;
		boolean dead; // buffers closed
	}

	private static final Part[] UNSUPPORTED = new Part[0];
	private static final Part[] NOTHING = new Part[0];
	private static final java.util.HashMap<Object, Entry> ENTRIES = new java.util.HashMap<>();
	private static final Probe PROBE = new Probe();

	private static final class Draw {
		Part[] parts;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		float distance;
		// equal distances (displays stacked at one spot: a background panel and its text) keep one order every frame: the
		// entity id for frozen displays, the submit order otherwise - a list order that changed made them swap (flicker)
		int order;
		com.mojang.renderpearl.api.buffers.GpuBufferSlice transforms;
	}

	private static final java.util.ArrayList<java.util.ArrayList<Draw>> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> PREPARED =
			new java.util.IdentityHashMap<>();
	private static com.mojang.renderpearl.api.buffers.GpuBuffer sequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType sequentialType;
	private static Object recording;
	private static Object owner;
	private static int prepDepth;
	private static int groupCounter;
	private static long frame;
	private static long frameNanos;
	private static int buildsLeft;
	private static long lastEvict;
	private static long lastLog;
	private static int drawnBlocks, builtBlocks, vanillaSubmits;

	private static final org.joml.Matrix4f IDENTITY = new org.joml.Matrix4f();

	private static boolean usable() {
		return ON && !failed && PerformanceBoostModule.turbo && GpuMeshesModule.active
				&& net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities == null
				&& !net.veloclient.velo.client.util.IrisPack.inUse()
				&& !net.minecraft.client.Minecraft.getInstance().gameRenderer.useImprovedTransparency() && !packShaders();
	}

	public static void beginPrepare(Object context) {
		prepDepth++;
		if (prepDepth == 1) {
			recycleAll();
			recording = context;
			owner = null;
			groupCounter = 0;
			frame++;
			frameNanos = System.nanoTime();
			buildsLeft = BUILDS_PER_FRAME;
		}
	}

	// TextFeatureRenderer.buildGroup, before vanilla: returns what vanilla still has to write (all of it when off).
	public static java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> take(net.minecraft.client.gui.Font font,
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits) {
		int group = groupCounter++;
		if (submits.isEmpty() || recording == null || prepDepth != 1 || !usable()) {
			return submits;
		}
		try {
			int n = submits.size();
			java.util.ArrayList<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> rest = null;
			java.util.ArrayList<Draw> draws = null;
			int from = 0;
			while (from < n) {
				var first = submits.get(from);
				int to = from + 1;
				Part[] parts = null;
				if (plain(first)) {
					while (to < n && plain(submits.get(to)) && submits.get(to).pose().equals(first.pose())) {
						to++;
					}
					parts = lookup(font, submits, from, to);
				}
				if (parts != null && parts != UNSUPPORTED) {
					if (rest == null) {
						rest = new java.util.ArrayList<>(n);
						for (int i = 0; i < from; i++) {
							rest.add(submits.get(i));
						}
					}
					if (parts != NOTHING) {
						if (draws == null) {
							draws = new java.util.ArrayList<>();
						}
						Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
						d.parts = parts;
						d.pose.set(first.pose());
						d.distance = d.pose.m30() * d.pose.m30() + d.pose.m31() * d.pose.m31() + d.pose.m32() * d.pose.m32();
						d.order = draws.size();
						draws.add(d);
					}
				} else if (rest != null) {
					for (int i = from; i < to; i++) {
						rest.add(submits.get(i));
					}
				}
				from = to;
			}
			if (draws != null) {
				while (PENDING.size() <= group) {
					PENDING.add(null);
				}
				PENDING.set(group, draws);
			}
			if (PROFILE) {
				vanillaSubmits += rest == null ? n : rest.size();
			}
			return rest == null ? submits : rest;
		} catch (Throwable t) {
			fail(t);
			return submits;
		}
	}

	private static Part[] lookup(net.minecraft.client.gui.Font font, java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits,
			int from, int to) {
		int hash = 1;
		for (int i = from; i < to; i++) {
			hash = hash * 31 + Line.hash(submits.get(i));
		}
		PROBE.submits = submits;
		PROBE.from = from;
		PROBE.to = to;
		PROBE.hash = hash;
		Entry e = ENTRIES.get(PROBE);
		PROBE.submits = null;
		if (e == null) {
			if (ENTRIES.size() >= MAX_MESHES) {
				return null;
			}
			Line[] lines = new Line[to - from];
			for (int i = from; i < to; i++) {
				lines[i - from] = Line.of(submits.get(i));
			}
			e = new Entry();
			e.lastFrame = frame;
			e.lastNanos = frameNanos;
			ENTRIES.put(new Key(lines, hash), e);
			return null;
		}
		if (e.parts == null) {
			// vanilla prepares several feature frames per game frame (hand, GUI): "seen again soon" instead of "next frame"
			if (frameNanos - e.lastNanos > 250_000_000L || e.lastFrame == frame) {
				e.lastFrame = frame;
				e.lastNanos = frameNanos;
				return null;
			}
			if (buildsLeft <= 0) {
				return null;
			}
			buildsLeft--;
			e.parts = build(font, submits, from, to);
			builtBlocks++;
		}
		e.lastFrame = frame;
		e.lastNanos = frameNanos;
		return e.parts;
	}

	private static final class Collector implements net.minecraft.client.gui.Font.GlyphVisitor {
		final java.util.LinkedHashMap<net.minecraft.client.renderer.rendertype.RenderType, com.mojang.blaze3d.vertex.BufferBuilder> builders =
				new java.util.LinkedHashMap<>();
		final java.util.ArrayList<com.mojang.blaze3d.vertex.ByteBufferBuilder> memory = new java.util.ArrayList<>();
		net.minecraft.client.gui.Font.DisplayMode mode;
		int light;
		boolean unsupported;

		@Override
		public void acceptRenderable(net.minecraft.client.gui.font.TextRenderable renderable) {
			var type = renderable.renderType(mode);
			var builder = builders.get(type);
			if (builder == null) {
				if (twin(type.pipeline(), type.format()) == null || type.primitiveTopology() != com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS) {
					unsupported = true;
					return;
				}
				var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096);
				memory.add(bytes);
				builder = new com.mojang.blaze3d.vertex.BufferBuilder(bytes, com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS, type.format());
				builders.put(type, builder);
			}
			renderable.render(IDENTITY, builder, light, false);
		}
	}

	private static Part[] build(net.minecraft.client.gui.Font font, java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits,
			int from, int to) {
		for (int i = from; i < to; i++) {
			var t = (net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Tex\u0074) submits.get(i).content();
			// obfuscated letters change every frame; player heads ({player:...}) depend on a skin that may still load
			if (!t.string().accept((index, style, codePoint) -> !style.isObfuscated()
					&& !(style.getFont() instanceof net.minecraft.network.chat.FontDescription.PlayerSprite))) {
				return UNSUPPORTED;
			}
		}
		Collector c = new Collector();
		try {
			for (int i = from; i < to; i++) {
				var s = submits.get(i);
				var t = (net.minecraft.client.renderer.feature.TextFeatureRenderer.Content.Tex\u0074) s.content();
				c.mode = s.displayMode();
				c.light = s.lightCoords();
				font.prepareText(t.string(), t.x(), t.y(), t.color(), t.dropShadow(), false, t.backgroundColor()).visit(c);
				if (c.unsupported) {
					return UNSUPPORTED;
				}
			}
			return parts(c);
		} finally {
			for (var bytes : c.memory) {
				bytes.close();
			}
		}
	}

	private static Part[] parts(Collector c) {
		java.util.ArrayList<Part> parts = new java.util.ArrayList<>();
		for (var e : c.builders.entrySet()) {
			try (var data = e.getValue().build()) {
				if (data == null) {
					continue;
				}
				int vertices = data.drawState().vertexCount();
				var buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo text mesh",
						com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
				parts.add(new Part(e.getKey(), twin(e.getKey().pipeline(), e.getKey().format()), buffer, vertices / 4));
			}
		}
		return parts.isEmpty() ? NOTHING : parts.toArray(new Part[0]);
	}

	// ---------------------------------------------------------------- Velo static displays: frozen text displays

	// A frozen display's meshes: its background's entry and its lines', drawn in that order.
	private static final class Frozen {
		Entry[] entries;
		Part[] parts;
	}

	private record Background(net.minecraft.client.gui.Font.DisplayMode mode, int color, int light, float x0, float y0, float x1, float y1) {
	}

	// this frame's frozen displays (added while vanilla extracts the level), drawn at the end of its translucent features
	private static final java.util.ArrayList<Draw> FROZEN = new java.util.ArrayList<>();
	private static final java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> FROZEN_PREPARED =
			new java.util.IdentityHashMap<>();
	private static Object frozenStorage; // the level storage whose frame FROZEN was prepared for (null: not prepared)
	private static com.mojang.renderpearl.api.buffers.GpuBuffer frozenSequential;
	private static com.mojang.renderpearl.api.pipeline.IndexType frozenSequentialType;

	public static boolean frozenUsable() {
		return usable();
	}

	public static Object line(net.minecraft.util.FormattedCharSequence string, float x, float y, int color, boolean shadow,
			net.minecraft.client.gui.Font.DisplayMode mode, int light, int background) {
		return new Line(string, x, y, color, shadow, mode, light, background);
	}

	// The meshes of a recorded text display: its lines (built by take() once vanilla drew them again soon after) and its
	// background (built here). Null while something isn't built (yet) or can't be.
	public static Object resolve(Object[] lineObjects, Object bgObject, float[] bg, int bgColor, int bgLight) {
		if (!usable()) {
			return null;
		}
		try {
			java.util.ArrayList<Entry> entries = new java.util.ArrayList<>(2);
			if (bgObject instanceof net.minecraft.client.gui.Font.DisplayMode mode) {
				var key = new Background(mode, bgColor, bgLight, bg[0], bg[1], bg[2], bg[3]);
				Entry e = ENTRIES.get(key);
				if (e == null) {
					if (ENTRIES.size() >= MAX_MESHES || buildsLeft <= 0) {
						return null;
					}
					buildsLeft--;
					e = new Entry();
					e.parts = buildBackground(key);
					e.lastFrame = frame;
					e.lastNanos = frameNanos;
					ENTRIES.put(key, e);
				}
				if (e.parts == null || e.parts == UNSUPPORTED) {
					return null;
				}
				entries.add(e);
			}
			if (lineObjects.length > 0) {
				Line[] lines = new Line[lineObjects.length];
				int hash = 1;
				for (int i = 0; i < lines.length; i++) {
					lines[i] = (Line) lineObjects[i];
					hash = hash * 31 + lineHash(lines[i]);
				}
				Entry e = ENTRIES.get(new Key(lines, hash));
				if (e == null || e.parts == null || e.parts == UNSUPPORTED) {
					return null;
				}
				entries.add(e);
			}
			Frozen f = new Frozen();
			f.entries = entries.toArray(new Entry[0]);
			java.util.ArrayList<Part> parts = new java.util.ArrayList<>();
			for (Entry e : f.entries) {
				java.util.Collections.addAll(parts, e.parts);
			}
			f.parts = parts.toArray(new Part[0]);
			return f;
		} catch (Throwable t) {
			fail(t);
			return null;
		}
	}

	// the same as Line.hash(submit) for a recorded line
	private static int lineHash(Line l) {
		int h = System.identityHashCode(l.string());
		h = h * 31 + Float.floatToIntBits(l.x());
		h = h * 31 + Float.floatToIntBits(l.y());
		h = h * 31 + l.color();
		h = h * 31 + (l.shadow() ? 1 : 0);
		h = h * 31 + l.mode().ordinal();
		h = h * 31 + l.light();
		return h * 31 + l.background();
	}

	// vanilla's background (TextFeatureRenderer: Font.prepareBackground, written like a glyph)
	private static Part[] buildBackground(Background b) {
		Collector c = new Collector();
		try {
			c.mode = b.mode();
			c.light = b.light();
			c.acceptRenderable(net.minecraft.client.Minecraft.getInstance().font.prepareBackground(b.x0(), b.y0(), b.x1(), b.y1(), b.color()));
			return c.unsupported ? UNSUPPORTED : parts(c);
		} finally {
			for (var bytes : c.memory) {
				bytes.close();
			}
		}
	}

	// A resolved frozen display, drawn this frame with this (camera-relative) pose. False: its meshes are gone.
	public static boolean drawFrozen(Object handle, org.joml.Matrix4f pose, int order) {
		if (!(handle instanceof Frozen f) || failed) {
			return false;
		}
		for (Entry e : f.entries) {
			if (e.dead) {
				return false;
			}
		}
		long now = System.nanoTime();
		for (Entry e : f.entries) {
			e.lastFrame = frame;
			e.lastNanos = now;
		}
		if (f.parts.length == 0) {
			return true;
		}
		if (frozenStorage != null) {
			// a frame that was prepared but never drawn: start over
			recycle(FROZEN);
			FROZEN_PREPARED.clear();
			frozenStorage = null;
		}
		Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
		d.parts = f.parts;
		d.pose.set(pose);
		d.distance = pose.m30() * pose.m30() + pose.m31() * pose.m31() + pose.m32() * pose.m32();
		d.order = order;
		FROZEN.add(d);
		return true;
	}

	// the level's frame is prepared (no pass open): the frozen displays' transforms, render types and indices. The most
	// quads of one part (0: nothing to draw).
	private static int prepareFrozen(Object storage, net.minecraft.client.renderer.DynamicGpuData uniforms, org.joml.Matrix4f view) {
		if (FROZEN.isEmpty() || frozenStorage != null || storage != ((net.veloclient.velo.client.mixin.TurboLevelStorageAccessor)
				net.minecraft.client.Minecraft.getInstance().levelRenderer).velo$submitNodeStorage()) {
			return 0;
		}
		var white = new org.joml.Vector4f(1f, 1f, 1f, 1f);
		var zero = new org.joml.Vector3f();
		int maxQuads = 0;
		FROZEN_PREPARED.clear();
		FROZEN.sort((a, b) -> a.distance != b.distance ? Float.compare(b.distance, a.distance) : Integer.compare(a.order, b.order)); // far to near
		for (Draw d : FROZEN) {
			d.transforms = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose), white, zero, new org.joml.Matrix4f(d.pose));
			for (Part p : d.parts) {
				maxQuads = Math.max(maxQuads, p.quads());
				if (!FROZEN_PREPARED.containsKey(p.type())) {
					FROZEN_PREPARED.put(p.type(), p.type().prepare());
				}
				com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(p.pipeline());
			}
		}
		var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		frozenSequential = indices.getBuffer(Math.max(1, maxQuads) * 6);
		frozenSequentialType = indices.type();
		frozenStorage = storage;
		return maxQuads;
	}

	// a new level extraction: whatever the last one left undrawn (its frame never prepared or executed) goes
	public static void newFrozenFrame() {
		if (!FROZEN.isEmpty()) {
			recycle(FROZEN);
		}
		FROZEN_PREPARED.clear();
		frozenStorage = null;
	}

	// PreparedFrame.executeTranslucent TAIL: the frozen displays, into the pass vanilla drew its translucent features into.
	public static void drawFrozenInto(Object storage, com.mojang.renderpearl.api.commands.RenderPass pass) {
		if (frozenStorage == null || storage != frozenStorage) {
			return;
		}
		frozenStorage = null;
		try {
			if (!failed && frozenSequential != null) {
				drawList(FROZEN, FROZEN_PREPARED, pass, frozenSequential, frozenSequentialType);
			}
		} catch (Throwable t) {
			fail(t);
		}
		recycle(FROZEN);
		FROZEN_PREPARED.clear();
	}

	// Vanilla finished preparing: render types prepared and transforms written now, while no pass is open.
	public static void endPrepare(Object context, Object storage) {
		prepDepth = Math.max(0, prepDepth - 1);
		if (context != recording) {
			if (!FROZEN.isEmpty() && frozenStorage == null) {
				try {
					prepareFrozen(storage, com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms(),
							com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy());
				} catch (Throwable t) {
					fail(t);
				}
			}
			return;
		}
		recording = null;
		boolean any = false;
		for (var draws : PENDING) {
			if (draws != null && !draws.isEmpty()) {
				any = true;
				break;
			}
		}
		try {
			var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
			var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
			int frozenQuads = prepareFrozen(storage, uniforms, view);
			if (!any) {
				return;
			}
			var white = new org.joml.Vector4f(1f, 1f, 1f, 1f);
			var zero = new org.joml.Vector3f();
			int maxQuads = frozenQuads;
			PREPARED.clear();
			for (var draws : PENDING) {
				if (draws == null) {
					continue;
				}
				draws.sort((a, b) -> a.distance != b.distance ? Float.compare(b.distance, a.distance) : Integer.compare(a.order, b.order)); // far to near
				for (Draw d : draws) {
					d.transforms = uniforms.writeTransform(new org.joml.Matrix4f(view).mul(d.pose), white, zero, new org.joml.Matrix4f(d.pose));
					for (Part p : d.parts) {
						maxQuads = Math.max(maxQuads, p.quads());
						if (!PREPARED.containsKey(p.type())) {
							PREPARED.put(p.type(), p.type().prepare());
						}
						com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(p.pipeline()); // compiled outside the pass
					}
				}
			}
			var indices = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
			sequential = indices.getBuffer(Math.max(1, maxQuads) * 6);
			sequentialType = indices.type();
			if (frozenQuads > 0) {
				frozenSequential = sequential; // the larger request: the buffer both use
				frozenSequentialType = sequentialType;
			}
			owner = context;
		} catch (Throwable t) {
			fail(t);
			recycleAll();
		}
	}

	// TextFeatureRenderer.executeGroup TAIL: this group's meshes, into the pass vanilla just drew the group into.
	public static void draw(Object context, net.minecraft.client.renderer.oit.OitStage stage, com.mojang.renderpearl.api.commands.RenderPass pass,
			int group) {
		if (context != owner || owner == null || failed || group >= PENDING.size()) {
			return;
		}
		var draws = PENDING.get(group);
		if (draws == null || draws.isEmpty()) {
			return;
		}
		try {
			drawList(draws, PREPARED, pass, sequential, sequentialType);
		} catch (Throwable t) {
			fail(t);
		}
		recycle(draws);
		PENDING.set(group, null);
	}

	private static void drawList(java.util.ArrayList<Draw> draws,
			java.util.IdentityHashMap<net.minecraft.client.renderer.rendertype.RenderType, net.minecraft.client.renderer.rendertype.PreparedRenderType> prepared,
			com.mojang.renderpearl.api.commands.RenderPass pass, com.mojang.renderpearl.api.buffers.GpuBuffer indexBuffer,
			com.mojang.renderpearl.api.pipeline.IndexType indexType) {
		{
			Object bound = null;
			Object boundType = null;
			pass.setIndexBuffer(indexBuffer, indexType);
			com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
			for (Draw d : draws) {
				for (Part p : d.parts) {
					var prep = prepared.get(p.type());
					if (bound != p.pipeline()) {
						pass.setPipeline(com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(p.pipeline()));
						bound = p.pipeline();
						boundType = null;
					}
					if (boundType != p.type()) {
						var scissor = prep.scissorState();
						if (scissor.enabled()) {
							pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
						}
						for (var texture : prep.textures()) {
							pass.setUniform(texture.name(), texture.textureView(), texture.sampler());
						}
						boundType = p.type();
					}
					pass.setUniform("DynamicTransforms", d.transforms);
					pass.setVertexBuffer(0, p.vertices().slice());
					pass.drawIndexed(p.quads() * 6, 1, 0, 0, 0);
				}
				drawnBlocks++;
			}
		}
	}

	public static void finish(Object context) {
		if (context != owner && owner != null) {
			return;
		}
		owner = null;
		recycleAll();
		if (frame - lastEvict >= 256) {
			lastEvict = frame;
			var it = ENTRIES.values().iterator();
			while (it.hasNext()) {
				Entry e = it.next();
				long unused = frameNanos - e.lastNanos;
				if (unused > UNUSED_NANOS || e.parts == null && unused > UNSEEN_NANOS) {
					close(e);
					it.remove();
				}
			}
		}
		if (PROFILE && System.nanoTime() - lastLog > 10_000_000_000L) {
			lastLog = System.nanoTime();
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: {} blocks drawn, {} built, {} kept, {} submits on vanilla's path, failed {}",
					drawnBlocks, builtBlocks, ENTRIES.size(), vanillaSubmits, failed);
			drawnBlocks = 0;
			builtBlocks = 0;
			vanillaSubmits = 0;
		}
	}

	private static void recycle(java.util.ArrayList<Draw> draws) {
		for (Draw d : draws) {
			d.parts = null;
			d.transforms = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		draws.clear();
	}

	private static void recycleAll() {
		for (var draws : PENDING) {
			if (draws != null) {
				recycle(draws);
			}
		}
		PENDING.clear();
		PREPARED.clear();
	}

	private static void close(Entry e) {
		e.dead = true;
		if (e.parts != null) {
			for (Part p : e.parts) {
				p.vertices().close();
			}
		}
	}

	private static final java.util.IdentityHashMap<com.mojang.renderpearl.api.pipeline.RenderPipeline, com.mojang.renderpearl.api.pipeline.RenderPipeline> TWINS =
			new java.util.IdentityHashMap<>();

	// vanilla's world text pipelines with the pose applied by the vertex shader; null = not one we know
	private static com.mojang.renderpearl.api.pipeline.RenderPipeline twin(com.mojang.renderpearl.api.pipeline.RenderPipeline v,
			com.mojang.renderpearl.api.vertex.VertexFormat format) {
		if (TWINS.containsKey(v)) {
			return TWINS.get(v);
		}
		com.mojang.renderpearl.api.pipeline.RenderPipeline made = null;
		var shaders = v.getShaders();
		var vertex = shaders.get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX);
		var defines = v.getShaderDefines();
		boolean known = vertex != null && "minecraft:core/text".equals(vertex.toString()) && defines.values().isEmpty()
				&& !defines.flags().contains("IS_GUI") && java.util.Set.of("IS_SEE_THROUGH", "IS_GRAYSCALE").containsAll(defines.flags())
				&& v.getLocation().getNamespace().equals("minecraft") && !v.getLocation().getPath().startsWith("pipeline/gui");
		if (known) {
			var b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
					.withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", v.getLocation().getPath() + "_mesh"))
					.withVertexShader(net.minecraft.resources.Identifier.fromNamespaceAndPath("velo-client", "core/text_mesh_rp"))
					.withFragmentShader(shaders.get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT));
			for (String flag : defines.flags()) {
				b.withShaderDefine(flag);
			}
			for (var layout : v.getBindGroupLayouts()) {
				b.withBindGroupLayout(layout);
			}
			var targets = v.getColorTargetStates();
			for (int i = 0; i < targets.size(); i++) {
				if (targets.get(i) != null) {
					b.withColorTargetState(i, targets.get(i));
				} else {
					b.withUnusedColorTargetState(i);
				}
			}
			b.withDepthStencilState(java.util.Optional.ofNullable(v.getDepthStencilState()));
			b.withPolygonMode(v.getPolygonMode());
			b.withCull(v.isCull());
			if (v.pushConstantSize() > 0) {
				b.withPushConstantSize(v.pushConstantSize());
			}
			var bindings = v.getVertexFormatBindings();
			if (bindings.isEmpty()) {
				b.withVertexBinding(0, format);
			} else {
				for (int i = 0; i < bindings.size(); i++) {
					b.withVertexBinding(i, bindings.get(i));
				}
			}
			b.withPrimitiveTopology(v.getPrimitiveTopology());
			made = b.build();
			if (com.mojang.blaze3d.systems.RenderSystem.getCompiledPipelineNullable(made) == null) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: no mesh pipeline for {}", v.getLocation());
				made = null;
			}
		}
		TWINS.put(v, made);
		return made;
	}

	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.Minecraft.getInstance().getResourceManager();
			boolean replaced = false;
			for (String file : new String[] {"shaders/core/text.vsh", "shaders/core/text.fsh"}) {
				var resource = manager.getResource(net.minecraft.resources.Identifier.withDefaultNamespace(file));
				replaced |= resource.isPresent() && !"vanilla".equals(resource.get().sourcePackId());
			}
			packShaders = replaced;
		}
		return packShaders;
	}

	// Compiled on world join: lazily, the first own name tag froze the game for ~0.4 s (shader compile inside the frame).
	public static void warm() {
		if (!usable()) {
			return;
		}
		try {
			var font = net.minecraft.resources.Identifier.withDefaultNamespace("missingno");
			for (var type : new net.minecraft.client.renderer.rendertype.RenderType[] {
					net.minecraft.client.renderer.rendertype.RenderTypes.text(font),
					net.minecraft.client.renderer.rendertype.RenderTypes.textSeeThrough(font),
					net.minecraft.client.renderer.rendertype.RenderTypes.textPolygonOffset(font)}) {
				twin(type.pipeline(), type.format());
			}
		} catch (Throwable t) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: warm-up skipped: {}", t.toString());
		}
	}
	public static void clear() {
		recycleAll();
		recycle(FROZEN);
		FROZEN_PREPARED.clear();
		frozenStorage = null;
		for (Entry e : ENTRIES.values()) {
			close(e);
		}
		ENTRIES.clear();
		TWINS.clear();
		packShaders = null;
		owner = null;
		recording = null;
		prepDepth = 0;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("labels", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU text failed - back to the normal path for this session", t);
		}
	}
	*///?} else if >=26.4 {
	/*// 26.4: the text mesh draw is not ported (pipelines compile per subpass there) - everything stays on vanilla's path
	public static void beginPrepare(Object context) {
	}

	public static java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> take(net.minecraft.client.gui.Font font,
			java.util.List<net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit> submits) {
		return submits;
	}

	public static boolean frozenUsable() {
		return false;
	}

	public static Object line(net.minecraft.util.FormattedCharSequence string, float x, float y, int color, boolean shadow,
			net.minecraft.client.gui.Font.DisplayMode mode, int light, int background) {
		return null;
	}

	public static Object resolve(Object[] lineObjects, Object bgObject, float[] bg, int bgColor, int bgLight) {
		return null;
	}

	public static boolean drawFrozen(Object handle, org.joml.Matrix4f pose, int order) {
		return false;
	}

	public static void newFrozenFrame() {
	}

	public static void drawFrozenInto(Object storage, Object pass) {
	}

	public static void endPrepare(Object context, Object storage) {
	}

	public static void draw(Object context, Object stage, Object pass, int index) {
	}

	public static void finish(Object context) {
	}

	public static void warm() {
	}
	public static void clear() {
	}
	*///?} else if >=1.21.11 && <26.1 {
	// 1.21.11 (Yarn): text commands are written by TextCommandRenderer into the entity buffers every frame. A block - the
	// consecutive commands with one pose (a text display's lines, a sign side) - seen on two frames in a row gets a mesh
	// (vanilla's own glyph writer, in the block's space, one buffer per render layer); TextCommandRenderer then skips it
	// and it is drawn when the dispatcher is done (RenderDispatcher.render TAIL), far to near, with
	// TextureMat = pose, ModelViewMat = view (velo-client:core/gpu_text_1211: vanilla's text vertex shaders with the pose on the GPU,
	// vanilla's fragment shaders and pipeline state). Name labels and outlined (glowing sign) text stay on vanilla's path.
	private static volatile boolean failed;
	private static Boolean packShaders;
	private static Boolean allowed;
	private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final int BUILDS_PER_FRAME = 48;
	private static final int MAX_MESHES = 4096;
	private static final long UNUSED_NANOS = 30_000_000_000L;
	// a block seen only once (a counter that changes every frame) is dropped after this
	private static final long UNSEEN_NANOS = 1_000_000_000L;
	private static final long HEAD_CHECK_NANOS = 1_000_000_000L;

	private record Line(net.minecraft.text.OrderedText string, float x, float y, int color, boolean shadow,
			net.minecraft.client.font.TextRenderer.TextLayerType mode, int light, int background) {

		static Line of(net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand s) {
			return new Line(s.text(), s.x(), s.y(), s.color(), s.dropShadow(), s.layerType(), s.lightCoords(), s.backgroundColor());
		}

		// identity for the text: displays and signs keep their split lines; equal text in a new object is a new key
		boolean same(net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand s) {
			return s.text() == string && s.x() == x && s.y() == y && s.color() == color && s.dropShadow() == shadow
					&& s.layerType() == mode && s.lightCoords() == light && s.backgroundColor() == background;
		}

		static int hash(net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand s) {
			return hash(s.text(), s.x(), s.y(), s.color(), s.dropShadow(), s.layerType(), s.lightCoords(), s.backgroundColor());
		}

		static int hash(net.minecraft.text.OrderedText string, float x, float y, int color, boolean shadow,
				net.minecraft.client.font.TextRenderer.TextLayerType mode, int light, int background) {
			int h = System.identityHashCode(string);
			h = h * 31 + Float.floatToIntBits(x);
			h = h * 31 + Float.floatToIntBits(y);
			h = h * 31 + color;
			h = h * 31 + (shadow ? 1 : 0);
			h = h * 31 + mode.ordinal();
			h = h * 31 + light;
			return h * 31 + background;
		}

		// the text is compared by identity, like same() (OrderedText has no value equality)
		@Override
		public boolean equals(Object o) {
			return o instanceof Line l && l.string == string && l.x == x && l.y == y && l.color == color && l.shadow == shadow
					&& l.mode == mode && l.light == light && l.background == background;
		}

		@Override
		public int hashCode() {
			return hash(string, x, y, color, shadow, mode, light, background);
		}
	}

	private static final class Key {
		final Line[] lines;
		final int hash;

		Key(Line[] lines, int hash) {
			this.lines = lines;
			this.hash = hash;
		}

		@Override
		public boolean equals(Object o) {
			if (o instanceof Probe p) {
				return p.equals(this);
			}
			return o instanceof Key k && java.util.Arrays.equals(k.lines, lines);
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	// lookup without allocating a key: the commands [from, to)
	private static final class Probe {
		java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> commands;
		int from;
		int to;
		int hash;

		@Override
		public boolean equals(Object o) {
			if (!(o instanceof Key k) || k.lines.length != to - from) {
				return false;
			}
			for (int i = from; i < to; i++) {
				if (!k.lines[i - from].same(commands.get(i))) {
					return false;
				}
			}
			return true;
		}

		@Override
		public int hashCode() {
			return hash;
		}
	}

	private record Part(net.minecraft.client.render.RenderLayer layer, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			com.mojang.blaze3d.buffers.GpuBuffer vertices, int quads) {
	}

	private static final class Entry {
		Part[] parts; // null: seen once, not built yet; UNSUPPORTED: stays on vanilla's path
		long lastFrame;
		long lastNanos;
		boolean dead;
		// player heads in the text: the layer (skin texture) each had when the mesh was built - a skin that loads later
		// makes the entry stale (vanilla draws it until evict() drops it, then it is built again)
		net.minecraft.client.font.TextDrawable[] heads;
		net.minecraft.client.font.TextRenderer.TextLayerType[] headModes;
		net.minecraft.client.render.RenderLayer[] headLayers;
		long headCheck;
		boolean stale;
	}

	private static final Part[] UNSUPPORTED = new Part[0];
	private static final Part[] NOTHING = new Part[0];
	private static final java.util.HashMap<Object, Entry> ENTRIES = new java.util.HashMap<>();
	private static final Probe PROBE = new Probe();

	private static final class Draw {
		Part[] parts;
		final org.joml.Matrix4f pose = new org.joml.Matrix4f();
		float distance;
		// equal distances (displays stacked at one spot: a background panel and its text) keep one order every frame: the
		// entity id for frozen displays, the submit order otherwise - a list order that changed made them swap (flicker)
		int order;
		com.mojang.blaze3d.buffers.GpuBufferSlice transform;
	}

	private static final java.util.ArrayList<Draw> PENDING = new java.util.ArrayList<>();
	private static final java.util.ArrayDeque<Draw> SPARE = new java.util.ArrayDeque<>();
	private static final java.util.BitSet TAKEN = new java.util.BitSet();
	private static boolean inDispatch;
	private static long frame;
	private static int buildsLeft;
	private static long frameNanos;
	private static long lastEvict;
	private static long lastLog;
	private static int outlined, waiting, unsupported, drawnBlocks, builtBlocks, vanillaCommands;

	private static final org.joml.Matrix4f IDENTITY = new org.joml.Matrix4f();
	private static final org.joml.Vector4f WHITE = new org.joml.Vector4f(1f, 1f, 1f, 1f);
	private static final org.joml.Vector3f ZERO = new org.joml.Vector3f();

	private static boolean usable() {
		return ON && !failed && PerformanceBoostModule.turbo && GpuMeshesModule.active
				&& net.veloclient.velo.client.modules.rendering.ShaderPackTerrain.entities == null
				&& !net.veloclient.velo.client.util.IrisPack.inUse() && !offscreen() && allowed() && !packShaders()
				&& com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread();
	}

	// TextCommandRenderer.render, the list it walks: returns what vanilla still has to write (all of it when off)
	public static java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> take(
			java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> commands) {
		if (commands.isEmpty() || !usable()) {
			return commands;
		}
		// the first text of a dispatch starts a frame (the dispatcher also runs for particles etc., without text)
		if (!inDispatch) {
			inDispatch = true;
			frame++;
			frameNanos = System.nanoTime();
			buildsLeft = BUILDS_PER_FRAME;
		}
		try {
			var font = net.minecraft.client.MinecraftClient.getInstance().textRenderer;
			int n = commands.size();
			TAKEN.clear();
			int from = 0;
			while (from < n) {
				var first = commands.get(from);
				int to = from + 1;
				while (to < n && commands.get(to).matricesEntry().equals(first.matricesEntry())) {
					to++;
				}
				Part[] parts = lookup(font, commands, from, to);
				if (parts != null && parts != UNSUPPORTED) {
					TAKEN.set(from, to);
					if (parts != NOTHING) {
						Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
						d.parts = parts;
						d.pose.set(first.matricesEntry());
						d.distance = d.pose.m30() * d.pose.m30() + d.pose.m31() * d.pose.m31() + d.pose.m32() * d.pose.m32();
						d.order = PENDING.size();
						PENDING.add(d);
					}
				}
				from = to;
			}
			if (TAKEN.isEmpty()) {
				if (PROFILE) {
					vanillaCommands += n;
				}
				return commands;
			}
			var rest = new java.util.ArrayList<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand>(n - TAKEN.cardinality());
			for (int i = TAKEN.nextClearBit(0); i < n; i = TAKEN.nextClearBit(i + 1)) {
				rest.add(commands.get(i));
			}
			if (PROFILE) {
				vanillaCommands += rest.size();
			}
			return rest;
		} catch (Throwable t) {
			fail(t);
			return commands;
		}
	}

	private static Part[] lookup(net.minecraft.client.font.TextRenderer font,
			java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> commands, int from, int to) {
		int hash = 1;
		for (int i = from; i < to; i++) {
			var s = commands.get(i);
			if (s.outlineColor() != 0) {
				if (PROFILE) {
					outlined++;
				}
				return null; // glowing sign text: vanilla's 8x outline path
			}
			hash = hash * 31 + Line.hash(s);
		}
		PROBE.commands = commands;
		PROBE.from = from;
		PROBE.to = to;
		PROBE.hash = hash;
		Entry e = ENTRIES.get(PROBE);
		PROBE.commands = null;
		if (e == null) {
			// first sight: remembered, vanilla draws it this frame (text that changes every frame never gets a mesh)
			if (PROFILE) {
				waiting++;
			}
			if (ENTRIES.size() >= MAX_MESHES) {
				return null;
			}
			Line[] lines = new Line[to - from];
			for (int i = from; i < to; i++) {
				lines[i - from] = Line.of(commands.get(i));
			}
			e = new Entry();
			e.lastFrame = frame;
			e.lastNanos = frameNanos;
			ENTRIES.put(new Key(lines, hash), e);
			return null;
		}
		if (e.parts == null) {
			if (e.lastFrame != frame - 1 && e.lastFrame != frame) {
				e.lastFrame = frame; // not two frames in a row: keep waiting
				e.lastNanos = frameNanos;
				if (PROFILE) {
					waiting++;
				}
				return null;
			}
			if (buildsLeft <= 0) {
				return null;
			}
			buildsLeft--;
			e.parts = build(font, commands, from, to, e);
			builtBlocks++;
		}
		if (!headsCurrent(e)) {
			return null;
		}
		e.lastFrame = frame;
		e.lastNanos = frameNanos;
		if (PROFILE && e.parts == UNSUPPORTED) {
			unsupported++;
		}
		return e.parts;
	}

	// false: a player head's skin changed since the mesh was built (marks the entry stale)
	private static boolean headsCurrent(Entry e) {
		if (e.stale) {
			return false;
		}
		if (e.heads == null || frameNanos - e.headCheck < HEAD_CHECK_NANOS) {
			return true;
		}
		e.headCheck = frameNanos;
		for (int i = 0; i < e.heads.length; i++) {
			if (e.heads[i].getRenderLayer(e.headModes[i]) != e.headLayers[i]) {
				e.stale = true;
				return false;
			}
		}
		return true;
	}

	// vanilla's GlyphDrawer.drawing(), writing into one builder per render layer
	private static final class Collector implements net.minecraft.client.font.TextRenderer.GlyphDrawer {
		final java.util.LinkedHashMap<net.minecraft.client.render.RenderLayer, net.minecraft.client.render.BufferBuilder> builders =
				new java.util.LinkedHashMap<>();
		final java.util.ArrayList<net.minecraft.client.util.BufferAllocator> memory = new java.util.ArrayList<>();
		net.minecraft.client.font.TextRenderer.TextLayerType mode;
		int light;
		boolean unsupported;
		boolean withHeads;
		final java.util.ArrayList<net.minecraft.client.font.TextDrawable> heads = new java.util.ArrayList<>();
		final java.util.ArrayList<net.minecraft.client.font.TextRenderer.TextLayerType> headModes = new java.util.ArrayList<>();
		final java.util.ArrayList<net.minecraft.client.render.RenderLayer> headLayers = new java.util.ArrayList<>();

		@Override
		public void drawGlyph(net.minecraft.client.font.TextDrawable.DrawnGlyphRect glyph) {
			accept(glyph);
		}

		@Override
		public void drawRectangle(net.minecraft.client.font.TextDrawable rect) {
			accept(rect);
		}

		private void accept(net.minecraft.client.font.TextDrawable drawable) {
			var layer = drawable.getRenderLayer(mode);
			var builder = builders.get(layer);
			if (builder == null) {
				if (layer.getDrawMode() != com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS || twin(layer.getRenderPipeline()) == null) {
					if (PROFILE && !unsupported) {
						net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: no mesh for render layer {}", layer);
					}
					unsupported = true;
					return;
				}
				var bytes = new net.minecraft.client.util.BufferAllocator(4096);
				memory.add(bytes);
				builder = new net.minecraft.client.render.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS, layer.getVertexFormat());
				builders.put(layer, builder);
			}
			if (withHeads && drawable instanceof net.minecraft.client.font.DrawnSpriteGlyph) {
				heads.add(drawable);
				headModes.add(mode);
				headLayers.add(layer);
			}
			drawable.render(IDENTITY, builder, light, false);
		}
	}

	private static Part[] build(net.minecraft.client.font.TextRenderer font,
			java.util.List<net.minecraft.client.render.command.OrderedRenderCommandQueueImpl.TextCommand> commands, int from, int to, Entry entry) {
		Collector c = new Collector();
		for (int i = from; i < to; i++) {
			// obfuscated letters change every frame
			if (!commands.get(i).text().accept((index, style, codePoint) -> {
				if (style.getFont() instanceof net.minecraft.text.StyleSpriteSource.Player) {
					c.withHeads = true;
				}
				return !style.isObfuscated();
			})) {
				return UNSUPPORTED;
			}
		}
		try {
			for (int i = from; i < to; i++) {
				var s = commands.get(i);
				c.mode = s.layerType();
				c.light = s.lightCoords();
				// TextRenderer.draw(OrderedText, ...) exactly: prepare, then its glyph drawer
				font.prepare(s.text(), s.x(), s.y(), s.color(), s.dropShadow(), false, s.backgroundColor()).draw(c);
				if (c.unsupported) {
					return UNSUPPORTED;
				}
			}
			if (c.withHeads && !c.heads.isEmpty()) {
				entry.heads = c.heads.toArray(new net.minecraft.client.font.TextDrawable[0]);
				entry.headModes = c.headModes.toArray(new net.minecraft.client.font.TextRenderer.TextLayerType[0]);
				entry.headLayers = c.headLayers.toArray(new net.minecraft.client.render.RenderLayer[0]);
				entry.headCheck = frameNanos;
			}
			java.util.ArrayList<Part> parts = new java.util.ArrayList<>();
			for (var e : c.builders.entrySet()) {
				try (var data = e.getValue().endNullable()) {
					if (data == null) {
						continue;
					}
					int vertices = data.getDrawParameters().vertexCount();
					var buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo text mesh",
							com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, data.getBuffer());
					parts.add(new Part(e.getKey(), twin(e.getKey().getRenderPipeline()), buffer, vertices / 4));
				}
			}
			return parts.isEmpty() ? NOTHING : parts.toArray(new Part[0]);
		} finally {
			for (var bytes : c.memory) {
				bytes.close();
			}
		}
	}

	// RenderDispatcher.render TAIL: the taken blocks of this dispatch, after vanilla's pending layer (text displays'
	// backgrounds are custom commands drawn before their text)
	public static void flush(net.minecraft.client.render.VertexConsumerProvider.Immediate immediate, Object dispatcher) {
		if (offscreen()) {
			return; // a nested render into another target (a mod's text cache): the waiting draws are the outer render's
		}
		inDispatch = false;
		// the frozen displays of this frame go with the level's entity dispatch (not the hand's or the GUI's)
		if (!FROZEN.isEmpty() && dispatcher == frozenDispatcher) {
			PENDING.addAll(FROZEN);
			FROZEN.clear();
		}
		if (!PENDING.isEmpty()) {
			try {
				if (!failed) {
					immediate.drawCurrentLayer();
					draw();
				}
			} catch (Throwable t) {
				fail(t);
			}
			recycle();
		}
		if (PROFILE) {
			long now = System.nanoTime();
			if (now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: {} blocks drawn, {} built, {} kept, {} commands on vanilla's path (blocks: {} outlined, {} new, {} unsupported), failed {}",
						drawnBlocks, builtBlocks, ENTRIES.size(), vanillaCommands, outlined, waiting, unsupported, failed);
				outlined = 0;
				waiting = 0;
				unsupported = 0;
				drawnBlocks = 0;
				builtBlocks = 0;
				vanillaCommands = 0;
			}
		}
		if (frame - lastEvict >= 256 && FROZEN.isEmpty()) {
			lastEvict = frame;
			evict();
		}
	}

	private static void draw() {
		PENDING.sort((a, b) -> a.distance != b.distance ? Float.compare(b.distance, a.distance) : Integer.compare(a.order, b.order)); // far to near
		var uniforms = com.mojang.blaze3d.systems.RenderSystem.getDynamicUniforms();
		var view = com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix();
		// everything that writes GPU memory happens before a pass opens: transforms, indices
		int maxQuads = 0;
		for (Draw d : PENDING) {
			// the shader poses first, then vanilla's view (copies: the uniform storage keeps the last value to compare with)
			d.transform = uniforms.write(new org.joml.Matrix4f(view), WHITE, ZERO, new org.joml.Matrix4f(d.pose));
			for (Part p : d.parts) {
				maxQuads = Math.max(maxQuads, p.quads());
			}
		}
		if (maxQuads == 0) {
			return;
		}
		var sequential = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS);
		var indexBuffer = sequential.getIndexBuffer(maxQuads * 6);
		var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
		var scissor = com.mojang.blaze3d.systems.RenderSystem.getScissorStateForRenderTypeDraws();
		java.util.IdentityHashMap<net.minecraft.client.render.RenderLayer, java.util.Map<String, net.minecraft.client.render.RenderSetup.Texture>> textures =
				new java.util.IdentityHashMap<>();
		com.mojang.blaze3d.systems.RenderPass pass = null;
		Object passTarget = null;
		Object boundPipeline = null;
		Object boundLayer = null;
		try {
			for (Draw d : PENDING) {
				for (Part p : d.parts) {
					var setup = ((net.veloclient.velo.client.mixin.GpuCosmeticsLayerAccessor) (Object) p.layer()).velo$setup();
					var target = ((net.veloclient.velo.client.mixin.GpuCosmeticsSetupAccessor) (Object) setup).velo$outputTarget().getFramebuffer();
					if (pass == null || target != passTarget) {
						if (pass != null) {
							pass.close();
						}
						pass = encoder.createRenderPass(() -> "Velo text meshes", target.getColorAttachmentView(), java.util.OptionalInt.empty(),
								target.useDepthAttachment ? target.getDepthAttachmentView() : null, java.util.OptionalDouble.empty());
						com.mojang.blaze3d.systems.RenderSystem.bindDefaultUniforms(pass);
						if (scissor.isEnabled()) {
							pass.enableScissor(scissor.getX(), scissor.getY(), scissor.getWidth(), scissor.getHeight());
						}
						pass.setIndexBuffer(indexBuffer, sequential.getIndexType());
						passTarget = target;
						boundPipeline = null;
						boundLayer = null;
					}
					if (boundPipeline != p.pipeline()) {
						pass.setPipeline(p.pipeline());
						boundPipeline = p.pipeline();
						boundLayer = null;
					}
					if (boundLayer != p.layer()) {
						var map = textures.computeIfAbsent(p.layer(), l -> setup.resolveTextures());
						for (var texture : map.entrySet()) {
							pass.bindTexture(texture.getKey(), texture.getValue().textureView(), texture.getValue().sampler());
						}
						boundLayer = p.layer();
					}
					pass.setUniform("DynamicTransforms", d.transform);
					pass.setVertexBuffer(0, p.vertices());
					pass.drawIndexed(0, 0, p.quads() * 6, 1);
				}
				drawnBlocks++;
			}
		} finally {
			if (pass != null) {
				pass.close();
			}
		}
	}

	// GameRenderer.render HEAD: draws no dispatch of the last frame took go (their pose is an old frame's)
	public static void dropLeftovers() {
		if (!PENDING.isEmpty()) {
			recycle();
		}
	}

	private static void recycle() {
		for (Draw d : PENDING) {
			d.parts = null;
			d.transform = null;
			if (SPARE.size() < 1024) {
				SPARE.add(d);
			}
		}
		PENDING.clear();
	}

	// only called with nothing waiting to be drawn: a mesh must not go away under the frame that uses it
	private static void evict() {
		var it = ENTRIES.values().iterator();
		while (it.hasNext()) {
			Entry e = it.next();
			long unused = frameNanos - e.lastNanos;
			if (e.stale || unused > UNUSED_NANOS || (e.parts == null && unused > UNSEEN_NANOS)) {
				close(e);
				it.remove();
			}
		}
		evictBackgrounds();
	}

	private static void close(Entry e) {
		e.dead = true;
		if (e.parts != null) {
			for (Part p : e.parts) {
				p.vertices().close();
			}
		}
	}

	// ---------------------------------------------------------------- Velo static displays: frozen text displays

	// A frozen display's meshes: its background's entry and its lines' (the lines' entry is the one vanilla's own frames of
	// the display built), drawn in that order - vanilla's background is a custom command in an earlier batch.
	private static final class FrozenLabel {
		Entry lines;
		Entry background; // null: no background
		Part[] parts;
	}

	// vanilla's background quad of one text display: layer and its four corners
	private record Background(net.minecraft.client.render.RenderLayer layer, float x0, float y0, float x1, float y1, float z, int color, int light) {
	}

	private static final java.util.HashMap<Background, Entry> BACKGROUNDS = new java.util.HashMap<>();
	// this frame's frozen displays (added while vanilla fills the entity render states), drawn with the level's entity dispatch
	private static final java.util.ArrayList<Draw> FROZEN = new java.util.ArrayList<>();
	private static Object frozenDispatcher;
	private static long frozenNanos;

	public static boolean frozenUsable() {
		return usable();
	}

	// WorldRenderer.fillEntityRenderStates HEAD: the dispatcher that draws the level's entities this frame
	public static void newFrozenFrame(Object dispatcher) {
		frozenDispatcher = dispatcher;
		frozenNanos = System.nanoTime();
		if (!FROZEN.isEmpty()) {
			// not drawn last frame (no entity dispatch): dropped
			for (Draw d : FROZEN) {
				d.parts = null;
				d.transform = null;
				if (SPARE.size() < 1024) {
					SPARE.add(d);
				}
			}
			FROZEN.clear();
		}
	}

	public static Object line(net.minecraft.text.OrderedText string, float x, float y, int color, boolean shadow,
			net.minecraft.client.font.TextRenderer.TextLayerType mode, int light, int background) {
		return new Line(string, x, y, color, shadow, mode, light, background);
	}

	// The meshes of a recorded display: its lines (built once vanilla drew them two frames in a row) and its background
	// quad (bg: x0, y0, x1, y1, z). Null: not there yet.
	public static Object resolve(Object[] lineObjects, net.minecraft.client.render.RenderLayer bgLayer, float[] bg, int bgColor, int bgLight) {
		if (lineObjects.length == 0 || failed) {
			return null;
		}
		Line[] lines = new Line[lineObjects.length];
		int hash = 1;
		for (int i = 0; i < lines.length; i++) {
			lines[i] = (Line) lineObjects[i];
			hash = hash * 31 + lines[i].hashCode();
		}
		Entry e = ENTRIES.get(new Key(lines, hash));
		if (e == null || e.parts == null || e.parts == UNSUPPORTED || e.parts == NOTHING || e.dead || !headsCurrent(e)) {
			return null;
		}
		Entry b = null;
		if (bgLayer != null) {
			var key = new Background(bgLayer, bg[0], bg[1], bg[2], bg[3], bg[4], bgColor, bgLight);
			b = BACKGROUNDS.get(key);
			if (b == null || b.dead) {
				if (BACKGROUNDS.size() >= MAX_MESHES || twin(bgLayer.getRenderPipeline()) == null) {
					return null;
				}
				b = new Entry();
				b.parts = buildBackground(key);
				b.lastNanos = frozenNanos;
				BACKGROUNDS.put(key, b);
			}
			if (b.parts == UNSUPPORTED) {
				return null;
			}
		}
		FrozenLabel f = new FrozenLabel();
		f.lines = e;
		f.background = b;
		if (b == null) {
			f.parts = e.parts;
		} else {
			f.parts = new Part[b.parts.length + e.parts.length];
			System.arraycopy(b.parts, 0, f.parts, 0, b.parts.length);
			System.arraycopy(e.parts, 0, f.parts, b.parts.length, e.parts.length);
		}
		return f;
	}

	// vanilla's background quad (TextDisplayEntityRenderer's custom command): (x0,y0) (x0,y1) (x1,y1) (x1,y0)
	private static Part[] buildBackground(Background k) {
		var layer = k.layer();
		if (layer.getDrawMode() != com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS) {
			return UNSUPPORTED;
		}
		try (var bytes = new net.minecraft.client.util.BufferAllocator(256)) {
			var builder = new net.minecraft.client.render.BufferBuilder(bytes, com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS, layer.getVertexFormat());
			builder.vertex(k.x0(), k.y0(), k.z()).color(k.color()).light(k.light());
			builder.vertex(k.x0(), k.y1(), k.z()).color(k.color()).light(k.light());
			builder.vertex(k.x1(), k.y1(), k.z()).color(k.color()).light(k.light());
			builder.vertex(k.x1(), k.y0(), k.z()).color(k.color()).light(k.light());
			try (var data = builder.endNullable()) {
				if (data == null) {
					return UNSUPPORTED;
				}
				var buffer = com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(() -> "Velo text background mesh",
						com.mojang.blaze3d.buffers.GpuBuffer.USAGE_VERTEX, data.getBuffer());
				return new Part[] {new Part(layer, twin(layer.getRenderPipeline()), buffer, 1)};
			}
		}
	}

	// A resolved frozen display, drawn this frame with this (camera-relative) pose. False: its meshes are gone.
	public static boolean drawFrozen(Object handle, org.joml.Matrix4f pose, int order) {
		if (!(handle instanceof FrozenLabel f) || failed || f.lines.dead || f.lines.stale || f.background != null && f.background.dead) {
			return false;
		}
		f.lines.lastNanos = Math.max(f.lines.lastNanos, frozenNanos);
		f.lines.lastFrame = frame;
		if (f.background != null) {
			f.background.lastNanos = Math.max(f.background.lastNanos, frozenNanos);
		}
		Draw d = SPARE.isEmpty() ? new Draw() : SPARE.poll();
		d.parts = f.parts;
		d.pose.set(pose);
		d.distance = pose.m30() * pose.m30() + pose.m31() * pose.m31() + pose.m32() * pose.m32();
		d.order = order;
		FROZEN.add(d);
		return true;
	}

	private static void evictBackgrounds() {
		var it = BACKGROUNDS.values().iterator();
		while (it.hasNext()) {
			Entry e = it.next();
			if (frameNanos - e.lastNanos > UNUSED_NANOS) {
				close(e);
				it.remove();
			}
		}
	}

	// ---------------------------------------------------------------- pipelines: vanilla's world text pipelines, pose on the GPU

	private static final java.util.IdentityHashMap<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> TWINS =
			new java.util.IdentityHashMap<>();

	private static com.mojang.blaze3d.pipeline.RenderPipeline twin(com.mojang.blaze3d.pipeline.RenderPipeline v) {
		if (TWINS.containsKey(v)) {
			return TWINS.get(v);
		}
		String[] flags = null;
		if (v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT || v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_INTENSITY
				|| v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_POLYGON_OFFSET) {
			flags = new String[0];
		} else if (v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_BG) {
			flags = new String[] {"VELO_BACKGROUND"};
		} else if (v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_SEETHROUGH
				|| v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_INTENSITY_SEETHROUGH) {
			flags = new String[] {"VELO_SEE_THROUGH"};
		} else if (v == net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_BG_SEETHROUGH) {
			flags = new String[] {"VELO_SEE_THROUGH", "VELO_BACKGROUND"};
		}
		com.mojang.blaze3d.pipeline.RenderPipeline made = null;
		if (flags != null) {
			var b = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
					.withLocation(net.minecraft.util.Identifier.of("velo-client", v.getLocation().getPath() + "_mesh"))
					.withVertexShader(net.minecraft.util.Identifier.of("velo-client", "core/gpu_text_1211"))
					.withFragmentShader(v.getFragmentShader());
			for (var define : v.getShaderDefines().values().entrySet()) {
				b.withShaderDefine(define.getKey(), Float.parseFloat(define.getValue()));
			}
			for (String flag : v.getShaderDefines().flags()) {
				b.withShaderDefine(flag);
			}
			for (String flag : flags) {
				b.withShaderDefine(flag);
			}
			for (String sampler : v.getSamplers()) {
				b.withSampler(sampler);
			}
			for (var uniform : v.getUniforms()) {
				if (uniform.textureFormat() != null) {
					b.withUniform(uniform.name(), uniform.type(), uniform.textureFormat());
				} else {
					b.withUniform(uniform.name(), uniform.type());
				}
			}
			v.getBlendFunction().ifPresent(b::withBlend);
			b.withDepthTestFunction(v.getDepthTestFunction());
			b.withPolygonMode(v.getPolygonMode());
			b.withCull(v.isCull());
			b.withColorWrite(v.isWriteColor(), v.isWriteAlpha());
			b.withDepthWrite(v.isWriteDepth());
			b.withColorLogic(v.getColorLogic());
			b.withDepthBias(v.getDepthBiasScaleFactor(), v.getDepthBiasConstant());
			b.withVertexFormat(v.getVertexFormat(), v.getVertexFormatMode());
			made = b.build();
			var compiled = com.mojang.blaze3d.systems.RenderSystem.getDevice().precompilePipeline(made);
			if (compiled == null || !compiled.isValid()) {
				net.veloclient.velo.VeloClient.LOGGER.warn("Velo GPU text: no mesh pipeline for {}", v.getLocation());
				made = null;
			}
		}
		TWINS.put(v, made);
		return made;
	}

	private static boolean allowed() {
		if (allowed == null) {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			allowed = !loader.isModLoaded("vulkanmod") && !loader.isModLoaded("optifabric") && !loader.isModLoaded("oculus");
		}
		return allowed;
	}

	// A resource pack with its own text shaders (special effects in hologram text) keeps vanilla's path.
	private static boolean packShaders() {
		if (packShaders == null) {
			var manager = net.minecraft.client.MinecraftClient.getInstance().getResourceManager();
			boolean replaced = false;
			for (String name : new String[] {"rendertype_text", "rendertype_text_background", "rendertype_text_intensity",
					"rendertype_text_see_through", "rendertype_text_background_see_through", "rendertype_text_intensity_see_through"}) {
				for (String ext : new String[] {".vsh", ".fsh"}) {
					var resource = manager.getResource(net.minecraft.util.Identifier.ofVanilla("shaders/core/" + name + ext));
					replaced |= resource.isPresent() && !"vanilla".equals(resource.get().getPackId());
				}
			}
			packShaders = replaced;
			if (replaced) {
				net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: a resource pack replaces the text shaders - text stays on the normal path");
			}
		}
		return packShaders;
	}

	private static boolean offscreen() {
		return com.mojang.blaze3d.systems.RenderSystem.outputColorTextureOverride != null
				|| com.mojang.blaze3d.systems.RenderSystem.outputDepthTextureOverride != null;
	}

	// Compiled on world join: lazily, the first own name tag froze the game for ~0.4 s (shader compile inside the frame).
	public static void warm() {
		if (!usable()) {
			return;
		}
		try {
			for (var vanilla : new com.mojang.blaze3d.pipeline.RenderPipeline[] {net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT,
					net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_INTENSITY,
					net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_POLYGON_OFFSET,
					net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_BG,
					net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_SEETHROUGH,
					net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_INTENSITY_SEETHROUGH,
					net.minecraft.client.gl.RenderPipelines.RENDERTYPE_TEXT_BG_SEETHROUGH}) {
				twin(vanilla);
			}
		} catch (Throwable t) {
			net.veloclient.velo.VeloClient.LOGGER.info("Velo GPU text: warm-up skipped: {}", t.toString());
		}
	}
	// Resources reloaded: fonts (glyph atlases) and packs may have changed - start over.
	public static void clear() {
		recycle();
		newFrozenFrame(null);
		for (Entry e : BACKGROUNDS.values()) {
			close(e);
		}
		BACKGROUNDS.clear();
		for (Entry e : ENTRIES.values()) {
			close(e);
		}
		ENTRIES.clear();
		TWINS.clear();
		packShaders = null;
		inDispatch = false;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("labels", t);
			net.veloclient.velo.VeloClient.LOGGER.error("Velo GPU text failed - back to the normal path for this session", t);
		}
	}
	//?} else {
	/*public static void warm() {
	}

	public static void clear() {
	}
	*///?}
}

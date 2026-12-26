package net.veloclient.velo.client.modules.performance;

/**
 * Velo Turbo (26.2): idle living entities (players and NPCs standing still, armour stands) are not extracted again in
 * every frame of a game tick. An entity's render state is a function of the entity's own fields (they only change on a
 * tick or when a packet arrives), the camera, the world and the frame's partial tick. Within one tick, with no packet
 * handled, no light update and the camera in the same place, only the partial tick differs from frame to frame.
 *
 * <p>So: the first two frames of a tick extract the entity as vanilla does, at two different partial ticks. If both
 * states are equal in every field (compared deeply, including fields other mods add) except fields that are exactly
 * "a whole number + partial tick" in both (age in ticks, fall flying ticks), the entity's state does not depend on the
 * partial tick this tick: the remaining frames of the tick get one of those two states back, with those time fields set
 * to their value for this frame - which is exactly vanilla's value, so idle animations (arm sway, breathing) keep
 * moving. Two states are used on alternate frames, as {@code RecycledStates} does (the frame before may still hold one).
 *
 * <p>A new tick, any handled packet, a light update, a camera move, the crosshair target, F1, the spectator outline key or
 * the shadow option starting a new key: back to vanilla's extraction at once. Only vanilla's living entity renderers
 * (players, armour stands, mobs), never the camera player, passengers, vehicles, leashed, burning, dying or glowing
 * entities. A float that differs by less than 1e-5 (relative, per tick) counts as equal (a cape settling). Submitting
 * and drawing are untouched (cosmetics, name tags and models go through vanilla's path every frame). Something that
 * changes outside packets and light updates (a skin finishing its download) shows at the next tick at the latest.
 * Experimental: off unless {@code -Dvelo.entityReplay=true} (no measurable gain in A/B); {@code -Dvelo.entityReplayCheck=true} (with
 * renderProfile) compares every reused state with vanilla's extraction of the same frame. 26.2 only.
 */
public final class EntityReplay {

	public static final boolean KILL = !Boolean.getBoolean("velo.entityReplay");
	/** Dev check: every reused state is compared with a real extraction of the same frame (counts logged with renderProfile). */
	public static final boolean CHECK = Boolean.getBoolean("velo.entityReplayCheck");

	private EntityReplay() {
	}

	//? if >=26.2 && <26.3 {
	/*private static final boolean PROFILE = Boolean.getBoolean("velo.renderProfile");
	private static final int ONE = 0;
	private static final int VERIFIED = 1;
	private static final int REJECTED = 2;
	private static final int MAX_DEPTH = 8;

	private static volatile boolean failed;
	private static boolean on;
	private static Thread renderThread;
	// bumped by packets handled on the render thread and by client light updates
	private static int epoch;
	// bumped when anything every entity's state reads changes (camera, crosshair target, F1, ...)
	private static int globalKey;
	private static double camX = Double.NaN, camY, camZ;
	private static Object camEntity, pick, level;
	private static boolean hudHidden, outlineKey, shadows;
	private static long gameTime = Long.MIN_VALUE;
	private static int frame;

	private static final class Slot {
		net.minecraft.world.entity.Entity owner;
		int tick;
		int epoch;
		int key;
		int phase;
		net.minecraft.client.renderer.entity.state.EntityRenderState a;
		net.minecraft.client.renderer.entity.state.EntityRenderState b;
		float pa;
		float pb;
		boolean flip;
		int seen;
		// time fields besides ageInTicks (fields of the state's class), with their whole-number part
		java.lang.reflect.Field[] timeFields = new java.lang.reflect.Field[2];
		long[] timeBase = new long[2];
		int timeCount;
		long ageBase;
		boolean ageLinear;
	}

	private static final it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Slot> SLOTS = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
	private static long lastPrune;
	private static long lastLog;
	private static long statReused, statExtracted, statVerified, statRejected, statBumps;
	private static final java.util.HashMap<String, Integer> WHY = new java.util.HashMap<>();

	public static boolean active() {
		return on;
	}

	// A packet was handled or the light changed: every kept state is stale.
	public static void bump() {
		if (Thread.currentThread() == renderThread) {
			epoch++;
			if (PROFILE) {
				statBumps++;
			}
		}
	}

	// LevelExtractor.extractVisibleEntities HEAD (render thread)
	public static void beginFrame() {
		on = !KILL && !failed && PerformanceBoostModule.turbo;
		if (!on) {
			if (!SLOTS.isEmpty()) {
				SLOTS.clear();
			}
			return;
		}
		frame++;
		try {
			var mc = net.minecraft.client.Minecraft.getInstance();
			renderThread = Thread.currentThread();
			var dispatcher = mc.getEntityRenderDispatcher();
			var camera = dispatcher.camera;
			var lvl = mc.level;
			if (camera == null || lvl == null) {
				on = false;
				return;
			}
			var p = camera.position();
			boolean hud = mc.gui.hud.isHidden();
			boolean outline = mc.options.keySpectatorOutlines.isDown();
			boolean shadow = mc.options.entityShadows().get();
			long time = lvl.getGameTime();
			if (p.x != camX || p.y != camY || p.z != camZ || camera.entity() != camEntity || dispatcher.crosshairPickEntity != pick
					|| lvl != level || hud != hudHidden || outline != outlineKey || shadow != shadows || time != gameTime) {
				globalKey++;
				camX = p.x;
				camY = p.y;
				camZ = p.z;
				camEntity = camera.entity();
				pick = dispatcher.crosshairPickEntity;
				level = lvl;
				hudHidden = hud;
				outlineKey = outline;
				shadows = shadow;
				gameTime = time;
			}
			long now = System.nanoTime();
			if (now - lastPrune > 2_000_000_000L) {
				lastPrune = now;
				int stale = frame - 240;
				SLOTS.values().removeIf(s -> s.seen - stale < 0 || s.owner.isRemoved());
			}
			if (PROFILE && now - lastLog > 10_000_000_000L) {
				lastLog = now;
				net.veloclient.velo.VeloClient.LOGGER.info("Velo entity replay (10 s): {} states reused, {} extracted, {} ticks verified, {} rejected, {} packet/light bumps; first differing field {}",
						statReused, statExtracted, statVerified, statRejected, statBumps, WHY);
				if (CHECK) {
					net.veloclient.velo.VeloClient.LOGGER.info("Velo entity replay check (10 s): {} reused states compared with a real extraction, {} differ {}",
							statChecked, statMismatch, CHECK_WHY);
					statChecked = statMismatch = 0;
					CHECK_WHY.clear();
				}
				statReused = statExtracted = statVerified = statRejected = statBumps = 0;
				WHY.clear();
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	// Before an entity is extracted: a state kept from this tick (time fields set for this frame), or null.
	public static Object reuse(Object e, float partialTick) {
		if (!on || !(e instanceof net.minecraft.world.entity.LivingEntity entity)) {
			return null;
		}
		Slot s = SLOTS.get(entity.getId());
		if (s == null || s.phase != VERIFIED || s.owner != entity || s.tick != entity.tickCount || s.epoch != epoch || s.key != globalKey) {
			return null;
		}
		try {
			// what can change without a tick, a packet or the camera: glowing / fire are kept out (outline pass, fire layer)
			if (entity.isCurrentlyGlowing() || entity.displayFireAnimation() || entity.isPassenger() || entity.isVehicle()) {
				s.phase = REJECTED;
				return null;
			}
			var st = s.flip ? s.a : s.b;
			s.flip = !s.flip;
			st.ageInTicks = s.ageLinear ? (float) s.ageBase + partialTick : st.ageInTicks;
			for (int i = 0; i < s.timeCount; i++) {
				s.timeFields[i].setFloat(st, (float) s.timeBase[i] + partialTick);
			}
			s.seen = frame;
			if (PROFILE) {
				statReused++;
			}
			return st;
		} catch (Throwable t) {
			fail(t);
			return null;
		}
	}

	// After vanilla extracted an entity (inline or deferred) - eligible: renderer and entity class carry only known mixins.
	public static void extracted(Object e, float partialTick, Object state, boolean eligible) {
		if (!on || !eligible || !(state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState st)
				|| !(e instanceof net.minecraft.world.entity.LivingEntity entity) || entity instanceof net.minecraft.client.player.LocalPlayer) {
			return;
		}
		try {
			if (PROFILE) {
				statExtracted++;
			}
			int id = entity.getId();
			Slot s = SLOTS.get(id);
			if (s == null) {
				s = new Slot();
				SLOTS.put(id, s);
			}
			s.seen = frame;
			if (s.owner != entity || s.tick != entity.tickCount || s.epoch != epoch || s.key != globalKey) {
				s.owner = entity;
				s.tick = entity.tickCount;
				s.epoch = epoch;
				s.key = globalKey;
				s.a = st;
				s.b = null;
				s.pa = partialTick;
				s.phase = idle(entity, st) ? ONE : REJECTED;
				return;
			}
			if (s.phase != ONE || st == s.a) {
				return;
			}
			if (Math.abs(partialTick - s.pa) < 0.001f) {
				s.a = st; // same partial tick (a frozen tick rate, two frames very close): nothing to learn the time fields from
				s.pa = partialTick;
				return;
			}
			if (same(s, s.a, st, s.pa, partialTick)) {
				s.b = st;
				s.pb = partialTick;
				s.flip = false;
				s.phase = VERIFIED;
				if (PROFILE) {
					statVerified++;
				}
			} else {
				s.phase = REJECTED;
				s.a = null;
				if (PROFILE) {
					statRejected++;
				}
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	// vanilla's living entity renderers (players, armour stands, mobs); not another mod's renderer, whose extraction may
	// read something besides the entity, the world and the partial tick
	private static final ClassValue<Boolean> VANILLA_LIVING = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			if (!type.getName().startsWith("net.minecraft.client.renderer.entity.")) {
				return false;
			}
			for (Class<?> k = type; k != null; k = k.getSuperclass()) {
				if (k == net.minecraft.client.renderer.entity.LivingEntityRenderer.class) {
					return true;
				}
			}
			return false;
		}
	};

	public static boolean eligibleRenderer(Object renderer) {
		return renderer != null && VANILLA_LIVING.get(renderer.getClass());
	}

	private static long statChecked, statMismatch;
	private static final java.util.HashMap<String, Integer> CHECK_WHY = new java.util.HashMap<>();

	// CHECK: a reused state against vanilla's state of the same frame - every field equal (floats within the settle tolerance)
	public static void check(Object reused, Object fresh) {
		if (fresh == null || reused == null) {
			return;
		}
		try {
			why = null;
			tolerance = FLOAT_TOLERANCE;
			statChecked++;
			float age = ((net.minecraft.client.renderer.entity.state.EntityRenderState) reused).ageInTicks;
			float vanillaAge = ((net.minecraft.client.renderer.entity.state.EntityRenderState) fresh).ageInTicks;
			if (Float.floatToRawIntBits(age) != Float.floatToRawIntBits(vanillaAge)) {
				statMismatch++;
				CHECK_WHY.merge("ageInTicks (exact)", 1, Integer::sum);
				return;
			}
			Layout layout = LAYOUTS.get(reused.getClass());
			for (int i = 0; i < layout.fields.length; i++) {
				java.lang.reflect.Field f = layout.fields[i];
				if (!field(layout.kinds[i], f, reused, fresh, 0)) {
					if (f.equals(WIGGLE) && f.getFloat(reused) >= 5f && f.getFloat(fresh) >= 5f) {
						continue; // no wiggle at or above 5 (ArmorStandRenderer.setupRotations)
					}
					statMismatch++;
					String name = f.getName() + (why != null ? "." + why : "");
					CHECK_WHY.merge(name, 1, Integer::sum);
					if (CHECK_WHY.get(name) == 1 && layout.kinds[i] == K_FLOAT) {
						net.veloclient.velo.VeloClient.LOGGER.info("Velo entity replay check: {} {} reused {} vs vanilla {}", reused.getClass().getSimpleName(),
								f.getName(), f.getFloat(reused), f.getFloat(fresh));
					}
					return;
				}
			}
		} catch (Throwable t) {
			fail(t);
		}
	}

	private static boolean idle(net.minecraft.world.entity.Entity entity, net.minecraft.client.renderer.entity.state.LivingEntityRenderState st) {
		return !entity.isPassenger() && !entity.isVehicle() && !entity.isCurrentlyGlowing() && !entity.displayFireAnimation()
				&& st.leashStates == null && st.passengerOffset == null && st.outlineColor == 0 && st.deathTime == 0f
				&& !(entity instanceof net.minecraft.world.entity.Leashable l && l.getLeashHolder() != null);
	}

	// ---------------------------------------------------------------- deep compare

	private static String why;

	private static boolean same(Slot s, Object a, Object b, float pa, float pb) {
		why = null;
		tolerance = Math.abs(pb - pa) * FLOAT_TOLERANCE;
		s.timeCount = 0;
		s.ageLinear = false;
		Layout layout = LAYOUTS.get(a.getClass());
		if (b.getClass() != a.getClass()) {
			return reject("class");
		}
		for (int i = 0; i < layout.fields.length; i++) {
			java.lang.reflect.Field f = layout.fields[i];
			try {
				if (layout.kinds[i] == K_FLOAT) {
					float x = f.getFloat(a), y = f.getFloat(b);
					if (Float.floatToRawIntBits(x) == Float.floatToRawIntBits(y)) {
						continue;
					}
					long base = timeBase(x, y, pa, pb);
					if (base != Long.MIN_VALUE) {
						if (f.equals(AGE)) {
							s.ageBase = base;
							s.ageLinear = true;
							continue;
						}
						if (s.timeCount < s.timeFields.length) {
							s.timeFields[s.timeCount] = f;
							s.timeBase[s.timeCount++] = base;
							continue;
						}
					}
					// an armour stand's wiggle (game time since the last hit + partial tick) only matters below 5
					if (f.equals(WIGGLE) && x >= 6f && y >= 6f || close(x, y)) {
						continue;
					}
					if (PROFILE && floatLogs < 30) {
						floatLogs++;
						net.veloclient.velo.VeloClient.LOGGER.info("Velo entity replay: {} {} differs {} -> {} (partial {} -> {})", a.getClass().getSimpleName(), f.getName(), x, y, pa, pb);
					}
					return reject(f.getName());
				}
				if (!field(layout.kinds[i], f, a, b, 0)) {
					return reject(why != null ? f.getName() + "." + why : f.getName());
				}
			} catch (IllegalAccessException e) {
				return reject("access " + f.getName());
			}
		}
		if (!s.ageLinear) {
			// equal age in both: not possible with two partial ticks - leave it to vanilla
			return reject("ageInTicks");
		}
		return true;
	}

	// a float that differs by less than this per partial tick (relative) is the same value: rounding in vanilla's
	// interpolation of a value that is settling (a cape coming to rest) - far below a pixel over a whole tick
	private static final float FLOAT_TOLERANCE = 1e-5f;
	private static float tolerance;
	private static int floatLogs;

	private static boolean close(float x, float y) {
		return Math.abs(x - y) <= tolerance * Math.max(1f, Math.abs(x));
	}

	// x = (float) L + pa and y = (float) L + pb for exactly one whole L (vanilla's "ticks + partial tick"), else MIN_VALUE
	private static long timeBase(float x, float y, float pa, float pb) {
		if (!Float.isFinite(x) || !Float.isFinite(y) || Math.abs(x) > 1e9f) {
			return Long.MIN_VALUE;
		}
		long guess = Math.round((double) y - pb);
		long found = Long.MIN_VALUE;
		for (long l = guess - 1; l <= guess + 1; l++) {
			if ((float) l + pa == x && (float) l + pb == y) {
				if (found != Long.MIN_VALUE) {
					return Long.MIN_VALUE; // two candidates: not exact enough to rebuild
				}
				found = l;
			}
		}
		return found;
	}

	private static boolean reject(String field) {
		if (PROFILE) {
			WHY.merge(field, 1, Integer::sum);
		}
		return false;
	}

	private static boolean field(byte kind, java.lang.reflect.Field f, Object a, Object b, int depth) throws IllegalAccessException {
		return switch (kind) {
			case K_FLOAT -> Float.floatToRawIntBits(f.getFloat(a)) == Float.floatToRawIntBits(f.getFloat(b)) || close(f.getFloat(a), f.getFloat(b));
			case K_DOUBLE -> Double.doubleToRawLongBits(f.getDouble(a)) == Double.doubleToRawLongBits(f.getDouble(b));
			case K_INT -> f.getInt(a) == f.getInt(b);
			case K_LONG -> f.getLong(a) == f.getLong(b);
			case K_BOOLEAN -> f.getBoolean(a) == f.getBoolean(b);
			case K_BYTE -> f.getByte(a) == f.getByte(b);
			case K_SHORT -> f.getShort(a) == f.getShort(b);
			case K_CHAR -> f.getChar(a) == f.getChar(b);
			default -> deep(f.get(a), f.get(b), depth + 1);
		};
	}

	private static boolean deep(Object x, Object y, int depth) throws IllegalAccessException {
		if (x == y) {
			return true;
		}
		if (x == null || y == null || x.getClass() != y.getClass() || depth > MAX_DEPTH) {
			why = x == null || y == null ? "null" : depth > MAX_DEPTH ? "depth" : "class";
			return false;
		}
		Class<?> c = x.getClass();
		if (x instanceof String || x instanceof Number || x instanceof Boolean || x instanceof Character || x instanceof Enum<?>) {
			return x.equals(y);
		}
		if (c.isArray()) {
			return array(x, y, depth);
		}
		if (x instanceof java.util.List<?> lx) {
			java.util.List<?> ly = (java.util.List<?>) y;
			int n = lx.size();
			if (n != ly.size()) {
				return false;
			}
			for (int i = 0; i < n; i++) {
				if (!deep(lx.get(i), ly.get(i), depth + 1)) {
					return false;
				}
			}
			return true;
		}
		if (x instanceof java.util.Map<?, ?> mx) {
			java.util.Map<?, ?> my = (java.util.Map<?, ?>) y;
			if (mx.size() != my.size()) {
				return false;
			}
			for (var e : mx.entrySet()) {
				if (!my.containsKey(e.getKey()) || !deep(e.getValue(), my.get(e.getKey()), depth + 1)) {
					return false;
				}
			}
			return true;
		}
		if (x instanceof java.lang.ref.Reference<?> rx) {
			// a weak link back to the entity (another mod's data on the state), new each extraction
			return rx.get() == ((java.lang.ref.Reference<?>) y).get() || mark("reference");
		}
		if (x instanceof net.minecraft.world.item.ItemStack sx) {
			// equipment: an equal stack (item, count, components) - the entity's own or a copy of it
			return net.minecraft.world.item.ItemStack.matches(sx, (net.minecraft.world.item.ItemStack) y) || mark("stack");
		}
		Layout layout = LAYOUTS.get(c);
		if (layout.valueEquals) {
			return x.equals(y) || mark("equals " + c.getSimpleName()); // records, text components, vectors, matrices, skins, profiles
		}
		if (!layout.reflect) {
			return mark("<" + c.getName() + ">"); // something we can't look into, not the same object: not the same state
		}
		for (int i = 0; i < layout.fields.length; i++) {
			if (!field(layout.kinds[i], layout.fields[i], x, y, depth)) {
				String inner = why;
				why = layout.fields[i].getName() + (inner != null ? "." + inner : "");
				return false;
			}
		}
		return true;
	}

	private static boolean mark(String reason) {
		why = reason;
		return false;
	}

	private static boolean array(Object x, Object y, int depth) throws IllegalAccessException {
		if (x instanceof Object[] ox) {
			Object[] oy = (Object[]) y;
			if (ox.length != oy.length) {
				return false;
			}
			for (int i = 0; i < ox.length; i++) {
				if (!deep(ox[i], oy[i], depth + 1)) {
					String inner = why;
					why = "[" + i + "]" + (inner != null ? "." + inner : "");
					return false;
				}
			}
			return true;
		}
		if (x instanceof int[] ix) {
			return java.util.Arrays.equals(ix, (int[]) y);
		}
		if (x instanceof float[] fx) {
			return java.util.Arrays.equals(fx, (float[]) y);
		}
		if (x instanceof long[] lx) {
			return java.util.Arrays.equals(lx, (long[]) y);
		}
		if (x instanceof double[] dx) {
			return java.util.Arrays.equals(dx, (double[]) y);
		}
		if (x instanceof byte[] bx) {
			return java.util.Arrays.equals(bx, (byte[]) y);
		}
		if (x instanceof boolean[] zx) {
			return java.util.Arrays.equals(zx, (boolean[]) y);
		}
		if (x instanceof short[] sx) {
			return java.util.Arrays.equals(sx, (short[]) y);
		}
		return x instanceof char[] cx && java.util.Arrays.equals(cx, (char[]) y);
	}

	private static final byte K_FLOAT = 0, K_DOUBLE = 1, K_INT = 2, K_LONG = 3, K_BOOLEAN = 4, K_BYTE = 5, K_SHORT = 6, K_CHAR = 7, K_REF = 8;

	private static final class Layout {
		java.lang.reflect.Field[] fields = new java.lang.reflect.Field[0];
		byte[] kinds = new byte[0];
		boolean valueEquals;
		boolean reflect;
	}

	private static final java.lang.reflect.Field AGE = fieldOf(net.minecraft.client.renderer.entity.state.EntityRenderState.class, "ageInTicks");
	private static final java.lang.reflect.Field WIGGLE = fieldOf(net.minecraft.client.renderer.entity.state.ArmorStandRenderState.class, "wiggle");

	private static java.lang.reflect.Field fieldOf(Class<?> c, String name) {
		try {
			return c.getField(name);
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	private static final ClassValue<Layout> LAYOUTS = new ClassValue<>() {
		@Override
		protected Layout computeValue(Class<?> c) {
			Layout l = new Layout();
			if (c.isRecord() || overridesEquals(c)) {
				l.valueEquals = true;
				return l;
			}
			// render states, item render states and their layers (vanilla's or another mod's data on them), Fabric's
			// render state data; and the captured values of a lambda (an item layer's lazy extents)
			String name = c.getName();
			l.reflect = name.startsWith("net.minecraft.client.renderer.") || name.startsWith("net.fabricmc.") || c.isHidden()
					|| net.minecraft.client.renderer.entity.state.EntityRenderState.class.isAssignableFrom(c);
			if (!l.reflect) {
				return l;
			}
			java.util.ArrayList<java.lang.reflect.Field> fields = new java.util.ArrayList<>();
			for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
				for (java.lang.reflect.Field f : k.getDeclaredFields()) {
					// static fields, and an inner class's reference to its outer object (an item layer's this$0: compared already)
					if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) {
						continue;
					}
					if (!f.trySetAccessible()) {
						l.reflect = false;
						return l;
					}
					fields.add(f);
				}
			}
			l.fields = fields.toArray(new java.lang.reflect.Field[0]);
			l.kinds = new byte[l.fields.length];
			for (int i = 0; i < l.fields.length; i++) {
				Class<?> t = l.fields[i].getType();
				l.kinds[i] = t == float.class ? K_FLOAT : t == double.class ? K_DOUBLE : t == int.class ? K_INT : t == long.class ? K_LONG
						: t == boolean.class ? K_BOOLEAN : t == byte.class ? K_BYTE : t == short.class ? K_SHORT : t == char.class ? K_CHAR : K_REF;
			}
			return l;
		}
	};

	private static boolean overridesEquals(Class<?> c) {
		for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
			try {
				k.getDeclaredMethod("equals", Object.class);
				return true;
			} catch (NoSuchMethodException ignored) {
				// look further up
			}
		}
		return false;
	}

	private static void fail(Throwable t) {
		if (!failed) {
			failed = true;
			net.veloclient.velo.client.report.SessionEvents.gpuFailed("entity replay", t);
			on = false;
			SLOTS.clear();
			net.veloclient.velo.VeloClient.LOGGER.error("[Velo] entity replay failed - back to the normal path for this session", t);
		}
	}
	*///?} else {
	public static boolean active() {
		return false;
	}

	public static void bump() {
	}

	public static void beginFrame() {
	}

	public static Object reuse(Object entity, float partialTick) {
		return null;
	}

	public static void extracted(Object entity, float partialTick, Object state, boolean eligible) {
	}

	public static boolean eligibleRenderer(Object renderer) {
		return false;
	}

	public static void check(Object reused, Object fresh) {
	}
	//?}
}

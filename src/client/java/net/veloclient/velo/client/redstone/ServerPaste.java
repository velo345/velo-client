package net.veloclient.velo.client.redstone;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Pasting on a server where you're OP in creative: the paste goes out as {@code /setblock} and {@code /fill} commands
 * (planned by {@link CommandPaste}), a few per tick, with a progress bar on the overlay (End or the Edit menu stops it).
 * Before pasting, what's there is read from your client, so Ctrl+Z puts it back by command too. Singleplayer keeps the
 * direct paste ({@link RmOps}).
 *
 * <p>The server's answers steer the pace: while it confirms commands, no more than a few ticks' worth wait unanswered
 * (a lagging server isn't flooded); without answers (command feedback switched off) it sends at the set rate. Those
 * answers never reach chat. "Unknown command" stops the paste. At the end the area is compared with the paste and what
 * didn't land is sent once more.
 *
 * <p>{@code -Dvelo.rmCommandPaste=true} (dev) uses this in singleplayer too, so it can be tested against the integrated
 * server.
 */
public final class ServerPaste {

	private static final boolean FORCED = Boolean.getBoolean("velo.rmCommandPaste");
	/** Biggest paste sent by command (cells). */
	private static final long MAX_CELLS = 4_000_000;
	private static final int MAX_UNDO = 20;

	private static final Set<String> ACK = Set.of("commands.setblock.success", "commands.setblock.failed", "commands.fill.success",
			"commands.fill.failed", "commands.data.block.modified", "commands.data.merge.failed", "commands.data.modify.expected_list",
			"commands.data.modify.invalid_index");
	private static final String TOO_BIG = "commands.fill.toobig";
	private static final String UNKNOWN = "command.unknown.command";

	/** One paste (or undo) going out. */
	private static final class Job {
		final List<String> commands;
		final String label;
		final Area area;
		final int pass;
		int next;
		int acked;
		int errors;
		String lastError;
		int waitTicks;
		int sinceAck;

		Job(List<String> commands, String label, Area area, int pass) {
			this.commands = commands;
			this.label = label;
			this.area = area;
			this.pass = pass;
		}
	}

	/** What a job is meant to leave behind, for the check at the end. */
	private record Area(int x, int y, int z, CommandPaste.Grid grid, boolean replaceAir, String done) {
	}

	/** What was there before a paste, by cell (only cells the paste changes are restored). */
	private record Undo(int x, int y, int z, int sx, int sy, int sz, String[] before, CommandPaste.Data[] data, boolean[] touched, int containers,
			String entityTag) {
	}

	private static final Deque<Undo> UNDO = new ArrayDeque<>();
	private static Job job;
	private static boolean feedbackSeen;
	private static long quietUntil;
	private static int fillLimit = CommandPaste.FILL_LIMIT;
	private static boolean registered;
	private static long confirmUntil;
	private static String confirmKey;

	private ServerPaste() {
	}

	// ---- rights ----

	/** Why pasting by command isn't possible here, or null when it is. */
	public static String blocker() {
		if (!RmWorld.creative()) {
			return "Pasting on a server needs creative mode";
		}
		if (!RmWorld.hasCommand("setblock") || !RmWorld.hasCommand("fill")) {
			return "Pasting on a server needs OP - this server doesn't let you use /setblock and /fill";
		}
		return null;
	}

	/** Pastes go out as commands: on a server (or forced for testing) with the rights for it. */
	public static boolean use() {
		return (FORCED || !RmWorld.singleplayer()) && blocker() == null;
	}

	private static CommandPaste.Options options(boolean replaceAir) {
		CommandPaste.Options o = new CommandPaste.Options();
		o.replaceAir = replaceAir;
		o.strict = RmWorld.hasCommand("setblock", "pos", "block", "strict") && RmWorld.hasCommand("fill", "from", "to", "block", "strict");
		o.dataCommand = RmWorld.hasCommand("data");
		o.fillLimit = fillLimit;
		int[] limits = RmWorld.buildLimits();
		o.minY = limits[0];
		o.maxY = limits[1];
		return o;
	}

	// ---- reading the world over several ticks, planning off-thread ----

	/** Cells read from the client world per tick (a 4M-cell paste reads in about 40 ticks instead of freezing the game). */
	private static final int READ_PER_TICK = 100_000;

	@FunctionalInterface
	private interface CellVisitor {
		void at(Object level, int i, int wx, int wy, int wz);
	}

	/** A read of a box from the client world, a slice per tick. */
	private static final class Scan {
		final int x;
		final int y;
		final int z;
		final int sx;
		final int sy;
		final int sz;
		final String label;
		final CellVisitor visitor;
		final Runnable done;
		int next;

		Scan(int x, int y, int z, int sx, int sy, int sz, String label, CellVisitor visitor, Runnable done) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.sx = sx;
			this.sy = sy;
			this.sz = sz;
			this.label = label;
			this.visitor = visitor;
			this.done = done;
		}

		int total() {
			return sx * sy * sz;
		}
	}

	private static Scan scan;
	/** Set while a plan is made off-thread (its label). */
	private static volatile String planning;
	/** Bumped by cancel / reset, so a read or plan that was under way is dropped. */
	private static int epoch;

	/** Something is under way (reading, planning or sending). */
	private static boolean busy() {
		return job != null || scan != null || planning != null;
	}

	private static void scan(int x, int y, int z, int sx, int sy, int sz, String label, CellVisitor visitor, Runnable done) {
		scan = new Scan(x, y, z, sx, sy, sz, label, visitor, done);
	}

	/** Continues the read in progress (client tick). */
	private static void tickScan() {
		Scan s = scan;
		Object level = RmWorld.clientLevel();
		if (s == null || level == null) {
			return;
		}
		int end = Math.min(s.total(), s.next + READ_PER_TICK);
		int yz = s.sy * s.sz;
		for (int i = s.next; i < end; i++) {
			int dx = i / yz;
			int dy = (i / s.sz) % s.sy;
			int dz = i % s.sz;
			s.visitor.at(level, i, s.x + dx, s.y + dy, s.z + dz);
		}
		s.next = end;
		if (end >= s.total()) {
			scan = null;
			s.done.run();
		}
	}

	/** Plans on a worker thread (pure Java, no game state), then continues on the client thread. */
	private static void planAsync(CommandPaste.Grid grid, int x, int y, int z, CommandPaste.Options options, String label,
			java.util.function.Consumer<CommandPaste.Plan> then) {
		int started = epoch;
		planning = label;
		Thread thread = new Thread(() -> {
			CommandPaste.Plan plan = null;
			Throwable failure = null;
			try {
				plan = CommandPaste.plan(grid, x, y, z, options);
			} catch (Throwable t) {
				failure = t;
			}
			CommandPaste.Plan result = plan;
			Throwable error = failure;
			net.minecraft.client.MinecraftClient.getInstance().execute(() -> {
				if (started != epoch) {
					return;
				}
				planning = null;
				if (result == null) {
					RmState.error(label + " failed: " + (error == null ? "no plan" : error.getMessage()));
				} else {
					then.accept(result);
				}
			});
		}, "velo-command-paste");
		thread.setDaemon(true);
		thread.start();
	}

	// ---- operations (client thread) ----

	/** Pastes {@code clip} with its corner at x/y/z. */
	public static void paste(Clip clip, int x, int y, int z) {
		CommandPaste.Grid grid = new CommandPaste.Grid(clip.sx, clip.sy, clip.sz);
		start(grid, clip, x, y, z, !RmSettings.get().skipAir, "Pasting", "");
	}

	/** Clears the box {x0, y0, z0, x1, y1, z1} to air. */
	public static void erase(int[] b) {
		CommandPaste.Grid grid = new CommandPaste.Grid(b[3] - b[0] + 1, b[4] - b[1] + 1, b[5] - b[2] + 1);
		java.util.Arrays.fill(grid.target, "minecraft:air");
		start(grid, null, b[0], b[1], b[2], true, "Erasing", "");
	}

	/** Checks, then reads the area (and the clip's states, when pasting) over a few ticks, plans it off-thread and sends it. */
	private static void start(CommandPaste.Grid grid, Clip clip, int x, int y, int z, boolean replaceAir, String label, String note) {
		String why = blocker();
		if (why != null) {
			RmState.error(why);
			return;
		}
		if (busy()) {
			RmState.error("A paste is still going out - End stops it");
			return;
		}
		if ((long) grid.sx * grid.sy * grid.sz > MAX_CELLS) {
			RmState.error("Too big to paste by command (" + grid.sx + "x" + grid.sy + "x" + grid.sz + ") - paste it in parts");
			return;
		}
		if (RmWorld.clientLevel() == null) {
			return;
		}
		for (int cx = x >> 4; cx <= (x + grid.sx - 1) >> 4; cx++) {
			for (int cz = z >> 4; cz <= (z + grid.sz - 1) >> 4; cz++) {
				if (!RmWorld.chunkLoaded(cx << 4, cz << 4)) {
					RmState.error("Part of the area isn't loaded - move closer and paste again");
					return;
				}
			}
		}
		CommandPaste.Options options = options(replaceAir);
		CommandPaste.Data[] before = new CommandPaste.Data[grid.target.length];
		boolean[] container = new boolean[grid.target.length];
		java.util.Map<Object, String> texts = new java.util.IdentityHashMap<>();
		CellVisitor reader = reader(grid, before, container, texts);
		scan(x, y, z, grid.sx, grid.sy, grid.sz, label, (level, i, wx, wy, wz) -> {
			if (clip != null) {
				Object state = clip.states[i];
				grid.target[i] = state == null ? "minecraft:air" : text(texts, state);
				grid.data[i] = RmWorld.isAir(state) ? null : RmWorld.commandData(clip.blockEntities[i]);
			}
			reader.at(level, i, wx, wy, wz);
		}, () -> planAsync(grid, x, y, z, options, label, plan -> planned(grid, clip, plan, before, container, x, y, z, replaceAir, label, note)));
	}

	/** The plan for a paste / erase is ready: confirm containers, remember the undo, send. */
	private static void planned(CommandPaste.Grid grid, Clip clip, CommandPaste.Plan plan, CommandPaste.Data[] before, boolean[] container,
			int x, int y, int z, boolean replaceAir, String label, String note) {
		// entities go in after every block, tagged so undo can remove them again
		String entityTag = null;
		int summoned = 0;
		int tooLong = 0;
		if (clip != null && !clip.entities.isEmpty()) {
			entityTag = "velo_paste_" + Long.toString(System.nanoTime() & 0xFFFFFFFFFL, 36);
			int[] limits = RmWorld.buildLimits();
			int n = 0;
			for (Object[] e : clip.entities) {
				PasteEntities.Entity entity = Clip.entity(e);
				double wy = y + entity.y;
				PasteEntities.Summon summon = wy < limits[0] || wy > limits[1] + 1 ? null
						: PasteEntities.summon(entity, x, y, z, entityTag, entityTag + "_" + n++);
				if (summon == null) {
					tooLong++;
				} else {
					for (String command : summon.commands()) {
						plan.add(command, CommandPaste.FLUIDS + 1);
					}
					plan.skippedData += summon.skipped();
					summoned++;
				}
			}
			if (summoned == 0) {
				entityTag = null;
			}
			if (summoned > 0) {
				note += "  ·  " + summoned + (summoned == 1 ? " entity" : " entities");
			}
			if (tooLong > 0) {
				note += "  ·  " + tooLong + (tooLong == 1 ? " entity" : " entities") + " left out (can't be summoned there)";
			}
		}
		if (plan.commands.isEmpty()) {
			RmState.info("Nothing to do - the world already matches" + skippedNote(plan) + note);
			return;
		}
		int containers = 0;
		for (int i = 0; i < container.length; i++) {
			if (plan.touched[i] && container[i]) {
				containers++;
			}
		}
		// Items in chests, hoppers... are never sent to the client: replacing one can't be undone with its items.
		String key = x + "," + y + "," + z + "," + grid.sx + "," + grid.sy + "," + grid.sz;
		if (containers > 0 && !(key.equals(confirmKey) && System.currentTimeMillis() < confirmUntil)) {
			confirmKey = key;
			confirmUntil = System.currentTimeMillis() + 8000;
			RmState.error(label + " here replaces " + containers + (containers == 1 ? " container" : " containers")
					+ " - their items can't come back with undo. Do it again within 8 s to go ahead");
			return;
		}
		confirmKey = null;
		UNDO.addLast(new Undo(x, y, z, grid.sx, grid.sy, grid.sz, grid.current.clone(), before, plan.touched, containers, entityTag));
		while (UNDO.size() > MAX_UNDO) {
			UNDO.removeFirst();
		}
		String done = label.equals("Erasing") ? "Erased" : "Pasted";
		job = new Job(plan.commands, label, new Area(x, y, z, grid, replaceAir, done + skippedNote(plan) + note + "  ·  Ctrl+Z undoes it"), 0);
		RmState.info(label + ": " + plan.commands.size() + " commands (" + plan.fills + " fill, " + plan.setblocks + " setblock"
				+ (plan.dataCommands > 0 ? ", " + plan.dataCommands + " data" : "") + ")");
	}

	/**
	 * Reads what's in a cell now (state, whether it holds a block entity) into the grid; {@code before} gets the data the
	 * client knows, {@code container} marks inventories (both may be null).
	 */
	private static CellVisitor reader(CommandPaste.Grid grid, CommandPaste.Data[] before, boolean[] container, java.util.Map<Object, String> texts) {
		return (level, i, wx, wy, wz) -> {
			Object state = RmWorld.state(level, wx, wy, wz);
			grid.current[i] = text(texts, state);
			if (!RmWorld.isAir(state) && RmWorld.hasBlockEntity(level, wx, wy, wz)) {
				grid.currentData[i] = true;
				boolean inventory = container != null && RmWorld.isContainer(level, wx, wy, wz);
				if (container != null) {
					container[i] = inventory;
				}
				// what the client knows (sign text, banners, heads...); containers' items it never gets
				if (before != null && !inventory) {
					before[i] = RmWorld.commandData(RmWorld.saveBe(level, wx, wy, wz));
				}
			}
		};
	}

	/**
	 * A state's command text, made once per state: block states are shared objects, so a big area holds a few hundred
	 * strings instead of one fresh string per cell (millions of cells, and up to {@link #MAX_UNDO} undo copies).
	 */
	private static String text(java.util.Map<Object, String> texts, Object state) {
		String t = texts.get(state);
		if (t == null) {
			t = RmWorld.toText(state);
			texts.put(state, t);
		}
		return t;
	}

	private static String skippedNote(CommandPaste.Plan plan) {
		StringBuilder out = new StringBuilder();
		if (plan.skippedData > 0) {
			out.append("  ·  ").append(plan.skippedData).append(" block data parts too long for a command");
		}
		if (plan.outsideWorld > 0) {
			out.append("  ·  ").append(plan.outsideWorld).append(" blocks outside the world");
		}
		if (plan.skippedBlocks > 0) {
			out.append("  ·  ").append(plan.skippedBlocks).append(" blocks can't be placed by command");
		}
		return out.toString();
	}

	/** Puts back what the last paste / erase replaced. */
	public static void undo() {
		if (busy()) {
			RmState.error("Wait for the paste to finish (End stops it)");
			return;
		}
		if (RmWorld.clientLevel() == null) {
			return;
		}
		Undo u = UNDO.pollLast();
		if (u == null) {
			RmState.error("Nothing to undo");
			return;
		}
		CommandPaste.Grid grid = new CommandPaste.Grid(u.sx(), u.sy(), u.sz());
		for (int i = 0; i < grid.target.length; i++) {
			if (u.touched()[i]) {
				grid.target[i] = u.before()[i];
				grid.data[i] = u.data()[i];
			}
		}
		CommandPaste.Options options = options(true);
		CellVisitor reader = reader(grid, null, null, new java.util.IdentityHashMap<>());
		scan(u.x(), u.y(), u.z(), u.sx(), u.sy(), u.sz(), "Undoing", reader, () -> planAsync(grid, u.x(), u.y(), u.z(), options, "Undoing", plan -> {
			if (u.entityTag() != null) {
				// the pasted entities first (by their tag), then the blocks
				plan.commands.add(0, "kill @e[tag=" + u.entityTag() + "]");
				plan.phases.add(0, CommandPaste.CLEAR_FRAGILE);
			}
			if (plan.commands.isEmpty()) {
				RmState.info("Already as it was");
				return;
			}
			String lost = u.containers() > 0 ? "  ·  " + u.containers() + " containers came back empty" : "";
			job = new Job(plan.commands, "Undoing", new Area(u.x(), u.y(), u.z(), grid, true, "Undone" + lost), 0);
		}));
	}

	/**
	 * Copies the selection {x0, y0, z0, x1, y1, z1} from what this client sees (read over a few ticks); {@code cut} erases
	 * it by command afterwards.
	 */
	public static void copy(int[] b, boolean cut) {
		if (busy()) {
			RmState.error("Wait for the paste to finish (End stops it)");
			return;
		}
		if (RmWorld.clientLevel() == null) {
			return;
		}
		int sx = b[3] - b[0] + 1;
		int sy = b[4] - b[1] + 1;
		int sz = b[5] - b[2] + 1;
		if ((long) sx * sy * sz > MAX_CELLS) {
			RmState.error("Too big to copy here (" + sx + "x" + sy + "x" + sz + ") - copy it in parts");
			return;
		}
		Clip clip = new Clip(sx, sy, sz);
		scan(b[0], b[1], b[2], sx, sy, sz, "Copying", (level, i, wx, wy, wz) -> {
			Object state = RmWorld.state(level, wx, wy, wz);
			clip.states[i] = state;
			if (!RmWorld.isAir(state)) {
				clip.blockEntities[i] = RmWorld.saveBe(level, wx, wy, wz);
			}
		}, () -> {
			Object level = RmWorld.clientLevel();
			if (level != null) {
				clip.entities.addAll(RmWorld.captureEntities(level, b[0], b[1], b[2], b[3], b[4], b[5]));
			}
			RmOps.setClipboard(clip);
			RmState.info("Copied " + clip.solidCount() + " blocks" + (clip.entities.isEmpty() ? "" : " + " + clip.entities.size() + " entities")
					+ " - Ctrl+V to paste (by command)");
			if (cut) {
				erase(b);
			}
		});
	}

	public static void cancel() {
		if (scan != null || planning != null) {
			RmState.info((scan != null ? scan.label : planning) + " stopped");
			scan = null;
			planning = null;
			epoch++;
		}
		if (job != null) {
			Job j = job;
			job = null;
			quietUntil = System.currentTimeMillis() + 3000;
			RmState.info(j.label + " stopped after " + j.next + " of " + j.commands.size() + " commands");
		}
	}

	public static void reset() {
		job = null;
		scan = null;
		planning = null;
		epoch++;
		UNDO.clear();
		feedbackSeen = false;
		fillLimit = CommandPaste.FILL_LIMIT;
	}

	public static boolean running() {
		return busy();
	}

	/** "Pasting 42%  (120 / 286 commands)" for the overlay, or null. */
	public static String status() {
		Scan s = scan;
		if (s != null) {
			return s.label + " - reading the area " + (int) (progress() * 100) + "%";
		}
		String p = planning;
		if (p != null) {
			return p + " - planning";
		}
		Job j = job;
		if (j == null) {
			return null;
		}
		if (j.next >= j.commands.size()) {
			return j.label + " - checking";
		}
		return j.label + " " + (int) (progress() * 100) + "%  (" + j.next + " / " + j.commands.size() + " commands)";
	}

	public static double progress() {
		Scan s = scan;
		if (s != null) {
			return s.total() == 0 ? 0 : s.next / (double) s.total();
		}
		Job j = job;
		return j == null || j.commands.isEmpty() ? 0 : Math.min(1, j.next / (double) j.commands.size());
	}

	// ---- sending (client tick) ----

	public static void tick() {
		if (!registered) {
			registered = true;
			net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> !swallow(message));
		}
		if (scan != null) {
			tickScan();
			return;
		}
		Job j = job;
		if (j == null) {
			return;
		}
		if (blocker() != null) {
			job = null;
			RmState.error(j.label + " stopped: " + blocker());
			return;
		}
		j.sinceAck++;
		if (j.next < j.commands.size()) {
			int perTick = Math.max(1, RmSettings.get().serverCommandsPerTick);
			int budget = perTick;
			if (feedbackSeen) {
				if (j.sinceAck > 60) {
					feedbackSeen = false; // answers stopped coming: back to the plain rate
				} else {
					// the server answers every command: keep at most a few ticks' worth unanswered
					budget = Math.min(budget, Math.max(0, perTick * 4 - (j.next - j.acked)));
				}
			}
			for (int k = 0; k < budget && j.next < j.commands.size(); k++) {
				RmWorld.sendCommand(j.commands.get(j.next++));
			}
			return;
		}
		// all sent: wait for the answers (or a second without them), then check the area
		j.waitTicks++;
		boolean answered = feedbackSeen && j.acked >= j.commands.size();
		if (!answered && j.waitTicks < (feedbackSeen ? 100 : 20)) {
			return;
		}
		job = null;
		quietUntil = System.currentTimeMillis() + 3000;
		finish(j);
	}

	/** The area once the commands are through (read over a few ticks): what didn't land goes out once more, then the result. */
	private static void finish(Job j) {
		Area a = j.area;
		if (RmWorld.clientLevel() == null) {
			return;
		}
		CommandPaste.Grid check = new CommandPaste.Grid(a.grid().sx, a.grid().sy, a.grid().sz);
		CellVisitor reader = reader(check, null, null, new java.util.IdentityHashMap<>());
		int[] wrong = new int[1];
		scan(a.x(), a.y(), a.z(), check.sx, check.sy, check.sz, j.label, (level, i, wx, wy, wz) -> {
			String want = a.grid().target[i];
			if (want == null || CommandPaste.isAir(want) && !a.replaceAir()) {
				return;
			}
			reader.at(level, i, wx, wy, wz);
			String now = check.current[i];
			boolean ok = CommandPaste.isAir(want) ? CommandPaste.isAir(now)
					// redstone, fragile blocks and fluids change by themselves once placed (power, flow): the block is enough
					: CommandPaste.phaseOf(want) >= CommandPaste.COMPONENTS ? CommandPaste.path(want).equals(CommandPaste.path(now)) : want.equals(now);
			if (!ok) {
				check.target[i] = want;
				check.data[i] = a.grid().data[i];
				wrong[0]++;
			}
		}, () -> {
			String errors = j.errors > 0 ? "  ·  " + j.errors + " commands refused" + (j.lastError == null ? "" : " (" + j.lastError + ")") : "";
			if (wrong[0] == 0) {
				RmState.info(a.done() + errors);
				net.veloclient.velo.VeloClient.LOGGER.info("Redstone Mode by command: {}{}", a.done(), errors);
				return;
			}
			net.veloclient.velo.VeloClient.LOGGER.info("Redstone Mode by command: {} blocks wrong after pass {}{}", wrong[0], j.pass, errors);
			if (j.pass > 0) {
				RmState.error(a.done() + "  ·  " + wrong[0] + " blocks didn't come out right" + errors);
				return;
			}
			planAsync(check, a.x(), a.y(), a.z(), options(a.replaceAir()), j.label, plan -> {
				if (plan.commands.isEmpty()) {
					RmState.error(a.done() + "  ·  " + wrong[0] + " blocks didn't come out right" + errors);
				} else {
					job = new Job(plan.commands, j.label + " (fixing " + wrong[0] + ")", a, 1);
				}
			});
		});
	}

	/** Command answers while a paste runs (or shortly after) are counted and kept out of chat. */
	private static boolean swallow(Object message) {
		Job j = job;
		if (j == null && System.currentTimeMillis() > quietUntil) {
			return false;
		}
		List<String> keys = RmWorld.messageKeys(message);
		if (keys.isEmpty()) {
			return false;
		}
		for (String key : keys) {
			if (ACK.contains(key) || key.startsWith("commands.summon.success") || key.startsWith("commands.kill.success")
					|| key.startsWith("commands.tag.remove.success") || key.equals("commands.data.entity.modified")
					|| key.equals("argument.entity.notfound.entity")) {
				feedbackSeen = true;
				if (j != null) {
					j.acked++;
					j.sinceAck = 0;
				}
				return true;
			}
			if (key.equals("command.context.here") || key.equals("command.context.parse_error")) {
				return true; // the second line of an error
			}
			boolean error = key.equals(TOO_BIG) || key.startsWith("commands.summon.") || key.startsWith("command.unknown.") || key.startsWith("command.expected.")
					|| key.startsWith("argument.") || key.startsWith("parsing.") || key.startsWith("commands.data.");
			if (error) {
				if (j != null) {
					j.acked++;
					j.errors++;
					j.lastError = key;
					j.sinceAck = 0;
					if (key.equals(TOO_BIG)) {
						// this server allows less per /fill: smaller fills from now on (the check at the end sends what's missing)
						fillLimit = Math.max(64, fillLimit / 2);
					} else if (key.equals(UNKNOWN)) {
						job = null;
						RmState.error(j.label + " stopped: the server refused the command - you need OP");
					}
				}
				return true;
			}
		}
		return false;
	}
}

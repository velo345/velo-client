package net.veloclient.velo.devbuild.rewind.studio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.veloclient.velo.devbuild.rewind.RewindEdits;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A Rewind Studio project ({@code <name>.vstudio.json}): the cut. Lane 0 is the main track - its items follow each other
 * without gaps and overlap by the length of the transition between them. Lanes above it lie over the picture (images,
 * videos, texts, effect layers), lanes below zero are sound. All times are seconds.
 */
public final class StudioProject {

	public static final int VERSION = 1;

	public enum Kind {
		REWIND, VIDEO, IMAGE, COLOR, TEXT, LOOK, AUDIO;

		public boolean onMain() {
			return this == REWIND || this == VIDEO || this == IMAGE || this == COLOR;
		}

		/** Has a place on the screen (position, scale, rotation ...). */
		public boolean visual() {
			return this == VIDEO || this == IMAGE || this == COLOR || this == TEXT;
		}
	}

	/** A transition as used in the project: a preset's name, its own copy of the values and how long it takes. */
	public static final class Trans {
		public Transition look;
		public double seconds = 0.6;
	}

	/** How something comes in or goes out. All zero = it is just there. */
	public static final class InOut {
		public String name = "None";
		public double seconds = 0.5;
		/** Where it comes from, in text heights (texts) or picture heights (images, videos). */
		public double dx;
		public double dy;
		public double scale = 1;
		public double rot;
		public double alpha = 1;
		public double blur;
		public String ease = "Ease out";
		/** Texts: "All", "Line", "Word", "Letter" - the pieces that move on their own. */
		public String unit = "All";
		/** "Forward", "Backward", "Middle", "Random". */
		public String order = "Forward";
		/** 0 = all pieces together, 1 = one after the other. */
		public double stagger = 0.6;
		/** The pieces switch on hard instead of moving (typewriter). */
		public boolean type;

		public InOut copy() {
			return GSON.fromJson(GSON.toJson(this), InOut.class);
		}

		public boolean none() {
			return "None".equals(name) || seconds <= 0;
		}
	}

	/** Ends the id of a cut-out's own background item. */
	public static final String BACK = ":back";

	public static final class Item {
		public String id = newId();
		public Kind kind;
		public String name = "";
		public int lane;
		/** Main track: worked out by {@link #layout()}. */
		public double start;
		public double length = 5;
		/** Video, sound: where in the file it begins. */
		public double in;
		/** The whole file's length (video, sound), 0 = endless. */
		public double sourceLength;
		public String media;
		public boolean muted;
		public boolean hidden;
		/** Values over the item's own time (0 = its start). */
		public Anim props = new Anim();
		/** Post processing of this item alone (main track and look layers), item time. */
		public Anim look = new Anim();
		public Trans trans;
		public InOut inAnim = new InOut();
		public InOut outAnim = new InOut();
		public TypeStyle text;
		/** TEXT: shows what the voices say instead of a text of its own. */
		public Captions captions;
		/** AUDIO, VIDEO: what is said in it, and when. */
		public Speech speech;
		/** REWIND: the stretch of the recording with its camera, world and player settings. */
		public RewindEdits.Clip clip;
		/** REWIND: what was put into the scene. Times are the recording's own seconds, so cutting never moves them. */
		public Scene scene;
		/** REWIND: who is lifted off the world, what is behind them, their outline. */
		public Cut cut;

		public double end() {
			return start + length;
		}

		public double prop(String id, double t) {
			Param p = Items.param(kind, id);
			return p == null ? props.get(id, t, 0) : props.get(p, t);
		}

		public boolean audible() {
			return kind == Kind.AUDIO || kind == Kind.VIDEO;
		}
	}

	public static final class Marker {
		public double t;
		public String name = "";
		public int color = 0xFFC857;
	}

	public int version = VERSION;
	public String name = "Untitled";
	public int width = 1920;
	public int height = 1080;
	public int fps = 60;
	public List<Item> items = new ArrayList<>();
	public List<Marker> markers = new ArrayList<>();
	/** Post processing over everything, project time. */
	public Anim look = new Anim();
	/** The user's own transitions, looks, text styles, poses. */
	public List<Transition> transitions = new ArrayList<>();
	public Map<String, Map<String, Double>> looks = new TreeMap<>();
	/** Outlines of one's own for cut-outs. */
	public Map<String, Map<String, Double>> outlines = new TreeMap<>();
	public Map<Integer, Boolean> laneMuted = new TreeMap<>();
	public Map<Integer, Boolean> laneHidden = new TreeMap<>();
	/** The thumbnail maker's picture: the moment it was taken from. */
	public double posterTime;

	public static final Gson GSON = new GsonBuilder().create();
	private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().create();

	public static String newId() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	// ---- reading ----

	public List<Item> main() {
		List<Item> out = new ArrayList<>();
		for (Item i : items) {
			if (i.lane == 0) {
				out.add(i);
			}
		}
		return out; // list order is the order on the track
	}

	public Item item(String id) {
		for (Item i : items) {
			if (i.id.equals(id)) {
				return i;
			}
		}
		return null;
	}

	/** Puts the main track's items one after the other; a transition pulls the next one over the end of the last. */
	public void layout() {
		double at = 0;
		Item last = null;
		for (Item i : main()) {
			if (last == null) {
				i.start = 0;
			} else {
				i.start = at - overlap(last, i);
			}
			at = i.end();
			last = i;
		}
	}

	/** How long the transition between two neighbours really is: never more than half of either. */
	public static double overlap(Item a, Item b) {
		if (b.trans == null || b.trans.look == null) {
			return 0;
		}
		double limit = Math.min(a.length - (a.trans == null ? 0 : Math.min(a.trans.seconds, a.length / 2)), b.length / 2);
		return Math.max(0, Math.min(b.trans.seconds, limit));
	}

	public double length() {
		double end = 0;
		for (Item i : items) {
			end = Math.max(end, i.end());
		}
		return end;
	}

	/** The length of the main track alone. */
	public double mainLength() {
		double end = 0;
		for (Item i : main()) {
			end = Math.max(end, i.end());
		}
		return end;
	}

	/** What the main track shows at a moment: one item, or two and how far the transition between them is. */
	public record Shot(Item a, Item b, double mix) {
		public boolean transition() {
			return b != null;
		}
	}

	public Shot shot(double t) {
		List<Item> m = main();
		Item a = null;
		for (Item i : m) {
			if (t >= i.start - 1e-9 && t < i.end() - 1e-9) {
				if (a == null) {
					a = i;
				} else {
					double over = a.end() - i.start;
					return new Shot(a, i, Math.max(0, Math.min(1, (t - i.start) / Math.max(1e-6, over))));
				}
			}
		}
		if (a == null && !m.isEmpty() && t >= mainLength() - 1e-9 && t < mainLength() + 1e-3) {
			a = m.get(m.size() - 1); // the very last frame still shows the last clip
		}
		return new Shot(a, null, 0);
	}

	/** Items on the lanes above the main track at a moment, lowest first. */
	public List<Item> overlays(double t) {
		List<Item> out = new ArrayList<>();
		for (Item i : items) {
			if (i.lane > 0 && !i.hidden && !laneHidden.getOrDefault(i.lane, false) && t >= i.start && t < i.end()) {
				out.add(i);
			}
		}
		out.sort((x, y) -> Integer.compare(x.lane, y.lane));
		return out;
	}

	public int topLane() {
		int top = 0;
		for (Item i : items) {
			top = Math.max(top, i.lane);
		}
		return top;
	}

	public int bottomLane() {
		int low = 0;
		for (Item i : items) {
			low = Math.min(low, i.lane);
		}
		return low;
	}

	// ---- editing ----

	/** Adds to the main track: before the item that is under {@code t}'s nearer edge, or at the end (t &lt; 0). */
	public void insertMain(Item item, double t) {
		item.lane = 0;
		items.remove(item);
		if (t >= 0) {
			for (Item o : main()) {
				if (t < o.start + o.length / 2) {
					items.add(items.indexOf(o), item);
					layout();
					return;
				}
			}
		}
		items.add(item);
		layout();
	}

	/** Adds over (dir 1) or under (dir -1) the main track on the first lane with room at that time. */
	public void insertFree(Item item, double t, int dir) {
		item.start = Math.max(0, t);
		int lane = dir;
		while (!free(lane, item, item.start, item.length)) {
			lane += dir;
		}
		item.lane = lane;
		if (!items.contains(item)) {
			items.add(item);
		}
	}

	public boolean free(int lane, Item self, double start, double length) {
		for (Item i : items) {
			if (i != self && i.lane == lane && start < i.end() - 1e-6 && start + length > i.start + 1e-6) {
				return false;
			}
		}
		return true;
	}

	/** Moves a free item, keeping its lane if there is room and going outwards otherwise. */
	public void place(Item item, double start, int lane) {
		start = Math.max(0, start);
		int dir = item.kind == Kind.AUDIO ? -1 : 1;
		if (lane * dir < 1) {
			lane = dir;
		}
		while (!free(lane, item, start, item.length)) {
			lane += dir;
		}
		item.start = start;
		item.lane = lane;
	}

	/** Cuts an item in two at a moment of the project; the second half, or null if the cut is not inside it. */
	public Item split(Item item, double t) {
		double at = t - item.start;
		if (at < 0.02 || at > item.length - 0.02) {
			return null;
		}
		Item right = copy(item);
		right.trans = null;
		right.start = t;
		right.length = item.length - at;
		right.props.shift(-at);
		right.look.shift(-at);
		if (right.cut != null) {
			right.cut.values.shift(-at);
		}
		right.inAnim = new InOut();
		item.outAnim = new InOut();
		if (item.kind == Kind.REWIND) {
			double tick = ClipTime.of(item).tick(at);
			int cut = Math.max(1, Math.min(item.clip.length - 1, (int) Math.round(tick)));
			right.clip.start = item.clip.start + cut;
			right.clip.length = item.clip.length - cut;
			shiftTracks(right.clip, cut);
			item.clip.length = cut;
			ClipTime.forget(item);
			item.length = ClipTime.of(item).seconds();
			right.length = ClipTime.of(right).seconds();
		} else {
			right.in = item.in + Items.sourceSpan(item, at);
			item.length = at;
		}
		items.add(items.indexOf(item) + 1, right);
		layout();
		return right;
	}

	static void shiftTracks(RewindEdits.Clip c, int by) {
		for (RewindEdits.Track t : c.tracks.values()) {
			TreeMap<Integer, RewindEdits.Key> moved = new TreeMap<>();
			t.keys.forEach((k, v) -> moved.put(k - by, v));
			t.keys.clear();
			t.keys.putAll(moved);
		}
	}

	/** Trims the front (left) or the back to a new length; keys stay on the picture they were set on. */
	public void trim(Item item, boolean left, double to) {
		if (item.kind == Kind.REWIND) {
			trimRewind(item, left, to);
			layout();
			return;
		}
		double limit = item.sourceLength > 0 ? item.sourceLength : Double.MAX_VALUE;
		if (left) {
			double by = to - item.start;
			by = Math.max(by, item.lane == 0 ? -1e9 : -item.start);
			by = Math.min(by, item.length - 0.05);
			if (item.sourceLength > 0) {
				double speed = Math.max(0.05, Items.speed(item, 0));
				by = Math.max(by, -item.in / speed);
			}
			if (item.lane != 0 && !free(item.lane, item, item.start + by, item.length - by)) {
				return;
			}
			if (item.sourceLength > 0) {
				item.in += by * Math.max(0.05, Items.speed(item, 0));
			}
			item.start += by;
			item.length -= by;
			item.props.shift(-by);
			item.look.shift(-by);
			if (item.cut != null) {
				item.cut.values.shift(-by);
			}
		} else {
			double length = Math.max(0.05, to - item.start);
			if (item.sourceLength > 0) {
				double speed = Math.max(0.05, Items.speed(item, 0));
				length = Math.min(length, (limit - item.in) / speed);
			}
			if (item.lane != 0 && !free(item.lane, item, item.start, length)) {
				return;
			}
			item.length = length;
		}
		layout();
	}

	private void trimRewind(Item item, boolean left, double to) {
		ClipTime time = ClipTime.of(item);
		double at = to - item.start;
		if (left) {
			int by = (int) Math.round(at >= 0 ? time.tick(at) : at * 20);
			by = Math.max(-item.clip.start, Math.min(item.clip.length - 2, by));
			if (by == 0) {
				return;
			}
			item.clip.start += by;
			item.clip.length -= by;
			shiftTracks(item.clip, by);
			item.look.shift(-time.seconds(by));
			if (item.cut != null) {
				item.cut.values.shift(-time.seconds(by));
			}
			item.props.shift(-time.seconds(by));
		} else {
			int length = (int) Math.round(at <= time.seconds() ? time.tick(at) : item.clip.length + (at - time.seconds()) * 20);
			int max = item.sourceLength > 0 ? (int) Math.round(item.sourceLength * 20) - item.clip.start : length;
			item.clip.length = Math.max(2, Math.min(max, length));
		}
		ClipTime.forget(item);
		item.length = ClipTime.of(item).seconds();
	}

	/** Moves a main track item so that it sits at the place under {@code t}. */
	public void reorder(Item item, double t) {
		items.remove(item);
		layout();
		insertMain(item, t);
	}

	public void remove(Item item) {
		items.remove(item);
		layout();
	}

	public static Item copy(Item item) {
		Item c = GSON.fromJson(GSON.toJson(item), Item.class);
		c.id = newId();
		return c;
	}

	/** Snapping points in the project: every edge, marker and the start. */
	public List<Double> snaps(Item without) {
		List<Double> out = new ArrayList<>();
		out.add(0.0);
		for (Item i : items) {
			if (i != without) {
				out.add(i.start);
				out.add(i.end());
			}
		}
		markers.forEach(m -> out.add(m.t));
		return out;
	}

	// ---- file ----

	public String json() {
		return GSON.toJson(this);
	}

	public static StudioProject fromJson(String json) {
		StudioProject p = GSON.fromJson(json, StudioProject.class);
		if (p == null || p.items == null) {
			throw new IllegalArgumentException("not a studio project");
		}
		if (p.version > VERSION) {
			throw new IllegalArgumentException("made with a newer Velo Client");
		}
		p.items.removeIf(i -> i == null || i.kind == null || i.kind == Kind.REWIND && (i.clip == null || i.media == null));
		for (Item i : p.items) {
			i.props = i.props == null ? new Anim() : i.props;
			i.look = i.look == null ? new Anim() : i.look;
			i.inAnim = i.inAnim == null ? new InOut() : i.inAnim;
			i.outAnim = i.outAnim == null ? new InOut() : i.outAnim;
			if (i.kind == Kind.REWIND && i.scene == null) {
				i.scene = new Scene();
			}
			if (i.kind == Kind.TEXT && i.text == null) {
				i.text = new TypeStyle();
			}
		}
		p.layout();
		return p;
	}

	public static StudioProject load(Path file) throws Exception {
		return fromJson(Files.readString(file, StandardCharsets.UTF_8));
	}

	/** Writes next to the old file first, so a crash never leaves half a project. */
	public void save(Path file) throws Exception {
		Files.createDirectories(file.toAbsolutePath().getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(tmp, PRETTY.toJson(this), StandardCharsets.UTF_8);
		if (Files.exists(file)) {
			Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
	}
}

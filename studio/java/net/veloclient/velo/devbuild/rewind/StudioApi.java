package net.veloclient.velo.devbuild.rewind;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import net.veloclient.velo.devbuild.rewind.studio.Effects;
import net.veloclient.velo.devbuild.rewind.studio.Model;
import net.veloclient.velo.devbuild.rewind.studio.ModelFiles;
import net.veloclient.velo.devbuild.rewind.studio.Anim;
import net.veloclient.velo.devbuild.rewind.studio.BuildPlan;
import net.veloclient.velo.devbuild.rewind.studio.Captions;
import net.veloclient.velo.devbuild.rewind.studio.Cut;
import net.veloclient.velo.devbuild.rewind.studio.Ease;
import net.veloclient.velo.devbuild.rewind.studio.Items;
import net.veloclient.velo.devbuild.rewind.studio.Lamps;
import net.veloclient.velo.devbuild.rewind.studio.Look;
import net.veloclient.velo.devbuild.rewind.studio.Param;
import net.veloclient.velo.devbuild.rewind.studio.Poses;
import net.veloclient.velo.devbuild.rewind.studio.Scene;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Item;
import net.veloclient.velo.devbuild.rewind.studio.StudioProject.Kind;
import net.veloclient.velo.devbuild.rewind.studio.Transition;
import net.veloclient.velo.devbuild.rewind.studio.TypeRaster;
import net.veloclient.velo.devbuild.rewind.studio.TypeStyle;
import net.veloclient.velo.devbuild.rewind.studio.Voices;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Rewind Studio for programs: everything the editor can do, as calls below {@code /studio} of the AI API. Runs on the
 * API's own thread and hops onto the game's for each step, so it can wait for a world to load. Times are always
 * seconds of the project, whatever a value is kept in.
 */
final class StudioApi {

	record Answer(byte[] bytes, String type) {
	}

	static final class Problem extends RuntimeException {
		final int status;

		Problem(int status, String message) {
			super(message);
			this.status = status;
		}
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	/** One picture at a time: a grab and an export use the same renderer. */
	private static final Object RENDER = new Object();

	/** The part of the guide about the studio. */
	static final String DOCS = """

			## Rewind Studio: the video editor (/studio)

			Everything the in-game editor can do: a timeline with recordings, videos, pictures, sounds, texts and color
			filters; cameras, actors, builds, 3D text, 3D models, effects and lights inside a recording; voiceover and subtitles; export and
			thumbnails. Prefer this over the older `/edits` calls for anything new.

			- **All times are seconds of the project** (the timeline), never ticks.
			- Every change is one undo step and saves itself. A failed call changes nothing. Errors: `{"error": "..."}` says what to do.
			- `item` and `thing` take an id or a unique name.
			- Lane 0 is the main track (recordings, videos, pictures, colors; it closes gaps itself). Lanes above 0 lie over the
			  picture (videos, pictures, colors, texts, looks). Lanes below 0 are sound. Recordings only go on the main track.
			- Values take numbers, `true/false`, option names and `"#RRGGBB"` colors. Keyframes are `[seconds, value, "easing"]`.
			- After changes look at the result: `GET /studio/sheet` or `GET /studio/frame?t=3`.

			| Call | Body / query | Returns |
			|---|---|---|
			| GET /studio | | is a project open, its clips, playhead, `ready`, voice job, export |
			| GET /studio/list | `what=` params, transitions, looks, designs, fonts, values, moves, layouts, eases, poses, entities, types, gear, builds, lights, effects (with their layers), models, cutouts, subtitles, voices, projects, recordings; `find=`; for params `of=` | names to use in the calls below |
			| POST /studio/open | `{"new": true, "name"}` or `{"recording": file}` or `{"project": file}`, optional `width height fps` | the state |
			| POST /studio/close | | |
			| GET /studio/item | `item=` and optional `thing=` | the raw JSON, plus `values` with keyframes in project seconds, `things`, subtitle `lines` |
			| POST /studio/add | `{"file": path, "at", "main": true, "lane", "length", "layout"}`; `{"type": "text", "text", "design", "at", "length"}`; `{"type": "look", "look"}`; `{"type": "color", "main"}`; all take `name values keys` | the new clip |
			| POST /studio/set | `{"item", "thing", "target", "values": {id: v}, "keys": {id: [[s, v, ease]]}, "clear": [ids]}` | the values |
			| POST /studio/apply | `{"item", "thing", ...}` with `look`, `design`, `layout` (+ `glide` seconds), `in`, `out`, `subtitles`, `pose`, `motion` (+ `at`, `seconds`) | |
			| POST /studio/edit | `{"item", "action"}`: split `at`, trim `start end`, length `seconds`, move `at lane`, delete, duplicate `at`, mute, unmute, hide, show | |
			| POST /studio/transition | `{"item", "name", "seconds"}` (the clip that comes in) or `{"all": true, ...}`; name "none" removes | |
			| POST /studio/cutout | `{"item", "style", "stay", "who": [uuids], "back", "file", "on", "values"}` | |
			| POST /studio/scene | see below | the thing |
			| POST /studio/voice | see below | the clip |
			| POST /studio/time | `{"t": 4.5}`, `{"play": true}` | waits until the frame is there; tells the camera's position |
			| POST /studio/undo | `{"by": 1}`, negative redoes | |
			| GET /studio/frame | `t width format=png or jpg` | one finished frame, as exported |
			| GET /studio/sheet | `count from to columns width` | many frames in one picture |
			| POST /studio/export | `{"width", "height", "fps", "quality": 0..2}` | poll GET /studio/export until `DONE`, `file` is the MP4 |
			| POST /studio/export/cancel | | |
			| POST /studio/thumbnail | `{"at", "width", "height"}` | `file`, a PNG (see-through where the cut-out's background is Transparent) |
			| GET, PUT /studio/project | the whole project JSON | for tools that write it themselves |
			| POST /studio/patch | `{"item", "thing", "patch": {...}}` | JSON merge patch on the raw project; its keyframes are NOT in project seconds |

			### Targets of /studio/set
			- `props` (default): position, size, rotation, opacity, volume, speed, the text's colors... whatever the clip or thing has.
			  A video over a video is a clip on lane 1 with `x y scale rot` keyframes.
			- `look`: color grading, filters, blur, glow, vignette. Without an `item` it is the whole film's.
			- `camera`: the recording's own camera, `cam_x cam_y cam_z cam_yaw cam_pitch cam_roll fov cam_shake`. Take the numbers
			  from `POST /studio/time`, then set keyframes for all five of them.
			- `cutout`, `transition`: their settings.
			- `pose` (with a `thing`): `<part>.<axis>`, parts from `GET /studio/item?item=&thing=`.
			`GET /studio/list?what=params` lists the groups, `&of=look` one of them with ranges and options.

			### Things in the scene
			`POST /studio/scene {"action": "add", "type": ...}`. The recording is `item`, or the one at the playhead.
			- Where: `x y z`, or as the camera sees it `right up away` (blocks). Without a height it stands on the ground.
			- `actor`: `"entity": "villager"` (any mob, `what=types`) or `"player": "Name"`; `gear {"mainhand": "diamond_sword"}`, `baby`
			- `recorded`: `"uuid"` of somebody who was recorded (`what=entities`), to pose, hide, resize or color them
			- `build`: `"file"` schematic (.schem, .litematic, .nbt), `order`, `move`, `ease`, `reverse`, `sound`, `turn` 0..3, `at`, `seconds` it takes to build (0 = just stands there)
			- `text`: `text`, `design`, `font`, `in`, `out`; glows light up the world
			- `light`: `preset` (`what=lights`), `picture` (projected, or shown on an Area light); color, strength, reach, shape, pattern, movement in `values`
			- `model`: `file` (.glb .gltf .bbmodel .obj), `animation`, `animation2` with `mix` in `values`; `speed`, `start`, `end`, `tint`, `opacity`. 409 = still reading, send it again.
			- `effect`: `preset` (`what=effects`), `picture` as the particle. Its layers are things of their own (`layerOf`) and can be changed one by one.
			- `light`, `model`, `effect` take `follow`: "camera", somebody's name or uuid, or another thing; `x y z` are then right (-x), up, in front. null lets go.
			- All: `name`, `hidden`, `from`, `to`, `values`, `keys`. `change` with a `thing` alters it, `copy` with `count dx dz` makes a crowd, `remove` deletes.
			Then `POST /studio/apply {"item", "thing", "motion": "Walk", "at": 2, "seconds": 4}` or `"pose"`. Mobs have other poses than players (`what=poses`).

			### Texts
			`{stopwatch}`-like placeholders count by themselves: `what=values`. `in`/`out` is the name of a move, or
			`{"name", "seconds", "unit": "Letter", "order", "stagger", "ease"}` (`what=moves` shows every field).

			### Voice
			- `{"action": "speak", "text", "voice", "pace": 1, "at"}`; an empty line in the text starts the next clip
			- `{"action": "again", "item", "text", "voice"}`, `{"action": "fit", "item", "seconds"}` changes the speed so it takes that long
			- `{"action": "listen", "item"}` finds the words in any sound or video, `{"action": "words", "item", "text"}` corrects them
			- `{"action": "subtitles", "style"}` writes subtitles for everything spoken and keeps following it; move and style that clip like a text
			- 409 with a size in MB: a free voice has to be downloaded once. Ask the user, then send `"download": true`.
			- ElevenLabs voices cost the user's own credits: only use them when asked to.
			- `"wait": false` returns at once, `GET /studio` shows `voice`.

			### Recipe: a short from a recording
			```
			POST /studio/open {"recording": "my clip", "width": 1080, "height": 1920, "fps": 60}
			POST /studio/edit {"item": "<id>", "action": "split", "at": 4}
			POST /studio/transition {"all": true, "name": "Whip left", "seconds": 0.5}
			POST /studio/scene {"action": "add", "type": "actor", "entity": "villager", "right": 1.5, "away": 5}
			POST /studio/apply {"item": "<id>", "thing": "Villager", "motion": "Nod", "at": 1}
			POST /studio/add {"type": "text", "text": "Wait for it", "at": 0.5, "length": 2}
			POST /studio/voice {"action": "speak", "text": "Nobody saw this coming.", "at": 0.3}
			POST /studio/voice {"action": "subtitles"}
			GET  /studio/sheet?count=8
			POST /studio/export {"quality": 2}
			```
			""";

	private StudioApi() {
	}

	// ---- plumbing ----

	static Answer handle(String method, String path, Map<String, String> q, JsonObject b) throws Exception {
		try {
			return route(method, path, q, b);
		} catch (JsonParseException | IllegalStateException | UnsupportedOperationException | ClassCastException | NumberFormatException e) {
			throw new Problem(400, "a field has the wrong type: " + e.getMessage());
		} catch (IllegalArgumentException | java.time.DateTimeException e) {
			throw new Problem(400, String.valueOf(e.getMessage()));
		}
	}

	private static Answer json(JsonElement e) {
		return new Answer(GSON.toJson(e).getBytes(StandardCharsets.UTF_8), "application/json");
	}

	private static <T> T game(Supplier<T> task) throws Exception {
		CompletableFuture<T> f = new CompletableFuture<>();
		StudioWorld.run(() -> {
			try {
				f.complete(task.get());
			} catch (Throwable e) {
				f.completeExceptionally(e);
			}
		});
		try {
			return f.get(20, TimeUnit.SECONDS);
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException r) {
				throw r;
			}
			throw e;
		} catch (TimeoutException e) {
			throw new Problem(409, "the game is busy, try again");
		}
	}

	private static boolean until(double seconds, BooleanSupplier test) throws Exception {
		long end = System.nanoTime() + (long) (seconds * 1e9);
		while (!game(test::getAsBoolean)) {
			if (System.nanoTime() > end) {
				return false;
			}
			Thread.sleep(40);
		}
		return true;
	}

	private static StudioProject project() {
		if (Studio.project == null) {
			throw new Problem(409, "no project is open - POST /studio/open {\"new\": true} or {\"recording\": \"...\"} first");
		}
		return Studio.project;
	}

	private static StudioProject editable() {
		StudioProject p = project();
		if (StudioExport.busy()) {
			throw new Problem(409, "a video is being rendered - wait for GET /studio/export or POST /studio/export/cancel");
		}
		return p;
	}

	/** A change that is one undo step, answered with what it touched. */
	private static Answer change(Supplier<JsonElement> what) throws Exception {
		return json(game(() -> {
			String was = editable().json();
			JsonElement e;
			try {
				e = what.get();
			} catch (RuntimeException x) {
				// a mistake in the middle must not leave half of it
				Studio.project = StudioProject.fromJson(was);
				Studio.seek(Studio.time);
				if (StudioScreen.showing()) {
					StudioScreen.gui().changedOutside();
				}
				throw x;
			}
			finish();
			JsonObject o = done();
			if (e != null) {
				o.add("result", e);
			}
			return o;
		}));
	}

	private static void finish() {
		Studio.commit();
		if (StudioScreen.showing()) {
			StudioScreen.gui().changedOutside();
		}
	}

	private static JsonObject done() {
		JsonObject o = new JsonObject();
		o.addProperty("ok", true);
		return o;
	}

	// ---- reading the request ----

	private static boolean has(JsonObject b, String key) {
		return b.has(key) && !b.get(key).isJsonNull();
	}

	private static String str(JsonObject b, String key) {
		if (!has(b, key)) {
			throw new Problem(400, "missing \"" + key + "\"");
		}
		return b.get(key).getAsString();
	}

	private static String str(JsonObject b, String key, String def) {
		return has(b, key) ? b.get(key).getAsString() : def;
	}

	private static double num(JsonObject b, String key, double def) {
		if (!has(b, key)) {
			return def;
		}
		return finite(b.get(key).getAsDouble(), key);
	}

	private static double finite(double v, String what) {
		if (!Double.isFinite(v)) {
			throw new Problem(400, what + " must be a number");
		}
		return v;
	}

	private static int whole(JsonObject b, String key, int def, int min, int max) {
		return (int) Math.max(min, Math.min(max, Math.round(num(b, key, def))));
	}

	private static boolean flag(JsonObject b, String key, boolean def) {
		return has(b, key) ? b.get(key).getAsBoolean() : def;
	}

	private static double num(Map<String, String> q, String key, double def) {
		return q.containsKey(key) ? finite(Double.parseDouble(q.get(key)), key) : def;
	}

	/** The one of a list that is meant, whatever its case. */
	private static String one(String given, Collection<String> of, String what) {
		for (String s : of) {
			if (s.equalsIgnoreCase(given)) {
				return s;
			}
		}
		String low = given.toLowerCase(Locale.ROOT);
		List<String> near = of.stream().filter(s -> s.toLowerCase(Locale.ROOT).contains(low)).limit(8).toList();
		if (near.size() == 1) {
			return near.get(0);
		}
		throw new Problem(404, "no " + what + " \"" + given + "\"" + (!near.isEmpty() ? " - did you mean " + String.join(", ", near) + "?"
				: of.size() <= 20 ? " - there are: " + String.join(", ", of) : " - see GET /studio/list"));
	}

	private static Item item(String ref) {
		StudioProject p = project();
		Item i = p.item(ref);
		if (i != null) {
			return i;
		}
		List<Item> l = p.items.stream().filter(x -> x.name.equalsIgnoreCase(ref)).toList();
		if (l.size() == 1) {
			return l.get(0);
		}
		throw new Problem(404, l.isEmpty() ? "no clip \"" + ref + "\" - GET /studio lists their ids" : l.size() + " clips are called \"" + ref + "\", use the id");
	}

	private static Item item(JsonObject b) {
		return item(str(b, "item"));
	}

	private static Scene.Thing thing(Item i, String ref) {
		if (i.kind != Kind.REWIND) {
			throw new Problem(400, "only clips from a recording have a scene");
		}
		if (i.scene != null) {
			Scene.Thing t = i.scene.thing(ref);
			if (t != null) {
				return t;
			}
			if (i.scene.actors.containsKey(ref)) {
				return i.scene.actors.get(ref);
			}
			List<Scene.Thing> l = i.scene.things().stream().filter(x -> x.name.equalsIgnoreCase(ref)).toList();
			if (l.size() == 1) {
				return l.get(0);
			}
			if (l.size() > 1) {
				throw new Problem(404, l.size() + " things are called \"" + ref + "\", use the id");
			}
		}
		throw new Problem(404, "nothing \"" + ref + "\" in the scene of this clip - GET /studio/item?item=" + i.id + " lists what is there");
	}

	/** The recording's clip a scene call is about: the named one, or the one at the playhead. */
	private static Item stage(JsonObject b) {
		if (has(b, "item")) {
			Item i = item(b);
			if (i.kind != Kind.REWIND) {
				throw new Problem(400, "only clips from a recording have a scene");
			}
			return i;
		}
		StudioProject p = project();
		Item best = null;
		for (Item i : p.main()) {
			if (i.kind == Kind.REWIND && (best == null || i.start <= Studio.time)) {
				best = i;
			}
		}
		if (best == null) {
			throw new Problem(409, "there is no recording in the project - POST /studio/add {\"file\": \"....vrewind\"}");
		}
		return best;
	}

	/** Has a clip's world loaded, moving the playhead into it if needed. Its times can only be told then. */
	private static void bring(String id) throws Exception {
		game(() -> {
			editable();
			Item i = item(id);
			Studio.play(false);
			if (Studio.time < i.start || Studio.time >= i.end() || Studio.live() != i) {
				Studio.seek(Math.max(i.start + 0.02, Math.min(i.end() - 0.02, Studio.time)));
			}
			return null;
		});
		if (!until(60, () -> {
			Item i = item(id);
			return Studio.broken(i) || Studio.live() == i && !Studio.waiting && StudioWorld.camera() != null;
		})) {
			throw new Problem(409, "the recording is still loading, try again in a moment");
		}
		game(() -> {
			Item i = item(id);
			if (Studio.broken(i)) {
				throw new Problem(409, Studio.problem(i));
			}
			return null;
		});
	}

	private static Set<String> body(String item, String thing) throws Exception {
		until(5, () -> !StudioScene.parts(actor(thing(item(item), thing))).isEmpty());
		return game(() -> {
			Set<String> parts = StudioScene.parts(actor(thing(item(item), thing)));
			if (parts.isEmpty()) {
				throw new Problem(409, "this body isn't drawn right now - POST /studio/time to a moment where it is there");
			}
			return Set.copyOf(parts);
		});
	}

	private static Scene.Actor actor(Scene.Thing t) {
		if (t instanceof Scene.Actor a) {
			return a;
		}
		throw new Problem(400, "\"" + t.name + "\" has no body - poses are for players and mobs");
	}

	// ---- values ----

	private static double value(Param p, JsonElement e) {
		if (!e.isJsonPrimitive()) {
			throw new Problem(400, p.id() + " needs a number" + (p.options().isEmpty() ? "" : " or a name"));
		}
		var v = e.getAsJsonPrimitive();
		if (v.isBoolean()) {
			return v.getAsBoolean() ? 1 : 0;
		}
		if (v.isNumber()) {
			return p.clamp(finite(v.getAsDouble(), p.id()));
		}
		String s = v.getAsString();
		if (p.type() == Param.Type.CHOICE) {
			for (int i = 0; i < p.options().size(); i++) {
				if (p.options().get(i).equalsIgnoreCase(s)) {
					return i;
				}
			}
			throw new Problem(400, p.id() + " is one of: " + String.join(", ", p.options()));
		}
		Double d = p.parse(s);
		if (d == null) {
			throw new Problem(400, "can't read \"" + s + "\" as " + p.id());
		}
		return d;
	}

	private static Param param(Target t, String id) {
		Param p = t.param(id);
		if (p == null) {
			throw new Problem(400, "there is no value \"" + id + "\" here - GET /studio/list?what=params lists them all");
		}
		return p;
	}

	private static String ease(Target t, String name) {
		return name.startsWith("bezier") || name.contains("(") ? name : one(name, t.eases(), "easing");
	}

	/** {values: {id: v}, keys: {id: [[seconds, v, ease]]}, clear: [ids]} */
	private static void values(Target t, JsonObject b) {
		if (has(b, "clear")) {
			for (JsonElement e : b.getAsJsonArray("clear")) {
				t.clear(param(t, e.getAsString()).id());
			}
		}
		if (has(b, "values")) {
			b.getAsJsonObject("values").entrySet().forEach(e -> {
				Param p = param(t, e.getKey());
				double v = value(p, e.getValue());
				// one value for the whole time, also where keyframes were
				t.clear(p.id());
				boolean auto = Target.auto;
				Target.auto = false;
				t.set(p, v);
				Target.auto = auto;
			});
		}
		if (has(b, "keys")) {
			b.getAsJsonObject("keys").entrySet().forEach(e -> {
				Param p = param(t, e.getKey());
				for (JsonElement k : e.getValue().getAsJsonArray()) {
					double at;
					double v;
					String ease = null;
					if (k.isJsonArray()) {
						JsonArray a = k.getAsJsonArray();
						if (a.size() < 2) {
							throw new Problem(400, "a keyframe is [seconds, value] or [seconds, value, \"easing\"]");
						}
						at = finite(a.get(0).getAsDouble(), "seconds");
						v = value(p, a.get(1));
						ease = a.size() > 2 && !a.get(2).isJsonNull() ? a.get(2).getAsString() : null;
					} else {
						JsonObject o = k.getAsJsonObject();
						at = num(o, "t", 0);
						if (!has(o, "v")) {
							throw new Problem(400, "a keyframe needs \"t\" and \"v\"");
						}
						v = value(p, o.get("v"));
						ease = str(o, "ease", null);
					}
					double local = t.fromProject(at);
					t.put(p.id(), local, v);
					if (ease != null) {
						double there = t.near(p.id(), local);
						t.ease(p.id(), Double.isNaN(there) ? local : there, ease(t, ease));
					}
				}
			});
		}
	}

	private static JsonElement shown(Param p, double v) {
		JsonObject o = new JsonObject();
		switch (p.type()) {
			case COLOR, CHOICE -> o.addProperty("value", p.show(v));
			case TOGGLE -> o.addProperty("value", v >= 0.5);
			default -> o.addProperty("value", round(v));
		}
		return o.get("value");
	}

	private static double round(double v) {
		return Math.round(v * 10000) / 10000.0;
	}

	/** What was set, with keyframes in the project's seconds. */
	private static JsonObject shown(Target t, Collection<String> ids) {
		JsonObject o = new JsonObject();
		for (String id : ids) {
			Param p = t.param(id);
			if (p == null || !t.has(id)) {
				continue;
			}
			List<Double> times = t.times(id);
			if (times.isEmpty()) {
				o.add(id, shown(p, t.get(p, 0)));
				continue;
			}
			JsonArray keys = new JsonArray();
			for (double at : times) {
				JsonArray k = new JsonArray();
				k.add(round(t.toProject(at)));
				k.add(shown(p, t.get(p, at)));
				k.add(t.ease(id, at));
				keys.add(k);
			}
			JsonObject a = new JsonObject();
			a.add("keys", keys);
			o.add(id, a);
		}
		return o;
	}

	private static Set<String> ids(Anim a) {
		Set<String> s = new java.util.TreeSet<>(a.base.keySet());
		s.addAll(a.keys.keySet());
		return s;
	}

	private static Target target(JsonObject b) {
		String what = str(b, "target", "props").toLowerCase(Locale.ROOT);
		StudioProject p = project();
		if (!has(b, "item")) {
			if (what.equals("look") && !has(b, "thing")) {
				return StudioGui.look(p);
			}
			throw new Problem(400, "say which \"item\" (only {\"target\": \"look\"} works without: the film's look)");
		}
		Item i = item(b);
		if (has(b, "thing")) {
			Scene.Thing t = thing(i, str(b, "thing"));
			return switch (what) {
				case "props" -> StudioGui.thing(t, i);
				case "pose" -> StudioGui.pose(actor(t), i);
				default -> throw new Problem(400, "a thing's target is props or pose");
			};
		}
		return switch (what) {
			case "props" -> StudioGui.props(i);
			case "look" -> StudioGui.look(i);
			case "camera", "clip", "world" -> {
				if (i.clip == null) {
					throw new Problem(400, "only clips from a recording have a camera");
				}
				yield StudioGui.tracks(i);
			}
			case "cutout" -> StudioGui.cutOut(cut(i));
			case "transition" -> {
				if (i.trans == null) {
					throw new Problem(409, "this clip comes in without a transition - POST /studio/transition first");
				}
				yield StudioGui.cut(i, p);
			}
			default -> throw new Problem(400, "target is one of props, look, camera, cutout, transition - or props, pose of a \"thing\"");
		};
	}

	private static Item cut(Item i) {
		if (i.kind != Kind.REWIND) {
			throw new Problem(400, "only recordings can be cut out");
		}
		if (i.cut == null) {
			i.cut = Cut.fresh();
		}
		return i;
	}

	// ---- calls ----

	private static Answer route(String method, String path, Map<String, String> q, JsonObject b) throws Exception {
		return switch (method + " " + path) {
			case "GET /studio" -> json(game(StudioApi::state));
			case "GET /studio/list" -> json(game(() -> list(q)));
			case "GET /studio/project" -> json(game(() -> StudioProject.GSON.toJsonTree(project())));
			case "PUT /studio/project" -> change(() -> {
				replace(b);
				return state();
			});
			case "GET /studio/item" -> json(game(() -> describe(q)));
			case "POST /studio/open" -> open(b);
			case "POST /studio/close" -> {
				JsonElement ok = game(() -> {
					if (StudioScreen.showing()) {
						StudioScreen.gui().leave.run();
					} else {
						Studio.close();
					}
					return done();
				});
				// Leaving the world drops everything the game was asked to do meanwhile, also the next call: wait for it here
				// without asking the game.
				for (int i = 0; i < 100 && (RewindPlayer.current() != null || StudioWorld.here()); i++) {
					Thread.sleep(50);
				}
				Thread.sleep(100);
				yield json(ok);
			}
			case "POST /studio/add" -> add(b);
			case "POST /studio/set" -> set(b);
			case "POST /studio/patch" -> change(() -> patch(b));
			case "POST /studio/apply" -> apply(b);
			case "POST /studio/edit" -> change(() -> edit(b));
			case "POST /studio/transition" -> change(() -> transition(b));
			case "POST /studio/cutout" -> change(() -> cutout(b));
			case "POST /studio/scene" -> scene(b);
			case "POST /studio/voice" -> voice(b);
			case "POST /studio/time" -> time(b);
			case "POST /studio/undo" -> json(game(() -> {
				editable();
				int by = whole(b, "by", 1, -200, 200);
				if (by > 0 ? !Studio.canUndo() : !Studio.canRedo()) {
					throw new Problem(409, by > 0 ? "nothing to undo" : "nothing to redo");
				}
				Studio.undo(-by);
				finish();
				return done();
			}));
			case "GET /studio/frame" -> frame(q);
			case "GET /studio/sheet" -> sheet(q);
			case "GET /studio/export" -> json(game(StudioApi::export));
			case "POST /studio/export" -> export(b);
			case "POST /studio/export/cancel" -> json(game(() -> {
				StudioExport.cancel();
				return done();
			}));
			case "POST /studio/thumbnail" -> thumbnail(b);
			default -> throw new Problem(404, "unknown: " + method + " " + path + " (GET / explains every call)");
		};
	}

	// ---- state ----

	private static JsonObject state() {
		JsonObject o = new JsonObject();
		StudioProject p = Studio.project;
		o.addProperty("open", p != null);
		o.addProperty("editorShown", StudioScreen.showing());
		if (Studio.message != null && !Studio.message.isEmpty()) {
			o.addProperty("message", Studio.message);
		}
		if (p != null) {
			o.addProperty("name", p.name);
			o.addProperty("file", String.valueOf(Studio.file));
			o.addProperty("width", p.width);
			o.addProperty("height", p.height);
			o.addProperty("fps", p.fps);
			o.addProperty("length", round(p.length()));
			o.addProperty("time", round(Studio.time));
			o.addProperty("playing", Studio.playing);
			o.addProperty("ready", !Studio.waiting && !Studio.loading(Studio.time));
			o.addProperty("canUndo", Studio.canUndo());
			JsonArray items = new JsonArray();
			p.items.stream().sorted(java.util.Comparator.comparingInt((Item i) -> i.lane).thenComparingDouble(i -> i.start)).forEach(i -> items.add(brief(i)));
			o.add("items", items);
		}
		o.add("voice", job());
		o.add("export", export());
		return o;
	}

	private static JsonObject brief(Item i) {
		JsonObject o = new JsonObject();
		o.addProperty("id", i.id);
		o.addProperty("kind", i.kind.name());
		o.addProperty("name", i.name);
		o.addProperty("lane", i.lane);
		o.addProperty("start", round(i.start));
		o.addProperty("length", round(i.length));
		if (i.media != null) {
			o.addProperty("media", i.media);
		}
		if (i.text != null) {
			o.addProperty("text", i.captions != null ? "(subtitles)" : i.text.text);
		}
		if (i.speech != null) {
			o.addProperty("says", i.speech.text);
		}
		if (i.trans != null) {
			o.addProperty("transition", i.trans.look.name);
		}
		if (i.muted) {
			o.addProperty("muted", true);
		}
		if (i.hidden) {
			o.addProperty("hidden", true);
		}
		if (i.scene != null && !i.scene.empty()) {
			o.addProperty("things", i.scene.things().size());
		}
		String problem = Studio.problem(i);
		if (problem != null) {
			o.addProperty("problem", problem);
		}
		return o;
	}

	private static JsonObject brief(Scene.Thing t) {
		JsonObject o = new JsonObject();
		o.addProperty("id", t.id);
		o.addProperty("type", t instanceof Scene.Actor ? "actor" : t instanceof Scene.Build ? "build" : t instanceof Scene.Type3D ? "text" : t instanceof Scene.Model ? "model" : t instanceof Scene.Fx ? "effect" : "light");
		o.addProperty("name", t.name);
		if (t instanceof Scene.Actor a) {
			o.addProperty("recorded", !a.extra());
			o.addProperty("uuid", a.uuid);
			if (a.type != null) {
				o.addProperty("entity", a.type);
			}
		} else if (t instanceof Scene.Build b) {
			o.addProperty("file", b.file);
			String s = StudioScene.state(b);
			if (s != null) {
				o.addProperty("state", s);
			}
		} else if (t instanceof Scene.Type3D d) {
			o.addProperty("text", d.text.text);
		} else if (t instanceof Scene.Model m) {
			o.addProperty("file", m.file);
			o.addProperty("animation", m.clip);
			if (m.clip2 != null) {
				o.addProperty("animation2", m.clip2);
			}
			Model now = StudioModels.model(m.file);
			if (now != null) {
				o.add("animations", GSON.toJsonTree(now.clips.stream().map(c -> Map.of("name", c.name, "seconds", c.length)).toList()));
				o.add("size", GSON.toJsonTree(StudioModels.size(now)));
				o.addProperty("faces", now.faces);
			}
			if (StudioModels.message(m.file) != null) {
				o.addProperty("state", StudioModels.message(m.file));
			}
		} else if (t instanceof Scene.Fx f) {
			o.addProperty("preset", f.preset);
			if (f.part) {
				o.addProperty("layerOf", f.follow);
			}
		}
		if (t.follow != null && !(t instanceof Scene.Fx f && f.part)) {
			o.addProperty("follow", t.follow);
		}
		if (t.hidden) {
			o.addProperty("hidden", true);
		}
		return o;
	}

	private static JsonObject describe(Map<String, String> q) {
		Item i = item(q.getOrDefault("item", ""));
		JsonObject o = new JsonObject();
		JsonObject v = new JsonObject();
		if (q.containsKey("thing")) {
			Scene.Thing t = thing(i, q.get("thing"));
			o.add("thing", StudioProject.GSON.toJsonTree(t));
			// its keyframes count the recording's seconds, those can only be told while it is on screen
			if (Studio.live() == i) {
				v.add("props", shown(StudioGui.thing(t, i), ids(t.props)));
				if (t instanceof Scene.Actor a) {
					v.add("pose", shown(StudioGui.pose(a, i), ids(a.pose)));
					o.add("parts", GSON.toJsonTree(StudioScene.parts(a)));
				}
			} else {
				o.addProperty("note", "\"values\" is only filled while the playhead is in this clip");
			}
			o.add("values", v);
			return o;
		}
		JsonObject raw = StudioProject.GSON.toJsonTree(i).getAsJsonObject();
		raw.remove("scene");
		o.add("item", raw);
		v.add("props", shown(StudioGui.props(i), ids(i.props)));
		v.add("look", shown(StudioGui.look(i), ids(i.look)));
		if (i.clip != null) {
			v.add("camera", shown(StudioGui.tracks(i), i.clip.tracks.keySet()));
		}
		if (i.cut != null) {
			v.add("cutout", shown(StudioGui.cutOut(i), ids(i.cut.values)));
		}
		if (i.trans != null) {
			v.add("transition", shown(StudioGui.cut(i, project()), ids(i.trans.look.anim)));
		}
		o.add("values", v);
		if (i.scene != null) {
			JsonArray l = new JsonArray();
			i.scene.things().forEach(t -> l.add(brief(t)));
			o.add("things", l);
		}
		if (i.captions != null) {
			JsonArray l = new JsonArray();
			for (Captions.Line c : i.captions.lines(project())) {
				JsonObject x = new JsonObject();
				x.addProperty("from", round(c.from()));
				x.addProperty("to", round(c.to()));
				x.addProperty("text", c.text());
				l.add(x);
			}
			o.add("lines", l);
		}
		return o;
	}

	// ---- lists ----

	private static JsonArray params(List<Param> l) {
		JsonArray a = new JsonArray();
		for (Param p : l) {
			JsonObject o = new JsonObject();
			o.addProperty("id", p.id());
			o.addProperty("label", p.label());
			o.addProperty("group", p.group());
			o.addProperty("type", p.type().name().toLowerCase(Locale.ROOT));
			o.add("default", shown(p, p.def()));
			if (p.type() == Param.Type.NUMBER) {
				o.addProperty("min", p.min());
				o.addProperty("max", p.max());
			}
			if (!p.options().isEmpty()) {
				o.add("options", GSON.toJsonTree(p.options()));
			}
			a.add(o);
		}
		return a;
	}

	private static final List<String> LISTS = List.of("params", "transitions", "looks", "designs", "fonts", "values", "moves", "layouts", "eases", "poses", "entities", "types",
			"gear", "builds", "lights", "effects", "models", "cutouts", "subtitles", "voices", "projects", "recordings");

	private static JsonElement list(Map<String, String> q) {
		String what = q.getOrDefault("what", "");
		if (what.isEmpty()) {
			JsonObject o = new JsonObject();
			o.add("what", GSON.toJsonTree(LISTS));
			return o;
		}
		String find = q.getOrDefault("find", "").toLowerCase(Locale.ROOT);
		JsonObject o = new JsonObject();
		switch (one(what, LISTS, "list")) {
			case "params" -> {
				Map<String, List<Param>> all = new LinkedHashMap<>();
				for (Kind k : Kind.values()) {
					all.put("props of " + k, Items.params(k));
				}
				all.put("look", Look.PARAMS);
				all.put("camera", RewindEdits.PROPERTIES.stream().map(p -> Target.Tracks.of(p.id())).toList());
				all.put("cutout", Cut.PARAMS);
				all.put("transition", Transition.PARAMS);
				all.put("props of recorded actor", Scene.ACTOR);
				all.put("props of added actor", Scene.EXTRA);
				all.put("props of build", Scene.BUILD);
				all.put("props of text", Scene.TEXT);
				all.put("props of light", Scene.LIGHT);
				all.put("props of model", Scene.MODEL);
				all.put("props of effect", Scene.FX);
				String of = q.get("of");
				if (of == null) {
					o.add("of", GSON.toJsonTree(all.keySet()));
					o.addProperty("pose", "ids are <part>.<axis> with the parts of GET /studio/item?item=&thing= and the axes " + String.join(", ", Poses.AXES));
				} else {
					o.add("params", params(all.get(one(of, all.keySet(), "group of values"))));
				}
			}
			case "transitions" -> {
				Map<String, List<String>> g = new LinkedHashMap<>();
				StudioGui.transitions().forEach((n, t) -> group(g, t.group, n));
				o.add("transitions", GSON.toJsonTree(g));
			}
			case "looks" -> {
				o.add("looks", GSON.toJsonTree(Look.groups()));
				o.add("own", GSON.toJsonTree(project().looks.keySet()));
			}
			case "designs" -> {
				Map<String, List<String>> g = new LinkedHashMap<>();
				TypeStyle.designs().forEach(d -> group(g, d.group(), d.name()));
				o.add("designs", GSON.toJsonTree(g));
			}
			case "lights" -> o.add("lights", GSON.toJsonTree(Lamps.presets().stream().map(Lamps.Preset::name).toList()));
			case "effects" -> {
				Map<String, Object> l = new LinkedHashMap<>();
				Effects.presets().forEach(p -> l.put(p.name(), p.layers().stream().map(Effects.Layer::name).toList()));
				o.add("effects", GSON.toJsonTree(l));
			}
			case "models" -> o.add("endings", GSON.toJsonTree(ModelFiles.ENDINGS));
			case "fonts" -> o.add("fonts", GSON.toJsonTree(TypeRaster.fonts()));
			case "values" -> o.add("values", GSON.toJsonTree(TypeStyle.VALUES));
			case "moves" -> o.add("moves", StudioProject.GSON.toJsonTree(Items.moves()));
			case "layouts" -> o.add("layouts", GSON.toJsonTree(Items.LAYOUTS.keySet()));
			case "eases" -> {
				o.add("eases", GSON.toJsonTree(Ease.NAMES));
				o.add("camera", GSON.toJsonTree(RewindEdits.INTERPOLATIONS));
				o.addProperty("own", Ease.bezierName(0.2, 0.8, 0.2, 1) + " - any curve (not for the camera)");
			}
			case "poses" -> {
				for (Poses.Body body : Poses.Body.values()) {
					JsonObject x = new JsonObject();
					Map<String, List<String>> g = new LinkedHashMap<>();
					Poses.presets(body).forEach(p -> group(g, p.group(), p.name()));
					Map<String, List<String>> m = new LinkedHashMap<>();
					Poses.motions(body).forEach(p -> group(m, p.group(), p.name()));
					x.add("poses", GSON.toJsonTree(g));
					x.add("motions", GSON.toJsonTree(m));
					o.add(body.name().toLowerCase(Locale.ROOT), x);
				}
			}
			case "entities" -> {
				JsonArray l = new JsonArray();
				if (StudioWorld.camera() == null) {
					throw new Problem(409, "no recording is on screen - move the playhead into one");
				}
				for (var e : StudioWorld.entities()) {
					String type = StudioWorld.type(e);
					String name = StudioWorld.name(e);
					if (!find.isEmpty() && !type.contains(find) && !name.toLowerCase(Locale.ROOT).contains(find)) {
						continue;
					}
					JsonObject x = new JsonObject();
					x.addProperty("uuid", StudioWorld.uuid(e).toString());
					x.addProperty("name", name);
					x.addProperty("entity", type);
					x.add("at", at(StudioWorld.pos(e, 1)));
					Scene.Actor a = StudioScene.actor(e);
					if (a != null) {
						x.addProperty("thing", a.id);
					}
					l.add(x);
				}
				o.add("entities", l);
			}
			case "types" -> o.add("types", GSON.toJsonTree(StudioScene.types().stream().filter(s -> s.contains(find)).toList()));
			case "gear" -> {
				o.add("slots", GSON.toJsonTree(Scene.SLOTS.keySet()));
				List<String> l = StudioScene.items().stream().filter(s -> s.contains(find)).toList();
				o.addProperty("count", l.size());
				o.add("items", GSON.toJsonTree(l.stream().limit(400).toList()));
				if (l.size() > 400) {
					o.addProperty("note", "first 400 - narrow it down with &find=sword");
				}
			}
			case "builds" -> {
				o.add("orders", GSON.toJsonTree(BuildPlan.ORDERS));
				o.add("moves", GSON.toJsonTree(BuildPlan.MOVES));
				o.add("schematics", GSON.toJsonTree(StudioScene.schematics().stream().map(Path::toString).toList()));
			}
			case "cutouts" -> {
				o.add("stay", GSON.toJsonTree(Cut.STAY));
				o.add("back", GSON.toJsonTree(Cut.BACKS));
				o.add("styles", GSON.toJsonTree(Cut.styles().keySet()));
			}
			case "subtitles" -> {
				o.add("styles", GSON.toJsonTree(Captions.styles().keySet()));
				o.add("modes", GSON.toJsonTree(Captions.MODES));
			}
			case "voices" -> {
				Voices v = GuiVoice.voices();
				JsonArray l = new JsonArray();
				for (Voices.Voice x : v.all()) {
					if (!find.isEmpty() && !(x.name() + " " + x.language()).toLowerCase(Locale.ROOT).contains(find)) {
						continue;
					}
					JsonObject y = new JsonObject();
					y.addProperty("id", x.id());
					y.addProperty("name", x.name());
					y.addProperty("language", x.language());
					y.addProperty("note", x.note());
					y.addProperty("downloadMb", v.missing(x));
					l.add(y);
				}
				o.add("voices", l);
				o.addProperty("elevenLabs", v.hasKey() ? "set up by the user - speaking uses their credits" : "not set up (the user adds their key in the editor's Voice tab)");
				o.addProperty("listenDownloadMb", v.ear() == null ? v.missingEar(Voices.EAR_BEST) : 0);
			}
			case "projects" -> o.add("projects", GSON.toJsonTree(files(Studio.projects(), ".vstudio.json")));
			case "recordings" -> o.add("recordings", GSON.toJsonTree(files(Studio.folder(), ".vrewind")));
			default -> throw new Problem(404, "unknown list");
		}
		return o;
	}

	private static List<String> files(Path dir, String end) {
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		try (var s = Files.list(dir)) {
			return s.filter(f -> f.getFileName().toString().endsWith(end)).sorted().map(Path::toString).toList();
		} catch (java.io.IOException e) {
			return List.of();
		}
	}

	private static void group(Map<String, List<String>> to, String group, String name) {
		to.computeIfAbsent(group, x -> new ArrayList<>()).add(name);
	}

	private static JsonArray at(double[] v) {
		JsonArray a = new JsonArray();
		for (int i = 0; i < 3; i++) {
			a.add(Math.round(v[i] * 100) / 100.0);
		}
		return a;
	}

	// ---- open ----

	private static Path file(String given, Path folder, String end) {
		Path p = Path.of(given);
		if (!p.isAbsolute()) {
			p = folder.resolve(given);
		}
		if (!Files.exists(p) && !p.getFileName().toString().endsWith(end)) {
			p = p.resolveSibling(p.getFileName() + end);
		}
		if (!Files.isRegularFile(p)) {
			throw new Problem(404, "no such file: " + p);
		}
		return p;
	}

	private static Answer open(JsonObject b) throws Exception {
		game(() -> {
			if (StudioExport.busy()) {
				throw new Problem(409, "a video is being rendered");
			}
			if (Studio.project == null && RewindPlayer.current() == null && StudioWorld.here()) {
				throw new Problem(409, "the game is in a world - POST /leave first");
			}
			if (has(b, "recording")) {
				Studio.openRecording(file(str(b, "recording"), Studio.folder(), ".vrewind"));
			} else if (has(b, "project")) {
				Studio.openProject(file(str(b, "project"), Studio.projects(), ".vstudio.json"));
			} else if (flag(b, "new", false)) {
				Studio.newProject();
				if (has(b, "name")) {
					Studio.project.name = str(b, "name");
				}
			} else {
				throw new Problem(400, "say what: {\"recording\": file}, {\"project\": file} or {\"new\": true}");
			}
			if (Studio.project == null) {
				throw new Problem(400, Studio.message);
			}
			size(b);
			if (!StudioScreen.showing()) {
				StudioScreen.show(null);
			}
			return null;
		});
		until(30, () -> Studio.project == null || !Studio.waiting);
		return json(game(() -> {
			finish();
			JsonObject o = state();
			o.addProperty("ok", true);
			return o;
		}));
	}

	private static void size(JsonObject b) {
		StudioProject p = project();
		p.width = whole(b, "width", p.width, 64, 7680) / 2 * 2;
		p.height = whole(b, "height", p.height, 64, 7680) / 2 * 2;
		p.fps = whole(b, "fps", p.fps, 1, 240);
	}

	// ---- whole JSON ----

	private static void replace(JsonObject tree) {
		int n = tree.has("items") && tree.get("items").isJsonArray() ? tree.getAsJsonArray("items").size() : -1;
		StudioProject p = StudioProject.fromJson(StudioProject.GSON.toJson(tree));
		if (p.items.size() != n) {
			throw new Problem(400, "an item is incomplete: every one needs a \"kind\" of " + List.of(Kind.values()) + ", a REWIND also \"clip\" and \"media\"");
		}
		Set<String> ids = new java.util.HashSet<>();
		for (Item i : p.items) {
			if (i.id == null || !ids.add(i.id)) {
				throw new Problem(400, "every item needs its own \"id\"");
			}
			if (!(i.length >= 0.02) || !Double.isFinite(i.length) || !Double.isFinite(i.start) || i.start < 0) {
				throw new Problem(400, "\"start\" or \"length\" of " + i.name + " makes no sense");
			}
			if (i.lane == 0 && !i.kind.onMain() || i.lane != 0 && i.kind == Kind.REWIND || i.lane < 0 != (i.kind == Kind.AUDIO)) {
				throw new Problem(400, i.kind + " can't be on lane " + i.lane + ": 0 is the main track (REWIND VIDEO IMAGE COLOR), above it lie VIDEO IMAGE COLOR TEXT LOOK, below 0 AUDIO");
			}
		}
		if (p.width < 16 || p.height < 16 || p.width > 7680 || p.height > 7680 || p.fps < 1 || p.fps > 240) {
			throw new Problem(400, "the size must be 16 to 7680 and fps 1 to 240");
		}
		Studio.project = p;
		Studio.seek(Studio.time);
	}

	/** RFC 7386: objects are merged, null removes, everything else replaces. */
	private static void merge(JsonObject into, JsonObject patch) {
		patch.entrySet().forEach(e -> {
			JsonElement v = e.getValue();
			if (v.isJsonNull()) {
				into.remove(e.getKey());
			} else if (v.isJsonObject()) {
				JsonElement was = into.get(e.getKey());
				JsonObject o = was != null && was.isJsonObject() ? was.getAsJsonObject() : new JsonObject();
				merge(o, v.getAsJsonObject());
				into.add(e.getKey(), o);
			} else {
				into.add(e.getKey(), v);
			}
		});
	}

	private static JsonElement patch(JsonObject b) {
		if (!has(b, "patch") || !b.get("patch").isJsonObject()) {
			throw new Problem(400, "missing \"patch\": an object with the fields to change");
		}
		JsonObject change = b.getAsJsonObject("patch");
		JsonObject tree = StudioProject.GSON.toJsonTree(project()).getAsJsonObject();
		JsonObject at = tree;
		String itemId = null;
		String thingId = null;
		if (has(b, "item")) {
			Item i = item(b);
			itemId = i.id;
			at = byId(tree.getAsJsonArray("items"), i.id);
			if (has(b, "thing")) {
				Scene.Thing t = thing(i, str(b, "thing"));
				thingId = t.id;
				JsonObject s = at.getAsJsonObject("scene");
				at = switch (t) {
					case Scene.Actor a -> s.getAsJsonObject("actors").getAsJsonObject(a.uuid);
					case Scene.Build x -> byId(s.getAsJsonArray("builds"), t.id);
					case Scene.Type3D x -> byId(s.getAsJsonArray("texts"), t.id);
					case Scene.Model x -> byId(s.getAsJsonArray("models"), t.id);
					case Scene.Fx x -> byId(s.getAsJsonArray("fx"), t.id);
					default -> byId(s.getAsJsonArray("lights"), t.id);
				};
			}
			for (String fixed : List.of("id", "kind", "uuid")) {
				if (change.has(fixed)) {
					throw new Problem(400, "\"" + fixed + "\" can't be changed");
				}
			}
		}
		merge(at, change);
		replace(tree);
		return itemId == null ? null : thingId == null ? brief(item(itemId)) : brief(thing(item(itemId), thingId));
	}

	private static JsonObject byId(JsonArray l, String id) {
		for (JsonElement e : l) {
			if (e.getAsJsonObject().get("id").getAsString().equals(id)) {
				return e.getAsJsonObject();
			}
		}
		throw new Problem(404, "it is gone");
	}

	// ---- adding ----

	private static Answer add(JsonObject b) throws Exception {
		if (has(b, "file")) {
			return media(b);
		}
		return change(() -> {
			StudioProject p = project();
			double t = num(b, "at", Studio.time);
			String type = str(b, "type", has(b, "text") ? "text" : "").toLowerCase(Locale.ROOT);
			Item i = switch (type) {
				case "text" -> {
					Item x = Studio.addTitle(t, has(b, "design") ? design(str(b, "design")) : TypeStyle.designs().get(0));
					x.text.text = str(b, "text", "Text");
					x.name = x.text.text.isBlank() ? "Title" : x.text.text.replaceAll("\\s+", " ").strip();
					yield x;
				}
				case "look" -> {
					String n = str(b, "look");
					yield Studio.addLook(t, n, look(n));
				}
				case "color" -> Studio.addColor(t, flag(b, "main", false));
				default -> throw new Problem(400, "say what to add: \"file\", or \"type\" text, look or color (things in the world: POST /studio/scene)");
			};
			settle(p, i, b);
			return brief(i);
		});
	}

	/** What every new clip can bring along: lane, length, name and its values. */
	private static void settle(StudioProject p, Item i, JsonObject b) {
		if (has(b, "name")) {
			i.name = str(b, "name");
		}
		if (has(b, "length")) {
			length(i, num(b, "length", i.length));
		}
		if (has(b, "lane") && i.lane != 0) {
			p.place(i, i.start, lane(i, whole(b, "lane", i.lane, -40, 40)));
		}
		if (has(b, "layout")) {
			layout(i, str(b, "layout"), 0);
		}
		p.layout();
		values(StudioGui.props(i), b);
	}

	private static void length(Item i, double seconds) {
		if (seconds < 0.05) {
			throw new Problem(400, "a clip is at least 0.05 seconds long");
		}
		if (i.kind == Kind.VIDEO || i.kind == Kind.AUDIO || i.kind == Kind.REWIND) {
			project().trim(i, false, i.start + seconds);
		} else {
			GuiVoice.length(i, seconds);
		}
	}

	private static int lane(Item i, int lane) {
		if (lane == 0 ? !i.kind.onMain() : lane < 0 != (i.kind == Kind.AUDIO)) {
			throw new Problem(400, i.kind + " can't be on lane " + lane + ": 0 is the main track, above it pictures and texts, below 0 sounds");
		}
		return lane;
	}

	private static Answer media(JsonObject b) throws Exception {
		CompletableFuture<Item> f = new CompletableFuture<>();
		long[] said = new long[1];
		game(() -> {
			editable();
			Path file = Path.of(str(b, "file"));
			if (!file.isAbsolute()) {
				file = Studio.folder().resolve(file);
			}
			if (!Files.isRegularFile(file)) {
				throw new Problem(404, "no such file: " + file);
			}
			Kind k = Studio.kindOf(file);
			if (k == null) {
				throw new Problem(400, "can't use this kind of file: " + file.getFileName());
			}
			boolean main = flag(b, "main", project().items.isEmpty() && k != Kind.AUDIO);
			said[0] = Studio.messageAt;
			Studio.add(file, num(b, "at", main ? -1 : Studio.time), main, f::complete);
			return null;
		});
		long end = System.nanoTime() + 60_000_000_000L;
		while (!f.isDone()) {
			String why = game(() -> Studio.messageAt != said[0] && Studio.message.startsWith("Couldn't add") ? Studio.message : null);
			if (why != null) {
				throw new Problem(400, why);
			}
			if (System.nanoTime() > end) {
				throw new Problem(409, "reading the file takes long - look at GET /studio in a moment");
			}
			Thread.sleep(30);
		}
		String id = f.join().id;
		try {
			return change(() -> {
				Item i = item(id);
				settle(project(), i, b);
				return brief(i);
			});
		} catch (RuntimeException e) {
			game(() -> {
				Item i = Studio.project == null ? null : Studio.project.item(id);
				if (i != null) {
					Studio.project.remove(i);
					Studio.project.layout();
					finish();
				}
				return null;
			});
			throw e;
		}
	}

	// ---- setting ----

	private static Answer set(JsonObject b) throws Exception {
		if (has(b, "thing")) {
			bring(game(() -> item(b).id));
		}
		return change(() -> {
			Target t = target(b);
			values(t, b);
			Item i = has(b, "item") ? item(b) : null;
			if (i != null && str(b, "target", "").equalsIgnoreCase("camera") && i.clip.view == null && StudioCamera.path(i.clip)) {
				i.clip.view = "Path";
			}
			if (has(b, "values") || has(b, "keys")) {
				Set<String> ids = new java.util.LinkedHashSet<>();
				if (has(b, "values")) {
					ids.addAll(b.getAsJsonObject("values").keySet());
				}
				if (has(b, "keys")) {
					ids.addAll(b.getAsJsonObject("keys").keySet());
				}
				return shown(t, ids);
			}
			return null;
		});
	}

	private static Map<String, Double> look(String name) {
		Map<String, Map<String, Double>> all = new LinkedHashMap<>(project().looks);
		Look.presets().forEach(all::putIfAbsent);
		return all.get(one(name, all.keySet(), "look"));
	}

	private static TypeStyle.Design design(String name) {
		List<TypeStyle.Design> l = TypeStyle.designs();
		String n = one(name, l.stream().map(TypeStyle.Design::name).toList(), "design");
		return l.stream().filter(d -> d.name().equals(n)).findFirst().orElseThrow();
	}

	private static void layout(Item i, String name, double glide) {
		if (i.kind != Kind.VIDEO && i.kind != Kind.IMAGE && i.kind != Kind.COLOR) {
			throw new Problem(400, "layouts are for videos, pictures and colors");
		}
		Target t = StudioGui.props(i);
		double now = Math.max(0, Math.min(i.length, Studio.time - i.start));
		Items.LAYOUTS.get(one(name, Items.LAYOUTS.keySet(), "layout")).forEach((id, v) -> {
			Param p = t.param(id);
			if (glide > 0) {
				t.put(id, now, t.get(p, now));
				t.put(id, now + glide, v);
			} else {
				t.clear(id);
				i.props.base.put(id, v);
			}
		});
	}

	private static StudioProject.InOut move(JsonElement e, StudioProject.InOut was) {
		JsonObject o;
		if (e.isJsonPrimitive()) {
			o = new JsonObject();
			o.addProperty("name", e.getAsString());
		} else {
			o = e.getAsJsonObject();
		}
		StudioProject.InOut m = was;
		if (has(o, "name")) {
			String n = str(o, "name");
			if (n.equalsIgnoreCase("none")) {
				return new StudioProject.InOut();
			}
			m = Items.moves().get(one(n, Items.moves().keySet(), "move")).copy();
		}
		JsonObject tree = StudioProject.GSON.toJsonTree(m).getAsJsonObject();
		o.remove("name");
		merge(tree, o);
		StudioProject.InOut r = StudioProject.GSON.fromJson(tree, StudioProject.InOut.class);
		r.seconds = Math.max(0.05, Math.min(20, r.seconds));
		return r;
	}

	private static Answer apply(JsonObject b) throws Exception {
		if (has(b, "pose") || has(b, "motion")) {
			return pose(b);
		}
		return change(() -> {
			boolean any = false;
			Item i = has(b, "item") ? item(b) : null;
			Scene.Thing t = has(b, "thing") && i != null ? thing(i, str(b, "thing")) : null;
			if (has(b, "look")) {
				Look.apply(i == null ? project().look : i.look, str(b, "look").equalsIgnoreCase("none") ? Map.of() : look(str(b, "look")));
				any = true;
			}
			if (i == null && !any) {
				throw new Problem(400, "missing \"item\"");
			}
			if (has(b, "design")) {
				TypeStyle.Design d = design(str(b, "design"));
				if (t instanceof Scene.Type3D x) {
					TypeStyle.apply(d, x.text, x.props);
				} else if (i != null && i.text != null) {
					TypeStyle.apply(d, i.text, i.props);
				} else {
					throw new Problem(400, "designs are for texts");
				}
				any = true;
			}
			if (has(b, "layout") && i != null) {
				layout(i, str(b, "layout"), num(b, "glide", 0));
				any = true;
			}
			if (has(b, "in") || has(b, "out")) {
				if (t != null && !(t instanceof Scene.Type3D)) {
					throw new Problem(400, "only texts come and go with a move - use from/to or keyframes");
				}
				if (has(b, "in")) {
					if (t instanceof Scene.Type3D x) {
						x.inAnim = move(b.get("in"), x.inAnim);
					} else {
						i.inAnim = move(b.get("in"), i.inAnim);
					}
				}
				if (has(b, "out")) {
					if (t instanceof Scene.Type3D x) {
						x.outAnim = move(b.get("out"), x.outAnim);
					} else {
						i.outAnim = move(b.get("out"), i.outAnim);
					}
				}
				any = true;
			}
			if (has(b, "subtitles")) {
				if (i == null || i.captions == null) {
					throw new Problem(400, "that isn't the subtitles' clip");
				}
				Captions.apply(Captions.styles().get(one(str(b, "subtitles"), Captions.styles().keySet(), "subtitle style")), i);
				any = true;
			}
			if (!any) {
				throw new Problem(400, "say what to apply: look, design, layout, in, out, subtitles, pose or motion");
			}
			return i == null ? null : brief(i);
		});
	}

	private static Answer pose(JsonObject b) throws Exception {
		String id = game(() -> item(b).id);
		String who = game(() -> thing(item(id), str(b, "thing")).id);
		bring(id);
		Set<String> parts = body(id, who);
		return change(() -> {
			Item i = item(id);
			Scene.Actor a = actor(thing(i, who));
			double t = Studio.sceneTime(i, num(b, "at", Studio.time));
			Poses.Body body = Poses.body(parts);
			if (has(b, "pose")) {
				String n = str(b, "pose");
				Map<String, Double> v;
				if (n.equalsIgnoreCase("none")) {
					v = Map.of();
				} else {
					List<Poses.Preset> l = Poses.presets(body);
					String name = one(n, l.stream().map(Poses.Preset::name).toList(), "pose for this body");
					v = l.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().values();
				}
				GuiLibrary.pose(a, v, parts, t, flag(b, "key", has(b, "at") || !a.pose.keys.isEmpty()));
			}
			if (has(b, "motion")) {
				List<Poses.Motion> l = Poses.motions(body);
				String name = one(str(b, "motion"), l.stream().map(Poses.Motion::name).toList(), "motion for this body");
				Poses.Motion m = l.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
				int times = m.loop() ? Math.max(1, (int) Math.round(num(b, "seconds", 3) / Math.max(0.1, m.seconds()))) : 1;
				GuiLibrary.motion(a, m, parts, t, times);
			}
			return brief(a);
		});
	}

	// ---- cutting ----

	private static JsonElement edit(JsonObject b) {
		StudioProject p = project();
		Item i = item(b);
		String action = str(b, "action").toLowerCase(Locale.ROOT);
		double at = num(b, "at", Studio.time);
		switch (action) {
			case "split" -> {
				Item n = at > i.start + 0.01 && at < i.end() - 0.01 ? p.split(i, at) : null;
				if (n == null) {
					throw new Problem(400, "\"at\" isn't inside the clip (" + round(i.start) + " to " + round(i.end()) + ")");
				}
				p.layout();
				JsonArray l = new JsonArray();
				l.add(brief(i));
				l.add(brief(n));
				return l;
			}
			case "trim" -> {
				if (!has(b, "start") && !has(b, "end")) {
					throw new Problem(400, "trim needs \"start\" and/or \"end\" (project seconds)");
				}
				if (has(b, "end")) {
					p.trim(i, false, num(b, "end", i.end()));
				}
				if (has(b, "start")) {
					p.trim(i, true, num(b, "start", i.start));
				}
				p.layout();
			}
			case "length" -> {
				length(i, num(b, "seconds", i.length));
				p.layout();
			}
			case "move" -> {
				int lane = lane(i, whole(b, "lane", i.lane, -40, 40));
				if (i.kind == Kind.REWIND && lane != 0) {
					throw new Problem(400, "recordings stay on the main track");
				}
				if (lane == 0) {
					if (i.lane != 0) {
						p.remove(i);
						i.lane = 0;
						p.insertMain(i, at);
					} else {
						p.reorder(i, at);
					}
				} else {
					i.trans = i.lane == 0 ? null : i.trans;
					p.place(i, Math.max(0, at), lane);
				}
				p.layout();
			}
			case "delete" -> {
				p.remove(i);
				p.layout();
				return null;
			}
			case "duplicate" -> {
				Item n = StudioProject.copy(i);
				if (i.lane == 0) {
					p.insertMain(n, has(b, "at") ? at : i.end() + 0.001);
				} else {
					p.insertFree(n, has(b, "at") ? at : i.end(), i.lane < 0 ? -1 : 1);
				}
				p.layout();
				return brief(n);
			}
			case "mute", "unmute" -> i.muted = action.equals("mute");
			case "hide", "show" -> i.hidden = action.equals("hide");
			default -> throw new Problem(400, "action is one of split, trim, length, move, delete, duplicate, mute, unmute, hide, show");
		}
		return brief(i);
	}

	private static JsonElement transition(JsonObject b) {
		StudioProject p = project();
		List<Item> to = new ArrayList<>();
		if (flag(b, "all", false)) {
			List<Item> main = p.main();
			to.addAll(main.subList(Math.min(1, main.size()), main.size()));
		} else {
			Item i = item(b);
			if (i.lane != 0 || p.main().indexOf(i) == 0) {
				throw new Problem(400, "a transition belongs to the clip that comes in, on the main track and not the first one");
			}
			to.add(i);
		}
		if (to.isEmpty()) {
			throw new Problem(409, "there is no cut yet: the main track needs two clips");
		}
		String name = str(b, "name");
		if (name.equalsIgnoreCase("none")) {
			to.forEach(i -> i.trans = null);
			p.layout();
			return null;
		}
		Map<String, Transition> all = StudioGui.transitions();
		Transition t = all.get(one(name, all.keySet(), "transition"));
		JsonArray l = new JsonArray();
		for (Item i : to) {
			i.trans = new StudioProject.Trans();
			i.trans.look = t.copy();
			i.trans.seconds = Math.max(0.05, Math.min(20, num(b, "seconds", t.seconds > 0 ? t.seconds : 0.6)));
		}
		p.layout();
		to.forEach(i -> l.add(brief(i)));
		return l;
	}

	private static JsonElement cutout(JsonObject b) {
		Item i = cut(item(b));
		Cut c = i.cut;
		if (has(b, "style")) {
			c.style(Cut.styles().get(one(str(b, "style"), Cut.styles().keySet(), "cut-out style")));
			c.on = true;
		}
		if (has(b, "stay")) {
			c.stay = Cut.STAY.indexOf(one(str(b, "stay"), Cut.STAY, "choice"));
			c.on = true;
		}
		if (has(b, "who")) {
			c.who = new ArrayList<>();
			b.getAsJsonArray("who").forEach(e -> c.who.add(UUID.fromString(e.getAsString()).toString()));
			c.stay = Cut.CHOSEN;
			c.on = true;
		}
		if (has(b, "back")) {
			c.back = Cut.BACKS.indexOf(one(str(b, "back"), Cut.BACKS, "background"));
			c.on = true;
		}
		if (has(b, "file")) {
			Path f = Path.of(str(b, "file"));
			Kind k = Studio.kindOf(f);
			if (!f.isAbsolute() || !Files.isRegularFile(f) || k != Kind.IMAGE && k != Kind.VIDEO) {
				throw new Problem(400, "\"file\" is the full path of a picture or a video");
			}
			Studio.background(i, f);
		}
		values(StudioGui.cutOut(i), b);
		c.on = flag(b, "on", c.on);
		if (c.on && c.back == Cut.MEDIA && c.media == null) {
			throw new Problem(400, "this background needs a \"file\"");
		}
		JsonObject o = brief(i);
		o.addProperty("on", c.on);
		o.addProperty("stay", Cut.STAY.get(c.stay));
		o.addProperty("back", Cut.BACKS.get(c.back));
		return o;
	}

	// ---- the scene ----

	private static Answer scene(JsonObject b) throws Exception {
		String action = str(b, "action", "add").toLowerCase(Locale.ROOT);
		String id = game(() -> stage(b).id);
		if (action.equals("remove")) {
			return change(() -> {
				Item i = item(id);
				i.scene.remove(thing(i, str(b, "thing")));
				return null;
			});
		}
		bring(id);
		return change(() -> {
			Item i = item(id);
			if (i.scene == null) {
				i.scene = new Scene();
			}
			switch (action) {
				case "add" -> {
					Scene.Thing t = make(i, b);
					dress(i, t, b);
					return brief(t);
				}
				case "change" -> {
					Scene.Thing t = thing(i, str(b, "thing"));
					if (has(b, "x") || has(b, "y") || has(b, "z") || has(b, "right") || has(b, "up") || has(b, "away")) {
						place(t, b);
					}
					dress(i, t, b);
					return brief(t);
				}
				case "copy" -> {
					Scene.Thing t = thing(i, str(b, "thing"));
					if (t instanceof Scene.Actor a && !a.extra()) {
						throw new Problem(400, "somebody of the recording can't be copied - add an actor instead");
					}
					JsonArray l = new JsonArray();
					int n = whole(b, "count", 1, 1, 60);
					double dx = num(b, "dx", 1.2);
					double dz = num(b, "dz", 0);
					for (int k = 1; k <= n; k++) {
						l.add(brief(i.scene.copy(t, dx * k, dz * k)));
					}
					return l;
				}
				default -> throw new Problem(400, "action is one of add, change, copy, remove");
			}
		});
	}

	private static Scene.Thing make(Item i, JsonObject b) {
		String type = str(b, "type").toLowerCase(Locale.ROOT);
		Scene s = i.scene;
		Scene.Thing t;
		switch (type) {
			case "actor" -> {
				Scene.Actor a = new Scene.Actor();
				a.uuid = UUID.randomUUID().toString();
				if (has(b, "player")) {
					a.type = "minecraft:player";
					a.skin = str(b, "player");
					if (!a.skin.matches("[A-Za-z0-9_]{1,16}") && !Files.isRegularFile(Path.of(a.skin))) {
						throw new Problem(400, "\"player\" is a player's name or the path of a skin PNG");
					}
					a.name = a.skin.matches("[A-Za-z0-9_]{1,16}") ? a.skin : "Player";
				} else {
					String e = str(b, "entity").toLowerCase(Locale.ROOT);
					a.type = one(e.contains(":") ? e : "minecraft:" + e, StudioScene.types(), "entity type");
					a.name = GuiLibrary.pretty(a.type);
				}
				place(a, b);
				s.actors.put(a.uuid, a);
				t = a;
			}
			case "recorded" -> {
				String uuid = UUID.fromString(str(b, "uuid")).toString();
				if (s.actors.containsKey(uuid)) {
					t = s.actors.get(uuid);
					break;
				}
				var e = StudioWorld.find(UUID.fromString(uuid));
				if (e == null) {
					throw new Problem(404, "nobody with this uuid is there now - GET /studio/list?what=entities");
				}
				Scene.Actor a = new Scene.Actor();
				a.uuid = uuid;
				a.name = StudioWorld.name(e);
				s.actors.put(uuid, a);
				t = a;
			}
			case "build" -> {
				Scene.Build x = new Scene.Build();
				Path f = Path.of(str(b, "file"));
				if (!f.isAbsolute()) {
					String n = f.toString();
					f = StudioScene.schematics().stream().filter(p -> p.getFileName().toString().equalsIgnoreCase(n)).findFirst().orElse(f);
				}
				if (!Files.isRegularFile(f)) {
					throw new Problem(404, "no such schematic: " + f + " - GET /studio/list?what=builds");
				}
				x.file = f.toAbsolutePath().toString();
				x.name = f.getFileName().toString().replaceFirst("\\.[A-Za-z]+$", "");
				place(x, b);
				double at = num(b, "at", Studio.time);
				double seconds = num(b, "seconds", 5);
				if (seconds > 0) {
					x.props.key("progress", Studio.sceneTime(i, at), 0, "Linear");
					x.props.key("progress", Studio.sceneTime(i, at + seconds), 1, "Linear");
				} else {
					x.props.base.put("progress", 1.0);
				}
				s.builds.add(x);
				t = x;
			}
			case "text" -> {
				Scene.Type3D x = new Scene.Type3D();
				TypeStyle.apply(has(b, "design") ? design(str(b, "design")) : TypeStyle.designs().get(0), x.text, x.props);
				x.text.text = str(b, "text", "Text");
				x.name = x.text.text.isBlank() ? "3D text" : x.text.text.replaceAll("\\s+", " ").strip();
				place(x, b);
				s.texts.add(x);
				t = x;
			}
			case "light" -> {
				Scene.Light x = new Scene.Light();
				x.name = "Light " + (s.lights.size() + 1);
				if (has(b, "preset")) {
					Lamps.Preset p = Lamps.preset(str(b, "preset"));
					if (p == null) {
						throw new Problem(404, "no such light: " + str(b, "preset") + " - one of " + Lamps.presets().stream().map(Lamps.Preset::name).toList());
					}
					Lamps.apply(p, x.props);
					x.name = p.name();
				}
				place(x, b);
				s.lights.add(x);
				t = x;
			}
			case "effect" -> {
				Effects.Preset p = Effects.preset(str(b, "preset", "Fire"));
				if (p == null) {
					throw new Problem(404, "no such effect: " + str(b, "preset") + " - GET /studio/list?what=effects");
				}
				Scene.Fx x = StudioEffects.create(s, p, new double[3], Studio.sceneTime(i, num(b, "from", Studio.time)));
				x.props.base.remove("x");
				place(x, b);
				StudioEffects.land(s, x, Studio.sceneTime());
				t = x;
			}
			case "model" -> {
				Path f = Path.of(str(b, "file"));
				if (!Files.isRegularFile(f)) {
					throw new Problem(404, "no such file: " + f);
				}
				if (!ModelFiles.ENDINGS.contains(ModelFiles.ending(f))) {
					throw new Problem(400, "3D models are " + String.join(", ", ModelFiles.ENDINGS) + " files");
				}
				String file = f.toAbsolutePath().toString();
				Model m = StudioModels.model(file);
				if (m == null) {
					if (StudioModels.failed(file)) {
						throw new Problem(400, f.getFileName() + ": " + StudioModels.message(file));
					}
					throw new Problem(409, "the model is being read - send the same call again in a second");
				}
				Scene.Model x = StudioModels.create(s, f, m, new double[3]);
				x.props.base.remove("x");
				try {
					place(x, b);
				} catch (Problem e) {
					s.models.remove(x);
					throw e;
				}
				t = x;
			}
			default -> throw new Problem(400, "type is one of actor, recorded, build, text, light, model, effect");
		}
		return t;
	}

	/** x y z in the world, or right / up / away as the camera sees it; without a height it stands on the ground. */
	private static void place(Scene.Thing t, JsonObject b) {
		double[] c = StudioWorld.camera();
		if (c == null) {
			throw new Problem(409, "no recording is on screen");
		}
		double yaw = Math.toRadians(c[3]);
		double right = num(b, "right", 0);
		double away = num(b, "away", 6);
		boolean change = t.props.base.containsKey("x");
		boolean seen = has(b, "right") || has(b, "up") || has(b, "away") || !change;
		double x = num(b, "x", seen ? c[0] - Math.cos(yaw) * right - Math.sin(yaw) * away : t.props.base.get("x"));
		double z = num(b, "z", seen ? c[2] - Math.sin(yaw) * right + Math.cos(yaw) * away : t.props.base.getOrDefault("z", 0.0));
		double y;
		if (has(b, "y")) {
			y = num(b, "y", 0);
		} else if (has(b, "up")) {
			y = c[1] + num(b, "up", 0);
		} else {
			double[] hit = StudioWorld.hit(x, c[1] + 1, z, x, c[1] - 60, z);
			y = hit == null ? c[1] - 1.6 : hit[1];
			y += t instanceof Scene.Type3D ? 1.6 : t instanceof Scene.Light ? 2.5 : t instanceof Scene.Fx f ? StudioEffects.height(f.props) : 0;
		}
		boolean build = t instanceof Scene.Build;
		for (var e : Map.of("x", x, "y", build ? y + 0.01 : y, "z", z).entrySet()) {
			t.props.clear(e.getKey());
			t.props.base.put(e.getKey(), build ? Math.floor(e.getValue()) : Math.round(e.getValue() * 1000) / 1000.0);
		}
		if (!build && !(t instanceof Scene.Light || t instanceof Scene.Fx) && !change) {
			// looks at the camera
			t.props.base.put("yaw", (double) Math.round(Math.toDegrees(Math.atan2(x - c[0], -(z - c[2])))));
		}
	}

	/** "camera", an entity's uuid or name, another thing's id or name, or null; x y z are then right (-x), up and in front of it. */
	private static void follow(Scene.Thing t, JsonObject b) {
		String who = has(b, "follow") ? str(b, "follow") : null;
		String called = who;
		Scene s = Studio.scene();
		Scene.Thing other = who == null || s == null ? null
				: s.things().stream().filter(o -> !(o instanceof Scene.Actor) && (o.id.equals(called) || o.name.equalsIgnoreCase(called))).findFirst().orElse(null);
		if (other != null) {
			if (StudioPlace.goesWith(other, t)) {
				throw new Problem(400, "they would follow each other");
			}
			who = other.id;
		} else if (who != null && !who.equals(StudioPlace.CAMERA)) {
			String n = who;
			who = StudioWorld.entities().stream().filter(e -> String.valueOf(StudioWorld.uuid(e)).equals(n) || StudioWorld.name(e).equalsIgnoreCase(n)).findFirst()
					.map(e -> String.valueOf(StudioWorld.uuid(e))).orElseThrow(() -> new Problem(404, "nobody here is called " + n));
		}
		StudioPlace.follow(t, who, Studio.sceneTime());
		for (String id : new String[] {"x", "y", "z"}) {
			if (has(b, id)) {
				t.props.clear(id);
				t.props.base.put(id, num(b, id, 0));
			}
		}
	}

	private static String picture(JsonObject b, String id, String was) {
		if (!b.has(id)) {
			return was;
		}
		if (!has(b, id)) {
			return null;
		}
		Path f = Path.of(str(b, id));
		if (!Files.isRegularFile(f)) {
			throw new Problem(404, "no such picture: " + f);
		}
		return f.toAbsolutePath().toString();
	}

	/** Everything that isn't a value: name, gear, look of the build, when it is there. */
	private static void dress(Item i, Scene.Thing t, JsonObject b) {
		t.name = str(b, "name", t.name);
		t.hidden = flag(b, "hidden", t.hidden);
		if (has(b, "from")) {
			t.from = Math.max(0, Studio.sceneTime(i, num(b, "from", 0)));
		}
		if (has(b, "to")) {
			t.to = Math.max(0, Studio.sceneTime(i, num(b, "to", 0)));
		}
		if (b.has("follow") && !(t instanceof Scene.Actor || t instanceof Scene.Build || t instanceof Scene.Type3D)) {
			follow(t, b);
		}
		if (t instanceof Scene.Light x) {
			x.file = picture(b, "picture", x.file);
		}
		if (t instanceof Scene.Fx x) {
			x.file = picture(b, "picture", x.file);
			if (x.file != null && has(b, "picture")) {
				x.props.base.put("sprite", (double) Effects.PICTURE);
			}
		}
		if (t instanceof Scene.Model x) {
			Model m = StudioModels.model(x.file);
			List<String> names = m == null ? List.of() : m.clips.stream().map(c -> c.name).toList();
			if (b.has("animation")) {
				x.clip = has(b, "animation") ? one(str(b, "animation"), names, "animation") : null;
			}
			if (b.has("animation2")) {
				x.clip2 = has(b, "animation2") ? one(str(b, "animation2"), names, "animation") : null;
			}
		}
		if (t instanceof Scene.Actor a) {
			a.baby = flag(b, "baby", a.baby);
			if (has(b, "gear")) {
				b.getAsJsonObject("gear").entrySet().forEach(e -> {
					String slot = one(e.getKey(), Scene.SLOTS.keySet(), "place for gear");
					if (e.getValue().isJsonNull() || e.getValue().getAsString().isEmpty()) {
						a.gear.remove(slot);
						return;
					}
					String n = e.getValue().getAsString().toLowerCase(Locale.ROOT);
					a.gear.put(slot, one(n.contains(":") ? n : "minecraft:" + n, StudioScene.items(), "item"));
				});
			}
		} else if (t instanceof Scene.Build x) {
			x.turn = Math.floorMod(whole(b, "turn", x.turn, -1000, 1000), 4);
			x.way.order = has(b, "order") ? one(str(b, "order"), BuildPlan.ORDERS, "order") : x.way.order;
			x.way.move = has(b, "move") ? one(str(b, "move"), BuildPlan.MOVES, "move") : x.way.move;
			x.way.ease = has(b, "ease") ? one(str(b, "ease"), Ease.NAMES, "easing") : x.way.ease;
			x.way.reverse = flag(b, "reverse", x.way.reverse);
			x.way.sound = flag(b, "sound", x.way.sound);
			x.way.clear = flag(b, "clearRoom", x.way.clear);
			x.way.seed = whole(b, "seed", x.way.seed, 0, 1_000_000);
		} else if (t instanceof Scene.Type3D x) {
			x.text.text = str(b, "text", x.text.text);
			x.text.font = has(b, "font") ? one(str(b, "font"), TypeRaster.fonts(), "font") : x.text.font;
			x.inAnim = has(b, "in") ? move(b.get("in"), x.inAnim) : x.inAnim;
			x.outAnim = has(b, "out") ? move(b.get("out"), x.outAnim) : x.outAnim;
		}
		values(StudioGui.thing(t, i), b);
	}

	// ---- voice ----

	private static JsonElement job() {
		Voices.Job j = GuiVoice.job;
		if (j == null) {
			return JsonNull.INSTANCE;
		}
		JsonObject o = new JsonObject();
		o.addProperty("done", j.done);
		o.addProperty("doing", j.done ? "" : j.what);
		if (!j.done && j.progress >= 0) {
			o.addProperty("progress", round(j.progress));
		}
		if (j.problem != null) {
			o.addProperty("problem", j.problem);
		}
		return o;
	}

	private static Answer voice(JsonObject b) throws Exception {
		String action = str(b, "action").toLowerCase(Locale.ROOT);
		switch (action) {
			case "subtitles" -> {
				return change(() -> {
					if (project().items.stream().noneMatch(i -> i.speech != null)) {
						throw new Problem(409, "nothing is spoken yet - use speak, or listen to a clip first");
					}
					return brief(GuiVoice.subtitles(has(b, "style") ? Captions.styles().get(one(str(b, "style"), Captions.styles().keySet(), "subtitle style")) : null));
				});
			}
			case "words" -> {
				return change(() -> {
					Item i = item(b);
					if (i.speech == null) {
						throw new Problem(409, "nothing is spoken in this clip");
					}
					i.speech.retext(str(b, "text"));
					return brief(i);
				});
			}
			case "fit" -> {
				return change(() -> {
					Item i = item(b);
					if (i.kind != Kind.AUDIO && i.kind != Kind.VIDEO) {
						throw new Problem(400, "only sounds and videos have a speed to fit");
					}
					double seconds = num(b, "seconds", 0);
					if (seconds < 0.05) {
						throw new Problem(400, "missing \"seconds\": how long the clip should take");
					}
					GuiVoice.fit(i, seconds);
					JsonObject o = brief(i);
					o.addProperty("speed", round(Items.speed(i, 0)));
					return o;
				});
			}
			case "cancel" -> {
				return json(game(() -> {
					if (GuiVoice.job != null) {
						GuiVoice.job.cancel();
					}
					return done();
				}));
			}
			default -> {
			}
		}
		CompletableFuture<String> made = new CompletableFuture<>();
		Consumer<Item> done = i -> made.complete(i.id);
		Voices.Job job = game(() -> {
			editable();
			if (GuiVoice.busy()) {
				throw new Problem(409, "the last voice isn't ready yet - GET /studio shows how far it is");
			}
			Voices v = GuiVoice.voices();
			boolean load = flag(b, "download", false);
			return switch (action) {
				case "speak" -> {
					String text = str(b, "text").strip();
					if (text.isEmpty()) {
						throw new Problem(400, "\"text\" is empty");
					}
					yield GuiVoice.speak(text, speaker(b, v, load, GuiVoice.chosen()), Math.max(0.5, Math.min(2, num(b, "pace", 1))), num(b, "at", Studio.time), done);
				}
				case "again" -> {
					Item i = item(b);
					if (i.speech == null || i.kind != Kind.AUDIO) {
						throw new Problem(400, "that isn't a voice line");
					}
					String text = str(b, "text", i.speech.text).strip();
					if (text.isEmpty()) {
						throw new Problem(400, "\"text\" is empty");
					}
					String who = speaker(b, v, load, v.voice(i.speech.voice) == null ? GuiVoice.chosen() : i.speech.voice);
					i.speech.text = text;
					yield GuiVoice.again(i, who);
				}
				case "listen" -> {
					Item i = item(b);
					if (!GuiVoice.hears(i)) {
						throw new Problem(400, "only sounds and videos can be listened to");
					}
					String ear = v.ear() == null ? Voices.EAR_BEST : v.ear();
					allowed(v.missingEar(ear), load);
					yield GuiVoice.listen(i, ear, done);
				}
				default -> throw new Problem(400, "action is one of speak, again, listen, subtitles, words, fit, cancel");
			};
		});
		if (job != null && flag(b, "wait", true)) {
			long end = System.nanoTime() + 50_000_000_000L;
			while (!job.done && System.nanoTime() < end) {
				Thread.sleep(50);
			}
			if (job.problem != null) {
				throw new Problem(409, job.problem);
			}
			if (job.done && !action.equals("again")) {
				try {
					String id = made.get(10, TimeUnit.SECONDS);
					return json(game(() -> {
						finish();
						JsonObject o = done();
						o.add("result", brief(item(id)));
						return o;
					}));
				} catch (TimeoutException ignored) {
				}
			}
		}
		return json(game(() -> {
			JsonObject o = done();
			o.add("voice", job());
			o.addProperty("note", "GET /studio shows \"voice\" until it is done");
			return o;
		}));
	}

	private static String speaker(JsonObject b, Voices v, boolean load, String def) {
		Voices.Voice x;
		if (has(b, "voice")) {
			String n = str(b, "voice");
			x = v.voice(n);
			if (x == null) {
				String name = one(n, v.all().stream().map(Voices.Voice::name).toList(), "voice");
				x = v.all().stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow();
			}
		} else {
			x = v.voice(def);
			if (x == null) {
				x = Voices.free().get(0);
			}
		}
		allowed(v.missing(x), load);
		return x.id();
	}

	private static void allowed(int mb, boolean load) {
		if (mb > 0 && !load) {
			throw new Problem(409, "this needs a one-time download of " + mb + " MB - send \"download\": true if the user is fine with that");
		}
	}

	// ---- time ----

	private static Answer time(JsonObject b) throws Exception {
		game(() -> {
			editable();
			if (has(b, "t")) {
				Studio.seek(num(b, "t", 0));
			}
			if (has(b, "play")) {
				Studio.play(flag(b, "play", false));
			} else if (has(b, "t")) {
				Studio.play(false);
			}
			return null;
		});
		boolean ready = flag(b, "play", false) || until(30, () -> Studio.project == null || !Studio.waiting && !Studio.loading(Studio.time));
		return json(game(() -> {
			JsonObject o = done();
			o.addProperty("time", round(Studio.time));
			o.addProperty("playing", Studio.playing);
			o.addProperty("ready", ready);
			double[] c = StudioWorld.camera();
			if (c != null) {
				JsonObject x = new JsonObject();
				String[] n = {"cam_x", "cam_y", "cam_z", "cam_yaw", "cam_pitch"};
				for (int k = 0; k < n.length; k++) {
					x.addProperty(n[k], round(c[k]));
				}
				o.add("camera", x);
			}
			return o;
		}));
	}

	// ---- pictures and videos ----

	private static BufferedImage grab(double t, int width) throws Exception {
		Path f = game(() -> {
			StudioProject p = editable();
			int w = Math.max(160, Math.min(3840, width));
			StudioExport.reset();
			StudioExport.thumbnail(w, Math.max(90, (int) Math.round(w * (double) p.height / p.width)), Math.max(0, Math.min(Math.max(0, p.length() - 0.001), t)));
			return null;
		});
		if (!until(90, () -> StudioExport.state == StudioExport.State.DONE || StudioExport.state == StudioExport.State.FAILED || StudioExport.state == StudioExport.State.IDLE)) {
			game(() -> {
				StudioExport.cancel();
				return null;
			});
			throw new Problem(409, "drawing the frame took too long");
		}
		f = game(() -> {
			StudioExport.State s = StudioExport.state;
			Path out = StudioExport.output;
			String why = StudioExport.message;
			StudioExport.reset();
			if (s != StudioExport.State.DONE) {
				throw new Problem(409, "couldn't draw the frame: " + why);
			}
			return out;
		});
		BufferedImage img = ImageIO.read(f.toFile());
		Files.deleteIfExists(f);
		return img;
	}

	private static Answer picture(BufferedImage img, String format) throws Exception {
		boolean jpg = format.startsWith("jp");
		BufferedImage out = img;
		if (jpg) {
			out = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
			Graphics2D g = out.createGraphics();
			g.drawImage(img, 0, 0, null);
			g.dispose();
		}
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		ImageIO.write(out, jpg ? "jpg" : "png", b);
		return new Answer(b.toByteArray(), jpg ? "image/jpeg" : "image/png");
	}

	private static Answer frame(Map<String, String> q) throws Exception {
		synchronized (RENDER) {
			double now = game(() -> {
				project();
				return Studio.time;
			});
			return picture(grab(num(q, "t", now), (int) num(q, "width", 960)), q.getOrDefault("format", "png"));
		}
	}

	private static Answer sheet(Map<String, String> q) throws Exception {
		synchronized (RENDER) {
			double length = game(() -> project().length());
			double from = num(q, "from", 0);
			double to = num(q, "to", length);
			int count = (int) Math.max(1, Math.min(48, num(q, "count", 12)));
			int cols = (int) Math.max(1, Math.min(8, num(q, "columns", Math.min(4, count))));
			int width = (int) Math.max(160, Math.min(1280, num(q, "width", 480)));
			BufferedImage all = null;
			Graphics2D g = null;
			for (int i = 0; i < count; i++) {
				// the middle of its share, so the first and last aren't only a fade
				double t = from + (to - from) * (i + 0.5) / count;
				BufferedImage f = grab(t, width);
				if (all == null) {
					all = new BufferedImage(f.getWidth() * cols, f.getHeight() * ((count + cols - 1) / cols), BufferedImage.TYPE_INT_RGB);
					g = all.createGraphics();
					g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
					g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
				}
				int x = i % cols * f.getWidth();
				int y = i / cols * f.getHeight();
				g.drawImage(f, x, y, null);
				String s = String.format(Locale.ROOT, "%.2f s", t);
				g.setColor(new Color(0, 0, 0, 170));
				g.fillRect(x, y, g.getFontMetrics().stringWidth(s) + 10, 19);
				g.setColor(Color.WHITE);
				g.drawString(s, x + 5, y + 14);
			}
			g.dispose();
			return picture(all, q.getOrDefault("format", "jpg"));
		}
	}

	private static JsonObject export() {
		JsonObject o = new JsonObject();
		o.addProperty("state", StudioExport.state.name());
		if (StudioExport.state == StudioExport.State.IDLE) {
			return o;
		}
		o.addProperty("message", StudioExport.message);
		if (StudioExport.busy()) {
			o.addProperty("progress", round(StudioExport.progress()));
			o.addProperty("frame", StudioExport.framesDone());
			o.addProperty("frames", StudioExport.framesTotal());
			double left = StudioExport.left();
			if (Double.isFinite(left) && left >= 0) {
				o.addProperty("secondsLeft", Math.round(left));
			}
		} else if (StudioExport.output != null && StudioExport.state == StudioExport.State.DONE) {
			o.addProperty("file", StudioExport.output.toString());
		}
		return o;
	}

	private static Answer export(JsonObject b) throws Exception {
		synchronized (RENDER) {
			return json(game(() -> {
				StudioProject p = editable();
				if (p.length() <= 0) {
					throw new Problem(409, "there is nothing on the timeline yet");
				}
				StudioExport.reset();
				StudioExport.start(whole(b, "width", p.width, 64, 7680), whole(b, "height", p.height, 64, 7680), whole(b, "fps", p.fps, 1, 240), whole(b, "quality", 1, 0, 2));
				JsonObject o = export();
				o.addProperty("ok", true);
				o.addProperty("note", "poll GET /studio/export until DONE");
				return o;
			}));
		}
	}

	private static Answer thumbnail(JsonObject b) throws Exception {
		synchronized (RENDER) {
			game(() -> {
				StudioProject p = editable();
				double at = num(b, "at", Studio.time);
				p.posterTime = at;
				StudioExport.reset();
				StudioExport.thumbnail(whole(b, "width", 1920, 64, 7680), whole(b, "height", 1080, 64, 7680), at);
				return null;
			});
			until(60, () -> !StudioExport.busy());
			return json(game(() -> {
				JsonObject o = export();
				o.addProperty("ok", StudioExport.state == StudioExport.State.DONE);
				return o;
			}));
		}
	}
}

package net.veloclient.launcher.doctor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.veloclient.launcher.instance.Instance;
import net.veloclient.launcher.instance.InstanceStore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The Java Doctor running a case.json (steps against the profile under -Duser.home) and printing what it found: the
 * reference for velo-doctor's examples/doctor_gate.rs. Run by gate/doctor/run.py, never against a real home.
 */
public class DoctorDump {

	private static String home;

	public static void main(String[] args) throws Exception {
		home = System.getProperty("user.home");
		Path dir = Path.of(args[0]);
		JsonObject spec = JsonParser.parseString(Files.readString(dir.resolve("case.json"))).getAsJsonObject();
		JsonArray out = new JsonArray();
		if (spec.has("units")) {
			for (JsonElement unit : spec.getAsJsonArray("units")) {
				out.add(unit(dir, unit.getAsJsonObject()));
			}
		}
		Diagnosis last = null;
		List<Doctor.Chosen> planned = List.of();
		if (spec.has("steps")) {
			for (JsonElement element : spec.getAsJsonArray("steps")) {
				JsonObject step = element.getAsJsonObject();
				String op = step.get("op").getAsString();
				Instance instance = instance(spec.get("instance").getAsString());
				JsonObject result = new JsonObject();
				result.addProperty("op", op);
				try {
					switch (op) {
						case "check" -> {
							last = Doctor.check(instance);
							result.add("diagnosis", diagnosis(last));
						}
						case "afterCrash" -> {
							last = Doctor.afterCrash(instance, text(dir, step, "crash"), text(dir, step, "log"), num(step, "exit", 1));
							result.add("diagnosis", diagnosis(last));
						}
						case "planAll" -> {
							planned = Doctor.planAll(instance, last);
							result.add("planned", chosen(planned));
						}
						case "applyAll", "apply" -> {
							List<Doctor.Chosen> use = planned;
							if (op.equals("apply")) {
								String id = step.get("issue").getAsString();
								var issue = last.issues().stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
								use = List.of(new Doctor.Chosen(issue, issue.fixes().get(num(step, "fix", 0))));
							}
							JsonArray progress = new JsonArray();
							Doctor.Outcome outcome = Doctor.apply(instance, last, use, (t, f) -> progress.add(t + " " + Math.round(f * 1000)));
							result.add("applied", fixes(outcome.applied()));
							JsonArray failures = new JsonArray();
							outcome.failures().forEach(f -> failures.add(clean(f)));
							result.add("failures", failures);
							result.add("progress", progress);
							result.add("after", diagnosis(outcome.after()));
							last = outcome.after().crashSignature() == null && last.crashSignature() != null ? last : outcome.after();
						}
						case "playAnyway" -> Doctor.playingAnyway(instance, last);
						case "gameExit" -> Doctor.onGameExit(instance, num(step, "code", 0), num(step, "ran", 60000),
								step.has("stopped") && step.get("stopped").getAsBoolean(), text(dir, step, "crash"), text(dir, step, "log"));
						case "report" -> result.add("report", Doctor.reportData(instance, last));
						default -> throw new IllegalArgumentException(op);
					}
				} catch (Exception e) {
					result.addProperty("threw", true);
					System.err.println(op + ": " + e);
				}
				out.add(result);
			}
		}
		Gson gson = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
		System.out.write(("\n@@DOCTOR@@\n" + gson.toJson(out)).getBytes(StandardCharsets.UTF_8));
		System.out.flush();
		System.exit(0);
	}

	private static Instance instance(String id) {
		return InstanceStore.loadAll().stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
	}

	private static int num(JsonObject step, String key, int fallback) {
		return step.has(key) ? step.get(key).getAsInt() : fallback;
	}

	private static String text(Path dir, JsonObject step, String key) throws Exception {
		if (!step.has(key) || step.get(key).isJsonNull()) {
			return null;
		}
		return new String(Files.readAllBytes(dir.resolve(step.get(key).getAsString())), StandardCharsets.UTF_8);
	}

	/** Paths under the throwaway home become "~". */
	private static String clean(String s) {
		return s == null ? null : s.replace(home, "~");
	}

	private static JsonElement string(String s) {
		return s == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(clean(s));
	}

	private static JsonObject diagnosis(Diagnosis d) {
		JsonObject o = new JsonObject();
		JsonArray issues = new JsonArray();
		d.issues().forEach(i -> issues.add(issue(i)));
		o.add("issues", issues);
		o.add("signature", string(d.crashSignature()));
		o.add("summary", string(d.crashSummary()));
		o.addProperty("needsReport", d.needsReport());
		return o;
	}

	private static JsonObject issue(Diagnosis.Issue i) {
		JsonObject o = new JsonObject();
		o.add("id", string(i.id()));
		o.addProperty("severity", i.severity().name());
		o.add("title", string(i.title()));
		o.add("detail", string(i.detail()));
		o.addProperty("fixable", i.fixable());
		o.add("fixes", fixes(i.fixes()));
		o.add("tried", fixes(i.tried()));
		return o;
	}

	private static JsonArray fixes(List<Diagnosis.Fix> fixes) {
		JsonArray out = new JsonArray();
		for (Diagnosis.Fix f : fixes) {
			JsonObject o = new JsonObject();
			o.add("label", string(f.label()));
			o.add("detail", string(f.detail()));
			o.add("key", string(f.key()));
			JsonArray actions = new JsonArray();
			f.actions().forEach(a -> actions.add(action(a)));
			o.add("actions", actions);
			JsonArray files = new JsonArray();
			Doctor.files(f).forEach(p -> files.add(clean(p.toString())));
			o.add("files", files);
			out.add(o);
		}
		return out;
	}

	private static JsonObject action(Diagnosis.Action a) {
		JsonObject o = new JsonObject();
		o.addProperty("type", a.getClass().getSimpleName());
		o.add("key", string(a.key()));
		o.add("target", string(a.target()));
		switch (a) {
			case Diagnosis.Action.Disable d -> o.add("name", string(d.name()));
			case Diagnosis.Action.Enable e -> o.add("name", string(e.name()));
			case Diagnosis.Action.Remove r -> o.add("name", string(r.name()));
			case Diagnosis.Action.Install i -> {
				o.add("project", string(i.project()));
				o.add("name", string(i.name()));
				o.add("providesId", string(i.providesId()));
				o.add("requirement", string(i.requirement()));
			}
			case Diagnosis.Action.Update u -> {
				o.add("name", string(u.name()));
				o.add("modId", string(u.modId()));
				o.addProperty("orElseDisable", u.orElseDisable());
				o.add("requirement", string(u.requirement()));
			}
			default -> {
			}
		}
		return o;
	}

	private static JsonArray chosen(List<Doctor.Chosen> chosen) {
		JsonArray out = new JsonArray();
		for (Doctor.Chosen c : chosen) {
			JsonObject o = new JsonObject();
			o.add("issue", issue(c.issue()));
			o.add("fix", fixes(List.of(c.fix())).get(0));
			out.add(o);
		}
		return out;
	}

	private static JsonElement unit(Path dir, JsonObject u) throws Exception {
		String fn = u.get("fn").getAsString();
		String a = u.has("a") && !u.get("a").isJsonNull() && u.get("a").isJsonPrimitive() ? u.get("a").getAsString() : null;
		String b = u.has("b") && !u.get("b").isJsonNull() ? u.get("b").getAsString() : null;
		if (u.has("file")) {
			a = new String(Files.readAllBytes(dir.resolve(u.get("file").getAsString())), StandardCharsets.UTF_8);
		}
		return switch (fn) {
			case "matches" -> new com.google.gson.JsonPrimitive(VersionPredicate.matches(u.get("a"), b));
			case "compare" -> new com.google.gson.JsonPrimitive(Integer.signum(VersionPredicate.compare(a, b)));
			case "fabricRange" -> string(CrashAnalyzer.fabricRange(a));
			case "signature" -> string(CrashAnalyzer.signature(a));
			case "errorsOnly" -> string(CrashAnalyzer.errorsOnly(a));
			case "bare" -> string(FixRunner.bare(a));
			case "prettyId" -> string(Rules.prettyId(a));
			case "describe" -> string(Rules.describe(u.get("a")));
			case "requirementText" -> string(Rules.requirementText(u.get("a")));
			case "newerThan" -> string(Rules.newerThan(a));
			case "causeOf" -> string(net.veloclient.launcher.ui.CrashReportDialog.causeOf(a, b));
			case "hash" -> string(Snapshot.hash(a));
			default -> throw new IllegalArgumentException(fn);
		};
	}
}

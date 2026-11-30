package net.veloclient.launcher.doctor;

import com.google.gson.JsonElement;
import net.veloclient.launcher.LauncherLog;
import net.veloclient.launcher.data.InstalledAsset;
import net.veloclient.launcher.data.VeloPaths;
import net.veloclient.launcher.doctor.Diagnosis.Action;
import net.veloclient.launcher.doctor.Diagnosis.Fix;
import net.veloclient.launcher.doctor.Diagnosis.Issue;
import net.veloclient.launcher.launch.Downloader;
import net.veloclient.launcher.modrinth.ModrinthClient;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * For every "A breaks / conflicts with B" finding, whatever the mods: looks for a version change that really lets both
 * stay, and offers it first. Candidates come from Modrinth and are judged by their own fabric.mod.json against every
 * enabled mod, in both directions - a newer version of the mod that's refused, else a newer one of the mod that refuses
 * it, else an older one of that (Sodium 0.9.4-beta.1 refuses every BBE there is, so Sodium steps back, 2026-11-30).
 * Offline, the finding stays as it was.
 */
final class ClashResolver {

	/** How many versions each way are downloaded and looked at. */
	private static final int NEWER = 4;
	private static final int OLDER = 6;
	/** Results per clash and profile state: the Doctor checks again after every fix and before launches. */
	private static final Map<String, List<Fix>> CACHE = new ConcurrentHashMap<>();

	private ClashResolver() {
	}

	static List<Issue> resolve(Snapshot s, List<Issue> issues) {
		List<Issue> out = new ArrayList<>(issues.size());
		for (Issue issue : issues) {
			out.add(resolve(s, issue));
		}
		return out;
	}

	private static Issue resolve(Snapshot s, Issue issue) {
		String[] id = issue.id().split(":");
		if (id.length != 3 || !id[0].equals("breaks") && !id[0].equals("conflicts")) {
			return issue;
		}
		ModScanner.ModInfo first = s.enabledById(id[1]);
		ModScanner.ModInfo second = s.enabledById(id[2]);
		if (first == null || second == null || first == second) {
			return issue;
		}
		// who refuses whom is what the jars say, not the order a message named them in
		ModScanner.ModInfo refuses = declares(first, second) ? first : declares(second, first) ? second : null;
		if (refuses == null) {
			return issue;
		}
		ModScanner.ModInfo refused = refuses == first ? second : first;
		List<Fix> changes;
		try {
			String key = s.fingerprint() + '|' + refuses.id() + '|' + refused.id();
			changes = CACHE.get(key);
			if (changes == null) {
				changes = changes(s, refuses, refused);
				CACHE.put(key, changes);
			}
		} catch (IOException | RuntimeException e) {
			LauncherLog.warn("Doctor: couldn't look for versions of " + refuses.id() + " and " + refused.id(), e);
			return issue;
		}
		if (changes.isEmpty()) {
			return issue;
		}
		List<Fix> fixes = new ArrayList<>(changes);
		// the rule's own guesses at updating either of the two are replaced by checked ones; turning off stays
		for (Fix fix : issue.fixes()) {
			boolean guess = fix.actions().stream().anyMatch(a -> a instanceof Action.Update u
					&& (u.modId().equals(refuses.id()) || u.modId().equals(refused.id())));
			if (!guess) {
				fixes.add(fix);
			}
		}
		return new Issue(issue.id(), issue.severity(), issue.title(), refuses.displayName() + " " + shown(refuses.version())
				+ " doesn't accept " + refused.displayName() + " " + shown(refused.version()) + ". " + changes.get(0).detail(), fixes,
				issue.tried());
	}

	private static List<Fix> changes(Snapshot s, ModScanner.ModInfo refuses, ModScanner.ModInfo refused) throws IOException {
		List<Fix> out = new ArrayList<>();
		Candidate newerRefused = find(s, refused, true);
		if (newerRefused != null) {
			out.add(fix("Update " + refused.displayName() + " to " + shown(newerRefused.mod.version()), newerRefused.mod.version(), refused,
					newerRefused, refused.displayName() + " " + shown(newerRefused.mod.version()) + " works with " + refuses.displayName() + " "
							+ shown(refuses.version()) + "."));
		}
		Candidate newerRefusing = find(s, refuses, true);
		if (newerRefusing != null) {
			out.add(fix("Update " + refuses.displayName() + " to " + shown(newerRefusing.mod.version()), newerRefusing.mod.version(), refuses,
					newerRefusing, refuses.displayName() + " " + shown(newerRefusing.mod.version()) + " works with " + refused.displayName() + " "
							+ shown(refused.version()) + "."));
		}
		if (newerRefusing == null) {
			Candidate older = find(s, refuses, false);
			if (older != null) {
				out.add(fix("Downgrade " + refuses.displayName() + " to " + shown(older.mod.version()), older.mod.version(), refuses, older,
						(newerRefused == null ? "No newer " + refused.displayName() + " works with it yet - " : "") + refuses.displayName()
								+ " " + shown(older.mod.version()) + " works with " + refused.displayName() + "."));
			}
		}
		return out;
	}

	private static Fix fix(String label, String version, ModScanner.ModInfo mod, Candidate candidate, String detail) {
		return new Fix(label, detail, List.of(new Action.Update(mod.file(), mod.displayName(), mod.id(), false, "id:" + candidate.versionId)));
	}

	private record Candidate(String versionId, ModScanner.ModInfo mod) {
	}

	/** The nearest newer (or older) version of {@code mod} that gets along with every enabled mod. */
	private static Candidate find(Snapshot s, ModScanner.ModInfo mod, boolean newer) throws IOException {
		String sha1 = Downloader.sha1Of(mod.file());
		InstalledAsset asset = s.assetOf(mod.file());
		String projectId = asset != null ? asset.projectId() : ModrinthClient.versionByFileSha1(sha1).map(v -> v.projectId()).orElse(null);
		if (projectId == null) {
			return null;
		}
		List<ModrinthClient.ProjectVersion> versions = new ArrayList<>(ModrinthClient.versions(projectId, s.instance().mcVersion(), "mod"));
		versions.sort(Comparator.comparing(ModrinthClient.ProjectVersion::datePublished).reversed());
		String published = versions.stream()
				.filter(v -> v.primaryFile().map(f -> sha1.equalsIgnoreCase(f.sha1())).orElse(false))
				.map(ModrinthClient.ProjectVersion::datePublished).findFirst()
				.or(() -> ModrinthClient.versionByFileSha1(sha1).map(ModrinthClient.ProjectVersion::datePublished))
				.orElse(null);
		if (published == null) {
			return null;
		}
		List<ModrinthClient.ProjectVersion> side = new ArrayList<>(versions.stream()
				.filter(v -> newer ? v.datePublished().compareTo(published) > 0 : v.datePublished().compareTo(published) < 0).toList());
		// newer: the newest first; older: the one closest to what's installed first
		int limit = newer ? NEWER : OLDER;
		for (int i = 0; i < side.size() && i < limit; i++) {
			ModrinthClient.ProjectVersion version = side.get(i);
			ModScanner.ModInfo candidate = read(version);
			if (candidate != null && fits(s, candidate, mod)) {
				return new Candidate(version.id(), candidate);
			}
		}
		return null;
	}

	/** Downloads a version (once) and reads its fabric.mod.json. */
	private static ModScanner.ModInfo read(ModrinthClient.ProjectVersion version) throws IOException {
		var file = version.primaryFile().orElse(null);
		if (file == null || file.sha1() == null) {
			return null;
		}
		Path dir = VeloPaths.root().resolve("cache").resolve("doctor-versions").resolve(file.sha1());
		Downloader.ensure(URI.create(file.url()), dir.resolve(file.filename()), file.sha1(), file.size(), n -> { });
		List<ModScanner.ModInfo> read = ModScanner.scan(dir);
		return read.size() == 1 && read.get(0).problem() == ModScanner.Problem.NONE ? read.get(0) : null;
	}

	/** Whether {@code candidate} in place of {@code replaced} satisfies and is accepted by every enabled mod. */
	static boolean fits(Snapshot s, ModScanner.ModInfo candidate, ModScanner.ModInfo replaced) {
		if (!candidate.id().equals(replaced.id())) {
			return false;
		}
		JsonElement minecraft = candidate.depends().get("minecraft");
		if (minecraft != null && !VersionPredicate.matches(minecraft, s.instance().mcVersion())) {
			return false;
		}
		for (ModScanner.ModInfo other : s.enabledMods()) {
			if (other == replaced || other.id() == null) {
				continue;
			}
			if (declares(candidate, other) || declares(other, candidate)) {
				return false;
			}
			JsonElement needsIt = other.depends().get(candidate.id());
			if (needsIt != null && !VersionPredicate.matches(needsIt, candidate.version())) {
				return false;
			}
			JsonElement itNeeds = candidate.depends().get(other.id());
			if (itNeeds != null && !VersionPredicate.matches(itNeeds, other.version())) {
				return false;
			}
		}
		return true;
	}

	/** {@code a}'s breaks or conflicts cover {@code b}'s version. */
	private static boolean declares(ModScanner.ModInfo a, ModScanner.ModInfo b) {
		return covers(a.breaks().get(b.id()), b.version()) || covers(a.conflicts().get(b.id()), b.version());
	}

	private static boolean covers(JsonElement range, String version) {
		return range != null && version != null && VersionPredicate.matches(range, version);
	}

	/** "0.9.2+mc26.2" is just "0.9.2" to a player. */
	private static String shown(String version) {
		int plus = version == null ? -1 : version.indexOf('+');
		return plus > 0 ? version.substring(0, plus) : version;
	}
}

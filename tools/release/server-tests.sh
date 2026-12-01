#!/usr/bin/env bash
# Runs some of the server's JUnit tests without Gradle: javac over the cached Gradle jars (gson, sqlite, JUnit 5) and
# JUnit's own launcher. Needed because the launcher work forbids Gradle runs on the dev PC; CI still runs `./gradlew :server:test`.
#   tools/release/server-tests.sh [TestClass ...]      default: LauncherEngineTest
# Scratch: ~/.cache/velo-rs-gate/pipeline/server-tests (deleted at the end unless KEEP=1).
set -euo pipefail
here=$(cd "$(dirname "$0")/../.." && pwd)
jdk=${JAVA_HOME_25:-/usr/lib/jvm/java-25-amazon-corretto}
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
jar() { find "$cache" -name "$1" ! -name '*-sources.jar' 2>/dev/null | sort | tail -1; }
cp=$(for j in 'gson-2.11.0.jar' 'sqlite-jdbc-3.46.1.3.jar' 'junit-jupiter-api-5.10.2.jar' 'junit-jupiter-engine-5.10.2.jar' 'junit-platform-commons-1.10.2.jar' \
	'junit-platform-engine-1.10.2.jar' 'junit-platform-launcher-1.10.2.jar' 'opentest4j-1.3.0.jar' 'apiguardian-api-1.1.2.jar'; do
	f=$(jar "$j"); [ -n "$f" ] || { echo "missing $j in $cache (run a Gradle build once)" >&2; exit 2; }; echo -n "$f:"; done)
work=$HOME/.cache/velo-rs-gate/pipeline/server-tests
rm -rf "$work"; mkdir -p "$work/classes" "$work/src"
trap '[ "${KEEP:-}" = 1 ] || rm -rf "$work"' EXIT
cat > "$work/src/Run.java" <<'JAVA'
import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.*;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
public class Run {
	public static void main(String[] names) throws Exception {
		var builder = LauncherDiscoveryRequestBuilder.request();
		for (String n : names) builder.selectors(selectClass(Class.forName("net.veloclient.server." + n)));
		var listener = new SummaryGeneratingListener();
		LauncherFactory.create().execute(builder.build(), listener);
		listener.getSummary().printTo(new java.io.PrintWriter(System.out));
		listener.getSummary().printFailuresTo(new java.io.PrintWriter(System.out), 15);
		System.exit(listener.getSummary().getTotalFailureCount() == 0 && listener.getSummary().getTestsFoundCount() > 0 ? 0 : 1);
	}
}
JAVA
tests=("${@:-LauncherEngineTest}")
files=$(find "$here/server/src/main/java" -name '*.java'; for t in "${tests[@]}"; do echo "$here/server/src/test/java/net/veloclient/server/$t.java"; done; echo "$work/src/Run.java")
"$jdk/bin/javac" -nowarn -proc:none -d "$work/classes" -cp "$cp" $files 2>&1 | grep -v '^Note:' || true
# the seed files the server reads at start are not needed by these tests
"$jdk/bin/java" -cp "$work/classes:$cp" Run "${tests[@]}" 2>&1 | grep -E "tests (found|successful|failed)|MethodSource|=>|Error|Exception" | head -30
exit "${PIPESTATUS[0]}"

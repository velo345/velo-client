#!/usr/bin/env python3
"""Differential gate for velo-doctor: the Java Doctor and the Rust one run the same cases (a profile folder plus steps)
and must print the same findings and leave the same files behind.

  gate/doctor/run.py                  generate the fixtures and run them
  gate/doctor/run.py --cases DIR      run the cases in DIR (e.g. from reports.py)
  gate/doctor/run.py --only NAME      only cases whose name contains NAME

Java runs under bwrap with no network (a fake Modrinth inside it where a case brings one) and a fixed /proc/meminfo.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
WORKSPACE = HERE.parent.parent
JAVA_SOURCES = WORKSPACE.parent / "launcher/src/main/java/net/veloclient/launcher/doctor"
APP = Path(os.environ.get("VELO_GATE_APP") or Path.home() / ".velo-client-dev/launcher-app/1.6.2.2")
JDK = Path("/usr/lib/jvm/java-25-amazon-corretto/bin")
CACHE = Path(os.environ.get("VELO_GATE_DOCTOR_CACHE") or Path.home() / ".cache/velo-rs-gate/velo-doctor")
sys.path.insert(0, str(HERE.parent / "lib"))
import refcache  # noqa: E402   (a case's Java side only runs when its input changed; VELO_GATE_NOCACHE=1 = always run)


def sh(*args, **kw):
    subprocess.run([str(a) for a in args], check=True, **kw)


def build():
    classes = CACHE / "cmp/classes"
    launch = JAVA_SOURCES.parent / "launch"
    stamp = refcache.key_of([f"a:{APP}", f"f:{JAVA_SOURCES}", f"f:{launch / 'GraphicsApi.java'}", f"f:{launch / 'GameJars.java'}", f"f:{HERE / 'DoctorDump.java'}"])
    fresh = not ((classes / ".stamp").exists() and (classes / ".stamp").read_text() == stamp)
    if fresh:
        shutil.rmtree(classes, ignore_errors=True)
        classes.mkdir(parents=True)
    classpath = ":".join(str(p) for p in [APP / "launcher.jar", *sorted(APP.glob("*.jar"))])
    # The reference jar (built from an older tree) lacks Velo's own Vulkan renderer in GraphicsApi / GameJars: those two come from
    # the source tree Rust is ported from, like the doctor package itself.
    if fresh:
        sh(JDK / "javac", "-nowarn", "-d", classes, "-cp", classpath, *sorted(JAVA_SOURCES.glob("*.java")),
           launch / "GraphicsApi.java", launch / "GameJars.java", HERE / "DoctorDump.java")
        (classes / ".stamp").write_text(stamp)
    env = dict(os.environ, CARGO_BUILD_JOBS="4")
    sh(HERE.parent / "lib/cargo-fast", "build", "-q", "-p", "velo-doctor", "--example", "doctor_gate", cwd=WORKSPACE, env=env)
    tls = CACHE / "tls"
    if not (tls / "trust.p12").exists():
        tls.mkdir(exist_ok=True)
        quiet = dict(stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        sh("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "3650", "-subj", "/CN=gate ca",
           "-keyout", tls / "ca.key", "-out", tls / "ca.pem", **quiet)
        sh("openssl", "req", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=api.modrinth.com",
           "-keyout", tls / "key.pem", "-out", tls / "req.pem", **quiet)
        (tls / "ext").write_text("subjectAltName=DNS:api.modrinth.com,DNS:cdn.modrinth.com\nbasicConstraints=CA:FALSE\n")
        sh("openssl", "x509", "-req", "-in", tls / "req.pem", "-CA", tls / "ca.pem", "-CAkey", tls / "ca.key", "-CAcreateserial",
           "-days", "3650", "-extfile", tls / "ext", "-out", tls / "cert.pem", **quiet)
        sh(JDK / "keytool", "-importcert", "-noprompt", "-alias", "gate", "-file", tls / "ca.pem", "-keystore", tls / "trust.p12",
           "-storetype", "PKCS12", "-storepass", "changeit", **quiet)
    resources = CACHE / "resources/gamejars"
    resources.mkdir(parents=True, exist_ok=True)
    (resources / "1.21.11.vulkan").write_text("1")
    # the same marker for Java (a launcher build whose 1.21.11 jar brings Velo's own Vulkan renderer): a reference jar built
    # without it would send Java down the VulkanMod / OpenGL branches while Rust gets the marker from `resources`
    shim = CACHE / "cmp/shim/net/veloclient/launcher/gamejars"
    shim.mkdir(parents=True, exist_ok=True)
    (shim / "1.21.11.vulkan").write_text("1")
    return f"{CACHE / 'cmp/shim'}:{classes}:{classpath}", WORKSPACE / "target/debug/examples/doctor_gate"


def total_mb():
    for line in Path("/proc/meminfo").read_text().splitlines():
        if line.startswith("MemTotal:"):
            return int(line.split()[1]) // 1024


def normalize(text):
    text = re.sub(r'("(?:at|createdAtEpochMillisNow)": )\d+', r"\g<1>0", text)
    # offline / HTTP error texts come from the two HTTP stacks, not from the Doctor
    text = re.sub(r"(HTTP 404 from Modrinth:|HTTP 404 downloading|Couldn't contact Modrinth:)[^\"]*", r"\1 ...", text)
    # Java's HttpClient has no message for a refused connection; ureq's reads "HTTP 404 ..." - the same failure
    return re.sub(r"((?:Install|Update) [^\"]*?): (?:null|HTTP 404 from Modrinth: \.\.\.)", r"\1: <network>", text)


def tree(home):
    out = {}
    for path in sorted(home.rglob("*")):
        rel = path.relative_to(home).as_posix()
        if rel.endswith("verified-files.tsv") or "/logs/launcher" in rel or rel.startswith(".java"):
            continue
        if path.is_dir():
            out[rel + "/"] = ""
            continue
        data = path.read_bytes()
        try:
            if len(data) > 200_000 or b"\0" in data:
                raise ValueError
            out[rel] = normalize(data.decode())
        except (ValueError, UnicodeDecodeError):
            out[rel] = "sha1:" + hashlib.sha1(data).hexdigest()
    return out


def run_side(side, case, work, classpath, rust, spec):
    target = work / side / case.name
    shutil.rmtree(target, ignore_errors=True)
    shutil.copytree(case, target, symlinks=True, copy_function=shutil.copy2)
    home = target / "home"
    machine = spec.get("machine", {})
    total = machine.get("total_mb", total_mb())
    available = machine.get("available_mb", 6144)
    if side == "java":
        meminfo = target / "meminfo"
        meminfo.write_text(f"MemTotal: {total * 1024} kB\nMemAvailable: {available * 1024} kB\n")
        java = [str(JDK / "java"), "-Xmx384m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", f"-Duser.home={home}",
                "-Duser.language=en", "-Duser.country=US", "-Dfile.encoding=UTF-8",
                f"-Djavax.net.ssl.trustStore={CACHE / 'tls/trust.p12'}", "-Djavax.net.ssl.trustStorePassword=changeit"]
        command = ["bwrap", "--dev-bind", "/", "/", "--ro-bind", str(meminfo), "/proc/meminfo", "--unshare-net"]
        if (target / "modrinth.json").exists():
            command += ["python3", "-I", str(HERE / "fake_modrinth.py"), str(target), str(CACHE / "tls/cert.pem"),
                        str(CACHE / "tls/key.pem"), "--", *java, "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=PROXY_PORT"]
        else:
            command += java
        command += ["-cp", classpath, "net.veloclient.launcher.doctor.DoctorDump", str(target)]
        if "total_mb" in machine:
            # Java reads total memory from its cgroup limit
            command = ["systemd-run", "--user", "--scope", "-q", "-p", f"MemoryMax={total}M", *command]
    else:
        command = [str(rust), str(target), str(home), str(total), str(available), str(CACHE / "resources")]
    done = subprocess.run(command, capture_output=True, timeout=180)
    if done.returncode != 0:
        raise RuntimeError(f"{side} failed: {done.stderr.decode(errors='replace')[-2000:]}")
    return json.loads(normalize(done.stdout.decode().rsplit("@@DOCTOR@@\n", 1)[-1])), tree(home), done.stderr.decode(errors="replace")


def java_side(case, work, classpath, rust, spec):
    """run_side("java", ...) or what the last run with the same input gave."""
    launch = JAVA_SOURCES.parent / "launch"
    machine = spec.get("machine", {})
    key = refcache.key_of([f"a:{APP}", "t:", f"f:{case}", f"f:{JAVA_SOURCES}", f"f:{launch / 'GraphicsApi.java'}", f"f:{launch / 'GameJars.java'}",
                           f"f:{HERE / 'DoctorDump.java'}", f"f:{HERE / 'fake_modrinth.py'}", f"s:doctor-java|{machine.get('total_mb', total_mb())}|{machine.get('available_mb', 6144)}"])
    cache_file = work / "java-result" / f"{case.name}.json"
    cache_file.parent.mkdir(parents=True, exist_ok=True)
    if refcache.fetch(key, [str(cache_file)]) == 0:
        return tuple(json.loads(cache_file.read_text()))
    result = run_side("java", case, work, classpath, rust, spec)
    cache_file.write_text(json.dumps(result))
    refcache.store(key, [str(cache_file)])
    return result


def differences(a, b, path="", out=None):
    out = [] if out is None else out
    if len(out) >= 12:
        return out
    if isinstance(a, dict) and isinstance(b, dict):
        for k in sorted(set(a) | set(b)):
            if k not in a or k not in b:
                out.append(f"{path}/{k}: only in {'java' if k in a else 'rust'}: {str(a.get(k, b.get(k)))[:300]}")
            else:
                differences(a[k], b[k], f"{path}/{k}", out)
    elif isinstance(a, list) and isinstance(b, list):
        for i, (x, y) in enumerate(zip(a, b)):
            differences(x, y, f"{path}[{i}]", out)
        if len(a) != len(b):
            out.append(f"{path}: java has {len(a)}, rust {len(b)}; extra: {str((a[len(b):] or b[len(a):])[0])[:300]}")
    elif a != b:
        out.append(f"{path}: java={str(a)[:300]!r} rust={str(b)[:300]!r}")
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--cases", type=Path)
    parser.add_argument("--only")
    parser.add_argument("--jobs", type=int, default=3)
    parser.add_argument("--stats", action="store_true", help="count the issue ids Java found")
    args = parser.parse_args()
    classpath, rust = build()
    cases_dir = args.cases
    if cases_dir is None:
        cases_dir = CACHE / "fixtures"
        shutil.rmtree(cases_dir, ignore_errors=True)
        sh(sys.executable, "-I", HERE / "fixtures.py", cases_dir)
    work = CACHE / "work" / cases_dir.name
    work.mkdir(parents=True, exist_ok=True)
    cases = sorted(p for p in cases_dir.iterdir() if (p / "case.json").exists() and (not args.only or args.only in p.name))
    stats = {}
    steps = [0]

    def one(case):
        spec = json.loads((case / "case.json").read_text())
        try:
            jo, jt, je = java_side(case, work, classpath, rust, spec)
            ro, rt, re_ = run_side("rust", case, work, classpath, rust, spec)
        except Exception as e:  # noqa: BLE001
            return case.name, [str(e)], ""
        steps[0] += len(jo)
        for result in jo:
            if isinstance(result, dict):
                for key in ("diagnosis", "after"):
                    for issue in (result.get(key) or {}).get("issues", []):
                        prefix = issue["id"].split(":")[0]
                        stats[prefix] = stats.get(prefix, 0) + 1
        problems = differences(jo, ro, "out") + differences(jt, rt, "files")
        return case.name, problems, (je, re_)

    failed = 0
    with ThreadPoolExecutor(args.jobs) as pool:
        for name, problems, errors in pool.map(one, cases):
            if problems:
                failed += 1
                print(f"DIFFERENT {name}")
                for p in problems[:8]:
                    print("   ", p)
                if errors:
                    print("    java err:", errors[0][-400:].strip())
                    print("    rust err:", errors[1][-400:].strip())
    print(f"cases: {len(cases)}, same: {len(cases) - failed}, different: {failed}, steps/units compared: {steps[0]}")
    if args.stats:
        print("issue ids Java found:", json.dumps(dict(sorted(stats.items()))))
    sys.exit(1 if failed or not cases else 0)


main()

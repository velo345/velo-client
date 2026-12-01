#!/usr/bin/env python3
"""Lint: `app()` (a UI-thread thread_local) must never run on a background thread.

A work closure of `widgets::background`, a `thread::spawn` / `Builder::spawn` body or a service listener (`add_listener`,
`on_wallet_changed`, ...) runs off the UI thread. Reading `app()` there panics ("the app is started" in the 1.6.x owner log,
2026-12-01, from the version chip's popup). Read what the job needs *before* it starts, or do it inside `run_later`.

Checks, per such closure (anything inside `run_later(...)` is the UI thread and is skipped):
  - a direct `app()` / `crate::app::app()` call
  - a call to a free function defined exactly once in the crate that itself (transitively, up to 4 levels) calls `app()`
Usage: gate/lint-app-off-thread.py [dir ...]   (default: velo-app/src)   exit 1 when something is found.
"""
import os, re, sys

here = os.path.dirname(os.path.abspath(__file__))
roots = sys.argv[1:] or [os.path.join(here, "..", "velo-app", "src")]

files = {}
for root in roots:
    for d, _, fs in os.walk(root):
        if "/target" in d or "/examples" in d:
            continue
        for f in fs:
            if f.endswith(".rs"):
                p = os.path.normpath(os.path.join(d, f))
                files[p] = open(p, encoding="utf-8").read().split("#[cfg(test)]")[0]  # unit tests may do it on purpose


def balanced(s, i, open_c, close_c):
    """index just past the group that opens at s[i]"""
    depth = 0
    j = i
    while j < len(s):
        c = s[j]
        if c == '"':  # skip string literals
            j += 1
            while j < len(s) and s[j] != '"':
                j += 2 if s[j] == "\\" else 1
        elif c == open_c:
            depth += 1
        elif c == close_c:
            depth -= 1
            if depth == 0:
                return j + 1
        j += 1
    return len(s)


def split_args(inner):
    args, depth, cur, i = [], 0, [], 0
    while i < len(inner):
        c = inner[i]
        if c == '"':
            j = i + 1
            while j < len(inner) and inner[j] != '"':
                j += 2 if inner[j] == "\\" else 1
            cur.append(inner[i : j + 1])
            i = j + 1
            continue
        if c in "([{":
            depth += 1
        elif c in ")]}":
            depth -= 1
        if c == "," and depth == 0:
            args.append("".join(cur))
            cur = []
        else:
            cur.append(c)
        i += 1
    if "".join(cur).strip():
        args.append("".join(cur))
    return args


RUN_LATER = re.compile(r"run_later\s*\(")


def without_ui_thread(body):
    out, i = [], 0
    while True:
        m = RUN_LATER.search(body, i)
        if not m:
            out.append(body[i:])
            return "".join(out)
        out.append(body[i : m.start()])
        i = balanced(body, m.end() - 1, "(", ")")


APP_CALL = re.compile(r"(?<![\w.])(?:crate::app::|app::)?app\s*\(\s*\)")
FN = re.compile(r"\bfn\s+([A-Za-z_0-9]+)")
fns = {}
for p, s in files.items():
    for m in FN.finditer(s):
        # the body: first '{' before the next ';' at depth 0 of the signature
        j, depth = m.end(), 0
        while j < len(s):
            if s[j] in "([<":
                depth += 1
            elif s[j] in ")]>" and not (s[j] == ">" and s[j - 1] == "-"):
                depth -= 1
            elif s[j] == ";" and depth <= 0:
                j = -1
                break
            elif s[j] == "{" and depth <= 0:
                break
            j += 1
        if j < 0 or j >= len(s):
            continue
        fns.setdefault(m.group(1), []).append(without_ui_thread(s[j : balanced(s, j, "{", "}")]))

CALL = re.compile(r"(?<![.\w])((?:\w+::)*)([a-z_][a-z_0-9]*)\s*\(")


def callees(body):
    """free functions of this crate a body may call: bare names and crate::/super::/self:: paths (a `foo::bar(` is somebody else's)"""
    return sorted({n for prefix, n in CALL.findall(body) if not prefix or prefix.split("::")[0] in ("crate", "super", "self")})


def reaches_app(name, depth=0, seen=None):
    seen = seen if seen is not None else set()
    if name in seen or depth > 4 or len(fns.get(name, [])) != 1:
        return None
    seen.add(name)
    body = fns[name][0]
    if APP_CALL.search(body):
        return [name]
    for c in callees(body):
        r = reaches_app(c, depth + 1, seen)
        if r:
            return [name] + r
    return None


def is_binding(text, name):
    return re.search(rf"\blet\s+(?:mut\s+)?{name}\b|[(,|]\s*(?:mut\s+)?{name}\s*:", text) is not None


STARTERS = re.compile(
    r"(?P<bg>\bbackground\s*\()|(?P<spawn>\bthread::spawn\s*\(|\.spawn\s*\()"
    r"|(?P<listen>\b(?:add_\w*listener|on_\w*changed|on_plus_change|on_change)\s*\()"
)
problems = 0
for p, s in sorted(files.items()):
    for m in STARTERS.finditer(s):
        end = balanced(s, m.end() - 1, "(", ")")
        args = split_args(s[m.end() : end - 1])
        if m.group("bg"):
            # background(ui, work, done): only `work` is off the UI thread
            work = args[1:2] if len(args) >= 3 else []
        elif m.group("spawn"):
            work = args[:1]
        else:
            work = args[-1:]
        for w in work:
            if not re.match(r"\s*(move\s*)?\|", w):
                continue  # a path / a variable: nothing to read here
            body = without_ui_thread(w)
            line = s.count("\n", 0, m.start()) + 1
            if APP_CALL.search(body):
                print(f"{os.path.relpath(p)}:{line}: app() called inside a background closure")
                problems += 1
                continue
            for c in callees(body):
                if is_binding(s, c):
                    continue  # a closure / parameter of that name, not the free function
                chain = reaches_app(c)
                if chain:
                    print(f"{os.path.relpath(p)}:{line}: background closure calls {' -> '.join(chain)} -> app()")
                    problems += 1
if problems:
    print(f"\n{problems} place(s) would panic on a background thread (read app() first, or use run_later)")
    sys.exit(1)
print("ok: no app() on a background thread")

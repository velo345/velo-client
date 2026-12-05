"""
Sets up the VELO project (bugs and crashes) and the IDEA project (suggestions and feature requests) for tester / player
reports (safe to run again: it only adds what is missing). Both use the same Velo fields and lists, so the server, the
Discord bot and the Tester window treat them alike. Everything in English.

  python3 tools/youtrack/setup.py
"""
import yt

PROJECT = "VELO"
# Suggestions / feature requests (the project exists - made by staff - and gets the Velo fields here)
IDEAS = "IDEA"
IDEA_TYPES = ("Suggestion", "Feature Request")
ADMIN = None   # the token's own user (looked up)

TYPES = [("Bug", "20"), ("Crash", "19"), ("Performance", "13"), ("Visual / UI", "11"), ("Feature Request", "6"),
         ("Suggestion", "8"), ("Task", "0")]
# (name, resolved, colour id)
STATES = [("New", False, "2"), ("Confirmed", False, "13"), ("In Progress", False, "6"), ("Needs Info", False, "8"),
          ("Testing", False, "5"), ("Fixed", True, "4"), ("Verified", True, "3"), ("Can't Reproduce", True, "0"), ("Duplicate", True, "0"),
          ("Won't Fix", True, "0")]
# Testing: done by us, testers check it; only after the tester phase it becomes Fixed / Verified
COLUMNS = [["New"], ["Confirmed"], ["In Progress"], ["Needs Info"], ["Testing"], ["Fixed"], ["Verified"]]
# suggestions: Confirmed = planned
IDEA_COLUMNS = [["New"], ["Confirmed"], ["In Progress"], ["Testing"], ["Fixed"]]
AREAS = ["Launcher", "Game", "Title Screen", "HUD & Modules", "Cosmetics", "Velo+", "Performance", "Clips & Rewind",
         "Friends & Party", "Store", "Velo World", "Installer & Updates", "Server", "Website"]
PLATFORMS = ["Windows", "macOS", "Linux"]
MINECRAFT = ["1.8.9", "1.21.1", "1.21.4", "1.21.10", "1.21.11", "26.1", "26.2", "26.3"]
SOURCES = ["Tester Window", "Test Plan", "In-Game", "Launcher", "Crash Telemetry", "Discord"]
# Tags, in four families (colour per family): where it came from, what's attached, the player's setup (set by the
# server from logs / mod lists) and triage (set by hand).
TAGS = [
    # origin
    ("tester", "4"), ("player-report", "4"), ("telemetry", "4"), ("discord", "4"), ("discord-bug", "4"), ("discord-suggestion", "4"),
    # evidence
    ("has-video", "24"), ("has-screenshot", "24"), ("has-logs", "24"), ("has-crash-log", "24"),
    # setup
    ("vulkan", "11"), ("opengl", "11"), ("sodium", "11"), ("iris", "11"), ("essential", "11"), ("modded", "11"),
    # triage
    ("needs-repro", "13"), ("regression", "8"), ("quick-win", "3"), ("release-blocker", "8"),
]
RENAMED_TAGS = {"has-game-log": "has-logs"}
DEMO_TAGS = ["produktivität", "Tipp"]


def project():
    for p in yt.get("admin/projects", "id,shortName", "$top=100"):
        if p["shortName"] == PROJECT:
            return p["id"]
    return yt.post("admin/projects", {"name": "Velo Client", "shortName": PROJECT, "leader": {"id": ADMIN}}, "id")["id"]


def bundle(kind, name, values, extra=None):
    """An enum/state/ownedField bundle with these values (created or completed)."""
    found = [b for b in yt.get(f"admin/customFieldSettings/bundles/{kind}", "id,name", "$top=200") if b["name"] == name]
    bid = found[0]["id"] if found else yt.post(f"admin/customFieldSettings/bundles/{kind}", {"name": name}, "id")["id"]
    have = {v["name"]: v["id"] for v in yt.get(f"admin/customFieldSettings/bundles/{kind}/{bid}/values", "id,name", "$top=200")}
    for i, value in enumerate(values):
        name_ = value[0] if isinstance(value, tuple) else value
        body = {"name": name_, "ordinal": i}
        if kind == "state":
            body["isResolved"] = value[1]
            body["color"] = {"id": value[2]}
        elif kind == "enum" and isinstance(value, tuple):
            body["color"] = {"id": value[1]}
        if extra:
            body.update(extra)
        if name_ in have:
            yt.post(f"admin/customFieldSettings/bundles/{kind}/{bid}/values/{have[name_]}", body, "id")
        else:
            yt.post(f"admin/customFieldSettings/bundles/{kind}/{bid}/values", body, "id")
    return bid


def prototypes():
    """Field prototypes by name. Staff made a second "Type" / "Platform" / "Source" (state fields) for their own
    projects - the oldest one of a name is Velo's."""
    out = {}
    for f in sorted(yt.get("admin/customFieldSettings/customFields", "id,name", "$top=200"),
                    key=lambda f: int(f["id"].split("-")[1])):
        out.setdefault(f["name"], f["id"])
    return out


def prototype(name, field_type):
    found = prototypes().get(name)
    if found:
        return found
    return yt.post("admin/customFieldSettings/customFields", {"name": name, "fieldType": {"id": field_type}}, "id")["id"]


def attach(pid, field_id, ptype, bundle_id=None, empty="Unknown", can_be_empty=True, default=None):
    fields = yt.get(f"admin/projects/{pid}/customFields", "id,field(id),bundle(id)", "$top=100")
    current = [f for f in fields if f["field"]["id"] == field_id]
    if current and bundle_id and current[0].get("bundle", {}).get("id") != bundle_id:
        yt.call("DELETE", f"admin/projects/{pid}/customFields/{current[0]['id']}")
        current = []
    body = {"$type": ptype, "field": {"id": field_id}, "canBeEmpty": can_be_empty, "emptyFieldText": empty}
    if bundle_id:
        body["bundle"] = {"id": bundle_id}
    if default:
        body["defaultValues"] = default
    if current:
        yt.post(f"admin/projects/{pid}/customFields/{current[0]['id']}", body, "id")
    else:
        yt.post(f"admin/projects/{pid}/customFields", body, "id")


def shared_fields(pid, proto, type_bundle, state_bundle):
    """The Velo fields of a report project (VELO and IDEA alike)."""
    bug = [v for v in yt.get(f"admin/customFieldSettings/bundles/enum/{type_bundle}/values", "id,name") if v["name"] == "Bug"][0]
    attach(pid, proto["Type"], "EnumProjectCustomField", type_bundle, can_be_empty=False, default=[{"id": bug["id"]}])
    new = [v for v in yt.get(f"admin/customFieldSettings/bundles/state/{state_bundle}/values", "id,name") if v["name"] == "New"][0]
    attach(pid, proto["State"], "StateProjectCustomField", state_bundle, can_be_empty=False, default=[{"id": new["id"]}])
    # extra fields the Tester window fills in
    platform_bundle = bundle("enum", "Velo: Platform", PLATFORMS)
    minecraft_bundle = bundle("enum", "Velo: Minecraft", MINECRAFT)
    source_bundle = bundle("enum", "Velo: Source", SOURCES)
    attach(pid, prototype("Tester", "string"), "SimpleProjectCustomField", empty="Nobody")
    attach(pid, prototype("Tester UUID", "string"), "SimpleProjectCustomField", empty="-")
    attach(pid, prototype("Platform", "enum[1]"), "EnumProjectCustomField", platform_bundle)
    attach(pid, prototype("Minecraft", "enum[1]"), "EnumProjectCustomField", minecraft_bundle)
    attach(pid, prototype("Source", "enum[1]"), "EnumProjectCustomField", source_bundle)
    attach(pid, prototype("Test Item", "string"), "SimpleProjectCustomField", empty="-")
    attach(pid, prototype("Velo Build", "string"), "SimpleProjectCustomField", empty="-")
    attach(pid, prototype("Velo Report", "string"), "SimpleProjectCustomField", empty="-")
    attach(pid, prototype("Player", "string"), "SimpleProjectCustomField", empty="-")
    attach(pid, prototype("Occurrences", "integer"), "SimpleProjectCustomField", empty="1")



def ideas_project(proto, type_bundle, state_bundle):
    """IDEA (suggestions): the same Velo fields as VELO - Priority, Area, Assignee (the VELO team list) and the report
    fields - so moved issues keep their values and the server / bot read and write both the same way. Staff-made
    extra fields (SuggestionType, SuggestionSource) stay."""
    found = [p["id"] for p in yt.get("admin/projects", "id,shortName", "$top=100") if p["shortName"] == IDEAS]
    if not found:
        return None
    pid = found[0]
    velo = [p["id"] for p in yt.get("admin/projects", "id,shortName", "$top=100") if p["shortName"] == PROJECT][0]
    shared_fields(pid, proto, type_bundle, state_bundle)
    suggestion = [v for v in yt.get(f"admin/customFieldSettings/bundles/enum/{type_bundle}/values", "id,name") if v["name"] == "Suggestion"][0]
    attach(pid, proto["Type"], "EnumProjectCustomField", type_bundle, can_be_empty=False, default=[{"id": suggestion["id"]}])
    have = {f["field"]["name"] for f in yt.get(f"admin/projects/{pid}/customFields", "field(name)", "$top=100")}
    for f in yt.get(f"admin/projects/{velo}/customFields", "id,$type,field(id,name),bundle(id),canBeEmpty,emptyFieldText", "$top=100"):
        name = f["field"]["name"]
        if name in ("Priority", "Subsystem", "Assignee") and name not in have:
            body = {"$type": f["$type"], "field": {"id": f["field"]["id"]}, "canBeEmpty": f.get("canBeEmpty", True),
                    "emptyFieldText": f.get("emptyFieldText") or "Unknown"}
            if f.get("bundle"):
                body["bundle"] = {"id": f["bundle"]["id"]}
            yt.post(f"admin/projects/{pid}/customFields", body, "id")
    for f in yt.get(f"admin/projects/{pid}/customFields", "id,field(name),$type", "$top=50"):
        if f["field"]["name"] == "Assignee":
            yt.post(f"admin/projects/{pid}/customFields/{f['id']}", {"$type": f["$type"], "defaultValues": [{"id": ADMIN}],
                                                                    "canBeEmpty": True, "emptyFieldText": "Unassigned"}, "id")
    return pid


def main():
    global ADMIN
    ADMIN = yt.get("users/me", "id")["id"]
    english = {"id": "en_US", "locale": "en_US", "language": "en"}
    yt.post("admin/globalSettings/localeSettings", {"locale": english}, "id")
    yt.post("users/me/profiles/general", {"locale": english}, "id")
    pid = project()
    for f in yt.get(f"admin/projects/{pid}/customFields", "id,field(name),$type", "$top=50"):
        if f["field"]["name"] == "Assignee":
            yt.post(f"admin/projects/{pid}/customFields/{f['id']}", {"$type": f["$type"], "defaultValues": [{"id": ADMIN}],
                                                                    "canBeEmpty": True, "emptyFieldText": "Unassigned"}, "id")
    yt.post(f"admin/projects/{pid}", {
        "name": "Velo Client",
        "description": "Bugs and crashes from Velo Client testers and players (suggestions and feature requests live in "
                       "IDEA). Reports from the Tester window arrive here automatically with screenshots, videos and logs; "
                       "status and public comments go back to the reporter's Tester window.",
    }, "id")
    proto = prototypes()

    # Type, State: own English lists for this project
    type_bundle = bundle("enum", "Velo: Type", TYPES)
    bug = [v for v in yt.get(f"admin/customFieldSettings/bundles/enum/{type_bundle}/values", "id,name") if v["name"] == "Bug"][0]
    attach(pid, proto["Type"], "EnumProjectCustomField", type_bundle, can_be_empty=False, default=[{"id": bug["id"]}])
    state_bundle = bundle("state", "Velo: State", STATES)
    new = [v for v in yt.get(f"admin/customFieldSettings/bundles/state/{state_bundle}/values", "id,name") if v["name"] == "New"][0]
    attach(pid, proto["State"], "StateProjectCustomField", state_bundle, can_be_empty=False, default=[{"id": new["id"]}])

    # the project's own lists get English names; Subsystem holds the areas
    for f in yt.get(f"admin/projects/{pid}/customFields", "id,field(name),bundle(id,$type)", "$top=100"):
        b = f.get("bundle")
        if not b:
            continue
        field = f["field"]["name"]
        kind = {"OwnedBundle": "ownedField", "VersionBundle": "version", "BuildBundle": "build", "UserBundle": "user"}.get(b["$type"])
        names = {"Subsystem": "Velo: Area", "Fix versions": "Velo: Versions", "Affected versions": "Velo: Versions",
                 "Fixed in build": "Velo: Builds", "Assignee": "Velo: Team"}
        if kind and field in names:
            yt.post(f"admin/customFieldSettings/bundles/{kind}/{b['id']}", {"name": names[field]}, "id")
        if field == "Subsystem":
            bundle("ownedField", "Velo: Area", AREAS)

    shared_fields(pid, proto, type_bundle, state_bundle)
    ideas = ideas_project(proto, type_bundle, state_bundle)

    # tags: shared with everyone on the instance, editable by the project team
    everyone = [g for g in yt.get("groups", "id,name", "$top=50") if g["name"] == "All Users"][0]["id"]
    team = [g for g in yt.get("groups", "id,name", "$top=50") if g["name"] == "Velo Client Team"][0]["id"]
    tags = {t["name"]: t["id"] for t in yt.get("tags", "id,name", "$top=200")}
    for old, new in RENAMED_TAGS.items():
        if old in tags and new not in tags:
            yt.post(f"tags/{tags[old]}", {"name": new}, "id")
            tags[new] = tags.pop(old)
    for name in DEMO_TAGS:
        if name in tags:
            yt.call("DELETE", f"tags/{tags.pop(name)}")
    for name, color in TAGS:
        body = {"name": name, "color": {"id": color}, "visibleFor": {"id": everyone}, "updateableBy": {"id": team}}
        if name in tags:
            yt.post(f"tags/{tags[name]}", body, "id")
        else:
            yt.post("tags", body, "id")

    # saved searches
    queries = [
        ("Tester inbox", f"project: {PROJECT} State: New sort by: created desc"),
        ("Open tester reports", f"project: {PROJECT} #Unresolved has: Tester sort by: Priority, updated desc"),
        ("Broken test items", f"project: {PROJECT} Source: {{Test Plan}} #Unresolved"),
        ("Top crashes", f"project: {PROJECT} Type: Crash #Unresolved sort by: Occurrences desc"),
        ("Player bug reports", f"project: {PROJECT} tag: player-report Type: -Crash #Unresolved sort by: created desc"),
        ("Needs info from testers", f"project: {PROJECT} State: {{Needs Info}}"),
        ("Fixed - waiting for verify", f"project: {PROJECT} State: Fixed sort by: updated desc"),
        ("Suggestions inbox", f"project: {IDEAS} State: New sort by: created desc"),
        ("Open suggestions", f"project: {IDEAS} #Unresolved sort by: votes desc, updated desc"),
        ("Planned suggestions", f"project: {IDEAS} State: Confirmed, {{In Progress}}, Testing sort by: updated desc"),
    ]
    have = {q["name"]: q["id"] for q in yt.get("savedQueries", "id,name", "$top=200")}
    for name, query in queries:
        if name in have:
            yt.post(f"savedQueries/{have[name]}", {"query": query}, "id")
        else:
            yt.post("savedQueries", {"name": name, "query": query}, "id")
    # the Velo Testing board: card colour = Type, swimlanes = Priority
    boards = {b["name"]: b["id"] for b in yt.get("agiles", "id,name", "$top=50")}
    if "Velo Testing" in boards:
        # a board made before a state existed: add its column (existing ones keep their id - they can't be deleted)
        columns = yt.get(f"agiles/{boards['Velo Testing']}", "columnSettings(columns(id,fieldValues(name)))")["columnSettings"]["columns"]
        have = {v["name"]: c["id"] for c in columns for v in c["fieldValues"]}
        if any(c[0] not in have for c in COLUMNS):
            yt.post(f"agiles/{boards['Velo Testing']}", {"columnSettings": {"columns": [
                {**({"id": have[c[0]]} if c[0] in have else {}), "ordinal": i, "fieldValues": [{"name": n} for n in c]}
                for i, c in enumerate(COLUMNS)]}}, "id")
    if "Velo Testing" not in boards:
        columns = COLUMNS
        boards["Velo Testing"] = yt.post("agiles", {
            "name": "Velo Testing", "projects": [{"id": pid}], "sprintsSettings": {"disableSprints": True},
            "columnSettings": {"field": {"id": proto["State"]}, "columns": [
                {"fieldValues": [{"name": n} for n in c], "isResolved": c[0] in ("Fixed", "Verified")} for c in columns]},
        }, "id", query="template=kanban")["id"]
    if "Velo Testing" in boards:
        yt.post(f"agiles/{boards['Velo Testing']}", {
            "colorCoding": {"$type": "FieldBasedColorCoding", "prototype": {"id": proto["Type"]}},
            "swimlaneSettings": {"$type": "AttributeBasedSwimlaneSettings", "enabled": True,
                                 "field": {"$type": "CustomFilterField", "id": proto["Priority"]},
                                 "values": [{"name": n} for n in ["Show-stopper", "Critical", "Major", "Normal", "Minor"]]},
        }, "id")

    # the Velo Ideas board: suggestions by state, card colour = Type
    if "Velo Ideas" not in boards and ideas:
        boards["Velo Ideas"] = yt.post("agiles", {
            "name": "Velo Ideas", "projects": [{"id": ideas}], "sprintsSettings": {"disableSprints": True},
            "columnSettings": {"field": {"id": proto["State"]}, "columns": [
                {"fieldValues": [{"name": n} for n in c], "isResolved": c[0] == "Fixed"} for c in IDEA_COLUMNS]},
        }, "id", query="template=kanban")["id"]
    if "Velo Ideas" in boards:
        yt.post(f"agiles/{boards['Velo Ideas']}", {
            "colorCoding": {"$type": "FieldBasedColorCoding", "prototype": {"id": proto["Type"]}}}, "id")

    print("project", pid, "ideas", ideas, "types", type_bundle, "states", state_bundle)


if __name__ == "__main__":
    main()

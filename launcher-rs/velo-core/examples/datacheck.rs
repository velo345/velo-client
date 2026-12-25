//! Gate tool: runs the data-layer scenarios on a throwaway HOME and prints what happened; gate/DataCheck.java does
//! the same with the Java classes and gate/datalayer.sh compares the two. `datacheck <resources> <port> [scenario...]`

use sha2::{Digest, Sha256};
use std::collections::BTreeMap;
use std::fmt::Write as _;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use velo_core::data::*;
use velo_core::env::Env;
use velo_core::gson::{java_double, java_float};
use velo_core::instance::{self, Icon};
use velo_core::shared::name_style::{self, NameStyle};
use velo_core::shared::{fx_colors, wear_tint};
use velo_core::{files, paths::Layout, services, store, theme, world};

/// How Java prints the same value: null as "null", lists as "[a, b]", maps as "{k=v}".
trait Jfmt {
    fn jfmt(&self) -> String;
}
macro_rules! jdisplay {
    ($($t:ty),*) => {$(impl Jfmt for $t { fn jfmt(&self) -> String { self.to_string() } })*};
}
jdisplay!(String, str, bool, i32, i64, u8, u32, u64, usize);
impl<T: Jfmt + ?Sized> Jfmt for &T {
    fn jfmt(&self) -> String {
        (**self).jfmt()
    }
}
impl<T: Jfmt> Jfmt for Option<T> {
    fn jfmt(&self) -> String {
        self.as_ref().map_or("null".into(), Jfmt::jfmt)
    }
}
impl<T: Jfmt> Jfmt for Vec<T> {
    fn jfmt(&self) -> String {
        format!("[{}]", self.iter().map(Jfmt::jfmt).collect::<Vec<_>>().join(", "))
    }
}
impl<V: Jfmt> Jfmt for BTreeMap<String, V> {
    fn jfmt(&self) -> String {
        format!("{{{}}}", self.iter().map(|(k, v)| format!("{k}={}", v.jfmt())).collect::<Vec<_>>().join(", "))
    }
}
impl<V: Jfmt> Jfmt for indexmap::IndexMap<String, V> {
    fn jfmt(&self) -> String {
        format!("{{{}}}", self.iter().map(|(k, v)| format!("{k}={}", v.jfmt())).collect::<Vec<_>>().join(", "))
    }
}
fn j<T: Jfmt + ?Sized>(v: &T) -> String {
    v.jfmt()
}

fn sorted(m: &indexmap::IndexMap<String, String>) -> BTreeMap<String, String> {
    m.iter().map(|(k, v)| (k.clone(), v.clone())).collect()
}

fn wing_set(s: &wings::Settings) -> String {
    format!("{} {} {} {} {} {} {}", f(s.scale), f(s.offset_y), f(s.offset_z), f(s.spread), f(s.flap_speed), f(s.flap_strength), s.color)
}

fn fx_set(s: &fx_colors::Settings) -> String {
    format!("{} {} {} {}", f(s.size), f(s.speed), f(s.density), s.color)
}

fn rules(rules: &[server_profiles::Rule]) -> Vec<String> {
    rules.iter().map(|r| format!("{}:{}:{}", r.match_kind, r.value, r.label)).collect()
}

fn nbt_str(tag: &world::nbt::Tag) -> String {
    use world::nbt::Tag::*;
    match tag {
        Byte(v) => format!("b{v}"),
        Short(v) => format!("s{v}"),
        Int(v) => format!("i{v}"),
        Long(v) => format!("l{v}"),
        Float(v) => format!("f{}", java_float(*v)),
        Double(v) => format!("d{}", java_double(*v)),
        ByteArray(v) => format!("B{v:?}"),
        String(v) => format!("S'{v}'"),
        List(v) => format!("[{}]", v.iter().map(nbt_str).collect::<Vec<_>>().join(",")),
        Compound(m) => format!("{{{}}}", m.iter().map(|(k, v)| format!("{k}:{}", nbt_str(v))).collect::<Vec<_>>().join(",")),
        IntArray(v) => format!("I{v:?}"),
        LongArray(v) => format!("L{v:?}"),
        End => "null".into(),
    }
}

struct Out(String);

impl Out {
    fn p(&mut self, label: &str, value: impl std::fmt::Display) {
        let _ = writeln!(self.0, "{label}={value}");
    }
}

fn opt(v: &Option<String>) -> String {
    v.clone().unwrap_or_else(|| "null".into())
}

fn sha(bytes: &[u8]) -> String {
    Sha256::digest(bytes).iter().map(|b| format!("{b:02x}")).collect()
}

fn rel(home: &Path, p: &Path) -> String {
    p.strip_prefix(home).map_or_else(|_| p.display().to_string(), |r| r.display().to_string())
}

/// Every file below `dir` on one line each; archives as their entries.
fn tree(out: &mut Out, home: &Path, dir: &Path) {
    let mut all = files::walk(dir, usize::MAX).unwrap_or_default();
    files::sort(&mut all);
    // a single file is listed itself
    for path in all.into_iter().skip(if dir.is_dir() { 1 } else { 0 }) {
        let r = rel(home, &path);
        if path.is_dir() {
            out.p("D", r);
            continue;
        }
        let bytes = std::fs::read(&path).unwrap_or_default();
        let name = files::name(&path);
        let archive = (name.ends_with(".zip") || name.ends_with(".velocape") || name.ends_with(".mrpack")).then(|| zip::ZipArchive::new(std::io::Cursor::new(bytes.clone())).ok()).flatten();
        if let Some(mut zip) = archive {
            let mut entries = BTreeMap::new();
            for i in 0..zip.len() {
                let mut e = zip.by_index(i).unwrap();
                let mut b = Vec::new();
                std::io::Read::read_to_end(&mut e, &mut b).unwrap();
                entries.insert(e.name().to_string(), if e.name().ends_with(".png") { image::load_from_memory(&b).map(|i| { let i = i.to_rgba8(); format!("{}x{}:{}", i.width(), i.height(), sha(i.as_raw())) }).unwrap_or_default() } else if e.name().ends_with(".json") { String::from_utf8_lossy(&b).replace('\n', "\\n") } else { format!("{}:{}", b.len(), sha(&b)) });
            }
            out.p("F", format!("{} zip {}", r, j(&entries)));
        } else if bytes.len() < 100_000 && !bytes.contains(&0) && std::str::from_utf8(&bytes).is_ok() {
            out.p("F", format!("{r} {}", String::from_utf8_lossy(&bytes).replace('\n', "\\n").replace('\r', "\\r")));
        } else {
            out.p("F", format!("{r} bin {}:{}", bytes.len(), sha(&bytes)));
        }
    }
}

fn main() -> anyhow::Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let resources = PathBuf::from(&args[1]);
    let port = args[2].clone();
    let home = PathBuf::from(std::env::var("HOME")?);
    let env: Arc<Env> = Arc::new(Env::new("1.6.1.5".into(), true, resources, "/usr/lib/jvm/java-25-amazon-corretto".into()));
    let wanted: Vec<&String> = args[3..].iter().collect();
    let mut out = Out(String::new());
    let all: &[(&str, fn(&mut Out, &Arc<Env>, &Path, &str))] = &[
        ("paths", paths), ("assets", assets), ("small", small), ("themes", themes), ("namestyle", namestyle), ("catalogs", catalogs),
        ("cosmetics", cosmetics), ("capes", capes), ("skins", skins), ("instances", instances), ("serverprofiles", serverprofiles),
        ("worlds", worlds), ("modpack", modpack), ("schematic", schematic), ("media", media), ("sqlite", sqlite), ("clientimport", clientimport),
        ("purefns", purefns), ("clips", clips), ("online", online),
    ];
    for (name, run) in all {
        if wanted.is_empty() || wanted.iter().any(|w| w == name) {
            out.p("##", name);
            run(&mut out, &env, &home, &port);
        }
    }
    print!("{}", out.0);
    Ok(())
}

fn paths(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    velo_paths::set_account(None);
    o.p("global", rel(home, &velo_paths::account_config(env, "x.json")));
    files::write_in(&env.config().join("legacy.json"), "{}").unwrap();
    velo_paths::set_account(Some("AB-CD-Ef"));
    o.p("a", rel(home, &velo_paths::account_config(env, "legacy.json")));
    o.p("a-exists", velo_paths::account_config(env, "legacy.json").exists());
    velo_paths::set_account(Some("0000-1"));
    o.p("b", rel(home, &velo_paths::account_config(env, "legacy.json")));
    o.p("b-exists", velo_paths::account_config(env, "legacy.json").exists());
    velo_paths::set_account(Some("  "));
    o.p("blank", opt(&velo_paths::account()));
    velo_paths::set_account(None);
    o.p("base-url", services::base_url(env).map_or("null".into(), |u| u));
    tree(o, home, &env.config());
}

fn asset(a: &installed_assets::InstalledAsset) -> String {
    format!("{}|{}|{}|{}|{}|{}|{}|{}", opt(&a.project_id), opt(&a.version_id), opt(&a.filename), opt(&a.title), opt(&a.description), opt(&a.icon_url), opt(&a.version_number), opt(&a.project_type))
}

fn assets(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use installed_assets::*;
    for kind in [Kind::Mod, Kind::ResourcePack, Kind::ShaderPack] {
        for a in load_all(env, "inst-one", kind) {
            o.p(match kind { Kind::Mod => "MOD", Kind::ResourcePack => "RESOURCE_PACK", Kind::ShaderPack => "SHADER_PACK" }, asset(&a));
        }
    }
    o.p("none", load_all(env, "nothing", Kind::Mod).len());
    record(env, "inst-one", Kind::Mod, InstalledAsset { project_id: Some("N".into()), filename: Some("loose.jar".into()), title: Some("Loose".into()), ..Default::default() }).unwrap();
    record(env, "inst-one", Kind::Mod, InstalledAsset { project_id: Some("N2".into()), filename: Some("a.jar".into()), title: Some("Alpha 2".into()), ..Default::default() }).unwrap();
    forget(env, "inst-one", Kind::Mod, "c.jar").unwrap();
    forget(env, "inst-one", Kind::Mod, "nothere.jar").unwrap();
    for (k, a) in as_map(load_all(env, "inst-one", Kind::Mod)) {
        o.p("map", format!("{k} {}", asset(&a)));
    }
    // modpack
    let m = applied_modpack::load(env, "inst-one").unwrap();
    o.p("modpack", format!("{}|{}|{}|{}|{}", opt(&m.project_id), opt(&m.version_id), opt(&m.title), opt(&m.version_number), opt(&m.icon_url)));
    applied_modpack::save(env, "inst-two", &applied_modpack::AppliedModpack { title: Some("T <&>".into()), ..m }).unwrap();
    o.p("modpack-none", applied_modpack::load(env, "inst-two2").is_none());
    // datapacks
    let dp = env.instance_dir("inst-one").join("saves/World A/datapacks");
    for a in datapacks::load_all(&dp) {
        o.p("dp", format!("{}|{}", opt(&a.filename), opt(&a.title)));
    }
    datapacks::record(&dp, datapacks::DatapackAsset { filename: Some("n.zip".into()), title: Some("N".into()), ..Default::default() }).unwrap();
    datapacks::forget(&dp, "x.zip").unwrap();
    o.p("dp-map", datapacks::as_map(datapacks::load_all(&dp)).keys().cloned().collect::<Vec<_>>().join(","));
    tree(o, home, &env.instances());
}

fn small(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    let mut i = interface_prefs::get(env);
    o.p("interface", format!("{} {} {}", i.sounds, i.title_music, i.guides));
    i.guides = false;
    interface_prefs::save(env, &i);
    o.p("interface-default", interface_prefs::InterfacePrefs::default().sounds);
    let mut ps = profiles::load_all(env);
    ps.sort_by(|a, b| a.name.cmp(&b.name));
    for p in &ps {
        o.p("profile", format!("{}|{}|{}|{}", opt(&p.name), j(&p.address_patterns), p.safe_mode, j(&p.module_states)));
    }
    profiles::save(env, &profiles::ProfileData { name: Some("Foo Bar!! 1".into()), address_patterns: Some(vec!["a".into()]), safe_mode: true, module_states: Some([("m".to_string(), false)].into_iter().collect()), ..Default::default() }).unwrap();
    profiles::delete(env, &ps[0]).unwrap();
    for m in manifest::read(env) {
        o.p("module", format!("{}|{}|{}|{}|{}|{}", opt(&m.id), opt(&m.display_name), opt(&m.description), opt(&m.category), opt(&m.safety_tag), m.default_enabled));
    }
    o.p("og", format!("{} {} {}", badges::og_use(env), badges::og_eligible(env), badges::og_thanked(env)));
    badges::og_set_eligible(env, true);
    badges::og_set_thanked(env);
    badges::og_set_use(env, false);
    o.p("og2", format!("{} {} {}", badges::og_use(env), badges::og_eligible(env), badges::og_thanked(env)));
    o.p("plus", badges::plus_show(env));
    badges::plus_set(env, true);
    o.p("plus2", badges::plus_show(env));
    for (s, t) in [(Some("xaeros-minimap"), None), (None, Some("My Zoomify Mod")), (Some("nothing"), Some("nothing")), (Some("FLASHBACK"), None), (None, None)] {
        o.p("builtin", builtins::feature_for(s, t).unwrap_or("null"));
    }
    // background
    let bg = home.join("skin-same.png");
    match home_background::set(env, &bg) {
        Ok(p) => o.p("bg", rel(home, &p)),
        Err(e) => o.p("bg-err", e),
    }
    o.p("bg-file", home_background::file(env).map_or("null".into(), |p| rel(home, &p)));
    o.p("bg-bad", home_background::set(env, &home.join("world.zip")).map_err(|e| e.to_string()).err().unwrap_or_default());
    home_background::clear(env).unwrap();
    o.p("bg-cleared", home_background::file(env).is_none());
    // quick launch, servers, play time (store.rs)
    let layout = Layout::new(env.root.clone());
    store::record_quick_launch(&layout, "inst-one", None).unwrap();
    store::record_quick_launch(&layout, "inst-one", Some("mc.example.com:25566")).unwrap();
    let s = store::add_server(&layout, "My <S>", "mc://play.example.net:25566/", 0, Some("inst-one")).unwrap();
    store::update_server(&layout, &velo_core::server::SavedServer { name: Some("Renamed".into()), ..s.clone() }).unwrap();
    store::record_play_time(&layout, "inst-one", 500);
    store::record_play_time(&layout, "inst-one", 20_000);
    store::record_play_time(&layout, "inst-one", 30_000);
    let pt = store::load_play_time(&layout);
    o.p("play", format!("{} {} {}", pt.total_millis(), pt.total_sessions(), pt.longest_session_millis));
    store::remove_server(&layout, "no-such").unwrap();
    let mut c = std::fs::read_to_string(env.config().join("playtime.json")).unwrap();
    c = c.replace(&pt.first_recorded_epoch_millis.to_string(), "T");
    o.p("playtime.json", c.replace('\n', "\\n"));
    tree(o, home, &env.config());
}

fn themes(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use theme::store as ts;
    let t = ts::load(env);
    o.p("loaded", format!("{} {} {}", t.name, t.corner_radius, java_float(t.blur_intensity)));
    for p in theme::presets() {
        o.p("preset", format!("{} {} {} {}", p.name, p.background, p.accent_start, theme::to_css_rgba(p.on_accent())));
    }
    let created = ts::create_custom(env, "Fresh", &theme::presets()[1]).unwrap();
    o.p("created", created.is_some());
    o.p("dup", ts::create_custom(env, "Fresh", &theme::presets()[1]).unwrap().is_some());
    o.p("builtin-name", ts::create_custom(env, "Nord", &theme::presets()[1]).unwrap().is_some());
    o.p("blank", ts::create_custom(env, "   ", &theme::presets()[1]).unwrap().is_some());
    let mut edit = created.unwrap();
    edit.corner_radius = 3;
    edit.panel_opacity = 0.35;
    ts::save(env, &edit).unwrap();
    o.p("after-save", ts::load(env).name);
    ts::save(env, &theme::presets()[2]).unwrap();
    o.p("after-save2", ts::load(env).name);
    ts::delete_custom(env, "Mine").unwrap();
    for c in ts::load_custom(env) {
        o.p("custom", format!("{} {} {} {}", c.name, c.corner_radius, java_float(c.panel_opacity), c.accent_start));
    }
    o.p("builtin?", format!("{} {}", ts::is_built_in("Sunset"), ts::is_built_in("Fresh")));
    for t in theme::presets().iter().chain(ts::load_custom(env).iter()) {
        o.p("style", format!("{}: {}", t.name, theme::tokens::style(t)));
    }
    o.p("glass", theme::tokens::glass(10, 200, 33, 0.45));
    o.p("glass2", theme::tokens::glass(255, 255, 255, 0.99));
    o.p("glass3", theme::tokens::glass(0, 0, 0, 0.05));
    for argb in [0, -1, 0x80FF0000u32 as i32, 0x01234567, 0x7F000000] {
        o.p("css", format!("{} {}", theme::to_css_rgba(argb), theme::to_css_hex(argb)));
    }
    for rgb in [0, 0xFFFFFF, 0x888888, 0x1234AB, 0xE6E6E6] {
        o.p("lum", java_double(theme::luminance(rgb)));
    }
    let css = "/* c */ .a { -fx-background-radius: 10; -fx-border-radius: 6 3 0 0; color: red; } @media x { .z {-fx-background-radius: 5;} } .b,.c{-fx-background-radius:50px;-fx-border-radius:1.5px 100px}\n.d { -fx-background-radius : 12 ; }";
    for r in [3, 14, 25, 0, 100] {
        o.p("radii", format!("{r}: {}", theme::radii::scaled(css, r as f64 / 10.0).replace('\n', "\\n").replace('\t', "\\t")));
    }
    for r in [4, 14, 30] {
        o.p("real-radii", sha(theme::radii::sheet_for(env, r).unwrap().as_bytes()));
    }
    let mut all = String::new();
    for i in 0..=2000 {
        all.push_str(&theme::tokens::glass(1, 2, 3, i as f64 / 2000.0));
    }
    o.p("glass-sweep", sha(all.as_bytes()));
    tree(o, home, &env.config());
}

fn style_line(s: &NameStyle) -> String {
    format!("{} {} {} {} {}{}{}{}{} {} {} {}{}{}", s.effect.id(), s.speed, s.spread, s.font, s.bold as u8, s.italic as u8, s.underline as u8, s.glow as u8, s.reverse as u8, j(&s.colors), s.icon, s.chat as u8, s.tab as u8, s.name_tag as u8)
}

fn namestyle(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    for (n, s) in name_style::presets() {
        o.p("preset", format!("{n}: {} => {}", s.encode(), style_line(&s)));
    }
    for text in [
        "1|wave|10|bg|ff2d3c,ff7a7e|1|ctn", "1|solid|99|bu3Dxx|abcdef|40|", "1|rainbow|0|b|000000|-3|c", "2|wave|1||ffffff|0|c", "1|nope|1||ffffff|0|c",
        "1|wave|x||ffffff|0|c", "1|wave|1||fffff|0|c", "1|wave|1||ffffff,|0|c", "1|wave|1||ffffff,000000,111111,222222,333333,444444,555555|0|c",
        "1|wave|1||ffffff|0", "1|wave|1|1239Z|ffffff|99|n", "1|wave|1||ffffff||c", "1|wave|1||,|0|c", "1|wave|5|||0|", "1|wave|1|b|ABCDEF|0|ctnx",
    ] {
        o.p("decode", format!("{text} => {}", NameStyle::decode(text).map_or("null".into(), |s| format!("{} / {}", style_line(&s), s.encode()))));
    }
    o.p("equal", NameStyle::decode("1|wave|10|bg|ff2d3c|1|ctn") == NameStyle::decode("1|wave|10|gb|ff2d3c|1|ntc").map(|s| s));
    for e in name_style::Effect::ALL {
        o.p("effect", format!("{} {} {} {} {} {}", e.id(), e.label(), e.blurb(), e.animated(), e.uses_colors(), e.uses_spread()));
    }
    velo_paths::set_account(Some("1111-2222"));
    o.p("default", format!("{} {}", style_line(&name_style_setting::style(env)), name_style_setting::enabled(env)));
    let s = NameStyle::decode("1|aurora|7|gi|ff0000,00ff00|3|cn").unwrap();
    name_style_setting::save(env, &s, true);
    o.p("saved", format!("{} {}", style_line(&name_style_setting::style(env)), name_style_setting::enabled(env)));
    std::fs::write(velo_paths::account_config(env, "name-style.json"), "{broken").unwrap();
    o.p("broken", format!("{} {}", style_line(&name_style_setting::style(env)), name_style_setting::enabled(env)));
    velo_paths::set_account(None);
    tree(o, home, &env.config());
}

fn f(v: f32) -> String {
    java_float(v)
}

fn catalogs(o: &mut Out, env: &Arc<Env>, _: &Path, _: &str) {
    o.p("server-loaded", wings::server_loaded(env));
    for w in wings::all(env).iter() {
        o.p("wing", format!("{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}", w.id, w.name, w.description, w.style, f(w.scale), f(w.offset_y), w.price, w.collection, w.accent, w.glow, w.bundled, w.in_store, j(&w.available_until), j(&sorted(&w.files))));
    }
    for c in wings::collections(env) {
        o.p("collection", format!("{}|{}|{}|{}", c.id, c.name, c.tag, c.description));
    }
    o.p("featured", wings::featured(env).map_or("null".into(), |c| c.id));
    o.p("collection-c0", wings::collection(env, "c0").map_or("null".into(), |c| format!("{}|{}|{}", c.name, c.tag, c.description)));
    o.p("in-c1", wings::in_collection(env, "c1").len());
    o.p("sale", wings::for_sale(env).iter().map(|w| w.id.clone()).collect::<Vec<_>>().join(","));
    for i in store_items::all(env) {
        o.p("cape", format!("{}|{}|{}|{}|{}|{}|{}|{}", i.id, i.name, i.description, i.price_coins, i.in_store, i.gif_resource_path.is_some(), j(&i.gif_resource_path), j(&i.gif_sha)));
    }
    o.p("cards", format!("{} {}", j(&store_items::card_sha(env, "cape_black_pattern")), j(&store_items::card_sha(env, "cape_new"))));
    for a in auras::all(env) {
        o.p("aura", format!("{}|{}|{}|{}|{}|{}", a.id, a.name, a.description, a.price, a.in_store, a.accent));
    }
    for a in kill_fx::all(env) {
        o.p("killfx", format!("{}|{}|{}|{}|{}|{}", a.id, a.name, a.description, a.price, a.in_store, a.accent));
    }
    o.p("killfx-names", format!("{} {} {} {}", kill_fx::name(env, None), kill_fx::name(env, Some("free_burst")), kill_fx::name(env, Some("shatter")), kill_fx::name(env, Some("zzz"))));
    o.p("killfx-owns", format!("{} {}", kill_fx::owns("free_void"), kill_fx::owns("shatter")));
    for e in emotes::all(env) {
        o.p("emote", format!("{}|{}|{}|{}|{}|{}|{}", e.id, e.name, e.description, e.price, e.in_store, e.accent, j(&e.anim_sha)));
    }
    for w in wear::all(env) {
        o.p("wear", format!("{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}", w.id, w.name, w.description, w.slot, w.bone, j(&w.mirror_bone), w.price, w.in_store, w.accent, j(&sorted(&w.files)), w.tintable()));
    }
    for p in pets::store_pets(env) {
        o.p("pet", format!("{}|{}|{}|{}|{}|{}|{}|{}", p.pet.id, p.pet.name, p.item_id, p.price, p.in_store, p.description, j(&p.sheet_sha), j(&p.preview_sha)));
    }
    o.p("pets-all", pets::all().iter().map(|p| p.id).collect::<Vec<_>>().join(","));
    o.p("pet-name", format!("{} {}", pets::name(Some("owl")), pets::name(None)));
    o.p("art", format!("{} {}", j(&wings::open(env, "textures/foo_preview.png").map(|b| b.len())), j(&wings::open(env, "foo.vmesh").map(|b| b.len()))));
    o.p("art-bundled", wings::open(env, "textures/angelic_preview.png").map(|b| sha(&b)).unwrap_or_default());
    let sha_of = |n: &str| sha(n.as_bytes());
    o.p("file-cached", wings::file(env, Some(&sha_of("preview"))).is_some());
    o.p("file-bad", format!("{} {}", wings::file(env, Some("xyz")).is_none(), wings::file(env, None).is_none()));
    o.p("open-file", sha(&wings::open_file(env, Some(&sha_of("card")))));
    // emotes
    let anim = emotes::parse("wave", &serde_json::from_slice(&std::fs::read(env.root.join("cache/cosmetics/files").join(sha_of("anim"))).unwrap()).unwrap()).unwrap();
    o.p("anim", format!("{} {} {} {} {} {}", java_double(anim.fps), anim.looping, anim.frame_count, anim.frames.len(), java_double(anim.duration()), anim.events.len()));
    for e in &anim.events {
        o.p("event", format!("{} {} {} {} {} {} {} {}", java_double(e.t), e.particle, e.at, e.count, java_double(e.spread), java_double(e.up), j(&e.color), j(&e.text)));
    }
    let mut pose = [0f32; 36];
    for frame in [0.0, 0.5, 1.25, 1.99, 2.0, 7.5, -3.0] {
        anim.pose(frame, &mut pose);
        o.p("pose", format!("{} {}", java_double(frame), pose.iter().step_by(5).map(|v| f(*v)).collect::<Vec<_>>().join(",")));
    }
    o.p("ready", emotes::ready(&emotes::all(env)[0]).is_none());
    // colours
    for id in auras::ids() {
        let d = fx_colors::aura_accent(id, &fx_colors::Settings::default());
        let c = fx_colors::aura_accent(id, &fx_colors::Settings::new(1.0, 1.0, 1.0, fx_colors::custom(0x123456)));
        let r = fx_colors::aura_accent(id, &fx_colors::Settings::new(1.0, 1.0, 1.0, fx_colors::RAINBOW));
        let p = fx_colors::aura_accent(id, &fx_colors::Settings::new(1.0, 1.0, 1.0, 3));
        o.p("aura-accent", format!("{} {} {} {} {}", id, j(&d), j(&c), j(&r), j(&p)));
    }
    for id in kill_fx::ids() {
        o.p("kill-accent", format!("{} {}", id, j(&fx_colors::kill_fx_accent(id, &fx_colors::Settings::default()))));
    }
    for s in [fx_colors::Settings::new(9.0, -1.0, f32::NAN, 99), fx_colors::Settings::new(1.2, 0.3, 1.9, -4), fx_colors::Settings::new(0.5, 2.5, 0.25, fx_colors::custom(0xABCDEF))] {
        o.p("settings", format!("{} {} {} {}", f(s.size), f(s.speed), f(s.density), s.color));
    }
    // wear tint
    for code in [0, 1, 90, 360, 361, -5, wear_tint::of_rgb(0xFF8800), 0x2000000, 0x1000000] {
        o.p("tint", format!("{} {} {} {}", code, wear_tint::valid(code), wear_tint::rgb(code), j(&wear_tint::encode(code))));
    }
    for t in [None, Some("ff8800"), Some("12"), Some("400"), Some("zzzzzz"), Some(""), Some("1234567")] {
        o.p("tint-decode", format!("{} {}", j(&t), wear_tint::decode(t)));
    }
    let mut px: Vec<u32> = (0..64).map(|i| 0xFF000000 | ((i * 4) << 16) | ((255 - i * 3) << 8) | (i * 2)).collect();
    let mask: Vec<i32> = (0..64).map(|i| if i % 5 == 0 { 0 } else { (i * 4) as i32 }).collect();
    wear_tint::colorize(&mut px, &mask, 0x2F6FE0);
    o.p("colorize", sha(&px.iter().flat_map(|p| p.to_be_bytes()).collect::<Vec<_>>()));
}

fn cosmetics(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    velo_paths::set_account(None);
    let before = wings::equipped(env);
    o.p("wings-before", opt(&before));
    wings::equip(env, Some("foo")).unwrap();
    wings::set_settings(env, "foo", Some(wings::Settings { scale: 1.3, offset_y: -0.5, offset_z: 0.1, spread: 7.5, flap_speed: 0.7, flap_strength: 1.1, color: 42 })).unwrap();
    wings::set_settings(env, "bar", Some(wings::Settings::default().with_color(7))).unwrap();
    wings::set_settings(env, "baz", Some(wings::Settings::default())).unwrap();
    let s = wings::settings(env, "foo");
    o.p("wings", format!("{} {} {} {} {} {} {}", opt(&wings::equipped(env)), f(s.scale), f(s.offset_y), f(s.offset_z), f(s.spread), f(s.flap_speed), s.color));
    wings::set_settings(env, "bar", None).unwrap();
    o.p("wings-default", wing_set(&wings::settings(env, "zzz")));
    // auras
    auras::equip(env, Some("orbit")).unwrap();
    auras::set_settings(env, "orbit", Some(fx_colors::Settings::new(1.5, 0.5, 2.0, fx_colors::custom(0xFF00FF)))).unwrap();
    auras::set_settings(env, "ember", Some(fx_colors::Settings::new(1.0, 1.0, 1.0, 4))).unwrap();
    auras::set_settings(env, "frost", Some(fx_colors::Settings::default())).unwrap();
    let a = auras::settings(env, "orbit");
    o.p("aura", format!("{} {} {} {} {} {}", opt(&auras::equipped(env)), f(a.size), f(a.speed), f(a.density), a.color, fx_set(&auras::settings(env, "ember"))));
    auras::equip(env, None).unwrap();
    o.p("aura-off", opt(&auras::equipped(env)));
    // kill fx
    kill_fx::equip(env, Some("free_burst")).unwrap();
    kill_fx::set_color(env, "free_burst", 0x123456).unwrap();
    kill_fx::set_color(env, "shatter", 7).unwrap();
    kill_fx::set_color(env, "shatter", 0).unwrap();
    kill_fx::set_volume(env, 3.0).unwrap();
    kill_fx::set_free_color(env, 0xFF00AA11u32 as i32).unwrap();
    o.p("killfx", format!("{} {} {} {} {}", opt(&kill_fx::equipped(env)), kill_fx::color(env, "free_burst"), kill_fx::color(env, "shatter"), f(kill_fx::volume(env)), kill_fx::free_color(env)));
    kill_fx::set_volume(env, 0.7).unwrap();
    o.p("killfx-vol", f(kill_fx::volume(env)));
    // emotes
    for (i, id) in [(0, "wave"), (3, "dance"), (3, "wave"), (7, "wave")] {
        emotes::set_slot(env, i, Some(id)).unwrap();
    }
    emotes::set_slot(env, 5, None).unwrap();
    let at = |id: &str| emotes::slot_of(env, id).map_or(-1, |i| i as i64);
    o.p("wheel", format!("{} {} {}", at("wave"), at("dance"), at("nope")));
    o.p("slot", format!("{} {}", j(&emotes::slot(env, 0)), emotes::owns("wave")));
    emotes::place_on_wheel(env, "wave").unwrap();
    // pets
    pets::equip(env, Some("owl"));
    o.p("pet", opt(&pets::equipped(env)));
    // wear
    wear::equip(env, "head", Some("cap")).unwrap();
    wear::set_color(env, "cap", wear_tint::of_rgb(0x112233)).unwrap();
    wear::set_color(env, "glasses", 77).unwrap();
    wear::set_color(env, "x", 9999).unwrap();
    for id in ["b1", "a2", "zz", "cap", "k9", "Aa", "BB", "xylophone", "m", "n1", "o", "p2", "q", "r", "s", "t3", "u", "v", "w", "yy", "z1", "ab", "cd", "ef", "gh"] {
        wear::set_offset(env, id, 3).unwrap();
        wear::set_placement(env, id, -2, 5).unwrap();
        wear::set_color(env, id, 5).unwrap();
    }
    wear::set_offset(env, "b1", 0).unwrap();
    wear::set_placement(env, "a2", 99, -99).unwrap();
    wear::set_preview("head", Some("cap"));
    o.p("wear-shown", wear::shown(env).iter().map(|w| format!("{}:{}:{}:{}", w.id, w.color, w.offset, w.depth)).collect::<Vec<_>>().join(","));
    wear::clear_preview();
    o.p("wear-shown2", wear::shown(env).len());
    o.p("wear-eq", format!("{} {} {} {}", j(&wear::equipped(env, "head")), wear::color(env, "cap"), wear::offset(env, "a2"), wear::depth(env, "a2")));
    wear::equip(env, "head", None).unwrap();
    o.p("wear-flags", format!("{} {} {}", wear::adjustable("back"), wear::depth_adjustable("back"), wear::depth_adjustable("mask")));
    tree(o, home, &env.config());
    // per account
    velo_paths::set_account(Some("deadbeef-0000"));
    wings::equip(env, Some("other")).unwrap();
    wear::set_color(env, "cap", 5).unwrap();
    o.p("acct-wings", opt(&wings::equipped(env)));
    velo_paths::set_account(None);
    tree(o, home, &env.config().join("accounts"));
}

fn cape_line(c: &cape_library::CapeEntry) -> String {
    format!("{}|{}|{}|{}|{} {} {} {} {}", c.id, c.name, files::name(&c.bundle_file), c.animated, f(c.physics_preset.stiffness), f(c.physics_preset.gravity_multiplier), f(c.physics_preset.damping), f(c.physics_preset.wind_responsiveness), c.physics_preset.segments)
}

fn capes(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use cape_library::*;
    let preset = CapePhysicsPresetData { stiffness: 0.25, ..Default::default() };
    let a = import_png(env, "My <Cloak> 1!", &home.join("cape128.png"), preset).unwrap();
    o.p("import-bad", import_png(env, "bad", &home.join("cape-bad.png"), preset).map_err(|e| e.to_string()).err().unwrap_or_default());
    o.p("import-nofile", import_png(env, "bad", &home.join("nope.png"), preset).map_err(|e| e.to_string()).err().unwrap_or_default());
    let t = import_texture(env, "Square", &image::open(home.join("cape-square.png")).unwrap().to_rgba8(), CapePhysicsPresetData::default()).unwrap();
    let t2 = import_texture(env, "Flat", &image::open(home.join("cape128.png")).unwrap().to_rgba8(), CapePhysicsPresetData::default()).unwrap();
    o.p("texture-bad", import_texture(env, "x", &image::open(home.join("cape-bad.png")).unwrap().to_rgba8(), CapePhysicsPresetData::default()).map_err(|e| e.to_string()).err().unwrap_or_default());
    let gif = std::fs::read(home.join("anim.gif")).unwrap_or_else(|_| b"GIF89a".to_vec());
    let g = import_animated_gif(env, "Mine Gif", &gif, CapePhysicsPresetData::default(), None).unwrap();
    let s = import_animated_gif(env, "Store Cloak", &gif, CapePhysicsPresetData::default(), Some("cape_new")).unwrap();
    let s2 = import_animated_gif(env, "Store Cloak 2", &gif, CapePhysicsPresetData::default(), Some("cape_new")).unwrap();
    let mut all = list_all_bundles(env);
    all.sort_by(|x, y| x.name.cmp(&y.name));
    for c in &all {
        o.p("bundle", format!("{} src={}", cape_line(c).replacen(&c.id, "ID", 1), j(&source_item_id(c))));
    }
    equip(env, &s2.id).unwrap();
    let mut listed: Vec<String> = list_all(env).iter().map(|c| c.name.clone()).collect();
    listed.sort();
    o.p("listed", listed.join(","));
    o.p("equipped", equipped_cape_id(env).map_or("null".into(), |i| (i == s2.id).to_string()));
    o.p("sha", format!("{} {}", j(&gif_sha(&g).unwrap()), j(&gif_sha(&a).unwrap())));
    o.p("texture", sha(&texture_bytes(&a).unwrap()));
    let pixels = |b: Vec<u8>| sha(image::load_from_memory(&b).unwrap().to_rgba8().as_raw());
    o.p("texture-elytra", pixels(texture_bytes(&t).unwrap()));
    o.p("texture-missing", texture_bytes(&g).map_err(|e| e.to_string().replace(&home.display().to_string(), "HOME")).err().unwrap_or_default());
    o.p("gif-bytes", sha(&gif_bytes(&g).unwrap()));
    replace_gif(&s, b"GIF89a-replaced").unwrap();
    o.p("replaced", format!("{} {}", (gif_sha(&s).unwrap() == Some(sha(b"GIF89a-replaced"))), sha(&gif_bytes(&s).unwrap()) == sha(b"GIF89a-replaced")));
    o.p("export-anim", export_bundle(&g, &home.join("out.velocape")).map_err(|e| e.to_string()).err().unwrap_or_default());
    export_bundle(&a, &home.join("out.velocape")).unwrap();
    delete(env, &s2).unwrap();
    o.p("equipped-after-delete", opt(&equipped_cape_id(env)));
    let _ = t2;
    // the Store flow with a fake service
    struct Shop;
    impl services::Services for Shop {
        fn owned(&self) -> Vec<String> {
            vec!["cape_new".into(), "cape_black_pattern".into()]
        }
        fn owns(&self, id: &str) -> bool {
            self.owned().iter().any(|o| o == id)
        }
        fn wallet_loaded(&self) -> bool {
            true
        }
    }
    services::set(Arc::new(Shop));
    let mut listed: Vec<String> = list_all(env).iter().map(|c| c.name.clone()).collect();
    listed.sort();
    o.p("listed-shop", listed.join(","));
    o.p("buy-owned", opt(&store_items::buy(env, &store_items::by_id(env, "cape_new").unwrap())));
    store_items::restore_missing(env);
    let mut after: Vec<String> = list_all(env).iter().map(|c| format!("{}:{}", c.name, j(&source_item_id(c)))).collect();
    after.sort();
    o.p("restored", j(&after));
    let ns = all.iter().find(|c| c.name == "Store Cloak").unwrap();
    o.p("art-after-restore", gif_bytes(ns).ok().map_or("null".into(), |b| String::from_utf8_lossy(&b).into_owned()));
    services::set(Arc::new(NoShop));
    tree(o, home, &velo_paths::capes(env));
    tree(o, home, &env.config().join("cosmetics-cape.json"));
}

struct NoShop;
impl services::Services for NoShop {}

fn skins(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use skin_library::*;
    for s in all(env) {
        o.p("skin", format!("{}|{}|{}|{}", opt(&s.id), opt(&s.name), s.slim, s.added));
    }
    o.p("equipped", opt(&equipped_id(env)));
    let same = std::fs::read(home.join("skin-same.png")).unwrap();
    o.p("same", find_same(env, &same).map_or("null".into(), |s| opt(&s.id)));
    let new = std::fs::read(home.join("skin-new.png")).unwrap();
    o.p("same-new", find_same(env, &new).is_some());
    let added = add_png(env, "  New Skin ", &new, true).unwrap();
    o.p("added", format!("{} {} {}", opt(&added.name), added.slim, opt(&added.id).len()));
    o.p("add-blank", opt(&add_png(env, "  ", &same, false).unwrap().name));
    o.p("add-bad", add_png(env, "x", &std::fs::read(home.join("skin-bad.png")).unwrap(), false).map_err(|e| e.to_string()).err().unwrap_or_default());
    o.p("add-junk", add_png(env, "x", b"nope", false).map_err(|e| e.to_string()).err().unwrap_or_default());
    rename(env, &added, " Renamed ").unwrap();
    mark_equipped(env, &added).unwrap();
    o.p("same-new2", find_same(env, &new).map_or("null".into(), |s| opt(&s.name)));
    delete(env, &all(env)[1]).unwrap();
    for s in all(env) {
        o.p("skin2", format!("{}|{}", opt(&s.name), s.slim));
    }
    o.p("equipped2", opt(&equipped_id(env)));
    delete(env, &added).unwrap();
    o.p("equipped3", opt(&equipped_id(env)));
    tree(o, home, &dir(env));
    o.p("b64", format!("{} {} {}", j(&files::base64_decode("aGk=")), j(&files::base64_decode("aGk")), j(&files::base64_decode("a$"))));
}

fn instances(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use instance::{archive, store as is};
    for i in is::load_all(env) {
        o.p("loaded", format!("{} {} {} {} {} {} {} {}", j(&i.id), j(&i.name), j(&i.mc_version), j(&i.icon.as_ref().map(|i| format!("{}/{}", opt(&i.kind), opt(&i.value)))), i.created_at_epoch_millis, j(&i.ram_min_mb), j(&i.ram_max_mb), j(&i.extra_jvm_args)));
    }
    let a = is::create_new(env, "Taken", "1.21.11", Icon::builtin("sword")).unwrap();
    let b = is::create_new(env, "  ", "26.2", Icon::custom()).unwrap();
    let c = is::create_new(env, "Taken", "26.2", Icon::builtin("diamond")).unwrap();
    o.p("marker", std::fs::read_to_string(instance::paths::game_dir(env, a.id.as_deref().unwrap()).join("velo/active-profile.json")).unwrap());
    o.p("marker-b", std::fs::read_to_string(instance::paths::game_dir(env, b.id.as_deref().unwrap()).join("velo/active-profile.json")).unwrap());
    files::write_in(&env.root.join("saved-profiles").join("taken.json"), "{}").unwrap();
    let d = is::create_new(env, "Taken", "26.2", Icon::builtin("diamond")).unwrap();
    o.p("marker-d", std::fs::read_to_string(instance::paths::game_dir(env, d.id.as_deref().unwrap()).join("velo/active-profile.json")).unwrap());
    is::skip_guide(env, c.id.as_deref().unwrap());
    o.p("guide", format!("{} {}", instance::paths::game_dir(env, a.id.as_deref().unwrap()).join("velo/guide-pending").exists(), instance::paths::game_dir(env, c.id.as_deref().unwrap()).join("velo/guide-pending").exists()));
    let guide = std::fs::read_to_string(instance::paths::game_dir(env, a.id.as_deref().unwrap()).join("velo/guide-pending")).unwrap();
    o.p("guide-text-shape", guide.len() >= 20 && guide.ends_with('Z'));
    let src = is::load_all(env).into_iter().find(|i| i.id.as_deref() == Some("inst-one")).unwrap();
    let dup = is::duplicate(env, &src, "Copy of One").unwrap();
    o.p("dup", format!("{} {} {} {}", j(&dup.name), j(&dup.mc_version), j(&dup.ram_max_mb), j(&dup.icon.as_ref().map(|i| &i.value))));
    let dup_dir = instance::paths::dir(env, dup.id.as_deref().unwrap());
    let mut listing = files::walk(&dup_dir, usize::MAX).unwrap();
    files::sort(&mut listing);
    for p in listing.iter().skip(1) {
        o.p("dup-file", p.strip_prefix(&dup_dir).unwrap().display());
    }
    let zip = home.join("export.zip");
    let mut inst = src.clone();
    inst.ram_min_mb = Some(512);
    inst.extra_jvm_args = Some("-Dx=<1>".into());
    archive::export(env, &inst, &zip).unwrap();
    let imported = archive::import_from(env, &zip, "Imported", "1.8.9").unwrap();
    o.p("imported", format!("{} {} {} {}", j(&imported.mc_version), j(&imported.ram_min_mb), j(&imported.ram_max_mb), j(&imported.extra_jvm_args)));
    let generic = archive::import_from(env, &home.join("generic.zip"), "Generic", "1.8.9").unwrap();
    o.p("generic", format!("{} {}", j(&generic.mc_version), j(&generic.ram_min_mb)));
    for i in [&imported, &generic] {
        let dir = instance::paths::dir(env, i.id.as_deref().unwrap());
        let mut all = files::walk(&dir, usize::MAX).unwrap();
        files::sort(&mut all);
        for p in all.iter().skip(1).filter(|p| p.is_file()) {
            o.p("imported-file", p.strip_prefix(&dir).unwrap().display());
        }
    }
    for i in [&a, &b, &c, &d, &dup, &imported, &generic] {
        is::delete(env, i).unwrap();
    }
    o.p("deleted", is::load_all(env).len());
    tree(o, home, &env.instances());
    tree(o, home, &home.join("export.zip"));
}

fn serverprofiles(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use server_profiles::*;
    let all = all(env);
    for p in &all {
        o.p("profile", format!("{}|{}|{}|{}|{}|{}", p.id, p.name, j(&p.addresses), j(&rules(&p.recommend)), j(&rules(&p.forbid)), j(&p.note)));
    }
    for a in ["play.hypixel.net:25565", "HYPIXEL.NET", "xhypixel.net", "play.test:25566", "play.test", "  mc.hypixel.net ", ""] {
        o.p("addr", format!("{} {}", j(&a), j(&for_address(env, Some(a)).map(|p| p.id))));
    }
    o.p("addr-none", for_address(env, None).is_none());
    let check = check(env, "inst-one", &all[0]);
    let mut hits: Vec<String> = check.forbidden.iter().map(|h| format!("{} {} {}", files::name(&h.file), h.mod_name, h.rule)).collect();
    hits.sort();
    o.p("forbidden", format!("{}", j(&hits)));
    o.p("missing", format!("{} clean={}", j(&rules(&check.missing)), check.clean()));
    let layout = Layout::new(env.root.clone());
    store::save_servers(&layout, &[velo_core::server::SavedServer { id: Some("s".into()), name: Some("S".into()), host: "mc.hypixel.net".into(), port: 25565, ..Default::default() }]).unwrap();
    let asset = installed_assets::InstalledAsset { title: Some("Alpha".into()), project_id: Some("p9".into()), ..Default::default() };
    o.p("badges", format!("{}", j(&badges_for(env, &env.instance_dir("inst-one").join("mods/a.jar"), Some(&asset)))));
    o.p("hidden", hidden(env, "hy"));
    hide(env, "hy");
    hide(env, "other");
    o.p("hidden2", hidden(env, "hy"));
    hide(env, "hy");
    tree(o, home, &env.config().join("server-warnings-hidden.json"));
    o.p("matches", parse("{\"profiles\":[{\"id\":\"x\"}]}").map_err(|e| e.to_string()).err().unwrap_or_default().len() > 0);
}

fn worlds(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    for w in world::scanner::list(&env.instance_dir("inst-one").join("saves")) {
        o.p("world", format!("{}|{}|{}|{}|{}|{}", w.folder_name, w.level_name, w.gamemode.display_name(), w.hardcore, j(&w.icon_file.map(|p| files::name(&p))), w.last_played_epoch_millis));
    }
    o.p("none", world::scanner::list(&home.join("nothing")).len());
    for id in [0, 1, 2, 3, 4, -1] {
        o.p("mode", world::Gamemode::from_id(id).display_name());
    }
    o.p("datapacks", rel(home, &world::scanner::datapacks_dir(&home.join("w"))));
    let nbt = world::nbt::read_gzip_compound(std::fs::File::open(env.instance_dir("inst-one").join("saves/World A/level.dat")).unwrap()).unwrap();
    o.p("nbt", nbt_str(&world::nbt::Tag::Compound(nbt)));
    o.p("nbt-bad", world::nbt::read_gzip_compound(std::fs::File::open(env.instance_dir("inst-one").join("saves/Broken/level.dat")).unwrap()).is_err());
    let saves = home.join("saves-out");
    for src in ["import-src/My World", "world.zip", "flat.zip", "world.zip", "import-src", "evil.zip", "generic.zip", "import-src/My World/level.dat"] {
        let r = world::importer::import_world(&home.join(src), &saves);
        o.p("import", format!("{src} -> {}", match r {
            Ok(n) => n,
            Err(e) => format!("ERR {e}").replace(&home.display().to_string(), "HOME"),
        }));
    }
    o.p("escape", home.join("escape.txt").exists() || saves.parent().unwrap().join("escape.txt").exists());
    tree(o, home, &saves);
    world::importer::delete_tree(&saves.join("My World")).unwrap();
    world::importer::delete_tree(&home.join("nothing")).unwrap();
    o.p("deleted", saves.join("My World").exists());
}

fn modpack(o: &mut Out, env: &Arc<Env>, home: &Path, port: &str) {
    let idx = velo_core::modpack::read_index(&home.join("pack.mrpack")).unwrap();
    o.p("index", format!("{} {} {} {} {} {}", j(&idx.name), j(&idx.game), j(&idx.version_id), j(&idx.summary), idx.files.len(), j(&idx.minecraft_version())));
    for f in &idx.files {
        o.p("file", format!("{} {} {} {}", f.path, f.client_supported(), f.downloads.as_ref().map_or(0, Vec::len), f.file_size));
    }
    o.p("no-index", velo_core::modpack::read_index(&home.join("world.zip")).map_err(|e| e.to_string()).err().unwrap_or_default());
    let mut version = velo_core::modrinth::ProjectVersion::default();
    version.files.push(velo_core::modrinth::VersionFile {
        url: format!("http://127.0.0.1:{port}/files/pack.mrpack"),
        filename: "pack.mrpack".into(),
        hashes: Some(velo_core::modrinth::FileHashes { sha1: Some(velo_core::download::sha1_of(&home.join("pack.mrpack")).unwrap()), sha512: None }),
        primary: true,
        size: std::fs::metadata(home.join("pack.mrpack")).unwrap().len() as i64,
    });
    let inst = instance::store::create_new(env, "Pack Target", "1.21.11", Icon::builtin("diamond")).unwrap();
    let id = inst.id.clone().unwrap();
    let progress = std::sync::Mutex::new(Vec::new());
    let r = velo_core::modpack::apply(env, &id, &version, &|f| progress.lock().unwrap().push(java_double(f))).unwrap();
    o.p("applied", format!("{} {} {}", j(&r.pack_name), j(&r.minecraft_version), r.files_installed));
    o.p("progress", progress.lock().unwrap().join(","));
    let dir = instance::paths::dir(env, &id);
    for rel_path in ["mods/real.jar", "config/nested/real.txt", "config/over.txt", "options.txt", "mods/serveronly.jar", "mods/nodownload.jar"] {
        o.p("pack-file", format!("{} {}", rel_path, j(&std::fs::read_to_string(dir.join(rel_path)).ok())));
    }
    o.p("escape", home.join(".velo-client-dev/escape.jar").exists() || dir.parent().unwrap().join("escape.jar").exists() || dir.join("../evil.txt").exists());
    let empty = velo_core::modrinth::ProjectVersion::default();
    o.p("no-file", velo_core::modpack::apply(env, &id, &empty, &|_| {}).map_err(|e| e.to_string()).err().unwrap_or_default());
    instance::store::delete(env, &inst).unwrap();
}

fn schematic(o: &mut Out, _: &Arc<Env>, home: &Path, _: &str) {
    use velo_core::schematic::*;
    for n in ["Kelpinator_V6.litematic", "a-b.c_d  e.nbt", "  Weird!! Name #1.schem", "noext", ".hidden", "UPPER.CASE.file.x", "ünï.litematic", ""] {
        o.p("normalize", format!("{} => {}", j(&n), j(&normalize(n))));
    }
    let body = r##"{"posts":[{"title":"A <b>","slug":"a-b","thumbnail":"t/1.png","authorUsername":"me","downloadCount":5,"viewCount":9,"displayType":"x","tags":[{"name":"n","slug":"s","colorHex":"#fff"}]},{"title":"B","thumbnail":" "},{"slug":"c","thumbnail":null}]}"##;
    for h in parse_search(body).unwrap() {
        o.p("hit", format!("{} {} {} {} {} {} {} {}", j(&h.title), j(&h.slug), j(&h.thumbnail_url()), j(&h.author_username), h.download_count, h.view_count, j(&h.display_type), j(&h.tags.map(|t| t.len()))));
    }
    o.p("no-posts", parse_search("{}").unwrap().len());
    o.p("post-url", post_url("abc"));
    let dir = home.join("schem");
    std::fs::create_dir_all(&dir).unwrap();
    let mut m = load(&dir);
    o.p("fresh", m.fresh);
    for k in ["Kelp.litematic", "b.nbt", "zeta.schem", "alpha.schem", "m1", "m2", "m3", "m4", "m5", "m6", "m7", "m8", "m9", "m10", "m11", "m12", "m13"] {
        m.entries.insert(k.to_string(), SchematicMatch { title: Some(format!("T <{k}>")), thumbnail_url: None, post_url: Some("https://x/post/1".into()), found: k.len() % 2 == 0 });
    }
    m.entries.insert("none".into(), SchematicMatch::default());
    save(&dir, &m);
    let again = load(&dir);
    o.p("loaded", format!("{} {}", again.fresh, again.entries.len()));
    let mut m2 = again;
    m2.entries.insert("late.schem".into(), SchematicMatch::default());
    save(&dir, &m2);
    std::fs::write(dir.join(".velo-schematic-matches.json"), "{broken").unwrap();
    o.p("broken", load(&dir).fresh);
    save(&dir, &m);
    tree(o, home, &dir);
}

fn media(o: &mut Out, _: &Arc<Env>, home: &Path, _: &str) {
    use velo_core::media::*;
    let jpegs: Vec<Vec<u8>> = (0..5u8).map(|i| vec![0xFF, 0xD8, i, i, i, 0xFF, 0xD9][..(5 + i as usize % 3)].to_vec()).collect();
    let file = home.join("clip.avi");
    mjpeg_avi::write(&file, &jpegs, 29.97, 640, 360).unwrap();
    o.p("avi", sha(&std::fs::read(&file).unwrap()));
    let clip = mjpeg_avi::read(&file).unwrap();
    o.p("clip", format!("{} {} {} {} {}", clip.len(), java_double(clip.fps), clip.width, clip.height, java_double(clip.seconds())));
    for i in 0..clip.len() {
        o.p("frame", format!("{}", sha(&clip.frame(i).unwrap())));
    }
    mjpeg_avi::write(&file, &[], 15.0, 2, 3).unwrap();
    o.p("avi-empty", sha(&std::fs::read(&file).unwrap()));
    o.p("clip-empty", mjpeg_avi::read(&file).map(|c| format!("{} {}", c.len(), java_double(c.seconds()))).unwrap_or_default());
    std::fs::write(&file, b"RIFF\0\0\0\0AVI garbage garbage").unwrap();
    o.p("clip-garbage", mjpeg_avi::read(&file).map(|c| c.len().to_string()).unwrap_or_else(|e| e.to_string()));
    // clip tools (no ffmpeg run)
    for v in [0.0, 1.5, 0.0005, 62.12345, 119.9995] {
        o.p("fmt", clip_tools::fmt(v));
    }
    for u in ["https://velo-client.com/c/AbCdEfGh12", "see velo-client.com/c/AbCdEfGh123", "velo-client.com/c/short", "velo-client.com/c/AbCdEfGh12 more", ""] {
        o.p("share-id", format!("{} {}", j(&u), j(&clip_tools::share_id(u))));
    }
    let meta: serde_json::Value = serde_json::from_str(r#"{"shareUrl":"https://velo-client.com/c/x","shareExpires":99999999999999}"#).unwrap();
    o.p("shared-url", format!("{}", j(&clip_sharing::shared_url(Some(&meta)))));
    let old: serde_json::Value = serde_json::from_str(r#"{"shareUrl":"u","shareExpires":5}"#).unwrap();
    let forever: serde_json::Value = serde_json::from_str(r#"{"shareUrl":"u"}"#).unwrap();
    o.p("shared-url2", format!("{} {} {}", j(&clip_sharing::shared_url(Some(&old))), j(&clip_sharing::shared_url(Some(&forever))), j(&clip_sharing::shared_url(None))));
    // GIF frames
    for name in ["anim.gif", "big.gif"] {
        let Ok(bytes) = std::fs::read(home.join(name)) else {
            continue;
        };
        for (label, d) in [("full", gif_frames::decode(&bytes)), ("128", gif_frames::decode_scaled(&bytes, 128)), ("37", gif_frames::decode_scaled(&bytes, 37)), ("cape", gif_frames::decode_cape(&bytes, 4)), ("cape1", gif_frames::decode_cape(&bytes, 1))] {
            let d = d.unwrap();
            o.p("gif", format!("{name} {label} {}x{} {}", d.width, d.height, d.frames.len()));
            for fr in &d.frames {
                o.p("gif-frame", format!("{} {}x{} {}", fr.delay_millis, fr.image.width(), fr.image.height(), sha(fr.image.as_raw())));
            }
            if let Some(fr) = d.frames.first() {
                o.p("cape-region", gif_frames::is_cape_region(&fr.image));
            }
        }
    }
}

fn sqlite(o: &mut Out, _: &Arc<Env>, home: &Path, _: &str) {
    use sqlite_reader::{columns, SqliteReader, Value};
    for sql in ["CREATE TABLE t (a INT, b TEXT, PRIMARY KEY (a))", "CREATE TABLE \"q\" ([x] INT, `y` TEXT, \"z w\" X, UNIQUE (x, y), CONSTRAINT c CHECK (x > (1)))", "", "no parens", "CREATE TABLE t ()", "CREATE TABLE t (a, , b)"] {
        o.p("columns", format!("{} => {}", j(&sql), j(&columns(sql))));
    }
    let root = home.join(".local/share/noriskclientv3");
    let db = SqliteReader::open(&root.join("meta/app.db")).unwrap();
    let show = |v: Option<&Value>| match v {
        None | Some(Value::Null) => "null".to_string(),
        Some(Value::Int(i)) => format!("i{i}"),
        Some(Value::Real(r)) => format!("r{}", java_double(*r)),
        Some(Value::Text(t)) => format!("s{t}"),
        Some(Value::Blob(b)) => format!("b{b:?}"),
    };
    for table in ["profiles", "profile_disabled_norisk_mods", "nope"] {
        for row in db.table(table).unwrap() {
            o.p(table, row.iter().map(|(k, v)| format!("{k}={}", show(Some(v)))).collect::<Vec<_>>().join(";"));
        }
    }
    let mods = db.table("profile_mods").unwrap();
    o.p("profile_mods", format!("{} {}", mods.len(), mods.iter().map(|r| show(r.get("file_name"))).take(3).collect::<Vec<_>>().join(",")));
    o.p("profile_mods-last", mods.iter().map(|r| show(r.get("file_name"))).last().unwrap_or_default());
    o.p("not-sqlite", SqliteReader::open(&home.join("world.zip")).is_err());
    let env = Env::new("1".into(), true, home.join("res"), "/".into());
    for p in norisk::profiles(&root) {
        o.p("profile", format!("{} {} {} {} {} {}", p.id, j(&p.name), rel(&root, &p.dir), j(&p.mc_version), j(&p.loader), j(&p.pack)));
        let mut missing = Vec::new();
        let jars = norisk::profile_jars(&env, &root, &p, Some(&mut missing));
        o.p("jars", format!("{} missing={}", j(&jars.iter().map(|j| rel(&root, j)).collect::<Vec<_>>()), j(&missing)));
        o.p("count", norisk::count(&env, &norisk::source_mods_dir(&p)));
        o.p("via-marker", format!("{}", j(&norisk::jars(&env, &norisk::source_mods_dir(&p)).iter().map(|j| rel(&root, j)).collect::<Vec<_>>())));
    }
    o.p("root-of", format!("{}", j(&norisk::root_of(&root.join("profiles/p1/mods")).map(|r| rel(home, &r)))));
    o.p("root-of-none", format!("{}", j(&norisk::root_of(&home.join("nothing")).map(|r| r.display().to_string()))));
    o.p("last-played", format!("{} {}", j(&norisk::last_played_version(&root.join("profiles/p1"))), j(&norisk::last_played_version(&root.join("profiles/p2")))));
    // a plain mods folder inside the NoRisk tree: pack mods + added mods
    std::fs::create_dir_all(root.join("profiles/p1/mods/nrc-26.2-fabric")).unwrap();
    std::fs::write(root.join("profiles/p1/mods/nrc-26.2-fabric/inner.jar"), "x").unwrap();
    o.p("plain", format!("{}", j(&norisk::jars(&env, &root.join("profiles/p1/mods")).iter().map(|j| rel(&root, j)).collect::<Vec<_>>())));
}

fn src_line(home: &Path, s: &client_import::Source, env: &Env) -> String {
    let r = |p: &Option<PathBuf>| p.as_ref().map_or("null".into(), |p| rel(home, p));
    format!("{} | {} | game={} mods={} {} {} rp={} sp={} | opt={} srv={} mods#{} rp#{} sp#{} w#{} cfg={} saves={} cfgdir={}", s.client, s.name, r(&s.game_dir), r(&s.mods_dir), j(&s.mc_version), j(&s.loader), r(&s.resource_packs_dir), r(&s.shader_packs_dir),
        s.has_options(), s.has_servers(), s.mod_count(env), s.resource_pack_count(), s.shader_pack_count(), s.world_count(), s.has_config(), r(&s.saves_dir()), r(&s.config_dir()))
}

fn clientimport(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use client_import::*;
    // the NoRisk fixture lives under XDG data; the Java side finds it the same way
    let mut sources = detect(env);
    sources.sort_by(|a, b| (&a.client, &a.name).cmp(&(&b.client, &b.name)));
    for s in &sources {
        o.p("source", src_line(home, s, env));
    }
    o.p("clients", CLIENTS.join(","));
    for s in sources.iter().filter(|s| s.client == "Minecraft Launcher" || s.client == "Prism / MultiMC").take(3) {
        for m in list_mods(env, s) {
            o.p("mod", format!("{} {}", m.name, rel(home, &m.jar)));
        }
    }
    for (jar, id) in [("/m/dependencies/fabric-x-v1-1.0+abcdef0123456789.jar", None), ("/m/a.jar", Some("fabric-api-base")), ("/m/a.jar", Some("mixinextras")), ("/m/a.jar", Some("sodium")), ("/m/dependencies/x-ABCDEF0123456789.jar", None), ("/m/dependencies/x-0123456789abcdef.jar", None)] {
        o.p("library", format!("{} {} {}", jar, j(&id), bundled_library(Path::new(jar), id)));
    }
    for id in [Some("OneConfig"), Some("polyplus-x"), Some("sodium"), None, Some("oneclient")] {
        o.p("own", format!("{} {}", j(&id), other_clients_own_mod(id)));
    }
    // the import itself - without Modrinth (an unreachable proxy), so only the local rules decide
    let target = instance::store::create_new(env, "Import Target", "1.21.11", Icon::builtin("diamond")).unwrap();
    let id = target.id.clone().unwrap();
    std::fs::write(instance::paths::game_dir(env, &id).join("options.txt"), "fov:0.1\nkeep:me\n").unwrap();
    for pick in sources.iter().filter(|s| matches!(s.name.as_str(), ".minecraft" | "My Prism" | "CF Pack" | "NoRisk Profile One")) {
        let progress = std::sync::Mutex::new(Vec::new());
        let fractions = std::sync::Mutex::new(0usize);
        let result = import_into(
            env,
            pick,
            &Options { settings: true, servers: true, mods: true, configs: true, resource_packs: true, shader_packs: true, worlds: true },
            &id,
            "1.21.11",
            &|s| progress.lock().unwrap().push(s),
            &|_| *fractions.lock().unwrap() += 1,
        );
        o.p("import", format!("{} => {}", pick.name, result));
        let _ = progress;
    }
    let dir = instance::paths::dir(env, &id);
    let mut listing = files::walk(&dir, usize::MAX).unwrap();
    files::sort(&mut listing);
    for p in listing.iter().skip(1).filter(|p| p.is_file()) {
        let r = p.strip_prefix(&dir).unwrap().display().to_string();
        if r.starts_with("velo/") {
            continue;
        }
        o.p("imported", format!("{r} {}", if r.ends_with(".txt") || r.ends_with(".before-import") { std::fs::read_to_string(p).unwrap().replace('\n', "\\n") } else { String::new() }));
    }
    instance::store::delete(env, &target).unwrap();
}

fn purefns(o: &mut Out, _: &Arc<Env>, _: &Path, _: &str) {
    for (v, d) in [(0.0f64, 3), (1.0, 3), (0.12345, 3), (0.0005, 3), (0.0015, 3), (255.0 / 255.0, 3), (2.5, 0), (0.125, 2), (1e-7, 3), (62.12345, 3), (123456.789, 1), (-0.5, 0), (0.995, 2)] {
        o.p("fixed", format!("{} {d} {}", java_double(v), files::java_fixed(v, d)));
    }
    for v in [0.0f64, -0.0, 1.0, 0.1, 100.0, 1234567.0, 12345678.0, 1.0e7, 0.001, 0.0001, 3.14159e-5, 1.0 / 3.0, 1.7976931348623157e308] {
        o.p("double", java_double(v));
    }
    for v in [0.0f32, 1.0, 0.6, 16777216.0, 1.0e10, 3.4028235e38, 0.1, 100.5] {
        o.p("float", java_float(v));
    }
    for s in ["  hi  ", "\u{a0}x\u{a0}", "\tx\n", "\u{2003}y\u{2003}"] {
        o.p("strip", format!("{} {}", j(&files::strip(s)), j(&files::trim(s))));
    }
    for s in ["My Cloak!", "A--B__C  d", "ÄÖ", "", "---", "x y"] {
        o.p("sanitize", format!("{} {}", j(&s), j(&files::sanitize(s))));
    }
}


fn run_dir(home: &Path) -> PathBuf {
    home.join("fake-tools")
}

fn clips(o: &mut Out, env: &Arc<Env>, home: &Path, _: &str) {
    use velo_core::media::clip_tools::*;
    let log = home.join("ffmpeg.log");
    let tools = run_dir(home);
    let found = find_ffmpeg(&tools);
    o.p("find", j(&found.as_ref().map(|p| rel(home, p))));
    o.p("find-none", find_ffmpeg(&home.join("nothing")).map_or("null", |_| "found"));
    o.p("tools-dir", rel(home, &tools_dir(env)));
    let ff = tools.join("ffmpeg");
    let old = tools.join("ffmpeg-old");
    let none = tools.join("ffmpeg-none");
    for (n, p) in [("full", &ff), ("old", &old), ("none", &none)] {
        o.p("encoders", format!("{n} {} {} {}", has_encoder(p, "libx264"), has_encoder(p, "libsvtav1"), has_encoder(p, "libopus")));
    }
    for src in ["x.mp4", "missing.mp4", "audio.mp3"] {
        o.p("probe", match probe(&ff, src) {
            Ok(i) => format!("{} {} {} {} {}", java_double(i.seconds), i.width, i.height, java_double(i.fps), i.audio),
            Err(e) => format!("ERR {e}"),
        });
    }
    for (n, p) in [("full", &ff), ("old", &old), ("none", &none)] {
        let dir = home.join("clip-out");
        std::fs::create_dir_all(&dir).unwrap();
        trim(p, Path::new("in.mp4"), &dir.join(format!("trim-{n}.mp4")), 1.5, 4.0).unwrap();
        trim(p, Path::new("in.mp4"), &dir.join(format!("trim2-{n}.mp4")), 3.0, 3.0).unwrap();
        thumbnail(p, Path::new("in.mp4"), -5.0, &dir.join(format!("thumb-{n}.jpg"))).unwrap();
        compress_for_sharing(p, Path::new("in.mp4"), &dir.join(format!("share-{n}.mp4")), 0.0, 4).unwrap();
        compress_for_sharing(p, Path::new("in.mp4"), &dir.join(format!("share-last-{n}.mp4")), 120.0, 2).unwrap();
    }
    std::fs::write(tools.join("plain/fail"), "1").unwrap();
    o.p("fail", match trim(&tools.join("plain/ffmpeg"), Path::new("in.mp4"), &home.join("clip-out/fail.mp4"), 0.0, 1.0) {
        Ok(()) => "ok".into(),
        Err(e) => e.to_string(),
    });
    // the request-making parts are in the "online" scenario
    let text = std::fs::read_to_string(&log).unwrap_or_default().replace(&home.display().to_string(), "HOME");
    o.p("ffmpeg-log", text.replace('\n', "\\n"));
}

fn online(o: &mut Out, env: &Arc<Env>, home: &Path, port: &str) {
    struct Signed;
    impl services::Services for Signed {
        fn session_token(&self) -> Option<String> {
            Some("tok".into())
        }
    }
    let base = format!("http://127.0.0.1:{port}");
    std::fs::write(env.config().join("network.json"), format!("{{\"serverUrl\": \"{base}/\"}}")).unwrap();
    o.p("base", services::base_url(env).map_or("null".into(), |u| u.replace(&base, "BASE")));
    // cosmetics: refresh the catalog and fetch its files
    std::fs::remove_file(env.root.join("cache/cosmetics/launcher-catalog.json")).ok();
    let before = wings::all(env).len();
    o.p("refresh-anon", wings::refresh(env));
    o.p("refresh-again", wings::refresh(env));
    o.p("wings", format!("{before} {}", wings::all(env).len()));
    let mut cached: Vec<String> = files::list(&env.root.join("cache/cosmetics/files")).iter().map(|p| files::name(p)).collect();
    cached.sort();
    o.p("cached", j(&cached));
    o.p("file-mismatch", j(&wings::file(env, Some(&sha(b"gifnew"))).map(|p| files::name(&p))));
    // the server's rules, stale -> refreshed in the background
    server_profiles::invalidate();
    let first: Vec<String> = server_profiles::all(env).iter().map(|p| p.id.clone()).collect();
    std::thread::sleep(std::time::Duration::from_millis(1500));
    let second: Vec<String> = server_profiles::all(env).iter().map(|p| p.id.clone()).collect();
    o.p("profiles", format!("{} -> {}", j(&first), j(&second)));
    o.p("cache-file", std::fs::read_to_string(env.root.join("cache/server-profiles.json")).unwrap().len());
    services::set(Arc::new(Signed));
    // profile codes
    let inst = instance::store::load_all(env).into_iter().find(|i| i.id.as_deref() == Some("inst-one")).unwrap();
    let shared = profile_share::share(env, &inst, true).unwrap();
    o.p("share", format!("{} {}", shared.code, shared.skipped));
    let shared = profile_share::share(env, &inst, false).unwrap();
    o.p("share2", format!("{} {}", shared.code, shared.skipped));
    for code in ["velo-abc234", "VELO ABC-234", "ABC234", "abc23", "VELO-ZZZZZZ", "  Velo-ABC234  "] {
        o.p("fetch", format!("{code:?} {}", match profile_share::fetch(env, code) {
            Ok(v) => v.to_string(),
            Err(e) => format!("ERR {e}"),
        }));
    }
    let v = profile_share::fetch(env, "ABC234").unwrap();
    let progress = std::sync::Mutex::new(Vec::new());
    let made = profile_share::install(env, &v, "From Code", &|s, f| progress.lock().unwrap().push(format!("{s}@{}", java_double(f)))).unwrap();
    o.p("install", j(&*progress.lock().unwrap()));
    let dir = instance::paths::dir(env, made.id.as_deref().unwrap());
    o.p("installed", format!("{} {}", j(&made.mc_version), j(&std::fs::read_to_string(dir.join("options.txt")).ok().map(|t| t.replace('\n', "\\n")))));
    o.p("guide", dir.join("velo/guide-pending").exists());
    instance::store::delete(env, &made).unwrap();
    // clip uploads
    let mp4 = home.join("up.mp4");
    std::fs::write(&mp4, b"not really a video").unwrap();
    let thumb = home.join("up.jpg");
    std::fs::write(&thumb, b"jpg").unwrap();
    let meta = vec![("seconds".to_string(), "12.5".to_string()), ("width".to_string(), "1920".to_string()), ("trigger".to_string(), "a b&c".to_string())];
    let r = velo_core::media::clip_tools::upload(&base, "tok", &mp4, &thumb, &meta).unwrap();
    o.p("upload", format!("{} {} {}", r.id, r.url, r.expires_at));
    o.p("upload-denied", velo_core::media::clip_tools::upload(&base, "badtoken", &mp4, &thumb, &meta).map_err(|e| e.to_string()).err().unwrap_or_default());
    o.p("upload-nothumb", velo_core::media::clip_tools::upload(&base, "tok", &mp4, &home.join("nothing.jpg"), &[]).map(|r| r.id).unwrap_or_default());
    o.p("report", velo_core::media::clip_tools::report(&base, Some("tok"), "AbCdEfGh12", "spam", "line\n\"two\"").is_ok());
    o.p("report-anon", velo_core::media::clip_tools::report(&base, None, "x", "c", "").is_ok());
    o.p("report-denied", velo_core::media::clip_tools::report(&base, Some("badtoken"), "x", "c", "r").map_err(|e| e.to_string()).err().unwrap_or_default());
    services::set(Arc::new(NoShop));
}

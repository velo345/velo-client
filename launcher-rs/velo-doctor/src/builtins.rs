//! `data/VeloBuiltins`: popular mods whose feature Velo already has built in, by Modrinth slug or title fragment.

const BY_SLUG: &[(&str, &[&str])] = &[
    ("World Map & Minimap", &["xaeros-world-map", "xaeros-minimap", "journeymap", "voxelmap-updated", "voxelmap", "antique-atlas"]),
    ("Auto Reconnect", &["autoreconnect", "auto-reconnect", "autoreconnect-reforged", "auto-reconnect-mod"]),
    ("Shulker Preview", &["shulkerboxtooltip", "shulker-box-tooltip", "shulker-tooltip"]),
    ("Better F3", &["betterf3"]),
    ("Zoom", &["zoomify", "ok-zoomer", "logical-zoom", "wi-zoom"]),
    ("Free Look", &["freelook", "perspective-mod", "perspective", "f5-fix"]),
    ("Keystrokes & CPS", &["keystrokes", "cps-display", "mouse-buttons"]),
    ("Full Bright", &["fullbright", "gamma-utils", "brightness-slider"]),
    ("Potion Effect Timers", &["statuseffecttimer", "status-effect-timer", "effect-timer"]),
    ("Armor Durability", &["durability-viewer", "armor-hud", "durabilityviewer"]),
    ("Toggle Sprint", &["toggle-sprint-display", "togglesprint"]),
    ("Custom Crosshair", &["custom-crosshair-mod", "dynamic-crosshair"]),
    ("Waypoints", &["waypoints"]),
    ("Hitbox Visualizer", &["hitboxes"]),
    ("Chunk Boundary Overlay", &["chunk-borders"]),
    ("Velo Rewind (replays)", &["replaymod", "flashback"]),
    ("Chat Heads", &["chat-heads"]),
    ("Dynamic FPS (Performance Boost)", &["dynamic-fps"]),
    ("Ping Display", &["better-ping-display"]),
    ("Old Animations", &["animatium"]),
];

/// In the order Java's map was filled: the first fragment found in the title wins.
const BY_TITLE: &[(&str, &[&str])] = &[
    ("World Map & Minimap", &["xaero's world map", "xaero's minimap", "journeymap", "voxelmap"]),
    ("Auto Reconnect", &["autoreconnect", "auto reconnect"]),
    ("Shulker Preview", &["shulkerboxtooltip", "shulker box tooltip", "shulker tooltip"]),
    ("Better F3", &["betterf3", "better f3"]),
    ("Zoom", &["zoomify", "ok zoomer"]),
    ("Free Look", &["freelook", "free look"]),
    ("Velo Rewind (replays)", &["replay mod", "flashback"]),
    ("Chat Heads", &["chat heads"]),
    ("Dynamic FPS (Performance Boost)", &["dynamic fps"]),
    ("Ping Display", &["better ping display", "ping display"]),
    ("Old Animations", &["animatium", "old animations", "1.7 animations"]),
    ("Item Physics", &["item physic", "itemphysic"]),
    ("Motion Blur", &["motion blur", "motionblur"]),
    ("Low Fire", &["low fire", "lower fire", "lowfire"]),
    ("Hit Color", &["hit color", "hitcolor"]),
    ("Damage Numbers & Health Indicator", &["damage indicator", "damage number", "health indicator", "healthindicator"]),
    ("Totem Pop Counter", &["totem counter", "totem pop"]),
    ("TNT Timer", &["tnt timer", "tnttimer"]),
    ("Chunk Animator", &["chunk animator"]),
    ("Keystrokes & CPS", &["keystrokes", "cps display"]),
    ("FPS Counter", &["fps display", "fps counter", "fps hud"]),
    ("Coordinates", &["coordinates display", "coords hud", "coordinates hud"]),
    ("Time, Weather & Fog", &["no fog", "nofog", "time changer"]),
    ("Light Level Overlay", &["light overlay", "lightoverlay", "light level overlay"]),
    ("Auto GG", &["autogg", "auto gg"]),
    ("Better Tab List", &["better tab", "better tablist"]),
    ("Armor Durability", &["durability viewer", "armor hud", "armorhud"]),
    ("Potion Effect Timers", &["status effect timer", "effect timer", "potion timer"]),
    ("Toggle Sprint", &["toggle sprint", "togglesprint"]),
    ("Shulker Preview", &["shulker preview"]),
];

/// The Velo feature that already does what this mod does.
pub fn feature_for(slug: Option<&str>, title: Option<&str>) -> Option<&'static str> {
    if let Some(slug) = slug {
        let slug = slug.to_lowercase();
        if let Some((feature, _)) = BY_SLUG.iter().find(|(_, all)| all.contains(&slug.as_str())) {
            return Some(feature);
        }
    }
    let title = title?.to_lowercase();
    // a fragment listed twice keeps its first place and the last feature, as in a LinkedHashMap
    BY_TITLE.iter().find(|(_, all)| all.iter().any(|f| title.contains(f))).map(|(feature, _)| *feature)
}

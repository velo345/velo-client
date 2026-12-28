//! `data/AuraCatalog`: the auras (named and priced by the server's catalog), which one is worn and how
//! (`cosmetics-aura.json`, shared with the game). Names and descriptions generated from the Java file.

use crate::data::{velo_paths, wings};
use crate::env::Env;
use crate::files::{read_object, Listeners};
use crate::gson::{self, Tree};
use crate::shared::fx_colors::{self, Settings};
use anyhow::Result;
use serde_json::{json, Value};
use std::path::PathBuf;

pub const ITEM_PREFIX: &str = "aura_";

/// (id, name, description) in Store order.
const FALLBACK: &[(&str, &str, &str)] = &[
    ("orbit", "Celestial Orbit", "Three tilted rings of stars circle you, each trailing a comet tail."),
    ("ember", "Ember Spiral", "Embers spiral up from your feet in a double helix and drift away as you move."),
    ("frost", "Frost Halo", "A crown of glittering ice above your head and soft snow falling all around you."),
    ("void", "Void Rift", "A pulsing rune circle at your feet pulls dark wisps in from all around."),
    ("storm", "Storm Sparks", "Lightning arcs crackle around your body and throw off bright sparks."),
    ("matrix", "Code Rain", "Glowing green code rains down a cylinder of light around you - digits and glyphs flicker as they fall."),
    ("inferno", "Inferno", "A roaring column of fire licks up around you, white-hot at your feet, throwing sparks into the air."),
    ("bloom", "Bloom", "Vines spiral up around you, leaf out and burst into glowing flowers while fireflies blink and petals drift down."),
    ("heartbeat", "Heartbeat", "A ring of hearts pulses to a heartbeat around you as more hearts float up and fade."),
    ("aurora", "Aurora", "Northern-lights curtains wave around you in green, cyan and violet, with stars rising through them."),
    ("hologram", "Hologram", "A hexagon plate glows under you while scan rings sweep up your body, data glyphs orbit and bits of light rise."),
    ("festive", "Festive", "A garland of Christmas lights spirals up around you, baubles circle, a star shines above and snow drifts down."),
    ("seraph", "Seraph", "A golden halo floats above your head, soft light falls around you and glowing feathers drift down, rocking as they fall."),
    ("sakura", "Sakura Storm", "Pixel cherry blossom petals drift down round you, tumbling as they fall."),
    ("galaxy", "Galaxy", "A spiral galaxy turns at your feet - star arms, glowing nebula clouds, rising star dust and shooting stars overhead."),
    ("crystal", "Amethyst", "Crystals float around you, slowly turning and flashing in the light, shedding sparkles over a ring of small crystals."),
    ("soul", "Soulfire", "Soul flames circle you like will-o'-wisps, trailing ghostly smoke above a ring of flickering blue flames."),
    ("butterfly", "Butterflies", "Glowing butterflies flutter around you on looping paths, wings beating, dropping glitter as they fly."),
    ("bass", "Bass Drop", "An equalizer ring bounces around your feet to a beat - every kick sends a shockwave across the ground."),
    ("firework", "Fireworks", "Rockets launch around you and burst overhead into peonies, rings and golden willows that crackle as they fall."),
    ("dragon", "Yin & Yang", "Two spirit dragons, one of light and one of shadow, chase each other around you above a turning yin-yang, breathing sparks."),
    ("ribbon", "Silk Ribbons", "Ribbons of light twist and ripple around you like a dancer's silk, shedding shimmering dust."),
    ("raincloud", "Rain Cloud", "A little rain cloud follows you around - rain splashes at your feet and now and then a lightning bolt strikes beside you."),
    ("koi", "Koi Pond", "A glowing pond spreads at your feet - koi circle through it, lily pads drift and ripples spread across the water."),
    ("blades", "Spirit Blades", "Spectral swords hover tip-down in a ring around you, and one by one dive into the ground in a burst of sparks."),
    ("lantern", "Sky Lanterns", "Paper sky lanterns rise glowing around you from a ring of flickering tea lights."),
    ("chrono", "Timekeeper", "A clock dial turns at your feet with its hands sweeping round, gyroscope rings spin around you and gears turn above your shoulders."),
    ("pyjama", "Pyjama", "Bedtime: a crescent moon rocks over your head, a ring of stars twinkles round it, sleepy Zzz float up and little clouds drift at your feet - in any colour you like."),
    ("lucky", "Lucky", "LuckySMP's lucky blocks in the colours of every tier circle you, hopping one by one, throwing out gold coins and turning into the next tier."),
    ("payday", "Payday", "Banknotes flutter down around you, turning over as they fall, while a few more wind round you - chunky pixel bills, nothing else."),
    ("cosmos", "Pixel Cosmos", "A tilted band of star dust circles your waist, comets streak round you with tails of little cubes and a small cube moon goes round with them."),
    ("runes", "Arcane Runes", "Four runes circle you at chest height, motes of light stream in from all around and a rune circle lights up at your feet, sign after sign."),
    ("toxic", "Toxic Slime", "Little slime cubes hop around you and squash flat where they land in a splash of drops, leaving puddles behind."),
    ("stacker", "Stacker", "Pieces of four blocks wind round you, turning in quarter steps - one after another they come apart into their blocks and snap back together."),
    ("satellite", "Satellite", "A little satellite - a body and two solar panels, a light blinking on top - circles you on a tilted orbit and leaves a neat dotted trail."),
    ("dominoes", "Dominoes", "A ring of dominoes stands round your feet and topples one after another - the wave runs all the way round while a second one stands them up again behind it."),
    ("isles", "Sky Isles", "Tiny floating islands bob round your feet - grass on earth on a tip of stone, with trees, flowers and a boulder - and crumbs of earth fall from them."),
    ("bees", "Busy Bees", "Striped little bees buzz round you and dip down to a ring of pixel flowers at your feet, honey dripping behind them."),
    ("coaster", "Mine Coaster", "Three minecarts race round your legs on floating rails, slow over the top and fast through the valley."),
    ("library", "Enchanter", "Bookshelves ring your feet while enchanting letters drift to the open book turning over your head."),
    ("hearts", "Full Health", "Your own ten hearts circle you: they show your real health and flash when you take a hit."),
    ("bubbles", "Deep Breath", "Breath bar bubbles drift up round you. Under water they line up and pop one by one as your air runs out."),
    ("reef", "Coral Reef", "Corals and swaying kelp grow round your feet while shoals of pixel fish swim circles round you."),
    ("blaze", "Little Blazes", "Three little blazes float round you, their rods turning, smoke rising off them."),
    ("snowflakes", "Snowflakes", "Big pixel snowflakes turn slowly round you while snow falls."),
    ("gems", "Gemstones", "Diamonds, emeralds and amethysts float round you, turning and glinting."),
    ("wyrm", "Block Dragon", "A little block dragon winds round you with beating wings and breathes purple sparks."),
    ("armory", "Armory", "Six iron swords hover round you, flip over one by one, then level out into a star and whirl."),
    ("monarchs", "Monarchs", "Pixel butterflies in orange, gold and blue flutter round you both ways."),
    ("imperial", "Chinese Dragon", "A long red and gold Chinese dragon coils round you from your feet to your shoulders, chasing a glowing pearl."),
    ("jukebox", "Jukebox", "A jukebox and three records circle you, jumping to the beat as pixel notes float out of them."),
    ("levelup", "Level Up", "Experience orbs wind up round you and stream in until rings of them shoot up."),
    ("wildfire", "Wildfire", "Pixel flames lick up round your legs, frame by frame, and tear off into little fires."),
    ("riptide", "Riptide", "Pixel waves roll round your waist, curl over, break into foam and throw drops."),
    ("overgrowth", "Overgrowth", "Vines climb up round you, unfold their leaves, bud and burst into flower."),
    ("voltage", "Voltage", "Pixel lightning cracks round you, bolt after bolt, and leaves sparks hanging in the air."),
    ("spiritfire", "Spirit Fire", "Little ghost flames with faces drift round you, trailing blue fire."),
    ("crescent", "Crescent", "A pixel sword slash sweeps round you, first one way, then the other."),
    ("cyclone", "Cyclone", "Pixel gusts of wind whip round you, curl up and blow out."),
    ("shade", "Shade", "Shadow tendrils sway up round your legs while eyes open and blink in the dark."),
    ("frostbite", "Frostbite", "Ice crystals grow in the air round you, glint and shatter."),
    ("starburst", "Starburst", "Little pixel fireworks go off all round you in every colour."),
    ("blackhole", "Black Hole", "Black holes drift round you with turning disks, swallowing loose pixels."),
    ("planets", "Planets", "Five little planets turn on their orbits round you, ringed Saturn among them."),
    ("nebula", "Spiral Galaxy", "Tiny spiral galaxies turn round you while comets shoot past."),
    ("nightwing", "Bat Swarm", "A swarm of bats flutters round you in both directions."),
    ("jellyfish", "Jellyfish", "Glossy jellyfish pulse their way up round you between bubbles."),
    ("ufo", "UFOs", "Flying saucers hover round you and beam up little cows."),
    ("glitch", "Glitch", "Skulls from a broken screen tear, flicker and jump around you."),
    ("ghosts", "Ghosts", "Little pixel ghosts float round you, say boo and fall apart into pixels."),
    ("arcade", "Arcade", "Pixel critters march round you while two little ships circle and shoot them down."),
    ("tempest", "Thunderstorm", "Thunderclouds gather round your head, pouring rain and flashing."),
];

pub fn ids() -> impl Iterator<Item = &'static str> {
    FALLBACK.iter().map(|f| f.0)
}

#[derive(Clone, Debug, PartialEq)]
pub struct AuraType {
    pub id: String,
    pub name: String,
    pub description: String,
    pub price: i32,
    pub in_store: bool,
    pub accent: String,
}

impl AuraType {
    pub fn item_id(&self) -> String {
        format!("{ITEM_PREFIX}{}", self.id)
    }
}

pub fn all(env: &Env) -> Vec<AuraType> {
    let server = wings::server_items(env, "aura");
    FALLBACK
        .iter()
        .map(|(id, name, description)| {
            let item = format!("{ITEM_PREFIX}{id}");
            let accent = format!("#{:06x}", fx_colors::aura_accent(id, &Settings::default()).unwrap_or(0));
            match server.iter().find(|o| o.text("id").as_deref() == Some(item.as_str())) {
                None => AuraType {
                    id: id.to_string(),
                    name: name.to_string(),
                    description: description.to_string(),
                    price: 2000,
                    in_store: false,
                    accent,
                },
                Some(o) => AuraType {
                    id: id.to_string(),
                    name: o.str_or("name", name),
                    description: o.str_or("description", description),
                    price: o.int("price").unwrap_or(2000),
                    in_store: o.flag("inStore"),
                    accent: o.str_or("accent", &accent),
                },
            }
        })
        .collect()
}

pub fn for_sale(env: &Env) -> Vec<AuraType> {
    all(env).into_iter().filter(|a| a.in_store).collect()
}

pub fn by_id(env: &Env, id: &str) -> Option<AuraType> {
    all(env).into_iter().find(|a| a.id == id)
}

pub fn owns(id: &str) -> bool {
    crate::data::store_items::owns(&format!("{ITEM_PREFIX}{id}"))
}

// ---- Equipped and settings (cosmetics-aura.json, shared with the game) ----

fn file(env: &Env) -> PathBuf {
    velo_paths::account_config(env, "cosmetics-aura.json")
}

fn write(env: &Env, o: &Value) -> Result<()> {
    wings::write_config(env, &file(env), o).map_err(|e| e.context("Couldn't save the aura settings"))
}

pub fn equipped(env: &Env) -> Option<String> {
    // dev-only: the launcher tour shows an aura without touching your real config
    if std::env::var_os("VELO_LAUNCHER_TOUR").is_some() {
        if let Ok(id) = std::env::var("VELO_TOUR_AURA") {
            return Some(id);
        }
    }
    read_object(&file(env)).text("auraId")
}

/// Runs after any per-item settings change (the Locker keeps the worn loadout in step with it).
pub static SETTINGS_LISTENERS: Listeners = Listeners::new();

/// Equips an aura (None takes it off) - the game picks it up the next time it starts.
pub fn equip(env: &Env, id: Option<&str>) -> Result<()> {
    crate::locker_files::request_show(env, id.map(|_| "aura"));
    let mut o = read_object(&file(env));
    o["auraId"] = id.into();
    write(env, &o)?;
    SETTINGS_LISTENERS.run();
    Ok(())
}

pub fn settings(env: &Env, id: &str) -> Settings {
    let o = read_object(&file(env));
    let Some(s) = o.get("perAura").and_then(|p| p.get(id)).filter(|s| s.is_object()) else {
        return Settings::default();
    };
    let f = |key: &str| s.double(key).map_or(1.0, |v| v as f32);
    Settings::new(f("size"), f("speed"), f("density"), s.int("color").unwrap_or(0))
}

pub fn set_settings(env: &Env, id: &str, settings: Option<Settings>) -> Result<()> {
    let mut o = read_object(&file(env));
    let mut per = o.get("perAura").filter(|p| p.is_object()).cloned().unwrap_or_else(|| json!({}));
    match settings.filter(|s| *s != Settings::default()) {
        None => {
            if let Some(map) = per.as_object_mut() {
                map.shift_remove(id);
            }
        }
        Some(s) => {
            per[id] = json!({"size": gson::float(s.size), "speed": gson::float(s.speed), "density": gson::float(s.density), "color": s.color});
        }
    }
    o["perAura"] = per;
    write(env, &o)?;
    SETTINGS_LISTENERS.run();
    Ok(())
}

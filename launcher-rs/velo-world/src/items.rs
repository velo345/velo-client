//! Mirrors `Items`: every block and item of Velo World - ids, rules (hardness, tool tiers, damage, armor), crafting,
//! and the 16x16 pixel art drawn in code. Ids 0-63 are blocks (placeable), 64+ are items. The RNG calls of every
//! texture happen in the same order as in Java, so the textures are the same pixels.

use crate::fdlibm::{atan2, cos, hypot, pow, sin};
use crate::java::SplittableRandom;
use std::cell::RefCell;
use std::collections::HashMap;
use std::rc::Rc;
use velo_canvas::Image;

// ---- blocks ----
pub const AIR: i32 = 0;
pub const GRASS: i32 = 1;
pub const DIRT: i32 = 2;
pub const STONE: i32 = 3;
pub const LOG: i32 = 4;
pub const LEAVES: i32 = 5;
pub const PLANKS: i32 = 6;
pub const COAL_ORE: i32 = 7;
pub const IRON_ORE: i32 = 8;
pub const RUBY_ORE: i32 = 9;
pub const BENCH: i32 = 10;
pub const TORCH: i32 = 11;
pub const BEDROCK: i32 = 12;
pub const BRICK: i32 = 13;
pub const TRUNK: i32 = 14;
pub const KEY_FRAG: i32 = 15;
pub const BRICK_CRYPT: i32 = 16;
pub const BRICK_FOUNDRY: i32 = 17;
pub const BRICK_SPIRE: i32 = 18;
pub const PLATFORM: i32 = 19;
pub const SPIKES: i32 = 20;
pub const LAVA: i32 = 21;
pub const DOOR: i32 = 22;
pub const LEVER: i32 = 23;
pub const LEVER_ON: i32 = 24;
pub const RUNE: i32 = 25;
pub const RUNE_LIT: i32 = 26;
pub const CHEST: i32 = 27;
pub const CHEST_OPEN: i32 = 28;
pub const CRUMBLE: i32 = 29;
pub const GATE: i32 = 30;
pub const TRAP: i32 = 31;
pub const SAND: i32 = 32;
pub const SANDSTONE: i32 = 33;
pub const SNOW: i32 = 34;
pub const ICE: i32 = 35;
pub const BLOOD_ORE: i32 = 36;
pub const EMBER_ORE: i32 = 37;
pub const AETHER_ORE: i32 = 38;
pub const ANVIL: i32 = 39;
pub const SHALE: i32 = 40;
pub const THORN: i32 = 41;
pub const ROOF: i32 = 42;
pub const CLOTH: i32 = 43;
pub const BRAZIER: i32 = 44;
pub const BRAZIER_LIT: i32 = 45;
pub const CRATE: i32 = 46;
pub const PLATE: i32 = 47;
/// GLYPH .. GLYPH + 3: a tablet showing symbol 0-3 (hitting it turns it to the next).
pub const GLYPH: i32 = 48;
pub const GLYPH_LAST: i32 = 51;
/// Flowing water (see liquids).
pub const WATER: i32 = 52;
// ---- materials ----
pub const STICK: i32 = 64;
pub const COAL: i32 = 65;
pub const IRON: i32 = 66;
pub const RUBY: i32 = 67;
pub const GEL: i32 = 68;
pub const BLOODSTONE: i32 = 69;
pub const EMBERITE: i32 = 70;
pub const AETHERITE: i32 = 71;
pub const SINEW: i32 = 72;
pub const ARROW: i32 = 73;
pub const WARDEN_SIGIL: i32 = 74;
pub const GOLEM_CORE: i32 = 75;
pub const HERALD_EYE: i32 = 76;
pub const MAP_CRYPT: i32 = 77;
pub const MAP_FOUNDRY: i32 = 78;
pub const MAP_SPIRE: i32 = 79;
pub const HEAL_POTION: i32 = 80;
pub const SWIFT_ELIXIR: i32 = 81;
pub const STRENGTH_TONIC: i32 = 82;
pub const HEART_CRYSTAL: i32 = 83;
pub const FEATHER: i32 = 84;
// ---- gear ----
pub const WOOD_PICK: i32 = 96;
pub const STONE_PICK: i32 = 97;
pub const IRON_PICK: i32 = 98;
pub const RUBY_PICK: i32 = 99;
pub const BLOOD_PICK: i32 = 100;
pub const EMBER_PICK: i32 = 101;
pub const WOOD_SWORD: i32 = 104;
pub const STONE_SWORD: i32 = 105;
pub const IRON_SWORD: i32 = 106;
pub const RUBY_SWORD: i32 = 107;
pub const BLOOD_SWORD: i32 = 108;
pub const EMBER_SWORD: i32 = 109;
pub const AETHER_SWORD: i32 = 110;
pub const CRYPT_BLADE: i32 = 111;
pub const MAGMA_MAUL: i32 = 112;
pub const VOID_EDGE: i32 = 113;
pub const WOOD_BOW: i32 = 116;
pub const BONE_BOW: i32 = 117;
pub const EMBER_BOW: i32 = 118;
pub const VOID_BOW: i32 = 119;
pub const IRON_ARMOR: i32 = 120;
pub const RUBY_ARMOR: i32 = 121;
pub const BLOOD_ARMOR: i32 = 122;
pub const EMBER_ARMOR: i32 = 123;
pub const AETHER_ARMOR: i32 = 124;

/// Everything known about one id.
#[derive(Debug, Clone)]
pub struct Def {
    pub name: &'static str,
    pub max_stack: i32,
    pub hardness: f64,
    pub needs_tier: i32,
    pub pick_tier: i32,
    pub damage: i32,
    pub bow: i32,
    pub defense: i32,
    pub drop: i32,
    pub glow: f64,
    pub solid: bool,
    pub clear: bool,
    pub tone: u32,
    pub text: String,
}

impl Default for Def {
    fn default() -> Self {
        Def {
            name: "?",
            max_stack: 99,
            hardness: -1.0,
            needs_tier: 0,
            pick_tier: 0,
            damage: 1,
            bow: 0,
            defense: 0,
            drop: -1,
            glow: 0.0,
            solid: false,
            clear: false,
            tone: 0xFF57515C,
            text: String::new(),
        }
    }
}

struct Table {
    defs: Vec<Option<Def>>,
}

impl Table {
    fn def(&mut self, id: i32, name: &'static str) -> &mut Def {
        self.defs[id as usize] = Some(Def { name, ..Def::default() });
        self.defs[id as usize].as_mut().unwrap()
    }

    fn block(&mut self, id: i32, name: &'static str, hardness: f64, tier: i32, tone: u32) -> &mut Def {
        let d = self.def(id, name);
        d.hardness = hardness;
        d.needs_tier = tier;
        d.solid = true;
        d.tone = tone;
        d
    }

    fn at(&mut self, id: i32) -> &mut Def {
        self.defs[id as usize].as_mut().unwrap()
    }

    fn pick(&mut self, id: i32, name: &'static str, tier: i32) {
        let d = self.def(id, name);
        d.max_stack = 1;
        d.pick_tier = tier;
        d.damage = 1 + tier;
    }

    fn sword(&mut self, id: i32, name: &'static str, damage: i32) {
        let d = self.def(id, name);
        d.max_stack = 1;
        d.damage = damage;
    }

    fn bow(&mut self, id: i32, name: &'static str, damage: i32) {
        let d = self.def(id, name);
        d.max_stack = 1;
        d.bow = damage;
        d.text = format!("Left click shoots an arrow \u{b7} {damage} damage");
    }

    fn armor(&mut self, id: i32, name: &'static str, defense: i32) {
        let d = self.def(id, name);
        d.max_stack = 1;
        d.defense = defense;
        d.text = format!("Right click to wear \u{b7} {defense} defense");
    }
}

fn build() -> Vec<Option<Def>> {
    let mut t = Table { defs: vec![None; 256] };
    t.def(AIR, "Air").clear = true;
    t.block(GRASS, "Grass", 0.45, 0, 0xFF4E5D33).drop = DIRT;
    t.block(DIRT, "Dirt", 0.45, 0, 0xFF543627);
    t.block(STONE, "Stone", 1.4, 1, 0xFF57515C);
    t.block(SHALE, "Shale", 2.0, 1, 0xFF34303A).drop = STONE;
    t.block(LOG, "Log", 1.1, 0, 0xFF7E5234);
    let trunk = t.block(TRUNK, "Log", 1.1, 0, 0xFF7E5234);
    trunk.solid = false;
    trunk.clear = true;
    trunk.drop = LOG;
    let leaves = t.block(LEAVES, "Leaves", 0.15, 0, 0xFF7A1F26);
    leaves.solid = false;
    leaves.clear = true;
    t.block(PLANKS, "Planks", 0.8, 0, 0xFF8A5A3A);
    t.block(COAL_ORE, "Coal Ore", 1.7, 1, 0xFF3A3540).drop = COAL;
    t.block(IRON_ORE, "Iron Ore", 2.1, 2, 0xFFC9A27E).drop = IRON;
    let ruby = t.block(RUBY_ORE, "Ruby Ore", 2.6, 3, 0xFFD7262D);
    ruby.drop = RUBY;
    ruby.glow = 0.55;
    let blood = t.block(BLOOD_ORE, "Bloodstone Ore", 3.0, 4, 0xFF8E1B3A);
    blood.drop = BLOODSTONE;
    blood.glow = 0.4;
    let ember = t.block(EMBER_ORE, "Emberite Ore", 3.4, 5, 0xFFFF7A2E);
    ember.drop = EMBERITE;
    ember.glow = 0.7;
    let aether = t.block(AETHER_ORE, "Aetherite Ore", 3.8, 6, 0xFFB48CFF);
    aether.drop = AETHERITE;
    aether.glow = 0.75;
    let bench = t.block(BENCH, "Workbench", 0.8, 0, 0xFF7E5234);
    bench.solid = false;
    bench.clear = true;
    let anvil = t.block(ANVIL, "Anvil", 1.5, 0, 0xFF5C5560);
    anvil.solid = false;
    anvil.clear = true;
    let torch = t.block(TORCH, "Torch", 0.05, 0, 0xFFFFB347);
    torch.solid = false;
    torch.clear = true;
    torch.glow = 1.0;
    t.block(BEDROCK, "Bedrock", -1.0, 0, 0xFF1B1719).drop = 0;
    t.block(BRICK, "Stone Bricks", 1.4, 1, 0xFF5C5560);
    t.block(SAND, "Sand", 0.4, 0, 0xFFC9A46A);
    t.block(SANDSTONE, "Sandstone", 1.2, 1, 0xFFB08A55);
    t.block(SNOW, "Snow", 0.35, 0, 0xFFE8EEF2).drop = SNOW;
    t.block(ICE, "Ice", 0.9, 1, 0xFF9CC7E0);
    t.block(ROOF, "Roof Tiles", 1.0, 0, 0xFF8A2A22);
    let cloth = t.block(CLOTH, "Cloth", 0.3, 0, 0xFF8E1A26);
    cloth.solid = false;
    cloth.clear = true;
    for id in [BRAZIER, BRAZIER_LIT, GLYPH, GLYPH + 1, GLYPH + 2, GLYPH + 3] {
        let d = t.block(id, if id >= GLYPH { "Tablet" } else { "Brazier" }, -1.0, 0, 0xFF5C5560);
        d.solid = false;
        d.clear = true;
        d.drop = 0;
    }
    t.at(BRAZIER_LIT).glow = 1.0;
    t.at(BRAZIER_LIT).tone = 0xFFFF8A2E;
    t.block(CRATE, "Crate", -1.0, 0, 0xFF8A5A3A).drop = 0;
    t.block(PLATE, "Pressure Plate", -1.0, 0, 0xFF6E6772).drop = 0;
    let thorn = t.block(THORN, "Thornstalk", 0.6, 0, 0xFF5F7A3A);
    thorn.solid = false;
    thorn.clear = true;
    thorn.drop = STICK;
    // dungeon blocks (unbreakable)
    t.block(BRICK_CRYPT, "Crypt Brick", -1.0, 0, 0xFF6B6266).drop = 0;
    t.block(BRICK_FOUNDRY, "Foundry Plate", -1.0, 0, 0xFF5A3A30).drop = 0;
    t.block(BRICK_SPIRE, "Spire Stone", -1.0, 0, 0xFF2E2440).drop = 0;
    t.block(DOOR, "Sealed Door", -1.0, 0, 0xFF3A3540).drop = 0;
    t.block(TRAP, "Trap", -1.0, 0, 0xFF3A3540).drop = 0;
    t.block(CRUMBLE, "Crumbling Stone", -1.0, 0, 0xFF57515C).drop = 0;
    let platform = t.block(PLATFORM, "Platform", 0.6, 0, 0xFF8A5A3A);
    platform.solid = false;
    platform.clear = true;
    for id in [SPIKES, LAVA, WATER, LEVER, LEVER_ON, RUNE, RUNE_LIT, CHEST, CHEST_OPEN, GATE, KEY_FRAG] {
        let d = t.block(id, "", -1.0, 0, 0xFF57515C);
        d.solid = false;
        d.clear = true;
        d.drop = 0;
    }
    t.at(SPIKES).name = "Spikes";
    t.at(LAVA).name = "Lava";
    t.at(LAVA).glow = 0.9;
    t.at(LAVA).tone = 0xFFFF6A2A;
    t.at(WATER).name = "Water";
    t.at(WATER).tone = 0xFF3A7BD5;
    t.at(LEVER).name = "Lever";
    t.at(LEVER_ON).name = "Lever";
    t.at(RUNE).name = "Rune";
    t.at(RUNE_LIT).name = "Rune";
    t.at(RUNE_LIT).glow = 0.6;
    t.at(CHEST).name = "Chest";
    t.at(CHEST_OPEN).name = "Chest";
    t.at(GATE).name = "Gate";
    t.at(GATE).glow = 0.9;
    t.at(KEY_FRAG).name = "Key Fragment";
    t.at(KEY_FRAG).glow = 0.8;

    t.def(STICK, "Stick");
    t.def(COAL, "Coal");
    t.def(IRON, "Iron");
    t.def(RUBY, "Ruby");
    t.def(GEL, "Gel");
    t.def(BLOODSTONE, "Bloodstone").text = "Deep ore that appears once the Crypt Warden fell".into();
    t.def(EMBERITE, "Emberite").text = "Still warm. Appears once the Furnace Golem fell".into();
    t.def(AETHERITE, "Aetherite").text = "Hums quietly. Appears once the Void Herald fell".into();
    t.def(SINEW, "Sinew");
    t.def(ARROW, "Arrow");
    t.def(WARDEN_SIGIL, "Warden Sigil").text = "From the Crypt Warden - Bloodstone gear needs it".into();
    t.def(GOLEM_CORE, "Golem Core").text = "From the Furnace Golem - Emberite gear needs it".into();
    t.def(HERALD_EYE, "Herald Eye").text = "From the Void Herald - Aetherite gear needs it".into();
    for map in [MAP_CRYPT, MAP_FOUNDRY, MAP_SPIRE] {
        t.def(map, "").max_stack = 1;
        t.at(map).text = "Carry it: the way to the dungeon shows at the top".into();
    }
    t.at(MAP_CRYPT).name = "Map: Crimson Crypt";
    t.at(MAP_FOUNDRY).name = "Map: Sunken Foundry";
    t.at(MAP_SPIRE).name = "Map: Void Spire";
    t.def(HEAL_POTION, "Healing Potion").max_stack = 9;
    t.at(HEAL_POTION).text = "Right click: +8 health".into();
    t.def(SWIFT_ELIXIR, "Swift Elixir").max_stack = 9;
    t.at(SWIFT_ELIXIR).text = "Right click: faster for 60 s".into();
    t.def(STRENGTH_TONIC, "Strength Tonic").max_stack = 9;
    t.at(STRENGTH_TONIC).text = "Right click: hit harder for 60 s".into();
    t.def(HEART_CRYSTAL, "Heart Crystal").max_stack = 9;
    t.at(HEART_CRYSTAL).text = "Right click: +2 max health (up to 30)".into();
    t.def(FEATHER, "Feather Charm").max_stack = 1;
    t.at(FEATHER).text = "Carry it: jump again in the air".into();

    t.pick(WOOD_PICK, "Wooden Pickaxe", 1);
    t.pick(STONE_PICK, "Stone Pickaxe", 2);
    t.pick(IRON_PICK, "Iron Pickaxe", 3);
    t.pick(RUBY_PICK, "Ruby Pickaxe", 4);
    t.pick(BLOOD_PICK, "Bloodstone Pickaxe", 5);
    t.pick(EMBER_PICK, "Emberite Pickaxe", 6);
    t.sword(WOOD_SWORD, "Wooden Sword", 2);
    t.sword(STONE_SWORD, "Stone Sword", 3);
    t.sword(IRON_SWORD, "Iron Sword", 5);
    t.sword(RUBY_SWORD, "Ruby Sword", 7);
    t.sword(CRYPT_BLADE, "Crypt Blade", 9);
    t.sword(BLOOD_SWORD, "Bloodstone Sword", 11);
    t.sword(MAGMA_MAUL, "Magma Maul", 14);
    t.sword(EMBER_SWORD, "Emberite Sword", 15);
    t.sword(VOID_EDGE, "Void Edge", 18);
    t.sword(AETHER_SWORD, "Aetherite Sword", 21);
    t.bow(WOOD_BOW, "Wooden Bow", 3);
    t.bow(BONE_BOW, "Bone Bow", 7);
    t.bow(EMBER_BOW, "Emberite Bow", 11);
    t.bow(VOID_BOW, "Void Bow", 16);
    t.armor(IRON_ARMOR, "Iron Armor", 2);
    t.armor(RUBY_ARMOR, "Ruby Armor", 3);
    t.armor(BLOOD_ARMOR, "Bloodstone Armor", 5);
    t.armor(EMBER_ARMOR, "Emberite Armor", 7);
    t.armor(AETHER_ARMOR, "Aetherite Armor", 9);
    t.defs
}

fn defs() -> &'static [Option<Def>] {
    static DEFS: std::sync::OnceLock<Vec<Option<Def>>> = std::sync::OnceLock::new();
    DEFS.get_or_init(build)
}

fn d(id: i32) -> &'static Def {
    let found = if (0..256).contains(&id) { defs()[id as usize].as_ref() } else { None };
    found.unwrap_or_else(|| defs()[0].as_ref().unwrap())
}

pub fn known(id: i32) -> bool {
    id > 0 && id < 256 && defs()[id as usize].is_some()
}

pub fn is_block(id: i32) -> bool {
    id > 0 && id < 64
}

pub fn solid(id: i32) -> bool {
    d(id).solid
}

pub fn clear(id: i32) -> bool {
    d(id).clear
}

pub fn name(id: i32) -> &'static str {
    d(id).name
}

pub fn text(id: i32) -> &'static str {
    &d(id).text
}

pub fn max_stack(id: i32) -> i32 {
    d(id).max_stack
}

pub fn hardness(id: i32) -> f64 {
    d(id).hardness
}

pub fn needs_tier(id: i32) -> i32 {
    d(id).needs_tier
}

pub fn pick_tier(id: i32) -> i32 {
    d(id).pick_tier
}

pub fn damage(id: i32) -> i32 {
    d(id).damage
}

pub fn bow(id: i32) -> i32 {
    d(id).bow
}

pub fn defense(id: i32) -> i32 {
    d(id).defense
}

pub fn glow(id: i32) -> f64 {
    d(id).glow
}

pub fn tone(id: i32) -> u32 {
    d(id).tone
}

pub fn drop(id: i32, random: &mut SplittableRandom) -> i32 {
    if id == LEAVES {
        return if random.next_double() < 0.12 { STICK } else { 0 };
    }
    let drop = d(id).drop;
    if drop < 0 {
        id
    } else {
        drop
    }
}

// ------------------------------------------------------------------ crafting

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Stack {
    pub id: i32,
    pub count: i32,
}

/// Where a recipe is made: anywhere, next to a workbench, or next to an anvil.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Station {
    Hand,
    Bench,
    Anvil,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Recipe {
    pub result: Stack,
    pub needs: Vec<Stack>,
    pub station: Station,
}

fn r(id: i32, count: i32, station: Station, needs: &[i32]) -> Recipe {
    let list = needs.chunks_exact(2).map(|c| Stack { id: c[0], count: c[1] }).collect();
    Recipe { result: Stack { id, count }, needs: list, station }
}

pub fn recipes() -> &'static [Recipe] {
    static RECIPES: std::sync::OnceLock<Vec<Recipe>> = std::sync::OnceLock::new();
    RECIPES.get_or_init(|| {
        use Station::*;
        vec![
            r(PLANKS, 4, Hand, &[LOG, 1]),
            r(STICK, 4, Hand, &[PLANKS, 2]),
            r(BENCH, 1, Hand, &[PLANKS, 6]),
            r(TORCH, 4, Hand, &[COAL, 1, STICK, 1]),
            r(TORCH, 2, Hand, &[GEL, 1, STICK, 1]),
            r(PLATFORM, 4, Hand, &[PLANKS, 1]),
            r(WOOD_PICK, 1, Bench, &[PLANKS, 3, STICK, 2]),
            r(WOOD_SWORD, 1, Bench, &[PLANKS, 2, STICK, 1]),
            r(STONE_PICK, 1, Bench, &[STONE, 3, STICK, 2]),
            r(STONE_SWORD, 1, Bench, &[STONE, 2, STICK, 1]),
            r(BRICK, 4, Bench, &[STONE, 4]),
            r(WOOD_BOW, 1, Bench, &[STICK, 3, GEL, 2]),
            r(ARROW, 10, Bench, &[STICK, 2, STONE, 1]),
            r(HEAL_POTION, 1, Bench, &[GEL, 3, COAL, 1]),
            r(ANVIL, 1, Bench, &[IRON, 5]),
            r(IRON_PICK, 1, Anvil, &[IRON, 3, STICK, 2]),
            r(IRON_SWORD, 1, Anvil, &[IRON, 2, STICK, 1]),
            r(IRON_ARMOR, 1, Anvil, &[IRON, 8]),
            r(RUBY_PICK, 1, Anvil, &[RUBY, 3, IRON, 2]),
            r(RUBY_SWORD, 1, Anvil, &[RUBY, 3, IRON, 1]),
            r(RUBY_ARMOR, 1, Anvil, &[RUBY, 6, IRON, 4]),
            r(BLOOD_PICK, 1, Anvil, &[BLOODSTONE, 4, IRON, 2]),
            r(BLOOD_SWORD, 1, Anvil, &[BLOODSTONE, 4, WARDEN_SIGIL, 1]),
            r(BLOOD_ARMOR, 1, Anvil, &[BLOODSTONE, 8, WARDEN_SIGIL, 1]),
            r(EMBER_PICK, 1, Anvil, &[EMBERITE, 4, BLOODSTONE, 2]),
            r(EMBER_SWORD, 1, Anvil, &[EMBERITE, 4, GOLEM_CORE, 1]),
            r(EMBER_ARMOR, 1, Anvil, &[EMBERITE, 8, GOLEM_CORE, 1]),
            r(EMBER_BOW, 1, Anvil, &[EMBERITE, 3, SINEW, 2, GOLEM_CORE, 1]),
            r(AETHER_SWORD, 1, Anvil, &[AETHERITE, 5, HERALD_EYE, 1]),
            r(AETHER_ARMOR, 1, Anvil, &[AETHERITE, 10, HERALD_EYE, 1]),
            r(VOID_BOW, 1, Anvil, &[AETHERITE, 4, SINEW, 2, HERALD_EYE, 1]),
        ]
    })
}

// ------------------------------------------------------------------ pixel art

type Cache = RefCell<HashMap<i32, Rc<Image>>>;

thread_local! {
    static TEXTURES: Cache = RefCell::new(HashMap::new());
    static WALLS: Cache = RefCell::new(HashMap::new());
    static CANOPIES: Cache = RefCell::new(HashMap::new());
    static DECOR: Cache = RefCell::new(HashMap::new());
    static CRACKS: RefCell<Option<Vec<Rc<Image>>>> = const { RefCell::new(None) };
}

pub fn clear_cache() {
    TEXTURES.with(|c| c.borrow_mut().clear());
    WALLS.with(|c| c.borrow_mut().clear());
    CANOPIES.with(|c| c.borrow_mut().clear());
    DECOR.with(|c| c.borrow_mut().clear());
    CRACKS.with(|c| *c.borrow_mut() = None);
}

fn cached(cache: &'static std::thread::LocalKey<Cache>, key: i32, make: impl FnOnce() -> Image) -> Rc<Image> {
    if let Some(i) = cache.with(|c| c.borrow().get(&key).cloned()) {
        return i;
    }
    let image = Rc::new(make());
    cache.with(|c| c.borrow_mut().insert(key, image.clone()));
    image
}

pub fn icon(id: i32) -> Rc<Image> {
    cached(&TEXTURES, id, || image(pixels(id, 0)))
}

/// Natural blocks come in three variants (picked by position) so the ground never looks tiled.
pub fn tile(id: i32, x: i32, y: i32) -> Rc<Image> {
    if !varied(id) {
        return icon(id);
    }
    let v = (((x as i64).wrapping_mul(73856093) ^ (y as i64).wrapping_mul(19349663)) & 0x7fff_ffff) as i32 % 3;
    if v == 0 {
        icon(id)
    } else {
        cached(&TEXTURES, id + 1000 * v, || image(pixels(id, v)))
    }
}

fn varied(id: i32) -> bool {
    matches!(
        id,
        DIRT | GRASS | STONE | SHALE | SAND | SANDSTONE | SNOW | COAL_ORE | IRON_ORE | RUBY_ORE | BLOOD_ORE | EMBER_ORE | AETHER_ORE
            | BRICK_CRYPT | BRICK_FOUNDRY | BRICK_SPIRE | BRICK
    )
}

/// The darker back wall behind dug-out ground / dungeon rooms, made from that block's texture.
pub fn wall(block: i32) -> Rc<Image> {
    cached(&WALLS, block, || {
        let mut px = pixels(block, 0);
        for p in px.iter_mut() {
            *p = if *p >> 24 == 0 {
                0xFF0E0B0C
            } else {
                shade(*p | 0xFF00_0000, if (BRICK_CRYPT..=BRICK_SPIRE).contains(&block) { 0.5 } else { 0.42 })
            };
        }
        image(px)
    })
}

pub fn crack(stage: i32) -> Rc<Image> {
    CRACKS.with(|c| {
        let mut c = c.borrow_mut();
        if c.is_none() {
            let mut list = Vec::new();
            let mut random = SplittableRandom::new(11);
            let mut px = vec![0u32; 256];
            for s in 0..4 {
                for _line in 0..2 + s {
                    let mut x = 8 + random.next_int_range(-2, 3);
                    let mut y = 8 + random.next_int_range(-2, 3);
                    for _ in 0..3 + s * 2 {
                        x = clamp(x + random.next_int_range(-1, 2), 0, 15);
                        y = clamp(y + random.next_int_range(-1, 2), 0, 15);
                        px[(y * 16 + x) as usize] = 0xD010_0808;
                    }
                }
                list.push(Rc::new(image(px.clone())));
            }
            *c = Some(list);
        }
        c.as_ref().unwrap()[stage.clamp(0, 3) as usize].clone()
    })
}

/// Small decorations drawn on top of / under blocks (never blocks themselves): 0 grass tuft, 1 crimson flower,
/// 2 dry bush, 3 bleached bones, 4 snow shrub, 5 ice crystal, 6 cave mushroom, 7 glow mushroom, 8 cave crystal,
/// 9 stalactite (hangs), 10 hanging roots (hangs), 11 skull, 12 ember rock, 13 cobweb (corner).
pub fn decor(kind: i32) -> Rc<Image> {
    cached(&DECOR, kind, || {
        let mut p = vec![0u32; 256];
        let mut r = SplittableRandom::new(77 + kind as i64);
        match kind {
            0 => {
                for i in 0..7 {
                    let x = 2 + r.next_int(12);
                    let h = 3 + r.next_int(4);
                    for y in 0..h {
                        let dx = if y > 2 {
                            if i % 2 == 0 {
                                1
                            } else {
                                -1
                            }
                        } else {
                            0
                        };
                        set(&mut p, x + dx, 15 - y, if y == h - 1 { 0xFF8A9A55 } else { 0xFF5E6E3A });
                    }
                }
            }
            1 => {
                for y in 9..16 {
                    set(&mut p, 7, y, 0xFF4E5D33);
                }
                set(&mut p, 6, 12, 0xFF5E6E3A);
                set(&mut p, 5, 11, 0xFF5E6E3A);
                let petals = [[7, 6], [6, 7], [8, 7], [7, 8], [6, 6], [8, 6], [6, 8], [8, 8]];
                for pt in petals {
                    set(&mut p, pt[0], pt[1], 0xFFD7262D);
                }
                set(&mut p, 7, 7, 0xFFFFD27A);
                set(&mut p, 6, 6, 0xFFFF6B70);
            }
            2 => {
                for i in 0..9 {
                    let a = std::f64::consts::PI * (0.15 + i as f64 * 0.09);
                    for s in 0..6 {
                        set(
                            &mut p,
                            8 + ((cos(a) * s as f64 * 1.2).round_java()) as i32,
                            15 - ((sin(a) * s as f64).round_java()) as i32,
                            if s > 3 { 0xFFB09460 } else { 0xFF6E5630 },
                        );
                    }
                }
            }
            3 => {
                line(&mut p, 2, 14, 13, 13, 0xFFE8DEC8);
                line(&mut p, 3, 15, 12, 14, 0xFFC8BEA8);
                set(&mut p, 1, 13, 0xFFE8DEC8);
                set(&mut p, 1, 15, 0xFFE8DEC8);
                set(&mut p, 14, 12, 0xFFE8DEC8);
                set(&mut p, 14, 14, 0xFFE8DEC8);
            }
            4 => {
                for _ in 0..8 {
                    let x = 3 + r.next_int(10);
                    let mut y = 0;
                    while y < 3 + r.next_int(4) {
                        set(&mut p, x, 15 - y, if y > 2 { 0xFFFFFFFF } else { 0xFF4E6E78 });
                        y += 1;
                    }
                }
            }
            5 => {
                for c in 0..3 {
                    let x = 4 + c * 3;
                    let h = 4 + r.next_int(6);
                    for y in 0..h {
                        set(&mut p, x, 15 - y, 0xFFB8E4FF);
                        set(&mut p, x + 1, 15 - y, if y < h - 1 { 0xFF6EA8D0 } else { 0 });
                    }
                }
            }
            6 | 7 => {
                let glow = kind == 7;
                let cap = if glow { 0xFF6EF0D0 } else { 0xFFB3232B };
                for y in 11..16 {
                    set(&mut p, 7, y, 0xFFE8DEC8);
                    set(&mut p, 8, y, 0xFFC8BEA8);
                }
                for x in 4..12 {
                    set(&mut p, x, 10, cap);
                    if x > 4 && x < 11 {
                        set(&mut p, x, 9, cap);
                    }
                    if x > 5 && x < 10 {
                        set(&mut p, x, 8, if glow { 0xFFB8FFF0 } else { 0xFFFF6B70 });
                    }
                }
                set(&mut p, 6, 9, 0xFFFFFFFF);
            }
            8 => {
                let spikes = [[5, 7], [8, 11], [11, 6]];
                for s in spikes {
                    for y in 0..s[1] {
                        let half = if y < s[1] - 2 { 1 } else { 0 };
                        for x in s[0] - half..=s[0] + half {
                            set(&mut p, x, 15 - y, if x < s[0] { 0xFFEADCFF } else { 0xFF8A5AE0 });
                        }
                    }
                }
            }
            9 => {
                for y in 0..12 {
                    let half = 0.max((11 - y) / 4);
                    for x in 7 - half..=8 + half {
                        set(&mut p, x, y, if x < 8 { 0xFF68616E } else { 0xFF48424C });
                    }
                }
            }
            10 => {
                for i in 0..5 {
                    let x = 2 + i * 3;
                    let len = 5 + r.next_int(9);
                    for y in 0..len {
                        set(&mut p, x + ((sin(y as f64 * 0.6 + i as f64) * 0.7).round_java()) as i32, y, 0xFF4A3022);
                    }
                }
            }
            11 => {
                for y in 9..15 {
                    for x in 4..12 {
                        if !(y == 14 && (x == 4 || x == 11)) {
                            set(&mut p, x, y, 0xFFE8DEC8);
                        }
                    }
                }
                set(&mut p, 5, 11, 0xFF1A1010);
                set(&mut p, 6, 11, 0xFF1A1010);
                set(&mut p, 9, 11, 0xFF1A1010);
                set(&mut p, 10, 11, 0xFF1A1010);
                set(&mut p, 7, 13, 0xFF1A1010);
                set(&mut p, 8, 15, 0xFFC8BEA8);
                set(&mut p, 6, 15, 0xFFC8BEA8);
            }
            12 => {
                for y in 11..16 {
                    for x in 3..13 {
                        if (x - 8i32).abs() + (15 - y) < 6 {
                            set(&mut p, x, y, if (x + y) % 3 == 0 { 0xFFFF8A2E } else { 0xFF3A2A28 });
                        }
                    }
                }
            }
            13 => {
                line(&mut p, 0, 0, 12, 12, 0x88E8E0E8);
                line(&mut p, 0, 0, 15, 4, 0x88E8E0E8);
                line(&mut p, 0, 0, 4, 15, 0x88E8E0E8);
                line(&mut p, 0, 6, 6, 0, 0x88E8E0E8);
                line(&mut p, 0, 11, 11, 0, 0x88E8E0E8);
            }
            _ => {}
        }
        outline(&mut p);
        image(p)
    })
}

pub const CANOPY_W: i32 = 88;
pub const CANOPY_H: i32 = 76;

/// Tree crowns per biome: 0 crimson forest, 1 ashland (sparse, dry), 2 frost (pale blue, snow caps).
pub fn canopy(biome: i32, variant: i32) -> Rc<Image> {
    cached(&CANOPIES, biome * 10 + variant, || {
        let v = (biome * 10 + variant) as i64;
        let mut r = SplittableRandom::new(500 + v * 31);
        let (w, h) = (CANOPY_W as usize, CANOPY_H as usize);
        let n = if biome == 1 { 4 + r.next_int(2) } else { 7 + r.next_int(3) } as usize;
        let mut blobs = vec![[0.0f64; 3]; n];
        for i in 0..n {
            let angle = std::f64::consts::PI * (1.05 + r.next_double() * 0.9) + if i == 0 { std::f64::consts::PI / 2.0 } else { 0.0 };
            let dist = if i == 0 { 0.0 } else { 10.0 + r.next_double() * 14.0 };
            blobs[i][0] = w as f64 / 2.0 + cos(angle) * dist * 1.25;
            blobs[i][1] = h as f64 * 0.56 + sin(angle) * dist * 0.9;
            blobs[i][2] = if i == 0 {
                if biome == 1 {
                    17.0
                } else {
                    25.0
                }
            } else {
                (if biome == 1 { 9.0 } else { 13.0 }) + r.next_double() * 9.0
            };
        }
        let tones: [u32; 5] = match biome {
            1 => [0xFF2E2418, 0xFF4A3A22, 0xFF6E5630, 0xFF8E7444, 0xFFB09460],
            2 => [0xFF1E3442, 0xFF2E5266, 0xFF4E7A92, 0xFF86AFC4, 0xFFE4F0F6],
            _ => [0xFF3A0E12, 0xFF5E171D, 0xFF86222A, 0xFFAE2E36, 0xFFD34A50],
        };
        let bayer = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]];
        let mut px = vec![0u32; w * h];
        for y in 0..h {
            for x in 0..w {
                let mut best = -1.0f64;
                let mut light = 0.0f64;
                for b in &blobs {
                    let wobble = sin(atan2(y as f64 - b[1], x as f64 - b[0]) * 7.0 + b[2]) * 1.6;
                    let dd = hypot(x as f64 - b[0], (y as f64 - b[1]) * 1.08) / (b[2] + wobble);
                    if dd < 1.0 {
                        let inside = 1.0 - dd;
                        let lx = (b[0] - x as f64) / b[2];
                        let ly = (b[1] - y as f64) / b[2];
                        let l = 0.45 + lx * 0.28 + ly * 0.42 + inside * 0.2 - (y as f64 / h as f64) * 0.35;
                        if inside > best {
                            best = inside;
                            light = l;
                        }
                    }
                }
                if best < 0.0 {
                    continue;
                }
                let level = f64::max(0.0, f64::min(3.999, light * 4.2));
                let base = level as i32;
                let mut tone = if (level - base as f64) * 16.0 > bayer[y & 3][x & 3] as f64 { base + 1 } else { base };
                if biome == 2 && light > 0.95 {
                    tone = 4;
                }
                px[y * w + x] = tones[tone.min(4) as usize];
            }
        }
        for _ in 0..140 {
            let i = r.next_int((w * h) as i32) as usize;
            if px[i] != 0 {
                px[i] = if r.next_double() < 0.5 { shade(px[i], 1.2) } else { tones[0] };
            }
        }
        let copy = px.clone();
        for y in 0..h {
            for x in 0..w {
                if copy[y * w + x] != 0 {
                    continue;
                }
                let edge = (x > 0 && copy[y * w + x - 1] != 0)
                    || (x < w - 1 && copy[y * w + x + 1] != 0)
                    || (y > 0 && copy[(y - 1) * w + x] != 0)
                    || (y < h - 1 && copy[(y + 1) * w + x] != 0);
                if edge {
                    px[y * w + x] = shade(tones[0], 0.6);
                }
            }
        }
        Image::from_argb(w, h, px)
    })
}

/// Material palettes {light, mid, dark} for gear.
pub fn material(name: &str) -> [u32; 3] {
    match name {
        "wood" => [0xFFB07A50, 0xFF8A5A3A, 0xFF5A3A28],
        "stone" => [0xFF9A949E, 0xFF6E6772, 0xFF48424C],
        "iron" => [0xFFF4ECE4, 0xFFC9C0B8, 0xFF8C8480],
        "ruby" => [0xFFFF7A80, 0xFFD7262D, 0xFF8A1218],
        "blood" => [0xFFD0506F, 0xFF8E1B3A, 0xFF4A0E20],
        "ember" => [0xFFFFC27A, 0xFFFF6A2A, 0xFFA8320E],
        "aether" => [0xFFEADCFF, 0xFFA57BFF, 0xFF5B3BA8],
        "bone" => [0xFFF4EBDA, 0xFFD8CCB4, 0xFF9A8E78],
        "void" => [0xFFC9A8FF, 0xFF6E3FD0, 0xFF2A1450],
        _ => [0xFFFFFFFF, 0xFFAAAAAA, 0xFF555555],
    }
}

/// Java's `Math.round(double)` for a float used as an index.
trait RoundJava {
    fn round_java(self) -> i64;
}

impl RoundJava for f64 {
    fn round_java(self) -> i64 {
        crate::java::round(self)
    }
}

fn pixels(id: i32, variant: i32) -> Vec<u32> {
    let mut r = SplittableRandom::new(1000i64.wrapping_add(id as i64 * 7919).wrapping_add(variant as i64 * 104729));
    let mut pv = vec![0u32; 256];
    let p = &mut pv;
    let r = &mut r;
    match id {
        DIRT => dirt(p, r),
        GRASS => topped(p, r, 0xFF6C7A43, 0xFF4E5D33),
        SNOW => {
            dirt(p, r);
            for x in 0..16 {
                let depth = 4 + if r.next_double() < 0.4 { 1 } else { 0 } + if x % 6 == 3 { 1 } else { 0 };
                for y in 0..depth {
                    p[y * 16 + x] = vary(if y == 0 { 0xFFFFFFFF } else { 0xFFDDE8EE }, r, 0.04);
                }
            }
        }
        SAND => {
            let off = r.next_int(7);
            for y in 0..16i32 {
                for x in 0..16i32 {
                    let v = r.next_double();
                    let mut c = if v < 0.1 {
                        0xFFA88450
                    } else if v < 0.16 {
                        0xFFE2C08A
                    } else {
                        0xFFC9A46A
                    };
                    if (x + y * 3 + off) % 9 == 0 {
                        c = 0xFFDDBB80; // wind ripples
                    } else if (x + y * 3 + off) % 9 == 1 {
                        c = 0xFFB08C58;
                    }
                    p[(y * 16 + x) as usize] = vary(c, r, 0.04);
                }
            }
            bevel(p, 1.06, 0.9);
        }
        SANDSTONE => {
            for y in 0..16usize {
                for x in 0..16usize {
                    p[y * 16 + x] = vary(if y % 5 == 4 { 0xFF8E6A3E } else if y % 5 == 0 { 0xFFC9A46A } else { 0xFFB08A55 }, r, 0.05);
                }
            }
        }
        ICE => {
            for i in 0..256 {
                p[i] = vary(0xFF8AB8D4, r, 0.05);
            }
            for _ in 0..4 {
                let x = r.next_int(12);
                let y = r.next_int(12);
                for s in 0..4 {
                    set(p, x + s, y + s, 0xFFE8F6FF);
                }
            }
        }
        STONE => stone(p, r, 0xFF57515C, 0xFF68616E, 0xFF433E48),
        SHALE => stone(p, r, 0xFF34303A, 0xFF433E4A, 0xFF25222A),
        BEDROCK => {
            for i in 0..256 {
                p[i] = vary(if r.next_double() < 0.5 { 0xFF1B1719 } else { 0xFF2A2427 }, r, 0.2);
            }
        }
        LOG | TRUNK => bark(p, r, id == LOG),
        LEAVES => {
            for i in 0..256 {
                p[i] = vary(0xFF5A171C, r, 0.06);
            }
        }
        PLANKS => planks(p, r),
        PLATFORM => {
            for x in 0..16 {
                p[x] = vary(0xFFA87048, r, 0.05);
                p[16 + x] = vary(0xFF8A5A3A, r, 0.05);
                p[32 + x] = vary(0xFF8A5A3A, r, 0.05);
                p[48 + x] = 0xFF4A3022;
            }
            for y in 4..8 {
                p[y * 16 + 2] = 0xFF4A3022;
                p[y * 16 + 13] = 0xFF4A3022;
            }
        }
        BRICK => bricks(p, r, 0xFF6E6772, 0xFF5C5560, 0xFF2C272D),
        BRICK_CRYPT => bricks(p, r, 0xFF7A7074, 0xFF625A5E, 0xFF3A1418),
        BRICK_FOUNDRY => {
            for y in 0..16usize {
                for x in 0..16usize {
                    let seam = x % 8 == 7 || y % 8 == 7;
                    let rivet = (x % 8 == 1 || x % 8 == 5) && (y % 8 == 1 || y % 8 == 5);
                    p[y * 16 + x] = vary(
                        if seam {
                            0xFF2A1A16
                        } else if rivet {
                            0xFFB07050
                        } else if (x + y) % 7 == 0 {
                            0xFF6E4636
                        } else {
                            0xFF5A3A30
                        },
                        r,
                        0.06,
                    );
                }
            }
        }
        BRICK_SPIRE => {
            for i in 0..256 {
                p[i] = vary(0xFF2E2440, r, 0.08);
            }
            for _ in 0..3 {
                let x = r.next_int(14);
                let y = r.next_int(14);
                set(p, x, y, 0xFFB48CFF);
                set(p, x + 1, y, 0xFF6E4FB0);
                set(p, x, y + 1, 0xFF6E4FB0);
            }
            for x in 0..16 {
                p[x] = shade(p[x], 1.3);
            }
        }
        CRUMBLE => {
            bricks(p, r, 0xFF6E6772, 0xFF5C5560, 0xFF2C272D);
            for _ in 0..14 {
                let x = r.next_int(16);
                let y = r.next_int(16);
                set(p, x, y, 0xFF1A1618);
            }
        }
        DOOR => {
            for y in 0..16usize {
                for x in 0..16usize {
                    let bar = x % 4 == 1 || x % 4 == 2;
                    p[y * 16 + x] = if bar { vary(0xFF6E6772, r, 0.05) } else { 0xFF120D0E };
                }
            }
            for x in 0..16 {
                p[4 * 16 + x] = 0xFF8A1218;
                p[11 * 16 + x] = 0xFF8A1218;
            }
        }
        TRAP => {
            bricks(p, r, 0xFF5C5560, 0xFF4A444E, 0xFF22202A);
            for y in 6..10 {
                for x in 3..13 {
                    p[y * 16 + x] = 0xFF0A0708;
                }
            }
            set(p, 7, 7, 0xFFFF3B44);
            set(p, 8, 7, 0xFFFF3B44);
        }
        SPIKES => {
            for s in 0..4 {
                let cx = s * 4 + 2;
                for y in 6..16 {
                    let half = (y - 6) / 4;
                    for x in cx - half..=cx + half {
                        set(p, x, y, if y < 9 { 0xFFE4DCDC } else { 0xFF9A949E });
                    }
                }
            }
            for x in 0..16 {
                p[15 * 16 + x] = 0xFF48424C;
            }
        }
        WATER => {
            for i in 0..256 {
                let v = r.next_double();
                p[i] = vary(if v < 0.15 { 0xFF5A9BE8 } else if v < 0.7 { 0xFF3A7BD5 } else { 0xFF2E66B8 }, r, 0.04);
            }
            for x in 0..16 {
                p[x] = 0xFF9CC8F5;
                if x % 5 == 2 {
                    p[16 + x] = 0xFF7AB2EE;
                }
            }
        }
        LAVA => {
            for i in 0..256 {
                let v = r.next_double();
                p[i] = vary(if v < 0.2 { 0xFFFFC04A } else if v < 0.6 { 0xFFFF7A2E } else { 0xFFD8401A }, r, 0.05);
            }
            for x in 0..16 {
                p[x] = 0xFFFFE08A;
            }
        }
        LEVER | LEVER_ON => {
            for x in 4..12 {
                p[14 * 16 + x] = 0xFF5C5560;
                p[15 * 16 + x] = 0xFF3A3540;
            }
            let on = id == LEVER_ON;
            for i in 0..7 {
                set(p, if on { 8 + i / 2 } else { 8 - i / 2 }, 13 - i, 0xFF8A5A3A);
            }
            let kx = if on { 11 } else { 5 };
            set(p, kx, 6, if on { 0xFF3DDC97 } else { 0xFFD7262D });
            set(p, kx + 1, 6, if on { 0xFF3DDC97 } else { 0xFFD7262D });
            set(p, kx, 5, if on { 0xFF9AF5CF } else { 0xFFFF7A80 });
            outline(p);
        }
        RUNE | RUNE_LIT => {
            for y in 4..16 {
                for x in 2..14 {
                    p[y * 16 + x] = vary(if id == RUNE_LIT { 0xFF5A3A30 } else { 0xFF48424C }, r, 0.05);
                }
            }
            outline(p);
        }
        CHEST | CHEST_OPEN => {
            let open = id == CHEST_OPEN;
            let top = if open { 9 } else { 5 };
            for y in top..16 {
                for x in 1..15 {
                    p[y * 16 + x] = vary(if y == top { 0xFFB07A50 } else { 0xFF8A5A3A }, r, 0.05);
                }
            }
            for x in 1..15 {
                set(p, x, if open { 11 } else { 9 }, 0xFFE0B040);
            }
            set(p, 7, if open { 12 } else { 10 }, 0xFFFFE08A);
            set(p, 8, if open { 12 } else { 10 }, 0xFFFFE08A);
            if open {
                for x in 1..15 {
                    set(p, x, 4, 0xFF6A4630);
                    set(p, x, 5, 0xFF8A5A3A);
                    set(p, x, 10, 0xFF1A1010);
                }
            }
            outline(p);
        }
        GATE => {
            for y in 0..16usize {
                for x in 0..16usize {
                    let dd = hypot((x as f64 - 7.5) / 7.5, (y as f64 - 8.5) / 7.5);
                    if dd < 1.0 {
                        p[y * 16 + x] = if dd > 0.78 { 0xFF2A2427 } else { vary(if dd < 0.4 { 0xFFFF8A8F } else { 0xFFB3232B }, r, 0.15) };
                    }
                }
            }
        }
        KEY_FRAG => {
            let key = [
                [7, 2], [8, 2], [6, 3], [9, 3], [6, 4], [9, 4], [7, 5], [8, 5], [7, 6], [7, 7], [7, 8], [7, 9], [8, 9], [7, 10], [7, 11],
                [8, 11], [9, 11],
            ];
            for k in key {
                set(p, k[0], k[1], 0xFFC9A8FF);
                set(p, k[0] + 1, k[1], 0xFF8A5AE0);
            }
            outline(p);
        }
        BENCH => {
            for x in 1..15 {
                p[6 * 16 + x] = vary(0xFF9A6A45, r, 0.06);
                p[7 * 16 + x] = vary(0xFF7A5034, r, 0.06);
            }
            for y in 8..16 {
                p[y * 16 + 2] = 0xFF5A3A28;
                p[y * 16 + 3] = 0xFF4A3022;
                p[y * 16 + 12] = 0xFF5A3A28;
                p[y * 16 + 13] = 0xFF4A3022;
            }
            for x in 4..8 {
                p[5 * 16 + x] = 0xFFB9B4BE;
            }
            outline(p);
        }
        ANVIL => {
            for x in 1..15 {
                set(p, x, 6, 0xFF8C8490);
                set(p, x, 7, 0xFF6E6772);
                set(p, x, 8, 0xFF5C5560);
            }
            for y in 9..13 {
                for x in 5..11 {
                    set(p, x, y, 0xFF48424C);
                }
            }
            for x in 3..13 {
                set(p, x, 13, 0xFF5C5560);
                set(p, x, 14, 0xFF3A3540);
            }
            outline(p);
        }
        TORCH => {
            for y in 7..15 {
                p[y * 16 + 7] = 0xFF6A4630;
                p[y * 16 + 8] = 0xFF4A3022;
            }
            set(p, 7, 5, 0xFFFFD27A);
            set(p, 8, 5, 0xFFFFB347);
            set(p, 7, 6, 0xFFFF8A3D);
            set(p, 8, 6, 0xFFFFD27A);
            set(p, 7, 4, 0xFFFF6B3D);
            set(p, 8, 4, 0xFFFFE9B0);
            set(p, 8, 3, 0xFFFF8A3D);
            outline(p);
        }
        THORN => {
            for y in 3..16 {
                set(p, 7, y, 0xFF5F7A3A);
                set(p, 8, y, 0xFF465E2A);
                if y % 3 == 0 {
                    set(p, if y % 2 == 0 { 6 } else { 9 }, y, 0xFFD8D0B0);
                }
            }
            for y in 6..10 {
                set(p, 4, y, 0xFF5F7A3A);
                set(p, 11, y + 2, 0xFF5F7A3A);
            }
            set(p, 5, 9, 0xFF5F7A3A);
            set(p, 10, 11, 0xFF5F7A3A);
            outline(p);
        }
        ROOF => {
            // overlapping clay tiles, each lit along its rounded top
            for y in 0..16usize {
                for x in 0..16usize {
                    let row = y / 4;
                    let off = if row % 2 == 0 { 0 } else { 2 };
                    let lx = (x + off) % 4;
                    let ly = y % 4;
                    let c = if ly == 0 {
                        0xFFC0503E
                    } else if ly == 3 {
                        0xFF4A140F
                    } else if lx == 3 {
                        0xFF5E1A14
                    } else {
                        0xFF8A2A22
                    };
                    p[y * 16 + x] = vary(c, r, 0.05);
                }
            }
        }
        CLOTH => {
            for y in 0..16usize {
                for x in 0..16usize {
                    let mut c = if (x / 4) % 2 == 0 { 0xFF8E1A26 } else { 0xFF6A121C };
                    if y % 5 == 4 {
                        c = 0xFFE0B040; // a sewn band
                    }
                    p[y * 16 + x] = vary(c, r, 0.05);
                }
            }
            for x in (0..16).step_by(3) {
                set(p, x, 2, 0xFFC42E3A);
            }
        }
        BRAZIER | BRAZIER_LIT => {
            // a stone bowl on a short stand (the flame is drawn live)
            for x in 2..14 {
                set(p, x, 7, 0xFF8C8490);
                set(p, x, 8, 0xFF6E6772);
            }
            for x in 3..13 {
                set(p, x, 9, 0xFF5C5560);
            }
            for x in 4..12 {
                set(p, x, 10, 0xFF48424C);
            }
            for y in 11..15 {
                set(p, 7, y, 0xFF5C5560);
                set(p, 8, y, 0xFF3A3540);
            }
            for x in 4..12 {
                set(p, x, 15, 0xFF48424C);
            }
            if id == BRAZIER_LIT {
                for x in 4..12 {
                    set(p, x, 6, if x % 2 == 0 { 0xFFFF8A2E } else { 0xFFFFE08A });
                }
            } else {
                for x in 4..12 {
                    set(p, x, 6, 0xFF2A2427);
                }
            }
            outline(p);
        }
        CRATE => {
            for y in 0..16i32 {
                for x in 0..16i32 {
                    let frame = x < 2 || x > 13 || y < 2 || y > 13;
                    let brace = (x - y).abs() < 2 || (x - (15 - y)).abs() < 1;
                    let c = if frame {
                        0xFF5A3A28
                    } else if brace {
                        0xFF7E5234
                    } else if (y / 4) % 2 == 0 {
                        0xFF9A6A45
                    } else {
                        0xFF8A5A3A
                    };
                    p[(y * 16 + x) as usize] = vary(c, r, 0.05);
                }
            }
            for n in [[1, 1], [14, 1], [1, 14], [14, 14]] {
                set(p, n[0], n[1], 0xFFC9C0B8);
            }
            bevel(p, 1.1, 0.85);
        }
        PLATE => {
            stone(p, r, 0xFF57515C, 0xFF68616E, 0xFF433E48);
            for x in 2..14 {
                set(p, x, 0, 0xFFB0A8BA);
                set(p, x, 1, 0xFF8C8490);
                set(p, x, 2, 0xFF5C5560);
            }
            set(p, 2, 1, 0xFF3A3540);
            set(p, 13, 1, 0xFF3A3540);
        }
        GLYPH..=GLYPH_LAST => {
            for y in 2..16 {
                for x in 3..13 {
                    p[y * 16 + x] = vary(if y < 4 { 0xFF6E6772 } else { 0xFF57515C }, r, 0.05);
                }
            }
            outline(p);
        }
        COAL_ORE => ore(p, r, 0xFF17131A, 0xFF3A3540, false),
        IRON_ORE => ore(p, r, 0xFFC9A27E, 0xFFE6C9A8, false),
        RUBY_ORE => ore(p, r, 0xFFD7262D, 0xFFFF7A80, false),
        BLOOD_ORE => ore(p, r, 0xFF8E1B3A, 0xFFD0506F, true),
        EMBER_ORE => ore(p, r, 0xFFFF6A2A, 0xFFFFC27A, true),
        AETHER_ORE => ore(p, r, 0xFF8A5AE0, 0xFFEADCFF, true),
        STICK => {
            line(p, 3, 13, 12, 4, 0xFF6A4630);
            line(p, 4, 13, 12, 5, 0xFF4A3022);
            outline(p);
        }
        COAL => blob(p, r, 0xFF201B22, 0xFF4A4450, 5),
        GEL => blob(p, r, 0xCCB3232B, 0xEEFF6B6F, 4),
        IRON => ingot(p, material("iron")),
        BLOODSTONE => gem(p, material("blood")),
        EMBERITE => ingot(p, material("ember")),
        AETHERITE => gem(p, material("aether")),
        RUBY => gem(p, material("ruby")),
        SINEW => {
            for i in 0..10 {
                set(p, 3 + i, 8 + (sin(i as f64 * 0.9) * 2.0).round_java() as i32, 0xFFD8C8B0);
            }
            outline(p);
        }
        ARROW => {
            line(p, 2, 13, 12, 3, 0xFF8A5A3A);
            set(p, 12, 3, 0xFFC9C0B8);
            set(p, 13, 2, 0xFFC9C0B8);
            set(p, 12, 2, 0xFFC9C0B8);
            set(p, 13, 3, 0xFF8C8480);
            set(p, 2, 12, 0xFFF4EFEE);
            set(p, 3, 14, 0xFFF4EFEE);
            set(p, 1, 13, 0xFFF4EFEE);
            outline(p);
        }
        WARDEN_SIGIL => {
            gem(p, material("bone"));
            set(p, 8, 6, 0xFF8A1218);
            set(p, 8, 7, 0xFF8A1218);
        }
        GOLEM_CORE => {
            blob(p, r, 0xFF5A3A30, 0xFF8A5A40, 5);
            set(p, 8, 9, 0xFFFFC27A);
            set(p, 7, 9, 0xFFFF6A2A);
            set(p, 8, 8, 0xFFFF6A2A);
        }
        HERALD_EYE => {
            blob(p, r, 0xFF2A1450, 0xFF6E3FD0, 5);
            set(p, 8, 9, 0xFFEADCFF);
            set(p, 7, 9, 0xFFB48CFF);
            set(p, 9, 9, 0xFFB48CFF);
        }
        MAP_CRYPT | MAP_FOUNDRY | MAP_SPIRE => {
            for y in 3..13 {
                for x in 2..14 {
                    p[y * 16 + x] = vary(0xFFE6D6B4, r, 0.04);
                }
            }
            line(p, 4, 10, 8, 6, 0xFF8A6A4A);
            line(p, 8, 6, 11, 8, 0xFF8A6A4A);
            let mark = if id == MAP_CRYPT { 0xFFD7262D } else if id == MAP_FOUNDRY { 0xFFFF6A2A } else { 0xFF8A5AE0 };
            set(p, 10, 7, mark);
            set(p, 12, 9, mark);
            set(p, 11, 8, mark);
            set(p, 12, 7, mark);
            set(p, 10, 9, mark);
            outline(p);
        }
        HEAL_POTION => potion(p, 0xFFD7262D),
        SWIFT_ELIXIR => potion(p, 0xFF4AC8E0),
        STRENGTH_TONIC => potion(p, 0xFFFF8A2E),
        HEART_CRYSTAL => {
            for y in 3..14 {
                for x in 2..14 {
                    let hx = (x as f64 - 7.5) / 5.0;
                    let hy = (y as f64 - 7.0) / 5.0;
                    let f = pow(hx * hx + hy * hy - 0.5, 3.0) - hx * hx * hy * hy * hy * -1.0;
                    if f < 0.0 || (hx.abs() < 0.25 && hy > 0.0 && hy < 0.95 - hx.abs()) {
                        set(p, x, y, if x < 7 && y < 7 { 0xFFFF9AA0 } else { 0xFFD7262D });
                    }
                }
            }
            outline(p);
        }
        FEATHER => {
            for i in 0..10 {
                set(p, 4 + i, 12 - i, 0xFFF4EFEE);
                set(p, 3 + i, 11 - i, 0xFFD8D0D0);
                set(p, 5 + i, 12 - i, 0xFFB8B0B0);
            }
            line(p, 2, 14, 5, 11, 0xFF8A8590);
            outline(p);
        }
        WOOD_PICK => pick(p, material("wood")),
        STONE_PICK => pick(p, material("stone")),
        IRON_PICK => pick(p, material("iron")),
        RUBY_PICK => pick(p, material("ruby")),
        BLOOD_PICK => pick(p, material("blood")),
        EMBER_PICK => pick(p, material("ember")),
        WOOD_SWORD => sword(p, material("wood"), false),
        STONE_SWORD => sword(p, material("stone"), false),
        IRON_SWORD => sword(p, material("iron"), false),
        RUBY_SWORD => sword(p, material("ruby"), false),
        BLOOD_SWORD => sword(p, material("blood"), true),
        EMBER_SWORD => sword(p, material("ember"), true),
        AETHER_SWORD => sword(p, material("aether"), true),
        CRYPT_BLADE => sword(p, material("bone"), true),
        VOID_EDGE => sword(p, material("void"), true),
        MAGMA_MAUL => {
            line(p, 2, 14, 9, 7, 0xFF5A3A28);
            line(p, 3, 14, 10, 7, 0xFF3A261C);
            let m = material("ember");
            for y in 1..9 {
                for x in 8..15 {
                    if (x as f64 - 11.5).abs() + (y as f64 - 5.0).abs() < 5.5 {
                        set(p, x, y, if y < 4 { m[0] } else if (x + y) % 3 == 0 { 0xFFFFE08A } else { m[1] });
                    }
                }
            }
            outline(p);
        }
        WOOD_BOW => bow_art(p, material("wood")),
        BONE_BOW => bow_art(p, material("bone")),
        EMBER_BOW => bow_art(p, material("ember")),
        VOID_BOW => bow_art(p, material("void")),
        IRON_ARMOR => armor_art(p, material("iron")),
        RUBY_ARMOR => armor_art(p, material("ruby")),
        BLOOD_ARMOR => armor_art(p, material("blood")),
        EMBER_ARMOR => armor_art(p, material("ember")),
        AETHER_ARMOR => armor_art(p, material("aether")),
        _ => {}
    }
    pv
}

/// Colours of worn armor (drawn over the player), None = none.
pub fn armor_colors(id: i32) -> Option<[u32; 3]> {
    Some(match id {
        IRON_ARMOR => material("iron"),
        RUBY_ARMOR => material("ruby"),
        BLOOD_ARMOR => material("blood"),
        EMBER_ARMOR => material("ember"),
        AETHER_ARMOR => material("aether"),
        _ => return None,
    })
}

fn sword(p: &mut [u32], m: [u32; 3], fancy: bool) {
    for t in 0..=8i32 {
        set(p, 6 + t, 9 - t, m[0]);
        set(p, 7 + t, 9 - t, m[1]);
        set(p, 6 + t, 10 - t, m[1]);
        if fancy && t > 1 && t < 7 {
            set(p, 7 + t, 8 - t, if t % 2 == 0 { m[0] } else { m[2] });
        }
    }
    set(p, 15, 0, 0);
    let guard = if fancy { 0xFFE0B040 } else { m[2] };
    for g in [[3, 8], [4, 9], [5, 10], [6, 11], [7, 12]] {
        set(p, g[0], g[1], guard);
    }
    if fancy {
        set(p, 2, 7, guard);
        set(p, 8, 13, guard);
    }
    set(p, 4, 11, 0xFF5A3A28);
    set(p, 3, 12, 0xFF6A4630);
    set(p, 2, 13, 0xFF5A3A28);
    set(p, 1, 14, if fancy { 0xFFFF3B44 } else { m[2] });
    outline(p);
}

fn pick(p: &mut [u32], m: [u32; 3]) {
    line(p, 2, 14, 10, 6, 0xFF6A4630);
    line(p, 3, 14, 11, 6, 0xFF4A3022);
    let mut s = -6.0f64;
    while s <= 6.0 {
        let v = (1.0 - (s / 6.0) * (s / 6.0)) * 2.2;
        let x = 10.0 + s * 0.707 + v * 0.707;
        let y = 5.0 + s * 0.707 - v * 0.707;
        let c = if s.abs() > 4.6 {
            m[2]
        } else if s < 0.0 {
            m[0]
        } else {
            m[1]
        };
        set(p, x.round_java() as i32, y.round_java() as i32, c);
        set(p, (x + 0.5).round_java() as i32, (y + 0.5).round_java() as i32, m[1]);
        s += 0.25;
    }
    outline(p);
}

fn bow_art(p: &mut [u32], m: [u32; 3]) {
    let mut a = -1.25f64;
    while a <= 1.25 {
        let x = (7.0 + cos(a) * 6.0 - 3.0).round_java() as i32;
        let y = (8.0 + sin(a) * 7.0).round_java() as i32;
        set(p, x + 2, y, m[1]);
        set(p, x + 3, y, if a.abs() > 1.0 { m[2] } else { m[0] });
        a += 0.05;
    }
    for y in 1..16 {
        set(p, 5, y, 0xFFE8E0D0);
    }
    outline(p);
}

fn armor_art(p: &mut [u32], m: [u32; 3]) {
    for y in 3..15 {
        for x in 2..14 {
            let sleeve = y < 8 && (x < 4 || x > 11);
            let body = (4..=11).contains(&x);
            let neck = y < 5 && (6..=9).contains(&x);
            if (sleeve || body) && !neck {
                set(p, x, y, if x < 7 && y < 8 { m[0] } else if y == 9 { m[2] } else { m[1] });
            }
        }
    }
    outline(p);
}

fn potion(p: &mut [u32], liquid: u32) {
    for y in 6..15 {
        for x in 4..12 {
            let dd = hypot((x as f64 - 7.5) / 4.0, (y as f64 - 10.5) / 4.2);
            if dd < 1.0 {
                set(p, x, y, if y < 8 { 0xFFDDE8EE } else if x < 7 && y < 11 { shade(liquid, 1.4) } else { liquid });
            }
        }
    }
    for y in 2..6 {
        set(p, 7, y, 0xFFDDE8EE);
        set(p, 8, y, 0xFFB8C8D0);
    }
    set(p, 7, 2, 0xFF8A5A3A);
    set(p, 8, 2, 0xFF8A5A3A);
    outline(p);
}

fn gem(p: &mut [u32], m: [u32; 3]) {
    let g: [[usize; 2]; 32] = [
        [8, 3], [7, 4], [8, 4], [9, 4], [6, 5], [7, 5], [8, 5], [9, 5], [10, 5], [5, 6], [6, 6], [7, 6], [8, 6], [9, 6], [10, 6], [11, 6],
        [5, 7], [6, 7], [7, 7], [8, 7], [9, 7], [10, 7], [11, 7], [6, 8], [7, 8], [8, 8], [9, 8], [10, 8], [7, 9], [8, 9], [9, 9], [8, 10],
    ];
    for g in g {
        p[g[1] * 16 + g[0]] = if g[1] < 6 { m[0] } else if g[0] < 8 { m[1] } else { m[2] };
    }
    p[5 * 16 + 7] = 0xFFFFFFFF;
    outline(p);
}

fn ingot(p: &mut [u32], m: [u32; 3]) {
    for y in 6..11i32 {
        let mut x = 3 + (10 - y) / 2;
        while x < 13 - (10 - y) / 2 {
            p[(y * 16 + x) as usize] = if y == 6 {
                m[0]
            } else if y < 9 {
                m[1]
            } else {
                m[2]
            };
            x += 1;
        }
    }
    outline(p);
}

fn bark(p: &mut [u32], r: &mut SplittableRandom, cut: bool) {
    for y in 0..16i32 {
        for x in 0..16i32 {
            let wave = (sin((y + x * 3) as f64 * 0.7) * 0.6).round_java() as i32;
            let groove = (x + wave) % 5 == 2;
            let mut color = if groove { 0xFF2E1D16 } else { 0xFF4E3324 };
            if x < 3 {
                color = if groove { 0xFF3A261C } else { 0xFF66432E };
            } else if x > 12 {
                color = if groove { 0xFF22160F } else { 0xFF3A261B };
            }
            p[(y * 16 + x) as usize] = vary(color, r, 0.05);
        }
    }
    if cut {
        for x in 0..16 {
            p[x] = 0xFF8A6446;
            p[15 * 16 + x] = 0xFF2E1D16;
        }
    }
}

fn topped(p: &mut [u32], r: &mut SplittableRandom, top: u32, under: u32) {
    dirt(p, r);
    for x in 0..16usize {
        let depth = 3 + if r.next_double() < 0.4 { 1 } else { 0 } + if x % 5 == 2 { 1 } else { 0 };
        for y in 0..depth {
            p[y * 16 + x] = vary(if y == 0 { top } else { under }, r, 0.10);
        }
    }
}

fn dirt(p: &mut [u32], r: &mut SplittableRandom) {
    for i in 0..256 {
        let v = r.next_double();
        p[i] = vary(if v < 0.12 { 0xFF3C261C } else if v < 0.2 { 0xFF6E4A34 } else { 0xFF543627 }, r, 0.06);
    }
    // darker clumps
    for _ in 0..3 {
        let cx = r.next_int(16);
        let cy = r.next_int(16);
        for _ in 0..6 {
            let x = (cx + r.next_int_range(-1, 2)) & 15;
            let y = (cy + r.next_int_range(-1, 2)) & 15;
            set(p, x, y, 0xFF422A1F);
        }
    }
    // pebbles with a lit top
    for _ in 0..3 {
        let cx = r.next_int(14);
        let cy = r.next_int(14);
        set(p, cx, cy, 0xFF8A8590);
        set(p, cx + 1, cy, 0xFF6E6772);
        set(p, cx, cy + 1, 0xFF5C5560);
        set(p, cx + 1, cy + 1, 0xFF3A3540);
    }
    // a thin root
    if r.next_boolean() {
        let mut x = r.next_int(16);
        let mut y = 0;
        while y < 6 + r.next_int(6) {
            x = (x + r.next_int_range(-1, 2)) & 15;
            set(p, x, y, 0xFF2E1D16);
            y += 1;
        }
    }
    bevel(p, 1.08, 0.88);
}

/// Light from the top left: a lighter top row/left column, a darker bottom row/right column.
fn bevel(p: &mut [u32], light: f64, dark: f64) {
    for i in 0..16 {
        if p[i] >> 24 != 0 {
            p[i] = shade(p[i], light);
        }
        if p[i * 16] >> 24 != 0 {
            p[i * 16] = shade(p[i * 16], (light + 1.0) / 2.0);
        }
        if p[15 * 16 + i] >> 24 != 0 {
            p[15 * 16 + i] = shade(p[15 * 16 + i], dark);
        }
        if p[i * 16 + 15] >> 24 != 0 {
            p[i * 16 + 15] = shade(p[i * 16 + 15], (dark + 1.0) / 2.0);
        }
    }
}

fn stone(p: &mut [u32], r: &mut SplittableRandom, base: u32, light: u32, dark: u32) {
    for i in 0..256 {
        p[i] = vary(base, r, 0.05);
    }
    // rounded rocks, lit on their upper left, shadowed below right
    for _ in 0..4 {
        let cx = r.next_int(16);
        let cy = r.next_int(16);
        let rx = 2.5 + r.next_double() * 2.5;
        let ry = 1.8 + r.next_double() * 1.8;
        for dy in -5..=5i32 {
            for dx in -6..=6i32 {
                let e = (dx * dx) as f64 / (rx * rx) + (dy * dy) as f64 / (ry * ry);
                if e > 1.0 {
                    continue;
                }
                let x = (cx + dx) & 15;
                let y = (cy + dy) & 15;
                let mut c = mix_argb(base, light, 0.45);
                if e > 0.6 && dx + dy < 0 {
                    c = light;
                } else if e > 0.6 && dx + dy > 0 {
                    c = dark;
                }
                p[(y * 16 + x) as usize] = vary(c, r, 0.03);
            }
        }
    }
    // hairline cracks
    for _ in 0..2 {
        let mut x = r.next_int(16);
        let mut y = r.next_int(16);
        let mut i = 0;
        while i < 4 + r.next_int(3) {
            x = (x + r.next_int_range(-1, 2)) & 15;
            y = (y + 1) & 15;
            p[(y * 16 + x) as usize] = shade(dark, 0.75);
            i += 1;
        }
    }
    bevel(p, 1.06, 0.9);
}

fn mix_argb(a: u32, b: u32, t: f64) -> u32 {
    let ch = |s: u32| -> i32 { (((a >> s) & 0xFF) as f64 * (1.0 - t) + ((b >> s) & 0xFF) as f64 * t) as i32 };
    0xFF00_0000 | ((ch(16) as u32) << 16) | ((ch(8) as u32) << 8) | ch(0) as u32
}

fn bricks(p: &mut [u32], r: &mut SplittableRandom, top: u32, face: u32, mortar: u32) {
    for y in 0..16usize {
        for x in 0..16usize {
            let off = if (y / 4) % 2 == 0 { 0 } else { 4 };
            let m = y % 4 == 3 || (x + off) % 8 == 7;
            let left_edge = (x + off) % 8 == 0;
            let low_edge = y % 4 == 2;
            let c = if m {
                mortar
            } else if y % 4 == 0 {
                top
            } else if left_edge {
                mix_argb(face, top, 0.5)
            } else if low_edge {
                shade(face, 0.85)
            } else {
                face
            };
            p[y * 16 + x] = vary(c, r, 0.05);
        }
    }
    // chipped corners and moss/soot specks
    for _ in 0..4 {
        let x = r.next_int(16);
        let y = r.next_int(16);
        set(p, x, y, shade(face, 0.7));
    }
}

fn planks(p: &mut [u32], r: &mut SplittableRandom) {
    for y in 0..16usize {
        for x in 0..16usize {
            let board = y / 4;
            let seam = y % 4 == 3 || (x + board * 5) % 16 == 0;
            p[y * 16 + x] = vary(if seam { 0xFF4A3022 } else if board % 2 == 0 { 0xFF8A5A3A } else { 0xFF7E5234 }, r, 0.05);
        }
    }
}

fn ore(p: &mut [u32], r: &mut SplittableRandom, dark: u32, light: u32, deep: bool) {
    if deep {
        stone(p, r, 0xFF34303A, 0xFF433E4A, 0xFF25222A);
    } else {
        stone(p, r, 0xFF57515C, 0xFF68616E, 0xFF433E48);
    }
    for _ in 0..(if deep { 5 } else { 4 }) {
        let cx = 2 + r.next_int(11);
        let cy = 2 + r.next_int(11);
        // a little vein: dark rim, coloured body, one bright glint
        for dy in -1..=2i32 {
            for dx in -1..=2i32 {
                let body = (0..=1).contains(&dx) && (0..=1).contains(&dy);
                if !body && (dx as f64 - 0.5).abs() + (dy as f64 - 0.5).abs() < 2.2 {
                    set(p, cx + dx, cy + dy, shade(dark, 0.55));
                }
            }
        }
        set(p, cx, cy, light);
        set(p, cx + 1, cy, dark);
        set(p, cx, cy + 1, dark);
        set(p, cx + 1, cy + 1, shade(dark, 0.8));
        if r.next_double() < 0.6 {
            set(p, cx, cy, 0xFFFFFFFF);
            set(p, cx + 1, cy, light);
        }
    }
}

fn blob(p: &mut [u32], r: &mut SplittableRandom, base: u32, light: u32, radius: i32) {
    for y in 0..16usize {
        for x in 0..16usize {
            let dd = hypot((x as f64 - 8.0) / 1.15, y as f64 - 9.0);
            if dd < radius as f64 + r.next_double() * 0.8 {
                p[y * 16 + x] = if x < 8 && y < 8 { light } else { vary(base, r, 0.08) };
            }
        }
    }
    outline(p);
}

fn line(p: &mut [u32], x0: i32, y0: i32, x1: i32, y1: i32, color: u32) {
    let n = (x1 - x0).abs().max((y1 - y0).abs());
    for i in 0..=n {
        set(p, x0 + (x1 - x0) * i / n.max(1), y0 + (y1 - y0) * i / n.max(1), color);
    }
}

fn set(p: &mut [u32], x: i32, y: i32, color: u32) {
    if (0..16).contains(&x) && (0..16).contains(&y) {
        p[(y * 16 + x) as usize] = color;
    }
}

fn outline(p: &mut [u32]) {
    let copy = p.to_vec();
    for y in 0..16i32 {
        for x in 0..16i32 {
            if copy[(y * 16 + x) as usize] >> 24 != 0 {
                continue;
            }
            let mut edge = false;
            for dd in [[1, 0], [-1, 0], [0, 1], [0, -1]] {
                let (nx, ny) = (x + dd[0], y + dd[1]);
                if (0..16).contains(&nx) && (0..16).contains(&ny) && (copy[(ny * 16 + nx) as usize] >> 24) > 0x80 {
                    edge = true;
                }
            }
            if edge {
                p[(y * 16 + x) as usize] = 0xFF120D0E;
            }
        }
    }
}

fn vary(argb: u32, r: &mut SplittableRandom, amount: f64) -> u32 {
    shade(argb, 1.0 + (r.next_double() * 2.0 - 1.0) * amount)
}

pub fn shade(argb: u32, f: f64) -> u32 {
    let a = argb >> 24;
    let red = clamp((((argb >> 16) & 0xFF) as f64 * f) as i32, 0, 255) as u32;
    let g = clamp((((argb >> 8) & 0xFF) as f64 * f) as i32, 0, 255) as u32;
    let b = clamp(((argb & 0xFF) as f64 * f) as i32, 0, 255) as u32;
    (a << 24) | (red << 16) | (g << 8) | b
}

fn clamp(v: i32, lo: i32, hi: i32) -> i32 {
    lo.max(hi.min(v))
}

fn image(px: Vec<u32>) -> Image {
    Image::from_argb(16, 16, px)
}

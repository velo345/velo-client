// Generated from AuraEffects.java by gate/ui/j2r/J2R.java (gate/ui/effects.sh) - do not edit.
use super::java::*;
pub use super::hand::aura::*;

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum Kind {
    #[default]
    ORBIT,
    EMBER,
    FROST,
    VOID,
    STORM,
    MATRIX,
    INFERNO,
    BLOOM,
    HEART,
    AURORA,
    HOLOGRAM,
    FESTIVE,
    SERAPH,
    SAKURA,
    GALAXY,
    CRYSTAL,
    SOUL,
    BUTTERFLY,
    BASS,
    FIREWORK,
    DRAGON,
    RIBBON,
    RAIN,
    KOI,
    BLADES,
    LANTERN,
    CHRONO,
    PYJAMA,
    LUCKY,
    PAYDAY,
    COSMOS,
    RUNES,
    TOXIC,
    STACKER,
    SATELLITE,
    DOMINOES,
    ISLES,
    BEES,
    COASTER,
    LIBRARY,
    HEARTS,
    BUBBLES,
    REEF,
    BLAZE,
    SNOWFLAKES,
    GEMS,
    WYRM,
    ARMORY,
    MONARCHS,
    IMPERIAL,
    JUKEBOX,
    LEVELUP,
    WILDFIRE,
    RIPTIDE,
    OVERGROWTH,
    VOLTAGE,
    SPIRITFIRE,
    CRESCENT,
    CYCLONE,
    SHADE,
    FROSTBITE,
    STARBURST,
    BLACKHOLE,
    PLANETS,
    NEBULA,
    NIGHTWING,
    JELLYFISH,
    UFO,
    GLITCH,
    GHOSTS,
    ARCADE,
    TEMPEST,
}
impl Kind {
    pub const VALUES: [Kind; 72] = [Kind::ORBIT, Kind::EMBER, Kind::FROST, Kind::VOID, Kind::STORM, Kind::MATRIX, Kind::INFERNO, Kind::BLOOM, Kind::HEART, Kind::AURORA, Kind::HOLOGRAM, Kind::FESTIVE, Kind::SERAPH, Kind::SAKURA, Kind::GALAXY, Kind::CRYSTAL, Kind::SOUL, Kind::BUTTERFLY, Kind::BASS, Kind::FIREWORK, Kind::DRAGON, Kind::RIBBON, Kind::RAIN, Kind::KOI, Kind::BLADES, Kind::LANTERN, Kind::CHRONO, Kind::PYJAMA, Kind::LUCKY, Kind::PAYDAY, Kind::COSMOS, Kind::RUNES, Kind::TOXIC, Kind::STACKER, Kind::SATELLITE, Kind::DOMINOES, Kind::ISLES, Kind::BEES, Kind::COASTER, Kind::LIBRARY, Kind::HEARTS, Kind::BUBBLES, Kind::REEF, Kind::BLAZE, Kind::SNOWFLAKES, Kind::GEMS, Kind::WYRM, Kind::ARMORY, Kind::MONARCHS, Kind::IMPERIAL, Kind::JUKEBOX, Kind::LEVELUP, Kind::WILDFIRE, Kind::RIPTIDE, Kind::OVERGROWTH, Kind::VOLTAGE, Kind::SPIRITFIRE, Kind::CRESCENT, Kind::CYCLONE, Kind::SHADE, Kind::FROSTBITE, Kind::STARBURST, Kind::BLACKHOLE, Kind::PLANETS, Kind::NEBULA, Kind::NIGHTWING, Kind::JELLYFISH, Kind::UFO, Kind::GLITCH, Kind::GHOSTS, Kind::ARCADE, Kind::TEMPEST, ];
}
pub const GLOW: i32 = (0i32);
pub const STAR: i32 = (1i32);
pub const DISC: i32 = (2i32);
pub const HEART: i32 = (3i32);
pub const LEAF: i32 = (4i32);
pub const HALO: i32 = (5i32);
pub const SMOKE: i32 = (6i32);
pub const FEATHER: i32 = (7i32);
pub const PETAL: i32 = (8i32);
pub const SHARD: i32 = (9i32);
pub const FLAME: i32 = (10i32);
pub const SPARKLE: i32 = (11i32);
pub const TAIJI: i32 = (12i32);
pub const KOI: i32 = (13i32);
pub const BLADE: i32 = (14i32);
pub const LANTERN: i32 = (15i32);
pub const GEAR: i32 = (16i32);
pub const LILY: i32 = (17i32);
pub const DIAL: i32 = (18i32);
pub const PIXEL: i32 = (19i32);
pub const SLASH: i32 = (20i32);
pub const GHOST: i32 = (21i32);
pub const BURST: i32 = (22i32);
pub const CRACKS: i32 = (23i32);
pub const TOMB: i32 = (24i32);
pub const COIN: i32 = (25i32);
pub const BIRD_WING: i32 = (26i32);
pub const MOON: i32 = (27i32);
pub const SNOOZE: i32 = (28i32);
pub const PIXEL_SHAPES: i32 = (40i32);
pub const BLOCK: i32 = (40i32);
pub const PSPARK: i32 = (41i32);
pub const BILL: i32 = (42i32);
pub const CASH_FACE: i32 = (43i32);
pub const RUNE: i32 = (47i32);
pub const RUNE_FACE: i32 = (53i32);
pub const SLIME_FACE: i32 = (57i32);
pub const DRIP: i32 = (58i32);
pub const SPLAT: i32 = (59i32);
pub const BILL_TINT: i32 = (60i32);
pub const MINI_SHAPES: i32 = (100i32);
pub const M_WHITE: i32 = (100i32);
pub const M_SCALES: i32 = (101i32);
pub const M_WING: i32 = (102i32);
pub const M_BATWING: i32 = (103i32);
pub const M_LUCKY: i32 = (104i32);
pub const M_BOOKS: i32 = (111i32);
pub const M_JUKE: i32 = (113i32);
pub const M_RAILS: i32 = (115i32);
pub const M_FLOWER: i32 = (116i32);
pub const M_CORAL: i32 = (121i32);
pub const M_KELP: i32 = (126i32);
pub const M_ITEM: i32 = (128i32);
pub const ITEMS: i32 = (7i32);
pub const M_AIR: i32 = (142i32);
pub const M_NOTE: i32 = (146i32);
pub const M_ORB: i32 = (147i32);
pub const M_SMOKE: i32 = (150i32);
pub const M_SGA: i32 = (158i32);
pub const M_BUBBLE: i32 = (164i32);
pub const M_NECTAR: i32 = (165i32);
thread_local!(pub static BLAZE_HEAD: Arr<i32> = Arr::of(vec![(166i32), (167i32), (168i32), (169i32), (170i32), (171i32)]));
thread_local!(pub static BLAZE_ROD: Arr<i32> = Arr::of(vec![(172i32), (173i32), (174i32), (175i32), (176i32), (177i32)]));
thread_local!(pub static BEE_BODY: Arr<i32> = Arr::of(vec![(178i32), (179i32), (180i32), (181i32), (182i32), (183i32)]));
thread_local!(pub static BEE_STING: Arr<i32> = Arr::of(vec![(-1i32), (184i32), (184i32), (-1i32), (-1i32), (-1i32)]));
thread_local!(pub static BEE_FEELER: Arr<i32> = Arr::of(vec![(-1i32), (185i32), (186i32), (-1i32), (-1i32), (-1i32)]));
thread_local!(pub static BEE_WING_R: Arr<i32> = Arr::of(vec![(-1i32), (-1i32), (-1i32), (-1i32), (187i32), (188i32)]));
thread_local!(pub static BEE_WING_L: Arr<i32> = Arr::of(vec![(-1i32), (-1i32), (-1i32), (-1i32), (189i32), (190i32)]));
thread_local!(pub static BEE_LEGS_0: Arr<i32> = Arr::of(vec![(191i32), (-1i32), (-1i32), (191i32), (-1i32), (-1i32)]));
thread_local!(pub static BEE_LEGS_1: Arr<i32> = Arr::of(vec![(192i32), (-1i32), (-1i32), (192i32), (-1i32), (-1i32)]));
thread_local!(pub static BEE_LEGS_2: Arr<i32> = Arr::of(vec![(192i32), (-1i32), (-1i32), (192i32), (-1i32), (-1i32)]));
thread_local!(pub static CART_FLOOR: Arr<i32> = Arr::of(vec![(193i32), (194i32), (194i32), (195i32), (196i32), (197i32)]));
thread_local!(pub static CART_WALL: Arr<i32> = Arr::of(vec![(198i32), (199i32), (200i32), (201i32), (202i32), (-1i32)]));
thread_local!(pub static BOOK_LID_L: Arr<i32> = Arr::of(vec![(203i32), (-1i32), (-1i32), (204i32), (-1i32), (-1i32)]));
thread_local!(pub static BOOK_LID_R: Arr<i32> = Arr::of(vec![(205i32), (-1i32), (-1i32), (206i32), (-1i32), (-1i32)]));
thread_local!(pub static BOOK_SEAM: Arr<i32> = Arr::of(vec![(207i32), (-1i32), (-1i32), (208i32), (-1i32), (-1i32)]));
thread_local!(pub static BOOK_PAGES_L: Arr<i32> = Arr::of(vec![(209i32), (210i32), (211i32), (212i32), (213i32), (213i32)]));
thread_local!(pub static BOOK_PAGES_R: Arr<i32> = Arr::of(vec![(214i32), (210i32), (211i32), (215i32), (213i32), (213i32)]));
thread_local!(pub static BOOK_FLIP: Arr<i32> = Arr::of(vec![(209i32), (-1i32), (-1i32), (212i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_BODY_0: Arr<i32> = Arr::of(vec![(216i32), (217i32), (218i32), (219i32), (220i32), (221i32)]));
thread_local!(pub static FISH_TAIL_0: Arr<i32> = Arr::of(vec![(-1i32), (222i32), (223i32), (-1i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_FIN_R_0: Arr<i32> = Arr::of(vec![(224i32), (-1i32), (-1i32), (225i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_FIN_L_0: Arr<i32> = Arr::of(vec![(225i32), (-1i32), (-1i32), (224i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_FIN_T_0: Arr<i32> = Arr::of(vec![(-1i32), (226i32), (227i32), (-1i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_BODY_1: Arr<i32> = Arr::of(vec![(228i32), (229i32), (230i32), (231i32), (232i32), (233i32)]));
thread_local!(pub static FISH_TAIL_1: Arr<i32> = Arr::of(vec![(-1i32), (234i32), (235i32), (-1i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_FIN_R_1: Arr<i32> = Arr::of(vec![(236i32), (-1i32), (-1i32), (237i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_FIN_L_1: Arr<i32> = Arr::of(vec![(237i32), (-1i32), (-1i32), (236i32), (-1i32), (-1i32)]));
thread_local!(pub static FISH_FIN_T_1: Arr<i32> = Arr::of(vec![(-1i32), (238i32), (239i32), (-1i32), (-1i32), (-1i32)]));
thread_local!(pub static ITEM_DYED: Arr<Arr<i32>> = Arr::of(vec![Arr::of(vec![(24014446i32), (24014446i32), (24014446i32), (24014446i32), (22501207i32), (24014446i32), (22501207i32), (24014446i32), (22501207i32), (24014446i32), (22501207i32), (22501207i32), (22501207i32), (22501207i32), (22501207i32), (22501207i32), (24014446i32), (24014446i32), (22501207i32), (24014446i32), (22501207i32), (24014446i32), (22501207i32), (24014446i32), (24014446i32), (24014446i32), (22501207i32), (22501207i32), (22501207i32), (22501207i32), (22501207i32), (22501207i32)]), Arr::of(vec![(24935548i32), (24935548i32), (24935548i32), (24935548i32), (22567000i32), (24935548i32), (22567000i32), (24935548i32), (22567000i32), (24935548i32), (22567000i32), (24935548i32), (22567000i32), (22567000i32), (24935548i32), (24935548i32), (24935548i32), (24935548i32), (24935548i32), (24935548i32), (22567000i32), (24935548i32), (22567000i32), (24935548i32), (22567000i32), (22567000i32), (22567000i32), (22567000i32)]), Arr::of(vec![(26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (26580373i32), (26580373i32), (26580373i32), (24146032i32), (26580373i32), (24146032i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (26580373i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (24146032i32), (26580373i32), (24146032i32)]), Arr::of(vec![(2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (1118481i32), (1118481i32), (1118481i32), (1118481i32), (1118481i32), (2171169i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32)]), Arr::of(vec![(2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (1118481i32), (1118481i32), (1118481i32), (1118481i32), (1118481i32), (2171169i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32)]), Arr::of(vec![(2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (2171169i32), (1118481i32), (1118481i32), (1118481i32), (1118481i32), (1118481i32), (2171169i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32), (1118481i32), (2171169i32)]), Arr::of(vec![(21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (18290455i32), (4797973i32), (18290455i32), (4797973i32), (18290455i32), (21185347i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (21185347i32), (18290455i32), (18290455i32), (21185347i32), (18290455i32), (18290455i32), (2629131i32), (18290455i32), (2629131i32), (18290455i32), (18290455i32), (21185347i32), (18290455i32), (21185347i32), (4797973i32), (21185347i32), (4797973i32), (21185347i32), (21185347i32), (18290455i32), (21185347i32), (21185347i32), (18290455i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (21185347i32), (18290455i32), (21185347i32), (2629131i32), (21185347i32), (2629131i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (18290455i32), (21185347i32), (18290455i32)])]));
thread_local!(pub static ITEM_EDGES: Arr<Arr<i32>> = Arr::of(vec![Arr::of(vec![(2244i32), (1143418i32), (3233i32), (1143418i32), (3393i32), (1143418i32), (4225i32), (1143418i32), (4449i32), (1334867i32), (5217i32), (1143418i32), (5505i32), (1334867i32), (7233i32), (1143418i32), (7585i32), (1334867i32), (43073i32), (1143418i32), (43425i32), (1334867i32), (45153i32), (1334867i32), (45441i32), (1334867i32), (46209i32), (1334867i32), (46433i32), (1334867i32), (47270i32), (1334867i32), (67812i32), (1143418i32), (68770i32), (1143418i32), (68962i32), (1334867i32), (69761i32), (1143418i32), (70049i32), (1334867i32), (70753i32), (1143418i32), (71105i32), (1334867i32), (71745i32), (1143418i32), (107585i32), (1143418i32), (108641i32), (1143418i32), (108993i32), (1334867i32), (109697i32), (1334867i32), (109985i32), (1334867i32), (110754i32), (1334867i32), (110946i32), (1334867i32), (111844i32), (1334867i32)]), Arr::of(vec![(2244i32), (21248i32), (3233i32), (21248i32), (3393i32), (21248i32), (4225i32), (21248i32), (4449i32), (11520i32), (5217i32), (21248i32), (5505i32), (11520i32), (43105i32), (21248i32), (43393i32), (11520i32), (44161i32), (21248i32), (44385i32), (11520i32), (45217i32), (21248i32), (45377i32), (11520i32), (46276i32), (11520i32), (68774i32), (21248i32), (69761i32), (21248i32), (69985i32), (21248i32), (70753i32), (21248i32), (71041i32), (21248i32), (71745i32), (21248i32), (72097i32), (11520i32), (107585i32), (21248i32), (107937i32), (11520i32), (108641i32), (21248i32), (108929i32), (11520i32), (109697i32), (11520i32), (109921i32), (11520i32), (110758i32), (11520i32)]), Arr::of(vec![(2341i32), (7294891i32), (3329i32), (7294891i32), (4321i32), (7294891i32), (5313i32), (7294891i32), (6305i32), (7294891i32), (7297i32), (7294891i32), (8289i32), (7294891i32), (9281i32), (7294891i32), (39329i32), (5519754i32), (40321i32), (5519754i32), (41313i32), (5519754i32), (42305i32), (5519754i32), (43297i32), (5519754i32), (44289i32), (5519754i32), (45121i32), (5519754i32), (45281i32), (5519754i32), (46177i32), (5519754i32), (46273i32), (7294891i32), (47234i32), (7294891i32), (67873i32), (7294891i32), (67907i32), (5519754i32), (68865i32), (7294891i32), (69025i32), (5519754i32), (69857i32), (7294891i32), (70081i32), (7294891i32), (70849i32), (7294891i32), (71841i32), (7294891i32), (72833i32), (7294891i32), (73825i32), (7294891i32), (74817i32), (7294891i32), (103873i32), (7294891i32), (104865i32), (7294891i32), (105857i32), (5519754i32), (106849i32), (5519754i32), (107841i32), (5519754i32), (108833i32), (5519754i32), (109825i32), (5519754i32), (110817i32), (5519754i32), (111681i32), (7294891i32), (111716i32), (5519754i32)]), Arr::of(vec![(3237i32), (2171169i32), (4163i32), (2171169i32), (4419i32), (2171169i32), (5153i32), (2171169i32), (5537i32), (2171169i32), (6145i32), (2171169i32), (6593i32), (2171169i32), (41985i32), (2171169i32), (42433i32), (2171169i32), (43041i32), (1118481i32), (43425i32), (1118481i32), (44099i32), (1118481i32), (44355i32), (1118481i32), (45221i32), (1118481i32), (65732i32), (2171169i32), (66721i32), (2171169i32), (66881i32), (1118481i32), (67713i32), (2171169i32), (67937i32), (1118481i32), (70753i32), (2171169i32), (71041i32), (1118481i32), (107617i32), (2171169i32), (107905i32), (1118481i32), (110721i32), (2171169i32), (110945i32), (1118481i32), (111777i32), (2171169i32), (111937i32), (1118481i32), (112836i32), (2171169i32)]), Arr::of(vec![(3237i32), (2171169i32), (4163i32), (2171169i32), (4419i32), (2171169i32), (5153i32), (2171169i32), (5537i32), (2171169i32), (6145i32), (2171169i32), (6593i32), (2171169i32), (41985i32), (2171169i32), (42433i32), (2171169i32), (43041i32), (1118481i32), (43425i32), (1118481i32), (44099i32), (1118481i32), (44355i32), (1118481i32), (45221i32), (1118481i32), (65732i32), (2171169i32), (66721i32), (2171169i32), (66881i32), (1118481i32), (67713i32), (2171169i32), (67937i32), (1118481i32), (70753i32), (2171169i32), (71041i32), (1118481i32), (107617i32), (2171169i32), (107905i32), (1118481i32), (110721i32), (2171169i32), (110945i32), (1118481i32), (111777i32), (2171169i32), (111937i32), (1118481i32), (112836i32), (2171169i32)]), Arr::of(vec![(3237i32), (2171169i32), (4163i32), (2171169i32), (4419i32), (2171169i32), (5153i32), (2171169i32), (5537i32), (2171169i32), (6145i32), (2171169i32), (6593i32), (2171169i32), (41985i32), (2171169i32), (42433i32), (2171169i32), (43041i32), (1118481i32), (43425i32), (1118481i32), (44099i32), (1118481i32), (44355i32), (1118481i32), (45221i32), (1118481i32), (65732i32), (2171169i32), (66721i32), (2171169i32), (66881i32), (1118481i32), (67713i32), (2171169i32), (67937i32), (1118481i32), (70753i32), (2171169i32), (71041i32), (1118481i32), (107617i32), (2171169i32), (107905i32), (1118481i32), (110721i32), (2171169i32), (110945i32), (1118481i32), (111777i32), (2171169i32), (111937i32), (1118481i32), (112836i32), (2171169i32)]), Arr::of(vec![(419i32), (4473924i32), (1409i32), (4473924i32), (2401i32), (4473924i32), (3393i32), (4473924i32), (4385i32), (4473924i32), (5377i32), (4473924i32), (6210i32), (4473924i32), (6369i32), (4473924i32), (7297i32), (4473924i32), (7361i32), (4473924i32), (8353i32), (1579032i32), (11361i32), (4797973i32), (11521i32), (1579032i32), (12353i32), (4797973i32), (12577i32), (1579032i32), (13314i32), (4473924i32), (35297i32), (1579032i32), (36289i32), (1579032i32), (37281i32), (1579032i32), (38273i32), (1579032i32), (39265i32), (1579032i32), (40001i32), (4473924i32), (40257i32), (1579032i32), (41249i32), (1579032i32), (42081i32), (4473924i32), (42241i32), (1579032i32), (44193i32), (1579032i32), (45185i32), (2629131i32), (45250i32), (1579032i32), (46177i32), (2629131i32), (46338i32), (1579032i32), (48131i32), (1579032i32), (65954i32), (4473924i32), (66017i32), (1579032i32), (67778i32), (4473924i32), (67969i32), (4797973i32), (68866i32), (4473924i32), (68961i32), (4797973i32), (69953i32), (4473924i32), (71905i32), (4473924i32), (72065i32), (1579032i32), (72897i32), (4473924i32), (73889i32), (4473924i32), (74145i32), (1579032i32), (74881i32), (4473924i32), (75873i32), (4473924i32), (76865i32), (4473924i32), (77857i32), (4473924i32), (78849i32), (4473924i32), (100802i32), (1579032i32), (101569i32), (4473924i32), (101793i32), (2629131i32), (102625i32), (4473924i32), (102785i32), (2629131i32), (105793i32), (1579032i32), (106785i32), (1579032i32), (106849i32), (1579032i32), (107777i32), (1579032i32), (107906i32), (1579032i32), (108769i32), (1579032i32), (109761i32), (1579032i32), (110753i32), (1579032i32), (111745i32), (1579032i32), (112737i32), (1579032i32), (113665i32), (4473924i32), (113698i32), (1579032i32)])]));
pub const ANIM_CELLS: i32 = (140i32);
pub const A_FLAME: i32 = (0i32);
pub const A_DROP: i32 = (16i32);
pub const A_BOLT: i32 = (17i32);
pub const A_SPARK: i32 = (35i32);
pub const A_PUFF: i32 = (40i32);
pub const A_GUST: i32 = (44i32);
pub const A_TENDRIL: i32 = (68i32);
pub const A_EYES: i32 = (76i32);
pub const A_BURST: i32 = (79i32);
pub const A_PETAL: i32 = (100i32);
pub const A_BEAM: i32 = (101i32);
pub const K_PILLAR: i32 = (105i32);
pub const K_RAY: i32 = (115i32);
pub const K_PETAL: i32 = (117i32);
pub const K_LAVA: i32 = (120i32);
pub const K_SHELL: i32 = (122i32);
pub const A_WAVE: i32 = (132i32);
pub const A_PLANT: i32 = (148i32);
pub const A_WISP: i32 = (172i32);
pub const A_SLASH: i32 = (181i32);
pub const A_CRYSTAL: i32 = (229i32);
pub const A_HOLE: i32 = (237i32);
pub const A_GLOBE: i32 = (245i32);
pub const A_SPIRAL: i32 = (285i32);
pub const A_COMET: i32 = (293i32);
pub const A_BAT: i32 = (297i32);
pub const A_JELLY: i32 = (303i32);
pub const A_SAUCER: i32 = (311i32);
pub const A_GLITCH: i32 = (317i32);
pub const A_GHOST: i32 = (325i32);
pub const A_CRITTER: i32 = (338i32);
pub const A_SHIP: i32 = (348i32);
pub const A_HEART: i32 = (351i32);
pub const K_BOMB: i32 = (360i32);
pub const K_NUKE: i32 = (361i32);
pub const K_SKULL: i32 = (373i32);
pub const K_CHOMP: i32 = (376i32);
pub const K_SURF: i32 = (386i32);
pub const K_CUT: i32 = (396i32);
pub const K_CLASH: i32 = (401i32);
pub const K_HAMMER: i32 = (405i32);
pub const K_BONK: i32 = (410i32);
pub const K_STRIKE: i32 = (411i32);
pub const K_BOOM: i32 = (414i32);
pub const K_SCORE: i32 = (422i32);
pub const K_ANGEL: i32 = (423i32);
pub const K_GLINT: i32 = (427i32);
pub const K_SLASH: i32 = (431i32);
pub const K_SLOT: i32 = (435i32);
pub const K_JACKPOT: i32 = (438i32);
pub const K_SHARK: i32 = (439i32);
pub const K_SWORD: i32 = (444i32);
pub const K_VOLCANO: i32 = (445i32);
pub const K_TENTACLE: i32 = (451i32);
pub const A_VINE: i32 = (457i32);
pub const A_COW: i32 = (458i32);
pub const A_CLOUD: i32 = (459i32);
pub const K_DUST: i32 = (464i32);
pub const K_STAR: i32 = (469i32);
pub const K_KATANA: i32 = (470i32);
pub const K_REEL: i32 = (471i32);
pub const K_COIN: i32 = (475i32);
pub const K_ROCKET: i32 = (479i32);
pub const A_PART: i32 = (132i32);
pub const A_STILL: i32 = (457i32);
pub const A_TWIN: i32 = (480i32);
pub const A_KEPT: i32 = (937i32);
thread_local!(pub static IMPERIAL_SKULL: Arr<i32> = Arr::of(vec![(1262i32), (1263i32), (1264i32), (1265i32), (1266i32), (1267i32), (1268i32), (1269i32), (1270i32), (1271i32), (1272i32), (-1i32)]));
thread_local!(pub static IMPERIAL_SNOUT: Arr<i32> = Arr::of(vec![(1273i32), (1274i32), (1275i32), (1276i32), (1277i32), (1278i32), (1279i32), (1280i32), (1281i32), (1282i32), (1283i32), (-1i32)]));
thread_local!(pub static IMPERIAL_JAW: Arr<i32> = Arr::of(vec![(1284i32), (1285i32), (1286i32), (1287i32), (1288i32), (1289i32), (1290i32), (1288i32), (1291i32), (-1i32), (-1i32), (1292i32)]));
thread_local!(pub static IMPERIAL_EYE: Arr<i32> = Arr::of(vec![(-1i32), (1293i32), (1294i32), (-1i32), (1295i32), (1296i32), (-1i32), (1297i32), (1298i32), (-1i32), (1299i32), (-1i32)]));
thread_local!(pub static IMPERIAL_EYE_L: Arr<i32> = Arr::of(vec![(-1i32), (1300i32), (1301i32), (-1i32), (1295i32), (1296i32), (-1i32), (1297i32), (1298i32), (-1i32), (1299i32), (-1i32)]));
thread_local!(pub static WYRM_SKULL: Arr<i32> = Arr::of(vec![(1302i32), (-1i32), (1264i32), (1303i32), (-1i32), (1267i32), (1304i32), (-1i32), (1270i32), (1305i32), (-1i32), (-1i32)]));
thread_local!(pub static WYRM_SNOUT: Arr<i32> = Arr::of(vec![(1306i32), (-1i32), (1275i32), (1307i32), (-1i32), (1278i32), (1308i32), (-1i32), (1281i32), (1309i32), (-1i32), (-1i32)]));
thread_local!(pub static WYRM_JAW: Arr<i32> = Arr::of(vec![(1310i32), (-1i32), (1286i32), (1311i32), (-1i32), (1289i32), (1312i32), (-1i32), (1291i32), (-1i32), (-1i32), (1292i32)]));
thread_local!(pub static WYRM_EYE: Arr<i32> = Arr::of(vec![(1313i32), (1314i32), (1315i32), (1316i32), (1317i32), (1315i32), (1318i32), (1319i32), (1315i32), (1299i32), (-1i32), (-1i32)]));
thread_local!(pub static WYRM_EYE_L: Arr<i32> = Arr::of(vec![(1320i32), (1321i32), (1315i32), (1316i32), (1317i32), (1315i32), (1318i32), (1319i32), (1315i32), (1299i32), (-1i32), (-1i32)]));
thread_local!(pub static DYED_PART: Arr<i32> = Arr::of(vec![(-1i32), (-1i32), (1494i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1472i32), (-1i32), (-1i32), (-1i32), (-1i32), (1467i32), (1468i32), (1469i32), (1470i32), (1471i32), (1489i32), (1490i32), (1491i32), (1492i32), (1493i32), (-1i32), (-1i32), (1529i32), (1531i32), (1533i32), (1535i32), (1537i32), (1539i32), (1541i32), (1530i32), (1532i32), (1534i32), (1536i32), (1538i32), (1540i32), (1542i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1495i32), (1496i32), (1497i32), (1498i32), (1499i32), (1500i32), (1501i32), (1502i32), (1503i32), (1504i32), (1505i32), (1506i32), (1462i32), (1463i32), (1464i32), (-1i32), (1465i32), (1466i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1479i32), (1480i32), (1481i32), (1482i32), (1483i32), (1484i32), (1485i32), (1486i32), (1487i32), (1488i32), (1473i32), (1474i32), (1475i32), (1476i32), (1477i32), (1478i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1507i32), (1508i32), (1509i32), (1510i32), (1511i32), (1512i32), (1513i32), (1514i32), (1515i32), (1516i32), (1517i32), (1518i32), (1519i32), (1520i32), (1521i32), (1522i32), (1523i32), (1524i32), (1525i32), (1526i32), (1515i32), (1516i32), (1527i32), (1528i32)]));
thread_local!(pub static KEPT_PART: Arr<i32> = Arr::of(vec![(-1i32), (-1i32), (1554i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1553i32), (12i32), (13i32), (14i32), (15i32), (1548i32), (1549i32), (1550i32), (1551i32), (1552i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (26i32), (27i32), (1575i32), (1577i32), (1579i32), (1581i32), (1581i32), (1581i32), (1583i32), (1576i32), (1578i32), (1580i32), (1582i32), (1582i32), (1582i32), (1584i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1555i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (1543i32), (1544i32), (1545i32), (81i32), (1546i32), (1547i32), (84i32), (85i32), (86i32), (87i32), (88i32), (89i32), (90i32), (91i32), (92i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (-1i32), (109i32), (110i32), (111i32), (112i32), (113i32), (114i32), (115i32), (-1i32), (1556i32), (1557i32), (1558i32), (1559i32), (1559i32), (1560i32), (1561i32), (1562i32), (1563i32), (-1i32), (-1i32), (1564i32), (1565i32), (1566i32), (1567i32), (1568i32), (-1i32), (1569i32), (1570i32), (1571i32), (1572i32), (1573i32), (1574i32)]));
pub const FLAT: i32 = ((1i32)).wrapping_shl(((8i32)) as u32);
pub const UPRIGHT: i32 = ((1i32)).wrapping_shl(((9i32)) as u32);
pub const FACING: i32 = ((1i32)).wrapping_shl(((10i32)) as u32);
pub const FRAME: i32 = ((1i32)).wrapping_shl(((17i32)) as u32);
pub const ATLAS_CELL: i32 = (256i32);
pub const ATLAS_COLUMNS: i32 = (8i32);
pub const ATLAS_ROWS: i32 = (16i32);
pub const PIXEL_CELLS: i32 = (256i32);
pub const PIXEL_CELL_SIZE: i32 = (128i32);
pub const PIXEL_ART_SIZE: i32 = (112i32);
pub const ONE_SIDED: i32 = ((1i32)).wrapping_shl(((16i32)) as u32);
pub const MINI_CELLS: i32 = (1024i32);
pub const MINI_STEP: i32 = (50i32);
pub const MINI_SIZE: i32 = (48i32);
pub const MINI_COLUMNS: i32 = (40i32);
pub const MINI_TOP: i32 = (2048i32);
pub const CELL_CURTAIN: i32 = (5i32);
pub const CELL_GLYPH: i32 = (8i32);
pub const CELL_WING: i32 = (29i32);
pub const CELL_RIBBON: i32 = (30i32);
pub const GLYPHS: &str = "0123457\u{ff71}\u{ff76}\u{ff7b}\u{ff80}\u{ff85}\u{ff8a}\u{ff8f}\u{ff97}\u{ff9c}";
thread_local!(pub static PALETTE: Arr<i32> = Arr::of(vec![(16731469i32), (16747039i32), (16767053i32), (6094714i32), (4190463i32), (5078271i32), (10902783i32), (16732120i32), (16054015i32)]));
thread_local!(pub static PALETTE_NAMES: Arr<&'static str> = Arr::of(vec!["Red", "Orange", "Gold", "Green", "Cyan", "Blue", "Purple", "Pink", "White"]));
pub const RAINBOW: i32 = ((9i32)).wrapping_add((1i32));
pub const CUSTOM: i32 = (16777216i32);
thread_local!(static PARTICLE_SCALE: std::cell::Cell<f32> = const { std::cell::Cell::new(1.0f32) });
pub fn particle_scale() -> f32 { PARTICLE_SCALE.with(std::cell::Cell::get) }
pub fn set_particle_scale(v: f32) { PARTICLE_SCALE.with(|c| c.set(v)) }

#[derive(Default)]
pub struct P {
    pub x: Var<f64>,
    pub y: Var<f64>,
    pub z: Var<f64>,
    pub vx: Var<f32>,
    pub vy: Var<f32>,
    pub vz: Var<f32>,
    pub age: Var<f32>,
    pub life: Var<f32>,
    pub size: Var<f32>,
    pub seed: Var<f32>,
    pub shape: Var<i32>,
    pub rot: Var<f32>,
    pub spin: Var<f32>,
    pub tint: Var<i32>,
}

impl P {
    pub fn new() -> Rc<P> {
        let me = Rc::new(P::default());
        me.init__();
        me
    }
    fn init__(&self) {
    }
}

#[derive(Default)]
pub struct Arc {
    pub a1: Var<f32>,
    pub h1: Var<f32>,
    pub a2: Var<f32>,
    pub h2: Var<f32>,
    pub age: Var<f32>,
    pub life: Var<f32>,
    pub seed: Var<i64>,
}

impl Arc {
    pub fn new() -> Rc<Arc> {
        let me = Rc::new(Arc::default());
        me.init__();
        me
    }
    fn init__(&self) {
    }
}
pub const MAX_PARTICLES: i32 = (340i32);
pub const TAU: f32 = (((std::f64::consts::PI * 2.0f64)) as f32);
pub const RAIN_STEP: f32 = 0.095f32;
pub const ROLE_ROCKET: i32 = (1000i32);
pub const ROLE_SPARK: i32 = (1001i32);
pub const ROLE_WILLOW: i32 = (1002i32);
pub const ROLE_FLASH: i32 = (1003i32);
pub const ROLE_STREAK: i32 = (1004i32);
pub const ROLE_RING: i32 = (1005i32);
pub const ROLE_RISER: i32 = (1006i32);
thread_local!(pub static FIREWORK_COLORS: Arr<i32> = Arr::of(vec![(16731501i32), (16767053i32), (6094768i32), (7317759i32), (14183679i32), (16747069i32)]));
pub const BARS: i32 = (32i32);
pub const BEAT: f32 = 0.47f32;
pub const ROLE_RAIN: i32 = (1007i32);
pub const ROLE_SPLASH: i32 = (1008i32);
pub const ROLE_DROPLET: i32 = (1009i32);
pub const STRIKE: f32 = 1.4f32;
pub const LUCKY_BLOCKS: i32 = (5i32);
pub const LUCKY_POP: f32 = 3.2f32;
pub const ROLE_VBIT: i32 = (1011i32);
pub const ROLE_VPUDDLE: i32 = (1012i32);
pub const SLIME_HOP: f32 = 0.95f32;
pub const PIX: f32 = 0.2f32;
thread_local!(pub static STACK: Arr<f32> = Arr::of(vec![(-1.5f32), 0.0f32, (-0.5f32), 0.0f32, 0.5f32, 0.0f32, 1.5f32, 0.0f32, (-0.5f32), (-0.5f32), 0.5f32, (-0.5f32), (-0.5f32), 0.5f32, 0.5f32, 0.5f32, (-1.0f32), (-0.5f32), 0.0f32, (-0.5f32), 1.0f32, (-0.5f32), 0.0f32, 0.5f32, (-0.5f32), (-1.0f32), (-0.5f32), 0.0f32, (-0.5f32), 1.0f32, 0.5f32, (-1.0f32), (-1.0f32), (-0.5f32), 0.0f32, (-0.5f32), 0.0f32, 0.5f32, 1.0f32, 0.5f32]));
thread_local!(pub static STACK_COLORS: Arr<i32> = Arr::of(vec![(3528434i32), (16240696i32), (11033840i32), (16091692i32), (6018651i32)]));
thread_local!(pub static GEM_COLORS: Arr<i32> = Arr::of(vec![(5235676i32), (3134559i32), (11824117i32)]));

#[derive(Default)]
pub struct Emitter {
    pub kind: Var<Kind>,
    pub particles: Var<Rc<JList<Rc<P>>>>,
    pub arcs: Var<Rc<JList<Rc<Arc>>>>,
    pub random: Var<Rc<JRandom>>,
    pub time: Var<f32>,
    pub ground: Var<f32>,
    pub emit_debt: Var<f32>,
    pub arc_debt: Var<f32>,
    pub emitted: Var<i32>,
    pub last_nanos: Var<i64>,
    pub still: Var<f32>,
    pub placed: Var<bool>,
    pub last_x: Var<f64>,
    pub last_y: Var<f64>,
    pub last_z: Var<f64>,
    pub clock: Var<f32>,
    pub health: Var<i32>,
    pub health_before: Var<i32>,
    pub hit_at: Var<f32>,
    pub last_hurt: Var<i32>,
    pub air: Var<f32>,
    pub dive: Var<f32>,
    pub rain_angle: Var<Arr<f32>>,
    pub rain_head: Var<Arr<f32>>,
    pub rain_speed: Var<Arr<f32>>,
    pub rain_length: Var<Arr<i32>>,
    pub rain_seed: Var<Arr<i64>>,
    pub debts: Var<Arr<f32>>,
    pub bursts: Var<Rc<JList<Rc<P>>>>,
    pub bar_level: Var<Arr<f32>>,
    pub bar_peak: Var<Arr<f32>>,
    pub peak_fall: Var<Arr<f32>>,
    pub last_beat: Var<i32>,
    pub last_strike: Var<i32>,
    pub lucky_last: Var<f32>,
    pub voxel_last: Var<f32>,
}

impl Emitter {
    pub fn new(mut kind: Kind) -> Rc<Emitter> {
        let me = Rc::new(Emitter::default());
        me.init__(kind);
        me
    }
    fn init__(&self, mut kind: Kind) {
self.particles.set(JList::new());
self.arcs.set(JList::new());
self.random.set(JRandom::unseeded());
self.still.set(1.0f32);
self.health.set((20i32));
self.health_before.set((20i32));
self.hit_at.set((-10.0f32));
self.last_hurt.set((-1i32));
self.air.set(1.0f32);
self.rain_angle.set(Arr::<f32>::new((0i32)));
self.debts.set(Arr::<f32>::new((3i32)));
self.bursts.set(JList::new());
self.bar_level.set(Arr::<f32>::new(BARS));
self.bar_peak.set(Arr::<f32>::new(BARS));
self.peak_fall.set(Arr::<f32>::new(BARS));
self.last_beat.set((-1i32));
self.last_strike.set((-1i32));
{ let v__ = kind; self.kind.set(v__.clone()); };
    }

pub fn kind(&self) -> Kind {
return self.kind.get();
}

pub fn tick(&self, mut nanos: i64) -> f32 {
let mut dt: f32 = (if (self.last_nanos.get() == (0i64)) { 0.0f32 } else { math::min_f32(0.1f32, math::max_f32(0.0f32, ((((nanos).wrapping_sub(self.last_nanos.get())) as f32) / 1.0E9f32))) });
{ let v__ = nanos; self.last_nanos.set(v__.clone()); };
return dt;
}

pub fn last_nanos(&self) -> i64 {
return self.last_nanos.get();
}

pub fn ground(&self, mut relative: f32) {
{ let v__ = relative; self.ground.set(v__.clone()); };
}

pub fn vitals(&self, mut hp: f32, mut most: f32, mut hurt: i32, mut air_left: i32, mut air_most: i32) {
let mut now: i32 = (if (most <= 0.0f32) { (20i32) } else { math::max_i32((0i32), math::min_i32((20i32), ((math::ceil_f64(((((hp * 20.0f32) / most)) as f64))) as i32))) });
if ((self.last_hurt.get() >= (0i32)) && ((now < self.health.get()) || (hurt > self.last_hurt.get()))) {
{ let v__ = math::max_i32(now, self.health.get()); self.health_before.set(v__.clone()); };
{ let v__ = self.clock.get(); self.hit_at.set(v__.clone()); };
}
{ let v__ = now; self.health.set(v__.clone()); };
{ let v__ = hurt; self.last_hurt.set(v__.clone()); };
{ let v__ = (if (air_most <= (0i32)) { 1.0f32 } else { math::max_f32(0.0f32, math::min_f32(1.0f32, (((air_left) as f32) / ((air_most) as f32)))) }); self.air.set(v__.clone()); };
}

pub fn update(&self, mut dt: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
if (dt > 0.0f32) {
let mut mx: f64 = (px - self.last_x.get());
let mut my: f64 = (py - self.last_y.get());
let mut mz: f64 = (pz - self.last_z.get());
let mut moving: bool = (self.placed.get() && (math::sqrt_f64((((mx * mx) + (my * my)) + (mz * mz))) > (0.5f64 * ((dt) as f64))));
{ let v__ = (if moving { math::max_f32(0.0f32, (self.still.get() - (dt * 6.0f32))) } else { math::min_f32(1.0f32, (self.still.get() + (dt * 2.5f32))) }); self.still.set(v__.clone()); };
{ let v__ = true; self.placed.set(v__.clone()); };
{ let v__ = px; self.last_x.set(v__.clone()); };
{ let v__ = py; self.last_y.set(v__.clone()); };
{ let v__ = pz; self.last_z.set(v__.clone()); };
}
{ let t__ = &self.clock; let o__ = t__.get(); let v__ = (o__ + dt); t__.set(v__); };
{ let v__ = (if (self.air.get() < 1.0f32) { math::min_f32(1.0f32, (self.dive.get() + (dt * 2.5f32))) } else { math::max_f32(0.0f32, (self.dive.get() - (dt * 2.5f32))) }); self.dive.set(v__.clone()); };
let mut t: f32 = (dt * s.speed);
{ let t__ = &self.time; let o__ = t__.get(); let v__ = (o__ + t); t__.set(v__); };
if (t <= 0.0f32) {
return;
}
's0: {
match self.kind.get() {
Kind::ORBIT => {
let _ = self.emit_orbit(t, s, px, py, pz);
}
Kind::EMBER => {
let _ = self.emit_ember(t, s, px, py, pz);
}
Kind::FROST => {
let _ = self.emit_frost(t, s, px, py, pz);
}
Kind::VOID => {
let _ = self.emit_void(t, s, px, py, pz);
}
Kind::STORM => {
let _ = self.emit_storm(t, s, px, py, pz);
}
Kind::INFERNO => {
let _ = self.emit_inferno(t, s, px, py, pz);
}
Kind::BLOOM => {
let _ = self.emit_bloom(t, s, px, py, pz);
}
Kind::HEART => {
let _ = self.emit_hearts(t, s, px, py, pz);
}
Kind::MATRIX => {
let _ = self.update_rain(t, s);
}
Kind::AURORA => {
let _ = self.emit_aurora(t, s, px, py, pz);
}
Kind::HOLOGRAM => {
let _ = self.emit_hologram(t, s, px, py, pz);
}
Kind::FESTIVE => {
let _ = self.emit_festive(t, s, px, py, pz);
}
Kind::SERAPH => {
let _ = self.emit_seraph(t, s, px, py, pz);
}
Kind::GALAXY => {
let _ = self.emit_galaxy(t, s, px, py, pz);
}
Kind::CRYSTAL => {
let _ = self.emit_crystal(t, s, px, py, pz);
}
Kind::SOUL => {
let _ = self.emit_soul(t, s, px, py, pz);
}
Kind::BUTTERFLY => {
let _ = self.emit_butterflies(t, s, px, py, pz);
}
Kind::BASS => {
let _ = self.update_bass(t, s, px, py, pz);
}
Kind::FIREWORK => {
let _ = self.emit_fireworks(t, s, px, py, pz);
}
Kind::DRAGON => {
let _ = self.emit_dragon(t, s, px, py, pz);
}
Kind::RIBBON => {
let _ = self.emit_ribbons(t, s, px, py, pz);
}
Kind::RAIN => {
let _ = self.emit_rain(t, s, px, py, pz);
}
Kind::KOI => {
{
let mut k: i32 = (if (self.ground.get()).is_nan() { (0i32) } else { self.count_3(t, (6.0f32 * s.density), (0i32)) });
let mut first__ = true;
'l1: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l1; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = ((((math::sqrt_f64(((self.random.get().next_float()) as f64))) as f32) * 1.2f32) * s.size);
let _ = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), ((py + ((self.ground.get()) as f64)) + 0.07f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(0.6f32, 1.0f32), (self.rnd(0.03f32, 0.05f32) * s.size), SPARKLE);
}
}
}
Kind::BLADES => {
let _ = self.update_blades(t, s, px, py, pz);
}
Kind::LANTERN => {
let _ = self.emit_lanterns(t, s, px, py, pz);
}
Kind::CHRONO => {
let _ = self.emit_chrono(t, s, px, py, pz);
}
Kind::PYJAMA => {
let _ = self.emit_pyjama(t, s, px, py, pz);
}
Kind::LUCKY => {
let _ = self.emit_lucky(t, s, px, py, pz);
}
Kind::PAYDAY | Kind::COSMOS | Kind::RUNES | Kind::TOXIC | Kind::STACKER | Kind::SATELLITE | Kind::DOMINOES | Kind::ISLES => {
let _ = self.emit_voxel(t, s, px, py, pz);
}
Kind::BEES | Kind::COASTER | Kind::LIBRARY | Kind::HEARTS | Kind::BUBBLES | Kind::REEF | Kind::BLAZE | Kind::SNOWFLAKES | Kind::GEMS | Kind::WYRM | Kind::ARMORY | Kind::MONARCHS | Kind::IMPERIAL | Kind::JUKEBOX | Kind::LEVELUP | Kind::SAKURA | Kind::WILDFIRE | Kind::RIPTIDE | Kind::OVERGROWTH | Kind::VOLTAGE | Kind::SPIRITFIRE | Kind::CRESCENT | Kind::CYCLONE | Kind::SHADE | Kind::FROSTBITE | Kind::STARBURST | Kind::BLACKHOLE | Kind::PLANETS | Kind::NEBULA | Kind::NIGHTWING | Kind::JELLYFISH | Kind::UFO | Kind::GLITCH | Kind::GHOSTS | Kind::ARCADE | Kind::TEMPEST => {
let mut before: f32 = self.voxel_last.get();
{ let v__ = self.time.get(); self.voxel_last.set(v__.clone()); };
let _ = self.emit_models(t, s, before, px, py, pz);
}
_ => {}
}
}
{
let mut i: i32 = (self.particles.get().size()).wrapping_sub((1i32));
let mut first__ = true;
'l2: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_sub(1i32); i = v__; };
}
first__ = false;
if !((i >= (0i32))) { break 'l2; }
let mut p: Rc<P> = self.particles.get().get(i);
{ let t__ = &p.clone().age; let o__ = t__.get(); let v__ = (o__ + t); t__.set(v__); };
if (p.clone().age.get() >= p.clone().life.get()) {
let _ = self.particles.get().remove(i);
if ((p.clone().shape.get() == ROLE_ROCKET) || (p.clone().shape.get() == ROLE_RAIN)) {
let _ = self.bursts.get().add(p.clone());
}
continue 'l2;
}
let _ = self.move_(p.clone(), t, s, px, py, pz);
}
}
'l3: for mut p in self.bursts.get().snapshot() {
if (p.clone().shape.get() == ROLE_ROCKET) {
let _ = self.burst(p.clone(), s);
} else {
let _ = self.splash(p.clone(), s);
}
}
let _ = self.bursts.get().clear();
{
let mut i: i32 = (self.arcs.get().size()).wrapping_sub((1i32));
let mut first__ = true;
'l4: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_sub(1i32); i = v__; };
}
first__ = false;
if !((i >= (0i32))) { break 'l4; }
let mut a: Rc<Arc> = self.arcs.get().get(i);
{ let t__ = &a.clone().age; let o__ = t__.get(); let v__ = (o__ + t); t__.set(v__); };
if (a.clone().age.get() >= a.clone().life.get()) {
let _ = self.arcs.get().remove(i);
}
}
}
}

pub fn add(&self, mut p: Rc<P>) {
if (self.particles.get().size() >= MAX_PARTICLES) {
let _ = self.particles.get().remove((0i32));
}
{ let v__ = self.random.get().next_float(); p.clone().seed.set(v__.clone()); };
{ let t__ = &self.emitted; let o__ = t__.get(); let v__ = (o__).wrapping_add(1i32); t__.set(v__); };
let _ = self.particles.get().add(p.clone());
}

pub fn count_2(&self, mut t: f32, mut per_second: f32) -> i32 {
{ let t__ = &self.emit_debt; let o__ = t__.get(); let v__ = (o__ + ((t * per_second) * particle_scale())); t__.set(v__); };
let mut n: i32 = ((self.emit_debt.get()) as i32);
{ let t__ = &self.emit_debt; let o__ = t__.get(); let v__ = (o__ - ((n) as f32)); t__.set(v__); };
return n;
}

pub fn rnd(&self, mut min: f32, mut max: f32) -> f32 {
return (min + (self.random.get().next_float() * (max - min)));
}

pub fn emit_orbit(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (18.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l5: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l5; }
let mut at: Arr<f32> = Emitter::orbit_star(self.random.get().next_int((3i32)), self.random.get().next_int(Emitter::orbs_per_ring(s)), s, self.time.get());
let mut p: Rc<P> = P::new();
{ let v__ = (px + ((at.clone().get((0i32))) as f64)); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((at.clone().get((1i32))) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + ((at.clone().get((2i32))) as f64)); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd((-0.15f32), 0.15f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd((-0.05f32), 0.2f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.15f32), 0.15f32); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.6f32, 1.0f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.035f32, 0.06f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = STAR; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_ember(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (42.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l6: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l6; }
let mut a: f32 = (((self.time.get() * 2.4f32) + ((((self.emitted.get()).wrapping_rem((2i32))) as f32) * ((std::f64::consts::PI) as f32))) + self.rnd((-0.25f32), 0.25f32));
let mut r: f32 = (0.42f32 * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + 0.05f64); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = ((((-math::sin_f64(((a) as f64)))) as f32) * 0.5f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.7f32, 1.05f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (((math::cos_f64(((a) as f64))) as f32) * 0.5f32); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(1.3f32, 1.9f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.12f32, 0.18f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = GLOW; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_frost(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (16.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l7: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l7; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = ((((math::sqrt_f64(((self.random.get().next_float()) as f64))) as f32) * 1.15f32) * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = ((py + 2.5f64) + ((self.rnd(0.0f32, 0.35f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = (-self.rnd(0.3f32, 0.45f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(3.0f32, 3.8f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.035f32, 0.06f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = (if (self.random.get().next_float() < 0.4f32) { STAR } else { GLOW }); p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_void(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (22.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l8: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l8; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (1.7f32 * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(0.15f32, 1.8f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd(1.4f32, 1.9f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.07f32, 0.11f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = GLOW; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_storm(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
{ let t__ = &self.arc_debt; let o__ = t__.get(); let v__ = (o__ + ((t * 14.0f32) * s.density)); t__.set(v__); };
'l9: while (self.arc_debt.get() >= 1.0f32) {
{ let t__ = &self.arc_debt; let o__ = t__.get(); let v__ = (o__ - 1.0f32); t__.set(v__); };
let mut arc: Rc<Arc> = Arc::new();
{ let v__ = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32)); arc.clone().a1.set(v__.clone()); };
{ let v__ = self.rnd(0.15f32, 1.85f32); arc.clone().h1.set(v__.clone()); };
{ let v__ = (arc.clone().a1.get() + ((((if self.random.get().next_boolean() { (1i32) } else { (-1i32) })) as f32) * self.rnd(0.6f32, 1.7f32))); arc.clone().a2.set(v__.clone()); };
{ let v__ = math::max_f32(0.05f32, math::min_f32(2.0f32, (arc.clone().h1.get() + self.rnd((-0.7f32), 0.7f32)))); arc.clone().h2.set(v__.clone()); };
{ let v__ = self.rnd(0.22f32, 0.34f32); arc.clone().life.set(v__.clone()); };
{ let v__ = self.random.get().next_long(); arc.clone().seed.set(v__.clone()); };
let _ = self.arcs.get().add(arc.clone());
let mut r: f32 = (0.42f32 * s.size);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l10: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l10; }
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((arc.clone().a2.get()) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((arc.clone().h2.get()) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((arc.clone().a2.get()) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = (self.rnd((-1.4f32), 1.4f32) + (((math::cos_f64(((arc.clone().a2.get()) as f64))) as f32) * 0.8f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.2f32, 1.6f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (self.rnd((-1.4f32), 1.4f32) + (((math::sin_f64(((arc.clone().a2.get()) as f64))) as f32) * 0.8f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.3f32, 0.55f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.05f32, 0.08f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = STAR; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}
}

pub fn emit_inferno(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (95.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l11: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l11; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (self.rnd(0.4f32, 0.62f32) * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(0.0f32, 0.2f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd(1.6f32, 2.7f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(0.7f32, 1.1f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.2f32, 0.32f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = GLOW; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
if (self.random.get().next_float() < ((t * 6.0f32) * s.density)) {
let mut p: Rc<P> = P::new();
{ let v__ = (px + (((self.rnd((-0.3f32), 0.3f32) * s.size)) as f64)); p.clone().x.set(v__.clone()); };
{ let v__ = (py + 0.6f64); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (((self.rnd((-0.3f32), 0.3f32) * s.size)) as f64)); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd((-0.5f32), 0.5f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(2.5f32, 3.6f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.5f32), 0.5f32); p.clone().vz.set(v__.clone()); };
{ let v__ = self.rnd(0.8f32, 1.2f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.04f32, 0.06f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = STAR; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}

pub fn emit_bloom(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (8.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l12: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l12; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (self.rnd(0.55f32, 1.05f32) * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(0.2f32, 2.1f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
let mut kind: f32 = self.random.get().next_float();
if (kind < 0.7f32) {
{ let v__ = GLOW; p.clone().shape.set(v__.clone()); };
{ let v__ = (self.rnd(0.035f32, 0.055f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = self.rnd(2.0f32, 3.2f32); p.clone().life.set(v__.clone()); };
} else {
{ let v__ = LEAF; p.clone().shape.set(v__.clone()); };
{ let v__ = (self.rnd(0.07f32, 0.11f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = self.rnd(2.6f32, 3.6f32); p.clone().life.set(v__.clone()); };
{ let v__ = (-self.rnd(0.15f32, 0.3f32)); p.clone().vy.set(v__.clone()); };
}
let _ = self.add(p.clone());
}
}
}

pub fn emit_hearts(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (7.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l13: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l13; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (self.rnd(0.35f32, 0.8f32) * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(0.8f32, 1.7f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd(0.45f32, 0.7f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(1.6f32, 2.2f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.07f32, 0.12f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = HEART; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_aurora(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (6.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l14: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l14; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (1.15f32 * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(0.6f32, 1.6f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd(0.1f32, 0.25f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(1.5f32, 2.5f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.03f32, 0.05f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = STAR; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_festive(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (10.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l15: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l15; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (self.rnd(0.3f32, 1.2f32) * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(2.2f32, 2.8f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = (-self.rnd(0.3f32, 0.55f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(4.0f32, 6.0f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.03f32, 0.055f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = STAR; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn emit_hologram(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = self.count_2(t, (28.0f32 * s.density));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l16: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l16; }
let mut a: f32 = self.rnd(0.0f32, (((std::f64::consts::PI * 2.0f64)) as f32));
let mut r: f32 = (self.rnd(0.35f32, 0.95f32) * s.size);
let mut p: Rc<P> = P::new();
{ let v__ = (px + (math::cos_f64(((a) as f64)) * ((r) as f64))); p.clone().x.set(v__.clone()); };
{ let v__ = (py + ((self.rnd(0.0f32, 0.3f32)) as f64)); p.clone().y.set(v__.clone()); };
{ let v__ = (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))); p.clone().z.set(v__.clone()); };
{ let v__ = self.rnd(0.5f32, 1.1f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(1.2f32, 2.0f32); p.clone().life.set(v__.clone()); };
{ let v__ = (self.rnd(0.016f32, 0.032f32) * s.size); p.clone().size.set(v__.clone()); };
{ let v__ = (if (self.random.get().next_int((3i32)) == (0i32)) { STAR } else { GLOW }); p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
}
}
}

pub fn update_rain(&self, mut t: f32, mut s: Settings) {
let mut columns: i32 = math::max_i32((10i32), math::round_f32((36.0f32 * s.density)));
if ((self.rain_angle.get().len() as i32) != columns) {
{ let v__ = Arr::<f32>::new(columns); self.rain_angle.set(v__.clone()); };
{ let v__ = Arr::<f32>::new(columns); self.rain_head.set(v__.clone()); };
{ let v__ = Arr::<f32>::new(columns); self.rain_speed.set(v__.clone()); };
{ let v__ = Arr::<i32>::new(columns); self.rain_length.set(v__.clone()); };
{ let v__ = Arr::<i64>::new(columns); self.rain_seed.set(v__.clone()); };
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l17: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < columns)) { break 'l17; }
{ let a__ = self.rain_angle.get(); let i__ = i; let v__ = ((((((((i) as f64) * std::f64::consts::PI) * 2.0f64) / ((columns) as f64))) as f32) + self.rnd((-0.08f32), 0.08f32)); a__.set(i__, v__.clone()); };
let _ = self.reset_column(i);
{ let a__ = self.rain_head.get(); let i__ = i; let v__ = self.rnd((-0.2f32), 2.6f32); a__.set(i__, v__.clone()); };
}
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l18: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < columns)) { break 'l18; }
{ let a__ = self.rain_head.get(); let i__ = i; let o__ = a__.get(i__); let v__ = (o__ - (self.rain_speed.get().get(i) * t)); a__.set(i__, v__); };
if ((self.rain_head.get().get(i) + (((self.rain_length.get().get(i)) as f32) * RAIN_STEP)) < (-0.1f32)) {
let _ = self.reset_column(i);
}
}
}
}

pub fn reset_column(&self, mut i: i32) {
{ let a__ = self.rain_head.get(); let i__ = i; let v__ = self.rnd(2.4f32, 3.0f32); a__.set(i__, v__.clone()); };
{ let a__ = self.rain_speed.get(); let i__ = i; let v__ = self.rnd(1.0f32, 2.4f32); a__.set(i__, v__.clone()); };
{ let a__ = self.rain_length.get(); let i__ = i; let v__ = ((10i32)).wrapping_add(self.random.get().next_int((14i32))); a__.set(i__, v__.clone()); };
{ let a__ = self.rain_seed.get(); let i__ = i; let v__ = self.random.get().next_long(); a__.set(i__, v__.clone()); };
}

pub fn move_(&self, mut p: Rc<P>, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
's19: {
match self.kind.get() {
Kind::EMBER => {
let mut w: f32 = (1.7f32 * t);
let mut vx: f32 = ((p.clone().vx.get() * ((math::cos_f64(((w) as f64))) as f32)) - (p.clone().vz.get() * ((math::sin_f64(((w) as f64))) as f32)));
let mut vz: f32 = ((p.clone().vx.get() * ((math::sin_f64(((w) as f64))) as f32)) + (p.clone().vz.get() * ((math::cos_f64(((w) as f64))) as f32)));
{ let v__ = (vx * (1.0f32 - (0.4f32 * t))); p.clone().vx.set(v__.clone()); };
{ let v__ = (vz * (1.0f32 - (0.4f32 * t))); p.clone().vz.set(v__.clone()); };
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (0.15f32 * t))); t__.set(v__); };
}
Kind::FROST => {
{ let v__ = (((math::sin_f64(((((p.clone().age.get() * 1.8f32) + (p.clone().seed.get() * 20.0f32))) as f64))) as f32) * 0.22f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (((math::cos_f64(((((p.clone().age.get() * 1.4f32) + (p.clone().seed.get() * 13.0f32))) as f64))) as f32) * 0.22f32); p.clone().vz.set(v__.clone()); };
}
Kind::VOID => {
let mut dx: f64 = (px - p.clone().x.get());
let mut dz: f64 = (pz - p.clone().z.get());
let mut d: f64 = math::max_f64(0.05f64, math::sqrt_f64(((dx * dx) + (dz * dz))));
if (d < 0.18f64) {
{ let v__ = p.clone().life.get(); p.clone().age.set(v__.clone()); };
return;
}
let mut pull: f32 = (1.1f32 + (1.4f32 * (p.clone().age.get() / p.clone().life.get())));
{ let v__ = (((((dx / d) * ((pull) as f64)) - ((dz / d) * 1.25f64))) as f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (((((dz / d) * ((pull) as f64)) + ((dx / d) * 1.25f64))) as f32); p.clone().vz.set(v__.clone()); };
{ let v__ = (((((py + 1.0f64) - p.clone().y.get()) * 0.6f64)) as f32); p.clone().vy.set(v__.clone()); };
}
Kind::STORM => {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (6.0f32 * t)); t__.set(v__); };
}
Kind::INFERNO => {
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ + ((((math::sin_f64(((((p.clone().age.get() * 14.0f32) + (p.clone().seed.get() * 30.0f32))) as f64))) as f32) * 2.2f32) * t)); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ + ((((math::cos_f64(((((p.clone().age.get() * 12.0f32) + (p.clone().seed.get() * 17.0f32))) as f64))) as f32) * 2.2f32) * t)); t__.set(v__); };
let mut dx: f64 = (p.clone().x.get() - px);
let mut dz: f64 = (p.clone().z.get() - pz);
let mut d: f64 = math::max_f64(0.05f64, math::sqrt_f64(((dx * dx) + (dz * dz))));
let mut want: f64 = ((0.5f64 - (0.12f64 * math::min_f64(1.0f64, ((p.clone().y.get() - py) / 2.0f64)))) * ((s.size) as f64));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ + ((((((dx / d) * (want - d)) * 6.0f64) * ((t) as f64))) as f32)); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ + ((((((dz / d) * (want - d)) * 6.0f64) * ((t) as f64))) as f32)); t__.set(v__); };
if (p.clone().shape.get() == GLOW) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (0.5f32 * t))); t__.set(v__); };
}
}
Kind::BLOOM => {
let mut dx: f64 = (p.clone().x.get() - px);
let mut dz: f64 = (p.clone().z.get() - pz);
let mut w: f64 = (0.35f64 * ((t) as f64));
{ let v__ = ((px + (dx * math::cos_f64(w))) - (dz * math::sin_f64(w))); p.clone().x.set(v__.clone()); };
{ let v__ = ((pz + (dx * math::sin_f64(w))) + (dz * math::cos_f64(w))); p.clone().z.set(v__.clone()); };
if (p.clone().shape.get() == GLOW) {
{ let v__ = (((math::sin_f64(((((p.clone().age.get() * 2.3f32) + (p.clone().seed.get() * 9.0f32))) as f64))) as f32) * 0.25f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (((math::cos_f64(((((p.clone().age.get() * 1.7f32) + (p.clone().seed.get() * 5.0f32))) as f64))) as f32) * 0.15f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (((math::cos_f64(((((p.clone().age.get() * 2.1f32) + (p.clone().seed.get() * 7.0f32))) as f64))) as f32) * 0.25f32); p.clone().vz.set(v__.clone()); };
} else {
{ let v__ = (((math::sin_f64(((((p.clone().age.get() * 1.6f32) + (p.clone().seed.get() * 11.0f32))) as f64))) as f32) * 0.12f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (((math::cos_f64(((((p.clone().age.get() * 1.3f32) + (p.clone().seed.get() * 3.0f32))) as f64))) as f32) * 0.12f32); p.clone().vz.set(v__.clone()); };
}
}
Kind::HEART => {
{ let v__ = (((math::sin_f64(((((p.clone().age.get() * 3.0f32) + (p.clone().seed.get() * 10.0f32))) as f64))) as f32) * 0.18f32); p.clone().vx.set(v__.clone()); };
}
Kind::AURORA | Kind::MATRIX | Kind::HOLOGRAM => {
}
Kind::FESTIVE => {
{ let v__ = (((math::sin_f64(((((p.clone().age.get() * 1.7f32) + (p.clone().seed.get() * 9.0f32))) as f64))) as f32) * 0.12f32); p.clone().vx.set(v__.clone()); };
}
Kind::ORBIT => {
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (1.5f32 * t))); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * (1.0f32 - (1.5f32 * t))); t__.set(v__); };
}
_ => {
let _ = self.move2(p.clone(), t, px, pz);
}
}
}
{ let t__ = &p.clone().x; let o__ = t__.get(); let v__ = (o__ + (((p.clone().vx.get() * t)) as f64)); t__.set(v__); };
{ let t__ = &p.clone().y; let o__ = t__.get(); let v__ = (o__ + (((p.clone().vy.get() * t)) as f64)); t__.set(v__); };
{ let t__ = &p.clone().z; let o__ = t__.get(); let v__ = (o__ + (((p.clone().vz.get() * t)) as f64)); t__.set(v__); };
}

pub fn draw(&self, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64, mut out: &dyn Out) {
let mut sz: f32 = s.size;
's20: {
match self.kind.get() {
Kind::ORBIT => {
let _ = self.draw_orbit(s, out);
}
Kind::EMBER => {
let mut pulse: f32 = (0.32f32 + (0.08f32 * ((math::sin_f64((((self.time.get() * 3.1f32)) as f64))) as f32)));
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.25f32 * sz), color_5_ksfff(self.kind.get(), s, 0.6f32, 0.0f32, self.time.get()), pulse, DISC);
}
Kind::FROST => {
let _ = self.draw_frost(s, out);
}
Kind::VOID => {
let _ = self.draw_void(s, out);
}
Kind::STORM => {
let _ = self.draw_storm(s, out);
}
Kind::MATRIX => {
let _ = self.draw_rain(s, out);
}
Kind::INFERNO => {
let mut pulse: f32 = ((0.4f32 + (0.12f32 * ((math::sin_f64((((self.time.get() * 9.0f32)) as f64))) as f32))) + (0.06f32 * ((math::sin_f64((((self.time.get() * 23.0f32)) as f64))) as f32)));
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.0f32 * sz), color_5_ksfff(self.kind.get(), s, 0.6f32, 0.0f32, self.time.get()), pulse, DISC);
let _ = out.sprite(0.0f32, 0.9f32, 0.0f32, (0.75f32 * sz), color_5_ksfff(self.kind.get(), s, 0.7f32, 0.0f32, self.time.get()), 0.08f32, GLOW);
}
Kind::BLOOM => {
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.25f32 * sz), color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get()), 0.22f32, DISC);
let _ = self.draw_vines(s, out);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l21: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (8i32))) { break 'l21; }
let mut a: f32 = ((((i) as f32) * 0.785f32) + (self.time.get() * 0.2f32));
let mut twinkle: f32 = ((math::max_f64(0.0f64, math::sin_f64(((((self.time.get() * 2.5f32) + (((i) as f32) * 2.1f32))) as f64)))) as f32);
let _ = out.sprite(((0.75f32 * sz) * ((math::cos_f64(((a) as f64))) as f32)), 0.06f32, ((0.75f32 * sz) * ((math::sin_f64(((a) as f64))) as f32)), (0.05f32 * sz), color_5_ksfff(self.kind.get(), s, 0.0f32, (((i) as f32) / 8.0f32), self.time.get()), (twinkle * 0.8f32), STAR);
}
}
}
Kind::HEART => {
let _ = self.draw_heart_ring(s, out);
}
Kind::AURORA => {
let _ = self.draw_aurora(s, out);
}
Kind::HOLOGRAM => {
let _ = self.draw_hologram(s, out);
}
Kind::FESTIVE => {
let _ = self.draw_festive(s, out);
}
Kind::SERAPH => {
let _ = self.draw_seraph(s, out);
}
Kind::GALAXY => {
let _ = self.draw_galaxy(s, out);
}
Kind::CRYSTAL => {
let _ = self.draw_crystal(s, out);
}
Kind::SOUL => {
let _ = self.draw_soul(s, out);
}
Kind::BUTTERFLY => {
let _ = self.draw_butterflies(s, out);
}
Kind::BASS => {
let _ = self.draw_bass(s, out);
}
Kind::FIREWORK => {
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.1f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), 0.1f32, DISC);
}
Kind::DRAGON => {
let _ = self.draw_dragon_2(s, out);
}
Kind::RIBBON => {
let _ = self.draw_ribbons(s, out);
}
Kind::RAIN => {
let _ = self.draw_rain_cloud(s, out);
}
Kind::KOI => {
if (!(self.ground.get()).is_nan()) {
let _ = self.draw_koi(s, &raised(out, self.ground.get()));
}
}
Kind::BLADES => {
let _ = self.draw_blades(s, out);
}
Kind::LANTERN => {
let _ = self.draw_lanterns(s, out);
}
Kind::CHRONO => {
let _ = self.draw_chrono(s, out);
}
Kind::PYJAMA => {
let _ = self.draw_pyjama(s, out);
}
Kind::LUCKY => {
let _ = self.draw_lucky(s, out);
}
Kind::PAYDAY | Kind::COSMOS | Kind::RUNES | Kind::TOXIC | Kind::STACKER | Kind::SATELLITE | Kind::DOMINOES | Kind::ISLES => {
let _ = self.draw_voxel(s, out);
}
Kind::BEES | Kind::COASTER | Kind::LIBRARY | Kind::HEARTS | Kind::BUBBLES | Kind::REEF | Kind::BLAZE | Kind::SNOWFLAKES | Kind::GEMS | Kind::WYRM | Kind::ARMORY | Kind::MONARCHS | Kind::IMPERIAL | Kind::JUKEBOX | Kind::LEVELUP | Kind::SAKURA | Kind::WILDFIRE | Kind::RIPTIDE | Kind::OVERGROWTH | Kind::VOLTAGE | Kind::SPIRITFIRE | Kind::CRESCENT | Kind::CYCLONE | Kind::SHADE | Kind::FROSTBITE | Kind::STARBURST | Kind::BLACKHOLE | Kind::PLANETS | Kind::NEBULA | Kind::NIGHTWING | Kind::JELLYFISH | Kind::UFO | Kind::GLITCH | Kind::GHOSTS | Kind::ARCADE | Kind::TEMPEST => {
let _ = self.draw_models(s, out);
}
_ => {}
}
}
'l22: for mut p in self.particles.get().snapshot() {
let mut f: f32 = (p.clone().age.get() / p.clone().life.get());
let mut x: f32 = (((p.clone().x.get() - px)) as f32);
let mut y: f32 = (((p.clone().y.get() - py)) as f32);
let mut z: f32 = (((p.clone().z.get() - pz)) as f32);
's23: {
match self.kind.get() {
Kind::EMBER => {
let mut flicker: f32 = (0.75f32 + (0.25f32 * ((math::sin_f64(((((p.clone().age.get() * 26.0f32) + (p.clone().seed.get() * 40.0f32))) as f64))) as f32)));
let mut alpha: f32 = (((math::pow_f64((((1.0f32 - f)) as f64), 1.2f64)) as f32) * flicker);
let mut c: i32 = color_5_ksfff(self.kind.get(), s, math::min_f32(1.0f32, (f * 1.4f32)), p.clone().seed.get(), self.time.get());
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (0.55f32 * f))), c, alpha, GLOW);
let _ = out.sprite(x, y, z, ((p.clone().size.get() * 0.35f32) * (1.0f32 - f)), (16774352i32), (alpha * 0.8f32), GLOW);
}
Kind::FROST => {
let mut alpha: f32 = math::min_f32(1.0f32, math::min_f32((p.clone().age.get() * 3.0f32), ((p.clone().life.get() - p.clone().age.get()) * 1.5f32)));
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, (p.clone().seed.get() * 0.6f32), p.clone().seed.get(), self.time.get()), (alpha * 0.9f32), p.clone().shape.get());
}
Kind::VOID => {
let mut alpha: f32 = (math::min_f32(1.0f32, (p.clone().age.get() * 4.0f32)) * (1.0f32 - (f * 0.4f32)));
let mut c: i32 = color_5_ksfff(self.kind.get(), s, f, p.clone().seed.get(), self.time.get());
let mut size: f32 = (p.clone().size.get() * (0.6f32 + (0.6f32 * ((math::sin_f64((std::f64::consts::PI * ((math::min_f32(1.0f32, (f * 1.2f32))) as f64)))) as f32))));
let _ = out.sprite(x, y, z, size, c, alpha, GLOW);
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l24: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (3i32))) { break 'l24; }
let mut back: f32 = (0.035f32 * ((k) as f32));
let _ = out.sprite((x - (p.clone().vx.get() * back)), (y - (p.clone().vy.get() * back)), (z - (p.clone().vz.get() * back)), (size * (1.0f32 - (((k) as f32) * 0.22f32))), c, (alpha * (0.55f32 - (((k) as f32) * 0.13f32))), GLOW);
}
}
}
Kind::STORM => {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), (1.0f32 - f), STAR);
}
Kind::ORBIT => {
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (f * 0.5f32))), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), ((1.0f32 - f) * 0.9f32), STAR);
}
Kind::INFERNO => {
if (p.clone().shape.get() == STAR) {
let _ = out.sprite(x, y, z, p.clone().size.get(), (16771488i32), (1.0f32 - f), STAR);
break 's23;
}
let mut flicker: f32 = (0.85f32 + (0.15f32 * ((math::sin_f64(((((p.clone().age.get() * 30.0f32) + (p.clone().seed.get() * 50.0f32))) as f64))) as f32)));
let mut c: i32 = (if (s.color == (0i32)) { (if (f < 0.25f32) { mix((16774064i32), (16756782i32), (f / 0.25f32)) } else { mix((16756782i32), (13051916i32), ((f - 0.25f32) / 0.75f32)) }) } else { color_5_ksfff(self.kind.get(), s, f, p.clone().seed.get(), self.time.get()) });
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (0.65f32 * f))), c, (((math::pow_f64((((1.0f32 - f)) as f64), 1.4f64)) as f32) * flicker), GLOW);
}
Kind::BLOOM => {
let mut alpha: f32 = math::min_f32(1.0f32, math::min_f32((p.clone().age.get() * 2.0f32), ((p.clone().life.get() - p.clone().age.get()) * 1.5f32)));
if (p.clone().shape.get() == GLOW) {
let mut blink: f32 = ((math::max_f64(0.0f64, math::sin_f64(((((p.clone().age.get() * 3.4f32) + (p.clone().seed.get() * 20.0f32))) as f64)))) as f32);
let _ = out.sprite(x, y, z, p.clone().size.get(), (if (s.color == (0i32)) { (15269770i32) } else { color_5_ksfff(self.kind.get(), s, 0.5f32, p.clone().seed.get(), self.time.get()) }), (alpha * blink), GLOW);
} else {
let _ = out.sprite(x, y, z, (p.clone().size.get() * 0.8f32), color_5_ksfff(self.kind.get(), s, 1.0f32, p.clone().seed.get(), self.time.get()), (alpha * 0.9f32), LEAF);
}
}
Kind::HEART => {
let mut grow: f32 = math::min_f32(1.0f32, (p.clone().age.get() * 3.0f32));
let mut alpha: f32 = math::min_f32(1.0f32, ((p.clone().life.get() - p.clone().age.get()) * 1.6f32));
let _ = out.sprite(x, y, z, (p.clone().size.get() * grow), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), alpha, HEART);
}
Kind::AURORA => {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), ((1.0f32 - f) * 0.9f32), STAR);
}
Kind::HOLOGRAM => {
let mut alpha: f32 = (math::min_f32(1.0f32, math::min_f32((p.clone().age.get() * 4.0f32), ((p.clone().life.get() - p.clone().age.get()) * 1.8f32))) * (0.55f32 + (0.45f32 * ((math::abs_f64(math::sin_f64(((((p.clone().age.get() * 14.0f32) + (p.clone().seed.get() * 30.0f32))) as f64)))) as f32))));
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), alpha, p.clone().shape.get());
}
Kind::FESTIVE => {
let mut alpha: f32 = math::min_f32(1.0f32, math::min_f32((p.clone().age.get() * 2.0f32), ((p.clone().life.get() - p.clone().age.get()) * 1.5f32)));
let _ = out.sprite(x, y, z, p.clone().size.get(), (if (s.color == (0i32)) { (15398655i32) } else { color_5_ksfff(self.kind.get(), s, 0.5f32, p.clone().seed.get(), self.time.get()) }), (alpha * 0.9f32), STAR);
}
Kind::MATRIX => {
}
_ => {
let _ = self.draw_particle(p.clone(), s, x, y, z, f, out);
}
}
}
}
}

pub fn orbs_per_ring(mut s: Settings) -> i32 {
return math::max_i32((1i32), math::round_f32((1.5f32 * s.density)));
}

pub fn orbit_star(mut ring: i32, mut j: i32, mut s: Settings, mut time: f32) -> Arr<f32> {
let mut n: i32 = Emitter::orbs_per_ring(s);
let mut dir: f32 = ((if ((ring).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
let mut theta: f32 = ((((dir * time) * (1.5f32 + (0.35f32 * ((ring) as f32)))) + (((j) as f32) * ((((std::f64::consts::PI * 2.0f64) / ((n) as f64))) as f32))) + ((ring) as f32));
return Emitter::ring_point(ring, theta, s, time);
}

pub fn ring_point(mut ring: i32, mut theta: f32, mut s: Settings, mut time: f32) -> Arr<f32> {
let mut r: f32 = (0.85f32 * s.size);
let mut incl: f32 = 0.5f32;
let mut node: f32 = ((((ring) as f32) * ((((std::f64::consts::PI * 2.0f64) / 3.0f64)) as f32)) + (time * 0.12f32));
let mut x: f32 = (r * ((math::cos_f64(((theta) as f64))) as f32));
let mut z: f32 = (r * ((math::sin_f64(((theta) as f64))) as f32));
let mut y: f32 = ((-z) * ((math::sin_f64(((incl) as f64))) as f32));
{ z = (z * ((math::cos_f64(((incl) as f64))) as f32)); };
let mut xr: f32 = ((x * ((math::cos_f64(((node) as f64))) as f32)) - (z * ((math::sin_f64(((node) as f64))) as f32)));
let mut zr: f32 = ((x * ((math::sin_f64(((node) as f64))) as f32)) + (z * ((math::cos_f64(((node) as f64))) as f32)));
return Arr::of(vec![xr, (1.0f32 + y), zr]);
}

pub fn draw_orbit(&self, mut s: Settings, mut out: &dyn Out) {
let mut n: i32 = Emitter::orbs_per_ring(s);
{
let mut ring: i32 = (0i32);
let mut first__ = true;
'l25: loop {
if !first__ {
{ let o__ = ring; let v__ = (o__).wrapping_add(1i32); ring = v__; };
}
first__ = false;
if !((ring < (3i32))) { break 'l25; }
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (((ring) as f32) / 2.0f32), (((ring) as f32) * 0.33f32), self.time.get());
let mut dir: f32 = ((if ((ring).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l26: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < n)) { break 'l26; }
let mut theta: f32 = ((((dir * self.time.get()) * (1.5f32 + (0.35f32 * ((ring) as f32)))) + (((j) as f32) * ((((std::f64::consts::PI * 2.0f64) / ((n) as f64))) as f32))) + ((ring) as f32));
let mut p: Arr<f32> = Emitter::ring_point(ring, theta, s, self.time.get());
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.17f32 * s.size), c, 1.0f32, GLOW);
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.06f32 * s.size), (16777215i32), 0.95f32, GLOW);
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l27: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (14i32))) { break 'l27; }
let mut q: Arr<f32> = Emitter::ring_point(ring, (theta - ((dir * ((k) as f32)) * 0.06f32)), s, self.time.get());
let mut fade: f32 = (1.0f32 - (((k) as f32) / 15.0f32));
let _ = out.sprite(q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), ((0.12f32 * s.size) * fade), c, (0.6f32 * fade), GLOW);
}
}
}
}
}
}
}

pub fn draw_frost(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut h: f32 = 2.15f32;
let mut stars: i32 = (14i32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l28: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < stars)) { break 'l28; }
let mut a: f32 = ((((i) as f32) * ((((std::f64::consts::PI * 2.0f64) / ((stars) as f64))) as f32)) + (self.time.get() * 0.6f32));
let mut twinkle: f32 = (0.5f32 + (0.5f32 * ((math::sin_f64(((((self.time.get() * 4.0f32) + (((i) as f32) * 1.7f32))) as f64))) as f32)));
let mut r: f32 = (0.34f32 * sz);
let mut x: f32 = (r * ((math::cos_f64(((a) as f64))) as f32));
let mut z: f32 = (r * ((math::sin_f64(((a) as f64))) as f32));
let mut y: f32 = (h + (0.03f32 * ((math::sin_f64(((((a * 3.0f32) + (self.time.get() * 2.0f32))) as f64))) as f32)));
let _ = out.sprite(x, y, z, ((0.07f32 + (0.05f32 * twinkle)) * sz), color_5_ksfff(self.kind.get(), s, (if ((i).wrapping_rem((2i32)) == (0i32)) { 0.0f32 } else { 0.7f32 }), (((i) as f32) / ((stars) as f32)), self.time.get()), (0.6f32 + (0.4f32 * twinkle)), STAR);
}
}
let _ = out.sprite(0.0f32, h, 0.0f32, (0.8f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), 0.22f32, DISC);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.4f32 * sz), color_5_ksfff(self.kind.get(), s, 0.8f32, 0.0f32, self.time.get()), 0.16f32, DISC);
}

pub fn draw_void(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.9f32 * sz), color_5_ksfff(self.kind.get(), s, 0.1f32, 0.0f32, self.time.get()), (0.26f32 + (0.06f32 * ((math::sin_f64((((self.time.get() * 2.4f32)) as f64))) as f32))), DISC);
let _ = self.rune_ring(out, s, (0.95f32 * sz), (28i32), (self.time.get() * 0.35f32), (0.045f32 * sz), 0.05f32);
let _ = self.rune_ring(out, s, (0.62f32 * sz), (18i32), ((-self.time.get()) * 0.55f32), (0.035f32 * sz), 0.07f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l29: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l29; }
let mut a: f32 = ((((i) as f32) * (((std::f64::consts::PI / 3.0f64)) as f32)) + (self.time.get() * 0.35f32));
let mut pulse: f32 = (0.5f32 + (0.5f32 * ((math::sin_f64(((((self.time.get() * 3.0f32) + ((i) as f32))) as f64))) as f32)));
let _ = out.sprite(((0.79f32 * sz) * ((math::cos_f64(((a) as f64))) as f32)), 0.06f32, ((0.79f32 * sz) * ((math::sin_f64(((a) as f64))) as f32)), (0.09f32 * sz), color_5_ksfff(self.kind.get(), s, 0.9f32, (((i) as f32) / 6.0f32), self.time.get()), (0.5f32 + (0.5f32 * pulse)), STAR);
}
}
}

pub fn rune_ring(&self, mut out: &dyn Out, mut s: Settings, mut r: f32, mut segments: i32, mut turn: f32, mut width: f32, mut y: f32) {
let mut step: f32 = ((((std::f64::consts::PI * 2.0f64) / ((segments) as f64))) as f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l30: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < segments)) { break 'l30; }
let mut a1: f32 = (turn + (((i) as f32) * step));
let mut a2: f32 = (a1 + (step * 0.62f32));
let mut pulse: f32 = ((math::pow_f64((0.5f64 + (0.5f64 * math::sin_f64(((((self.time.get() * 2.4f32) + (((i) as f32) * 0.7f32))) as f64)))), 2.0f64)) as f32);
let _ = out.beam((r * ((math::cos_f64(((a1) as f64))) as f32)), y, (r * ((math::sin_f64(((a1) as f64))) as f32)), (r * ((math::cos_f64(((a2) as f64))) as f32)), y, (r * ((math::sin_f64(((a2) as f64))) as f32)), width, color_5_ksfff(self.kind.get(), s, pulse, (((i) as f32) / ((segments) as f32)), self.time.get()), (0.35f32 + (0.65f32 * pulse)));
}
}
}

pub fn draw_rain(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut glyph: f32 = (0.105f32 * sz);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.2f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), 0.18f32, DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l31: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (self.rain_angle.get().len() as i32))) { break 'l31; }
let mut a: f32 = self.rain_angle.get().get(i);
let mut r: f32 = ((if ((i).wrapping_rem((2i32)) == (0i32)) { 0.78f32 } else { 0.94f32 }) * sz);
let mut nx: f32 = ((math::cos_f64(((a) as f64))) as f32);
let mut nz: f32 = ((math::sin_f64(((a) as f64))) as f32);
let mut tick: i64 = (((self.time.get() * 9.0f32)) as i64);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l32: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < self.rain_length.get().get(i))) { break 'l32; }
let mut y: f32 = (self.rain_head.get().get(i) + (((k) as f32) * RAIN_STEP));
if ((y < 0.0f32) || (y > 2.7f32)) {
continue 'l32;
}
let mut fade: f32 = (1.0f32 - (((k) as f32) / ((self.rain_length.get().get(i)) as f32)));
let mut h: i64 = (((self.rain_seed.get().get(i)).wrapping_mul((31i64))).wrapping_add((((k).wrapping_mul((977i32))) as i64))).wrapping_add((if (k == (0i32)) { tick } else { (tick).wrapping_div(((((3i32)).wrapping_add((k).wrapping_rem((4i32)))) as i64)) }));
let mut g: i32 = ((math::floor_mod_i64((h ^ (((h) as u64).wrapping_shr(((17i32)) as u32) as i64)), ((string::length(GLYPHS)) as i64))) as i32);
let mut c: i32 = (if (k == (0i32)) { (if (s.color == (0i32)) { (15269870i32) } else { (16777215i32) }) } else { color_5_ksfff(self.kind.get(), s, (0.4f32 + (0.6f32 * (1.0f32 - fade))), (((i) as f32) / (((self.rain_angle.get().len() as i32)) as f32)), self.time.get()) });
let mut edge: f32 = math::min_f32(1.0f32, math::min_f32((y * 3.0f32), ((2.7f32 - y) * 2.5f32)));
let mut alpha: f32 = ((if (k == (0i32)) { 1.0f32 } else { ((0.95f32 * fade) * fade) }) * edge);
let _ = out.panel((r * nx), y, (r * nz), glyph, glyph, nx, nz, (CELL_GLYPH).wrapping_add(g), c, alpha);
let _ = out.panel((r * nx), y, (r * nz), glyph, glyph, (-nz), nx, (CELL_GLYPH).wrapping_add(g), c, (alpha * 0.8f32));
if (k == (0i32)) {
let _ = out.sprite((r * nx), y, (r * nz), (glyph * 2.4f32), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), (0.35f32 * edge), GLOW);
}
}
}
let mut top: f32 = math::min_f32(2.7f32, (self.rain_head.get().get(i) + (((self.rain_length.get().get(i)) as f32) * RAIN_STEP)));
let mut bottom: f32 = math::max_f32(0.0f32, self.rain_head.get().get(i));
if (top > bottom) {
let _ = out.beam((r * nx), bottom, (r * nz), (r * nx), top, (r * nz), (0.03f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), 0.16f32);
}
}
}
}

pub fn draw_vines(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut period: f32 = 7.0f32;
let mut segments: i32 = (30i32);
{
let mut v: i32 = (0i32);
let mut first__ = true;
'l33: loop {
if !first__ {
{ let o__ = v; let v__ = (o__).wrapping_add(1i32); v = v__; };
}
first__ = false;
if !((v < (3i32))) { break 'l33; }
let mut phase: f32 = ((self.time.get() + ((((v) as f32) * period) / 3.0f32)) % period);
let mut grown: f32 = math::min_f32(1.0f32, (phase / 4.0f32));
let mut fade: f32 = (if (phase > (period - 1.2f32)) { ((period - phase) / 1.2f32) } else { 1.0f32 });
if (fade <= 0.0f32) {
continue 'l33;
}
let mut a0: f32 = ((((v) as f32) * ((((std::f64::consts::PI * 2.0f64) / 3.0f64)) as f32)) + 0.4f32);
let mut shown: i32 = math::max_i32((1i32), math::round_f32((((segments) as f32) * grown)));
let mut prev: Arr<f32> = Default::default();
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l34: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i <= shown)) { break 'l34; }
let mut f: f32 = (((i) as f32) / ((segments) as f32));
let mut a: f32 = ((a0 + (f * (((std::f64::consts::PI * 2.3f64)) as f32))) + (0.08f32 * ((math::sin_f64((((((self.time.get() * 0.8f32) + ((v) as f32)) + (f * 6.0f32))) as f64))) as f32)));
let mut r: f32 = ((0.42f32 + (0.07f32 * ((math::sin_f64(((((f * 11.0f32) + (((v).wrapping_mul((2i32))) as f32))) as f64))) as f32))) * sz);
let mut q: Arr<f32> = Arr::of(vec![(r * ((math::cos_f64(((a) as f64))) as f32)), (0.04f32 + ((f * 2.0f32) * sz)), (r * ((math::sin_f64(((a) as f64))) as f32))]);
if !prev.clone().is_null() {
let mut c: i32 = mix((3046706i32), color_5_ksfff(self.kind.get(), s, 0.0f32, (((v) as f32) / 3.0f32), self.time.get()), f);
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), ((0.09f32 - (0.045f32 * f)) * sz), c, fade);
}
if (((i > (0i32)) && ((i).wrapping_rem((3i32)) == (0i32))) && (i < shown)) {
let mut out1: f32 = (if (((i).wrapping_div((3i32))).wrapping_rem((2i32)) == (0i32)) { 1.18f32 } else { 0.82f32 });
let mut unfold: f32 = math::min_f32(1.0f32, ((((shown).wrapping_sub(i)) as f32) / 4.0f32));
let mut leaf: i32 = (if (s.color == (0i32)) { mix((4173386i32), (10216299i32), ((((i).wrapping_rem((5i32))) as f32) / 4.0f32)) } else { color_5_ksfff(self.kind.get(), s, 0.2f32, ((((v) as f32) / 3.0f32) + ((i) as f32)), self.time.get()) });
let _ = out.sprite((q.clone().get((0i32)) * out1), (q.clone().get((1i32)) + 0.03f32), (q.clone().get((2i32)) * out1), ((0.11f32 * sz) * unfold), leaf, fade, LEAF);
}
{ prev = q.clone(); };
}
}
if ((grown >= 1.0f32) && !prev.clone().is_null()) {
let mut open: f32 = math::min_f32(1.0f32, ((phase - 4.0f32) / 0.8f32));
let mut petal: i32 = color_5_ksfff(self.kind.get(), s, 1.0f32, (((v) as f32) / 3.0f32), self.time.get());
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l35: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (5i32))) { break 'l35; }
let mut pa: f32 = ((((k) as f32) * 1.2566f32) + (self.time.get() * 0.3f32));
let mut pr: f32 = ((0.07f32 * sz) * open);
let _ = out.sprite((prev.clone().get((0i32)) + (pr * ((math::cos_f64(((pa) as f64))) as f32))), (prev.clone().get((1i32)) + 0.02f32), (prev.clone().get((2i32)) + (pr * ((math::sin_f64(((pa) as f64))) as f32))), ((0.06f32 * sz) * open), petal, (0.95f32 * fade), GLOW);
}
}
let _ = out.sprite(prev.clone().get((0i32)), (prev.clone().get((1i32)) + 0.02f32), prev.clone().get((2i32)), ((0.05f32 * sz) * open), (16774304i32), fade, STAR);
}
}
}
}

pub fn draw_heart_ring(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut beat: f32 = (self.time.get() % 1.1f32);
let mut pulse: f32 = (((math::exp_f64((-math::pow_f64(((((beat) as f64) - 0.05f64) / 0.07f64), 2.0f64))) + (0.7f64 * math::exp_f64((-math::pow_f64(((((beat) as f64) - 0.3f64) / 0.07f64), 2.0f64)))))) as f32);
let _ = out.sprite(0.0f32, 1.15f32, 0.0f32, ((0.55f32 + (0.12f32 * pulse)) * sz), color_5_ksfff(self.kind.get(), s, 0.9f32, 0.0f32, self.time.get()), (0.06f32 + (0.08f32 * pulse)), GLOW);
let mut hearts: i32 = (8i32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l36: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < hearts)) { break 'l36; }
let mut a: f32 = ((((i) as f32) * ((((std::f64::consts::PI * 2.0f64) / ((hearts) as f64))) as f32)) + (self.time.get() * 0.7f32));
let mut r: f32 = (0.78f32 * sz);
let mut y: f32 = (1.1f32 + (0.08f32 * ((math::sin_f64(((((self.time.get() * 1.5f32) + ((i) as f32))) as f64))) as f32)));
let _ = out.sprite((r * ((math::cos_f64(((a) as f64))) as f32)), y, (r * ((math::sin_f64(((a) as f64))) as f32)), ((0.11f32 + (0.05f32 * pulse)) * sz), color_5_ksfff(self.kind.get(), s, (0.5f32 + (0.5f32 * pulse)), (((i) as f32) / ((hearts) as f32)), self.time.get()), (0.75f32 + (0.25f32 * pulse)), HEART);
}
}
}

pub fn draw_aurora(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut segments: i32 = (30i32);
let mut r: f32 = (1.15f32 * sz);
let mut width: f32 = ((((((std::f64::consts::PI * 2.0f64) * ((r) as f64)) / ((segments) as f64))) as f32) * 1.25f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l37: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < segments)) { break 'l37; }
let mut a: f32 = ((((i) as f32) * ((((std::f64::consts::PI * 2.0f64) / ((segments) as f64))) as f32)) + (self.time.get() * 0.12f32));
let mut wave: f32 = ((math::sin_f64(((((self.time.get() * 0.9f32) + (((i) as f32) * 0.45f32))) as f64))) as f32);
let mut rr: f32 = (r * (1.0f32 + (0.06f32 * ((math::sin_f64(((((self.time.get() * 1.3f32) + (((i) as f32) * 0.8f32))) as f64))) as f32))));
let mut h: f32 = ((1.0f32 + (0.35f32 * wave)) * sz);
let mut bottom: f32 = (0.45f32 + (0.12f32 * ((math::sin_f64(((((self.time.get() * 0.7f32) + (((i) as f32) * 0.3f32))) as f64))) as f32)));
let mut nx: f32 = ((math::cos_f64(((a) as f64))) as f32);
let mut nz: f32 = ((math::sin_f64(((a) as f64))) as f32);
let mut f: f32 = (((0.5f64 + (0.5f64 * math::sin_f64(((((self.time.get() * 0.35f32) + (((i) as f32) * 0.21f32))) as f64))))) as f32);
let mut shimmer: f32 = (0.45f32 + (0.25f32 * ((math::sin_f64(((((self.time.get() * 2.2f32) + (((i) as f32) * 1.3f32))) as f64))) as f32)));
let _ = out.panel((rr * nx), (bottom + (h / 2.0f32)), (rr * nz), width, h, nx, nz, CELL_CURTAIN, color_5_ksfff(self.kind.get(), s, f, (((i) as f32) / ((segments) as f32)), self.time.get()), shimmer);
}
}
}

pub fn draw_festive(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.3f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), 0.14f32, DISC);
let mut segments: i32 = (48i32);
let mut turns: f32 = 2.5f32;
let mut r: f32 = (0.7f32 * sz);
let mut px: f32 = 0.0f32;
let mut py: f32 = 0.0f32;
let mut pz: f32 = 0.0f32;
let mut bulb_colors: Arr<i32> = Arr::of(vec![(16726843i32), (16765517i32), (3920239i32), (5082367i32)]);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l38: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i <= segments)) { break 'l38; }
let mut f: f32 = (((i) as f32) / ((segments) as f32));
let mut a: f32 = (((f * turns) * (((std::f64::consts::PI * 2.0f64)) as f32)) + (self.time.get() * 0.5f32));
let mut rr: f32 = (r * (1.05f32 - (f * 0.45f32)));
let mut x: f32 = (rr * ((math::cos_f64(((a) as f64))) as f32));
let mut y: f32 = (0.15f32 + (f * 1.9f32));
let mut z: f32 = (rr * ((math::sin_f64(((a) as f64))) as f32));
if (i > (0i32)) {
let _ = out.beam(px, py, pz, x, y, z, (0.03f32 * sz), (if (s.color == (0i32)) { (1997372i32) } else { color_5_ksfff(self.kind.get(), s, 1.0f32, f, self.time.get()) }), 0.7f32);
}
if ((i).wrapping_rem((3i32)) == (0i32)) {
let mut chase: f32 = (0.5f32 + (0.5f32 * ((math::cos_f64(((((((f * 6.0f32) - (self.time.get() * 1.6f32))) as f64) * std::f64::consts::PI) * 2.0f64))) as f32)));
let mut c: i32 = (if (s.color == (0i32)) { bulb_colors.clone().get(((i).wrapping_div((3i32))).wrapping_rem((bulb_colors.clone().len() as i32))) } else { color_5_ksfff(self.kind.get(), s, ((((i).wrapping_div((3i32))).wrapping_rem((2i32))) as f32), f, self.time.get()) });
let _ = out.sprite(x, y, z, (0.07f32 * sz), c, (0.45f32 + (0.55f32 * chase)), GLOW);
}
{ px = x; };
{ py = y; };
{ pz = z; };
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l39: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l39; }
let mut a: f32 = (((-self.time.get()) * 0.7f32) + (((i) as f32) * (((std::f64::consts::PI / 3.0f64)) as f32)));
let mut y: f32 = ((0.5f32 + ((((i).wrapping_rem((3i32))) as f32) * 0.55f32)) + (0.05f32 * ((math::sin_f64(((((self.time.get() * 2.0f32) + ((i) as f32))) as f64))) as f32)));
let mut br: f32 = (0.95f32 * sz);
let mut c: i32 = (if (s.color == (0i32)) { (if ((i).wrapping_rem((2i32)) == (0i32)) { (16726843i32) } else { (16765517i32) }) } else { color_5_ksfff(self.kind.get(), s, (((i).wrapping_rem((2i32))) as f32), (((i) as f32) / 6.0f32), self.time.get()) });
let _ = out.sprite((br * ((math::cos_f64(((a) as f64))) as f32)), y, (br * ((math::sin_f64(((a) as f64))) as f32)), (0.11f32 * sz), c, 0.9f32, GLOW);
let _ = out.sprite((br * ((math::cos_f64(((a) as f64))) as f32)), (y + 0.03f32), (br * ((math::sin_f64(((a) as f64))) as f32)), (0.04f32 * sz), (16777215i32), 0.8f32, GLOW);
}
}
let mut twinkle: f32 = (0.75f32 + (0.25f32 * ((math::sin_f64((((self.time.get() * 4.0f32)) as f64))) as f32)));
let _ = out.sprite(0.0f32, (2.25f32 * math::max_f32(0.85f32, (sz * 0.9f32))), 0.0f32, ((0.28f32 * sz) * twinkle), (if (s.color == (0i32)) { (16769658i32) } else { color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get()) }), 1.0f32, STAR);
let _ = out.sprite(0.0f32, (2.25f32 * math::max_f32(0.85f32, (sz * 0.9f32))), 0.0f32, (0.5f32 * sz), (if (s.color == (0i32)) { (16765517i32) } else { color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get()) }), 0.25f32, GLOW);
}

pub fn draw_hex(&self, mut out: &dyn Out, mut r: f32, mut y: f32, mut rot: f32, mut rgb: i32, mut alpha: f32, mut width: f32) {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l40: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l40; }
let mut a1: f32 = (rot + (((i) as f32) * (((std::f64::consts::PI / 3.0f64)) as f32)));
let mut a2: f32 = (a1 + (((std::f64::consts::PI / 3.0f64)) as f32));
let _ = out.beam((r * ((math::cos_f64(((a1) as f64))) as f32)), y, (r * ((math::sin_f64(((a1) as f64))) as f32)), (r * ((math::cos_f64(((a2) as f64))) as f32)), y, (r * ((math::sin_f64(((a2) as f64))) as f32)), width, rgb, alpha);
}
}
}

pub fn draw_hologram(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.4f32 * sz), color_5_ksfff(self.kind.get(), s, 0.2f32, 0.0f32, self.time.get()), 0.16f32, DISC);
let _ = self.draw_hex(out, (0.9f32 * sz), 0.04f32, (self.time.get() * 0.35f32), color_5_ksfff(self.kind.get(), s, 0.1f32, 0.0f32, self.time.get()), 0.85f32, (0.022f32 * sz));
let _ = self.draw_hex(out, (0.84f32 * sz), 0.04f32, (self.time.get() * 0.35f32), color_5_ksfff(self.kind.get(), s, 0.1f32, 0.0f32, self.time.get()), 0.35f32, (0.01f32 * sz));
let _ = self.draw_hex(out, (0.55f32 * sz), 0.04f32, ((-self.time.get()) * 0.6f32), color_5_ksfff(self.kind.get(), s, 0.85f32, 0.0f32, self.time.get()), 0.7f32, (0.018f32 * sz));
let _ = Emitter::ring(out, (0.3f32 * sz), 0.04f32, (48i32), (0.01f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), 0.6f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l41: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l41; }
let mut a: f32 = ((self.time.get() * 0.35f32) + (((i) as f32) * (((std::f64::consts::PI / 3.0f64)) as f32)));
let mut flick: f32 = (0.45f32 + (0.35f32 * ((math::sin_f64(((((self.time.get() * 4.0f32) + (((i) as f32) * 1.7f32))) as f64))) as f32)));
let _ = out.beam(((0.9f32 * sz) * ((math::cos_f64(((a) as f64))) as f32)), 0.04f32, ((0.9f32 * sz) * ((math::sin_f64(((a) as f64))) as f32)), ((0.9f32 * sz) * ((math::cos_f64(((a) as f64))) as f32)), (0.55f32 + (0.2f32 * flick)), ((0.9f32 * sz) * ((math::sin_f64(((a) as f64))) as f32)), (0.02f32 * sz), color_5_ksfff(self.kind.get(), s, 0.3f32, (((i) as f32) / 6.0f32), self.time.get()), (0.35f32 * flick));
}
}
let mut lines: i32 = (14i32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l42: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < lines)) { break 'l42; }
let mut y: f32 = (0.08f32 + ((((((k) as f32) + (self.time.get() * 0.25f32)) % ((lines) as f32)) / ((lines) as f32)) * 2.05f32));
let mut edge: f32 = math::min_f32(1.0f32, math::min_f32((y * 4.0f32), ((2.15f32 - y) * 3.0f32)));
let _ = Emitter::ring(out, (0.64f32 * sz), y, (64i32), (0.006f32 * sz), color_5_ksfff(self.kind.get(), s, 0.15f32, (((k) as f32) / ((lines) as f32)), self.time.get()), (0.22f32 * edge));
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l43: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l43; }
let mut f: f32 = (((self.time.get() * 0.32f32) + (((k) as f32) * 0.5f32)) % 1.0f32);
let mut y: f32 = (0.05f32 + (f * 2.1f32));
let mut r: f32 = ((0.6f32 + (0.08f32 * ((math::sin_f64(((((self.time.get() * 2.0f32) + (((k).wrapping_mul((3i32))) as f32))) as f64))) as f32))) * sz);
let mut alpha: f32 = (((math::sin_f64((std::f64::consts::PI * ((f) as f64)))) as f32) * 0.9f32);
let _ = Emitter::ring(out, r, y, (96i32), (0.014f32 * sz), color_5_ksfff(self.kind.get(), s, f, 0.0f32, self.time.get()), alpha);
let _ = Emitter::ring(out, (r * 1.02f32), (y - (0.035f32 * sz)), (96i32), (0.008f32 * sz), color_5_ksfff(self.kind.get(), s, f, 0.5f32, self.time.get()), (alpha * 0.45f32));
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l44: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (14i32))) { break 'l44; }
let mut outer: bool = ((i).wrapping_rem((2i32)) == (0i32));
let mut a: f32 = ((if outer { (self.time.get() * 0.5f32) } else { ((-self.time.get()) * 0.35f32) }) + (((i) as f32) * ((((std::f64::consts::PI * 2.0f64) / 14.0f64)) as f32)));
let mut r: f32 = ((if outer { 0.8f32 } else { 0.7f32 }) * sz);
let mut y: f32 = ((0.3f32 + ((((i) as f32) * 0.29f32) % 1.75f32)) + (0.06f32 * ((math::sin_f64(((((self.time.get() * 1.5f32) + ((i) as f32))) as f64))) as f32)));
let mut g: i32 = ((math::floor_mod_i64(((((self.time.get() * 3.0f32)) as i64)).wrapping_add((((i) as i64)).wrapping_mul((5i64))), ((string::length(GLYPHS)) as i64))) as i32);
let mut nx: f32 = ((math::cos_f64(((a) as f64))) as f32);
let mut nz: f32 = ((math::sin_f64(((a) as f64))) as f32);
let mut gs: f32 = ((if outer { 0.12f32 } else { 0.09f32 }) * sz);
let _ = out.panel((r * nx), y, (r * nz), gs, gs, nx, nz, (CELL_GLYPH).wrapping_add(g), color_5_ksfff(self.kind.get(), s, (0.2f32 + (0.6f32 * ((((i).wrapping_rem((3i32))) as f32) / 2.0f32))), (((i) as f32) / 14.0f32), self.time.get()), 0.9f32);
let _ = out.panel((r * nx), y, (r * nz), gs, gs, (-nz), nx, (CELL_GLYPH).wrapping_add(g), color_5_ksfff(self.kind.get(), s, 0.2f32, (((i) as f32) / 14.0f32), self.time.get()), 0.7f32);
}
}
}

pub fn ring(mut out: &dyn Out, mut r: f32, mut y: f32, mut segments: i32, mut width: f32, mut color: i32, mut alpha: f32) {
if (alpha <= 0.01f32) {
return;
}
let mut step: f32 = ((((std::f64::consts::PI * 2.0f64) / ((segments) as f64))) as f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l45: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < segments)) { break 'l45; }
let mut a1: f32 = (((i) as f32) * step);
let mut a2: f32 = (a1 + step);
let _ = out.beam((r * ((math::cos_f64(((a1) as f64))) as f32)), y, (r * ((math::sin_f64(((a1) as f64))) as f32)), (r * ((math::cos_f64(((a2) as f64))) as f32)), y, (r * ((math::sin_f64(((a2) as f64))) as f32)), width, color, alpha);
}
}
}

pub fn draw_storm(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut r: f32 = (0.42f32 * sz);
let _ = out.sprite(0.0f32, 1.0f32, 0.0f32, (1.3f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), (0.05f32 + (0.04f32 * ((math::abs_f64(math::sin_f64((((self.time.get() * 17.0f32)) as f64)))) as f32))), GLOW);
'l46: for mut arc in self.arcs.get().snapshot() {
let mut jitter: Rc<JRandom> = JRandom::new((arc.clone().seed.get()).wrapping_add((((arc.clone().age.get() * 30.0f32)) as i64)));
let mut points: i32 = (7i32);
let mut xs: Arr<f32> = Arr::<f32>::new(points);
let mut ys: Arr<f32> = Arr::<f32>::new(points);
let mut zs: Arr<f32> = Arr::<f32>::new(points);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l47: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < points)) { break 'l47; }
let mut f: f32 = (((i) as f32) / (((points).wrapping_sub((1i32))) as f32));
let mut a: f32 = (arc.clone().a1.get() + ((arc.clone().a2.get() - arc.clone().a1.get()) * f));
let mut h: f32 = (arc.clone().h1.get() + ((arc.clone().h2.get() - arc.clone().h1.get()) * f));
let mut rr: f32 = (r + (if ((i == (0i32)) || (i == (points).wrapping_sub((1i32)))) { 0.0f32 } else { (((jitter.clone().next_float() - 0.5f32) * 0.22f32) * sz) }));
{ let a__ = xs.clone(); let i__ = i; let v__ = (rr * ((math::cos_f64(((a) as f64))) as f32)); a__.set(i__, v__.clone()); };
{ let a__ = zs.clone(); let i__ = i; let v__ = (rr * ((math::sin_f64(((a) as f64))) as f32)); a__.set(i__, v__.clone()); };
{ let a__ = ys.clone(); let i__ = i; let v__ = (h + (if ((i == (0i32)) || (i == (points).wrapping_sub((1i32)))) { 0.0f32 } else { (((jitter.clone().next_float() - 0.5f32) * 0.18f32) * sz) })); a__.set(i__, v__.clone()); };
}
}
let mut f: f32 = (arc.clone().age.get() / arc.clone().life.get());
let mut alpha: f32 = ((1.0f32 - f) * (0.7f32 + (0.3f32 * jitter.clone().next_float())));
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (if ((arc.clone().seed.get() & (1i64)) == (0i64)) { 0.0f32 } else { 1.0f32 }), ((((arc.clone().seed.get() & (255i64))) as f32) / 255.0f32), self.time.get());
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l48: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (points).wrapping_sub((1i32)))) { break 'l48; }
let _ = out.beam(xs.clone().get(i), ys.clone().get(i), zs.clone().get(i), xs.clone().get((i).wrapping_add((1i32))), ys.clone().get((i).wrapping_add((1i32))), zs.clone().get((i).wrapping_add((1i32))), (0.17f32 * sz), c, (alpha * 0.65f32));
let _ = out.beam(xs.clone().get(i), ys.clone().get(i), zs.clone().get(i), xs.clone().get((i).wrapping_add((1i32))), ys.clone().get((i).wrapping_add((1i32))), zs.clone().get((i).wrapping_add((1i32))), (0.05f32 * sz), (16777215i32), alpha);
}
}
let _ = out.sprite(xs.clone().get((points).wrapping_sub((1i32))), ys.clone().get((points).wrapping_sub((1i32))), zs.clone().get((points).wrapping_sub((1i32))), (0.12f32 * sz), c, alpha, GLOW);
}
}

pub fn count_3(&self, mut t: f32, mut per_second: f32, mut slot: i32) -> i32 {
{ let a__ = self.debts.get(); let i__ = slot; let o__ = a__.get(i__); let v__ = (o__ + ((t * per_second) * particle_scale())); a__.set(i__, v__); };
let mut n: i32 = ((self.debts.get().get(slot)) as i32);
{ let a__ = self.debts.get(); let i__ = slot; let o__ = a__.get(i__); let v__ = (o__ - ((n) as f32)); a__.set(i__, v__); };
return n;
}

pub fn spawn(&self, mut x: f64, mut y: f64, mut z: f64, mut life: f32, mut size: f32, mut shape: i32) -> Rc<P> {
let mut p: Rc<P> = P::new();
{ let v__ = x; p.clone().x.set(v__.clone()); };
{ let v__ = y; p.clone().y.set(v__.clone()); };
{ let v__ = z; p.clone().z.set(v__.clone()); };
{ let v__ = life; p.clone().life.set(v__.clone()); };
{ let v__ = size; p.clone().size.set(v__.clone()); };
{ let v__ = shape; p.clone().shape.set(v__.clone()); };
let _ = self.add(p.clone());
return p.clone();
}

pub fn fade(mut p: Rc<P>, mut in_: f32, mut out: f32) -> f32 {
return math::max_f32(0.0f32, math::min_f32(1.0f32, math::min_f32((p.clone().age.get() * in_), ((p.clone().life.get() - p.clone().age.get()) * out))));
}

pub fn twinkle(mut p: Rc<P>, mut rate: f32) -> f32 {
return (0.55f32 + (0.45f32 * sin(((p.clone().age.get() * rate) + (p.clone().seed.get() * 40.0f32)))));
}

pub fn emit_seraph(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut k: i32 = self.count_3(t, (3.2f32 * s.density), (0i32));
let mut first__ = true;
'l49: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l49; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.3f32, 1.05f32) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(2.35f32, 2.75f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(5.5f32, 7.0f32), (self.rnd(0.1f32, 0.14f32) * sz), FEATHER);
{ let v__ = (-self.rnd(0.24f32, 0.34f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(1.5f32, 2.3f32); p.clone().spin.set(v__.clone()); };
}
}
{
let mut k: i32 = self.count_3(t, (9.0f32 * s.density), (1i32));
let mut first__ = true;
'l50: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l50; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.25f32, 0.95f32) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(0.1f32, 2.2f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(1.0f32, 1.6f32), (self.rnd(0.045f32, 0.075f32) * sz), SPARKLE);
{ let v__ = self.rnd(0.12f32, 0.3f32); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn emit_galaxy(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut k: i32 = self.count_3(t, (0.7f32 * s.density), (0i32));
let mut first__ = true;
'l51: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l51; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut dir: f32 = ((if self.random.get().next_boolean() { (1i32) } else { (-1i32) }) as f32);
let mut r: f32 = (1.3f32 * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(2.3f32, 2.9f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(0.55f32, 0.8f32), (self.rnd(0.06f32, 0.08f32) * sz), ROLE_STREAK);
{ let v__ = (((-sin(a)) * 2.2f32) * dir); p.clone().vx.set(v__.clone()); };
{ let v__ = ((cos(a) * 2.2f32) * dir); p.clone().vz.set(v__.clone()); };
{ let v__ = (-self.rnd(1.0f32, 1.5f32)); p.clone().vy.set(v__.clone()); };
}
}
{
let mut k: i32 = self.count_3(t, (10.0f32 * s.density), (1i32));
let mut first__ = true;
'l52: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l52; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = ((((math::sqrt_f64(((self.random.get().next_float()) as f64))) as f32) * 1.3f32) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + 0.06f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(1.5f32, 2.4f32), (self.rnd(0.025f32, 0.045f32) * sz), STAR);
{ let v__ = self.rnd(0.25f32, 0.5f32); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn emit_crystal(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = Emitter::shard_count(s);
{
let mut k: i32 = self.count_3(t, (12.0f32 * s.density), (0i32));
let mut first__ = true;
'l53: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l53; }
let mut i: i32 = self.random.get().next_int(n);
let mut at: Arr<f32> = self.shard(i, n, s);
let mut p: Rc<P> = self.spawn(((px + ((at.clone().get((0i32))) as f64)) + ((self.rnd((-0.06f32), 0.06f32)) as f64)), ((py + ((at.clone().get((1i32))) as f64)) + ((self.rnd((-0.12f32), 0.12f32)) as f64)), ((pz + ((at.clone().get((2i32))) as f64)) + ((self.rnd((-0.06f32), 0.06f32)) as f64)), self.rnd(0.9f32, 1.5f32), (self.rnd(0.035f32, 0.06f32) * s.size), SPARKLE);
{ let v__ = self.rnd((-0.1f32), 0.1f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd((-0.18f32), 0.05f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.1f32), 0.1f32); p.clone().vz.set(v__.clone()); };
{ let v__ = i; p.clone().tint.set(v__.clone()); };
}
}
}

pub fn emit_soul(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut k: i32 = self.count_3(t, (14.0f32 * s.density), (0i32));
let mut first__ = true;
'l54: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l54; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.55f32, 0.7f32) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + 0.1f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(1.2f32, 1.8f32), (self.rnd(0.035f32, 0.055f32) * sz), GLOW);
{ let v__ = self.rnd(0.6f32, 1.0f32); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn emit_butterflies(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = Emitter::butterfly_count(s);
{
let mut k: i32 = self.count_3(t, (10.0f32 * s.density), (0i32));
let mut first__ = true;
'l55: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l55; }
let mut i: i32 = self.random.get().next_int(n);
let mut at: Arr<f32> = Emitter::butterfly(i, s, self.time.get());
let mut p: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + ((at.clone().get((1i32))) as f64)), (pz + ((at.clone().get((2i32))) as f64)), self.rnd(1.0f32, 1.6f32), (self.rnd(0.03f32, 0.05f32) * s.size), SPARKLE);
{ let v__ = self.rnd((-0.08f32), 0.08f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (-self.rnd(0.1f32, 0.3f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.08f32), 0.08f32); p.clone().vz.set(v__.clone()); };
{ let v__ = i; p.clone().tint.set(v__.clone()); };
}
}
}

pub fn emit_fireworks(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
{
let mut k: i32 = self.count_3(t, (1.1f32 * s.density), (0i32));
let mut first__ = true;
'l56: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l56; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.55f32, 0.9f32) * s.size);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + 0.1f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(0.55f32, 0.62f32), (0.07f32 * s.size), ROLE_ROCKET);
{ let v__ = ((-cos(a)) * self.rnd(0.1f32, 0.3f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(4.2f32, 4.6f32); p.clone().vy.set(v__.clone()); };
{ let v__ = ((-sin(a)) * self.rnd(0.1f32, 0.3f32)); p.clone().vz.set(v__.clone()); };
}
}
}

pub fn burst(&self, mut rocket: Rc<P>, mut s: Settings) {
let mut sz: f32 = s.size;
let mut type_: i32 = self.random.get().next_int((3i32));
let mut c1: i32 = self.burst_color(s);
let mut c2: i32 = (if (self.random.get().next_float() < 0.35f32) { self.burst_color(s) } else { c1 });
let mut flash: Rc<P> = self.spawn(rocket.clone().x.get(), rocket.clone().y.get(), rocket.clone().z.get(), 0.3f32, (0.7f32 * sz), ROLE_FLASH);
{ let v__ = c1; flash.clone().tint.set(v__.clone()); };
let mut n: i32 = math::round_f32(((((if (type_ == (1i32)) { (30i32) } else { (44i32) })) as f32) * math::min_f32(1.6f32, (0.6f32 + (0.4f32 * s.density)))));
let mut speed: f32 = ((if (type_ == (2i32)) { 1.15f32 } else { 1.6f32 }) * sz);
let mut tilt: f32 = self.rnd(0.3f32, 0.9f32);
let mut turn: f32 = self.rnd(0.0f32, TAU);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l57: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < n)) { break 'l57; }
let mut dx: f32;
let mut dy: f32;
let mut dz: f32;
if (type_ == (1i32)) {
let mut a: f32 = ((((k) as f32) * TAU) / ((n) as f32));
let mut rx: f32 = cos(a);
let mut rz: f32 = sin(a);
let mut ry: f32 = ((-rz) * sin(tilt));
{ let o__ = rz; let v__ = (o__ * cos(tilt)); rz = v__; };
{ dx = ((rx * cos(turn)) - (rz * sin(turn))); };
{ dz = ((rx * sin(turn)) + (rz * cos(turn))); };
{ dy = ry; };
} else {
{ dy = self.rnd((-1.0f32), 1.0f32); };
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut rr: f32 = ((math::sqrt_f64((((1.0f32 - (dy * dy))) as f64))) as f32);
{ dx = (rr * cos(a)); };
{ dz = (rr * sin(a)); };
}
let mut v: f32 = (speed * self.rnd(0.85f32, 1.05f32));
let mut p: Rc<P> = self.spawn(rocket.clone().x.get(), rocket.clone().y.get(), rocket.clone().z.get(), (if (type_ == (2i32)) { self.rnd(1.6f32, 2.1f32) } else { self.rnd(0.95f32, 1.35f32) }), (self.rnd(0.065f32, 0.085f32) * sz), (if (type_ == (2i32)) { ROLE_WILLOW } else { ROLE_SPARK }));
{ let v__ = ((dx * v) + (rocket.clone().vx.get() * 0.3f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = ((dy * v) + (rocket.clone().vy.get() * 0.15f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = ((dz * v) + (rocket.clone().vz.get() * 0.3f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = (if ((type_ == (2i32)) && (s.color == (0i32))) { (16761948i32) } else { (if ((k).wrapping_rem((2i32)) == (0i32)) { c1 } else { c2 }) }); p.clone().tint.set(v__.clone()); };
}
}
}

pub fn burst_color(&self, mut s: Settings) -> i32 {
if (s.color == (0i32)) {
return FIREWORK_COLORS.with(Arr::clone).get(self.random.get().next_int((6i32)));
}
if (s.color == RAINBOW) {
return hsv(self.random.get().next_float(), 0.7f32, 1.0f32);
}
return color_5_ksfff(self.kind.get(), s, self.random.get().next_float(), 0.0f32, self.time.get());
}

pub fn emit_dragon(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut d: i32 = (0i32);
let mut first__ = true;
'l58: loop {
if !first__ {
{ let o__ = d; let v__ = (o__).wrapping_add(1i32); d = v__; };
}
first__ = false;
if !((d < (2i32))) { break 'l58; }
let mut yin: bool = (d == (1i32));
let mut head: Arr<f32> = Emitter::dragon_spine(self.time.get(), sz, yin);
let mut neck: Arr<f32> = Emitter::dragon_spine((self.time.get() - 0.06f32), sz, yin);
let mut hx: f32 = (head.clone().get((0i32)) - neck.clone().get((0i32)));
let mut hy: f32 = (head.clone().get((1i32)) - neck.clone().get((1i32)));
let mut hz: f32 = (head.clone().get((2i32)) - neck.clone().get((2i32)));
let mut len: f32 = math::max_f32(1.0E-4f32, ((math::sqrt_f64((((((hx * hx) + (hy * hy)) + (hz * hz))) as f64))) as f32));
{ let o__ = hx; let v__ = (o__ / len); hx = v__; };
{ let o__ = hy; let v__ = (o__ / len); hy = v__; };
{ let o__ = hz; let v__ = (o__ / len); hz = v__; };
{
let mut k: i32 = self.count_3(t, (9.0f32 * s.density), d);
let mut first__ = true;
'l59: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l59; }
let mut p: Rc<P> = self.spawn(((px + ((head.clone().get((0i32))) as f64)) + ((((hx * 0.15f32) * sz)) as f64)), ((py + ((head.clone().get((1i32))) as f64)) + ((((hy * 0.15f32) * sz)) as f64)), ((pz + ((head.clone().get((2i32))) as f64)) + ((((hz * 0.15f32) * sz)) as f64)), self.rnd(0.5f32, 0.8f32), (self.rnd(0.05f32, 0.08f32) * sz), GLOW);
let mut v: f32 = self.rnd(0.8f32, 1.4f32);
{ let v__ = ((hx * v) + self.rnd((-0.35f32), 0.35f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = ((hy * v) + self.rnd((-0.2f32), 0.35f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = ((hz * v) + self.rnd((-0.35f32), 0.35f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = d; p.clone().tint.set(v__.clone()); };
}
}
}
}
{
let mut k: i32 = self.count_3(t, (6.0f32 * s.density), (2i32));
let mut first__ = true;
'l60: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l60; }
let mut d: i32 = self.random.get().next_int((2i32));
let mut at: Arr<f32> = Emitter::dragon_spine((self.time.get() - self.rnd(0.2f32, 3.4f32)), sz, (d == (1i32)));
let mut p: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + ((at.clone().get((1i32))) as f64)), (pz + ((at.clone().get((2i32))) as f64)), self.rnd(1.0f32, 1.5f32), (self.rnd(0.035f32, 0.055f32) * sz), SPARKLE);
{ let v__ = (-self.rnd(0.05f32, 0.2f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = d; p.clone().tint.set(v__.clone()); };
}
}
}

pub fn emit_ribbons(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut n: i32 = Emitter::ribbon_count(s);
{
let mut k: i32 = self.count_3(t, (14.0f32 * s.density), (0i32));
let mut first__ = true;
'l61: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l61; }
let mut i: i32 = self.random.get().next_int(n);
let mut f: f32 = self.rnd(0.1f32, 0.9f32);
let mut at: Arr<f32> = self.ribbon_point(i, n, f, s);
let mut p: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + ((at.clone().get((1i32))) as f64)), (pz + ((at.clone().get((2i32))) as f64)), self.rnd(1.0f32, 1.6f32), (self.rnd(0.03f32, 0.05f32) * s.size), (if (self.random.get().next_int((3i32)) == (0i32)) { SPARKLE } else { GLOW }));
{ let v__ = self.rnd((-0.06f32), 0.06f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd((-0.08f32), 0.1f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.06f32), 0.06f32); p.clone().vz.set(v__.clone()); };
{ let v__ = f; p.clone().rot.set(v__.clone()); };
}
}
}

pub fn kick(&self) -> f32 {
return ((math::exp_f64((((((-(self.time.get() % BEAT)) / BEAT) * 7.0f32)) as f64))) as f32);
}

pub fn update_bass(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
let mut env: f32 = self.kick();
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l62: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < BARS)) { break 'l62; }
let mut bass: f32 = ((math::pow_f64(((math::abs_f32(cos((((((i) as f32) * TAU) / ((BARS) as f32)) * 0.5f32)))) as f64), 3.0f64)) as f32);
let mut target: f32 = ((0.12f32 + ((env * (0.35f32 + (0.5f32 * bass))) * (0.75f32 + (0.25f32 * sin(((((i) as f32) * 0.9f32) + (self.time.get() * 2.1f32))))))) + ((0.22f32 * (0.5f32 + (0.5f32 * sin(((self.time.get() * 7.3f32) + (((i) as f32) * 1.7f32)))))) * (0.5f32 + (0.5f32 * sin(((self.time.get() * 3.1f32) - (((i) as f32) * 0.6f32)))))));
{ let a__ = self.bar_level.get(); let i__ = i; let v__ = (if (target > self.bar_level.get().get(i)) { target } else { math::max_f32(target, (self.bar_level.get().get(i) - (2.2f32 * t))) }); a__.set(i__, v__.clone()); };
if (self.bar_level.get().get(i) >= self.bar_peak.get().get(i)) {
{ let a__ = self.bar_peak.get(); let i__ = i; let v__ = self.bar_level.get().get(i); a__.set(i__, v__.clone()); };
{ let a__ = self.peak_fall.get(); let i__ = i; let v__ = 0.0f32; a__.set(i__, v__.clone()); };
} else {
{ let a__ = self.peak_fall.get(); let i__ = i; let o__ = a__.get(i__); let v__ = (o__ + (2.5f32 * t)); a__.set(i__, v__); };
{ let a__ = self.bar_peak.get(); let i__ = i; let v__ = math::max_f32(self.bar_level.get().get(i), (self.bar_peak.get().get(i) - (self.peak_fall.get().get(i) * t))); a__.set(i__, v__.clone()); };
}
}
}
let mut beat: i32 = (((self.time.get() / BEAT)) as i32);
if (beat != self.last_beat.get()) {
let mut drop: bool = ((self.last_beat.get() >= (0i32)) && ((beat).wrapping_rem((4i32)) == (0i32)));
{ let v__ = beat; self.last_beat.set(v__.clone()); };
let _ = self.spawn(px, (py + 0.04f64), pz, 0.65f32, (0.3f32 * sz), ROLE_RING);
if drop {
{ let v__ = 3.6f32; self.spawn(px, (py + 0.05f64), pz, 0.6f32, (0.58f32 * sz), ROLE_RISER).vy.set(v__.clone()); };
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l63: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < math::round_f32((12.0f32 * s.density)))) { break 'l63; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (0.8f32 * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(0.3f32, 0.7f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(0.5f32, 0.75f32), (self.rnd(0.04f32, 0.06f32) * sz), SPARKLE);
{ let v__ = (cos(a) * self.rnd(1.0f32, 1.8f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(1.0f32, 2.0f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (sin(a) * self.rnd(1.0f32, 1.8f32)); p.clone().vz.set(v__.clone()); };
}
}
}
}
}

pub fn move2(&self, mut p: Rc<P>, mut t: f32, mut px: f64, mut pz: f64) {
's64: {
match self.kind.get() {
Kind::SERAPH => {
if (p.clone().shape.get() == FEATHER) {
let mut phase: f32 = ((p.clone().age.get() * p.clone().spin.get()) + (p.clone().seed.get() * 20.0f32));
let mut axis: f32 = (p.clone().seed.get() * TAU);
{ let v__ = (0.85f32 * sin(phase)); p.clone().rot.set(v__.clone()); };
{ let v__ = ((cos(axis) * cos(phase)) * 0.3f32); p.clone().vx.set(v__.clone()); };
{ let v__ = ((sin(axis) * cos(phase)) * 0.3f32); p.clone().vz.set(v__.clone()); };
}
}
Kind::GALAXY => {
if (p.clone().shape.get() == STAR) {
let mut dx: f64 = (p.clone().x.get() - px);
let mut dz: f64 = (p.clone().z.get() - pz);
let mut w: f64 = (0.45f64 * ((t) as f64));
{ let v__ = ((px + (dx * math::cos_f64(w))) - (dz * math::sin_f64(w))); p.clone().x.set(v__.clone()); };
{ let v__ = ((pz + (dx * math::sin_f64(w))) + (dz * math::cos_f64(w))); p.clone().z.set(v__.clone()); };
}
}
Kind::SOUL => {
{ let v__ = (sin(((p.clone().age.get() * 4.0f32) + (p.clone().seed.get() * 10.0f32))) * 0.15f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (cos(((p.clone().age.get() * 3.4f32) + (p.clone().seed.get() * 7.0f32))) * 0.15f32); p.clone().vz.set(v__.clone()); };
}
Kind::BASS => {
if (p.clone().shape.get() == SPARKLE) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (5.0f32 * t)); t__.set(v__); };
}
}
Kind::FIREWORK => {
's65: {
match p.clone().shape.get() {
ROLE_ROCKET => {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (3.0f32 * t)); t__.set(v__); };
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ + ((sin(((p.clone().age.get() * 30.0f32) + (p.clone().seed.get() * 40.0f32))) * 0.6f32) * t)); t__.set(v__); };
}
ROLE_SPARK => {
let mut drag: f32 = math::max_f32(0.0f32, (1.0f32 - (1.5f32 * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
{ let v__ = ((p.clone().vy.get() * drag) - (1.6f32 * t)); p.clone().vy.set(v__.clone()); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
}
ROLE_WILLOW => {
let mut drag: f32 = math::max_f32(0.0f32, (1.0f32 - (1.1f32 * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
{ let v__ = ((p.clone().vy.get() * drag) - (1.2f32 * t)); p.clone().vy.set(v__.clone()); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
}
_ => {
}
}
}
}
Kind::RAIN => {
if (p.clone().shape.get() == ROLE_DROPLET) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (6.0f32 * t)); t__.set(v__); };
}
}
Kind::BLADES => {
if (p.clone().shape.get() == SPARKLE) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (5.0f32 * t)); t__.set(v__); };
}
}
Kind::LANTERN => {
if (p.clone().shape.get() == LANTERN) {
{ let v__ = (sin(((p.clone().age.get() * p.clone().spin.get()) + (p.clone().seed.get() * 10.0f32))) * 0.06f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (cos((((p.clone().age.get() * p.clone().spin.get()) * 0.8f32) + (p.clone().seed.get() * 7.0f32))) * 0.06f32); p.clone().vz.set(v__.clone()); };
{ let v__ = (sin(((p.clone().age.get() * p.clone().spin.get()) + (p.clone().seed.get() * 10.0f32))) * 0.08f32); p.clone().rot.set(v__.clone()); };
}
}
Kind::CHRONO => {
let mut dx: f64 = (p.clone().x.get() - px);
let mut dz: f64 = (p.clone().z.get() - pz);
let mut w: f64 = (0.8f64 * ((t) as f64));
{ let v__ = ((px + (dx * math::cos_f64(w))) - (dz * math::sin_f64(w))); p.clone().x.set(v__.clone()); };
{ let v__ = ((pz + (dx * math::sin_f64(w))) + (dz * math::cos_f64(w))); p.clone().z.set(v__.clone()); };
}
Kind::LUCKY => {
if (p.clone().shape.get() == COIN) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (5.5f32 * t)); t__.set(v__); };
{ let t__ = &p.clone().rot; let o__ = t__.get(); let v__ = (o__ + (p.clone().spin.get() * t)); t__.set(v__); };
let mut drag: f32 = math::max_f32(0.0f32, (1.0f32 - (0.6f32 * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
}
}
Kind::PYJAMA => {
if (p.clone().shape.get() == SNOOZE) {
{ let v__ = (sin(((p.clone().age.get() * p.clone().spin.get()) + (p.clone().seed.get() * 9.0f32))) * 0.14f32); p.clone().vx.set(v__.clone()); };
{ let v__ = (0.35f32 * sin(((p.clone().age.get() * p.clone().spin.get()) + (p.clone().seed.get() * 9.0f32)))); p.clone().rot.set(v__.clone()); };
} else {
if (p.clone().shape.get() == SMOKE) {
let mut dx: f64 = (p.clone().x.get() - px);
let mut dz: f64 = (p.clone().z.get() - pz);
let mut w: f64 = (0.18f64 * ((t) as f64));
{ let v__ = ((px + (dx * math::cos_f64(w))) - (dz * math::sin_f64(w))); p.clone().x.set(v__.clone()); };
{ let v__ = ((pz + (dx * math::sin_f64(w))) + (dz * math::cos_f64(w))); p.clone().z.set(v__.clone()); };
}
}
}
Kind::DRAGON => {
if (p.clone().shape.get() == GLOW) {
let mut drag: f32 = math::max_f32(0.0f32, (1.0f32 - (1.8f32 * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
{ let v__ = ((p.clone().vy.get() * drag) + (0.3f32 * t)); p.clone().vy.set(v__.clone()); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
}
}
Kind::PAYDAY | Kind::COSMOS | Kind::RUNES | Kind::TOXIC | Kind::STACKER | Kind::SATELLITE | Kind::DOMINOES | Kind::ISLES => {
let _ = self.move_voxel(p.clone(), t, px, pz);
}
Kind::BEES | Kind::COASTER | Kind::LIBRARY | Kind::HEARTS | Kind::BUBBLES | Kind::REEF | Kind::BLAZE | Kind::SNOWFLAKES | Kind::GEMS | Kind::WYRM | Kind::ARMORY | Kind::MONARCHS | Kind::IMPERIAL | Kind::JUKEBOX | Kind::LEVELUP | Kind::SAKURA | Kind::WILDFIRE | Kind::RIPTIDE | Kind::OVERGROWTH | Kind::VOLTAGE | Kind::SPIRITFIRE | Kind::CRESCENT | Kind::CYCLONE | Kind::SHADE | Kind::FROSTBITE | Kind::STARBURST | Kind::BLACKHOLE | Kind::PLANETS | Kind::NEBULA | Kind::NIGHTWING | Kind::JELLYFISH | Kind::UFO | Kind::GLITCH | Kind::GHOSTS | Kind::ARCADE | Kind::TEMPEST => {
if (p.clone().shape.get() == ROLE_VBIT) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (5.5f32 * t)); t__.set(v__); };
} else {
let _ = self.move_models(p.clone(), t, px, pz);
}
}
_ => {
}
}
}
}

pub fn draw_particle(&self, mut p: Rc<P>, mut s: Settings, mut x: f32, mut y: f32, mut z: f32, mut f: f32, mut out: &dyn Out) {
's66: {
match self.kind.get() {
Kind::SERAPH => {
if (p.clone().shape.get() == FEATHER) {
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (0.1f32 + (0.35f32 * p.clone().seed.get())), p.clone().seed.get(), self.time.get());
let _ = out.sprite_rot(x, y, z, p.clone().size.get(), c, (Emitter::fade(p.clone(), 1.2f32, 0.8f32) * 0.9f32), (FEATHER | UPRIGHT), p.clone().rot.get());
let _ = out.sprite(x, y, z, (p.clone().size.get() * 1.4f32), c, (Emitter::fade(p.clone(), 1.2f32, 0.8f32) * 0.12f32), (GLOW | UPRIGHT));
} else {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, 0.7f32, p.clone().seed.get(), self.time.get()), (Emitter::fade(p.clone(), 4.0f32, 2.0f32) * Emitter::twinkle(p.clone(), 9.0f32)), SPARKLE);
}
}
Kind::GALAXY => {
if (p.clone().shape.get() == ROLE_STREAK) {
let mut c: i32 = color_5_ksfff(self.kind.get(), s, 0.15f32, p.clone().seed.get(), self.time.get());
let mut a: f32 = ((math::sin_f64((std::f64::consts::PI * ((f) as f64)))) as f32);
let _ = out.beam(x, y, z, (x - (p.clone().vx.get() * 0.22f32)), (y - (p.clone().vy.get() * 0.22f32)), (z - (p.clone().vz.get() * 0.22f32)), (0.035f32 * s.size), c, (a * 0.6f32));
let _ = out.sprite(x, y, z, p.clone().size.get(), mix(c, (16777215i32), 0.5f32), a, SPARKLE);
} else {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, (0.2f32 + (0.6f32 * p.clone().seed.get())), p.clone().seed.get(), self.time.get()), (Emitter::fade(p.clone(), 3.0f32, 1.5f32) * Emitter::twinkle(p.clone(), 7.0f32)), STAR);
}
}
Kind::CRYSTAL => {
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (0.4f32 * f))), mix(color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), (((p.clone().tint.get()) as f32) / 8.0f32), self.time.get()), (16777215i32), 0.35f32), (Emitter::fade(p.clone(), 6.0f32, 2.0f32) * Emitter::twinkle(p.clone(), 11.0f32)), SPARKLE);
}
Kind::SOUL => {
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (0.5f32 * f))), color_5_ksfff(self.kind.get(), s, (0.2f32 + (0.5f32 * p.clone().seed.get())), p.clone().seed.get(), self.time.get()), (((math::pow_f64((((1.0f32 - f)) as f64), 1.2f64)) as f32) * Emitter::twinkle(p.clone(), 14.0f32)), GLOW);
}
Kind::BUTTERFLY => {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), (((p.clone().tint.get()) as f32) / 6.0f32), self.time.get()), (Emitter::fade(p.clone(), 6.0f32, 1.6f32) * Emitter::twinkle(p.clone(), 12.0f32)), SPARKLE);
}
Kind::BASS => {
's67: {
match p.clone().shape.get() {
ROLE_RING => {
let mut r: f32 = ((0.35f32 + (p.clone().age.get() * 3.4f32)) * s.size);
let _ = out.sprite(x, y, z, (r / 0.74f32), color_5_ksfff(self.kind.get(), s, f, 0.0f32, self.time.get()), (((math::pow_f64((((1.0f32 - f)) as f64), 1.5f64)) as f32) * 0.9f32), (HALO | FLAT));
}
ROLE_RISER => {
let mut r: f32 = ((p.clone().size.get() + (0.1f32 * f)) / 0.74f32);
let _ = out.sprite(x, y, z, r, color_5_ksfff(self.kind.get(), s, (1.0f32 - f), 0.5f32, self.time.get()), (((math::sin_f64((std::f64::consts::PI * ((f) as f64)))) as f32) * 0.95f32), (HALO | FLAT));
}
_ => {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), (1.0f32 - f), SPARKLE);
}
}
}
}
Kind::FIREWORK => {
let _ = self.draw_firework_particle(p.clone(), s, x, y, z, f, out);
}
Kind::DRAGON => {
let mut c: i32 = self.dragon_glow(s, (p.clone().tint.get() == (1i32)), (0.2f32 + (0.5f32 * f)));
if (p.clone().shape.get() == GLOW) {
let _ = out.sprite(x, y, z, (p.clone().size.get() * (0.6f32 + (1.2f32 * f))), c, (((math::pow_f64((((1.0f32 - f)) as f64), 1.3f64)) as f32) * 0.85f32), GLOW);
} else {
let _ = out.sprite(x, y, z, p.clone().size.get(), c, (Emitter::fade(p.clone(), 5.0f32, 1.5f32) * Emitter::twinkle(p.clone(), 10.0f32)), SPARKLE);
}
}
Kind::RIBBON => {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().rot.get(), p.clone().seed.get(), self.time.get()), (Emitter::fade(p.clone(), 5.0f32, 1.6f32) * Emitter::twinkle(p.clone(), 10.0f32)), p.clone().shape.get());
}
Kind::RAIN => {
let mut c: i32 = color_5_ksfff(self.kind.get(), s, 0.25f32, p.clone().seed.get(), self.time.get());
's68: {
match p.clone().shape.get() {
ROLE_RAIN => {
let _ = out.beam(x, y, z, x, (y + p.clone().size.get()), z, (0.022f32 * s.size), c, 0.75f32);
}
ROLE_SPLASH => {
let _ = out.sprite(x, y, z, ((0.02f32 + (f * p.clone().size.get())) / 0.74f32), mix(c, (16777215i32), 0.4f32), ((1.0f32 - f) * 0.7f32), (HALO | FLAT));
}
_ => {
let _ = out.sprite(x, y, z, p.clone().size.get(), c, (1.0f32 - f), GLOW);
}
}
}
}
Kind::KOI => {
let _ = out.sprite(x, y, z, p.clone().size.get(), (16777215i32), ((Emitter::fade(p.clone(), 6.0f32, 3.0f32) * Emitter::twinkle(p.clone(), 12.0f32)) * 0.8f32), (SPARKLE | FLAT));
}
Kind::BLADES => {
if (p.clone().shape.get() == ROLE_RING) {
let mut r: f32 = ((0.1f32 + (p.clone().age.get() * 2.4f32)) * s.size);
let _ = out.sprite(x, y, z, (r / 0.74f32), mix(color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), (16777215i32), 0.3f32), (((math::pow_f64((((1.0f32 - f)) as f64), 1.4f64)) as f32) * 0.9f32), (HALO | FLAT));
} else {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), (1.0f32 - f), SPARKLE);
}
}
Kind::LANTERN => {
if (p.clone().shape.get() == LANTERN) {
let mut alpha: f32 = Emitter::fade(p.clone(), 1.0f32, 0.6f32);
let mut flicker: f32 = (0.85f32 + (0.15f32 * sin(((p.clone().age.get() * 13.0f32) + (p.clone().seed.get() * 30.0f32)))));
let _ = out.sprite(x, y, z, (p.clone().size.get() * 2.4f32), color_5_ksfff(self.kind.get(), s, 0.6f32, p.clone().seed.get(), self.time.get()), ((alpha * 0.32f32) * flicker), GLOW);
let _ = out.sprite_rot(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, (0.15f32 + (0.3f32 * p.clone().seed.get())), p.clone().seed.get(), self.time.get()), (alpha * 0.95f32), (LANTERN | UPRIGHT), p.clone().rot.get());
let _ = out.sprite(x, (y - (p.clone().size.get() * 0.5f32)), z, (p.clone().size.get() * 0.35f32), (16773824i32), (alpha * flicker), GLOW);
} else {
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (0.5f32 * f))), color_5_ksfff(self.kind.get(), s, (0.3f32 + (0.5f32 * f)), p.clone().seed.get(), self.time.get()), ((1.0f32 - f) * Emitter::twinkle(p.clone(), 14.0f32)), GLOW);
}
}
Kind::CHRONO => {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), (Emitter::fade(p.clone(), 3.0f32, 1.5f32) * Emitter::twinkle(p.clone(), 9.0f32)), p.clone().shape.get());
}
Kind::LUCKY => {
if (p.clone().shape.get() == COIN) {
let _ = self.coin(out, x, y, z, p.clone().rot.get(), (p.clone().size.get() * math::min_f32(1.0f32, ((1.0f32 - f) * 5.0f32))), self.paint(s, (16762161i32), 0.2f32, p.clone().seed.get()));
} else {
let _ = self.draw_model_particle(p.clone(), s, x, y, z, f, out);
}
}
Kind::PYJAMA => {
if (p.clone().shape.get() == SNOOZE) {
let _ = out.sprite_rot(x, y, z, (p.clone().size.get() * (1.0f32 + (0.7f32 * f))), mix(color_5_ksfff(self.kind.get(), s, 0.15f32, p.clone().seed.get(), self.time.get()), (16777215i32), 0.25f32), (Emitter::fade(p.clone(), 2.0f32, 1.0f32) * 0.95f32), (SNOOZE | FACING), p.clone().rot.get());
} else {
if (p.clone().shape.get() == SMOKE) {
let _ = out.sprite(x, y, z, p.clone().size.get(), mix(color_5_ksfff(self.kind.get(), s, 1.0f32, p.clone().seed.get(), self.time.get()), (16777215i32), 0.55f32), (Emitter::fade(p.clone(), 1.0f32, 0.8f32) * 0.32f32), SMOKE);
} else {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), (Emitter::fade(p.clone(), 3.0f32, 2.0f32) * Emitter::twinkle(p.clone(), 7.0f32)), STAR);
}
}
}
Kind::PAYDAY | Kind::COSMOS | Kind::RUNES | Kind::TOXIC | Kind::STACKER | Kind::SATELLITE | Kind::DOMINOES | Kind::ISLES => {
let _ = self.draw_voxel_particle(p.clone(), s, x, y, z, f, out);
}
Kind::BEES | Kind::COASTER | Kind::LIBRARY | Kind::HEARTS | Kind::BUBBLES | Kind::REEF | Kind::BLAZE | Kind::SNOWFLAKES | Kind::GEMS | Kind::WYRM | Kind::ARMORY | Kind::MONARCHS | Kind::IMPERIAL | Kind::JUKEBOX | Kind::LEVELUP | Kind::SAKURA | Kind::WILDFIRE | Kind::RIPTIDE | Kind::OVERGROWTH | Kind::VOLTAGE | Kind::SPIRITFIRE | Kind::CRESCENT | Kind::CYCLONE | Kind::SHADE | Kind::FROSTBITE | Kind::STARBURST | Kind::BLACKHOLE | Kind::PLANETS | Kind::NEBULA | Kind::NIGHTWING | Kind::JELLYFISH | Kind::UFO | Kind::GLITCH | Kind::GHOSTS | Kind::ARCADE | Kind::TEMPEST => {
let _ = self.draw_model_particle(p.clone(), s, x, y, z, f, out);
}
_ => {
}
}
}
}

pub fn draw_firework_particle(&self, mut p: Rc<P>, mut s: Settings, mut x: f32, mut y: f32, mut z: f32, mut f: f32, mut out: &dyn Out) {
let mut sz: f32 = s.size;
's69: {
match p.clone().shape.get() {
ROLE_ROCKET => {
let _ = out.beam(x, y, z, (x - (p.clone().vx.get() * 0.14f32)), (y - (p.clone().vy.get() * 0.14f32)), (z - (p.clone().vz.get() * 0.14f32)), (0.05f32 * sz), (16757575i32), 0.6f32);
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l70: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (3i32))) { break 'l70; }
let mut back: f32 = (0.05f32 * ((k) as f32));
let _ = out.sprite((x - (p.clone().vx.get() * back)), (y - (p.clone().vy.get() * back)), (z - (p.clone().vz.get() * back)), ((0.05f32 * sz) * (1.0f32 - (((k) as f32) / 4.0f32))), (16751165i32), 0.45f32, GLOW);
}
}
let _ = out.sprite(x, y, z, p.clone().size.get(), (16773570i32), 1.0f32, GLOW);
}
ROLE_FLASH => {
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 + (f * 1.5f32))), mix(p.clone().tint.get(), (16777215i32), 0.55f32), ((1.0f32 - f) * 0.7f32), GLOW);
}
_ => {
let mut willow: bool = (p.clone().shape.get() == ROLE_WILLOW);
let mut c: i32 = mix((16777215i32), p.clone().tint.get(), math::min_f32(1.0f32, (p.clone().age.get() * 5.0f32)));
let mut alpha: f32 = ((math::pow_f64((((1.0f32 - f)) as f64), 1.1f64)) as f32);
if ((f > 0.55f32) && (sin(((p.clone().age.get() * 55.0f32) + (p.clone().seed.get() * 80.0f32))) < 0.0f32)) {
{ let o__ = alpha; let v__ = (o__ * 0.15f32); alpha = v__; };
}
let mut trail: f32 = (if willow { 0.12f32 } else { 0.07f32 });
let _ = out.beam(x, y, z, (x - (p.clone().vx.get() * trail)), (y - (p.clone().vy.get() * trail)), (z - (p.clone().vz.get() * trail)), (p.clone().size.get() * 0.7f32), p.clone().tint.get(), (alpha * 0.55f32));
let _ = out.sprite(x, y, z, ((p.clone().size.get() * 2.2f32) * (1.0f32 - (0.35f32 * f))), p.clone().tint.get(), (alpha * 0.3f32), GLOW);
let _ = out.sprite(x, y, z, (p.clone().size.get() * (1.0f32 - (0.35f32 * f))), c, alpha, SPARKLE);
}
}
}
}

pub fn draw_seraph(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut hy: f32 = (2.17f32 + (0.03f32 * sin((self.time.get() * 1.6f32))));
let mut hr: f32 = (0.4f32 * (0.8f32 + (0.2f32 * sz)));
let mut shimmer: f32 = (0.5f32 + (0.5f32 * sin((self.time.get() * 2.3f32))));
let _ = out.sprite(0.0f32, hy, 0.0f32, hr, color_5_ksfff(self.kind.get(), s, 0.55f32, 0.0f32, self.time.get()), 0.95f32, (HALO | FLAT));
let _ = out.sprite(0.0f32, hy, 0.0f32, (hr * 1.12f32), color_5_ksfff(self.kind.get(), s, 0.2f32, 0.0f32, self.time.get()), (0.25f32 + (0.2f32 * shimmer)), (HALO | FLAT));
let _ = out.sprite(0.0f32, hy, 0.0f32, (hr * 1.4f32), color_5_ksfff(self.kind.get(), s, 0.8f32, 0.0f32, self.time.get()), 0.25f32, DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l71: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l71; }
let mut a: f32 = (((((i) as f32) * TAU) / 6.0f32) + (self.time.get() * 0.8f32));
let mut tw: f32 = ((math::pow_f64((0.5f64 + (0.5f64 * math::sin_f64(((((self.time.get() * 3.2f32) + (((i) as f32) * 2.1f32))) as f64)))), 3.0f64)) as f32);
let _ = out.sprite(((hr * 0.74f32) * cos(a)), hy, ((hr * 0.74f32) * sin(a)), ((0.04f32 + (0.06f32 * tw)) * sz), mix(color_5_ksfff(self.kind.get(), s, 0.3f32, (((i) as f32) / 6.0f32), self.time.get()), (16777215i32), 0.4f32), (0.4f32 + (0.6f32 * tw)), SPARKLE);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l72: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l72; }
let mut a: f32 = (((((i) as f32) * TAU) / 9.0f32) + (self.time.get() * 0.15f32));
let mut r: f32 = ((0.6f32 + (0.18f32 * sin((((i) as f32) * 2.7f32)))) * sz);
let mut glow: f32 = (0.5f32 + (0.5f32 * sin(((self.time.get() * 1.3f32) + (((i) as f32) * 2.1f32)))));
let mut c: i32 = color_5_ksfff(self.kind.get(), s, 0.15f32, (((i) as f32) / 9.0f32), self.time.get());
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let _ = out.beam(x, 2.75f32, z, (x * 1.08f32), 1.35f32, (z * 1.08f32), (0.22f32 * sz), c, (0.075f32 * glow));
let _ = out.beam((x * 1.08f32), 1.35f32, (z * 1.08f32), (x * 1.15f32), 0.02f32, (z * 1.15f32), (0.22f32 * sz), c, (0.035f32 * glow));
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.15f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), 0.2f32, DISC);
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, ((0.9f32 * sz) / 0.74f32), color_5_ksfff(self.kind.get(), s, 0.6f32, 0.0f32, self.time.get()), (0.15f32 + (0.1f32 * shimmer)), (HALO | FLAT));
}

pub fn draw_galaxy(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut big: f32 = (1.35f32 * sz);
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, (0.7f32 * sz), color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get()), 0.7f32, DISC);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (big * 1.1f32), color_5_ksfff(self.kind.get(), s, 0.6f32, 0.0f32, self.time.get()), 0.24f32, DISC);
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l73: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < (14i32))) { break 'l73; }
let mut arm: i32 = (j).wrapping_rem((2i32));
let mut rf: f32 = (0.22f32 + (0.75f32 * ((((j).wrapping_div((2i32))) as f32) / 6.0f32)));
let mut a: f32 = (((((arm) as f32) * ((std::f64::consts::PI) as f32)) + (rf * 3.4f32)) + ((self.time.get() * 0.55f32) / (0.35f32 + rf)));
let _ = out.sprite_rot(((rf * big) * cos(a)), 0.05f32, ((rf * big) * sin(a)), ((0.36f32 + (0.18f32 * rf)) * sz), color_5_ksfff(self.kind.get(), s, (0.25f32 + (0.7f32 * rf)), (((j) as f32) / 14.0f32), self.time.get()), (0.38f32 + (0.08f32 * sin((self.time.get() + ((j) as f32))))), (SMOKE | FLAT), (a + (self.time.get() * 0.1f32)));
}
}
let mut stars: i32 = math::max_i32((40i32), math::min_i32((220i32), math::round_f32((110.0f32 * s.density))));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l74: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < stars)) { break 'l74; }
let mut h1: f32 = Emitter::hash(i, (1i32));
let mut h2: f32 = Emitter::hash(i, (2i32));
let mut rf: f32 = (0.12f32 + (0.88f32 * ((math::sqrt_f64(((h1) as f64))) as f32)));
let mut a: f32 = (((((((i).wrapping_rem((2i32))) as f32) * ((std::f64::consts::PI) as f32)) + (rf * 3.4f32)) + (((h2 - 0.5f32) * 0.6f32) * (1.2f32 - (rf * 0.5f32)))) + ((self.time.get() * 0.55f32) / (0.35f32 + rf)));
let mut y: f32 = (0.05f32 + (((Emitter::hash(i, (3i32)) - 0.5f32) * 0.08f32) * (1.0f32 - rf)));
let mut tw: f32 = (0.7f32 + (0.3f32 * sin(((self.time.get() * 3.0f32) + (((i) as f32) * 1.3f32)))));
let mut shape: i32 = (if ((i).wrapping_rem((9i32)) == (0i32)) { SPARKLE } else { STAR });
let _ = out.sprite(((rf * big) * cos(a)), y, ((rf * big) * sin(a)), (((0.034f32 + (0.045f32 * Emitter::hash(i, (4i32)))) * sz) * tw), color_5_ksfff(self.kind.get(), s, rf, h1, self.time.get()), (0.55f32 + (0.45f32 * tw)), shape);
}
}
}

pub fn hash(mut i: i32, mut salt: i32) -> f32 {
let mut h: i32 = ((i).wrapping_mul((668265261i32))).wrapping_add((salt).wrapping_mul((374761393i32)));
{ let o__ = h; let v__ = (o__ ^ (((h) as u32).wrapping_shr(((15i32)) as u32) as i32)); h = v__; };
{ let o__ = h; let v__ = (o__).wrapping_mul((-2048144789i32)); h = v__; };
{ let o__ = h; let v__ = (o__ ^ (((h) as u32).wrapping_shr(((13i32)) as u32) as i32)); h = v__; };
return ((((h & (16777215i32))) as f32) / (((16777216i32)) as f32));
}

pub fn shard_count(mut s: Settings) -> i32 {
return math::max_i32((4i32), math::min_i32((12i32), math::round_f32((7.0f32 * (0.6f32 + (0.4f32 * s.density))))));
}

pub fn shard(&self, mut i: i32, mut n: i32, mut s: Settings) -> Arr<f32> {
let mut a: f32 = (((((i) as f32) * TAU) / ((n) as f32)) + (self.time.get() * 0.35f32));
let mut r: f32 = ((0.74f32 + (0.06f32 * sin(((self.time.get() * 0.8f32) + (((i) as f32) * 1.7f32))))) * s.size);
let mut y: f32 = ((0.5f32 + (((((i) as f32) * 0.618f32) % 1.0f32) * 1.3f32)) + (0.08f32 * sin(((self.time.get() * 1.4f32) + (((i) as f32) * 2.3f32)))));
return Arr::of(vec![(r * cos(a)), y, (r * sin(a))]);
}

pub fn draw_crystal(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut n: i32 = Emitter::shard_count(s);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l75: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l75; }
let mut at: Arr<f32> = self.shard(i, n, s);
let mut size: f32 = ((0.2f32 + (0.09f32 * Emitter::hash(i, (5i32)))) * sz);
let mut c: i32 = color_5_ksfff(self.kind.get(), s, Emitter::hash(i, (6i32)), (((i) as f32) / ((n) as f32)), self.time.get());
let _ = out.sprite(at.clone().get((0i32)), at.clone().get((1i32)), at.clone().get((2i32)), (size * 1.7f32), color_5_ksfff(self.kind.get(), s, 1.0f32, (((i) as f32) / ((n) as f32)), self.time.get()), 0.24f32, GLOW);
let _ = out.sprite_rot(at.clone().get((0i32)), at.clone().get((1i32)), at.clone().get((2i32)), size, c, 0.92f32, (SHARD | UPRIGHT), ((0.25f32 * sin(((self.time.get() * 0.9f32) + ((i) as f32)))) + (((self.time.get() * 0.4f32) * (((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) })) as f32)) * 0.3f32)));
let mut glint: f32 = ((math::pow_f64(math::max_f64(0.0f64, math::sin_f64(((((self.time.get() * 1.7f32) + (((i) as f32) * 2.4f32))) as f64))), 24.0f64)) as f32);
if (glint > 0.02f32) {
let _ = out.sprite(at.clone().get((0i32)), (at.clone().get((1i32)) + (size * 0.3f32)), at.clone().get((2i32)), ((0.14f32 * sz) * glint), mix(c, (16777215i32), 0.6f32), glint, SPARKLE);
}
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.3f32 * sz), color_5_ksfff(self.kind.get(), s, 0.9f32, 0.0f32, self.time.get()), 0.15f32, DISC);
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, ((0.95f32 * sz) / 0.74f32), color_5_ksfff(self.kind.get(), s, 0.7f32, 0.0f32, self.time.get()), 0.22f32, (HALO | FLAT));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l76: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (12i32))) { break 'l76; }
let mut a: f32 = (((((i) as f32) * TAU) / 12.0f32) + (self.time.get() * 0.1f32));
let mut pulse: f32 = ((math::pow_f64((0.5f64 + (0.5f64 * math::sin_f64(((((self.time.get() * 2.2f32) - (((i) as f32) * 0.9f32))) as f64)))), 3.0f64)) as f32);
let _ = out.sprite_rot(((0.62f32 * sz) * cos(a)), 0.05f32, ((0.62f32 * sz) * sin(a)), (0.09f32 * sz), color_5_ksfff(self.kind.get(), s, (0.3f32 + (0.5f32 * pulse)), (((i) as f32) / 12.0f32), self.time.get()), (0.45f32 + (0.55f32 * pulse)), (SHARD | FLAT), ((-a) - (((std::f64::consts::PI) as f32) / 2.0f32)));
}
}
}

pub fn wisp_count(mut s: Settings) -> i32 {
return math::max_i32((3i32), math::min_i32((6i32), math::round_f32((4.0f32 * (0.5f32 + (0.5f32 * s.density))))));
}

pub fn wisp(mut i: i32, mut n: i32, mut tt: f32, mut s: Settings) -> Arr<f32> {
let mut dir: f32 = ((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
let mut a: f32 = (((tt * (0.9f32 + (0.15f32 * ((i) as f32)))) * dir) + ((((i) as f32) * TAU) / ((n) as f32)));
let mut r: f32 = ((0.75f32 + (0.15f32 * sin(((tt * 1.3f32) + (((i).wrapping_mul((2i32))) as f32))))) * s.size);
let mut y: f32 = ((0.95f32 + (0.55f32 * sin(((tt * 0.8f32) + (((i) as f32) * 1.9f32))))) + (0.1f32 * sin(((tt * 2.6f32) + ((i) as f32)))));
return Arr::of(vec![(r * cos(a)), y, (r * sin(a))]);
}

pub fn draw_soul(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut n: i32 = Emitter::wisp_count(s);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l77: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l77; }
{
let mut k: i32 = (12i32);
let mut first__ = true;
'l78: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k >= (1i32))) { break 'l78; }
let mut q: Arr<f32> = Emitter::wisp(i, n, (self.time.get() - (((k) as f32) * 0.045f32)), s);
let mut fade: f32 = (1.0f32 - (((k) as f32) / 13.0f32));
let _ = out.sprite_rot(q.clone().get((0i32)), (q.clone().get((1i32)) + (((k) as f32) * 0.012f32)), q.clone().get((2i32)), ((0.08f32 + (((k) as f32) * 0.012f32)) * sz), color_5_ksfff(self.kind.get(), s, (0.3f32 + ((0.7f32 * ((k) as f32)) / 12.0f32)), (((i) as f32) / ((n) as f32)), self.time.get()), (0.3f32 * fade), SMOKE, ((((k) as f32) * 0.5f32) + self.time.get()));
}
}
let mut p: Arr<f32> = Emitter::wisp(i, n, self.time.get(), s);
let mut flicker: f32 = (0.9f32 + (0.1f32 * sin(((self.time.get() * 19.0f32) + (((i).wrapping_mul((5i32))) as f32)))));
let mut c: i32 = color_5_ksfff(self.kind.get(), s, 0.25f32, (((i) as f32) / ((n) as f32)), self.time.get());
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.3f32 * sz), color_5_ksfff(self.kind.get(), s, 0.7f32, (((i) as f32) / ((n) as f32)), self.time.get()), 0.3f32, GLOW);
let _ = out.sprite(p.clone().get((0i32)), (p.clone().get((1i32)) + (0.05f32 * sz)), p.clone().get((2i32)), ((0.17f32 * sz) * flicker), c, 0.95f32, (FLAME | UPRIGHT));
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.06f32 * sz), mix(c, (16777215i32), 0.7f32), 0.9f32, GLOW);
}
}
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.25f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), (0.2f32 + (0.05f32 * sin((self.time.get() * 1.7f32)))), DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l79: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (18i32))) { break 'l79; }
let mut a: f32 = (((((i) as f32) * TAU) / 18.0f32) + (self.time.get() * 0.2f32));
let mut h: f32 = ((0.07f32 + (0.04f32 * (0.5f32 + (0.5f32 * sin(((self.time.get() * ((((9i32)).wrapping_add((i).wrapping_rem((5i32)))) as f32)) + (((i).wrapping_mul((3i32))) as f32))))))) * sz);
let _ = out.sprite(((0.62f32 * sz) * cos(a)), (h * 0.8f32), ((0.62f32 * sz) * sin(a)), h, color_5_ksfff(self.kind.get(), s, (0.15f32 + (0.6f32 * ((((i).wrapping_rem((3i32))) as f32) / 2.0f32))), (((i) as f32) / 18.0f32), self.time.get()), 0.75f32, (FLAME | UPRIGHT));
}
}
}

pub fn butterfly_count(mut s: Settings) -> i32 {
return math::max_i32((2i32), math::min_i32((8i32), math::round_f32((5.0f32 * (0.5f32 + (0.5f32 * s.density))))));
}

pub fn butterfly(mut i: i32, mut s: Settings, mut tt: f32) -> Arr<f32> {
let mut dir: f32 = ((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
let mut a: f32 = ((((tt * 0.55f32) * dir) + (((i) as f32) * 2.4f32)) + (0.4f32 * sin(((tt * 0.9f32) + ((i) as f32)))));
let mut r: f32 = ((0.8f32 + (0.2f32 * sin(((tt * 0.7f32) + (((i) as f32) * 1.3f32))))) * s.size);
let mut y: f32 = ((1.05f32 + (0.45f32 * sin(((tt * 0.5f32) + (((i) as f32) * 2.2f32))))) + (0.04f32 * sin(((tt * 14.0f32) + (((i) as f32) * 1.7f32)))));
return Arr::of(vec![(r * cos(a)), y, (r * sin(a))]);
}

pub fn draw_butterflies(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut n: i32 = Emitter::butterfly_count(s);
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.1f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), 0.12f32, DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l80: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l80; }
let mut p: Arr<f32> = Emitter::butterfly(i, s, self.time.get());
let mut ahead: Arr<f32> = Emitter::butterfly(i, s, (self.time.get() + 0.03f32));
let mut hx: f32 = (ahead.clone().get((0i32)) - p.clone().get((0i32)));
let mut hy: f32 = ((ahead.clone().get((1i32)) - p.clone().get((1i32))) * 0.3f32);
let mut hz: f32 = (ahead.clone().get((2i32)) - p.clone().get((2i32)));
let mut hl: f32 = math::max_f32(1.0E-5f32, ((math::sqrt_f64((((((hx * hx) + (hy * hy)) + (hz * hz))) as f64))) as f32));
{ let o__ = hx; let v__ = (o__ / hl); hx = v__; };
{ let o__ = hy; let v__ = (o__ / hl); hy = v__; };
{ let o__ = hz; let v__ = (o__ / hl); hz = v__; };
let mut sxl: f32 = ((math::sqrt_f64(((((hx * hx) + (hz * hz))) as f64))) as f32);
let mut sx: f32 = (hz / math::max_f32(1.0E-5f32, sxl));
let mut szz: f32 = ((-hx) / math::max_f32(1.0E-5f32, sxl));
let mut flap: f32 = (0.1f32 + (1.1f32 * (0.5f32 + (0.5f32 * sin(((self.time.get() * 14.0f32) + (((i) as f32) * 1.7f32)))))));
let mut span: f32 = (0.17f32 * sz);
let mut length: f32 = (0.18f32 * sz);
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (0.15f32 + (0.7f32 * Emitter::hash(i, (7i32)))), (((i) as f32) / ((n) as f32)), self.time.get());
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l81: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l81; }
let mut wx: f32 = ((sx * ((side) as f32)) * cos(flap));
let mut wy: f32 = sin(flap);
let mut wz: f32 = ((szz * ((side) as f32)) * cos(flap));
let mut cx: f32 = (p.clone().get((0i32)) + (wx * span));
let mut cy: f32 = (p.clone().get((1i32)) + (wy * span));
let mut cz: f32 = (p.clone().get((2i32)) + (wz * span));
let mut ux: f32 = (wx * span);
let mut uy: f32 = (wy * span);
let mut uz: f32 = (wz * span);
let mut vx: f32 = (hx * length);
let mut vy: f32 = (hy * length);
let mut vz: f32 = (hz * length);
let _ = out.quad(Arr::of(vec![((cx - ux) + vx), ((cy - uy) + vy), ((cz - uz) + vz), ((cx - ux) - vx), ((cy - uy) - vy), ((cz - uz) - vz), ((cx + ux) - vx), ((cy + uy) - vy), ((cz + uz) - vz), ((cx + ux) + vx), ((cy + uy) + vy), ((cz + uz) + vz)]), CELL_WING, c, 0.92f32);
}
}
let _ = out.beam((p.clone().get((0i32)) - ((hx * 0.07f32) * sz)), (p.clone().get((1i32)) - ((hy * 0.07f32) * sz)), (p.clone().get((2i32)) - ((hz * 0.07f32) * sz)), (p.clone().get((0i32)) + ((hx * 0.07f32) * sz)), (p.clone().get((1i32)) + ((hy * 0.07f32) * sz)), (p.clone().get((2i32)) + ((hz * 0.07f32) * sz)), (0.03f32 * sz), mix(c, (16777215i32), 0.6f32), 0.85f32);
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.22f32 * sz), c, 0.4f32, GLOW);
}
}
}

pub fn draw_bass(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut env: f32 = self.kick();
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.3f32 * sz), color_5_ksfff(self.kind.get(), s, 0.3f32, 0.0f32, self.time.get()), (0.12f32 + (0.3f32 * env)), DISC);
let mut r: f32 = (0.8f32 * sz);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l82: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < BARS)) { break 'l82; }
let mut a: f32 = (((((i) as f32) * TAU) / ((BARS) as f32)) + (self.time.get() * 0.1f32));
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let mut top: f32 = (0.05f32 + ((1.0f32 * self.bar_level.get().get(i)) * sz));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l83: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l83; }
let mut y0: f32 = (0.03f32 + (((top - 0.03f32) * ((k) as f32)) / 3.0f32));
let mut y1: f32 = (0.03f32 + (((top - 0.03f32) * (((k).wrapping_add((1i32))) as f32)) / 3.0f32));
let _ = out.beam(x, y0, z, x, y1, z, (0.09f32 * sz), color_5_ksfff(self.kind.get(), s, (((((k) as f32) + 0.5f32) / 3.0f32) * math::min_f32(1.0f32, (self.bar_level.get().get(i) * 1.3f32))), (((i) as f32) / ((BARS) as f32)), self.time.get()), 0.85f32);
}
}
let mut peak: f32 = ((0.05f32 + ((1.0f32 * self.bar_peak.get().get(i)) * sz)) + 0.04f32);
let _ = out.beam(x, peak, z, x, (peak + 0.03f32), z, (0.1f32 * sz), mix(color_5_ksfff(self.kind.get(), s, 1.0f32, (((i) as f32) / ((BARS) as f32)), self.time.get()), (16777215i32), 0.5f32), 0.95f32);
}
}
}

pub fn dragon_spine(mut u: f32, mut sz: f32, mut yin: bool) -> Arr<f32> {
let mut a: f32 = ((u * 0.95f32) + (if yin { ((std::f64::consts::PI) as f32) } else { 0.0f32 }));
let mut r: f32 = ((0.95f32 + (0.13f32 * sin(((u * 2.1f32) + (if yin { 1.5f32 } else { 0.0f32 }))))) * sz);
let mut y: f32 = ((1.05f32 + ((if yin { (-0.45f32) } else { 0.45f32 }) * sin((u * 0.83f32)))) + (0.12f32 * sin(((u * 2.9f32) + (((if yin { (2i32) } else { (0i32) })) as f32)))));
return Arr::of(vec![(r * cos(a)), y, (r * sin(a))]);
}

pub fn dragon_glow(&self, mut s: Settings, mut yin: bool, mut f: f32) -> i32 {
if (s.color == RAINBOW) {
return color_5_ksfff(self.kind.get(), s, f, (if yin { 0.5f32 } else { 0.0f32 }), (self.time.get() + (((if yin { (6i32) } else { (0i32) })) as f32)));
}
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (if yin { 1.0f32 } else { 0.0f32 }), 0.0f32, self.time.get());
return (if yin { mix(c, (0i32), (0.15f32 * f)) } else { mix(c, (16770992i32), (0.25f32 * f)) });
}

pub fn dragon_core(&self, mut s: Settings, mut yin: bool, mut f: f32) -> i32 {
return (if yin { mix(self.dragon_glow(s, true, f), (460300i32), 0.88f32) } else { mix(self.dragon_glow(s, false, f), (16777215i32), 0.55f32) });
}

pub fn draw_dragon_2(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut turn: f32 = (self.time.get() * 0.6f32);
if (!(self.ground.get()).is_nan()) {
let _ = out.sprite_rot(0.0f32, (self.ground.get() + 0.035f32), 0.0f32, (0.95f32 * sz), self.dragon_glow(s, false, 0.0f32), 0.6f32, (TAIJI | FLAT), turn);
let _ = out.sprite_rot(0.0f32, (self.ground.get() + 0.04f32), 0.0f32, (0.95f32 * sz), self.dragon_core(s, true, 0.0f32), 0.75f32, (TAIJI | FLAT), (turn + ((std::f64::consts::PI) as f32)));
let _ = out.sprite(0.0f32, (self.ground.get() + 0.03f32), 0.0f32, (1.4f32 * sz), self.dragon_glow(s, true, 0.5f32), 0.14f32, DISC);
}
let _ = self.draw_dragon_3(s, out, false);
let _ = self.draw_dragon_3(s, out, true);
}

pub fn draw_dragon_3(&self, mut s: Settings, mut out: &dyn Out, mut yin: bool) {
let mut sz: f32 = s.size;
let mut segments: i32 = (42i32);
let mut step: f32 = 0.085f32;
let mut spine: Arr<Arr<f32>> = Arr::<Arr<f32>>::new((segments).wrapping_add((1i32)));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l84: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= segments)) { break 'l84; }
{ let a__ = spine.clone(); let i__ = k; let v__ = Emitter::dragon_spine((self.time.get() - (((k) as f32) * step)), sz, yin); a__.set(i__, v__.clone()); };
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l85: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < segments)) { break 'l85; }
let mut f: f32 = (((k) as f32) / ((segments) as f32));
let mut thick: f32 = ((sz * 0.105f32) * (if (k < (4i32)) { (0.75f32 + (((k) as f32) * 0.07f32)) } else { (1.0f32 - (((((k).wrapping_sub((4i32))) as f32) / (((segments).wrapping_sub((4i32))) as f32)) * 0.85f32)) }));
let mut a: Arr<f32> = spine.clone().get(k);
let mut b: Arr<f32> = spine.clone().get((k).wrapping_add((1i32)));
let mut c: i32 = self.dragon_glow(s, yin, f);
let mut wave: f32 = (0.5f32 + (0.5f32 * sin(((self.time.get() * 6.0f32) - (((k) as f32) * 0.6f32)))));
let _ = out.beam(a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), (thick * 3.0f32), c, (if yin { 0.45f32 } else { 0.38f32 }));
let _ = out.beam(a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), (thick * 1.1f32), self.dragon_core(s, yin, f), (if yin { 0.95f32 } else { 0.9f32 }));
let _ = out.sprite(a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), (thick * 1.6f32), c, ((if yin { 0.2f32 } else { 0.3f32 }) + (0.3f32 * wave)), GLOW);
if (((k).wrapping_rem((2i32)) == (0i32)) && (k > (2i32))) {
let _ = out.sprite(a.clone().get((0i32)), (a.clone().get((1i32)) + (thick * 1.4f32)), a.clone().get((2i32)), (thick * 0.9f32), mix(c, (16777215i32), 0.3f32), (0.5f32 + (0.4f32 * wave)), STAR);
}
}
}
let mut c0: i32 = self.dragon_glow(s, yin, 0.0f32);
let mut tail: Arr<f32> = spine.clone().get(segments);
let mut before: Arr<f32> = spine.clone().get((segments).wrapping_sub((1i32)));
let mut tx: f32 = (tail.clone().get((0i32)) - before.clone().get((0i32)));
let mut tz: f32 = (tail.clone().get((2i32)) - before.clone().get((2i32)));
let mut tl: f32 = math::max_f32(1.0E-5f32, ((math::sqrt_f64(((((tx * tx) + (tz * tz))) as f64))) as f32));
{
let mut k: i32 = (-1i32);
let mut first__ = true;
'l86: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (1i32))) { break 'l86; }
let mut ex: f32 = (tail.clone().get((0i32)) + (((tx / tl) * 0.16f32) * sz));
let mut ey: f32 = (tail.clone().get((1i32)) + ((((k) as f32) * 0.08f32) * sz));
let mut ez: f32 = (tail.clone().get((2i32)) + (((tz / tl) * 0.16f32) * sz));
let _ = out.beam(tail.clone().get((0i32)), tail.clone().get((1i32)), tail.clone().get((2i32)), ex, ey, ez, (0.025f32 * sz), self.dragon_glow(s, yin, 1.0f32), 0.6f32);
}
}
let mut head: Arr<f32> = spine.clone().get((0i32));
let mut neck: Arr<f32> = spine.clone().get((1i32));
let mut hx: f32 = (head.clone().get((0i32)) - neck.clone().get((0i32)));
let mut hy: f32 = (head.clone().get((1i32)) - neck.clone().get((1i32)));
let mut hz: f32 = (head.clone().get((2i32)) - neck.clone().get((2i32)));
let mut hl: f32 = math::max_f32(1.0E-5f32, ((math::sqrt_f64((((((hx * hx) + (hy * hy)) + (hz * hz))) as f64))) as f32));
{ let o__ = hx; let v__ = (o__ / hl); hx = v__; };
{ let o__ = hy; let v__ = (o__ / hl); hy = v__; };
{ let o__ = hz; let v__ = (o__ / hl); hz = v__; };
let mut sl: f32 = math::max_f32(1.0E-5f32, ((math::sqrt_f64(((((hx * hx) + (hz * hz))) as f64))) as f32));
let mut sx: f32 = (hz / sl);
let mut sz2: f32 = ((-hx) / sl);
let _ = out.sprite(head.clone().get((0i32)), head.clone().get((1i32)), head.clone().get((2i32)), (0.2f32 * sz), c0, 0.6f32, GLOW);
let _ = out.beam(head.clone().get((0i32)), head.clone().get((1i32)), head.clone().get((2i32)), (head.clone().get((0i32)) + ((hx * 0.15f32) * sz)), (head.clone().get((1i32)) + ((hy * 0.15f32) * sz)), (head.clone().get((2i32)) + ((hz * 0.15f32) * sz)), (0.1f32 * sz), self.dragon_core(s, yin, 0.0f32), 0.92f32);
{
let mut side: i32 = (-1i32);
let mut first__ = true;
'l87: loop {
if !first__ {
{ let o__ = side; let v__ = (o__).wrapping_add((2i32)); side = v__; };
}
first__ = false;
if !((side <= (1i32))) { break 'l87; }
let mut ex: f32 = ((head.clone().get((0i32)) + ((hx * 0.05f32) * sz)) + (((sx * ((side) as f32)) * 0.05f32) * sz));
let mut ey: f32 = (head.clone().get((1i32)) + (0.04f32 * sz));
let mut ez: f32 = ((head.clone().get((2i32)) + ((hz * 0.05f32) * sz)) + (((sz2 * ((side) as f32)) * 0.05f32) * sz));
let _ = out.sprite(ex, ey, ez, (0.05f32 * sz), (if yin { (16777215i32) } else { (16756782i32) }), 1.0f32, SPARKLE);
let _ = out.beam(((head.clone().get((0i32)) - ((hx * 0.02f32) * sz)) + (((sx * ((side) as f32)) * 0.03f32) * sz)), (head.clone().get((1i32)) + (0.05f32 * sz)), ((head.clone().get((2i32)) - ((hz * 0.02f32) * sz)) + (((sz2 * ((side) as f32)) * 0.03f32) * sz)), ((head.clone().get((0i32)) - ((hx * 0.15f32) * sz)) + (((sx * ((side) as f32)) * 0.065f32) * sz)), (head.clone().get((1i32)) + (0.17f32 * sz)), ((head.clone().get((2i32)) - ((hz * 0.15f32) * sz)) + (((sz2 * ((side) as f32)) * 0.065f32) * sz)), (0.022f32 * sz), c0, 0.85f32);
let mut prev: Arr<f32> = Arr::of(vec![((head.clone().get((0i32)) + ((hx * 0.14f32) * sz)) + (((sx * ((side) as f32)) * 0.03f32) * sz)), head.clone().get((1i32)), ((head.clone().get((2i32)) + ((hz * 0.14f32) * sz)) + (((sz2 * ((side) as f32)) * 0.03f32) * sz))]);
{
let mut j: i32 = (1i32);
let mut first__ = true;
'l88: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j <= (6i32))) { break 'l88; }
let mut q: Arr<f32> = Arr::of(vec![((prev.clone().get((0i32)) - ((hx * 0.04f32) * sz)) + (((sx * ((side) as f32)) * 0.014f32) * sz)), (prev.clone().get((1i32)) + (((sin((((self.time.get() * 5.0f32) + (((j) as f32) * 0.9f32)) + (((if yin { (2i32) } else { (0i32) })) as f32))) * 0.012f32) * ((j) as f32)) * sz)), ((prev.clone().get((2i32)) - ((hz * 0.04f32) * sz)) + (((sz2 * ((side) as f32)) * 0.014f32) * sz))]);
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (0.012f32 * sz), c0, (0.8f32 * (1.0f32 - (((j) as f32) / 7.0f32))));
{ prev = q.clone(); };
}
}
}
}
}

pub fn ribbon_count(mut s: Settings) -> i32 {
return math::max_i32((2i32), math::min_i32((5i32), math::round_f32((3.0f32 + ((s.density - 1.0f32) * 2.0f32)))));
}

pub fn ribbon_point(&self, mut i: i32, mut n: i32, mut f: f32, mut s: Settings) -> Arr<f32> {
let mut sz: f32 = s.size;
let mut a: f32 = ((((((i) as f32) * TAU) / ((n) as f32)) + (self.time.get() * 1.0f32)) + (f * 5.5f32));
let mut r: f32 = ((0.62f32 + (0.16f32 * sin((((f * 6.5f32) - (self.time.get() * 2.4f32)) + ((i) as f32))))) * sz);
let mut y: f32 = ((0.12f32 + (f * 1.95f32)) + (0.1f32 * sin((((f * 4.0f32) - (self.time.get() * 1.8f32)) + (((i).wrapping_mul((2i32))) as f32)))));
return Arr::of(vec![(r * cos(a)), y, (r * sin(a))]);
}

pub fn draw_ribbons(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut n: i32 = Emitter::ribbon_count(s);
let mut segments: i32 = (40i32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l89: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l89; }
let mut prev_a: Arr<f32> = Default::default();
let mut prev_b: Arr<f32> = Default::default();
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l90: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= segments)) { break 'l90; }
let mut f: f32 = (((k) as f32) / ((segments) as f32));
let mut p: Arr<f32> = self.ribbon_point(i, n, f, s);
let mut twist: f32 = (((f * 6.0f32) - (self.time.get() * 2.0f32)) + ((i) as f32));
let mut rl: f32 = math::max_f32(1.0E-5f32, ((math::sqrt_f64(((((p.clone().get((0i32)) * p.clone().get((0i32))) + (p.clone().get((2i32)) * p.clone().get((2i32))))) as f64))) as f32));
let mut half: f32 = ((0.075f32 * sz) * ((math::pow_f64(math::sin_f64((std::f64::consts::PI * ((f) as f64))), 0.6f64)) as f32));
let mut wx: f32 = (((p.clone().get((0i32)) / rl) * sin(twist)) * half);
let mut wy: f32 = (cos(twist) * half);
let mut wz: f32 = (((p.clone().get((2i32)) / rl) * sin(twist)) * half);
let mut a: Arr<f32> = Arr::of(vec![(p.clone().get((0i32)) - wx), (p.clone().get((1i32)) - wy), (p.clone().get((2i32)) - wz)]);
let mut b: Arr<f32> = Arr::of(vec![(p.clone().get((0i32)) + wx), (p.clone().get((1i32)) + wy), (p.clone().get((2i32)) + wz)]);
if !prev_a.clone().is_null() {
let mut shine: f32 = (0.75f32 + (0.25f32 * sin(((f * 14.0f32) - (self.time.get() * 5.0f32)))));
let _ = out.quad(Arr::of(vec![prev_a.clone().get((0i32)), prev_a.clone().get((1i32)), prev_a.clone().get((2i32)), a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), prev_b.clone().get((0i32)), prev_b.clone().get((1i32)), prev_b.clone().get((2i32))]), CELL_RIBBON, color_5_ksfff(self.kind.get(), s, f, (((i) as f32) / ((n) as f32)), self.time.get()), (0.85f32 * shine));
}
if ((k).wrapping_rem((4i32)) == (2i32)) {
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.12f32 * sz), color_5_ksfff(self.kind.get(), s, f, (((i) as f32) / ((n) as f32)), self.time.get()), 0.12f32, GLOW);
}
{ prev_a = a.clone(); };
{ prev_b = b.clone(); };
}
}
}
}
}

pub fn emit_rain(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut k: i32 = self.count_3(t, (38.0f32 * s.density), (0i32));
let mut first__ = true;
'l91: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l91; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = ((((math::sqrt_f64(((self.random.get().next_float()) as f64))) as f32) * 0.5f32) * sz);
let mut vy: f32 = self.rnd(4.2f32, 4.8f32);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + 2.3f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), (2.28f32 / vy), 0.14f32, ROLE_RAIN);
{ let v__ = (-vy); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn splash(&self, mut drop: Rc<P>, mut s: Settings) {
let _ = self.spawn(drop.clone().x.get(), (drop.clone().y.get() + 0.02f64), drop.clone().z.get(), 0.35f32, (0.12f32 * s.size), ROLE_SPLASH);
if (self.random.get().next_float() < (0.6f32 * math::min_f32(1.0f32, s.density))) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l92: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l92; }
let mut p: Rc<P> = self.spawn(drop.clone().x.get(), (drop.clone().y.get() + 0.03f64), drop.clone().z.get(), self.rnd(0.25f32, 0.35f32), (0.02f32 * s.size), ROLE_DROPLET);
{ let v__ = self.rnd((-0.45f32), 0.45f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.6f32, 1.0f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.45f32), 0.45f32); p.clone().vz.set(v__.clone()); };
}
}
}
}

pub fn draw_rain_cloud(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut ph: f32 = (self.time.get() % 3.1f32);
let mut strike: i64 = (((self.time.get() / 3.1f32)) as i64);
let mut flash: f32 = (if (ph < 0.22f32) { (1.0f32 - (ph / 0.22f32)) } else { 0.0f32 });
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.0f32 * sz), color_5_ksfff(self.kind.get(), s, 0.6f32, 0.0f32, self.time.get()), (0.12f32 + (0.3f32 * flash)), DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l93: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (16i32))) { break 'l93; }
let mut x: f32 = ((((Emitter::hash(i, (11i32)) - 0.5f32) * 1.25f32) * sz) + (0.04f32 * sin(((self.time.get() * 0.7f32) + ((i) as f32)))));
let mut z: f32 = ((((Emitter::hash(i, (12i32)) - 0.5f32) * 0.95f32) * sz) + (0.04f32 * cos(((self.time.get() * 0.6f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut y: f32 = ((2.45f32 + ((Emitter::hash(i, (13i32)) - 0.5f32) * 0.2f32)) + (0.03f32 * sin(((self.time.get() * 0.8f32) + ((i) as f32)))));
let mut under: f32 = math::max_f32(0.0f32, ((2.45f32 - y) / 0.1f32));
let mut c: i32 = mix(mix(color_5_ksfff(self.kind.get(), s, 0.1f32, (((i) as f32) / 16.0f32), self.time.get()), (2304832i32), (0.5f32 + (0.3f32 * under))), (16777215i32), (flash * 0.6f32));
let _ = out.sprite_rot(x, y, z, ((0.32f32 + (0.16f32 * Emitter::hash(i, (14i32)))) * sz), c, 0.75f32, SMOKE, (((i) as f32) + ((self.time.get() * 0.1f32) * (((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) })) as f32))));
}
}
if (flash > 0.0f32) {
let mut jitter: Rc<JRandom> = JRandom::new(((strike).wrapping_mul((31i64))).wrapping_add((((ph * 40.0f32)) as i64)));
let mut where_: Rc<JRandom> = JRandom::new((strike).wrapping_mul((977i64)));
let mut a: f32 = (where_.clone().next_float() * TAU);
let mut gr: f32 = ((0.6f32 + (where_.clone().next_float() * 0.3f32)) * sz);
let mut x0: f32 = (((where_.clone().next_float() - 0.5f32) * 0.5f32) * sz);
let mut z0: f32 = (((where_.clone().next_float() - 0.5f32) * 0.4f32) * sz);
let mut x1: f32 = (gr * cos(a));
let mut z1: f32 = (gr * sin(a));
let mut prev: Arr<f32> = Arr::of(vec![x0, 2.35f32, z0]);
let mut c: i32 = color_5_ksfff(self.kind.get(), s, 0.7f32, 0.0f32, self.time.get());
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l94: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (8i32))) { break 'l94; }
let mut f: f32 = (((k) as f32) / 8.0f32);
let mut jx: f32 = (if (k == (8i32)) { 0.0f32 } else { (((jitter.clone().next_float() - 0.5f32) * 0.25f32) * sz) });
let mut jz: f32 = (if (k == (8i32)) { 0.0f32 } else { (((jitter.clone().next_float() - 0.5f32) * 0.25f32) * sz) });
let mut q: Arr<f32> = Arr::of(vec![((x0 + ((x1 - x0) * f)) + jx), (2.35f32 * (1.0f32 - f)), ((z0 + ((z1 - z0) * f)) + jz)]);
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (0.18f32 * sz), c, (0.5f32 * flash));
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (0.05f32 * sz), (16777215i32), flash);
{ prev = q.clone(); };
}
}
let _ = out.sprite(x1, 0.04f32, z1, (0.5f32 * sz), c, (0.6f32 * flash), DISC);
}
}

pub fn koi_count(mut s: Settings) -> i32 {
return math::max_i32((3i32), math::min_i32((6i32), math::round_f32((4.0f32 * (0.5f32 + (0.5f32 * s.density))))));
}

pub fn draw_koi(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut water: i32 = (if (s.color == (0i32)) { (2865353i32) } else { mix(color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), (0i32), 0.25f32) });
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.35f32 * sz), water, 0.32f32, DISC);
let _ = out.sprite(0.0f32, 0.035f32, 0.0f32, (0.9f32 * sz), mix(water, (16777215i32), 0.3f32), 0.15f32, DISC);
let _ = out.sprite(0.0f32, 0.04f32, 0.0f32, ((1.15f32 * sz) / 0.74f32), mix(water, (16777215i32), 0.4f32), 0.3f32, (HALO | FLAT));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l95: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l95; }
let mut per: f32 = 2.4f32;
let mut tt: f32 = (self.time.get() + (((k) as f32) * 0.6f32));
let mut ph: f32 = ((tt % per) / per);
let mut at: i32 = (((((tt / per)) as i32)).wrapping_mul((7i32))).wrapping_add(k);
let mut a: f32 = (Emitter::hash(at, (15i32)) * TAU);
let mut r: f32 = ((0.3f32 + (0.7f32 * Emitter::hash(at, (16i32)))) * sz);
let mut rr: f32 = (0.03f32 + ((ph * 0.3f32) * sz));
let _ = out.sprite((r * cos(a)), 0.045f32, (r * sin(a)), (rr / 0.74f32), mix(water, (16777215i32), 0.6f32), ((1.0f32 - ph) * 0.6f32), (HALO | FLAT));
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l96: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l96; }
let mut a: f32 = ((((((i) as f32) * TAU) / 5.0f32) + 0.3f32) + (self.time.get() * 0.05f32));
let mut r: f32 = ((0.95f32 + (0.1f32 * Emitter::hash(i, (17i32)))) * sz);
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let _ = out.sprite_rot(x, 0.05f32, z, (0.15f32 * sz), (if (s.color == (0i32)) { (5685866i32) } else { color_5_ksfff(self.kind.get(), s, 1.0f32, (((i) as f32) / 5.0f32), self.time.get()) }), 0.85f32, (LILY | FLAT), ((Emitter::hash(i, (18i32)) * TAU) + (0.15f32 * sin(((self.time.get() * 0.4f32) + ((i) as f32))))));
if ((i).wrapping_rem((2i32)) == (0i32)) {
let mut petal: i32 = (if (s.color == (0i32)) { (16752335i32) } else { color_5_ksfff(self.kind.get(), s, 0.0f32, (((i) as f32) / 5.0f32), self.time.get()) });
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l97: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (6i32))) { break 'l97; }
let mut pa: f32 = (((((k) as f32) * TAU) / 6.0f32) + ((i) as f32));
let _ = out.sprite_rot((x + ((0.03f32 * sz) * cos(pa))), 0.07f32, (z + ((0.03f32 * sz) * sin(pa))), (0.035f32 * sz), petal, 0.9f32, (PETAL | FLAT), ((-pa) - (((std::f64::consts::PI) as f32) / 2.0f32)));
}
}
let _ = out.sprite(x, 0.08f32, z, (0.03f32 * sz), (16774304i32), 0.9f32, (SPARKLE | FLAT));
}
}
}
let mut n: i32 = Emitter::koi_count(s);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l98: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l98; }
let mut dir: f32 = ((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
let mut a: f32 = (((self.time.get() * (0.6f32 + (0.15f32 * ((i) as f32)))) * dir) + ((((i) as f32) * TAU) / ((n) as f32)));
let mut r: f32 = (((0.55f32 + (0.25f32 * Emitter::hash(i, (9i32)))) + (0.08f32 * sin(((self.time.get() * 0.7f32) + ((i) as f32))))) * sz);
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let mut heading: f32 = ((a + ((dir * ((std::f64::consts::PI) as f32)) / 2.0f32)) + (0.18f32 * sin(((self.time.get() * 7.0f32) + ((i) as f32)))));
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (if ((i).wrapping_rem((3i32)) == (1i32)) { 1.0f32 } else { 0.0f32 }), (((i) as f32) / ((n) as f32)), self.time.get());
let _ = out.sprite(x, 0.05f32, z, (0.2f32 * sz), c, 0.2f32, DISC);
let _ = out.sprite_rot(x, 0.07f32, z, ((0.21f32 * sz) * (0.85f32 + (0.3f32 * Emitter::hash(i, (10i32))))), c, 0.95f32, (KOI | FLAT), ((-heading) - (((std::f64::consts::PI) as f32) / 2.0f32)));
}
}
}

pub fn blade_count(mut s: Settings) -> i32 {
return math::max_i32((5i32), math::min_i32((12i32), math::round_f32((8.0f32 * (0.5f32 + (0.5f32 * s.density))))));
}

pub fn ease(mut x: f32) -> f32 {
{ x = math::max_f32(0.0f32, math::min_f32(1.0f32, x)); };
return ((x * x) * (3.0f32 - (2.0f32 * x)));
}

pub fn blade(mut i: i32, mut n: i32, mut tt: f32, mut s: Settings) -> Arr<f32> {
let mut strike: i32 = (((tt / STRIKE)) as i32);
let mut ph: f32 = ((tt % STRIKE) / STRIKE);
let mut dive: f32 = 0.0f32;
if (math::floor_mod_i32(strike, n) == i) {
{ dive = (if (ph < 0.35f32) { (Emitter::ease((ph / 0.35f32)) * Emitter::ease((ph / 0.35f32))) } else { (if (ph < 0.55f32) { 1.0f32 } else { (1.0f32 - Emitter::ease(((ph - 0.55f32) / 0.45f32))) }) }); };
}
let mut a: f32 = (((((i) as f32) * TAU) / ((n) as f32)) + (tt * 0.5f32));
let mut r: f32 = ((0.85f32 * s.size) * (1.0f32 + (0.12f32 * dive)));
let mut y: f32 = ((1.25f32 + (0.06f32 * sin(((tt * 1.6f32) + ((i) as f32))))) - (dive * 0.92f32));
return Arr::of(vec![(r * cos(a)), y, (r * sin(a))]);
}

pub fn update_blades(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut strike: i32 = (((self.time.get() / STRIKE)) as i32);
let mut ph: f32 = ((self.time.get() % STRIKE) / STRIKE);
if ((ph >= 0.35f32) && (strike != self.last_strike.get())) {
{ let v__ = strike; self.last_strike.set(v__.clone()); };
let mut n: i32 = Emitter::blade_count(s);
let mut at: Arr<f32> = Emitter::blade(math::floor_mod_i32(strike, n), n, self.time.get(), s);
let _ = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + 0.04f64), (pz + ((at.clone().get((2i32))) as f64)), 0.55f32, (0.1f32 * s.size), ROLE_RING);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l99: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < math::round_f32((10.0f32 * s.density)))) { break 'l99; }
let mut p: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + 0.06f64), (pz + ((at.clone().get((2i32))) as f64)), self.rnd(0.4f32, 0.7f32), (self.rnd(0.04f32, 0.06f32) * s.size), SPARKLE);
let mut a: f32 = self.rnd(0.0f32, TAU);
{ let v__ = (cos(a) * self.rnd(0.6f32, 1.4f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(1.0f32, 2.2f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (sin(a) * self.rnd(0.6f32, 1.4f32)); p.clone().vz.set(v__.clone()); };
}
}
}
}

pub fn draw_blades(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut n: i32 = Emitter::blade_count(s);
let mut ph: f32 = ((self.time.get() % STRIKE) / STRIKE);
let mut impact: f32 = (if (ph >= 0.35f32) { ((math::exp_f64(((((-(ph - 0.35f32)) * 9.0f32)) as f64))) as f32) } else { 0.0f32 });
let mut gr: f32 = (0.95f32 * sz);
let mut gc: i32 = color_5_ksfff(self.kind.get(), s, 0.6f32, 0.0f32, self.time.get());
{
let mut sq: i32 = (0i32);
let mut first__ = true;
'l100: loop {
if !first__ {
{ let o__ = sq; let v__ = (o__).wrapping_add(1i32); sq = v__; };
}
first__ = false;
if !((sq < (2i32))) { break 'l100; }
let mut base: f32 = (((self.time.get() * 0.2f32) * (((if (sq == (0i32)) { (1i32) } else { (-1i32) })) as f32)) + ((((sq) as f32) * ((std::f64::consts::PI) as f32)) / 4.0f32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l101: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l101; }
let mut a1: f32 = (base + ((((k) as f32) * ((std::f64::consts::PI) as f32)) / 2.0f32));
let mut a2: f32 = (a1 + (((std::f64::consts::PI) as f32) / 2.0f32));
let _ = out.beam((gr * cos(a1)), 0.04f32, (gr * sin(a1)), (gr * cos(a2)), 0.04f32, (gr * sin(a2)), (0.025f32 * sz), gc, (0.35f32 + (0.5f32 * impact)));
}
}
}
}
let _ = out.sprite(0.0f32, 0.045f32, 0.0f32, (gr / 0.74f32), gc, (0.3f32 + (0.4f32 * impact)), (HALO | FLAT));
let _ = out.sprite(0.0f32, 0.045f32, 0.0f32, ((0.6f32 * sz) / 0.74f32), gc, (0.2f32 + (0.3f32 * impact)), (HALO | FLAT));
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.3f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), (0.1f32 + (0.25f32 * impact)), DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l102: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l102; }
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (Emitter::hash(i, (19i32)) * 0.6f32), (((i) as f32) / ((n) as f32)), self.time.get());
let mut sway: f32 = (0.08f32 * sin(((self.time.get() * 1.3f32) + (((i) as f32) * 1.7f32))));
{
let mut k: i32 = (3i32);
let mut first__ = true;
'l103: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k >= (1i32))) { break 'l103; }
let mut g: Arr<f32> = Emitter::blade(i, n, (self.time.get() - (((k) as f32) * 0.035f32)), s);
let _ = out.sprite_rot(g.clone().get((0i32)), g.clone().get((1i32)), g.clone().get((2i32)), (0.33f32 * sz), c, (0.22f32 * (1.0f32 - (((k) as f32) / 4.0f32))), (BLADE | UPRIGHT), (((std::f64::consts::PI) as f32) + sway));
}
}
let mut p: Arr<f32> = Emitter::blade(i, n, self.time.get(), s);
let _ = out.sprite(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.3f32 * sz), c, 0.18f32, GLOW);
let _ = out.sprite_rot(p.clone().get((0i32)), p.clone().get((1i32)), p.clone().get((2i32)), (0.33f32 * sz), mix(c, (16777215i32), 0.25f32), 0.95f32, (BLADE | UPRIGHT), (((std::f64::consts::PI) as f32) + sway));
}
}
}

pub fn emit_lanterns(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut k: i32 = self.count_3(t, (2.2f32 * s.density), (0i32));
let mut first__ = true;
'l104: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l104; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.45f32, 1.1f32) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(0.2f32, 1.2f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(6.0f32, 8.0f32), (self.rnd(0.12f32, 0.16f32) * sz), LANTERN);
{ let v__ = self.rnd(0.3f32, 0.45f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(0.8f32, 1.4f32); p.clone().spin.set(v__.clone()); };
}
}
{
let mut k: i32 = self.count_3(t, (5.0f32 * s.density), (1i32));
let mut first__ = true;
'l105: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l105; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (0.7f32 * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + 0.1f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(1.0f32, 1.6f32), (self.rnd(0.025f32, 0.04f32) * sz), GLOW);
{ let v__ = self.rnd(0.3f32, 0.6f32); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn emit_pyjama(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
{
let mut k: i32 = self.count_3(t, (1.1f32 * s.density), (0i32));
let mut first__ = true;
'l106: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l106; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.spawn((px + ((math::cos_f64(((a) as f64)) * 0.3f64) * ((sz) as f64))), (py + 1.7f64), (pz + ((math::sin_f64(((a) as f64)) * 0.3f64) * ((sz) as f64))), self.rnd(2.0f32, 2.5f32), (self.rnd(0.06f32, 0.085f32) * sz), SNOOZE);
{ let v__ = self.rnd(0.16f32, 0.22f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(1.6f32, 2.2f32); p.clone().spin.set(v__.clone()); };
}
}
{
let mut k: i32 = self.count_3(t, (4.0f32 * s.density), (1i32));
let mut first__ = true;
'l107: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l107; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.6f32, 1.2f32) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(0.3f32, 2.1f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(1.2f32, 2.0f32), (self.rnd(0.05f32, 0.08f32) * sz), STAR);
{ let v__ = self.rnd((-0.03f32), 0.03f32); p.clone().vy.set(v__.clone()); };
}
}
{
let mut k: i32 = self.count_3(t, (1.5f32 * s.density), (2i32));
let mut first__ = true;
'l108: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l108; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.5f32, 0.9f32) * sz);
let _ = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(0.05f32, 0.25f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(3.0f32, 4.0f32), (self.rnd(0.25f32, 0.35f32) * sz), SMOKE);
}
}
}

pub fn lucky_pos(&self, mut i: i32, mut at: f32, mut sz: f32) -> Arr<f32> {
let mut a: f32 = ((at * 0.5f32) + ((((i) as f32) * TAU) / ((LUCKY_BLOCKS) as f32)));
let mut r: f32 = (0.74f32 * sz);
return Arr::of(vec![(r * cos(a)), ((1.1f32 + (0.17f32 * (((((i).wrapping_mul((2i32))).wrapping_rem((5i32))).wrapping_rem((3i32))) as f32))) + (0.06f32 * sin(((at * 1.5f32) + (((i) as f32) * 2.1f32))))), (r * sin(a))]);
}

pub fn lucky_cycle(&self, mut i: i32, mut at: f32) -> f32 {
return Emitter::frac(((at / LUCKY_POP) + (((i) as f32) / ((LUCKY_BLOCKS) as f32))));
}

pub fn emit_lucky(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
let mut before: f32 = self.lucky_last.get();
{ let v__ = self.time.get(); self.lucky_last.set(v__.clone()); };
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l109: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < LUCKY_BLOCKS)) { break 'l109; }
if ((before <= 0.0f32) || (self.lucky_cycle(i, self.time.get()) >= self.lucky_cycle(i, before))) {
continue 'l109;
}
let mut b: Arr<f32> = self.lucky_pos(i, self.time.get(), sz);
let mut coins: i32 = math::max_i32((3i32), math::round_f32((6.0f32 * s.density)));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l110: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < coins)) { break 'l110; }
let mut a: f32 = (((((k) as f32) * TAU) / ((coins) as f32)) + self.rnd(0.0f32, 0.6f32));
let mut out: f32 = (self.rnd(0.35f32, 0.7f32) * sz);
let mut p: Rc<P> = self.spawn((px + ((b.clone().get((0i32))) as f64)), ((py + ((b.clone().get((1i32))) as f64)) + (((0.13f32 * sz)) as f64)), (pz + ((b.clone().get((2i32))) as f64)), self.rnd(0.85f32, 1.05f32), (0.011f32 * sz), COIN);
{ let v__ = ((cos(a) * out) + (b.clone().get((0i32)) * 0.5f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = ((sin(a) * out) + (b.clone().get((2i32)) * 0.5f32)); p.clone().vz.set(v__.clone()); };
{ let v__ = (self.rnd(1.7f32, 2.3f32) * (0.7f32 + (0.3f32 * sz))); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(7.0f32, 11.0f32); p.clone().spin.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l111: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (6i32))) { break 'l111; }
let mut p: Rc<P> = self.bit((px + ((b.clone().get((0i32))) as f64)), ((py + ((b.clone().get((1i32))) as f64)) + (((0.13f32 * sz)) as f64)), (pz + ((b.clone().get((2i32))) as f64)), self.rnd(0.4f32, 0.6f32), (self.rnd(0.012f32, 0.02f32) * sz), self.paint(s, (if ((k).wrapping_rem((3i32)) == (0i32)) { (14272511i32) } else { (16762161i32) }), 0.2f32, 0.0f32), false);
{ let v__ = self.rnd((-0.6f32), 0.6f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.2f32, 0.8f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.6f32), 0.6f32); p.clone().vz.set(v__.clone()); };
}
}
}
}
}

pub fn coin(&self, mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut yaw: f32, mut unit: f32, mut gold: i32) {
let mut m: Arr<f32> = Emitter::model(x, y, z, yaw, 0.0f32, unit);
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 3.6f32, 2.2f32, 0.8f32, BLOCK, gold);
let _ = Emitter::part(out, m.clone(), 0.0f32, 2.9f32, 0.0f32, 2.2f32, 0.7f32, 0.8f32, BLOCK, mix(gold, (16777215i32), 0.25f32));
let _ = Emitter::part(out, m.clone(), 0.0f32, (-2.9f32), 0.0f32, 2.2f32, 0.7f32, 0.8f32, BLOCK, mix((0i32), gold, 0.85f32));
}

pub fn draw_lucky(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l112: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < LUCKY_BLOCKS)) { break 'l112; }
let mut b: Arr<f32> = self.lucky_pos(i, self.time.get(), sz);
let mut v: f32 = self.lucky_cycle(i, self.time.get());
let mut tier: i32 = (M_LUCKY).wrapping_add((if (s.color == (0i32)) { ((i).wrapping_add(((math::floor_f64(((((self.time.get() / LUCKY_POP) + (((i) as f32) / ((LUCKY_BLOCKS) as f32)))) as f64))) as i32))).wrapping_rem((7i32)) } else { (1i32) }));
let mut crouch: f32 = (if (v > 0.86f32) { Emitter::ease(((v - 0.86f32) / 0.14f32)) } else { 0.0f32 });
let mut jump: f32 = (if (v < 0.12f32) { Emitter::hop((v / 0.12f32)) } else { 0.0f32 });
let mut h: f32 = (0.115f32 * sz);
let mut wide: f32 = (h * ((1.0f32 + (0.14f32 * crouch)) - (0.08f32 * jump)));
let mut high: f32 = (h * ((1.0f32 - (0.24f32 * crouch)) + (0.14f32 * jump)));
let mut yaw: f32 = (((self.time.get() * 0.9f32) + (((i) as f32) * 1.3f32)) + (if (v < 0.25f32) { ((Emitter::ease((v / 0.25f32)) * TAU) / 2.0f32) } else { 0.0f32 }));
let _ = Emitter::box_(out, b.clone().get((0i32)), (((b.clone().get((1i32)) - h) + high) + ((0.09f32 * sz) * jump)), b.clone().get((2i32)), wide, high, wide, yaw, 0.0f32, tier, tier, tier, tier, tier, self.paint(s, (16777215i32), (((i) as f32) / 4.0f32), (((i) as f32) / 5.0f32)), 1.0f32);
}
}
}

pub fn draw_pyjama(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.2f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), 0.2f32, DISC);
let mut rock: f32 = (0.18f32 * sin((self.time.get() * 0.8f32)));
let mut bob: f32 = (0.035f32 * sin((self.time.get() * 1.1f32)));
let mut moon: i32 = color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get());
let mut moon_y: f32 = ((2.0f32 + (0.32f32 * sz)) + bob);
let _ = out.sprite(0.0f32, moon_y, 0.0f32, (0.4f32 * sz), moon, 0.26f32, GLOW);
let _ = out.sprite_rot(0.0f32, moon_y, 0.0f32, (0.24f32 * sz), mix(moon, (16777215i32), 0.35f32), 0.98f32, (MOON | FACING), rock);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l113: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l113; }
let mut a: f32 = (((((i) as f32) * TAU) / 10.0f32) + (self.time.get() * 0.25f32));
let mut r: f32 = (0.75f32 * sz);
let mut tw: f32 = (0.55f32 + (0.45f32 * sin(((self.time.get() * (2.3f32 + (((i).wrapping_rem((3i32))) as f32))) + (((i) as f32) * 1.7f32)))));
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (if ((i).wrapping_rem((2i32)) == (0i32)) { 0.0f32 } else { 1.0f32 }), (((i) as f32) / 10.0f32), self.time.get());
let _ = out.sprite((r * cos(a)), (1.9f32 + (0.08f32 * sin((self.time.get() + ((i) as f32))))), (r * sin(a)), ((0.07f32 * sz) * (0.7f32 + (0.5f32 * tw))), mix(c, (16777215i32), 0.3f32), tw, STAR);
}
}
}

pub fn draw_lanterns(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.2f32 * sz), color_5_ksfff(self.kind.get(), s, 0.5f32, 0.0f32, self.time.get()), 0.2f32, DISC);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l114: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (12i32))) { break 'l114; }
let mut a: f32 = (((((i) as f32) * TAU) / 12.0f32) + 0.2f32);
let mut x: f32 = ((0.7f32 * sz) * cos(a));
let mut z: f32 = ((0.7f32 * sz) * sin(a));
let mut flicker: f32 = (0.85f32 + (0.15f32 * sin(((self.time.get() * ((((11i32)).wrapping_add((i).wrapping_rem((4i32)))) as f32)) + (((i).wrapping_mul((3i32))) as f32)))));
let _ = out.sprite(x, 0.06f32, z, (0.13f32 * sz), color_5_ksfff(self.kind.get(), s, 0.6f32, (((i) as f32) / 12.0f32), self.time.get()), (0.3f32 * flicker), GLOW);
let _ = out.sprite(x, 0.07f32, z, ((0.045f32 * sz) * flicker), mix(color_5_ksfff(self.kind.get(), s, 0.0f32, (((i) as f32) / 12.0f32), self.time.get()), (16777215i32), 0.3f32), 0.95f32, (FLAME | UPRIGHT));
}
}
}

pub fn gyro(&self, mut k: i32, mut th: f32, mut s: Settings) -> Arr<f32> {
let mut r: f32 = (1.08f32 * s.size);
let mut tilt: f32 = (if (k == (0i32)) { 1.15f32 } else { (-1.15f32) });
let mut spin: f32 = (((self.time.get() * (0.6f32 + (0.3f32 * ((k) as f32)))) * (((if ((k).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) })) as f32)) + (((k) as f32) * 1.3f32));
let mut x: f32 = (r * cos(th));
let mut z: f32 = (r * sin(th));
let mut y: f32 = ((-z) * sin(tilt));
{ z = (z * cos(tilt)); };
return Arr::of(vec![((x * cos(spin)) - (z * sin(spin))), (1.05f32 + y), ((x * sin(spin)) + (z * cos(spin)))]);
}

pub fn draw_chrono(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let _ = out.sprite(0.0f32, 0.03f32, 0.0f32, (1.3f32 * sz), color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()), 0.15f32, DISC);
let _ = out.sprite_rot(0.0f32, 0.04f32, 0.0f32, (1.05f32 * sz), color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get()), 0.85f32, (DIAL | FLAT), ((-self.time.get()) * 0.05f32));
let mut am: f32 = (self.time.get() * 0.9f32);
let mut ah: f32 = (self.time.get() * 0.075f32);
let mut c1: i32 = color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get());
let _ = out.beam(0.0f32, 0.05f32, 0.0f32, ((0.82f32 * sz) * cos(am)), 0.05f32, ((0.82f32 * sz) * sin(am)), (0.03f32 * sz), c1, 0.9f32);
let _ = out.sprite(((0.82f32 * sz) * cos(am)), 0.06f32, ((0.82f32 * sz) * sin(am)), (0.06f32 * sz), mix(c1, (16777215i32), 0.5f32), 1.0f32, SPARKLE);
let _ = out.beam(0.0f32, 0.05f32, 0.0f32, ((0.55f32 * sz) * cos(ah)), 0.05f32, ((0.55f32 * sz) * sin(ah)), (0.045f32 * sz), color_5_ksfff(self.kind.get(), s, 0.0f32, 0.0f32, self.time.get()), 0.9f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l115: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l115; }
let mut c: i32 = color_5_ksfff(self.kind.get(), s, ((k) as f32), (((k) as f32) * 0.5f32), self.time.get());
let mut prev: Arr<f32> = self.gyro(k, 0.0f32, s);
{
let mut j: i32 = (1i32);
let mut first__ = true;
'l116: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j <= (40i32))) { break 'l116; }
let mut q: Arr<f32> = self.gyro(k, ((((j) as f32) * TAU) / 40.0f32), s);
let _ = out.beam(prev.clone().get((0i32)), prev.clone().get((1i32)), prev.clone().get((2i32)), q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), (0.02f32 * sz), c, 0.7f32);
{ prev = q.clone(); };
}
}
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l117: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < (12i32))) { break 'l117; }
let mut q: Arr<f32> = self.gyro(k, (((((j) as f32) * TAU) / 12.0f32) + ((self.time.get() * 1.2f32) * (((if (k == (0i32)) { (1i32) } else { (-1i32) })) as f32))), s);
let _ = out.sprite(q.clone().get((0i32)), q.clone().get((1i32)), q.clone().get((2i32)), ((if ((j).wrapping_rem((3i32)) == (0i32)) { 0.06f32 } else { 0.035f32 }) * sz), mix(c, (16777215i32), 0.4f32), 0.9f32, SPARKLE);
}
}
}
}
{
let mut g: i32 = (0i32);
let mut first__ = true;
'l118: loop {
if !first__ {
{ let o__ = g; let v__ = (o__).wrapping_add(1i32); g = v__; };
}
first__ = false;
if !((g < (3i32))) { break 'l118; }
let mut a: f32 = (((((g) as f32) * TAU) / 3.0f32) + (self.time.get() * 0.15f32));
let mut size: f32 = ((if (g == (0i32)) { 0.16f32 } else { (if (g == (1i32)) { 0.12f32 } else { 0.2f32 }) }) * sz);
let mut x: f32 = ((0.7f32 * sz) * cos(a));
let mut z: f32 = ((0.7f32 * sz) * sin(a));
let mut y: f32 = ((1.55f32 + (0.12f32 * ((g) as f32))) + (0.04f32 * sin((self.time.get() + ((g) as f32)))));
let _ = out.sprite(x, y, z, (size * 1.6f32), color_5_ksfff(self.kind.get(), s, 0.5f32, (((g) as f32) / 3.0f32), self.time.get()), 0.12f32, GLOW);
let _ = out.sprite_rot(x, y, z, size, color_5_ksfff(self.kind.get(), s, (0.3f32 * ((g) as f32)), (((g) as f32) / 3.0f32), self.time.get()), 0.85f32, (GEAR | UPRIGHT), (((self.time.get() * 0.18f32) / size) * (((if ((g).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) })) as f32)));
}
}
}

pub fn emit_chrono(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
{
let mut k: i32 = self.count_3(t, (10.0f32 * s.density), (0i32));
let mut first__ = true;
'l119: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l119; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.3f32, 1.0f32) * s.size);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + 0.1f64), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(1.6f32, 2.4f32), (self.rnd(0.025f32, 0.045f32) * s.size), (if self.random.get().next_boolean() { SPARKLE } else { GLOW }));
{ let v__ = self.rnd(0.3f32, 0.6f32); p.clone().vy.set(v__.clone()); };
}
}
}

pub fn face(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut nx: f32, mut ny: f32, mut nz: f32, mut ux: f32, mut uy: f32, mut uz: f32, mut vx: f32, mut vy: f32, mut vz: f32, mut cell: i32, mut rgb: i32, mut alpha: f32) {
let mut len: f32 = ((math::sqrt_f64((((((nx * nx) + (ny * ny)) + (nz * nz))) as f64))) as f32);
if (len < 1.0E-5f32) {
return;
}
let mut light: f32 = math::max_f32(0.45f32, math::min_f32(1.0f32, ((0.72f32 + ((0.28f32 * ny) / len)) + ((0.12f32 * nx) / len))));
let mut cx: f32 = (x + nx);
let mut cy: f32 = (y + ny);
let mut cz: f32 = (z + nz);
let _ = Emitter::dyed(out, Arr::of(vec![((cx - ux) + vx), ((cy - uy) + vy), ((cz - uz) + vz), ((cx - ux) - vx), ((cy - uy) - vy), ((cz - uz) - vz), ((cx + ux) - vx), ((cy + uy) - vy), ((cz + uz) - vz), ((cx + ux) + vx), ((cy + uy) + vy), ((cz + uz) + vz)]), (cell | ONE_SIDED), rgb, light, alpha);
}

pub fn dyed(mut out: &dyn Out, mut q: Arr<f32>, mut cell: i32, mut rgb: i32, mut light: f32, mut alpha: f32) {
let mut flag: i32 = (cell & ONE_SIDED);
let mut n: i32 = ((cell).wrapping_sub(flag)).wrapping_sub(MINI_CELLS);
let mut part: i32 = (-1i32);
let mut kept: i32 = (-1i32);
if (((rgb != (16777215i32)) && (n >= (0i32))) && (n < (140i32))) {
{ part = DYED_PART.with(Arr::clone).get(n); };
{ kept = KEPT_PART.with(Arr::clone).get(n); };
}
if (kept >= (0i32)) {
let _ = out.quad(q.clone(), ((MINI_CELLS).wrapping_add(kept) | flag), mix((0i32), (16777215i32), light), alpha);
}
if (part >= (0i32)) {
let _ = out.quad(q.clone(), ((MINI_CELLS).wrapping_add(part) | flag), mix((0i32), rgb, light), alpha);
} else {
if (kept < (0i32)) {
let _ = out.quad(q.clone(), cell, mix((0i32), rgb, light), alpha);
}
}
}

pub fn cube_12(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut yaw: f32, mut tilt: f32, mut shape: i32, mut rgb: i32, mut alpha: f32) {
if (alpha <= 0.01f32) {
return;
}
let mut cy: f32 = cos(yaw);
let mut sy: f32 = sin(yaw);
let mut ct: f32 = cos(tilt);
let mut st: f32 = sin(tilt);
let mut ax: f32 = (cy * hx);
let mut az: f32 = ((-sy) * hx);
let mut bx: f32 = ((sy * st) * hy);
let mut by: f32 = (ct * hy);
let mut bz: f32 = ((cy * st) * hy);
let mut cx: f32 = ((sy * ct) * hz);
let mut cyy: f32 = ((-st) * hz);
let mut cz: f32 = ((cy * ct) * hz);
let mut cell: i32 = cell(shape);
let _ = Emitter::face(out, x, y, z, cx, cyy, cz, ax, 0.0f32, az, bx, by, bz, cell, rgb, alpha);
let _ = Emitter::face(out, x, y, z, ax, 0.0f32, az, (-cx), (-cyy), (-cz), bx, by, bz, cell, rgb, alpha);
let _ = Emitter::face(out, x, y, z, (-cx), (-cyy), (-cz), (-ax), 0.0f32, (-az), bx, by, bz, cell, rgb, alpha);
let _ = Emitter::face(out, x, y, z, (-ax), 0.0f32, (-az), cx, cyy, cz, bx, by, bz, cell, rgb, alpha);
let _ = Emitter::face(out, x, y, z, bx, by, bz, ax, 0.0f32, az, (-cx), (-cyy), (-cz), cell, rgb, alpha);
let _ = Emitter::face(out, x, y, z, (-bx), (-by), (-bz), ax, 0.0f32, az, cx, cyy, cz, cell, rgb, alpha);
}

pub fn cube_10(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut half: f32, mut yaw: f32, mut tilt: f32, mut shape: i32, mut rgb: i32, mut alpha: f32) {
let _ = Emitter::cube_12(out, x, y, z, half, half, half, yaw, tilt, shape, rgb, alpha);
}

pub fn card(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut size: f32, mut yaw: f32, mut flip: f32, mut shape: i32, mut rgb: i32, mut alpha: f32) {
let mut ax: f32 = (cos(yaw) * size);
let mut az: f32 = (sin(yaw) * size);
let mut bx: f32 = (((-sin(yaw)) * sin(flip)) * size);
let mut by: f32 = (cos(flip) * size);
let mut bz: f32 = ((cos(yaw) * sin(flip)) * size);
let _ = out.quad(Arr::of(vec![((x - ax) + bx), (y + by), ((z - az) + bz), ((x - ax) - bx), (y - by), ((z - az) - bz), ((x + ax) - bx), (y - by), ((z + az) - bz), ((x + ax) + bx), (y + by), ((z + az) + bz)]), cell(shape), rgb, alpha);
}

pub fn wash(&self, mut s: Settings, mut f: f32, mut hue_seed: f32) -> i32 {
return (if (s.color == (0i32)) { (16777215i32) } else { math::min_i32((16777214i32), mix(color_5_ksfff(self.kind.get(), s, f, hue_seed, self.time.get()), (16777215i32), 0.1f32)) });
}

pub fn frac(mut v: f32) -> f32 {
return (v - ((math::floor_f64(((v) as f64))) as f32));
}

pub fn slime(mut i: i32, mut at: f32, mut sz: f32) -> Arr<f32> {
let mut u: f32 = ((at / SLIME_HOP) + (((i) as f32) / 3.0f32));
let mut f: f32 = Emitter::frac(u);
let mut g: f32 = math::min_f32(1.0f32, (f / 0.7f32));
let mut a: f32 = (((((math::floor_f64(((u) as f64))) as f32) + Emitter::ease(g)) * 0.8f32) + ((((i) as f32) * TAU) / 3.0f32));
let mut r: f32 = (0.6f32 * sz);
return Arr::of(vec![(r * cos(a)), ((((0.3f32 * 4.0f32) * g) * (1.0f32 - g)) * sz), (r * sin(a)), f]);
}

pub fn isle(mut i: i32, mut at: f32, mut sz: f32) -> Arr<f32> {
let mut a: f32 = (((((i) as f32) * TAU) / 5.0f32) + (0.25f32 * at));
let mut r: f32 = ((0.6f32 + (0.06f32 * (((i).wrapping_rem((2i32))) as f32))) * sz);
return Arr::of(vec![(r * cos(a)), (((0.26f32 + (0.085f32 * ((((i).wrapping_mul((3i32))).wrapping_rem((5i32))) as f32))) + (0.035f32 * sin(((at * 1.3f32) + (((i) as f32) * 1.9f32))))) * sz), (r * sin(a)), ((0.075f32 + (0.012f32 * ((((i).wrapping_mul((2i32))).wrapping_rem((3i32))) as f32))) * sz)]);
}

pub fn emit_voxel(&self, mut t: f32, mut s: Settings, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
let mut before: f32 = self.voxel_last.get();
{ let v__ = self.time.get(); self.voxel_last.set(v__.clone()); };
's120: {
match self.kind.get() {
Kind::PAYDAY => {
{
let mut k: i32 = self.count_2(t, (3.2f32 * s.density));
let mut first__ = true;
'l121: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l121; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = ((0.3f32 + (0.34f32 * self.random.get().next_float())) * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), ((py + 2.15f64) + ((self.rnd(0.0f32, 0.25f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(2.9f32, 3.3f32), (PIX * sz), BILL);
{ let v__ = (-self.rnd(0.6f32, 0.75f32)); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
{ let v__ = (self.rnd(2.6f32, 4.6f32) * (((if self.random.get().next_boolean() { (1i32) } else { (-1i32) })) as f32)); p.clone().spin.set(v__.clone()); };
}
}
}
Kind::RUNES => {
{
let mut k: i32 = self.count_2(t, (7.0f32 * s.density));
let mut first__ = true;
'l122: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l122; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (1.0f32 * sz);
let mut p: Rc<P> = self.spawn((px + (math::cos_f64(((a) as f64)) * ((r) as f64))), (py + ((self.rnd(0.3f32, 1.9f32)) as f64)), (pz + (math::sin_f64(((a) as f64)) * ((r) as f64))), self.rnd(0.8f32, 1.0f32), (self.rnd(0.012f32, 0.02f32) * sz), BLOCK);
{ let v__ = (((py + 1.1f64)) as f32); p.clone().spin.set(v__.clone()); };
}
}
}
Kind::TOXIC => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l123: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l123; }
let mut now: f32 = Emitter::slime(i, self.time.get(), sz).get((3i32));
let mut was: f32 = (if (before <= 0.0f32) { now } else { Emitter::slime(i, before, sz).get((3i32)) });
if ((was < 0.7f32) && (now >= 0.7f32)) {
let mut at: Arr<f32> = Emitter::slime(i, self.time.get(), sz);
let mut puddle: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + 0.04f64), (pz + ((at.clone().get((2i32))) as f64)), 1.5f32, (0.13f32 * sz), ROLE_VPUDDLE);
{ let v__ = self.rnd(0.0f32, TAU); puddle.clone().rot.set(v__.clone()); };
{
let mut k: i32 = math::max_i32((2i32), math::round_f32((3.0f32 * s.density)));
let mut first__ = true;
'l124: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l124; }
let mut p: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), (py + 0.06f64), (pz + ((at.clone().get((2i32))) as f64)), self.rnd(0.3f32, 0.45f32), (self.rnd(0.012f32, 0.02f32) * sz), ROLE_VBIT);
{ let v__ = self.rnd((-0.6f32), 0.6f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.9f32, 1.5f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.6f32), 0.6f32); p.clone().vz.set(v__.clone()); };
}
}
}
}
}
}
Kind::ISLES => {
{
let mut k: i32 = self.count_2(t, (2.2f32 * s.density));
let mut first__ = true;
'l125: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l125; }
let mut at: Arr<f32> = Emitter::isle(self.random.get().next_int((5i32)), self.time.get(), sz);
let mut p: Rc<P> = self.spawn(((px + ((at.clone().get((0i32))) as f64)) + (((self.rnd((-0.5f32), 0.5f32) * at.clone().get((3i32)))) as f64)), ((py + ((at.clone().get((1i32))) as f64)) - (((0.09f32 * sz)) as f64)), ((pz + ((at.clone().get((2i32))) as f64)) + (((self.rnd((-0.5f32), 0.5f32) * at.clone().get((3i32)))) as f64)), self.rnd(0.5f32, 0.7f32), (self.rnd(0.008f32, 0.013f32) * sz), BLOCK);
{ let v__ = self.rnd(0.0f32, TAU); p.clone().rot.set(v__.clone()); };
}
}
}
_ => {
}
}
}
}

pub fn move_voxel(&self, mut p: Rc<P>, mut t: f32, mut px: f64, mut pz: f64) {
if (p.clone().shape.get() == ROLE_VBIT) {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (5.5f32 * t)); t__.set(v__); };
return;
}
's126: {
match self.kind.get() {
Kind::PAYDAY => {
let mut phase: f32 = ((p.clone().age.get() * 2.3f32) + (p.clone().seed.get() * 20.0f32));
let mut axis: f32 = (p.clone().seed.get() * TAU);
{ let v__ = ((cos(axis) * cos(phase)) * 0.3f32); p.clone().vx.set(v__.clone()); };
{ let v__ = ((sin(axis) * cos(phase)) * 0.3f32); p.clone().vz.set(v__.clone()); };
{ let t__ = &p.clone().rot; let o__ = t__.get(); let v__ = (o__ + (p.clone().spin.get() * t)); t__.set(v__); };
}
Kind::RUNES => {
let mut dx: f32 = (((px - p.clone().x.get())) as f32);
let mut dy: f32 = (p.clone().spin.get() - ((p.clone().y.get()) as f32));
let mut dz: f32 = (((pz - p.clone().z.get())) as f32);
let mut d: f32 = math::max_f32(0.05f32, ((math::sqrt_f64((((((dx * dx) + (dy * dy)) + (dz * dz))) as f64))) as f32));
{ let v__ = (((dx / d) * 0.95f32) - ((dz / d) * 0.9f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = ((dy / d) * 0.95f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (((dz / d) * 0.95f32) + ((dx / d) * 0.9f32)); p.clone().vz.set(v__.clone()); };
}
Kind::ISLES => {
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ - (1.6f32 * t)); t__.set(v__); };
}
_ => {
}
}
}
}

pub fn draw_voxel_particle(&self, mut p: Rc<P>, mut s: Settings, mut x: f32, mut y: f32, mut z: f32, mut f: f32, mut out: &dyn Out) {
's127: {
match self.kind.get() {
Kind::PAYDAY => {
let mut lit: f32 = (0.62f32 + (0.38f32 * math::abs_f32(cos(p.clone().rot.get()))));
let _ = Emitter::card(out, x, y, z, p.clone().size.get(), ((p.clone().seed.get() * TAU) + (p.clone().age.get() * 0.7f32)), p.clone().rot.get(), (if (s.color == (0i32)) { BILL } else { BILL_TINT }), mix((0i32), self.wash(s, 0.4f32, p.clone().seed.get()), lit), Emitter::fade(p.clone(), 5.0f32, 2.5f32));
}
Kind::RUNES => {
let _ = Emitter::cube_10(out, x, y, z, p.clone().size.get(), ((p.clone().age.get() * 6.0f32) + (p.clone().seed.get() * 6.0f32)), (p.clone().age.get() * 5.0f32), BLOCK, mix(color_5_ksfff(self.kind.get(), s, f, p.clone().seed.get(), self.time.get()), (16777215i32), 0.25f32), Emitter::fade(p.clone(), 6.0f32, 4.0f32));
}
Kind::TOXIC => {
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (0.1f32 + (0.5f32 * p.clone().seed.get())), p.clone().seed.get(), self.time.get());
if (p.clone().shape.get() == ROLE_VPUDDLE) {
let _ = out.sprite_rot(x, y, z, (p.clone().size.get() * (0.5f32 + (0.5f32 * math::min_f32(1.0f32, (p.clone().age.get() * 6.0f32))))), mix(c, (0i32), 0.25f32), (Emitter::fade(p.clone(), 12.0f32, 1.2f32) * 0.85f32), (SPLAT | FLAT), p.clone().rot.get());
} else {
let _ = Emitter::cube_10(out, x, y, z, p.clone().size.get(), ((p.clone().age.get() * 9.0f32) + (p.clone().seed.get() * 6.0f32)), (p.clone().age.get() * 7.0f32), BLOCK, c, Emitter::fade(p.clone(), 20.0f32, 4.0f32));
}
}
Kind::ISLES => {
let _ = Emitter::cube_10(out, x, y, z, p.clone().size.get(), p.clone().rot.get(), 0.0f32, BLOCK, (if (p.clone().seed.get() < 0.3f32) { (8224646i32) } else { (9067068i32) }), Emitter::fade(p.clone(), 20.0f32, 3.0f32));
}
_ => {
}
}
}
}

pub fn draw_voxel(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
's128: {
match self.kind.get() {
Kind::PAYDAY => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l129: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l129; }
let mut a: f32 = ((0.9f32 * self.time.get()) + ((((i) as f32) * TAU) / 5.0f32));
let mut r: f32 = (0.56f32 * sz);
let mut y: f32 = ((0.72f32 + (0.17f32 * ((i) as f32))) + (0.06f32 * sin(((self.time.get() * 2.2f32) + (((i) as f32) * 1.9f32)))));
let mut flip: f32 = (0.45f32 * sin(((self.time.get() * 2.6f32) + (((i) as f32) * 2.3f32))));
let _ = Emitter::card(out, (r * cos(a)), y, (r * sin(a)), (PIX * sz), (a + (TAU / 4.0f32)), flip, (if (s.color == (0i32)) { BILL } else { BILL_TINT }), mix((0i32), self.wash(s, 0.3f32, (((i) as f32) / 5.0f32)), (0.8f32 + (0.2f32 * cos((flip * 2.0f32))))), 1.0f32);
}
}
}
Kind::COSMOS => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l130: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (26i32))) { break 'l130; }
let mut a: f32 = ((Emitter::hash(i, (1i32)) * TAU) + (self.time.get() * (0.5f32 + (0.35f32 * Emitter::hash(i, (2i32))))));
let mut r: f32 = ((0.42f32 + (0.3f32 * Emitter::hash(i, (3i32)))) * sz);
let mut y: f32 = ((0.98f32 + (((0.16f32 * sin((a + 0.6f32))) * r) / 0.6f32)) + (0.04f32 * sin(((self.time.get() * 1.3f32) + ((i) as f32)))));
let mut c: i32 = (if (s.color == (0i32)) { (if ((i).wrapping_rem((4i32)) == (0i32)) { (16052479i32) } else { (if ((i).wrapping_rem((4i32)) == (1i32)) { (9206783i32) } else { (if ((i).wrapping_rem((4i32)) == (2i32)) { (13073919i32) } else { (5934335i32) }) }) }) } else { color_5_ksfff(self.kind.get(), s, Emitter::hash(i, (4i32)), (((i) as f32) / 26.0f32), self.time.get()) });
let mut blink: f32 = (if (Emitter::hash(i, ((5i32)).wrapping_add((((((self.time.get() * 2.0f32) + (Emitter::hash(i, (6i32)) * 8.0f32))) as i32)).wrapping_rem((64i32)))) > 0.25f32) { 1.0f32 } else { 0.35f32 });
let _ = Emitter::cube_10(out, (r * cos(a)), y, (r * sin(a)), ((0.012f32 + (0.012f32 * Emitter::hash(i, (7i32)))) * sz), ((self.time.get() * 2.0f32) + ((i) as f32)), ((self.time.get() * 1.3f32) + ((i) as f32)), BLOCK, c, blink);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l131: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l131; }
let mut dir: f32 = ((if (i == (1i32)) { (-1i32) } else { (1i32) }) as f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l132: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (7i32))) { break 'l132; }
let mut a: f32 = ((dir * ((self.time.get() * (1.5f32 + (0.2f32 * ((i) as f32)))) - (((k) as f32) * 0.075f32))) + (((i) as f32) * 2.1f32));
let mut r: f32 = ((0.5f32 + (0.06f32 * ((i) as f32))) * sz);
let mut y: f32 = (1.05f32 + ((0.5f32 + (0.1f32 * ((i) as f32))) * sin(((a * 0.9f32) + (((i) as f32) * 2.2f32)))));
let mut c: i32 = (if (k == (0i32)) { (16777215i32) } else { mix(color_5_ksfff(self.kind.get(), s, 0.2f32, (((i) as f32) / 3.0f32), self.time.get()), color_5_ksfff(self.kind.get(), s, 1.0f32, (((i) as f32) / 3.0f32), self.time.get()), (((k) as f32) / 6.0f32)) });
let _ = Emitter::cube_10(out, (r * cos(a)), y, (r * sin(a)), ((if (k == (0i32)) { 0.026f32 } else { (0.02f32 - (0.0022f32 * ((k) as f32))) }) * sz), a, 0.0f32, BLOCK, c, (1.0f32 - (((k) as f32) * 0.11f32)));
}
}
}
}
let mut a: f32 = (self.time.get() * 0.45f32);
let mut r: f32 = (0.66f32 * sz);
let _ = Emitter::cube_10(out, (r * cos(a)), (0.98f32 + ((0.16f32 * sin((a + 0.6f32))) * 1.1f32)), (r * sin(a)), (0.034f32 * sz), (self.time.get() * 0.6f32), 0.3f32, BLOCK, (if (s.color == (0i32)) { (14210284i32) } else { mix(color_5_ksfff(self.kind.get(), s, 0.3f32, 0.2f32, self.time.get()), (16777215i32), 0.5f32) }), 1.0f32);
}
Kind::RUNES => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l133: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (8i32))) { break 'l133; }
let mut a: f32 = (((((i) as f32) * TAU) / 8.0f32) - (self.time.get() * 0.22f32));
let mut r: f32 = (0.62f32 * sz);
let mut wave: f32 = math::max_f32(0.0f32, sin(((self.time.get() * 2.4f32) - ((((i) as f32) * TAU) / 8.0f32))));
let _ = out.sprite_rot((r * cos(a)), 0.05f32, (r * sin(a)), (0.085f32 * sz), mix(color_5_ksfff(self.kind.get(), s, (1.0f32 - wave), (((i) as f32) / 8.0f32), self.time.get()), (16777215i32), (0.5f32 * wave)), (0.5f32 + ((0.5f32 * wave) * wave)), ((RUNE).wrapping_add((i).wrapping_rem((6i32))) | FLAT), ((-a) - (TAU / 4.0f32)));
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l134: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (4i32))) { break 'l134; }
let mut a: f32 = ((self.time.get() * 0.8f32) + ((((i) as f32) * TAU) / 4.0f32));
let mut r: f32 = (0.58f32 * sz);
let _ = out.sprite((r * cos(a)), (1.1f32 + (0.14f32 * sin(((self.time.get() * 1.4f32) + (((i) as f32) * 1.7f32))))), (r * sin(a)), (0.11f32 * sz), color_5_ksfff(self.kind.get(), s, (0.15f32 + (0.25f32 * ((i) as f32))), (((i) as f32) / 4.0f32), self.time.get()), 1.0f32, ((RUNE).wrapping_add((((i).wrapping_mul((2i32))).wrapping_add((1i32))).wrapping_rem((6i32))) | FACING));
}
}
}
Kind::TOXIC => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l135: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l135; }
let mut at: Arr<f32> = Emitter::slime(i, self.time.get(), sz);
let mut g: f32 = math::min_f32(1.0f32, (at.clone().get((3i32)) / 0.7f32));
let mut squash: f32 = (if (at.clone().get((3i32)) > 0.7f32) { (0.38f32 * sin((((at.clone().get((3i32)) - 0.7f32) / 0.3f32) * ((std::f64::consts::PI) as f32)))) } else { ((-0.2f32) * sin((g * ((std::f64::consts::PI) as f32)))) });
let mut h: f32 = ((0.085f32 - (0.012f32 * ((i) as f32))) * sz);
let mut hy: f32 = (h * (1.0f32 - squash));
let mut hx: f32 = (h * (1.0f32 + (squash * 0.7f32)));
let mut yaw: f32 = (((-math::atan2_f64(((at.clone().get((2i32))) as f64), ((at.clone().get((0i32))) as f64)))) as f32);
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (0.15f32 + (0.2f32 * ((i) as f32))), (((i) as f32) / 3.0f32), self.time.get());
let _ = out.sprite_rot(at.clone().get((0i32)), 0.04f32, at.clone().get((2i32)), ((0.1f32 * sz) * (1.0f32 - at.clone().get((1i32)))), mix(c, (0i32), 0.45f32), 0.6f32, (SPLAT | FLAT), (((i) as f32) * 2.0f32));
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) + hy), at.clone().get((2i32)), hx, hy, hx, yaw, 0.0f32, SLIME_FACE, c, 0.96f32);
}
}
}
Kind::STACKER => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l136: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l136; }
let mut a: f32 = ((0.7f32 * self.time.get()) + ((((i) as f32) * TAU) / 5.0f32));
let mut r: f32 = (0.6f32 * sz);
let mut y: f32 = ((0.5f32 + (0.26f32 * ((i) as f32))) + (0.05f32 * sin(((self.time.get() * 1.6f32) + (((i) as f32) * 2.1f32)))));
let mut u: f32 = ((self.time.get() * 0.55f32) + (((i) as f32) * 0.37f32));
let mut turn: f32 = (((((math::floor_f64(((u) as f64))) as f32) + Emitter::ease(math::min_f32(1.0f32, (Emitter::frac(u) / 0.35f32)))) * TAU) / 4.0f32);
let mut v: f32 = (Emitter::frac(((self.time.get() / 6.0f32) - (((i) as f32) / 5.0f32))) * 5.0f32);
let mut apart: f32 = (if (v < 1.0f32) { sin((v * ((std::f64::consts::PI) as f32))) } else { 0.0f32 });
let mut c: i32 = (if (s.color == (0i32)) { STACK_COLORS.with(Arr::clone).get(i) } else { color_5_ksfff(self.kind.get(), s, (((i) as f32) / 4.0f32), (((i) as f32) / 5.0f32), self.time.get()) });
let mut step: f32 = ((0.066f32 * sz) * (1.0f32 + (1.2f32 * apart)));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l137: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (4i32))) { break 'l137; }
let mut gx: f32 = STACK.with(Arr::clone).get(((i).wrapping_mul((8i32))).wrapping_add((k).wrapping_mul((2i32))));
let mut gy: f32 = STACK.with(Arr::clone).get((((i).wrapping_mul((8i32))).wrapping_add((k).wrapping_mul((2i32)))).wrapping_add((1i32)));
let mut lx: f32 = (((gx * cos(turn)) - (gy * sin(turn))) * step);
let mut ly: f32 = (((gx * sin(turn)) + (gy * cos(turn))) * step);
let _ = Emitter::cube_10(out, ((r * cos(a)) - (sin(a) * lx)), (y + ly), ((r * sin(a)) + (cos(a) * lx)), (0.03f32 * sz), ((-(a + (TAU / 4.0f32))) + (apart * (1.5f32 + ((k) as f32)))), (apart * (((k) as f32) - 1.5f32)), BLOCK, c, 1.0f32);
}
}
}
}
}
Kind::SATELLITE => {
let mut a: f32 = (1.2f32 * self.time.get());
let mut r: f32 = (0.62f32 * sz);
{
let mut k: i32 = (1i32);
let mut first__ = true;
'l138: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k <= (14i32))) { break 'l138; }
let mut b: f32 = (a - (0.115f32 * ((k) as f32)));
let _ = Emitter::cube_10(out, (r * cos(b)), (1.15f32 + (0.38f32 * sin(b))), (r * sin(b)), (0.011f32 * sz), (-b), 0.0f32, BLOCK, mix((16777215i32), color_5_ksfff(self.kind.get(), s, (((k) as f32) / 14.0f32), 0.0f32, self.time.get()), (0.35f32 + ((0.65f32 * ((k) as f32)) / 14.0f32))), (1.0f32 - (((k) as f32) / 15.0f32)));
}
}
let mut x: f32 = (r * cos(a));
let mut y: f32 = (1.15f32 + (0.38f32 * sin(a)));
let mut z: f32 = (r * sin(a));
let mut yaw: f32 = (-(a + (TAU / 4.0f32)));
let mut u: f32 = (1.5f32 * sz);
let _ = Emitter::cube_12(out, x, y, z, (0.03f32 * u), (0.03f32 * u), (0.03f32 * u), yaw, 0.0f32, BLOCK, (14278376i32), 1.0f32);
let _ = Emitter::cube_10(out, x, (y + (0.038f32 * u)), z, (0.009f32 * u), yaw, 0.0f32, BLOCK, (if (Emitter::frac((self.time.get() * 1.2f32)) < 0.5f32) { (16726843i32) } else { (8004130i32) }), 1.0f32);
let mut tilt: f32 = 0.6f32;
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l139: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l139; }
let mut d: f32 = ((((w) as f32) * 0.082f32) * u);
let _ = Emitter::cube_12(out, (x + ((d * sin(yaw)) * cos(tilt))), (y - (d * sin(tilt))), (z + ((d * cos(yaw)) * cos(tilt))), (0.028f32 * u), (0.004f32 * u), (0.046f32 * u), yaw, tilt, BLOCK, (if (s.color == (0i32)) { (3107801i32) } else { color_5_ksfff(self.kind.get(), s, 1.0f32, 0.0f32, self.time.get()) }), 1.0f32);
}
}
}
Kind::DOMINOES => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l140: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (24i32))) { break 'l140; }
let mut a: f32 = ((((i) as f32) * TAU) / 24.0f32);
let mut r: f32 = (0.56f32 * sz);
let mut v: f32 = Emitter::frac(((self.time.get() / 4.2f32) - (((i) as f32) / 24.0f32)));
let mut tilt: f32 = (1.2f32 * (if (v < 0.5f32) { Emitter::ease(math::min_f32(1.0f32, (v / 0.05f32))) } else { (1.0f32 - Emitter::ease(math::min_f32(1.0f32, ((v - 0.5f32) / 0.08f32)))) }));
let mut hy: f32 = (0.075f32 * sz);
let mut yaw: f32 = (-a);
let mut c: i32 = color_5_ksfff(self.kind.get(), s, (if (i < (12i32)) { (((i) as f32) / 11.0f32) } else { (((((23i32)).wrapping_sub(i)) as f32) / 11.0f32) }), (((i) as f32) / 24.0f32), self.time.get());
let mut x: f32 = ((r * cos(a)) + ((sin(yaw) * sin(tilt)) * hy));
let mut y: f32 = (0.01f32 + (cos(tilt) * hy));
let mut z: f32 = ((r * sin(a)) + ((cos(yaw) * sin(tilt)) * hy));
let _ = Emitter::cube_12(out, x, y, z, (0.036f32 * sz), hy, (0.011f32 * sz), yaw, tilt, BLOCK, c, 1.0f32);
let _ = Emitter::cube_12(out, x, y, z, (0.037f32 * sz), (0.006f32 * sz), (0.013f32 * sz), yaw, tilt, BLOCK, (16777215i32), 1.0f32);
}
}
}
Kind::ISLES => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l141: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l141; }
let mut at: Arr<f32> = Emitter::isle(i, self.time.get(), sz);
let mut h: f32 = at.clone().get((3i32));
let mut yaw: f32 = ((((i) as f32) * 1.3f32) + ((0.2f32 * self.time.get()) * (((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) })) as f32)));
let mut grass: i32 = (if (s.color == (0i32)) { (7127626i32) } else { color_5_ksfff(self.kind.get(), s, 0.2f32, (((i) as f32) / 5.0f32), self.time.get()) });
let mut leaves: i32 = (if (s.color == (0i32)) { (4169274i32) } else { color_5_ksfff(self.kind.get(), s, 0.9f32, (((i) as f32) / 5.0f32), self.time.get()) });
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) - (0.012f32 * sz)), at.clone().get((2i32)), h, (0.012f32 * sz), h, yaw, 0.0f32, BLOCK, grass, 1.0f32);
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) - (0.05f32 * sz)), at.clone().get((2i32)), (h * 0.92f32), (0.026f32 * sz), (h * 0.92f32), yaw, 0.0f32, BLOCK, (9067068i32), 1.0f32);
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) - (0.1f32 * sz)), at.clone().get((2i32)), (h * 0.58f32), (0.024f32 * sz), (h * 0.58f32), yaw, 0.0f32, BLOCK, (7555375i32), 1.0f32);
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) - (0.142f32 * sz)), at.clone().get((2i32)), (h * 0.28f32), (0.018f32 * sz), (h * 0.28f32), yaw, 0.0f32, BLOCK, (8224646i32), 1.0f32);
if ((i).wrapping_rem((2i32)) == (0i32)) {
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) + (0.03f32 * sz)), at.clone().get((2i32)), (0.011f32 * sz), (0.03f32 * sz), (0.011f32 * sz), yaw, 0.0f32, BLOCK, (7031339i32), 1.0f32);
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) + (0.085f32 * sz)), at.clone().get((2i32)), (0.04f32 * sz), (0.03f32 * sz), (0.04f32 * sz), yaw, 0.0f32, BLOCK, leaves, 1.0f32);
let _ = Emitter::cube_12(out, at.clone().get((0i32)), (at.clone().get((1i32)) + (0.128f32 * sz)), at.clone().get((2i32)), (0.022f32 * sz), (0.014f32 * sz), (0.022f32 * sz), yaw, 0.0f32, BLOCK, leaves, 1.0f32);
} else {
if (i == (1i32)) {
let _ = Emitter::cube_12(out, (at.clone().get((0i32)) + ((0.3f32 * h) * cos(yaw))), (at.clone().get((1i32)) + (0.018f32 * sz)), (at.clone().get((2i32)) + ((0.3f32 * h) * sin(yaw))), (0.022f32 * sz), (0.018f32 * sz), (0.022f32 * sz), yaw, 0.0f32, BLOCK, (9211542i32), 1.0f32);
} else {
let _ = Emitter::cube_10(out, (at.clone().get((0i32)) + ((0.4f32 * h) * cos(yaw))), (at.clone().get((1i32)) + (0.012f32 * sz)), (at.clone().get((2i32)) + ((0.4f32 * h) * sin(yaw))), (0.009f32 * sz), yaw, 0.0f32, BLOCK, (15914042i32), 1.0f32);
let _ = Emitter::cube_10(out, (at.clone().get((0i32)) - ((0.35f32 * h) * cos(yaw))), (at.clone().get((1i32)) + (0.012f32 * sz)), (at.clone().get((2i32)) + ((0.3f32 * h) * sin(yaw))), (0.009f32 * sz), yaw, 0.0f32, BLOCK, (15026253i32), 1.0f32);
}
}
}
}
}
_ => {
}
}
}
}

pub fn box_(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut yaw: f32, mut tilt: f32, mut front: i32, mut right: i32, mut left: i32, mut back: i32, mut top: i32, mut rgb: i32, mut alpha: f32) {
if ((((alpha <= 0.01f32) || (hx <= 0.0f32)) || (hy <= 0.0f32)) || (hz <= 0.0f32)) {
return;
}
let mut cy: f32 = cos(yaw);
let mut sy: f32 = sin(yaw);
let mut ct: f32 = cos(tilt);
let mut st: f32 = sin(tilt);
let mut ax: f32 = (cy * hx);
let mut az: f32 = ((-sy) * hx);
let mut bx: f32 = ((sy * st) * hy);
let mut by: f32 = (ct * hy);
let mut bz: f32 = ((cy * st) * hy);
let mut cx: f32 = ((sy * ct) * hz);
let mut cyy: f32 = ((-st) * hz);
let mut cz: f32 = ((cy * ct) * hz);
let _ = Emitter::face(out, x, y, z, cx, cyy, cz, ax, 0.0f32, az, bx, by, bz, cell(front), rgb, alpha);
let _ = Emitter::face(out, x, y, z, ax, 0.0f32, az, (-cx), (-cyy), (-cz), bx, by, bz, cell(right), rgb, alpha);
let _ = Emitter::face(out, x, y, z, (-cx), (-cyy), (-cz), (-ax), 0.0f32, (-az), bx, by, bz, cell(back), rgb, alpha);
let _ = Emitter::face(out, x, y, z, (-ax), 0.0f32, (-az), cx, cyy, cz, bx, by, bz, cell(left), rgb, alpha);
let _ = Emitter::face(out, x, y, z, bx, by, bz, ax, 0.0f32, az, (-cx), (-cyy), (-cz), cell(top), rgb, alpha);
let _ = Emitter::face(out, x, y, z, (-bx), (-by), (-bz), ax, 0.0f32, az, cx, cyy, cz, cell(top), rgb, alpha);
}

pub fn block(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut half: f32, mut yaw: f32, mut side: i32, mut top: i32, mut rgb: i32) {
let _ = Emitter::box_(out, x, y, z, half, half, half, yaw, 0.0f32, side, side, side, side, top, rgb, 1.0f32);
}

pub fn model(mut x: f32, mut y: f32, mut z: f32, mut yaw: f32, mut tilt: f32, mut unit: f32) -> Arr<f32> {
return Arr::of(vec![x, y, z, yaw, tilt, unit]);
}

pub fn at(mut m: Arr<f32>, mut lx: f32, mut ly: f32, mut lz: f32) -> Arr<f32> {
let mut cy: f32 = cos(m.clone().get((3i32)));
let mut sy: f32 = sin(m.clone().get((3i32)));
let mut ct: f32 = cos(m.clone().get((4i32)));
let mut st: f32 = sin(m.clone().get((4i32)));
let mut u: f32 = m.clone().get((5i32));
return Arr::of(vec![(m.clone().get((0i32)) + ((((cy * lx) + ((sy * st) * ly)) + ((sy * ct) * lz)) * u)), (m.clone().get((1i32)) + (((ct * ly) - (st * lz)) * u)), (m.clone().get((2i32)) + (((((-sy) * lx) + ((cy * st) * ly)) + ((cy * ct) * lz)) * u))]);
}

pub fn part(mut out: &dyn Out, mut m: Arr<f32>, mut lx: f32, mut ly: f32, mut lz: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut shape: i32, mut rgb: i32) {
let _ = Emitter::skin(out, m.clone(), lx, ly, lz, hx, hy, hz, shape, shape, shape, shape, shape, rgb);
}

pub fn skin(mut out: &dyn Out, mut m: Arr<f32>, mut lx: f32, mut ly: f32, mut lz: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut front: i32, mut right: i32, mut left: i32, mut back: i32, mut top: i32, mut rgb: i32) {
let mut c: Arr<f32> = Emitter::at(m.clone(), lx, ly, lz);
let mut u: f32 = m.clone().get((5i32));
let _ = Emitter::box_(out, c.clone().get((0i32)), c.clone().get((1i32)), c.clone().get((2i32)), (hx * u), (hy * u), (hz * u), m.clone().get((3i32)), m.clone().get((4i32)), front, right, left, back, top, rgb, 1.0f32);
}

pub fn mask(mut out: &dyn Out, mut m: Arr<f32>, mut lx: f32, mut ly: f32, mut lz: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut tex: Arr<i32>, mut hide: i32, mut trim: i32) {
let mut c: Arr<f32> = Emitter::at(m.clone(), lx, ly, lz);
let mut o: Arr<f32> = Emitter::model(0.0f32, 0.0f32, 0.0f32, m.clone().get((3i32)), m.clone().get((4i32)), m.clone().get((5i32)));
let mut a: Arr<f32> = Emitter::at(o.clone(), hx, 0.0f32, 0.0f32);
let mut b: Arr<f32> = Emitter::at(o.clone(), 0.0f32, hy, 0.0f32);
let mut f: Arr<f32> = Emitter::at(o.clone(), 0.0f32, 0.0f32, hz);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l142: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l142; }
let mut rgb: i32 = (if (k == (0i32)) { hide } else { (if (k == (1i32)) { trim } else { (16777215i32) }) });
if (tex.clone().get(k) >= (0i32)) {
let _ = Emitter::face(out, c.clone().get((0i32)), c.clone().get((1i32)), c.clone().get((2i32)), f.clone().get((0i32)), f.clone().get((1i32)), f.clone().get((2i32)), a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), ((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add(tex.clone().get(k)), rgb, 1.0f32);
}
if (tex.clone().get(((3i32)).wrapping_add(k)) >= (0i32)) {
let _ = Emitter::face(out, c.clone().get((0i32)), c.clone().get((1i32)), c.clone().get((2i32)), a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), (-f.clone().get((0i32))), (-f.clone().get((1i32))), (-f.clone().get((2i32))), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), ((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add(tex.clone().get(((3i32)).wrapping_add(k))), rgb, 1.0f32);
}
if (tex.clone().get(((6i32)).wrapping_add(k)) >= (0i32)) {
let _ = Emitter::face(out, c.clone().get((0i32)), c.clone().get((1i32)), c.clone().get((2i32)), (-a.clone().get((0i32))), (-a.clone().get((1i32))), (-a.clone().get((2i32))), f.clone().get((0i32)), f.clone().get((1i32)), f.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), ((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add(tex.clone().get(((6i32)).wrapping_add(k))), rgb, 1.0f32);
}
if (tex.clone().get(((9i32)).wrapping_add(k)) >= (0i32)) {
let _ = Emitter::face(out, c.clone().get((0i32)), c.clone().get((1i32)), c.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), a.clone().get((0i32)), a.clone().get((1i32)), a.clone().get((2i32)), (-f.clone().get((0i32))), (-f.clone().get((1i32))), (-f.clone().get((2i32))), ((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add(tex.clone().get(((9i32)).wrapping_add(k))), rgb, 1.0f32);
}
}
}
}

pub fn limb(mut out: &dyn Out, mut m: Arr<f32>, mut lx: f32, mut ly: f32, mut lz: f32, mut hx: f32, mut hy: f32, mut hz: f32, mut swing: f32, mut shape: i32, mut rgb: i32) {
let mut c: Arr<f32> = Emitter::at(m.clone(), lx, ly, lz);
let mut n: Arr<f32> = Emitter::model(c.clone().get((0i32)), c.clone().get((1i32)), c.clone().get((2i32)), m.clone().get((3i32)), (m.clone().get((4i32)) + swing), m.clone().get((5i32)));
let _ = Emitter::part(out, n.clone(), 0.0f32, (-hy), 0.0f32, hx, hy, hz, shape, rgb);
}

pub fn wing(mut out: &dyn Out, mut m: Arr<f32>, mut lx: f32, mut ly: f32, mut lz: f32, mut side: f32, mut lift: f32, mut span: f32, mut chord: f32, mut shape: i32, mut rgb: i32, mut alpha: f32) {
let mut f: Arr<f32> = Emitter::at(m.clone(), (side * lx), ly, (lz + (chord / 2.0f32)));
let mut b: Arr<f32> = Emitter::at(m.clone(), (side * lx), ly, (lz - (chord / 2.0f32)));
let mut ox: f32 = ((side * cos(lift)) * span);
let mut oy: f32 = (sin(lift) * span);
let mut g: Arr<f32> = Emitter::at(m.clone(), ((side * lx) + ox), (ly + oy), (lz + (chord / 2.0f32)));
let mut h: Arr<f32> = Emitter::at(m.clone(), ((side * lx) + ox), (ly + oy), (lz - (chord / 2.0f32)));
let _ = Emitter::dyed(out, Arr::of(vec![f.clone().get((0i32)), f.clone().get((1i32)), f.clone().get((2i32)), b.clone().get((0i32)), b.clone().get((1i32)), b.clone().get((2i32)), h.clone().get((0i32)), h.clone().get((1i32)), h.clone().get((2i32)), g.clone().get((0i32)), g.clone().get((1i32)), g.clone().get((2i32))]), cell(shape), rgb, 1.0f32, alpha);
}

pub fn frame(mut m: Arr<f32>, mut way: i32) -> Arr<f32> {
let mut r: Arr<f32> = Emitter::at(m.clone(), 1.0f32, 0.0f32, 0.0f32);
let mut u: Arr<f32> = Emitter::at(m.clone(), 0.0f32, 1.0f32, 0.0f32);
let mut f: Arr<f32> = Emitter::at(m.clone(), 0.0f32, 0.0f32, 1.0f32);
let mut b: Arr<f32> = Arr::<f32>::new((12i32));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l143: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l143; }
let mut right: f32 = (r.clone().get(i) - m.clone().get(i));
let mut up: f32 = (u.clone().get(i) - m.clone().get(i));
let mut front: f32 = (f.clone().get(i) - m.clone().get(i));
{ let a__ = b.clone(); let i__ = i; let v__ = m.clone().get(i); a__.set(i__, v__.clone()); };
{ let a__ = b.clone(); let i__ = ((3i32)).wrapping_add(i); let v__ = (if (way == (2i32)) { front } else { right }); a__.set(i__, v__.clone()); };
{ let a__ = b.clone(); let i__ = ((6i32)).wrapping_add(i); let v__ = (if (way == (0i32)) { up } else { (-up) }); a__.set(i__, v__.clone()); };
{ let a__ = b.clone(); let i__ = ((9i32)).wrapping_add(i); let v__ = (if (way == (0i32)) { front } else { (if (way == (1i32)) { (-front) } else { right }) }); a__.set(i__, v__.clone()); };
}
}
return b.clone();
}

pub fn bend(mut b: Arr<f32>, mut px: f32, mut py: f32, mut pz: f32, mut pitch: f32, mut yaw: f32, mut roll: f32) -> Arr<f32> {
let mut sa: f32 = sin(pitch);
let mut ca: f32 = cos(pitch);
let mut sb: f32 = sin(yaw);
let mut cb: f32 = cos(yaw);
let mut sc: f32 = sin(roll);
let mut cc: f32 = cos(roll);
let mut o: Arr<f32> = Arr::<f32>::new((12i32));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l144: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l144; }
let mut x: f32 = b.clone().get(((3i32)).wrapping_add(i));
let mut y: f32 = b.clone().get(((6i32)).wrapping_add(i));
let mut z: f32 = b.clone().get(((9i32)).wrapping_add(i));
{ let a__ = o.clone(); let i__ = i; let v__ = (((b.clone().get(i) + (x * px)) + (y * py)) + (z * pz)); a__.set(i__, v__.clone()); };
{ let a__ = o.clone(); let i__ = ((3i32)).wrapping_add(i); let v__ = ((((x * cc) * cb) + ((y * sc) * cb)) - (z * sb)); a__.set(i__, v__.clone()); };
{ let a__ = o.clone(); let i__ = ((6i32)).wrapping_add(i); let v__ = (((x * (((cc * sb) * sa) - (sc * ca))) + (y * (((sc * sb) * sa) + (cc * ca)))) + ((z * cb) * sa)); a__.set(i__, v__.clone()); };
{ let a__ = o.clone(); let i__ = ((9i32)).wrapping_add(i); let v__ = (((x * (((cc * sb) * ca) + (sc * sa))) + (y * (((sc * sb) * ca) - (cc * sa)))) + ((z * cb) * ca)); a__.set(i__, v__.clone()); };
}
}
return o.clone();
}

pub fn side(mut out: &dyn Out, mut b: Arr<f32>, mut x0: f32, mut y0: f32, mut z0: f32, mut x1: f32, mut y1: f32, mut z1: f32, mut x2: f32, mut y2: f32, mut z2: f32, mut x3: f32, mut y3: f32, mut z3: f32, mut cell: i32, mut rgb: i32, mut alpha: f32, mut shade: bool) {
let mut l: Arr<f32> = Arr::of(vec![x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3]);
let mut q: Arr<f32> = Arr::<f32>::new((12i32));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l145: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (12i32))) { break 'l145; }
let mut c: i32 = ((i).wrapping_div((3i32))).wrapping_mul((3i32));
let mut k: i32 = (i).wrapping_rem((3i32));
{ let a__ = q.clone(); let i__ = i; let v__ = (((b.clone().get(k) + (b.clone().get(((3i32)).wrapping_add(k)) * l.clone().get(c))) + (b.clone().get(((6i32)).wrapping_add(k)) * l.clone().get((c).wrapping_add((1i32))))) + (b.clone().get(((9i32)).wrapping_add(k)) * l.clone().get((c).wrapping_add((2i32))))); a__.set(i__, v__.clone()); };
}
}
let mut light: f32 = 1.0f32;
if shade {
let mut ax: f32 = (q.clone().get((6i32)) - q.clone().get((3i32)));
let mut ay: f32 = (q.clone().get((7i32)) - q.clone().get((4i32)));
let mut az: f32 = (q.clone().get((8i32)) - q.clone().get((5i32)));
let mut bx: f32 = (q.clone().get((0i32)) - q.clone().get((3i32)));
let mut by: f32 = (q.clone().get((1i32)) - q.clone().get((4i32)));
let mut bz: f32 = (q.clone().get((2i32)) - q.clone().get((5i32)));
let mut nx: f32 = ((ay * bz) - (az * by));
let mut ny: f32 = ((az * bx) - (ax * bz));
let mut nz: f32 = ((ax * by) - (ay * bx));
let mut len: f32 = ((math::sqrt_f64((((((nx * nx) + (ny * ny)) + (nz * nz))) as f64))) as f32);
if (len < 1.0E-12f32) {
return;
}
{ light = math::max_f32(0.45f32, math::min_f32(1.0f32, ((0.72f32 + ((0.28f32 * ny) / len)) + ((0.12f32 * nx) / len)))); };
}
let _ = Emitter::dyed(out, q.clone(), cell, rgb, light, alpha);
}

pub fn bone(mut out: &dyn Out, mut b: Arr<f32>, mut x0: f32, mut y0: f32, mut z0: f32, mut x1: f32, mut y1: f32, mut z1: f32, mut tex: Arr<i32>, mut rgb: i32, mut shade: bool) {
if (tex.clone().get((0i32)) >= (0i32)) {
let _ = Emitter::side(out, b.clone(), x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, (cell(tex.clone().get((0i32))) | ONE_SIDED), rgb, 1.0f32, shade);
}
if (tex.clone().get((1i32)) >= (0i32)) {
let _ = Emitter::side(out, b.clone(), x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, (cell(tex.clone().get((1i32))) | ONE_SIDED), rgb, 1.0f32, shade);
}
if (tex.clone().get((2i32)) >= (0i32)) {
let _ = Emitter::side(out, b.clone(), x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, (cell(tex.clone().get((2i32))) | ONE_SIDED), rgb, 1.0f32, shade);
}
if (tex.clone().get((3i32)) >= (0i32)) {
let _ = Emitter::side(out, b.clone(), x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, (cell(tex.clone().get((3i32))) | ONE_SIDED), rgb, 1.0f32, shade);
}
if (tex.clone().get((4i32)) >= (0i32)) {
let _ = Emitter::side(out, b.clone(), x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, (cell(tex.clone().get((4i32))) | ONE_SIDED), rgb, 1.0f32, shade);
}
if (tex.clone().get((5i32)) >= (0i32)) {
let _ = Emitter::side(out, b.clone(), x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, (cell(tex.clone().get((5i32))) | ONE_SIDED), rgb, 1.0f32, shade);
}
}

pub fn item(mut out: &dyn Out, mut b: Arr<f32>, mut n: i32, mut rgb: i32) {
let mut front: i32 = cell((M_ITEM).wrapping_add(n));
let _ = Emitter::side(out, b.clone(), (-8.0f32), 8.0f32, 0.5f32, (-8.0f32), (-8.0f32), 0.5f32, 8.0f32, (-8.0f32), 0.5f32, 8.0f32, 8.0f32, 0.5f32, (front | ONE_SIDED), rgb, 1.0f32, true);
let _ = Emitter::side(out, b.clone(), 8.0f32, 8.0f32, (-0.5f32), 8.0f32, (-8.0f32), (-0.5f32), (-8.0f32), (-8.0f32), (-0.5f32), (-8.0f32), 8.0f32, (-0.5f32), (cell(((M_ITEM).wrapping_add(ITEMS)).wrapping_add(n)) | ONE_SIDED), rgb, 1.0f32, true);
let mut edges: Arr<i32> = ITEM_EDGES.with(Arr::clone).get(n);
let mut white: i32 = (cell(M_WHITE) | ONE_SIDED);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l146: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add((2i32)); i = v__; };
}
first__ = false;
if !((i < (edges.clone().len() as i32))) { break 'l146; }
let mut way: i32 = (edges.clone().get(i)).wrapping_shr(((15i32)) as u32);
let mut line: f32 = ((((edges.clone().get(i)).wrapping_shr(((10i32)) as u32) & (31i32))) as f32);
let mut from: f32 = ((((edges.clone().get(i)).wrapping_shr(((5i32)) as u32) & (31i32))) as f32);
let mut to: f32 = (from + (((edges.clone().get(i) & (31i32))) as f32));
let mut own: i32 = (if (rgb == (16777215i32)) { edges.clone().get((i).wrapping_add((1i32))) } else { ITEM_DYED.with(Arr::clone).get(n).get((i).wrapping_div((2i32))) });
let mut c: i32 = (if ((rgb == (16777215i32)) || ((own).wrapping_shr(((24i32)) as u32) != (0i32))) { Emitter::times(own, rgb) } else { own });
if (way == (0i32)) {
let _ = Emitter::side(out, b.clone(), (from - 8.0f32), (8.0f32 - line), (-0.5f32), (from - 8.0f32), (8.0f32 - line), 0.5f32, (to - 8.0f32), (8.0f32 - line), 0.5f32, (to - 8.0f32), (8.0f32 - line), (-0.5f32), white, c, 1.0f32, true);
} else {
if (way == (1i32)) {
let _ = Emitter::side(out, b.clone(), (from - 8.0f32), (7.0f32 - line), 0.5f32, (from - 8.0f32), (7.0f32 - line), (-0.5f32), (to - 8.0f32), (7.0f32 - line), (-0.5f32), (to - 8.0f32), (7.0f32 - line), 0.5f32, white, c, 1.0f32, true);
} else {
if (way == (2i32)) {
let _ = Emitter::side(out, b.clone(), (line - 8.0f32), (8.0f32 - from), (-0.5f32), (line - 8.0f32), (8.0f32 - to), (-0.5f32), (line - 8.0f32), (8.0f32 - to), 0.5f32, (line - 8.0f32), (8.0f32 - from), 0.5f32, white, c, 1.0f32, true);
} else {
let _ = Emitter::side(out, b.clone(), (line - 7.0f32), (8.0f32 - from), 0.5f32, (line - 7.0f32), (8.0f32 - to), 0.5f32, (line - 7.0f32), (8.0f32 - to), (-0.5f32), (line - 7.0f32), (8.0f32 - from), (-0.5f32), white, c, 1.0f32, true);
}
}
}
}
}
}

pub fn times(mut a: i32, mut b: i32) -> i32 {
return (((((((a).wrapping_shr(((16i32)) as u32) & (255i32))).wrapping_mul(((b).wrapping_shr(((16i32)) as u32) & (255i32)))).wrapping_div((255i32))).wrapping_shl(((16i32)) as u32) | (((((a).wrapping_shr(((8i32)) as u32) & (255i32))).wrapping_mul(((b).wrapping_shr(((8i32)) as u32) & (255i32)))).wrapping_div((255i32))).wrapping_shl(((8i32)) as u32)) | (((a & (255i32))).wrapping_mul((b & (255i32)))).wrapping_div((255i32)));
}

pub fn note_color(mut f: f32) -> i32 {
let mut r: i32 = (((255.0f32 * math::max_f32(0.0f32, ((sin((f * TAU)) * 0.65f32) + 0.35f32)))) as i32);
let mut g: i32 = (((255.0f32 * math::max_f32(0.0f32, ((sin(((f + (1.0f32 / 3.0f32)) * TAU)) * 0.65f32) + 0.35f32)))) as i32);
let mut b: i32 = (((255.0f32 * math::max_f32(0.0f32, ((sin(((f + (2.0f32 / 3.0f32)) * TAU)) * 0.65f32) + 0.35f32)))) as i32);
return (((r).wrapping_shl(((16i32)) as u32) | (g).wrapping_shl(((8i32)) as u32)) | b);
}

pub fn orb_color(&self, mut s: Settings, mut seed: f32) -> i32 {
if (s.color != (0i32)) {
return color_5_ksfff(self.kind.get(), s, seed, seed, self.time.get());
}
let mut g: f32 = ((self.time.get() * 10.0f32) + (seed * 20.0f32));
return (((((((sin(g) + 1.0f32) * 127.5f32)) as i32)).wrapping_shl(((16i32)) as u32) | (65280i32)) | ((((sin((g + 4.1887903f32)) + 1.0f32) * 25.5f32)) as i32));
}

pub fn plant(mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut half: f32, mut yaw: f32, mut shape: i32, mut rgb: i32) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l147: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (2i32))) { break 'l147; }
let mut cx: f32 = ((cos((yaw + ((((k) as f32) * TAU) / 4.0f32))) * half) * 1.27f32);
let mut cz: f32 = ((sin((yaw + ((((k) as f32) * TAU) / 4.0f32))) * half) * 1.27f32);
let _ = Emitter::dyed(out, Arr::of(vec![(x - cx), (y + (half * 2.0f32)), (z - cz), (x - cx), y, (z - cz), (x + cx), y, (z + cz), (x + cx), (y + (half * 2.0f32)), (z + cz)]), cell(shape), rgb, 1.0f32, 1.0f32);
}
}
}

pub fn band(mut out: &dyn Out, mut a: f32, mut b: f32, mut inner: f32, mut outer: f32, mut ya: f32, mut yb: f32, mut shape: i32, mut rgb: i32, mut alpha: f32) {
let _ = Emitter::dyed(out, Arr::of(vec![(inner * cos(b)), yb, (inner * sin(b)), (inner * cos(a)), ya, (inner * sin(a)), (outer * cos(a)), ya, (outer * sin(a)), (outer * cos(b)), yb, (outer * sin(b))]), cell(shape), rgb, 1.0f32, alpha);
}

pub fn paint(&self, mut s: Settings, mut own: i32, mut f: f32, mut hue_seed: f32) -> i32 {
return (if (s.color == (0i32)) { own } else { color_5_ksfff(self.kind.get(), s, f, hue_seed, self.time.get()) });
}

pub fn bit(&self, mut x: f64, mut y: f64, mut z: f64, mut life: f32, mut size: f32, mut rgb: i32, mut falls: bool) -> Rc<P> {
let mut p: Rc<P> = self.spawn(x, y, z, life, size, (if falls { ROLE_VBIT } else { BLOCK }));
{ let v__ = rgb; p.clone().tint.set(v__.clone()); };
return p.clone();
}

pub fn hop(mut f: f32) -> f32 {
return ((4.0f32 * f) * (1.0f32 - f));
}

pub fn struck(&self, mut before: f32, mut period: f32, mut shift: f32) -> bool {
return ((before > 0.0f32) && (math::floor_f64(((((self.time.get() / period) + shift)) as f64)) > math::floor_f64(((((before / period) + shift)) as f64))));
}

pub fn bee(mut i: i32, mut at: f32, mut sz: f32) -> Arr<f32> {
let mut a: f32 = ((((((i) as f32) * TAU) / 5.0f32) + (at * 0.75f32)) + (0.25f32 * sin(((at * 1.1f32) + (((i) as f32) * 2.0f32)))));
let mut v: f32 = Emitter::frac(((at / 5.0f32) + (((i) as f32) * 0.4f32)));
let mut dip: f32 = (if (v < 0.4f32) { sin((((v / 0.4f32) * TAU) / 2.0f32)) } else { 0.0f32 });
{ dip = Emitter::ease(dip); };
let mut r: f32 = (((0.62f32 + (0.1f32 * dip)) + (0.05f32 * sin(((at * 1.7f32) + (((i) as f32) * 1.3f32))))) * sz);
let mut high: f32 = ((0.85f32 + (0.2f32 * ((i) as f32))) + (0.07f32 * sin(((at * 2.3f32) + (((i) as f32) * 2.4f32)))));
return Arr::of(vec![(r * cos(a)), (high + (((0.36f32 * sz) - high) * dip)), (r * sin(a)), a, dip]);
}

pub fn rail_y(mut a: f32, mut sz: f32) -> f32 {
return (((0.5f32 + (0.27f32 * sin(a))) + (0.12f32 * sin(((2.0f32 * a) + 1.0f32)))) * sz);
}

pub fn train_at(mut at: f32) -> f32 {
let mut o: f32 = (at * 1.25f32);
return (o + (0.5f32 * cos(o)));
}

pub fn wyrm_y(mut a: f32) -> f32 {
return (1.02f32 + (0.5f32 * sin((a * 0.62f32))));
}

pub fn emit_models(&self, mut t: f32, mut s: Settings, mut before: f32, mut px: f64, mut py: f64, mut pz: f64) {
let mut sz: f32 = s.size;
's148: {
match self.kind.get() {
Kind::BEES => {
{
let mut k: i32 = self.count_2(t, (3.0f32 * s.density));
let mut first__ = true;
'l149: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l149; }
let mut at: Arr<f32> = Emitter::bee(self.random.get().next_int((5i32)), self.time.get(), sz);
let mut p: Rc<P> = self.spawn((px + ((at.clone().get((0i32))) as f64)), ((py + ((at.clone().get((1i32))) as f64)) - 0.06f64), (pz + ((at.clone().get((2i32))) as f64)), self.rnd(0.8f32, 1.2f32), (0.028f32 * sz), M_NECTAR);
{ let v__ = self.paint(s, (15452088i32), 0.2f32, 0.2f32); p.clone().tint.set(v__.clone()); };
}
}
}
Kind::COASTER => {
let mut a: f32 = Emitter::train_at(self.time.get());
if (sin(a) < 0.2f32) {
{
let mut k: i32 = self.count_2(t, (26.0f32 * s.density));
let mut first__ = true;
'l150: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l150; }
let mut b: f32 = (a - self.rnd(0.0f32, 0.55f32));
let mut p: Rc<P> = self.bit((px + ((((0.7f32 * sz) * cos(b))) as f64)), ((py + ((Emitter::rail_y(b, sz)) as f64)) + 0.02f64), (pz + ((((0.7f32 * sz) * sin(b))) as f64)), self.rnd(0.2f32, 0.4f32), (self.rnd(0.006f32, 0.011f32) * sz), self.paint(s, (if self.random.get().next_boolean() { (16767053i32) } else { (16747039i32) }), 0.1f32, 0.1f32), true);
{ let v__ = (self.rnd((-0.4f32), 0.4f32) + (sin(b) * 0.5f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd(0.4f32, 1.1f32); p.clone().vy.set(v__.clone()); };
{ let v__ = (self.rnd((-0.4f32), 0.4f32) - (cos(b) * 0.5f32)); p.clone().vz.set(v__.clone()); };
}
}
}
}
Kind::LIBRARY => {
{
let mut k: i32 = self.count_2(t, (6.0f32 * s.density));
let mut first__ = true;
'l151: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l151; }
let mut a: f32 = ((((self.random.get().next_int((10i32))) as f32) * TAU) / 10.0f32);
let mut p: Rc<P> = self.spawn((px + ((((0.72f32 * sz) * cos(a))) as f64)), (py + (((0.3f32 * sz)) as f64)), (pz + ((((0.72f32 * sz) * sin(a))) as f64)), 1.7f32, (0.045f32 * sz), (M_SGA).wrapping_add(self.random.get().next_int((6i32))));
{ let v__ = (((py + 2.12f64)) as f32); p.clone().spin.set(v__.clone()); };
}
}
}
Kind::REEF => {
{
let mut k: i32 = self.count_2(t, (7.0f32 * s.density));
let mut first__ = true;
'l152: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l152; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.5f32, 0.8f32) * sz);
let mut p: Rc<P> = self.spawn((px + (((r * cos(a))) as f64)), (py + 0.1f64), (pz + (((r * sin(a))) as f64)), self.rnd(1.6f32, 2.6f32), (self.rnd(0.025f32, 0.045f32) * sz), M_BUBBLE);
{ let v__ = self.paint(s, (16777215i32), 0.0f32, 0.0f32); p.clone().tint.set(v__.clone()); };
{ let v__ = self.rnd(0.5f32, 0.8f32); p.clone().vy.set(v__.clone()); };
}
}
}
Kind::BLAZE => {
{
let mut k: i32 = self.count_2(t, (6.0f32 * s.density));
let mut first__ = true;
'l153: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l153; }
let mut f: Arr<f32> = self.floating(self.random.get().next_int((3i32)), (3i32), 0.4f32, sz);
let mut p: Rc<P> = self.spawn(((px + ((f.clone().get((1i32))) as f64)) + (((self.rnd((-0.13f32), 0.13f32) * sz)) as f64)), ((py + ((f.clone().get((2i32))) as f64)) + (((self.rnd((-0.2f32), 0.2f32) * sz)) as f64)), ((pz + ((f.clone().get((3i32))) as f64)) + (((self.rnd((-0.13f32), 0.13f32) * sz)) as f64)), self.rnd(0.7f32, 1.1f32), (self.rnd(0.04f32, 0.06f32) * sz), M_SMOKE);
{ let v__ = mix((0i32), (16777215i32), self.rnd(0.05f32, 0.3f32)); p.clone().tint.set(v__.clone()); };
{ let v__ = self.rnd(0.15f32, 0.35f32); p.clone().vy.set(v__.clone()); };
}
}
}
Kind::SNOWFLAKES => {
{
let mut k: i32 = self.count_2(t, (13.0f32 * s.density));
let mut first__ = true;
'l154: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l154; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut r: f32 = (self.rnd(0.45f32, 0.95f32) * sz);
let mut p: Rc<P> = self.bit((px + (((r * cos(a))) as f64)), (py + ((self.rnd(1.7f32, 2.1f32)) as f64)), (pz + (((r * sin(a))) as f64)), self.rnd(2.2f32, 2.9f32), (self.rnd(0.009f32, 0.017f32) * sz), self.paint(s, (16777215i32), 0.0f32, 0.0f32), false);
{ let v__ = (-self.rnd(0.6f32, 0.8f32)); p.clone().vy.set(v__.clone()); };
}
}
}
Kind::GEMS => {
{
let mut k: i32 = self.count_2(t, (7.0f32 * s.density));
let mut first__ = true;
'l155: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l155; }
let mut i: i32 = self.random.get().next_int((6i32));
let mut f: Arr<f32> = self.floating(i, (6i32), 0.4f32, sz);
let mut p: Rc<P> = self.bit(((px + ((f.clone().get((1i32))) as f64)) + (((self.rnd((-0.1f32), 0.1f32) * sz)) as f64)), ((py + ((f.clone().get((2i32))) as f64)) + (((self.rnd((-0.1f32), 0.1f32) * sz)) as f64)), ((pz + ((f.clone().get((3i32))) as f64)) + (((self.rnd((-0.1f32), 0.1f32) * sz)) as f64)), self.rnd(0.6f32, 1.0f32), (self.rnd(0.008f32, 0.014f32) * sz), mix(self.paint(s, GEM_COLORS.with(Arr::clone).get((i).wrapping_rem((3i32))), ((((i).wrapping_rem((3i32))) as f32) / 2.0f32), (((i) as f32) / 6.0f32)), (16777215i32), 0.4f32), false);
{ let v__ = (-self.rnd(0.1f32, 0.3f32)); p.clone().vy.set(v__.clone()); };
}
}
}
Kind::WYRM => {
if (Emitter::frac((self.time.get() / 5.0f32)) < 0.24f32) {
let mut a: f32 = ((self.time.get() * 1.5f32) + 0.24f32);
{
let mut k: i32 = self.count_2(t, (60.0f32 * s.density));
let mut first__ = true;
'l156: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l156; }
let mut p: Rc<P> = self.bit((px + ((((0.64f32 * sz) * cos(a))) as f64)), (py + ((Emitter::wyrm_y(a)) as f64)), (pz + ((((0.64f32 * sz) * sin(a))) as f64)), self.rnd(0.35f32, 0.65f32), (self.rnd(0.012f32, 0.028f32) * sz), self.paint(s, (if ((k).wrapping_rem((3i32)) == (0i32)) { (16777215i32) } else { (if self.random.get().next_boolean() { (15231999i32) } else { (10632191i32) }) }), 0.1f32, 0.1f32), false);
{ let v__ = (((-sin(a)) * self.rnd(1.3f32, 1.9f32)) + self.rnd((-0.25f32), 0.25f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd((-0.25f32), 0.25f32); p.clone().vy.set(v__.clone()); };
{ let v__ = ((cos(a) * self.rnd(1.3f32, 1.9f32)) + self.rnd((-0.25f32), 0.25f32)); p.clone().vz.set(v__.clone()); };
}
}
}
}
Kind::MONARCHS => {
{
let mut k: i32 = self.count_2(t, (5.0f32 * s.density));
let mut first__ = true;
'l157: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l157; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.bit((px + ((((0.6f32 * sz) * cos(a))) as f64)), (py + ((self.rnd(0.5f32, 1.8f32)) as f64)), (pz + ((((0.6f32 * sz) * sin(a))) as f64)), self.rnd(0.8f32, 1.3f32), (self.rnd(0.006f32, 0.01f32) * sz), self.paint(s, (16765562i32), 0.2f32, 0.2f32), false);
{ let v__ = (-self.rnd(0.1f32, 0.25f32)); p.clone().vy.set(v__.clone()); };
}
}
}
Kind::IMPERIAL => {
let mut at: Arr<f32> = Emitter::coil((-3.0f32), self.time.get(), sz);
{
let mut k: i32 = self.count_2(t, (11.0f32 * s.density));
let mut first__ = true;
'l158: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l158; }
let mut p: Rc<P> = self.bit((px + (((at.clone().get((1i32)) * cos(at.clone().get((0i32))))) as f64)), ((py + ((at.clone().get((2i32))) as f64)) + (((0.05f32 * sz)) as f64)), (pz + (((at.clone().get((1i32)) * sin(at.clone().get((0i32))))) as f64)), self.rnd(0.5f32, 0.9f32), (self.rnd(0.008f32, 0.015f32) * sz), self.paint(s, (if self.random.get().next_boolean() { (16767053i32) } else { (12580095i32) }), 0.0f32, 0.0f32), false);
{ let v__ = self.rnd((-0.15f32), 0.15f32); p.clone().vx.set(v__.clone()); };
{ let v__ = self.rnd((-0.2f32), 0.2f32); p.clone().vy.set(v__.clone()); };
{ let v__ = self.rnd((-0.15f32), 0.15f32); p.clone().vz.set(v__.clone()); };
}
}
}
Kind::JUKEBOX => {
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l159: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (4i32))) { break 'l159; }
if self.struck(before, 1.92f32, (((i) as f32) / 4.0f32)) {
let mut a: f32 = ((self.time.get() * 0.45f32) + ((((i) as f32) * TAU) / 4.0f32));
let mut p: Rc<P> = self.spawn((px + ((((0.78f32 * sz) * cos(a))) as f64)), ((py + ((self.record_y(i)) as f64)) + (((0.2f32 * sz)) as f64)), (pz + ((((0.78f32 * sz) * sin(a))) as f64)), 1.5f32, (0.085f32 * sz), M_NOTE);
{ let v__ = 0.5f32; p.clone().vy.set(v__.clone()); };
{ let v__ = self.paint(s, Emitter::note_color(self.random.get().next_float()), self.random.get().next_float(), self.random.get().next_float()); p.clone().tint.set(v__.clone()); };
}
}
}
}
Kind::LEVELUP => {
{
let mut k: i32 = self.count_2(t, (9.0f32 * s.density));
let mut first__ = true;
'l160: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k > (0i32))) { break 'l160; }
let mut a: f32 = self.rnd(0.0f32, TAU);
let mut p: Rc<P> = self.spawn((px + ((((0.95f32 * sz) * cos(a))) as f64)), (py + ((self.rnd(0.3f32, 1.7f32)) as f64)), (pz + ((((0.95f32 * sz) * sin(a))) as f64)), self.rnd(0.9f32, 1.2f32), (self.rnd(0.035f32, 0.06f32) * sz), (M_ORB).wrapping_add(self.random.get().next_int((3i32))));
{ let v__ = (((py + 0.95f64)) as f32); p.clone().spin.set(v__.clone()); };
}
}
}
_ => {
}
}
}
}

pub fn move_models(&self, mut p: Rc<P>, mut t: f32, mut px: f64, mut pz: f64) {
if ((self.kind.get() == Kind::LIBRARY) || (self.kind.get() == Kind::LEVELUP)) {
let mut in_: f32 = (if (self.kind.get() == Kind::LIBRARY) { 0.0f32 } else { 0.3f32 });
let mut dx: f32 = (((px - p.clone().x.get())) as f32);
let mut dy: f32 = (p.clone().spin.get() - ((p.clone().y.get()) as f32));
let mut dz: f32 = (((pz - p.clone().z.get())) as f32);
let mut d: f32 = math::max_f32(0.05f32, ((math::sqrt_f64(((((dx * dx) + (dz * dz))) as f64))) as f32));
let mut pull: f32 = (if (self.kind.get() == Kind::LIBRARY) { (if (p.clone().age.get() < 0.9f32) { 0.0f32 } else { 1.4f32 }) } else { ((d - in_) * 2.2f32) });
{ let v__ = (((dx / d) * pull) - ((dz / d) * 0.6f32)); p.clone().vx.set(v__.clone()); };
{ let v__ = (dy * (if (self.kind.get() == Kind::LIBRARY) { 1.9f32 } else { 2.4f32 })); p.clone().vy.set(v__.clone()); };
{ let v__ = (((dz / d) * pull) + ((dx / d) * 0.6f32)); p.clone().vz.set(v__.clone()); };
} else {
if (self.kind.get() == Kind::BEES) {
{ let v__ = math::max_f32((-1.2f32), (p.clone().vy.get() - (1.6f32 * t))); p.clone().vy.set(v__.clone()); };
} else {
if ((self.kind.get() == Kind::SNOWFLAKES) || (self.kind.get() == Kind::REEF)) {
{ let v__ = (0.12f32 * sin(((p.clone().age.get() * 3.0f32) + (p.clone().seed.get() * 20.0f32)))); p.clone().vx.set(v__.clone()); };
{ let v__ = (0.12f32 * cos(((p.clone().age.get() * 2.6f32) + (p.clone().seed.get() * 13.0f32)))); p.clone().vz.set(v__.clone()); };
} else {
if (self.kind.get() == Kind::WYRM) {
let mut drag: f32 = math::max_f32(0.0f32, (1.0f32 - (1.8f32 * t)));
{ let t__ = &p.clone().vx; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
{ let t__ = &p.clone().vy; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
{ let t__ = &p.clone().vz; let o__ = t__.get(); let v__ = (o__ * drag); t__.set(v__); };
}
}
}
}
}

pub fn draw_model_particle(&self, mut p: Rc<P>, mut s: Settings, mut x: f32, mut y: f32, mut z: f32, mut f: f32, mut out: &dyn Out) {
if ((p.clone().shape.get() == ROLE_VBIT) || (p.clone().shape.get() == BLOCK)) {
let mut shrink: f32 = math::min_f32(1.0f32, ((1.0f32 - f) * 3.0f32));
let _ = Emitter::cube_10(out, x, y, z, (p.clone().size.get() * shrink), ((p.clone().seed.get() * 6.0f32) + (if (p.clone().shape.get() == BLOCK) { 0.0f32 } else { (p.clone().age.get() * 6.0f32) })), 0.0f32, BLOCK, p.clone().tint.get(), 1.0f32);
} else {
if (p.clone().shape.get() == M_SMOKE) {
let _ = out.sprite(x, y, z, p.clone().size.get(), p.clone().tint.get(), 1.0f32, (((M_SMOKE).wrapping_add((7i32))).wrapping_sub(math::min_i32((7i32), (((f * 8.0f32)) as i32))) | FACING));
} else {
if ((p.clone().shape.get() == M_NECTAR) || (p.clone().shape.get() == M_BUBBLE)) {
let _ = out.sprite(x, y, z, p.clone().size.get(), p.clone().tint.get(), 1.0f32, (p.clone().shape.get() | FACING));
} else {
if (p.clone().shape.get() == M_NOTE) {
let _ = out.sprite(x, y, z, p.clone().size.get(), p.clone().tint.get(), 1.0f32, (M_NOTE | FACING));
} else {
if (self.kind.get() == Kind::LEVELUP) {
let _ = out.sprite(x, y, z, p.clone().size.get(), self.orb_color(s, p.clone().seed.get()), Emitter::fade(p.clone(), 8.0f32, 5.0f32), (p.clone().shape.get() | FACING));
} else {
if (self.kind.get() == Kind::LIBRARY) {
let mut c: i32 = mix((0i32), (15132415i32), (0.4f32 + (0.6f32 * p.clone().seed.get())));
let _ = out.sprite(x, y, z, p.clone().size.get(), (if (s.color == (0i32)) { c } else { color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()) }), 1.0f32, (p.clone().shape.get() | FACING));
} else {
let _ = out.sprite(x, y, z, p.clone().size.get(), color_5_ksfff(self.kind.get(), s, p.clone().seed.get(), p.clone().seed.get(), self.time.get()), Emitter::fade(p.clone(), 5.0f32, 3.0f32), (p.clone().shape.get() | FACING));
}
}
}
}
}
}
}

pub fn draw_models(&self, mut s: Settings, mut out: &dyn Out) {
's161: {
match self.kind.get() {
Kind::BEES => {
let _ = self.draw_bees(s, out);
}
Kind::COASTER => {
let _ = self.draw_coaster(s, out);
}
Kind::LIBRARY => {
let _ = self.draw_library(s, out);
}
Kind::HEARTS => {
let _ = self.draw_hearts(s, out);
}
Kind::BUBBLES => {
let _ = self.draw_bubbles(s, out);
}
Kind::REEF => {
let _ = self.draw_reef(s, out);
}
Kind::BLAZE => {
let _ = self.draw_blazes(s, out);
}
Kind::SNOWFLAKES => {
let _ = self.draw_snowflakes(s, out);
}
Kind::GEMS => {
let _ = self.draw_gems(s, out);
}
Kind::WYRM => {
let _ = self.draw_wyrm(s, out);
}
Kind::ARMORY => {
let _ = self.draw_armory(s, out);
}
Kind::MONARCHS => {
let _ = self.draw_monarchs(s, out);
}
Kind::IMPERIAL => {
let _ = self.draw_imperial(s, out);
}
Kind::JUKEBOX => {
let _ = self.draw_jukebox(s, out);
}
Kind::LEVELUP => {
let _ = self.draw_level_up(s, out);
}
Kind::SAKURA => {
let _ = self.draw_sakura(s, out);
}
Kind::WILDFIRE => {
let _ = self.draw_wildfire(s, out);
}
Kind::RIPTIDE => {
let _ = self.draw_riptide(s, out);
}
Kind::OVERGROWTH => {
let _ = self.draw_overgrowth(s, out);
}
Kind::VOLTAGE => {
let _ = self.draw_voltage(s, out);
}
Kind::SPIRITFIRE => {
let _ = self.draw_spiritfire(s, out);
}
Kind::CRESCENT => {
let _ = self.draw_crescent(s, out);
}
Kind::CYCLONE => {
let _ = self.draw_cyclone(s, out);
}
Kind::SHADE => {
let _ = self.draw_shade(s, out);
}
Kind::FROSTBITE => {
let _ = self.draw_frostbite(s, out);
}
Kind::STARBURST => {
let _ = self.draw_starburst(s, out);
}
Kind::BLACKHOLE => {
let _ = self.draw_blackhole(s, out);
}
Kind::PLANETS => {
let _ = self.draw_planets(s, out);
}
Kind::NEBULA => {
let _ = self.draw_nebula(s, out);
}
Kind::NIGHTWING => {
let _ = self.draw_nightwing(s, out);
}
Kind::JELLYFISH => {
let _ = self.draw_jellyfish(s, out);
}
Kind::UFO => {
let _ = self.draw_ufo(s, out);
}
Kind::GLITCH => {
let _ = self.draw_glitch(s, out);
}
Kind::GHOSTS => {
let _ = self.draw_ghosts(s, out);
}
Kind::ARCADE => {
let _ = self.draw_arcade(s, out);
}
Kind::TEMPEST => {
let _ = self.draw_tempest(s, out);
}
_ => {
}
}
}
}

pub fn shot(mut s: Settings, mut n: i32) -> i32 {
return Emitter::plain((if ((s.color == (0i32)) || (n >= A_STILL)) { n } else { (n).wrapping_add(A_TWIN) }));
}

pub fn plain(mut n: i32) -> i32 {
return ((FRAME | (n).wrapping_shl(((18i32)) as u32)) | MINI_SHAPES);
}

pub fn mixed(mut s: Settings, mut n: i32) -> bool {
return (((s.color != (0i32)) && (n >= A_PART)) && (n < A_STILL));
}

pub fn rest(mut n: i32) -> i32 {
return Emitter::plain(((n).wrapping_sub(A_PART)).wrapping_add(A_KEPT));
}

pub fn show(&self, mut s: Settings, mut out: &dyn Out, mut x: f32, mut y: f32, mut z: f32, mut half: f32, mut n: i32, mut f: f32, mut rot: f32) {
if Emitter::mixed(s, n) {
let _ = out.sprite_rot(x, y, z, half, (16777215i32), 1.0f32, (Emitter::rest(n) | FACING), rot);
}
let _ = out.sprite_rot(x, y, z, half, (if (n >= A_STILL) { (16777215i32) } else { self.paint(s, (16777215i32), f, f) }), 1.0f32, (Emitter::shot(s, n) | FACING), rot);
}

pub fn wall(&self, mut s: Settings, mut out: &dyn Out, mut a: f32, mut b: f32, mut r: f32, mut low: f32, mut high: f32, mut n: i32, mut f: f32) {
let mut ax: f32 = (r * cos(a));
let mut az: f32 = (r * sin(a));
let mut bx: f32 = (r * cos(b));
let mut bz: f32 = (r * sin(b));
let mut at: Arr<f32> = Arr::of(vec![ax, high, az, ax, low, az, bx, low, bz, bx, high, bz]);
if Emitter::mixed(s, n) {
let _ = out.quad(at.clone(), cell(Emitter::rest(n)), (16777215i32), 1.0f32);
}
let _ = out.quad(at.clone(), cell(Emitter::shot(s, n)), self.paint(s, (16777215i32), f, f), 1.0f32);
}

pub fn draw_wildfire(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l162: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (11i32))) { break 'l162; }
let mut a: f32 = (((((i) as f32) * TAU) / 11.0f32) + (0.15f32 * Emitter::hash(i, (71i32))));
let mut r: f32 = ((0.6f32 + (0.1f32 * Emitter::hash(i, (72i32)))) * sz);
let mut half: f32 = ((0.2f32 + (0.12f32 * Emitter::hash(i, (73i32)))) * sz);
let _ = self.show(s, out, (r * cos(a)), half, (r * sin(a)), half, ((A_FLAME).wrapping_add(((i).wrapping_rem((2i32))).wrapping_mul((8i32)))).wrapping_add((((((self.time.get() * 12.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32))), Emitter::hash(i, (74i32)), 0.0f32);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l163: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l163; }
let mut w: f32 = Emitter::frac(((self.time.get() * 0.3f32) + (((i) as f32) / 9.0f32)));
let mut a: f32 = (((self.time.get() * 0.5f32) + ((((i) as f32) * TAU) / 3.0f32)) + (w * 3.4f32));
let mut half: f32 = (((0.21f32 * sz) * (1.0f32 - (w * 0.75f32))) * math::min_f32(1.0f32, (w * 6.0f32)));
let _ = self.show(s, out, ((0.62f32 * sz) * cos(a)), (0.3f32 + (1.55f32 * w)), ((0.62f32 * sz) * sin(a)), half, ((A_FLAME).wrapping_add(((i).wrapping_rem((2i32))).wrapping_mul((8i32)))).wrapping_add((((((self.time.get() * 14.0f32) + (((i).wrapping_mul((5i32))) as f32))) as i32)).wrapping_rem((8i32))), w, 0.0f32);
}
}
}

pub fn draw_riptide(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut r: f32 = (0.74f32 * sz);
let mut f: i32 = ((((self.time.get() * 9.0f32)) as i32)).wrapping_rem((8i32));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l164: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l164; }
let mut a: f32 = (((((i).wrapping_neg()) as f32) * TAU) / 10.0f32);
let mut half: f32 = (0.235f32 * sz);
let mut y: f32 = (0.92f32 + (0.03f32 * sin((self.time.get() * 1.5f32))));
let _ = self.wall(s, out, a, (a - (TAU / 10.0f32)), r, (y - half), (y + half), ((A_WAVE).wrapping_add((f).wrapping_mul((2i32)))).wrapping_add((i).wrapping_rem((2i32))), 0.5f32);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l165: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l165; }
let mut w: f32 = ((self.time.get() * 1.1f32) + Emitter::hash(i, (75i32)));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((11i32)));
{ w = Emitter::frac(w); };
let mut a: f32 = ((TAU * Emitter::hash(id, (76i32))) + (w * 0.5f32));
let mut out2: f32 = (r + (((0.02f32 + (0.16f32 * Emitter::hash(id, (77i32)))) * w) * sz));
let mut y: f32 = (1.1f32 + (((1.5f32 * w) - ((1.9f32 * w) * w)) * (0.5f32 + (0.5f32 * Emitter::hash(id, (78i32))))));
let _ = self.show(s, out, (out2 * cos(a)), y, (out2 * sin(a)), ((0.022f32 + (0.016f32 * Emitter::hash(id, (79i32)))) * sz), A_DROP, 0.3f32, 0.0f32);
}
}
}

pub fn draw_overgrowth(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut w: f32 = (self.time.get() % 10.0f32);
let mut grown: f32 = (if (w < 6.0f32) { (w / 6.0f32) } else { (if (w < 8.5f32) { 1.0f32 } else { (1.0f32 - ((w - 8.5f32) / 1.5f32)) }) });
let mut steps: i32 = (26i32);
let mut tip: f32 = (grown * (((steps).wrapping_add((9i32))) as f32));
{
let mut v: i32 = (0i32);
let mut first__ = true;
'l166: loop {
if !first__ {
{ let o__ = v; let v__ = (o__).wrapping_add(1i32); v = v__; };
}
first__ = false;
if !((v < (2i32))) { break 'l166; }
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l167: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !(((k < steps) && (((k) as f32) < tip))) { break 'l167; }
let mut a: f32 = ((((((v) as f32) * TAU) / 2.0f32) + 0.6f32) - (((k) as f32) * 0.3f32));
let mut b: f32 = (a - 0.3f32);
let mut r: f32 = ((0.56f32 + (0.05f32 * sin((((k) as f32) * 0.9f32)))) * sz);
let mut q: f32 = ((0.56f32 + (0.05f32 * sin(((((k) as f32) * 0.9f32) + 0.9f32)))) * sz);
let mut y: f32 = (0.06f32 + ((1.5f32 * ((k) as f32)) / ((steps) as f32)));
let mut up: f32 = (0.06f32 + ((1.5f32 * (((k).wrapping_add((1i32))) as f32)) / ((steps) as f32)));
let mut half: f32 = (0.042f32 * sz);
let _ = out.quad(Arr::of(vec![(r * cos(a)), (y + half), (r * sin(a)), (r * cos(a)), (y - half), (r * sin(a)), (q * cos(b)), (up - half), (q * sin(b)), (q * cos(b)), (up + half), (q * sin(b))]), cell(Emitter::plain(A_VINE)), (16777215i32), 1.0f32);
if ((k).wrapping_rem((2i32)) == (1i32)) {
let mut f: i32 = math::max_i32((0i32), math::min_i32((7i32), (((tip - ((k) as f32))) as i32)));
let mut j: i32 = ((k).wrapping_div((2i32))).wrapping_add(v);
let mut size: f32 = ((0.15f32 + (0.04f32 * Emitter::hash(k, ((81i32)).wrapping_add(v)))) * sz);
let _ = self.show(s, out, ((1.04f32 * r) * cos(a)), (y + (size * 0.9f32)), ((1.04f32 * r) * sin(a)), size, ((A_PLANT).wrapping_add((if ((j).wrapping_rem((3i32)) == (0i32)) { (0i32) } else { (if ((j).wrapping_rem((3i32)) == (1i32)) { (16i32) } else { (8i32) }) }))).wrapping_add(f), (if ((j).wrapping_rem((3i32)) == (1i32)) { 0.8f32 } else { 0.0f32 }), 0.0f32);
}
}
}
}
}
}

pub fn draw_voltage(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l168: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (8i32))) { break 'l168; }
let mut w: f32 = (((self.time.get() * 1.5f32) + (((i) as f32) / 8.0f32)) + (0.2f32 * Emitter::hash(i, (83i32))));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((9i32)));
let mut f: i32 = (((Emitter::frac(w) * 9.0f32)) as i32);
let mut a: f32 = (((((i) as f32) * TAU) * 0.382f32) + (2.0f32 * Emitter::hash(id, (84i32))));
let mut r: f32 = ((0.52f32 + (0.16f32 * Emitter::hash(id, (85i32)))) * sz);
let mut y: f32 = (0.35f32 + (1.35f32 * Emitter::hash(id, (86i32))));
if (f < (6i32)) {
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), ((0.2f32 + (0.13f32 * Emitter::hash(id, (87i32)))) * sz), ((A_BOLT).wrapping_add(((id).wrapping_rem((3i32))).wrapping_mul((6i32)))).wrapping_add(f), 0.2f32, ((2.4f32 * Emitter::hash(id, (88i32))) - 1.2f32));
}
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l169: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l169; }
let mut w: f32 = ((self.time.get() * 1.9f32) + Emitter::hash(i, (89i32)));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((11i32)));
let mut f: i32 = (((Emitter::frac(w) * 6.0f32)) as i32);
let mut a: f32 = (TAU * Emitter::hash(id, (91i32)));
let mut r: f32 = ((0.55f32 + (0.25f32 * Emitter::hash(id, (92i32)))) * sz);
if (f < (5i32)) {
let _ = self.show(s, out, (r * cos(a)), (0.15f32 + (1.75f32 * Emitter::hash(id, (93i32)))), (r * sin(a)), ((0.05f32 + (0.05f32 * Emitter::hash(id, (94i32)))) * sz), (A_SPARK).wrapping_add(f), 0.4f32, 0.0f32);
}
}
}
}

pub fn draw_spiritfire(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l170: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (4i32))) { break 'l170; }
{
let mut k: i32 = (4i32);
let mut first__ = true;
'l171: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k >= (0i32))) { break 'l171; }
let mut at: f32 = (self.time.get() - (((k) as f32) * 0.11f32));
let mut a: f32 = ((at * 1.5f32) + ((((i) as f32) * TAU) / 4.0f32));
let mut r: f32 = ((0.74f32 + (0.05f32 * sin(((at * 2.1f32) + ((i) as f32))))) * sz);
let mut y: f32 = (1.0f32 + (0.42f32 * sin(((at * 1.1f32) + (((i) as f32) * 1.7f32)))));
let mut n: i32 = (if (k > (0i32)) { ((A_PUFF).wrapping_add(k)).wrapping_sub((1i32)) } else { (if (Emitter::frac(((self.time.get() * 0.4f32) + (((i) as f32) * 0.31f32))) > 0.95f32) { (A_WISP).wrapping_add((8i32)) } else { (A_WISP).wrapping_add((((((self.time.get() * 11.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32))) }) });
let _ = self.show(s, out, (r * cos(a)), (if (k == (0i32)) { (y + (0.05f32 * sz)) } else { y }), (r * sin(a)), ((if (k == (0i32)) { 0.19f32 } else { 0.075f32 }) * sz), n, (((k) as f32) / 5.0f32), 0.0f32);
}
}
}
}
}

pub fn draw_crescent(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut w: f32 = (self.time.get() % 1.5f32);
let mut round: i32 = ((((self.time.get() / 1.5f32)) as i32)).wrapping_rem((512i32));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l172: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l172; }
let mut f: i32 = ((math::floor_f64(((((w - (((i) as f32) * 0.36f32)) * 13.0f32)) as f64))) as i32);
if ((f < (0i32)) || (f > (7i32))) {
continue 'l172;
}
let mut from: f32 = (TAU * Emitter::hash(((round).wrapping_mul((3i32))).wrapping_add(i), (95i32)));
let mut lean: f32 = (if (i == (2i32)) { 0.12f32 } else { 0.42f32 });
let mut way: f32 = ((if (i == (1i32)) { (1i32) } else { (-1i32) }) as f32);
let mut r: f32 = ((0.8f32 + (0.06f32 * ((i) as f32))) * sz);
let mut half: f32 = (0.29f32 * sz);
let mut y: f32 = (1.0f32 + (0.12f32 * (((i).wrapping_sub((1i32))) as f32)));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l173: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (6i32))) { break 'l173; }
let mut a: f32 = (from + ((way * ((k) as f32)) * 0.7f32));
let mut b: f32 = (a + (way * 0.7f32));
let mut ya: f32 = (y + ((lean * sz) * sin(((((k) as f32) * 0.7f32) - 2.1f32))));
let mut yb: f32 = (y + ((lean * sz) * sin((((((k).wrapping_add((1i32))) as f32) * 0.7f32) - 2.1f32))));
let mut n: i32 = ((A_SLASH).wrapping_add((f).wrapping_mul((6i32)))).wrapping_add(k);
let mut at: Arr<f32> = Arr::of(vec![(r * cos(a)), (ya + half), (r * sin(a)), (r * cos(a)), (ya - half), (r * sin(a)), (r * cos(b)), (yb - half), (r * sin(b)), (r * cos(b)), (yb + half), (r * sin(b))]);
if Emitter::mixed(s, n) {
let _ = out.quad(at.clone(), cell(Emitter::rest(n)), (16777215i32), 1.0f32);
}
let _ = out.quad(at.clone(), cell(Emitter::shot(s, n)), self.paint(s, (16777215i32), (((i) as f32) / 2.0f32), (((i) as f32) / 3.0f32)), 1.0f32);
}
}
}
}
}

pub fn draw_cyclone(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l174: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (8i32))) { break 'l174; }
let mut w: f32 = ((self.time.get() * 0.95f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((13i32)));
let mut f: i32 = (((Emitter::frac(w) * 9.0f32)) as i32);
if (f > (7i32)) {
continue 'l174;
}
let mut up: f32 = ((((i) as f32) + (0.6f32 * Emitter::hash(id, (96i32)))) / 8.0f32);
let mut r: f32 = ((0.42f32 + (0.42f32 * up)) * sz);
let mut y: f32 = (0.12f32 + (1.7f32 * up));
let mut half: f32 = ((0.17f32 + (0.06f32 * up)) * sz);
let mut step: f32 = ((2.0f32 * half) / r);
let mut a: f32 = ((TAU * Emitter::hash(id, (97i32))) - (self.time.get() * 2.2f32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l175: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l175; }
let _ = self.wall(s, out, (a - (((k) as f32) * step)), (a - ((((k).wrapping_add((1i32))) as f32) * step)), r, (y - half), (y + half), ((A_GUST).wrapping_add((f).wrapping_mul((3i32)))).wrapping_add(k), up);
}
}
}
}
}

pub fn draw_shade(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l176: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l176; }
let mut a: f32 = (((((i) as f32) * TAU) / 9.0f32) + (0.2f32 * Emitter::hash(i, (98i32))));
let mut r: f32 = ((0.56f32 + (0.12f32 * Emitter::hash(i, (99i32)))) * sz);
let mut half: f32 = ((0.24f32 + (0.13f32 * Emitter::hash(i, (101i32)))) * sz);
let _ = self.show(s, out, (r * cos(a)), half, (r * sin(a)), half, (A_TENDRIL).wrapping_add((((((self.time.get() * 8.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32))), Emitter::hash(i, (102i32)), 0.0f32);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l177: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l177; }
let mut w: f32 = ((self.time.get() * 0.4f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((7i32)));
{ w = (Emitter::frac(w) * 24.0f32); };
if (w < 20.0f32) {
let mut a: f32 = (((((i) as f32) * TAU) / 6.0f32) + (0.8f32 * Emitter::hash(id, (103i32))));
let mut r: f32 = ((0.6f32 + (0.15f32 * Emitter::hash(id, (104i32)))) * sz);
let mut f: i32 = (if ((w < 1.0f32) || (w >= 19.0f32)) { (2i32) } else { (if (((w < 2.0f32) || (w >= 18.0f32)) || ((w >= 10.0f32) && (w < 11.0f32))) { (1i32) } else { (0i32) }) });
let _ = self.show(s, out, (r * cos(a)), (0.95f32 + (0.9f32 * Emitter::hash(id, (105i32)))), (r * sin(a)), ((0.09f32 + (0.04f32 * Emitter::hash(id, (106i32)))) * sz), (A_EYES).wrapping_add(f), 0.1f32, 0.0f32);
}
}
}
}

pub fn draw_frostbite(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l178: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l178; }
let mut w: f32 = ((self.time.get() * 0.42f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((11i32)));
{ w = (Emitter::frac(w) * 20.0f32); };
let mut f: i32 = (if (w < 5.0f32) { ((w) as i32) } else { (if (w < 13.0f32) { (4i32) } else { (if (w < 15.0f32) { (5i32) } else { (if (w < 17.0f32) { (6i32) } else { (if (w < 18.5f32) { (7i32) } else { (-1i32) }) }) }) }) });
if (f >= (0i32)) {
let mut a: f32 = ((((((i) as f32) * TAU) / 9.0f32) + (0.4f32 * Emitter::hash(id, (107i32)))) + (self.time.get() * 0.2f32));
let mut r: f32 = ((0.62f32 + (0.14f32 * Emitter::hash(id, (108i32)))) * sz);
let _ = self.show(s, out, (r * cos(a)), (0.3f32 + (1.3f32 * Emitter::frac(((((i) as f32) * 0.382f32) + (0.2f32 * Emitter::hash(id, (109i32))))))), (r * sin(a)), ((0.17f32 + (0.1f32 * Emitter::hash(id, (111i32)))) * sz), (A_CRYSTAL).wrapping_add(f), Emitter::hash(id, (112i32)), 0.0f32);
}
}
}
}

pub fn draw_starburst(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l179: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (12i32))) { break 'l179; }
let mut w: f32 = ((self.time.get() * 1.15f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((13i32)));
let mut f: i32 = (((Emitter::frac(w) * 10.0f32)) as i32);
if (f < (7i32)) {
let mut a: f32 = (((((i) as f32) * TAU) / 12.0f32) + (0.9f32 * Emitter::hash(id, (113i32))));
let mut r: f32 = ((0.58f32 + (0.24f32 * Emitter::hash(id, (114i32)))) * sz);
let _ = self.show(s, out, (r * cos(a)), (0.15f32 + (1.75f32 * Emitter::hash(id, (115i32)))), (r * sin(a)), ((0.17f32 + (0.14f32 * Emitter::hash(id, (116i32)))) * sz), ((A_BURST).wrapping_add(((id).wrapping_rem((3i32))).wrapping_mul((7i32)))).wrapping_add(f), ((((id).wrapping_rem((3i32))) as f32) / 2.0f32), 0.0f32);
}
}
}
}

pub fn swim(&self, mut s: Settings, mut out: &dyn Out, mut a: f32, mut way: f32, mut r: f32, mut y: f32, mut wide: f32, mut high: f32, mut rise: f32, mut n: i32, mut f: f32) {
let mut half: f32 = (((math::atan2_f64(((wide) as f64), ((r) as f64))) as f32) * (-way));
let mut ax: f32 = (r * cos((a + half)));
let mut az: f32 = (r * sin((a + half)));
let mut bx: f32 = (r * cos((a - half)));
let mut bz: f32 = (r * sin((a - half)));
let mut at: Arr<f32> = Arr::of(vec![ax, ((y + high) - rise), az, ax, ((y - high) - rise), az, bx, ((y - high) + rise), bz, bx, ((y + high) + rise), bz]);
if Emitter::mixed(s, n) {
let _ = out.quad(at.clone(), cell(Emitter::rest(n)), (16777215i32), 1.0f32);
}
let _ = out.quad(at.clone(), cell(Emitter::shot(s, n)), self.paint(s, (16777215i32), f, f), 1.0f32);
}

pub fn draw_blackhole(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l180: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l180; }
let mut a: f32 = ((self.time.get() * 0.35f32) + ((((i) as f32) * TAU) / 3.0f32));
let mut r: f32 = (0.82f32 * sz);
let mut y: f32 = ((0.45f32 + (0.62f32 * ((i) as f32))) + (0.05f32 * sin(((self.time.get() * 1.2f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let _ = self.show(s, out, x, y, z, ((0.42f32 - (0.03f32 * ((i) as f32))) * sz), (A_HOLE).wrapping_add((((((self.time.get() * 12.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32))), (((i) as f32) / 3.0f32), 0.0f32);
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l181: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (10i32))) { break 'l181; }
let mut w: f32 = ((self.time.get() * 0.55f32) + Emitter::hash(((i).wrapping_mul((10i32))).wrapping_add(k), (126i32)));
let mut id: i32 = (((i).wrapping_mul((10i32))).wrapping_add(k)).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((31i32)));
{ w = Emitter::frac(w); };
let mut b: f32 = ((TAU * Emitter::hash(id, (127i32))) + ((5.0f32 * w) * w));
let mut d: f32 = ((0.62f32 - (0.3f32 * w)) * sz);
let mut across: f32 = (d * cos(b));
let _ = Emitter::cube_10(out, (x - (sin(a) * across)), (y + ((d * sin(b)) * 0.42f32)), (z + (cos(a) * across)), ((0.016f32 * sz) * math::min_f32(1.0f32, (w * 6.0f32))), a, 0.0f32, BLOCK, (if ((k).wrapping_rem((3i32)) == (0i32)) { (16777215i32) } else { self.paint(s, (if ((k).wrapping_rem((3i32)) == (1i32)) { (14696664i32) } else { (9052872i32) }), (((i) as f32) / 3.0f32), Emitter::hash(id, (128i32))) }), 1.0f32);
}
}
}
}
}

pub fn draw_planets(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l182: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l182; }
let mut a: f32 = ((self.time.get() * (0.62f32 - (0.05f32 * ((i) as f32)))) + ((((i) as f32) * TAU) * 0.382f32));
let mut r: f32 = ((0.68f32 + (0.05f32 * ((i) as f32))) * sz);
let mut half: f32 = ((if (i == (3i32)) { 0.21f32 } else { (if (i == (1i32)) { 0.25f32 } else { (0.15f32 + (0.008f32 * ((i) as f32))) }) }) * sz);
let mut y: f32 = ((0.35f32 + (0.34f32 * ((i) as f32))) + (0.13f32 * sin((a + (((i) as f32) * 1.9f32)))));
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), half, ((A_GLOBE).wrapping_add((i).wrapping_mul((8i32)))).wrapping_add((((((self.time.get() * 7.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32))), (((i) as f32) / 5.0f32), 0.0f32);
}
}
let _ = self.stars(s, out, (14i32), (10471679i32));
}

pub fn stars(&self, mut s: Settings, mut out: &dyn Out, mut n: i32, mut own: i32) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l183: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l183; }
let mut w: f32 = ((self.time.get() * 0.5f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((17i32)));
{ w = Emitter::frac(w); };
let mut a: f32 = (((((i) as f32) * TAU) / ((n) as f32)) + (0.4f32 * Emitter::hash(id, (129i32))));
let mut r: f32 = ((0.62f32 + (0.36f32 * Emitter::hash(id, (131i32)))) * sz);
let mut half: f32 = (0.0145f32 * sz);
let mut x: f32 = (r * cos(a));
let mut y: f32 = (0.12f32 + (1.85f32 * Emitter::hash(id, (132i32))));
let mut z: f32 = (r * sin(a));
let mut c: i32 = (if ((i).wrapping_rem((3i32)) == (0i32)) { (16777215i32) } else { self.paint(s, own, Emitter::hash(id, (133i32)), Emitter::hash(id, (134i32))) });
if ((w > 0.12f32) && (w < 0.88f32)) {
let _ = Emitter::cube_10(out, x, y, z, half, a, 0.0f32, BLOCK, c, 1.0f32);
}
if ((w > 0.4f32) && (w < 0.6f32)) {
let _ = Emitter::cube_12(out, x, y, z, half, (half * 3.0f32), half, (-a), 0.0f32, BLOCK, c, 1.0f32);
let _ = Emitter::cube_12(out, x, y, z, half, half, (half * 3.0f32), (-a), 0.0f32, BLOCK, c, 1.0f32);
}
}
}
}

pub fn draw_nebula(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l184: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (4i32))) { break 'l184; }
let mut a: f32 = ((self.time.get() * 0.22f32) + ((((i) as f32) * TAU) / 4.0f32));
let mut r: f32 = (0.8f32 * sz);
let mut y: f32 = ((0.55f32 + ((0.42f32 * ((((i).wrapping_mul((2i32))).wrapping_rem((5i32))) as f32)) * 0.8f32)) + (0.04f32 * sin((self.time.get() + (((i).wrapping_mul((2i32))) as f32)))));
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), ((0.36f32 - (0.035f32 * ((i) as f32))) * sz), (A_SPIRAL).wrapping_add((((((self.time.get() * 7.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32))), (((i) as f32) / 4.0f32), 0.0f32);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l185: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l185; }
let mut w: f32 = ((self.time.get() * 0.5f32) + (((i) as f32) / 3.0f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((5i32)));
{ w = (Emitter::frac(w) * 1.6f32); };
if (w < 1.0f32) {
let mut way: f32 = ((if ((id).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
let mut a: f32 = ((TAU * Emitter::hash(id, (135i32))) + ((way * w) * 2.6f32));
let mut grow: f32 = math::min_f32(1.0f32, (math::min_f32(w, (1.0f32 - w)) * 7.0f32));
let _ = self.swim(s, out, a, way, (0.95f32 * sz), ((0.7f32 + (1.2f32 * Emitter::hash(id, (136i32)))) - (0.45f32 * w)), ((0.15f32 * sz) * grow), ((0.05f32 * sz) * grow), (((-0.04f32) * sz) * grow), (A_COMET).wrapping_add(((((self.time.get() * 14.0f32)) as i32)).wrapping_rem((4i32))), 0.2f32);
}
}
}
let _ = self.stars(s, out, (16i32), (16751328i32));
}

pub fn draw_nightwing(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l186: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l186; }
let mut way: f32 = ((if ((i).wrapping_rem((3i32)) == (0i32)) { (-1i32) } else { (1i32) }) as f32);
let mut a: f32 = ((((((i) as f32) * TAU) / 10.0f32) + ((way * self.time.get()) * (0.75f32 + (0.35f32 * Emitter::hash(i, (137i32)))))) + (0.25f32 * sin(((self.time.get() * 1.7f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut r: f32 = (((0.66f32 + (0.2f32 * Emitter::hash(i, (138i32)))) + (0.06f32 * sin(((self.time.get() * 2.3f32) + ((i) as f32))))) * sz);
let mut y: f32 = ((0.35f32 + (1.5f32 * Emitter::frac((((i) as f32) * 0.382f32)))) + (0.13f32 * sin(((self.time.get() * 2.1f32) + (((i) as f32) * 1.7f32)))));
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), ((0.13f32 + (0.06f32 * Emitter::hash(i, (139i32)))) * sz), (A_BAT).wrapping_add((((((self.time.get() * 13.0f32) + (((i).wrapping_mul((5i32))) as f32))) as i32)).wrapping_rem((6i32))), (((i) as f32) / 10.0f32), 0.0f32);
}
}
}

pub fn draw_jellyfish(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l187: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (7i32))) { break 'l187; }
let mut w: f32 = ((self.time.get() * 0.13f32) + (((i) as f32) / 7.0f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((9i32)));
{ w = Emitter::frac(w); };
let mut beat: f32 = ((self.time.get() * 0.95f32) + (((i) as f32) * 0.31f32));
let mut a: f32 = ((((((i) as f32) * TAU) * 0.382f32) + (0.7f32 * Emitter::hash(id, (141i32)))) + (self.time.get() * 0.18f32));
let mut r: f32 = ((0.66f32 + (0.17f32 * Emitter::hash(id, (142i32)))) * sz);
let mut y: f32 = ((0.1f32 + (1.75f32 * w)) + (0.035f32 * sin(((TAU * beat) + 2.4f32))));
let mut half: f32 = (((0.17f32 + (0.06f32 * Emitter::hash(id, (143i32)))) * sz) * math::min_f32(1.0f32, (math::min_f32(w, (1.0f32 - w)) * 9.0f32)));
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), half, (A_JELLY).wrapping_add(((((Emitter::frac(beat) * 8.0f32)) as i32)).wrapping_rem((8i32))), Emitter::hash(id, (144i32)), 0.0f32);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l188: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l188; }
let mut w: f32 = ((self.time.get() * 0.35f32) + Emitter::hash(i, (145i32)));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((11i32)));
{ w = Emitter::frac(w); };
let mut a: f32 = ((TAU * Emitter::hash(id, (146i32))) + (0.2f32 * sin(((self.time.get() * 3.0f32) + ((i) as f32)))));
let mut r: f32 = ((0.6f32 + (0.3f32 * Emitter::hash(id, (147i32)))) * sz);
let mut look: i32 = ((if (s.color == (0i32)) { M_AIR } else { (M_AIR).wrapping_add((2i32)) })).wrapping_add((if (w > 0.93f32) { (1i32) } else { (0i32) }));
let _ = out.sprite((r * cos(a)), (0.15f32 + (1.8f32 * w)), (r * sin(a)), ((0.025f32 + (0.02f32 * Emitter::hash(id, (148i32)))) * sz), self.paint(s, (16777215i32), Emitter::hash(id, (149i32)), 0.3f32), 1.0f32, (look | FACING));
}
}
}

pub fn draw_ufo(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l189: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l189; }
let mut a: f32 = ((((((i) as f32) * TAU) / 5.0f32) + (self.time.get() * 0.3f32)) + (0.12f32 * sin(((self.time.get() * 0.9f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut r: f32 = (0.8f32 * sz);
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let mut y: f32 = ((1.3f32 + ((0.27f32 * ((((i).wrapping_mul((2i32))).wrapping_rem((5i32))) as f32)) * 0.8f32)) + (0.03f32 * sin(((self.time.get() * 2.0f32) + ((i) as f32)))));
let mut half: f32 = (0.21f32 * sz);
let mut w: f32 = Emitter::frac(((self.time.get() * 0.22f32) + (((i) as f32) * 0.382f32)));
if ((w > 0.35f32) && (w < 0.9f32)) {
let mut up: f32 = ((w - 0.42f32) / 0.42f32);
let mut long2: f32 = (0.3f32 * sz);
if (((w > 0.4f32) && (w < 0.87f32)) || (((((self.time.get() * 16.0f32)) as i32)).wrapping_rem((2i32)) == (0i32))) {
let _ = self.show(s, out, x, ((y - (0.1f32 * sz)) - long2), z, long2, (A_BEAM).wrapping_add(((((self.time.get() * 9.0f32)) as i32)).wrapping_rem((4i32))), (((i) as f32) / 5.0f32), 0.0f32);
}
if ((up > 0.0f32) && (up < 1.0f32)) {
let mut q: f32 = (r + (0.03f32 * sz));
let _ = self.show(s, out, (q * cos(a)), ((y - (0.17f32 * sz)) - ((0.48f32 * sz) * (1.0f32 - up))), (q * sin(a)), ((0.1f32 * sz) * math::min_f32(1.0f32, math::min_f32((up * 6.0f32), ((1.0f32 - up) * 4.0f32)))), A_COW, 0.5f32, (0.5f32 * sin(((self.time.get() * 4.0f32) + ((i) as f32)))));
}
}
let _ = self.show(s, out, x, y, z, half, (A_SAUCER).wrapping_add((((((self.time.get() * 7.0f32) + ((i) as f32))) as i32)).wrapping_rem((6i32))), (((i) as f32) / 5.0f32), (0.12f32 * sin(((self.time.get() * 1.7f32) + (((i).wrapping_mul((2i32))) as f32)))));
}
}
}

pub fn draw_glitch(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l190: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (7i32))) { break 'l190; }
let mut w: f32 = ((self.time.get() * 0.55f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((9i32)));
{ w = Emitter::frac(w); };
if (w > 0.86f32) {
continue 'l190;
}
let mut f: i32 = (if ((w < 0.05f32) || (w > 0.81f32)) { (7i32) } else { (if ((w < 0.1f32) || (w > 0.76f32)) { (4i32) } else { (((Emitter::hash((((((self.time.get() * 11.0f32)) as i32)).wrapping_rem((4096i32))).wrapping_add((i).wrapping_mul((31i32))), (153i32)) * 14.0f32)) as i32) }) });
{ f = (if ((f == (7i32)) || (f == (4i32))) { f } else { (if (f > (7i32)) { ((f).wrapping_rem((2i32))).wrapping_mul((5i32)) } else { f }) }); };
let mut a: f32 = (((((i) as f32) * TAU) / 7.0f32) + (0.7f32 * Emitter::hash(id, (154i32))));
let mut r: f32 = ((0.66f32 + (0.16f32 * Emitter::hash(id, (155i32)))) * sz);
let _ = self.show(s, out, (r * cos(a)), (0.35f32 + (1.45f32 * Emitter::frac(((((i) as f32) * 0.382f32) + (0.25f32 * Emitter::hash(id, (156i32))))))), (r * sin(a)), ((0.17f32 + (0.07f32 * Emitter::hash(id, (157i32)))) * sz), (A_GLITCH).wrapping_add(f), (((i) as f32) / 7.0f32), 0.0f32);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l191: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (16i32))) { break 'l191; }
let mut id: i32 = (i).wrapping_add(((((((self.time.get() * 5.0f32) + (((i) as f32) * 0.37f32))) as i32)).wrapping_rem((4096i32))).wrapping_mul((19i32)));
if (Emitter::hash(id, (158i32)) < 0.6f32) {
let mut a: f32 = (TAU * Emitter::hash(id, (159i32)));
let mut r: f32 = ((0.55f32 + (0.35f32 * Emitter::hash(id, (161i32)))) * sz);
let mut half: f32 = (0.013f32 * sz);
let _ = Emitter::cube_12(out, (r * cos(a)), (0.1f32 + (1.85f32 * Emitter::hash(id, (162i32)))), (r * sin(a)), (half * (1.0f32 + (3.0f32 * Emitter::hash(id, (163i32))))), half, half, ((-a) - (TAU / 4.0f32)), 0.0f32, BLOCK, (if ((i).wrapping_rem((3i32)) == (2i32)) { (16054015i32) } else { self.paint(s, (if ((i).wrapping_rem((3i32)) == (0i32)) { (1632496i32) } else { (16719984i32) }), (((i) as f32) / 16.0f32), (((i) as f32) / 16.0f32)) }), 1.0f32);
}
}
}
}

pub fn draw_ghosts(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l192: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l192; }
let mut w: f32 = ((self.time.get() * 0.19f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((7i32)));
{ w = (Emitter::frac(w) * 5.2f32); };
if (w > 4.9f32) {
continue 'l192;
}
let mut boo: bool = ((w > 3.3f32) && (w < 4.2f32));
let mut f: i32 = (if (w < 0.3f32) { ((12i32)).wrapping_sub((((w * 10.0f32)) as i32)) } else { (if (w > 4.6f32) { ((10i32)).wrapping_add(math::min_i32((2i32), ((((w - 4.6f32) * 10.0f32)) as i32))) } else { (if boo { ((8i32)).wrapping_add(((((self.time.get() * 9.0f32)) as i32)).wrapping_rem((2i32))) } else { (((((self.time.get() * 8.0f32) + (((i).wrapping_mul((3i32))) as f32))) as i32)).wrapping_rem((8i32)) }) }) });
let mut a: f32 = ((((((i) as f32) * TAU) / 6.0f32) + (0.5f32 * Emitter::hash(id, (164i32)))) + (self.time.get() * 0.28f32));
let mut r: f32 = ((0.74f32 + (0.12f32 * Emitter::hash(id, (174i32)))) * sz);
let mut y: f32 = ((0.4f32 + (1.3f32 * Emitter::frac(((((i) as f32) * 0.382f32) + (0.2f32 * Emitter::hash(id, (175i32))))))) + (0.05f32 * sin(((self.time.get() * 1.8f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut jump: f32 = (if boo { (sin(((math::min_f32(1.0f32, ((w - 3.3f32) * 5.0f32)) * TAU) / 4.0f32)) * math::min_f32(1.0f32, ((4.2f32 - w) * 5.0f32))) } else { 0.0f32 });
let _ = self.show(s, out, (r * cos(a)), (y + (0.05f32 * jump)), (r * sin(a)), (((0.2f32 + (0.03f32 * Emitter::hash(id, (176i32)))) * (1.0f32 + (0.3f32 * jump))) * sz), (A_GHOST).wrapping_add(f), (((i) as f32) / 6.0f32), ((0.1f32 * sin(((self.time.get() * 1.4f32) + (((i).wrapping_mul((2i32))) as f32)))) + (if boo { (0.06f32 * sin((self.time.get() * 40.0f32))) } else { 0.0f32 })));
}
}
}

pub fn draw_arcade(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut r: f32 = (0.76f32 * sz);
let mut half: f32 = (0.1f32 * sz);
let mut beat: f32 = (self.time.get() / 1.7f32);
let mut n: i32 = ((beat) as i32);
let mut f: f32 = (beat - ((n) as f32));
let mut step: i32 = (((self.time.get() * 2.5f32)) as i32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l193: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l193; }
let mut since: i32 = ((((n).wrapping_sub(i)).wrapping_rem((5i32))).wrapping_add((5i32))).wrapping_rem((5i32));
let mut a: f32 = (((((i) as f32) * TAU) / 10.0f32) + (((step) as f32) * 0.08f32));
{
let mut j: i32 = (0i32);
let mut first__ = true;
'l194: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add(1i32); j = v__; };
}
first__ = false;
if !((j < (3i32))) { break 'l194; }
let mut y: f32 = (0.74f32 + (0.42f32 * ((j) as f32)));
let mut fired: f32 = (0.04f32 + (0.17f32 * ((j) as f32)));
let mut hit: f32 = ((fired + 0.06f32) + (0.05f32 * ((j) as f32)));
let mut there: bool = (((since > (2i32)) || ((since == (0i32)) && (f < hit))) || (((since == (2i32)) && (f > (0.45f32 + (0.1f32 * ((j) as f32))))) && ((f > 0.8f32) || (((((self.time.get() * 12.0f32)) as i32)).wrapping_rem((2i32)) == (0i32)))));
if there {
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), half, ((A_CRITTER).wrapping_add((j).wrapping_mul((2i32)))).wrapping_add((step).wrapping_rem((2i32))), (((j) as f32) / 3.0f32), 0.0f32);
} else {
if (since == (0i32)) {
let mut w: f32 = ((f - hit) / 0.2f32);
if (w < 0.6f32) {
let _ = self.show(s, out, (r * cos(a)), y, (r * sin(a)), (half * 1.35f32), ((A_CRITTER).wrapping_add((6i32))).wrapping_add(math::min_i32((2i32), (((w * 5.0f32)) as i32))), 0.5f32, 0.0f32);
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l195: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !(((k < (8i32)) && (w < 1.6f32))) { break 'l195; }
let mut to: f32 = (((TAU * ((k) as f32)) / 8.0f32) + Emitter::hash((((n).wrapping_mul((3i32))).wrapping_rem((4096i32))).wrapping_add(k), (172i32)));
let mut far: f32 = (((0.05f32 + (0.17f32 * Emitter::hash(((((n).wrapping_mul((3i32))).wrapping_rem((4096i32))).wrapping_add((j).wrapping_mul((8i32)))).wrapping_add(k), (173i32)))) * w) * sz);
let mut side: f32 = (far * cos(to));
let _ = Emitter::cube_10(out, ((r * cos(a)) - (side * sin(a))), ((y + (far * sin(to))) - (((0.05f32 * w) * w) * sz)), ((r * sin(a)) + (side * cos(a))), ((0.017f32 * sz) * (1.7f32 - w)), a, 0.0f32, BLOCK, self.paint(s, (if (j == (0i32)) { (6094698i32) } else { (if (j == (1i32)) { (16732112i32) } else { (4184319i32) }) }), (((j) as f32) / 3.0f32), (((k) as f32) / 8.0f32)), 1.0f32);
}
}
}
}
if (((since == (0i32)) && (f > fired)) && (f < hit)) {
let mut up: f32 = ((f - fired) / (hit - fired));
let _ = self.show(s, out, (r * cos(a)), (0.42f32 + ((y - 0.48f32) * up)), (r * sin(a)), half, (A_CRITTER).wrapping_add((9i32)), 0.5f32, 0.0f32);
}
}
}
}
}
let mut slide: f32 = math::max_f32(0.0f32, math::min_f32(1.0f32, ((f - 0.64f32) / 0.36f32)));
let mut kick: f32 = (if (f < 0.55f32) { (0.03f32 * math::max_f32(0.0f32, (1.0f32 - (Emitter::frac(((f + 0.13f32) / 0.17f32)) * 3.0f32)))) } else { 0.0f32 });
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l196: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (2i32))) { break 'l196; }
let mut a: f32 = ((((((((n).wrapping_rem((10i32))) as f32) + Emitter::ease(slide)) + ((((5i32)).wrapping_mul(i)) as f32)) * TAU) / 10.0f32) + (((self.time.get() * 2.5f32) - 0.5f32) * 0.08f32));
let _ = self.show(s, out, (r * cos(a)), (0.3f32 - (kick * sz)), (r * sin(a)), (0.2f32 * sz), (A_SHIP).wrapping_add(((((self.time.get() * 14.0f32)) as i32)).wrapping_rem((3i32))), (((i) as f32) * 0.5f32), (0.35f32 * sin(((slide * TAU) / 2.0f32))));
}
}
}

pub fn draw_tempest(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l197: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l197; }
let mut a: f32 = (((((i) as f32) * TAU) / 5.0f32) + (self.time.get() * 0.2f32));
let mut r: f32 = (0.74f32 * sz);
let mut y: f32 = ((1.72f32 + ((0.1f32 * (((((i).wrapping_mul((2i32))).wrapping_rem((5i32))).wrapping_sub((2i32))) as f32)) * 0.6f32)) + (0.02f32 * sin(((self.time.get() * 1.1f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut w: f32 = ((self.time.get() * 0.45f32) + (((i) as f32) * 0.382f32));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((7i32)));
{ w = (Emitter::frac(w) * 2.2f32); };
let mut strikes: bool = ((Emitter::hash(id, (166i32)) < 0.6f32) && (w < 0.4f32));
let mut lit: bool = (strikes && ((w < 0.08f32) || ((w > 0.14f32) && (w < 0.24f32))));
let mut wide: f32 = ((0.34f32 - (0.03f32 * (((i).wrapping_rem((3i32))) as f32))) * sz);
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
let _ = self.show(s, out, x, y, z, wide, (if lit { (A_CLOUD).wrapping_add((4i32)) } else { (A_CLOUD).wrapping_add((((((self.time.get() * 4.0f32) + ((i) as f32))) as i32)).wrapping_rem((4i32))) }), (((i) as f32) / 5.0f32), 0.0f32);
if strikes {
let _ = self.show(s, out, x, (y - (0.36f32 * sz)), z, (0.27f32 * sz), ((A_BOLT).wrapping_add(((id).wrapping_rem((3i32))).wrapping_mul((6i32)))).wrapping_add(math::min_i32((5i32), (((w * 15.0f32)) as i32))), 0.0f32, 0.0f32);
}
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l198: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (9i32))) { break 'l198; }
let mut d: f32 = ((self.time.get() * 1.5f32) + Emitter::hash(((i).wrapping_mul((9i32))).wrapping_add(k), (167i32)));
let mut drop: i32 = (((i).wrapping_mul((9i32))).wrapping_add(k)).wrapping_add(((((d) as i32)).wrapping_rem((512i32))).wrapping_mul((47i32)));
{ d = Emitter::frac(d); };
let mut b: f32 = (a + ((Emitter::hash(drop, (168i32)) - 0.5f32) * 0.72f32));
let mut q: f32 = (r + (((Emitter::hash(drop, (169i32)) - 0.5f32) * 0.16f32) * sz));
let mut half: f32 = ((0.045f32 * sz) * math::min_f32(1.0f32, (math::min_f32(d, (1.0f32 - d)) * 7.0f32)));
let _ = Emitter::cube_12(out, (q * cos(b)), (((y - (0.14f32 * sz)) - half) - (1.25f32 * d)), (q * sin(b)), (0.0105f32 * sz), half, (0.0105f32 * sz), (-b), 0.0f32, BLOCK, self.paint(s, (if ((k).wrapping_rem((3i32)) == (0i32)) { (11065599i32) } else { (5217520i32) }), 0.8f32, Emitter::hash(drop, (171i32))), 1.0f32);
}
}
}
}
}

pub fn draw_sakura(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut n: i32 = math::max_i32((10i32), math::round_f32((30.0f32 * s.density)));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l199: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < n)) { break 'l199; }
let mut w: f32 = ((self.time.get() / (5.0f32 + (2.0f32 * Emitter::hash(i, (117i32))))) + Emitter::hash(i, (118i32)));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((31i32)));
{ w = Emitter::frac(w); };
let mut a: f32 = (((TAU * Emitter::hash(id, (119i32))) + (2.6f32 * w)) + (0.3f32 * sin(((self.time.get() * 1.3f32) + ((i) as f32)))));
let mut r: f32 = (((0.5f32 + (0.3f32 * Emitter::hash(id, (121i32)))) + (0.07f32 * sin(((self.time.get() * 1.9f32) + (((i).wrapping_mul((2i32))) as f32))))) * sz);
let mut y: f32 = (2.1f32 - (2.05f32 * w));
let mut grow: f32 = math::min_f32(1.0f32, (math::min_f32(w, (1.0f32 - w)) * 8.0f32));
let mut turn: f32 = ((self.time.get() * (1.6f32 + Emitter::hash(i, (122i32)))) + ((i) as f32));
if ((i).wrapping_rem((3i32)) == (2i32)) {
let _ = Emitter::cube_10(out, (r * cos(a)), y, (r * sin(a)), ((0.013f32 * sz) * grow), turn, 0.5f32, BLOCK, self.paint(s, (if ((i).wrapping_rem((2i32)) == (0i32)) { (16762074i32) } else { (16751810i32) }), Emitter::hash(i, (123i32)), Emitter::hash(i, (124i32))), 1.0f32);
} else {
let _ = Emitter::card(out, (r * cos(a)), y, (r * sin(a)), (((0.05f32 + (0.022f32 * Emitter::hash(i, (125i32)))) * sz) * grow), turn, (0.9f32 * sin(((self.time.get() * 2.1f32) + (((i) as f32) * 1.3f32)))), Emitter::shot(s, A_PETAL), self.paint(s, (16777215i32), Emitter::hash(i, (123i32)), Emitter::hash(i, (124i32))), 1.0f32);
}
}
}
}

pub fn draw_bees(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut up: f32 = Emitter::ease(self.still.get());
let mut c: i32 = self.wash(s, 0.65f32, 0.0f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l200: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !(((i < (10i32)) && (up > 0.02f32))) { break 'l200; }
let mut a: f32 = (((((i) as f32) * TAU) / 10.0f32) + (0.12f32 * Emitter::hash(i, (1i32))));
let mut r: f32 = ((0.7f32 + (0.08f32 * Emitter::hash(i, (2i32)))) * sz);
let _ = Emitter::plant(out, (r * cos(a)), 0.0f32, (r * sin(a)), (((0.13f32 + (0.02f32 * Emitter::hash(i, (3i32)))) * sz) * up), a, (M_FLOWER).wrapping_add((i).wrapping_rem((5i32))), c);
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l201: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l201; }
let mut at: Arr<f32> = Emitter::bee(i, self.time.get(), sz);
let mut m: Arr<f32> = Emitter::model(at.clone().get((0i32)), at.clone().get((1i32)), at.clone().get((2i32)), ((-at.clone().get((3i32))) + (0.3f32 * sin(((self.time.get() * 1.7f32) + ((i) as f32))))), (0.3f32 * at.clone().get((4i32))), (0.0175f32 * sz));
let mut age: f32 = ((self.time.get() * 20.0f32) + (((i).wrapping_mul((37i32))) as f32));
let mut sway: f32 = cos((age * 0.18f32));
let mut b: Arr<f32> = Emitter::bend(Emitter::frame(m.clone(), (1i32)), 0.0f32, ((-sway) * 0.9f32), 0.0f32, (0.1f32 + ((sway * TAU) * 0.0125f32)), 0.0f32, 0.0f32);
let _ = Emitter::bone(out, b.clone(), (-3.5f32), (-4.0f32), (-5.0f32), 3.5f32, 3.0f32, 5.0f32, BEE_BODY.with(Arr::clone), c, true);
let _ = Emitter::bone(out, b.clone(), 0.0f32, (-1.0f32), 5.0f32, 0.0f32, 0.0f32, 7.0f32, BEE_STING.with(Arr::clone), c, true);
let mut h: Arr<f32> = Emitter::bend(b.clone(), 0.0f32, (-2.0f32), (-5.0f32), ((sway * TAU) * 0.015f32), 0.0f32, 0.0f32);
let _ = Emitter::bone(out, h.clone(), 1.5f32, (-2.0f32), (-3.0f32), 1.5f32, 0.0f32, 0.0f32, BEE_FEELER.with(Arr::clone), c, true);
let _ = Emitter::bone(out, h.clone(), (-1.5f32), (-2.0f32), (-3.0f32), (-1.5f32), 0.0f32, 0.0f32, BEE_FEELER.with(Arr::clone), c, true);
let mut beat: f32 = ((cos((age * 2.1f32)) * TAU) * 0.075f32);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), (-1.5f32), (-4.0f32), (-3.0f32), 0.0f32, 0.0f32, beat), (-9.0f32), 0.0f32, 0.0f32, 0.0f32, 0.0f32, 6.0f32, BEE_WING_R.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 1.5f32, (-4.0f32), (-3.0f32), 0.0f32, 0.0f32, (-beat)), 0.0f32, 0.0f32, 0.0f32, 9.0f32, 0.0f32, 6.0f32, BEE_WING_L.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 1.5f32, 3.0f32, (-2.0f32), ((TAU / 16.0f32) - ((sway * TAU) * 0.05f32)), 0.0f32, 0.0f32), (-5.0f32), 0.0f32, 0.0f32, 2.0f32, 2.0f32, 0.0f32, BEE_LEGS_0.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 1.5f32, 3.0f32, 0.0f32, (TAU / 8.0f32), 0.0f32, 0.0f32), (-5.0f32), 0.0f32, 0.0f32, 2.0f32, 2.0f32, 0.0f32, BEE_LEGS_1.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 1.5f32, 3.0f32, 2.0f32, ((TAU / 8.0f32) - ((sway * TAU) * 0.025f32)), 0.0f32, 0.0f32), (-5.0f32), 0.0f32, 0.0f32, 2.0f32, 2.0f32, 0.0f32, BEE_LEGS_2.with(Arr::clone), c, true);
}
}
}

pub fn draw_coaster(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut r: f32 = (0.72f32 * sz);
let mut c: i32 = self.wash(s, 0.65f32, 0.0f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l202: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (22i32))) { break 'l202; }
let mut a: f32 = ((((i) as f32) * TAU) / 22.0f32);
let mut b: f32 = (((((i).wrapping_add((1i32))) as f32) * TAU) / 22.0f32);
let _ = Emitter::band(out, a, b, (r - (0.1f32 * sz)), (r + (0.1f32 * sz)), Emitter::rail_y(a, sz), Emitter::rail_y(b, sz), M_RAILS, c, 1.0f32);
}
}
let mut front: f32 = Emitter::train_at(self.time.get());
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l203: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l203; }
let mut a: f32 = (front - (((k) as f32) * 0.42f32));
let mut slope: f32 = ((Emitter::rail_y((a + 0.05f32), sz) - Emitter::rail_y((a - 0.05f32), sz)) / (0.1f32 * r));
let mut b: Arr<f32> = Emitter::bend(Emitter::frame(Emitter::model((r * cos(a)), Emitter::rail_y(a, sz), (r * sin(a)), (-a), (((-math::atan2_f64(((slope) as f64), 1.0f64))) as f32), (0.0125f32 * sz)), (2i32)), 0.0f32, (-6.0f32), 0.0f32, 0.0f32, 0.0f32, 0.0f32);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 4.0f32, 0.0f32, (TAU / 4.0f32), 0.0f32, 0.0f32), (-10.0f32), (-8.0f32), (-1.0f32), 10.0f32, 8.0f32, 1.0f32, CART_FLOOR.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), (-9.0f32), 4.0f32, 0.0f32, 0.0f32, (TAU * 0.75f32), 0.0f32), (-8.0f32), (-9.0f32), (-1.0f32), 8.0f32, (-1.0f32), 1.0f32, CART_WALL.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 9.0f32, 4.0f32, 0.0f32, 0.0f32, (TAU / 4.0f32), 0.0f32), (-8.0f32), (-9.0f32), (-1.0f32), 8.0f32, (-1.0f32), 1.0f32, CART_WALL.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 4.0f32, (-7.0f32), 0.0f32, (TAU / 2.0f32), 0.0f32), (-8.0f32), (-9.0f32), (-1.0f32), 8.0f32, (-1.0f32), 1.0f32, CART_WALL.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 4.0f32, 7.0f32, 0.0f32, 0.0f32, 0.0f32), (-8.0f32), (-9.0f32), (-1.0f32), 8.0f32, (-1.0f32), 1.0f32, CART_WALL.with(Arr::clone), c, true);
}
}
}

pub fn draw_library(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut c: i32 = self.wash(s, 0.65f32, 0.0f32);
let mut up: f32 = Emitter::ease(self.still.get());
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l204: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !(((i < (10i32)) && (up > 0.02f32))) { break 'l204; }
let mut a: f32 = ((((i) as f32) * TAU) / 10.0f32);
let mut r: f32 = (0.72f32 * sz);
let mut half: f32 = ((0.095f32 * sz) * up);
let mut yaw: f32 = ((TAU / 4.0f32) - a);
let _ = Emitter::block(out, (r * cos(a)), half, (r * sin(a)), half, yaw, M_BOOKS, (M_BOOKS).wrapping_add((1i32)), c);
if ((i).wrapping_rem((5i32)) < (2i32)) {
let _ = Emitter::block(out, (r * cos(a)), (half * 3.0f32), (r * sin(a)), half, yaw, M_BOOKS, (M_BOOKS).wrapping_add((1i32)), c);
}
}
}
let mut tick: f32 = (self.time.get() * 20.0f32);
let mut b: Arr<f32> = Emitter::bend(Emitter::frame(Emitter::model(0.0f32, (2.12f32 + ((0.2f32 * sin((tick * 0.1f32))) * 0.1f32)), 0.0f32, (self.time.get() * 0.5f32), 0.0f32, (0.025f32 * sz)), (0i32)), 0.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32, ((TAU * 80.0f32) / 360.0f32));
let mut open: f32 = ((sin((tick * 0.02f32)) * 0.1f32) + 1.25f32);
let mut leaf: f32 = (((math::floor_f64((((self.time.get() / 2.4f32)) as f64))) as f32) + Emitter::ease(math::min_f32(1.0f32, (Emitter::frac((self.time.get() / 2.4f32)) * 2.0f32))));
let mut one: f32 = math::max_f32(0.0f32, math::min_f32(1.0f32, ((Emitter::frac((leaf + 0.25f32)) * 1.6f32) - 0.3f32)));
let mut two: f32 = math::max_f32(0.0f32, math::min_f32(1.0f32, ((Emitter::frac((leaf + 0.75f32)) * 1.6f32) - 0.3f32)));
let mut in_: f32 = sin(open);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 0.0f32, (-1.0f32), 0.0f32, ((TAU / 2.0f32) + open), 0.0f32), (-6.0f32), (-5.0f32), 0.0f32, 0.0f32, 5.0f32, 0.0f32, BOOK_LID_L.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 0.0f32, 1.0f32, 0.0f32, (-open), 0.0f32), 0.0f32, (-5.0f32), 0.0f32, 6.0f32, 5.0f32, 0.0f32, BOOK_LID_R.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 0.0f32, 0.0f32, 0.0f32, (TAU / 4.0f32), 0.0f32), (-1.0f32), (-5.0f32), 0.0f32, 1.0f32, 5.0f32, 0.0f32, BOOK_SEAM.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), in_, 0.0f32, 0.0f32, 0.0f32, open, 0.0f32), 0.0f32, (-4.0f32), (-0.99f32), 5.0f32, 4.0f32, 0.01f32, BOOK_PAGES_L.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), in_, 0.0f32, 0.0f32, 0.0f32, (-open), 0.0f32), 0.0f32, (-4.0f32), (-0.01f32), 5.0f32, 4.0f32, 0.99f32, BOOK_PAGES_R.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), in_, 0.0f32, 0.0f32, 0.0f32, (open - ((open * 2.0f32) * one)), 0.0f32), 0.0f32, (-4.0f32), 0.0f32, 5.0f32, 4.0f32, 0.0f32, BOOK_FLIP.with(Arr::clone), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), in_, 0.0f32, 0.0f32, 0.0f32, (open - ((open * 2.0f32) * two)), 0.0f32), 0.0f32, (-4.0f32), 0.0f32, 5.0f32, 4.0f32, 0.0f32, BOOK_FLIP.with(Arr::clone), c, true);
}

pub fn floating(&self, mut i: i32, mut n: i32, mut speed: f32, mut sz: f32) -> Arr<f32> {
let mut a: f32 = ((self.time.get() * speed) + ((((i) as f32) * TAU) / ((n) as f32)));
return Arr::of(vec![a, ((0.76f32 * sz) * cos(a)), ((1.08f32 + (0.27f32 * sin((((i) as f32) * 2.4f32)))) + (0.04f32 * sin(((self.time.get() * 1.6f32) + (((i) as f32) * 1.9f32))))), ((0.76f32 * sz) * sin(a))]);
}

pub fn draw_hearts(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut since: i32 = ((((self.clock.get() - self.hit_at.get()) * 20.0f32)) as i32);
let mut flash: bool = ((since < (20i32)) && (((((20i32)).wrapping_sub(since)).wrapping_div((3i32))).wrapping_rem((2i32)) == (1i32)));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l205: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (10i32))) { break 'l205; }
let mut a: f32 = (((TAU / 4.0f32) - ((((i) as f32) * TAU) / 10.0f32)) + (self.time.get() * 0.35f32));
let mut left: i32 = (self.health.get()).wrapping_sub((i).wrapping_mul((2i32)));
let mut before: i32 = (self.health_before.get()).wrapping_sub((i).wrapping_mul((2i32)));
let mut state: i32 = (if (left >= (2i32)) { (0i32) } else { (if (left == (1i32)) { (1i32) } else { (2i32) }) });
if flash {
{ state = (if (left >= (2i32)) { (3i32) } else { (if (left == (1i32)) { (if (before >= (2i32)) { (8i32) } else { (4i32) }) } else { (if (before >= (2i32)) { (6i32) } else { (if (before == (1i32)) { (7i32) } else { (5i32) }) }) }) }); };
}
let mut shake: f32 = (if (self.health.get() <= (4i32)) { ((if (Emitter::hash(((((self.clock.get() * 20.0f32)) as i32)).wrapping_rem((512i32)), ((70i32)).wrapping_add(i)) < 0.5f32) { 0.0f32 } else { 1.0f32 }) / 9.0f32) } else { 0.0f32 });
let mut half: f32 = (0.085f32 * sz);
let _ = self.show(s, out, ((0.68f32 * sz) * cos(a)), ((1.12f32 + (0.03f32 * sin((self.time.get() * 1.6f32)))) + ((shake * half) * 2.0f32)), ((0.68f32 * sz) * sin(a)), half, (A_HEART).wrapping_add(state), (((i) as f32) / 9.0f32), 0.0f32);
}
}
}

pub fn draw_bubbles(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut look: i32 = (if (s.color == (0i32)) { M_AIR } else { (M_AIR).wrapping_add((2i32)) });
let mut loose: f32 = (1.0f32 - Emitter::ease(self.dive.get()));
let mut n: i32 = math::max_i32((6i32), math::round_f32((16.0f32 * s.density)));
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l206: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !(((i < n) && (loose > 0.02f32))) { break 'l206; }
let mut w: f32 = ((self.time.get() / (2.0f32 + (0.9f32 * Emitter::hash(i, (61i32))))) + Emitter::hash(i, (62i32)));
let mut id: i32 = (i).wrapping_add(((((w) as i32)).wrapping_rem((512i32))).wrapping_mul((7i32)));
{ w = Emitter::frac(w); };
let mut a: f32 = ((((((i) as f32) + (0.7f32 * Emitter::hash(id, (63i32)))) * TAU) / ((n) as f32)) + (0.25f32 * sin(((self.time.get() * 1.4f32) + ((i) as f32)))));
let mut r: f32 = ((((0.55f32 + (0.22f32 * Emitter::hash(id, (64i32)))) + (0.12f32 * w)) + (0.03f32 * sin(((self.time.get() * 2.3f32) + (((i) as f32) * 1.7f32))))) * sz);
let mut y: f32 = ((0.1f32 + (0.5f32 * Emitter::hash(id, (65i32)))) + (1.35f32 * w));
let mut size: f32 = ((((0.045f32 + (0.06f32 * Emitter::hash(id, (66i32)))) * sz) * math::min_f32(1.0f32, (0.3f32 + (w * 6.0f32)))) * loose);
let _ = out.sprite((r * cos(a)), y, (r * sin(a)), size, self.paint(s, (16777215i32), Emitter::hash(i, (67i32)), Emitter::hash(i, (68i32))), 1.0f32, ((look).wrapping_add((if (w > 0.93f32) { (1i32) } else { (0i32) })) | FACING));
}
}
let mut whole: i32 = ((math::ceil_f64(((((((self.air.get() * 300.0f32) - 2.0f32) * 10.0f32) / 300.0f32)) as f64))) as i32);
let mut shown: i32 = ((math::ceil_f64((((self.air.get() * 10.0f32)) as f64))) as i32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l207: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !(((i < shown) && (loose < 0.98f32))) { break 'l207; }
let mut a: f32 = (((TAU / 4.0f32) - ((((i) as f32) * TAU) / 10.0f32)) + (self.time.get() * 0.35f32));
let _ = out.sprite(((0.68f32 * sz) * cos(a)), (1.12f32 + (0.03f32 * sin(((self.time.get() * 1.6f32) + ((i) as f32))))), ((0.68f32 * sz) * sin(a)), ((0.085f32 * sz) * (1.0f32 - loose)), self.paint(s, (16777215i32), (((i) as f32) / 9.0f32), (((i) as f32) / 10.0f32)), 1.0f32, ((look).wrapping_add((if (i < whole) { (0i32) } else { (1i32) })) | FACING));
}
}
}

pub fn draw_reef(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut up: f32 = Emitter::ease(self.still.get());
let mut c: i32 = self.wash(s, 0.65f32, 0.0f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l208: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !(((i < (9i32)) && (up > 0.02f32))) { break 'l208; }
let mut a: f32 = (((((i) as f32) * TAU) / 9.0f32) + (0.15f32 * Emitter::hash(i, (21i32))));
let mut r: f32 = ((0.68f32 + (0.1f32 * Emitter::hash(i, (22i32)))) * sz);
let mut x: f32 = (r * cos(a));
let mut z: f32 = (r * sin(a));
if ((i).wrapping_rem((3i32)) == (0i32)) {
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l209: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (3i32))) { break 'l209; }
let _ = Emitter::plant(out, x, (((0.2f32 * ((k) as f32)) * sz) * up), z, ((0.1f32 * sz) * up), a, (if (k < (2i32)) { M_KELP } else { (M_KELP).wrapping_add((1i32)) }), c);
}
}
} else {
let _ = Emitter::plant(out, x, 0.0f32, z, (((0.12f32 + (0.02f32 * Emitter::hash(i, (23i32)))) * sz) * up), (a + 0.4f32), (M_CORAL).wrapping_add(((i).wrapping_sub((i).wrapping_div((3i32)))).wrapping_rem((5i32))), c);
}
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l210: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l210; }
let mut dir: f32 = ((if (i < (4i32)) { (1i32) } else { (-1i32) }) as f32);
let mut row: f32 = ((if (i < (4i32)) { i } else { (i).wrapping_sub((4i32)) }) as f32);
let mut a: f32 = ((dir * ((self.time.get() * (if (i == (8i32)) { 1.3f32 } else { 0.8f32 })) - (row * 0.33f32))) + (if (i < (4i32)) { 0.0f32 } else { 2.0f32 }));
let mut r: f32 = ((0.62f32 + (0.07f32 * (((i).wrapping_rem((3i32))) as f32))) * sz);
let mut y: f32 = (((if (i < (4i32)) { 0.95f32 } else { (if (i == (8i32)) { 0.65f32 } else { 1.45f32 }) }) + (0.09f32 * ((((i).wrapping_mul((2i32))).wrapping_rem((3i32))) as f32))) + (0.08f32 * sin(((self.time.get() * 1.2f32) + (((i) as f32) * 0.8f32)))));
let mut swim: f32 = sin((0.6f32 * ((self.time.get() * 20.0f32) + (((i).wrapping_mul((9i32))) as f32))));
let mut m: Arr<f32> = Emitter::model((r * cos(a)), y, (r * sin(a)), ((if (dir > 0.0f32) { (-a) } else { ((TAU / 2.0f32) - a) }) + (0.075f32 * swim)), 0.0f32, ((if (i == (8i32)) { 0.028f32 } else { 0.022f32 }) * sz));
let mut clown: bool = ((i < (4i32)) || (i == (8i32)));
let mut b: Arr<f32> = Emitter::frame(m.clone(), (1i32));
let _ = Emitter::bone(out, b.clone(), (-1.0f32), (-1.5f32), (-3.0f32), 1.0f32, 1.5f32, 3.0f32, (if clown { FISH_BODY_0.with(Arr::clone) } else { FISH_BODY_1.with(Arr::clone) }), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, 0.0f32, 3.0f32, 0.0f32, ((-0.45f32) * swim), 0.0f32), 0.0f32, (-1.5f32), 0.0f32, 0.0f32, 1.5f32, 6.0f32, (if clown { FISH_TAIL_0.with(Arr::clone) } else { FISH_TAIL_1.with(Arr::clone) }), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), (-1.0f32), 0.5f32, 0.0f32, 0.0f32, (TAU / 8.0f32), 0.0f32), (-2.0f32), (-1.0f32), 0.0f32, 0.0f32, 1.0f32, 0.0f32, (if clown { FISH_FIN_R_0.with(Arr::clone) } else { FISH_FIN_R_1.with(Arr::clone) }), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 1.0f32, 0.5f32, 0.0f32, 0.0f32, ((-TAU) / 8.0f32), 0.0f32), 0.0f32, (-1.0f32), 0.0f32, 2.0f32, 1.0f32, 0.0f32, (if clown { FISH_FIN_L_0.with(Arr::clone) } else { FISH_FIN_L_1.with(Arr::clone) }), c, true);
let _ = Emitter::bone(out, Emitter::bend(b.clone(), 0.0f32, (-1.5f32), (-3.0f32), 0.0f32, 0.0f32, 0.0f32), 0.0f32, (-3.0f32), 0.0f32, 0.0f32, 0.0f32, 6.0f32, (if clown { FISH_FIN_T_0.with(Arr::clone) } else { FISH_FIN_T_1.with(Arr::clone) }), c, true);
}
}
}

pub fn draw_blazes(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut c: i32 = self.wash(s, 0.65f32, 0.0f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l211: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (3i32))) { break 'l211; }
let mut f: Arr<f32> = self.floating(i, (3i32), 0.4f32, sz);
let mut b: Arr<f32> = Emitter::frame(Emitter::model(f.clone().get((1i32)), (f.clone().get((2i32)) + (0.12f32 * sz)), f.clone().get((3i32)), (((TAU / 4.0f32) - f.clone().get((0i32))) + (0.35f32 * sin(((self.time.get() * 0.9f32) + (((i) as f32) * 2.3f32))))), 0.0f32, (0.0205f32 * sz)), (1i32));
let _ = Emitter::bone(out, b.clone(), (-4.0f32), (-4.0f32), (-4.0f32), 4.0f32, 4.0f32, 4.0f32, BLAZE_HEAD.with(Arr::clone), c, true);
let mut age: f32 = ((self.time.get() * 20.0f32) + (((i).wrapping_mul((50i32))) as f32));
{
let mut k: i32 = (0i32);
let mut first__ = true;
'l212: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add(1i32); k = v__; };
}
first__ = false;
if !((k < (12i32))) { break 'l212; }
let mut ring: i32 = (k).wrapping_div((4i32));
let mut a: f32 = ((((((k).wrapping_rem((4i32))) as f32) * TAU) / 4.0f32) + (if (ring == (0i32)) { (((-age) * TAU) * 0.05f32) } else { (if (ring == (1i32)) { ((TAU / 8.0f32) + ((age * TAU) * 0.015f32)) } else { (0.47123894f32 - ((age * TAU) * 0.025f32)) }) }));
let mut r: f32 = ((if (ring == (0i32)) { (9i32) } else { (if (ring == (1i32)) { (7i32) } else { (5i32) }) }) as f32);
let mut y: f32 = (if (ring == (0i32)) { ((-2.0f32) + cos((((((k).wrapping_mul((2i32))) as f32) + age) * 0.25f32))) } else { (if (ring == (1i32)) { (2.0f32 + cos((((((k).wrapping_mul((2i32))) as f32) + age) * 0.25f32))) } else { (11.0f32 + cos((((((k) as f32) * 1.5f32) + age) * 0.5f32))) }) });
let _ = Emitter::bone(out, Emitter::bend(b.clone(), (cos(a) * r), y, (sin(a) * r), 0.0f32, 0.0f32, 0.0f32), 0.0f32, 0.0f32, 0.0f32, 2.0f32, 8.0f32, 2.0f32, BLAZE_ROD.with(Arr::clone), c, true);
}
}
}
}
}

pub fn draw_snowflakes(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut ice: i32 = self.paint(s, (12576511i32), 0.6f32, 0.0f32);
let mut white: i32 = mix(ice, (16777215i32), 0.7f32);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l213: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (5i32))) { break 'l213; }
let mut f: Arr<f32> = self.floating(i, (5i32), 0.35f32, sz);
let mut m: Arr<f32> = Emitter::model(f.clone().get((1i32)), f.clone().get((2i32)), f.clone().get((3i32)), (((TAU / 4.0f32) - f.clone().get((0i32))) + (0.8f32 * sin(((self.time.get() * 0.8f32) + (((i).wrapping_mul((2i32))) as f32))))), 0.0f32, ((if ((i).wrapping_rem((2i32)) == (0i32)) { 0.021f32 } else { 0.016f32 }) * sz));
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 6.5f32, 0.5f32, 0.5f32, BLOCK, white);
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 0.5f32, 6.5f32, 0.5f32, BLOCK, white);
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 1.5f32, 1.5f32, 0.7f32, BLOCK, ice);
{
let mut k: i32 = (-1i32);
let mut first__ = true;
'l214: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_add((2i32)); k = v__; };
}
first__ = false;
if !((k <= (1i32))) { break 'l214; }
let _ = Emitter::part(out, m.clone(), (((k) as f32) * 4.0f32), 0.0f32, 0.0f32, 0.5f32, 1.5f32, 0.6f32, BLOCK, ice);
let _ = Emitter::part(out, m.clone(), 0.0f32, (((k) as f32) * 4.0f32), 0.0f32, 1.5f32, 0.5f32, 0.6f32, BLOCK, ice);
{
let mut j: i32 = (-1i32);
let mut first__ = true;
'l215: loop {
if !first__ {
{ let o__ = j; let v__ = (o__).wrapping_add((2i32)); j = v__; };
}
first__ = false;
if !((j <= (1i32))) { break 'l215; }
let _ = Emitter::part(out, m.clone(), (((k) as f32) * 2.5f32), (((j) as f32) * 2.5f32), 0.0f32, 0.5f32, 0.5f32, 0.5f32, BLOCK, white);
let _ = Emitter::part(out, m.clone(), (((k) as f32) * 3.5f32), (((j) as f32) * 3.5f32), 0.0f32, 0.5f32, 0.5f32, 0.5f32, BLOCK, white);
}
}
}
}
}
}
}

pub fn draw_gems(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l216: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l216; }
let mut f: Arr<f32> = self.floating(i, (6i32), 0.4f32, sz);
let _ = Emitter::item(out, Emitter::frame(Emitter::model(f.clone().get((1i32)), f.clone().get((2i32)), f.clone().get((3i32)), ((self.time.get() * 1.1f32) + ((i) as f32)), 0.0f32, (0.0185f32 * sz)), (0i32)), (i).wrapping_rem((3i32)), (if (s.color == (0i32)) { (16777215i32) } else { self.wash(s, (0.5f32 + (0.15f32 * (((i).wrapping_rem((3i32))) as f32))), (((i) as f32) / 6.0f32)) }));
}
}
}

pub fn draw_wyrm(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut head: f32 = (self.time.get() * 1.5f32);
let mut dark: i32 = self.paint(s, (3877468i32), 1.0f32, 0.1f32);
let mut hide: i32 = (if (s.color == (0i32)) { (5914508i32) } else { mix(dark, (16777215i32), 0.15f32) });
let mut glow: i32 = self.paint(s, (15231999i32), 0.0f32, 0.4f32);
{
let mut k: i32 = (13i32);
let mut first__ = true;
'l217: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k >= (0i32))) { break 'l217; }
let mut a: f32 = ((head - 0.05f32) - (((k) as f32) * 0.18f32));
let mut r: f32 = ((0.64f32 + (0.02f32 * sin(((((k) as f32) * 0.9f32) - (self.time.get() * 4.0f32))))) * sz);
let mut slope: f32 = ((Emitter::wyrm_y((a + 0.05f32)) - Emitter::wyrm_y((a - 0.05f32))) / (0.1f32 * r));
let mut m: Arr<f32> = Emitter::model((r * cos(a)), Emitter::wyrm_y(a), (r * sin(a)), (-a), (((-math::atan2_f64(((slope) as f64), 1.0f64))) as f32), (0.0195f32 * sz));
if (k == (0i32)) {
let mut h: Arr<f32> = Emitter::model(m.clone().get((0i32)), m.clone().get((1i32)), m.clone().get((2i32)), m.clone().get((3i32)), m.clone().get((4i32)), (0.027f32 * sz));
let _ = Emitter::part(out, h.clone(), 0.0f32, 0.4f32, (-0.1f32), 3.2f32, 2.7f32, 2.9f32, M_SCALES, dark);
let _ = Emitter::mask(out, h.clone(), 0.0f32, 0.4f32, 0.0f32, 3.3f32, 2.8f32, 3.0f32, WYRM_SKULL.with(Arr::clone), hide, glow);
let _ = Emitter::part(out, h.clone(), 0.0f32, (-0.1f32), 5.4f32, 2.3f32, 1.3f32, 2.5f32, BLOCK, dark);
let _ = Emitter::mask(out, h.clone(), 0.0f32, (-0.1f32), 5.5f32, 2.4f32, 1.4f32, 2.6f32, WYRM_SNOUT.with(Arr::clone), hide, glow);
let mut open: f32 = (if (Emitter::frac((self.time.get() / 5.0f32)) < 0.24f32) { 0.6f32 } else { (0.16f32 + (0.08f32 * sin((self.time.get() * 3.0f32)))) });
let mut j: Arr<f32> = Emitter::at(h.clone(), 0.0f32, (-1.7f32), 2.4f32);
let mut jaw: Arr<f32> = Emitter::model(j.clone().get((0i32)), j.clone().get((1i32)), j.clone().get((2i32)), h.clone().get((3i32)), (h.clone().get((4i32)) + open), h.clone().get((5i32)));
let _ = Emitter::part(out, jaw.clone(), 0.0f32, (-0.7f32), 2.5f32, 2.0f32, 0.6f32, 2.4f32, BLOCK, dark);
let _ = Emitter::mask(out, jaw.clone(), 0.0f32, (-0.6f32), 2.6f32, 2.1f32, 0.7f32, 2.5f32, WYRM_JAW.with(Arr::clone), hide, glow);
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l218: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l218; }
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 1.4f32), 1.5f32, 7.1f32, 0.7f32, 0.5f32, 0.8f32, BLOCK, hide);
let _ = Emitter::mask(out, h.clone(), (((w) as f32) * 2.6f32), 2.0f32, 2.5f32, 1.2f32, 1.1f32, 1.2f32, (if (w > (0i32)) { WYRM_EYE.with(Arr::clone) } else { WYRM_EYE_L.with(Arr::clone) }), hide, glow);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.7f32), 3.4f32, 2.1f32, 1.3f32, 0.4f32, 1.9f32, BLOCK, dark);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 1.9f32), (-1.9f32), 7.1f32, 0.35f32, 0.8f32, 0.4f32, BLOCK, (15920378i32));
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.0f32), 3.9f32, (-1.6f32), 0.8f32, 0.8f32, 1.7f32, BLOCK, (13616861i32));
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.3f32), 4.7f32, (-4.2f32), 0.6f32, 0.6f32, 1.6f32, BLOCK, (13616861i32));
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.4f32), 5.8f32, (-6.0f32), 0.4f32, 0.8f32, 0.6f32, BLOCK, (15920378i32));
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 3.8f32), 0.2f32, (-2.4f32), 0.5f32, 0.5f32, 1.5f32, BLOCK, (13616861i32));
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 3.6f32), (-1.3f32), (-2.2f32), 0.4f32, 0.4f32, 1.2f32, BLOCK, (13616861i32));
}
}
continue 'l217;
}
let mut big: f32 = (if (k == (1i32)) { 1.7f32 } else { (if (k < (6i32)) { (2.7f32 - (0.1f32 * (((k).wrapping_sub((2i32))) as f32))) } else { math::max_f32(0.7f32, (2.4f32 - (0.23f32 * (((k).wrapping_sub((5i32))) as f32)))) }) });
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, big, big, 2.75f32, M_SCALES, (if ((k).wrapping_rem((2i32)) == (0i32)) { hide } else { mix(hide, dark, 0.45f32) }));
let _ = Emitter::part(out, m.clone(), 0.0f32, (big + 0.7f32), 0.0f32, 0.45f32, 0.8f32, 1.0f32, BLOCK, glow);
if (k == (3i32)) {
let mut beat: f32 = (0.35f32 + (0.6f32 * sin((self.time.get() * 6.5f32))));
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l219: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l219; }
let _ = Emitter::wing(out, m.clone(), 2.0f32, 1.6f32, 0.0f32, ((w) as f32), beat, 13.0f32, 13.0f32, M_BATWING, hide, 1.0f32);
}
}
} else {
if (k == (13i32)) {
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, (-3.6f32), 1.9f32, 0.4f32, 1.6f32, BLOCK, glow);
} else {
if ((k == (2i32)) || (k == (6i32))) {
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l220: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l220; }
let _ = Emitter::limb(out, m.clone(), (((w) as f32) * 2.4f32), (-1.4f32), 0.0f32, 0.7f32, 1.7f32, 0.7f32, (0.6f32 + (0.25f32 * sin(((self.time.get() * 5.0f32) + ((k) as f32))))), M_SCALES, dark);
}
}
}
}
}
}
}
}

pub fn draw_armory(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut v: f32 = (Emitter::frac((self.time.get() / 7.0f32)) * 7.0f32);
let mut star: f32 = (if (v < 5.0f32) { 0.0f32 } else { (if (v < 5.4f32) { Emitter::ease(((v - 5.0f32) / 0.4f32)) } else { (if (v < 6.6f32) { 1.0f32 } else { (1.0f32 - Emitter::ease(((v - 6.6f32) / 0.4f32))) }) }) });
let mut whirl: f32 = (if (v < 5.2f32) { 0.0f32 } else { (Emitter::ease(math::min_f32(1.0f32, ((v - 5.2f32) / 1.5f32))) * TAU) });
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l221: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (6i32))) { break 'l221; }
let mut a: f32 = (((self.time.get() * 0.55f32) + ((((i) as f32) * TAU) / 6.0f32)) + whirl);
let mut r: f32 = ((0.64f32 + (0.08f32 * star)) * sz);
let mut turn: f32 = (Emitter::frac((((self.time.get() / 7.0f32) * 1.4f32) - (((i) as f32) / 7.0f32))) * 5.0f32);
let mut flip: f32 = (if (((star > 0.0f32) || (turn >= 1.0f32)) || (v > 4.6f32)) { 0.0f32 } else { (Emitter::ease(turn) * TAU) });
let mut y: f32 = ((1.1f32 + (((1.0f32 - star) * 0.06f32) * sin(((self.time.get() * 2.0f32) + ((((i) as f32) * TAU) / 3.0f32))))) + (if (flip > 0.0f32) { (0.16f32 * Emitter::hop(turn)) } else { 0.0f32 }));
let mut m: Arr<f32> = Emitter::model((r * cos(a)), y, (r * sin(a)), ((TAU / 4.0f32) - a), ((((-star) * TAU) / 4.0f32) - flip), (0.0245f32 * sz));
let _ = Emitter::item(out, Emitter::bend(Emitter::frame(m.clone(), (0i32)), 0.0f32, (-3.0f32), 0.0f32, 0.0f32, 0.0f32, ((-TAU) * 0.375f32)), (6i32), self.wash(s, (((i) as f32) / 5.0f32), (((i) as f32) / 6.0f32)));
}
}
}

pub fn draw_monarchs(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l222: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (11i32))) { break 'l222; }
let mut dir: f32 = ((if ((i).wrapping_rem((2i32)) == (0i32)) { (1i32) } else { (-1i32) }) as f32);
let mut a: f32 = ((((dir * self.time.get()) * (0.55f32 + (0.2f32 * Emitter::hash(i, (41i32))))) + ((((i) as f32) * TAU) / 11.0f32)) + (0.3f32 * sin(((self.time.get() * 1.3f32) + (((i).wrapping_mul((2i32))) as f32)))));
let mut r: f32 = ((0.6f32 + (0.1f32 * sin(((self.time.get() * 0.9f32) + (((i) as f32) * 1.9f32))))) * sz);
let mut y: f32 = (((0.35f32 + (0.145f32 * ((i) as f32))) + (0.12f32 * sin(((self.time.get() * 1.6f32) + (((i) as f32) * 2.7f32))))) + (0.025f32 * sin(((self.time.get() * 11.0f32) + ((i) as f32)))));
let mut yaw: f32 = ((if (dir > 0.0f32) { (-a) } else { ((TAU / 2.0f32) - a) }) + (0.5f32 * sin(((self.time.get() * 1.9f32) + ((i) as f32)))));
let mut m: Arr<f32> = Emitter::model((r * cos(a)), y, (r * sin(a)), yaw, (-0.85f32), ((0.0185f32 + (0.006f32 * Emitter::hash(i, (42i32)))) * sz));
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 0.5f32, 0.55f32, 3.0f32, BLOCK, (2759704i32));
let mut beat: f32 = (if (sin(((self.time.get() * 1.1f32) + (((i) as f32) * 1.7f32))) > 0.55f32) { (0.35f32 + (0.1f32 * sin((self.time.get() * 5.0f32)))) } else { (0.45f32 + (0.8f32 * sin(((self.time.get() * 15.0f32) + (((i).wrapping_mul((2i32))) as f32))))) });
let mut c: i32 = self.paint(s, (if ((i).wrapping_rem((4i32)) == (3i32)) { (5089535i32) } else { (if ((i).wrapping_rem((4i32)) == (1i32)) { (16761402i32) } else { (16742940i32) }) }), (((i) as f32) / 10.0f32), (((i) as f32) / 11.0f32));
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l223: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l223; }
let _ = Emitter::part(out, m.clone(), (((w) as f32) * 0.6f32), 0.8f32, 3.6f32, 0.2f32, 0.2f32, 1.0f32, BLOCK, (2759704i32));
let _ = Emitter::wing(out, m.clone(), 0.3f32, 0.4f32, 0.0f32, ((w) as f32), beat, 7.0f32, 8.4f32, M_WING, c, 1.0f32);
}
}
}
}
}

pub fn coil(mut k: f32, mut at: f32, mut sz: f32) -> Arr<f32> {
let mut a: f32 = ((at * 0.95f32) - (k * 0.2f32));
return Arr::of(vec![a, ((0.67f32 + (0.035f32 * sin(((k * 0.62f32) - (at * 3.2f32))))) * sz), ((1.5f32 - (k * 0.041f32)) + (0.085f32 * sin(((k * 0.48f32) - (at * 2.6f32)))))]);
}

pub fn on_coil(mut k: f32, mut at: f32, mut sz: f32, mut unit: f32) -> Arr<f32> {
let mut c: Arr<f32> = Emitter::coil(k, at, sz);
let mut n: Arr<f32> = Emitter::coil((k - 0.5f32), at, sz);
let mut l: Arr<f32> = Emitter::coil((k + 0.5f32), at, sz);
let mut dx: f32 = ((n.clone().get((1i32)) * cos(n.clone().get((0i32)))) - (l.clone().get((1i32)) * cos(l.clone().get((0i32)))));
let mut dy: f32 = (n.clone().get((2i32)) - l.clone().get((2i32)));
let mut dz: f32 = ((n.clone().get((1i32)) * sin(n.clone().get((0i32)))) - (l.clone().get((1i32)) * sin(l.clone().get((0i32)))));
return Emitter::model((c.clone().get((1i32)) * cos(c.clone().get((0i32)))), c.clone().get((2i32)), (c.clone().get((1i32)) * sin(c.clone().get((0i32)))), ((math::atan2_f64(((dx) as f64), ((dz) as f64))) as f32), (((-math::atan2_f64(((dy) as f64), math::sqrt_f64(((((dx * dx) + (dz * dz))) as f64))))) as f32), unit);
}

pub fn draw_imperial(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut red: i32 = self.paint(s, (14168106i32), 0.9f32, 0.1f32);
let mut gold: i32 = (if (s.color == (0i32)) { (16762938i32) } else { mix(self.paint(s, (0i32), 0.0f32, 0.5f32), (16777215i32), 0.35f32) });
let mut dark: i32 = mix((0i32), red, 0.72f32);
let mut ivory: i32 = (16774102i32);
{
let mut k: i32 = (27i32);
let mut first__ = true;
'l224: loop {
if !first__ {
{ let o__ = k; let v__ = (o__).wrapping_sub(1i32); k = v__; };
}
first__ = false;
if !((k >= (1i32))) { break 'l224; }
let mut m: Arr<f32> = Emitter::on_coil(((k) as f32), self.time.get(), sz, (0.0185f32 * sz));
let mut big: f32 = (if (k < (3i32)) { 2.3f32 } else { (if (k < (17i32)) { 2.8f32 } else { (2.8f32 - (0.2f32 * (((k).wrapping_sub((16i32))) as f32))) }) });
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.35f32, 0.0f32, big, (big * 0.85f32), 3.9f32, M_SCALES, (if ((k).wrapping_rem((2i32)) == (0i32)) { red } else { mix(dark, red, 0.55f32) }));
let _ = Emitter::part(out, m.clone(), 0.0f32, ((-big) * 0.85f32), 0.0f32, (big * 0.72f32), (big * 0.32f32), 3.7f32, BLOCK, (if ((k).wrapping_rem((2i32)) == (0i32)) { gold } else { mix((0i32), gold, 0.84f32) }));
let _ = Emitter::part(out, m.clone(), 0.0f32, (big + 1.0f32), (-0.4f32), 0.5f32, 1.1f32, 1.7f32, BLOCK, gold);
if ((k == (6i32)) || (k == (16i32))) {
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l225: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l225; }
let mut swing: f32 = (0.75f32 + (0.35f32 * sin((((self.time.get() * 2.6f32) + ((k) as f32)) + ((w) as f32)))));
let _ = Emitter::limb(out, m.clone(), (((w) as f32) * 3.0f32), (-0.6f32), 0.0f32, 0.9f32, 2.1f32, 0.9f32, swing, M_SCALES, red);
let mut foot: Arr<f32> = Emitter::at(m.clone(), (((w) as f32) * 3.0f32), ((-0.6f32) - (4.4f32 * cos(swing))), ((-4.4f32) * sin(swing)));
let _ = Emitter::part(out, Emitter::model(foot.clone().get((0i32)), foot.clone().get((1i32)), foot.clone().get((2i32)), m.clone().get((3i32)), m.clone().get((4i32)), m.clone().get((5i32))), 0.0f32, 0.0f32, 0.6f32, 1.4f32, 0.6f32, 1.5f32, BLOCK, gold);
}
}
}
if (k == (27i32)) {
let mut wag: f32 = (0.3f32 * sin((self.time.get() * 3.4f32)));
let _ = Emitter::part(out, m.clone(), wag, 0.4f32, (-5.2f32), 0.7f32, 1.9f32, 2.0f32, BLOCK, gold);
let _ = Emitter::part(out, m.clone(), (wag * 3.0f32), 1.3f32, (-8.0f32), 0.5f32, 1.3f32, 1.6f32, BLOCK, mix(gold, (16777215i32), 0.35f32));
let _ = Emitter::part(out, m.clone(), (wag * 3.0f32), (-0.9f32), (-7.4f32), 0.5f32, 0.9f32, 1.4f32, BLOCK, mix(red, gold, 0.6f32));
}
}
}
let mut h: Arr<f32> = Emitter::on_coil((-0.5f32), self.time.get(), sz, (0.03f32 * sz));
{ let a__ = h.clone(); let i__ = (4i32); let o__ = a__.get(i__); let v__ = (o__ + (0.12f32 * sin((self.time.get() * 1.7f32)))); a__.set(i__, v__); };
let mut flame: i32 = mix(red, gold, 0.6f32);
let _ = Emitter::part(out, h.clone(), 0.0f32, 0.6f32, (-0.1f32), 3.3f32, 2.9f32, 2.9f32, M_SCALES, dark);
let _ = Emitter::mask(out, h.clone(), 0.0f32, 0.6f32, 0.0f32, 3.4f32, 3.0f32, 3.0f32, IMPERIAL_SKULL.with(Arr::clone), red, gold);
let _ = Emitter::part(out, h.clone(), 0.0f32, 0.1f32, 5.6f32, 2.4f32, 1.4f32, 2.7f32, BLOCK, dark);
let _ = Emitter::mask(out, h.clone(), 0.0f32, 0.1f32, 5.7f32, 2.5f32, 1.5f32, 2.8f32, IMPERIAL_SNOUT.with(Arr::clone), red, gold);
let mut j: Arr<f32> = Emitter::at(h.clone(), 0.0f32, (-1.7f32), 2.4f32);
let mut jaw: Arr<f32> = Emitter::model(j.clone().get((0i32)), j.clone().get((1i32)), j.clone().get((2i32)), h.clone().get((3i32)), ((h.clone().get((4i32)) + 0.34f32) + (0.14f32 * sin((self.time.get() * 2.1f32)))), h.clone().get((5i32)));
let _ = Emitter::part(out, jaw.clone(), 0.0f32, (-0.7f32), 2.7f32, 2.1f32, 0.6f32, 2.6f32, BLOCK, dark);
let _ = Emitter::mask(out, jaw.clone(), 0.0f32, (-0.6f32), 2.8f32, 2.2f32, 0.7f32, 2.7f32, IMPERIAL_JAW.with(Arr::clone), red, gold);
let _ = Emitter::part(out, jaw.clone(), 0.0f32, (-2.4f32), 4.2f32, 0.6f32, 1.4f32, 0.6f32, BLOCK, gold);
{
let mut w: i32 = (-1i32);
let mut first__ = true;
'l226: loop {
if !first__ {
{ let o__ = w; let v__ = (o__).wrapping_add((2i32)); w = v__; };
}
first__ = false;
if !((w <= (1i32))) { break 'l226; }
let _ = Emitter::part(out, jaw.clone(), (((w) as f32) * 1.4f32), (-1.9f32), 3.4f32, 0.5f32, 0.9f32, 0.6f32, BLOCK, flame);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 1.5f32), 1.8f32, 7.4f32, 0.8f32, 0.6f32, 0.9f32, BLOCK, gold);
let _ = Emitter::mask(out, h.clone(), (((w) as f32) * 2.7f32), 2.3f32, 2.5f32, 1.2f32, 1.2f32, 1.2f32, (if (w > (0i32)) { IMPERIAL_EYE.with(Arr::clone) } else { IMPERIAL_EYE_L.with(Arr::clone) }), red, gold);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.8f32), 3.8f32, 2.4f32, 1.4f32, 0.4f32, 1.7f32, BLOCK, gold);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 3.4f32), 4.5f32, 0.9f32, 0.7f32, 0.5f32, 1.1f32, BLOCK, flame);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.0f32), (-1.9f32), 7.5f32, 0.35f32, 0.9f32, 0.4f32, BLOCK, ivory);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 1.6f32), 4.9f32, (-0.8f32), 0.5f32, 1.5f32, 0.5f32, BLOCK, ivory);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.0f32), 6.4f32, (-2.2f32), 0.5f32, 0.5f32, 1.9f32, BLOCK, ivory);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.4f32), 7.5f32, (-4.0f32), 0.45f32, 1.3f32, 0.5f32, BLOCK, ivory);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 2.0f32), 7.5f32, (-1.2f32), 0.4f32, 0.9f32, 0.4f32, BLOCK, ivory);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 4.4f32), 2.4f32, (-0.9f32), 1.2f32, 0.6f32, 0.5f32, BLOCK, red);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 3.3f32), 2.4f32, (-3.4f32), 0.8f32, 1.2f32, 1.9f32, BLOCK, gold);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 3.8f32), 0.4f32, (-3.2f32), 0.7f32, 0.8f32, 2.4f32, BLOCK, flame);
let _ = Emitter::part(out, h.clone(), (((w) as f32) * 3.4f32), (-1.5f32), (-2.8f32), 0.7f32, 0.9f32, 1.9f32, BLOCK, gold);
{
let mut q: i32 = (0i32);
let mut first__ = true;
'l227: loop {
if !first__ {
{ let o__ = q; let v__ = (o__).wrapping_add(1i32); q = v__; };
}
first__ = false;
if !((q < (5i32))) { break 'l227; }
let mut wave: f32 = sin((((self.time.get() * 3.0f32) - (((q) as f32) * 0.8f32)) + ((w) as f32)));
let _ = Emitter::part(out, h.clone(), (((w) as f32) * (2.8f32 + (((q) as f32) * 0.8f32))), (0.5f32 + ((0.35f32 * ((q) as f32)) * wave)), (7.4f32 - (((q) as f32) * 1.6f32)), 0.28f32, 0.28f32, 1.0f32, BLOCK, gold);
}
}
}
}
let _ = Emitter::part(out, h.clone(), 0.0f32, 4.1f32, (-2.4f32), 1.2f32, 0.9f32, 1.9f32, BLOCK, gold);
let mut p: Arr<f32> = Emitter::coil(((-3.0f32) - (0.3f32 * sin((self.time.get() * 1.4f32)))), self.time.get(), sz);
let mut m: Arr<f32> = Emitter::model((p.clone().get((1i32)) * cos(p.clone().get((0i32)))), (p.clone().get((2i32)) + (0.05f32 * sz)), (p.clone().get((1i32)) * sin(p.clone().get((0i32)))), (self.time.get() * 1.6f32), 0.0f32, (0.018f32 * sz));
let mut pearl: i32 = (if (s.color == (0i32)) { (12580095i32) } else { mix(gold, (16777215i32), 0.6f32) });
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 2.6f32, 1.7f32, 1.7f32, BLOCK, pearl);
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 1.7f32, 2.6f32, 1.7f32, BLOCK, mix(pearl, (16777215i32), 0.5f32));
let _ = Emitter::part(out, m.clone(), 0.0f32, 0.0f32, 0.0f32, 1.7f32, 1.7f32, 2.6f32, BLOCK, pearl);
}

pub fn record_y(&self, mut i: i32) -> f32 {
let mut v: f32 = (Emitter::frac(((self.time.get() / 1.92f32) + (((i) as f32) / 4.0f32))) * 1.92f32);
return (((1.12f32 + (0.16f32 * sin((((((i) as f32) * TAU) / 4.0f32) + 0.6f32)))) + (0.04f32 * sin(((self.time.get() * 1.5f32) + (((i) as f32) * 1.9f32))))) + (if (v < 0.3f32) { (0.07f32 * Emitter::hop((v / 0.3f32))) } else { 0.0f32 }));
}

pub fn draw_jukebox(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut r: f32 = (0.78f32 * sz);
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l228: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (4i32))) { break 'l228; }
let mut a: f32 = ((self.time.get() * 0.45f32) + ((((i) as f32) * TAU) / 4.0f32));
let mut y: f32 = self.record_y(i);
if (i == (0i32)) {
let mut h: f32 = (0.125f32 * sz);
let _ = Emitter::box_(out, (r * cos(a)), y, (r * sin(a)), h, h, h, ((TAU / 4.0f32) - a), 0.0f32, M_JUKE, M_JUKE, M_JUKE, M_JUKE, (M_JUKE).wrapping_add((1i32)), (if (s.color == (0i32)) { (16777215i32) } else { self.wash(s, 0.3f32, 0.0f32) }), 1.0f32);
continue 'l228;
}
let _ = Emitter::item(out, Emitter::frame(Emitter::model((r * cos(a)), y, (r * sin(a)), (((TAU / 4.0f32) - a) + (0.7f32 * sin(((self.time.get() * 1.1f32) + (((i) as f32) * 2.0f32))))), 0.0f32, (0.02f32 * sz)), (0i32)), ((2i32)).wrapping_add(i), self.wash(s, (((i) as f32) / 3.0f32), (((i) as f32) / 3.0f32)));
}
}
}

pub fn draw_level_up(&self, mut s: Settings, mut out: &dyn Out) {
let mut sz: f32 = s.size;
let mut v: f32 = (Emitter::frac((self.time.get() / 6.0f32)) * 6.0f32);
if (v > 4.8f32) {
let mut u: f32 = ((v - 4.8f32) / 1.2f32);
{
let mut ring: i32 = (0i32);
let mut first__ = true;
'l229: loop {
if !first__ {
{ let o__ = ring; let v__ = (o__).wrapping_add(1i32); ring = v__; };
}
first__ = false;
if !((ring < (3i32))) { break 'l229; }
let mut w: f32 = ((u * 1.35f32) - (((ring) as f32) * 0.16f32));
if ((w <= 0.0f32) || (w >= 1.0f32)) {
continue 'l229;
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l230: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (14i32))) { break 'l230; }
let mut a: f32 = ((((((i) as f32) * TAU) / 14.0f32) + (((ring) as f32) * 0.22f32)) + (w * 1.4f32));
let mut r: f32 = ((0.6f32 + (0.1f32 * Emitter::hop(w))) * sz);
let _ = out.sprite((r * cos(a)), (0.4f32 + (1.6f32 * Emitter::ease(w))), (r * sin(a)), ((0.045f32 * sz) * math::min_f32(1.0f32, ((1.0f32 - w) * 3.0f32))), self.orb_color(s, (((i) as f32) / 14.0f32)), 1.0f32, ((M_ORB).wrapping_add(ring) | FACING));
}
}
}
}
}
{
let mut i: i32 = (0i32);
let mut first__ = true;
'l231: loop {
if !first__ {
{ let o__ = i; let v__ = (o__).wrapping_add(1i32); i = v__; };
}
first__ = false;
if !((i < (9i32))) { break 'l231; }
let mut a: f32 = ((self.time.get() * 0.9f32) + (((i) as f32) * 2.4f32));
let mut y: f32 = (0.35f32 + (1.35f32 * Emitter::frac(((self.time.get() * 0.11f32) + (((i) as f32) / 9.0f32)))));
let mut r: f32 = ((0.6f32 + (0.05f32 * sin(((self.time.get() * 2.0f32) + ((i) as f32))))) * sz);
let _ = out.sprite((r * cos(a)), y, (r * sin(a)), ((0.05f32 + (0.02f32 * Emitter::hash(i, (51i32)))) * sz), self.orb_color(s, (((i) as f32) / 9.0f32)), 1.0f32, ((M_ORB).wrapping_add((i).wrapping_rem((3i32))) | FACING));
}
}
}
}

pub fn preview_drop(mut kind: Kind) -> f32 {
return (if (kind == Kind::PYJAMA) { 0.35f32 } else { (if (kind == Kind::LIBRARY) { 0.25f32 } else { 0.0f32 }) });
}

pub fn cell_x(mut cell: i32) -> i32 {
let mut c: i32 = (cell & (65535i32));
if (c >= MINI_CELLS) {
return ((((c).wrapping_sub(MINI_CELLS)).wrapping_rem(MINI_COLUMNS)).wrapping_mul(MINI_STEP)).wrapping_add((1i32));
}
return (if (c >= PIXEL_CELLS) { ((((c).wrapping_sub(PIXEL_CELLS)).wrapping_rem((16i32))).wrapping_mul(PIXEL_CELL_SIZE)).wrapping_add(((PIXEL_CELL_SIZE).wrapping_sub(PIXEL_ART_SIZE)).wrapping_div((2i32))) } else { ((c).wrapping_rem(ATLAS_COLUMNS)).wrapping_mul(ATLAS_CELL) });
}

pub fn cell_y(mut cell: i32) -> i32 {
let mut c: i32 = (cell & (65535i32));
if (c >= MINI_CELLS) {
return ((MINI_TOP).wrapping_add((((c).wrapping_sub(MINI_CELLS)).wrapping_div(MINI_COLUMNS)).wrapping_mul(MINI_STEP))).wrapping_add((1i32));
}
return (if (c >= PIXEL_CELLS) { ((((c).wrapping_sub(PIXEL_CELLS)).wrapping_div((16i32))).wrapping_mul(PIXEL_CELL_SIZE)).wrapping_add(((PIXEL_CELL_SIZE).wrapping_sub(PIXEL_ART_SIZE)).wrapping_div((2i32))) } else { ((c).wrapping_div(ATLAS_COLUMNS)).wrapping_mul(ATLAS_CELL) });
}

pub fn cell_size(mut cell: i32) -> i32 {
let mut c: i32 = (cell & (65535i32));
return (if (c >= MINI_CELLS) { MINI_SIZE } else { (if (c >= PIXEL_CELLS) { PIXEL_ART_SIZE } else { ATLAS_CELL }) });
}

pub fn voxel(mut kind: Kind) -> bool {
return (match kind {
Kind::LUCKY | Kind::PAYDAY | Kind::COSMOS | Kind::RUNES | Kind::TOXIC | Kind::STACKER | Kind::SATELLITE | Kind::DOMINOES | Kind::ISLES => true,
Kind::BEES | Kind::COASTER | Kind::LIBRARY | Kind::HEARTS | Kind::BUBBLES | Kind::REEF | Kind::BLAZE | Kind::SNOWFLAKES | Kind::GEMS | Kind::WYRM | Kind::ARMORY | Kind::MONARCHS | Kind::IMPERIAL | Kind::JUKEBOX | Kind::LEVELUP | Kind::SAKURA | Kind::WILDFIRE | Kind::RIPTIDE | Kind::OVERGROWTH | Kind::VOLTAGE | Kind::SPIRITFIRE | Kind::CRESCENT | Kind::CYCLONE | Kind::SHADE | Kind::FROSTBITE | Kind::STARBURST | Kind::BLACKHOLE | Kind::PLANETS | Kind::NEBULA | Kind::NIGHTWING | Kind::JELLYFISH | Kind::UFO | Kind::GLITCH | Kind::GHOSTS | Kind::ARCADE | Kind::TEMPEST => true,
_ => false,
});
}

pub fn custom(mut rgb: i32) -> i32 {
return (CUSTOM | (rgb & (16777215i32)));
}

pub fn is_custom(mut color: i32) -> bool {
return ((color & CUSTOM) != (0i32));
}

pub fn rgb_of(mut color: i32) -> i32 {
if is_custom(color) {
return (color & (16777215i32));
}
return (if ((color >= (1i32)) && (color <= (9i32))) { PALETTE.with(Arr::clone).get((color).wrapping_sub((1i32))) } else { (-1i32) });
}

pub fn picture(mut s: Settings, mut n: i32) -> i32 {
return ((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add((if ((s.color == (0i32)) || (n >= A_STILL)) { n } else { (n).wrapping_add(A_TWIN) }));
}

pub fn dyes(mut s: Settings, mut n: i32) -> bool {
return ((s.color != (0i32)) && (n < A_STILL));
}

pub fn keeps(mut s: Settings, mut n: i32) -> i32 {
return (if (((s.color != (0i32)) && (n >= A_PART)) && (n < A_STILL)) { ((((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add(n)).wrapping_sub(A_PART)).wrapping_add(A_KEPT) } else { (-1i32) });
}

pub fn cell(mut shape: i32) -> i32 {
if ((shape & FRAME) != (0i32)) {
return ((MINI_CELLS).wrapping_add(ANIM_CELLS)).wrapping_add((shape).wrapping_shr(((18i32)) as u32));
}
if ((shape & (255i32)) >= MINI_SHAPES) {
return ((MINI_CELLS).wrapping_add((shape & (255i32)))).wrapping_sub(MINI_SHAPES);
}
let mut n: i32 = ((shape & (255i32))).wrapping_sub(PIXEL_SHAPES);
if (n >= (0i32)) {
return (PIXEL_CELLS).wrapping_add((if (n < (24i32)) { (((((12i32)).wrapping_add((n).wrapping_div((12i32)))).wrapping_mul((16i32))).wrapping_add((4i32))).wrapping_add((n).wrapping_rem((12i32))) } else { ((((14i32)).wrapping_add(((n).wrapping_sub((24i32))).wrapping_div((16i32)))).wrapping_mul((16i32))).wrapping_add(((n).wrapping_sub((24i32))).wrapping_rem((16i32))) }));
}
return (match (shape & (255i32)) {
STAR => (1i32),
HEART => (3i32),
LEAF => (4i32),
HALO => (6i32),
SMOKE => (7i32),
FEATHER => (24i32),
PETAL => (25i32),
SHARD => (26i32),
FLAME => (27i32),
SPARKLE => (28i32),
TAIJI => (31i32),
KOI => (32i32),
BLADE => (33i32),
LANTERN => (34i32),
GEAR => (35i32),
LILY => (36i32),
DIAL => (37i32),
PIXEL => (38i32),
SLASH => (39i32),
GHOST => (40i32),
BURST => (41i32),
CRACKS => (42i32),
TOMB => (43i32),
COIN => (44i32),
BIRD_WING => (45i32),
MOON => (46i32),
SNOOZE => (47i32),
_ => (0i32),
});
}

pub fn upright(mut shape: i32) -> bool {
return (((shape & FLAT) == (0i32)) && ((shape & (255i32)) != DISC));
}

pub fn flat(mut shape: i32) -> bool {
return (((shape & (UPRIGHT | FACING)) == (0i32)) && ((shape & (255i32)) != HEART));
}

pub fn facing(mut shape: i32) -> bool {
return ((shape & FACING) != (0i32));
}

pub fn defaults(mut kind: Kind) -> Arr<i32> {
return (match kind {
Kind::ORBIT => Arr::of(vec![(8177919i32), (11828479i32)]),
Kind::EMBER => Arr::of(vec![(16765803i32), (16730652i32)]),
Kind::FROST => Arr::of(vec![(14677247i32), (8177919i32)]),
Kind::VOID => Arr::of(vec![(8006655i32), (16735472i32)]),
Kind::STORM => Arr::of(vec![(16769357i32), (7333631i32)]),
Kind::MATRIX => Arr::of(vec![(14221280i32), (2086490i32)]),
Kind::INFERNO => Arr::of(vec![(16774064i32), (15217164i32)]),
Kind::BLOOM => Arr::of(vec![(10216299i32), (16752335i32)]),
Kind::HEART => Arr::of(vec![(16752335i32), (16723285i32)]),
Kind::AURORA => Arr::of(vec![(6094749i32), (11828479i32)]),
Kind::HOLOGRAM => Arr::of(vec![(4190463i32), (9067775i32)]),
Kind::FESTIVE => Arr::of(vec![(16726843i32), (3920239i32)]),
Kind::SERAPH => Arr::of(vec![(16774358i32), (16761405i32)]),
Kind::SAKURA => Arr::of(vec![(16770030i32), (16740264i32)]),
Kind::GALAXY => Arr::of(vec![(12904191i32), (10898943i32)]),
Kind::CRYSTAL => Arr::of(vec![(15983359i32), (9717759i32)]),
Kind::SOUL => Arr::of(vec![(14090233i32), (2077649i32)]),
Kind::BUTTERFLY => Arr::of(vec![(9435135i32), (11824383i32)]),
Kind::BASS => Arr::of(vec![(4190463i32), (16728024i32)]),
Kind::FIREWORK => Arr::of(vec![(16769402i32), (16731501i32)]),
Kind::DRAGON => Arr::of(vec![(16774886i32), (8019199i32)]),
Kind::RIBBON => Arr::of(vec![(16754406i32), (8097023i32)]),
Kind::RAIN => Arr::of(vec![(12575743i32), (6061311i32)]),
Kind::KOI => Arr::of(vec![(16742958i32), (16774378i32)]),
Kind::BLADES => Arr::of(vec![(15398655i32), (5941503i32)]),
Kind::LANTERN => Arr::of(vec![(16765562i32), (16742958i32)]),
Kind::CHRONO => Arr::of(vec![(16769955i32), (5101823i32)]),
Kind::PYJAMA => Arr::of(vec![(16771496i32), (8162559i32)]),
Kind::LUCKY => Arr::of(vec![(16765503i32), (13218047i32)]),
Kind::PAYDAY => Arr::of(vec![(10940058i32), (4177759i32)]),
Kind::COSMOS => Arr::of(vec![(16771496i32), (9206783i32)]),
Kind::RUNES => Arr::of(vec![(10288127i32), (13073919i32)]),
Kind::TOXIC => Arr::of(vec![(11992909i32), (4177710i32)]),
Kind::STACKER => Arr::of(vec![(3528434i32), (16240696i32)]),
Kind::SATELLITE => Arr::of(vec![(8381439i32), (3107801i32)]),
Kind::DOMINOES => Arr::of(vec![(3528434i32), (11561983i32)]),
Kind::ISLES => Arr::of(vec![(7127626i32), (4169274i32)]),
Kind::BEES => Arr::of(vec![(16765503i32), (15763996i32)]),
Kind::COASTER => Arr::of(vec![(16765503i32), (11039806i32)]),
Kind::LIBRARY => Arr::of(vec![(14264063i32), (8011714i32)]),
Kind::HEARTS => Arr::of(vec![(16716563i32), (16763080i32)]),
Kind::BUBBLES => Arr::of(vec![(38143i32), (5683455i32)]),
Kind::REEF => Arr::of(vec![(9433343i32), (3111897i32)]),
Kind::BLAZE => Arr::of(vec![(16760878i32), (16738846i32)]),
Kind::SNOWFLAKES => Arr::of(vec![(16777215i32), (11064575i32)]),
Kind::GEMS => Arr::of(vec![(5235676i32), (11824117i32)]),
Kind::WYRM => Arr::of(vec![(15231999i32), (5914508i32)]),
Kind::ARMORY => Arr::of(vec![(15001840i32), (9213091i32)]),
Kind::MONARCHS => Arr::of(vec![(16761402i32), (16734748i32)]),
Kind::IMPERIAL => Arr::of(vec![(16762938i32), (14168106i32)]),
Kind::JUKEBOX => Arr::of(vec![(16747216i32), (8019199i32)]),
Kind::LEVELUP => Arr::of(vec![(15267130i32), (5228842i32)]),
Kind::WILDFIRE => Arr::of(vec![(16758058i32), (15884826i32)]),
Kind::RIPTIDE => Arr::of(vec![(8377599i32), (2060246i32)]),
Kind::OVERGROWTH => Arr::of(vec![(9429071i32), (16740264i32)]),
Kind::VOLTAGE => Arr::of(vec![(16777184i32), (16765471i32)]),
Kind::SPIRITFIRE => Arr::of(vec![(15138303i32), (2066162i32)]),
Kind::CRESCENT => Arr::of(vec![(16743046i32), (14688316i32)]),
Kind::CYCLONE => Arr::of(vec![(16777215i32), (9417932i32)]),
Kind::SHADE => Arr::of(vec![(12618751i32), (8011744i32)]),
Kind::FROSTBITE => Arr::of(vec![(13234687i32), (3047364i32)]),
Kind::STARBURST => Arr::of(vec![(16765471i32), (16735408i32)]),
Kind::BLACKHOLE => Arr::of(vec![(16751336i32), (9052872i32)]),
Kind::PLANETS => Arr::of(vec![(4167412i32), (15233082i32)]),
Kind::NEBULA => Arr::of(vec![(7319807i32), (16739024i32)]),
Kind::NIGHTWING => Arr::of(vec![(12885247i32), (7618756i32)]),
Kind::JELLYFISH => Arr::of(vec![(16747744i32), (4835568i32)]),
Kind::UFO => Arr::of(vec![(6094746i32), (12174042i32)]),
Kind::GLITCH => Arr::of(vec![(1632496i32), (16719984i32)]),
Kind::GHOSTS => Arr::of(vec![(9403647i32), (16054015i32)]),
Kind::ARCADE => Arr::of(vec![(6094698i32), (16732112i32)]),
Kind::TEMPEST => Arr::of(vec![(10003652i32), (5217520i32)]),
});
}

pub fn color_5_ksfff(mut kind: Kind, mut s: Settings, mut f: f32, mut hue_seed: f32, mut time: f32) -> i32 {
return color_5_isfff(defaults(kind), s, f, hue_seed, time);
}

pub fn color_5_isfff(mut defaults: Arr<i32>, mut s: Settings, mut f: f32, mut hue_seed: f32, mut time: f32) -> i32 {
if (s.color == RAINBOW) {
return hsv((((hue_seed * 0.37f32) + (time * 0.08f32)) % 1.0f32), 0.75f32, 1.0f32);
}
if is_custom(s.color) {
let mut base: i32 = (s.color & (16777215i32));
return mix(base, mix(base, (16777215i32), 0.45f32), (1.0f32 - f));
}
if (s.color > (0i32)) {
let mut base: i32 = PALETTE.with(Arr::clone).get((s.color).wrapping_sub((1i32)));
return mix(base, mix(base, (16777215i32), 0.45f32), (1.0f32 - f));
}
return mix(defaults.clone().get((0i32)), defaults.clone().get((1i32)), f);
}

pub fn mix(mut a: i32, mut b: i32, mut t: f32) -> i32 {
{ t = math::max_f32(0.0f32, math::min_f32(1.0f32, t)); };
let mut r: i32 = math::round_f32(((((((a).wrapping_shr(((16i32)) as u32) & (255i32))) as f32) * (1.0f32 - t)) + (((((b).wrapping_shr(((16i32)) as u32) & (255i32))) as f32) * t)));
let mut g: i32 = math::round_f32(((((((a).wrapping_shr(((8i32)) as u32) & (255i32))) as f32) * (1.0f32 - t)) + (((((b).wrapping_shr(((8i32)) as u32) & (255i32))) as f32) * t)));
let mut bl: i32 = math::round_f32((((((a & (255i32))) as f32) * (1.0f32 - t)) + ((((b & (255i32))) as f32) * t)));
return (((r).wrapping_shl(((16i32)) as u32) | (g).wrapping_shl(((8i32)) as u32)) | bl);
}

pub fn hsv(mut h: f32, mut s: f32, mut v: f32) -> i32 {
let mut c: f32 = (v * s);
let mut x: f32 = (c * (1.0f32 - math::abs_f32((((h * 6.0f32) % 2.0f32) - 1.0f32))));
let mut m: f32 = (v - c);
let mut r: f32;
let mut g: f32;
let mut b: f32;
let mut sector: i32 = ((((h * 6.0f32)) as i32)).wrapping_rem((6i32));
's232: {
match sector {
(0i32) => {
{ r = c; };
{ g = x; };
{ b = 0.0f32; };
}
(1i32) => {
{ r = x; };
{ g = c; };
{ b = 0.0f32; };
}
(2i32) => {
{ r = 0.0f32; };
{ g = c; };
{ b = x; };
}
(3i32) => {
{ r = 0.0f32; };
{ g = x; };
{ b = c; };
}
(4i32) => {
{ r = x; };
{ g = 0.0f32; };
{ b = c; };
}
_ => {
{ r = c; };
{ g = 0.0f32; };
{ b = x; };
}
}
}
return (((math::round_f32(((r + m) * 255.0f32))).wrapping_shl(((16i32)) as u32) | (math::round_f32(((g + m) * 255.0f32))).wrapping_shl(((8i32)) as u32)) | math::round_f32(((b + m) * 255.0f32)));
}

pub fn accent(mut kind: Kind, mut s: Settings) -> i32 {
return color_5_ksfff(kind, s, 0.3f32, 0.0f32, 0.0f32);
}

pub fn sin(mut a: f32) -> f32 {
return ((math::sin_f64(((a) as f64))) as f32);
}

pub fn cos(mut a: f32) -> f32 {
return ((math::cos_f64(((a) as f64))) as f32);
}

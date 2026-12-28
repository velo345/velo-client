package net.veloclient.velo.client.cosmetics.aura;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The auras' animations - plain Java (no Minecraft classes), so the launcher compiles the same
 * file for its previews (see the launcher's bundleAuraEffects task).
 *
 * <p>An {@link Emitter} per player keeps the state: particles live in <b>world</b> space (so they're
 * left behind when you move, like Lunar's), while rings, halos and arcs are drawn around the player.
 * Everything comes out as glowing {@link Out#sprite sprites} and {@link Out#beam beams} relative to
 * the player's feet (y up, world axes, blocks) - the game turns them into additive quads, the
 * launcher into soft dots on a canvas.
 */
public final class AuraEffects {

	public enum Kind {
		/** Three tilted rings of stars circling you, each with a comet tail. */
		ORBIT,
		/** Embers spiralling up from your feet in a double helix. */
		EMBER,
		/** A crown of ice above your head and snow falling around you. */
		FROST,
		/** A pulsing rune circle at your feet pulling wisps in. */
		VOID,
		/** Lightning arcs crackling around your body, throwing sparks. */
		STORM,
		/** Green code raining down a cylinder of light around you. */
		MATRIX,
		/** A roaring column of fire. */
		INFERNO,
		/** Vines growing up around you, leafing out and flowering, with fireflies. */
		BLOOM,
		/** A ring of hearts pulsing to a heartbeat, more floating up. */
		HEART,
		/** Northern-lights curtains waving around you. */
		AURORA,
		/** A hologram: a hexagon plate under you, scan rings sweeping up your body, data glyphs orbiting, bits of light rising. */
		HOLOGRAM,
		/** Christmas: a garland of lights spiralling up around you, baubles circling, a star above and snow drifting down. */
		FESTIVE,
		/** A halo above your head, light falling around you and feathers drifting down, rocking as they fall. */
		SERAPH,
		/** Cherry-blossom petals whirling up around you in a spiral of wind, blossoms circling your feet. */
		SAKURA,
		/** A spiral galaxy turning at your feet, nebula clouds in its arms, star dust rising and shooting stars. */
		GALAXY,
		/** Amethyst crystals floating around you, turning and flashing, shedding sparkles over a ring of small crystals. */
		CRYSTAL,
		/** Soul flames circling like will-o'-wisps, trailing ghostly smoke, over a ring of small blue flames. */
		SOUL,
		/** Glowing butterflies fluttering around you, wings beating, dropping glitter. */
		BUTTERFLY,
		/** An equalizer ring bouncing to a beat, shockwaves across the ground on every kick. */
		BASS,
		/** Rockets launching around you and bursting overhead into crackling showers of sparks. */
		FIREWORK,
		/** Two dragons, yin and yang, chasing each other round you over a turning yin-yang, breathing sparks. */
		DRAGON,
		/** Silk ribbons of light twisting and rippling around you, shedding shimmering dust. */
		RIBBON,
		/** A little rain cloud over your head: rain, splashes at your feet, now and then a lightning bolt. */
		RAIN,
		/** A glowing pond at your feet: koi circling, lily pads drifting, ripples spreading. */
		KOI,
		/** Spectral swords hovering tip-down in a ring around you, one at a time diving into the ground. */
		BLADES,
		/** Paper sky lanterns rising around you from a ring of tea lights. */
		LANTERN,
		/** A clock dial at your feet with sweeping hands, gyroscope rings and turning gears. */
		CHRONO,
		/** Bedtime: a crescent moon rocking over your head, a ring of stars twinkling round it, sleepy Zzz floating up, little clouds at your feet. */
		PYJAMA,
		/** LuckySMP: lucky blocks circling you, solid voxel ones, each hopping now and then and throwing out gold coins and becoming the next tier. */
		LUCKY,
		/** Voxel: pixel banknotes fluttering down around you and a few winding round you. */
		PAYDAY,
		/** Voxel: a tilted band of tiny star cubes round your waist, comets with cube tails, a little cube moon. */
		COSMOS,
		/** Voxel: four runes circling you, motes streaming in, a rune circle lighting up at your feet. */
		RUNES,
		/** Voxel: little slime cubes hopping round you, squashing flat as they land in a splash of drops. */
		TOXIC,
		/** Voxel: pieces of four blocks winding round you, turning in quarter steps, coming apart and snapping together. */
		STACKER,
		/** Voxel: a little satellite - a body and two solar panels - circling you on a tilted orbit, a dotted trail behind it. */
		SATELLITE,
		/** Voxel: a ring of dominoes round your feet toppling one after another, the wave running round, then standing up again behind it. */
		DOMINOES,
		/** Voxel: tiny floating islands with grass tops bobbing round your feet, one with a tree, crumbs falling. */
		ISLES,
		/** Voxel: striped bees round you, dipping down to a ring of flowers. */
		BEES,
		/** Voxel: a mine train on a loop of rails, up and down round your legs. */
		COASTER,
		/** Voxel: bookshelves round your feet, signs flying up into an open book over your head. */
		LIBRARY,
		/** Voxel: the ten hearts of the health bar round you, taking a hit and filling up again. */
		HEARTS,
		/** The bubbles of the breath bar rising round you and popping. */
		BUBBLES,
		/** Voxel: corals and kelp at your feet, shoals of pixel fish round you. */
		REEF,
		/** Voxel: three little blazes floating round you, rods turning. */
		BLAZE,
		/** Voxel: big pixel snowflakes turning round you in falling snow. */
		SNOWFLAKES,
		/** Voxel: diamonds, emeralds and amethysts floating round you. */
		GEMS,
		/** Voxel: a little block dragon winding round you, wings beating, breathing sparks. */
		WYRM,
		/** Voxel: six block swords hovering round you, flipping over, now and then whirling as a star. */
		ARMORY,
		/** Voxel: pixel butterflies fluttering round you both ways. */
		MONARCHS,
		/** Voxel: a long red and gold Chinese dragon coiled round you, chasing a pearl over little clouds. */
		IMPERIAL,
		/** Voxel: a jukebox and note blocks jumping to the beat between level bars. */
		JUKEBOX,
		/** Voxel: glowing orbs filling a bar round your feet, then a level-up burst. */
		LEVELUP,
		/** Frame-by-frame pixel art from here on: flames in a ring at the feet, more of them winding up the body. */
		WILDFIRE,
		/** Breakers rolling round the hips. */
		RIPTIDE,
		/** Two vines climbing the body, leafing out and flowering, then drawing back. */
		OVERGROWTH,
		/** Lightning jumping about the body. */
		VOLTAGE,
		/** Little blue flame spirits circling with a tail of sparks. */
		SPIRITFIRE,
		/** Three sword swings in a row. */
		CRESCENT,
		/** A funnel of drawn wind. */
		CYCLONE,
		/** Dark tentacles rising round the feet, eyes opening above them. */
		SHADE,
		/** Ice crystals growing and bursting. */
		FROSTBITE,
		/** Bursts of sparks popping all round. */
		STARBURST,
		/** Black holes with turning disks, pulling in loose pixels. */
		BLACKHOLE,
		/** Five little planets turning on their orbits, stars between them. */
		PLANETS,
		/** Spiral galaxies turning slowly, comets passing. */
		NEBULA,
		/** A flock of bats. */
		NIGHTWING,
		/** Jellyfish pulsing their way up, bubbles between them. */
		JELLYFISH,
		/** Flying saucers beaming up cows. */
		UFO,
		/** Skulls on a broken screen, popping in and out. */
		GLITCH,
		/** Little ghosts floating round, saying boo and falling apart. */
		GHOSTS,
		/** Critters marching round in steps, two ships circling below and shooting them down. */
		ARCADE,
		/** Thunderclouds raining round you, flashing now and then. */
		TEMPEST
	}

	/** Sprite shapes: a soft glowing ball, a four-pointed star, a flat glow on the ground plane, a heart, a leaf. */
	public static final int GLOW = 0;
	public static final int STAR = 1;
	public static final int DISC = 2;
	public static final int HEART = 3;
	public static final int LEAF = 4;
	/** More shapes: a thin ring, a smoke puff, a feather, a blossom petal, a crystal, a flame tongue (tip up), a lens sparkle. */
	public static final int HALO = 5;
	public static final int SMOKE = 6;
	public static final int FEATHER = 7;
	public static final int PETAL = 8;
	public static final int SHARD = 9;
	public static final int FLAME = 10;
	public static final int SPARKLE = 11;
	/** The yin-yang symbol (Spirit Dragons' ground). */
	public static final int TAIJI = 12;
	/** A koi seen from above (head up), a sword (tip up), a paper lantern, a gear, a lily pad, a clock dial. */
	public static final int KOI = 13;
	public static final int BLADE = 14;
	public static final int LANTERN = 15;
	public static final int GEAR = 16;
	public static final int LILY = 17;
	public static final int DIAL = 18;
	/** For the kill effects: a pixel, a crescent slash (bright edge up), a ghost, a starburst, ground cracks. */
	public static final int PIXEL = 19;
	public static final int SLASH = 20;
	public static final int GHOST = 21;
	public static final int BURST = 22;
	public static final int CRACKS = 23;
	/** A gravestone (R.I.P.) and a coin, for the kill effects. */
	public static final int TOMB = 24;
	public static final int COIN = 25;
	/** A great feathered wing (hinge on the left, leading edge up), for {@link Out#quad}. */
	public static final int BIRD_WING = 26;
	/**
	 * How far (blocks) a preview of {@code kind} is moved down so its top isn't cut off: previews frame about 2.2 blocks
	 * above the feet, and a few auras float higher (Pyjama's moon).
	 */
	public static float previewDrop(Kind kind) {
		return kind == Kind.PYJAMA ? 0.35f : kind == Kind.LIBRARY ? 0.25f : 0f;
	}

	/** A crescent moon (horns to the right) and a sleepy "Z", for Pyjama. */
	public static final int MOON = 27;
	public static final int SNOOZE = 28;
	/**
	 * The voxel auras' pixel-art sprites (tools/cosmetics/aura_pixel_art.py), in atlas order from {@link #PIXEL_SHAPES}:
	 * a block face and a pixel glint (both tinted), a banknote, a cash bundle's face, six
	 * runes (tinted), four rune block faces, a slime face, a drip and a puddle (tinted), the banknote again in grey (tinted).
	 */
	public static final int PIXEL_SHAPES = 40;
	public static final int BLOCK = 40;
	public static final int PSPARK = 41;
	public static final int BILL = 42;
	public static final int CASH_FACE = 43;
	public static final int RUNE = 47;
	public static final int RUNE_FACE = 53;
	public static final int SLIME_FACE = 57;
	public static final int DRIP = 58;
	public static final int SPLAT = 59;
	/** The banknote in grey, for a chosen colour. */
	public static final int BILL_TINT = 60;

	/** The block-model auras' small textures (tools/cosmetics/aura_mini_art.py): shapes from here on. */
	public static final int MINI_SHAPES = 100;
	// Faces of a box: front, right (low x), left, back, top, underside; -1 for none. ITEM_EDGES: (side << 15 | line << 10 | start << 5 | length, colour) ...
	// mini textures: written by aura_mini_art.py
	private static final int M_WHITE = 100;
	private static final int M_SCALES = 101;
	private static final int M_WING = 102;
	private static final int M_BATWING = 103;
	private static final int M_LUCKY = 104;
	private static final int M_BOOKS = 111;
	private static final int M_JUKE = 113;
	private static final int M_RAILS = 115;
	private static final int M_FLOWER = 116;
	private static final int M_CORAL = 121;
	private static final int M_KELP = 126;
	private static final int M_ITEM = 128;
	private static final int ITEMS = 7;
	private static final int M_AIR = 142;
	private static final int M_NOTE = 146;
	private static final int M_ORB = 147;
	private static final int M_SMOKE = 150;
	private static final int M_SGA = 158;
	private static final int M_BUBBLE = 164;
	private static final int M_NECTAR = 165;
	private static final int[] BLAZE_HEAD = {166, 167, 168, 169, 170, 171};
	private static final int[] BLAZE_ROD = {172, 173, 174, 175, 176, 177};
	private static final int[] BEE_BODY = {178, 179, 180, 181, 182, 183};
	private static final int[] BEE_STING = {-1, 184, 184, -1, -1, -1};
	private static final int[] BEE_FEELER = {-1, 185, 186, -1, -1, -1};
	private static final int[] BEE_WING_R = {-1, -1, -1, -1, 187, 188};
	private static final int[] BEE_WING_L = {-1, -1, -1, -1, 189, 190};
	private static final int[] BEE_LEGS_0 = {191, -1, -1, 191, -1, -1};
	private static final int[] BEE_LEGS_1 = {192, -1, -1, 192, -1, -1};
	private static final int[] BEE_LEGS_2 = {192, -1, -1, 192, -1, -1};
	private static final int[] CART_FLOOR = {193, 194, 194, 195, 196, 197};
	private static final int[] CART_WALL = {198, 199, 200, 201, 202, -1};
	private static final int[] BOOK_LID_L = {203, -1, -1, 204, -1, -1};
	private static final int[] BOOK_LID_R = {205, -1, -1, 206, -1, -1};
	private static final int[] BOOK_SEAM = {207, -1, -1, 208, -1, -1};
	private static final int[] BOOK_PAGES_L = {209, 210, 211, 212, 213, 213};
	private static final int[] BOOK_PAGES_R = {214, 210, 211, 215, 213, 213};
	private static final int[] BOOK_FLIP = {209, -1, -1, 212, -1, -1};
	private static final int[] FISH_BODY_0 = {216, 217, 218, 219, 220, 221};
	private static final int[] FISH_TAIL_0 = {-1, 222, 223, -1, -1, -1};
	private static final int[] FISH_FIN_R_0 = {224, -1, -1, 225, -1, -1};
	private static final int[] FISH_FIN_L_0 = {225, -1, -1, 224, -1, -1};
	private static final int[] FISH_FIN_T_0 = {-1, 226, 227, -1, -1, -1};
	private static final int[] FISH_BODY_1 = {228, 229, 230, 231, 232, 233};
	private static final int[] FISH_TAIL_1 = {-1, 234, 235, -1, -1, -1};
	private static final int[] FISH_FIN_R_1 = {236, -1, -1, 237, -1, -1};
	private static final int[] FISH_FIN_L_1 = {237, -1, -1, 236, -1, -1};
	private static final int[] FISH_FIN_T_1 = {-1, 238, 239, -1, -1, -1};
	private static final int[][] ITEM_DYED = {{24014446, 24014446, 24014446, 24014446, 22501207, 24014446, 22501207, 24014446, 22501207, 24014446, 22501207, 22501207, 22501207, 22501207, 22501207, 22501207, 24014446, 24014446, 22501207, 24014446, 22501207, 24014446, 22501207, 24014446, 24014446, 24014446, 22501207, 22501207, 22501207, 22501207, 22501207, 22501207}, {24935548, 24935548, 24935548, 24935548, 22567000, 24935548, 22567000, 24935548, 22567000, 24935548, 22567000, 24935548, 22567000, 22567000, 24935548, 24935548, 24935548, 24935548, 24935548, 24935548, 22567000, 24935548, 22567000, 24935548, 22567000, 22567000, 22567000, 22567000}, {26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 24146032, 24146032, 24146032, 24146032, 24146032, 24146032, 24146032, 24146032, 24146032, 26580373, 26580373, 26580373, 24146032, 26580373, 24146032, 26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 26580373, 24146032, 24146032, 24146032, 24146032, 24146032, 24146032, 26580373, 24146032}, {2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 1118481, 1118481, 1118481, 1118481, 1118481, 2171169, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169}, {2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 1118481, 1118481, 1118481, 1118481, 1118481, 2171169, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169}, {2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 2171169, 1118481, 1118481, 1118481, 1118481, 1118481, 2171169, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169, 1118481, 2171169}, {21185347, 21185347, 21185347, 21185347, 21185347, 21185347, 21185347, 21185347, 21185347, 21185347, 18290455, 4797973, 18290455, 4797973, 18290455, 21185347, 18290455, 18290455, 18290455, 18290455, 18290455, 21185347, 18290455, 18290455, 21185347, 18290455, 18290455, 2629131, 18290455, 2629131, 18290455, 18290455, 21185347, 18290455, 21185347, 4797973, 21185347, 4797973, 21185347, 21185347, 18290455, 21185347, 21185347, 18290455, 21185347, 21185347, 21185347, 21185347, 21185347, 18290455, 21185347, 2629131, 21185347, 2629131, 18290455, 18290455, 18290455, 18290455, 18290455, 18290455, 18290455, 18290455, 18290455, 18290455, 21185347, 18290455}};
	private static final int[][] ITEM_EDGES = {{2244, 1143418, 3233, 1143418, 3393, 1143418, 4225, 1143418, 4449, 1334867, 5217, 1143418, 5505, 1334867, 7233, 1143418, 7585, 1334867, 43073, 1143418, 43425, 1334867, 45153, 1334867, 45441, 1334867, 46209, 1334867, 46433, 1334867, 47270, 1334867, 67812, 1143418, 68770, 1143418, 68962, 1334867, 69761, 1143418, 70049, 1334867, 70753, 1143418, 71105, 1334867, 71745, 1143418, 107585, 1143418, 108641, 1143418, 108993, 1334867, 109697, 1334867, 109985, 1334867, 110754, 1334867, 110946, 1334867, 111844, 1334867}, {2244, 21248, 3233, 21248, 3393, 21248, 4225, 21248, 4449, 11520, 5217, 21248, 5505, 11520, 43105, 21248, 43393, 11520, 44161, 21248, 44385, 11520, 45217, 21248, 45377, 11520, 46276, 11520, 68774, 21248, 69761, 21248, 69985, 21248, 70753, 21248, 71041, 21248, 71745, 21248, 72097, 11520, 107585, 21248, 107937, 11520, 108641, 21248, 108929, 11520, 109697, 11520, 109921, 11520, 110758, 11520}, {2341, 7294891, 3329, 7294891, 4321, 7294891, 5313, 7294891, 6305, 7294891, 7297, 7294891, 8289, 7294891, 9281, 7294891, 39329, 5519754, 40321, 5519754, 41313, 5519754, 42305, 5519754, 43297, 5519754, 44289, 5519754, 45121, 5519754, 45281, 5519754, 46177, 5519754, 46273, 7294891, 47234, 7294891, 67873, 7294891, 67907, 5519754, 68865, 7294891, 69025, 5519754, 69857, 7294891, 70081, 7294891, 70849, 7294891, 71841, 7294891, 72833, 7294891, 73825, 7294891, 74817, 7294891, 103873, 7294891, 104865, 7294891, 105857, 5519754, 106849, 5519754, 107841, 5519754, 108833, 5519754, 109825, 5519754, 110817, 5519754, 111681, 7294891, 111716, 5519754}, {3237, 2171169, 4163, 2171169, 4419, 2171169, 5153, 2171169, 5537, 2171169, 6145, 2171169, 6593, 2171169, 41985, 2171169, 42433, 2171169, 43041, 1118481, 43425, 1118481, 44099, 1118481, 44355, 1118481, 45221, 1118481, 65732, 2171169, 66721, 2171169, 66881, 1118481, 67713, 2171169, 67937, 1118481, 70753, 2171169, 71041, 1118481, 107617, 2171169, 107905, 1118481, 110721, 2171169, 110945, 1118481, 111777, 2171169, 111937, 1118481, 112836, 2171169}, {3237, 2171169, 4163, 2171169, 4419, 2171169, 5153, 2171169, 5537, 2171169, 6145, 2171169, 6593, 2171169, 41985, 2171169, 42433, 2171169, 43041, 1118481, 43425, 1118481, 44099, 1118481, 44355, 1118481, 45221, 1118481, 65732, 2171169, 66721, 2171169, 66881, 1118481, 67713, 2171169, 67937, 1118481, 70753, 2171169, 71041, 1118481, 107617, 2171169, 107905, 1118481, 110721, 2171169, 110945, 1118481, 111777, 2171169, 111937, 1118481, 112836, 2171169}, {3237, 2171169, 4163, 2171169, 4419, 2171169, 5153, 2171169, 5537, 2171169, 6145, 2171169, 6593, 2171169, 41985, 2171169, 42433, 2171169, 43041, 1118481, 43425, 1118481, 44099, 1118481, 44355, 1118481, 45221, 1118481, 65732, 2171169, 66721, 2171169, 66881, 1118481, 67713, 2171169, 67937, 1118481, 70753, 2171169, 71041, 1118481, 107617, 2171169, 107905, 1118481, 110721, 2171169, 110945, 1118481, 111777, 2171169, 111937, 1118481, 112836, 2171169}, {419, 4473924, 1409, 4473924, 2401, 4473924, 3393, 4473924, 4385, 4473924, 5377, 4473924, 6210, 4473924, 6369, 4473924, 7297, 4473924, 7361, 4473924, 8353, 1579032, 11361, 4797973, 11521, 1579032, 12353, 4797973, 12577, 1579032, 13314, 4473924, 35297, 1579032, 36289, 1579032, 37281, 1579032, 38273, 1579032, 39265, 1579032, 40001, 4473924, 40257, 1579032, 41249, 1579032, 42081, 4473924, 42241, 1579032, 44193, 1579032, 45185, 2629131, 45250, 1579032, 46177, 2629131, 46338, 1579032, 48131, 1579032, 65954, 4473924, 66017, 1579032, 67778, 4473924, 67969, 4797973, 68866, 4473924, 68961, 4797973, 69953, 4473924, 71905, 4473924, 72065, 1579032, 72897, 4473924, 73889, 4473924, 74145, 1579032, 74881, 4473924, 75873, 4473924, 76865, 4473924, 77857, 4473924, 78849, 4473924, 100802, 1579032, 101569, 4473924, 101793, 2629131, 102625, 4473924, 102785, 2629131, 105793, 1579032, 106785, 1579032, 106849, 1579032, 107777, 1579032, 107906, 1579032, 108769, 1579032, 109761, 1579032, 110753, 1579032, 111745, 1579032, 112737, 1579032, 113665, 4473924, 113698, 1579032}};
	private static final int ANIM_CELLS = 140;
	public static final int A_FLAME = 0;
	public static final int A_DROP = 16;
	public static final int A_BOLT = 17;
	public static final int A_SPARK = 35;
	public static final int A_PUFF = 40;
	public static final int A_GUST = 44;
	public static final int A_TENDRIL = 68;
	public static final int A_EYES = 76;
	public static final int A_BURST = 79;
	public static final int A_PETAL = 100;
	public static final int A_BEAM = 101;
	public static final int K_PILLAR = 105;
	public static final int K_RAY = 115;
	public static final int K_PETAL = 117;
	public static final int K_LAVA = 120;
	public static final int K_SHELL = 122;
	public static final int A_WAVE = 132;
	public static final int A_PLANT = 148;
	public static final int A_WISP = 172;
	public static final int A_SLASH = 181;
	public static final int A_CRYSTAL = 229;
	public static final int A_HOLE = 237;
	public static final int A_GLOBE = 245;
	public static final int A_SPIRAL = 285;
	public static final int A_COMET = 293;
	public static final int A_BAT = 297;
	public static final int A_JELLY = 303;
	public static final int A_SAUCER = 311;
	public static final int A_GLITCH = 317;
	public static final int A_GHOST = 325;
	public static final int A_CRITTER = 338;
	public static final int A_SHIP = 348;
	public static final int A_HEART = 351;
	public static final int K_BOMB = 360;
	public static final int K_NUKE = 361;
	public static final int K_SKULL = 373;
	public static final int K_CHOMP = 376;
	public static final int K_SURF = 386;
	public static final int K_CUT = 396;
	public static final int K_CLASH = 401;
	public static final int K_HAMMER = 405;
	public static final int K_BONK = 410;
	public static final int K_STRIKE = 411;
	public static final int K_BOOM = 414;
	public static final int K_SCORE = 422;
	public static final int K_ANGEL = 423;
	public static final int K_GLINT = 427;
	public static final int K_SLASH = 431;
	public static final int K_SLOT = 435;
	public static final int K_JACKPOT = 438;
	public static final int K_SHARK = 439;
	public static final int K_SWORD = 444;
	public static final int K_VOLCANO = 445;
	public static final int K_TENTACLE = 451;
	public static final int A_VINE = 457;
	public static final int A_COW = 458;
	public static final int A_CLOUD = 459;
	public static final int K_DUST = 464;
	public static final int K_STAR = 469;
	public static final int K_KATANA = 470;
	public static final int K_REEL = 471;
	public static final int K_COIN = 475;
	public static final int K_ROCKET = 479;
	private static final int A_PART = 132;
	private static final int A_STILL = 457;
	private static final int A_TWIN = 480;
	private static final int A_KEPT = 937;
	private static final int[] IMPERIAL_SKULL = {1262, 1263, 1264, 1265, 1266, 1267, 1268, 1269, 1270, 1271, 1272, -1};
	private static final int[] IMPERIAL_SNOUT = {1273, 1274, 1275, 1276, 1277, 1278, 1279, 1280, 1281, 1282, 1283, -1};
	private static final int[] IMPERIAL_JAW = {1284, 1285, 1286, 1287, 1288, 1289, 1290, 1288, 1291, -1, -1, 1292};
	private static final int[] IMPERIAL_EYE = {-1, 1293, 1294, -1, 1295, 1296, -1, 1297, 1298, -1, 1299, -1};
	private static final int[] IMPERIAL_EYE_L = {-1, 1300, 1301, -1, 1295, 1296, -1, 1297, 1298, -1, 1299, -1};
	private static final int[] WYRM_SKULL = {1302, -1, 1264, 1303, -1, 1267, 1304, -1, 1270, 1305, -1, -1};
	private static final int[] WYRM_SNOUT = {1306, -1, 1275, 1307, -1, 1278, 1308, -1, 1281, 1309, -1, -1};
	private static final int[] WYRM_JAW = {1310, -1, 1286, 1311, -1, 1289, 1312, -1, 1291, -1, -1, 1292};
	private static final int[] WYRM_EYE = {1313, 1314, 1315, 1316, 1317, 1315, 1318, 1319, 1315, 1299, -1, -1};
	private static final int[] WYRM_EYE_L = {1320, 1321, 1315, 1316, 1317, 1315, 1318, 1319, 1315, 1299, -1, -1};
	private static final int[] DYED_PART = {-1, -1, 1494, -1, -1, -1, -1, -1, -1, -1, -1, 1472, -1, -1, -1, -1, 1467, 1468, 1469, 1470, 1471, 1489, 1490, 1491, 1492, 1493, -1, -1, 1529, 1531, 1533, 1535, 1537, 1539, 1541, 1530, 1532, 1534, 1536, 1538, 1540, 1542, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1495, 1496, 1497, 1498, 1499, 1500, 1501, 1502, 1503, 1504, 1505, 1506, 1462, 1463, 1464, -1, 1465, 1466, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1479, 1480, 1481, 1482, 1483, 1484, 1485, 1486, 1487, 1488, 1473, 1474, 1475, 1476, 1477, 1478, -1, -1, -1, -1, -1, -1, -1, 1507, 1508, 1509, 1510, 1511, 1512, 1513, 1514, 1515, 1516, 1517, 1518, 1519, 1520, 1521, 1522, 1523, 1524, 1525, 1526, 1515, 1516, 1527, 1528};
	private static final int[] KEPT_PART = {-1, -1, 1554, -1, -1, -1, -1, -1, -1, -1, -1, 1553, 12, 13, 14, 15, 1548, 1549, 1550, 1551, 1552, -1, -1, -1, -1, -1, 26, 27, 1575, 1577, 1579, 1581, 1581, 1581, 1583, 1576, 1578, 1580, 1582, 1582, 1582, 1584, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1555, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 1543, 1544, 1545, 81, 1546, 1547, 84, 85, 86, 87, 88, 89, 90, 91, 92, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 109, 110, 111, 112, 113, 114, 115, -1, 1556, 1557, 1558, 1559, 1559, 1560, 1561, 1562, 1563, -1, -1, 1564, 1565, 1566, 1567, 1568, -1, 1569, 1570, 1571, 1572, 1573, 1574};
	// mini textures end

	/** Added to a shape: only its ground-plane quad (a ring lying flat) / only its two upright quads (a flame standing up). */
	public static final int FLAT = 1 << 8;
	public static final int UPRIGHT = 1 << 9;
	/**
	 * Added to a shape: one upright quad turned to face whoever looks at it, instead of two crossed ones - for
	 * shapes with a front that must read the right way round (the moon, "Z"), which crossed quads show mirrored,
	 * doubled or edge-on depending on where you stand.
	 */
	public static final int FACING = 1 << 10;
	/** A shape that is one picture of an animation (tools/cosmetics/aura_anim_art.py): its number sits above this bit. */
	public static final int FRAME = 1 << 17;

	/** Atlas layout: {@link #ATLAS_COLUMNS} x {@link #ATLAS_ROWS} cells of {@link #ATLAS_CELL} pixels. */
	public static final int ATLAS_CELL = 256;
	public static final int ATLAS_COLUMNS = 8;
	public static final int ATLAS_ROWS = 16;

	/**
	 * Cells from here on are pixel-art sub-cells: the atlas as a 16 x 16 grid of {@link #PIXEL_CELL_SIZE} px squares,
	 * the art in the middle {@link #PIXEL_ART_SIZE} px of each (see {@link #cellX}).
	 */
	public static final int PIXEL_CELLS = 256;
	public static final int PIXEL_CELL_SIZE = 128;
	public static final int PIXEL_ART_SIZE = 112;
	/**
	 * Added to an {@link Out#quad} cell: the quad only shows from its front - the side its corners run anticlockwise on
	 * (top-left, bottom-left, bottom-right, top-right). Boxes are six of these, so their far sides never draw over the near ones.
	 */
	public static final int ONE_SIDED = 1 << 16;

	/** Cells from here on are the {@link #MINI_SHAPES} textures: {@link #MINI_SIZE} px each, {@link #MINI_STEP} px apart in the atlas' last row. */
	public static final int MINI_CELLS = 1024;
	public static final int MINI_STEP = 50;
	public static final int MINI_SIZE = 48;
	private static final int MINI_COLUMNS = 40;
	private static final int MINI_TOP = 2048;

	/** Left edge (atlas pixels) of what {@code cell} shows; {@link #cellY} its top, {@link #cellSize} its width and height. */
	public static int cellX(int cell) {
		int c = cell & 0xFFFF;
		if (c >= MINI_CELLS) {
			return (c - MINI_CELLS) % MINI_COLUMNS * MINI_STEP + 1;
		}
		return c >= PIXEL_CELLS ? ((c - PIXEL_CELLS) % 16) * PIXEL_CELL_SIZE + (PIXEL_CELL_SIZE - PIXEL_ART_SIZE) / 2 : (c % ATLAS_COLUMNS) * ATLAS_CELL;
	}

	public static int cellY(int cell) {
		int c = cell & 0xFFFF;
		if (c >= MINI_CELLS) {
			return MINI_TOP + (c - MINI_CELLS) / MINI_COLUMNS * MINI_STEP + 1;
		}
		return c >= PIXEL_CELLS ? ((c - PIXEL_CELLS) / 16) * PIXEL_CELL_SIZE + (PIXEL_CELL_SIZE - PIXEL_ART_SIZE) / 2 : (c / ATLAS_COLUMNS) * ATLAS_CELL;
	}

	public static int cellSize(int cell) {
		int c = cell & 0xFFFF;
		return c >= MINI_CELLS ? MINI_SIZE : c >= PIXEL_CELLS ? PIXEL_ART_SIZE : ATLAS_CELL;
	}

	/** The auras built from boxes and pixel art: their quads have to be drawn far to near, and the launcher's cards show them closer up. */
	public static boolean voxel(Kind kind) {
		return switch (kind) {
			case LUCKY, PAYDAY, COSMOS, RUNES, TOXIC, STACKER, SATELLITE, DOMINOES, ISLES -> true;
			case BEES, COASTER, LIBRARY, HEARTS, BUBBLES, REEF, BLAZE, SNOWFLAKES, GEMS, WYRM, ARMORY, MONARCHS, IMPERIAL, JUKEBOX, LEVELUP, SAKURA,
						WILDFIRE, RIPTIDE, OVERGROWTH, VOLTAGE, SPIRITFIRE, CRESCENT, CYCLONE, SHADE, FROSTBITE, STARBURST,
						BLACKHOLE, PLANETS, NEBULA, NIGHTWING, JELLYFISH, UFO, GLITCH, GHOSTS, ARCADE, TEMPEST -> true;
			default -> false;
		};
	}

	/** Atlas cells (8 x 8 grid, see tools/cosmetics/make_aura_atlas.py) for {@link Out#panel}. */
	public static final int CELL_CURTAIN = 5;
	public static final int CELL_GLYPH = 8;
	/** A butterfly wing (hinge on the left edge, front at the top) and a silk band's profile, for {@link Out#quad}. */
	public static final int CELL_WING = 29;
	public static final int CELL_RIBBON = 30;
	/** The code-rain glyphs, in atlas order from {@link #CELL_GLYPH} (drawn mirrored there). */
	public static final String GLYPHS = "0123457ｱｶｻﾀﾅﾊﾏﾗﾜ";

	/** Colour choices: 0 = the aura's own colours, then these, then rainbow. */
	public static final int[] PALETTE = {0xFF4D4D, 0xFF8A1F, 0xFFD84D, 0x5CFF7A, 0x3FF0FF, 0x4D7CFF, 0xA65CFF, 0xFF4FD8, 0xF4F6FF};
	public static final String[] PALETTE_NAMES = {"Red", "Orange", "Gold", "Green", "Cyan", "Blue", "Purple", "Pink", "White"};
	public static final int RAINBOW = PALETTE.length + 1;
	/**
	 * A colour picked freely (2026-11-16): the RGB value with this bit set. Older clients clamp anything above
	 * {@link #RAINBOW} to 0, so they simply show the effect's own colours instead of breaking.
	 */
	public static final int CUSTOM = 0x1000000;

	public static int custom(int rgb) {
		return CUSTOM | (rgb & 0xFFFFFF);
	}

	public static boolean isCustom(int color) {
		return (color & CUSTOM) != 0;
	}

	/** The RGB a colour setting shows as (for swatches): the palette entry, the custom colour, or -1 for own/rainbow. */
	public static int rgbOf(int color) {
		if (isCustom(color)) {
			return color & 0xFFFFFF;
		}
		return color >= 1 && color <= PALETTE.length ? PALETTE[color - 1] : -1;
	}

	/**
	 * How an aura is worn: {@code size} (0.5-1.6), {@code speed} (0.25-2.5), {@code density} (0.25-2),
	 * {@code color} (0 = default, 1..9 = {@link #PALETTE}, {@link #RAINBOW}).
	 */
	/**
	 * How many of the loose particles to emit (1 = all): Cosmetics Quality's Lite version and "fewer for others" lower it
	 * for one draw. Unlike density it doesn't change an aura's shape (Celestial Orbit's stars per ring). Render thread.
	 */
	public static float particleScale = 1f;

	public record Settings(float size, float speed, float density, int color) {
		public static final Settings DEFAULT = new Settings(1f, 1f, 1f, 0);

		public Settings {
			size = clamp(size, 0.5f, 1.6f, 1f);
			speed = clamp(speed, 0.25f, 2.5f, 1f);
			density = clamp(density, 0.25f, 2f, 1f);
			color = isCustom(color) ? custom(color) : color < 0 || color > RAINBOW ? 0 : color;
		}

		private static float clamp(float v, float min, float max, float fallback) {
			return Float.isFinite(v) ? Math.max(min, Math.min(max, v)) : fallback;
		}

		/** "100;100;100;0" - percent and the colour index, network-safe. */
		public String encode() {
			return Math.round(size * 100) + ";" + Math.round(speed * 100) + ";" + Math.round(density * 100) + ";" + color;
		}

		public static Settings decode(String[] parts, int from) {
			try {
				return new Settings(Integer.parseInt(parts[from]) / 100f, Integer.parseInt(parts[from + 1]) / 100f,
						Integer.parseInt(parts[from + 2]) / 100f, Integer.parseInt(parts[from + 3]));
			} catch (RuntimeException e) {
				return DEFAULT;
			}
		}
	}

	/** Where the effects go. Positions are relative to the player's feet; colours are 0xRRGGBB. */
	public interface Out {
		void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape);

		void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha);

		/**
		 * A flat upright card {@code w} x {@code h} centred on (x, y, z), facing outwards along (nx, nz),
		 * showing atlas {@code cell} (a code glyph, a light curtain).
		 */
		void panel(float x, float y, float z, float w, float h, float nx, float nz, int cell, int rgb, float alpha);

		/**
		 * A sprite turned by {@code rot} radians within each of its quads (tumbling petals, rocking feathers). Lying flat,
		 * its top points along (-sin rot, -cos rot) in x/z - so rot = -a - pi/2 points it outwards at angle a.
		 */
		default void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape, float rot) {
			sprite(x, y, z, size, rgb, alpha, shape);
		}

		/**
		 * A free quad showing atlas {@code cell}: {@code c} holds four corners (x y z each) - top-left, bottom-left,
		 * bottom-right, top-right of the cell - so wings can beat and ribbons twist in any direction.
		 */
		default void quad(float[] c, int cell, int rgb, float alpha) {
			float x = (c[0] + c[3] + c[6] + c[9]) / 4;
			float y = (c[1] + c[4] + c[7] + c[10]) / 4;
			float z = (c[2] + c[5] + c[8] + c[11]) / 4;
			float size = (float) Math.sqrt((c[6] - c[0]) * (c[6] - c[0]) + (c[7] - c[1]) * (c[7] - c[1]) + (c[8] - c[2]) * (c[8] - c[2])) / 2;
			sprite(x, y, z, size, rgb, alpha * 0.6f, GLOW);
		}
	}

	/** {@code out} with everything moved up by {@code dy} (blocks). */
	static Out raised(Out out, float dy) {
		return new Out() {
			@Override
			public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape) {
				out.sprite(x, y + dy, z, size, rgb, alpha, shape);
			}

			@Override
			public void sprite(float x, float y, float z, float size, int rgb, float alpha, int shape, float rot) {
				out.sprite(x, y + dy, z, size, rgb, alpha, shape, rot);
			}

			@Override
			public void beam(float x1, float y1, float z1, float x2, float y2, float z2, float width, int rgb, float alpha) {
				out.beam(x1, y1 + dy, z1, x2, y2 + dy, z2, width, rgb, alpha);
			}

			@Override
			public void panel(float x, float y, float z, float w, float h, float nx, float nz, int cell, int rgb, float alpha) {
				out.panel(x, y + dy, z, w, h, nx, nz, cell, rgb, alpha);
			}

			@Override
			public void quad(float[] c, int cell, int rgb, float alpha) {
				float[] q = c.clone();
				for (int i = 1; i < q.length; i += 3) {
					q[i] += dy;
				}
				out.quad(q, cell, rgb, alpha);
			}
		};
	}

	/** The cell of drawn picture {@code n} (A_*, K_*); in a chosen colour that of its grey twin, unless it always keeps its own. */
	public static int picture(Settings s, int n) {
		return MINI_CELLS + ANIM_CELLS + (s.color() == 0 || n >= A_STILL ? n : n + A_TWIN);
	}

	/** Whether a chosen colour dyes picture {@code n} at all. */
	public static boolean dyes(Settings s, int n) {
		return s.color() != 0 && n < A_STILL;
	}

	/** The cell with what picture {@code n} keeps in a chosen colour (eyes, outlines), or -1. */
	public static int keeps(Settings s, int n) {
		return s.color() != 0 && n >= A_PART && n < A_STILL ? MINI_CELLS + ANIM_CELLS + n - A_PART + A_KEPT : -1;
	}

	/** The atlas cell a sprite shape (with or without {@link #FLAT} / {@link #UPRIGHT}) is drawn with. */
	public static int cell(int shape) {
		if ((shape & FRAME) != 0) {
			return MINI_CELLS + ANIM_CELLS + (shape >> 18);
		}
		if ((shape & 0xFF) >= MINI_SHAPES) {
			return MINI_CELLS + (shape & 0xFF) - MINI_SHAPES;
		}
		int n = (shape & 0xFF) - PIXEL_SHAPES;
		if (n >= 0) {
			// the free cells 50-63 as sub-cells: the right 12 of sub-rows 12-13, then sub-rows 14-15
			return PIXEL_CELLS + (n < 24 ? (12 + n / 12) * 16 + 4 + n % 12 : (14 + (n - 24) / 16) * 16 + (n - 24) % 16);
		}
		return switch (shape & 0xFF) {
			case STAR -> 1;
			case HEART -> 3;
			case LEAF -> 4;
			case HALO -> 6;
			case SMOKE -> 7;
			case FEATHER -> 24;
			case PETAL -> 25;
			case SHARD -> 26;
			case FLAME -> 27;
			case SPARKLE -> 28;
			case TAIJI -> 31;
			case KOI -> 32;
			case BLADE -> 33;
			case LANTERN -> 34;
			case GEAR -> 35;
			case LILY -> 36;
			case DIAL -> 37;
			case PIXEL -> 38;
			case SLASH -> 39;
			case GHOST -> 40;
			case BURST -> 41;
			case CRACKS -> 42;
			case TOMB -> 43;
			case COIN -> 44;
			case BIRD_WING -> 45;
			case MOON -> 46;
			case SNOOZE -> 47;
			default -> 0;
		};
	}

	/** Whether a sprite gets its two upright quads. */
	public static boolean upright(int shape) {
		return (shape & FLAT) == 0 && (shape & 0xFF) != DISC;
	}

	/** Whether a sprite gets its ground-plane quad (hearts only read upright). */
	public static boolean flat(int shape) {
		return (shape & (UPRIGHT | FACING)) == 0 && (shape & 0xFF) != HEART;
	}

	/** Whether a sprite is a single viewer-facing quad ({@link #FACING}). */
	public static boolean facing(int shape) {
		return (shape & FACING) != 0;
	}

	private AuraEffects() {
	}

	public static Kind kind(String id) {
		return switch (id) {
			case "orbit" -> Kind.ORBIT;
			case "ember" -> Kind.EMBER;
			case "frost" -> Kind.FROST;
			case "void" -> Kind.VOID;
			case "storm" -> Kind.STORM;
			case "matrix" -> Kind.MATRIX;
			case "inferno" -> Kind.INFERNO;
			case "bloom" -> Kind.BLOOM;
			case "heartbeat" -> Kind.HEART;
			case "aurora" -> Kind.AURORA;
			case "hologram" -> Kind.HOLOGRAM;
			case "festive" -> Kind.FESTIVE;
			case "seraph" -> Kind.SERAPH;
			case "sakura" -> Kind.SAKURA;
			case "galaxy" -> Kind.GALAXY;
			case "crystal" -> Kind.CRYSTAL;
			case "soul" -> Kind.SOUL;
			case "butterfly" -> Kind.BUTTERFLY;
			case "bass" -> Kind.BASS;
			case "firework" -> Kind.FIREWORK;
			case "dragon" -> Kind.DRAGON;
			case "ribbon" -> Kind.RIBBON;
			case "raincloud" -> Kind.RAIN;
			case "koi" -> Kind.KOI;
			case "blades" -> Kind.BLADES;
			case "lantern" -> Kind.LANTERN;
			case "chrono" -> Kind.CHRONO;
			case "pyjama" -> Kind.PYJAMA;
			case "lucky" -> Kind.LUCKY;
			case "payday" -> Kind.PAYDAY;
			case "cosmos" -> Kind.COSMOS;
			case "runes" -> Kind.RUNES;
			case "toxic" -> Kind.TOXIC;
			case "stacker" -> Kind.STACKER;
			case "satellite" -> Kind.SATELLITE;
			case "dominoes" -> Kind.DOMINOES;
			case "isles" -> Kind.ISLES;
			case "bees" -> Kind.BEES;
			case "coaster" -> Kind.COASTER;
			case "library" -> Kind.LIBRARY;
			case "hearts" -> Kind.HEARTS;
			case "bubbles" -> Kind.BUBBLES;
			case "reef" -> Kind.REEF;
			case "blaze" -> Kind.BLAZE;
			case "snowflakes" -> Kind.SNOWFLAKES;
			case "gems" -> Kind.GEMS;
			case "wyrm" -> Kind.WYRM;
			case "armory" -> Kind.ARMORY;
			case "monarchs" -> Kind.MONARCHS;
			case "imperial" -> Kind.IMPERIAL;
			case "jukebox" -> Kind.JUKEBOX;
			case "levelup" -> Kind.LEVELUP;
			case "wildfire" -> Kind.WILDFIRE;
			case "riptide" -> Kind.RIPTIDE;
			case "overgrowth" -> Kind.OVERGROWTH;
			case "voltage" -> Kind.VOLTAGE;
			case "spiritfire" -> Kind.SPIRITFIRE;
			case "crescent" -> Kind.CRESCENT;
			case "cyclone" -> Kind.CYCLONE;
			case "shade" -> Kind.SHADE;
			case "frostbite" -> Kind.FROSTBITE;
			case "starburst" -> Kind.STARBURST;
			case "blackhole" -> Kind.BLACKHOLE;
			case "planets" -> Kind.PLANETS;
			case "nebula" -> Kind.NEBULA;
			case "nightwing" -> Kind.NIGHTWING;
			case "jellyfish" -> Kind.JELLYFISH;
			case "ufo" -> Kind.UFO;
			case "glitch" -> Kind.GLITCH;
			case "ghosts" -> Kind.GHOSTS;
			case "arcade" -> Kind.ARCADE;
			case "tempest" -> Kind.TEMPEST;
			default -> null;
		};
	}

	// ---- Colour ----

	/** The aura's own two colours. */
	private static int[] defaults(Kind kind) {
		return switch (kind) {
			case ORBIT -> new int[] {0x7CC8FF, 0xB47CFF};
			case EMBER -> new int[] {0xFFD36B, 0xFF4A1C};
			case FROST -> new int[] {0xDFF4FF, 0x7CC8FF};
			case VOID -> new int[] {0x7A2BFF, 0xFF5CF0};
			case STORM -> new int[] {0xFFE14D, 0x6FE6FF};
			case MATRIX -> new int[] {0xD8FFE0, 0x1FD65A};
			case INFERNO -> new int[] {0xFFF3B0, 0xE8320C};
			case BLOOM -> new int[] {0x9BE36B, 0xFF9ECF};
			case HEART -> new int[] {0xFF9ECF, 0xFF2D55};
			case AURORA -> new int[] {0x5CFF9D, 0xB47CFF};
			case HOLOGRAM -> new int[] {0x3FF0FF, 0x8A5CFF};
			case FESTIVE -> new int[] {0xFF3B3B, 0x3BD16F};
			case SERAPH -> new int[] {0xFFF4D6, 0xFFC23D};
			case SAKURA -> new int[] {0xFFE3EE, 0xFF6FA8};
			case GALAXY -> new int[] {0xC4E6FF, 0xA64DFF};
			case CRYSTAL -> new int[] {0xF3E2FF, 0x9447FF};
			case SOUL -> new int[] {0xD6FFF9, 0x1FB3D1};
			case BUTTERFLY -> new int[] {0x8FF7FF, 0xB46CFF};
			case BASS -> new int[] {0x3FF0FF, 0xFF3FD8};
			case FIREWORK -> new int[] {0xFFE17A, 0xFF4D6D};
			case DRAGON -> new int[] {0xFFF6E6, 0x7A5CFF};
			case RIBBON -> new int[] {0xFFA6E6, 0x7B8CFF};
			case RAIN -> new int[] {0xBFE3FF, 0x5C7CFF};
			case KOI -> new int[] {0xFF7A2E, 0xFFF4EA};
			case BLADES -> new int[] {0xEAF6FF, 0x5AA8FF};
			case LANTERN -> new int[] {0xFFD27A, 0xFF7A2E};
			case CHRONO -> new int[] {0xFFE3A3, 0x4DD8FF};
			case PYJAMA -> new int[] {0xFFE9A8, 0x7C8CFF};
			case LUCKY -> new int[] {0xFFD23F, 0xC9B0FF};
			case PAYDAY -> new int[] {0xA6EE9A, 0x3FBF5F};
			case COSMOS -> new int[] {0xFFE9A8, 0x8C7BFF};
			case RUNES -> new int[] {0x9CFBFF, 0xC77DFF};
			case TOXIC -> new int[] {0xB6FF4D, 0x3FBF2E};
			case STACKER -> new int[] {0x35D6F2, 0xF7D038};
			case SATELLITE -> new int[] {0x7FE3FF, 0x2F6BD9};
			case DOMINOES -> new int[] {0x35D6F2, 0xB06BFF};
			case ISLES -> new int[] {0x6CC24A, 0x3F9E3A};
			case BEES -> new int[] {0xFFD23F, 0xF08A1C};
			case COASTER -> new int[] {0xFFD23F, 0xA8743E};
			case LIBRARY -> new int[] {0xD9A6FF, 0x7A3FC2};
			case HEARTS -> new int[] {0xFF1313, 0xFFC8C8};
			case BUBBLES -> new int[] {0x0094FF, 0x56B8FF};
			case REEF -> new int[] {0x8FF0FF, 0x2F7BD9};
			case BLAZE -> new int[] {0xFFC02E, 0xFF6A1E};
			case SNOWFLAKES -> new int[] {0xFFFFFF, 0xA8D4FF};
			case GEMS -> new int[] {0x4FE3DC, 0xB46BF5};
			case WYRM -> new int[] {0xE86BFF, 0x5A3F8C};
			case ARMORY -> new int[] {0xE4E8F0, 0x8C94A3};
			case MONARCHS -> new int[] {0xFFC23A, 0xFF5A1C};
			case IMPERIAL -> new int[] {0xFFC83A, 0xD8302A};
			case JUKEBOX -> new int[] {0xFF8AD0, 0x7A5CFF};
			case LEVELUP -> new int[] {0xE8F53A, 0x4FC92A};
			case WILDFIRE -> new int[] {0xFFB52A, 0xF2621A};
			case RIPTIDE -> new int[] {0x7FD4FF, 0x1F6FD6};
			case OVERGROWTH -> new int[] {0x8FE04F, 0xFF6FA8};
			case VOLTAGE -> new int[] {0xFFFFE0, 0xFFD21F};
			case SPIRITFIRE -> new int[] {0xE6FDFF, 0x1F86F2};
			case CRESCENT -> new int[] {0xFF7A86, 0xE0203C};
			case CYCLONE -> new int[] {0xFFFFFF, 0x8FB4CC};
			case SHADE -> new int[] {0xC08BFF, 0x7A3FE0};
			case FROSTBITE -> new int[] {0xC9F1FF, 0x2E7FC4};
			case STARBURST -> new int[] {0xFFD21F, 0xFF5CB0};
			case BLACKHOLE -> new int[] {0xFF9AE8, 0x8A22C8};
			case PLANETS -> new int[] {0x3F96F4, 0xE8703A};
			case NEBULA -> new int[] {0x6FB0FF, 0xFF6AD0};
			case NIGHTWING -> new int[] {0xC49CFF, 0x7440C4};
			case JELLYFISH -> new int[] {0xFF8CE0, 0x49C8F0};
			case UFO -> new int[] {0x5CFF9A, 0xB9C2DA};
			case GLITCH -> new int[] {0x18E8F0, 0xFF2070};
			case GHOSTS -> new int[] {0x8F7CFF, 0xF4F6FF};
			case ARCADE -> new int[] {0x5CFF6A, 0xFF4FD0};
			case TEMPEST -> new int[] {0x98A4C4, 0x4F9CF0};
		};
	}

	/** The aura's middle colour (RGB) for Velo Shaders' aura light, or -1 for an unknown id. */
	public static int glowColor(String auraId, Settings s, float time) {
		Kind k = auraId == null ? null : kind(auraId);
		return k == null ? -1 : color(k, s == null ? Settings.DEFAULT : s, 0.5f, 0.3f, time);
	}

	/** Colour at {@code f} (0..1) between the aura's two colours, or the chosen colour / rainbow. */
	private static int color(Kind kind, Settings s, float f, float hueSeed, float time) {
		return color(defaults(kind), s, f, hueSeed, time);
	}

	/**
	 * Colour at {@code f} (0..1) between an effect's own two colours {@code defaults}, or the chosen colour (lighter
	 * towards 0) / rainbow - for anything recolourable with {@link #PALETTE} (auras, kill effects).
	 */
	public static int color(int[] defaults, Settings s, float f, float hueSeed, float time) {
		if (s.color() == RAINBOW) {
			return hsv((hueSeed * 0.37f + time * 0.08f) % 1f, 0.75f, 1f);
		}
		if (isCustom(s.color())) {
			int base = s.color() & 0xFFFFFF;
			return mix(base, mix(base, 0xFFFFFF, 0.45f), 1 - f);
		}
		if (s.color() > 0) {
			int base = PALETTE[s.color() - 1];
			return mix(base, mix(base, 0xFFFFFF, 0.45f), 1 - f);
		}
		return mix(defaults[0], defaults[1], f);
	}

	public static int mix(int a, int b, float t) {
		t = Math.max(0, Math.min(1, t));
		int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
		int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return (r << 16) | (g << 8) | bl;
	}

	public static int hsv(float h, float s, float v) {
		float c = v * s;
		float x = c * (1 - Math.abs((h * 6) % 2 - 1));
		float m = v - c;
		float r;
		float g;
		float b;
		int sector = (int) (h * 6) % 6;
		switch (sector) {
			case 0 -> { r = c; g = x; b = 0; }
			case 1 -> { r = x; g = c; b = 0; }
			case 2 -> { r = 0; g = c; b = x; }
			case 3 -> { r = 0; g = x; b = c; }
			case 4 -> { r = x; g = 0; b = c; }
			default -> { r = c; g = 0; b = x; }
		}
		return (Math.round((r + m) * 255) << 16) | (Math.round((g + m) * 255) << 8) | Math.round((b + m) * 255);
	}

	/** The colour shown for an aura on cards (its first colour, or the chosen one). */
	public static int accent(Kind kind, Settings s) {
		return color(kind, s, 0.3f, 0, 0);
	}

	// ---- Emitter ----

	/** A particle in world space. */
	private static final class P {
		double x;
		double y;
		double z;
		float vx;
		float vy;
		float vz;
		float age;
		float life;
		float size;
		float seed;
		int shape;
		/** Turn in its own plane and how fast it changes (petals, feathers); a fixed colour (firework sparks). */
		float rot;
		float spin;
		int tint;
	}

	/** A lightning arc around the player (player space). */
	private static final class Arc {
		float a1;
		float h1;
		float a2;
		float h2;
		float age;
		float life;
		long seed;
	}

	private static final int MAX_PARTICLES = 340;
	private static final float TAU = (float) (Math.PI * 2);

	private static float sin(float a) {
		return (float) Math.sin(a);
	}

	private static float cos(float a) {
		return (float) Math.cos(a);
	}

	/** One player's aura: its time, particles and arcs. Not thread-safe - one thread renders it. */
	public static final class Emitter {
		private final Kind kind;
		private final List<P> particles = new ArrayList<>();
		private final List<Arc> arcs = new ArrayList<>();
		private final Random random = new Random();
		private float time;
		/** Where the ground is below the feet (blocks, 0 or less), NaN when there's none close - see {@link #ground(float)}. */
		private float ground;
		private float emitDebt;
		private float arcDebt;
		private int emitted;
		private long lastNanos;
		/** 1 while the player stands still, 0 while they move: what stands on the ground sinks away instead of sliding along. */
		private float still = 1f;
		private boolean placed;
		private double lastX;
		private double lastY;
		private double lastZ;
		/** Real seconds (not scaled by the speed setting): the health bar flashes at the game's pace. */
		private float clock;
		/** The wearer's health in half hearts of a ten-heart bar, what it was before the last hit, and when that was. */
		private int health = 20;
		private int healthBefore = 20;
		private float hitAt = -10f;
		/** The hurt time last seen, -1 before the first look at the wearer (whoever comes into view hurt doesn't flash). */
		private int lastHurt = -1;
		/** Air left, 0 to 1 (1 above water), and how far the bubbles have gathered into the breath bar. */
		private float air = 1f;
		private float dive;

		public Emitter(Kind kind) {
			this.kind = kind;
		}

		public Kind kind() {
			return kind;
		}

		/** Seconds since this emitter was last advanced (0 the first time, at most 0.1). Also stamps "now". */
		public float tick(long nanos) {
			float dt = lastNanos == 0 ? 0 : Math.min(0.1f, Math.max(0, (nanos - lastNanos) / 1e9f));
			lastNanos = nanos;
			return dt;
		}

		public long lastNanos() {
			return lastNanos;
		}

		/**
		 * The ground under the player, relative to their feet (0 standing, -3 three blocks up in the air), NaN when
		 * there's no ground close below. Things lying on the ground (the yin-yang, the koi pond) are drawn there - not
		 * at the feet, where they'd float in the air or lie on top of whoever is below.
		 */
		public void ground(float relative) {
			ground = relative;
		}

		/**
		 * How the wearer is doing, for the auras showing it (HEARTS, BUBBLES): health and its maximum, the hurt time (ticks,
		 * jumps up with every hit) and the air left of the most they can hold. Never called in a preview: full and dry.
		 */
		public void vitals(float hp, float most, int hurt, int airLeft, int airMost) {
			int now = most <= 0 ? 20 : Math.max(0, Math.min(20, (int) Math.ceil(hp * 20 / most)));
			if (lastHurt >= 0 && (now < health || hurt > lastHurt)) {
				healthBefore = Math.max(now, health);
				hitAt = clock;
			}
			health = now;
			lastHurt = hurt;
			air = airMost <= 0 ? 1f : Math.max(0f, Math.min(1f, airLeft / (float) airMost));
		}

		/** Advances the animation by {@code dt} real seconds; the player's feet are at (px, py, pz). */
		public void update(float dt, Settings s, double px, double py, double pz) {
			if (dt > 0) {
				double mx = px - lastX;
				double my = py - lastY;
				double mz = pz - lastZ;
				boolean moving = placed && Math.sqrt(mx * mx + my * my + mz * mz) > 0.5 * dt;
				still = moving ? Math.max(0f, still - dt * 6f) : Math.min(1f, still + dt * 2.5f);
				placed = true;
				lastX = px;
				lastY = py;
				lastZ = pz;
			}
			clock += dt;
			dive = air < 1f ? Math.min(1f, dive + dt * 2.5f) : Math.max(0f, dive - dt * 2.5f);
			float t = dt * s.speed();
			time += t;
			if (t <= 0) {
				return;
			}
			switch (kind) {
				case ORBIT -> emitOrbit(t, s, px, py, pz);
				case EMBER -> emitEmber(t, s, px, py, pz);
				case FROST -> emitFrost(t, s, px, py, pz);
				case VOID -> emitVoid(t, s, px, py, pz);
				case STORM -> emitStorm(t, s, px, py, pz);
				case INFERNO -> emitInferno(t, s, px, py, pz);
				case BLOOM -> emitBloom(t, s, px, py, pz);
				case HEART -> emitHearts(t, s, px, py, pz);
				case MATRIX -> updateRain(t, s);
				case AURORA -> emitAurora(t, s, px, py, pz);
				case HOLOGRAM -> emitHologram(t, s, px, py, pz);
				case FESTIVE -> emitFestive(t, s, px, py, pz);
				case SERAPH -> emitSeraph(t, s, px, py, pz);
				case GALAXY -> emitGalaxy(t, s, px, py, pz);
				case CRYSTAL -> emitCrystal(t, s, px, py, pz);
				case SOUL -> emitSoul(t, s, px, py, pz);
				case BUTTERFLY -> emitButterflies(t, s, px, py, pz);
				case BASS -> updateBass(t, s, px, py, pz);
				case FIREWORK -> emitFireworks(t, s, px, py, pz);
				case DRAGON -> emitDragon(t, s, px, py, pz);
				case RIBBON -> emitRibbons(t, s, px, py, pz);
				case RAIN -> emitRain(t, s, px, py, pz);
				case KOI -> {
					for (int k = Float.isNaN(ground) ? 0 : count(t, 6 * s.density(), 0); k > 0; k--) {
						float a = rnd(0, TAU);
						float r = (float) Math.sqrt(random.nextFloat()) * 1.2f * s.size();
						spawn(px + Math.cos(a) * r, py + ground + 0.07, pz + Math.sin(a) * r, rnd(0.6f, 1f), rnd(0.03f, 0.05f) * s.size(), SPARKLE);
					}
				}
				case BLADES -> updateBlades(t, s, px, py, pz);
				case LANTERN -> emitLanterns(t, s, px, py, pz);
				case CHRONO -> emitChrono(t, s, px, py, pz);
				case PYJAMA -> emitPyjama(t, s, px, py, pz);
				case LUCKY -> emitLucky(t, s, px, py, pz);
				case PAYDAY, COSMOS, RUNES, TOXIC, STACKER, SATELLITE, DOMINOES, ISLES -> emitVoxel(t, s, px, py, pz);
				case BEES, COASTER, LIBRARY, HEARTS, BUBBLES, REEF, BLAZE, SNOWFLAKES, GEMS, WYRM, ARMORY, MONARCHS, IMPERIAL, JUKEBOX, LEVELUP, SAKURA,
						WILDFIRE, RIPTIDE, OVERGROWTH, VOLTAGE, SPIRITFIRE, CRESCENT, CYCLONE, SHADE, FROSTBITE, STARBURST,
						BLACKHOLE, PLANETS, NEBULA, NIGHTWING, JELLYFISH, UFO, GLITCH, GHOSTS, ARCADE, TEMPEST -> {
					float before = voxelLast;
					voxelLast = time;
					emitModels(t, s, before, px, py, pz);
				}
			}
			for (int i = particles.size() - 1; i >= 0; i--) {
				P p = particles.get(i);
				p.age += t;
				if (p.age >= p.life) {
					particles.remove(i);
					if (p.shape == ROLE_ROCKET || p.shape == ROLE_RAIN) {
						bursts.add(p);
					}
					continue;
				}
				move(p, t, s, px, py, pz);
			}
			// Rockets that ran out burst now, raindrops splash (not inside the loop above: new particles may push old ones out).
			for (P p : bursts) {
				if (p.shape == ROLE_ROCKET) {
					burst(p, s);
				} else {
					splash(p, s);
				}
			}
			bursts.clear();
			for (int i = arcs.size() - 1; i >= 0; i--) {
				Arc a = arcs.get(i);
				a.age += t;
				if (a.age >= a.life) {
					arcs.remove(i);
				}
			}
		}

		private void add(P p) {
			if (particles.size() >= MAX_PARTICLES) {
				particles.remove(0);
			}
			p.seed = random.nextFloat();
			emitted++;
			particles.add(p);
		}

		/** How many particles to spawn this step at {@code perSecond}. */
		private int count(float t, float perSecond) {
			emitDebt += t * perSecond * particleScale;
			int n = (int) emitDebt;
			emitDebt -= n;
			return n;
		}

		private float rnd(float min, float max) {
			return min + random.nextFloat() * (max - min);
		}

		// -- Emission --

		private void emitOrbit(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 18 * s.density());
			for (int k = 0; k < n; k++) {
				// A twinkle left behind by one of the stars.
				float[] at = orbitStar(random.nextInt(3), random.nextInt(orbsPerRing(s)), s, time);
				P p = new P();
				p.x = px + at[0];
				p.y = py + at[1];
				p.z = pz + at[2];
				p.vx = rnd(-0.15f, 0.15f);
				p.vy = rnd(-0.05f, 0.2f);
				p.vz = rnd(-0.15f, 0.15f);
				p.life = rnd(0.6f, 1.0f);
				p.size = rnd(0.035f, 0.06f) * s.size();
				p.shape = STAR;
				add(p);
			}
		}

		private void emitEmber(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 42 * s.density());
			for (int k = 0; k < n; k++) {
				float a = time * 2.4f + (emitted % 2) * (float) Math.PI + rnd(-0.25f, 0.25f);
				float r = 0.42f * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + 0.05;
				p.z = pz + Math.sin(a) * r;
				p.vx = (float) -Math.sin(a) * 0.5f;
				p.vy = rnd(0.7f, 1.05f);
				p.vz = (float) Math.cos(a) * 0.5f;
				p.life = rnd(1.3f, 1.9f);
				p.size = rnd(0.12f, 0.18f) * s.size();
				p.shape = GLOW;
				add(p);
			}
		}

		private void emitFrost(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 16 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = (float) Math.sqrt(random.nextFloat()) * 1.15f * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + 2.5 + rnd(0, 0.35f);
				p.z = pz + Math.sin(a) * r;
				p.vy = -rnd(0.3f, 0.45f);
				p.life = rnd(3.0f, 3.8f);
				p.size = rnd(0.035f, 0.06f) * s.size();
				p.shape = random.nextFloat() < 0.4f ? STAR : GLOW;
				add(p);
			}
		}

		private void emitVoid(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 22 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = 1.7f * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(0.15f, 1.8f);
				p.z = pz + Math.sin(a) * r;
				p.life = rnd(1.4f, 1.9f);
				p.size = rnd(0.07f, 0.11f) * s.size();
				p.shape = GLOW;
				add(p);
			}
		}

		private void emitStorm(float t, Settings s, double px, double py, double pz) {
			arcDebt += t * 14 * s.density();
			while (arcDebt >= 1) {
				arcDebt -= 1;
				Arc arc = new Arc();
				arc.a1 = rnd(0, (float) (Math.PI * 2));
				arc.h1 = rnd(0.15f, 1.85f);
				arc.a2 = arc.a1 + (random.nextBoolean() ? 1 : -1) * rnd(0.6f, 1.7f);
				arc.h2 = Math.max(0.05f, Math.min(2f, arc.h1 + rnd(-0.7f, 0.7f)));
				arc.life = rnd(0.22f, 0.34f);
				arc.seed = random.nextLong();
				arcs.add(arc);
				// Sparks fly off where it hits.
				float r = 0.42f * s.size();
				for (int k = 0; k < 4; k++) {
					P p = new P();
					p.x = px + Math.cos(arc.a2) * r;
					p.y = py + arc.h2;
					p.z = pz + Math.sin(arc.a2) * r;
					p.vx = rnd(-1.4f, 1.4f) + (float) Math.cos(arc.a2) * 0.8f;
					p.vy = rnd(0.2f, 1.6f);
					p.vz = rnd(-1.4f, 1.4f) + (float) Math.sin(arc.a2) * 0.8f;
					p.life = rnd(0.3f, 0.55f);
					p.size = rnd(0.05f, 0.08f) * s.size();
					p.shape = STAR;
					add(p);
				}
			}
		}

		private void emitInferno(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 95 * s.density());
			for (int k = 0; k < n; k++) {
				// Around the body (not inside it, where the player would hide the flames).
				float a = rnd(0, (float) (Math.PI * 2));
				float r = rnd(0.4f, 0.62f) * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(0, 0.2f);
				p.z = pz + Math.sin(a) * r;
				p.vy = rnd(1.6f, 2.7f);
				p.life = rnd(0.7f, 1.1f);
				p.size = rnd(0.2f, 0.32f) * s.size();
				p.shape = GLOW;
				add(p);
			}
			// Now and then a spark shoots up out of the fire.
			if (random.nextFloat() < t * 6 * s.density()) {
				P p = new P();
				p.x = px + rnd(-0.3f, 0.3f) * s.size();
				p.y = py + 0.6;
				p.z = pz + rnd(-0.3f, 0.3f) * s.size();
				p.vx = rnd(-0.5f, 0.5f);
				p.vy = rnd(2.5f, 3.6f);
				p.vz = rnd(-0.5f, 0.5f);
				p.life = rnd(0.8f, 1.2f);
				p.size = rnd(0.04f, 0.06f) * s.size();
				p.shape = STAR;
				add(p);
			}
		}

		private void emitBloom(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 8 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = rnd(0.55f, 1.05f) * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(0.2f, 2.1f);
				p.z = pz + Math.sin(a) * r;
				float kind = random.nextFloat();
				if (kind < 0.7f) {
					// A firefly.
					p.shape = GLOW;
					p.size = rnd(0.035f, 0.055f) * s.size();
					p.life = rnd(2.0f, 3.2f);
				} else {
					// A petal falling from the flowers, turning slowly around you.
					p.shape = LEAF;
					p.size = rnd(0.07f, 0.11f) * s.size();
					p.life = rnd(2.6f, 3.6f);
					p.vy = -rnd(0.15f, 0.3f);
				}
				add(p);
			}
		}

		private void emitHearts(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 7 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = rnd(0.35f, 0.8f) * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(0.8f, 1.7f);
				p.z = pz + Math.sin(a) * r;
				p.vy = rnd(0.45f, 0.7f);
				p.life = rnd(1.6f, 2.2f);
				p.size = rnd(0.07f, 0.12f) * s.size();
				p.shape = HEART;
				add(p);
			}
		}

		private void emitAurora(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 6 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = 1.15f * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(0.6f, 1.6f);
				p.z = pz + Math.sin(a) * r;
				p.vy = rnd(0.1f, 0.25f);
				p.life = rnd(1.5f, 2.5f);
				p.size = rnd(0.03f, 0.05f) * s.size();
				p.shape = STAR;
				add(p);
			}
		}

		private void emitFestive(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 10 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = rnd(0.3f, 1.2f) * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(2.2f, 2.8f);
				p.z = pz + Math.sin(a) * r;
				p.vy = -rnd(0.3f, 0.55f);
				p.life = rnd(4f, 6f);
				p.size = rnd(0.03f, 0.055f) * s.size();
				p.shape = STAR;
				add(p);
			}
		}

		private void emitHologram(float t, Settings s, double px, double py, double pz) {
			int n = count(t, 28 * s.density());
			for (int k = 0; k < n; k++) {
				float a = rnd(0, (float) (Math.PI * 2));
				float r = rnd(0.35f, 0.95f) * s.size();
				P p = new P();
				p.x = px + Math.cos(a) * r;
				p.y = py + rnd(0f, 0.3f);
				p.z = pz + Math.sin(a) * r;
				p.vy = rnd(0.5f, 1.1f);
				p.life = rnd(1.2f, 2.0f);
				p.size = rnd(0.016f, 0.032f) * s.size();
				p.shape = random.nextInt(3) == 0 ? STAR : GLOW;
				add(p);
			}
		}

		// -- Code rain (kept per column, around the player) --

		/** Code rain: the height of one glyph row (small glyphs, packed close - a fine, dense rain). */
		private static final float RAIN_STEP = 0.095f;
		private float[] rainAngle = new float[0];
		private float[] rainHead;
		private float[] rainSpeed;
		private int[] rainLength;
		private long[] rainSeed;

		private void updateRain(float t, Settings s) {
			int columns = Math.max(10, Math.round(36 * s.density()));
			if (rainAngle.length != columns) {
				rainAngle = new float[columns];
				rainHead = new float[columns];
				rainSpeed = new float[columns];
				rainLength = new int[columns];
				rainSeed = new long[columns];
				for (int i = 0; i < columns; i++) {
					rainAngle[i] = (float) (i * Math.PI * 2 / columns) + rnd(-0.08f, 0.08f);
					resetColumn(i);
					rainHead[i] = rnd(-0.2f, 2.6f);
				}
			}
			for (int i = 0; i < columns; i++) {
				rainHead[i] -= rainSpeed[i] * t;
				if (rainHead[i] + rainLength[i] * RAIN_STEP < -0.1f) {
					resetColumn(i);
				}
			}
		}

		private void resetColumn(int i) {
			rainHead[i] = rnd(2.4f, 3.0f);
			rainSpeed[i] = rnd(1.0f, 2.4f);
			rainLength[i] = 10 + random.nextInt(14);
			rainSeed[i] = random.nextLong();
		}

		// -- Motion --

		private void move(P p, float t, Settings s, double px, double py, double pz) {
			switch (kind) {
				case EMBER -> {
					// Swirl around the vertical axis while rising, slowing a little.
					float w = 1.7f * t;
					float vx = p.vx * (float) Math.cos(w) - p.vz * (float) Math.sin(w);
					float vz = p.vx * (float) Math.sin(w) + p.vz * (float) Math.cos(w);
					p.vx = vx * (1 - 0.4f * t);
					p.vz = vz * (1 - 0.4f * t);
					p.vy *= 1 - 0.15f * t;
				}
				case FROST -> {
					// Gentle sway on the way down.
					p.vx = (float) Math.sin(p.age * 1.8f + p.seed * 20) * 0.22f;
					p.vz = (float) Math.cos(p.age * 1.4f + p.seed * 13) * 0.22f;
				}
				case VOID -> {
					// Spiral in towards the player's axis.
					double dx = px - p.x;
					double dz = pz - p.z;
					double d = Math.max(0.05, Math.sqrt(dx * dx + dz * dz));
					if (d < 0.18) {
						p.age = p.life;
						return;
					}
					float pull = 1.1f + 1.4f * (p.age / p.life);
					p.vx = (float) (dx / d * pull - dz / d * 1.25f);
					p.vz = (float) (dz / d * pull + dx / d * 1.25f);
					p.vy = (float) ((py + 1.0 - p.y) * 0.6);
				}
				case STORM -> p.vy -= 6f * t;
				case INFERNO -> {
					// Licking flames: a wobble, pulled back towards the middle, slowing near the top.
					p.vx += (float) Math.sin(p.age * 14 + p.seed * 30) * 2.2f * t;
					p.vz += (float) Math.cos(p.age * 12 + p.seed * 17) * 2.2f * t;
					// Held on a cylinder around the body, narrowing a little towards the top.
					double dx = p.x - px;
					double dz = p.z - pz;
					double d = Math.max(0.05, Math.sqrt(dx * dx + dz * dz));
					double want = (0.5 - 0.12 * Math.min(1, (p.y - py) / 2)) * s.size();
					p.vx += (float) (dx / d * (want - d) * 6 * t);
					p.vz += (float) (dz / d * (want - d) * 6 * t);
					if (p.shape == GLOW) {
						p.vy *= 1 - 0.5f * t;
					}
				}
				case BLOOM -> {
					// Turn slowly around the player's axis; fireflies wander.
					double dx = p.x - px;
					double dz = p.z - pz;
					double w = 0.35 * t;
					p.x = px + dx * Math.cos(w) - dz * Math.sin(w);
					p.z = pz + dx * Math.sin(w) + dz * Math.cos(w);
					if (p.shape == GLOW) {
						p.vx = (float) Math.sin(p.age * 2.3f + p.seed * 9) * 0.25f;
						p.vy = (float) Math.cos(p.age * 1.7f + p.seed * 5) * 0.15f;
						p.vz = (float) Math.cos(p.age * 2.1f + p.seed * 7) * 0.25f;
					} else {
						p.vx = (float) Math.sin(p.age * 1.6f + p.seed * 11) * 0.12f;
						p.vz = (float) Math.cos(p.age * 1.3f + p.seed * 3) * 0.12f;
					}
				}
				case HEART -> p.vx = (float) Math.sin(p.age * 3 + p.seed * 10) * 0.18f;
				case AURORA, MATRIX, HOLOGRAM -> {
				}
				case FESTIVE -> p.vx = (float) Math.sin(p.age * 1.7f + p.seed * 9) * 0.12f;
				case ORBIT -> {
					p.vx *= 1 - 1.5f * t;
					p.vz *= 1 - 1.5f * t;
				}
				default -> move2(p, t, px, pz);
			}
			p.x += p.vx * t;
			p.y += p.vy * t;
			p.z += p.vz * t;
		}

		// ---- Drawing ----

		/** Draws the aura for a player whose feet are at (px, py, pz) right now. */
		public void draw(Settings s, double px, double py, double pz, Out out) {
			float sz = s.size();
			switch (kind) {
				case ORBIT -> drawOrbit(s, out);
				case EMBER -> {
					float pulse = 0.32f + 0.08f * (float) Math.sin(time * 3.1f);
					out.sprite(0, 0.03f, 0, 1.25f * sz, color(kind, s, 0.6f, 0, time), pulse, DISC);
				}
				case FROST -> drawFrost(s, out);
				case VOID -> drawVoid(s, out);
				case STORM -> drawStorm(s, out);
				case MATRIX -> drawRain(s, out);
				case INFERNO -> {
					float pulse = 0.4f + 0.12f * (float) Math.sin(time * 9) + 0.06f * (float) Math.sin(time * 23);
					out.sprite(0, 0.03f, 0, 1.0f * sz, color(kind, s, 0.6f, 0, time), pulse, DISC);
					out.sprite(0, 0.9f, 0, 0.75f * sz, color(kind, s, 0.7f, 0, time), 0.08f, GLOW);
				}
				case BLOOM -> {
					out.sprite(0, 0.03f, 0, 1.25f * sz, color(kind, s, 0f, 0, time), 0.22f, DISC);
					drawVines(s, out);
					// Grass sparkles at your feet.
					for (int i = 0; i < 8; i++) {
						float a = i * 0.785f + time * 0.2f;
						float twinkle = (float) Math.max(0, Math.sin(time * 2.5f + i * 2.1f));
						out.sprite(0.75f * sz * (float) Math.cos(a), 0.06f, 0.75f * sz * (float) Math.sin(a), 0.05f * sz,
								color(kind, s, 0f, i / 8f, time), twinkle * 0.8f, STAR);
					}
				}
				case HEART -> drawHeartRing(s, out);
				case AURORA -> drawAurora(s, out);
				case HOLOGRAM -> drawHologram(s, out);
				case FESTIVE -> drawFestive(s, out);
				case SERAPH -> drawSeraph(s, out);
				case GALAXY -> drawGalaxy(s, out);
				case CRYSTAL -> drawCrystal(s, out);
				case SOUL -> drawSoul(s, out);
				case BUTTERFLY -> drawButterflies(s, out);
				case BASS -> drawBass(s, out);
				case FIREWORK -> out.sprite(0, 0.03f, 0, 1.1f * sz, color(kind, s, 0.5f, 0, time), 0.1f, DISC);
				case DRAGON -> drawDragon(s, out);
				case RIBBON -> drawRibbons(s, out);
				case RAIN -> drawRainCloud(s, out);
				case KOI -> {
					if (!Float.isNaN(ground)) {
						drawKoi(s, raised(out, ground));
					}
				}
				case BLADES -> drawBlades(s, out);
				case LANTERN -> drawLanterns(s, out);
				case CHRONO -> drawChrono(s, out);
				case PYJAMA -> drawPyjama(s, out);
				case LUCKY -> drawLucky(s, out);
				case PAYDAY, COSMOS, RUNES, TOXIC, STACKER, SATELLITE, DOMINOES, ISLES -> drawVoxel(s, out);
				case BEES, COASTER, LIBRARY, HEARTS, BUBBLES, REEF, BLAZE, SNOWFLAKES, GEMS, WYRM, ARMORY, MONARCHS, IMPERIAL, JUKEBOX, LEVELUP, SAKURA,
						WILDFIRE, RIPTIDE, OVERGROWTH, VOLTAGE, SPIRITFIRE, CRESCENT, CYCLONE, SHADE, FROSTBITE, STARBURST,
						BLACKHOLE, PLANETS, NEBULA, NIGHTWING, JELLYFISH, UFO, GLITCH, GHOSTS, ARCADE, TEMPEST -> drawModels(s, out);
			}
			for (P p : particles) {
				float f = p.age / p.life;
				float x = (float) (p.x - px);
				float y = (float) (p.y - py);
				float z = (float) (p.z - pz);
				switch (kind) {
					case EMBER -> {
						float flicker = 0.75f + 0.25f * (float) Math.sin(p.age * 26 + p.seed * 40);
						float alpha = (float) Math.pow(1 - f, 1.2) * flicker;
						int c = color(kind, s, Math.min(1, f * 1.4f), p.seed, time);
						out.sprite(x, y, z, p.size * (1 - 0.55f * f), c, alpha, GLOW);
						out.sprite(x, y, z, p.size * 0.35f * (1 - f), 0xFFF4D0, alpha * 0.8f, GLOW);
					}
					case FROST -> {
						float alpha = Math.min(1, Math.min(p.age * 3, (p.life - p.age) * 1.5f));
						out.sprite(x, y, z, p.size, color(kind, s, p.seed * 0.6f, p.seed, time), alpha * 0.9f, p.shape);
					}
					case VOID -> {
						float alpha = Math.min(1, p.age * 4) * (1 - f * 0.4f);
						int c = color(kind, s, f, p.seed, time);
						float size = p.size * (0.6f + 0.6f * (float) Math.sin(Math.PI * Math.min(1, f * 1.2f)));
						out.sprite(x, y, z, size, c, alpha, GLOW);
						// A short tail along its path.
						for (int k = 1; k <= 3; k++) {
							float back = 0.035f * k;
							out.sprite(x - p.vx * back, y - p.vy * back, z - p.vz * back, size * (1 - k * 0.22f), c, alpha * (0.55f - k * 0.13f), GLOW);
						}
					}
					case STORM -> out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), 1 - f, STAR);
					case ORBIT -> out.sprite(x, y, z, p.size * (1 - f * 0.5f), color(kind, s, p.seed, p.seed, time), (1 - f) * 0.9f, STAR);
					case INFERNO -> {
						if (p.shape == STAR) {
							out.sprite(x, y, z, p.size, 0xFFE9A0, 1 - f, STAR);
							break;
						}
						// White-hot at the root, through orange to deep red, then gone.
						float flicker = 0.85f + 0.15f * (float) Math.sin(p.age * 30 + p.seed * 50);
						int c = s.color() == 0 ? (f < 0.25f ? mix(0xFFF3B0, 0xFFB02E, f / 0.25f) : mix(0xFFB02E, 0xC7280C, (f - 0.25f) / 0.75f))
								: color(kind, s, f, p.seed, time);
						out.sprite(x, y, z, p.size * (1 - 0.65f * f), c, (float) Math.pow(1 - f, 1.4) * flicker, GLOW);
					}
					case BLOOM -> {
						float alpha = Math.min(1, Math.min(p.age * 2, (p.life - p.age) * 1.5f));
						if (p.shape == GLOW) {
							float blink = (float) Math.max(0, Math.sin(p.age * 3.4f + p.seed * 20));
							out.sprite(x, y, z, p.size, s.color() == 0 ? 0xE8FF8A : color(kind, s, 0.5f, p.seed, time), alpha * blink, GLOW);
						} else {
							out.sprite(x, y, z, p.size * 0.8f, color(kind, s, 1f, p.seed, time), alpha * 0.9f, LEAF);
						}
					}
					case HEART -> {
						float grow = Math.min(1, p.age * 3);
						float alpha = Math.min(1, (p.life - p.age) * 1.6f);
						out.sprite(x, y, z, p.size * grow, color(kind, s, p.seed, p.seed, time), alpha, HEART);
					}
					case AURORA -> out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), (1 - f) * 0.9f, STAR);
					case HOLOGRAM -> {
						float alpha = Math.min(1, Math.min(p.age * 4, (p.life - p.age) * 1.8f)) * (0.55f + 0.45f * (float) Math.abs(Math.sin(p.age * 14 + p.seed * 30)));
						out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), alpha, p.shape);
					}
					case FESTIVE -> {
						float alpha = Math.min(1, Math.min(p.age * 2, (p.life - p.age) * 1.5f));
						out.sprite(x, y, z, p.size, s.color() == 0 ? 0xEAF6FF : color(kind, s, 0.5f, p.seed, time), alpha * 0.9f, STAR);
					}
					case MATRIX -> {
					}
					default -> drawParticle(p, s, x, y, z, f, out);
				}
			}
		}

		private static int orbsPerRing(Settings s) {
			return Math.max(1, Math.round(1.5f * s.density()));
		}

		/** Where star {@code j} of ring {@code ring} is at {@code time} (player space). */
		private static float[] orbitStar(int ring, int j, Settings s, float time) {
			int n = orbsPerRing(s);
			float dir = ring % 2 == 0 ? 1 : -1;
			float theta = dir * time * (1.5f + 0.35f * ring) + j * (float) (Math.PI * 2 / n) + ring;
			return ringPoint(ring, theta, s, time);
		}

		private static float[] ringPoint(int ring, float theta, Settings s, float time) {
			float r = 0.85f * s.size();
			float incl = 0.5f;
			float node = ring * (float) (Math.PI * 2 / 3) + time * 0.12f;
			float x = r * (float) Math.cos(theta);
			float z = r * (float) Math.sin(theta);
			// Tilt the ring around x, then turn it around y.
			float y = -z * (float) Math.sin(incl);
			z = z * (float) Math.cos(incl);
			float xr = x * (float) Math.cos(node) - z * (float) Math.sin(node);
			float zr = x * (float) Math.sin(node) + z * (float) Math.cos(node);
			return new float[] {xr, 1.0f + y, zr};
		}

		private void drawOrbit(Settings s, Out out) {
			int n = orbsPerRing(s);
			for (int ring = 0; ring < 3; ring++) {
				int c = color(kind, s, ring / 2f, ring * 0.33f, time);
				float dir = ring % 2 == 0 ? 1 : -1;
				for (int j = 0; j < n; j++) {
					float theta = dir * time * (1.5f + 0.35f * ring) + j * (float) (Math.PI * 2 / n) + ring;
					float[] p = ringPoint(ring, theta, s, time);
					out.sprite(p[0], p[1], p[2], 0.17f * s.size(), c, 1f, GLOW);
					out.sprite(p[0], p[1], p[2], 0.06f * s.size(), 0xFFFFFF, 0.95f, GLOW);
					// Comet tail.
					for (int k = 1; k <= 14; k++) {
						float[] q = ringPoint(ring, theta - dir * k * 0.06f, s, time);
						float fade = 1 - k / 15f;
						out.sprite(q[0], q[1], q[2], 0.12f * s.size() * fade, c, 0.6f * fade, GLOW);
					}
				}
			}
		}

		private void drawFrost(Settings s, Out out) {
			float sz = s.size();
			float h = 2.15f;
			int stars = 14;
			for (int i = 0; i < stars; i++) {
				float a = i * (float) (Math.PI * 2 / stars) + time * 0.6f;
				float twinkle = 0.5f + 0.5f * (float) Math.sin(time * 4 + i * 1.7f);
				float r = 0.34f * sz;
				float x = r * (float) Math.cos(a);
				float z = r * (float) Math.sin(a);
				float y = h + 0.03f * (float) Math.sin(a * 3 + time * 2);
				out.sprite(x, y, z, (0.07f + 0.05f * twinkle) * sz, color(kind, s, i % 2 == 0 ? 0f : 0.7f, i / (float) stars, time), 0.6f + 0.4f * twinkle, STAR);
			}
			out.sprite(0, h, 0, 0.8f * sz, color(kind, s, 0.5f, 0, time), 0.22f, DISC);
			out.sprite(0, 0.03f, 0, 1.4f * sz, color(kind, s, 0.8f, 0, time), 0.16f, DISC);
		}

		private void drawVoid(Settings s, Out out) {
			float sz = s.size();
			out.sprite(0, 0.03f, 0, 1.9f * sz, color(kind, s, 0.1f, 0, time), 0.26f + 0.06f * (float) Math.sin(time * 2.4f), DISC);
			runeRing(out, s, 0.95f * sz, 28, time * 0.35f, 0.045f * sz, 0.05f);
			runeRing(out, s, 0.62f * sz, 18, -time * 0.55f, 0.035f * sz, 0.07f);
			// Rune marks between the rings.
			for (int i = 0; i < 6; i++) {
				float a = i * (float) (Math.PI / 3) + time * 0.35f;
				float pulse = 0.5f + 0.5f * (float) Math.sin(time * 3 + i);
				out.sprite(0.79f * sz * (float) Math.cos(a), 0.06f, 0.79f * sz * (float) Math.sin(a), 0.09f * sz, color(kind, s, 0.9f, i / 6f, time),
						0.5f + 0.5f * pulse, STAR);
			}
		}

		private void runeRing(Out out, Settings s, float r, int segments, float turn, float width, float y) {
			float step = (float) (Math.PI * 2 / segments);
			for (int i = 0; i < segments; i++) {
				float a1 = turn + i * step;
				float a2 = a1 + step * 0.62f;
				float pulse = (float) Math.pow(0.5 + 0.5 * Math.sin(time * 2.4f + i * 0.7f), 2);
				out.beam(r * (float) Math.cos(a1), y, r * (float) Math.sin(a1), r * (float) Math.cos(a2), y, r * (float) Math.sin(a2), width,
						color(kind, s, pulse, i / (float) segments, time), 0.35f + 0.65f * pulse);
			}
		}

		private void drawRain(Settings s, Out out) {
			float sz = s.size();
			float glyph = 0.105f * sz;
			out.sprite(0, 0.03f, 0, 1.2f * sz, color(kind, s, 1f, 0, time), 0.18f, DISC);
			for (int i = 0; i < rainAngle.length; i++) {
				float a = rainAngle[i];
				// Two layers: every other column a little further out, so the rain has depth.
				float r = (i % 2 == 0 ? 0.78f : 0.94f) * sz;
				float nx = (float) Math.cos(a);
				float nz = (float) Math.sin(a);
				// The glyphs change now and then (per column, from its seed and the time).
				long tick = (long) (time * 9);
				for (int k = 0; k < rainLength[i]; k++) {
					float y = rainHead[i] + k * RAIN_STEP;
					if (y < 0 || y > 2.7f) {
						continue;
					}
					float fade = 1 - k / (float) rainLength[i];
					long h = rainSeed[i] * 31 + k * 977 + (k == 0 ? tick : tick / (3 + k % 4));
					int g = (int) Math.floorMod(h ^ (h >>> 17), (long) GLYPHS.length());
					int c = k == 0 ? (s.color() == 0 ? 0xE8FFEE : 0xFFFFFF) : color(kind, s, 0.4f + 0.6f * (1 - fade), i / (float) rainAngle.length, time);
					// Fade in at the top and out at the feet.
					float edge = Math.min(1, Math.min(y * 3, (2.7f - y) * 2.5f));
					float alpha = (k == 0 ? 1f : 0.95f * fade * fade) * edge;
					// Twice at right angles, so no column is ever seen edge-on.
					out.panel(r * nx, y, r * nz, glyph, glyph, nx, nz, CELL_GLYPH + g, c, alpha);
					out.panel(r * nx, y, r * nz, glyph, glyph, -nz, nx, CELL_GLYPH + g, c, alpha * 0.8f);
					if (k == 0) {
						// the leading glyph glows
						out.sprite(r * nx, y, r * nz, glyph * 2.4f, color(kind, s, 1f, 0, time), 0.35f * edge, GLOW);
					}
				}
				// The column's faint light.
				float top = Math.min(2.7f, rainHead[i] + rainLength[i] * RAIN_STEP);
				float bottom = Math.max(0, rainHead[i]);
				if (top > bottom) {
					out.beam(r * nx, bottom, r * nz, r * nx, top, r * nz, 0.03f * sz, color(kind, s, 1f, 0, time), 0.16f);
				}
			}
		}

		/** Three vines spiralling up around you: they grow, leaf out, flower at the tip, fade and grow again. */
		private void drawVines(Settings s, Out out) {
			float sz = s.size();
			float period = 7f;
			int segments = 30;
			for (int v = 0; v < 3; v++) {
				float phase = (time + v * period / 3) % period;
				float grown = Math.min(1, phase / 4f);
				float fade = phase > period - 1.2f ? (period - phase) / 1.2f : 1;
				if (fade <= 0) {
					continue;
				}
				float a0 = v * (float) (Math.PI * 2 / 3) + 0.4f;
				int shown = Math.max(1, Math.round(segments * grown));
				float[] prev = null;
				for (int i = 0; i <= shown; i++) {
					float f = i / (float) segments;
					float a = a0 + f * (float) (Math.PI * 2.3) + 0.08f * (float) Math.sin(time * 0.8f + v + f * 6);
					float r = (0.42f + 0.07f * (float) Math.sin(f * 11 + v * 2)) * sz;
					float[] q = {r * (float) Math.cos(a), 0.04f + f * 2.0f * sz, r * (float) Math.sin(a)};
					if (prev != null) {
						// Darker and thicker at the root, fresh green at the tip.
						int c = mix(0x2E7D32, color(kind, s, 0f, v / 3f, time), f);
						out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], (0.09f - 0.045f * f) * sz, c, fade);
					}
					// A leaf every few segments, alternating sides, unfolding as the vine grows past it.
					if (i > 0 && i % 3 == 0 && i < shown) {
						float out1 = (i / 3) % 2 == 0 ? 1.18f : 0.82f;
						float unfold = Math.min(1, (shown - i) / 4f);
						int leaf = s.color() == 0 ? mix(0x3FAE4A, 0x9BE36B, (i % 5) / 4f) : color(kind, s, 0.2f, v / 3f + i, time);
						out.sprite(q[0] * out1, q[1] + 0.03f, q[2] * out1, 0.11f * sz * unfold, leaf, fade, LEAF);
					}
					prev = q;
				}
				// The flower at the tip once it's grown.
				if (grown >= 1 && prev != null) {
					float open = Math.min(1, (phase - 4f) / 0.8f);
					int petal = color(kind, s, 1f, v / 3f, time);
					for (int k = 0; k < 5; k++) {
						float pa = k * 1.2566f + time * 0.3f;
						float pr = 0.07f * sz * open;
						out.sprite(prev[0] + pr * (float) Math.cos(pa), prev[1] + 0.02f, prev[2] + pr * (float) Math.sin(pa), 0.06f * sz * open, petal,
								0.95f * fade, GLOW);
					}
					out.sprite(prev[0], prev[1] + 0.02f, prev[2], 0.05f * sz * open, 0xFFF4A0, fade, STAR);
				}
			}
		}

		private void drawHeartRing(Settings s, Out out) {
			float sz = s.size();
			// Lub-dub: two quick beats, then a pause.
			float beat = time % 1.1f;
			float pulse = (float) (Math.exp(-Math.pow((beat - 0.05) / 0.07, 2)) + 0.7 * Math.exp(-Math.pow((beat - 0.3) / 0.07, 2)));
			out.sprite(0, 1.15f, 0, (0.55f + 0.12f * pulse) * sz, color(kind, s, 0.9f, 0, time), 0.06f + 0.08f * pulse, GLOW);
			int hearts = 8;
			for (int i = 0; i < hearts; i++) {
				float a = i * (float) (Math.PI * 2 / hearts) + time * 0.7f;
				float r = 0.78f * sz;
				float y = 1.1f + 0.08f * (float) Math.sin(time * 1.5f + i);
				out.sprite(r * (float) Math.cos(a), y, r * (float) Math.sin(a), (0.11f + 0.05f * pulse) * sz,
						color(kind, s, 0.5f + 0.5f * pulse, i / (float) hearts, time), 0.75f + 0.25f * pulse, HEART);
			}
		}

		private void drawAurora(Settings s, Out out) {
			float sz = s.size();
			int segments = 30;
			float r = 1.15f * sz;
			float width = (float) (Math.PI * 2 * r / segments) * 1.25f;
			for (int i = 0; i < segments; i++) {
				float a = i * (float) (Math.PI * 2 / segments) + time * 0.12f;
				// The curtain waves: its radius, height and brightness move along the ring.
				float wave = (float) Math.sin(time * 0.9f + i * 0.45f);
				float rr = r * (1 + 0.06f * (float) Math.sin(time * 1.3f + i * 0.8f));
				float h = (1.0f + 0.35f * wave) * sz;
				float bottom = 0.45f + 0.12f * (float) Math.sin(time * 0.7f + i * 0.3f);
				float nx = (float) Math.cos(a);
				float nz = (float) Math.sin(a);
				float f = (float) (0.5 + 0.5 * Math.sin(time * 0.35f + i * 0.21f));
				float shimmer = 0.45f + 0.25f * (float) Math.sin(time * 2.2f + i * 1.3f);
				out.panel(rr * nx, bottom + h / 2, rr * nz, width, h, nx, nz, CELL_CURTAIN, color(kind, s, f, i / (float) segments, time), shimmer);
			}
		}

		/** Garland of lights spiralling up, baubles circling at three heights, a star above your head. */
		private void drawFestive(Settings s, Out out) {
			float sz = s.size();
			out.sprite(0, 0.03f, 0, 1.3f * sz, color(kind, s, 1f, 0, time), 0.14f, DISC);
			// The garland: a helix of green beams with lights along it, chasing round.
			int segments = 48;
			float turns = 2.5f;
			float r = 0.7f * sz;
			float px = 0;
			float py = 0;
			float pz = 0;
			int[] bulbColors = {0xFF3B3B, 0xFFD24D, 0x3BD16F, 0x4D8CFF};
			for (int i = 0; i <= segments; i++) {
				float f = i / (float) segments;
				float a = f * turns * (float) (Math.PI * 2) + time * 0.5f;
				float rr = r * (1.05f - f * 0.45f);
				float x = rr * (float) Math.cos(a);
				float y = 0.15f + f * 1.9f;
				float z = rr * (float) Math.sin(a);
				if (i > 0) {
					out.beam(px, py, pz, x, y, z, 0.03f * sz, s.color() == 0 ? 0x1E7A3C : color(kind, s, 1f, f, time), 0.7f);
				}
				if (i % 3 == 0) {
					float chase = 0.5f + 0.5f * (float) Math.cos((f * 6 - time * 1.6f) * Math.PI * 2);
					int c = s.color() == 0 ? bulbColors[(i / 3) % bulbColors.length] : color(kind, s, (i / 3) % 2, f, time);
					out.sprite(x, y, z, 0.07f * sz, c, 0.45f + 0.55f * chase, GLOW);
				}
				px = x;
				py = y;
				pz = z;
			}
			// Baubles orbiting.
			for (int i = 0; i < 6; i++) {
				float a = -time * 0.7f + i * (float) (Math.PI / 3);
				float y = 0.5f + (i % 3) * 0.55f + 0.05f * (float) Math.sin(time * 2 + i);
				float br = 0.95f * sz;
				int c = s.color() == 0 ? (i % 2 == 0 ? 0xFF3B3B : 0xFFD24D) : color(kind, s, i % 2, i / 6f, time);
				out.sprite(br * (float) Math.cos(a), y, br * (float) Math.sin(a), 0.11f * sz, c, 0.9f, GLOW);
				out.sprite(br * (float) Math.cos(a), y + 0.03f, br * (float) Math.sin(a), 0.04f * sz, 0xFFFFFF, 0.8f, GLOW);
			}
			// The star on top, twinkling.
			float twinkle = 0.75f + 0.25f * (float) Math.sin(time * 4);
			out.sprite(0, 2.25f * Math.max(0.85f, sz * 0.9f), 0, 0.28f * sz * twinkle, s.color() == 0 ? 0xFFE27A : color(kind, s, 0f, 0, time), 1f, STAR);
			out.sprite(0, 2.25f * Math.max(0.85f, sz * 0.9f), 0, 0.5f * sz, s.color() == 0 ? 0xFFD24D : color(kind, s, 0f, 0, time), 0.25f, GLOW);
		}

		/** A hexagon outline of radius {@code r} at height {@code y}, turned by {@code rot}. */
		private void drawHex(Out out, float r, float y, float rot, int rgb, float alpha, float width) {
			for (int i = 0; i < 6; i++) {
				float a1 = rot + i * (float) (Math.PI / 3);
				float a2 = a1 + (float) (Math.PI / 3);
				out.beam(r * (float) Math.cos(a1), y, r * (float) Math.sin(a1), r * (float) Math.cos(a2), y, r * (float) Math.sin(a2), width, rgb, alpha);
			}
		}

		private void drawHologram(Settings s, Out out) {
			float sz = s.size();
			// The plate: a faint glow, two hexagons turning against each other, light pillars at the corners.
			out.sprite(0, 0.03f, 0, 1.4f * sz, color(kind, s, 0.2f, 0, time), 0.16f, DISC);
			drawHex(out, 0.9f * sz, 0.04f, time * 0.35f, color(kind, s, 0.1f, 0, time), 0.85f, 0.022f * sz);
			drawHex(out, 0.84f * sz, 0.04f, time * 0.35f, color(kind, s, 0.1f, 0, time), 0.35f, 0.01f * sz);
			drawHex(out, 0.55f * sz, 0.04f, -time * 0.6f, color(kind, s, 0.85f, 0, time), 0.7f, 0.018f * sz);
			ring(out, 0.3f * sz, 0.04f, 48, 0.01f * sz, color(kind, s, 0.5f, 0, time), 0.6f);
			for (int i = 0; i < 6; i++) {
				float a = time * 0.35f + i * (float) (Math.PI / 3);
				float flick = 0.45f + 0.35f * (float) Math.sin(time * 4 + i * 1.7f);
				out.beam(0.9f * sz * (float) Math.cos(a), 0.04f, 0.9f * sz * (float) Math.sin(a), 0.9f * sz * (float) Math.cos(a), 0.55f + 0.2f * flick, 0.9f * sz * (float) Math.sin(a),
						0.02f * sz, color(kind, s, 0.3f, i / 6f, time), 0.35f * flick);
			}
			// Fine scan lines: a faint cylinder of thin rings drifting up, like a projected hologram.
			int lines = 14;
			for (int k = 0; k < lines; k++) {
				float y = 0.08f + ((k + time * 0.25f) % lines) / lines * 2.05f;
				float edge = Math.min(1, Math.min(y * 4, (2.15f - y) * 3));
				ring(out, 0.64f * sz, y, 64, 0.006f * sz, color(kind, s, 0.15f, k / (float) lines, time), 0.22f * edge);
			}
			// Two bright scan rings sweeping up through the body, each a sharp line with a softer twin.
			for (int k = 0; k < 2; k++) {
				float f = (time * 0.32f + k * 0.5f) % 1f;
				float y = 0.05f + f * 2.1f;
				float r = (0.6f + 0.08f * (float) Math.sin(time * 2 + k * 3)) * sz;
				float alpha = (float) Math.sin(Math.PI * f) * 0.9f;
				ring(out, r, y, 96, 0.014f * sz, color(kind, s, f, 0, time), alpha);
				ring(out, r * 1.02f, y - 0.035f * sz, 96, 0.008f * sz, color(kind, s, f, 0.5f, time), alpha * 0.45f);
			}
			// Data glyphs orbiting at different heights in two counter-turning bands, always facing outwards.
			for (int i = 0; i < 14; i++) {
				boolean outer = i % 2 == 0;
				float a = (outer ? time * 0.5f : -time * 0.35f) + i * (float) (Math.PI * 2 / 14);
				float r = (outer ? 0.8f : 0.7f) * sz;
				float y = 0.3f + (i * 0.29f) % 1.75f + 0.06f * (float) Math.sin(time * 1.5f + i);
				int g = (int) Math.floorMod((long) (time * 3) + i * 5L, (long) GLYPHS.length());
				float nx = (float) Math.cos(a);
				float nz = (float) Math.sin(a);
				float gs = (outer ? 0.12f : 0.09f) * sz;
				out.panel(r * nx, y, r * nz, gs, gs, nx, nz, CELL_GLYPH + g, color(kind, s, 0.2f + 0.6f * ((i % 3) / 2f), i / 14f, time), 0.9f);
				out.panel(r * nx, y, r * nz, gs, gs, -nz, nx, CELL_GLYPH + g, color(kind, s, 0.2f, i / 14f, time), 0.7f);
			}
		}

		/** A thin horizontal ring of {@code segments} beams (many, so it reads as a smooth circle). */
		private static void ring(Out out, float r, float y, int segments, float width, int color, float alpha) {
			if (alpha <= 0.01f) {
				return;
			}
			float step = (float) (Math.PI * 2 / segments);
			for (int i = 0; i < segments; i++) {
				float a1 = i * step;
				float a2 = a1 + step;
				out.beam(r * (float) Math.cos(a1), y, r * (float) Math.sin(a1), r * (float) Math.cos(a2), y, r * (float) Math.sin(a2), width, color, alpha);
			}
		}

		private void drawStorm(Settings s, Out out) {
			float sz = s.size();
			float r = 0.42f * sz;
			out.sprite(0, 1.0f, 0, 1.3f * sz, color(kind, s, 0.5f, 0, time), 0.05f + 0.04f * (float) Math.abs(Math.sin(time * 17)), GLOW);
			for (Arc arc : arcs) {
				// The jagged path changes every few hundredths of a second (flicker).
				Random jitter = new Random(arc.seed + (long) (arc.age * 30));
				int points = 7;
				float[] xs = new float[points];
				float[] ys = new float[points];
				float[] zs = new float[points];
				for (int i = 0; i < points; i++) {
					float f = i / (float) (points - 1);
					float a = arc.a1 + (arc.a2 - arc.a1) * f;
					float h = arc.h1 + (arc.h2 - arc.h1) * f;
					float rr = r + (i == 0 || i == points - 1 ? 0 : (jitter.nextFloat() - 0.5f) * 0.22f * sz);
					xs[i] = rr * (float) Math.cos(a);
					zs[i] = rr * (float) Math.sin(a);
					ys[i] = h + (i == 0 || i == points - 1 ? 0 : (jitter.nextFloat() - 0.5f) * 0.18f * sz);
				}
				float f = arc.age / arc.life;
				float alpha = (1 - f) * (0.7f + 0.3f * jitter.nextFloat());
				int c = color(kind, s, (arc.seed & 1) == 0 ? 0f : 1f, (arc.seed & 255) / 255f, time);
				for (int i = 0; i < points - 1; i++) {
					out.beam(xs[i], ys[i], zs[i], xs[i + 1], ys[i + 1], zs[i + 1], 0.17f * sz, c, alpha * 0.65f);
					out.beam(xs[i], ys[i], zs[i], xs[i + 1], ys[i + 1], zs[i + 1], 0.05f * sz, 0xFFFFFF, alpha);
				}
				out.sprite(xs[points - 1], ys[points - 1], zs[points - 1], 0.12f * sz, c, alpha, GLOW);
			}
		}

		// ==== Seraph, Sakura, Galaxy, Amethyst, Soulfire, Butterflies, Bass Drop, Fireworks, Spirit Dragon, Silk Ribbons ====

		/** Particle roles that aren't plain shapes (kept in {@link P#shape}). */
		private static final int ROLE_ROCKET = 1000;
		private static final int ROLE_SPARK = 1001;
		private static final int ROLE_WILLOW = 1002;
		private static final int ROLE_FLASH = 1003;
		private static final int ROLE_STREAK = 1004;
		private static final int ROLE_RING = 1005;
		private static final int ROLE_RISER = 1006;

		/** Firework colours when the aura's own colours are chosen. */
		private static final int[] FIREWORK_COLORS = {0xFF4D6D, 0xFFD84D, 0x5CFFB0, 0x6FA8FF, 0xD86CFF, 0xFF8A3D};

		private final float[] debts = new float[3];
		private final List<P> bursts = new ArrayList<>();

		/** Like {@link #count(float, float)}, for a further stream with its own rate. */
		private int count(float t, float perSecond, int slot) {
			debts[slot] += t * perSecond * particleScale;
			int n = (int) debts[slot];
			debts[slot] -= n;
			return n;
		}

		private P spawn(double x, double y, double z, float life, float size, int shape) {
			P p = new P();
			p.x = x;
			p.y = y;
			p.z = z;
			p.life = life;
			p.size = size;
			p.shape = shape;
			add(p);
			return p;
		}

		/** Fades in over {@code 1 / in} seconds and out over the last {@code 1 / out}. */
		private static float fade(P p, float in, float out) {
			return Math.max(0, Math.min(1, Math.min(p.age * in, (p.life - p.age) * out)));
		}

		private static float twinkle(P p, float rate) {
			return 0.55f + 0.45f * sin(p.age * rate + p.seed * 40);
		}

		// -- Emission --

		private void emitSeraph(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			for (int k = count(t, 3.2f * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.3f, 1.05f) * sz;
				P p = spawn(px + Math.cos(a) * r, py + rnd(2.35f, 2.75f), pz + Math.sin(a) * r, rnd(5.5f, 7f), rnd(0.1f, 0.14f) * sz, FEATHER);
				p.vy = -rnd(0.24f, 0.34f);
				p.spin = rnd(1.5f, 2.3f);
			}
			for (int k = count(t, 9 * s.density(), 1); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.25f, 0.95f) * sz;
				P p = spawn(px + Math.cos(a) * r, py + rnd(0.1f, 2.2f), pz + Math.sin(a) * r, rnd(1f, 1.6f), rnd(0.045f, 0.075f) * sz, SPARKLE);
				p.vy = rnd(0.12f, 0.3f);
			}
		}

		private void emitGalaxy(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			for (int k = count(t, 0.7f * s.density(), 0); k > 0; k--) {
				// A shooting star crossing above you.
				float a = rnd(0, TAU);
				float dir = random.nextBoolean() ? 1 : -1;
				float r = 1.3f * sz;
				P p = spawn(px + Math.cos(a) * r, py + rnd(2.3f, 2.9f), pz + Math.sin(a) * r, rnd(0.55f, 0.8f), rnd(0.06f, 0.08f) * sz, ROLE_STREAK);
				p.vx = -sin(a) * 2.2f * dir;
				p.vz = cos(a) * 2.2f * dir;
				p.vy = -rnd(1.0f, 1.5f);
			}
			for (int k = count(t, 10 * s.density(), 1); k > 0; k--) {
				// Star dust rising off the disc.
				float a = rnd(0, TAU);
				float r = (float) Math.sqrt(random.nextFloat()) * 1.3f * sz;
				P p = spawn(px + Math.cos(a) * r, py + 0.06, pz + Math.sin(a) * r, rnd(1.5f, 2.4f), rnd(0.025f, 0.045f) * sz, STAR);
				p.vy = rnd(0.25f, 0.5f);
			}
		}

		private void emitCrystal(float t, Settings s, double px, double py, double pz) {
			int n = shardCount(s);
			for (int k = count(t, 12 * s.density(), 0); k > 0; k--) {
				int i = random.nextInt(n);
				float[] at = shard(i, n, s);
				P p = spawn(px + at[0] + rnd(-0.06f, 0.06f), py + at[1] + rnd(-0.12f, 0.12f), pz + at[2] + rnd(-0.06f, 0.06f), rnd(0.9f, 1.5f),
						rnd(0.035f, 0.06f) * s.size(), SPARKLE);
				p.vx = rnd(-0.1f, 0.1f);
				p.vy = rnd(-0.18f, 0.05f);
				p.vz = rnd(-0.1f, 0.1f);
				p.tint = i;
			}
		}

		private void emitSoul(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			for (int k = count(t, 14 * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.55f, 0.7f) * sz;
				P p = spawn(px + Math.cos(a) * r, py + 0.1, pz + Math.sin(a) * r, rnd(1.2f, 1.8f), rnd(0.035f, 0.055f) * sz, GLOW);
				p.vy = rnd(0.6f, 1.0f);
			}
		}

		private void emitButterflies(float t, Settings s, double px, double py, double pz) {
			int n = butterflyCount(s);
			for (int k = count(t, 10 * s.density(), 0); k > 0; k--) {
				int i = random.nextInt(n);
				float[] at = butterfly(i, s, time);
				P p = spawn(px + at[0], py + at[1], pz + at[2], rnd(1f, 1.6f), rnd(0.03f, 0.05f) * s.size(), SPARKLE);
				p.vx = rnd(-0.08f, 0.08f);
				p.vy = -rnd(0.1f, 0.3f);
				p.vz = rnd(-0.08f, 0.08f);
				p.tint = i;
			}
		}

		private void emitFireworks(float t, Settings s, double px, double py, double pz) {
			for (int k = count(t, 1.1f * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.55f, 0.9f) * s.size();
				P p = spawn(px + Math.cos(a) * r, py + 0.1, pz + Math.sin(a) * r, rnd(0.55f, 0.62f), 0.07f * s.size(), ROLE_ROCKET);
				p.vx = -cos(a) * rnd(0.1f, 0.3f);
				p.vy = rnd(4.2f, 4.6f);
				p.vz = -sin(a) * rnd(0.1f, 0.3f);
			}
		}

		private void burst(P rocket, Settings s) {
			float sz = s.size();
			int type = random.nextInt(3); // 0 peony, 1 ring, 2 golden willow
			int c1 = burstColor(s);
			int c2 = random.nextFloat() < 0.35f ? burstColor(s) : c1;
			P flash = spawn(rocket.x, rocket.y, rocket.z, 0.3f, 0.7f * sz, ROLE_FLASH);
			flash.tint = c1;
			int n = Math.round((type == 1 ? 30 : 44) * Math.min(1.6f, 0.6f + 0.4f * s.density()));
			float speed = (type == 2 ? 1.15f : 1.6f) * sz;
			float tilt = rnd(0.3f, 0.9f);
			float turn = rnd(0, TAU);
			for (int k = 0; k < n; k++) {
				float dx;
				float dy;
				float dz;
				if (type == 1) {
					// A ring, tilted towards you.
					float a = k * TAU / n;
					float rx = cos(a);
					float rz = sin(a);
					float ry = -rz * sin(tilt);
					rz *= cos(tilt);
					dx = rx * cos(turn) - rz * sin(turn);
					dz = rx * sin(turn) + rz * cos(turn);
					dy = ry;
				} else {
					dy = rnd(-1, 1);
					float a = rnd(0, TAU);
					float rr = (float) Math.sqrt(1 - dy * dy);
					dx = rr * cos(a);
					dz = rr * sin(a);
				}
				float v = speed * rnd(0.85f, 1.05f);
				P p = spawn(rocket.x, rocket.y, rocket.z, type == 2 ? rnd(1.6f, 2.1f) : rnd(0.95f, 1.35f), rnd(0.065f, 0.085f) * sz,
						type == 2 ? ROLE_WILLOW : ROLE_SPARK);
				p.vx = dx * v + rocket.vx * 0.3f;
				p.vy = dy * v + rocket.vy * 0.15f;
				p.vz = dz * v + rocket.vz * 0.3f;
				p.tint = type == 2 && s.color() == 0 ? 0xFFC45C : k % 2 == 0 ? c1 : c2;
			}
		}

		private int burstColor(Settings s) {
			if (s.color() == 0) {
				return FIREWORK_COLORS[random.nextInt(FIREWORK_COLORS.length)];
			}
			if (s.color() == RAINBOW) {
				return hsv(random.nextFloat(), 0.7f, 1f);
			}
			return color(kind, s, random.nextFloat(), 0, time);
		}

		private void emitDragon(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			for (int d = 0; d < 2; d++) {
				boolean yin = d == 1;
				float[] head = dragonSpine(time, sz, yin);
				float[] neck = dragonSpine(time - 0.06f, sz, yin);
				float hx = head[0] - neck[0];
				float hy = head[1] - neck[1];
				float hz = head[2] - neck[2];
				float len = Math.max(1e-4f, (float) Math.sqrt(hx * hx + hy * hy + hz * hz));
				hx /= len;
				hy /= len;
				hz /= len;
				for (int k = count(t, 9 * s.density(), d); k > 0; k--) {
					// Breath: sparks blown forward out of the mouth.
					P p = spawn(px + head[0] + hx * 0.15f * sz, py + head[1] + hy * 0.15f * sz, pz + head[2] + hz * 0.15f * sz, rnd(0.5f, 0.8f),
							rnd(0.05f, 0.08f) * sz, GLOW);
					float v = rnd(0.8f, 1.4f);
					p.vx = hx * v + rnd(-0.35f, 0.35f);
					p.vy = hy * v + rnd(-0.2f, 0.35f);
					p.vz = hz * v + rnd(-0.35f, 0.35f);
					p.tint = d;
				}
			}
			for (int k = count(t, 6 * s.density(), 2); k > 0; k--) {
				// Pearls of light shed from the bodies.
				int d = random.nextInt(2);
				float[] at = dragonSpine(time - rnd(0.2f, 3.4f), sz, d == 1);
				P p = spawn(px + at[0], py + at[1], pz + at[2], rnd(1f, 1.5f), rnd(0.035f, 0.055f) * sz, SPARKLE);
				p.vy = -rnd(0.05f, 0.2f);
				p.tint = d;
			}
		}

		private void emitRibbons(float t, Settings s, double px, double py, double pz) {
			int n = ribbonCount(s);
			for (int k = count(t, 14 * s.density(), 0); k > 0; k--) {
				int i = random.nextInt(n);
				float f = rnd(0.1f, 0.9f);
				float[] at = ribbonPoint(i, n, f, s);
				P p = spawn(px + at[0], py + at[1], pz + at[2], rnd(1f, 1.6f), rnd(0.03f, 0.05f) * s.size(), random.nextInt(3) == 0 ? SPARKLE : GLOW);
				p.vx = rnd(-0.06f, 0.06f);
				p.vy = rnd(-0.08f, 0.1f);
				p.vz = rnd(-0.06f, 0.06f);
				p.rot = f;
			}
		}

		// -- Bass Drop: bars that follow a beat, shockwaves on the kicks --

		private static final int BARS = 32;
		private static final float BEAT = 0.47f;
		private final float[] barLevel = new float[BARS];
		private final float[] barPeak = new float[BARS];
		private final float[] peakFall = new float[BARS];
		private int lastBeat = -1;

		private float kick() {
			return (float) Math.exp(-(time % BEAT) / BEAT * 7);
		}

		private void updateBass(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			float env = kick();
			for (int i = 0; i < BARS; i++) {
				// A made-up spectrum: the kick lifts everything (most of all the bass bars), the rest wobbles.
				float bass = (float) Math.pow(Math.abs(cos(i * TAU / BARS * 0.5f)), 3);
				float target = 0.12f + env * (0.35f + 0.5f * bass) * (0.75f + 0.25f * sin(i * 0.9f + time * 2.1f))
						+ 0.22f * (0.5f + 0.5f * sin(time * 7.3f + i * 1.7f)) * (0.5f + 0.5f * sin(time * 3.1f - i * 0.6f));
				barLevel[i] = target > barLevel[i] ? target : Math.max(target, barLevel[i] - 2.2f * t);
				if (barLevel[i] >= barPeak[i]) {
					barPeak[i] = barLevel[i];
					peakFall[i] = 0;
				} else {
					peakFall[i] += 2.5f * t;
					barPeak[i] = Math.max(barLevel[i], barPeak[i] - peakFall[i] * t);
				}
			}
			int beat = (int) (time / BEAT);
			if (beat != lastBeat) {
				boolean drop = lastBeat >= 0 && beat % 4 == 0;
				lastBeat = beat;
				spawn(px, py + 0.04, pz, 0.65f, 0.3f * sz, ROLE_RING);
				if (drop) {
					// Every fourth kick: a ring rides up your body and sparks fly off the bars.
					spawn(px, py + 0.05, pz, 0.6f, 0.58f * sz, ROLE_RISER).vy = 3.6f;
					for (int k = 0; k < Math.round(12 * s.density()); k++) {
						float a = rnd(0, TAU);
						float r = 0.8f * sz;
						P p = spawn(px + Math.cos(a) * r, py + rnd(0.3f, 0.7f), pz + Math.sin(a) * r, rnd(0.5f, 0.75f), rnd(0.04f, 0.06f) * sz, SPARKLE);
						p.vx = cos(a) * rnd(1f, 1.8f);
						p.vy = rnd(1f, 2f);
						p.vz = sin(a) * rnd(1f, 1.8f);
					}
				}
			}
		}

		// -- Motion --

		private void move2(P p, float t, double px, double pz) {
			switch (kind) {
				case SERAPH -> {
					if (p.shape == FEATHER) {
						// A falling feather swings like a pendulum, tilting with each swing.
						float phase = p.age * p.spin + p.seed * 20;
						float axis = p.seed * TAU;
						p.rot = 0.85f * sin(phase);
						p.vx = cos(axis) * cos(phase) * 0.3f;
						p.vz = sin(axis) * cos(phase) * 0.3f;
					}
				}
				case GALAXY -> {
					if (p.shape == STAR) {
						double dx = p.x - px;
						double dz = p.z - pz;
						double w = 0.45 * t;
						p.x = px + dx * Math.cos(w) - dz * Math.sin(w);
						p.z = pz + dx * Math.sin(w) + dz * Math.cos(w);
					}
				}
				case SOUL -> {
					p.vx = sin(p.age * 4 + p.seed * 10) * 0.15f;
					p.vz = cos(p.age * 3.4f + p.seed * 7) * 0.15f;
				}
				case BASS -> {
					if (p.shape == SPARKLE) {
						p.vy -= 5f * t;
					}
				}
				case FIREWORK -> {
					switch (p.shape) {
						case ROLE_ROCKET -> {
							p.vy -= 3f * t;
							p.vx += sin(p.age * 30 + p.seed * 40) * 0.6f * t;
						}
						case ROLE_SPARK -> {
							float drag = Math.max(0, 1 - 1.5f * t);
							p.vx *= drag;
							p.vy = p.vy * drag - 1.6f * t;
							p.vz *= drag;
						}
						case ROLE_WILLOW -> {
							float drag = Math.max(0, 1 - 1.1f * t);
							p.vx *= drag;
							p.vy = p.vy * drag - 1.2f * t;
							p.vz *= drag;
						}
						default -> {
						}
					}
				}
				case RAIN -> {
					if (p.shape == ROLE_DROPLET) {
						p.vy -= 6f * t;
					}
				}
				case BLADES -> {
					if (p.shape == SPARKLE) {
						p.vy -= 5f * t;
					}
				}
				case LANTERN -> {
					if (p.shape == LANTERN) {
						p.vx = sin(p.age * p.spin + p.seed * 10) * 0.06f;
						p.vz = cos(p.age * p.spin * 0.8f + p.seed * 7) * 0.06f;
						p.rot = sin(p.age * p.spin + p.seed * 10) * 0.08f;
					}
				}
				case CHRONO -> {
					double dx = p.x - px;
					double dz = p.z - pz;
					double w = 0.8 * t;
					p.x = px + dx * Math.cos(w) - dz * Math.sin(w);
					p.z = pz + dx * Math.sin(w) + dz * Math.cos(w);
				}
				case LUCKY -> {
					if (p.shape == COIN) {
						p.vy -= 5.5f * t;
						p.rot += p.spin * t;
						float drag = Math.max(0, 1 - 0.6f * t);
						p.vx *= drag;
						p.vz *= drag;
					}
				}
				case PYJAMA -> {
					if (p.shape == SNOOZE) {
						// Swaying from side to side as it floats up, like a lullaby.
						p.vx = sin(p.age * p.spin + p.seed * 9) * 0.14f;
						p.rot = 0.35f * sin(p.age * p.spin + p.seed * 9);
					} else if (p.shape == SMOKE) {
						// Clouds drift slowly round you.
						double dx = p.x - px;
						double dz = p.z - pz;
						double w = 0.18 * t;
						p.x = px + dx * Math.cos(w) - dz * Math.sin(w);
						p.z = pz + dx * Math.sin(w) + dz * Math.cos(w);
					}
				}
				case DRAGON -> {
					if (p.shape == GLOW) {
						float drag = Math.max(0, 1 - 1.8f * t);
						p.vx *= drag;
						p.vy = p.vy * drag + 0.3f * t;
						p.vz *= drag;
					}
				}
				case PAYDAY, COSMOS, RUNES, TOXIC, STACKER, SATELLITE, DOMINOES, ISLES -> moveVoxel(p, t, px, pz);
				case BEES, COASTER, LIBRARY, HEARTS, BUBBLES, REEF, BLAZE, SNOWFLAKES, GEMS, WYRM, ARMORY, MONARCHS, IMPERIAL, JUKEBOX, LEVELUP, SAKURA,
						WILDFIRE, RIPTIDE, OVERGROWTH, VOLTAGE, SPIRITFIRE, CRESCENT, CYCLONE, SHADE, FROSTBITE, STARBURST,
						BLACKHOLE, PLANETS, NEBULA, NIGHTWING, JELLYFISH, UFO, GLITCH, GHOSTS, ARCADE, TEMPEST -> {
					if (p.shape == ROLE_VBIT) {
						p.vy -= 5.5f * t;
					} else {
						moveModels(p, t, px, pz);
					}
				}
				default -> {
				}
			}
		}

		// -- Drawing --

		private void drawParticle(P p, Settings s, float x, float y, float z, float f, Out out) {
			switch (kind) {
				case SERAPH -> {
					if (p.shape == FEATHER) {
						int c = color(kind, s, 0.1f + 0.35f * p.seed, p.seed, time);
						out.sprite(x, y, z, p.size, c, fade(p, 1.2f, 0.8f) * 0.9f, FEATHER | UPRIGHT, p.rot);
						out.sprite(x, y, z, p.size * 1.4f, c, fade(p, 1.2f, 0.8f) * 0.12f, GLOW | UPRIGHT);
					} else {
						out.sprite(x, y, z, p.size, color(kind, s, 0.7f, p.seed, time), fade(p, 4, 2) * twinkle(p, 9), SPARKLE);
					}
				}
				case GALAXY -> {
					if (p.shape == ROLE_STREAK) {
						int c = color(kind, s, 0.15f, p.seed, time);
						float a = (float) Math.sin(Math.PI * f);
						out.beam(x, y, z, x - p.vx * 0.22f, y - p.vy * 0.22f, z - p.vz * 0.22f, 0.035f * s.size(), c, a * 0.6f);
						out.sprite(x, y, z, p.size, mix(c, 0xFFFFFF, 0.5f), a, SPARKLE);
					} else {
						out.sprite(x, y, z, p.size, color(kind, s, 0.2f + 0.6f * p.seed, p.seed, time), fade(p, 3, 1.5f) * twinkle(p, 7), STAR);
					}
				}
				case CRYSTAL -> out.sprite(x, y, z, p.size * (1 - 0.4f * f), mix(color(kind, s, p.seed, p.tint / 8f, time), 0xFFFFFF, 0.35f),
						fade(p, 6, 2) * twinkle(p, 11), SPARKLE);
				case SOUL -> out.sprite(x, y, z, p.size * (1 - 0.5f * f), color(kind, s, 0.2f + 0.5f * p.seed, p.seed, time),
						(float) Math.pow(1 - f, 1.2) * twinkle(p, 14), GLOW);
				case BUTTERFLY -> out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.tint / 6f, time), fade(p, 6, 1.6f) * twinkle(p, 12), SPARKLE);
				case BASS -> {
					switch (p.shape) {
						case ROLE_RING -> {
							// The shockwave: a flat ring racing out across the ground.
							float r = (0.35f + p.age * 3.4f) * s.size();
							out.sprite(x, y, z, r / 0.74f, color(kind, s, f, 0, time), (float) Math.pow(1 - f, 1.5) * 0.9f, HALO | FLAT);
						}
						case ROLE_RISER -> {
							float r = (p.size + 0.1f * f) / 0.74f;
							out.sprite(x, y, z, r, color(kind, s, 1 - f, 0.5f, time), (float) Math.sin(Math.PI * f) * 0.95f, HALO | FLAT);
						}
						default -> out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), 1 - f, SPARKLE);
					}
				}
				case FIREWORK -> drawFireworkParticle(p, s, x, y, z, f, out);
				case DRAGON -> {
					int c = dragonGlow(s, p.tint == 1, 0.2f + 0.5f * f);
					if (p.shape == GLOW) {
						out.sprite(x, y, z, p.size * (0.6f + 1.2f * f), c, (float) Math.pow(1 - f, 1.3) * 0.85f, GLOW);
					} else {
						out.sprite(x, y, z, p.size, c, fade(p, 5, 1.5f) * twinkle(p, 10), SPARKLE);
					}
				}
				case RIBBON -> out.sprite(x, y, z, p.size, color(kind, s, p.rot, p.seed, time), fade(p, 5, 1.6f) * twinkle(p, 10), p.shape);
				case RAIN -> {
					int c = color(kind, s, 0.25f, p.seed, time);
					switch (p.shape) {
						case ROLE_RAIN -> out.beam(x, y, z, x, y + p.size, z, 0.022f * s.size(), c, 0.75f);
						case ROLE_SPLASH -> out.sprite(x, y, z, (0.02f + f * p.size) / 0.74f, mix(c, 0xFFFFFF, 0.4f), (1 - f) * 0.7f, HALO | FLAT);
						default -> out.sprite(x, y, z, p.size, c, 1 - f, GLOW);
					}
				}
				case KOI -> out.sprite(x, y, z, p.size, 0xFFFFFF, fade(p, 6, 3) * twinkle(p, 12) * 0.8f, SPARKLE | FLAT);
				case BLADES -> {
					if (p.shape == ROLE_RING) {
						float r = (0.1f + p.age * 2.4f) * s.size();
						out.sprite(x, y, z, r / 0.74f, mix(color(kind, s, 0.5f, 0, time), 0xFFFFFF, 0.3f), (float) Math.pow(1 - f, 1.4) * 0.9f, HALO | FLAT);
					} else {
						out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), 1 - f, SPARKLE);
					}
				}
				case LANTERN -> {
					if (p.shape == LANTERN) {
						float alpha = fade(p, 1, 0.6f);
						float flicker = 0.85f + 0.15f * sin(p.age * 13 + p.seed * 30);
						out.sprite(x, y, z, p.size * 2.4f, color(kind, s, 0.6f, p.seed, time), alpha * 0.32f * flicker, GLOW);
						out.sprite(x, y, z, p.size, color(kind, s, 0.15f + 0.3f * p.seed, p.seed, time), alpha * 0.95f, LANTERN | UPRIGHT, p.rot);
						out.sprite(x, y - p.size * 0.5f, z, p.size * 0.35f, 0xFFF2C0, alpha * flicker, GLOW);
					} else {
						out.sprite(x, y, z, p.size * (1 - 0.5f * f), color(kind, s, 0.3f + 0.5f * f, p.seed, time), (1 - f) * twinkle(p, 14), GLOW);
					}
				}
				case CHRONO -> out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), fade(p, 3, 1.5f) * twinkle(p, 9), p.shape);
				case LUCKY -> {
					if (p.shape == COIN) {
						coin(out, x, y, z, p.rot, p.size * Math.min(1f, (1 - f) * 5), paint(s, 0xFFC531, 0.2f, p.seed));
					} else {
						drawModelParticle(p, s, x, y, z, f, out);
					}
				}
				case PYJAMA -> {
					if (p.shape == SNOOZE) {
						// Growing as it rises and fades.
						out.sprite(x, y, z, p.size * (1 + 0.7f * f), mix(color(kind, s, 0.15f, p.seed, time), 0xFFFFFF, 0.25f), fade(p, 2, 1) * 0.95f,
								SNOOZE | FACING, p.rot);
					} else if (p.shape == SMOKE) {
						out.sprite(x, y, z, p.size, mix(color(kind, s, 1f, p.seed, time), 0xFFFFFF, 0.55f), fade(p, 1, 0.8f) * 0.32f, SMOKE);
					} else {
						out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), fade(p, 3, 2) * twinkle(p, 7), STAR);
					}
				}
				case PAYDAY, COSMOS, RUNES, TOXIC, STACKER, SATELLITE, DOMINOES, ISLES -> drawVoxelParticle(p, s, x, y, z, f, out);
				case BEES, COASTER, LIBRARY, HEARTS, BUBBLES, REEF, BLAZE, SNOWFLAKES, GEMS, WYRM, ARMORY, MONARCHS, IMPERIAL, JUKEBOX, LEVELUP, SAKURA,
						WILDFIRE, RIPTIDE, OVERGROWTH, VOLTAGE, SPIRITFIRE, CRESCENT, CYCLONE, SHADE, FROSTBITE, STARBURST,
						BLACKHOLE, PLANETS, NEBULA, NIGHTWING, JELLYFISH, UFO, GLITCH, GHOSTS, ARCADE, TEMPEST -> drawModelParticle(p, s, x, y, z, f, out);
				default -> {
				}
			}
		}

		private void drawFireworkParticle(P p, Settings s, float x, float y, float z, float f, Out out) {
			float sz = s.size();
			switch (p.shape) {
				case ROLE_ROCKET -> {
					// A bright head with a short burning tail.
					out.beam(x, y, z, x - p.vx * 0.14f, y - p.vy * 0.14f, z - p.vz * 0.14f, 0.05f * sz, 0xFFB347, 0.6f);
					for (int k = 1; k <= 3; k++) {
						float back = 0.05f * k;
						out.sprite(x - p.vx * back, y - p.vy * back, z - p.vz * back, 0.05f * sz * (1 - k / 4f), 0xFF9A3D, 0.45f, GLOW);
					}
					out.sprite(x, y, z, p.size, 0xFFF1C2, 1f, GLOW);
				}
				case ROLE_FLASH -> out.sprite(x, y, z, p.size * (1 + f * 1.5f), mix(p.tint, 0xFFFFFF, 0.55f), (1 - f) * 0.7f, GLOW);
				default -> {
					// A spark: white-hot as it leaves, then its colour; crackling as it dies. Willows sag and go gold.
					boolean willow = p.shape == ROLE_WILLOW;
					int c = mix(0xFFFFFF, p.tint, Math.min(1, p.age * 5));
					float alpha = (float) Math.pow(1 - f, 1.1);
					if (f > 0.55f && sin(p.age * 55 + p.seed * 80) < 0) {
						alpha *= 0.15f;
					}
					float trail = willow ? 0.12f : 0.07f;
					out.beam(x, y, z, x - p.vx * trail, y - p.vy * trail, z - p.vz * trail, p.size * 0.7f, p.tint, alpha * 0.55f);
					out.sprite(x, y, z, p.size * 2.2f * (1 - 0.35f * f), p.tint, alpha * 0.3f, GLOW);
					out.sprite(x, y, z, p.size * (1 - 0.35f * f), c, alpha, SPARKLE);
				}
			}
		}

		private void drawSeraph(Settings s, Out out) {
			float sz = s.size();
			// The halo, floating and glowing above your head.
			float hy = 2.17f + 0.03f * sin(time * 1.6f);
			float hr = 0.4f * (0.8f + 0.2f * sz);
			float shimmer = 0.5f + 0.5f * sin(time * 2.3f);
			out.sprite(0, hy, 0, hr, color(kind, s, 0.55f, 0, time), 0.95f, HALO | FLAT);
			out.sprite(0, hy, 0, hr * 1.12f, color(kind, s, 0.2f, 0, time), 0.25f + 0.2f * shimmer, HALO | FLAT);
			out.sprite(0, hy, 0, hr * 1.4f, color(kind, s, 0.8f, 0, time), 0.25f, DISC);
			for (int i = 0; i < 6; i++) {
				float a = i * TAU / 6 + time * 0.8f;
				float tw = (float) Math.pow(0.5 + 0.5 * Math.sin(time * 3.2f + i * 2.1f), 3);
				out.sprite(hr * 0.74f * cos(a), hy, hr * 0.74f * sin(a), (0.04f + 0.06f * tw) * sz, mix(color(kind, s, 0.3f, i / 6f, time), 0xFFFFFF, 0.4f),
						0.4f + 0.6f * tw, SPARKLE);
			}
			// Soft light falling around you.
			for (int i = 0; i < 9; i++) {
				float a = i * TAU / 9 + time * 0.15f;
				float r = (0.6f + 0.18f * sin(i * 2.7f)) * sz;
				float glow = 0.5f + 0.5f * sin(time * 1.3f + i * 2.1f);
				int c = color(kind, s, 0.15f, i / 9f, time);
				float x = r * cos(a);
				float z = r * sin(a);
				out.beam(x, 2.75f, z, x * 1.08f, 1.35f, z * 1.08f, 0.22f * sz, c, 0.075f * glow);
				out.beam(x * 1.08f, 1.35f, z * 1.08f, x * 1.15f, 0.02f, z * 1.15f, 0.22f * sz, c, 0.035f * glow);
			}
			out.sprite(0, 0.03f, 0, 1.15f * sz, color(kind, s, 0.5f, 0, time), 0.2f, DISC);
			out.sprite(0, 0.04f, 0, 0.9f * sz / 0.74f, color(kind, s, 0.6f, 0, time), 0.15f + 0.1f * shimmer, HALO | FLAT);
		}

		private void drawGalaxy(Settings s, Out out) {
			float sz = s.size();
			float big = 1.35f * sz;
			// The bright core and the glow of the disc.
			out.sprite(0, 0.04f, 0, 0.7f * sz, color(kind, s, 0f, 0, time), 0.7f, DISC);
			out.sprite(0, 0.03f, 0, big * 1.1f, color(kind, s, 0.6f, 0, time), 0.24f, DISC);
			// Nebula clouds along the two arms.
			for (int j = 0; j < 14; j++) {
				int arm = j % 2;
				float rf = 0.22f + 0.75f * ((j / 2) / 6f);
				float a = arm * (float) Math.PI + rf * 3.4f + time * 0.55f / (0.35f + rf);
				out.sprite(rf * big * cos(a), 0.05f, rf * big * sin(a), (0.36f + 0.18f * rf) * sz, color(kind, s, 0.25f + 0.7f * rf, j / 14f, time),
						0.38f + 0.08f * sin(time + j), SMOKE | FLAT, a + time * 0.1f);
			}
			// Stars: two spiral arms, the inner part turning faster.
			int stars = Math.max(40, Math.min(220, Math.round(110 * s.density())));
			for (int i = 0; i < stars; i++) {
				float h1 = hash(i, 1);
				float h2 = hash(i, 2);
				float rf = 0.12f + 0.88f * (float) Math.sqrt(h1);
				float a = (i % 2) * (float) Math.PI + rf * 3.4f + (h2 - 0.5f) * 0.6f * (1.2f - rf * 0.5f) + time * 0.55f / (0.35f + rf);
				float y = 0.05f + (hash(i, 3) - 0.5f) * 0.08f * (1 - rf);
				float tw = 0.7f + 0.3f * sin(time * 3 + i * 1.3f);
				int shape = i % 9 == 0 ? SPARKLE : STAR;
				out.sprite(rf * big * cos(a), y, rf * big * sin(a), (0.034f + 0.045f * hash(i, 4)) * sz * tw, color(kind, s, rf, h1, time),
						0.55f + 0.45f * tw, shape);
			}
		}

		private static float hash(int i, int salt) {
			int h = i * 0x27d4eb2d + salt * 0x165667b1;
			h ^= h >>> 15;
			h *= 0x85ebca6b;
			h ^= h >>> 13;
			return (h & 0xFFFFFF) / (float) 0x1000000;
		}

		private static int shardCount(Settings s) {
			return Math.max(4, Math.min(12, Math.round(7 * (0.6f + 0.4f * s.density()))));
		}

		/** Where crystal {@code i} of {@code n} floats right now (player space). */
		private float[] shard(int i, int n, Settings s) {
			float a = i * TAU / n + time * 0.35f;
			float r = (0.74f + 0.06f * sin(time * 0.8f + i * 1.7f)) * s.size();
			float y = 0.5f + ((i * 0.618f) % 1f) * 1.3f + 0.08f * sin(time * 1.4f + i * 2.3f);
			return new float[] {r * cos(a), y, r * sin(a)};
		}

		private void drawCrystal(Settings s, Out out) {
			float sz = s.size();
			int n = shardCount(s);
			for (int i = 0; i < n; i++) {
				float[] at = shard(i, n, s);
				float size = (0.2f + 0.09f * hash(i, 5)) * sz;
				int c = color(kind, s, hash(i, 6), i / (float) n, time);
				out.sprite(at[0], at[1], at[2], size * 1.7f, color(kind, s, 1f, i / (float) n, time), 0.24f, GLOW);
				out.sprite(at[0], at[1], at[2], size, c, 0.92f, SHARD | UPRIGHT, 0.25f * sin(time * 0.9f + i) + time * 0.4f * (i % 2 == 0 ? 1 : -1) * 0.3f);
				// Now and then light catches it.
				float glint = (float) Math.pow(Math.max(0, Math.sin(time * 1.7f + i * 2.4f)), 24);
				if (glint > 0.02f) {
					out.sprite(at[0], at[1] + size * 0.3f, at[2], 0.14f * sz * glint, mix(c, 0xFFFFFF, 0.6f), glint, SPARKLE);
				}
			}
			// A ring of small crystals on the ground, a pulse running round it.
			out.sprite(0, 0.03f, 0, 1.3f * sz, color(kind, s, 0.9f, 0, time), 0.15f, DISC);
			out.sprite(0, 0.04f, 0, 0.95f * sz / 0.74f, color(kind, s, 0.7f, 0, time), 0.22f, HALO | FLAT);
			for (int i = 0; i < 12; i++) {
				float a = i * TAU / 12 + time * 0.1f;
				float pulse = (float) Math.pow(0.5 + 0.5 * Math.sin(time * 2.2f - i * 0.9f), 3);
				out.sprite(0.62f * sz * cos(a), 0.05f, 0.62f * sz * sin(a), 0.09f * sz, color(kind, s, 0.3f + 0.5f * pulse, i / 12f, time),
						0.45f + 0.55f * pulse, SHARD | FLAT, -a - (float) Math.PI / 2);
			}
		}

		private static int wispCount(Settings s) {
			return Math.max(3, Math.min(6, Math.round(4 * (0.5f + 0.5f * s.density()))));
		}

		/** Where soul wisp {@code i} is at time {@code tt} (player space). */
		private static float[] wisp(int i, int n, float tt, Settings s) {
			float dir = i % 2 == 0 ? 1 : -1;
			float a = tt * (0.9f + 0.15f * i) * dir + i * TAU / n;
			float r = (0.75f + 0.15f * sin(tt * 1.3f + i * 2)) * s.size();
			float y = 0.95f + 0.55f * sin(tt * 0.8f + i * 1.9f) + 0.1f * sin(tt * 2.6f + i);
			return new float[] {r * cos(a), y, r * sin(a)};
		}

		private void drawSoul(Settings s, Out out) {
			float sz = s.size();
			int n = wispCount(s);
			for (int i = 0; i < n; i++) {
				// Ghostly smoke trailing behind, spreading as it fades.
				for (int k = 12; k >= 1; k--) {
					float[] q = wisp(i, n, time - k * 0.045f, s);
					float fade = 1 - k / 13f;
					out.sprite(q[0], q[1] + k * 0.012f, q[2], (0.08f + k * 0.012f) * sz, color(kind, s, 0.3f + 0.7f * k / 12f, i / (float) n, time),
							0.3f * fade, SMOKE, k * 0.5f + time);
				}
				float[] p = wisp(i, n, time, s);
				float flicker = 0.9f + 0.1f * sin(time * 19 + i * 5);
				int c = color(kind, s, 0.25f, i / (float) n, time);
				out.sprite(p[0], p[1], p[2], 0.3f * sz, color(kind, s, 0.7f, i / (float) n, time), 0.3f, GLOW);
				out.sprite(p[0], p[1] + 0.05f * sz, p[2], 0.17f * sz * flicker, c, 0.95f, FLAME | UPRIGHT);
				out.sprite(p[0], p[1], p[2], 0.06f * sz, mix(c, 0xFFFFFF, 0.7f), 0.9f, GLOW);
			}
			// A ring of small soul flames at your feet.
			out.sprite(0, 0.03f, 0, 1.25f * sz, color(kind, s, 1f, 0, time), 0.2f + 0.05f * sin(time * 1.7f), DISC);
			for (int i = 0; i < 18; i++) {
				float a = i * TAU / 18 + time * 0.2f;
				float h = (0.07f + 0.04f * (0.5f + 0.5f * sin(time * (9 + i % 5) + i * 3))) * sz;
				out.sprite(0.62f * sz * cos(a), h * 0.8f, 0.62f * sz * sin(a), h, color(kind, s, 0.15f + 0.6f * ((i % 3) / 2f), i / 18f, time), 0.75f,
						FLAME | UPRIGHT);
			}
		}

		private static int butterflyCount(Settings s) {
			return Math.max(2, Math.min(8, Math.round(5 * (0.5f + 0.5f * s.density()))));
		}

		/** Where butterfly {@code i} flies at time {@code tt} (player space). */
		private static float[] butterfly(int i, Settings s, float tt) {
			float dir = i % 2 == 0 ? 1 : -1;
			float a = tt * 0.55f * dir + i * 2.4f + 0.4f * sin(tt * 0.9f + i);
			float r = (0.8f + 0.2f * sin(tt * 0.7f + i * 1.3f)) * s.size();
			float y = 1.05f + 0.45f * sin(tt * 0.5f + i * 2.2f) + 0.04f * sin(tt * 14 + i * 1.7f);
			return new float[] {r * cos(a), y, r * sin(a)};
		}

		private void drawButterflies(Settings s, Out out) {
			float sz = s.size();
			int n = butterflyCount(s);
			out.sprite(0, 0.03f, 0, 1.1f * sz, color(kind, s, 0.5f, 0, time), 0.12f, DISC);
			for (int i = 0; i < n; i++) {
				float[] p = butterfly(i, s, time);
				float[] ahead = butterfly(i, s, time + 0.03f);
				// Heading along its path (kept fairly level), sideways and up from there.
				float hx = ahead[0] - p[0];
				float hy = (ahead[1] - p[1]) * 0.3f;
				float hz = ahead[2] - p[2];
				float hl = Math.max(1e-5f, (float) Math.sqrt(hx * hx + hy * hy + hz * hz));
				hx /= hl;
				hy /= hl;
				hz /= hl;
				float sxl = (float) Math.sqrt(hx * hx + hz * hz);
				float sx = hz / Math.max(1e-5f, sxl);
				float szz = -hx / Math.max(1e-5f, sxl);
				// Wings beating: from nearly flat to nearly closed above the back.
				float flap = 0.1f + 1.1f * (0.5f + 0.5f * sin(time * 14 + i * 1.7f));
				float span = 0.17f * sz;
				float length = 0.18f * sz;
				int c = color(kind, s, 0.15f + 0.7f * hash(i, 7), i / (float) n, time);
				for (int side = -1; side <= 1; side += 2) {
					float wx = sx * side * cos(flap);
					float wy = sin(flap);
					float wz = szz * side * cos(flap);
					float cx = p[0] + wx * span;
					float cy = p[1] + wy * span;
					float cz = p[2] + wz * span;
					float ux = wx * span;
					float uy = wy * span;
					float uz = wz * span;
					float vx = hx * length;
					float vy = hy * length;
					float vz = hz * length;
					out.quad(new float[] {cx - ux + vx, cy - uy + vy, cz - uz + vz, cx - ux - vx, cy - uy - vy, cz - uz - vz, cx + ux - vx, cy + uy - vy,
							cz + uz - vz, cx + ux + vx, cy + uy + vy, cz + uz + vz}, CELL_WING, c, 0.92f);
				}
				out.beam(p[0] - hx * 0.07f * sz, p[1] - hy * 0.07f * sz, p[2] - hz * 0.07f * sz, p[0] + hx * 0.07f * sz, p[1] + hy * 0.07f * sz,
						p[2] + hz * 0.07f * sz, 0.03f * sz, mix(c, 0xFFFFFF, 0.6f), 0.85f);
				out.sprite(p[0], p[1], p[2], 0.22f * sz, c, 0.4f, GLOW);
			}
		}

		private void drawBass(Settings s, Out out) {
			float sz = s.size();
			float env = kick();
			out.sprite(0, 0.03f, 0, 1.3f * sz, color(kind, s, 0.3f, 0, time), 0.12f + 0.3f * env, DISC);
			float r = 0.8f * sz;
			for (int i = 0; i < BARS; i++) {
				float a = i * TAU / BARS + time * 0.1f;
				float x = r * cos(a);
				float z = r * sin(a);
				float top = 0.05f + 1.0f * barLevel[i] * sz;
				// Coloured from the first colour at the floor to the second at the top.
				for (int k = 0; k < 3; k++) {
					float y0 = 0.03f + (top - 0.03f) * k / 3f;
					float y1 = 0.03f + (top - 0.03f) * (k + 1) / 3f;
					out.beam(x, y0, z, x, y1, z, 0.09f * sz, color(kind, s, (k + 0.5f) / 3f * Math.min(1, barLevel[i] * 1.3f), i / (float) BARS, time), 0.85f);
				}
				float peak = 0.05f + 1.0f * barPeak[i] * sz + 0.04f;
				out.beam(x, peak, z, x, peak + 0.03f, z, 0.1f * sz, mix(color(kind, s, 1f, i / (float) BARS, time), 0xFFFFFF, 0.5f), 0.95f);
			}
		}

		/**
		 * A dragon's spine at {@code u} (its head is at u = time; the body trails behind). Yin flies half a turn
		 * behind yang, rising where yang dips, so the two chase each other round you.
		 */
		private static float[] dragonSpine(float u, float sz, boolean yin) {
			float a = u * 0.95f + (yin ? (float) Math.PI : 0);
			float r = (0.95f + 0.13f * sin(u * 2.1f + (yin ? 1.5f : 0))) * sz;
			float y = 1.05f + (yin ? -0.45f : 0.45f) * sin(u * 0.83f) + 0.12f * sin(u * 2.9f + (yin ? 2 : 0));
			return new float[] {r * cos(a), y, r * sin(a)};
		}

		/** The light a dragon gives off: yang warm white (or the chosen colour, lightened), yin the second colour. */
		private int dragonGlow(Settings s, boolean yin, float f) {
			if (s.color() == RAINBOW) {
				return color(kind, s, f, yin ? 0.5f : 0f, time + (yin ? 6 : 0));
			}
			int c = color(kind, s, yin ? 1f : 0f, 0, time);
			return yin ? mix(c, 0x000000, 0.15f * f) : mix(c, 0xFFE7B0, 0.25f * f);
		}

		/** A dragon's body: yang glows white-hot through, yin is dark inside its light. */
		private int dragonCore(Settings s, boolean yin, float f) {
			return yin ? mix(dragonGlow(s, true, f), 0x07060C, 0.88f) : mix(dragonGlow(s, false, f), 0xFFFFFF, 0.55f);
		}

		private void drawDragon(Settings s, Out out) {
			float sz = s.size();
			// The yin-yang turning on the ground: the light half in yang's colour, the dark half filled in with yin's.
			float turn = time * 0.6f;
			if (!Float.isNaN(ground)) {
				out.sprite(0, ground + 0.035f, 0, 0.95f * sz, dragonGlow(s, false, 0), 0.6f, TAIJI | FLAT, turn);
				out.sprite(0, ground + 0.04f, 0, 0.95f * sz, dragonCore(s, true, 0), 0.75f, TAIJI | FLAT, turn + (float) Math.PI);
				out.sprite(0, ground + 0.03f, 0, 1.4f * sz, dragonGlow(s, true, 0.5f), 0.14f, DISC);
			}
			drawDragon(s, out, false);
			drawDragon(s, out, true);
		}

		private void drawDragon(Settings s, Out out, boolean yin) {
			float sz = s.size();
			int segments = 42;
			float step = 0.085f;
			float[][] spine = new float[segments + 1][];
			for (int k = 0; k <= segments; k++) {
				spine[k] = dragonSpine(time - k * step, sz, yin);
			}
			// The body: a tube thickest behind the head, tapering to the tail, scales shimmering along it.
			for (int k = 0; k < segments; k++) {
				float f = k / (float) segments;
				float thick = sz * 0.105f * (k < 4 ? 0.75f + k * 0.07f : 1 - (k - 4) / (float) (segments - 4) * 0.85f);
				float[] a = spine[k];
				float[] b = spine[k + 1];
				int c = dragonGlow(s, yin, f);
				float wave = 0.5f + 0.5f * sin(time * 6 - k * 0.6f);
				out.beam(a[0], a[1], a[2], b[0], b[1], b[2], thick * 3, c, yin ? 0.45f : 0.38f);
				out.beam(a[0], a[1], a[2], b[0], b[1], b[2], thick * 1.1f, dragonCore(s, yin, f), yin ? 0.95f : 0.9f);
				out.sprite(a[0], a[1], a[2], thick * 1.6f, c, (yin ? 0.2f : 0.3f) + 0.3f * wave, GLOW);
				if (k % 2 == 0 && k > 2) {
					// Dorsal spines.
					out.sprite(a[0], a[1] + thick * 1.4f, a[2], thick * 0.9f, mix(c, 0xFFFFFF, 0.3f), 0.5f + 0.4f * wave, STAR);
				}
			}
			int c0 = dragonGlow(s, yin, 0);
			// The tail fin.
			float[] tail = spine[segments];
			float[] before = spine[segments - 1];
			float tx = tail[0] - before[0];
			float tz = tail[2] - before[2];
			float tl = Math.max(1e-5f, (float) Math.sqrt(tx * tx + tz * tz));
			for (int k = -1; k <= 1; k++) {
				float ex = tail[0] + tx / tl * 0.16f * sz;
				float ey = tail[1] + k * 0.08f * sz;
				float ez = tail[2] + tz / tl * 0.16f * sz;
				out.beam(tail[0], tail[1], tail[2], ex, ey, ez, 0.025f * sz, dragonGlow(s, yin, 1f), 0.6f);
			}
			// The head: snout, glowing eyes, horns swept back and whiskers trailing.
			float[] head = spine[0];
			float[] neck = spine[1];
			float hx = head[0] - neck[0];
			float hy = head[1] - neck[1];
			float hz = head[2] - neck[2];
			float hl = Math.max(1e-5f, (float) Math.sqrt(hx * hx + hy * hy + hz * hz));
			hx /= hl;
			hy /= hl;
			hz /= hl;
			float sl = Math.max(1e-5f, (float) Math.sqrt(hx * hx + hz * hz));
			float sx = hz / sl;
			float sz2 = -hx / sl;
			out.sprite(head[0], head[1], head[2], 0.2f * sz, c0, 0.6f, GLOW);
			out.beam(head[0], head[1], head[2], head[0] + hx * 0.15f * sz, head[1] + hy * 0.15f * sz, head[2] + hz * 0.15f * sz, 0.1f * sz,
					dragonCore(s, yin, 0), 0.92f);
			for (int side = -1; side <= 1; side += 2) {
				float ex = head[0] + hx * 0.05f * sz + sx * side * 0.05f * sz;
				float ey = head[1] + 0.04f * sz;
				float ez = head[2] + hz * 0.05f * sz + sz2 * side * 0.05f * sz;
				// Yang's eyes burn dark gold, yin's glow white.
				out.sprite(ex, ey, ez, 0.05f * sz, yin ? 0xFFFFFF : 0xFFB02E, 1f, SPARKLE);
				// A horn.
				out.beam(head[0] - hx * 0.02f * sz + sx * side * 0.03f * sz, head[1] + 0.05f * sz, head[2] - hz * 0.02f * sz + sz2 * side * 0.03f * sz,
						head[0] - hx * 0.15f * sz + sx * side * 0.065f * sz, head[1] + 0.17f * sz, head[2] - hz * 0.15f * sz + sz2 * side * 0.065f * sz,
						0.022f * sz, c0, 0.85f);
				// A whisker, waving.
				float[] prev = {head[0] + hx * 0.14f * sz + sx * side * 0.03f * sz, head[1], head[2] + hz * 0.14f * sz + sz2 * side * 0.03f * sz};
				for (int j = 1; j <= 6; j++) {
					float[] q = {prev[0] - hx * 0.04f * sz + sx * side * 0.014f * sz, prev[1] + sin(time * 5 + j * 0.9f + (yin ? 2 : 0)) * 0.012f * j * sz,
							prev[2] - hz * 0.04f * sz + sz2 * side * 0.014f * sz};
					out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], 0.012f * sz, c0, 0.8f * (1 - j / 7f));
					prev = q;
				}
			}
		}

		private static int ribbonCount(Settings s) {
			return Math.max(2, Math.min(5, Math.round(3 + (s.density() - 1) * 2)));
		}

		/** A point on ribbon {@code i} of {@code n}, {@code f} along it (0 bottom, 1 top). */
		private float[] ribbonPoint(int i, int n, float f, Settings s) {
			float sz = s.size();
			float a = i * TAU / n + time * 1.0f + f * 5.5f;
			float r = (0.62f + 0.16f * sin(f * 6.5f - time * 2.4f + i)) * sz;
			float y = 0.12f + f * 1.95f + 0.1f * sin(f * 4 - time * 1.8f + i * 2);
			return new float[] {r * cos(a), y, r * sin(a)};
		}

		private void drawRibbons(Settings s, Out out) {
			float sz = s.size();
			int n = ribbonCount(s);
			int segments = 40;
			for (int i = 0; i < n; i++) {
				float[] prevA = null;
				float[] prevB = null;
				for (int k = 0; k <= segments; k++) {
					float f = k / (float) segments;
					float[] p = ribbonPoint(i, n, f, s);
					// The band's width turns between upright and outward as it twists.
					float twist = f * 6 - time * 2 + i;
					float rl = Math.max(1e-5f, (float) Math.sqrt(p[0] * p[0] + p[2] * p[2]));
					float half = 0.075f * sz * (float) Math.pow(Math.sin(Math.PI * f), 0.6);
					float wx = p[0] / rl * sin(twist) * half;
					float wy = cos(twist) * half;
					float wz = p[2] / rl * sin(twist) * half;
					float[] a = {p[0] - wx, p[1] - wy, p[2] - wz};
					float[] b = {p[0] + wx, p[1] + wy, p[2] + wz};
					if (prevA != null) {
						float shine = 0.75f + 0.25f * sin(f * 14 - time * 5);
						out.quad(new float[] {prevA[0], prevA[1], prevA[2], a[0], a[1], a[2], b[0], b[1], b[2], prevB[0], prevB[1], prevB[2]}, CELL_RIBBON,
								color(kind, s, f, i / (float) n, time), 0.85f * shine);
					}
					if (k % 4 == 2) {
						out.sprite(p[0], p[1], p[2], 0.12f * sz, color(kind, s, f, i / (float) n, time), 0.12f, GLOW);
					}
					prevA = a;
					prevB = b;
				}
			}
		}

		// ==== Rain Cloud, Koi Pond, Spirit Blades, Sky Lanterns, Timekeeper ====

		private static final int ROLE_RAIN = 1007;
		private static final int ROLE_SPLASH = 1008;
		private static final int ROLE_DROPLET = 1009;
		private static final float STRIKE = 1.4f;
		private int lastStrike = -1;

		private void emitRain(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			for (int k = count(t, 38 * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = (float) Math.sqrt(random.nextFloat()) * 0.5f * sz;
				float vy = rnd(4.2f, 4.8f);
				P p = spawn(px + Math.cos(a) * r, py + 2.3, pz + Math.sin(a) * r, 2.28f / vy, 0.14f, ROLE_RAIN);
				p.vy = -vy;
			}
		}

		/** A raindrop that reached the ground: a little ring and two droplets bouncing off. */
		private void splash(P drop, Settings s) {
			spawn(drop.x, drop.y + 0.02, drop.z, 0.35f, 0.12f * s.size(), ROLE_SPLASH);
			if (random.nextFloat() < 0.6f * Math.min(1, s.density())) {
				for (int k = 0; k < 2; k++) {
					P p = spawn(drop.x, drop.y + 0.03, drop.z, rnd(0.25f, 0.35f), 0.02f * s.size(), ROLE_DROPLET);
					p.vx = rnd(-0.45f, 0.45f);
					p.vy = rnd(0.6f, 1f);
					p.vz = rnd(-0.45f, 0.45f);
				}
			}
		}

		private void drawRainCloud(Settings s, Out out) {
			float sz = s.size();
			float ph = time % 3.1f;
			long strike = (long) (time / 3.1f);
			float flash = ph < 0.22f ? 1 - ph / 0.22f : 0;
			out.sprite(0, 0.03f, 0, 1.0f * sz, color(kind, s, 0.6f, 0, time), 0.12f + 0.3f * flash, DISC);
			// The cloud: soft puffs churning slowly, darker underneath, lit up by the lightning.
			for (int i = 0; i < 16; i++) {
				float x = (hash(i, 11) - 0.5f) * 1.25f * sz + 0.04f * sin(time * 0.7f + i);
				float z = (hash(i, 12) - 0.5f) * 0.95f * sz + 0.04f * cos(time * 0.6f + i * 2);
				float y = 2.45f + (hash(i, 13) - 0.5f) * 0.2f + 0.03f * sin(time * 0.8f + i);
				float under = Math.max(0, (2.45f - y) / 0.1f);
				int c = mix(mix(color(kind, s, 0.1f, i / 16f, time), 0x232B40, 0.5f + 0.3f * under), 0xFFFFFF, flash * 0.6f);
				out.sprite(x, y, z, (0.32f + 0.16f * hash(i, 14)) * sz, c, 0.75f, SMOKE, i + time * 0.1f * (i % 2 == 0 ? 1 : -1));
			}
			if (flash > 0) {
				// A bolt from the cloud to the ground beside you, flickering.
				Random jitter = new Random(strike * 31 + (long) (ph * 40));
				Random where = new Random(strike * 977);
				float a = where.nextFloat() * TAU;
				float gr = (0.6f + where.nextFloat() * 0.3f) * sz;
				float x0 = (where.nextFloat() - 0.5f) * 0.5f * sz;
				float z0 = (where.nextFloat() - 0.5f) * 0.4f * sz;
				float x1 = gr * cos(a);
				float z1 = gr * sin(a);
				float[] prev = {x0, 2.35f, z0};
				int c = color(kind, s, 0.7f, 0, time);
				for (int k = 1; k <= 8; k++) {
					float f = k / 8f;
					float jx = k == 8 ? 0 : (jitter.nextFloat() - 0.5f) * 0.25f * sz;
					float jz = k == 8 ? 0 : (jitter.nextFloat() - 0.5f) * 0.25f * sz;
					float[] q = {x0 + (x1 - x0) * f + jx, 2.35f * (1 - f), z0 + (z1 - z0) * f + jz};
					out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], 0.18f * sz, c, 0.5f * flash);
					out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], 0.05f * sz, 0xFFFFFF, flash);
					prev = q;
				}
				out.sprite(x1, 0.04f, z1, 0.5f * sz, c, 0.6f * flash, DISC);
			}
		}

		private static int koiCount(Settings s) {
			return Math.max(3, Math.min(6, Math.round(4 * (0.5f + 0.5f * s.density()))));
		}

		private void drawKoi(Settings s, Out out) {
			float sz = s.size();
			int water = s.color() == 0 ? 0x2BB8C9 : mix(color(kind, s, 1f, 0, time), 0x000000, 0.25f);
			out.sprite(0, 0.03f, 0, 1.35f * sz, water, 0.32f, DISC);
			out.sprite(0, 0.035f, 0, 0.9f * sz, mix(water, 0xFFFFFF, 0.3f), 0.15f, DISC);
			out.sprite(0, 0.04f, 0, 1.15f * sz / 0.74f, mix(water, 0xFFFFFF, 0.4f), 0.3f, HALO | FLAT);
			// Ripples spreading from random spots.
			for (int k = 0; k < 4; k++) {
				float per = 2.4f;
				float tt = time + k * 0.6f;
				float ph = (tt % per) / per;
				int at = (int) (tt / per) * 7 + k;
				float a = hash(at, 15) * TAU;
				float r = (0.3f + 0.7f * hash(at, 16)) * sz;
				float rr = 0.03f + ph * 0.3f * sz;
				out.sprite(r * cos(a), 0.045f, r * sin(a), rr / 0.74f, mix(water, 0xFFFFFF, 0.6f), (1 - ph) * 0.6f, HALO | FLAT);
			}
			// Lily pads drifting round the edge, some flowering.
			for (int i = 0; i < 5; i++) {
				float a = i * TAU / 5 + 0.3f + time * 0.05f;
				float r = (0.95f + 0.1f * hash(i, 17)) * sz;
				float x = r * cos(a);
				float z = r * sin(a);
				out.sprite(x, 0.05f, z, 0.15f * sz, s.color() == 0 ? 0x56C26A : color(kind, s, 1f, i / 5f, time), 0.85f, LILY | FLAT,
						hash(i, 18) * TAU + 0.15f * sin(time * 0.4f + i));
				if (i % 2 == 0) {
					int petal = s.color() == 0 ? 0xFF9ECF : color(kind, s, 0f, i / 5f, time);
					for (int k = 0; k < 6; k++) {
						float pa = k * TAU / 6 + i;
						out.sprite(x + 0.03f * sz * cos(pa), 0.07f, z + 0.03f * sz * sin(pa), 0.035f * sz, petal, 0.9f, PETAL | FLAT, -pa - (float) Math.PI / 2);
					}
					out.sprite(x, 0.08f, z, 0.03f * sz, 0xFFF4A0, 0.9f, SPARKLE | FLAT);
				}
			}
			// The koi, circling and wiggling.
			int n = koiCount(s);
			for (int i = 0; i < n; i++) {
				float dir = i % 2 == 0 ? 1 : -1;
				float a = time * (0.6f + 0.15f * i) * dir + i * TAU / n;
				float r = (0.55f + 0.25f * hash(i, 9) + 0.08f * sin(time * 0.7f + i)) * sz;
				float x = r * cos(a);
				float z = r * sin(a);
				float heading = a + dir * (float) Math.PI / 2 + 0.18f * sin(time * 7 + i);
				int c = color(kind, s, i % 3 == 1 ? 1f : 0f, i / (float) n, time);
				out.sprite(x, 0.05f, z, 0.2f * sz, c, 0.2f, DISC);
				out.sprite(x, 0.07f, z, 0.21f * sz * (0.85f + 0.3f * hash(i, 10)), c, 0.95f, KOI | FLAT, -heading - (float) Math.PI / 2);
			}
		}

		private static int bladeCount(Settings s) {
			return Math.max(5, Math.min(12, Math.round(8 * (0.5f + 0.5f * s.density()))));
		}

		private static float ease(float x) {
			x = Math.max(0, Math.min(1, x));
			return x * x * (3 - 2 * x);
		}

		/** Blade {@code i} at time {@code tt}: hovering tip-down in a ring, now and then one dives into the ground. */
		private static float[] blade(int i, int n, float tt, Settings s) {
			int strike = (int) (tt / STRIKE);
			float ph = (tt % STRIKE) / STRIKE;
			float dive = 0;
			if (Math.floorMod(strike, n) == i) {
				dive = ph < 0.35f ? ease(ph / 0.35f) * ease(ph / 0.35f) : ph < 0.55f ? 1 : 1 - ease((ph - 0.55f) / 0.45f);
			}
			float a = i * TAU / n + tt * 0.5f;
			float r = 0.85f * s.size() * (1 + 0.12f * dive);
			float y = 1.25f + 0.06f * sin(tt * 1.6f + i) - dive * 0.92f;
			return new float[] {r * cos(a), y, r * sin(a)};
		}

		private void updateBlades(float t, Settings s, double px, double py, double pz) {
			int strike = (int) (time / STRIKE);
			float ph = (time % STRIKE) / STRIKE;
			if (ph >= 0.35f && strike != lastStrike) {
				lastStrike = strike;
				int n = bladeCount(s);
				float[] at = blade(Math.floorMod(strike, n), n, time, s);
				spawn(px + at[0], py + 0.04, pz + at[2], 0.55f, 0.1f * s.size(), ROLE_RING);
				for (int k = 0; k < Math.round(10 * s.density()); k++) {
					P p = spawn(px + at[0], py + 0.06, pz + at[2], rnd(0.4f, 0.7f), rnd(0.04f, 0.06f) * s.size(), SPARKLE);
					float a = rnd(0, TAU);
					p.vx = cos(a) * rnd(0.6f, 1.4f);
					p.vy = rnd(1f, 2.2f);
					p.vz = sin(a) * rnd(0.6f, 1.4f);
				}
			}
		}

		private void drawBlades(Settings s, Out out) {
			float sz = s.size();
			int n = bladeCount(s);
			float ph = (time % STRIKE) / STRIKE;
			float impact = ph >= 0.35f ? (float) Math.exp(-(ph - 0.35f) * 9) : 0;
			// The circle on the ground: an eight-pointed star in two turning squares, flaring on each strike.
			float gr = 0.95f * sz;
			int gc = color(kind, s, 0.6f, 0, time);
			for (int sq = 0; sq < 2; sq++) {
				float base = time * 0.2f * (sq == 0 ? 1 : -1) + sq * (float) Math.PI / 4;
				for (int k = 0; k < 4; k++) {
					float a1 = base + k * (float) Math.PI / 2;
					float a2 = a1 + (float) Math.PI / 2;
					out.beam(gr * cos(a1), 0.04f, gr * sin(a1), gr * cos(a2), 0.04f, gr * sin(a2), 0.025f * sz, gc, 0.35f + 0.5f * impact);
				}
			}
			out.sprite(0, 0.045f, 0, gr / 0.74f, gc, 0.3f + 0.4f * impact, HALO | FLAT);
			out.sprite(0, 0.045f, 0, 0.6f * sz / 0.74f, gc, 0.2f + 0.3f * impact, HALO | FLAT);
			out.sprite(0, 0.03f, 0, 1.3f * sz, color(kind, s, 1f, 0, time), 0.1f + 0.25f * impact, DISC);
			for (int i = 0; i < n; i++) {
				int c = color(kind, s, hash(i, 19) * 0.6f, i / (float) n, time);
				float sway = 0.08f * sin(time * 1.3f + i * 1.7f);
				// After-images first, fading behind it.
				for (int k = 3; k >= 1; k--) {
					float[] g = blade(i, n, time - k * 0.035f, s);
					out.sprite(g[0], g[1], g[2], 0.33f * sz, c, 0.22f * (1 - k / 4f), BLADE | UPRIGHT, (float) Math.PI + sway);
				}
				float[] p = blade(i, n, time, s);
				out.sprite(p[0], p[1], p[2], 0.3f * sz, c, 0.18f, GLOW);
				out.sprite(p[0], p[1], p[2], 0.33f * sz, mix(c, 0xFFFFFF, 0.25f), 0.95f, BLADE | UPRIGHT, (float) Math.PI + sway);
			}
		}

		private void emitLanterns(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			for (int k = count(t, 2.2f * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.45f, 1.1f) * sz;
				P p = spawn(px + Math.cos(a) * r, py + rnd(0.2f, 1.2f), pz + Math.sin(a) * r, rnd(6f, 8f), rnd(0.12f, 0.16f) * sz, LANTERN);
				p.vy = rnd(0.3f, 0.45f);
				p.spin = rnd(0.8f, 1.4f);
			}
			for (int k = count(t, 5 * s.density(), 1); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = 0.7f * sz;
				P p = spawn(px + Math.cos(a) * r, py + 0.1, pz + Math.sin(a) * r, rnd(1f, 1.6f), rnd(0.025f, 0.04f) * sz, GLOW);
				p.vy = rnd(0.3f, 0.6f);
			}
		}

		private void emitPyjama(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			// Zzz drifting up beside your head (kept low enough that previews never cut them off).
			for (int k = count(t, 1.1f * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				P p = spawn(px + Math.cos(a) * 0.3 * sz, py + 1.7, pz + Math.sin(a) * 0.3 * sz, rnd(2f, 2.5f), rnd(0.06f, 0.085f) * sz, SNOOZE);
				p.vy = rnd(0.16f, 0.22f);
				p.spin = rnd(1.6f, 2.2f);
			}
			// Stars winking on and off around you.
			for (int k = count(t, 4 * s.density(), 1); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.6f, 1.2f) * sz;
				P p = spawn(px + Math.cos(a) * r, py + rnd(0.3f, 2.1f), pz + Math.sin(a) * r, rnd(1.2f, 2f), rnd(0.05f, 0.08f) * sz, STAR);
				p.vy = rnd(-0.03f, 0.03f);
			}
			// Little clouds at your feet.
			for (int k = count(t, 1.5f * s.density(), 2); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.5f, 0.9f) * sz;
				spawn(px + Math.cos(a) * r, py + rnd(0.05f, 0.25f), pz + Math.sin(a) * r, rnd(3f, 4f), rnd(0.25f, 0.35f) * sz, SMOKE);
			}
		}

		private static final int LUCKY_BLOCKS = 5;
		private static final float LUCKY_POP = 3.2f;
		private float luckyLast;

		/** Where lucky block {@code i} is at {@code at} seconds (player space, feet at 0). */
		private float[] luckyPos(int i, float at, float sz) {
			float a = at * 0.5f + i * TAU / LUCKY_BLOCKS;
			float r = 0.74f * sz;
			return new float[] {r * cos(a), 1.1f + 0.17f * (i * 2 % 5 % 3) + 0.06f * sin(at * 1.5f + i * 2.1f), r * sin(a)};
		}

		/** 0 right after block {@code i} pops, rising to 1 by its next pop. */
		private float luckyCycle(int i, float at) {
			return frac(at / LUCKY_POP + i / (float) LUCKY_BLOCKS);
		}

		private void emitLucky(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			float before = luckyLast;
			luckyLast = time;
			for (int i = 0; i < LUCKY_BLOCKS; i++) {
				if (before <= 0 || luckyCycle(i, time) >= luckyCycle(i, before)) {
					continue;
				}
				// Block i just popped: coins out of its top, a few gold crumbs.
				float[] b = luckyPos(i, time, sz);
				int coins = Math.max(3, Math.round(6 * s.density()));
				for (int k = 0; k < coins; k++) {
					float a = k * TAU / coins + rnd(0, 0.6f);
					float out = rnd(0.35f, 0.7f) * sz;
					P p = spawn(px + b[0], py + b[1] + 0.13f * sz, pz + b[2], rnd(0.85f, 1.05f), 0.011f * sz, COIN);
					p.vx = cos(a) * out + b[0] * 0.5f;
					p.vz = sin(a) * out + b[2] * 0.5f;
					p.vy = rnd(1.7f, 2.3f) * (0.7f + 0.3f * sz);
					p.spin = rnd(7f, 11f);
					p.rot = rnd(0, TAU);
				}
				for (int k = 0; k < 6; k++) {
					P p = bit(px + b[0], py + b[1] + 0.13f * sz, pz + b[2], rnd(0.4f, 0.6f), rnd(0.012f, 0.02f) * sz, paint(s, k % 3 == 0 ? 0xD9C7FF : 0xFFC531, 0.2f, 0), false);
					p.vx = rnd(-0.6f, 0.6f);
					p.vy = rnd(0.2f, 0.8f);
					p.vz = rnd(-0.6f, 0.6f);
				}
			}
		}

		/** A coin of three boxes, standing upright and turned by {@code yaw}. */
		private void coin(Out out, float x, float y, float z, float yaw, float unit, int gold) {
			float[] m = model(x, y, z, yaw, 0, unit);
			part(out, m, 0, 0, 0, 3.6f, 2.2f, 0.8f, BLOCK, gold);
			part(out, m, 0, 2.9f, 0, 2.2f, 0.7f, 0.8f, BLOCK, mix(gold, 0xFFFFFF, 0.25f));
			part(out, m, 0, -2.9f, 0, 2.2f, 0.7f, 0.8f, BLOCK, mix(0x000000, gold, 0.85f));
		}

		private void drawLucky(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < LUCKY_BLOCKS; i++) {
				float[] b = luckyPos(i, time, sz);
				float v = luckyCycle(i, time);
				// Every pop makes it the next tier; a chosen colour goes on the white one.
				int tier = M_LUCKY + (s.color() == 0 ? (i + (int) Math.floor(time / LUCKY_POP + i / (float) LUCKY_BLOCKS)) % 7 : 1);
				// Crouches before it pops, then jumps and stretches.
				float crouch = v > 0.86f ? ease((v - 0.86f) / 0.14f) : 0f;
				float jump = v < 0.12f ? hop(v / 0.12f) : 0f;
				float h = 0.115f * sz;
				float wide = h * (1 + 0.14f * crouch - 0.08f * jump);
				float high = h * (1 - 0.24f * crouch + 0.14f * jump);
				float yaw = time * 0.9f + i * 1.3f + (v < 0.25f ? ease(v / 0.25f) * TAU / 2 : 0f);
				box(out, b[0], b[1] - h + high + 0.09f * sz * jump, b[2], wide, high, wide, yaw, 0, tier, tier, tier, tier, tier, paint(s, 0xFFFFFF, i / 4f, i / 5f), 1f);
			}
		}

		private void drawPyjama(Settings s, Out out) {
			float sz = s.size();
			// Night falling at your feet.
			out.sprite(0, 0.03f, 0, 1.2f * sz, color(kind, s, 1f, 0, time), 0.2f, DISC);
			// The moon, rocking gently right over your head, with its glow. It faces the viewer: crossed quads showed
			// it mirrored or edge-on from most sides, and an offset to one side sat in front of your face facing east.
			float rock = 0.18f * sin(time * 0.8f);
			float bob = 0.035f * sin(time * 1.1f);
			int moon = color(kind, s, 0f, 0, time);
			// Sizes are half-widths in the world: at 2.12 the moon reached down to 1.88 and its glow to eye level, so it
			// sat in your head. Now its lowest point clears the top of the head (and a hat).
			float moonY = 2.0f + 0.32f * sz + bob;
			out.sprite(0, moonY, 0, 0.4f * sz, moon, 0.26f, GLOW);
			out.sprite(0, moonY, 0, 0.24f * sz, mix(moon, 0xFFFFFF, 0.35f), 0.98f, MOON | FACING, rock);
			// A ring of stars circling slowly round your head, each twinkling.
			for (int i = 0; i < 10; i++) {
				float a = i * TAU / 10 + time * 0.25f;
				float r = 0.75f * sz;
				float tw = 0.55f + 0.45f * sin(time * (2.3f + i % 3) + i * 1.7f);
				int c = color(kind, s, i % 2 == 0 ? 0f : 1f, i / 10f, time);
				out.sprite(r * cos(a), 1.9f + 0.08f * sin(time + i), r * sin(a), 0.07f * sz * (0.7f + 0.5f * tw), mix(c, 0xFFFFFF, 0.3f), tw, STAR);
			}
		}

		private void drawLanterns(Settings s, Out out) {
			float sz = s.size();
			out.sprite(0, 0.03f, 0, 1.2f * sz, color(kind, s, 0.5f, 0, time), 0.2f, DISC);
			// Tea lights round your feet.
			for (int i = 0; i < 12; i++) {
				float a = i * TAU / 12 + 0.2f;
				float x = 0.7f * sz * cos(a);
				float z = 0.7f * sz * sin(a);
				float flicker = 0.85f + 0.15f * sin(time * (11 + i % 4) + i * 3);
				out.sprite(x, 0.06f, z, 0.13f * sz, color(kind, s, 0.6f, i / 12f, time), 0.3f * flicker, GLOW);
				out.sprite(x, 0.07f, z, 0.045f * sz * flicker, mix(color(kind, s, 0f, i / 12f, time), 0xFFFFFF, 0.3f), 0.95f, FLAME | UPRIGHT);
			}
		}

		/** A point on gyroscope ring {@code k} at angle {@code th} (player space). */
		private float[] gyro(int k, float th, Settings s) {
			float r = 1.08f * s.size();
			float tilt = k == 0 ? 1.15f : -1.15f;
			float spin = time * (0.6f + 0.3f * k) * (k % 2 == 0 ? 1 : -1) + k * 1.3f;
			float x = r * cos(th);
			float z = r * sin(th);
			float y = -z * sin(tilt);
			z = z * cos(tilt);
			return new float[] {x * cos(spin) - z * sin(spin), 1.05f + y, x * sin(spin) + z * cos(spin)};
		}

		private void drawChrono(Settings s, Out out) {
			float sz = s.size();
			// The dial at your feet with its hands sweeping round.
			out.sprite(0, 0.03f, 0, 1.3f * sz, color(kind, s, 1f, 0, time), 0.15f, DISC);
			out.sprite(0, 0.04f, 0, 1.05f * sz, color(kind, s, 0f, 0, time), 0.85f, DIAL | FLAT, -time * 0.05f);
			float am = time * 0.9f;
			float ah = time * 0.075f;
			int c1 = color(kind, s, 1f, 0, time);
			out.beam(0, 0.05f, 0, 0.82f * sz * cos(am), 0.05f, 0.82f * sz * sin(am), 0.03f * sz, c1, 0.9f);
			out.sprite(0.82f * sz * cos(am), 0.06f, 0.82f * sz * sin(am), 0.06f * sz, mix(c1, 0xFFFFFF, 0.5f), 1f, SPARKLE);
			out.beam(0, 0.05f, 0, 0.55f * sz * cos(ah), 0.05f, 0.55f * sz * sin(ah), 0.045f * sz, color(kind, s, 0f, 0, time), 0.9f);
			// Two gyroscope rings turning round you, marks running along them.
			for (int k = 0; k < 2; k++) {
				int c = color(kind, s, k, k * 0.5f, time);
				float[] prev = gyro(k, 0, s);
				for (int j = 1; j <= 40; j++) {
					float[] q = gyro(k, j * TAU / 40, s);
					out.beam(prev[0], prev[1], prev[2], q[0], q[1], q[2], 0.02f * sz, c, 0.7f);
					prev = q;
				}
				for (int j = 0; j < 12; j++) {
					float[] q = gyro(k, j * TAU / 12 + time * 1.2f * (k == 0 ? 1 : -1), s);
					out.sprite(q[0], q[1], q[2], (j % 3 == 0 ? 0.06f : 0.035f) * sz, mix(c, 0xFFFFFF, 0.4f), 0.9f, SPARKLE);
				}
			}
			// Gears turning above your shoulders.
			for (int g = 0; g < 3; g++) {
				float a = g * TAU / 3 + time * 0.15f;
				float size = (g == 0 ? 0.16f : g == 1 ? 0.12f : 0.2f) * sz;
				float x = 0.7f * sz * cos(a);
				float z = 0.7f * sz * sin(a);
				float y = 1.55f + 0.12f * g + 0.04f * sin(time + g);
				out.sprite(x, y, z, size * 1.6f, color(kind, s, 0.5f, g / 3f, time), 0.12f, GLOW);
				out.sprite(x, y, z, size, color(kind, s, 0.3f * g, g / 3f, time), 0.85f, GEAR | UPRIGHT, time * 0.18f / size * (g % 2 == 0 ? 1 : -1));
			}
		}

		private void emitChrono(float t, Settings s, double px, double py, double pz) {
			for (int k = count(t, 10 * s.density(), 0); k > 0; k--) {
				float a = rnd(0, TAU);
				float r = rnd(0.3f, 1.0f) * s.size();
				P p = spawn(px + Math.cos(a) * r, py + 0.1, pz + Math.sin(a) * r, rnd(1.6f, 2.4f), rnd(0.025f, 0.045f) * s.size(), random.nextBoolean() ? SPARKLE : GLOW);
				p.vy = rnd(0.3f, 0.6f);
			}
		}

		// ---- The voxel auras: pixel-art sprites and real little boxes ----

		private static final int ROLE_VBIT = 1011;
		private static final int ROLE_VPUDDLE = 1012;
		/** A slime's hop. */
		private static final float SLIME_HOP = 0.95f;
		/** Half the size of a 14-pixel sprite: a pixel is about 1/32 block, like the pixels of a player's skin halved. */
		private static final float PIX = 0.2f;
		/** Stacker's five pieces: four blocks each, x and y in block steps about the piece's middle. */
		private static final float[] STACK = {-1.5f, 0f, -0.5f, 0f, 0.5f, 0f, 1.5f, 0f, -0.5f, -0.5f, 0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f, -1f, -0.5f, 0f, -0.5f, 1f, -0.5f, 0f, 0.5f,
				-0.5f, -1f, -0.5f, 0f, -0.5f, 1f, 0.5f, -1f, -1f, -0.5f, 0f, -0.5f, 0f, 0.5f, 1f, 0.5f};
		private static final int[] STACK_COLORS = {0x35D6F2, 0xF7D038, 0xA85CF0, 0xF58A2C, 0x5BD65B};
		private float voxelLast;

		/** One side of a box: centre + n, spanned by u (to the right, seen from outside) and v (up); darker the less it faces up. */
		private static void face(Out out, float x, float y, float z, float nx, float ny, float nz, float ux, float uy, float uz, float vx, float vy, float vz,
				int cell, int rgb, float alpha) {
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (len < 1e-5f) {
				return;
			}
			float light = Math.max(0.45f, Math.min(1f, 0.72f + 0.28f * ny / len + 0.12f * nx / len));
			float cx = x + nx;
			float cy = y + ny;
			float cz = z + nz;
			dyed(out, new float[] {cx - ux + vx, cy - uy + vy, cz - uz + vz, cx - ux - vx, cy - uy - vy, cz - uz - vz, cx + ux - vx, cy + uy - vy, cz + uz - vz,
					cx + ux + vx, cy + uy + vy, cz + uz + vz}, cell | ONE_SIDED, rgb, light, alpha);
		}

		/** A quad of a model; in a chosen colour (white: none) only the parts of its picture made for it are dyed, the others stay as they are. */
		private static void dyed(Out out, float[] q, int cell, int rgb, float light, float alpha) {
			int flag = cell & ONE_SIDED;
			int n = cell - flag - MINI_CELLS;
			int part = -1;
			int kept = -1;
			if (rgb != 0xFFFFFF && n >= 0 && n < DYED_PART.length) {
				part = DYED_PART[n];
				kept = KEPT_PART[n];
			}
			if (kept >= 0) {
				out.quad(q, (MINI_CELLS + kept) | flag, mix(0x000000, 0xFFFFFF, light), alpha);
			}
			if (part >= 0) {
				out.quad(q, (MINI_CELLS + part) | flag, mix(0x000000, rgb, light), alpha);
			} else if (kept < 0) {
				out.quad(q, cell, mix(0x000000, rgb, light), alpha);
			}
		}

		/**
		 * A real box (half sizes hx, hy, hz) turned by {@code yaw} about the vertical and tipped by {@code tilt}, every side
		 * showing {@code shape}, shaded like a block: top bright, sides dimmer.
		 */
		public static void cube(Out out, float x, float y, float z, float hx, float hy, float hz, float yaw, float tilt, int shape, int rgb, float alpha) {
			if (alpha <= 0.01f) {
				return;
			}
			float cy = cos(yaw);
			float sy = sin(yaw);
			float ct = cos(tilt);
			float st = sin(tilt);
			// The box's own axes, scaled to its half sizes.
			float ax = cy * hx;
			float az = -sy * hx;
			float bx = sy * st * hy;
			float by = ct * hy;
			float bz = cy * st * hy;
			float cx = sy * ct * hz;
			float cyy = -st * hz;
			float cz = cy * ct * hz;
			int cell = cell(shape);
			face(out, x, y, z, cx, cyy, cz, ax, 0, az, bx, by, bz, cell, rgb, alpha);
			face(out, x, y, z, ax, 0, az, -cx, -cyy, -cz, bx, by, bz, cell, rgb, alpha);
			face(out, x, y, z, -cx, -cyy, -cz, -ax, 0, -az, bx, by, bz, cell, rgb, alpha);
			face(out, x, y, z, -ax, 0, -az, cx, cyy, cz, bx, by, bz, cell, rgb, alpha);
			face(out, x, y, z, bx, by, bz, ax, 0, az, -cx, -cyy, -cz, cell, rgb, alpha);
			face(out, x, y, z, -bx, -by, -bz, ax, 0, az, cx, cyy, cz, cell, rgb, alpha);
		}

		private static void cube(Out out, float x, float y, float z, float half, float yaw, float tilt, int shape, int rgb, float alpha) {
			cube(out, x, y, z, half, half, half, yaw, tilt, shape, rgb, alpha);
		}

		/**
		 * A sprite as a card free in space, seen from both sides: its width runs level along {@code yaw}, {@code flip} turns
		 * it about that line (0 standing upright, a quarter turn lying flat).
		 */
		private static void card(Out out, float x, float y, float z, float size, float yaw, float flip, int shape, int rgb, float alpha) {
			float ax = cos(yaw) * size;
			float az = sin(yaw) * size;
			float bx = -sin(yaw) * sin(flip) * size;
			float by = cos(flip) * size;
			float bz = cos(yaw) * sin(flip) * size;
			out.quad(new float[] {x - ax + bx, y + by, z - az + bz, x - ax - bx, y - by, z - az - bz, x + ax - bx, y - by, z + az - bz, x + ax + bx, y + by,
					z + az + bz}, cell(shape), rgb, alpha);
		}

		/** White (a sprite's own colours) unless a colour was chosen: then a wash of it, never quite white. */
		private int wash(Settings s, float f, float hueSeed) {
			return s.color() == 0 ? 0xFFFFFF : Math.min(0xFFFFFE, mix(color(kind, s, f, hueSeed, time), 0xFFFFFF, 0.1f));
		}

		private static float frac(float v) {
			return v - (float) Math.floor(v);
		}

		/** Where slime {@code i} is at {@code at}: {x, height of its underside, z, how far through its hop (0..1)}. */
		private static float[] slime(int i, float at, float sz) {
			float u = at / SLIME_HOP + i / 3f;
			float f = frac(u);
			float g = Math.min(1f, f / 0.7f);
			float a = ((float) Math.floor(u) + ease(g)) * 0.8f + i * TAU / 3;
			float r = 0.6f * sz;
			return new float[] {r * cos(a), 0.3f * 4 * g * (1 - g) * sz, r * sin(a), f};
		}

		/** Where island {@code i} floats at {@code at}: {x, y of its grass top, z, half width}. */
		private static float[] isle(int i, float at, float sz) {
			float a = i * TAU / 5 + 0.25f * at;
			float r = (0.6f + 0.06f * (i % 2)) * sz;
			return new float[] {r * cos(a), (0.26f + 0.085f * ((i * 3) % 5) + 0.035f * sin(at * 1.3f + i * 1.9f)) * sz, r * sin(a), (0.075f + 0.012f * ((i * 2) % 3)) * sz};
		}

		private void emitVoxel(float t, Settings s, double px, double py, double pz) {
			float sz = s.size();
			float before = voxelLast;
			voxelLast = time;
			switch (kind) {
				case PAYDAY -> {
					for (int k = count(t, 3.2f * s.density()); k > 0; k--) {
						float a = rnd(0, TAU);
						float r = (0.3f + 0.34f * random.nextFloat()) * sz;
						P p = spawn(px + Math.cos(a) * r, py + 2.15 + rnd(0, 0.25f), pz + Math.sin(a) * r, rnd(2.9f, 3.3f), PIX * sz, BILL);
						p.vy = -rnd(0.6f, 0.75f);
						p.rot = rnd(0, TAU);
						p.spin = rnd(2.6f, 4.6f) * (random.nextBoolean() ? 1 : -1);
					}
				}
				case RUNES -> {
					for (int k = count(t, 7 * s.density()); k > 0; k--) {
						float a = rnd(0, TAU);
						float r = 1.0f * sz;
						P p = spawn(px + Math.cos(a) * r, py + rnd(0.3f, 1.9f), pz + Math.sin(a) * r, rnd(0.8f, 1f), rnd(0.012f, 0.02f) * sz, BLOCK);
						// where it is drawn to: your chest
						p.spin = (float) (py + 1.1);
					}
				}
				case TOXIC -> {
					for (int i = 0; i < 3; i++) {
						float now = slime(i, time, sz)[3];
						float was = before <= 0 ? now : slime(i, before, sz)[3];
						if (was < 0.7f && now >= 0.7f) {
							// It just landed: a puddle and a few flying drops.
							float[] at = slime(i, time, sz);
							P puddle = spawn(px + at[0], py + 0.04, pz + at[2], 1.5f, 0.13f * sz, ROLE_VPUDDLE);
							puddle.rot = rnd(0, TAU);
							for (int k = Math.max(2, Math.round(3 * s.density())); k > 0; k--) {
								P p = spawn(px + at[0], py + 0.06, pz + at[2], rnd(0.3f, 0.45f), rnd(0.012f, 0.02f) * sz, ROLE_VBIT);
								p.vx = rnd(-0.6f, 0.6f);
								p.vy = rnd(0.9f, 1.5f);
								p.vz = rnd(-0.6f, 0.6f);
							}
						}
					}
				}
				case ISLES -> {
					// Now and then a crumb of earth comes loose under an island.
					for (int k = count(t, 2.2f * s.density()); k > 0; k--) {
						float[] at = isle(random.nextInt(5), time, sz);
						P p = spawn(px + at[0] + rnd(-0.5f, 0.5f) * at[3], py + at[1] - 0.09f * sz, pz + at[2] + rnd(-0.5f, 0.5f) * at[3], rnd(0.5f, 0.7f), rnd(0.008f, 0.013f) * sz, BLOCK);
						p.rot = rnd(0, TAU);
					}
				}
				default -> {
				}
			}
		}

		private void moveVoxel(P p, float t, double px, double pz) {
			if (p.shape == ROLE_VBIT) {
				p.vy -= 5.5f * t;
				return;
			}
			switch (kind) {
				case PAYDAY -> {
					// A note seesaws down like a falling leaf, turning over and over.
					float phase = p.age * 2.3f + p.seed * 20;
					float axis = p.seed * TAU;
					p.vx = cos(axis) * cos(phase) * 0.3f;
					p.vz = sin(axis) * cos(phase) * 0.3f;
					p.rot += p.spin * t;
				}
				case RUNES -> {
					// Drawn in towards the chest, swirling.
					float dx = (float) (px - p.x);
					float dy = p.spin - (float) p.y;
					float dz = (float) (pz - p.z);
					float d = Math.max(0.05f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
					p.vx = dx / d * 0.95f - dz / d * 0.9f;
					p.vy = dy / d * 0.95f;
					p.vz = dz / d * 0.95f + dx / d * 0.9f;
				}
				case ISLES -> p.vy -= 1.6f * t;
				default -> {
				}
			}
		}

		private void drawVoxelParticle(P p, Settings s, float x, float y, float z, float f, Out out) {
			switch (kind) {
				case PAYDAY -> {
					// Paper catching the light as it turns over.
					float lit = 0.62f + 0.38f * Math.abs(cos(p.rot));
					card(out, x, y, z, p.size, p.seed * TAU + p.age * 0.7f, p.rot, s.color() == 0 ? BILL : BILL_TINT, mix(0x000000, wash(s, 0.4f, p.seed), lit), fade(p, 5, 2.5f));
				}
				case RUNES -> cube(out, x, y, z, p.size, p.age * 6 + p.seed * 6, p.age * 5, BLOCK, mix(color(kind, s, f, p.seed, time), 0xFFFFFF, 0.25f), fade(p, 6, 4));
				case TOXIC -> {
					int c = color(kind, s, 0.1f + 0.5f * p.seed, p.seed, time);
					if (p.shape == ROLE_VPUDDLE) {
						out.sprite(x, y, z, p.size * (0.5f + 0.5f * Math.min(1, p.age * 6)), mix(c, 0x000000, 0.25f), fade(p, 12, 1.2f) * 0.85f, SPLAT | FLAT, p.rot);
					} else {
						cube(out, x, y, z, p.size, p.age * 9 + p.seed * 6, p.age * 7, BLOCK, c, fade(p, 20, 4));
					}
				}
				case ISLES -> cube(out, x, y, z, p.size, p.rot, 0, BLOCK, p.seed < 0.3f ? 0x7D7F86 : 0x8A5A3C, fade(p, 20, 3));
				default -> {
				}
			}
		}

		private void drawVoxel(Settings s, Out out) {
			float sz = s.size();
			switch (kind) {
				case PAYDAY -> {
					// A few notes winding round you, rocking on their way.
					for (int i = 0; i < 5; i++) {
						float a = 0.9f * time + i * TAU / 5;
						float r = 0.56f * sz;
						float y = 0.72f + 0.17f * i + 0.06f * sin(time * 2.2f + i * 1.9f);
						float flip = 0.45f * sin(time * 2.6f + i * 2.3f);
						card(out, r * cos(a), y, r * sin(a), PIX * sz, a + TAU / 4, flip, s.color() == 0 ? BILL : BILL_TINT, mix(0x000000, wash(s, 0.3f, i / 5f), 0.8f + 0.2f * cos(flip * 2)), 1f);
					}
				}
				case COSMOS -> {
					// A tilted band of star dust round your waist: tiny cubes, each on its own orbit.
					for (int i = 0; i < 26; i++) {
						float a = hash(i, 1) * TAU + time * (0.5f + 0.35f * hash(i, 2));
						float r = (0.42f + 0.3f * hash(i, 3)) * sz;
						float y = 0.98f + 0.16f * sin(a + 0.6f) * r / 0.6f + 0.04f * sin(time * 1.3f + i);
						int c = s.color() == 0 ? (i % 4 == 0 ? 0xF4F0FF : i % 4 == 1 ? 0x8C7BFF : i % 4 == 2 ? 0xC77DFF : 0x5A8CFF) : color(kind, s, hash(i, 4), i / 26f, time);
						float blink = hash(i, 5 + (int) (time * 2 + hash(i, 6) * 8) % 64) > 0.25f ? 1f : 0.35f;
						cube(out, r * cos(a), y, r * sin(a), (0.012f + 0.012f * hash(i, 7)) * sz, time * 2 + i, time * 1.3f + i, BLOCK, c, blink);
					}
					// Comets: a white head, a tail of shrinking cubes strung out behind it.
					for (int i = 0; i < 3; i++) {
						float dir = i == 1 ? -1 : 1;
						for (int k = 0; k < 7; k++) {
							float a = dir * (time * (1.5f + 0.2f * i) - k * 0.075f) + i * 2.1f;
							float r = (0.5f + 0.06f * i) * sz;
							float y = 1.05f + (0.5f + 0.1f * i) * sin(a * 0.9f + i * 2.2f);
							int c = k == 0 ? 0xFFFFFF : mix(color(kind, s, 0.2f, i / 3f, time), color(kind, s, 1f, i / 3f, time), k / 6f);
							cube(out, r * cos(a), y, r * sin(a), (k == 0 ? 0.026f : 0.02f - 0.0022f * k) * sz, a, 0, BLOCK, c, 1 - k * 0.11f);
						}
					}
					// A little cube moon going round with the band.
					float a = time * 0.45f;
					float r = 0.66f * sz;
					cube(out, r * cos(a), 0.98f + 0.16f * sin(a + 0.6f) * 1.1f, r * sin(a), 0.034f * sz, time * 0.6f, 0.3f, BLOCK,
							s.color() == 0 ? 0xD8D4EC : mix(color(kind, s, 0.3f, 0.2f, time), 0xFFFFFF, 0.5f), 1f);
				}
				case RUNES -> {
					// The circle at your feet: runes lighting up one after another.
					for (int i = 0; i < 8; i++) {
						float a = i * TAU / 8 - time * 0.22f;
						float r = 0.62f * sz;
						float wave = Math.max(0, sin(time * 2.4f - i * TAU / 8));
						out.sprite(r * cos(a), 0.05f, r * sin(a), 0.085f * sz, mix(color(kind, s, 1 - wave, i / 8f, time), 0xFFFFFF, 0.5f * wave), 0.5f + 0.5f * wave * wave, (RUNE + i % 6) | FLAT,
								-a - TAU / 4);
					}
					// Four runes circling you at chest height.
					for (int i = 0; i < 4; i++) {
						float a = time * 0.8f + i * TAU / 4;
						float r = 0.58f * sz;
						out.sprite(r * cos(a), 1.1f + 0.14f * sin(time * 1.4f + i * 1.7f), r * sin(a), 0.11f * sz, color(kind, s, 0.15f + 0.25f * i, i / 4f, time), 1f,
								(RUNE + (i * 2 + 1) % 6) | FACING);
					}
				}
				case TOXIC -> {
					// Three slimes hopping round: stretched in the air, squashed flat for a moment where they land.
					for (int i = 0; i < 3; i++) {
						float[] at = slime(i, time, sz);
						float g = Math.min(1f, at[3] / 0.7f);
						float squash = at[3] > 0.7f ? 0.38f * sin((at[3] - 0.7f) / 0.3f * (float) Math.PI) : -0.2f * sin(g * (float) Math.PI);
						float h = (0.085f - 0.012f * i) * sz;
						float hy = h * (1 - squash);
						float hx = h * (1 + squash * 0.7f);
						float yaw = (float) -Math.atan2(at[2], at[0]);
						int c = color(kind, s, 0.15f + 0.2f * i, i / 3f, time);
						out.sprite(at[0], 0.04f, at[2], 0.1f * sz * (1 - at[1]), mix(c, 0x000000, 0.45f), 0.6f, SPLAT | FLAT, i * 2f);
						cube(out, at[0], at[1] + hy, at[2], hx, hy, hx, yaw, 0, SLIME_FACE, c, 0.96f);
					}
				}
				case STACKER -> {
					// Five pieces of four blocks wind round you, one above the other. Each turns in quarter steps, and one
					// after another comes apart into its blocks and snaps together again.
					for (int i = 0; i < 5; i++) {
						float a = 0.7f * time + i * TAU / 5;
						float r = 0.6f * sz;
						float y = 0.5f + 0.26f * i + 0.05f * sin(time * 1.6f + i * 2.1f);
						float u = time * 0.55f + i * 0.37f;
						float turn = ((float) Math.floor(u) + ease(Math.min(1f, frac(u) / 0.35f))) * TAU / 4;
						float v = frac(time / 6f - i / 5f) * 5f;
						float apart = v < 1f ? sin(v * (float) Math.PI) : 0f;
						int c = s.color() == 0 ? STACK_COLORS[i] : color(kind, s, i / 4f, i / 5f, time);
						float step = 0.066f * sz * (1 + 1.2f * apart);
						for (int k = 0; k < 4; k++) {
							float gx = STACK[i * 8 + k * 2];
							float gy = STACK[i * 8 + k * 2 + 1];
							float lx = (gx * cos(turn) - gy * sin(turn)) * step;
							float ly = (gx * sin(turn) + gy * cos(turn)) * step;
							cube(out, r * cos(a) - sin(a) * lx, y + ly, r * sin(a) + cos(a) * lx, 0.03f * sz, -(a + TAU / 4) + apart * (1.5f + k), apart * (k - 1.5f), BLOCK, c, 1f);
						}
					}
				}
				case SATELLITE -> {
					// One satellite on a tilted circle round you, a row of evenly spaced dots fading out behind it.
					float a = 1.2f * time;
					float r = 0.62f * sz;
					for (int k = 1; k <= 14; k++) {
						float b = a - 0.115f * k;
						cube(out, r * cos(b), 1.15f + 0.38f * sin(b), r * sin(b), 0.011f * sz, -b, 0, BLOCK, mix(0xFFFFFF, color(kind, s, k / 14f, 0, time), 0.35f + 0.65f * k / 14f),
								1f - k / 15f);
					}
					float x = r * cos(a);
					float y = 1.15f + 0.38f * sin(a);
					float z = r * sin(a);
					float yaw = -(a + TAU / 4);
					float u = 1.5f * sz;
					// the body, a light on top, and a solar panel to either side
					cube(out, x, y, z, 0.03f * u, 0.03f * u, 0.03f * u, yaw, 0, BLOCK, 0xD9DEE8, 1f);
					cube(out, x, y + 0.038f * u, z, 0.009f * u, yaw, 0, BLOCK, frac(time * 1.2f) < 0.5f ? 0xFF3B3B : 0x7A2222, 1f);
					float tilt = 0.6f;
					for (int w = -1; w <= 1; w += 2) {
						float d = w * 0.082f * u;
						cube(out, x + d * sin(yaw) * cos(tilt), y - d * sin(tilt), z + d * cos(yaw) * cos(tilt), 0.028f * u, 0.004f * u, 0.046f * u, yaw, tilt, BLOCK,
								s.color() == 0 ? 0x2F6BD9 : color(kind, s, 1f, 0, time), 1f);
					}
				}
				case DOMINOES -> {
					// Twenty-four dominoes standing in a ring round your feet. A wave runs round: each falls against the
					// next, lies there for half a round, and is stood up again by the second wave.
					for (int i = 0; i < 24; i++) {
						float a = i * TAU / 24;
						float r = 0.56f * sz;
						float v = frac(time / 4.2f - i / 24f);
						float tilt = 1.2f * (v < 0.5f ? ease(Math.min(1f, v / 0.05f)) : 1 - ease(Math.min(1f, (v - 0.5f) / 0.08f)));
						float hy = 0.075f * sz;
						float yaw = -a;
						int c = color(kind, s, i < 12 ? i / 11f : (23 - i) / 11f, i / 24f, time);
						float x = r * cos(a) + sin(yaw) * sin(tilt) * hy;
						float y = 0.01f + cos(tilt) * hy;
						float z = r * sin(a) + cos(yaw) * sin(tilt) * hy;
						cube(out, x, y, z, 0.036f * sz, hy, 0.011f * sz, yaw, tilt, BLOCK, c, 1f);
						// the line across its middle
						cube(out, x, y, z, 0.037f * sz, 0.006f * sz, 0.013f * sz, yaw, tilt, BLOCK, 0xFFFFFF, 1f);
					}
				}
				case ISLES -> {
					// Five little islands floating round your feet: grass on earth on a tip of stone.
					for (int i = 0; i < 5; i++) {
						float[] at = isle(i, time, sz);
						float h = at[3];
						float yaw = i * 1.3f + 0.2f * time * (i % 2 == 0 ? 1 : -1);
						int grass = s.color() == 0 ? 0x6CC24A : color(kind, s, 0.2f, i / 5f, time);
						int leaves = s.color() == 0 ? 0x3F9E3A : color(kind, s, 0.9f, i / 5f, time);
						cube(out, at[0], at[1] - 0.012f * sz, at[2], h, 0.012f * sz, h, yaw, 0, BLOCK, grass, 1f);
						cube(out, at[0], at[1] - 0.05f * sz, at[2], h * 0.92f, 0.026f * sz, h * 0.92f, yaw, 0, BLOCK, 0x8A5A3C, 1f);
						cube(out, at[0], at[1] - 0.1f * sz, at[2], h * 0.58f, 0.024f * sz, h * 0.58f, yaw, 0, BLOCK, 0x73492F, 1f);
						cube(out, at[0], at[1] - 0.142f * sz, at[2], h * 0.28f, 0.018f * sz, h * 0.28f, yaw, 0, BLOCK, 0x7D7F86, 1f);
						if (i % 2 == 0) {
							// a tree
							cube(out, at[0], at[1] + 0.03f * sz, at[2], 0.011f * sz, 0.03f * sz, 0.011f * sz, yaw, 0, BLOCK, 0x6B4A2B, 1f);
							cube(out, at[0], at[1] + 0.085f * sz, at[2], 0.04f * sz, 0.03f * sz, 0.04f * sz, yaw, 0, BLOCK, leaves, 1f);
							cube(out, at[0], at[1] + 0.128f * sz, at[2], 0.022f * sz, 0.014f * sz, 0.022f * sz, yaw, 0, BLOCK, leaves, 1f);
						} else if (i == 1) {
							// a boulder
							cube(out, at[0] + 0.3f * h * cos(yaw), at[1] + 0.018f * sz, at[2] + 0.3f * h * sin(yaw), 0.022f * sz, 0.018f * sz, 0.022f * sz, yaw, 0, BLOCK, 0x8C8E96, 1f);
						} else {
							// two flowers
							cube(out, at[0] + 0.4f * h * cos(yaw), at[1] + 0.012f * sz, at[2] + 0.4f * h * sin(yaw), 0.009f * sz, yaw, 0, BLOCK, 0xF2D43A, 1f);
							cube(out, at[0] - 0.35f * h * cos(yaw), at[1] + 0.012f * sz, at[2] + 0.3f * h * sin(yaw), 0.009f * sz, yaw, 0, BLOCK, 0xE5484D, 1f);
						}
					}
				}
				default -> {
				}
			}
		}

		// ---- The block-model auras: little models made of boxes with 8 x 8 textures ----

		/** A box like {@link #cube} with its own texture on the front, right, left, back and top (and bottom). */
		private static void box(Out out, float x, float y, float z, float hx, float hy, float hz, float yaw, float tilt, int front, int right, int left, int back, int top,
				int rgb, float alpha) {
			if (alpha <= 0.01f || hx <= 0 || hy <= 0 || hz <= 0) {
				return;
			}
			float cy = cos(yaw);
			float sy = sin(yaw);
			float ct = cos(tilt);
			float st = sin(tilt);
			float ax = cy * hx;
			float az = -sy * hx;
			float bx = sy * st * hy;
			float by = ct * hy;
			float bz = cy * st * hy;
			float cx = sy * ct * hz;
			float cyy = -st * hz;
			float cz = cy * ct * hz;
			face(out, x, y, z, cx, cyy, cz, ax, 0, az, bx, by, bz, cell(front), rgb, alpha);
			face(out, x, y, z, ax, 0, az, -cx, -cyy, -cz, bx, by, bz, cell(right), rgb, alpha);
			face(out, x, y, z, -cx, -cyy, -cz, -ax, 0, -az, bx, by, bz, cell(back), rgb, alpha);
			face(out, x, y, z, -ax, 0, -az, cx, cyy, cz, bx, by, bz, cell(left), rgb, alpha);
			face(out, x, y, z, bx, by, bz, ax, 0, az, -cx, -cyy, -cz, cell(top), rgb, alpha);
			face(out, x, y, z, -bx, -by, -bz, ax, 0, az, cx, cyy, cz, cell(top), rgb, alpha);
		}

		/** An upright block, one texture round its sides and one on top. */
		private static void block(Out out, float x, float y, float z, float half, float yaw, int side, int top, int rgb) {
			box(out, x, y, z, half, half, half, yaw, 0, side, side, side, side, top, rgb, 1f);
		}

		/** A model's place in the world: its origin, where its front points (yaw), how far it is pitched and how big one unit is. */
		private static float[] model(float x, float y, float z, float yaw, float tilt, float unit) {
			return new float[] {x, y, z, yaw, tilt, unit};
		}

		/** A point of a model (units to the right, up, forward) in the world. */
		private static float[] at(float[] m, float lx, float ly, float lz) {
			float cy = cos(m[3]);
			float sy = sin(m[3]);
			float ct = cos(m[4]);
			float st = sin(m[4]);
			float u = m[5];
			return new float[] {m[0] + (cy * lx + sy * st * ly + sy * ct * lz) * u, m[1] + (ct * ly - st * lz) * u, m[2] + (-sy * lx + cy * st * ly + cy * ct * lz) * u};
		}

		/** One box of a model: its middle and half sizes in the model's units. */
		private static void part(Out out, float[] m, float lx, float ly, float lz, float hx, float hy, float hz, int shape, int rgb) {
			skin(out, m, lx, ly, lz, hx, hy, hz, shape, shape, shape, shape, shape, rgb);
		}

		private static void skin(Out out, float[] m, float lx, float ly, float lz, float hx, float hy, float hz, int front, int right, int left, int back, int top, int rgb) {
			float[] c = at(m, lx, ly, lz);
			float u = m[5];
			box(out, c[0], c[1], c[2], hx * u, hy * u, hz * u, m[3], m[4], front, right, left, back, top, rgb, 1f);
		}

		/** A box of a dragon's head: its front, both sides and top, each painted in the hide's, the trim's and its own colours. */
		private static void mask(Out out, float[] m, float lx, float ly, float lz, float hx, float hy, float hz, int[] tex, int hide, int trim) {
			float[] c = at(m, lx, ly, lz);
			float[] o = model(0, 0, 0, m[3], m[4], m[5]);
			float[] a = at(o, hx, 0, 0);
			float[] b = at(o, 0, hy, 0);
			float[] f = at(o, 0, 0, hz);
			for (int k = 0; k < 3; k++) {
				int rgb = k == 0 ? hide : k == 1 ? trim : 0xFFFFFF;
				if (tex[k] >= 0) {
					face(out, c[0], c[1], c[2], f[0], f[1], f[2], a[0], a[1], a[2], b[0], b[1], b[2], MINI_CELLS + ANIM_CELLS + tex[k], rgb, 1f);
				}
				if (tex[3 + k] >= 0) {
					face(out, c[0], c[1], c[2], a[0], a[1], a[2], -f[0], -f[1], -f[2], b[0], b[1], b[2], MINI_CELLS + ANIM_CELLS + tex[3 + k], rgb, 1f);
				}
				if (tex[6 + k] >= 0) {
					face(out, c[0], c[1], c[2], -a[0], -a[1], -a[2], f[0], f[1], f[2], b[0], b[1], b[2], MINI_CELLS + ANIM_CELLS + tex[6 + k], rgb, 1f);
				}
				if (tex[9 + k] >= 0) {
					face(out, c[0], c[1], c[2], b[0], b[1], b[2], a[0], a[1], a[2], -f[0], -f[1], -f[2], MINI_CELLS + ANIM_CELLS + tex[9 + k], rgb, 1f);
				}
			}
		}

		/** A limb hanging from a joint of a model, swung forward and back by {@code swing}. */
		private static void limb(Out out, float[] m, float lx, float ly, float lz, float hx, float hy, float hz, float swing, int shape, int rgb) {
			float[] c = at(m, lx, ly, lz);
			float[] n = model(c[0], c[1], c[2], m[3], m[4] + swing, m[5]);
			part(out, n, 0, -hy, 0, hx, hy, hz, shape, rgb);
		}

		/** A wing: a flat card hinged on a model's side ({@code side} 1 right, -1 left), raised by {@code lift}, its texture's left edge at the hinge. */
		private static void wing(Out out, float[] m, float lx, float ly, float lz, float side, float lift, float span, float chord, int shape, int rgb, float alpha) {
			float[] f = at(m, side * lx, ly, lz + chord / 2);
			float[] b = at(m, side * lx, ly, lz - chord / 2);
			float ox = side * cos(lift) * span;
			float oy = sin(lift) * span;
			float[] g = at(m, side * lx + ox, ly + oy, lz + chord / 2);
			float[] h = at(m, side * lx + ox, ly + oy, lz - chord / 2);
			dyed(out, new float[] {f[0], f[1], f[2], b[0], b[1], b[2], h[0], h[1], h[2], g[0], g[1], g[2]}, cell(shape), rgb, 1f, alpha);
		}

		/**
		 * A place to put Minecraft's own model parts into: {origin, x axis, y axis, z axis}. {@code way} 0 is a block's or item's (y up,
		 * front to the south), 1 a mob's (y down, front to the north), 2 the minecart's (y down, driving along x).
		 */
		private static float[] frame(float[] m, int way) {
			float[] r = at(m, 1, 0, 0);
			float[] u = at(m, 0, 1, 0);
			float[] f = at(m, 0, 0, 1);
			float[] b = new float[12];
			for (int i = 0; i < 3; i++) {
				float right = r[i] - m[i];
				float up = u[i] - m[i];
				float front = f[i] - m[i];
				b[i] = m[i];
				b[3 + i] = way == 2 ? front : right;
				b[6 + i] = way == 0 ? up : -up;
				b[9 + i] = way == 0 ? front : way == 1 ? -front : right;
			}
			return b;
		}

		/** A model part hanging in another one: its pivot and turns, in the order the game applies them. */
		private static float[] bend(float[] b, float px, float py, float pz, float pitch, float yaw, float roll) {
			float sa = sin(pitch);
			float ca = cos(pitch);
			float sb = sin(yaw);
			float cb = cos(yaw);
			float sc = sin(roll);
			float cc = cos(roll);
			float[] o = new float[12];
			for (int i = 0; i < 3; i++) {
				float x = b[3 + i];
				float y = b[6 + i];
				float z = b[9 + i];
				o[i] = b[i] + x * px + y * py + z * pz;
				o[3 + i] = x * cc * cb + y * sc * cb - z * sb;
				o[6 + i] = x * (cc * sb * sa - sc * ca) + y * (sc * sb * sa + cc * ca) + z * cb * sa;
				o[9 + i] = x * (cc * sb * ca + sc * sa) + y * (sc * sb * ca - cc * sa) + z * cb * ca;
			}
			return o;
		}

		/** Four corners in a part's own units (top-left, bottom-left, bottom-right, top-right from outside), shaded by where they face. */
		private static void side(Out out, float[] b, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3,
				int cell, int rgb, float alpha, boolean shade) {
			float[] l = {x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3};
			float[] q = new float[12];
			for (int i = 0; i < 12; i++) {
				int c = i / 3 * 3;
				int k = i % 3;
				q[i] = b[k] + b[3 + k] * l[c] + b[6 + k] * l[c + 1] + b[9 + k] * l[c + 2];
			}
			float light = 1f;
			if (shade) {
				float ax = q[6] - q[3];
				float ay = q[7] - q[4];
				float az = q[8] - q[5];
				float bx = q[0] - q[3];
				float by = q[1] - q[4];
				float bz = q[2] - q[5];
				float nx = ay * bz - az * by;
				float ny = az * bx - ax * bz;
				float nz = ax * by - ay * bx;
				float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
				if (len < 1e-12f) {
					return;
				}
				light = Math.max(0.45f, Math.min(1f, 0.72f + 0.28f * ny / len + 0.12f * nx / len));
			}
			dyed(out, q, cell, rgb, light, alpha);
		}

		/** A box of a model part the way the game builds it, from corner 0 to corner 1; corners swapped show its inside. */
		private static void bone(Out out, float[] b, float x0, float y0, float z0, float x1, float y1, float z1, int[] tex, int rgb, boolean shade) {
			if (tex[0] >= 0) {
				side(out, b, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, cell(tex[0]) | ONE_SIDED, rgb, 1f, shade);
			}
			if (tex[1] >= 0) {
				side(out, b, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, cell(tex[1]) | ONE_SIDED, rgb, 1f, shade);
			}
			if (tex[2] >= 0) {
				side(out, b, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, cell(tex[2]) | ONE_SIDED, rgb, 1f, shade);
			}
			if (tex[3] >= 0) {
				side(out, b, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, cell(tex[3]) | ONE_SIDED, rgb, 1f, shade);
			}
			if (tex[4] >= 0) {
				side(out, b, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, cell(tex[4]) | ONE_SIDED, rgb, 1f, shade);
			}
			if (tex[5] >= 0) {
				side(out, b, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, cell(tex[5]) | ONE_SIDED, rgb, 1f, shade);
			}
		}

		/** Item {@code n} of M_ITEM as it lies on the ground: its picture with every pixel one deep, its middle at the origin. */
		private static void item(Out out, float[] b, int n, int rgb) {
			int front = cell(M_ITEM + n);
			side(out, b, -8, 8, 0.5f, -8, -8, 0.5f, 8, -8, 0.5f, 8, 8, 0.5f, front | ONE_SIDED, rgb, 1f, true);
			side(out, b, 8, 8, -0.5f, 8, -8, -0.5f, -8, -8, -0.5f, -8, 8, -0.5f, cell(M_ITEM + ITEMS + n) | ONE_SIDED, rgb, 1f, true);
			int[] edges = ITEM_EDGES[n];
			int white = cell(M_WHITE) | ONE_SIDED;
			for (int i = 0; i < edges.length; i += 2) {
				int way = edges[i] >> 15;
				float line = (edges[i] >> 10) & 31;
				float from = (edges[i] >> 5) & 31;
				float to = from + (edges[i] & 31);
				int own = rgb == 0xFFFFFF ? edges[i + 1] : ITEM_DYED[n][i / 2];
				int c = rgb == 0xFFFFFF || own >> 24 != 0 ? times(own, rgb) : own;
				if (way == 0) {
					side(out, b, from - 8, 8 - line, -0.5f, from - 8, 8 - line, 0.5f, to - 8, 8 - line, 0.5f, to - 8, 8 - line, -0.5f, white, c, 1f, true);
				} else if (way == 1) {
					side(out, b, from - 8, 7 - line, 0.5f, from - 8, 7 - line, -0.5f, to - 8, 7 - line, -0.5f, to - 8, 7 - line, 0.5f, white, c, 1f, true);
				} else if (way == 2) {
					side(out, b, line - 8, 8 - from, -0.5f, line - 8, 8 - to, -0.5f, line - 8, 8 - to, 0.5f, line - 8, 8 - from, 0.5f, white, c, 1f, true);
				} else {
					side(out, b, line - 7, 8 - from, 0.5f, line - 7, 8 - to, 0.5f, line - 7, 8 - to, -0.5f, line - 7, 8 - from, -0.5f, white, c, 1f, true);
				}
			}
		}

		private static int times(int a, int b) {
			return ((a >> 16 & 255) * (b >> 16 & 255) / 255) << 16 | ((a >> 8 & 255) * (b >> 8 & 255) / 255) << 8 | (a & 255) * (b & 255) / 255;
		}

		/** The colour the game gives the note of a pitch (0..1). */
		private static int noteColor(float f) {
			int r = (int) (255 * Math.max(0f, sin(f * TAU) * 0.65f + 0.35f));
			int g = (int) (255 * Math.max(0f, sin((f + 1 / 3f) * TAU) * 0.65f + 0.35f));
			int b = (int) (255 * Math.max(0f, sin((f + 2 / 3f) * TAU) * 0.65f + 0.35f));
			return r << 16 | g << 8 | b;
		}

		/** An experience orb's colour, running between green and yellow like the game's. */
		private int orbColor(Settings s, float seed) {
			if (s.color() != 0) {
				return color(kind, s, seed, seed, time);
			}
			float g = time * 10 + seed * 20;
			return (int) ((sin(g) + 1) * 127.5f) << 16 | 0xFF00 | (int) ((sin(g + 4.1887903f) + 1) * 25.5f);
		}

		/** A plant like Minecraft's: two crossed cards standing on y, stretched to the block's corners. */
		private static void plant(Out out, float x, float y, float z, float half, float yaw, int shape, int rgb) {
			for (int k = 0; k < 2; k++) {
				float cx = cos(yaw + k * TAU / 4) * half * 1.27f;
				float cz = sin(yaw + k * TAU / 4) * half * 1.27f;
				dyed(out, new float[] {x - cx, y + half * 2, z - cz, x - cx, y, z - cz, x + cx, y, z + cz, x + cx, y + half * 2, z + cz}, cell(shape), rgb, 1f, 1f);
			}
		}

		/** A piece of a flat band round you between two angles, its texture running along it. */
		private static void band(Out out, float a, float b, float inner, float outer, float ya, float yb, int shape, int rgb, float alpha) {
			dyed(out, new float[] {inner * cos(b), yb, inner * sin(b), inner * cos(a), ya, inner * sin(a), outer * cos(a), ya, outer * sin(a), outer * cos(b), yb, outer * sin(b)},
					cell(shape), rgb, 1f, alpha);
		}

		/** The texture's own colours (or {@code own} for a grey one), unless a colour was chosen. */
		private int paint(Settings s, int own, float f, float hueSeed) {
			return s.color() == 0 ? own : color(kind, s, f, hueSeed, time);
		}

		/** A loose little cube: {@code falls} makes it drop, else it drifts along. */
		private P bit(double x, double y, double z, float life, float size, int rgb, boolean falls) {
			P p = spawn(x, y, z, life, size, falls ? ROLE_VBIT : BLOCK);
			p.tint = rgb;
			return p;
		}

		private static float hop(float f) {
			return 4 * f * (1 - f);
		}

		/** Whether something that happens every {@code period} seconds (shifted by {@code shift}) happened since {@code before}. */
		private boolean struck(float before, float period, float shift) {
			return before > 0 && Math.floor(time / period + shift) > Math.floor(before / period + shift);
		}

		/** Bee {@code i}: {x, y, z, angle, how far down at a flower (0..1)}. */
		private static float[] bee(int i, float at, float sz) {
			float a = i * TAU / 5 + at * 0.75f + 0.25f * sin(at * 1.1f + i * 2f);
			float v = frac(at / 5f + i * 0.4f);
			float dip = v < 0.4f ? sin(v / 0.4f * TAU / 2) : 0f;
			dip = ease(dip);
			float r = (0.62f + 0.1f * dip + 0.05f * sin(at * 1.7f + i * 1.3f)) * sz;
			float high = 0.85f + 0.2f * i + 0.07f * sin(at * 2.3f + i * 2.4f);
			return new float[] {r * cos(a), high + (0.36f * sz - high) * dip, r * sin(a), a, dip};
		}

		private static float railY(float a, float sz) {
			return (0.5f + 0.27f * sin(a) + 0.12f * sin(2 * a + 1f)) * sz;
		}

		/** The front cart's angle: slow over the top, fast through the valley. */
		private static float trainAt(float at) {
			float o = at * 1.25f;
			return o + 0.5f * cos(o);
		}

		/** The dragon's way round you: height at angle {@code a}. */
		private static float wyrmY(float a) {
			return 1.02f + 0.5f * sin(a * 0.62f);
		}

		private void emitModels(float t, Settings s, float before, double px, double py, double pz) {
			float sz = s.size();
			switch (kind) {
				case BEES -> {
					for (int k = count(t, 3f * s.density()); k > 0; k--) {
						float[] at = bee(random.nextInt(5), time, sz);
						P p = spawn(px + at[0], py + at[1] - 0.06, pz + at[2], rnd(0.8f, 1.2f), 0.028f * sz, M_NECTAR);
						p.tint = paint(s, 0xEBC7B8, 0.2f, 0.2f);
					}
				}
				case COASTER -> {
					// Sparks off the wheels in the fast part.
					float a = trainAt(time);
					if (sin(a) < 0.2f) {
						for (int k = count(t, 26 * s.density()); k > 0; k--) {
							float b = a - rnd(0, 0.55f);
							P p = bit(px + 0.7f * sz * cos(b), py + railY(b, sz) + 0.02, pz + 0.7f * sz * sin(b), rnd(0.2f, 0.4f), rnd(0.006f, 0.011f) * sz,
									paint(s, random.nextBoolean() ? 0xFFD84D : 0xFF8A1F, 0.1f, 0.1f), true);
							p.vx = rnd(-0.4f, 0.4f) + sin(b) * 0.5f;
							p.vy = rnd(0.4f, 1.1f);
							p.vz = rnd(-0.4f, 0.4f) - cos(b) * 0.5f;
						}
					}
				}
				case LIBRARY -> {
					for (int k = count(t, 6 * s.density()); k > 0; k--) {
						float a = random.nextInt(10) * TAU / 10;
						P p = spawn(px + 0.72f * sz * cos(a), py + 0.3f * sz, pz + 0.72f * sz * sin(a), 1.7f, 0.045f * sz, M_SGA + random.nextInt(6));
						p.spin = (float) (py + 2.12);
					}
				}
				case REEF -> {
					for (int k = count(t, 7 * s.density()); k > 0; k--) {
						float a = rnd(0, TAU);
						float r = rnd(0.5f, 0.8f) * sz;
						P p = spawn(px + r * cos(a), py + 0.1, pz + r * sin(a), rnd(1.6f, 2.6f), rnd(0.025f, 0.045f) * sz, M_BUBBLE);
						p.tint = paint(s, 0xFFFFFF, 0f, 0f);
						p.vy = rnd(0.5f, 0.8f);
					}
				}
				case BLAZE -> {
					for (int k = count(t, 6 * s.density()); k > 0; k--) {
						float[] f = floating(random.nextInt(3), 3, 0.4f, sz);
						P p = spawn(px + f[1] + rnd(-0.13f, 0.13f) * sz, py + f[2] + rnd(-0.2f, 0.2f) * sz, pz + f[3] + rnd(-0.13f, 0.13f) * sz, rnd(0.7f, 1.1f), rnd(0.04f, 0.06f) * sz, M_SMOKE);
						p.tint = mix(0x000000, 0xFFFFFF, rnd(0.05f, 0.3f));
						p.vy = rnd(0.15f, 0.35f);
					}
				}
				case SNOWFLAKES -> {
					for (int k = count(t, 13 * s.density()); k > 0; k--) {
						float a = rnd(0, TAU);
						float r = rnd(0.45f, 0.95f) * sz;
						P p = bit(px + r * cos(a), py + rnd(1.7f, 2.1f), pz + r * sin(a), rnd(2.2f, 2.9f), rnd(0.009f, 0.017f) * sz, paint(s, 0xFFFFFF, 0f, 0f), false);
						p.vy = -rnd(0.6f, 0.8f);
					}
				}
				case GEMS -> {
					for (int k = count(t, 7 * s.density()); k > 0; k--) {
						int i = random.nextInt(6);
						float[] f = floating(i, 6, 0.4f, sz);
						P p = bit(px + f[1] + rnd(-0.1f, 0.1f) * sz, py + f[2] + rnd(-0.1f, 0.1f) * sz, pz + f[3] + rnd(-0.1f, 0.1f) * sz, rnd(0.6f, 1f), rnd(0.008f, 0.014f) * sz,
								mix(paint(s, GEM_COLORS[i % 3], (i % 3) / 2f, i / 6f), 0xFFFFFF, 0.4f), false);
						p.vy = -rnd(0.1f, 0.3f);
					}
				}
				case WYRM -> {
					// It breathes for a moment every few seconds.
					if (frac(time / 5f) < 0.24f) {
						float a = time * 1.5f + 0.24f;
						for (int k = count(t, 60 * s.density()); k > 0; k--) {
							P p = bit(px + 0.64f * sz * cos(a), py + wyrmY(a), pz + 0.64f * sz * sin(a), rnd(0.35f, 0.65f), rnd(0.012f, 0.028f) * sz,
									paint(s, k % 3 == 0 ? 0xFFFFFF : random.nextBoolean() ? 0xE86BFF : 0xA23BFF, 0.1f, 0.1f), false);
							p.vx = -sin(a) * rnd(1.3f, 1.9f) + rnd(-0.25f, 0.25f);
							p.vy = rnd(-0.25f, 0.25f);
							p.vz = cos(a) * rnd(1.3f, 1.9f) + rnd(-0.25f, 0.25f);
						}
					}
				}
				case MONARCHS -> {
					for (int k = count(t, 5 * s.density()); k > 0; k--) {
						float a = rnd(0, TAU);
						P p = bit(px + 0.6f * sz * cos(a), py + rnd(0.5f, 1.8f), pz + 0.6f * sz * sin(a), rnd(0.8f, 1.3f), rnd(0.006f, 0.01f) * sz, paint(s, 0xFFD27A, 0.2f, 0.2f), false);
						p.vy = -rnd(0.1f, 0.25f);
					}
				}
				case IMPERIAL -> {
					// Sparks trailing off the pearl.
					float[] at = coil(-3f, time, sz);
					for (int k = count(t, 11 * s.density()); k > 0; k--) {
						P p = bit(px + at[1] * cos(at[0]), py + at[2] + 0.05f * sz, pz + at[1] * sin(at[0]), rnd(0.5f, 0.9f), rnd(0.008f, 0.015f) * sz,
								paint(s, random.nextBoolean() ? 0xFFD84D : 0xBFF4FF, 0f, 0f), false);
						p.vx = rnd(-0.15f, 0.15f);
						p.vy = rnd(-0.2f, 0.2f);
						p.vz = rnd(-0.15f, 0.15f);
					}
				}
				case JUKEBOX -> {
					for (int i = 0; i < 4; i++) {
						if (struck(before, 1.92f, i / 4f)) {
							float a = time * 0.45f + i * TAU / 4;
							P p = spawn(px + 0.78f * sz * cos(a), py + recordY(i) + 0.2f * sz, pz + 0.78f * sz * sin(a), 1.5f, 0.085f * sz, M_NOTE);
							p.vy = 0.5f;
							p.tint = paint(s, noteColor(random.nextFloat()), random.nextFloat(), random.nextFloat());
						}
					}
				}
				case LEVELUP -> {
					for (int k = count(t, 9 * s.density()); k > 0; k--) {
						float a = rnd(0, TAU);
						P p = spawn(px + 0.95f * sz * cos(a), py + rnd(0.3f, 1.7f), pz + 0.95f * sz * sin(a), rnd(0.9f, 1.2f), rnd(0.035f, 0.06f) * sz, M_ORB + random.nextInt(3));
						p.spin = (float) (py + 0.95);
					}
				}
				default -> {
				}
			}
		}

		private void moveModels(P p, float t, double px, double pz) {
			if (kind == Kind.LIBRARY || kind == Kind.LEVELUP) {
				// Drawn in, swirling: signs into the book over your head, orbs into you.
				float in = kind == Kind.LIBRARY ? 0f : 0.3f;
				float dx = (float) (px - p.x);
				float dy = p.spin - (float) p.y;
				float dz = (float) (pz - p.z);
				float d = Math.max(0.05f, (float) Math.sqrt(dx * dx + dz * dz));
				float pull = kind == Kind.LIBRARY ? (p.age < 0.9f ? 0f : 1.4f) : (d - in) * 2.2f;
				p.vx = dx / d * pull - dz / d * 0.6f;
				p.vy = dy * (kind == Kind.LIBRARY ? 1.9f : 2.4f);
				p.vz = dz / d * pull + dx / d * 0.6f;
			} else if (kind == Kind.BEES) {
				p.vy = Math.max(-1.2f, p.vy - 1.6f * t);
			} else if (kind == Kind.SNOWFLAKES || kind == Kind.REEF) {
				p.vx = 0.12f * sin(p.age * 3 + p.seed * 20);
				p.vz = 0.12f * cos(p.age * 2.6f + p.seed * 13);
			} else if (kind == Kind.WYRM) {
				float drag = Math.max(0f, 1f - 1.8f * t);
				p.vx *= drag;
				p.vy *= drag;
				p.vz *= drag;
			}
		}

		private void drawModelParticle(P p, Settings s, float x, float y, float z, float f, Out out) {
			if (p.shape == ROLE_VBIT || p.shape == BLOCK) {
				float shrink = Math.min(1f, (1 - f) * 3);
				cube(out, x, y, z, p.size * shrink, p.seed * 6 + (p.shape == BLOCK ? 0 : p.age * 6), 0, BLOCK, p.tint, 1f);
			} else if (p.shape == M_SMOKE) {
				out.sprite(x, y, z, p.size, p.tint, 1f, (M_SMOKE + 7 - Math.min(7, (int) (f * 8))) | FACING);
			} else if (p.shape == M_NECTAR || p.shape == M_BUBBLE) {
				out.sprite(x, y, z, p.size, p.tint, 1f, p.shape | FACING);
			} else if (p.shape == M_NOTE) {
				out.sprite(x, y, z, p.size, p.tint, 1f, M_NOTE | FACING);
			} else if (kind == Kind.LEVELUP) {
				out.sprite(x, y, z, p.size, orbColor(s, p.seed), fade(p, 8, 5), p.shape | FACING);
			} else if (kind == Kind.LIBRARY) {
				int c = mix(0x000000, 0xE6E6FF, 0.4f + 0.6f * p.seed);
				out.sprite(x, y, z, p.size, s.color() == 0 ? c : color(kind, s, p.seed, p.seed, time), 1f, p.shape | FACING);
			} else {
				out.sprite(x, y, z, p.size, color(kind, s, p.seed, p.seed, time), fade(p, 5, 3), p.shape | FACING);
			}
		}

		private void drawModels(Settings s, Out out) {
			switch (kind) {
				case BEES -> drawBees(s, out);
				case COASTER -> drawCoaster(s, out);
				case LIBRARY -> drawLibrary(s, out);
				case HEARTS -> drawHearts(s, out);
				case BUBBLES -> drawBubbles(s, out);
				case REEF -> drawReef(s, out);
				case BLAZE -> drawBlazes(s, out);
				case SNOWFLAKES -> drawSnowflakes(s, out);
				case GEMS -> drawGems(s, out);
				case WYRM -> drawWyrm(s, out);
				case ARMORY -> drawArmory(s, out);
				case MONARCHS -> drawMonarchs(s, out);
				case IMPERIAL -> drawImperial(s, out);
				case JUKEBOX -> drawJukebox(s, out);
				case LEVELUP -> drawLevelUp(s, out);
				case SAKURA -> drawSakura(s, out);
				case WILDFIRE -> drawWildfire(s, out);
				case RIPTIDE -> drawRiptide(s, out);
				case OVERGROWTH -> drawOvergrowth(s, out);
				case VOLTAGE -> drawVoltage(s, out);
				case SPIRITFIRE -> drawSpiritfire(s, out);
				case CRESCENT -> drawCrescent(s, out);
				case CYCLONE -> drawCyclone(s, out);
				case SHADE -> drawShade(s, out);
				case FROSTBITE -> drawFrostbite(s, out);
				case STARBURST -> drawStarburst(s, out);
				case BLACKHOLE -> drawBlackhole(s, out);
				case PLANETS -> drawPlanets(s, out);
				case NEBULA -> drawNebula(s, out);
				case NIGHTWING -> drawNightwing(s, out);
				case JELLYFISH -> drawJellyfish(s, out);
				case UFO -> drawUfo(s, out);
				case GLITCH -> drawGlitch(s, out);
				case GHOSTS -> drawGhosts(s, out);
				case ARCADE -> drawArcade(s, out);
				case TEMPEST -> drawTempest(s, out);
				default -> {
				}
			}
		}

		/** Picture {@code n} of the drawn animations as a sprite shape; in a chosen colour its grey twin, unless it always keeps its own. */
		private static int shot(Settings s, int n) {
			return plain(s.color() == 0 || n >= A_STILL ? n : n + A_TWIN);
		}

		private static int plain(int n) {
			return FRAME | n << 18 | MINI_SHAPES;
		}

		/** Whether a chosen colour leaves parts of picture {@code n} alone (eyes, white, leaves): {@link #rest} draws those. */
		private static boolean mixed(Settings s, int n) {
			return s.color() != 0 && n >= A_PART && n < A_STILL;
		}

		private static int rest(int n) {
			return plain(n - A_PART + A_KEPT);
		}

		private void show(Settings s, Out out, float x, float y, float z, float half, int n, float f, float rot) {
			if (mixed(s, n)) {
				out.sprite(x, y, z, half, 0xFFFFFF, 1f, rest(n) | FACING, rot);
			}
			out.sprite(x, y, z, half, n >= A_STILL ? 0xFFFFFF : paint(s, 0xFFFFFF, f, f), 1f, shot(s, n) | FACING, rot);
		}

		/** One upright picture on the wall of a cylinder round you, its left edge at angle {@code a}, its right at {@code b}. */
		private void wall(Settings s, Out out, float a, float b, float r, float low, float high, int n, float f) {
			float ax = r * cos(a);
			float az = r * sin(a);
			float bx = r * cos(b);
			float bz = r * sin(b);
			float[] at = {ax, high, az, ax, low, az, bx, low, bz, bx, high, bz};
			if (mixed(s, n)) {
				out.quad(at, cell(rest(n)), 0xFFFFFF, 1f);
			}
			out.quad(at, cell(shot(s, n)), paint(s, 0xFFFFFF, f, f), 1f);
		}

		private void drawWildfire(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 11; i++) {
				float a = i * TAU / 11 + 0.15f * hash(i, 71);
				float r = (0.6f + 0.1f * hash(i, 72)) * sz;
				float half = (0.2f + 0.12f * hash(i, 73)) * sz;
				show(s, out, r * cos(a), half, r * sin(a), half, A_FLAME + i % 2 * 8 + (int) (time * 12 + i * 3) % 8, hash(i, 74), 0);
			}
			// flames let go of the ring and wind up round you, burning out on the way
			for (int i = 0; i < 9; i++) {
				float w = frac(time * 0.3f + i / 9f);
				float a = time * 0.5f + i * TAU / 3 + w * 3.4f;
				float half = 0.21f * sz * (1 - w * 0.75f) * Math.min(1f, w * 6);
				show(s, out, 0.62f * sz * cos(a), 0.3f + 1.55f * w, 0.62f * sz * sin(a), half, A_FLAME + i % 2 * 8 + (int) (time * 14 + i * 5) % 8, w, 0);
			}
		}

		private void drawRiptide(Settings s, Out out) {
			float sz = s.size();
			float r = 0.74f * sz;
			int f = (int) (time * 9) % 8;
			for (int i = 0; i < 10; i++) {
				float a = -i * TAU / 10;
				float half = 0.235f * sz;
				float y = 0.92f + 0.03f * sin(time * 1.5f);
				wall(s, out, a, a - TAU / 10, r, y - half, y + half, A_WAVE + f * 2 + i % 2, 0.5f);
			}
			// spray: thrown up off the crests, falling back
			for (int i = 0; i < 10; i++) {
				float w = time * 1.1f + hash(i, 75);
				int id = i + ((int) w) % 512 * 11;
				w = frac(w);
				float a = TAU * hash(id, 76) + w * 0.5f;
				float out2 = r + (0.02f + 0.16f * hash(id, 77)) * w * sz;
				float y = 1.1f + (1.5f * w - 1.9f * w * w) * (0.5f + 0.5f * hash(id, 78));
				show(s, out, out2 * cos(a), y, out2 * sin(a), (0.022f + 0.016f * hash(id, 79)) * sz, A_DROP, 0.3f, 0);
			}
		}

		private void drawOvergrowth(Settings s, Out out) {
			float sz = s.size();
			// 10 s: climbing for six, in flower for two and a half, then back down
			float w = time % 10;
			float grown = w < 6 ? w / 6 : w < 8.5f ? 1 : 1 - (w - 8.5f) / 1.5f;
			int steps = 26;
			float tip = grown * (steps + 9);
			for (int v = 0; v < 2; v++) {
				for (int k = 0; k < steps && k < tip; k++) {
					float a = v * TAU / 2 + 0.6f - k * 0.3f;
					float b = a - 0.3f;
					float r = (0.56f + 0.05f * sin(k * 0.9f)) * sz;
					float q = (0.56f + 0.05f * sin(k * 0.9f + 0.9f)) * sz;
					float y = 0.06f + 1.5f * k / steps;
					float up = 0.06f + 1.5f * (k + 1) / steps;
					float half = 0.042f * sz;
					out.quad(new float[] {r * cos(a), y + half, r * sin(a), r * cos(a), y - half, r * sin(a), q * cos(b), up - half, q * sin(b), q * cos(b), up + half, q * sin(b)},
							cell(plain(A_VINE)), 0xFFFFFF, 1f);
					if (k % 2 == 1) {
						int f = Math.max(0, Math.min(7, (int) (tip - k)));
						int j = k / 2 + v;
						float size = (0.15f + 0.04f * hash(k, 81 + v)) * sz;
						show(s, out, 1.04f * r * cos(a), y + size * 0.9f, 1.04f * r * sin(a), size, A_PLANT + (j % 3 == 0 ? 0 : j % 3 == 1 ? 16 : 8) + f, j % 3 == 1 ? 0.8f : 0f, 0);
					}
				}
			}
		}

		private void drawVoltage(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 8; i++) {
				float w = time * 1.5f + i / 8f + 0.2f * hash(i, 83);
				int id = i + ((int) w) % 512 * 9;
				int f = (int) (frac(w) * 9);
				float a = i * TAU * 0.382f + 2 * hash(id, 84);
				float r = (0.52f + 0.16f * hash(id, 85)) * sz;
				float y = 0.35f + 1.35f * hash(id, 86);
				if (f < 6) {
					show(s, out, r * cos(a), y, r * sin(a), (0.2f + 0.13f * hash(id, 87)) * sz, A_BOLT + id % 3 * 6 + f, 0.2f, 2.4f * hash(id, 88) - 1.2f);
				}
			}
			for (int i = 0; i < 10; i++) {
				float w = time * 1.9f + hash(i, 89);
				int id = i + ((int) w) % 512 * 11;
				int f = (int) (frac(w) * 6);
				float a = TAU * hash(id, 91);
				float r = (0.55f + 0.25f * hash(id, 92)) * sz;
				if (f < 5) {
					show(s, out, r * cos(a), 0.15f + 1.75f * hash(id, 93), r * sin(a), (0.05f + 0.05f * hash(id, 94)) * sz, A_SPARK + f, 0.4f, 0);
				}
			}
		}

		private void drawSpiritfire(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 4; i++) {
				for (int k = 4; k >= 0; k--) {
					float at = time - k * 0.11f;
					float a = at * 1.5f + i * TAU / 4;
					float r = (0.74f + 0.05f * sin(at * 2.1f + i)) * sz;
					float y = 1.0f + 0.42f * sin(at * 1.1f + i * 1.7f);
					int n = k > 0 ? A_PUFF + k - 1 : frac(time * 0.4f + i * 0.31f) > 0.95f ? A_WISP + 8 : A_WISP + (int) (time * 11 + i * 3) % 8;
					show(s, out, r * cos(a), k == 0 ? y + 0.05f * sz : y, r * sin(a), (k == 0 ? 0.19f : 0.075f) * sz, n, k / 5f, 0);
				}
			}
		}

		private void drawCrescent(Settings s, Out out) {
			float sz = s.size();
			float w = time % 1.5f;
			int round = (int) (time / 1.5f) % 512;
			for (int i = 0; i < 3; i++) {
				int f = (int) Math.floor((w - i * 0.36f) * 13);
				if (f < 0 || f > 7) {
					continue;
				}
				// a band round you, leaning; every other swing goes the other way round
				float from = TAU * hash(round * 3 + i, 95);
				float lean = i == 2 ? 0.12f : 0.42f;
				float way = i == 1 ? 1 : -1;
				float r = (0.8f + 0.06f * i) * sz;
				float half = 0.29f * sz;
				float y = 1.0f + 0.12f * (i - 1);
				for (int k = 0; k < 6; k++) {
					float a = from + way * k * 0.7f;
					float b = a + way * 0.7f;
					float ya = y + lean * sz * sin(k * 0.7f - 2.1f);
					float yb = y + lean * sz * sin((k + 1) * 0.7f - 2.1f);
					int n = A_SLASH + f * 6 + k;
					float[] at = {r * cos(a), ya + half, r * sin(a), r * cos(a), ya - half, r * sin(a), r * cos(b), yb - half, r * sin(b), r * cos(b), yb + half, r * sin(b)};
					if (mixed(s, n)) {
						out.quad(at, cell(rest(n)), 0xFFFFFF, 1f);
					}
					out.quad(at, cell(shot(s, n)), paint(s, 0xFFFFFF, i / 2f, i / 3f), 1f);
				}
			}
		}

		private void drawCyclone(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 8; i++) {
				float w = time * 0.95f + i * 0.382f;
				int id = i + ((int) w) % 512 * 13;
				int f = (int) (frac(w) * 9);
				if (f > 7) {
					continue;
				}
				float up = (i + 0.6f * hash(id, 96)) / 8;
				float r = (0.42f + 0.42f * up) * sz;
				float y = 0.12f + 1.7f * up;
				float half = (0.17f + 0.06f * up) * sz;
				float step = 2 * half / r;
				float a = TAU * hash(id, 97) - time * 2.2f;
				for (int k = 0; k < 3; k++) {
					wall(s, out, a - k * step, a - (k + 1) * step, r, y - half, y + half, A_GUST + f * 3 + k, up);
				}
			}
		}

		private void drawShade(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 9; i++) {
				float a = i * TAU / 9 + 0.2f * hash(i, 98);
				float r = (0.56f + 0.12f * hash(i, 99)) * sz;
				float half = (0.24f + 0.13f * hash(i, 101)) * sz;
				show(s, out, r * cos(a), half, r * sin(a), half, A_TENDRIL + (int) (time * 8 + i * 3) % 8, hash(i, 102), 0);
			}
			for (int i = 0; i < 6; i++) {
				float w = time * 0.4f + i * 0.382f;
				int id = i + ((int) w) % 512 * 7;
				w = frac(w) * 24;
				if (w < 20) {
					float a = i * TAU / 6 + 0.8f * hash(id, 103);
					float r = (0.6f + 0.15f * hash(id, 104)) * sz;
					int f = w < 1 || w >= 19 ? 2 : w < 2 || w >= 18 || w >= 10 && w < 11 ? 1 : 0;
					show(s, out, r * cos(a), 0.95f + 0.9f * hash(id, 105), r * sin(a), (0.09f + 0.04f * hash(id, 106)) * sz, A_EYES + f, 0.1f, 0);
				}
			}
		}

		private void drawFrostbite(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 9; i++) {
				float w = time * 0.42f + i * 0.382f;
				int id = i + ((int) w) % 512 * 11;
				w = frac(w) * 20;
				int f = w < 5 ? (int) w : w < 13 ? 4 : w < 15 ? 5 : w < 17 ? 6 : w < 18.5f ? 7 : -1;
				if (f >= 0) {
					float a = i * TAU / 9 + 0.4f * hash(id, 107) + time * 0.2f;
					float r = (0.62f + 0.14f * hash(id, 108)) * sz;
					show(s, out, r * cos(a), 0.3f + 1.3f * frac(i * 0.382f + 0.2f * hash(id, 109)), r * sin(a), (0.17f + 0.1f * hash(id, 111)) * sz, A_CRYSTAL + f, hash(id, 112), 0);
				}
			}
		}

		private void drawStarburst(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 12; i++) {
				float w = time * 1.15f + i * 0.382f;
				int id = i + ((int) w) % 512 * 13;
				int f = (int) (frac(w) * 10);
				if (f < 7) {
					float a = i * TAU / 12 + 0.9f * hash(id, 113);
					float r = (0.58f + 0.24f * hash(id, 114)) * sz;
					show(s, out, r * cos(a), 0.15f + 1.75f * hash(id, 115), r * sin(a), (0.17f + 0.14f * hash(id, 116)) * sz, A_BURST + id % 3 * 7 + f, id % 3 / 2f, 0);
				}
			}
		}

		/** A drawn creature on its way round, {@code wide} half its length; it looks to the right in its picture and flies with {@code way}. */
		private void swim(Settings s, Out out, float a, float way, float r, float y, float wide, float high, float rise, int n, float f) {
			float half = (float) Math.atan2(wide, r) * -way;
			// the head's edge is the picture's right one; seen from outside, right is the smaller angle
			float ax = r * cos(a + half);
			float az = r * sin(a + half);
			float bx = r * cos(a - half);
			float bz = r * sin(a - half);
			float[] at = {ax, y + high - rise, az, ax, y - high - rise, az, bx, y - high + rise, bz, bx, y + high + rise, bz};
			if (mixed(s, n)) {
				out.quad(at, cell(rest(n)), 0xFFFFFF, 1f);
			}
			out.quad(at, cell(shot(s, n)), paint(s, 0xFFFFFF, f, f), 1f);
		}

		private void drawBlackhole(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 3; i++) {
				float a = time * 0.35f + i * TAU / 3;
				float r = 0.82f * sz;
				float y = 0.45f + 0.62f * i + 0.05f * sin(time * 1.2f + i * 2);
				float x = r * cos(a);
				float z = r * sin(a);
				show(s, out, x, y, z, (0.42f - 0.03f * i) * sz, A_HOLE + (int) (time * 12 + i * 3) % 8, i / 3f, 0);
				// loose pixels winding in along the disk
				for (int k = 0; k < 10; k++) {
					float w = time * 0.55f + hash(i * 10 + k, 126);
					int id = i * 10 + k + ((int) w) % 512 * 31;
					w = frac(w);
					float b = TAU * hash(id, 127) + 5 * w * w;
					float d = (0.62f - 0.3f * w) * sz;
					float across = d * cos(b);
					cube(out, x - sin(a) * across, y + d * sin(b) * 0.42f, z + cos(a) * across, 0.016f * sz * Math.min(1f, w * 6), a, 0, BLOCK,
							k % 3 == 0 ? 0xFFFFFF : paint(s, k % 3 == 1 ? 0xE040D8 : 0x8A22C8, i / 3f, hash(id, 128)), 1f);
				}
			}
		}

		private void drawPlanets(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 5; i++) {
				float a = time * (0.62f - 0.05f * i) + i * TAU * 0.382f;
				float r = (0.68f + 0.05f * i) * sz;
				float half = (i == 3 ? 0.21f : i == 1 ? 0.25f : 0.15f + 0.008f * i) * sz;
				float y = 0.35f + 0.34f * i + 0.13f * sin(a + i * 1.9f);
				show(s, out, r * cos(a), y, r * sin(a), half, A_GLOBE + i * 8 + (int) (time * 7 + i * 3) % 8, i / 5f, 0);
			}
			stars(s, out, 14, 0x9FC8FF);
		}

		/** Little stars blinking on and off all round. */
		private void stars(Settings s, Out out, int n, int own) {
			float sz = s.size();
			for (int i = 0; i < n; i++) {
				float w = time * 0.5f + i * 0.382f;
				int id = i + ((int) w) % 512 * 17;
				w = frac(w);
				float a = i * TAU / n + 0.4f * hash(id, 129);
				float r = (0.62f + 0.36f * hash(id, 131)) * sz;
				float half = 0.0145f * sz;
				float x = r * cos(a);
				float y = 0.12f + 1.85f * hash(id, 132);
				float z = r * sin(a);
				int c = i % 3 == 0 ? 0xFFFFFF : paint(s, own, hash(id, 133), hash(id, 134));
				if (w > 0.12f && w < 0.88f) {
					cube(out, x, y, z, half, a, 0, BLOCK, c, 1f);
				}
				if (w > 0.4f && w < 0.6f) {
					// at its brightest a plus of pixels
					cube(out, x, y, z, half, half * 3, half, -a, 0, BLOCK, c, 1f);
					cube(out, x, y, z, half, half, half * 3, -a, 0, BLOCK, c, 1f);
				}
			}
		}

		private void drawNebula(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 4; i++) {
				float a = time * 0.22f + i * TAU / 4;
				float r = 0.8f * sz;
				float y = 0.55f + 0.42f * (i * 2 % 5) * 0.8f + 0.04f * sin(time + i * 2);
				show(s, out, r * cos(a), y, r * sin(a), (0.36f - 0.035f * i) * sz, A_SPIRAL + (int) (time * 7 + i * 3) % 8, i / 4f, 0);
			}
			for (int i = 0; i < 3; i++) {
				float w = time * 0.5f + i / 3f;
				int id = i + ((int) w) % 512 * 5;
				w = frac(w) * 1.6f;
				if (w < 1) {
					float way = id % 2 == 0 ? 1 : -1;
					float a = TAU * hash(id, 135) + way * w * 2.6f;
					float grow = Math.min(1f, Math.min(w, 1 - w) * 7);
					swim(s, out, a, way, 0.95f * sz, 0.7f + 1.2f * hash(id, 136) - 0.45f * w, 0.15f * sz * grow, 0.05f * sz * grow, -0.04f * sz * grow,
							A_COMET + (int) (time * 14) % 4, 0.2f);
				}
			}
			stars(s, out, 16, 0xFF9AE0);
		}

		private void drawNightwing(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 10; i++) {
				float way = i % 3 == 0 ? -1 : 1;
				float a = i * TAU / 10 + way * time * (0.75f + 0.35f * hash(i, 137)) + 0.25f * sin(time * 1.7f + i * 2);
				float r = (0.66f + 0.2f * hash(i, 138) + 0.06f * sin(time * 2.3f + i)) * sz;
				float y = 0.35f + 1.5f * frac(i * 0.382f) + 0.13f * sin(time * 2.1f + i * 1.7f);
				show(s, out, r * cos(a), y, r * sin(a), (0.13f + 0.06f * hash(i, 139)) * sz, A_BAT + (int) (time * 13 + i * 5) % 6, i / 10f, 0);
			}
		}

		private void drawJellyfish(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 7; i++) {
				float w = time * 0.13f + i / 7f;
				int id = i + ((int) w) % 512 * 9;
				w = frac(w);
				// a push with every beat, drifting on between them
				float beat = time * 0.95f + i * 0.31f;
				float a = i * TAU * 0.382f + 0.7f * hash(id, 141) + time * 0.18f;
				float r = (0.66f + 0.17f * hash(id, 142)) * sz;
				float y = 0.1f + 1.75f * w + 0.035f * sin(TAU * beat + 2.4f);
				float half = (0.17f + 0.06f * hash(id, 143)) * sz * Math.min(1f, Math.min(w, 1 - w) * 9);
				show(s, out, r * cos(a), y, r * sin(a), half, A_JELLY + (int) (frac(beat) * 8) % 8, hash(id, 144), 0);
			}
			for (int i = 0; i < 9; i++) {
				float w = time * 0.35f + hash(i, 145);
				int id = i + ((int) w) % 512 * 11;
				w = frac(w);
				float a = TAU * hash(id, 146) + 0.2f * sin(time * 3 + i);
				float r = (0.6f + 0.3f * hash(id, 147)) * sz;
				int look = (s.color() == 0 ? M_AIR : M_AIR + 2) + (w > 0.93f ? 1 : 0);
				out.sprite(r * cos(a), 0.15f + 1.8f * w, r * sin(a), (0.025f + 0.02f * hash(id, 148)) * sz, paint(s, 0xFFFFFF, hash(id, 149), 0.3f), 1f, look | FACING);
			}
		}

		private void drawUfo(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 5; i++) {
				float a = i * TAU / 5 + time * 0.3f + 0.12f * sin(time * 0.9f + i * 2);
				float r = 0.8f * sz;
				float x = r * cos(a);
				float z = r * sin(a);
				float y = 1.3f + 0.27f * (i * 2 % 5) * 0.8f + 0.03f * sin(time * 2 + i);
				float half = 0.21f * sz;
				float w = frac(time * 0.22f + i * 0.382f);
				if (w > 0.35f && w < 0.9f) {
					// the beam comes on with a flicker and takes a cow aboard
					float up = (w - 0.42f) / 0.42f;
					float long2 = 0.3f * sz;
					if (w > 0.4f && w < 0.87f || (int) (time * 16) % 2 == 0) {
						show(s, out, x, y - 0.1f * sz - long2, z, long2, A_BEAM + (int) (time * 9) % 4, i / 5f, 0);
					}
					if (up > 0 && up < 1) {
						// a touch nearer to the eye than the beam: further out
						float q = r + 0.03f * sz;
						show(s, out, q * cos(a), y - 0.17f * sz - 0.48f * sz * (1 - up), q * sin(a), 0.1f * sz * Math.min(1f, Math.min(up * 6, (1 - up) * 4)), A_COW, 0.5f,
								0.5f * sin(time * 4 + i));
					}
				}
				show(s, out, x, y, z, half, A_SAUCER + (int) (time * 7 + i) % 6, i / 5f, 0.12f * sin(time * 1.7f + i * 2));
			}
		}

		private void drawGlitch(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 7; i++) {
				float w = time * 0.55f + i * 0.382f;
				int id = i + ((int) w) % 512 * 9;
				w = frac(w);
				if (w > 0.86f) {
					continue;
				}
				// torn while it comes and goes, a twitch in between
				int f = w < 0.05f || w > 0.81f ? 7 : w < 0.1f || w > 0.76f ? 4 : (int) (hash((int) (time * 11) % 4096 + i * 31, 153) * 14);
				f = f == 7 || f == 4 ? f : f > 7 ? f % 2 * 5 : f;
				float a = i * TAU / 7 + 0.7f * hash(id, 154);
				float r = (0.66f + 0.16f * hash(id, 155)) * sz;
				show(s, out, r * cos(a), 0.35f + 1.45f * frac(i * 0.382f + 0.25f * hash(id, 156)), r * sin(a), (0.17f + 0.07f * hash(id, 157)) * sz, A_GLITCH + f, i / 7f, 0);
			}
			// dead pixels
			for (int i = 0; i < 16; i++) {
				int id = i + (int) (time * 5 + i * 0.37f) % 4096 * 19;
				if (hash(id, 158) < 0.6f) {
					float a = TAU * hash(id, 159);
					float r = (0.55f + 0.35f * hash(id, 161)) * sz;
					float half = 0.013f * sz;
					cube(out, r * cos(a), 0.1f + 1.85f * hash(id, 162), r * sin(a), half * (1 + 3 * hash(id, 163)), half, half, -a - TAU / 4, 0, BLOCK,
							i % 3 == 2 ? 0xF4F6FF : paint(s, i % 3 == 0 ? 0x18E8F0 : 0xFF2070, i / 16f, i / 16f), 1f);
				}
			}
		}

		private void drawGhosts(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 6; i++) {
				// each haunts one spot for a while: comes together, floats on, says boo, falls apart
				float w = time * 0.19f + i * 0.382f;
				int id = i + ((int) w) % 512 * 7;
				w = frac(w) * 5.2f;
				if (w > 4.9f) {
					continue;
				}
				boolean boo = w > 3.3f && w < 4.2f;
				int f = w < 0.3f ? 12 - (int) (w * 10) : w > 4.6f ? 10 + Math.min(2, (int) ((w - 4.6f) * 10)) : boo ? 8 + (int) (time * 9) % 2 : (int) (time * 8 + i * 3) % 8;
				float a = i * TAU / 6 + 0.5f * hash(id, 164) + time * 0.28f;
				float r = (0.74f + 0.12f * hash(id, 174)) * sz;
				float y = 0.4f + 1.3f * frac(i * 0.382f + 0.2f * hash(id, 175)) + 0.05f * sin(time * 1.8f + i * 2);
				float jump = boo ? sin(Math.min(1f, (w - 3.3f) * 5) * TAU / 4) * Math.min(1f, (4.2f - w) * 5) : 0;
				show(s, out, r * cos(a), y + 0.05f * jump, r * sin(a), (0.2f + 0.03f * hash(id, 176)) * (1 + 0.3f * jump) * sz, A_GHOST + f, i / 6f,
						0.1f * sin(time * 1.4f + i * 2) + (boo ? 0.06f * sin(time * 40) : 0));
			}
		}

		private void drawArcade(Settings s, Out out) {
			float sz = s.size();
			float r = 0.76f * sz;
			float half = 0.1f * sz;
			// The critters march on in jumps. Two ships opposite each other slide along below them from column to column, shoot
			// each one empty from the bottom up and move on; a column fills up again behind them.
			float beat = time / 1.7f;
			int n = (int) beat;
			float f = beat - n;
			int step = (int) (time * 2.5f);
			for (int i = 0; i < 10; i++) {
				int since = ((n - i) % 5 + 5) % 5;
				float a = i * TAU / 10 + step * 0.08f;
				for (int j = 0; j < 3; j++) {
					float y = 0.74f + 0.42f * j;
					float fired = 0.04f + 0.17f * j;
					float hit = fired + 0.06f + 0.05f * j;
					boolean there = since > 2 || since == 0 && f < hit || since == 2 && f > 0.45f + 0.1f * j && (f > 0.8f || (int) (time * 12) % 2 == 0);
					if (there) {
						show(s, out, r * cos(a), y, r * sin(a), half, A_CRITTER + j * 2 + step % 2, j / 3f, 0);
					} else if (since == 0) {
						float w = (f - hit) / 0.2f;
						if (w < 0.6f) {
							show(s, out, r * cos(a), y, r * sin(a), half * 1.35f, A_CRITTER + 6 + Math.min(2, (int) (w * 5)), 0.5f, 0);
						}
						for (int k = 0; k < 8 && w < 1.6f; k++) {
							// what is left of it, flying off in its own colour
							float to = TAU * k / 8 + hash(n * 3 % 4096 + k, 172);
							float far = (0.05f + 0.17f * hash(n * 3 % 4096 + j * 8 + k, 173)) * w * sz;
							float side = far * cos(to);
							cube(out, r * cos(a) - side * sin(a), y + far * sin(to) - 0.05f * w * w * sz, r * sin(a) + side * cos(a), 0.017f * sz * (1.7f - w), a, 0, BLOCK,
									paint(s, j == 0 ? 0x5CFF6A : j == 1 ? 0xFF4FD0 : 0x3FD8FF, j / 3f, k / 8f), 1f);
						}
					}
					if (since == 0 && f > fired && f < hit) {
						float up = (f - fired) / (hit - fired);
						show(s, out, r * cos(a), 0.42f + (y - 0.48f) * up, r * sin(a), half, A_CRITTER + 9, 0.5f, 0);
					}
				}
			}
			float slide = Math.max(0f, Math.min(1f, (f - 0.64f) / 0.36f));
			float kick = f < 0.55f ? 0.03f * Math.max(0f, 1 - frac((f + 0.13f) / 0.17f) * 3) : 0;
			for (int i = 0; i < 2; i++) {
				float a = (n % 10 + ease(slide) + 5 * i) * TAU / 10 + (time * 2.5f - 0.5f) * 0.08f;
				show(s, out, r * cos(a), 0.3f - kick * sz, r * sin(a), 0.2f * sz, A_SHIP + (int) (time * 14) % 3, i * 0.5f, 0.35f * sin(slide * TAU / 2));
			}
		}

		private void drawTempest(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 5; i++) {
				float a = i * TAU / 5 + time * 0.2f;
				float r = 0.74f * sz;
				float y = 1.72f + 0.1f * (i * 2 % 5 - 2) * 0.6f + 0.02f * sin(time * 1.1f + i * 2);
				float w = time * 0.45f + i * 0.382f;
				int id = i + ((int) w) % 512 * 7;
				w = frac(w) * 2.2f;
				boolean strikes = hash(id, 166) < 0.6f && w < 0.4f;
				boolean lit = strikes && (w < 0.08f || w > 0.14f && w < 0.24f);
				float wide = (0.34f - 0.03f * (i % 3)) * sz;
				float x = r * cos(a);
				float z = r * sin(a);
				show(s, out, x, y, z, wide, lit ? A_CLOUD + 4 : A_CLOUD + (int) (time * 4 + i) % 4, i / 5f, 0);
				if (strikes) {
					show(s, out, x, y - 0.36f * sz, z, 0.27f * sz, A_BOLT + id % 3 * 6 + Math.min(5, (int) (w * 15)), 0f, 0);
				}
				for (int k = 0; k < 9; k++) {
					// rain: a streak of pixels, gone before the ground
					float d = time * 1.5f + hash(i * 9 + k, 167);
					int drop = i * 9 + k + ((int) d) % 512 * 47;
					d = frac(d);
					float b = a + (hash(drop, 168) - 0.5f) * 0.72f;
					float q = r + (hash(drop, 169) - 0.5f) * 0.16f * sz;
					float half = 0.045f * sz * Math.min(1f, Math.min(d, 1 - d) * 7);
					cube(out, q * cos(b), y - 0.14f * sz - half - 1.25f * d, q * sin(b), 0.0105f * sz, half, 0.0105f * sz, -b, 0, BLOCK,
							paint(s, k % 3 == 0 ? 0xA8D8FF : 0x4F9CF0, 0.8f, hash(drop, 171)), 1f);
				}
			}
		}

		/** Fast Client's petals: little 4 x 4 pixel ones tumbling down round you, loose pixels among them. */
		private void drawSakura(Settings s, Out out) {
			float sz = s.size();
			int n = Math.max(10, Math.round(30 * s.density()));
			for (int i = 0; i < n; i++) {
				float w = time / (5f + 2 * hash(i, 117)) + hash(i, 118);
				int id = i + ((int) w) % 512 * 31;
				w = frac(w);
				float a = TAU * hash(id, 119) + 2.6f * w + 0.3f * sin(time * 1.3f + i);
				float r = (0.5f + 0.3f * hash(id, 121) + 0.07f * sin(time * 1.9f + i * 2)) * sz;
				float y = 2.1f - 2.05f * w;
				float grow = Math.min(1f, Math.min(w, 1 - w) * 8);
				float turn = time * (1.6f + hash(i, 122)) + i;
				if (i % 3 == 2) {
					cube(out, r * cos(a), y, r * sin(a), 0.013f * sz * grow, turn, 0.5f, BLOCK, paint(s, i % 2 == 0 ? 0xFFC4DA : 0xFF9CC2, hash(i, 123), hash(i, 124)), 1f);
				} else {
					card(out, r * cos(a), y, r * sin(a), (0.05f + 0.022f * hash(i, 125)) * sz * grow, turn, 0.9f * sin(time * 2.1f + i * 1.3f), shot(s, A_PETAL),
							paint(s, 0xFFFFFF, hash(i, 123), hash(i, 124)), 1f);
				}
			}
		}

		private void drawBees(Settings s, Out out) {
			float sz = s.size();
			float up = ease(still);
			int c = wash(s, 0.65f, 0);
			for (int i = 0; i < 10 && up > 0.02f; i++) {
				float a = i * TAU / 10 + 0.12f * hash(i, 1);
				float r = (0.7f + 0.08f * hash(i, 2)) * sz;
				plant(out, r * cos(a), 0, r * sin(a), (0.13f + 0.02f * hash(i, 3)) * sz * up, a, M_FLOWER + i % 5, c);
			}
			for (int i = 0; i < 5; i++) {
				float[] at = bee(i, time, sz);
				float[] m = model(at[0], at[1], at[2], -at[3] + 0.3f * sin(time * 1.7f + i), 0.3f * at[4], 0.0175f * sz);
				float age = time * 20 + i * 37;
				float sway = cos(age * 0.18f);
				float[] b = bend(frame(m, 1), 0, -sway * 0.9f, 0, 0.1f + sway * TAU * 0.0125f, 0, 0);
				bone(out, b, -3.5f, -4, -5, 3.5f, 3, 5, BEE_BODY, c, true);
				bone(out, b, 0, -1, 5, 0, 0, 7, BEE_STING, c, true);
				float[] h = bend(b, 0, -2, -5, sway * TAU * 0.015f, 0, 0);
				bone(out, h, 1.5f, -2, -3, 1.5f, 0, 0, BEE_FEELER, c, true);
				bone(out, h, -1.5f, -2, -3, -1.5f, 0, 0, BEE_FEELER, c, true);
				float beat = cos(age * 2.1f) * TAU * 0.075f;
				bone(out, bend(b, -1.5f, -4, -3, 0, 0, beat), -9, 0, 0, 0, 0, 6, BEE_WING_R, c, true);
				bone(out, bend(b, 1.5f, -4, -3, 0, 0, -beat), 0, 0, 0, 9, 0, 6, BEE_WING_L, c, true);
				bone(out, bend(b, 1.5f, 3, -2, TAU / 16 - sway * TAU * 0.05f, 0, 0), -5, 0, 0, 2, 2, 0, BEE_LEGS_0, c, true);
				bone(out, bend(b, 1.5f, 3, 0, TAU / 8, 0, 0), -5, 0, 0, 2, 2, 0, BEE_LEGS_1, c, true);
				bone(out, bend(b, 1.5f, 3, 2, TAU / 8 - sway * TAU * 0.025f, 0, 0), -5, 0, 0, 2, 2, 0, BEE_LEGS_2, c, true);
			}
		}

		private void drawCoaster(Settings s, Out out) {
			float sz = s.size();
			float r = 0.72f * sz;
			int c = wash(s, 0.65f, 0);
			// Blocks a fifth of their size: rails one block wide and long, carts to match.
			for (int i = 0; i < 22; i++) {
				float a = i * TAU / 22;
				float b = (i + 1) * TAU / 22;
				band(out, a, b, r - 0.1f * sz, r + 0.1f * sz, railY(a, sz), railY(b, sz), M_RAILS, c, 1f);
			}
			float front = trainAt(time);
			for (int k = 0; k < 3; k++) {
				float a = front - k * 0.42f;
				float slope = (railY(a + 0.05f, sz) - railY(a - 0.05f, sz)) / (0.1f * r);
				float[] b = bend(frame(model(r * cos(a), railY(a, sz), r * sin(a), -a, (float) -Math.atan2(slope, 1), 0.0125f * sz), 2), 0, -6, 0, 0, 0, 0);
				bone(out, bend(b, 0, 4, 0, TAU / 4, 0, 0), -10, -8, -1, 10, 8, 1, CART_FLOOR, c, true);
				bone(out, bend(b, -9, 4, 0, 0, TAU * 0.75f, 0), -8, -9, -1, 8, -1, 1, CART_WALL, c, true);
				bone(out, bend(b, 9, 4, 0, 0, TAU / 4, 0), -8, -9, -1, 8, -1, 1, CART_WALL, c, true);
				bone(out, bend(b, 0, 4, -7, 0, TAU / 2, 0), -8, -9, -1, 8, -1, 1, CART_WALL, c, true);
				bone(out, bend(b, 0, 4, 7, 0, 0, 0), -8, -9, -1, 8, -1, 1, CART_WALL, c, true);
			}
		}

		private void drawLibrary(Settings s, Out out) {
			float sz = s.size();
			int c = wash(s, 0.65f, 0);
			float up = ease(still);
			for (int i = 0; i < 10 && up > 0.02f; i++) {
				float a = i * TAU / 10;
				float r = 0.72f * sz;
				float half = 0.095f * sz * up;
				float yaw = TAU / 4 - a;
				block(out, r * cos(a), half, r * sin(a), half, yaw, M_BOOKS, M_BOOKS + 1, c);
				if (i % 5 < 2) {
					block(out, r * cos(a), half * 3, r * sin(a), half, yaw, M_BOOKS, M_BOOKS + 1, c);
				}
			}
			// The enchanting table's book, open over your head, leafing on every few seconds.
			float tick = time * 20;
			float[] b = bend(frame(model(0, 2.12f + 0.2f * sin(tick * 0.1f) * 0.1f, 0, time * 0.5f, 0, 0.025f * sz), 0), 0, 0, 0, 0, 0, TAU * 80 / 360f);
			float open = sin(tick * 0.02f) * 0.1f + 1.25f;
			float leaf = (float) Math.floor(time / 2.4f) + ease(Math.min(1f, frac(time / 2.4f) * 2));
			float one = Math.max(0f, Math.min(1f, frac(leaf + 0.25f) * 1.6f - 0.3f));
			float two = Math.max(0f, Math.min(1f, frac(leaf + 0.75f) * 1.6f - 0.3f));
			float in = sin(open);
			bone(out, bend(b, 0, 0, -1, 0, TAU / 2 + open, 0), -6, -5, 0, 0, 5, 0, BOOK_LID_L, c, true);
			bone(out, bend(b, 0, 0, 1, 0, -open, 0), 0, -5, 0, 6, 5, 0, BOOK_LID_R, c, true);
			bone(out, bend(b, 0, 0, 0, 0, TAU / 4, 0), -1, -5, 0, 1, 5, 0, BOOK_SEAM, c, true);
			bone(out, bend(b, in, 0, 0, 0, open, 0), 0, -4, -0.99f, 5, 4, 0.01f, BOOK_PAGES_L, c, true);
			bone(out, bend(b, in, 0, 0, 0, -open, 0), 0, -4, -0.01f, 5, 4, 0.99f, BOOK_PAGES_R, c, true);
			bone(out, bend(b, in, 0, 0, 0, open - open * 2 * one, 0), 0, -4, 0, 5, 4, 0, BOOK_FLIP, c, true);
			bone(out, bend(b, in, 0, 0, 0, open - open * 2 * two, 0), 0, -4, 0, 5, 4, 0, BOOK_FLIP, c, true);
		}

		/** Thing {@code i} of {@code n} floating round you at chest height: its angle, x, y and z. */
		private float[] floating(int i, int n, float speed, float sz) {
			float a = time * speed + i * TAU / n;
			return new float[] {a, 0.76f * sz * cos(a), 1.08f + 0.27f * sin(i * 2.4f) + 0.04f * sin(time * 1.6f + i * 1.9f), 0.76f * sz * sin(a)};
		}

		/** The wearer's own health bar; flashing only when they're hurt (ten ticks on and off, three at a time, like the HUD's). */
		private void drawHearts(Settings s, Out out) {
			float sz = s.size();
			int since = (int) ((clock - hitAt) * 20);
			boolean flash = since < 20 && (20 - since) / 3 % 2 == 1;
			for (int i = 0; i < 10; i++) {
				float a = TAU / 4 - i * TAU / 10 + time * 0.35f;
				int left = health - i * 2;
				int before = healthBefore - i * 2;
				int state = left >= 2 ? 0 : left == 1 ? 1 : 2;
				if (flash) {
					// a white rim, and what the hit took lit up behind what is left
					state = left >= 2 ? 3 : left == 1 ? (before >= 2 ? 8 : 4) : before >= 2 ? 6 : before == 1 ? 7 : 5;
				}
				// the last two hearts tremble, a pixel up or down each tick
				float shake = health <= 4 ? (hash((int) (clock * 20) % 512, 70 + i) < 0.5f ? 0f : 1f) / 9f : 0f;
				float half = 0.085f * sz;
				show(s, out, 0.68f * sz * cos(a), 1.12f + 0.03f * sin(time * 1.6f) + shake * half * 2, 0.68f * sz * sin(a), half, A_HEART + state, i / 9f, 0);
			}
		}

		/** Not particles: those would stay behind as soon as you walk. Under water they gather into the breath bar and pop one by one. */
		private void drawBubbles(Settings s, Out out) {
			float sz = s.size();
			int look = s.color() == 0 ? M_AIR : M_AIR + 2;
			float loose = 1f - ease(dive);
			int n = Math.max(6, Math.round(16 * s.density()));
			for (int i = 0; i < n && loose > 0.02f; i++) {
				float w = time / (2f + 0.9f * hash(i, 61)) + hash(i, 62);
				int id = i + ((int) w) % 512 * 7;
				w = frac(w);
				float a = (i + 0.7f * hash(id, 63)) * TAU / n + 0.25f * sin(time * 1.4f + i);
				float r = (0.55f + 0.22f * hash(id, 64) + 0.12f * w + 0.03f * sin(time * 2.3f + i * 1.7f)) * sz;
				float y = 0.1f + 0.5f * hash(id, 65) + 1.35f * w;
				float size = (0.045f + 0.06f * hash(id, 66)) * sz * Math.min(1f, 0.3f + w * 6) * loose;
				// whole until just before its end, then the frame the breath bar shows when one bursts
				out.sprite(r * cos(a), y, r * sin(a), size, paint(s, 0xFFFFFF, hash(i, 67), hash(i, 68)), 1f, (look + (w > 0.93f ? 1 : 0)) | FACING);
			}
			// the HUD's own sums: whole bubbles, and the one that is bursting right now
			int whole = (int) Math.ceil((air * 300 - 2) * 10 / 300);
			int shown = (int) Math.ceil(air * 10);
			for (int i = 0; i < shown && loose < 0.98f; i++) {
				float a = TAU / 4 - i * TAU / 10 + time * 0.35f;
				out.sprite(0.68f * sz * cos(a), 1.12f + 0.03f * sin(time * 1.6f + i), 0.68f * sz * sin(a), 0.085f * sz * (1f - loose), paint(s, 0xFFFFFF, i / 9f, i / 10f), 1f,
						(look + (i < whole ? 0 : 1)) | FACING);
			}
		}

		private void drawReef(Settings s, Out out) {
			float sz = s.size();
			float up = ease(still);
			int c = wash(s, 0.65f, 0);
			for (int i = 0; i < 9 && up > 0.02f; i++) {
				float a = i * TAU / 9 + 0.15f * hash(i, 21);
				float r = (0.68f + 0.1f * hash(i, 22)) * sz;
				float x = r * cos(a);
				float z = r * sin(a);
				if (i % 3 == 0) {
					for (int k = 0; k < 3; k++) {
						plant(out, x, 0.2f * k * sz * up, z, 0.1f * sz * up, a, k < 2 ? M_KELP : M_KELP + 1, c);
					}
				} else {
					plant(out, x, 0, z, (0.12f + 0.02f * hash(i, 23)) * sz * up, a + 0.4f, M_CORAL + (i - i / 3) % 5, c);
				}
			}
			for (int i = 0; i < 9; i++) {
				// two shoals and a loner, going round both ways
				float dir = i < 4 ? 1 : -1;
				float row = i < 4 ? i : i - 4;
				float a = dir * (time * (i == 8 ? 1.3f : 0.8f) - row * 0.33f) + (i < 4 ? 0 : 2f);
				float r = (0.62f + 0.07f * (i % 3)) * sz;
				float y = (i < 4 ? 0.95f : i == 8 ? 0.65f : 1.45f) + 0.09f * ((i * 2) % 3) + 0.08f * sin(time * 1.2f + i * 0.8f);
				float swim = sin(0.6f * (time * 20 + i * 9));
				float[] m = model(r * cos(a), y, r * sin(a), (dir > 0 ? -a : TAU / 2 - a) + 0.075f * swim, 0, (i == 8 ? 0.028f : 0.022f) * sz);
				boolean clown = i < 4 || i == 8;
				float[] b = frame(m, 1);
				bone(out, b, -1, -1.5f, -3, 1, 1.5f, 3, clown ? FISH_BODY_0 : FISH_BODY_1, c, true);
				bone(out, bend(b, 0, 0, 3, 0, -0.45f * swim, 0), 0, -1.5f, 0, 0, 1.5f, 6, clown ? FISH_TAIL_0 : FISH_TAIL_1, c, true);
				bone(out, bend(b, -1, 0.5f, 0, 0, TAU / 8, 0), -2, -1, 0, 0, 1, 0, clown ? FISH_FIN_R_0 : FISH_FIN_R_1, c, true);
				bone(out, bend(b, 1, 0.5f, 0, 0, -TAU / 8, 0), 0, -1, 0, 2, 1, 0, clown ? FISH_FIN_L_0 : FISH_FIN_L_1, c, true);
				bone(out, bend(b, 0, -1.5f, -3, 0, 0, 0), 0, -3, 0, 0, 0, 6, clown ? FISH_FIN_T_0 : FISH_FIN_T_1, c, true);
			}
		}

		private void drawBlazes(Settings s, Out out) {
			float sz = s.size();
			int c = wash(s, 0.65f, 0);
			for (int i = 0; i < 3; i++) {
				float[] f = floating(i, 3, 0.4f, sz);
				float[] b = frame(model(f[1], f[2] + 0.12f * sz, f[3], TAU / 4 - f[0] + 0.35f * sin(time * 0.9f + i * 2.3f), 0, 0.0205f * sz), 1);
				bone(out, b, -4, -4, -4, 4, 4, 4, BLAZE_HEAD, c, true);
				// its rods, three rings of four
				float age = time * 20 + i * 50;
				for (int k = 0; k < 12; k++) {
					int ring = k / 4;
					float a = k % 4 * TAU / 4 + (ring == 0 ? -age * TAU * 0.05f : ring == 1 ? TAU / 8 + age * TAU * 0.015f : 0.47123894f - age * TAU * 0.025f);
					float r = ring == 0 ? 9 : ring == 1 ? 7 : 5;
					float y = ring == 0 ? -2 + cos((k * 2 + age) * 0.25f) : ring == 1 ? 2 + cos((k * 2 + age) * 0.25f) : 11 + cos((k * 1.5f + age) * 0.5f);
					bone(out, bend(b, cos(a) * r, y, sin(a) * r, 0, 0, 0), 0, 0, 0, 2, 8, 2, BLAZE_ROD, c, true);
				}
			}
		}

		private void drawSnowflakes(Settings s, Out out) {
			float sz = s.size();
			int ice = paint(s, 0xBFE6FF, 0.6f, 0f);
			int white = mix(ice, 0xFFFFFF, 0.7f);
			for (int i = 0; i < 5; i++) {
				float[] f = floating(i, 5, 0.35f, sz);
				float[] m = model(f[1], f[2], f[3], TAU / 4 - f[0] + 0.8f * sin(time * 0.8f + i * 2), 0, (i % 2 == 0 ? 0.021f : 0.016f) * sz);
				part(out, m, 0, 0, 0, 6.5f, 0.5f, 0.5f, BLOCK, white);
				part(out, m, 0, 0, 0, 0.5f, 6.5f, 0.5f, BLOCK, white);
				part(out, m, 0, 0, 0, 1.5f, 1.5f, 0.7f, BLOCK, ice);
				for (int k = -1; k <= 1; k += 2) {
					part(out, m, k * 4f, 0, 0, 0.5f, 1.5f, 0.6f, BLOCK, ice);
					part(out, m, 0, k * 4f, 0, 1.5f, 0.5f, 0.6f, BLOCK, ice);
					for (int j = -1; j <= 1; j += 2) {
						part(out, m, k * 2.5f, j * 2.5f, 0, 0.5f, 0.5f, 0.5f, BLOCK, white);
						part(out, m, k * 3.5f, j * 3.5f, 0, 0.5f, 0.5f, 0.5f, BLOCK, white);
					}
				}
			}
		}

		private static final int[] GEM_COLORS = {0x4FE3DC, 0x2FD45F, 0xB46BF5};

		private void drawGems(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 6; i++) {
				float[] f = floating(i, 6, 0.4f, sz);
				item(out, frame(model(f[1], f[2], f[3], time * 1.1f + i, 0, 0.0185f * sz), 0), i % 3, s.color() == 0 ? 0xFFFFFF : wash(s, 0.5f + 0.15f * (i % 3), i / 6f));
			}
		}

		private void drawWyrm(Settings s, Out out) {
			float sz = s.size();
			float head = time * 1.5f;
			int dark = paint(s, 0x3B2A5C, 1f, 0.1f);
			int hide = s.color() == 0 ? 0x5A3F8C : mix(dark, 0xFFFFFF, 0.15f);
			int glow = paint(s, 0xE86BFF, 0f, 0.4f);
			for (int k = 13; k >= 0; k--) {
				float a = head - 0.05f - k * 0.18f;
				float r = (0.64f + 0.02f * sin(k * 0.9f - time * 4)) * sz;
				float slope = (wyrmY(a + 0.05f) - wyrmY(a - 0.05f)) / (0.1f * r);
				float[] m = model(r * cos(a), wyrmY(a), r * sin(a), -a, (float) -Math.atan2(slope, 1), 0.0195f * sz);
				if (k == 0) {
					float[] h = model(m[0], m[1], m[2], m[3], m[4], 0.027f * sz);
					part(out, h, 0, 0.4f, -0.1f, 3.2f, 2.7f, 2.9f, M_SCALES, dark);
					mask(out, h, 0, 0.4f, 0, 3.3f, 2.8f, 3f, WYRM_SKULL, hide, glow);
					part(out, h, 0, -0.1f, 5.4f, 2.3f, 1.3f, 2.5f, BLOCK, dark);
					mask(out, h, 0, -0.1f, 5.5f, 2.4f, 1.4f, 2.6f, WYRM_SNOUT, hide, glow);
					float open = frac(time / 5f) < 0.24f ? 0.6f : 0.16f + 0.08f * sin(time * 3);
					float[] j = at(h, 0, -1.7f, 2.4f);
					float[] jaw = model(j[0], j[1], j[2], h[3], h[4] + open, h[5]);
					part(out, jaw, 0, -0.7f, 2.5f, 2f, 0.6f, 2.4f, BLOCK, dark);
					mask(out, jaw, 0, -0.6f, 2.6f, 2.1f, 0.7f, 2.5f, WYRM_JAW, hide, glow);
					for (int w = -1; w <= 1; w += 2) {
						part(out, h, w * 1.4f, 1.5f, 7.1f, 0.7f, 0.5f, 0.8f, BLOCK, hide);
						mask(out, h, w * 2.6f, 2f, 2.5f, 1.2f, 1.1f, 1.2f, w > 0 ? WYRM_EYE : WYRM_EYE_L, hide, glow);
						part(out, h, w * 2.7f, 3.4f, 2.1f, 1.3f, 0.4f, 1.9f, BLOCK, dark);
						part(out, h, w * 1.9f, -1.9f, 7.1f, 0.35f, 0.8f, 0.4f, BLOCK, 0xF2ECFA);
						// horns sweeping back in three steps, spikes on the cheeks
						part(out, h, w * 2f, 3.9f, -1.6f, 0.8f, 0.8f, 1.7f, BLOCK, 0xCFC6DD);
						part(out, h, w * 2.3f, 4.7f, -4.2f, 0.6f, 0.6f, 1.6f, BLOCK, 0xCFC6DD);
						part(out, h, w * 2.4f, 5.8f, -6f, 0.4f, 0.8f, 0.6f, BLOCK, 0xF2ECFA);
						part(out, h, w * 3.8f, 0.2f, -2.4f, 0.5f, 0.5f, 1.5f, BLOCK, 0xCFC6DD);
						part(out, h, w * 3.6f, -1.3f, -2.2f, 0.4f, 0.4f, 1.2f, BLOCK, 0xCFC6DD);
					}
					continue;
				}
				float big = k == 1 ? 1.7f : k < 6 ? 2.7f - 0.1f * (k - 2) : Math.max(0.7f, 2.4f - 0.23f * (k - 5));
				part(out, m, 0, 0, 0, big, big, 2.75f, M_SCALES, k % 2 == 0 ? hide : mix(hide, dark, 0.45f));
				part(out, m, 0, big + 0.7f, 0, 0.45f, 0.8f, 1f, BLOCK, glow);
				if (k == 3) {
					float beat = 0.35f + 0.6f * sin(time * 6.5f);
					for (int w = -1; w <= 1; w += 2) {
						// the arm of the wing, then the skin hanging behind it
						wing(out, m, 2f, 1.6f, 0f, w, beat, 13f, 13f, M_BATWING, hide, 1f);
					}
				} else if (k == 13) {
					part(out, m, 0, 0, -3.6f, 1.9f, 0.4f, 1.6f, BLOCK, glow);
				} else if (k == 2 || k == 6) {
					for (int w = -1; w <= 1; w += 2) {
						limb(out, m, w * 2.4f, -1.4f, 0, 0.7f, 1.7f, 0.7f, 0.6f + 0.25f * sin(time * 5 + k), M_SCALES, dark);
					}
				}
			}
		}

		private void drawArmory(Settings s, Out out) {
			float sz = s.size();
			// Every seven seconds all six level out into a star and whirl round once.
			float v = frac(time / 7f) * 7f;
			float star = v < 5f ? 0f : v < 5.4f ? ease((v - 5f) / 0.4f) : v < 6.6f ? 1f : 1f - ease((v - 6.6f) / 0.4f);
			float whirl = v < 5.2f ? 0f : ease(Math.min(1f, (v - 5.2f) / 1.5f)) * TAU;
			for (int i = 0; i < 6; i++) {
				float a = time * 0.55f + i * TAU / 6 + whirl;
				float r = (0.64f + 0.08f * star) * sz;
				// otherwise one after another flips over
				float turn = frac(time / 7f * 1.4f - i / 7f) * 5f;
				float flip = star > 0 || turn >= 1f || v > 4.6f ? 0f : ease(turn) * TAU;
				float y = 1.1f + (1 - star) * 0.06f * sin(time * 2 + i * TAU / 3) + (flip > 0 ? 0.16f * hop(turn) : 0f);
				float[] m = model(r * cos(a), y, r * sin(a), TAU / 4 - a, -star * TAU / 4 - flip, 0.0245f * sz);
				// an iron sword, its picture turned so the blade hangs down
				item(out, bend(frame(m, 0), 0, -3, 0, 0, 0, -TAU * 0.375f), 6, wash(s, i / 5f, i / 6f));
			}
		}

		private void drawMonarchs(Settings s, Out out) {
			float sz = s.size();
			for (int i = 0; i < 11; i++) {
				float dir = i % 2 == 0 ? 1 : -1;
				float a = dir * time * (0.55f + 0.2f * hash(i, 41)) + i * TAU / 11 + 0.3f * sin(time * 1.3f + i * 2);
				float r = (0.6f + 0.1f * sin(time * 0.9f + i * 1.9f)) * sz;
				float y = 0.35f + 0.145f * i + 0.12f * sin(time * 1.6f + i * 2.7f) + 0.025f * sin(time * 11 + i);
				float yaw = (dir > 0 ? -a : TAU / 2 - a) + 0.5f * sin(time * 1.9f + i);
				float[] m = model(r * cos(a), y, r * sin(a), yaw, -0.85f, (0.0185f + 0.006f * hash(i, 42)) * sz);
				part(out, m, 0, 0, 0, 0.5f, 0.55f, 3f, BLOCK, 0x2A1C18);
				// a few beats, then a glide
				float beat = sin(time * 1.1f + i * 1.7f) > 0.55f ? 0.35f + 0.1f * sin(time * 5) : 0.45f + 0.8f * sin(time * 15 + i * 2);
				int c = paint(s, i % 4 == 3 ? 0x4DA8FF : i % 4 == 1 ? 0xFFC23A : 0xFF7A1C, i / 10f, i / 11f);
				for (int w = -1; w <= 1; w += 2) {
					part(out, m, w * 0.6f, 0.8f, 3.6f, 0.2f, 0.2f, 1f, BLOCK, 0x2A1C18);
					wing(out, m, 0.3f, 0.4f, 0, w, beat, 7f, 8.4f, M_WING, c, 1f);
				}
			}
		}

		/** The Chinese dragon {@code k} body pieces behind its head: {angle, radius, height}. */
		private static float[] coil(float k, float at, float sz) {
			float a = at * 0.95f - k * 0.2f;
			return new float[] {a, (0.67f + 0.035f * sin(k * 0.62f - at * 3.2f)) * sz, 1.5f - k * 0.041f + 0.085f * sin(k * 0.48f - at * 2.6f)};
		}

		/** A model standing on the dragon's path, looking along it. */
		private static float[] onCoil(float k, float at, float sz, float unit) {
			float[] c = coil(k, at, sz);
			float[] n = coil(k - 0.5f, at, sz);
			float[] l = coil(k + 0.5f, at, sz);
			float dx = n[1] * cos(n[0]) - l[1] * cos(l[0]);
			float dy = n[2] - l[2];
			float dz = n[1] * sin(n[0]) - l[1] * sin(l[0]);
			return model(c[1] * cos(c[0]), c[2], c[1] * sin(c[0]), (float) Math.atan2(dx, dz), (float) -Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)), unit);
		}

		private void drawImperial(Settings s, Out out) {
			float sz = s.size();
			int red = paint(s, 0xD8302A, 0.9f, 0.1f);
			int gold = s.color() == 0 ? 0xFFC83A : mix(paint(s, 0, 0f, 0.5f), 0xFFFFFF, 0.35f);
			int dark = mix(0x000000, red, 0.72f);
			int ivory = 0xFFF3D6;
			for (int k = 27; k >= 1; k--) {
				float[] m = onCoil(k, time, sz, 0.0185f * sz);
				float big = k < 3 ? 2.3f : k < 17 ? 2.8f : 2.8f - 0.2f * (k - 16);
				part(out, m, 0, 0.35f, 0, big, big * 0.85f, 3.9f, M_SCALES, k % 2 == 0 ? red : mix(dark, red, 0.55f));
				part(out, m, 0, -big * 0.85f, 0, big * 0.72f, big * 0.32f, 3.7f, BLOCK, k % 2 == 0 ? gold : mix(0x000000, gold, 0.84f));
				part(out, m, 0, big + 1f, -0.4f, 0.5f, 1.1f, 1.7f, BLOCK, gold);
				if (k == 6 || k == 16) {
					for (int w = -1; w <= 1; w += 2) {
						float swing = 0.75f + 0.35f * sin(time * 2.6f + k + w);
						limb(out, m, w * 3f, -0.6f, 0, 0.9f, 2.1f, 0.9f, swing, M_SCALES, red);
						float[] foot = at(m, w * 3f, -0.6f - 4.4f * cos(swing), -4.4f * sin(swing));
						part(out, model(foot[0], foot[1], foot[2], m[3], m[4], m[5]), 0, 0, 0.6f, 1.4f, 0.6f, 1.5f, BLOCK, gold);
					}
				}
				if (k == 27) {
					// the tail's tuft of flames
					float wag = 0.3f * sin(time * 3.4f);
					part(out, m, wag, 0.4f, -5.2f, 0.7f, 1.9f, 2f, BLOCK, gold);
					part(out, m, wag * 3, 1.3f, -8f, 0.5f, 1.3f, 1.6f, BLOCK, mix(gold, 0xFFFFFF, 0.35f));
					part(out, m, wag * 3, -0.9f, -7.4f, 0.5f, 0.9f, 1.4f, BLOCK, mix(red, gold, 0.6f));
				}
			}
			float[] h = onCoil(-0.5f, time, sz, 0.03f * sz);
			h[4] += 0.12f * sin(time * 1.7f);
			int flame = mix(red, gold, 0.6f);
			part(out, h, 0, 0.6f, -0.1f, 3.3f, 2.9f, 2.9f, M_SCALES, dark);
			mask(out, h, 0, 0.6f, 0, 3.4f, 3f, 3f, IMPERIAL_SKULL, red, gold);
			part(out, h, 0, 0.1f, 5.6f, 2.4f, 1.4f, 2.7f, BLOCK, dark);
			mask(out, h, 0, 0.1f, 5.7f, 2.5f, 1.5f, 2.8f, IMPERIAL_SNOUT, red, gold);
			float[] j = at(h, 0, -1.7f, 2.4f);
			float[] jaw = model(j[0], j[1], j[2], h[3], h[4] + 0.34f + 0.14f * sin(time * 2.1f), h[5]);
			part(out, jaw, 0, -0.7f, 2.7f, 2.1f, 0.6f, 2.6f, BLOCK, dark);
			mask(out, jaw, 0, -0.6f, 2.8f, 2.2f, 0.7f, 2.7f, IMPERIAL_JAW, red, gold);
			// the beard: three locks, the middle one longest
			part(out, jaw, 0, -2.4f, 4.2f, 0.6f, 1.4f, 0.6f, BLOCK, gold);
			for (int w = -1; w <= 1; w += 2) {
				part(out, jaw, w * 1.4f, -1.9f, 3.4f, 0.5f, 0.9f, 0.6f, BLOCK, flame);
				// nostrils flaring, eyes bulging under heavy brows, fangs
				part(out, h, w * 1.5f, 1.8f, 7.4f, 0.8f, 0.6f, 0.9f, BLOCK, gold);
				mask(out, h, w * 2.7f, 2.3f, 2.5f, 1.2f, 1.2f, 1.2f, w > 0 ? IMPERIAL_EYE : IMPERIAL_EYE_L, red, gold);
				part(out, h, w * 2.8f, 3.8f, 2.4f, 1.4f, 0.4f, 1.7f, BLOCK, gold);
				part(out, h, w * 3.4f, 4.5f, 0.9f, 0.7f, 0.5f, 1.1f, BLOCK, flame);
				part(out, h, w * 2f, -1.9f, 7.5f, 0.35f, 0.9f, 0.4f, BLOCK, ivory);
				// antlers sweeping back, each with two branches
				part(out, h, w * 1.6f, 4.9f, -0.8f, 0.5f, 1.5f, 0.5f, BLOCK, ivory);
				part(out, h, w * 2f, 6.4f, -2.2f, 0.5f, 0.5f, 1.9f, BLOCK, ivory);
				part(out, h, w * 2.4f, 7.5f, -4f, 0.45f, 1.3f, 0.5f, BLOCK, ivory);
				part(out, h, w * 2f, 7.5f, -1.2f, 0.4f, 0.9f, 0.4f, BLOCK, ivory);
				// ears and the mane, in locks behind the cheeks
				part(out, h, w * 4.4f, 2.4f, -0.9f, 1.2f, 0.6f, 0.5f, BLOCK, red);
				part(out, h, w * 3.3f, 2.4f, -3.4f, 0.8f, 1.2f, 1.9f, BLOCK, gold);
				part(out, h, w * 3.8f, 0.4f, -3.2f, 0.7f, 0.8f, 2.4f, BLOCK, flame);
				part(out, h, w * 3.4f, -1.5f, -2.8f, 0.7f, 0.9f, 1.9f, BLOCK, gold);
				// long whiskers, waving
				for (int q = 0; q < 5; q++) {
					float wave = sin(time * 3 - q * 0.8f + w);
					part(out, h, w * (2.8f + q * 0.8f), 0.5f + 0.35f * q * wave, 7.4f - q * 1.6f, 0.28f, 0.28f, 1f, BLOCK, gold);
				}
			}
			part(out, h, 0, 4.1f, -2.4f, 1.2f, 0.9f, 1.9f, BLOCK, gold);
			// The pearl it is after, just out of reach.
			float[] p = coil(-3f - 0.3f * sin(time * 1.4f), time, sz);
			float[] m = model(p[1] * cos(p[0]), p[2] + 0.05f * sz, p[1] * sin(p[0]), time * 1.6f, 0, 0.018f * sz);
			int pearl = s.color() == 0 ? 0xBFF4FF : mix(gold, 0xFFFFFF, 0.6f);
			part(out, m, 0, 0, 0, 2.6f, 1.7f, 1.7f, BLOCK, pearl);
			part(out, m, 0, 0, 0, 1.7f, 2.6f, 1.7f, BLOCK, mix(pearl, 0xFFFFFF, 0.5f));
			part(out, m, 0, 0, 0, 1.7f, 1.7f, 2.6f, BLOCK, pearl);
		}

		/** Height of the jukebox (0) and the records behind it, each jumping in the moment its note comes out. */
		private float recordY(int i) {
			float v = frac(time / 1.92f + i / 4f) * 1.92f;
			return 1.12f + 0.16f * sin(i * TAU / 4 + 0.6f) + 0.04f * sin(time * 1.5f + i * 1.9f) + (v < 0.3f ? 0.07f * hop(v / 0.3f) : 0f);
		}

		private void drawJukebox(Settings s, Out out) {
			float sz = s.size();
			float r = 0.78f * sz;
			for (int i = 0; i < 4; i++) {
				float a = time * 0.45f + i * TAU / 4;
				float y = recordY(i);
				if (i == 0) {
					float h = 0.125f * sz;
					box(out, r * cos(a), y, r * sin(a), h, h, h, TAU / 4 - a, 0, M_JUKE, M_JUKE, M_JUKE, M_JUKE, M_JUKE + 1, s.color() == 0 ? 0xFFFFFF : wash(s, 0.3f, 0), 1f);
					continue;
				}
				// a record standing upright, turning like a dropped item
				item(out, frame(model(r * cos(a), y, r * sin(a), TAU / 4 - a + 0.7f * sin(time * 1.1f + i * 2f), 0, 0.02f * sz), 0), 2 + i, wash(s, i / 3f, i / 3f));
			}
		}

		private void drawLevelUp(Settings s, Out out) {
			float sz = s.size();
			// Orbs stream into you; every six seconds they add up and rings of them shoot up round you.
			float v = frac(time / 6f) * 6f;
			if (v > 4.8f) {
				float u = (v - 4.8f) / 1.2f;
				for (int ring = 0; ring < 3; ring++) {
					float w = u * 1.35f - ring * 0.16f;
					if (w <= 0 || w >= 1) {
						continue;
					}
					for (int i = 0; i < 14; i++) {
						float a = i * TAU / 14 + ring * 0.22f + w * 1.4f;
						float r = (0.6f + 0.1f * hop(w)) * sz;
out.sprite(r * cos(a), 0.4f + 1.6f * ease(w), r * sin(a), 0.045f * sz * Math.min(1f, (1 - w) * 3), orbColor(s, i / 14f), 1f, (M_ORB + ring) | FACING);
					}
				}
			}
			// Loose orbs winding up round you.
			for (int i = 0; i < 9; i++) {
				float a = time * 0.9f + i * 2.4f;
				float y = 0.35f + 1.35f * frac(time * 0.11f + i / 9f);
				float r = (0.6f + 0.05f * sin(time * 2 + i)) * sz;
				out.sprite(r * cos(a), y, r * sin(a), (0.05f + 0.02f * hash(i, 51)) * sz, orbColor(s, i / 9f), 1f, (M_ORB + i % 3) | FACING);
			}
		}
	}
}

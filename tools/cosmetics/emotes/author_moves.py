#!/usr/bin/env python3
"""Velo's hand-keyed emotes with elbows and knees - see move_kit.py for the channels and how keys are played.

Every emote is a function of the music's beat (seconds; one-shots ignore it) returning a move_kit.Move; MOVES maps the
emote id to it and emote_specs.py names them with move("<id>"). Check them with move_preview.py.

What keeps them alive: a wind-up before every big move, hits that arrive fast and settle (the springs), the hips shifting
over planted feet, the head a little late, and never two keys that only differ in one limb.
"""
import math

import numpy as np

from move_kit import DEFAULTS, SIZES, Move

PI = math.pi
PLANT = dict(rfik=1.0, lfik=1.0)   # feet stay where they stand while the hips move


def K(t, _ease="smooth", **channels):
    channels["_ease"] = _ease
    return (t, channels)


def back(t, keys, keep=("rfik", "lfik"), ease="smooth"):
    """A key that brings everything the emote touched home again."""
    pose = {"_ease": ease}
    for _, key in keys:
        for name in key:
            if not name.startswith("_") and name not in keep:
                pose[name] = list(DEFAULTS.get(name, [0.0] * SIZES[name])) if SIZES[name] > 1 else 0.0
    return (t, pose)


def wave(t, period, phase=0.0):
    return math.sin(2 * PI * (t / period + phase))


def window(t, a, b, fade=0.2):
    """1 between a and b, easing in and out over `fade` seconds."""
    def s(x):
        x = min(1.0, max(0.0, x))
        return x * x * (3 - 2 * x)
    return s((t - a) / fade) * (1 - s((t - (b - fade)) / fade))


def breathing(amount=1.0, period=3.4):
    def layer(t, p):
        b = wave(t, period)
        p["chest"][0] += 0.014 * amount * b
        p["head"][0] -= 0.012 * amount * wave(t, period, 0.12)
        p["rarm"][2] += 0.012 * amount * b
        p["larm"][2] -= 0.012 * amount * b
    return layer


# ---------------------------------------------------------------- gestures (one-shots)

def applause(beat=None):
    """Clapping the way people do: elbows bent in front of the chest, small quick claps in the middle, the shoulders and
    head going along - every fourth one a little bigger."""
    period = 0.3
    claps = 8
    length = period * claps

    def layer(t, p):
        k = int(t / period) % claps
        c = (t / period) % 1.0
        big = 1.25 if k % 4 == 3 else 1.0                          # how far the hands open before this clap's successor
        open_ = (0.5 - 0.5 * math.cos(2 * PI * (c ** 0.8))) * big    # 0 as the palms meet, quick to close
        jolt = math.exp(-c * 10)                                   # the little shock of each clap
        slow = wave(t, length)
        y = 7.0 + 0.25 * open_ - 0.35 * jolt
        z = -5.6 + 0.3 * open_
        gap = 1.0 + 1.7 * open_
        p["rhand"][:] = [-gap, y - 0.3, z]                          # the right hand a touch higher: it does the clapping
        p["lhand"][:] = [gap, y + 0.2, z + 0.2]
        p["rhik"][0] = p["lhik"][0] = 1.0
        p["rarm"][:] = [-0.3, 0.0, 0.55]                            # where the elbows point: down and out
        p["larm"][:] = [-0.3, 0.0, -0.55]
        p["relbow"][0] = p["lelbow"][0] = 1.4
        p["chest"][:] = [0.03 + 0.02 * jolt, 0.03 * slow, 0.0]
        p["move"][:] = [0.3, 0.2 + 0.22 * jolt, 0.0]                # relaxed: a little weight on one leg
        p["pelvis"][:] = [0.0, 0.0, 0.03]
        p["head"][:] = [0.03 + 0.07 * jolt, 0.06 * slow, 0.03 * wave(t, length, 0.2)]
        p["rfik"][0] = p["lfik"][0] = 1.0
    return Move([K(0.0, **PLANT)], length, loop=True, layers=[layer])


def point_laugh(beat=None):
    """Spot them, point - and fold up laughing, one hand on the belly, the pointing arm bobbing along."""
    belly = [1.2, 9.0, -3.6]
    keys = [
        K(0.0, **PLANT, lhand=belly, lhik=0.0),
        # the double take: lean back, head up
        K(0.28, chest=[-0.12, 0.1, 0.0], head=[-0.16, 0.0, 0.05], move=[0.0, 0.0, 0.6], rarm=[0.25, 0.0, 0.2], relbow=0.5,
          larm=[0.1, 0.0, -0.12]),
        # the point, thrown out from the shoulder
        K(0.5, "out", chest=[0.1, -0.22, 0.0], pelvis=[0.0, -0.06, 0.0], head=[-0.05, 0.2, 0.0], move=[0.0, 0.5, -0.9],
          rarm=[-1.5, 0.12, 0.0], relbow=0.05, larm=[0.15, 0.0, -0.2], lelbow=0.3),
        K(0.95, chest=[0.08, -0.22, 0.0], head=[-0.22, 0.2, 0.06], rarm=[-1.52, 0.12, 0.0], relbow=0.05, move=[0.0, 0.5, -0.9]),
        # folding up: hand to the belly, the head goes down, the knees give
        K(1.5, chest=[0.52, -0.1, 0.05], pelvis=[0.1, 0.0, 0.0], head=[0.28, 0.1, 0.0], move=[0.0, 2.6, 0.4],
          rarm=[-1.15, 0.2, 0.0], relbow=0.3, larm=[-0.5, 0.0, -0.3], lelbow=1.6, ltwist=1.0, lhik=1.0),
        # up for air, head thrown back
        K(2.15, chest=[-0.1, -0.12, -0.04], pelvis=[0.0, 0.0, 0.0], head=[-0.42, 0.12, 0.05], move=[0.0, 0.4, 0.3],
          rarm=[-1.45, 0.1, 0.0], relbow=0.1, larm=[-0.5, 0.0, -0.3], lelbow=1.6, ltwist=1.0, lhik=1.0),
        # and down again
        K(2.75, chest=[0.46, -0.05, -0.04], pelvis=[0.08, 0.0, 0.0], head=[0.3, 0.0, 0.0], move=[0.0, 2.3, 0.4],
          rarm=[-0.9, 0.15, 0.1], relbow=0.5, larm=[-0.5, 0.0, -0.3], lelbow=1.6, ltwist=1.0, lhik=1.0),
        K(3.2, chest=[0.3, 0.0, 0.0], head=[0.15, 0.0, 0.0], move=[0.0, 1.5, 0.2], lhik=1.0),
    ]
    keys.append(back(3.75, keys))

    def laugh(t, p):
        w = window(t, 1.05, 3.4, 0.3)
        s = wave(t, 0.17)
        p["chest"][0] += 0.045 * s * w
        p["move"][1] += 0.4 * abs(s) * w
        p["head"][0] += 0.05 * wave(t, 0.17, 0.3) * w
        p["rarm"][0] += 0.07 * wave(t, 0.17, 0.5) * w
        p["larm"][2] += 0.03 * s * w
    return Move(keys, 4.0, layers=[laugh], springs={"lhand": None})


def defeat(beat=None):
    """Why?! - down on the knees, slumped, one fist into the floor, then heavily back up."""
    kneel = dict(rleg=[0.0, 0.0, 0.05], lleg=[0.0, 0.0, -0.05], rknee=1.57, lknee=1.57)
    heels = dict(rleg=[-0.8, 0.0, 0.12], lleg=[-0.8, 0.0, -0.12], rknee=2.45, lknee=2.45)
    keys = [
        K(0.0),
        # looking up, arms coming open
        K(0.32, chest=[-0.14, 0.0, 0.0], head=[-0.4, 0.0, 0.0], rarm=[-0.5, 0.0, 0.6], larm=[-0.5, 0.0, -0.6], relbow=0.7, lelbow=0.7,
          rtwist=0.6, ltwist=-0.6),
        K(0.5, chest=[-0.12, 0.0, 0.0], head=[-0.42, 0.0, 0.0], rleg=[-0.2, 0.0, 0.03], lleg=[-0.2, 0.0, -0.03], rknee=0.5, lknee=0.5),
        # the knees hit the floor
        K(0.82, "in", move=[0.0, 0.0, -5.0], chest=[0.1, 0.0, 0.0], head=[-0.2, 0.0, 0.0], rarm=[-0.3, 0.0, 0.45], larm=[-0.3, 0.0, -0.45],
          relbow=0.5, lelbow=0.5, **kneel),
        # everything sinks: back on the heels, chest and head follow, the arms go limp
        K(1.4, move=[0.0, 0.0, -3.2], chest=[0.62, 0.0, 0.0], head=[0.6, 0.0, 0.0], rarm=[-0.5, 0.0, 0.1], larm=[-0.5, 0.0, -0.1],
          relbow=0.15, lelbow=0.15, rtwist=0.0, ltwist=0.0, **heels),
        K(2.35, move=[0.0, 0.0, -3.2], chest=[0.66, 0.0, 0.03], head=[0.66, 0.1, 0.0], rarm=[-0.5, 0.0, 0.1], larm=[-0.5, 0.0, -0.1],
          relbow=0.15, lelbow=0.15, **heels),
        # the fist comes up...
        K(2.75, chest=[0.36, 0.14, 0.0], head=[0.2, 0.0, 0.0], rarm=[-1.5, 0.0, 0.25], relbow=1.9, rtwist=0.0),
        # ...and into the floor
        K(2.92, "in", chest=[0.74, -0.08, 0.0], head=[0.7, 0.0, 0.0], rarm=[-0.72, 0.0, 0.08], relbow=0.2),
        K(3.5, chest=[0.7, 0.0, 0.0], head=[0.72, 0.0, 0.0], rarm=[-0.7, 0.0, 0.08], relbow=0.2, move=[0.0, 0.0, -3.2], **heels),
        # one foot under, push up
        K(4.0, move=[0.0, 0.0, -3.6], chest=[0.5, 0.0, 0.0], head=[0.3, 0.0, 0.0], rleg=[-1.5, 0.0, 0.1], rknee=1.6,
          lleg=[0.05, 0.0, -0.05], lknee=1.6, rarm=[-1.1, 0.0, 0.1], relbow=0.4, larm=[-0.3, 0.0, -0.15], lelbow=0.3),
        K(4.55, move=[0.0, 0.0, -1.0], chest=[0.22, 0.0, 0.0], head=[0.25, 0.0, 0.0], rleg=[-0.3, 0.0, 0.03], rknee=0.5,
          lleg=[-0.1, 0.0, -0.03], lknee=0.4, rarm=[-0.2, 0.0, 0.08], relbow=0.2, larm=[-0.1, 0.0, -0.08], lelbow=0.2),
    ]
    keys.append(back(5.0, keys))

    def sob(t, p):
        w = window(t, 1.5, 2.6, 0.3) + window(t, 3.05, 3.6, 0.2)
        p["chest"][0] += 0.03 * wave(t, 0.21) * w
        p["head"][1] += 0.1 * wave(t, 0.62) * w
        p["move"][1] += 0.2 * abs(wave(t, 0.21)) * w
    return Move(keys, 5.2, ground="touch", layers=[sob], springs={"head": (3.2, 0.5), "chest": (4.5, 0.6)})


def handstand(beat=None):
    """Reach, tip over the front leg onto the hands, hold it - legs scissoring - and step back down."""
    def tip(angle):
        # the arms stay pointing at the floor while the body turns over them
        return dict(root=[angle, 0.0, 0.0], rarm=[-angle, 0.0, 0.06], larm=[-angle, 0.0, -0.06])
    up = dict(rleg=[0.0, 0.0, 0.03], lleg=[0.0, 0.0, -0.03], rknee=0.0, lknee=0.0)
    keys = [
        K(0.0, rootpivot=[0.0, 12.0, 0.0]),
        # the reach: arms up, a step forward
        K(0.38, chest=[-0.1, 0.0, 0.0], head=[-0.22, 0.0, 0.0], rarm=[-2.75, 0.0, 0.12], larm=[-2.75, 0.0, -0.12], root=[0.0, 0.0, 0.0],
          rleg=[-0.55, 0.0, 0.03], rknee=0.35, lleg=[0.12, 0.0, -0.03]),
        # tipping: the front leg stays under him, the back leg swings up
        K(0.72, "in", chest=[0.1, 0.0, 0.0], head=[-0.3, 0.0, 0.0], rleg=[-1.2, 0.0, 0.03], rknee=0.3, lleg=[0.35, 0.0, -0.03],
          relbow=0.2, lelbow=0.2, **tip(1.25)),
        K(0.95, "lin", chest=[0.0, 0.0, 0.0], head=[-0.55, 0.0, 0.0], rleg=[-1.0, 0.0, 0.03], rknee=0.5, lleg=[0.45, 0.0, -0.03],
          relbow=0.35, lelbow=0.35, **tip(2.1)),
        K(1.25, "out", head=[-0.6, 0.0, 0.0], relbow=0.08, lelbow=0.08, **tip(PI), **up),
        # balancing: the legs open and close, the whole thing sways
        K(1.75, rleg=[-0.85, 0.0, 0.05], lleg=[0.85, 0.0, -0.05], root=[PI - 0.05, 0.0, 0.04], rknee=0.2, lknee=0.2),
        K(2.3, rleg=[0.75, 0.0, 0.05], lleg=[-0.75, 0.0, -0.05], root=[PI + 0.05, 0.0, -0.04], relbow=0.2, lelbow=0.2),
        K(2.8, head=[-0.6, 0.0, 0.0], relbow=0.08, lelbow=0.08, **tip(PI), **up),
        # down: one leg leads
        K(3.08, "in", head=[-0.5, 0.0, 0.0], rleg=[-1.15, 0.0, 0.03], rknee=0.3, lleg=[0.3, 0.0, -0.03], relbow=0.3, lelbow=0.3,
          **tip(1.9)),
        K(3.3, "lin", chest=[0.15, 0.0, 0.0], head=[-0.2, 0.0, 0.0], rleg=[-1.0, 0.0, 0.03], rknee=0.4, lleg=[0.25, 0.0, -0.03], **tip(1.0)),
        K(3.55, "out", chest=[0.3, 0.0, 0.0], head=[0.05, 0.0, 0.0], rleg=[-0.35, 0.0, 0.05], rknee=0.6, lleg=[-0.3, 0.0, -0.05], lknee=0.6,
          root=[0.0, 0.0, 0.0], rarm=[-0.9, 0.0, 0.5], larm=[-0.9, 0.0, -0.5], relbow=0.5, lelbow=0.5),
    ]
    keys.append(back(4.0, keys, keep=("rootpivot",)))
    return Move(keys, 4.2, ground="touch", springs={"rleg": (4.5, 0.6), "lleg": (4.5, 0.6), "rarm": (9.0, 0.9), "larm": (9.0, 0.9)})


# ---------------------------------------------------------------- poses (loop until you move)

def sit(beat=None):
    """Sat on the ground, leaning back on the hands, one knee up - looking about, a foot tapping now and then."""
    length = 6.0

    def layer(t, p):
        look = wave(t, length)
        tap = max(0.0, wave(t, length, 0.3)) ** 2 * max(0.0, wave(t, 0.5))
        p["pelvis"][:] = [-0.3, 0.0, 0.0]
        p["chest"][:] = [-0.62 + 0.02 * wave(t, 3.0), 0.05 * look, 0.0]
        p["head"][:] = [0.42 + 0.05 * wave(t, 3.0, 0.2), 0.42 * look, 0.05 * wave(t, length, 0.25)]
        p["rarm"][:] = [0.8, 0.0, 0.2]
        p["larm"][:] = [0.8, 0.0, -0.2]
        p["relbow"][0] = p["lelbow"][0] = 0.08
        p["rleg"][:] = [-1.95 - 0.02 * wave(t, 3.0), 0.0, 0.14]
        p["rknee"][0] = 1.95
        p["lleg"][:] = [-1.27 + 0.1 * tap, 0.0, -0.2]
        p["lknee"][0] = 0.06
    return Move([K(0.0)], length, loop=True, ground="touch", layers=[layer])


def tpose(beat=None):
    """Arms out, dead still, turning slowly a little above the ground."""
    length = 6.0
    keys = [K(0.0, "lin", root=[0.0, 0.0, 0.0], rarm=[0.0, 0.0, PI / 2], larm=[0.0, 0.0, -PI / 2]),
            K(length, "lin", root=[0.0, 2 * PI, 0.0])]

    def layer(t, p):
        p["air"][0] = 2.2 + 0.6 * wave(t, 3.0)
    return Move(keys, length, loop=True, ground="touch", layers=[layer])


def zen(beat):
    """Cross-legged in the air, hands on the knees, rising and sinking with the breath."""
    length = 8

    def layer(t, p):
        b = wave(t, 4 * beat)
        p["air"][0] = 5.0 + 1.3 * b
        p["chest"][:] = [-0.04 - 0.02 * b, 0.0, 0.015 * wave(t, 8 * beat)]
        p["head"][:] = [0.1 + 0.03 * wave(t, 4 * beat, 0.15), 0.0, 0.0]
        p["rarm"][:] = [-0.62, 0.0, 0.42 + 0.02 * b]
        p["larm"][:] = [-0.62, 0.0, -0.42 - 0.02 * b]
        p["relbow"][0] = p["lelbow"][0] = 0.95
        p["rtwist"][0], p["ltwist"][0] = 0.25, -0.25
        p["rleg"][:] = [0.0, 0.95, 0.0]
        p["lleg"][:] = [0.0, -0.95, 0.0]
        p["rfoot"][:] = [1.7, 14.6, -4.4]
        p["lfoot"][:] = [-1.7, 15.4, -5.4]
        p["rfik"][0] = p["lfik"][0] = 1.0
    return Move([K(0.0)], length, unit=beat, loop=True, ground="touch", layers=[layer])




# ---------------------------------------------------------------- dances (on the beat of their music)

def pulse(x, sharp=7.0):
    """1 right on the beat, gone soon after (x = beats)."""
    return math.exp(-(x % 1.0) * sharp)


def air_guitar(beat):
    """Wide stance, the neck out to the left, strumming on every beat with the head going - then the solo and two windmills."""
    stance = dict(**PLANT, rfoot=[-4.4, 24.0, 0.8], lfoot=[4.4, 24.0, -1.2], rleg=[0.0, 0.5, 0.0], lleg=[0.0, -0.5, 0.0],
                  rhik=1.0, lhik=1.0, rarm=[-0.3, 0.0, 0.45], relbow=1.5, larm=[-0.9, 0.0, -0.9], lelbow=0.7)
    riff = dict(move=[0.0, 2.4, 0.0], chest=[-0.12, 0.3, 0.05], pelvis=[0.0, 0.1, 0.0], lhand=[9.6, 4.0, -4.6])
    solo = dict(move=[-0.8, 3.0, 1.0], chest=[-0.4, 0.2, 0.1], pelvis=[-0.1, 0.1, 0.0], lhand=[9.0, -0.5, -5.2])
    keys = [K(0.0, **stance, **riff), K(7.4, **riff), K(8.0, "out", **solo), K(11.5, **solo), K(12.0, **riff), K(16.0, **riff)]

    def layer(t, p):
        x = (t / beat) % 16
        in_solo = window(x, 7.8, 12.0, 0.4)
        mill = window(x, 11.9, 14.1, 0.25)
        rate = 1.0 + in_solo                       # the solo strums twice as fast
        strum = wave(x * rate, 1.0, 0.25)          # down on the beat
        hit = pulse(x)
        p["rhand"][:] = [-1.2 + 0.5 * strum, 10.4 + 1.9 * strum - 0.6 * in_solo, -5.0]
        p["head"][:] = [0.32 * hit * (1 - in_solo) - 0.3 * in_solo + 0.1 * in_solo * wave(x, 0.5), 0.35 - 0.1 * in_solo,
                        0.06 * wave(x, 2.0) + 0.12 * in_solo]
        p["move"][1] += 0.55 * hit
        p["chest"][0] += 0.06 * hit * (1 - in_solo)
        p["chest"][2] += 0.04 * wave(x, 4.0)
        # the windmills: the strumming arm goes right round, twice, and comes down on the beat
        turn = min(1.0, max(0.0, (x - 12.0) / 2.0))
        p["rhik"][0] = 1.0 - mill
        p["rarm"][:] = [-0.3 * (1 - mill) - 2 * PI * 2 * turn, 0.2 * mill, 0.45 * (1 - mill)]
        p["relbow"][0] = 1.5 * (1 - mill) + 0.25 * mill
        p["chest"][0] -= 0.1 * mill
    return Move(keys, 16, unit=beat, loop=True, layers=[layer], springs={"rhand": None, "rarm": None, "relbow": None, "head": None})


def hype(beat):
    """Jumping on every beat: four with the fist punching the air, four with both arms up, swaying."""
    def layer(t, p):
        x = (t / beat) % 8
        ph = x % 1.0
        up = math.sin(PI * min(1.0, max(0.0, (ph - 0.18) / 0.64))) if 0.18 < ph < 0.82 else 0.0
        land = math.exp(-ph * 8) + math.exp(-(1 - ph) * 10)          # sinking into the floor around the beat
        both = window(x, 3.75, 7.9, 0.35)
        side = 1.0 if int(x) % 2 == 0 else -1.0
        p["air"][0] = 4.2 * up
        tuck = 0.35 * up
        p["rleg"][:] = [-0.35 * land - tuck, 0.0, 0.1]
        p["lleg"][:] = [-0.35 * land - tuck * 0.6, 0.0, -0.1]
        p["rknee"][0] = 0.75 * land + 0.7 * up
        p["lknee"][0] = 0.75 * land + 0.45 * up
        p["chest"][:] = [0.16 * land - 0.1 * up, 0.22 * (1 - both) + 0.08 * side * both, 0.07 * side * both]
        p["pelvis"][:] = [0.0, 0.05 * (1 - both), 0.0]
        p["head"][:] = [0.1 * land - 0.22 * up, -0.15 * (1 - both), 0.05 * side * both]
        # one fist: cocked by the ear on the ground, punched straight up in the air
        punch_x, punch_e = -1.7 - 1.25 * up, 2.1 - 1.95 * up
        # both arms: up and swaying, the elbows giving on every landing
        sway = 0.3 * side * (0.4 + 0.6 * up)
        p["rarm"][:] = [punch_x * (1 - both) + (-2.85) * both, 0.0, (0.25 - 0.5 * up) * (1 - both) + (-0.4 + sway) * both]
        p["relbow"][0] = punch_e * (1 - both) + (0.25 + 0.55 * land) * both
        p["rtwist"][0] = 0.3 * (1 - both)
        p["larm"][:] = [(-0.5 - 0.3 * up) * (1 - both) + (-2.85) * both, 0.0, -0.3 * (1 - both) + (0.4 + sway) * both]
        p["lelbow"][0] = (1.6 - 0.3 * up) * (1 - both) + (0.25 + 0.55 * land) * both
    return Move([K(0.0)], 8, unit=beat, loop=True, layers=[layer], ground="touch", ground_parts="legs")


def jumping_jacks(beat):
    """Out - hands meet over the head, feet apart - and in, a small hop every time, landing soft in the knees."""
    def layer(t, p):
        x = (t / beat) % 4
        j = x % 2.0                                            # one jack is two beats: out on the first, in on the second
        out = 0.5 - 0.5 * math.cos(PI * j)                     # 0 together, 1 apart
        out = out * out * (3 - 2 * out)
        ph = x % 1.0
        hop = math.sin(PI * min(1.0, max(0.0, (ph - 0.5) / 0.45))) if ph > 0.5 else 0.0
        land = math.exp(-ph * 9)
        p["air"][0] = 1.9 * hop
        p["rarm"][:] = [-0.12 * math.sin(PI * out), 0.0, 0.1 + 2.9 * out]
        p["larm"][:] = [-0.12 * math.sin(PI * out), 0.0, -0.1 - 2.9 * out]
        p["rtwist"][0] = 1.57 * out
        p["ltwist"][0] = -1.57 * out
        p["relbow"][0] = p["lelbow"][0] = 0.12 + 0.5 * out ** 3
        p["rleg"][:] = [-0.2 * land, 0.0, 0.05 + 0.36 * out]
        p["lleg"][:] = [-0.2 * land, 0.0, -0.05 - 0.36 * out]
        p["rknee"][0] = p["lknee"][0] = 0.42 * land + 0.15 * hop
        p["chest"][:] = [0.07 * land - 0.05 * out, 0.0, 0.0]
        p["head"][:] = [0.06 * land - 0.1 * out, 0.0, 0.0]
    return Move([K(0.0)], 4, unit=beat, loop=True, layers=[layer], ground="touch", ground_parts="legs")


MOVES = {"applause": applause, "point_laugh": point_laugh, "defeat": defeat, "handstand": handstand, "sit": sit, "tpose": tpose,
         "zen": zen, "air_guitar": air_guitar, "hype": hype, "jumping_jacks": jumping_jacks}

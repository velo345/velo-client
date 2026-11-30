#!/usr/bin/env python3
"""The dances as key poses on a beat grid - see dance_kit.py for how they are played.

Every dance is a function returning a dance_kit.Dance; DANCES maps the emote id to it. author_emotes.AUTHORED picks them
up, so emote_specs.py can name them like any other authored emote. The player model has rigid arms and legs (no elbows or
knees), so every move is built from what rigid limbs can show: whole-arm and whole-leg angles, the chest and pelvis
turning against each other, the head, and the stance width (a wider stance lowers the body - the knee bend).
"""
import math

from dance_kit import Dance, mirror

STANCE = dict(rleg=[0.0, 0.0, 0.07], lleg=[0.0, 0.0, -0.07])


def P(**kw):
    """A key pose: the standing stance plus whatever is given."""
    out = {k: list(v) for k, v in STANCE.items()}
    out.update({k: list(v) if isinstance(v, (list, tuple)) else v for k, v in kw.items()})
    return out


def floss():
    """The Floss: straight arms swung side to side across the body - one in front, one behind - against the hips."""
    right = dict(
        chest=[0.05, 0.14, -0.10], pelvis=[0.0, -0.20, 0.07], move=[1.7, 0.0, 0.0], head=[0.0, -0.10, -0.12],
        rarm=[0.50, 0.0, 0.42], larm=[-0.62, 0.0, 0.60], rleg=[0.0, 0.0, 0.14], lleg=[0.0, 0.0, 0.14])
    centre = dict(
        chest=[0.10, 0.0, 0.0], pelvis=[0.0, 0.0, 0.0], move=[0.0, 0.0, 0.0], head=[0.04, 0.0, 0.0],
        rarm=[0.05, 0.0, 0.10], larm=[-0.05, 0.0, -0.10], rleg=[0.0, 0.0, 0.10], lleg=[0.0, 0.0, -0.10])
    left = mirror(right)
    return Dance([(0.0, right), (0.5, centre), (1.0, left), (1.5, centre)], 2, 120, ease=0.55)


def dab():
    """The Dab: face into the crook of one arm, the other arm thrown out and up - one side, then the other."""
    neutral = P(chest=[0.0, 0.0, 0.0], rarm=[0.05, 0.0, 0.12], larm=[0.05, 0.0, -0.12])
    right = P(chest=[0.20, -0.10, 0.08], pelvis=[0.0, 0.05, -0.04], head=[0.65, 0.34, 0.12],
              rarm=[-0.25, 0.0, 2.55], larm=[-2.05, 0.78, -0.05], lleg=[0.0, 0.0, -0.06], rleg=[0.0, 0.0, 0.12])
    left = mirror(right)
    crouch = P(chest=[0.10, 0.0, 0.0], rarm=[-0.3, 0.0, 0.5], larm=[-0.3, 0.0, -0.5], rleg=[-0.1, 0.0, 0.16],
               lleg=[-0.1, 0.0, -0.16])
    return Dance([(0.0, crouch), (0.22, right), (1.55, right), (1.85, neutral), (2.0, crouch), (2.22, left), (3.55, left),
                  (3.85, neutral)], 4, 120, ease=0.5, springs={"rarm": (6.5, 0.42), "larm": (6.5, 0.42), "head": (5.5, 0.42)})


def gangnam():
    """Riding the invisible horse: a wide straddle, hands out front on the reins, hips thrusting - then the lasso."""
    ride = P(chest=[0.14, 0.0, 0.0], pelvis=[-0.22, 0.0, 0.0], head=[-0.08, 0.0, 0.0],
             rarm=[-1.30, 0.28, 0.18], larm=[-1.30, -0.28, -0.18], rleg=[-0.32, 0.0, 0.36], lleg=[0.22, 0.0, -0.36])
    ride2 = P(chest=[0.14, 0.0, 0.0], pelvis=[0.20, 0.0, 0.0], head=[-0.08, 0.0, 0.0],
              rarm=[-1.62, 0.22, 0.18], larm=[-1.62, -0.22, -0.18], rleg=[0.22, 0.0, 0.36], lleg=[-0.32, 0.0, -0.36])
    keys = []
    for b in range(8):
        keys += [(b, ride if b % 2 == 0 else mirror(ride)), (b + 0.5, ride2 if b % 2 == 0 else mirror(ride2))]
    # the lasso: the right arm spinning over the head, the left still holding the reins
    lasso = [P(chest=[0.12, 0.0, 0.0], pelvis=[0.0, 0.0, 0.0], head=[0.0, 0.0, 0.0], rarm=[-2.85, a, 0.0], larm=[-1.30, -0.25, -0.18],
               rleg=[-0.32 * s, 0.0, 0.36], lleg=[0.22 * s, 0.0, -0.36])
             for a, s in ((0.7, 1), (-0.7, -1), (0.7, 1), (-0.7, -1))]
    for i, pose in enumerate(lasso):
        keys += [(8 + i, pose), (8.5 + i, mirror(pose) if False else pose)]
    for b in range(12, 16):
        keys += [(b, ride if b % 2 == 0 else mirror(ride)), (b + 0.5, ride2 if b % 2 == 0 else mirror(ride2))]
    return Dance(keys, 16, 132, ease=0.5)


def macarena():
    """The Macarena: arms out, palms, shoulders, heads, hips - one move per beat - then three hip rolls and the jump."""
    hips_r = dict(rarm=[0.30, 0.0, 0.55], larm=[0.30, 0.0, -0.55])
    seq = [
        dict(rarm=[-1.55, 0.05, 0.0]),                                              # 1 right arm out
        dict(rarm=[-1.55, 0.05, 0.0], larm=[-1.55, -0.05, 0.0]),                    # 2 left arm out
        dict(rarm=[-1.55, 0.05, 0.0], larm=[-1.55, -0.05, 0.0], head=[-0.05, 0.0, 0.0]),  # 3 right palm up
        dict(rarm=[-1.55, 0.05, 0.0], larm=[-1.55, -0.05, 0.0], head=[-0.05, 0.0, 0.0]),  # 4 left palm up
        dict(rarm=[-1.45, -1.05, 0.0], larm=[-1.55, -0.05, 0.0], chest=[0.0, -0.10, 0.0]),   # 5 right hand to left shoulder
        dict(rarm=[-1.45, -1.05, 0.0], larm=[-1.45, 1.05, 0.0], chest=[0.0, 0.10, 0.0]),      # 6 left hand to right shoulder
        dict(rarm=[-2.50, -0.55, 0.0], larm=[-1.45, 1.05, 0.0], head=[0.1, 0.18, 0.0]),       # 7 right hand behind the head
        dict(rarm=[-2.50, -0.55, 0.0], larm=[-2.50, 0.55, 0.0], head=[0.1, -0.18, 0.0]),      # 8 left hand behind the head
        dict(rarm=[-0.55, -1.0, -0.40], larm=[-2.50, 0.55, 0.0]),                    # 9 right hand to the left hip
        dict(rarm=[-0.55, -1.0, -0.40], larm=[-0.55, 1.0, 0.40]),                    # 10 left hand to the right hip
        dict(rarm=[0.30, 0.0, 0.55], larm=[-0.55, 1.0, 0.40]),                       # 11 right hand to the right hip
        dict(rarm=[0.30, 0.0, 0.55], larm=[0.30, 0.0, -0.55]),                       # 12 left hand to the left hip
    ]
    keys = []
    for i, d in enumerate(seq):
        base = P(**{"chest": [0.0, 0.0, 0.0], **d})
        base["rleg"] = [0.0, 0.0, 0.07 + 0.05 * (i % 2)]
        base["lleg"] = [0.0, 0.0, -0.07 - 0.05 * ((i + 1) % 2)]
        keys.append((float(i), base))
    for j, sway in enumerate((-1, 1, -1)):  # 13-15: the hip rolls, hands on the hips
        keys.append((12.0 + j, P(pelvis=[0.0, 0.42 * sway, 0.10 * sway], chest=[0.0, -0.22 * sway, -0.05 * sway], move=[1.4 * sway, 0.0, 0.0],
                                 head=[0.0, -0.1 * sway, 0.0], rleg=[0.0, 0.0, 0.14], lleg=[0.0, 0.0, -0.14], **hips_r)))
    keys.append((15.0, P(chest=[0.0, 0.0, 0.0], rarm=[0.30, 0.0, 0.55], larm=[0.30, 0.0, -0.55], air=2.6)))   # 16 the jump
    keys.append((15.5, P(chest=[0.08, 0.0, 0.0], rarm=[0.30, 0.0, 0.55], larm=[0.30, 0.0, -0.55])))
    return Dance(keys, 16, 104, ease=0.7, springs={"rarm": (6.0, 0.62), "larm": (6.0, 0.62)})


def wednesday():
    """Deadpan and stiff: sharp arm sweeps, claws at the face, snapped head tilts, a stomping step - no smiles."""
    a = P(chest=[0.0, 0.18, -0.05], pelvis=[0.0, -0.10, 0.0], head=[0.02, 0.12, -0.22], rarm=[-0.25, 0.0, 1.58], larm=[-1.45, 1.0, -0.10],
          rleg=[0.0, 0.0, 0.18], lleg=[0.0, 0.0, -0.05])
    b = mirror(a)
    claws = P(chest=[0.05, 0.0, 0.0], head=[0.16, 0.0, 0.0], rarm=[-2.35, -0.25, 0.32], larm=[-2.35, 0.25, -0.32])
    claws_l = P(chest=[0.05, 0.0, 0.0], head=[0.16, 0.0, 0.22], rarm=[-2.35, -0.25, 0.32], larm=[-2.55, 0.35, -0.12])
    claws_r = P(chest=[0.05, 0.0, 0.0], head=[0.16, 0.0, -0.22], rarm=[-2.55, -0.35, 0.12], larm=[-2.35, 0.25, -0.32])
    stomp = P(chest=[0.02, 0.2, 0.0], move=[-0.5, 0.0, 0.0], head=[0.0, -0.1, 0.0], rarm=[-1.4, -0.9, 0.0], larm=[-1.4, 0.9, 0.0],
              rleg=[-1.05, 0.0, 0.05], lleg=[0.0, 0.0, -0.06])
    stomp_l = mirror(stomp)
    keys = [(0, a), (0.35, a), (1.0, a), (1.1, b), (2.0, b), (2.1, a), (3.0, a), (3.1, b), (4.0, claws), (4.35, claws_l), (4.7, claws_r),
            (5.05, claws_l), (5.4, claws_r), (6.0, claws), (6.5, stomp), (7.1, P(chest=[0.0, 0.0, 0.0])), (7.5, stomp_l), (7.9, P())]
    return Dance(keys, 8, 112, ease=0.15, springs={"rarm": (7.0, 0.7), "larm": (7.0, 0.7), "head": (6.0, 0.72), "chest": (8.0, 0.75)})


def thriller():
    """The zombie shuffle: hunched, claws forward, the head tilted, stomping steps and a head snap on the hit."""
    base = P(chest=[0.28, 0.0, 0.0], head=[0.12, 0.0, 0.34], rarm=[-1.05, -0.10, 0.12], larm=[-1.05, 0.10, -0.12])
    right = P(chest=[0.28, -0.12, -0.08], pelvis=[0.0, 0.10, 0.04], head=[0.12, -0.2, 0.34], move=[-0.8, 0.0, 0.0],
              rarm=[-1.15, 0.35, 0.12], larm=[-0.80, 0.0, -0.20], rleg=[-0.70, 0.0, 0.10], lleg=[0.10, 0.0, -0.05])
    left = mirror(right)
    claw_up = P(chest=[0.22, 0.0, 0.0], head=[0.20, 0.0, -0.30], rarm=[-2.05, -0.30, 0.0], larm=[-0.55, 0.15, -0.25],
                rleg=[0.0, 0.0, 0.12], lleg=[0.0, 0.0, -0.12])
    snap = P(chest=[0.34, 0.0, 0.0], head=[0.32, 0.0, 0.52], rarm=[-1.30, -0.25, 0.10], larm=[-1.30, 0.25, -0.10], pelvis=[0.0, 0.0, 0.05])
    keys = [(0, base), (1, right), (1.55, base), (2, left), (2.55, base), (3, right), (3.55, base), (4, claw_up), (5.0, mirror(claw_up)),
            (6.0, claw_up), (6.6, snap), (7.0, snap), (7.6, base)]
    return Dance(keys, 8, 100, ease=0.6, springs={"head": (5.0, 0.4)})


def running_man():
    """The Running Man: knees driven up in turn, the planted foot sliding back, arms pumping like a sprint."""
    up_r = P(chest=[0.10, -0.10, 0.0], head=[0.0, 0.0, 0.0], rarm=[0.95, 0.0, 0.10], larm=[-1.15, 0.0, -0.10],
             rleg=[-1.25, 0.0, 0.06], lleg=[0.40, 0.0, -0.05], move=[0.0, 0.0, 0.8])
    slide = P(chest=[0.12, 0.0, 0.0], rarm=[0.0, 0.0, 0.14], larm=[0.0, 0.0, -0.14], rleg=[0.15, 0.0, 0.08], lleg=[0.15, 0.0, -0.08])
    keys = []
    for b in range(8):
        keys += [(b, up_r if b % 2 == 0 else mirror(up_r)), (b + 0.5, slide)]
    return Dance(keys, 8, 112, ease=0.6)


def carlton():
    """The Carlton: loose sway side to side, one hand up by the head snapping, the other swinging at the hip."""
    a = P(chest=[0.0, 0.0, -0.13], pelvis=[0.0, 0.0, 0.10], move=[-1.5, 0.0, 0.0], head=[0.0, 0.0, 0.18],
          rarm=[-2.9, 0.0, 0.35], larm=[0.0, 0.0, -0.7], rleg=[0.0, 0.0, -0.06], lleg=[0.0, 0.0, -0.06])
    b = mirror(a)
    mid = P(chest=[0.05, 0.0, 0.0], rarm=[-1.0, 0.0, 0.5], larm=[-1.0, 0.0, -0.5], rleg=[0.0, 0.0, 0.14], lleg=[0.0, 0.0, -0.14])
    keys = [(0.0, a), (0.5, mid), (1.0, b), (1.5, mid)]
    return Dance(keys, 2, 118, ease=0.55)


def crank():
    """Crank that: a stomping step with swinging arms, then the Superman - arms thrown wide, leaning into it - and a hop."""
    step = P(chest=[0.10, 0.12, 0.0], pelvis=[0.0, -0.08, 0.0], rarm=[-0.9, 0.5, 0.2], larm=[0.7, -0.5, -0.2], rleg=[-0.5, 0.0, 0.2],
             lleg=[0.1, 0.0, -0.1], head=[0.0, -0.06, 0.0])
    step_l = mirror(step)
    swing = P(chest=[0.14, 0.0, 0.0], rarm=[0.2, 0.0, 0.9], larm=[0.2, 0.0, -0.9], rleg=[0.0, 0.0, 0.2], lleg=[0.0, 0.0, -0.2])
    sup = P(chest=[0.40, 0.0, 0.0], head=[-0.35, 0.0, 0.0], rarm=[-1.25, 0.25, 1.45], larm=[-1.25, -0.25, -1.45],
            rleg=[0.55, 0.0, 0.10], lleg=[0.55, 0.0, -0.10], air=3.2)
    land = P(chest=[0.22, 0.0, 0.0], rarm=[-1.0, 0.0, 1.0], larm=[-1.0, 0.0, -1.0], rleg=[-0.1, 0.0, 0.26], lleg=[-0.1, 0.0, -0.26])
    keys = [(0, step), (1, step_l), (2, step), (3, step_l), (4, swing), (4.5, swing), (5.0, land), (5.5, sup), (6.0, land), (6.5, sup),
            (7.0, land), (7.5, P())]
    return Dance(keys, 8, 140, ease=0.6)


DANCES = {"floss": floss, "dab": dab, "gangnam": gangnam, "macarena": macarena, "wednesday": wednesday,
          "thriller": thriller, "running_man": running_man, "carlton": carlton, "crank": crank}

#!/usr/bin/env python3
"""Synthesises the Store kill effects' sounds (cosmetics/killfx/KillFxEffects - no vanilla sounds, no samples) as
mono Ogg Vorbis in assets/velo-client/sounds/killfx/<id>.ogg plus their sounds.json entries ("velo-client:killfx.<id>"),
an MP3 copy for the website (velo-site/assets/killfx) and a small WAV for the launcher (Java Sound plays no MP3).

    python3 tools/cosmetics/killfx/make_sounds.py [id ...]

Each sound's big hit lands on its effect's timeline mark (orbital strike 0.38 s, black hole bang 1.75 s, supernova
0.45 s, frostbite shatter 1.3 s, reaper chains 0.95 s). Uses the emote sounds' building blocks.
"""
import importlib.util
import subprocess
import sys
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("emote_sounds", HERE.parent / "emotes" / "make_sounds.py")
E = importlib.util.module_from_spec(spec)
spec.loader.exec_module(E)

ROOT = HERE.parents[2]
OUT = E.ASSETS / "sounds/killfx"
SITE = ROOT / "velo-site/assets/killfx"
LAUNCHER = ROOT / "launcher/src/main/resources/net/veloclient/launcher/killfx"
SR = E.SR
RNG = np.random.default_rng(23)
t_, env, sine, saw, square, noise = E.t_, E.env, E.sine, E.saw, E.square, E.noise
lp, hp, bandpass, reverb, mixdown, at, bell, drive, norm = E.lp, E.hp, E.bandpass, E.reverb, E.mixdown, E.at, E.bell, E.drive, E.norm


def thump(d=0.7, f0=120, f1=34, decay=0.5):
    """A deep body hit."""
    sub = sine(f0 * np.exp(-t_(d) * 10) + f1, d) * env(d, 0.001, decay)
    body = lp(noise(d), 300) * env(d, 0.001, 0.1) * 2
    return mixdown(sub, body)


def crack(d=0.06, cutoff=1500):
    return hp(noise(d), cutoff) * env(d, 0.0004, d * 0.6)


def explosion(d=2.4, size=1.0):
    sub = sine(70 * np.exp(-t_(d) * 3.5) + 28, d) * env(d, 0.002, 1.5 * size)
    rumble = lp(noise(d), 180 + 600 * np.exp(-t_(d) * 2.5), 2) * env(d, 0.002, 1.9 * size) * 3.5
    return drive(mixdown(sub, rumble, crack(0.08, 1000) * 0.9), 1.8)


def glass(d=1.8, count=55, low=2200, high=7500):
    """Breaking glass / crystal: a crack, then many tiny bright tinkles scattering and settling."""
    out = crack(0.09, 2500) * 1.2
    for _ in range(count):
        when = (RNG.random() ** 1.8) * (d - 0.4)
        f = low + (high - low) * RNG.random()
        g = bell(f, 0.25 + 0.3 * RNG.random(), 1.3) * (0.15 + 0.6 * RNG.random()) * np.exp(-when * 1.2)
        out = mixdown(out, at(g, when))
    for _ in range(40):
        when = (RNG.random() ** 1.5) * (d - 0.3)
        g = bandpass(noise(0.02), 5000 + 4000 * RNG.random(), 4) * env(0.02, 0.0005, 0.015)
        out = mixdown(out, at(g * 0.6 * RNG.random(), when))
    return out


def swish(d=0.28, f0=6000, f1=500):
    t = t_(d)
    return bandpass(noise(d), f0 * (f1 / f0) ** (t / d), 2.2) * np.sin(np.pi * np.clip(t / d, 0, 1)) ** 1.5


# ---------------------------------------------------------------- the effects

def shatter():
    return reverb(mixdown(thump(0.6, 140, 40, 0.35) * 0.9, glass(2.0, 70) * 1.1), 1.3, 0.28, 9000)


def orbital():
    strike = 0.38
    # The lock-on: a whine rising to the strike, a beeping target.
    d = strike
    t = t_(d)
    whine = sine(500 * 2 ** (t / d * 2.4), d) * (0.6 + 0.4 * np.sin(2 * np.pi * 28 * t)) * (t / d) ** 1.5
    beeps = mixdown(*[at(sine(1900, 0.04) * env(0.04, 0.002, 0.03), i * 0.09) for i in range(4)])
    # The beam: a huge blast, a bright laser roar sweeping down, crackling as it cools.
    db = 2.6
    tb = t_(db)
    laser = bandpass(saw(140 + 60 * np.sin(2 * np.pi * 5 * tb), db) + noise(db) * 0.6, 3500 * np.exp(-tb * 1.6) + 400, 1.4) * env(db, 0.003, 1.1)
    sizzle = np.zeros(len(tb))
    for _ in range(80):
        sizzle = mixdown(sizzle, at(crack(0.008, 3000) * RNG.random() * 0.6, 0.2 + RNG.random() ** 0.6 * 1.8))[: len(tb)]
    blast = mixdown(explosion(2.6, 1.0), laser * 1.4, sizzle)
    return reverb(mixdown(whine * 0.35, beeps * 0.3, at(blast, strike)), 1.8, 0.3, 4000)


def blackhole():
    bang = 1.75
    d = 1.6
    t = t_(d)
    # A deep drone opening up, warbling, with air rushing in (rising noise).
    drone = lp(saw(42 + 6 * t + 3 * np.sin(2 * np.pi * 0.9 * t), d) + saw(42.7 + 6 * t, d), 120 + 700 * (t / d) ** 2, 2) * env(d, 0.15, None, release=0.08)
    rush = bandpass(noise(d), 300 + 3500 * (t / d) ** 2, 1.5) * (t / d) ** 2.2
    wobble = 0.7 + 0.3 * np.sin(2 * np.pi * (3 + 9 * t / d) * t)
    swell = mixdown(drone * 0.55 * wobble, rush * 0.4)
    # The collapse: the drone falls away, a heartbeat of silence, then the bang with a shimmer.
    dc = 0.15
    fall = sine(140 * np.exp(-t_(dc) * 25) + 30, dc) * env(dc, 0.001, 0.15)
    shimmer = mixdown(*[at(bell(f, 1.4, 1.4) * 0.25, 0.02 * i) for i, f in enumerate([1568, 2349, 3136, 4186])])
    bang_sound = mixdown(explosion(2.2, 0.9), crack(0.05, 2000) * 1.5, shimmer)
    return reverb(mixdown(swell, at(fall, 1.6), at(bang_sound, bang)), 1.6, 0.3, 5000)


def raptor_cry(d, f0, f1, f2, rasp=70):
    """A hawk / eagle scream: a raspy high call that snaps up to {@code f1} and falls away to {@code f2}."""
    t = t_(d)
    rise = np.clip(t / 0.07, 0, 1)
    fall = np.clip((t - 0.07) / (d - 0.07), 0, 1) ** 0.8
    pitch = np.where(t < 0.07, f0 + (f1 - f0) * rise, f1 + (f2 - f1) * fall)
    pitch = pitch * (1 + 0.012 * np.sin(2 * np.pi * 9 * t))
    voice = sine(pitch, d) + 0.55 * sine(pitch * 2.01, d) + 0.3 * sine(pitch * 3.02, d) + 0.12 * sine(pitch * 0.5, d)
    voice = voice * (0.65 + 0.35 * np.sin(2 * np.pi * rasp * t))  # the rasp
    breath = bandpass(noise(d), pitch * 1.1, 2.5) * 0.35
    shape = np.clip(t / 0.03, 0, 1) * np.clip((d - t) / (d * 0.55), 0, 1) ** 1.3
    return hp(mixdown(voice, breath) * shape, 900)


def phoenix():
    rise_at = 0.45
    # The fire column roaring up out of the body: a rushing, rising roar that peaks as the bird breaks out.
    d = 0.6
    t = t_(d)
    roar = mixdown(lp(noise(d), 300 + 2200 * (t / d) ** 1.5, 2) * 2.2, hp(lp(noise(d), 4000), 1200) * 0.5 * (t / d)) * (0.2 + 0.8 * (t / d) ** 1.4)
    fire = np.zeros(int(3.0 * SR))
    for _ in range(220):
        fire = mixdown(fire, at(crack(0.008, 2200) * RNG.random() * 0.45, RNG.random() ** 0.7 * 2.6))
    burst = mixdown(thump(0.7, 130, 40, 0.45), crack(0.08, 900) * 1.2,
                    lp(noise(1.4), 900, 2) * env(1.4, 0.005, 1.1) * 1.4)
    # The cries: one long as it bursts out, a shorter one higher up.
    cry1 = raptor_cry(1.0, 2300, 3300, 1900)
    cry2 = raptor_cry(0.6, 2500, 3500, 2300, rasp=85) * 0.6
    # Great wing beats, in time with the animation (every 0.74 s).
    flaps = mixdown(*[at(lp(noise(0.22), 380, 2) * env(0.22, 0.03, 0.15) * 2.2, rise_at + 0.18 + i * 0.74) for i in range(3)])
    # Bursting into sparks at the end.
    sparks = np.zeros(int(0.9 * SR))
    for _ in range(60):
        sparks = mixdown(sparks, at(mixdown(bell(4000 + 4000 * RNG.random(), 0.2, 2) * 0.12, crack(0.006, 3500) * 0.3 * RNG.random()), RNG.random() * 0.6))
    out = mixdown(roar * 0.9, fire * 0.8, at(burst, rise_at), at(cry1 * 0.55, rise_at + 0.04), at(cry2, rise_at + 1.0), flaps * 0.8,
                  at(sparks, 2.25))
    return reverb(out, 1.8, 0.3, 7000)


def reaper():
    slashes = mixdown(swish(0.26, 7000, 600) * 1.3, at(swish(0.26, 6000, 500) * 1.1, 0.13))
    hit = thump(0.5, 90, 34, 0.35) * 0.8
    # The wail: a ghostly voice rising and fading, vibrato and a hollow formant.
    d = 2.2
    t = t_(d)
    f = 440 * 2 ** (np.clip(t / 0.7, 0, 1) * 0.6 - np.clip((t - 1.0) / 1.2, 0, 1) * 0.9) * (1 + 0.025 * np.sin(2 * np.pi * 6 * t))
    voice = bandpass(saw(f, d), 900, 2.5) * 0.7 + sine(f, d) * 0.5 + sine(f * 2.01, d) * 0.15
    wail = voice * env(d, 0.25, None, release=0.9)
    # Chains snapping.
    clinks = mixdown(*[at(bell(2600 + 900 * RNG.random(), 0.35, 1.6) * (0.5 + 0.4 * RNG.random()), 0.95 + 0.025 * i) for i in range(6)])
    snap = crack(0.04, 2500) * 1.2
    return reverb(mixdown(slashes, hit, at(wail * 0.45, 0.3), clinks * 0.6, at(snap, 0.95)), 2.2, 0.38, 4500)


def glitch():
    d = 1.6
    out = np.zeros(int(d * SR))
    when = 0.0
    while when < 1.4:
        seg = 0.02 + RNG.random() * 0.09
        f = 80 * 2 ** (RNG.random() * 5)
        kind = RNG.random()
        if kind < 0.45:
            x = square(f, seg)
        elif kind < 0.75:
            x = saw(f, seg)
        else:
            x = hp(noise(seg), 1500)
        # Bit crush and sample-and-hold for the digital grit.
        hold = int(1 + RNG.random() * 12)
        x = np.repeat(x[::hold], hold)[: int(seg * SR)]
        x = np.round(x * 6) / 6
        amp = (0.25 + 0.55 * RNG.random()) * max(0.15, 1 - when / 1.5)
        out = mixdown(out, at(x * env(seg, 0.001, None, release=0.005) * amp, when))
        when += seg * (0.6 + RNG.random() * 1.2) + (0.03 if RNG.random() < 0.25 else 0)
    zap = E.zap()[: int(0.4 * SR)]
    return reverb(mixdown(out[: int(d * SR)], zap * 0.7, thump(0.4, 160, 50, 0.25) * 0.6), 0.8, 0.18, 7000)


def supernova():
    boom = 0.45
    d = boom
    t = t_(d)
    rise = mixdown(saw(220 * 2 ** (t / d * 3), d) * 0.4, bandpass(noise(d), 500 + 6000 * (t / d) ** 2, 1.5) * 0.8) * (t / d) ** 1.6
    shimmer = mixdown(*[at(bell(f, 2.4, 1.2) * 0.22, 0.03 * i) for i, f in enumerate([1046, 1568, 2093, 2637, 3136])])
    big = mixdown(explosion(3.2, 1.4), crack(0.1, 800) * 1.4, shimmer)
    return reverb(mixdown(lp(rise, 7000), at(big, boom)), 2.6, 0.35, 3500)


def frostbite():
    shatter_at = 1.3
    d = 1.3
    t = t_(d)
    # Ice forming: a cold rising whoosh and crackling that tightens up.
    freeze = bandpass(noise(d), 1500 + 5000 * (t / d), 2) * (0.3 + 0.7 * t / d) * env(d, 0.02, None, release=0.05)
    creaks = np.zeros(len(t))
    for _ in range(70):
        w = RNG.random() ** 0.7 * 1.25
        creaks = mixdown(creaks, at(bandpass(noise(0.015), 3000 + 5000 * RNG.random(), 5) * env(0.015, 0.0004, 0.01) * RNG.random(), w))[: len(t)]
    spikes = mixdown(*[at(thump(0.25, 220, 70, 0.12) * 0.35, 0.03 * i) for i in range(5)])
    smash = mixdown(thump(0.6, 130, 40, 0.35) * 0.9, glass(1.6, 60, 2600, 9000) * 1.2)
    return reverb(mixdown(freeze * 0.5, creaks * 0.9, spikes, at(smash, shatter_at)), 1.5, 0.3, 9000)


def meteor():
    hit = 0.5
    d = hit
    t = t_(d)
    # The whistle coming down, the roar of it burning through the air.
    whistle = sine(2400 * 2 ** (-t / d * 1.6), d) * (t / d) ** 1.2 * 0.5
    roar = bandpass(noise(d), 600 + 1500 * (t / d), 1.2) * (t / d) ** 1.5
    rocks = np.zeros(int(2.2 * SR))
    for _ in range(30):
        rocks = mixdown(rocks, at(lp(noise(0.05), 1200) * env(0.05, 0.001, 0.04) * RNG.random() * 0.6, 0.4 + RNG.random() ** 0.7 * 1.4))
    impact = mixdown(explosion(2.8, 1.3), crack(0.1, 700) * 1.5, rocks)
    return reverb(mixdown(whistle, roar * 0.8, at(impact, hit)), 1.9, 0.3, 3500)


def tornado():
    d = 2.9
    t = t_(d)
    shape = np.clip(t / 0.35, 0, 1) * np.clip((d - t) / 0.8, 0, 1)
    # The roar of the wind, its pitch and strength swirling.
    swirl = 0.7 + 0.3 * np.sin(2 * np.pi * 1.6 * t) * np.sin(2 * np.pi * 0.45 * t + 1)
    roar = lp(noise(d), 450 + 250 * np.sin(2 * np.pi * 0.8 * t), 2) * 2.4
    hiss = hp(lp(noise(d), 3500), 700) * 0.6
    rumble = lp(noise(d), 110, 2) * 3.0
    # Gusts whipping round, one every 0.35 s.
    gusts = mixdown(*[at(swish(0.45, 2600, 500) * 0.9, 0.2 + i * 0.35) for i in range(6)])
    debris = np.zeros(len(t))
    for _ in range(70):
        debris = mixdown(debris, at(lp(noise(0.03), 1600) * env(0.03, 0.001, 0.02) * RNG.random() * 0.7, 0.3 + RNG.random() * 1.6))[: len(t)]
    # Blowing apart at the end: one big gust outwards.
    blow = swish(0.8, 3000, 300) * 1.4
    wind = mixdown(roar * swirl, hiss * swirl, rumble) * shape
    return reverb(mixdown(wind, gusts, debris, at(blow, 1.9), thump(0.5, 100, 36, 0.3) * 0.6), 1.3, 0.22, 4000)


def grave():
    # Earth breaking, the stone grinding up, then a slow funeral bell.
    rumble = lp(noise(0.8), 200, 2) * env(0.8, 0.02, 0.6) * 2.5
    grind = bandpass(noise(0.6), 350, 3) * env(0.6, 0.05, 0.4) * (1 + 0.5 * np.sin(2 * np.pi * 30 * t_(0.6)))
    toll = bell(220, 3.2, 0.8) * 0.8 + bell(110, 3.2, 0.4) * 0.4
    land = thump(0.4, 90, 40, 0.25)
    return reverb(mixdown(rumble, at(grind * 0.8, 0.1), at(land, 0.55), at(toll, 0.65)), 2.4, 0.35, 3500)


def thunder():
    strikes = [0.0, 0.22, 0.5]
    out = np.zeros(int(3.4 * SR))
    for i, s in enumerate(strikes):
        snap = crack(0.06, 2500) * (1.5 - 0.3 * i)
        zz = E.zap()[: int(0.3 * SR)] * 0.5
        boom = lp(noise(2.2), 140 + 400 * np.exp(-t_(2.2) * 2), 3) * env(2.2, 0.01, 1.8) * (4 - i)
        out = mixdown(out, at(mixdown(snap, zz, boom), s))
    return reverb(drive(out, 1.4), 2.0, 0.3, 3000)


def shadow():
    # A deep rush out of the ground, a low growl, then everything dragged under.
    d = 2.2
    t = t_(d)
    rush = bandpass(noise(0.7), 200 + 900 * np.exp(-t_(0.7) * 3), 1.2) * env(0.7, 0.01, 0.5) * 1.4
    drone = lp(saw(38 + 4 * np.sin(2 * np.pi * 0.5 * t), d) + saw(38.6, d), 220, 2) * env(d, 0.1, None, release=0.6) * 1.2
    growl = bandpass(saw(70 + 15 * np.sin(2 * np.pi * 9 * t[: int(1.2 * SR)]), 1.2), 500, 3) * env(1.2, 0.2, None, release=0.5)
    whispers = mixdown(*[at(bandpass(noise(0.4), 2500 + 1500 * RNG.random(), 6) * env(0.4, 0.1, None, release=0.2) * 0.25, 0.3 + 0.25 * i) for i in range(5)])
    suck = bandpass(noise(0.5), 3000 * np.exp(-t_(0.5) * 5) + 150, 1.5) * env(0.5, 0.2, None, release=0.1)
    return reverb(mixdown(thump(0.7, 80, 30, 0.5), rush, drone * 0.8, at(growl * 0.6, 0.3), whispers, at(suck, 1.5)), 2.0, 0.35, 3000)


def katana():
    shings = np.zeros(int(1.4 * SR))
    for i in range(3):
        cut = swish(0.12, 9000, 1500) * 1.3
        ring = bell(3200 + 400 * i, 0.9, 1.8) * 0.35
        shings = mixdown(shings, at(mixdown(cut, ring), i * 0.1))
    burst = bandpass(noise(0.8), 3000, 1.2) * env(0.8, 0.01, 0.6) * 0.5
    sheath = mixdown(swish(0.15, 3000, 800) * 0.6, at(mixdown(bell(2600, 0.6, 1.5) * 0.3, crack(0.02, 3000) * 0.6), 0.12))
    return reverb(mixdown(shings, at(burst, 0.34), at(sheath, 0.55)), 1.6, 0.3, 8000)


def jackpot():
    # Three slot dings for 7-7-7, then a win jingle and coins clattering down.
    dings = mixdown(*[at(bell(f, 0.6, 1.2) * 0.7, 0.05 + 0.1 * i) for i, f in enumerate([1568, 1568, 1568])])
    jingle = mixdown(*[at(mixdown(bell(f, 0.7, 1.0) * 0.5, square(f, 0.12) * env(0.12, 0.002, 0.1) * 0.15), 0.32 + 0.07 * i)
                       for i, f in enumerate([1047, 1319, 1568, 2093, 2637])])
    coins = np.zeros(int(2.4 * SR))
    for _ in range(70):
        f = 3500 + 3000 * RNG.random()
        coins = mixdown(coins, at(bell(f, 0.18, 2) * (0.15 + 0.3 * RNG.random()), 0.4 + RNG.random() ** 0.8 * 1.8))
    return reverb(mixdown(dings, jingle, coins), 1.4, 0.28, 9000)


# ---------------------------------------------------------------- the voxel effects: short, blocky, a little chip

def blip(f, d=0.06, level=0.5):
    """A short square-wave note, softened."""
    return lp(square(f, d), 5000) * env(d, 0.002, d * 0.7) * level


def clack(f=900, level=0.5):
    """A wooden block knocking on the ground."""
    return mixdown(bandpass(noise(0.03), f, 5) * env(0.03, 0.0005, 0.02) * 3, sine(f * 0.5, 0.04) * env(0.04, 0.0005, 0.03) * 0.5) * level


def voxelbreak():
    # A quick wind-up, the pop at 0.16 s, then the cubes clattering down and settling.
    windup = mixdown(*[at(blip(330 * 1.26 ** i, 0.035, 0.3), 0.03 * i) for i in range(5)])
    pop = mixdown(thump(0.35, 170, 60, 0.2) * 0.8, crack(0.05, 1800) * 0.8)
    clatter = np.zeros(int(1.5 * SR))
    for _ in range(34):
        when = 0.3 + (RNG.random() ** 1.3) * 0.95
        clatter = mixdown(clatter, at(clack(600 + 900 * RNG.random(), (0.25 + 0.5 * RNG.random()) * np.exp(-when * 0.9)), when))
    return reverb(mixdown(windup, at(pop, 0.16), at(clatter, 0.16)), 0.9, 0.18, 7000)


def lineclear():
    # Three pieces thud into place (0.26, 0.46, 0.66 s), the rows flash, then clear one by one (0.94, 1.20, 1.46 s).
    lands = mixdown(*[at(mixdown(thump(0.22, 130 + 20 * i, 55, 0.12) * 0.8, clack(500, 0.6), blip(196 * 1.12 ** i, 0.05, 0.25)), 0.26 + 0.2 * i) for i in range(3)])
    flash = mixdown(*[at(blip(1568, 0.03, 0.2), 0.7 + 0.045 * i) for i in range(4)])
    clears = np.zeros(int(2.0 * SR))
    for row, base in enumerate([523, 659, 784]):
        run = mixdown(*[at(blip(base * m, 0.07, 0.42), 0.035 * k) for k, m in enumerate([1, 1.25, 1.5, 2])])
        clears = mixdown(clears, at(mixdown(run, crack(0.03, 3000) * 0.3), 0.94 + 0.26 * row))
    return reverb(mixdown(lands, flash, clears), 1.0, 0.2, 8000)


def cuberocket():
    # Ducks, whistles up (0.18 - 0.6 s) and bursts into a square: a pop and a bright chip chord, a few ticks as it fades.
    d = 0.42
    t = t_(d)
    rise = lp(square(300 * (4.2 ** (t / d)), d), 4500) * env(d, 0.01, d) * 0.3
    air = bandpass(noise(d), 1500 + 4000 * t / d, 3) * env(d, 0.02, d) * 0.5
    burst = mixdown(thump(0.3, 150, 50, 0.18) * 0.7, crack(0.06, 2200) * 0.9,
                    *[at(mixdown(blip(f, 0.16, 0.3), bell(f, 0.5, 1.2) * 0.25), 0.012 * k) for k, f in enumerate([784, 988, 1175, 1568])])
    ticks = mixdown(*[at(blip(2093 + 300 * (k % 3), 0.025, 0.14), 1.0 + 0.09 * k + 0.03 * RNG.random()) for k in range(8)])
    return reverb(mixdown(blip(180, 0.1, 0.35), at(mixdown(rise, air), 0.18), at(burst, 0.6), ticks), 1.2, 0.24, 8500)


def gg():
    # Pops up with two cheeky notes (G - G), swings to a stop, then the squares tick away (from 1.3 s).
    up = mixdown(swish(0.14, 800, 3000) * 0.5, at(pop_note(784), 0.06), at(pop_note(784), 0.24), at(pop_note(1175, 0.22), 0.4))
    ticks = np.zeros(int(1.0 * SR))
    for k in range(14):
        ticks = mixdown(ticks, at(blip(1319 * 1.06 ** (k % 7), 0.03, 0.17), 0.06 * k))
    return reverb(mixdown(up, at(ticks, 1.3)), 1.0, 0.2, 8500)


def pop_note(f, d=0.14):
    return mixdown(blip(f, d, 0.4), bell(f, d * 2.5, 1.0) * 0.25)


def vortex():
    # The cubes are drawn in (a whirl winding up), the middle cube squeezes (1.36 s) and pops (1.58 s).
    d = 1.3
    t = t_(d)
    whirl = bandpass(noise(d), 300 * (9 ** (t / d)), 3) * (0.3 + 0.7 * t / d) * (0.75 + 0.25 * np.sin(2 * np.pi * (3 + 7 * t / d) * t)) * env(d, 0.08, d) * 1.4
    tone = sine(110 * (3.2 ** (t / d)), d) * env(d, 0.1, d) * 0.3 * (t / d)
    gulps = mixdown(*[at(blip(220 + 60 * k, 0.03, 0.16), 0.55 + 0.085 * k) for k in range(9)])
    ds = 0.2
    ts = t_(ds)
    squeeze = lp(square(400 * (5 ** (ts / ds)), ds), 5000) * env(ds, 0.01, ds) * 0.3
    pop = mixdown(thump(0.4, 160, 45, 0.22), crack(0.05, 2000) * 0.9, *[at(blip(f, 0.08, 0.25), 0.02 * k) for k, f in enumerate([988, 740, 494])])
    return reverb(mixdown(at(mixdown(whirl, tone), 0.1), gulps, at(squeeze, 1.38), at(pop, 1.58)), 1.2, 0.24, 8000)


# ---- the pixel ones: arcade voices (square waves, stepped pitches, coarse noise) over a real body

def crush(x, hold=6, steps=24):
    """Coarse, old-console sound: every value held for a few samples and rounded."""
    return np.round(np.repeat(x[::hold], hold)[:len(x)] * steps) / steps


def slide(f0, f1, d, level=0.3):
    t = t_(d)
    return lp(square(f0 * (f1 / f0) ** (t / d), d), 6000) * env(d, 0.004, d) * level


def grunt(d, f0, f1, formant=700):
    """A short throaty voice."""
    t = t_(d)
    f = f0 * (f1 / f0) ** (t / d) * (1 + 0.03 * np.sin(2 * np.pi * 24 * t))
    return mixdown(bandpass(saw(f, d), formant, 1.6), lp(saw(f, d), 420) * 0.6) * env(d, 0.012, d)


def nuke():
    # The bomb whistles down (0 - 0.36 s), the blast, a long rolling rumble under the mushroom.
    whistle = slide(2100, 520, 0.36, 0.3)
    d = 2.1
    roll = lp(noise(d), 260, 2) * env(d, 0.25, 1.6) * (0.7 + 0.3 * np.sin(2 * np.pi * 7 * t_(d))) * 2.2
    blast = mixdown(explosion(2.2, 1.1), crush(lp(noise(0.7), 1800) * env(0.7, 0.001, 0.5), 9) * 1.1, roll)
    return reverb(mixdown(whistle, at(blast, 0.36)), 1.8, 0.28, 4200)


def hellfire():
    # The fire bursts out of the ground, the skull lands with a low hit (0.42 s) and laughs (0.77 - 1.9 s).
    d = 1.9
    t = t_(d)
    roar = lp(noise(d), 500 + 1800 * np.exp(-t * 2.5), 2) * env(d, 0.08, 1.5) * 1.7
    spit = np.zeros(int(d * SR))
    for _ in range(110):
        spit = mixdown(spit, at(crack(0.008, 2400) * RNG.random() * 0.4, RNG.random() * 1.7))
    ha = mixdown(*[at(grunt(0.17, 150 - 9 * k, 92 - 6 * k, 620) * (1.5 - 0.1 * k), 0.77 + 0.19 * k) for k in range(6)])
    return reverb(mixdown(roar, spit, thump(0.5, 110, 40, 0.3) * 0.7, at(thump(0.6, 85, 36, 0.4), 0.42), ha * 1.5), 1.9, 0.32, 4000)


def maneater():
    # Sprouts (0 - 0.3 s), snaps shut (0.53 s), chews eight times a second and burps (1.5 s).
    sprout = mixdown(slide(140, 620, 0.3, 0.22), *[at(bandpass(noise(0.03), 1400 + 300 * k, 3) * env(0.03, 0.001, 0.025), 0.05 * k) for k in range(6)])
    snap = mixdown(thump(0.35, 150, 50, 0.2), clack(700, 0.9), crack(0.05, 1200))
    chew = mixdown(*[at(mixdown(lp(noise(0.07), 1300 if k % 2 else 850, 2) * env(0.07, 0.002, 0.05) * 1.6, clack(420 + 90 * (k % 2), 0.35)), 0.68 + 0.125 * k) for k in range(7)])
    burp = grunt(0.42, 120, 68, 480) * 1.7
    return reverb(mixdown(sprout, at(snap, 0.53), chew, at(burp, 1.52)), 0.9, 0.16, 6000)


def tsunami():
    # The swell comes in (0 - 0.7 s), breaks over the body (0.74 s) and runs out.
    d = 0.8
    t = t_(d)
    swell = lp(noise(d), 250 + 1700 * (t / d) ** 2, 2) * (t / d) ** 1.3 * 1.8
    dc = 1.9
    tc = t_(dc)
    crash = mixdown(thump(0.7, 100, 36, 0.5), lp(noise(dc), 500 + 5500 * np.exp(-tc * 2.4), 2) * env(dc, 0.004, 1.4) * 1.7)
    drops = mixdown(*[at(sine(700 + 900 * RNG.random() + 1500 * t_(0.05), 0.05) * env(0.05, 0.002, 0.04) * 0.22, 1.0 + 1.1 * RNG.random()) for _ in range(16)])
    return reverb(mixdown(swell, at(crash, 0.74), drops), 1.5, 0.26, 6500)


def combo():
    # Three quick cuts (0.04, 0.19, 0.34 s), a breath, the big one (0.62 s).
    cuts = mixdown(*[at(mixdown(swish(0.15, 5000 + 900 * k, 900) * 1.1, at(crack(0.02, 3200) * 0.7, 0.05), at(blip(523 * 1.19 ** k, 0.05, 0.22), 0.05)), 0.04 + 0.15 * k) for k in range(3)])
    ring = mixdown(*[bell(f, 1.1, 1.3) * 0.22 for f in (1760, 2637, 3951)])
    big = mixdown(swish(0.3, 8000, 400) * 1.5, crack(0.05, 2200) * 1.3, thump(0.5, 120, 40, 0.3), ring)
    return reverb(mixdown(cuts, at(big, 0.6)), 1.3, 0.24, 8000)


def bonk():
    # The hammer swings (0.28 s) and lands (0.38 s) with a hollow wooden bonk; little birds after it.
    d = 0.4
    wood = mixdown(sine(330 * np.exp(-t_(d) * 5) + 190, d) * env(d, 0.001, 0.22), sine(905, d) * env(d, 0.001, 0.07) * 0.5)
    hit = mixdown(wood * 1.3, thump(0.4, 130, 45, 0.25) * 0.8, clack(600, 0.8))
    spring = sine(260 + 90 * np.sin(2 * np.pi * 13 * t_(0.5)), 0.5) * env(0.5, 0.01, 0.4) * 0.22
    birds = mixdown(*[at(sine(2300 + 900 * np.sin(np.pi * t_(0.08) / 0.08) + 250 * (k % 2), 0.08) * env(0.08, 0.008, 0.07) * 0.24, 1.02 + 0.13 * k) for k in range(8)])
    return reverb(mixdown(at(swish(0.16, 700, 2600) * 0.7, 0.24), at(hit, 0.38), at(spring, 0.5), birds), 0.9, 0.16, 8000)


def zapped():
    # The cloud grumbles in, the bolt buzzes (0.32 - 1.0 s), then the last strike blows up (1.0 s).
    grumble = lp(noise(0.5), 170, 2) * env(0.5, 0.12, 0.4) * 2
    d = 0.68
    t = t_(d)
    gate = np.where((t * 15) % 1 < 0.62, 1.0, 0.3)
    buzz = mixdown(drive(saw(98, d) + square(147, d) * 0.5, 2.0) * 0.4, hp(noise(d), 2600) * 0.45) * gate * env(d, 0.002, None, release=0.05)
    blast = mixdown(crack(0.08, 1500) * 1.3, thump(0.6, 100, 36, 0.4) * 1.2, lp(noise(0.7), 900, 2) * env(0.7, 0.003, 0.5) * 1.1)
    return reverb(mixdown(grumble, at(mixdown(crack(0.07, 1200) * 1.4, thump(0.4, 110, 45, 0.25) * 0.8), 0.32), at(buzz, 0.32), at(blast, 1.0)), 1.1, 0.22, 8000)


def abducted():
    # The saucer warbles in, its beam pulls the body up (0.32 - 1.35 s), a cow drops out (1.45 s), lands and moos; off it goes.
    d = 1.75
    t = t_(d)
    hum = sine(330 + 70 * np.sin(2 * np.pi * 7 * t), d) * env(d, 0.15, None, release=0.2) * 0.22
    db = 1.03
    tb = t_(db)
    beam = lp(square(240 * (3.4 ** (tb / db)) * (1 + 0.05 * np.sin(2 * np.pi * 15 * tb)), db), 3500) * env(db, 0.05, None, release=0.08) * 0.2
    drop = slide(900, 260, 0.45, 0.16)
    dm = 0.75
    tm = t_(dm)
    f = (150 + 45 * np.sin(np.pi * np.clip(tm / dm, 0, 1))) * (1 + 0.012 * np.sin(2 * np.pi * 6 * tm))
    moo = mixdown(lp(saw(f, dm), 480 + 500 * np.sin(np.pi * tm / dm), 2), bandpass(saw(f, dm), 850, 3) * 0.4) * env(dm, 0.09, None, release=0.25)
    away = sine(420 * (5 ** (t_(0.4) / 0.4)), 0.4) * env(0.4, 0.02, 0.35) * 0.2
    return reverb(mixdown(hum, at(beam, 0.32), at(blip(1319, 0.08, 0.3), 1.35), at(drop, 1.47), at(away, 1.75), at(thump(0.25, 120, 55, 0.12), 1.97),
                          at(moo * 1.2, 2.02)), 1.1, 0.2, 7000)


def highscore():
    # Four shots (0.14, 0.27, 0.40, 0.53 s), the explosion (0.66 s), the points jingle (1.04 s), the ship flies off (1.35 s).
    shots = mixdown(*[at(slide(1900, 320, 0.11, 0.34), 0.14 + 0.13 * k) for k in range(4)])
    boom = mixdown(crush(lp(noise(0.8), 2400 * np.exp(-t_(0.8) * 3) + 200) * env(0.8, 0.001, 0.6), 12, 14) * 1.5, thump(0.5, 120, 38, 0.35))
    jingle = mixdown(*[at(blip(f, 0.07 if k < 5 else 0.3, 0.36), 0.07 * k) for k, f in enumerate([659, 784, 1319, 1047, 1175, 1568])])
    return reverb(mixdown(shots, at(boom, 0.66), at(jingle, 1.04), at(slide(300, 1500, 0.5, 0.13), 1.38)), 0.9, 0.15, 8500)


def ascended():
    # The light comes down, a harp runs up and a soft choir holds while the soul rises (0.2 - 2.3 s).
    shine = mixdown(*[at(bell(f, 0.9, 1.2) * 0.16, 0.02 * k) for k, f in enumerate([2093, 3136, 4186])])
    scale = [523, 659, 784, 988, 1047, 1319, 1568, 1976, 2093, 2637]
    harp = mixdown(*[at(bell(f, 1.0, 1.0) * 0.3, 0.22 + 0.085 * k) for k, f in enumerate(scale)])
    d = 2.1
    t = t_(d)
    choir = np.zeros(len(t))
    for f in (262, 330, 392, 523):
        for det in (0.995, 1.004):
            v = saw(f * det * (1 + 0.006 * np.sin(2 * np.pi * 5.2 * t + f)), d)
            choir = choir + bandpass(v, 800, 1.8) * 0.12 + bandpass(v, 1150, 3) * 0.06
    choir = choir * env(d, 0.45, None, release=0.8)
    return reverb(mixdown(shine, harp, at(choir, 0.2)), 2.4, 0.4, 7000)


def samurai():
    # Three cuts (0.05, 0.20, 0.35 s), the petals burst (0.5 s), the blade gleams (0.72 s).
    cuts = mixdown(*[at(mixdown(swish(0.13, 9000, 1400) * 1.3, crack(0.02, 3500) * 0.6, bell(2900 + 420 * k, 0.8, 1.8) * 0.28), 0.05 + 0.15 * k) for k in range(3)])
    burst = mixdown(thump(0.4, 130, 50, 0.22) * 0.8, bandpass(noise(0.9), 2600, 1.1) * env(0.9, 0.008, 0.7) * 0.7)
    gleam = mixdown(*[bell(f, 1.0, 1.4) * 0.22 for f in (2637, 3951, 5274)])
    koto = mixdown(*[at(bell(f, 0.7, 0.9) * 0.3, 0.09 * k) for k, f in enumerate([880, 1047, 1319, 1397, 1760])])
    return reverb(mixdown(cuts, at(burst, 0.5), at(gleam, 0.72), at(koto, 0.95)), 1.6, 0.3, 8500)


def sevens():
    # The lever (0.22 s), the reels rattle and stop (0.70, 0.92, 1.14 s), then the win bell, a fanfare and the coins (1.2 s on).
    lever = mixdown(clack(420, 0.9), at(clack(700, 0.6), 0.08))
    rattle = mixdown(*[at(blip(520 + 130 * (k % 4), 0.022, 0.2), 0.35 + 0.045 * k) for k in range(17)])
    stops = mixdown(*[at(mixdown(clack(520, 0.9), thump(0.12, 150, 70, 0.07) * 0.5, blip(784 * 1.19 ** k, 0.09, 0.4)), 0.7 + 0.22 * k) for k in range(3)])
    win = mixdown(*[at(blip(f, 0.08 if k < 7 else 0.35, 0.36), 0.08 * k) for k, f in enumerate([1047, 1319, 1568, 1047, 1319, 1568, 2093, 2637])])
    ringer = mixdown(*[at(bell(2350, 0.12, 1.5) * 0.18, 0.05 * k) for k in range(20)])
    coins = mixdown(*[at(bell(3300 + 2600 * RNG.random(), 0.16, 1.8) * (0.12 + 0.2 * RNG.random()), 0.3 + 1.1 * RNG.random()) for _ in range(46)])
    return reverb(mixdown(at(lever, 0.22), rattle, stops, at(mixdown(win, ringer, coins), 1.2)), 1.0, 0.18, 9000)


def splash(d=0.7, bright=2600):
    t = t_(d)
    return mixdown(lp(noise(d), bright * np.exp(-t * 4) + 300, 2) * env(d, 0.006, d * 0.7) * 1.5, thump(0.3, 100, 45, 0.16) * 0.6)


def shark():
    # Two notes everybody knows the feel of, squeezed into the leap; the jaws snap (0.42 s), it shakes, it dives (0.94 s).
    leap = mixdown(splash(0.5, 3200), at(grunt(0.3, 95, 170, 500) * 0.8, 0.06))
    snap = mixdown(crack(0.05, 1500) * 1.5, clack(380, 1.3), thump(0.45, 150, 42, 0.28) * 1.2)
    shakes = mixdown(*[at(mixdown(grunt(0.09, 120, 80, 420) * 0.6, crack(0.02, 2500) * 0.3), 0.5 + 0.1 * k) for k in range(3)])
    return reverb(mixdown(leap, at(snap, 0.42), shakes, at(splash(0.8, 2400) * 1.1, 0.94)), 1.1, 0.2, 8000)


def swordrain():
    # Seven swords (0.12 s, then every 0.075 s), the giant one (0.80 s).
    small = mixdown(*[at(mixdown(crack(0.025, 2600) * 0.7, clack(620, 0.4), bell(2100 + 260 * (k * 3 % 5), 0.4, 1.9) * 0.22), 0.12 + 0.075 * k) for k in range(7)])
    big = mixdown(thump(0.8, 120, 34, 0.5) * 1.3, crack(0.07, 1300) * 1.2, *[bell(f, 1.3, 1.5) * 0.24 for f in (660, 1245, 1980, 3140)])
    return reverb(mixdown(small, at(swish(0.2, 6000, 700), 0.62), at(big, 0.8)), 1.4, 0.26, 8000)


def volcano():
    # The ground growls, the top blows off (0.4 s), lava spits and hisses.
    growl = lp(noise(0.5), 150, 2) * env(0.5, 0.08, 0.45) * 3.2
    blow = crush(explosion(1.7, 0.7), 5, 26)
    spits = mixdown(*[at(mixdown(thump(0.16, 210, 80, 0.09) * 0.45, crack(0.03, 1600) * 0.3), 0.6 + 0.08 * k + 0.03 * RNG.random()) for k in range(15)])
    hiss = bandpass(noise(1.5), 3200, 0.9) * env(1.5, 0.3, 1.0) * 0.22
    return reverb(mixdown(growl, at(blow, 0.4), spits, at(hiss, 0.7)), 1.2, 0.2, 7000)


def kraken():
    # Four arms break out (0 - 0.16 s), a groan from the deep, they slam down (0.86 s) and slip away.
    out = mixdown(*[at(splash(0.35, 1900) * 0.7, 0.05 * k) for k in range(4)])
    groan = mixdown(grunt(0.65, 62, 88, 330) * 1.2, sine(48, 0.65) * env(0.65, 0.1, 0.5) * 0.5)
    slam = mixdown(thump(0.8, 115, 34, 0.45) * 1.4, crack(0.06, 900), splash(0.7, 2600) * 0.9)
    slurp = mixdown(*[at(bandpass(noise(0.12), 500 + 160 * k, 4) * env(0.12, 0.02, 0.09) * 1.1, 0.07 * k) for k in range(5)])
    return reverb(mixdown(out, at(groan, 0.15), at(swish(0.16, 900, 260), 0.72), at(slam, 0.86), at(slurp, 1.38)), 1.5, 0.28, 6500)


def fireworks():
    # Four rockets (0, 0.2, 0.4, 0.95 s) whistle for 0.36 s and burst; the last one is the big one and crackles.
    def one(big):
        whistle = mixdown(slide(700, 2300, 0.34, 0.12), bandpass(noise(0.34), 3000, 2) * env(0.34, 0.05, 0.3) * 0.25)
        bang = mixdown(thump(0.5 * big, 140, 42, 0.26 * big), crack(0.06, 1700) * 1.1, lp(noise(0.5), 1500) * env(0.5, 0.002, 0.3) * 0.7)
        return mixdown(whistle, at(crush(bang, 3, 30) * big * 0.85, 0.36))
    crackle = mixdown(*[at(crack(0.015, 3500) * (0.25 + 0.5 * RNG.random()), 0.7 * RNG.random()) for _ in range(34)])
    return reverb(mixdown(*[at(one(1.0), 0.2 * k) for k in range(3)], at(one(1.45), 0.95), at(crackle, 1.45)), 1.5, 0.26, 8500)


SOUNDS = {"shatter": shatter, "orbital": orbital, "blackhole": blackhole, "phoenix": phoenix, "reaper": reaper,
          "glitch": glitch, "supernova": supernova, "frostbite": frostbite, "meteor": meteor, "tornado": tornado,
          "grave": grave, "thunder": thunder, "shadow": shadow, "katana": katana, "jackpot": jackpot,
          "voxelbreak": voxelbreak, "lineclear": lineclear, "cuberocket": cuberocket, "gg": gg, "vortex": vortex,
          "nuke": nuke, "hellfire": hellfire, "maneater": maneater, "tsunami": tsunami, "combo": combo, "bonk": bonk,
          "zapped": zapped, "abducted": abducted, "highscore": highscore, "ascended": ascended,
          "samurai": samurai, "sevens": sevens, "shark": shark, "swordrain": swordrain, "volcano": volcano, "kraken": kraken, "fireworks": fireworks}


def write_mp3(ogg, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(ogg), "-c:a", "libmp3lame", "-q:a", "4", str(path)], check=True)


def write_wav(ogg, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(ogg), "-ac", "1", "-ar", "44100", "-c:a", "pcm_s16le", str(path)], check=True)


def main():
    names = [a for a in sys.argv[1:] if not a.startswith("--")] or list(SOUNDS)
    entries = {}
    for name in names:
        x = E.loudness(SOUNDS[name](), target=0.24)
        ogg = OUT / f"{name}.ogg"
        E.write_ogg(x, ogg)
        write_mp3(ogg, SITE / f"{name}.mp3")
        write_wav(ogg, LAUNCHER / f"{name}.wav")
        entries[f"killfx.{name}"] = {"sounds": [{"name": f"velo-client:killfx/{name}"}]}
        print(f"{name:10s} {len(x) / SR:5.2f}s  {ogg.stat().st_size // 1024} KB")
    E.update_sounds_json(entries)


if __name__ == "__main__":
    main()

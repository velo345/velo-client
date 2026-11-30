#!/usr/bin/env python3
"""The small foley sounds of the dances: shoes on a hard floor, cloth, finger snaps, claps, soft body hits.

No music and nothing melodic - they sit under the dance the way real footsteps and sleeves would, quiet, short and low
in the highs so they never tire. Every sound comes in three slightly different takes (the game picks one at random), each
a little different in pitch, timing and noise, so a repeated step never sounds machine-made.

    python3 tools/cosmetics/emotes/dance_sounds.py [name ...]

Writes assets/velo-client/sounds/emote/<name>_<1..3>.ogg and the sounds.json entries "velo-client:emote.<name>"
(emote.d_tap, emote.d_stomp, ...).
"""
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_sounds as ms  # noqa: E402
from make_sounds import SR, bandpass, env, hp, lp, mixdown, noise, reverb, sine  # noqa: E402

TARGET = 0.085   # RMS of the loudest 300 ms: well under the old sounds (0.2)
PEAK = 0.55


def jitter(rng, amount):
    return 1.0 + rng.uniform(-amount, amount)


def d_tap(rng):
    """A sneaker tap: a click, the floor's body, a short knock from the shoe."""
    p = jitter(rng, 0.07)
    click = hp(noise(0.014), 2200) * env(0.014, 0.0004, 0.005, release=0.002) * 0.55
    n = int(0.09 * SR)
    sweep = np.linspace(230 * p, 150 * p, n)
    body = sine(sweep, 0.09) * env(0.09, 0.0008, 0.05, release=0.01) * 0.75
    scuff = lp(noise(0.05), 1500 * p, 1) * env(0.05, 0.001, 0.022, release=0.004) * 0.42
    return reverb(mixdown(click, body, scuff), 0.18, 0.12, 4200)


def d_stomp(rng):
    """A planted foot: a low thump with the floor's knock on top, and a little dust under it."""
    p = jitter(rng, 0.06)
    n = int(0.22 * SR)
    thump = sine(np.linspace(105 * p, 52 * p, n), 0.22) * env(0.22, 0.001, 0.11, release=0.02) * 0.95
    knock = sine(np.linspace(320 * p, 170 * p, int(0.06 * SR)), 0.06) * env(0.06, 0.0006, 0.03, release=0.01) * 0.45
    crack = hp(noise(0.02), 1800) * env(0.02, 0.0004, 0.007, release=0.003) * 0.4
    dust = lp(noise(0.14), 2400 * p, 1) * env(0.14, 0.004, 0.07, release=0.03) * 0.30
    return reverb(mixdown(thump, knock, crack, dust), 0.35, 0.16, 3500)


def d_swish(rng):
    """Cloth on an arm swing: filtered air with a sweep and a soft hump, nothing sharp."""
    p = jitter(rng, 0.10)
    d = 0.30 * jitter(rng, 0.08)
    n = int(d * SR)
    sweep = np.concatenate([np.linspace(650 * p, 1900 * p, n // 2), np.linspace(1900 * p, 1050 * p, n - n // 2)])
    body = bandpass(noise(d), sweep, 1.6) * env(d, 0.09, 0.14, release=0.12)
    air = hp(lp(noise(d), 5200, 1), 2600) * env(d, 0.11, 0.12, release=0.12) * 0.20
    return mixdown(body * 0.9, air)


def d_swish_long(rng):
    p = jitter(rng, 0.08)
    d = 0.55 * jitter(rng, 0.06)
    n = int(d * SR)
    sweep = np.concatenate([np.linspace(500 * p, 1500 * p, n // 2), np.linspace(1500 * p, 700 * p, n - n // 2)])
    return bandpass(noise(d), sweep, 1.4) * env(d, 0.18, 0.25, release=0.22) * 0.95


def d_whoosh(rng):
    """A fast pass through the air: sharper than the cloth, with a rising edge."""
    p = jitter(rng, 0.08)
    d = 0.26
    n = int(d * SR)
    sweep = np.linspace(380 * p, 3600 * p, n)
    return bandpass(noise(d), sweep, 1.2) * env(d, 0.12, 0.10, release=0.07) * 0.95


def d_snap(rng):
    """A finger snap: the dry crack of the finger on the palm and the palm's short hollow answer."""
    p = jitter(rng, 0.06)
    crack = bandpass(noise(0.045), 3300 * p, 2.4) * env(0.045, 0.0004, 0.016, release=0.004)
    hollow = sine(1750 * p, 0.07) * env(0.07, 0.0006, 0.03, release=0.01) * 0.30
    thump = sine(np.linspace(260 * p, 190 * p, int(0.03 * SR)), 0.03) * env(0.03, 0.0005, 0.014, release=0.004) * 0.35
    return reverb(mixdown(crack * 1.1, hollow, thump), 0.22, 0.10, 5200)


def d_clap(rng):
    """Two flat hands: three bursts a few ms apart and a short tail."""
    p = jitter(rng, 0.07)
    out = np.zeros(int(0.30 * SR))
    for k, off in enumerate((0.0, 0.0045, 0.0105)):
        burst = bandpass(noise(0.04), 1500 * p * (1 + 0.1 * k), 1.3) * env(0.04, 0.0004, 0.018, release=0.004) * (0.7 + 0.15 * k)
        s = int(off * SR)
        out[s:s + len(burst)] += burst
    tail = lp(noise(0.20), 2200, 1) * env(0.20, 0.004, 0.09, release=0.05) * 0.14
    out[:len(tail)] += tail
    return reverb(out, 0.30, 0.14, 4500)


def d_pat(rng):
    """A hand patting a shoulder or a hip: cloth and a soft knock."""
    p = jitter(rng, 0.08)
    cloth = lp(noise(0.06), 1100 * p, 1) * env(0.06, 0.002, 0.026, release=0.006) * 0.8
    knock = sine(np.linspace(190 * p, 120 * p, int(0.05 * SR)), 0.05) * env(0.05, 0.001, 0.024, release=0.008) * 0.65
    return mixdown(cloth, knock)


def d_thump(rng):
    """A soft low body pulse (hips, shoulders): felt more than heard."""
    p = jitter(rng, 0.05)
    n = int(0.28 * SR)
    pulse = sine(np.linspace(78 * p, 46 * p, n), 0.28) * env(0.28, 0.004, 0.14, release=0.04)
    return lp(pulse + 0.18 * sine(np.linspace(156 * p, 92 * p, n), 0.28) * env(0.28, 0.003, 0.08, release=0.04), 420, 1)


def d_land(rng):
    """Landing from a hop: both feet, a bit of dust, a short rattle of the sleeves."""
    first = d_stomp(rng) * 0.95
    second = np.concatenate([np.zeros(int(0.045 * SR)), d_tap(rng) * 0.7])
    cloth = np.concatenate([np.zeros(int(0.03 * SR)), lp(bandpass(noise(0.16), 1300, 1.5), 3000, 1) * env(0.16, 0.02, 0.07, release=0.06) * 0.35])
    return mixdown(first, second, cloth)


def d_slide(rng):
    """A shoe sliding across the floor: a soft grainy hiss that fades."""
    p = jitter(rng, 0.08)
    d = 0.17
    grain = 0.75 + 0.25 * np.sin(2 * np.pi * 85 * np.arange(int(d * SR)) / SR)
    return bandpass(noise(d), np.linspace(1700 * p, 1100 * p, int(d * SR)), 1.1) * grain * env(d, 0.03, 0.08, release=0.07) * 0.9


SOUNDS = {"d_tap": d_tap, "d_stomp": d_stomp, "d_swish": d_swish, "d_swish_long": d_swish_long, "d_whoosh": d_whoosh, "d_snap": d_snap,
          "d_clap": d_clap, "d_pat": d_pat, "d_thump": d_thump, "d_land": d_land, "d_slide": d_slide}
TAKES = 3
# the top end is rolled off per sound: filtered noise has more treble than it looks, and treble is what tires
SOFTEN = {"d_tap": 4800, "d_stomp": 3200, "d_swish": 3300, "d_swish_long": 3000, "d_whoosh": 3800, "d_snap": 6200, "d_clap": 4800,
          "d_pat": 3200, "d_land": 3600, "d_slide": 3000}


def main():
    names = [a for a in sys.argv[1:] if not a.startswith("--")] or list(SOUNDS)
    entries = {}
    for name in names:
        files = []
        for take in range(1, TAKES + 1):
            rng = np.random.default_rng(1000 * (list(SOUNDS).index(name) + 1) + take)
            ms.RNG = rng   # the noise() helper reads this: every take gets its own noise
            x = SOUNDS[name](rng)
            if name in SOFTEN:
                x = lp(x, SOFTEN[name], 2)
            x = ms.loudness(x, target=TARGET, peak=PEAK)
            ms.write_ogg(x, ms.OUT / f"{name}_{take}.ogg")
            files.append({"name": f"velo-client:emote/{name}_{take}"})
        entries[f"emote.{name}"] = {"sounds": files}
        print(f"{name:13s} {len(x) / SR:5.2f}s x{TAKES}")
    ms.update_sounds_json(entries)


if __name__ == "__main__":
    main()

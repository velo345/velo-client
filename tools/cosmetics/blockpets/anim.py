"""How block pets move: one animator for all of them, driven by which bones a pet has (body, head, tail, earR/L,
legFR/FL/BR/BL, wingR/L, antR/L, gillR/L, crest, prop) and a few numbers in its <id>.pet.json (gait, leg, flap...).

It makes the eight clips the game's PetBrain plays: the loops idle and move (in the pet's own frame) and the scenes
special, kill, hit, perch, sleep and wake (in the player's frame, reel pixels: the player stands at 0, 0, 0 and faces +z).
Loops repeat after their length minus the brain's 0.5 s seam, so everything in them is periodic in that time.

Bone turns are (pitch, yaw, roll) in degrees: pitch + nods down, yaw + turns the front to the pet's +x side, roll + lifts
its +x side."""
import math

FPS = 30
SEAM = 0.5
IDLE_T, MOVE_T = 5.5, 1.5
LENGTH = {"idle": IDLE_T + SEAM, "move": MOVE_T + SEAM, "special": 4.5, "kill": 3.5, "hit": 3.5, "perch": 5.0, "sleep": 5.0, "wake": 3.5}


def sw(t, period, phase=0.0):
    return math.sin(2 * math.pi * (t / period + phase))


def clamp(x, lo=0.0, hi=1.0):
    return max(lo, min(hi, x))


def ease(x):
    x = clamp(x)
    return x * x * (3 - 2 * x)


def bump(t, t0, t1):
    """0 outside t0..t1, a smooth hill inside."""
    return math.sin(math.pi * clamp((t - t0) / (t1 - t0))) ** 2 if t0 < t < t1 else 0.0


def env(t, t0, t1, edge=0.25):
    """1 between t0 and t1 with soft edges."""
    return ease((t - t0) / edge) * ease((t1 - t) / edge)


class Pose(dict):
    def add(self, bone, r=(0, 0, 0), t=(0, 0, 0), s=(1, 1, 1)):
        cur = self.get(bone, ((0, 0, 0), (0, 0, 0), (1, 1, 1)))
        self[bone] = (tuple(a + b for a, b in zip(cur[0], r)), tuple(a + b for a, b in zip(cur[1], t)), tuple(a * b for a, b in zip(cur[2], s)))
        return self

    def mix(self, other, w):
        out = Pose()
        for bone in set(self) | set(other):
            a = self.get(bone, ((0, 0, 0), (0, 0, 0), (1, 1, 1)))
            b = other.get(bone, ((0, 0, 0), (0, 0, 0), (1, 1, 1)))
            out[bone] = tuple(tuple(x + (y - x) * w for x, y in zip(a[k], b[k])) for k in range(3))
        return out

    def scaled(self, w):
        return Pose().mix(self, w)


class Animator:
    def __init__(self, meta, bones):
        self.m = meta
        self.bones = set(bones)
        self.fly = meta["kind"] != "walk"
        self.gait = meta.get("gait", "fly" if self.fly else "walk")
        self.leg = meta.get("leg", 3.0)
        self.F = tuple(meta["follow"])
        self.P = tuple(meta["perch"])
        self.yaw0 = 11.0   # the brain turns a waiting pet 0.2 rad off your facing

    # ---- layers
    def life(self, t, T, k=1.0):
        """Breathing, a slow look round, the tail, ears and feelers: what keeps a standing pet alive."""
        p = Pose()
        b = sw(t, T / 2)
        p.add("body", s=(1 + 0.012 * b * k, 1 + 0.028 * b * k, 1 + 0.012 * b * k))
        p.add("head", r=(2.5 * sw(t, T / 2, 0.1) * k, 7 * sw(t, T) * k, 3 * sw(t, T, 0.3) * k))
        wag = self.m.get("wag", 16)
        p.add("tail", r=(2 * sw(t, T / 2), wag * sw(t, T / 5) * k, 0))
        p.add("tail2", r=(0, wag * 0.8 * sw(t, T / 5, -0.18) * k, 0))
        u = (t % T) / T
        flick = bump(u, 0.36, 0.41) - bump(u, 0.42, 0.46) * 0.5
        p.add("earR", r=(0, 0, -10 * flick * k + 1.5 * sw(t, T / 3)))
        p.add("earL", r=(0, 0, 14 * bump(u, 0.65, 0.71) * k - 1.5 * sw(t, T / 3)))
        p.add("antR", r=(6 * sw(t, T / 3), 0, -5 * sw(t, T / 2)))
        p.add("antL", r=(6 * sw(t, T / 3, 0.1), 0, 5 * sw(t, T / 2)))
        p.add("gillR", r=(0, 6 * sw(t, T / 4), -7 * sw(t, T / 3)))
        p.add("gillL", r=(0, -6 * sw(t, T / 4), 7 * sw(t, T / 3)))
        p.add("crest", r=(5 * sw(t, T / 4), 0, 4 * sw(t, T / 6)), s=(1, 1 + 0.06 * sw(t, T / 11), 1))
        return p

    def wings(self, p, t, period, amp, lift=8.0):
        a = lift + amp * sw(t, period)
        p.add("wingR", r=(0, 0, a))
        p.add("wingL", r=(0, 0, -a))
        return a

    def air(self, t, T, flaps, k=1.0):
        """Staying in the air: wing beats (or the rotor), the body riding them, the legs hanging."""
        p = Pose()
        if self.gait == "hover":
            p.add("prop", r=(0, 360.0 * self.m.get("rps", 4) * t, 0))
            p.add("pet", t=(0, 0.7 * sw(t, T / 2) * k, 0), r=(1.5 * sw(t, T / 2, 0.2), 0, 1.5 * sw(t, T)))
        else:
            period = T / flaps
            self.wings(p, t, period, self.m.get("flap", 34))
            p.add("pet", t=(0, 0.55 * sw(t, period, -0.2) + 0.5 * sw(t, T / 2) * k, 0))
            p.add("tail", r=(4 * sw(t, period, -0.3), 0, 0))
        for leg in ("legFR", "legFL", "legBR", "legBL"):
            p.add(leg, r=(14 + 5 * sw(t, T / 2, 0.1 if "F" in leg else 0.3), 0, 0))
        return p

    def folded(self):
        """Wings at rest."""
        p = Pose()
        f = self.m.get("fold", -58)
        p.add("wingR", r=(0, 0, f))
        p.add("wingL", r=(0, 0, -f))
        return p

    def loaf(self):
        """Sitting: the legs tucked under, the body down on them."""
        p = Pose()
        k = 0.35
        for leg in ("legFR", "legFL", "legBR", "legBL"):
            p.add(leg, s=(1.08, k, 1.08))
        p.add("pet", t=(0, -self.leg * (1 - k), 0))
        if self.fly:
            for bone, r in self.folded().items():
                p.add(bone, *r)
        return p

    def asleep(self, t):
        p = self.loaf()
        b = sw(t, 3.0)
        p.add("body", s=(1 + 0.015 * b, 1 + 0.045 * b, 1 + 0.015 * b))
        p.add("head", r=(self.m.get("nod", 20) + 1.5 * b, 0, 7), t=(0, -0.3, 0))
        p.add("earR", r=(0, 0, -16))
        p.add("earL", r=(0, 0, 16))
        p.add("tail", r=(0, 42, 0))
        p.add("tail2", r=(0, 38, 0))
        p.add("antR", r=(25, 0, -12))
        p.add("antL", r=(25, 0, 12))
        p.add("crest", s=(1, 0.8, 1), r=(14, 0, 0))
        p.add("gillR", r=(0, 0, -10))
        p.add("gillL", r=(0, 0, 10))
        return p

    def sitting(self, t, T=2.1):
        p = self.loaf()
        for bone, r in self.life(t, T, 0.7).items():
            p.add(bone, *r)
        return p

    def standing(self, t, T):
        p = self.life(t, T)
        if self.fly:
            for bone, r in self.air(t, T, self.flaps(11)).items():
                p.add(bone, *r)
        return p

    def flaps(self, base):
        return base * 3 if self.m.get("buzz") else base

    # ---- loops
    def idle(self, t):
        T = IDLE_T
        p = self.life(t, T)
        if self.fly:
            for bone, r in self.air(t, T, self.flaps(11)).items():
                p.add(bone, *r)
        if self.m.get("idlehop"):   # a little hop on the spot now and then
            for t0 in (2.6, 2.95):
                h = bump(t % T, t0, t0 + 0.35)
                p.add("pet", t=(0, self.m["idlehop"] * h, 0))
                p.add("earR", r=(0, 0, 12 * h)).add("earL", r=(0, 0, -12 * h))
                p.add("antR", r=(-14 * h, 0, 0)).add("antL", r=(-14 * h, 0, 0))
        blink = any(a <= t % T < a + 0.13 for a in (1.4, 3.9, 4.15))
        return (0, 0, 0), (0, 0, 0), p, blink

    def move(self, t):
        T = MOVE_T
        p = Pose()
        g = self.gait
        if g in ("walk", "crawl", "waddle"):
            steps = self.m.get("steps", 3)
            ts = T / steps
            a = self.m.get("stride", 34)
            s = sw(t, ts)
            p.add("legFR", r=(a * s, 0, 0)).add("legBL", r=(a * s, 0, 0))
            p.add("legFL", r=(-a * s, 0, 0)).add("legBR", r=(-a * s, 0, 0))
            p.add("pet", t=(0, 0.32 * abs(sw(t, ts, 0.12)), 0))
            p.add("body", r=(0, 0, 2.2 * s))
            p.add("head", r=(-3 + 2 * sw(t, ts / 2, 0.2), -1.5 * s, -2 * s))
            p.add("tail", r=(-14, 9 * sw(t, ts, -0.2), 0)).add("tail2", r=(-6, 9 * sw(t, ts, -0.4), 0))
            p.add("earR", r=(-13, 0, -4)).add("earL", r=(-13, 0, 4))
            p.add("antR", r=(-18, 0, 0)).add("antL", r=(-18, 0, 0))
            p.add("gillR", r=(0, -16 + 5 * s, 0)).add("gillL", r=(0, 16 + 5 * s, 0))
            if g == "crawl":
                p.add("body", r=(0, 6 * s, 0))
                p.add("head", r=(0, -8 * s, 0))
                p.add("tail", r=(10, -20 * sw(t, ts, -0.15), 0)).add("tail2", r=(4, -22 * sw(t, ts, -0.32), 0))
            if g == "waddle":
                p.add("pet", r=(0, 0, 5 * s))
                p.add("head", r=(0, 0, -4 * s))
        elif g == "hop":
            hops = self.m.get("hops", 3)
            th = T / hops
            u = (t / th) % 1.0
            airborne = 0.68
            h = math.sin(math.pi * u / airborne) if u < airborne else 0.0
            land = bump(u, airborne, 1.0)
            x = min(u, airborne) / airborne
            p.add("pet", t=(0, self.m.get("hop", 3.2) * h, 0), r=(-15 * math.cos(math.pi * x) * math.sin(math.pi * x) ** 0.6, 0, 0))
            p.add("body", s=(1 + 0.06 * land, 1 - 0.13 * land + 0.05 * h, 1 + 0.06 * land))
            p.add("legBR", r=(52 * h, 0, 0)).add("legBL", r=(52 * h, 0, 0))
            p.add("legFR", r=(-34 * h, 0, 0)).add("legFL", r=(-34 * h, 0, 0))
            lag = math.sin(math.pi * clamp((u - 0.12) / airborne)) if u > 0.12 else 0.0
            p.add("earR", r=(-30 * lag - 4, 0, -5)).add("earL", r=(-30 * lag - 4, 0, 5))
            p.add("head", r=(-6 * h + 5 * land, 0, 0))
            p.add("tail", r=(-18 * h, 0, 0))
        elif g == "hover":
            p.add("prop", r=(0, 360.0 * self.m.get("rps_move", 6) * t, 0))
            p.add("pet", r=(13 + 1.5 * sw(t, T / 3), 0, 2.5 * sw(t, T)), t=(0, 0.4 * sw(t, T / 3), 0))
            p.add("antR", r=(-20, 0, 0)).add("antL", r=(-20, 0, 0))
        else:
            period = T / self.flaps(6)
            self.wings(p, t, period, self.m.get("flap", 34) * 1.25, 4)
            p.add("pet", r=(self.m.get("lean", 16), 0, 0), t=(0, 0.6 * sw(t, period, -0.2), 0))
            p.add("head", r=(-self.m.get("lean", 16) * 0.7, 0, 0))
            for leg in ("legFR", "legFL", "legBR", "legBL"):
                p.add(leg, r=(48, 0, 0))
            p.add("tail", r=(-8 + 5 * sw(t, period, -0.3), 6 * sw(t, T / 3), 0)).add("tail2", r=(-4, 8 * sw(t, T / 3, -0.2), 0))
            p.add("earR", r=(-14, 0, -4)).add("earL", r=(-14, 0, 4))
            p.add("antR", r=(-22, 0, 0)).add("antL", r=(-22, 0, 0))
            p.add("crest", r=(-18, 0, 0), s=(1, 1 + 0.08 * sw(t, T / 6), 1))
        return (0, 0, 0), (0, 0, 0), p, False

    # ---- scenes (player's frame)
    def _at(self, where, dy=0.0):
        return (where[0], where[1] + dy, where[2])

    def special(self, t):
        """Its trick: winds up, jumps and spins once round (flyers: twice, climbing), then wiggles, pleased with itself."""
        p = self.standing(t, 4.5).scaled(0.8) if not self.fly else self.standing(t, 5.5)
        u = clamp((t - 0.45) / (1.5 if self.fly else 1.0))
        jump = (7.5 if not self.fly else 6.0) * math.sin(math.pi * u)
        spin = (720 if self.fly else 360) * ease(u)
        squash = bump(t, 0.1, 0.5) + bump(t, 1.4 if not self.fly else 1.9, 1.8 if not self.fly else 2.3)
        p.add("body", s=(1 + 0.07 * squash, 1 - 0.15 * squash, 1 + 0.07 * squash))
        w = env(t, 2.1 if not self.fly else 2.5, 3.9, 0.35)
        p.add("body", r=(0, 0, 9 * sw(t, 0.42) * w))
        p.add("head", r=(-8 * w, 0, -6 * sw(t, 0.42) * w))
        p.add("tail", r=(-10 * w, 30 * sw(t, 0.21) * w, 0))
        p.add("earR", r=(0, 0, 8 * w)).add("earL", r=(0, 0, -8 * w))
        p.add("legFR", r=(-40 * math.sin(math.pi * u), 0, 0)).add("legFL", r=(-40 * math.sin(math.pi * u), 0, 0))
        blink = 2.6 < t < 3.6   # happy closed eyes
        return self._at(self.F, jump), (0, self.yaw0 + spin, 0), p, blink

    def kill(self, t):
        """Celebrates: three hops, each higher, a twirl on the last, then a proud wag."""
        p = self.standing(t, 3.5).scaled(0.7) if not self.fly else self.standing(t, 5.5)
        y = 0.0
        yaw = self.yaw0
        for i, (t0, hgt) in enumerate(((0.15, 4.5), (0.85, 5.5), (1.55, 8.0))):
            u = clamp((t - t0) / 0.7)
            if 0 < u < 1:
                y = hgt * math.sin(math.pi * u)
                p.add("body", r=(0, 0, (10 if i % 2 == 0 else -10) * math.sin(math.pi * u)))
                p.add("legFR", r=(-55 * math.sin(math.pi * u), 0, 0)).add("legFL", r=(-55 * math.sin(math.pi * u), 0, 0))
                p.add("earR", r=(0, 0, 10)).add("earL", r=(0, 0, -10))
                p.add("head", r=(-10 * math.sin(math.pi * u), 0, 0))
            if i == 2:
                yaw += 360 * ease(u)
        land = bump(t, 2.25, 2.6)
        p.add("body", s=(1 + 0.07 * land, 1 - 0.14 * land, 1 + 0.07 * land))
        w = env(t, 2.4, 3.3, 0.3)
        p.add("tail", r=(-12 * w, 34 * sw(t, 0.2) * w, 0))
        p.add("head", r=(-9 * w, 0, 5 * sw(t, 0.4) * w))
        return self._at(self.F, y), (0, yaw, 0), p, 2.4 < t < 3.1

    def hit(self, t):
        """You were hit: it jolts, shakes itself, then turns to look at you, worried."""
        p = self.standing(t, 3.5).scaled(0.6) if not self.fly else self.standing(t, 5.5)
        jolt = bump(t, 0.0, 0.45)
        shake = env(t, 0.35, 1.4, 0.25)
        look = env(t, 1.3, 3.1, 0.4)
        p.add("pet", r=(-18 * jolt, 0, 0))
        p.add("head", r=(6 * look, 18 * sw(t, 0.16) * shake, 9 * look))
        p.add("earR", r=(-20 * (jolt + shake * 0.6), 0, -18 * (jolt + look * 0.6)))
        p.add("earL", r=(-20 * (jolt + shake * 0.6), 0, 18 * (jolt + look * 0.6)))
        p.add("tail", r=(18 * (shake + look) * 0.6, 0, 0))
        p.add("body", s=(1, 1 - 0.06 * look, 1))
        to_you = math.degrees(math.atan2(-self.F[0], -self.F[2]))
        d = ((to_you - self.yaw0 + 180) % 360) - 180
        return self._at(self.F, 3.5 * jolt), (0, self.yaw0 + d * look, 0), p, t < 0.5

    def perch(self, t):
        """Hops onto your shoulder and settles there, looking about."""
        u = ease(t / 1.15)
        pos = tuple(a + (b - a) * u for a, b in zip(self.F, self.P))
        p = self.standing(t, 2.1).mix(self.sitting(t), ease((t - 0.5) / 0.8))
        blink = 3.0 <= t < 3.13
        return (pos[0], pos[1] + 5.0 * math.sin(math.pi * u), pos[2]), (0, self.yaw0 * (1 - u), 0), p, blink

    def sleep(self, t):
        w = ease(t / 0.9)
        return self.P, (0, 0, 0), self.sitting(t).mix(self.asleep(t), w), t > 0.45

    def wake(self, t):
        """Wakes on your shoulder: lifts its head, stretches, shakes the sleep off."""
        w = ease((t - 0.2) / 0.7)
        p = self.asleep(t).mix(self.sitting(t), w)
        stretch = bump(t, 0.8, 1.7)
        shake = env(t, 1.7, 2.4, 0.2)
        p.add("body", s=(1 - 0.03 * stretch, 1 + 0.09 * stretch, 1 - 0.03 * stretch))
        p.add("head", r=(-14 * stretch, 0, 13 * sw(t, 0.17) * shake))
        p.add("earR", r=(0, 0, 9 * stretch)).add("earL", r=(0, 0, -9 * stretch))
        blink = t < 0.35 or 0.55 < t < 0.68
        return self.P, (0, 0, 0), p, blink

    def clip(self, name):
        return int(round(LENGTH[name] * FPS)), getattr(self, name)

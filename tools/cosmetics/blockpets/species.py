"""Each block pet's own acting: one class per pet on the shared layers of anim.py, with its own version of every clip
the game plays - idle (waiting beside you), move (following: the game blends it in by speed, a catch-up run is the same
loop played harder), special (its trick, after you stood still a while or on the trick key), kill (celebrating),
hit (you were hurt), perch (onto your shoulder), sleep and wake.

Every scene starts and ends in the waiting pose at the follow spot (or settled on the shoulder), so the game's blends
in and out are clean; movements have a wind-up before and a settle after. Times are seconds into the clip."""
import math

from anim import (BUBBLE, HEART, IDLE_T, LEGS, MOVE_T, NOTE, SMOKE, STAR, Animator, Pose, arc, bump, clamp, ease, env, prog, sw)

TAU = 2 * math.pi
GOLD = (255, 226, 120)
WHITE = (255, 255, 255)


def lerp(a, b, u):
    return tuple(x + (y - x) * u for x, y in zip(a, b))


class Acting(Animator):
    """What the pets share on top of the plain animator: the way to the shoulder, falling asleep there, waking."""
    MID = 5.0             # height of the body's middle (flips turn about it)
    TOP = (0, 11, 3)      # where Zs and hearts come from
    HAUNCH = (0, 2, -2)   # what it sits back on when it rears up

    def __init__(self, meta, bones):
        super().__init__(meta, bones)
        self.mid = self.MID

    def head_top(self):
        return self.TOP

    def rear(self, p, k, angle=36.0):
        """Up on the haunches."""
        return p.about("pet", (-angle * k, 0, 0), self.HAUNCH)

    def circle(self, a, r, way=1):
        """A point a radians round a circle of radius r that starts where the pet stands, heading the way it faces and
        turning to its +x side (way = -1: to the other); its heading there is yaw0 + way * a."""
        return self.ahead(r * math.sin(a), side=way * r * (1 - math.cos(a)))

    def to_shoulder(self, t, t0=0.25, dur=1.0, height=5.0):
        u = ease((t - t0) / dur)
        pos = lerp(self.F, self.P, u)
        return (pos[0], pos[1] + height * math.sin(math.pi * u), pos[2]), self.yaw0 * (1 - u), u

    def perch(self, t):
        """A crouch, the jump up, landing with a little give, then settling down."""
        pos, yaw, u = self.to_shoulder(t)
        p = self.standing(t, 2.0)
        a = arc(t, 0.25, 1.0)
        self.crouch(p, 0.7 * bump(t, 0.0, 0.42))
        self.front(p, -40 * a)
        self.back(p, 35 * a)
        self.ears(p, back=26 * a)
        p = p.mix(self.settled(t), ease((t - 0.95) / 0.6))
        self.squash(p, 0.12 * bump(t, 1.2, 1.55))
        return pos, (0, yaw, 0), p, 3.0 <= t < 3.13

    def sleep(self, t):
        """A yawn, then it sinks into its sleeping pose."""
        yawn = bump(t, 0.15, 0.95)
        p = self.settled(t).mix(self.dozing(t), ease((t - 0.8) / 1.0))
        self.look(p, -20 * yawn)
        self.zzz(t, self.TOP, t0=1.9)
        return self.P, (0, 0, 0), p, t > 1.0 or yawn > 0.5

    def blinks(self, t, *starts, length=0.13):
        return any(a <= t < a + length for a in starts)


# ---------------------------------------------------------------- fox

class Fox(Acting):
    MID, TOP = 6.0, (0, 14, 6)

    def idle(self, t):
        """Looks about, an ear flicks; then the nose goes down and it sniffs along the ground."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        sniff = env(tt, 2.6, 4.2, 0.4)
        p.add("head", r=(24 * sniff + 2.5 * sw(t, 0.25) * sniff, 10 * sw(t, 1.0) * sniff, 0), t=(0, -0.6 * sniff, 0))
        p.add("body", r=(4 * sniff, 0, 0))
        p.add("tail", r=(14 * sniff, 0, 0))
        self.ears(p, back=-8 * sniff)
        p.add("earL", r=(0, 0, 16 * bump(tt, 0.9, 1.12)))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.4, 4.9, 5.15)

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        p.add("head", r=(5, 0, 0), t=(0, -0.3, 0.4))
        p.add("tail", r=(-10 + 6 * sw(t, MOVE_T / 3, 0.3), 0, 0))
        self.ears(p, back=6)
        return pos, rot, p, False

    def special(self, t):
        """The pounce: down on the front paws wiggling its rump, a high leap nose first onto the spot, pins it, looks up
        pleased and hops back."""
        p = self.life(t, 4.5, 0.5)
        c = env(t, 0.15, 1.05, 0.25)
        wig = env(t, 0.45, 1.0, 0.15)
        p.add("pet", r=(13 * c, 0, 0), t=(0, 0.6 * c, 0))
        self.front(p, -32 * c)
        p.add("body", r=(0, 0, 7 * sw(t, 0.18) * wig))
        p.add("tail", r=(30 * c, 22 * sw(t, 0.18) * wig, 0))
        self.ears(p, back=-10 * c)
        u = prog(t, 1.0, 0.65)
        leap = arc(t, 1.0, 0.65)
        p.about("pet", (-30 * math.cos(math.pi * u) * leap ** 0.5, 0, 0), (0, self.mid, 0))
        self.front(p, -50 * leap)
        self.back(p, 40 * leap)
        land = env(t, 1.65, 2.5, 0.12)
        p.add("head", r=(26 * land + 4 * sw(t, 0.14) * land, 0, 0))
        p.add("pet", r=(10 * land, 0, 0), t=(0, 0.5 * land, 0))
        self.front(p, -22 * land)
        p.add("tail", r=(26 * land, 20 * sw(t, 0.22) * land, 0))
        self.squash(p, 0.12 * bump(t, 1.6, 1.9))
        proud = env(t, 2.6, 4.2, 0.3)
        p.add("head", r=(-12 * proud, 0, 6 * sw(t, 0.8) * proud))
        self.wag(p, t, 0.25, 30, lift=8, k=proud)
        d = 6 * ease(u) - 6 * ease(prog(t, 2.75, 0.5))
        y = 8 * leap + arc(t, 2.75, 0.5, 2.5)
        off = self.ahead(d)
        return self.at(self.F, (off[0], y, off[2])), (0, self.yaw0, 0), p, 3.2 < t < 3.9

    def kill(self, t):
        """Zoomies: one fast lap of a small circle, skids to a stop and yips at the sky twice, tail going."""
        p = self.life(t, 3.5, 0.5)
        a = TAU * ease(prog(t, 0.1, 1.5))
        run = env(t, 0.1, 1.6, 0.15)
        self.trot(p, t, 0.2, 48 * run)
        p.add("pet", t=(0, 0.5 * abs(sw(t, 0.2)) * run, 0), r=(0, 0, -12 * run))
        p.add("tail", r=(-25 * run, 0, 0))
        self.ears(p, back=14 * run)
        skid = bump(t, 1.55, 1.95)
        p.add("pet", r=(-9 * skid, 0, 0))
        self.squash(p, 0.08 * skid)
        yip = arc(t, 2.05, 0.4) + arc(t, 2.6, 0.4)
        p.add("head", r=(-32 * yip, 0, 0))
        p.add("pet", t=(0, 1.4 * yip, 0))
        self.front(p, -25 * yip)
        self.wag(p, t, 0.2, 30, lift=10, k=env(t, 1.9, 3.3, 0.25))
        self.hearts(t, 2.1, self.TOP)
        return self.at(self.F, self.circle(a, 5.0)), (0, self.yaw0 + math.degrees(a), 0), p, 2.05 < t < 2.45 or 2.6 < t < 3.0

    def hit(self, t):
        """Springs back, flattens itself with its ears down and its tail bushed, looks about, then creeps back to you."""
        p = self.life(t, 3.5, 0.4)
        low = env(t, 0.3, 2.0, 0.2)
        self.crouch(p, 0.7 * low)
        self.ears(p, back=38 * low, splay=22 * low)
        p.add("tail", r=(-22 * low, 0, 0), s=(1 + 0.3 * low, 1 + 0.3 * low, 1))
        p.add("head", r=(8 * low, 22 * sw(t, 0.45) * env(t, 0.5, 1.5, 0.15), 0))
        look = env(t, 1.6, 3.1, 0.5)
        worry = env(t, 2.0, 3.1, 0.3)
        p.add("head", r=(5 * worry, 0, 12 * worry))
        self.trot(p, t, 0.3, 20 * env(t, 2.2, 3.0, 0.15))
        back = -3.5 * ease(prog(t, 0, 0.4)) + 3.5 * ease(prog(t, 2.2, 0.8))
        off = self.ahead(back)
        return self.at(self.F, (off[0], arc(t, 0, 0.4, 3.0), off[2])), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, t < 0.25

    def settled(self, t):
        return self.sitting(t).add("tail", r=(0, 55, 0))

    def dozing(self, t):
        """Curled up, nose on its tail."""
        p = self.asleep(t)
        p.add("head", r=(4, 28, 10)).add("tail", r=(0, 48, 0))
        p.add("earR", r=(0, 0, -14 * bump(t % 2.5, 1.2, 1.4)))
        return p

    def wake(self, t):
        """An ear twitches first; a big yawn, a bow of a stretch, and it shakes the sleep off."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.5) / 0.7))
        p.add("earR", r=(0, 0, -18 * (bump(t, 0.1, 0.3) + bump(t, 0.32, 0.5))))
        yawn = bump(t, 1.0, 1.8)
        p.add("head", r=(-26 * yawn, 0, 0), s=(1, 1 + 0.07 * yawn, 1))
        bow = bump(t, 1.7, 2.6)
        p.add("pet", r=(12 * bow, 0, 0), t=(0, 0.6 * bow, 0))
        self.front(p, -34 * bow)
        p.add("tail", r=(24 * bow, 0, 0))
        self.shake(p, t, env(t, 2.6, 3.2, 0.15))
        return self.P, (0, 0, 0), p, t < 0.6 or 1.05 < t < 1.75


# ---------------------------------------------------------------- cat

class Cat(Acting):
    MID, TOP = 6.0, (0, 14, 5)

    def wash(self, p, t, k):
        """Licking a front paw."""
        p.add("legFR", r=(-78 * k, 0, 14 * k))
        p.add("head", r=(22 * k + 7 * sw(t, 0.5) * k, -14 * k, 0))

    def idle(self, t):
        """A slow blink, the tail tip curling; then it washes a paw."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        self.wash(p, t, env(tt, 2.4, 4.4, 0.35))
        p.add("tail2", r=(18 * sw(t, T / 4, 0.2), 0, 0))
        return (0, 0, 0), (0, 0, 0), p, 0.9 <= tt < 1.25 or self.blinks(tt, 5.0)

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        p.add("tail2", r=(-20 + 10 * sw(t, MOVE_T / 3), 0, 0))
        return pos, rot, p, False

    def special(self, t):
        """Watches something buzz about overhead, wiggles, jumps straight up swatting at it with both paws - and then
        sits washing a paw as if nothing had happened."""
        p = self.life(t, 4.5, 0.4)
        track = env(t, 0.1, 1.25, 0.2)
        p.add("head", r=(-22 * track, 24 * math.sin(t * 5.2) * track, 0))
        p.add("tail2", r=(0, 25 * sw(t, 0.2) * track, 0))
        wig = env(t, 0.8, 1.3, 0.12)
        self.crouch(p, 0.6 * wig)
        p.add("body", r=(0, 0, 6 * sw(t, 0.14) * wig))
        up = arc(t, 1.3, 0.75)
        p.about("pet", (-38 * up, 0, 0), (0, self.mid, 0))
        p.add("legFR", r=(-95 * up + 30 * sw(t, 0.12) * up, 0, 0)).add("legFL", r=(-95 * up - 30 * sw(t, 0.12) * up, 0, 0))
        self.back(p, 25 * up)
        p.add("tail", r=(-30 * up, 0, 0))
        self.squash(p, 0.12 * bump(t, 2.05, 2.4))
        cool = env(t, 2.5, 4.1, 0.3)
        self.wash(p, t, cool)
        return self.at(self.F, (0, 8.5 * up, 0)), (0, self.yaw0, 0), p, cool > 0.5

    def kill(self, t):
        """Flops over and rolls right round on its back, paws paddling; up again, tail quivering, kneading the ground."""
        p = self.life(t, 3.5, 0.4)
        lying = env(t, 0.25, 1.65, 0.25)
        p.about("pet", (0, 0, 360 * ease(prog(t, 0.3, 1.3))), (0, self.mid * 0.75, 0))
        p.add("pet", t=(0, -1.5 * lying, 0))
        for i, leg in enumerate(LEGS):
            p.add(leg, r=(30 * sw(t, 0.25, i * 0.25) * lying, 0, 0))
        q = env(t, 1.9, 3.2, 0.25)
        p.add("tail", r=(0, 0, 6 * sw(t, 0.09) * q))
        p.add("head", r=(-14 * q, 0, 8 * sw(t, 0.7) * q))
        p.add("legFR", r=(-22 * max(0, sw(t, 0.4)) * q, 0, 0)).add("legFL", r=(-22 * max(0, -sw(t, 0.4)) * q, 0, 0))
        self.hearts(t, 1.9, self.TOP)
        return self.F, (0, self.yaw0, 0), p, 1.9 < t < 3.0

    def hit(self, t):
        """Jumps sideways with its back arched and its tail fluffed; then smooths down and looks round at you."""
        p = self.life(t, 3.5, 0.4)
        f = env(t, 0.05, 1.5, 0.15)
        p.add("body", s=(1, 1 + 0.16 * f, 1), r=(0, 0, 2 * sw(t, 0.07) * f))
        for leg in LEGS:
            p.add(leg, s=(1, 1 + 0.25 * f, 1))
        p.add("pet", t=(0, self.leg * 0.25 * f, 0))
        p.add("tail", s=(1 + 0.5 * f, 1 + 0.15 * f, 1 + 0.5 * f), r=(-8 * f, 0, 0))
        self.ears(p, back=40 * f, splay=25 * f)
        p.add("head", r=(6 * f, -30 * f, 0))
        look = env(t, 1.7, 3.1, 0.5)
        p.add("head", r=(0, 0, 12 * look))
        p.add("tail2", r=(0, 0, 14 * sw(t, 0.9) * look))
        side = -2.5 * ease(prog(t, 0, 0.5)) + 2.5 * ease(prog(t, 2.3, 0.8))
        off = self.ahead(0, side=side)
        yaw = self.yaw0 + 50 * f + (self.to_you - self.yaw0) * look
        return self.at(self.F, (off[0], arc(t, 0, 0.5, 4.0) + arc(t, 2.3, 0.8, 1.2), off[2])), (0, yaw, 0), p, False

    def settled(self, t):
        """Loafing, the tail hanging down your back."""
        return self.sitting(t).add("tail", r=(-80, 0, 0)).add("tail2", r=(-25 + 12 * sw(t, 1.9), 0, 0))

    def dozing(self, t):
        return self.asleep(t).add("tail", r=(-80, 0, 0)).add("head", r=(6, 24, 8)).add("earL", r=(0, 0, 12 * bump(t % 2.5, 0.6, 0.8)))

    def wake(self, t):
        """Opens its eyes, yawns, then the long stretch: front paws far out with its rump in the air, then each end in turn."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.4) / 0.6))
        yawn = bump(t, 0.7, 1.4)
        p.add("head", r=(-24 * yawn, 0, 0), s=(1, 1 + 0.07 * yawn, 1))
        s1 = bump(t, 1.3, 2.35)
        p.add("pet", r=(16 * s1, 0, 0), t=(0, 1.0 * s1, -0.5 * s1))
        p.add("legFR", r=(-44 * s1, 0, 0), s=(1, 1 + 1.8 * s1, 1)).add("legFL", r=(-44 * s1, 0, 0), s=(1, 1 + 1.8 * s1, 1))
        p.add("tail", r=(62 * s1, 0, 0))
        s2 = bump(t, 2.25, 3.05)
        p.add("pet", r=(-9 * s2, 0, 0), t=(0, 0.5 * s2, 0.5 * s2))
        p.add("legBR", r=(40 * s2, 0, 0), s=(1, 1 + 1.8 * s2, 1)).add("legBL", r=(40 * s2, 0, 0), s=(1, 1 + 1.8 * s2, 1))
        p.add("head", r=(-12 * s2, 0, 0))
        return self.P, (0, 0, 0), p, t < 0.5 or yawn > 0.4


# ---------------------------------------------------------------- bunny

class Bunny(Acting):
    MID, TOP = 6.0, (0, 16, 4)
    HAUNCH = (0, 2, -2)

    def periscope(self, p, t, k):
        """Up on its hind legs, ears straight, looking round."""
        self.rear(p, k, 38)
        self.front(p, 12 * k)
        p.add("head", r=(30 * k, 0, 0))
        self.ears(p, back=-6 * k)

    def idle(self, t):
        """The nose never stops; every so often it sits up tall to look around."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        p.add("head", r=(1.2 * sw(t, 0.2), 0, 0))
        up = env(tt, 2.6, 4.6, 0.4)
        self.periscope(p, t, up)
        p.add("head", r=(0, 26 * sw(t, 1.0) * up, 0))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.3, 5.2)

    def special(self, t):
        """Binkies: two high jumps with a kick and a half turn in the air, there and back, then a thump of the hind foot."""
        p = self.life(t, 4.5, 0.5)
        y, yaw = 0.0, self.yaw0
        for t0, way in ((0.5, 1), (1.75, -1)):
            d = 0.85
            u, a = prog(t, t0, d), arc(t, t0, d)
            y += 9 * a
            yaw += way * 180 * ease(u)
            if 0 < u < 1:
                p.about("pet", (0, 0, way * 22 * math.sin(TAU * u)), (0, self.mid, 0))
            self.back(p, 60 * a)
            self.front(p, -35 * a)
            self.ears(p, back=30 * a)
            self.crouch(p, 0.7 * bump(t, t0 - 0.35, t0 + 0.05))
            self.squash(p, 0.12 * bump(t, t0 + d, t0 + d + 0.3))
        thump = env(t, 3.0, 3.9, 0.1)
        p.add("legBR", r=(-28 * max(0, sw(t, 0.18)) * thump, 0, 0))
        p.add("head", r=(-8 * thump, 0, 0))
        self.ears(p, back=-8 * thump)
        return self.at(self.F, (0, y, 0)), (0, yaw, 0), p, self.blinks(t, 3.2)

    def kill(self, t):
        """Three zig-zag hops, a spinning leap, then sits up tall, ears wiggling."""
        p = self.life(t, 3.5, 0.5)
        y, side = 0.0, 0.0
        for t0, x0, x1 in ((0.1, 0, 2), (0.52, 2, -2), (0.94, -2, 0)):
            a = arc(t, t0, 0.4)
            y += 3.5 * a
            side += (x1 - x0) * ease(prog(t, t0, 0.4))
            self.back(p, 45 * a)
            self.ears(p, back=22 * a)
        u, a = prog(t, 1.45, 0.8), arc(t, 1.45, 0.8)
        y += 9 * a
        self.back(p, 60 * a)
        self.front(p, -35 * a)
        self.ears(p, back=30 * a)
        self.squash(p, 0.12 * bump(t, 2.25, 2.5))
        up = env(t, 2.4, 3.25, 0.25)
        self.periscope(p, t, up)
        p.add("earR", r=(0, 0, 10 * sw(t, 0.2) * up)).add("earL", r=(0, 0, 10 * sw(t, 0.2, 0.5) * up))
        self.hearts(t, 2.3, self.TOP)
        off = self.ahead(0, side=side)
        return self.at(self.F, (off[0], y, off[2])), (0, self.yaw0 + 360 * ease(u), 0), p, 2.5 < t < 3.1

    def hit(self, t):
        """Freezes flat to the ground, ears pinned back, trembling; thumps a warning with a hind foot, then looks to you."""
        p = self.life(t, 3.5, 0.3)
        flat = env(t, 0.05, 1.5, 0.12)
        self.crouch(p, 0.9 * flat)
        self.squash(p, 0.14 * flat)
        self.ears(p, back=78 * flat)
        p.add("head", r=(10 * flat, 0, 0), t=(0, -0.8 * flat, 0))
        p.add("body", r=(0, 0, 1.5 * sw(t, 0.06) * flat))
        thump = env(t, 1.5, 2.3, 0.1)
        beat = max(0, sw(t, 0.2))
        p.add("legBL", r=(-30 * beat * thump, 0, 0))
        p.add("pet", t=(0, 0.4 * beat * thump, 0))
        look = env(t, 1.7, 3.1, 0.5)
        p.add("head", r=(0, 0, 10 * look))
        p.add("earL", r=(-20 * look, 0, 0))
        return self.at(self.F, (0, arc(t, 0, 0.25, 1.5), 0)), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, t < 0.3

    def settled(self, t):
        p = self.sitting(t)
        p.add("head", r=(1.0 * sw(t, 0.19), 0, 0))
        return self.ears(p, back=25)

    def dozing(self, t):
        return self.ears(self.asleep(t), back=70)

    def wake(self, t):
        """One ear comes up, then the other; washes its face with both paws and shakes."""
        w = ease((t - 0.9) / 0.6)
        p = self.dozing(t).mix(self.settled(t), w)
        p.add("earR", r=(60 * ease(prog(t, 0.3, 0.18)) * (1 - w), 0, 0))
        p.add("earL", r=(60 * ease(prog(t, 0.75, 0.18)) * (1 - w), 0, 0))
        wash = env(t, 1.5, 2.7, 0.2)
        rub = sw(t, 0.22) * wash
        p.add("legFR", r=(-85 * wash + 18 * rub, 0, 0), s=(1, 1 + 1.8 * wash, 1)).add("legFL", r=(-85 * wash + 18 * rub, 0, 0), s=(1, 1 + 1.8 * wash, 1))
        p.add("head", r=(16 * wash + 8 * rub, 0, 0))
        self.shake(p, t, env(t, 2.75, 3.25, 0.15))
        return self.P, (0, 0, 0), p, t < 0.9 or wash > 0.5


# ---------------------------------------------------------------- frog

class Frog(Acting):
    MID, TOP = 4.0, (0, 10, 3)

    def croak(self, p, k):
        """The throat sac swelling out."""
        p.add("throat", s=(1 + 0.5 * k, 1 + 0.2 * k, 1 + 0.9 * k))
        p.add("body", s=(1 + 0.04 * k, 1 + 0.05 * k, 1))
        p.add("pet", r=(-6 * min(k, 1.0), 0, 0))

    def note(self, t, t0, side=1):
        self.rise(NOTE, t, t0, 1.0, (2.5 * side, 8, 4), (2.0 * side, 5.5, 0), (1.7, 2.7), self.tint, wob=0.3)

    def sink(self, p, k):
        """A frog blinks by pulling its eyes down into its head."""
        p.add("head", t=(0, -1.3 * k, 0))

    def idle(self, t):
        """Throat pulsing; blinks by sinking its eyes; every round two big croaks."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        c = bump(tt, 2.8, 3.35) + bump(tt, 3.5, 4.05)
        self.croak(p, 0.22 * (0.5 + 0.5 * sw(t, 0.75)) + c)
        self.note(tt, 2.95)
        self.note(tt, 3.65, -1)
        s = bump(tt, 1.2, 1.5) + bump(tt, 5.0, 5.3)
        self.sink(p, s)
        return (0, 0, 0), (0, 0, 0), p, s > 0.5

    def special(self, t):
        """Follows a fly with its whole body, crouches, a huge leap with a full backflip, lands with a splat, croaks twice."""
        p = self.life(t, 4.5, 0.4)
        track = env(t, 0.1, 1.0, 0.2)
        p.add("pet", r=(-8 * track, 0, 0))
        self.squash(p, 0.22 * bump(t, 0.85, 1.35))
        u, a = prog(t, 1.3, 1.0), arc(t, 1.3, 1.0)
        p.about("pet", (-360 * ease(u), 0, 0), (0, self.mid, 0))
        self.back(p, 70 * a)
        self.front(p, -40 * a)
        land = bump(t, 2.3, 2.75)
        self.squash(p, 0.3 * land)
        self.sink(p, land)
        c = bump(t, 3.0, 3.5) + bump(t, 3.6, 4.1)
        self.croak(p, c)
        self.note(t, 3.1)
        self.note(t, 3.7, -1)
        y = 11 * a + arc(t, 2.7, 0.3, 0.8)
        return self.at(self.F, (0, y, 0)), (0, self.yaw0 + 14 * math.sin(t * 6) * track, 0), p, land > 0.5

    def kill(self, t):
        """A chorus: three hops round in a ring, a swollen croak after each."""
        p = self.life(t, 3.5, 0.4)
        y, yaw = 0.0, self.yaw0
        for i, t0 in enumerate((0.15, 1.05, 1.95)):
            a = arc(t, t0, 0.5)
            y += 4.5 * a
            yaw += 120 * ease(prog(t, t0, 0.5))
            self.back(p, 60 * a)
            self.front(p, -30 * a)
            self.squash(p, 0.16 * bump(t, t0 + 0.5, t0 + 0.75))
            self.croak(p, bump(t, t0 + 0.5, t0 + 0.92))
            self.note(t, t0 + 0.6, 1 if i % 2 == 0 else -1)
        self.hearts(t, 2.5, self.TOP, n=3)
        return self.at(self.F, (0, y, 0)), (0, yaw, 0), p, 2.95 < t < 3.3

    def hit(self, t):
        """Flattens itself, eyes pulled in; then one hop back, throat going fast, and a look round at you."""
        p = self.life(t, 3.5, 0.3)
        flat = env(t, 0.0, 1.1, 0.1)
        self.squash(p, 0.32 * flat)
        self.sink(p, 1.2 * flat)
        a = arc(t, 1.1, 0.5) + arc(t, 2.5, 0.5)
        self.back(p, 55 * a)
        back = -3 * ease(prog(t, 1.1, 0.5)) + 3 * ease(prog(t, 2.5, 0.5))
        look = env(t, 1.6, 3.2, 0.45)
        self.croak(p, 0.3 * (0.5 + 0.5 * sw(t, 0.22)) * env(t, 1.2, 3.2, 0.3))
        off = self.ahead(back)
        return self.at(self.F, (off[0], 3.5 * a, off[2])), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, flat > 0.5

    def settled(self, t):
        p = self.sitting(t)
        self.croak(p, 0.2 * (0.5 + 0.5 * sw(t, 0.95)))
        return p

    def dozing(self, t):
        p = self.asleep(t)
        self.squash(p, 0.12)
        self.sink(p, 0.9)
        self.croak(p, 0.15 * (0.5 + 0.5 * sw(t, 2.5)))
        return p

    def perch(self, t):
        """One great leap, legs trailing, and it lands like a paperweight: two wobbles and still."""
        pos, yaw, u = self.to_shoulder(t, 0.3, 1.0, 9.0)
        a = arc(t, 0.3, 1.0)
        p = self.standing(t, 2.0)
        self.squash(p, 0.22 * bump(t, 0.0, 0.42))
        self.back(p, 70 * a)
        self.front(p, -35 * a)
        p = p.mix(self.settled(t), ease((t - 1.0) / 0.5))
        self.squash(p, 0.25 * bump(t, 1.28, 1.6) + 0.1 * bump(t, 1.6, 1.85))
        return pos, (0, yaw, 0), p, 1.3 < t < 1.55

    def wake(self, t):
        """The eyes pop up, a yawn of a croak, then it stretches one long back leg after the other."""
        w = ease((t - 0.3) / 0.5)
        p = self.dozing(t).mix(self.settled(t), w)
        self.sink(p, -0.5 * bump(t, 0.35, 0.8))
        self.croak(p, bump(t, 1.0, 1.8))
        p.add("legBR", r=(70 * bump(t, 1.8, 2.45), 0, 0), s=(1, 1 + 1.6 * bump(t, 1.8, 2.45), 1))
        p.add("legBL", r=(70 * bump(t, 2.35, 3.0), 0, 0), s=(1, 1 + 1.6 * bump(t, 2.35, 3.0), 1))
        p.add("pet", r=(0, 0, 5 * bump(t, 1.8, 2.45) - 5 * bump(t, 2.35, 3.0)))
        return self.P, (0, 0, 0), p, t < 0.35


# ---------------------------------------------------------------- turtle

class Turtle(Acting):
    MID, TOP = 4.5, (0, 9, 6)

    def tuck(self, p, k, kh=None):
        """Legs and tail pulled in and the shell down on the ground (k), the head drawn back into it (kh)."""
        kh = k if kh is None else kh
        p.add("head", t=(0, -0.8 * kh, -4.2 * kh), s=(1 - 0.3 * kh,) * 3)
        for leg, (x, z) in zip(LEGS, ((-1, -1), (1, -1), (-1, 1), (1, 1))):
            p.add(leg, s=(1 - 0.5 * k, 1 - 0.75 * k, 1 - 0.5 * k), t=(1.5 * x * k, 0, 1.2 * z * k))
        p.add("tail", s=(1 - 0.8 * k,) * 3)
        return p.add("pet", t=(0, -1.9 * k, 0))

    def idle(self, t):
        """Slow blinks; cranes its neck right out and has a long look round."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T, 0.6)
        crane = env(tt, 2.4, 4.6, 0.6)
        p.add("head", t=(0, 0.5 * crane, 1.1 * crane), r=(-16 * crane, 22 * sw(t, T / 3) * crane, 0))
        return (0, 0, 0), (0, 0, 0), p, 1.0 <= tt < 1.35 or 5.2 <= tt < 5.4

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        p.add("head", t=(0, 0, 0.5 * sw(t, MOVE_T / 2, 0.25)))
        return pos, rot, p, False

    def special(self, t):
        """Pulls everything in and spins on its shell like a top, three times round; comes out dizzy."""
        p = self.life(t, 4.5, 0.3)
        self.tuck(p, env(t, 0.15, 2.9, 0.25))
        kk = env(t, 0.5, 2.7, 0.3)
        p.add("pet", r=(5 * math.sin(t * 9) * kk, 0, 5 * math.cos(t * 9) * kk))
        dizzy = env(t, 2.9, 4.1, 0.25)
        p.add("head", r=(0, 10 * sw(t, 0.9, 0.2) * dizzy, 14 * sw(t, 0.7) * dizzy))
        p.add("pet", r=(0, 0, 3 * sw(t, 0.7) * dizzy))
        self.stars(t, 2.85, (0, 11, 6), life=1.4)
        return self.F, (0, self.yaw0 + 1080 * ease(prog(t, 0.5, 2.2)), 0), p, 3.0 < t < 3.3 or 3.5 < t < 3.7

    def kill(self, t):
        """A stomping dance, front feet in turn, the shell swaying; then up on tiptoe, nodding."""
        p = self.life(t, 3.5, 0.4)
        d = env(t, 0.1, 2.5, 0.2)
        s = sw(t, 0.6)
        p.add("legFR", r=(-45 * max(0, s) * d, 0, 0)).add("legFL", r=(-45 * max(0, -s) * d, 0, 0))
        p.add("pet", r=(0, 0, 7 * s * d))
        p.add("head", r=(-10 * d - 6 * abs(s) * d, 0, -6 * s * d))
        p.add("tail", r=(0, 30 * sw(t, 0.2) * d, 0))
        tall = bump(t, 2.4, 3.3)
        for leg in LEGS:
            p.add(leg, s=(1, 1 + 0.3 * tall, 1))
        p.add("pet", t=(0, 0.9 * tall, 0))
        p.add("head", r=(-18 * tall + 8 * sw(t, 0.3) * tall, 0, 0), t=(0, 0.5 * tall, 0.8 * tall))
        self.hearts(t, 2.3, self.TOP)
        return self.F, (0, self.yaw0, 0), p, 2.5 < t < 3.2

    def hit(self, t):
        """Snaps into its shell, which rocks and settles; the head peeks out half way, looks at you, then all of it."""
        p = self.life(t, 3.5, 0.3)
        snap = ease(prog(t, 0, 0.12))
        k = snap * (1 - ease(prog(t, 2.2, 0.8)))
        kh = snap * (1 - 0.5 * ease(prog(t, 1.3, 0.4)) - 0.5 * ease(prog(t, 2.2, 0.5)))
        self.tuck(p, k, kh)
        p.add("pet", r=(0, 0, 9 * math.sin(t * 14) * math.exp(-t * 2.5)))
        look = env(t, 1.7, 3.2, 0.5)
        return self.F, (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, self.blinks(t, 1.5, 1.75)

    def dozing(self, t, kh=1.0):
        """All shut up in its shell."""
        p = Pose()
        self.tuck(p, 1.0, kh)
        b = sw(t, 2.5)
        return p.add("body", s=(1 + 0.012 * b, 1 + 0.03 * b, 1 + 0.012 * b))

    def perch(self, t):
        """Not built for jumping: legs paddling all the way up."""
        pos, yaw, u = self.to_shoulder(t, 0.3, 1.1, 5.0)
        a = arc(t, 0.3, 1.1)
        p = self.standing(t, 2.0)
        self.crouch(p, 0.7 * bump(t, 0.0, 0.45))
        self.trot(p, t, 0.22, 42 * a)
        p.add("head", t=(0, 0, 0.8 * a), r=(-12 * a, 0, 0))
        p = p.mix(self.settled(t), ease((t - 1.1) / 0.6))
        self.squash(p, 0.08 * bump(t, 1.4, 1.75))
        return pos, (0, yaw, 0), p, 3.0 <= t < 3.2

    def sleep(self, t):
        """Tucks its legs in, yawns, and draws its head back into the shell."""
        yawn = bump(t, 0.5, 1.3)
        p = self.settled(t).mix(self.dozing(t, ease(prog(t, 1.3, 0.7))), ease(prog(t, 0.1, 0.8)))
        p.add("head", r=(-22 * yawn, 0, 0))
        self.zzz(t, (0, 6.5, 6), t0=2.2)
        return self.P, (0, 0, 0), p, t > 1.2 or yawn > 0.5

    def wake(self, t):
        """The head peeks out, has a careful look both ways, comes right out; then the legs, and a long neck stretch."""
        kh = 1 - 0.5 * ease(prog(t, 0.3, 0.4)) - 0.5 * ease(prog(t, 1.5, 0.4))
        p = self.settled(t).mix(self.dozing(t, kh), 1 - ease(prog(t, 1.9, 0.8)))
        p.add("head", r=(0, 28 * math.sin((t - 0.7) * 6.5) * env(t, 0.7, 1.65, 0.15), 0))
        stretch = bump(t, 2.6, 3.35)
        p.add("head", t=(0, 0.6 * stretch, 1.0 * stretch), r=(-20 * stretch, 0, 0))
        return self.P, (0, 0, 0), p, t < 0.45 or self.blinks(t, 0.95)


# ---------------------------------------------------------------- bee

class Bee(Acting):
    MID, TOP = 5.0, (0, 10, 2)
    BEAT = 1 / 6

    def idle(self, t):
        """Hovers in a lazy figure of eight, banking into each curve."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.standing(t, T)
        a = TAU * tt / T
        p.add("pet", t=(2.4 * math.sin(a), 1.2 * math.sin(2 * a), 0), r=(0, 12 * math.cos(a), -12 * math.cos(a)))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.4, 4.4)

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        p.add("pet", t=(0.5 * sw(t, MOVE_T / 2), 0, 0), r=(0, 0, -5 * sw(t, MOVE_T / 2, 0.25)))
        return pos, rot, p, False

    def special(self, t):
        """The waggle dance: a figure of eight, waggling its stripes on every pass through the middle - then a loop the
        loop for good measure."""
        p = self.standing(t)
        a = 2 * TAU * ease(prog(t, 0.3, 2.6))
        way = 1 if a < TAU else -1
        off = self.circle(a % TAU, 3.0, way)
        yaw = self.yaw0 + way * math.degrees(a % TAU)
        wag = max(0.0, math.cos(a)) ** 6 * env(t, 0.3, 2.9, 0.1)
        p.add("body", r=(0, 20 * sw(t, 0.133) * wag, 0))
        u = prog(t, 3.0, 0.9)
        b = TAU * ease(u)
        p.about("pet", (-360 * ease(u), 0, 0), (0, self.mid, 0))
        loop = self.ahead(3 * math.sin(b))
        return self.at(self.F, (off[0] + loop[0], 3 * (1 - math.cos(b)), off[2] + loop[2])), (0, yaw, 0), p, 4.0 < t < 4.4

    def kill(self, t):
        """Spirals up, spinning, and drops back with a bounce."""
        p = self.standing(t, rate=1.5)
        u = prog(t, 0.2, 1.7)
        a = 2 * TAU * ease(u)
        r = 4 * math.sin(math.pi * u)
        y = 8 * ease(prog(t, 0.2, 1.5)) - 8 * ease(prog(t, 2.1, 0.5)) + arc(t, 2.6, 0.4, 1.5)
        p.add("pet", r=(0, 0, -14 * math.sin(math.pi * u)))
        self.hearts(t, 2.4, self.TOP)
        return self.at(self.F, (r * math.cos(a) - r, y, r * math.sin(a))), (0, self.yaw0 + 720 * ease(u), 0), p, 2.7 < t < 3.2

    def hit(self, t):
        """Darts up and back, turns its sting on whatever did it, buzzing furiously - then swings round to check on you."""
        guard = env(t, 0.3, 1.7, 0.3)
        p = self.standing(t).mix(self.standing(t, rate=2.0, amp=1.2), guard)
        p.add("pet", t=(1.0 * sw(t, 0.13) * guard, 0, 0), r=(18 * guard, 0, 0))
        p.add("antR", r=(30 * guard, 0, 0)).add("antL", r=(30 * guard, 0, 0))
        look = env(t, 1.9, 3.2, 0.4)
        p.add("pet", r=(0, 0, 10 * look * sw(t, 1.2)))
        yaw = self.yaw0 + (self.to_you + 180 - self.yaw0) * guard + (self.to_you - self.yaw0) * look
        off = self.ahead(-2.0 * env(t, 0.0, 2.4, 0.3))
        return self.at(self.F, (off[0], 3.0 * env(t, 0.0, 2.2, 0.25), off[2])), (0, yaw, 0), p, t < 0.2

    def settled(self, t):
        p = self.sitting(t)
        hum = bump(t % 1.9, 0.9, 1.2)
        return p.add("wingR", r=(0, 0, 10 * hum * abs(sw(t, self.BEAT)))).add("wingL", r=(0, 0, -10 * hum * abs(sw(t, self.BEAT))))

    def dozing(self, t):
        p = self.asleep(t)
        tw = bump(t % 2.5, 1.0, 1.25)
        return p.add("wingR", r=(0, 0, 12 * tw * abs(sw(t, self.BEAT)))).add("wingL", r=(0, 0, -12 * tw * abs(sw(t, self.BEAT))))

    def perch(self, t):
        """Flies over with a loop on the way and lands, wings folding."""
        pos, yaw, u = self.to_shoulder(t, 0.1, 1.3, 2.0)
        p = self.standing(t)
        loop = ease(prog(t, 0.35, 0.6))
        p.about("pet", (-360 * loop, 0, 0), (0, self.mid, 0))
        p = p.mix(self.settled(t), ease((t - 1.25) / 0.5))
        self.squash(p, 0.08 * bump(t, 1.45, 1.75))
        return (pos[0], pos[1] + arc(t, 0.35, 0.6, 2.5), pos[2]), (0, yaw, 0), p, 3.0 <= t < 3.13

    def wake(self, t):
        """The feelers spring up one by one; two test buzzes that lift it off your shoulder, and it is awake."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.3) / 0.6))
        p.add("antR", r=(-30 * bump(t, 0.2, 0.5), 0, 0)).add("antL", r=(-30 * bump(t, 0.45, 0.75), 0, 0))
        y = 0.0
        for t0, d, h in ((1.3, 0.45, 1.0), (2.0, 0.6, 1.8)):
            b = env(t, t0, t0 + d, 0.08)
            flap = 20 * b + 26 * sw(t, self.BEAT) * b
            p.add("wingR", r=(0, 0, flap)).add("wingL", r=(0, 0, -flap))
            y += h * arc(t, t0, d + 0.1)
        self.shake(p, t, env(t, 2.75, 3.2, 0.15))
        return self.at(self.P, (0, y, 0)), (0, 0, 0), p, t < 0.4


# ---------------------------------------------------------------- capybara

class Capybara(Acting):
    MID, TOP = 5.5, (0, 13, 7)
    HAUNCH = (0, 2, -3)

    def calm(self, p, t):
        """Chewing, always; the tangerine riding the sway of its head."""
        p.add("head", r=(0, 0, 1.6 * sw(t, 0.5)), t=(0.1 * sw(t, 0.5), 0, 0))
        return p

    def idle(self, t):
        """Unbothered. Chews, flicks an ear, shuts its eyes for a long content moment."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.calm(self.life(t, T, 0.6), t)
        p.add("fruit", r=(0, 0, -3 * sw(t, T, 0.3) - 3 * sw(t, T / 2)))
        p.add("earR", r=(0, 0, -16 * bump(tt, 2.0, 2.2)))
        return (0, 0, 0), (0, 0, 0), p, 3.2 <= tt < 4.6 or self.blinks(tt, 1.1)

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        ts = MOVE_T / 3
        p.add("fruit", r=(4 * sw(t, ts, 0.3), 0, 5 * sw(t, ts, 0.35)), t=(0, 0.25 * max(0, sw(t, ts, 0.6)), 0))
        return pos, rot, p, False

    def special(self, t):
        """Tosses the tangerine: a dip, a flick of the head, it spins up high, the capybara watches it all the way and
        catches it dead centre. Ears wiggle."""
        p = self.life(t, 4.5, 0.4)
        dip, flick = bump(t, 0.3, 0.9), bump(t, 0.8, 1.15)
        u, a = prog(t, 0.95, 1.5), arc(t, 0.95, 1.5)
        p.add("head", r=(14 * dip - 26 * flick - 12 * a, 0, 0))
        p.add("fruit", t=(0, 10 * a, 2.0 * a * a), r=(720 * u, 0, 0))
        catch = bump(t, 2.4, 2.75)
        p.add("head", r=(10 * catch, 0, 0), t=(0, -0.7 * catch, 0))
        self.squash(p, 0.07 * catch)
        p.add("fruit", s=(1 + 0.2 * catch, 1 - 0.25 * catch, 1 + 0.2 * catch))
        if t > 2.5:
            p.add("fruit", r=(0, 0, 12 * math.sin((t - 2.5) * 14) * math.exp(-(t - 2.5) * 3)))
        pleased = env(t, 2.9, 4.1, 0.3)
        p.add("earR", r=(0, 0, -14 * sw(t, 0.25) * pleased)).add("earL", r=(0, 0, 14 * sw(t, 0.25) * pleased))
        p.add("head", r=(-6 * pleased, 0, 4 * sw(t, 0.9) * pleased))
        return self.F, (0, self.yaw0, 0), p, 2.9 < t < 3.9

    def kill(self, t):
        """Sits back, paws up, and sways with its eyes shut, the tangerine bouncing in time; one soft hop to finish."""
        p = self.calm(self.life(t, 3.5, 0.4), t)
        sit = env(t, 0.2, 2.6, 0.3)
        s = sw(t, 0.6)
        self.rear(p, sit, 14)
        self.front(p, -40 * sit)
        p.add("pet", r=(0, 0, 7 * s * sit))
        p.add("head", r=(0, 0, -5 * s * sit))
        p.add("fruit", t=(0, 1.6 * abs(s) * sit + 2.5 * arc(t, 2.65, 0.55), 0), r=(0, 0, 8 * s * sit))
        self.hearts(t, 1.0, (0, 15, 5), gap=0.35)
        return self.at(self.F, (0, arc(t, 2.6, 0.5, 3.0), 0)), (0, self.yaw0, 0), p, 0.5 < t < 2.5

    def hit(self, t):
        """Takes a moment. Looks slowly the wrong way, blinks twice - then the double take: a jump, ears up, the
        tangerine leaving its head, and round to you."""
        p = self.calm(self.life(t, 3.5, 0.4), t)
        p.add("head", r=(0, -30 * env(t, 0.35, 1.15, 0.3), 0))
        take = arc(t, 1.15, 0.4)
        self.ears(p, back=-15 * env(t, 1.15, 2.6, 0.1))
        p.add("body", s=(1, 1 + 0.06 * take, 1))
        p.add("fruit", t=(0, 3 * arc(t, 1.2, 0.55), 0))
        if t > 1.2:
            p.add("fruit", r=(0, 0, 20 * math.sin((t - 1.2) * 12) * math.exp(-(t - 1.2) * 2.5)))
        look = env(t, 1.5, 3.1, 0.5)
        p.add("head", r=(0, 0, 10 * look * sw(t, 1.6)))
        return self.at(self.F, (0, 2.6 * take, 0)), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, self.blinks(t, 0.5, 0.75)

    def settled(self, t):
        p = self.calm(self.sitting(t, 1.9), t)
        return p.add("fruit", r=(0, 0, -3 * sw(t, 1.9, 0.3)))

    def dozing(self, t):
        return self.asleep(t).add("fruit", r=(0, 0, 8 + 3 * sw(t, 2.5)))

    def perch(self, t):
        pos, rot, p, blink = super().perch(t)
        p.add("fruit", t=(0, 1.8 * arc(t, 0.6, 0.9), 0))   # the tangerine a beat behind
        return pos, rot, p, blink

    def wake(self, t):
        """The tangerine starts to slide: wakes with a start, tips its head to roll it back, then a yawn and a stretch."""
        slide = ease(prog(t, 0.2, 0.9)) * (1 - ease(prog(t, 1.35, 0.4)))
        p = self.dozing(t).mix(self.settled(t), ease((t - 1.05) / 0.25))
        p.add("fruit", r=(0, 0, -30 * slide), t=(-1.3 * slide, -0.2 * slide, 0))
        p.add("head", r=(0, 0, -16 * bump(t, 1.1, 1.7)))
        self.ears(p, back=-14 * bump(t, 1.05, 1.6))
        yawn = bump(t, 1.9, 2.6)
        p.add("head", r=(-20 * yawn, 0, 0), s=(1, 1 + 0.06 * yawn, 1))
        stretch = bump(t, 2.5, 3.2)
        p.add("pet", r=(8 * stretch, 0, 0), t=(0, 0.4 * stretch, 0))
        self.front(p, -30 * stretch)
        return self.P, (0, 0, 0), p, t < 1.05 or yawn > 0.5


# ---------------------------------------------------------------- drone

class Drone(Acting):
    MID, TOP = 4.5, (0, 12, 0)
    PARK = 1 / 1.9   # the rotor ticking over on your shoulder: half a turn of its two blades per loop

    def hover(self, t, key=None, rps=None, k=1.0):
        """The machine in the air: rides its rotor, which turns at rps (a function of time) revolutions a second."""
        p = self.air(t, 6.0, 0, k, rps=0)
        turns = self.m.get("rps", 4) * t if rps is None else self.integral(key, t, rps)
        p.add("prop", r=(0, 360.0 * turns, 0))
        return p.add("antR", r=(4 * sw(t, 1.5), 0, -3 * sw(t, 2.0)))

    def idle(self, t):
        """Scans left and right; a quick shiver now and then as it trims itself."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.hover(t)
        p.add("pet", r=(0, 26 * sw(t, T), 8 * sw(t, 0.3) * env(tt, 3.4, 4.0, 0.1)))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.5, 1.75, 4.6)

    def special(self, t):
        """Spins the rotor up, climbs, a barrel roll, a forward flip, drops back with a bounce and nods twice."""
        p = self.hover(t, "special", lambda x: 4 + 6 * env(x, 0.2, 3.0, 0.4))
        y = 5 * ease(prog(t, 0.3, 0.6)) - 5 * ease(prog(t, 2.9, 0.5)) - 1.2 * bump(t, 3.3, 3.8)
        p.about("pet", (360 * ease(prog(t, 1.9, 0.8)), 0, 360 * ease(prog(t, 0.9, 0.8))), (0, self.mid, 0))
        p.add("pet", r=(10 * sw(t, 0.35) * env(t, 3.6, 4.3, 0.15), 0, 0))
        return self.at(self.F, (0, y, 0)), (0, self.yaw0, 0), p, self.blinks(t, 3.5, 3.75)

    def kill(self, t):
        """A victory lap, banking, then a fast spin on the spot throwing sparks of stars, and two nods."""
        p = self.hover(t, "kill", lambda x: 4 + 5 * env(x, 0.1, 2.6, 0.3))
        u = prog(t, 0.15, 1.5)
        a = TAU * ease(u)
        p.add("pet", r=(10 * math.sin(math.pi * u), 0, -14 * math.sin(math.pi * u)))
        for i in range(5):
            c = TAU * i / 5
            self.rise(STAR, t, 1.9 + i * 0.08, 0.9, (0, 6, 0), (5 * math.cos(c), 3 + 2 * math.sin(c * 2), 5 * math.sin(c)), (1.6, 2.5), GOLD)
        p.add("pet", r=(10 * sw(t, 0.3) * env(t, 2.7, 3.3, 0.12), 0, 0))
        off = self.circle(a, 4.5)
        yaw = self.yaw0 + math.degrees(a) + 720 * ease(prog(t, 1.75, 0.9))
        return self.at(self.F, (off[0], 3 * bump(t, 1.7, 2.7), off[2])), (0, yaw, 0), p, self.blinks(t, 2.75, 3.05)

    def hit(self, t):
        """Glitches: the rotor stutters, it drops and jitters with its eyes flickering, catches itself, climbs back and
        swings round to scan you up and down."""
        p = self.hover(t, "hit", lambda x: 4 - 3.2 * env(x, 0.1, 0.9, 0.15) + 3 * bump(x, 1.0, 1.6))
        g = env(t, 0.1, 1.0, 0.1)
        p.add("pet", t=(0.8 * math.sin(t * 61) * g, 0, 0), r=(9 * math.sin(t * 53 + 1) * g, 20 * math.sin(t * 23) * g, 14 * math.sin(t * 47) * g))
        self.rise(STAR, t, 0.1, 0.5, (2, 9, 2), (1, 2, 0), (1.5, 2.3), GOLD)
        y = -4 * ease(prog(t, 0.1, 0.35)) + 4 * ease(prog(t, 0.95, 0.45)) + 1.2 * bump(t, 1.3, 1.8)
        look = env(t, 1.6, 3.2, 0.45)
        p.add("pet", r=(9 * sw(t, 0.9) * look, 0, 0))
        blink = g > 0.5 and math.sin(t * 40) > -0.3
        return self.at(self.F, (0, y, 0)), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, blink

    def settled(self, t, prop=True):
        """Parked on its skids, rotor ticking over."""
        p = Pose().add("antR", r=(4 * sw(t, 1.9), 0, -3 * sw(t, 1.9, 0.3)))
        return p.add("prop", r=(0, 360.0 * self.PARK * t, 0)) if prop else p

    def dozing(self, t, prop=True):
        """Standby: rotor still, aerial drooping."""
        p = Pose().add("antR", r=(35, 0, -20)).add("body", s=(1, 0.97 + 0.01 * sw(t, 2.5), 1))
        return p.add("prop", r=(0, 30, 0)) if prop else p

    def perch(self, t):
        """Flies over, stops above your shoulder and comes straight down like a helicopter, the rotor winding down."""
        u = ease(t / 1.2)
        down = ease(prog(t, 1.2, 0.8))
        pos = lerp(self.F, self.at(self.P, (0, 3.5 * (1 - down), 0)), u)
        p = self.hover(t, "perch", lambda x: 4 - (4 - self.PARK) * ease(prog(x, 1.9, 0.7)), k=1 - down)
        p.add("pet", r=(12 * math.sin(math.pi * u), 0, 0))
        p.add("antR", r=(4 * sw(t, 1.9), 0, 0))
        self.squash(p, 0.06 * bump(t, 2.0, 2.3))
        return pos, (0, self.yaw0 * (1 - u), 0), p, self.blinks(t, 2.2, 3.4)

    def sleep(self, t):
        """Powers down: the rotor runs out, the aerial droops, the eyes go dark."""
        w = ease((t - 0.6) / 0.9)
        p = self.settled(t, False).mix(self.dozing(t, False), w)
        turns = self.integral("sleep", t, lambda x: self.PARK * (1 - ease(prog(x, 0.2, 1.4))))
        p.add("prop", r=(0, 360.0 * turns, 0))
        self.zzz(t, self.TOP, t0=1.9)
        return self.P, (0, 0, 0), p, t > 0.9 or self.blinks(t, 0.4, 0.65)

    def wake(self, t):
        """Boots: the aerial snaps up, the eyes flicker on, the rotor winds up and shakes it a finger's width off your
        shoulder before it settles."""
        p = self.dozing(t, False).mix(self.settled(t, False), ease(prog(t, 0.15, 0.14)))
        turns = self.integral("wake", t, lambda x: 5 * ease(prog(x, 1.0, 0.9)) * (1 - (1 - self.PARK / 5) * ease(prog(x, 2.5, 0.7))))
        p.add("prop", r=(0, 30 + 360.0 * turns, 0))
        vib = env(t, 1.3, 2.5, 0.2)
        p.add("pet", r=(0, 0, 2.5 * math.sin(t * 55) * vib))
        blink = t < 0.3 or 0.42 < t < 0.55 or 0.67 < t < 0.8
        return self.at(self.P, (0, 1.4 * bump(t, 1.6, 2.8), 0)), (0, 0, 0), p, blink


# ---------------------------------------------------------------- salamander

class Salamander(Acting):
    MID, TOP = 4.0, (0, 9, 6)
    HAUNCH = (0, 2, -3)

    def gills(self, p, k):
        """The frills: k > 0 flared wide, k < 0 laid flat back."""
        if k >= 0:
            p.add("gillR", r=(0, 0, 22 * k), s=(1 + 0.25 * k, 1, 1)).add("gillL", r=(0, 0, -22 * k), s=(1 + 0.25 * k, 1, 1))
        else:
            p.add("gillR", r=(0, -55 * k, 0)).add("gillL", r=(0, 55 * k, 0))
        return p

    def splay(self, p, k):
        p.add("legFR", r=(0, 0, 32 * k)).add("legBR", r=(0, 0, 32 * k))
        return p.add("legFL", r=(0, 0, -32 * k)).add("legBL", r=(0, 0, -32 * k))

    def wiggle(self, p, t, k, period=0.5):
        s = sw(t, period)
        p.add("body", r=(0, 9 * s * k, 0)).add("head", r=(0, -11 * s * k, 0))
        return p.add("tail", r=(0, -24 * sw(t, period, -0.15) * k, 0)).add("tail2", r=(0, -28 * sw(t, period, -0.3) * k, 0))

    def idle(self, t):
        """Frills fanning; now and then a happy wiggle runs down it from nose to tail."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        wig = env(tt, 3.0, 4.4, 0.3)
        self.wiggle(p, t, wig)
        self.gills(p, 0.5 * wig + 0.25 * (0.5 + 0.5 * sw(t, T / 4)))
        return (0, 0, 0), (0, 0, 0), p, wig > 0.7 or self.blinks(tt, 1.2)

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        p.add("gillR", r=(0, 40, 0)).add("gillL", r=(0, -40, 0))
        p.add("body", r=(0, 3 * sw(t, MOVE_T / 3), 0))
        return pos, rot, p, False

    def special(self, t):
        """Chases its own tail twice round, bent in a ring; stops dizzy and flares its frills."""
        p = self.life(t, 4.5, 0.4)
        curl = env(t, 0.3, 2.7, 0.3)
        p.add("head", r=(0, 28 * curl, 0)).add("tail", r=(0, -38 * curl, 0)).add("tail2", r=(0, -48 * curl, 0))
        self.trot(p, t, 0.22, 34 * curl)
        p.add("pet", t=(0, 0.3 * abs(sw(t, 0.22)) * curl, 0))
        dizzy = env(t, 2.7, 3.9, 0.25)
        p.add("head", r=(0, 0, 13 * sw(t, 0.75) * dizzy)).add("body", r=(0, 5 * sw(t, 0.75) * dizzy, 0))
        self.stars(t, 2.7, (0, 10, 6), life=1.3)
        self.gills(p, bump(t, 3.6, 4.3))
        return self.F, (0, self.yaw0 + 720 * ease(prog(t, 0.4, 2.2)), 0), p, 2.9 < t < 3.2

    def kill(self, t):
        """Rears up, frills flaring in pulses, front feet paddling, tail slapping from side to side; a hop to finish."""
        p = self.life(t, 3.5, 0.4)
        rear = env(t, 0.15, 2.6, 0.25)
        s = sw(t, 0.3)
        self.rear(p, rear, 26)
        p.add("legFR", r=(-30 * rear + 22 * s * rear, 0, 0)).add("legFL", r=(-30 * rear - 22 * s * rear, 0, 0))
        p.add("head", r=(18 * rear, 0, 0))
        self.gills(p, rear * (0.6 + 0.5 * abs(sw(t, 0.6))))
        p.add("tail", r=(0, 34 * sw(t, 0.6) * rear, 0)).add("tail2", r=(0, 40 * sw(t, 0.6, -0.2) * rear, 0))
        self.hearts(t, 0.9, (0, 12, 5))
        return self.at(self.F, (0, arc(t, 2.6, 0.45, 3.0), 0)), (0, self.yaw0, 0), p, 0.6 < t < 2.4

    def hit(self, t):
        """Drops flat, legs out, frills pinned back, tail curled round itself; then peeks, and the frills come back up."""
        p = self.life(t, 3.5, 0.3)
        flat = env(t, 0.05, 1.5, 0.12)
        self.crouch(p, 0.9 * flat)
        self.squash(p, 0.12 * flat)
        self.splay(p, flat)
        self.gills(p, -flat)
        p.add("tail", r=(0, -50 * flat, 0)).add("tail2", r=(0, -60 * flat, 0))
        p.add("head", r=(6 * flat, 0, 0), t=(0, -0.4 * flat, 0))
        peek = env(t, 1.5, 3.2, 0.4)
        p.add("head", r=(-10 * peek, 0, 8 * peek))
        self.gills(p, 0.5 * peek * (0.5 + 0.5 * sw(t, 0.8)))
        look = env(t, 1.7, 3.1, 0.5)
        return self.F, (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, t < 0.25 or self.blinks(t, 1.45)

    def settled(self, t):
        """Draped over your shoulder, legs anyhow, tail hanging."""
        p = self.splay(self.sitting(t, 1.9), 1.0)
        return p.add("tail", r=(-35, 0, 0)).add("tail2", r=(-12, 0, 0))

    def dozing(self, t):
        p = self.splay(self.asleep(t), 1.0)
        return p.add("tail", r=(-35, -30, 0)).add("tail2", r=(-12, -30 + 6 * sw(t, 2.5), 0))

    def wake(self, t):
        """One frill perks up, then the other; a long S of a stretch, a yawn, a wiggle."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.5) / 0.7))
        p.add("gillR", r=(0, 0, 26 * bump(t, 0.3, 0.75))).add("gillL", r=(0, 0, -26 * bump(t, 0.7, 1.15)))
        st = env(t, 1.3, 2.3, 0.25)
        s = math.sin((t - 1.3) * TAU / 1.0)
        p.add("body", r=(0, 12 * s * st, 0)).add("head", r=(0, -14 * s * st, 0)).add("tail", r=(0, -30 * s * st, 0))
        yawn = bump(t, 2.2, 2.9)
        p.add("head", r=(-20 * yawn, 0, 0))
        self.wiggle(p, t, env(t, 2.85, 3.3, 0.15), 0.3)
        return self.P, (0, 0, 0), p, t < 0.6 or yawn > 0.5


# ---------------------------------------------------------------- dragon

class Dragon(Acting):
    MID, TOP = 8.0, (0, 17, 5)
    SNOUT = (0, 9.5, 11)
    GREY = (236, 238, 242)

    def puff(self, t, t0, n=4, power=1.0, up=0.0):
        """A puff of smoke from the snout."""
        for i in range(n):
            side = ((i * 37) % 5 - 2) * 0.5
            self.rise(SMOKE, t, t0 + i * 0.06, 0.9 + 0.08 * i, self.at(self.SNOUT, (0, up, 0)),
                      (side * power, 2.0 + 0.5 * i + up * 0.6, (6.5 - i * 0.6) * power), (1.8, 5.0 * power), self.GREY, wob=0.3)

    def idle(self, t):
        """Flaps on the spot; every round it draws a breath and huffs out a little puff of smoke."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.standing(t, T)
        inh, out = bump(tt, 3.0, 3.9), bump(tt, 3.85, 4.25)
        p.add("head", r=(-16 * inh + 10 * out, 0, 0), t=(0, 0, 1.0 * out))
        p.add("body", s=(1 + 0.06 * inh, 1 + 0.05 * inh, 1 + 0.06 * inh))
        self.puff(tt, 3.95, n=2, power=0.6)
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.3, 4.9)

    def special(self, t):
        """A loop the loop on hard wing beats, then the showpiece: rears its head back, swells, and blows the biggest
        puff it has - which pushes it backwards."""
        p = self.standing(t, amp=1 + 0.4 * env(t, 0.2, 1.9, 0.2))
        u = prog(t, 0.5, 1.2)
        b = TAU * ease(u)
        p.about("pet", (-360 * ease(u), 0, 0), (0, self.mid, 0))
        inh = bump(t, 2.0, 2.85)
        blow = bump(t, 2.75, 3.2)
        p.add("head", r=(-22 * inh + 14 * blow, 0, 0), t=(0, 0, 1.4 * blow))
        p.add("body", s=(1 + 0.1 * inh, 1 + 0.08 * inh, 1 + 0.1 * inh))
        p.add("wingR", r=(0, 0, 18 * inh)).add("wingL", r=(0, 0, -18 * inh))
        self.puff(t, 2.85, n=6, power=1.25)
        proud = env(t, 3.4, 4.2, 0.25)
        self.wag(p, t, 0.3, 26, k=proud)
        p.add("head", r=(-10 * proud, 0, 6 * sw(t, 0.8) * proud))
        off = self.ahead(4 * math.sin(b) - 2.2 * bump(t, 2.8, 3.6))
        return self.at(self.F, (off[0], 4 * (1 - math.cos(b)), off[2])), (0, self.yaw0, 0), p, 3.4 < t < 4.0

    def kill(self, t):
        """Roars at the sky, wings high, three smoke rings going up; then two victory spins, climbing."""
        p = self.standing(t)
        roar = env(t, 0.15, 1.5, 0.2)
        p.add("head", r=(-34 * roar, 0, 0))
        p.add("wingR", r=(0, 0, 30 * roar)).add("wingL", r=(0, 0, -30 * roar))
        p.add("pet", r=(-10 * roar, 0, 0))
        self.front(p, -30 * roar)
        for t0 in (0.4, 0.75, 1.1):
            self.rise(SMOKE, t, t0, 0.85, (0, 14, 9), (0, 6, 2), (1.4, 3.3), self.GREY, wob=0.3)
        u = prog(t, 1.6, 1.2)
        self.hearts(t, 2.6, self.TOP, n=3)
        return self.at(self.F, (0, 5 * math.sin(math.pi * u), 0)), (0, self.yaw0 + 720 * ease(u), 0), p, 2.8 < t < 3.3

    def hit(self, t):
        """Knocked tumbling backwards, flaps like mad to catch itself, snorts an angry puff - then looks round, worried."""
        frantic = env(t, 0.2, 1.3, 0.2)
        p = self.standing(t).mix(self.standing(t, rate=2.0, amp=1.3), frantic)
        tumble = bump(t, 0.0, 0.7)
        p.about("pet", (-45 * tumble, 0, 14 * tumble), (0, self.mid, 0))
        p.add("head", r=(8 * bump(t, 1.3, 1.6), 0, 0))
        self.puff(t, 1.38, n=2, power=0.5)
        look = env(t, 1.6, 3.1, 0.5)
        p.add("tail", r=(-20 * look, 0, 0)).add("head", r=(0, 0, 10 * look))
        back = -2.5 * ease(prog(t, 0, 0.4)) + 2.5 * ease(prog(t, 2.2, 0.8))
        off = self.ahead(back)
        return self.at(self.F, (off[0], -3.5 * bump(t, 0.05, 0.9), off[2])), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, t < 0.5

    def settled(self, t):
        return self.sitting(t, 1.9).add("tail", r=(0, 50, 0)).add("tail2", r=(0, 45, 0))

    def dozing(self, t):
        return self.asleep(t).add("tail", r=(0, 40, 0)).add("tail2", r=(0, 45, 0))

    def perch(self, t):
        """Glides down on spread wings, flares them to brake, lands and folds up, tail curling round."""
        pos, yaw, u = self.to_shoulder(t, 0.1, 1.25, 2.5)
        flare = bump(t, 0.9, 1.5)
        p = self.standing(t, amp=0.25)
        p.add("pet", r=(-22 * flare, 0, 0))
        p.add("wingR", r=(0, 0, 14 + 30 * flare)).add("wingL", r=(0, 0, -14 - 30 * flare))
        p.add("tail", r=(20 * flare, 0, 0))
        p = p.mix(self.settled(t), ease((t - 1.3) / 0.6))
        self.squash(p, 0.1 * bump(t, 1.35, 1.7))
        return pos, (0, yaw, 0), p, 3.0 <= t < 3.13

    def sleep(self, t):
        pos, rot, p, blink = super().sleep(t)
        if t > 1.6:   # a wisp of smoke with every breath out
            self.rise(SMOKE, (t - 1.6) % 2.5, 0.0, 1.5, (0, 7, 10), (0.8, 4.5, 1.5), (0.9, 2.6), self.GREY, wob=0.2)
        return pos, rot, p, blink

    def wake(self, t):
        """A huge yawn that ends in a smoky hiccup, which surprises it; stretches both wings right out, and shakes."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.3) / 0.6))
        yawn = bump(t, 0.8, 1.7)
        p.add("head", r=(-28 * yawn + 12 * bump(t, 1.6, 1.95), 0, 0), s=(1, 1 + 0.06 * yawn, 1))
        self.puff(t, 1.5, n=2, power=0.5, up=2.0)
        stretch = bump(t, 1.9, 2.9)
        p.add("wingR", r=(0, 0, 82 * stretch)).add("wingL", r=(0, 0, -82 * stretch))
        p.add("body", s=(1, 1 + 0.05 * stretch, 1))
        p.add("tail", r=(0, -40 * stretch, 0)).add("tail2", r=(0, -40 * stretch, 0))
        self.shake(p, t, env(t, 2.85, 3.3, 0.15))
        return self.P, (0, 0, 0), p, t < 0.45 or (yawn > 0.4 and t < 1.55)


# ---------------------------------------------------------------- dolphin

class Dolphin(Acting):
    MID, TOP = 3.5, (0, 8, 1)
    BLOW = (0, 6.6, 2.4)
    SEA = (205, 238, 255)

    def beat(self, p, t, period, k):
        p.add("tail", r=(26 * sw(t, period) * k, 0, 0)).add("tail2", r=(32 * sw(t, period, -0.2) * k, 0, 0))
        return p

    def clap(self, p, k):
        return p.add("wingR", r=(0, -50 * k, 0)).add("wingL", r=(0, 50 * k, 0))

    def chatter(self, p, t, k):
        """Head up, clicking."""
        return p.add("pet", r=(-8 * k + 7 * sw(t, 0.2) * k, 0, 0))

    def bubbles(self, t, t0, n=5, gap=0.12):
        for i in range(n):
            self.rise(BUBBLE, t, t0 + i * gap, 0.9, (((i * 3) % 5 - 2) * 0.7, 2.5, -7), (0, 3.5, -2), (0.9, 1.9), self.SEA, wob=0.3)

    def idle(self, t):
        """Swims on the spot in slow arcs; chatters at you; rolls right over, just because."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.standing(t, T)
        self.chatter(p, t, env(tt, 2.0, 2.8, 0.1))
        p.about("pet", (0, 0, 360 * ease(prog(tt, 4.0, 1.0))), (0, self.mid, 0))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.2, 5.3)

    def move(self, t):
        """Porpoising: up and over in one long arc per loop, nose leading, three beats of the tail."""
        a = TAU * t / MOVE_T
        p = Pose()
        p.add("pet", t=(0, 1.7 * math.sin(a), 0), r=(-13 * math.cos(a), 0, 0))
        p.add("body", r=(4 * sw(t, MOVE_T / 3, 0.2), 0, 0))
        self.beat(p, t, MOVE_T / 3, 0.9)
        p.add("wingR", r=(0, 22, -8 + 4 * sw(t, MOVE_T / 3))).add("wingL", r=(0, -22, 8 - 4 * sw(t, MOVE_T / 3)))
        return (0, 0, 0), (0, 0, 0), p, False

    def special(self, t):
        """Dips down for the run-up, bursts up high on fast tail beats, a forward somersault at the top, a corkscrew on
        the way down, bubbles trailing; then chatters, flippers clapping."""
        p = self.standing(t, 6.0, 0.5)
        u = prog(t, 0.9, 1.9)
        y = -3 * bump(t, 0.2, 0.95) + 11 * math.sin(math.pi * u) - 1.2 * bump(t, 2.8, 3.2)
        pitch = 20 * bump(t, 0.2, 0.65) - 45 * bump(t, 0.7, 1.25) + 360 * ease(prog(t, 1.4, 0.8)) + 30 * bump(t, 2.2, 2.85)
        p.about("pet", (pitch, 0, 360 * ease(prog(t, 2.15, 0.65))), (0, self.mid, 0))
        self.beat(p, t, 0.22, env(t, 0.6, 2.8, 0.2))
        self.bubbles(t, 0.9, n=7)
        ch = env(t, 3.3, 4.1, 0.12)
        self.chatter(p, t, ch)
        self.clap(p, ch * (0.5 + 0.5 * sw(t, 0.2)))
        return self.at(self.F, (0, y, 0)), (0, self.yaw0, 0), p, 3.3 < t < 4.0

    def kill(self, t):
        """Tail-walks: up on end, backwards and forwards on a furiously beating tail, flippers clapping; spins and drops."""
        p = self.standing(t, 6.0, 0.4)
        up = env(t, 0.2, 2.3, 0.3)
        p.about("pet", (-78 * up, 0, 0), (0, self.mid, -2))
        self.beat(p, t, 0.15, up)
        self.clap(p, up * (0.5 + 0.5 * sw(t, 0.3)))
        self.hearts(t, 0.8, (0, 12, 0))
        self.bubbles(t, 2.3, n=4)
        y = 2.5 * up + 0.6 * abs(sw(t, 0.3)) * up + arc(t, 2.3, 0.7, 3.0)
        off = self.ahead(-3.5 * math.sin(math.pi * prog(t, 0.4, 1.8)))
        return self.at(self.F, (off[0], y, off[2])), (0, self.yaw0 + 360 * ease(prog(t, 2.3, 0.7)), 0), p, 0.5 < t < 2.2

    def hit(self, t):
        """Shies back, arching; swims one tight nervous circle, then comes in close and tilts its head at you."""
        p = self.standing(t, 6.0, 0.5)
        jolt = bump(t, 0.0, 0.6)
        p.add("pet", r=(-18 * jolt, 0, 0))
        p.add("tail", r=(-25 * jolt, 0, 0))
        a = TAU * ease(prog(t, 0.6, 1.1))
        self.beat(p, t, 0.2, env(t, 0.5, 1.8, 0.15))
        look = env(t, 1.8, 3.2, 0.45)
        p.add("pet", r=(0, 0, 12 * look * sw(t, 1.4)))
        yaw = self.yaw0 + math.degrees(a) + (self.to_you - self.yaw0) * look
        back = self.ahead(-3 * ease(prog(t, 0, 0.3)) + 3 * ease(prog(t, 2.6, 0.7)))
        ring = self.circle(a, 2.0)
        near = self.ahead(1.5 * look, yaw=self.to_you)
        return self.at(self.F, (back[0] + ring[0] + near[0], 2 * bump(t, 0, 0.8), back[2] + ring[2] + near[2])), (0, yaw, 0), p, t < 0.3

    def settled(self, t):
        """Lying along your shoulder, flippers out, tail curled to one side."""
        b = sw(t, 1.9)
        p = Pose().add("pet", t=(0, -1, 0)).add("body", s=(1 + 0.012 * b, 1 + 0.03 * b, 1))
        p.add("wingR", r=(0, 0, -10 + 3 * b)).add("wingL", r=(0, 0, 10 - 3 * b))
        return p.add("tail", r=(4 * b, 35, 0)).add("tail2", r=(6 * sw(t, 1.9, 0.2), 40, 0))

    def dozing(self, t):
        b = sw(t, 2.5)
        p = Pose().add("pet", t=(0, -1, 0), r=(3, 0, 5)).add("body", s=(1 + 0.015 * b, 1 + 0.045 * b, 1))
        p.add("wingR", r=(0, 30, -14)).add("wingL", r=(0, -30, 14))
        return p.add("tail", r=(0, 48, 0)).add("tail2", r=(0, 52, 0))

    def perch(self, t):
        """Swims up and over in one arc and settles along your shoulder."""
        pos, yaw, u = self.to_shoulder(t, 0.1, 1.4, 4.0)
        p = self.standing(t, 6.0, 0.5)
        v = prog(t, 0.1, 1.4)
        p.add("pet", r=(-28 * math.cos(math.pi * v) * math.sin(math.pi * v) ** 0.5, 0, 0))
        self.beat(p, t, 0.25, math.sin(math.pi * v))
        p = p.mix(self.settled(t), ease((t - 1.3) / 0.6))
        self.squash(p, 0.1 * bump(t, 1.5, 1.85))
        return pos, (0, yaw, 0), p, 3.0 <= t < 3.13

    def sleep(self, t):
        """Sleeps like a cartoon: a bubble swelling from its blowhole with each breath, then drifting off."""
        yawn = bump(t, 0.15, 0.95)
        p = self.settled(t).mix(self.dozing(t), ease((t - 0.8) / 1.0))
        p.add("pet", r=(-10 * yawn, 0, 0))
        if t > 1.5:
            u = ((t - 1.5) / 2.5) % 1.0
            if u < 0.6:
                g = u / 0.6
                self.spr(BUBBLE, self.at(self.BLOW, (0, 0.6 + 1.2 * g, 0)), 0.8 + 2.4 * g, 0.9, self.SEA)
            else:
                g = (u - 0.6) / 0.4
                self.spr(BUBBLE, self.at(self.BLOW, (1.2 * g, 1.8 + 6 * g, 0)), 3.2, 0.9 * (1 - g), self.SEA)
        return self.P, (0, 0, 0), p, t > 1.0 or yawn > 0.5

    def wake(self, t):
        """The bubble pops and it starts awake: two flicks of the tail, an arching stretch, a waggle of the flippers."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.45) / 0.3))
        if t < 0.4:
            self.spr(BUBBLE, self.at(self.BLOW, (0, 1.8, 0)), 3.2 + 2.0 * t, 0.9, self.SEA)
        self.rise(STAR, t, 0.4, 0.35, self.at(self.BLOW, (0, 2, 0)), (0, 1, 0), (1.5, 3.2), WHITE)
        p.add("pet", t=(0, 0.8 * bump(t, 0.4, 0.75), 0))
        flick = bump(t, 0.8, 1.1) + bump(t, 1.15, 1.45)
        p.add("tail", r=(30 * flick, 0, 0)).add("tail2", r=(20 * flick, 0, 0))
        st = bump(t, 1.5, 2.45)
        p.add("pet", r=(-14 * st, 0, 0))
        p.add("tail", r=(25 * st, -35 * st, 0)).add("tail2", r=(10 * st, -40 * st, 0))
        wv = env(t, 2.4, 3.1, 0.15)
        p.add("wingR", r=(0, 0, 20 * sw(t, 0.2) * wv)).add("wingL", r=(0, 0, 20 * sw(t, 0.2) * wv))
        self.chatter(p, t, env(t, 2.7, 3.2, 0.12))
        return self.P, (0, 0, 0), p, t < 0.4


# ---------------------------------------------------------------- hamster

class Hamster(Acting):
    MID, TOP = 4.5, (0, 10, 1)
    HAUNCH = (0, 1, -2)

    def cheeks(self, p, right, left=None):
        """Cheek pouches: 0 as they are, 1 stuffed full, below 0 sucked in."""
        left = right if left is None else left
        p.add("cheekR", s=(1 + 1.5 * right, 1 + 0.3 * right, 1 + 0.3 * right))
        return p.add("cheekL", s=(1 + 1.5 * left, 1 + 0.3 * left, 1 + 0.3 * left))

    def ball(self, p, k):
        for leg in LEGS:
            p.add(leg, s=(1, 1 - 0.7 * k, 1))
        return self.ears(p, back=40 * k)

    def idle(self, t):
        """Nibbles at something held in both paws, cheeks working; then stands up to sniff the air."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        nib = env(tt, 0.8, 2.6, 0.25)
        self.rear(p, nib, 10)
        self.front(p, -72 * nib)
        p.add("body", r=(1.6 * sw(t, 0.15) * nib, 0, 0))
        self.cheeks(p, 0.25 * nib * (0.5 + 0.5 * sw(t, 0.3)))
        sniff = env(tt, 3.6, 5.0, 0.3)
        self.rear(p, sniff, 24)
        self.front(p, 20 * sniff)
        p.add("body", r=(1.0 * sw(t, 0.2) * sniff, 14 * sw(t, 1.0) * sniff, 0))
        p.add("earR", r=(0, 0, -14 * bump(tt, 3.1, 3.3)))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 0.4, 3.2, 5.5)

    def move(self, t):
        pos, rot, p, _ = super().move(t)
        p.add("pet", r=(4, 0, 0))
        return pos, rot, p, False

    def special(self, t):
        """Revs its legs on the spot, tucks into a ball and somersaults forward twice over, and back again; ends up
        dizzy and proud, cheeks blown out."""
        p = self.life(t, 4.5, 0.4)
        rev = env(t, 0.15, 0.8, 0.1)
        self.trot(p, t, 0.1, 45 * rev)
        p.add("pet", r=(6 * rev, 0, 0))
        u1, u2 = ease(prog(t, 0.8, 0.9)), ease(prog(t, 2.1, 0.9))
        pitch = 720 * (u1 - u2)
        ball = env(t, 0.75, 1.75, 0.12) + env(t, 2.05, 3.05, 0.12)
        self.ball(p, ball)
        p.about("pet", (pitch, 0, 0), (0, self.mid, 0))
        p.add("pet", t=(0, 1.0 * abs(math.sin(math.radians(2 * pitch))) * ball, 0))
        p.add("pet", r=(0, 0, 6 * math.sin(t * 20) * env(t, 3.05, 3.4, 0.1)))
        proud = env(t, 3.3, 4.2, 0.2)
        self.cheeks(p, proud)
        self.rear(p, proud, 8)
        off = self.ahead(6 * (u1 - u2))
        return self.at(self.F, off), (0, self.yaw0, 0), p, 3.3 < t < 4.1

    def kill(self, t):
        """A cheek dance: hops from side to side puffing one cheek, then the other; a spinning star jump; both cheeks."""
        p = self.life(t, 3.5, 0.4)
        y, side, kr, kl = 0.0, 0.0, 0.0, 0.0
        for i, t0 in enumerate((0.15, 0.6, 1.05, 1.5)):
            a = arc(t, t0, 0.4)
            y += 2.5 * a
            way = 1 if i % 2 == 0 else -1
            side += way * 1.6 * a
            kr += a if way > 0 else 0
            kl += a if way < 0 else 0
            p.add("body", r=(0, 0, -10 * way * a))
        u, a = prog(t, 2.0, 0.7), arc(t, 2.0, 0.7)
        y += 6 * a
        p.add("legFR", r=(-30 * a, 0, 40 * a)).add("legFL", r=(-30 * a, 0, -40 * a))
        p.add("legBR", r=(30 * a, 0, 40 * a)).add("legBL", r=(30 * a, 0, -40 * a))
        both = bump(t, 2.8, 3.35)
        self.cheeks(p, kr + both, kl + both)
        self.squash(p, 0.1 * bump(t, 2.7, 2.95))
        self.hearts(t, 2.2, self.TOP)
        off = self.ahead(0, side=side)
        return self.at(self.F, (off[0], y, off[2])), (0, self.yaw0 + 360 * ease(u), 0), p, 2.8 < t < 3.3

    def hit(self, t):
        """Freezes bolt upright, cheeks sucked in - then bolts twice round a tiny circle, stops, and peers up at you."""
        p = self.life(t, 3.5, 0.3)
        frz = env(t, 0.05, 0.8, 0.08)
        self.rear(p, frz, 26)
        self.front(p, 20 * frz)
        self.cheeks(p, -0.4 * frz)
        self.ears(p, back=-12 * frz)
        run = env(t, 0.8, 1.9, 0.12)
        a = 2 * TAU * ease(prog(t, 0.8, 1.1))
        self.trot(p, t, 0.1, 45 * run)
        p.add("pet", r=(5 * run, 0, -10 * run))
        look = env(t, 2.0, 3.2, 0.4)
        self.rear(p, look, 14)
        p.add("body", r=(1.2 * sw(t, 0.18) * look, 0, 0))
        yaw = self.yaw0 + math.degrees(a) + (self.to_you - self.yaw0) * look
        return self.at(self.F, self.circle(a, 2.5)), (0, yaw, 0), p, t < 0.1

    def settled(self, t):
        p = self.sitting(t, 1.9)
        return self.cheeks(p, 0.15 * (0.5 + 0.5 * sw(t, 0.38)))

    def dozing(self, t):
        """Rolled up in a ball, breathing fast as hamsters do."""
        p = self.loaf()
        b = sw(t, 1.25)
        p.add("body", s=(1.08, 0.9 + 0.03 * b, 1.08))
        return self.ears(p, back=50)

    def wake(self, t):
        """An ear twitches; a yawn and a stretch with both paws out; a quick wash of the face; cheeks out and in."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.4) / 0.5))
        p.add("earL", r=(0, 0, 16 * (bump(t, 0.15, 0.32) + bump(t, 0.34, 0.5))))
        bow = bump(t, 0.8, 1.7)
        p.add("pet", r=(12 * bow, 0, 0), t=(0, 0.5 * bow, 0))
        p.add("legFR", r=(-45 * bow, 0, 0), s=(1, 1 + 1.8 * bow, 1)).add("legFL", r=(-45 * bow, 0, 0), s=(1, 1 + 1.8 * bow, 1))
        wash = env(t, 1.8, 2.7, 0.15)
        rub = sw(t, 0.2) * wash
        p.add("legFR", r=(-80 * wash + 16 * rub, 0, 0), s=(1, 1 + 1.8 * wash, 1)).add("legFL", r=(-80 * wash + 16 * rub, 0, 0), s=(1, 1 + 1.8 * wash, 1))
        p.add("body", r=(5 * rub, 0, 0))
        self.cheeks(p, bump(t, 2.8, 3.25))
        return self.P, (0, 0, 0), p, t < 0.5 or 0.9 < t < 1.6


# ---------------------------------------------------------------- chameleon

class Chameleon(Acting):
    MID, TOP = 4.5, (0, 11, 5)

    def eyes(self, p, right, left):
        """Each eye turns on its own (degrees round its turret)."""
        return p.add("eyeR", r=(right, 0, 0)).add("eyeL", r=(left, 0, 0))

    def tongue(self, p, d):
        """The tongue d units out of the mouth."""
        return p.add("tongue", s=(1, 1, 1 + 2 * d)).add("tip", t=(0, 0, d))

    def rock(self, p, t, period, k=1.0):
        """The chameleon walk: rocking to and fro like a leaf in the wind."""
        r = sw(t, period)
        return p.add("pet", t=(0, 0, 0.55 * r * k), r=(1.5 * r * k, 0, 0))

    def idle(self, t):
        """Rocks gently on the spot, each eye wandering off on its own."""
        T = IDLE_T
        p = self.rock(self.life(t, T, 0.5), t, 1.5)
        self.eyes(p, 50 * sw(t, T / 2, 0.1) + 20 * sw(t, T / 3), -45 * sw(t, T / 3, 0.4) + 25 * sw(t, T / 2, 0.7))
        p.add("tail", r=(4 * sw(t, T / 2), 0, 0))
        return (0, 0, 0), (0, 0, 0), p, False

    def move(self, t):
        """Two careful steps a loop, rocking forward and back before each, eyes scanning."""
        pos, rot, p, _ = super().move(t)
        self.rock(p, t, MOVE_T / 2)
        self.eyes(p, 40 * sw(t, MOVE_T), -40 * sw(t, MOVE_T / 2))
        return pos, rot, p, False

    def special(self, t):
        """Both eyes swing forward and lock on; it rocks back, and the tongue shoots out and snaps home. Chews, gulps,
        and lets its eyes roll with pleasure."""
        p = self.life(t, 4.5, 0.4)
        aim = env(t, 0.2, 1.5, 0.25)
        back = bump(t, 0.7, 1.4)
        p.add("pet", t=(0, 0, -1.2 * back))
        self.crouch(p, 0.4 * back)
        d = 9 * (ease(prog(t, 1.35, 0.08)) - ease(prog(t, 1.55, 0.15)))
        self.tongue(p, d)
        p.add("head", t=(0, 0, 0.6 * bump(t, 1.33, 1.5)), r=(4 * back - 8 * bump(t, 1.6, 1.9), 0, 0))
        self.rise(STAR, t, 1.42, 0.4, (0, 4, 17), (0, 1, 0), (1.2, 2.5), GOLD)
        chew = env(t, 1.8, 3.0, 0.15)
        p.add("head", r=(3 * sw(t, 0.28) * chew, 0, 0), t=(0, 0.25 * sw(t, 0.28) * chew, 0))
        gulp = bump(t, 3.0, 3.4)
        p.add("body", s=(1 + 0.06 * gulp, 1 - 0.05 * gulp, 1 + 0.06 * gulp)).add("head", r=(-6 * gulp, 0, 0))
        happy = env(t, 3.3, 4.2, 0.25)
        spin = 360 * ease(prog(t, 3.3, 0.9))
        self.eyes(p, -60 * aim + spin, -60 * aim - spin)
        p.add("tail", r=(18 * sw(t, 0.45) * happy, 0, 0))
        return self.F, (0, self.yaw0, 0), p, False

    def kill(self, t):
        """A slow-motion dance: sways from side to side lifting its feet high, eyes rolling in opposite directions,
        the tip of its tongue out."""
        p = self.life(t, 3.5, 0.4)
        d = env(t, 0.15, 2.7, 0.25)
        s = sw(t, 0.7)
        p.add("pet", r=(0, 0, 12 * s * d))
        p.add("legFR", r=(-40 * max(0, s) * d, 0, 0)).add("legBR", r=(-40 * max(0, s) * d, 0, 0))
        p.add("legFL", r=(-40 * max(0, -s) * d, 0, 0)).add("legBL", r=(-40 * max(0, -s) * d, 0, 0))
        spin = 720 * ease(prog(t, 0.2, 2.6))
        self.eyes(p, spin, -spin)
        p.add("tail", r=(22 * abs(s) * d, 0, 0))
        self.tongue(p, 0.9 * env(t, 1.0, 2.6, 0.2))
        self.hearts(t, 1.0, self.TOP)
        return self.at(self.F, (0, arc(t, 2.75, 0.45, 2.5), 0)), (0, self.yaw0, 0), p, False

    def hit(self, t):
        """Freezes mid-step, pressed low and leaning away, one eye snapped backwards and one on you; then turns, very
        slowly, the tip of its tongue showing."""
        p = self.life(t, 3.5, 0.3)
        frz = env(t, 0.05, 1.6, 0.1)
        self.squash(p, 0.1 * frz)
        self.crouch(p, 0.6 * frz)
        p.add("pet", t=(0, 0, -0.8 * frz), r=(0, 0, -5 * frz))
        p.add("body", r=(0, 0, 1.5 * sw(t, 0.07) * frz))
        self.eyes(p, 120 * frz, -40 * frz)
        look = env(t, 1.7, 3.2, 0.5)
        self.trot(p, t, 0.5, 16 * env(t, 1.7, 2.6, 0.2))
        self.tongue(p, 0.8 * env(t, 2.2, 3.1, 0.15))
        return self.F, (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, False

    def cling(self, p):
        p.add("legFR", r=(0, 0, 25)).add("legBR", r=(0, 0, 25)).add("legFL", r=(0, 0, -25)).add("legBL", r=(0, 0, -25))
        return p.add("tail", r=(-20, 0, 0))

    def settled(self, t):
        """Clinging on with all four feet, eyes still wandering."""
        p = self.cling(self.sitting(t, 1.9))
        return self.eyes(p, 40 * sw(t, 1.9), -35 * sw(t, 1.9, 0.4))

    def dozing(self, t, right=1.0, left=1.0):
        """Eyes shut to slits (each on its own: it wakes one eye at a time)."""
        p = self.cling(self.asleep(t))
        p.add("eyeR", r=(90 * right, 0, 0), s=(1, 1 - 0.65 * right, 1))
        return p.add("eyeL", r=(90 * left, 0, 0), s=(1, 1 - 0.65 * left, 1))

    def wake(self, t):
        """One eye opens and swivels right round on watch while the other sleeps on; then that one too; a yawn with the
        tongue lolling out, and a stretch of the tail."""
        right, left = 1 - ease(prog(t, 0.3, 0.25)), 1 - ease(prog(t, 1.3, 0.25))
        p = self.dozing(t, right, left).mix(self.settled(t), ease((t - 1.4) / 0.6))
        p.add("eyeR", r=(360 * ease(prog(t, 0.6, 0.8)), 0, 0))
        yawn = bump(t, 1.9, 2.8)
        self.tongue(p, 2.2 * yawn)
        p.add("head", r=(-14 * yawn, 0, 0))
        p.add("tail", r=(-35 * bump(t, 2.6, 3.3), 0, 0))
        return self.P, (0, 0, 0), p, False


# ---------------------------------------------------------------- seal

class Seal(Acting):
    MID, TOP = 3.0, (0, 9, 5)
    HAUNCH = (0, 0.5, -4)

    def clap(self, p, k):
        return p.add("legFR", r=(0, -72 * k, 0)).add("legFL", r=(0, 72 * k, 0))

    def up(self, p, k, angle=52.0):
        """Reared up on its tail end, head kept level."""
        self.rear(p, k, angle)
        return p.add("head", r=(angle * 0.75 * k, 0, 0))

    def idle(self, t):
        """Sniffs the air, whiskers going; rolls a little on one side to pat itself with a flipper."""
        T, tt = IDLE_T, t % IDLE_T
        p = self.life(t, T)
        sniff = env(tt, 2.2, 3.6, 0.35)
        p.add("head", r=(-22 * sniff + 2 * sw(t, 0.25) * sniff, 12 * sw(t, 1.0) * sniff, 0))
        pat = env(tt, 4.2, 5.4, 0.2)
        p.add("pet", r=(0, 0, 12 * pat))
        p.add("legFR", r=(0, 0, (25 + 18 * sw(t, 0.2)) * pat))
        p.add("tail", r=(12 * sw(t, T / 4), 0, 0))
        return (0, 0, 0), (0, 0, 0), p, self.blinks(tt, 1.0, 3.9, 5.6)

    def move(self, t):
        """Galumphs: heaves itself forward off its flippers, body bunching and stretching like an inchworm."""
        pos, rot, p, _ = super().move(t)
        u = (t / (MOVE_T / 3)) % 1.0
        h = math.sin(math.pi * u / 0.68) if u < 0.68 else 0.0
        p.add("body", s=(1, 1 + 0.05 * h, 1 + 0.08 * h))
        p.add("head", r=(-8 * h, 0, 0))
        p.add("legFR", r=(0, 26 * h - 8, 14 * h)).add("legFL", r=(0, -26 * h + 8, -14 * h))
        p.add("tail", r=(18 * h, 0, 0))
        return pos, rot, p, False

    def special(self, t):
        """The show seal: rears up tall, claps its flippers five times, barking along, turns a pirouette on its tail and
        flops back down with a bounce of its belly."""
        p = self.life(t, 4.5, 0.4)
        self.up(p, env(t, 0.3, 3.4, 0.3))
        cw = env(t, 0.8, 2.3, 0.1)
        beat = 0.5 + 0.5 * sw(t, 0.3, 0.25)
        self.clap(p, cw * beat)
        p.add("head", r=(-10 * cw * beat, 0, 0))
        for i, t0 in enumerate((0.95, 1.55, 2.15)):
            self.rise(NOTE, t, t0, 0.9, (2.5 * (1 if i % 2 == 0 else -1), 11, 4), (2 * (1 if i % 2 == 0 else -1), 5, 0), (1.6, 2.6), self.tint, wob=0.3)
        p.add("legFR", r=(0, 0, 20 * bump(t, 2.4, 3.3))).add("legFL", r=(0, 0, -20 * bump(t, 2.4, 3.3)))
        self.squash(p, 0.15 * bump(t, 3.5, 3.9))
        return self.at(self.F, (0, arc(t, 3.8, 0.3, 1.0), 0)), (0, self.yaw0 + 360 * ease(prog(t, 2.4, 0.9)), 0), p, 3.6 < t < 4.2

    def kill(self, t):
        """Spins twice round on its belly, flippers out like a propeller; then up, and two claps."""
        p = self.life(t, 3.5, 0.4)
        flat = env(t, 0.15, 1.8, 0.2)
        self.squash(p, 0.1 * flat)
        p.add("legFR", r=(0, 0, 18 * flat)).add("legFL", r=(0, 0, -18 * flat))
        p.add("head", r=(-12 * flat, 0, 0)).add("tail", r=(20 * flat, 0, 0))
        rear = env(t, 1.9, 3.1, 0.25)
        self.up(p, rear, 45)
        self.clap(p, rear * (0.5 + 0.5 * sw(t, 0.4)))
        self.hearts(t, 2.0, (0, 11, 3))
        return self.F, (0, self.yaw0 + 720 * ease(prog(t, 0.2, 1.5)), 0), p, 2.0 < t < 3.0

    def hit(self, t):
        """Flinches flat with its head down, trembling; then props itself up to look at you with its head on one side."""
        p = self.life(t, 3.5, 0.3)
        flat = env(t, 0.05, 1.5, 0.1)
        self.squash(p, 0.14 * flat)
        p.add("head", r=(16 * flat, 0, 0), t=(0, -0.8 * flat, 0))
        p.add("body", r=(0, 0, 1.5 * sw(t, 0.07) * flat))
        p.add("legFR", r=(0, 35 * flat, 0)).add("legFL", r=(0, -35 * flat, 0))
        peek = env(t, 1.5, 3.2, 0.4)
        self.up(p, peek, 28)
        p.add("head", r=(0, 0, 10 * peek * sw(t, 1.3)))
        look = env(t, 1.7, 3.1, 0.5)
        return self.at(self.F, (0, arc(t, 0, 0.25, 1.2), 0)), (0, self.yaw0 + (self.to_you - self.yaw0) * look, 0), p, t < 0.3

    def settled(self, t):
        p = self.life(t, 1.9, 0.7)
        return p.add("tail", r=(0, 30, 0))

    def dozing(self, t):
        """Flat out, chin down, flippers tucked."""
        b = sw(t, 2.5)
        p = Pose().add("body", s=(1 + 0.015 * b, 1 + 0.045 * b, 1 + 0.015 * b))
        p.add("head", r=(14 + 1.5 * b, 0, 7), t=(0, -0.5, 0))
        p.add("legFR", r=(0, 40, 0)).add("legFL", r=(0, -40, 0))
        return p.add("tail", r=(0, 38, 0))

    def perch(self, t):
        """Heaves itself up in one great flop."""
        pos, yaw, u = self.to_shoulder(t, 0.3, 1.0, 5.0)
        a = arc(t, 0.3, 1.0)
        p = self.standing(t, 2.0)
        self.squash(p, 0.14 * bump(t, 0.0, 0.45))
        p.add("legFR", r=(0, 30 * a, 20 * a)).add("legFL", r=(0, -30 * a, -20 * a))
        p.add("tail", r=(25 * a, 0, 0)).add("head", r=(-14 * a, 0, 0))
        p = p.mix(self.settled(t), ease((t - 1.0) / 0.6))
        self.squash(p, 0.16 * bump(t, 1.25, 1.6) + 0.07 * bump(t, 1.6, 1.85))
        return pos, (0, yaw, 0), p, 3.0 <= t < 3.13

    def wake(self, t):
        """A cavernous yawn; props itself up with flippers spread wide, shakes, and waves one."""
        p = self.dozing(t).mix(self.settled(t), ease((t - 0.3) / 0.6))
        yawn = bump(t, 0.6, 1.5)
        p.add("head", r=(-34 * yawn, 0, 0), s=(1, 1 + 0.06 * yawn, 1))
        st = bump(t, 1.5, 2.55)
        self.up(p, st, 30)
        p.add("legFR", r=(0, 0, 25 * st)).add("legFL", r=(0, 0, -25 * st))
        self.shake(p, t, env(t, 2.5, 3.0, 0.15))
        p.add("legFR", r=(0, 0, 32 * abs(sw(t, 0.36)) * env(t, 2.95, 3.4, 0.1)))
        return self.P, (0, 0, 0), p, t < 0.4 or yawn > 0.45


SPECIES = {"fox": Fox, "cat": Cat, "bunny": Bunny, "frog": Frog, "turtle": Turtle, "bee": Bee, "capybara": Capybara, "drone": Drone,
           "salamander": Salamander, "dragon": Dragon, "dolphin": Dolphin, "hamster": Hamster, "chameleon": Chameleon, "seal": Seal}


def animator(meta, bones):
    return SPECIES.get(meta["id"], Animator)(meta, bones)

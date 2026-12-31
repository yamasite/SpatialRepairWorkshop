"""Render the workbench's close-miked diagnostic cues as mono PCM assets."""
from math import exp, sin, pi
from pathlib import Path
from random import Random
from array import array
import wave

OUT = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
RATE = 22050


def render(name, duration, sample):
    rng = Random(1203)
    data = array("h")
    for i in range(int(duration * RATE)):
        t = i / RATE
        fade = min(1, t / .006, (duration - t) / .06)
        data.append(round(28000 * max(-1, min(1, sample(t, rng) * fade))))
    with wave.open(str(OUT / (name + ".wav")), "wb") as stream:
        stream.setparams((1, 2, RATE, 0, "NONE", ""))
        stream.writeframes(data.tobytes())


def ratchet(t, rng, loaded=False):
    period = .078 + t * .022 if loaded else .052 + t * .012
    pulse = exp(-((t % period) * 210))
    pawl = sin(2*pi*1110*t) + .27*sin(2*pi*1830*t)
    return .35*pulse*(pawl + rng.uniform(-.4,.4)) + (.07*sin(2*pi*(95+22*t)*t) if loaded else 0)


def receiver(t, rng, fault):
    programme = .18*sin(2*pi*392*t) + .10*sin(2*pi*494*t) + .08*sin(2*pi*587.3*t)
    if fault == "contact":
        return programme if .10 < t < .81 else (.3*exp(-180*abs(t-.81))*rng.uniform(-1,1))
    if fault == "dial":
        return (.34*rng.uniform(-1,1) if .33 < t < .61 else programme)
    return programme


if __name__ == "__main__":
    render("switch_click", .26, lambda t,r: .36 * exp(-80*t) * (sin(2*pi*1250*t) + .2*r.uniform(-1,1)))
    render("reel_free", 1.1, ratchet)
    render("reel_hold", 1.45, lambda t,r: ratchet(t,r,True))
    render("reel_slip", 1.45, lambda t,r: ratchet(t,r,True) if t < .55 else .22*sin(2*pi*(670-245*t)*t)*exp(-2*(t-.55)))
    for asset, fault in [("radio_break","contact"), ("radio_sweep","dial"), ("radio_lock","clear")]:
        render(asset, 1.05, lambda t,r: receiver(t,r,fault))

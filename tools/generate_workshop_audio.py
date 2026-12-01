#!/usr/bin/env python3
"""Compose original workshop music and effects; no external recordings or samples."""
import json
import wave
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
RATE = 22050
RNG = np.random.default_rng(20261201)
REPORT = []


def note(midi, duration, voice="keys"):
    t = np.arange(round(duration * RATE)) / RATE
    f = 440 * 2 ** ((midi - 69) / 12)
    if voice == "bass":
        tone = np.sin(2 * np.pi * f * t) + .18 * np.sin(4 * np.pi * f * t)
        envelope = (1 - np.exp(-t * 65)) * np.exp(-t * 2.2)
    else:
        tone = (np.sin(2 * np.pi * f * t) * np.exp(-t * 1.5)
                + .23 * np.sin(4 * np.pi * f * t) * np.exp(-t * 4)
                + .07 * np.sin(6 * np.pi * f * t) * np.exp(-t * 8))
        envelope = (1 - np.exp(-t * 180)) * np.exp(-t * 1.2)
    envelope *= np.minimum(1, (duration - t) / .06)
    return tone * envelope


def put(track, signal, at, gain=1, pan=0):
    # Circular summation makes sustained tails and reverb continuous across a music loop.
    ids = (np.arange(len(signal)) + round(at * RATE)) % len(track)
    if track.ndim == 1:
        np.add.at(track, ids, signal * gain)
    else:
        np.add.at(track[:, 0], ids, signal * gain * np.sqrt((1 - pan) / 2))
        np.add.at(track[:, 1], ids, signal * gain * np.sqrt((1 + pan) / 2))


def write(name, samples, loop=False):
    samples -= samples.mean(axis=0)
    samples *= .64 / max(np.max(np.abs(samples)), .001)
    if not loop:
        fade = min(128, len(samples) // 2)
        samples[:fade] *= np.linspace(0, 1, fade).reshape((-1,) + (1,) * (samples.ndim - 1))
        samples[-fade:] *= np.linspace(1, 0, fade).reshape((-1,) + (1,) * (samples.ndim - 1))
    pcm = np.round(samples * 32767).astype("<i2")
    path = ROOT / "app/src/main/res/raw" / (name + ".wav")
    with wave.open(str(path), "wb") as output:
        output.setnchannels(1 if samples.ndim == 1 else 2)
        output.setsampwidth(2)
        output.setframerate(RATE)
        output.writeframes(pcm.tobytes())
    REPORT.append({"file": str(path.relative_to(ROOT)), "seconds": len(samples) / RATE,
                   "channels": 1 if samples.ndim == 1 else 2, "peak": float(np.max(np.abs(samples))),
                   "rms": float(np.sqrt(np.mean(samples ** 2))), "loop": loop,
                   "loopBoundaryStep": float(np.max(np.abs(samples[-1] - samples[0]))) if loop else None})


def music():
    beat = 60 / 84
    length = 32 * beat
    song = np.zeros((round(length * RATE), 2))
    chords = [(60, 64, 67, 71), (57, 60, 64, 67), (62, 65, 69, 72), (55, 59, 62, 67)] * 2
    melody = [(76, 2), (74, 1), (72, 1), (71, 2), (69, 2), (69, 1), (72, 1), (74, 2),
              (71, 2), (67, 2), (72, 2), (76, 1), (79, 1), (76, 2), (72, 2),
              (74, 2), (72, 1), (69, 1), (71, 2), (67, 2)]
    for bar, chord in enumerate(chords):
        for step in range(8):
            put(song, note(chord[step % 4], 1.5), (bar * 4 + step / 2) * beat, .105, -.3)
        put(song, note(chord[0] - 24, 1.8, "bass"), bar * 4 * beat, .30, .05)
        put(song, note(chord[2] - 24, 1.4, "bass"), (bar * 4 + 2.5) * beat, .21, .05)
    at = 0
    for pitch, beats in melody:
        if at >= 32:
            break
        put(song, note(pitch, min(beats * beat * .85, 1.6)), at * beat, .18, .25)
        at += beats
    # Small room reflections, no harsh high-frequency percussion.
    dry = song.copy()
    for delay, gain in [(.083, .12), (.137, .08), (.211, .05)]:
        song += np.roll(dry, round(delay * RATE), axis=0)[:, ::-1] * gain
    write("radio_clear", song, True)


def click(duration=.085, metal=False):
    t = np.arange(round(duration * RATE)) / RATE
    noise = RNG.normal(size=len(t))
    noise = np.convolve(noise, np.ones(5) / 5, "same")
    hit = (noise * .35 + np.sin(2 * np.pi * (1400 if metal else 830) * t) * .18) * np.exp(-t * 95)
    if metal:
        hit += .10 * np.sin(2 * np.pi * 2450 * t) * np.exp(-t * 70)
    hit *= 1 - np.exp(-t * 2400)
    return hit


def effects():
    n = RATE * 2
    t = np.arange(n) / RATE
    # Soft, bandwidth-limited static with a slow fluctuating envelope.
    raw = RNG.normal(size=n)
    noise = sum(np.roll(raw, shift) for shift in range(48)) / 48
    write("radio_noise", noise * (.6 + .2 * np.sin(2 * np.pi * t)), True)
    write("lamp_hum", np.sin(2 * np.pi * 100 * t) * (.7 + .12 * np.sin(2 * np.pi * t))
          + .08 * np.sin(2 * np.pi * 200 * t), True)
    write("lamp_ready", np.sin(2 * np.pi * 100 * t) + .04 * np.sin(2 * np.pi * 200 * t), True)
    for name, times in [("clock_slow", [.15, 1.45]), ("clock_ready", [.15, .65, 1.15, 1.65])]:
        track = np.zeros(n)
        for index, at in enumerate(times):
            put(track, click(metal=index % 2 == 1), at, 1 if index % 2 == 0 else .82)
        write(name, track, True)
    success = np.zeros(round(RATE * .95))
    for index, pitch in enumerate([72, 76, 79]):
        sound = note(pitch, .48)
        start = round(index * .14 * RATE)
        success[start:start + len(sound)] += sound * .45
    write("repair_success", success)
    failure = np.zeros(round(RATE * .3))
    for at, gain in [(.02, .8), (.15, .5)]:
        put(failure, click(.065), at, gain)
    write("repair_failure", failure)


if __name__ == "__main__":
    music()
    effects()
    target = ROOT / "design/verification/audio-generation.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps({"originalComposition": True, "sampleRate": RATE, "assets": REPORT}, indent=2) + "\n")
    print(json.dumps(REPORT, indent=2))

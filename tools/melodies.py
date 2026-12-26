#!/usr/bin/env python3
"""Мелодии будильника (кроме «Рассвета»): всё синтезируется здесь, чужих записей нет.

Каждая мелодия это бесшовная петля: хвосты нот и реверберация заворачиваются в начало.
Нужны numpy и scipy. Запуск: melodies.py ПАПКА, получатся .wav, которые потом сжимаются:
ffmpeg -i kapel.wav -c:a libvorbis -q:a 4 app/src/main/res/raw/kapel.ogg
"""
import sys
import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 44100
rng = np.random.default_rng(7)


def hz(note):
    """'A4' -> 440."""
    names = {"C": 0, "C#": 1, "D": 2, "D#": 3, "E": 4, "F": 5, "F#": 6, "G": 7, "G#": 8, "A": 9, "A#": 10, "B": 11}
    name, octave = note[:-1], int(note[-1])
    return 440.0 * 2 ** ((names[name] + 12 * (octave - 4) - 9) / 12)


class Loop:
    def __init__(self, seconds):
        self.n = int(round(SR * seconds))
        self.x = np.zeros(self.n)

    def add(self, sound, at, gain=1.0):
        start = int(round(at * SR)) % self.n
        idx = (start + np.arange(len(sound))) % self.n
        np.add.at(self.x, idx, sound * gain)


def times(seconds):
    return np.arange(int(SR * seconds)) / SR


def attack(t, seconds):
    return np.clip(t / seconds, 0, 1)


def release(sound, seconds=0.01):
    k = int(SR * seconds)
    sound[-k:] *= np.linspace(1, 0, k)
    return sound


def partials(freq, seconds, parts, att=0.003, detune=0.0):
    t = times(seconds)
    out = np.zeros_like(t)
    for ratio, amp, decay in parts:
        f = freq * ratio
        if f > 16000:
            continue
        for k in ((-1, 1) if detune else (0,)):
            out += amp * np.sin(2 * np.pi * f * (1 + k * detune) * t) * np.exp(-t / decay) / (2 if detune else 1)
    return release(out * attack(t, att))


def click(seconds, low, high):
    t = times(seconds)
    sos = signal.butter(2, [low, high], "bandpass", fs=SR, output="sos")
    return signal.sosfilt(sos, rng.standard_normal(len(t))) * np.exp(-t / (seconds / 4))


def circular(x, sos):
    """Фильтр по петле: считаем на двух копиях и берём вторую, чтобы не было щелчка на стыке."""
    return signal.sosfilt(sos, np.concatenate([x, x]))[len(x):]


def reverb(x, rt60, wet, tone=5500):
    t = times(min(rt60 * 1.1, len(x) / SR * 0.9))
    ir = rng.standard_normal(len(t)) * np.exp(-6.9 * t / rt60)
    ir[: int(SR * 0.012)] = 0
    ir = signal.sosfilt(signal.butter(2, tone, "lowpass", fs=SR, output="sos"), ir)
    ir /= np.sqrt(np.sum(ir ** 2))
    wet_part = np.fft.irfft(np.fft.rfft(x) * np.fft.rfft(ir, len(x)), len(x))
    return x * (1 - wet * 0.5) + wet_part * wet


def compress(x, threshold_db, ratio):
    """Мягкий компрессор по огибающей: тихие хвосты слышнее, пики не режутся."""
    level = np.abs(x)
    env = np.empty_like(level)
    up, down = np.exp(-1 / (SR * 0.003)), np.exp(-1 / (SR * 0.18))
    value = level[-int(SR * 0.5):].max()
    for i, v in enumerate(level):
        c = up if v > value else down
        value = c * value + (1 - c) * v
        env[i] = value
    peak = level.max()
    over = np.maximum(env / (peak * 10 ** (threshold_db / 20)), 1.0)
    return x * over ** (1 / ratio - 1)


def master(x, threshold_db=-18, ratio=2.5, peak_db=-1.0, highpass=90):
    x = circular(x, signal.butter(2, highpass, "highpass", fs=SR, output="sos"))
    x = compress(x, threshold_db, ratio)
    return x * 10 ** (peak_db / 20) / np.max(np.abs(x))


# ---------- колокольчики ----------
def bells():
    loop = Loop(12.0)
    bell = [(1.0, 1.0, 1.5), (2.0, 0.42, 0.9), (3.01, 0.2, 0.6), (4.17, 0.16, 0.35), (5.43, 0.08, 0.22)]
    beat = 0.375
    line = [(0, "D5"), (1, "A5"), (2, "F#5"), (3, "B5"), (4, "A5"), (6, "D6"), (7, "B5"),
            (8, "E5"), (9, "B5"), (10, "G5"), (11, "D6"), (12, "B5"), (14, "A5"),
            (16, "D5"), (17, "A5"), (18, "F#5"), (19, "B5"), (20, "A5"), (22, "E6"), (23, "D6"),
            (24, "B5"), (25, "A5"), (26, "F#5"), (27, "A5"), (28, "D6"), (30, "A5")]
    for k, note in line:
        loop.add(partials(hz(note), 3.2, bell, detune=0.0012), k * beat, 0.8 if k % 4 else 1.0)
    for k, note in [(0, "D4"), (8, "E4"), (16, "D4"), (24, "G4")]:
        loop.add(partials(hz(note), 3.0, bell[:3]), k * beat, 0.45)
    return master(reverb(loop.x, 1.6, 0.22, 7000))


# ---------- маримба ----------
def marimba():
    loop = Loop(8.0)
    bar = [(1.0, 1.0, 0.42), (3.93, 0.32, 0.10), (9.2, 0.10, 0.04)]
    step = 0.125
    phrases = [
        ["G4", None, "D5", "B4", None, "G5", None, "D5", "B4", None, "D5", None, "G5", "D5", "B4", None],
        ["A4", None, "E5", "C5", None, "A5", None, "E5", "C5", None, "E5", None, "A5", "E5", "C5", None],
        ["B4", None, "F#5", "D5", None, "B5", None, "F#5", "D5", None, "F#5", None, "B5", "F#5", "D5", None],
        ["C5", None, "G5", "E5", None, "C6", None, "G5", "B5", None, "G5", None, "D5", None, "F#5", "A5"],
    ]
    bass = ["G3", "A3", "B3", "C4"]
    for p, phrase in enumerate(phrases):
        start = p * 16 * step
        for i, note in enumerate(phrase):
            if note:
                loop.add(partials(hz(note), 1.6, bar, att=0.002), start + i * step, 1.0 if i % 4 == 0 else 0.75)
                loop.add(click(0.012, 1500, 6000), start + i * step, 0.10)
        for i in (0, 6, 10):
            loop.add(partials(hz(bass[p]), 1.8, [(1.0, 1.0, 0.6), (3.9, 0.15, 0.08)]), start + i * step, 0.6)
    return master(reverb(loop.x, 0.9, 0.14), threshold_db=-16)


# ---------- капель ----------
def drops():
    loop = Loop(12.0)

    def drop(freq, decay):
        t = times(decay * 6)
        f = freq * (1 + 0.45 * (1 - np.exp(-t / 0.018)))
        phase = 2 * np.pi * np.cumsum(f) / SR
        return release(np.sin(phase) * np.exp(-t / decay) * attack(t, 0.002))

    scale = ["A4", "C5", "D5", "E5", "G5", "A5", "C6", "D6"]
    at, i = 0.0, 0
    figure = [0, 4, 2, 5, 3, 6, 4, 7]
    while at < 11.9:
        note = scale[figure[i % len(figure)]]
        loop.add(drop(hz(note), 0.09), at, 0.9)
        loop.add(drop(hz(note) / 2, 0.16), at, 0.25)
        if i % 3 == 2:
            loop.add(drop(hz(scale[(figure[i % 8] + 2) % len(scale)]) * 2, 0.04), at + 0.09, 0.35)
        at += [0.5, 0.25, 0.25, 0.5, 0.375, 0.125, 0.25, 0.25][i % 8]
        i += 1
    for k, note in enumerate(["A3", "F3", "C4", "G3"]):
        t = times(3.6)
        pad = sum(np.sin(2 * np.pi * hz(note) * r * t) * a for r, a in [(1, 1.0), (1.5, 0.5), (2.003, 0.3)])
        loop.add(pad * np.sin(np.pi * t / 3.6) ** 2, k * 3.0, 0.09)
    return master(reverb(loop.x, 1.8, 0.32, 6000), threshold_db=-28, ratio=3.5)


# ---------- утро в лесу ----------
def forest():
    loop = Loop(16.0)

    def chirp(f0, f1, seconds, trill=0.0, depth=0.0, wobble=0.0):
        t = times(seconds)
        f = f0 + (f1 - f0) * (t / seconds)
        f = f + depth * np.sin(2 * np.pi * wobble * t)
        phase = 2 * np.pi * np.cumsum(f) / SR
        env = np.sin(np.pi * np.clip(t / seconds, 0, 1)) ** 1.5
        if trill:
            env = env * (0.55 + 0.45 * np.sin(2 * np.pi * trill * t))
        return (np.sin(phase) + 0.12 * np.sin(2 * phase)) * env

    def tit(at, gain):          # синица: два тона, трижды
        for k in range(3):
            loop.add(chirp(4400, 4300, 0.09), at + k * 0.26, gain)
            loop.add(chirp(3500, 3450, 0.11), at + k * 0.26 + 0.11, gain)

    def robin(at, gain):        # свист с переливом
        for k, (a, b, d) in enumerate([(2600, 3500, 0.16), (3400, 2900, 0.12), (3000, 3900, 0.14), (3800, 2700, 0.2)]):
            loop.add(chirp(a, b, d, depth=180, wobble=28), at + k * 0.19, gain)

    def finch(at, gain):        # трель
        loop.add(chirp(5200, 4200, 0.55, trill=22, depth=250, wobble=22), at, gain)

    for at, kind, gain in [(0.2, robin, .55), (1.9, tit, .4), (3.4, finch, .35), (4.6, robin, .7), (6.1, tit, .55),
                           (7.0, finch, .3), (8.3, robin, .75), (9.6, tit, .65), (10.4, finch, .5), (11.5, robin, .8),
                           (12.6, tit, .7), (13.3, finch, .55), (14.4, robin, .85), (15.2, finch, .4)]:
        kind(at, gain)

    def flute(note, seconds):
        t = times(seconds)
        vib = 1 + 0.006 * np.sin(2 * np.pi * 5.2 * t) * attack(t, 0.3)
        phase = 2 * np.pi * np.cumsum(hz(note) * vib) / SR
        tone = np.sin(phase) + 0.22 * np.sin(2 * phase) + 0.07 * np.sin(3 * phase)
        return release(tone * attack(t, 0.09) * np.exp(-t / (seconds * 1.6)), 0.15)

    for at, note, d in [(0.0, "E5", 1.1), (1.0, "G5", 1.1), (2.0, "A5", 1.9), (4.0, "G5", 1.1), (5.0, "E5", 1.1),
                        (6.0, "D5", 1.9), (8.0, "E5", 1.1), (9.0, "G5", 1.1), (10.0, "B5", 1.9), (12.0, "A5", 1.1),
                        (13.0, "G5", 1.1), (14.0, "E5", 1.9)]:
        loop.add(flute(note, d), at, 0.42)

    wind = circular(rng.standard_normal(loop.n), signal.butter(2, [250, 1400], "bandpass", fs=SR, output="sos"))
    breeze = 0.75 + 0.25 * np.sin(2 * np.pi * np.arange(loop.n) / loop.n * 3)
    loop.x += wind * breeze * 0.018
    return master(reverb(loop.x, 1.4, 0.24, 6500), threshold_db=-20)


# ---------- музыкальная шкатулка ----------
def music_box():
    beat = 0.5
    loop = Loop(beat * 3 * 8)
    tine = [(1.0, 1.0, 1.1), (2.0, 0.09, 0.4), (6.27, 0.2, 0.12)]
    bars = [["E6", "G6", "C7"], ["B6", "A6", "G6"], ["A6", "F6", "D6"], ["G6", None, "D6"],
            ["E6", "G6", "C7"], ["D7", "B6", "G6"], ["A6", "F6", "B6"], ["C7", None, "G6"]]
    bass = ["C5", "G5", "F5", "G5", "C5", "G5", "F5", "C5"]
    for b, (notes, low) in enumerate(zip(bars, bass)):
        for i, note in enumerate(notes):
            at = (b * 3 + i) * beat
            if note:
                loop.add(partials(hz(note), 2.6, tine, att=0.001), at, 0.9 if i == 0 else 0.7)
                loop.add(click(0.006, 3000, 9000), at, 0.05)
        loop.add(partials(hz(low), 2.8, tine[:2], att=0.002), b * 3 * beat, 0.6)
        third = hz(low) * 2 ** (7 / 12)
        for i in (1, 2):
            loop.add(partials(third, 1.6, tine[:1], att=0.002), (b * 3 + i) * beat, 0.22)
    return master(reverb(loop.x, 1.2, 0.2, 8000), threshold_db=-18, highpass=200)


# ---------- подъём ----------
def rise():
    beat = 60 / 132
    loop = Loop(beat * 16)

    def brass(freq, seconds):
        t = times(seconds)
        out = np.zeros_like(t)
        bright = 1200 + 3800 * np.exp(-t / 0.09)
        for k in range(1, 14):
            f = freq * k
            if f > 9000:
                break
            out += np.sin(2 * np.pi * f * t) / k / (1 + (f / bright) ** 4)
        return release(out * attack(t, 0.008) * (0.45 + 0.55 * np.exp(-t / 0.18)), 0.04)

    def kick():
        t = times(0.22)
        f = 55 + 95 * np.exp(-t / 0.03)
        return release(np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / 0.07) * attack(t, 0.002))

    chords = [["A4", "C#5", "E5", "A5"], ["B4", "D5", "F#5", "B5"], ["C#5", "E5", "A5", "C#6"], ["D5", "F#5", "B5", "D6"]]
    for bar, chord in enumerate(chords):
        for i in range(8):
            note = chord[[0, 1, 2, 3, 2, 3, 2, 3][i]]
            loop.add(brass(hz(note), beat * 0.48), (bar * 4 + i * 0.5) * beat, 0.9 if i % 2 == 0 else 0.7)
        for q in range(4):
            loop.add(kick(), (bar * 4 + q) * beat, 0.9)
            loop.add(click(0.05, 6000, 12000), (bar * 4 + q + 0.5) * beat, 0.25)
    return master(reverb(loop.x, 0.6, 0.1), threshold_db=-24, ratio=4, highpass=60)


# ---------- классический ----------
def classic():
    loop = Loop(6.4)

    def beep():
        t = times(0.085)
        tone = np.sin(2 * np.pi * 2093 * t) + 0.25 * np.sin(2 * np.pi * 3 * 2093 * t)
        return release(tone * attack(t, 0.004), 0.006)

    for group in range(8):
        for k in range(4):
            loop.add(beep(), group * 0.8 + k * 0.13, 1.0)
    return master(loop.x, threshold_db=-6, ratio=1.5, peak_db=-2.0)


# ---------- тихое утро, музыка до звонка ----------
def quiet_morning():
    late = np.random.default_rng(12)  # чуть неровно, как живая игра
    beat, bar = 1.0, 4.0
    # Аккорд, середина для перебора, мелодия: (доля, нота)
    bars = [
        (["D3", "A3", "D4", "F#4"], ["D4", "A4", "D5", "E5", "F#5"], [(0, "F#5"), (2, "A5")]),
        (["D3", "A3", "D4", "F#4"], ["D4", "A4", "D5", "E5", "F#5"], [(0, "E5"), (2.5, "D5")]),
        (["G3", "B3", "D4", "F#4"], ["G4", "B4", "D5", "F#5", "G5"], [(0, "B5"), (2, "A5")]),
        (["G3", "B3", "D4", "F#4"], ["G4", "B4", "D5", "F#5", "G5"], [(0, "F#5"), (3, "E5")]),
        (["B3", "D4", "F#4", "A4"], ["B4", "D5", "F#5", "A4", "F#5"], [(0, "D5"), (2, "F#5")]),
        (["F#3", "A3", "C#4", "E4"], ["A4", "C#5", "E5", "F#4", "E5"], [(0, "E5"), (2, "A5")]),
        (["G3", "B3", "D4", "A4"], ["G4", "B4", "D5", "A4", "G5"], [(0, "B5"), (1.5, "A5"), (3, "F#5")]),
        (["A3", "D4", "E4", "A4"], ["A4", "D5", "E5", "A4", "E5"], [(0, "E5")]),
        (["D3", "A3", "D4", "F#4"], ["D4", "A4", "D5", "E5", "F#5"], [(0, "A5"), (2, "B5")]),
        (["B3", "D4", "F#4", "A4"], ["B4", "D5", "F#5", "A4", "F#5"], [(0, "A5"), (2.5, "F#5")]),
        (["G3", "B3", "D4", "F#4"], ["G4", "B4", "D5", "F#5", "G5"], [(0, "D5"), (2, "F#5")]),
        (["A3", "D4", "E4", "A4"], ["A4", "D5", "E5", "A4", "E5"], [(0, "E5")]),
    ]
    loop = Loop(bar * len(bars))
    keys = [(1.0, 1.0, 1.7), (2.0, 0.22, 0.8), (3.0, 0.07, 0.45), (4.0, 0.025, 0.25)]   # мягкий войлочный рояль
    order = [0, 1, 2, 3, 4, 2, 1, 2]

    def pad(freq, seconds):
        t = times(seconds)
        swell = np.sin(np.pi * np.clip(t / seconds, 0, 1)) ** 1.2
        tone = sum(a * np.sin(2 * np.pi * freq * r * (1 + d) * t + p) for r, a, d, p in
                   [(1, .5, -.0011, 0), (1, .5, .0011, 1.3), (2, .16, .0007, .4), (3, .05, -.0006, 2.0)])
        return tone * swell * (1 + .06 * np.sin(2 * np.pi * .23 * t))

    for b, (chord, mid, tune) in enumerate(bars):
        at = b * bar
        for i, note in enumerate(chord):
            loop.add(pad(hz(note), bar + 3.0), at - 1.5, [.20, .22, .20, .17][i])
        for k, i in enumerate(order):
            when = at + k * beat / 2 + late.normal(0, .010)
            loop.add(partials(hz(mid[i]), 3.6, keys, att=.012, detune=.0006), when, (.24 if k % 4 else .30) * late.uniform(.88, 1.1))
        for beat_at, note in tune:
            loop.add(partials(hz(note), 5.0, [(1.0, 1.0, 2.2), (2.0, .16, .9), (3.0, .04, .4)], att=.018, detune=.0008), at + beat_at * beat + .01, .52)
    return master(reverb(loop.x, 3.2, .38, 3600), threshold_db=-20, ratio=2.2, peak_db=-1.0, highpass=110)


MELODIES = {"kolokolchiki": bells, "marimba": marimba, "kapel": drops, "les": forest,
            "shkatulka": music_box, "podyom": rise, "klassika": classic, "tihoe": quiet_morning}

if __name__ == "__main__":
    out = sys.argv[1]
    for name, make in MELODIES.items():
        x = make()
        wavfile.write(f"{out}/{name}.wav", SR, np.int16(np.round(x * 32767)))
        rms = 20 * np.log10(np.sqrt(np.mean(x ** 2)))
        peak = 20 * np.log10(np.max(np.abs(x)))
        step = np.abs(np.diff(x))
        print(f"{name:13s} {len(x) / SR:5.1f}s peak {peak:5.1f} rms {rms:6.1f} crest {peak - rms:4.1f} "
              f"seam {abs(x[0] - x[-1]):.4f} (typical step p99 {np.percentile(step, 99):.4f}) dc {np.mean(x):.5f}")

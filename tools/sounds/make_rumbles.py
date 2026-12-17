"""
Synthesizes the hole's placeholder rumble sounds from noise and sine waves, so they're original and
free to use. Needs Python 3 with numpy, and ffmpeg (with libvorbis) on the PATH.

    python tools/sounds/make_rumbles.py

Writes src/main/resources/assets/thehole/sounds/hole/{open,resume}_{1,2}.ogg. Each sound has two
variants (different random seeds) and the game picks one at random. To use your own recordings
instead, drop .ogg files (mono, so they fade with distance) in that folder and list them in
assets/thehole/sounds.json.
"""
import os
import subprocess
import tempfile
import wave

import numpy as np

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "thehole", "sounds", "hole")


def band(x, lo, hi, soft=0.25):
    """Band-pass x between lo and hi Hz, with gently sloped edges (soft = edge width as a fraction)."""
    # Padded with silence, so the filter's ringing doesn't wrap around from one end to the other.
    pad = len(x) // 2 + SR // 2
    n = len(x)
    x = np.concatenate([np.zeros(pad), x, np.zeros(pad)])
    spectrum = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    gain = np.ones_like(f)
    if lo > 0:
        edge = lo * soft
        gain *= np.clip((f - (lo - edge)) / (2 * edge), 0, 1)
    if hi < SR / 2:
        edge = hi * soft
        gain *= np.clip(((hi + edge) - f) / (2 * edge), 0, 1)
    return np.fft.irfft(spectrum * gain, len(x))[pad:pad + n]


def norm(x):
    peak = np.max(np.abs(x))
    return x / peak if peak > 0 else x


def times(seconds):
    return np.arange(int(seconds * SR)) / SR


def brown(n, rng):
    """Brown (red) noise: deep and rumbly."""
    return norm(band(np.cumsum(rng.standard_normal(n)), 15, SR / 2))


def wobble(n, rng, rate_hz, depth):
    """A slow random swell, 1 - depth .. 1."""
    w = norm(band(rng.standard_normal(n), 0, rate_hz))
    return 1 - depth * (0.5 + 0.5 * w)


def grit(x, drive=4.0):
    """Only the overtones of an overdriven deep sound, 90-700 Hz. Small speakers can't play the
    sub-bass itself, but they play these, and the ear fills in the missing low end."""
    return norm(band(np.tanh(drive * norm(x)), 90, 700))


def roar(n, rng):
    """The body of the rumble: gritty low-mid noise that a phone speaker can actually reproduce."""
    return norm(band(np.tanh(3.0 * brown(n, rng)), 45, 450))


def thud(t, at, rng, f_start=70.0, f_end=26.0, length=0.7):
    """A deep impact: a falling sine with a short burst of dirt on top."""
    local = np.clip(t - at, 0, None)
    on = t >= at
    freq = f_end + (f_start - f_end) * np.exp(-local / (length / 3))
    phase = 2 * np.pi * np.cumsum(freq) / SR
    body = np.sin(phase) * np.exp(-local / (length / 2.5)) * on
    dirt = band(rng.standard_normal(len(t)), 150, 2500) * np.exp(-local / 0.04) * on
    return body + 0.5 * norm(dirt) * on


def crunches(t, rng, count, start, mean_gap, amp_from, amp_to):
    """Rocks cracking and grinding: short bursts of filtered noise, thinning out over time."""
    out = np.zeros_like(t)
    when = start
    for i in range(count):
        when += rng.exponential(mean_gap)
        if when >= t[-1] - 0.1:
            break
        center = rng.uniform(300, 2200)
        length = rng.uniform(0.015, 0.09)
        n = int(length * 6 * SR)
        i0 = int(when * SR)
        grain = band(rng.standard_normal(n), center * 0.6, center * 1.6)
        grain *= np.exp(-np.arange(n) / SR / length)
        amp = amp_from + (amp_to - amp_from) * (when / t[-1])
        end = min(len(out), i0 + n)
        out[i0:end] += amp * norm(grain)[: end - i0]
    return out


def trickle(t, rng, start, fade):
    """Gravel and dust pattering down: high, fizzy, broken up."""
    grains = (rng.random(len(t)) < 0.004).astype(float)
    grains = band(grains * rng.standard_normal(len(t)), 1800, 7000)
    env = np.clip((t - start) / 0.4, 0, 1) * np.exp(-np.clip(t - start, 0, None) / fade)
    return norm(grains) * env


def finish(x, fade_out=0.35):
    """Soft-clip, fade the ends, and leave a little headroom."""
    x = np.tanh(3.0 * norm(x)) / np.tanh(3.0)
    n = int(fade_out * SR)
    x[-n:] *= np.linspace(1, 0, n) ** 2
    x[: int(0.008 * SR)] *= np.linspace(0, 1, int(0.008 * SR))
    return 0.89 * norm(x)


def make_open(seed):
    """The ground cracks and gives way: a sharp crack and a deep thud, then a long collapse."""
    rng = np.random.default_rng(seed)
    t = times(5.0)
    rumble = band(brown(len(t), rng), 18, 140) * wobble(len(t), rng, 5, 0.5)
    env = np.clip(t / 0.15, 0, 1) * np.exp(-np.clip(t - 1.2, 0, None) / 1.4)
    body = roar(len(t), rng) * wobble(len(t), rng, 4, 0.4)
    hit = thud(t, 0.0, rng)
    mix = (
        0.6 * hit
        + 1.0 * grit(hit, 3.0)
        + 0.4 * norm(rumble) * env
        + 0.9 * grit(rumble, 5.0) * env
        + 1.4 * body * env
        + crunches(t, rng, 25, 0.05, 0.14, 0.14, 0.03)
        + 0.04 * trickle(t, rng, 0.6, 1.6)
    )
    return finish(mix)


def make_resume(seed):
    """Something deep gives way: a groan that builds, a heavy lurch, then settling rock."""
    rng = np.random.default_rng(seed)
    t = times(5.0)
    swell = np.clip(t / 1.8, 0, 1) ** 2 * np.exp(-np.clip(t - 2.0, 0, None) / 1.1)
    # The groan: a low, slightly wavering buzz, rounded off and overdriven so it grinds.
    freq = 36 + 5 * t / t[-1] + 2.5 * band(rng.standard_normal(len(t)), 0, 3) / 0.05
    freq = np.clip(freq, 28, 52)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    groan = sum(np.sin(k * phase) / k for k in range(1, 9))
    groan = band(np.tanh(4.0 * groan), 20, 600) * swell
    rumble = band(brown(len(t), rng), 18, 160) * wobble(len(t), rng, 6, 0.6)
    body = roar(len(t), rng) * wobble(len(t), rng, 3, 0.4)
    lurch = 1.8 + rng.uniform(-0.1, 0.1)
    hit = thud(t, lurch, rng, 80.0, 24.0, 0.9)
    mix = (
        0.5 * norm(groan)
        + 1.0 * grit(groan, 2.0) * swell / max(swell)
        + 0.4 * norm(rumble) * (0.3 + swell)
        + 0.9 * grit(rumble, 5.0) * (0.3 + swell)
        + 0.8 * body * (0.2 + swell)
        + 0.6 * hit
        + 1.0 * grit(hit, 3.0)
        + crunches(t, rng, 8, 0.3, 0.25, 0.03, 0.05)
        + crunches(t, rng, 20, lurch, 0.12, 0.15, 0.02)
        + 0.04 * trickle(t, rng, lurch + 0.3, 1.4)
    )
    return finish(mix)


def write_ogg(samples, path):
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "sound.wav")
        with wave.open(wav, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SR)
            w.writeframes((samples * 32767).astype("<i2").tobytes())
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "5", path], check=True)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for name, make in (("open", make_open), ("resume", make_resume)):
        for variant, seed in ((1, 11), (2, 29)):
            path = os.path.join(OUT, f"{name}_{variant}.ogg")
            write_ogg(make(seed), path)
            print("wrote", os.path.normpath(path))

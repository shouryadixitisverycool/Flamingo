#!/usr/bin/env python3
"""Generate the Velvet & Drywall Records test library for Flamingo.

Uses only the Python standard library and ffmpeg. Synthesizes short stereo
musical tracks, embeds metadata, cover art, and synced TTML/LRC lyrics, and
writes the finished files to an output directory (default: ./out).
"""

from __future__ import annotations

import argparse
import array
from contextlib import contextmanager
import json
import math
import os
import random
import shutil
import subprocess
import sys
import tempfile
import uuid
import wave
import zlib
from pathlib import Path

try:
    import fcntl
except ImportError:  # pragma: no cover - non-POSIX fallback
    fcntl = None

ROOT_DIR = Path(__file__).resolve().parent
MANIFEST_PATH = ROOT_DIR / "manifest.json"
COVERS_DIR = ROOT_DIR / "covers"
LYRICS_DIR = ROOT_DIR / "lyrics"
DEFAULT_OUT_DIR = ROOT_DIR / "out"

# Precomputed sine wavetable for fast pure-Python synthesis.
TABLE_SIZE = 4096
SIN_TABLE = [math.sin(2.0 * math.pi * i / TABLE_SIZE) for i in range(TABLE_SIZE)]

# 26-row x 24-col silhouette of a flamingo standing on one leg (top = high freq).
FLAMINGO_BITMAP = [
    "       .####.           ",
    "      ########          ",
    "     ###...####         ",
    "    ##......###         ",
    "    #........###        ",
    "             ###        ",
    "             ###        ",
    "            ###         ",
    "           ###          ",
    "          ####          ",
    "         ######.        ",
    "        ###########     ",
    "       ##############   ",
    "      ################  ",
    "      ################  ",
    "       ##############   ",
    "        ############    ",
    "         .########.     ",
    "           ..##..       ",
    "            .##.  .#.   ",
    "            .##. .##    ",
    "            .##.##.     ",
    "            .####.      ",
    "            .##.        ",
    "            .##.        ",
    "          .######.      ",
]


def midi_to_hz(note: float) -> float:
    return 440.0 * (2.0 ** ((note - 69.0) / 12.0))


def fast_sin(phase: float) -> float:
    return SIN_TABLE[int(phase * TABLE_SIZE) & (TABLE_SIZE - 1)]


def _clamp(value: float) -> float:
    if value > 0.999:
        return 0.999
    if value < -0.999:
        return -0.999
    return value


def write_wav_pcm(
    path: Path,
    left: array.array,
    right: array.array,
    sample_rate: int,
    bit_depth: int,
) -> None:
    """Write stereo float samples (-1..1) to a 16-bit or 24-bit PCM WAV file."""
    n = len(left)
    if bit_depth == 16:
        scale = 32767.0
        interleaved = array.array("h", [0] * (n * 2))
        for i in range(n):
            interleaved[i * 2] = int(_clamp(left[i]) * scale)
            interleaved[i * 2 + 1] = int(_clamp(right[i]) * scale)
        with wave.open(str(path), "wb") as wf:
            wf.setnchannels(2)
            wf.setsampwidth(2)
            wf.setframerate(sample_rate)
            wf.writeframes(interleaved.tobytes())
    elif bit_depth == 24:
        # 24-bit little-endian signed PCM WAV
        scale = 8388607.0
        buf = bytearray(n * 6)
        pos = 0
        for i in range(n):
            li = int(_clamp(left[i]) * scale) & 0xFFFFFF
            ri = int(_clamp(right[i]) * scale) & 0xFFFFFF
            buf[pos] = li & 0xFF
            buf[pos + 1] = (li >> 8) & 0xFF
            buf[pos + 2] = (li >> 16) & 0xFF
            buf[pos + 3] = ri & 0xFF
            buf[pos + 4] = (ri >> 8) & 0xFF
            buf[pos + 5] = (ri >> 16) & 0xFF
            pos += 6
        with wave.open(str(path), "wb") as wf:
            wf.setnchannels(2)
            wf.setsampwidth(3)
            wf.setframerate(sample_rate)
            wf.writeframes(bytes(buf))
    else:
        raise ValueError(f"Unsupported bit depth: {bit_depth}")


def render_chord_loop(
    sr: int,
    loop_sec: float,
    chords: list[list[int]],
    bass_notes: list[int],
    arp_notes: list[int] | None,
    style: str,
) -> tuple[array.array, array.array]:
    """Synthesize a stereo musical loop of length loop_sec at sample rate sr."""
    n = int(sr * loop_sec)
    left = array.array("f", [0.0] * n)
    right = array.array("f", [0.0] * n)

    chord_len = loop_sec / len(chords)
    chord_samples = int(sr * chord_len)

    for ci, chord in enumerate(chords):
        start = ci * chord_samples
        end = min(n, start + chord_samples)
        chord_hz = [midi_to_hz(m) for m in chord]
        bass_hz = midi_to_hz(bass_notes[ci])

        # Precompute harmonic ratios per style
        detune = 1.0035 if style in ("konbini_shoegaze", "reprise_pad") else 1.0018
        for i in range(start, end):
            t_local = (i - start) / sr
            t_global = i / sr

            # Smooth chord envelope
            attack = min(1.0, t_local / (0.28 if style in ("konbini_shoegaze", "reprise_pad") else 0.04))
            decay = math.exp(-t_local * (0.35 if style in ("city_pop", "thermostat_soul") else 0.18))
            release = min(1.0, max(0.0, (chord_len - t_local) / 0.15))
            env = attack * decay * release

            sl = 0.0
            sr_val = 0.0

            # Warm Rhodes / pad / guitar chord voices
            for vi, hz in enumerate(chord_hz):
                ph_l = hz * t_global
                ph_r = hz * detune * t_global + vi * 0.17
                if style == "garage_rock":
                    # Soft-clipped overdriven power chord
                    raw_l = fast_sin(ph_l) + 0.55 * fast_sin(ph_l * 2.0) + 0.35 * fast_sin(ph_l * 3.0)
                    raw_r = fast_sin(ph_r) + 0.55 * fast_sin(ph_r * 2.0) + 0.35 * fast_sin(ph_r * 3.0)
                    sl += math.tanh(raw_l * 1.6) * 0.12
                    sr_val += math.tanh(raw_r * 1.6) * 0.12
                elif style == "city_pop":
                    # Bright FM Rhodes bell shimmer
                    fm = 0.35 * math.exp(-t_local * 3.5) * fast_sin(ph_l * 7.0)
                    sl += (fast_sin(ph_l + fm * 0.12) + 0.25 * fast_sin(ph_l * 2.0)) * 0.13
                    sr_val += (fast_sin(ph_r + fm * 0.12) + 0.25 * fast_sin(ph_r * 2.0)) * 0.13
                elif style == "cat_chamber":
                    # Delicate music-box / harp pluck
                    pluck = math.exp(-t_local * 1.9)
                    sl += (fast_sin(ph_l) + 0.18 * fast_sin(ph_l * 3.0) * pluck) * 0.11 * pluck
                    sr_val += (fast_sin(ph_r) + 0.18 * fast_sin(ph_r * 3.0) * pluck) * 0.11 * pluck
                else:
                    # Warm electric piano / lush pad
                    sl += (fast_sin(ph_l) + 0.30 * fast_sin(ph_l * 2.0) + 0.08 * fast_sin(ph_l * 3.0)) * 0.13
                    sr_val += (fast_sin(ph_r) + 0.30 * fast_sin(ph_r * 2.0) + 0.08 * fast_sin(ph_r * 3.0)) * 0.13

            sl *= env
            sr_val *= env

            # Bass voice
            b_env = min(1.0, t_local / 0.02) * math.exp(-t_local * 0.55) * release
            bass = (fast_sin(bass_hz * t_global) + 0.22 * fast_sin(bass_hz * 2.0 * t_global)) * 0.22 * b_env
            sl += bass
            sr_val += bass

            # Optional arpeggio sparkle
            if arp_notes:
                step_dur = 0.25 if style == "city_pop" else 0.5
                step_idx = int(t_global / step_dur) % len(arp_notes)
                step_t = t_global % step_dur
                a_hz = midi_to_hz(arp_notes[step_idx])
                a_env = min(1.0, step_t / 0.008) * math.exp(-step_t * 7.0)
                a_sig = (fast_sin(a_hz * t_global) + 0.25 * fast_sin(a_hz * 2.0 * t_global)) * 0.11 * a_env
                pan = 0.35 + 0.3 * fast_sin(t_global * 0.35)
                sl += a_sig * (1.0 - pan)
                sr_val += a_sig * pan

            # Gentle rhythmic kick pulse on upbeat tracks
            if style in ("city_pop", "thermostat_soul", "garage_rock"):
                beat_dur = 0.5 if style != "thermostat_soul" else 0.6667
                bt = t_global % beat_dur
                if bt < 0.14:
                    k_freq = 120.0 * math.exp(-bt * 24.0) + 46.0
                    k_env = math.exp(-bt * 22.0)
                    kick = fast_sin(k_freq * bt) * 0.24 * k_env
                    sl += kick
                    sr_val += kick

            left[i] = sl
            right[i] = sr_val

    return left, right


def tile_and_upsample(
    loop_l: array.array,
    loop_r: array.array,
    base_sr: int,
    target_sr: int,
    duration_sec: float,
    dither_amp: float,
    seed: int,
) -> tuple[array.array, array.array]:
    """Tile a base-rate loop to duration_sec, linearly upsample to target_sr, and add warm stereo room dither."""
    n_out = int(target_sr * duration_sec)
    loop_n = len(loop_l)
    ratio = base_sr / target_sr
    rng = random.Random(seed)
    out_l = array.array("f", [0.0] * n_out)
    out_r = array.array("f", [0.0] * n_out)

    fade_in_n = int(target_sr * 0.6)
    fade_out_n = int(target_sr * 1.4)
    fade_out_start = n_out - fade_out_n

    # Fast local references
    rand = rng.random
    for i in range(n_out):
        pos = i * ratio
        idx = int(pos)
        frac = pos - idx
        i0 = idx % loop_n
        i1 = (idx + 1) % loop_n

        lv = loop_l[i0] + (loop_l[i1] - loop_l[i0]) * frac
        rv = loop_r[i0] + (loop_r[i1] - loop_r[i0]) * frac

        if i < fade_in_n:
            g = i / fade_in_n
            lv *= g
            rv *= g
        elif i >= fade_out_start:
            g = (n_out - i) / fade_out_n
            lv *= g
            rv *= g

        # Subtle stereo room-tone / analog tape floor.
        # Keeps FLAC lossless bitrates comfortably above Flamingo's Lossless (700 kbps)
        # and Hi-Res (2000 kbps) thresholds while sounding like warm room air.
        out_l[i] = lv + (rand() - 0.5) * dither_amp
        out_r[i] = rv + (rand() - 0.5) * dither_amp

    return out_l, out_r


def add_cat_easter_eggs(left: array.array, right: array.array, sr: int) -> None:
    """Apply the 8-second stare ducking, 25 kHz ultrasonic purr, and exact-timed mug splash."""
    # Duck music across 18.0s -> 26.3s (framing the 18.4s -> 26.4s lyric countdown gap)
    # and add a 25 kHz ultrasonic purr modulated at 26 Hz (cat purr cadence).
    stare_start = int(18.0 * sr)
    stare_end = int(26.3 * sr)
    for i in range(stare_start, min(len(left), stare_end)):
        t = i / sr
        fade_in = min(1.0, (t - 18.0) / 0.4)
        fade_out = min(1.0, max(0.0, (26.3 - t) / 0.35))
        duck = 1.0 - 0.88 * fade_in * fade_out
        left[i] *= duck
        right[i] *= duck

        # Real ultrasonic purr (25 kHz carrier, 26 Hz purr modulation, 27.4 kHz harmonic)
        # Physically representable only because sample_rate is 96 kHz (Nyquist 48 kHz).
        purr_env = (0.55 + 0.45 * math.sin(2.0 * math.pi * 26.0 * t)) * fade_in * fade_out
        ultra = (
            math.sin(2.0 * math.pi * 25000.0 * t) * 0.045
            + math.sin(2.0 * math.pi * 27400.0 * t) * 0.025
        ) * purr_env
        left[i] += ultra
        right[i] += ultra

    # Ceramic mug clink + water splash timed to 30.60s ("Splash.")
    splash_start = int(30.60 * sr)
    splash_len = int(0.85 * sr)
    rng = random.Random(417)
    lp_l = 0.0
    lp_r = 0.0
    for j in range(splash_len):
        idx = splash_start + j
        if idx >= len(left):
            break
        t = j / sr
        # Inharmonic ceramic bell modes
        clink_env = math.exp(-t * 28.0)
        clink = (
            math.sin(2.0 * math.pi * 2140.0 * t) * 0.22
            + math.sin(2.0 * math.pi * 3490.0 * t) * 0.16
            + math.sin(2.0 * math.pi * 5180.0 * t) * 0.10
        ) * clink_env
        # Filtered noise splash
        splash_env = min(1.0, t / 0.015) * math.exp(-t * 6.5)
        wl = (rng.random() * 2.0 - 1.0) * 0.35
        wr = (rng.random() * 2.0 - 1.0) * 0.35
        lp_l = 0.82 * lp_l + 0.18 * wl
        lp_r = 0.82 * lp_r + 0.18 * wr
        left[idx] += clink + lp_l * splash_env
        right[idx] += clink + lp_r * splash_env


def add_microwave_beeps(left: array.array, right: array.array, sr: int) -> None:
    """Add three 2000 Hz convenience-store microwave beeps synced to 28.4s, 29.3s, 30.2s."""
    for beep_t in (28.4, 29.3, 30.2):
        start = int(beep_t * sr)
        dur = int(0.32 * sr)
        for j in range(dur):
            idx = start + j
            if idx >= len(left):
                break
            t = j / sr
            env = min(1.0, t / 0.008) * min(1.0, max(0.0, (0.32 - t) / 0.02))
            beep = math.sin(2.0 * math.pi * 2000.0 * t) * 0.14 * env
            left[idx] += beep
            right[idx] += beep


def add_turn_signal(left: array.array, right: array.array, sr: int) -> None:
    """Add a subtle rhythmic car turn-signal tick-tock every 0.85 seconds."""
    period = 0.85
    t_mark = 0.6
    while t_mark < len(left) / sr - 1.0:
        for offset, freq in ((0.0, 1450.0), (0.41, 1120.0)):
            start = int((t_mark + offset) * sr)
            dur = int(0.022 * sr)
            for j in range(dur):
                idx = start + j
                if idx >= len(left):
                    break
                t = j / sr
                click = math.sin(2.0 * math.pi * freq * t) * math.exp(-t * 180.0) * 0.10
                left[idx] += click * 1.15
                right[idx] += click * 0.75
        t_mark += period


def add_garage_door_and_spectrogram_flamingo(left: array.array, right: array.array, sr: int) -> None:
    """Add a motorized garage door rumble at 17.0-22.8s and a spectrogram flamingo at 33.0-35.6s."""
    # Motorized garage door rumble during countdown gap (17.0s -> 22.8s)
    rng = random.Random(2008)
    g_start = int(17.0 * sr)
    g_end = int(22.8 * sr)
    lp = 0.0
    for i in range(g_start, min(len(left), g_end)):
        t = (i - g_start) / sr
        env = min(1.0, t / 0.5) * min(1.0, max(0.0, (5.8 - t) / 0.6))
        hum = (
            math.sin(2.0 * math.pi * 60.0 * t) * 0.14
            + math.sin(2.0 * math.pi * 120.0 * t) * 0.08
            + math.sin(2.0 * math.pi * 180.0 * t) * 0.04
        )
        lp = 0.94 * lp + 0.06 * (rng.random() * 2.0 - 1.0)
        rumble = (hum + lp * 0.35) * env
        # Duck band slightly so garage door interrupts them
        left[i] = left[i] * (1.0 - 0.55 * env) + rumble
        right[i] = right[i] * (1.0 - 0.55 * env) + rumble

    # Spectrogram flamingo in the final 2.6 seconds (33.0s -> 35.6s)
    # Frequency span: 2000 Hz (bottom row) to 10500 Hz (top row).
    rows = len(FLAMINGO_BITMAP)
    cols = len(FLAMINGO_BITMAP[0])
    spec_start = int(33.0 * sr)
    col_dur = 2.6 / cols
    col_samples = int(col_dur * sr)
    f_min = 2000.0
    f_max = 10500.0

    # Silence the music tail slightly so the spectrogram flamingo pops cleanly
    tail_end = min(len(left), spec_start + cols * col_samples + int(0.2 * sr))
    for i in range(spec_start, tail_end):
        left[i] *= 0.06
        right[i] *= 0.06

    # Deterministic per-row phase offsets prevent peaky constructive interference
    row_phases = [((r * 0.6180339887) % 1.0) for r in range(rows)]
    row_freqs = [f_max - (r / (rows - 1)) * (f_max - f_min) for r in range(rows)]

    for c in range(cols):
        active_rows = [r for r in range(rows) if FLAMINGO_BITMAP[r][c] == "#"]
        if not active_rows:
            continue
        amp = 0.24 / max(4, len(active_rows))
        c_start = spec_start + c * col_samples
        for j in range(col_samples):
            idx = c_start + j
            if idx >= len(left):
                break
            # Smooth Hann window per pixel column to avoid broadband click streaks
            w = 0.5 * (1.0 - math.cos(2.0 * math.pi * j / col_samples))
            t = idx / sr
            val = 0.0
            for r in active_rows:
                val += fast_sin(row_freqs[r] * t + row_phases[r])
            s = val * amp * w
            left[idx] += s
            right[idx] += s


def synthesize_track(track: dict, wav_path: Path) -> None:
    preset = track["audio_preset"]
    sr = int(track["sample_rate"])
    bit_depth = int(track["bit_depth"])
    duration = float(track["duration_sec"])

    # Synthesize the musical loop at 22,050 Hz for fast generation, then upsample cleanly.
    base_sr = 22050
    seed = zlib.crc32(track["id"].encode("utf-8")) & 0xFFFFFFFF

    presets = {
        "highway_duet": (
            8.0,
            [[50, 57, 60, 64], [46, 53, 57, 60], [48, 55, 60, 62], [45, 52, 57, 60]],
            [38, 34, 36, 33],
            [69, 72, 74, 76, 72, 69, 67, 64],
            "highway_duet",
        ),
        "reprise_pad": (
            8.0,
            [[50, 57, 62, 65], [48, 55, 60, 64]],
            [38, 36],
            None,
            "reprise_pad",
        ),
        "city_pop": (
            8.0,
            [[53, 57, 60, 64, 67], [55, 59, 62, 65, 69], [52, 55, 59, 62, 67], [57, 60, 64, 67, 71]],
            [41, 43, 40, 45],
            [72, 76, 79, 83, 79, 76, 74, 71],
            "city_pop",
        ),
        "cat_chamber": (
            8.0,
            [[60, 64, 67, 71], [57, 60, 64, 67], [53, 57, 60, 64], [55, 59, 62, 67]],
            [48, 45, 41, 43],
            [72, 76, 79, 84, 79, 76],
            "cat_chamber",
        ),
        "konbini_shoegaze": (
            8.0,
            [[52, 59, 63, 66], [49, 56, 61, 63], [45, 52, 57, 59], [47, 54, 59, 63]],
            [40, 37, 33, 35],
            [71, 75, 78, 75],
            "konbini_shoegaze",
        ),
        "thermostat_soul": (
            8.0,
            [[53, 56, 60, 63, 67], [51, 55, 58, 62, 65], [49, 53, 56, 60, 63], [48, 52, 55, 58, 62]],
            [41, 39, 37, 36],
            [68, 72, 75, 79],
            "thermostat_soul",
        ),
        "garage_rock": (
            4.0,
            [[45, 52, 57], [48, 55, 60], [50, 57, 62], [43, 50, 55]],
            [33, 36, 38, 31],
            None,
            "garage_rock",
        ),
    }

    loop_sec, chords, bass, arp, style = presets[preset]
    loop_l, loop_r = render_chord_loop(base_sr, loop_sec, chords, bass, arp, style)

    # Stereo analog room-tone floor calibrated so FLAC compression stays above
    # Flamingo's Lossless (700 kbps) and Hi-Res Lossless (2000 kbps) badges.
    if track["format"] == "flac" and sr >= 96000:
        dither_amp = 0.0022
    elif track["format"] == "flac":
        dither_amp = 0.0045
    else:
        dither_amp = 0.0005

    left, right = tile_and_upsample(loop_l, loop_r, base_sr, sr, duration, dither_amp, seed)

    if preset == "cat_chamber":
        add_cat_easter_eggs(left, right, sr)
    elif preset == "konbini_shoegaze":
        add_microwave_beeps(left, right, sr)
    elif preset == "reprise_pad":
        add_turn_signal(left, right, sr)
    elif preset == "garage_rock":
        add_garage_door_and_spectrogram_flamingo(left, right, sr)

    write_wav_pcm(wav_path, left, right, sr, bit_depth)


def encode_track(track: dict, label: str, wav_path: Path, out_dir: Path) -> Path:
    out_path = out_dir / track["filename"]
    lyrics_src = LYRICS_DIR / track["lyrics"] if track.get("lyrics") else None
    lyrics_text = lyrics_src.read_text(encoding="utf-8") if lyrics_src else None
    cover_path = COVERS_DIR / track["cover"] if track.get("cover") else None

    cmd = ["ffmpeg", "-y", "-v", "error", "-i", str(wav_path)]
    if cover_path:
        cmd += ["-i", str(cover_path), "-map", "0:a", "-map", "1:v"]
    else:
        cmd += ["-map", "0:a"]

    if track["format"] == "flac":
        cmd += ["-c:a", "flac", "-compression_level", "0"]
        if int(track["bit_depth"]) == 24:
            cmd += ["-sample_fmt", "s32", "-bits_per_raw_sample", "24"]
        else:
            cmd += ["-sample_fmt", "s16"]
        if cover_path:
            cmd += [
                "-c:v", "copy",
                "-disposition:v", "attached_pic",
                "-metadata:s:v", "title=Album cover",
                "-metadata:s:v", "comment=Cover (front)",
            ]
    elif track["format"] == "mp3":
        bitrate = f"{int(track.get('bitrate_kbps', 128))}k"
        cmd += ["-c:a", "libmp3lame", "-b:a", bitrate, "-id3v2_version", "3"]
        if cover_path:
            cmd += [
                "-c:v", "copy",
                "-disposition:v", "attached_pic",
                "-metadata:s:v", "title=Album cover",
                "-metadata:s:v", "comment=Cover (front)",
            ]
    else:
        raise ValueError(f"Unsupported format: {track['format']}")

    # Use ffmpeg's generic metadata keys so MP3 gets standard ID3v2.3 frames
    # (TIT2, TPE1, TALB, TPE2, TRCK, TPOS, TYER, TCON, TCOM, TPUB; ffmpeg writes
    # comment as TXXX:comment) and FLAC maps them cleanly to Vorbis comments.
    tags = [
        ("title", track["title"]),
        ("artist", track["artist"]),
        ("album", track["album"]),
        ("album_artist", track["album_artist"]),
        ("track", track["track_number"]),
        ("disc", track["disc_number"]),
        ("date", track["year"]),
        ("genre", track["genre"]),
        ("composer", track["composer"]),
        ("comment", track["comment"]),
        ("publisher", label),
    ]
    if lyrics_text and track.get("embed_lyrics", True):
        tags.append(("LYRICS", lyrics_text))

    for key, val in tags:
        cmd += ["-metadata", f"{key}={val}"]

    cmd.append(str(out_path))
    subprocess.run(cmd, check=True)

    # Copy sidecar lyric file when lyrics are intentionally external
    if lyrics_src and not track.get("embed_lyrics", True):
        sidecar_path = out_path.with_suffix(lyrics_src.suffix)
        shutil.copyfile(lyrics_src, sidecar_path)

    return out_path


def verify_flac_bitrate(track: dict, out_path: Path) -> None:
    """Fail if an encoded FLAC falls below Flamingo's Lossless/Hi-Res thresholds."""
    if track["format"] != "flac" or not shutil.which("ffprobe"):
        return
    res = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=bit_rate", "-of", "default=nw=1:nk=1", str(out_path)],
        capture_output=True,
        text=True,
        check=True,
    )
    bitrate_kbps = int(res.stdout.strip()) // 1000
    sr = int(track["sample_rate"])
    min_kbps = 2000 if sr >= 96000 else 700
    if bitrate_kbps < min_kbps:
        raise RuntimeError(
            f"{out_path.name}: bitrate {bitrate_kbps} kbps is below Flamingo's {min_kbps} kbps threshold for {sr} Hz"
        )


def expected_output_names(manifest: dict) -> list[str]:
    """Return every filename expected in the generated output directory."""
    names: list[str] = []
    for track in manifest["tracks"]:
        filename = track["filename"]
        names.append(filename)
        if track.get("lyrics") and not track.get("embed_lyrics", True):
            sidecar = Path(filename).with_suffix(Path(track["lyrics"]).suffix).name
            names.append(sidecar)
    return names


def check_outputs(manifest: dict, out_dir: Path) -> bool:
    """Return True if out_dir has .stamp and every expected output file."""
    if not (out_dir / ".stamp").is_file():
        return False
    expected = expected_output_names(manifest)
    for name in expected:
        path = out_dir / name
        if not path.is_file() or path.stat().st_size == 0:
            return False
    actual = {p.name for p in out_dir.iterdir() if not p.name.startswith(".")}
    return actual == set(expected)


def _check_safe_to_replace(out_dir: Path) -> None:
    """Reject replacing a non-directory or a non-empty directory that lacks .stamp."""
    if not out_dir.exists():
        return
    if not out_dir.is_dir():
        raise RuntimeError(f"Output path exists and is not a directory: {out_dir}")
    entries = list(out_dir.iterdir())
    if entries and not (out_dir / ".stamp").exists():
        raise RuntimeError(
            f"Refusing to overwrite non-empty directory without .stamp: {out_dir}"
        )


@contextmanager
def _publish_lock(out_dir: Path):
    """Serialize publishing to out_dir across parallel runs."""
    lock_path = out_dir.parent / f".{out_dir.name}.lock"
    with lock_path.open("a+", encoding="utf-8") as lock_file:
        if fcntl is not None:
            fcntl.flock(lock_file.fileno(), fcntl.LOCK_EX)
        try:
            yield
        finally:
            if fcntl is not None:
                fcntl.flock(lock_file.fileno(), fcntl.LOCK_UN)


def _cleanup_stale_siblings(out_dir: Path) -> None:
    """Remove leftover sibling directories from an interrupted atomic swap."""
    prefixes = (f".{out_dir.name}.new-", f".{out_dir.name}.old-")
    if not out_dir.parent.exists():
        return
    for entry in out_dir.parent.iterdir():
        if entry.is_dir() and entry.name.startswith(prefixes):
            shutil.rmtree(entry, ignore_errors=True)


def sync_staging_to_out(stage_dir: Path, out_dir: Path) -> None:
    """Publish staged files to out_dir via a locked, atomic sibling swap."""
    out_dir = out_dir.resolve()
    _check_safe_to_replace(out_dir)

    out_dir.parent.mkdir(parents=True, exist_ok=True)
    with _publish_lock(out_dir):
        _check_safe_to_replace(out_dir)
        _cleanup_stale_siblings(out_dir)

        new_dir = Path(tempfile.mkdtemp(prefix=f".{out_dir.name}.new-", dir=out_dir.parent))
        backup_dir: Path | None = None
        try:
            os.chmod(new_dir, 0o755)
            for staged in sorted(stage_dir.iterdir()):
                shutil.move(str(staged), str(new_dir / staged.name))
            (new_dir / ".stamp").write_text("ok\n", encoding="utf-8")

            if out_dir.exists():
                backup_dir = out_dir.parent / f".{out_dir.name}.old-{os.getpid()}-{uuid.uuid4().hex[:8]}"
                out_dir.rename(backup_dir)
            try:
                new_dir.rename(out_dir)
            except Exception:
                if backup_dir is not None and backup_dir.exists() and not out_dir.exists():
                    backup_dir.rename(out_dir)
                raise
        except Exception:
            shutil.rmtree(new_dir, ignore_errors=True)
            raise

        if backup_dir is not None and backup_dir.exists():
            shutil.rmtree(backup_dir, ignore_errors=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate the Velvet & Drywall Records test library.")
    parser.add_argument(
        "--out",
        type=Path,
        default=DEFAULT_OUT_DIR,
        help=f"Output directory for generated audio files (default: {DEFAULT_OUT_DIR})",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify that --out contains .stamp and all expected generated files, then exit.",
    )
    args = parser.parse_args()

    manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    out_dir: Path = args.out.resolve()

    if args.check:
        return 0 if check_outputs(manifest, out_dir) else 1

    if not shutil.which("ffmpeg"):
        print("error: ffmpeg is required on PATH", file=sys.stderr)
        return 1

    print(f"Generating {manifest['label']} ({len(manifest['tracks'])} tracks) -> {out_dir}")

    with tempfile.TemporaryDirectory(prefix="flamingo-test-lib-") as tmp:
        tmp_dir = Path(tmp)
        stage_dir = tmp_dir / "stage"
        stage_dir.mkdir()
        for track in manifest["tracks"]:
            wav_path = tmp_dir / f"{track['id']}.wav"
            synthesize_track(track, wav_path)
            out_path = encode_track(track, manifest["label"], wav_path, stage_dir)
            verify_flac_bitrate(track, out_path)
            size_mb = out_path.stat().st_size / (1024 * 1024)
            print(f"  + {out_path.name} ({size_mb:.2f} MB)")
        sync_staging_to_out(stage_dir, out_dir)

    print("Done.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

# Velvet & Drywall Records

"24-Bit Mastering for 3-Star Situations."

This folder generates a self-made test music library for Flamingo. Every track is synthesized locally with Python and `ffmpeg` using fixed per-track seeds, so it produces the same audio across runs while keeping PR screenshots consistent across phones, tablets, light mode, and dark mode without touching personal music libraries or committing large audio binaries to git.

The five 600x600 JPEG covers under `covers/` were AI-generated specifically for this repo with no third-party artwork or trademarks, and are distributed under the repository's GPL-3.0 license.

At a glance the library looks like a quiet indie catalog. Read the titles or open the lyrics view and it turns into seven tracks set in the same apartment building on the same Tuesday night.

## Quick start

Generate the audio files into `tools/test-library/out/` (gitignored):

```sh
python3 tools/test-library/generate.py
```

Push the library to a connected device or emulator and trigger MediaStore scanning:

```sh
./tools/test-library/seed-device.sh
```

Target a specific emulator when more than one is running:

```sh
./tools/test-library/seed-device.sh -s emulator-5554
```

Pass `--regenerate` to force rebuilding the audio before pushing (the script already rebuilds automatically whenever `manifest.json`, `generate.py`, `lyrics/`, or `covers/` change).

If Flamingo already has a cached library on the device, open Settings (profile icon) and tap **Refresh Media Library** after seeding.

Requirements: Python 3.8+ (stdlib only) and `ffmpeg` on `PATH`. `seed-device.sh` also needs `adb`.

## Tracklist and what each track tests

1. **Make a Legal U-Turn (When Possible)** by `Julian Vance, Recalculating` (*Short Cuts & Long Silences*, track 1)
   44.1 kHz / 16-bit FLAC (Lossless badge). Word-by-word TTML duet (`v1`/`v2` alternating sides) with overlapping lines near the end. Comma-separated multi-artist splitting. Emerald and amber cover for dark-mode floating lights.
2. **Recalculating (Reprise)** by `Recalculating` (*Short Cuts & Long Silences*, track 2)
   44.1 kHz / 16-bit FLAC (Lossless badge). Line-timed TTML. Pairs with track 1 so the album detail screen has more than one track, and gives `Recalculating` both a collaboration and a solo credit on its artist page.
3. **午前二時の解凍 (2:00 AM Defrost)** by `星野ミカ` (*ネオン家電 (Neon Appliances)*)
   44.1 kHz / 16-bit FLAC (Lossless badge). Japanese word-by-word TTML with both romaji `<transliterations>` (toggle off) and English `<translations>` (toggle on). Saturated cyan and magenta City Pop cover.
4. **Don't You Dare (Extended Eye Contact Mix)** by `Nora Lindqvist` (*Objects Near the Edge*)
   96 kHz / 24-bit FLAC (Hi-Res Lossless badge). Word-by-word embedded LRC with an 8-second countdown-dot gap (`18.4s` to `26.4s`). Bright white marble cover with a cobalt mug, useful for checking light-theme contrast on bright artwork.
5. **在便利商店微波爐前等待那九十秒鐘的時候我突然開始思考人生的意義（加購茶葉蛋版）** by `深夜超商哲學社` (*發票存載具*)
   44.1 kHz / 16-bit FLAC (Lossless badge). Traditional Chinese word-by-word TTML with English translation. Long title for testing truncation and marquee scrolling on narrow phones and landscape tablet sidebars.
6. **Sixty-Nine Degrees (Put a Sweater On)** by `Devon Sterling, The Velvet Thermostats, Brenda from 4B` (*Central Air, Divided Heart*)
   96 kHz / 24-bit FLAC (Hi-Res Lossless badge). Word-by-word TTML, three-way comma artist split, warm coral and gold cover.
7. **My Band Was Almost on the Radio in 2008** by `The Cul-de-Sac Prophets` (*Burned CD-R (Sharpie Label)*)
   128 kbps MP3 (no quality badge). Intentionally omits embedded cover art to test placeholders, and ships lyrics as an external sidecar `.lrc` file with a 6-second garage-door countdown gap (`17.0s` to `23.0s`) rather than an embedded tag.

## Hidden details

- **Ultrasonic cat purr.** Track 4 is mastered at 96 kHz and hides a 25 kHz tone modulated at 26 Hz during the 8-second stare gap, followed by a synthesized ceramic clink and water splash at `30.60s` when "Splash." highlights.
- **Spectrogram flamingo.** Open the final 2.6 seconds of track 7 (`33.0s` to `35.6s`) in a linear spectrogram between 2 kHz and 10.5 kHz.
- **Same building continuity.** Check the comment metadata on each file for liner notes linking Apt 4A, 4B, 4C, the 24-hour convenience store, and Brenda's 2008 garage band.

# Animated album covers

Flamingo can play a short looping video in place of an album's cover on the Now Playing screen. The videos come from your own files. If you turn on **Use API**, Flamingo also fetches square covers it can't find locally, at the quality and cache limit you choose (set the cache limit to 0 for stream-only playback).

## Turn it on

Open **Settings > User Interface > Animated Album Covers** and switch on **Animated Album Covers**. The feature is off by default, and nothing plays until you turn it on. On Android 13 and later, Flamingo also asks for permission to read videos. Without it, Android hides the video files from the app.

## Where to put the files

Make a folder named `anim` and put one video per album in it, named after the album:

```
Music/
├── anim/
│   ├── UTOPIA.mp4
│   └── UTOPIA.tall.mp4
└── Travis Scott/
    └── UTOPIA/
        ├── 01 HYAENA.flac
        └── ...
```

Flamingo looks for `anim` in the song's own folder first, then in each parent folder up to the root of the storage (`/storage/emulated/0` or an SD card). The first `anim` folder that has a match wins. So you can keep one `anim` folder for the whole library, or put one next to each album to override it.

### File names

The file name is the album name as it appears in Flamingo, plus `.mp4`. Matching is forgiving:

- Upper and lower case don't matter. `utopia.mp4` matches `UTOPIA`.
- Punctuation and spaces don't matter. Android won't let you use `\ / : * ? " < > |` in a file name, so for the album `Sunset Drive: Vol. 1` any of `Sunset Drive Vol. 1.mp4`, `Sunset Drive_ Vol. 1.mp4` or `Sunset Drive - Vol 1.mp4` works.
- Accented letters match whether the name was saved composed or decomposed, which matters for files copied from a Mac.
- `.mp4`, `.m4v` and `.mov` all work.

An album named only with symbols, like `÷` or `+`, needs the exact name: `÷.mp4`.

## Square and tall covers

`<album>.mp4` is the square cover. `<album>.tall.mp4` is an optional portrait video, such as 1080×1920, for the full-screen look.

| Layout | What plays |
| --- | --- |
| Portrait | The tall video if there is one, filling the screen and fading out above the controls. Otherwise the square video, full width at the top, fading out at the bottom edge. |
| Landscape, on phones and tablets | The square video inside the cover card, with no fade. Tall videos aren't used here. |

Tall covers only come from local files. The API only provides square ones. In portrait, if you have a tall video for an album, Flamingo doesn't download a square one, since it wouldn't be shown. A square video in a nearer `anim` folder still beats a tall one further up, so a per-album folder can override a library-wide tall cover.

## If a cover doesn't play

- Check that **Animated Album Covers** is on.
- Check the album name in Flamingo's album list. Flamingo uses the album tag, not the folder name. A file with no album tag gets its folder name as the album.
- Make sure the video plays in another app. Flamingo skips files it can't decode, and H.264 in an MP4 works on every device.
- If you just added the file, skip to another song and back. Flamingo looks for the cover when the song changes.

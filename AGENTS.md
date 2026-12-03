# Agent instructions

## Screenshots for visual changes

Any change that alters what the app looks like needs before and after screenshots. That covers Compose UI code, themes and colors, drawables, layouts, widgets, animations that settle into a different end state, and any string the app shows on screen. Skip this for changes with no visible effect.

1. Before editing, build and install the app from the base branch and capture each affected screen twice: on a phone in portrait, and on a large screen (tablet or foldable) in landscape. Flamingo switches to a separate iPad-style layout in landscape on large screens, so a change can look fine in one and break the other.
2. After the change, capture the same screens on the same devices, in the same state: same song playing, same scroll position, same light or dark theme. If the change touches colors or theming, capture both light and dark.
3. Show all the images to the user in the chat before calling the work done.
4. Add them to the PR description as a table with Before and After columns and one row each for phone and large screen.

Capture straight from a device or emulator with adb:

```sh
adb exec-out screencap -p > before-phone.png
```

Upload them with `gh`'s `--attach` flag (gh 2.99 or later) on `gh pr create`, `gh pr edit` or `gh pr comment`. Write the table in a body file that references the local paths, such as `![Now playing after, phone](./after-phone.png)`, then pass each file with `--attach`. `gh` uploads them and rewrites those references to the hosted URLs. `gh` resolves paths in a body file relative to that file's directory, so keep `body.md` next to the images. Keep both outside the repo and never commit them.

```sh
gh pr create --body-file body.md \
  --attach ./before-phone.png --attach ./after-phone.png \
  --attach ./before-large.png --attach ./after-large.png
```

The repo is public and the app shows whatever music is on the device: song titles, artists, album art, playlist names. Take screenshots with a test library of royalty-free or self-made tracks, not someone's personal collection.

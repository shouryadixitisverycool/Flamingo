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

The repo is public and the app shows whatever music is on the device: song titles, artists, album art, playlist names. Take screenshots with the built-in self-made test library instead of a personal collection:

```sh
./tools/test-library/seed-device.sh
# When both a phone and a tablet are connected:
./tools/test-library/seed-device.sh -s <adb-serial>
```

See `tools/test-library/README.md` for what each track covers (TTML/LRC lyrics, duets, translations, Lossless/Hi-Res badges, bright/dark covers, CJK titles, and missing artwork).

## Cloud machines for KVM and GPU tests

`devbox`, the dev server agents run on, is an EC2 t4g.2xlarge ARM instance in ap-south-1 with no KVM and no GPU. The Android Emulator won't run here, and Redroid can't decode H.264 video or run hardware-accelerated tests. Checking that animated album covers actually play is one thing you can't do on devbox.

When a test needs KVM or a GPU, you can launch an AWS machine on demand. devbox's IAM role, `claude-devbox`, can launch bare-metal instances (`*.metal`, such as c5.metal, which has KVM) and GPU instances (g4dn, g5, g5g) in ap-south-1 only. Tag every instance you launch `owner=claude-devbox`. The role can only stop or terminate instances that carry that tag. Put the machine in security group `sg-0b18982b971e579bb` (claude-kvm-sg) on devbox's subnet, and reach it over its private IP.

Use the `cloud-kvm` helper on devbox (`cloud-kvm up`, `cloud-kvm status`, `cloud-kvm down`) and the `cloud-kvm` skill in `~/.claude/skills/` rather than launching instances by hand. Both are still being built, so run `cloud-kvm --help` or read the skill for current usage.

1. Launch one only for a real KVM or GPU need. A bare-metal instance costs about $4 to $5 an hour on demand.
2. Prefer spot. It's enabled on the account and costs less.
3. Every machine must terminate itself after 2 hours at most.
4. Run `cloud-kvm down` as soon as you're finished.

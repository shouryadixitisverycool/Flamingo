# Releasing

Flamingo uses two GitHub Actions CD workflows alongside [CI](../.github/workflows/ci.yml):

1. [Release](../.github/workflows/release.yml) runs on `v*` tag pushes or manual `workflow_dispatch` for an existing tag. It checks that the tag matches `versionName` and that `versionCode` increased since the previous `v*` tag, runs unit tests and lint, builds and verifies a signed release APK, attaches `SHA256SUMS.txt` and gzipped `mapping.txt.gz`, records a build provenance attestation, and creates a draft GitHub Release. It refuses to overwrite an already-published release.
2. [Nightly](../.github/workflows/nightly.yml) runs on pushes to `master` (ignoring docs-only changes) or manual `workflow_dispatch` on `master`. It runs unit tests, builds a signed `nightly` APK (`yos.music.player.nightly`, labeled Flamingo Nightly) so it installs side-by-side with stable Flamingo, force-moves the `nightly` tag to the built commit, and updates the rolling `nightly` pre-release. Nightly `versionCode` is set to UTC epoch minutes so upgrades stay monotonic across runs and re-runs.

## One-time GitHub setup

Both workflows run inside GitHub Environments (`release` and `nightly`). Storing signing secrets inside those Environments with deployment branch/tag rules keeps them isolated from feature branches:

- `release` environment: restrict deployment to `v*` tags.
- `nightly` environment: restrict deployment to the `master` branch.

Repository-level secrets also work as a fallback, though Environment-scoped secrets are safer.

### Stable release secrets (`release.yml`)

| Secret | Value |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded release `.jks` / `.keystore` file (`base64 < release.jks \| tr -d '\n'`) |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias inside the keystore |
| `RELEASE_KEY_PASSWORD` | Key password |

Optional variable: set `RELEASE_CERT_SHA256` (in the `release` environment or repository variables) to the SHA-256 fingerprint of your release signing certificate to fail the build if the wrong keystore is ever loaded.

### Nightly release secrets (`nightly.yml`)

Use a separate keystore for nightly builds so your stable signing key stays isolated. Until these secrets are configured, `nightly.yml` skips publishing on `master` pushes instead of failing.

Generate a dedicated nightly keystore:

```sh
keytool -genkeypair -v \
  -keystore flamingo-nightly.jks \
  -storetype PKCS12 \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -alias flamingo-nightly \
  -dname "CN=Flamingo Nightly"
```

Upload the secrets with `gh` (add `--env nightly` if you created the `nightly` Environment):

```sh
base64 < flamingo-nightly.jks | tr -d '\n' | gh secret set NIGHTLY_KEYSTORE_BASE64
gh secret set NIGHTLY_KEYSTORE_PASSWORD
gh secret set NIGHTLY_KEY_ALIAS --body "flamingo-nightly"
gh secret set NIGHTLY_KEY_PASSWORD
```

| Secret | Value |
| --- | --- |
| `NIGHTLY_KEYSTORE_BASE64` | Base64-encoded nightly keystore |
| `NIGHTLY_KEYSTORE_PASSWORD` | Nightly keystore password |
| `NIGHTLY_KEY_ALIAS` | Nightly key alias |
| `NIGHTLY_KEY_PASSWORD` | Nightly key password |

Optional variable: set `NIGHTLY_CERT_SHA256` to verify the nightly signing certificate SHA-256 digest during builds.

### Repository ruleset notes

- If you enable tag protection rules, scope them to `v*` so `nightly.yml` can force-update the `nightly` tag.
- Do not enable GitHub's "Immutable releases" setting if you want the rolling `nightly` pre-release to replace assets in place.

## Cutting a stable release

1. Bump `defaultVersionCode` and `versionName` in `app/build.gradle` (for example, `def defaultVersionCode = 4` and `versionName "2.2.0"`) and merge to `master`.
2. Tag that commit and push the tag:
   ```sh
   git tag v2.2.0
   git push origin v2.2.0
   ```
   You can also re-run the Release workflow manually via `workflow_dispatch` by supplying an existing `v*` tag.
3. Wait for the Release workflow to finish, open the draft release on GitHub, edit the notes or screenshots, and publish it.

Tags containing a hyphen (such as `v2.2.0-rc.1`) are automatically marked as pre-releases.

## Local signing

Local builds read `flamingo.release.*` (and optionally `flamingo.nightly.*`) from `local.properties`, falling back to `RELEASE_*` / `NIGHTLY_*` environment variables when absent:

```properties
flamingo.release.storeFile=/path/to/release.jks
flamingo.release.storePassword=...
flamingo.release.keyAlias=...
flamingo.release.keyPassword=...
```

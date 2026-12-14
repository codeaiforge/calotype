# ADR-0043: Upload key custody and the signed release build
- Status: accepted
- Date: 2026-12-14
- Deciders: Dimitris Sofianos

## Context
The release workflow published only the calotype CLI (#103). Google Play needs a signed Android
App Bundle; sideloading needs an APK. A signing key in the repo, or a key that cannot be
recovered, would be a lasting problem: an app on Play can only be updated with the same key.

## Decision
- **Play App Signing holds the app signing key.** We sign uploads with a separate upload key;
  Google re-signs for devices. A lost or leaked upload key can be reset through Play Console
  support without breaking updates.
- **The upload key:** RSA 4096, PKCS12, alias `upload`, valid 30 years, made with `keytool` on the
  developer's desktop. It lives in `~/.config/calotype/upload.jks`, its passwords in
  `~/.config/calotype/upload.env` (both mode 600, outside the repo). Certificate SHA-256:
  `57:6D:2C:82:9C:5B:65:26:D9:E2:FC:7E:66:06:79:44:C7:B6:E1:6D:E9:71:B7:DF:05:C8:79:B2:AE:E9:F1:00`.
- **Backup:** the two files go into the password manager; the desktop copy is not the only one.
- **CI:** GitHub Actions secrets `CALOTYPE_UPLOAD_KEYSTORE_B64`, `CALOTYPE_UPLOAD_STORE_PASSWORD`,
  `CALOTYPE_UPLOAD_KEY_PASSWORD`. The release workflow's `android` job runs on the desktop runner
  (ADR-0038), writes the keystore to the job's temp folder and removes it when the step ends.
  Only tag pushes and manual runs of `release.yml` see the secrets; `ci.yml` never does.
- **The build:** the `release` build type has R8 and resource shrinking, and signs with the upload
  key when `CALOTYPE_UPLOAD_STORE_FILE` and the passwords are set; without them it builds unsigned.
  Locally: `set -a; . ~/.config/calotype/upload.env; set +a; ./gradlew :app:bundleRelease`.
- **Assets per release:** `calotype-<ver>.aab` (for Play), `calotype-<ver>-arm64.apk` (sideloading,
  signed with the upload key) and the CLI, all in `SHA256SUMS`.

## Consequences
### Positive
- No key material in the repo; a lost upload key is recoverable through Play.
- The sideload APK and the Play install differ in signature only (upload key vs. Play's key).
### Negative
- The sideload APK cannot update a Play install, or the reverse; users switching uninstall first.
- A debug build and a release build cannot be installed over each other (same application id,
  different keys): testing a release on the Redmi means uninstalling the debug app and its data.
- Releases build only while the desktop is on.

## Alternatives considered
- **Sign with the app signing key ourselves (no Play App Signing):** a lost key ends updates.
- **Keystore in the repo, encrypted:** the password still has to live somewhere; no gain.
- **Build on GitHub-hosted runners:** the native build needs the NDK, cargo-ndk and cargo-about
  installed per run (about 15 billed minutes); the desktop runner has them.

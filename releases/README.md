# Releases Catalogue

This directory catalogues every packaged build of **YanNFC Multi Tool** (`io.github.yada912.cardscanner`), including installable `.apk` files, R8-shrunk Play Store `.aab` bundles, deobfuscation `mapping.txt` files, release notes, and SHA-256 checksums.

For machine-readable tooling integration, see [`releases.json`](releases.json).

---

## Version History

| Version | `versionCode` | Date | Channel | Debug APK | Release APK | Play Store AAB | Notes |
|---|---|---|---|---|---|---|---|
| **v0.3.0** | `3` | 2026-12-25 | E-Money Hub + Lab | [`yannfc-multi-tool-v0.3.0-debug.apk`](v0.3.0/yannfc-multi-tool-v0.3.0-debug.apk) (10.9 MB) | [`yannfc-multi-tool-v0.3.0-release-unsigned.apk`](v0.3.0/yannfc-multi-tool-v0.3.0-release-unsigned.apk) (1.6 MB) | [`yannfc-multi-tool-v0.3.0-release-unsigned.aab`](v0.3.0/yannfc-multi-tool-v0.3.0-release-unsigned.aab) (4.0 MB) | [Release Notes](v0.3.0/RELEASE_NOTES.md) |
| **v0.2.0** | `2` | 2026-12-17 | OLED Compose UI | [`yannfc-multi-tool-v0.2.0-debug.apk`](v0.2.0/yannfc-multi-tool-v0.2.0-debug.apk) (10.3 MB) | [`yannfc-multi-tool-v0.2.0-release-unsigned.apk`](v0.2.0/yannfc-multi-tool-v0.2.0-release-unsigned.apk) (1.5 MB) | [`yannfc-multi-tool-v0.2.0-release-unsigned.aab`](v0.2.0/yannfc-multi-tool-v0.2.0-release-unsigned.aab) (3.6 MB) | [Release Notes](v0.2.0/RELEASE_NOTES.md) |
| **v0.1.0** | `1` | 2026-12-17 | Headless System | [`card-scanner-v0.1.0-debug.apk`](v0.1.0/card-scanner-v0.1.0-debug.apk) (2.7 MB) | [`card-scanner-v0.1.0-release-unsigned.apk`](v0.1.0/card-scanner-v0.1.0-release-unsigned.apk) (305 KB) | [`card-scanner-v0.1.0-release-unsigned.aab`](v0.1.0/card-scanner-v0.1.0-release-unsigned.aab) (590 KB) | [Release Notes](v0.1.0/RELEASE_NOTES.md) |

---

## Which Artifact Should I Use?

- **`*-debug.apk`** (`io.github.yada912.cardscanner.debug`) — Pre-signed with the Android debug key for immediate sideloading via `adb install` on test phones (such as the Infinix Hot 11S NFC) alongside any Play Store release build.
- **`*-release-*.apk`** (`io.github.yada912.cardscanner`) — R8-minified and resource-shrunk APK. Unsigned unless `keystore.properties` (or `RELEASE_*` env vars) are provided during build.
- **`*-release-*.aab`** (`io.github.yada912.cardscanner`) — Android App Bundle with language/density/ABI splits enabled for **Google Play Store** upload. Sign with your Play Upload Keystore before uploading to Google Play Console (see [`docs/PLAY_STORE_GUIDE.md`](../docs/PLAY_STORE_GUIDE.md)).
- **`mapping.txt`** — R8 ProGuard symbol mapping file for Play Console crash deobfuscation.

---

## Verify Checksums

Verify integrity before installing or uploading any build:

```bash
cd releases/v0.3.0
sha256sum -c SHA256SUMS.txt
```

---

## Cut & Package a New Release

1. Update `versionCode` and `versionName` in [`app/build.gradle.kts`](../app/build.gradle.kts) and document changes in [`CHANGELOG.md`](../CHANGELOG.md) and `fastlane/metadata/android/*/changelogs/<versionCode>.txt`.
2. (Optional, for signed release APK & Play Store AAB) Configure [`keystore.properties`](../keystore.properties.example).
3. Run:
   ```bash
   ./scripts/package-release.sh
   ```
4. Add `releases/v<version>/RELEASE_NOTES.md`, update [`releases.json`](releases.json) and this table, commit, and push tag `v<version>` (or run [`.github/workflows/release.yml`](../.github/workflows/release.yml)).

# Google Play Store Publication Guide

This guide covers everything required to package, sign, review, and publish **card-scanner** (`io.github.yada912.cardscanner`) on the Google Play Store once the UI/UX layer is complete.

---

## 1. Play Store Prerequisites Already Configured

The project already includes the technical prerequisites required by Google Play Console:
- **Android App Bundle (`.aab`)** packaging with ABI, screen density, and language splits enabled in [`app/build.gradle.kts`](../app/build.gradle.kts).
- **Target SDK 35** (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`) compliant with Google Play's API-level policy.
- **R8 Minification & Resource Shrinking** (`isMinifyEnabled = true`, `isShrinkResources = true`) with hardened `kotlinx.serialization` & HCE rules in [`app/proguard-rules.pro`](../app/proguard-rules.pro) and automatic `mapping.txt` retention in `releases/`.
- **16 KB Page Size Compatibility:** Zero native C/C++ `.so` libraries (`pure Kotlin + Android SDK`), so 16 KB page-size validation passes automatically.
- **Backup & Data Privacy Hardening:** `android:allowBackup="false"`, [`backup_rules.xml`](../app/src/main/res/xml/backup_rules.xml), [`data_extraction_rules.xml`](../app/src/main/res/xml/data_extraction_rules.xml), and zero `INTERNET` / storage permissions.
- **Predictive Back & Themed Icons:** `android:enableOnBackInvokedCallback="true"` and adaptive monochrome icon layers.
- **Fastlane Store Listing Metadata:** Ready-to-upload `en-US` and `id` descriptions & changelogs under [`fastlane/metadata/android/`](../fastlane/metadata/android/).

---

## 2. Generate an Upload Keystore & Configure Signing

Google Play uses **Play App Signing**: Google holds the final app signing key, and you sign `.aab` uploads with your **Upload Key**.

1. Generate a secure upload keystore locally (keep it outside the repository and back it up safely — never commit `.jks` files!):
   ```bash
   keytool -genkeypair -v \
     -keystore ~/card-scanner-upload.jks \
     -alias card-scanner-upload \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Copy [`keystore.properties.example`](../keystore.properties.example) to `keystore.properties` (already gitignored) and fill in your values:
   ```properties
   storeFile=/home/you/card-scanner-upload.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=card-scanner-upload
   keyPassword=YOUR_KEY_PASSWORD
   ```
3. Or configure GitHub Actions secrets for automated signed releases via [`.github/workflows/release.yml`](../.github/workflows/release.yml):
   - `KEYSTORE_BASE64`: `base64 -w0 ~/card-scanner-upload.jks`
   - `RELEASE_STORE_PASSWORD`
   - `RELEASE_KEY_ALIAS`
   - `RELEASE_KEY_PASSWORD`

---

## 3. Build a Signed Release Bundle (`.aab`) & Archive It

Run the release packaging script:
```bash
./scripts/package-release.sh
```
This outputs into `releases/v<version>/`:
- `card-scanner-v<version>-release-signed.aab` → **Upload this `.aab` to Google Play Console**
- `mapping.txt` → **Upload as the R8 deobfuscation file** in Play Console (or attach to the App Bundle Explorer)
- `card-scanner-v<version>-release-signed.apk` & `-debug.apk` → Direct GitHub Releases sideloading
- `SHA256SUMS.txt` → Verified cryptographic checksums

---

## 4. Google Play Console Declarations Checklist

### A. App Access & Permissions
- **Permissions declared:** Only `android.permission.NFC`.
- **Network usage:** None (`hasInternetPermission = false`).

### B. Data Safety Form (Exact Answers)
Because the app works 100% offline with zero telemetry or servers:
1. **Does your app collect or share any of the required user data types?** → **No**
2. **Privacy Policy URL:** Host or link raw/rendered [`PRIVACY_POLICY.md`](../PRIVACY_POLICY.md) (e.g., `https://github.com/Yada912/card-scanner/blob/main/PRIVACY_POLICY.md` or GitHub Pages URL).

### C. Content & NFC Policy Compliance (Important for Review!)
Google Play strictly reviews NFC utilities against **Financial Fraud / Deceptive Behavior / Unauthorized Access** policies:
- **Do** clearly present the app as a **personal NFC tag organizer, NDEF writer/reader, and developer HCE testing utility** (matching [`fastlane/metadata/android/en-US/full_description.txt`](../fastlane/metadata/android/en-US/full_description.txt)).
- **Do** keep the built-in authorized-use notice visible in the app's UI/about screen and never claim the app bypasses bank EMV cryptography, clones payment cards, or bypasses proprietary transit/building security.
- **Do** verify `appInfo.privacyPolicyUrl` and `appInfo.licenseSpdx` are accessible in the UI's Settings/About screen once UI/UX is built.

### D. Personal Play Developer Account Rollout
- New personal Google Play Developer accounts require a **closed test with at least 12 opted-in testers for 14 continuous days** before applying for Production access.
- Before submitting to Production, replace the headless `MainActivity` with the UI/UX layer, add 512×512 launcher artwork, a 1024×500 feature graphic, and 2–8 screenshots in `fastlane/metadata/android/en-US/images/`.

---

## 5. Noncommercial License Note on Play Store Distribution

This codebase is licensed under **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](../LICENSE)).
- **You (the copyright holder / Licensor)** retain full rights to publish official builds to Google Play (for free/noncommercial distribution, or under separate terms if you are the sole copyright holder — note that third-party contributions under `CONTRIBUTING.md` are licensed under PolyForm Noncommercial 1.0.0 unless contributors grant separate commercial rights).
- **Third parties** cannot commercially redistribute, sell, or monetize forks of this app on Google Play without separate written permission from the copyright holder.

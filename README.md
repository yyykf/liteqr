# LiteQR (简扫)

English | [简体中文](README.zh-CN.md)

A fast, ad-free, 100% offline Android QR code scanner built with Kotlin, Jetpack Compose (Material 3), CameraX, and ZXing-C++. It declares **zero network permissions**, confirms every scan before opening anything, and handles cross-device Passkey (`FIDO:/...`) sign-in QR codes cleanly via verified Google Play services.

Built to solve an everyday annoyance: when signing in to Google or other desktop accounts with a cross-device Passkey QR code (`FIDO:/...`), many stock camera apps fail to forward `FIDO:/`, chat apps decode it as plain text, and top Play Store scanners are bloated with slow splash screens and ads. LiteQR relies exclusively on standard Android APIs (`minSdk 26` / Android 8.0+), with no OEM-specific hacks, and includes full **English (default)** and **Simplified Chinese (`zh`)** UI localization.

---

## Preview

> UI showcase mockups rendered directly from the app's Material 3 color tokens, vector drawables, and string resources (demo data only).

| Minimalist Viewfinder | Passkey (`FIDO:/`) Confirm | Anti-Phishing Warning | Local Redacted History |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/en/01-viewfinder.png" alt="Minimalist viewfinder" width="210" /> | <img src="docs/screenshots/en/02-fido-passkey.png" alt="Passkey confirmation sheet" width="210" /> | <img src="docs/screenshots/en/03-phishing-warning.png" alt="Anti-phishing warning sheet" width="210" /> | <img src="docs/screenshots/en/04-history.png" alt="Local redacted scan history" width="210" /> |

## Key Features

- **Instant, distraction-free scanning**: Pure dark splash transitions directly into the live viewfinder — no splash ads, no laser animation, no settings screen. Confirmation sheets and history follow the system light/dark theme.
- **Three standard Android entry points**:
  1. Launcher icon (`LiteQR` in English, `简扫` in Chinese);
  2. Quick Settings Tile (standard Android `TileService`, labeled `Scan QR` / `扫码`);
  3. System Share sheet (`ACTION_SEND` `image/*`) to decode images directly from your gallery or chat apps without requesting camera permission first.
- **Native offline decoding (`ZXing-C++`)**: QR Code format only (no accidental 1D barcode hits), 16 KB memory page aligned. Static images go through sRGB `ARGB_8888` normalization and a multi-scale smoothing cascade tuned for stylized round-dot Chrome/Apple Passkey QR codes and photos of computer monitors.
- **Confirm-before-launch & security guardrails**:
  - **Passkeys (`FIDO:/...`)**: Strictly validated format and length; dispatched exclusively to `com.google.android.gms` after verifying both system-app flags and official Google SHA-256 signing certificates. Launches canonical uppercase `FIDO:/` first with a single fallback to lowercase `fido:/`.
  - **Web links (`http(s)://`)**: Tail-preserving hostname display measured against actual rendered width, rejects fullwidth delimiter/backslash parser confusion, and flags `@` userinfo spoofing (demoting the primary button to Tonal), IDN/punycode domains, raw IPs, and unencrypted HTTP.
  - **Sensitive codes (`otpauth://`, `WIFI:`)**: Secrets and passwords are masked by default with a visibility toggle, and clipboard copies set Android's sensitive content flag (`EXTRA_IS_SENSITIVE`).
  - **Dangerous schemes blocked**: Blocks `file:`, `content:`, `javascript:`, `data:`, and `intent:` — never calls `Intent.parseUri()`, view and copy only.
  - **Regular custom schemes**: `tel:` (dialer only), `mailto:`, `sms:`, `geo:`, and app deep links clearly show the scheme and raw payload before you choose whether to hand them off.
- **Lightweight local history & tiered privacy retention**:
  - System Auto Backup and device-to-device transfer are completely disabled (`allowBackup=false` + `dataExtractionRules`);
  - Lazy native `SQLiteOpenHelper` keeps the latest 100 scans atomically (deduplicated & bumped to top, right-to-left swipe delete with Undo, clear all);
  - Raw `FIDO:/` payloads live **in process memory only** (re-openable if you dismiss the card by mistake, automatically cleared on process death); `otpauth://` and `WIFI:` rows persist redacted metadata only — secrets and passwords are never written to disk.
- **Bilingual UI**: Default **English** (`res/values/strings.xml`) and **Simplified Chinese** (`res/values-zh/strings.xml`), with dynamic locale-aware date/time and history formatting.

## Permissions & Zero-Network Guarantee

Every CI build and release passes a **strict allowlist permission gate** via [scripts/verify_apk.sh](scripts/verify_apk.sh):

| Permission | Type | Purpose |
|---|---|---|
| `android.permission.CAMERA` | Runtime (only prompt) | Live camera scanning; gallery picker and share-to-scan still work if denied |
| `android.permission.VIBRATE` | Normal (install-time, no prompt) | Single subtle haptic confirmation on scan success (works even when touch haptics are off) |
| `INTERNET` / `ACCESS_NETWORK_STATE` / Storage | **None (explicitly forbidden)** | Physically 100% offline; gallery access uses Android's official Photo Picker |

## Non-Goals

To stay fast, minimal, and easy to audit, LiteQR deliberately excludes: settings screens, QR generation, 1D barcodes, in-app browsers, link previews/favicons, URL unshorteners, cloud reputation lookups, scan sounds, history search/favorites, ads, and analytics.

## Known Limitations

- **Minimum Android version**: Android 8.0 (API 26).
- **Cross-device Passkey (`FIDO:/`) authorization**: Relies on Android 9+ and preinstalled official Google Play services (`com.google.android.gms`). On de-Googled AOSP devices, `FIDO:/` QR codes are still scanned and displayed cleanly, but Google's system Passkey prompt cannot be launched.

## Downloads & Signature Verification

> After downloading `LiteQR-vX.Y.Z.apk` and `LiteQR-vX.Y.Z.apk.sha256` from GitHub Releases, verify integrity with `sha256sum -c LiteQR-vX.Y.Z.apk.sha256`.

Official release signing certificate SHA-256 fingerprint:

```text
6fbf7e9933e2ea0b60c09ed866f2bf14fc546d5190c43e2e9b39563d669c2829
```

## Building Locally & Contributing

Prerequisites: JDK 21 and Android SDK (Platform `36.1` + Build Tools `36.0.0`).

### Contributors / Debug Builds (no keystore required)

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build and install Debug APK (.debug applicationId suffix, installs alongside Release)
./gradlew installDebug
```

### Release Build & Permission Gate

```bash
# Produces app-release-unsigned.apk without keystore.properties, or signed app-release.apk when configured
./gradlew testDebugUnitTest assembleRelease

# Run strict APK permission & package allowlist gate
./scripts/verify_apk.sh app/build/outputs/apk/release/app-release.apk
```

### Release PR & 3-Stage Hardened Release Pipeline

Defined in [.github/workflows/release.yml](.github/workflows/release.yml) with [release-please-config.json](release-please-config.json):

1. **Release PR (`release-please`)**: Every `feat:` / `fix:` PR merged into `main` automatically opens or updates a Release PR that bumps the semantic version and updates `CHANGELOG.md`. Merging the Release PR creates the `vMAJOR.MINOR.PATCH` tag and a **Draft** GitHub Release (manual `v*` tag pushes on `main` are also supported).
2. **Build Job** (`contents: read`, no signing secrets): checks out the exact tag, verifies it is on `main`, runs unit tests, builds the unsigned release APK, enforces the strict permission gate, and exports the artifact SHA-256;
3. **Sign Job** (protected `release` Environment restricted to `main` and `v*`, never executes repo Gradle code): independently re-verifies unsigned digest, package name, and permission allowlist, then runs `zipalign -f -P 16 4` and `apksigner sign`;
4. **Publish Job** (`contents: write`): verifies 16 KB alignment, APK signature, and permission allowlist, generates `.sha256`, attaches assets to the Draft Release, and publishes it.

Required Secrets under the `release` Environment:
- `LITEQR_KEYSTORE_BASE64`: Base64-encoded release keystore (`base64 -i signing/liteqr-release.jks | tr -d '\n'`)
- `LITEQR_KEYSTORE_PASSWORD`: Keystore password
- `LITEQR_KEY_ALIAS`: Signing key alias
- `LITEQR_KEY_PASSWORD`: Signing key password
- `LITEQR_EXPECTED_CERT_SHA256` (recommended): Expected signing certificate SHA-256 digest

## Third-Party Licenses

LiteQR uses the following open-source libraries (Apache License 2.0):
- [zxing-cpp](https://github.com/zxing-cpp/zxing-cpp) — Apache-2.0
- [AndroidX / Jetpack Compose / CameraX](https://developer.android.com/jetpack/androidx) — Apache-2.0

## License

Copyright 2026 KaiFan Yu (code4j). Licensed under the [Apache License 2.0](LICENSE).

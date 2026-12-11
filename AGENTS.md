# AGENTS.md

LiteQR (`site.code4j.liteqr`) is an offline, zero-network Android QR code scanner.

## Verification

- Run `./gradlew testDebugUnitTest assembleRelease --no-daemon` (AGP 9 has no `testReleaseUnitTest`) and `./scripts/verify_apk.sh <apk-path>`.
- Core invariants (strict permissions, EN/ZH string parity, no `Intent.parseUri`, pure `content` package, redacted history storage, `allowBackup=false`, `singleTask`, pinned Action SHAs, and Gradle-free `sign` job) are enforced by `ProjectInvariantsTest` and `scripts/verify_apk.sh` — fix failing checks rather than weakening them.

## Product & UX Boundaries

- **Non-Goals**: Do not add settings screens, QR generation, 1D barcodes, in-app browsers, link previews/favicons, network access, scan sounds, ads, or analytics unless explicitly requested.
- **Confirm before launch**: Every scan must go through `ResultBottomSheet` before launching external apps (including `FIDO:/`). Cards showing danger warnings (`@` URL userinfo spoofing or blocked schemes) must never render a Filled primary button.
- **Localization**: Default locale is English (`res/values/strings.xml`) with Simplified Chinese in `res/values-zh/strings.xml`; keep user-facing copy out of Kotlin code.

## Git & Release

- Land all changes via PR into protected `main` with passing `CI / verify` and Conventional Commits (`feat:`/`fix:`/`perf:` drive `release-please`).

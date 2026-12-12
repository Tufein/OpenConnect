# F-Droid preparation (draft)

**Status: draft only.** No metadata has been submitted to F-Droid and no F-Droid build exists. This document prepares a
recipe for the existing `store` flavor; it does not claim that Cercis is available on F-Droid.

The `store` flavor is the one to build: it has no in-app updater, no `REQUEST_INSTALL_PACKAGES` permission and no
FileProvider. The `github` flavor must never be sent to F-Droid.

## What F-Droid needs

- A free-software licence for the whole app: **AGPL-3.0-or-later** (`LICENSE`, `NOTICE`). ✅ Verified (repo).
- Source that builds on F-Droid's buildserver with no prebuilt proprietary dependencies. The app uses AndroidX,
  Kotlin, kotlinx.serialization/coroutines (Apache-2.0) and fonts under the OFL; there is no Google Play Services,
  Firebase, ad SDK or crash reporter. ✅ Verified (repo; `android/app/build.gradle.kts`).
- A unique application ID: `nl.tufein.openconnect`. ✅ Verified (repo).
- A tag or full commit hash, a version name/code and a Gradle task. At each release, fill in the current tag, version
  name/code and full commit hash; do not reuse an older recipe's numbers. Current example at the time of writing:
  `v2.7.0` / `178` (the tag exists; see the recipe pattern below).
- Listing text, icon, screenshots and a feature graphic. Text and icon exist; feature graphic and screenshots are
  blockers (see `fastlane/metadata/android/IMAGE_TODO.md`).
- A final name: **Cercis** (decided 2026-11-25, see [NAME.md](NAME.md)). The old “OpenConnect (working title)” is no
  longer used. F-Droid already lists an OpenConnect VPN client (`net.openconnect_vpn.android`); the name is different
  now, but legal clearance of Cercis is still open.

## Recipe (draft)

This is the intended `metadata/nl.tufein.openconnect.yml` for an `fdroiddata` merge request. It is **not** committed to
this repository as a live F-Droid file because F-Droid metadata belongs in the `fdroiddata` repository; keep this copy
as the source of truth for the submitter.

At each release, replace `X.Y.Z` / `NNN` / `<full commit hash>` below with the current release tag, its `versionCode`
and the full commit hash of that tag. The `2.7.0` / `178` values named in the notes are an example of that pattern at
the time of writing (2026-12-12), not a permanent recipe.

```yaml
Categories:
  - Sports & Health
License: AGPL-3.0-or-later
AuthorName: Tufein and Cercis contributors
SourceCode: https://github.com/Tufein/OpenConnect
IssueTracker: https://github.com/Tufein/OpenConnect/issues
Changelog: https://github.com/Tufein/OpenConnect/blob/main/CHANGELOG.md
RepoType: git
Repo: https://github.com/Tufein/OpenConnect.git

Builds:
  - versionName: X.Y.Z            # at release time: the current tag without the `v` (example at writing: 2.7.0)
    versionCode: NNN              # at release time: the current versionCode (example at writing: 178)
    commit: <full commit hash>    # at release time: the full hash of the vX.Y.Z tag
    subdir: android
    gradle:
      - store
    output: app/build/outputs/apk/store/release/app-store-release.apk
    gradleprops: openconnect.minify=false

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: X.Y.Z
CurrentVersionCode: NNN
```

Notes on the fields:

- `gradle: - store` is the F-Droid spelling for the `store` build flavor. F-Droid then runs
  **`assembleStoreRelease`** (its Gradle build is `assemble<Flavor>Release`). Do not write
  `assembleStoreRelease` in the `gradle:` list; that would be treated as a flavor name. The task this project uses
  locally is `:app:bundleStoreRelease` for the AAB and `:app:assembleStoreRelease` for the APK; F-Droid builds the APK.
- `output:` is relative to `subdir` (`android/`). ✅ The path exists in a local build.
- `commit:` must be a **full commit hash**, not a branch or tag name (F-Droid's metadata reference says so). 🚫 At each
  release, replace the placeholder with the full hash of the current `vX.Y.Z` tag and create the tag before submitting
  (example at writing: the `v2.7.0` tag).
- `gradleprops: openconnect.minify=false` is a reproducibility aid, not a requirement. R8 is deterministic within
  one toolchain, but F-Droid's build JDK/SDK may differ. Turning shrinking off makes the APK larger but removes a
  common source of non-reproducible bytecode. Test both ways with `fdroid build --test`; if the minimized build is
  reproducible, drop this line. ⚠️ UNVERIFIED.
- `UpdateCheckMode: Tags` requires the current `vX.Y.Z` tag and later tags in the same pattern. The repository tags
  releases this way (example at writing: `v2.7.0`, versionCode `178`). ✅ Verified (repo).
- Do not add `Name:` or `Summary:`: F-Droid's reference says the localized fastlane metadata in this repository should
  win. The fastlane tree at `fastlane/metadata/android/` is already in the layout F-Droid reads.
- Do not add `AllowedAPKSigningKeys`: F-Droid signs the build with its own key. See the signing section below.

## Reproducible builds

- The local AAB has fixed ZIP timestamps (entries show 1981-01-01), and R8 is used for release. That is a good start,
  not proof. F-Droid verifies reproducibility independently (`fdroid build --test` / the reproducibility badge), and
  the result is **UNVERIFIED** for this app.
- Toolchain in the repository: JDK 17, Gradle 9.9.3 (wrapper, `android/gradle/wrapper/gradle-wrapper.properties`),
  AGP 9.5.3 (`android/build.gradle.kts`), compileSdk 37.1 (`release(37) { minorApiLevel = 1 }` in
  `android/app/build.gradle.kts`). No explicit `buildToolsVersion` is set in the repository. F-Droid's buildserver must
  have platform 37.1 and a compatible JDK. This is a likely **blocker**: the public F-Droid buildserver may lag behind
  compileSdk 37. Confirm before submitting; if it lags, either wait for the buildserver or lower compileSdk (a build
  change, not part of this preparation).
- Dependencies come from `google()` and `mavenCentral()`; F-Droid allows these, but it scans for binary blobs. The
  repository contains fonts, the Unsplash photo `android/app/src/main/res/drawable-nodpi/hero_editorial.jpg` and the
  launcher/vector drawables. They are source assets, not prebuilt libraries, but the Unsplash photo may trigger
  `NonFreeAssets` (see below).
- `gradle.properties`/wrapper must not contain absolute paths or local secrets. Check before submitting. ⚠️
- F-Droid builds with network access disabled after dependency fetching. The app's optional network calls happen at
  runtime, not build time; no build script downloads a service. ✅ Verified (repo).

## Same application ID, different signing key

This is the most important user-facing consequence:

- F-Droid builds `nl.tufein.openconnect` and signs it with the **F-Droid signing key** (unless an `AllowedAPKSigningKeys`
  arrangement is explicitly made; the normal path is F-Droid's key).
- The GitHub APK is signed with the project's release key. A Play build may be signed with Google's Play App Signing
  key (or the upload key, depending on the signing setup).
- Android refuses to install an update over an app signed by a different key (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
  The same `applicationId` does **not** make the channels interchangeable. A user switching from GitHub to F-Droid (or
  Play) must export/back up, uninstall, install the other channel, and restore. Health Connect records written by the
  app are separate and may remain.
- F-Droid's own build may start from a debug-signed local APK because `android/app/build.gradle.kts` falls back to the
  debug signing config when `OPENCONNECT_KEYSTORE` is unset. F-Droid normally strips/re-signs the output; this must be
  confirmed on the buildserver. 🚫 Do not assume the debug signature is acceptable. A clean solution is a build that
  produces an unsigned APK for F-Droid, but that is a build-file change outside this lane.
- Never publish the F-Droid-signed APK as a GitHub release and never publish the GitHub APK to F-Droid; the signatures
  and update paths are different.

## Metadata and images

- The fastlane tree is `fastlane/metadata/android/{en-US,nl-NL,de-DE,fr-FR}` with title, short/full description and
  `changelogs/`. Changelogs 93–105 are present in all four locales, and `178.txt` was added for v2.7.0
  (versionCode 178). 🚫 The gap 106–177 is missing and was **not** reconstructed in this preparation; filling it is a
  separate decision. ✅ Verified (repo; character limits checked in `PLAY.md`).
- The 512 x 512 icon is `fastlane/metadata/android/en-US/images/icon.png`, copied from the project's existing
  `docs/img/logo.png`. ✅
- 🚫 `featureGraphic.png` is missing (needs 1024 x 500, a design decision).
- 🚫 Phone screenshots are missing; F-Droid accepts the same fastlane screenshots. Use real store-build captures, not
  Robolectric/JVM images. See `fastlane/metadata/android/en-US/images/phoneScreenshots/README.md`. The four images in
  `docs/img/screenshots/` are emulator-walk captures from the signed `v2.0.0-rc.3` GitHub-flavor APK (see that
  directory's README); they are not store-build proof and are not used as store screenshots here.
- F-Droid can show localized descriptions; the fastlane tree already does. No separate translation work is required
  for the first submission, but F-Droid reviewers may ask for a Dutch/German/French review.

## Blockers before an F-Droid merge request

1. 🚫 **Legal clearance of the name.** The display name is **Cercis** (see [NAME.md](NAME.md)), but no trademark
   clearance has been done. F-Droid already has an OpenConnect VPN client (`net.openconnect_vpn.android`); the app title
   is no longer the same, which removes the exact collision, not the need for a legal check.
2. 🚫 **Release tag.** At submission time, the current `vX.Y.Z` release must be tagged (example at writing: `v2.7.0`).
   F-Droid needs a full commit hash; `UpdateCheckMode: Tags` needs the tag. Fill both in per release; do not reuse an
   older recipe's numbers.
3. 🚫 **Toolchain.** Confirm the F-Droid buildserver has compileSdk/platform 37.1, JDK 17, Gradle 9.9.3 (wrapper) and
   AGP 9.5.3. If not, the build fails before any policy review.
4. 🚫 **Signing.** Confirm F-Droid's buildserver can produce and sign the APK from a build that currently falls back to
   the debug signing config. Do not submit until the output is understood.
5. 🚫 **Images.** Feature graphic and phone screenshots.
6. ⚠️ **Anti-features.** Decide with F-Droid reviewers whether the optional Garmin/Oura/Claude/Gemini integrations
   warrant `NonFreeNet` (the app works offline and does not depend on them) and whether the Unsplash photo warrants
   `NonFreeAssets` (its licence is not a free-culture licence). Do not hide these; either justify them in the merge
   request or replace the asset. Draft answers based only on `docs/PRIVACY.md` and `README.md` are below; the decision
   is the reviewers', not taken here.
7. ⚠️ **Privacy policy URL.** Same issue as Play: a GitHub blob is public but mutable. F-Droid may accept it; a stable
   URL is better.
8. ⚠️ **Health Connect.** F-Droid builds the same app, but the Health Connect client library and the declaration are
   Google-side concerns. F-Droid inclusion does not replace Play's Health Connect declaration. Confirm no Google Play
   Services dependency sneaks in.
9. ⚠️ **Real-device testing.** The T1–T17 hardware trial is incomplete. F-Droid does not require it for inclusion, but
   the app should not be advertised as tested when it is not. *Progress (2026-12-05):* the 2026-12-03/04 rc.5 round
   covered ten items on a real phone, Fenix 8 and Oura Ring; T1/T2/T3/T5/T6/T8/T11/T13-clear-all/T14-themes-and-TalkBack/
   T15-USB/T16 remain open, and none of it was run on an F-Droid build.

### Draft answers for reviewers: anti-features

These are concept texts for a future merge request, based on the facts already documented in `docs/PRIVACY.md` (the
“no server of ours” short version and the “What leaves your phone” table) and `README.md`. No new claim is made here,
and whether an anti-feature is warranted remains an F-Droid reviewer decision.

- **Draft `NonFreeNet` answer:** Cercis has no server of ours, no account of ours, no advertising, no analytics and no
  crash reporting, and it works without a network. Every outbound request starts from something the user did. Network
  use is limited to optional, user-switched-on features: the user's own Garmin key/account sync, user-connected Oura,
  a user-supplied Claude or Gemini key for a report/coach request, watch weather via Open-Meteo when that feature is
  switched on, and a self-hosted server address the user typed in themselves. The `store` flavor built for F-Droid
  has no in-app updater and never downloads an update (the GitHub build's updater is absent there). Please tell us
  whether these optional, user-initiated services warrant `NonFreeNet`, or whether they should be documented in the
  listing instead.
- **Draft `NonFreeAssets` answer:** The code is AGPL-3.0-or-later and bundled fonts are under the OFL (see `NOTICE`).
  One editorial photograph is included as a source asset:
  `android/app/src/main/res/drawable-nodpi/hero_editorial.jpg`, by Luca Bravo on Unsplash under the Unsplash License
  (see `NOTICE` and `CREDITS.md`; a resized copy). That licence is not a free-culture licence, so we are disclosing it
  here rather than hiding it: please tell us whether it warrants `NonFreeAssets`, or whether we should replace the
  asset before inclusion.

## Submission (not done)

1. Fork `fdroiddata`, add `metadata/nl.tufein.openconnect.yml` and the fastlane metadata.
2. Run `fdroid rewritemeta nl.tufein.openconnect`, `fdroid lint nl.tufein.openconnect` and `fdroid build --test
   nl.tufein.openconnect:NNN` (with the current release's `versionCode` filled in). ⚠️ UNVERIFIED: `fdroid build
   --test` has **not** been run for this preparation and no result is claimed here. The remaining blockers are the
   `fdroiddata` merge-request step itself and the buildserver toolchain check above.
3. Open a merge request with the build log, the reproducibility result, the licence/asset notes and the anti-feature
   decision.
4. Answer reviewer questions; do not publish or announce until the F-Droid index actually contains the app.

This repository does not submit to F-Droid automatically; there is no `fdroid` step in `.github/workflows/store.yml`.

## Sources

- F-Droid, [Build Metadata Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/) (`gradle:` flavors,
  `commit:` full hash, `output:`, `UpdateCheckMode`, anti-features).
- F-Droid, [All About Descriptions, Graphics and Screenshots](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/)
  (fastlane metadata layout).
- F-Droid package `net.openconnect_vpn.android` (the existing VPN app; observed 2026-11-25).
- [NAME.md](NAME.md) for the name collision.

_Last written: 2026-12-12. Current example in the recipe pattern: v2.7.0 / versionCode 178 (fill in the current values
at each release). Display name decided: Cercis. No F-Droid submission has been made._

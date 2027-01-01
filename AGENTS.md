# Modemade Search agent guide

Android search panel for the Modemade family. It opens over the app in use, sends a question to the provider its owner chose (Claude, Grok, OpenAI or Perplexity) with their own key, and shows the answer with its sources. There is no backend, no account and no history.

## Ownership

- `app/src/main`: all behavior, shared by every skin. `app/src/material`, `app/src/nothing` and `app/src/oneui`: only what a skin supplies. Never fork behavior per skin.
- `Claude`, `Grok`, `OpenAI` and `Perplexity`: everything that only one provider needs. The rest of the app works with any `Provider` and never names one (`ProvidersTest` checks it).
- `modemade-ui/` is a submodule pinned to a reviewed commit. Don't edit it here or follow a branch. Shared components are changed in their own repository.
- The Nothing and One UI builds stay free of Material 3 (`checkSkinIsolation` checks it).
- Never copy OEM assets, fonts or artwork.

Read [PRIVACY.md](PRIVACY.md) before changing data handling, and [docs/architecture.md](docs/architecture.md) for how the parts fit together. What needs a phone goes on the [checklist](docs/phone-checklist.md).

## Build and verify

JDK 21 and the Android SDK from `modemade-ui/build-logic`; `gradlew.bat` on Windows.

```sh
./gradlew :app:lintMaterialDebug :app:lintNothingDebug :app:lintOneuiDebug
./gradlew :app:testMaterialDebugUnitTest :app:testNothingDebugUnitTest :app:testOneuiDebugUnitTest
./gradlew :app:assembleMaterialDebug :app:assembleNothingDebug :app:assembleOneuiDebug
./gradlew :app:checkSkinIsolation --no-configuration-cache
```

Release builds are made only for a release, by the Release check workflow: start it from the Actions tab on `main`, or push a version tag. It also checks the built apps with `modemade-ui/scripts/check_release.py` (permissions against `tools/permissions.txt`), and signs and publishes nothing.

A new checkout needs `git submodule update --init` and an SDK path in `ANDROID_HOME`, since `local.properties` doesn't reach the included build. For visual changes, look at the renders in `app/build/screens/`. Say which checks were not run, above all those that need a phone.

## Preserve these invariants

- A question and its answer live only in memory. Never write them to disk, saved state, logs or a notification.
- Closing the panel erases them at once. Leaving it erases them after 2 minutes, or 10 while a source is being read.
- Nobody is chosen or recommended in advance, and Search never turns to another provider by itself.
- `app/src/profile` is only for recording startup profiles. Nothing of it may reach a release.
- Nothing is backed up or moved to another phone.
- Keep user-visible strings in resources.

## Changes

No signing, tags, releases or publishing without the owner's direction. Keep `local.properties`, keys and builds out of commits.

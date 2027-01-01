# Contributing to Modemade Search

Clone with `--recurse-submodules`, or run `git submodule update --init`. You need JDK 21, the Android SDK 37.2 and a phone with Android 13 or newer to try the app.

```sh
./gradlew :app:installMaterialDebug
./gradlew :app:installNothingDebug
./gradlew :app:installOneuiDebug
```

| Variant | Application ID | Signing |
| --- | --- | --- |
| materialDebug | com.gregmking.modemade.search.material.debug | Android debug key |
| nothingDebug | com.gregmking.modemade.search.nothing.debug | Android debug key |
| oneuiDebug | com.gregmking.modemade.search.oneui.debug | Android debug key |
| materialRelease, nothingRelease, oneuiRelease | com.gregmking.modemade.search | signed for each release |

## Changes

The checks, and what must stay as it is, are in [AGENTS.md](AGENTS.md). CI runs the same ones on debug builds.

Work on a branch and open a pull request to `main`. Never commit keys or signing files. Startup profiles are recorded by the Baseline profile workflow and committed under `app/src/<skin>Release/generated`. Releases need the owner's decision.

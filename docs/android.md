# Android app

The website's interface in a [Capacitor](https://capacitorjs.com) shell (`android/`), with its data on the device. Once a text is downloaded, reading it needs no connection.

| Path            | Answered by                                                              |
| --------------- | ------------------------------------------------------------------------ |
| `/data/*`       | `DataServer.java`, from the downloaded packs                             |
| `/downloads`    | `src/routes/downloads/`, which exists in the app only                    |
| everything else | the files of `vite build --mode android`, a static build in the APK      |

`android` in `src/lib/android.ts` tells the two builds apart. The website's build is unchanged.

## Packs

A pack is a zip of files from `data/r2`, under the same keys, which the app reads without unpacking. `python3 seed/packs.py` makes them after `just export`, in `data/packs/`: one per author, the index, the dictionary in parts, and `manifest.json` with their sizes and checksums.

The app downloads them from the address in `packs_url` (`android/app/build.gradle`). When a checksum in the manifest changes, it offers an update. A page whose pack is missing is answered with a 404 that names the pack in `x-oxytone-pack`, and `src/lib/api.ts` leads the reader to its download.

## Building

`pnpm build:android`, then `./gradlew assembleDebug` in `android/`, with JDK 21 and the Android SDK. The APK is in `android/app/build/outputs/apk/debug/`. `./gradlew testDebugUnitTest` runs the tests, and `.github/workflows/android.yml` does all of it on each push.

To try packs that are not published, serve `data/packs` on the device or through `adb reverse`, and build with `-PpacksUrl=http://127.0.0.1:8000/`.

## Publishing the packs

`.github/workflows/packs.yml` builds the databases from the corpus and publishes the packs as the release `packs`, with `docs/android-packs.md` as its description. `AUTHORS` in it lists the authors to include; keep the description's sources in step with it.

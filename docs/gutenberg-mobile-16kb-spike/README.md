# Gutenberg Mobile 16 KB page size spike

A spike showing the legacy (React Native) editor can meet Google Play's 16 KB page size requirement
without upgrading React Native or changing the editor's JavaScript. It is a reference, not a
finished change: the rebuilt artifacts are not published anywhere, so a default build of this
branch behaves exactly like `trunk`.

## Approach

The requirement is about how 64-bit native libraries are linked. Every non-compliant library in the
app comes from the React Native stack, so that stack is rebuilt at its current versions with
`-Wl,-z,max-page-size=16384`:

| Artifact | Change |
| --- | --- |
| `com.facebook.react:react-android` 0.73.3 | Rebuilt from source with `react-native-0.73.3-16kb.patch` |
| `com.facebook.react:hermes-android` 0.73.3 | Rebuilt from source with the same patch |
| `react-native-reanimated` 3.6.2 | Rebuilt with `react-native-reanimated+3.6.2.patch` |
| `com.facebook.fbjni:fbjni` | 0.5.1 to 0.7.0, the first aligned release |
| `com.facebook.fresco:*` | 3.1.3 (and `animated-gif` 2.0.0) to 3.4.0, the first aligned release |

The builds use NDK r27c (27.2.12479018) instead of React Native 0.73's default r25, because r25's
prebuilt `libc++_shared.so` is 4 KB-aligned. The newer compiler raises warnings that React Native
treats as errors, so the patches turn warnings-as-errors off.

## Reproducing

Requires JDK 17, CMake 3.22.1, NDK 27.2.12479018 and Android SDK platform 34 with build tools 34.0.0.

React Native and Hermes, published to `packages/react-native/android` in the checkout:

```sh
git clone --depth 1 --branch v0.73.3 https://github.com/facebook/react-native.git
cd react-native
git apply <path>/react-native-0.73.3-16kb.patch
yarn install --frozen-lockfile
ANDROID_NDK_VERSION=27.2.12479018 ./gradlew \
  :packages:react-native:ReactAndroid:hermes-engine:publishReleasePublicationToNpmRepository \
  :packages:react-native:ReactAndroid:publishReleasePublicationToNpmRepository
```

Reanimated, using `wordpress-mobile/react-native-libraries-publisher` with
`project.ext.set("ndkVersion", "27.2.12479018")` added to its root `build.gradle.kts`:

```sh
npm install --ignore-scripts
patch -p1 < <path>/react-native-reanimated+3.6.2.patch
JS_RUNTIME=hermes ./gradlew :react-native-reanimated:assembleRelease
```

Place the Reanimated AAR and a POM in the same Maven directory as the React Native artifacts, under
`org/wordpress/react-native-libraries/v6/react-native-reanimated/3.6.2-16kb-spike/`, then build the
app against that directory:

```sh
./gradlew assembleJetpackDebug -PgutenbergMobile16kbRepo=<maven directory>
```

## Verifying

```sh
zipalign -c -P 16 -v 4 <apk>
adb shell dumpsys package com.jetpack.android.prealpha | grep pageSizeCompat
```

`pageSizeCompat=0` on a 16 KB device means the OS found every library aligned. An app that was
previously installed with unaligned libraries keeps its old value until it is uninstalled.

## Results

- All 64-bit libraries in a Jetpack debug APK and a release bundle are 16 KB-aligned.
- On a 16 KB Android 16 emulator the legacy editor opens, edits, inserts blocks and images, switches
  to code mode, and saves and reopens a draft with no native load errors.
- Manual testing on a 4 KB Android 13 device covered images, GIFs, drag-and-drop and video uploads.

## Open items

- A pipeline with S3 credentials to build and publish the three rebuilt artifacts.
- Coordinates that sort above the published versions (a suffix such as `-16kb-spike` sorts below
  `0.73.3` in Gradle, which is why this branch forces the versions).
- Confirming Google Play's check with a release bundle on an internal track.
- A full regression pass of the editor.

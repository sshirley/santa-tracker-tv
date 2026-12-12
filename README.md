# Santa Tracker TV

An open-source Santa tracker for Android TV and Google TV, built for the living room.

- **Countdown** to Santa's takeoff from the North Pole, with the time he should reach your area.
- **Live map** on Christmas Eve that follows Santa, with his trail, the stops he has visited and the next stop.
- **Where he is now:** the current or next stop, arrival time, presents delivered and distance flown.
- **Test clock** to jump to takeoff, skip ahead or speed time up, so you can try it before Dec 24.

Everything works offline: the route and the world map ship inside the app.

This is an unofficial fan project. It is not affiliated with Google, NORAD or the US Department of Defense.

## Using it on the TV

| Remote button | What it does |
| --- | --- |
| Up / Down | Zoom the live map in and out |
| Left / Right | Move between buttons |
| Select | Press the focused button |
| Back | Close the test clock, or leave the app |

The **Test clock** button sits in the bottom-right corner. Its options:

- **Takeoff in 10 seconds:** jump to just before Santa leaves.
- **Skip ahead 10 minutes / 1 hour:** move the clock forward.
- **1 minute before landing:** see the end of the trip.
- **Speed:** cycle between 1x, 60x and 600x. At 600x the whole 25-hour trip takes about 2.5 minutes.
- **Back to real time:** return to the real clock.

A gold "TEST TIME" line shows whenever the clock is not real. Closing the app also resets it.

## Install it on your TV (sideload)

You need a computer on the same Wi-Fi network as the TV.

### 1. Get the APK

Download `santa-tracker-tv.apk` from the latest [release](../../releases), or from the newest successful run on the [Actions](../../actions) tab (the `santa-tracker-tv-apk` artifact, which downloads as a zip).

### 2. Turn on developer options on the TV

1. Open **Settings > Device Preferences > About**. On some boxes, including Vodafone TV, this is **Settings > System > About**.
2. Select **Build** seven times, until it says you are a developer.
3. Go back to **Device Preferences > Developer options** and turn on **USB debugging** (on Android TV this also allows network debugging).
4. Find the TV's IP address under **Settings > Network & Internet**, then select your Wi-Fi network.

### 3. Install with adb

Install the [Android platform tools](https://developer.android.com/tools/releases/platform-tools) on your computer, then run:

```sh
adb connect <TV-IP-address>:5555
adb install -r santa-tracker-tv.apk
```

The TV asks you to allow debugging the first time. Select **Allow**.

**Santa Tracker TV** then appears in the apps row on the home screen. If it is not on the home row, look under **Apps > See all apps**.

### Alternative: install without a computer

Install **Downloader** from the Play Store on the TV, allow it to install unknown apps when it asks, and enter the APK's download link from the release page.

## Build it yourself

You need JDK 17 and the Android SDK (Android Studio includes both).

```sh
./gradlew :core:test        # route and clock logic tests
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

To try it without a TV, create an **Android TV (1080p)** emulator in Android Studio's Device Manager and run the `app` configuration.

Every push to `main` is built by GitHub Actions. Pushing a tag such as `v0.1.0` publishes the APK as a release.

## How it works

| Part | Where |
| --- | --- |
| Route parsing, Santa's position, debug clock | `core/` (plain Kotlin, unit-tested) |
| TV screens (Jetpack Compose) | `app/src/main/java/tv/santatracker/app/` |
| Santa's route | `app/src/main/assets/route.tsv` |
| World land outlines | `app/src/main/assets/land.txt` |
| Script that rebuilds both data files | `tools/prepare_data.py` |

Santa takes off at 10:00 UTC on Dec 24 and lands back home 25 hours later, at 11:00 UTC on Dec 25. Between stops his position is interpolated, so the map moves smoothly. The app uses the same route every year.

## Credits and licenses

- The code is licensed under the [Apache License 2.0](LICENSE).
- Santa's route is derived from the route file used by Google's open-source [Santa Tracker](https://github.com/google/santa-tracker-web) (code under Apache 2.0). The route file has no separate license statement; see [NOTICE](NOTICE). Photos and other media from that file are not included.
- Land outlines come from [Natural Earth](https://www.naturalearthdata.com) (public domain).

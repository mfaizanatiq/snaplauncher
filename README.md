# SnapLauncher

A fast, tvOS-inspired home screen for Android TV / NVIDIA Shield, built with Jetpack Compose.

- **Top shelf**: five large, customisable app blocks in the lower third. Hold OK (or press Menu) on any app to move it left or right, add it to / remove it from the shelf, open App Info, or uninstall it.
- **App grid**: every other app, six per row, scrolling up as one page so the hero leaves the screen. Newly installed apps appear first with a **NEW** badge for 48 hours.
- **Hero banner** that follows the selected app, with an auto-advancing carousel.
- **Control Center** (top right): a tvOS-style grid for Network, Sound, Apps, Storage, All Settings and Get Apps, plus a notifications button.
- **Back never leaves Home**, so you don't bounce between launchers.
- **Family-safe by default**: hero content is limited to G / PG / TV-Y / TV-G / TV-PG. Titles from apps that publish no rating are shown only if TMDB confirms a safe rating, otherwise they are hidden. See `SAFE_RATINGS` in `MainActivity.kt` to change it.
- Returning Home stops a video that an app left playing in the background (`STOP_VIDEO_ON_HOME`).

> Not affiliated with Apple, Netflix, Plex or any other service. See [NOTICE.md](NOTICE.md).

## Requirements
- Android TV device on Android 8+ (developed on a 2019 SHIELD TV Pro, Android 11)
- JDK 17 and the Android SDK (platform 36). A `local.properties` pointing at your SDK is created by Android Studio, or write `sdk.dir=/path/to/Android/sdk` yourself.

## Configure (optional)
Copy `config.properties.example` to `config.properties`. It is git-ignored; never commit it.

| Key | What it enables |
|---|---|
| `tmdb.key` | "Trending on ..." heroes for Netflix, Prime Video, Apple TV and similar. Free key from https://www.themoviedb.org/settings/api. Without it those apps get a plain branded hero. |
| `plex.url` | A Plex hero (Continue Watching / Recently Added) from your own server, e.g. `http://192.168.1.20:32400`. Needs "allow LAN access without a token" on the server. Leave blank to skip. |

These values are compiled into the APK, so **do not share APKs you build with real values.**

## Build and install
```bash
./gradlew :app:assembleDebug
adb connect <tv-ip>:5555        # enable Developer options > Network debugging on the TV first
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
```

## Make it your Home screen
Android TV prefers the system launcher, so the reliable way is to disable it for your user (reversible):
```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
# undo:
adb shell pm enable com.google.android.tvlauncher
```
Always keep a way back in (ADB access) before disabling the stock launcher.

## Known limitations
- Apps' own home-screen rows can only be read by system-privileged launchers; where an app does not publish one, SnapLauncher uses TMDB or a plain hero instead.
- Android's TV provider gives no ratings for app-published rows, hence the TMDB check described above.
- The Shield draws its UI at 1080p and upscales it; this cannot be changed without root.

## License
MIT. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md) for third-party credits (Lucide icons, TMDB).

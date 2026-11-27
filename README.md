<p align="center">
  <img src="docs/images/icon.svg" width="112" alt="SnapLauncher">
</p>

<h1 align="center">SnapLauncher</h1>

<p align="center">
  <strong>A tvOS-inspired custom launcher for Android TV and NVIDIA SHIELD.</strong><br>
  A calmer, faster home screen: five apps, one hero, no clutter. Free and open source.
</p>

<p align="center">
  <img alt="Android TV 8+" src="https://img.shields.io/badge/Android%20TV-8%2B-1d1d1f?style=flat-square&logo=androidtv&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2-1d1d1f?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-1d1d1f?style=flat-square&logo=jetpackcompose&logoColor=white">
  <img alt="MIT License" src="https://img.shields.io/badge/License-MIT-1d1d1f?style=flat-square">
</p>

<br>

<p align="center">
  <img src="docs/images/home.jpg" width="100%" alt="SnapLauncher, a custom Android TV home screen launcher: full-bleed hero banner above a top shelf of five large app tiles">
</p>

<br>

## Less clutter. More television.

Most Android TV home screens are a wall of recommendations and ads. **SnapLauncher is a free, open-source Android TV launcher** that replaces the stock home screen with something closer to Apple TV: five apps you actually use, one beautiful banner, and nothing else in the way. It was built and tested on an **NVIDIA SHIELD TV Pro**. Every movement is a spring, every press lands instantly, and **Back never throws you out of Home.**

<br>

## A hero that follows you

Move across the shelf and the banner changes with the app. Netflix, Prime Video and Apple TV show what is trending, Plex shows family-rated picks from your own library, and each one slides through a quiet carousel.

<p align="center">
  <img src="docs/images/hero-prime.jpg" width="100%" alt="The hero banner showing a trending Prime Video title">
</p>

<br>

## Everything else, in one scroll

Scroll down and the hero rises out of view while the rest of your apps glide up beneath it, six to a row, perfectly aligned with the shelf. Anything you install shows up first with a **NEW** badge.

<p align="center">
  <img src="docs/images/grid.jpg" width="100%" alt="A grid of apps, six to a row">
</p>

<br>

## Settings in one widget

Everything you reach for, one button away. Volume, sound output, Wi-Fi, Bluetooth and launcher options live in a single glass panel at the top right. It moves between pages with a Back arrow, resizes to fit, and confirms inside the same panel before anything destructive.

<p align="center">
  <img src="docs/images/control-center.jpg" width="100%" alt="The Control Center panel open over the home screen">
</p>

<br>

## Yours to arrange

Hold **OK** on any app. A menu opens right beside it so you can move it, pin it to the shelf, remove it, see its info or uninstall it. Focus always returns to the app you were editing.

<p align="center">
  <img src="docs/images/context-menu.jpg" width="100%" alt="A context menu anchored next to an app tile">
</p>

<br>

## At a glance

| | |
|---|---|
| **Top shelf** | Five large, customisable blocks in the lower third |
| **App grid** | Six per row, one continuous scroll, NEW badges for 48 hours |
| **Heroes** | Per-app banners with a carousel, from TMDB or your own Plex server |
| **Settings** | One widget for volume, sound output, Wi-Fi, Bluetooth and launcher options |
| **Search and voice** | One-press Google search and Assistant from the top bar |
| **Navigation** | Back stays on Home. OK launches. Hold OK or Menu edits |
| **Motion** | Spring physics throughout, with one soft glide between shelf and grid |
| **Icons** | [Lucide](https://lucide.dev), drawn as native vectors |
| **Bluetooth & Sound** | Pair, unpair, connect and scan for devices, change volume and where sound plays, all inside one Settings widget |
| **Launcher Settings** | Set your TMDB key and Plex server on the TV, no rebuild |
| **Safe by default** | Hero content limited to G, PG, TV-Y, TV-G and TV-PG |

<br>

## Safe for the living room

Hero artwork is held to a family-friendly standard. Titles must carry an explicit **G, PG, TV-Y, TV-G or TV-PG** rating; apps that publish no rating are shown only when TMDB confirms one, and anything unrated, mature or uncertain is simply hidden. The cap lives in one line (`SAFE_RATINGS`) if you want to change it.

<br>

## Get started

**1. Build**

```bash
git clone https://github.com/mfaizanatiq/snaplauncher.git
cd snaplauncher
./gradlew :app:assembleDebug
```

**2. Install**

Turn on *Developer options → Network debugging* on your TV, then:

```bash
adb connect <tv-ip>:5555
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
```

**3. Make it Home**

Android TV prefers the system launcher, so the reliable way is to turn it off for your user. This is fully reversible.

```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
# to undo:
adb shell pm enable com.google.android.tvlauncher
```

> Keep ADB access working before you disable the stock launcher.

<br>

<details>
<summary><strong>Configuration</strong> (optional)</summary>

<br>

**On the TV:** open Settings (the gear, top right) and choose **Launcher** to enter your TMDB key and Plex address with the remote and on-screen keyboard. They are saved on the device and apply immediately, no rebuild needed.

**At build time:** copy `config.properties.example` to `config.properties`. The file is git-ignored; never commit it. Values set on the TV take priority over it.

| Key | What it does |
|---|---|
| `tmdb.key` | Turns on "Trending on …" heroes for Netflix, Prime Video, Apple TV and similar. Free key at [themoviedb.org](https://www.themoviedb.org/settings/api). |
| `plex.url` | Adds a Plex hero (Continue Watching, Recently Added) from your own server, for example `http://192.168.1.20:32400`. Requires LAN access without a token. |
| `only.packages` | Comma-separated package names. When set, only those apps appear. Handy for clean screenshots. |

Build-time values are compiled into the APK, so **do not share builds that contain real values.** Keys entered on the TV stay on that device only.

</details>

<details>
<summary><strong>Under the hood</strong></summary>

<br>

- Kotlin and Jetpack Compose, with no AndroidX TV or Material dependency
- One activity, one file of UI, spring animations throughout
- Remote handling is explicit: OK is swallowed on key-down and acted on at key-up, because some Android TV builds drop focus between the two
- Returning Home stops a video an app left playing in the background (`STOP_VIDEO_ON_HOME`)
- Developed on an NVIDIA SHIELD TV Pro (2019) running Android 11

</details>

<details>
<summary><strong>Known limitations</strong></summary>

<br>

- An app's own home-screen rows can only be read by system-privileged launchers, so SnapLauncher falls back to TMDB or a plain hero.
- Android's TV provider carries no ratings, which is why the TMDB check exists.
- The SHIELD draws its interface at 1080p and upscales it. That cannot be changed without root.

</details>

<br>

## Questions

<details>
<summary><strong>How do I change the home screen on my NVIDIA SHIELD?</strong></summary>

<br>

Install SnapLauncher with ADB, then turn off the stock launcher for your user (`pm disable-user`). Android TV then uses SnapLauncher as Home. No root is needed, and it's reversible with one command. Full steps are in [Get started](#get-started).

</details>

<details>
<summary><strong>Does it need root?</strong></summary>

<br>

No. Everything uses standard ADB commands and normal Android permissions.

</details>

<details>
<summary><strong>Will pressing Back switch me to another launcher?</strong></summary>

<br>

No. SnapLauncher is a single-task Home activity and swallows Back on the home screen, so it never drops you into the stock launcher.

</details>

<details>
<summary><strong>How do I go back to the original Android TV launcher?</strong></summary>

<br>

Run `adb shell pm enable com.google.android.tvlauncher`, then uninstall SnapLauncher if you wish.

</details>

<details>
<summary><strong>Does it work on other Android TV and Google TV devices?</strong></summary>

<br>

It targets Android TV 8 and newer and uses only standard launcher APIs, so it should work on other devices. It has only been tested on an NVIDIA SHIELD TV Pro (2019) running Android 11. Reports for other devices are welcome as issues.

</details>

<details>
<summary><strong>Is it safe for kids and family viewing?</strong></summary>

<br>

Hero content is filtered to G, PG, TV-Y, TV-G and TV-PG, and anything unrated or uncertain is hidden. See [Safe for the living room](#safe-for-the-living-room).

</details>

<details>
<summary><strong>Can I use my own Plex library on the home screen?</strong></summary>

<br>

Yes. Set `plex.url` in `config.properties` and the Plex hero shows family-rated titles from your own server, with Play opening Plex.

</details>

<br>

## Credits

Icons by [Lucide](https://lucide.dev) (ISC). Artwork and titles in the optional heroes come from [TMDB](https://www.themoviedb.org). This product uses the TMDB API but is not endorsed or certified by TMDB. Full notices in [NOTICE.md](NOTICE.md).

<sub>SnapLauncher is an independent project and is not affiliated with or endorsed by Apple, Netflix, Plex, Amazon, Google or NVIDIA. All product names and logos are trademarks of their respective owners. Screenshots show apps and artwork running on the author's device for demonstration.</sub>

<br>

<p align="center"><sub>Released under the <a href="LICENSE">MIT License</a>.</sub></p>

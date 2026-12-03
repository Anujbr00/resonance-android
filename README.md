# Resonance for Android

<p align="center">
  <img src="docs/assets/resonance-app-icon.svg" alt="Resonance app icon" width="144">
</p>

<p align="center">
  The official Android app for <a href="https://resonance.env.pm">Resonance</a>.
  Keep your listening history, discover listening insights, and scrobble music from compatible Android players.
</p>

<p align="center">
  <a href="https://github.com/itsmeadarsh2008/resonance-android/releases/download/v1.1.0/resonance-1.1.0-universal.apk">Download Resonance 1.1.0</a>
  ·
  <a href="https://github.com/itsmeadarsh2008/resonance-android/releases">All releases</a>
</p>

Resonance for Android is a companion to the Resonance listening-history service. It observes media sessions exposed by other apps; it does not play or record audio.

## Features

- **Automatic scrobbling:** Detects track metadata from compatible music apps and submits eligible listens in the background.
- **Configurable threshold:** Choose to scrobble after 10–100% of a known track (50% by default). Tracks without a reported duration use a four-minute threshold. Paused time is not counted.
- **Offline queue:** Saves eligible listens locally and retries uploads when a network connection is available.
- **Listening dashboard:** See recent plays, today's listening, history, personalized recommendations, and statistics such as top artists, tracks, albums, and activity.
- **Personal controls:** Choose which media apps to monitor, optionally share now playing, and customize the theme, accent, and floating navigation bar.
- **Official or self-hosted server:** The official Resonance service is selected by default. You can change the server in Profile.

## Install

1. Download the [universal APK for version 1.1.0](https://github.com/itsmeadarsh2008/resonance-android/releases/download/v1.1.0/resonance-1.1.0-universal.apk).
2. Open the downloaded APK and allow installation from your browser or file manager if Android prompts you.
3. Sign in with your Resonance account.
4. In **Profile**, enable **Music detection** and grant Resonance Notification Access. Choose which player apps to monitor if desired.

The app requires Android 8.0 (API 26) or later. The official release is a single APK for supported device architectures.

## Scrobbling and privacy

Resonance needs **Notification Access** to discover media sessions and read the track details that a player publishes, such as title, artist, album, duration, and playback state. It does not capture audio. Detection depends on each player exposing a usable Android media session, so not every player or playback situation can be guaranteed.

The app requires an internet connection to communicate with your selected Resonance server. Session credentials and pending listens are stored in encrypted app storage. **Share now playing** is off by default and can be enabled or disabled in Profile. Account history and profile visibility are managed by the server.

## Build from source

Requirements:

- JDK 17
- Android SDK Platform 35
- Gradle 8.13

This repository does not include a Gradle wrapper. With Gradle 8.13 installed, run:

```sh
gradle testDebugUnitTest
gradle assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. A local `assembleRelease` build is unsigned; install the signed APK from the [GitHub Releases page](https://github.com/itsmeadarsh2008/resonance-android/releases).

## Continuous integration

GitHub Actions builds a debug APK on pushes and pull requests targeting `main`, and on manual runs. The `resonance-debug-apk` artifact is retained for 14 days. The CI workflow does not publish releases.

## Links

- [Resonance website](https://resonance.env.pm)
- [Resonance API documentation](https://resonance.env.pm/docs)
- [Report a bug or request a feature](https://github.com/itsmeadarsh2008/resonance-android/issues)

<p align="center">
  <img src="docs/assets/resonance-app-icon.svg" alt="Resonance app icon" width="144">
</p>

<h1 align="center">Resonance for Android</h1>

<p align="center">
  <strong><em>The official app for your listening life.</em></strong><br>
  Scrobble, explore your listening history, and discover new insights.
</p>

<p align="center">
  <a href="https://github.com/knucklegroup/resonance-android/releases"><strong>All releases</strong></a>
</p>

<p align="center">
  <sub>Built for Android · Open source · Powered by <a href="https://resonance.env.pm">Resonance</a></sub>
</p>

## Features

- **Automatic scrobbling:** Detects track metadata from compatible music apps and submits eligible listens in the background.
- **Configurable threshold:** Choose to scrobble after 10–100% of a known track (50% by default). Tracks without a reported duration use a four-minute threshold. Paused time is not counted.
- **Offline queue:** Saves eligible listens locally and retries uploads when a network connection is available.
- **Listening dashboard:** See recent plays, today's listening, history, personalized recommendations, and statistics such as top artists, tracks, albums, and activity.
- **Community profiles:** Browse your followers and mutual friends, open public profiles, follow or unfollow people, view the friends' feed, recent scrobbles shared publicly by a profile, and compare listening taste. Listening history and loved-track lists respect each account's privacy settings.
- **Personal controls:** Choose which media apps to monitor, optionally share now playing, and customize the theme, accent, and floating navigation bar.
- **Optional Discord Rich Presence:** Show the track playing in your selected apps on your Discord profile. Off by default and controlled from Profile → Scrobbling.
- **Official or self-hosted server:** The official Resonance service is selected by default. You can change the server in Profile.
- **Update notices:** Checks GitHub Releases on app start or return to the app (at most once every 24 hours) and shows a notice when a newer version is available. You can also check from Profile → About.

## Install

1. Download the latest APK from **All releases** above.
2. Open the downloaded APK and allow installation from your browser or file manager if Android prompts you.
3. Sign in with your Resonance account.
4. In **Profile**, enable **Music detection** and grant Resonance Notification Access. Choose which player apps to monitor if desired.

The app requires Android 8.0 (API 26) or later. The official release is a single APK for supported device architectures.

## Scrobbling and privacy

Resonance needs **Notification Access** to discover media sessions and read the track details that a player publishes, such as title, artist, album, duration, and playback state. It does not capture audio. Detection depends on each player exposing a usable Android media session, so not every player or playback situation can be guaranteed.

The app requires an internet connection to communicate with your selected Resonance server. Session credentials and pending listens are stored in encrypted app storage. **Share now playing** is off by default and can be enabled or disabled in Profile. Account history and profile visibility are managed by the server.

**Discord Rich Presence** is off by default. When enabled, Resonance sends the track title, artist, album, artwork URL, and playback timing to the Discord app installed on the same device. No Discord credentials are collected; the presence itself is not uploaded to Resonance's servers. Cover artwork is resolved through your configured Resonance server when it is not already cached. See [`docs/DISCORD_RPC.md`](docs/DISCORD_RPC.md).

The update check contacts GitHub's public Releases API without account credentials. Updates open the official release page for you to download and install; the app does not silently install APKs. Android and Play Protect continue to apply their normal installation and security checks.

## Build from source

Requirements:

- JDK 17
- Android SDK Platform 35

Run with the included Gradle 8.13 wrapper:

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. A local `assembleRelease` build is unsigned; install the signed APK from the GitHub Releases page.

The official build embeds the Discord Rich Presence application ID. Forks can override it with `-PresonanceDiscordAppId=<application-id>`; see [`docs/DISCORD_RPC.md`](docs/DISCORD_RPC.md).

## Continuous integration

GitHub Actions builds a debug APK on pushes and pull requests targeting `main`, and on manual runs. The `resonance-debug-apk` artifact is retained for 14 days. The CI workflow does not publish releases.

## Links

- [Resonance website](https://resonance.env.pm)
- [Resonance API documentation](https://resonance.env.pm/docs)
- [Report a bug or request a feature](https://github.com/knucklegroup/resonance-android/issues)

## License

The Resonance for Android source code is licensed under the **GNU Affero General Public License v3.0 only**. See [LICENSE](LICENSE) for the full text.

AGPLv3 includes source-availability requirements for modified versions that users interact with over a network.

Third-party components and assets retain their own licenses. In particular, the bundled Maven Pro typeface is licensed under the SIL Open Font License 1.1; its license is included at [`app/src/main/assets/licenses/MavenPro-OFL.txt`](app/src/main/assets/licenses/MavenPro-OFL.txt). The Discord Rich Presence binder contract is based on the MIT-licensed [antisocialcord-kt](https://github.com/Nightdavisao/antisocialcord-kt) project; its notice is included at [`app/src/main/assets/licenses/antisocialcord-MIT.txt`](app/src/main/assets/licenses/antisocialcord-MIT.txt).

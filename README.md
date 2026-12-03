# Resonance for Android

<p align="center">
  <img src="docs/assets/resonance-app-icon.svg" alt="Resonance app icon" width="160">
</p>

The official Android app for [Resonance](https://resonance.env.pm). It automatically scrobbles music played in other Android apps, using Android media sessions and Resonance's native REST API.

> **Development status: prototype.** Login UI and API client are now connected; automatic detection/submission is still an early implementation and has not yet been verified on a physical device or against a live account. Do not treat this repository as a release APK.

## Product scope

- Detect playback metadata from compatible Android music apps.
- Submit listens to the signed-in Resonance account after the scrobble threshold.
- Queue listens locally when offline and retry transient failures.
- Show recent listening history and listening statistics (API integration is upcoming).
- Four sections: Home, Stats, History, Profile.
- Dark charcoal UI with emerald-green accents.
- Optional floating navigation and now-playing bars with translucent blur, both off by default.
- History import stays on the Resonance website; the app links out instead of reimplementing Last.fm / ListenBrainz import.
- No pause/skip controls: the app observes other players and does not control playback.
- No self-hosting configuration in the current scope.

## Current implementation

| Area | State |
| --- | --- |
| Compose navigation and green/black starter UI | Scaffolded |
| Username/password login | Connected to native login endpoint; requires live testing |
| Encrypted session storage | Implemented using AndroidX Security Crypto |
| Media-session detection | Initial implementation; device testing required |
| Listen eligibility threshold | Configurable 10–100% of known track duration (50% default); unknown durations use 4 minutes |
| Persistent local pending queue | Initial implementation |
| Background submission and retry | Initial WorkManager implementation |
| Recent history / Stats screens | UI placeholders; API binding not yet done |
| Website import shortcut | Opens Resonance website; exact importer deep link not yet verified |
| API-key management | Not implemented |
| Automated build / release APK | Not yet configured/verified |

## Scrobbling design

1. Sign in with an existing Resonance username and password from Profile.
2. Grant Notification Access to Resonance in Android Settings.
3. The app observes active media sessions and reads title, artist, album, duration and source package.
4. It counts accumulated playing time (paused time is not counted).
5. Once the threshold is met, it queues the listen.
6. WorkManager submits it to `POST /api/v1/users/{name}/listens` using the session bearer token.
7. The queue item is removed only after a successful server response.

The default threshold is 50% of a known track's duration and is configurable from 10% to 100% in Profile. Unknown durations use four minutes. Paused time is excluded.

## Resonance API

- Website: https://resonance.env.pm
- API docs: https://resonance.env.pm/docs
- OpenAPI JSON: https://resonance.env.pm/api/v1/openapi.json
- Upstream source: https://github.com/itsmeadarsh2008/resonance

Verified native endpoints from the upstream server source:

| Method | Route | Purpose |
| --- | --- | --- |
| POST | `/api/v1/session/login` | Username/password login; returns `token` and `user`. |
| POST | `/api/v1/session/logout` | Revoke the current bearer credential. |
| GET | `/api/v1/users/{name}/listens?limit=...` | Read recent listens; returns `items` and `next_cursor`. |
| POST | `/api/v1/users/{name}/listens` | Submit a listen; requires the account's scrobble permission. |

A listen body supports `artist`, `track`, optional RFC 3339 `listened_at`, `album`, `duration_ms`, and `private`. The server documents HTTP 201 for a stored listen and idempotent deduplication by its listen key.

Login uses a user session token. API keys are also supported by Resonance, but API-key creation/management is not yet implemented in this app.

## History import

Import is intentionally not implemented in the Android app. Resonance already offers Last.fm and ListenBrainz imports on its website. The app should link to that existing page; it must not imply import is automatic or recurring.

## Build

Requirements:
- Android Studio with Android Gradle Plugin 8.10.x
- JDK 17
- Android SDK Platform 35

Open the repository root in Android Studio, allow Gradle sync, then run the `app` configuration on an Android 8.0+ device/emulator. Enable Notification Access for cross-app playback detection.

A Gradle wrapper and verified CI build are not yet included. A successful build and physical-device test are required before claiming a working release.

## Privacy and permissions

- Internet: communicates with Resonance.
- Notification Access: needed to inspect Android media sessions exposed by other apps.
- Login token and pending queue: stored in encrypted app preferences.
- No microphone/audio-recording permission is requested.
- Do not share logs containing account credentials or listening history.

## Repository layout

```
app/src/main/AndroidManifest.xml
app/src/main/java/app/resonance/MainActivity.kt
app/src/main/java/app/resonance/data/ResonanceApi.kt
app/src/main/java/app/resonance/data/SecureStore.kt
app/src/main/java/app/resonance/data/ScrobbleWorker.kt
app/src/main/java/app/resonance/scrobble/MediaSessionListener.kt
docs/API.md
docs/SCROBBLING.md
```

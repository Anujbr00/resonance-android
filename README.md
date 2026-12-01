# Resonance for Android

An unofficial native Android companion for [Resonance](https://resonance.env.pm), focused on detecting music played in other Android apps and submitting listens (scrobbles) to a Resonance account.

> **Status: early development / starter scaffold.** The repository contains the initial Compose UI, API client, Android media-session observer, local queue, and background submission worker. It is not yet a tested release or production-ready. See [implementation status](#implementation-status).

## Goals

- Detect music in compatible Android apps using Android media sessions.
- Submit eligible listens to a Resonance account.
- Keep a durable local queue for temporary network failures.
- Show recent scrobbles, listening history, and personal statistics.
- Provide an informational now-playing bar, without playback controls.
- Use a dark charcoal interface with emerald/green accents.
- Link to Resonance's existing website importer rather than duplicating Last.fm / ListenBrainz import in the app.

## Screens

| Screen | Purpose |
| --- | --- |
| **Home** | Detection/scrobble status, now playing, recent scrobbles, today's summary. |
| **Stats** | Top tracks, artists, albums, and listening charts with period filters. |
| **History** | Chronological listening history. |
| **Profile** | Account connection, detection permission, website import link, and settings. |

The current screens are starter UI with placeholder states; API-backed data binding is still in progress.

## Scrobbling flow

1. The user grants Android Notification Access to Resonance.
2. The app observes active media sessions and reads track metadata.
3. It waits for a threshold of up to four minutes, or half the known track duration.
4. An eligible listen is added to a persistent local queue.
5. WorkManager submits queued listens to the native Resonance API.
6. A queued item is removed only after the server accepts the request. Temporary failures are retried.

The app observes playback; it does not pause, skip, or control music.

**Known limitations:** pause/resume accounting, track-change edge cases, multi-session arbitration, queue migration, retry classification, and end-to-end server verification still need hardening and tests. Detection depends on source players publishing usable Android media-session metadata.

## Resonance API

- Website: https://resonance.env.pm
- API documentation: https://resonance.env.pm/docs
- Upstream implementation: https://github.com/itsmeadarsh2008/resonance

The starter API client uses these native routes, checked against the upstream implementation:

- `POST /api/v1/session/login` — authenticate with a Resonance username and password.
- `POST /api/v1/users/{username}/listens` — submit a listen; the credential needs scrobble permission.
- `GET /api/v1/users/{username}/listens?limit=...` — retrieve recent listens.

Authenticated requests use `Authorization: Bearer <token>`. Resonance also supports API keys with permissions/scopes; API-key setup is planned for a later iteration. Verify request/response schemas against the live docs when changing integration. Do not assume Last.fm or ListenBrainz endpoints are interchangeable with the native API.

## History import

History import is intentionally **not implemented in this Android app**. Resonance already provides Last.fm and ListenBrainz import on its website. The Android app should link users to that existing importer rather than duplicate the flow or imply imports run automatically in the background.

## Tech stack

- Kotlin
- Jetpack Compose + Material 3
- Android media sessions through `NotificationListenerService` / `MediaSessionManager`
- WorkManager for background submission and retry
- OkHttp for HTTP requests
- EncryptedSharedPreferences for local session/queue storage (starter implementation)

## Build locally

### Requirements

- Android Studio with Android Gradle Plugin 8.10.x support
- JDK 17
- Android SDK Platform 35
- Gradle (Android Studio can import the project and configure its Gradle environment)

### Steps

1. Clone this repository.
2. Open the repository root (the directory containing `settings.gradle.kts`) in Android Studio.
3. Allow Gradle sync to finish and resolve dependencies.
4. Run the `app` configuration on an Android device or emulator running Android 8.0 (API 26) or newer.
5. For detection testing, enable **Notification Access** for Resonance in Android Settings and play music in another app that exposes a media session.

There is not yet a checked-in Gradle wrapper or verified CI build. A successful Android Studio build and device test are required before calling this a working release.

## Repository layout

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       └── java/app/resonance/
│           ├── MainActivity.kt
│           ├── data/
│           │   ├── ResonanceApi.kt
│           │   ├── ScrobbleWorker.kt
│           │   └── SecureStore.kt
│           └── scrobble/MediaSessionListener.kt
├── docs/
│   ├── API.md
│   └── SCROBBLING.md
├── build.gradle.kts
├── gradle.properties
└── settings.gradle.kts
```

## Privacy and permissions

- Internet access is required to communicate with Resonance.
- Notification Access is required to inspect active media sessions from other apps.
- Session credentials and the pending listen queue are stored locally using AndroidX encrypted preferences.
- The app reads metadata exposed by Android media sessions; it does not request microphone or audio-recording access.

## Implementation status

| Component | Status |
| --- | --- |
| Compose navigation and green/black starter UI | Scaffolded |
| Resonance login HTTP client | Implemented; not wired to UI or device-tested |
| Recent-listens HTTP client | Implemented; not wired to History UI |
| Native scrobble HTTP client | Implemented; not verified against a live account |
| Media-session observation | Initial implementation; needs device testing |
| Scrobble threshold | Initial implementation; pause/resume timing needs improvement |
| Encrypted local session storage | Initial implementation; login flow not connected |
| Persistent queue and WorkManager worker | Initial implementation; needs end-to-end retry testing |
| Stats/profile API integration | Not implemented |
| Website import link | UI entry is a placeholder; final destination wiring remains |
| API-key management UI | Not implemented |
| Gradle wrapper, CI, release APK | Not implemented |

## Contributing

This is an early personal project. Open an issue before large architectural changes. Keep scrobbling reliable and privacy-conscious; playback belongs to the user's existing music app.

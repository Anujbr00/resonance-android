# Discord Rich Presence

Resonance can mirror the track it is currently detecting onto the user's Discord
profile. The integration is optional, off by default, and only publishes playback
from apps that are allowed as scrobble sources in **Profile → Scrobbling → Scrobble
from apps**.

## How it works

Discord's Android app exposes a local binder service for the Discord Social SDK's
rich-presence transport. Resonance binds to that service and sends Discord RPC
`SET_ACTIVITY` frames directly to the installed Discord client. No Discord user
token or OAuth flow is involved. Discord renders the presence for the signed-in
user and handles its own synchronization.

The presence uses the application ID embedded in `BuildConfig.DISCORD_APP_ID`
(`1578792091247579369` for official builds). A Discord application ID identifies
the rich-presence application; its name and art assets come from the Discord
Developer Portal.

## Configuration

The default application ID is defined in `app/build.gradle.kts`. For a fork or a
private build, override it without editing source:

```sh
./gradlew assembleDebug -PresonanceDiscordAppId=<your-application-id>
```

If you create a new Discord application, add it at
<https://discord.com/developers/applications>, name it `Resonance` (or your fork's
name), and use its Application ID. Uploading an application icon is optional; the
presence uses the current track artwork when a usable HTTPS URL is available.

## Runtime behavior

- The `Discord Rich Presence` toggle lives in the signed-in **Scrobbling** card.
- Presence is published only while a selected media app is actively playing.
- Pausing, stopping, switching to a disallowed app, revoking notification access,
  or disabling the toggle clears the activity.
- Discord must be installed and running. If it is not, Resonance keeps the setting
  and retries quietly after a short delay.
- Track title, artist, album, artwork URL, playback position, and duration are sent
  to the local Discord app. Cover artwork is resolved through the configured
  Resonance server when it is not already cached, like other song-detail lookups.
  The presence itself is not uploaded to Resonance's servers.
- The binder contract is not a stable public Android API. A future Discord release
  may change it; presence failing does not affect scrobbling.

## Credits

The binder interface and frame format were implemented with reference to
[antisocialcord-kt](https://github.com/Nightdavisao/antisocialcord-kt), an
MIT-licensed Kotlin client for Discord's Android Social SDK. Its license notice is
included at [`app/src/main/assets/licenses/antisocialcord-MIT.txt`](../app/src/main/assets/licenses/antisocialcord-MIT.txt).

This project is not affiliated with Discord Inc.

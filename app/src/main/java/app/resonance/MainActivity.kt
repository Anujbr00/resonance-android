package app.resonance

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.resonance.data.ResonanceApi
import app.resonance.data.ResonanceServer
import app.resonance.data.SecureStore
import app.resonance.data.ScrobbleWork
import app.resonance.scrobble.MediaSessionListener
import app.resonance.ui.LauncherIcon
import app.resonance.ui.ResonanceApp
import app.resonance.ui.theme.AccentOption
import app.resonance.ui.theme.ResonanceTheme
import app.resonance.ui.theme.ThemeMode
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var detectionAccessGranted by mutableStateOf(false)

    private fun readDetectionAccess(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val component = ComponentName(this, MediaSessionListener::class.java)
        return enabled.split(":").any { entry ->
            entry.equals(component.flattenToString(), ignoreCase = true) ||
                entry.equals(component.flattenToShortString(), ignoreCase = true)
        }
    }

    private fun refreshDetectionAccess() {
        detectionAccessGranted = readDetectionAccess()
    }

    override fun onResume() {
        super.onResume()
        refreshDetectionAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        refreshDetectionAccess()

        val store = SecureStore(applicationContext)
        LauncherIcon.sync(applicationContext, AccentOption.fromKey(store.accentKey()))
        Coil.setImageLoader(
            ImageLoader.Builder(applicationContext)
                .memoryCache {
                    MemoryCache.Builder(applicationContext)
                        .maxSizePercent(0.25)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("resonance-artwork"))
                        .maxSizeBytes(250L * 1024L * 1024L)
                        .build()
                }
                .crossfade(160)
                .build()
        )

        setContent {
            var accentKey by rememberSaveable { mutableStateOf(store.accentKey()) }
            var themeModeKey by rememberSaveable { mutableStateOf(store.themeModeKey()) }
            var serverUrl by rememberSaveable { mutableStateOf(store.baseUrl()) }
            ResonanceTheme(
                accent = AccentOption.fromKey(accentKey),
                mode = ThemeMode.fromKey(themeModeKey)
            ) {
                ResonanceApp(
                    store = store,
                    accentKey = AccentOption.fromKey(accentKey).key,
                    onAccentChange = { key ->
                        accentKey = key
                        store.setAccentKey(key)
                        LauncherIcon.sync(applicationContext, AccentOption.fromKey(key))
                    },
                    themeModeKey = ThemeMode.fromKey(themeModeKey).key,
                    onThemeModeChange = { key ->
                        themeModeKey = key
                        store.setThemeModeKey(key)
                    },
                    serverUrl = serverUrl,
                    onServerChange = { url ->
                        val normalized = ResonanceServer.normalize(url) ?: url
                        serverUrl = normalized
                        ResonanceServer.baseUrl = normalized
                        store.setBaseUrl(normalized)
                        // Tokens are scoped to an instance, so changing servers
                        // starts a fresh session rather than leaking a token.
                        store.clearSession()
                    },
                    detectionAccessGranted = { detectionAccessGranted },
                    onLogin = { username, password, onResult ->
                        lifecycleScope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { ResonanceApi().login(username, password) }
                            }
                            result.onSuccess { session ->
                                store.saveSession(
                                    token = session.token,
                                    username = session.username,
                                    displayName = session.displayName,
                                    avatar = session.avatar
                                )
                                if (store.pendingCount() > 0) {
                                    ScrobbleWork.enqueue(applicationContext, session.username)
                                }
                            }
                            onResult(result)
                        }
                    },
                    onLogout = {
                        // Drop the local session immediately so the UI never shows stale
                        // account data, then revoke the token on the server in the background.
                        val token = store.token()
                        val username = store.username()
                        store.clearSession()
                        if (token != null && username != null) {
                            lifecycleScope.launch(Dispatchers.IO) {
                                runCatching { ResonanceApi().logout(token, username) }
                            }
                        }
                    },
                    onEnableDetection = {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    },
                    onOpenWebsite = {
                        runCatching {
                            startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(ResonanceServer.baseUrl)
                                )
                            )
                        }
                    }
                )
            }
        }
    }
}

package app.resonance

import android.content.Intent
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import app.resonance.data.ResonanceApi
import app.resonance.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF090D0B)
private val Surface = Color(0xFF151C18)
private val Green = Color(0xFF20C879)
private val Muted = Color(0xFF9BAAA1)

class MainActivity : ComponentActivity() {
    private var detectionAccessGranted by mutableStateOf(false)

    private fun updateDetectionAccess() {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val component = ComponentName(this, app.resonance.scrobble.MediaSessionListener::class.java)
        detectionAccessGranted = enabled.split(":").any {
            it.equals(component.flattenToString(), ignoreCase = true) || it.equals(component.flattenToShortString(), ignoreCase = true)
        }
    }

    override fun onResume() {
        super.onResume()
        updateDetectionAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = SecureStore(applicationContext)
        Coil.setImageLoader(ImageLoader.Builder(applicationContext)
            .memoryCache { MemoryCache.Builder(applicationContext).maxSizePercent(0.20).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("resonance-artwork")).maxSizeBytes(100L * 1024L * 1024L).build() }
            .build())
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Bg, surface = Surface, primary = Green,
                onBackground = Color.White, onSurface = Color.White
            )) {
                ResonanceApp(
                    store = store,
                    detectionAccessGranted = { detectionAccessGranted },
                    onLogin = { username, password, onResult ->
                        lifecycleScope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { ResonanceApi().login(username, password) }
                            }
                            result.onSuccess {
                                store.saveSession(it.token, it.username)
                                onResult(Result.success(it.username))
                            }.onFailure {
                                onResult(Result.failure(Exception(it.message?.take(180) ?: "Login failed")))
                            }
                        }
                    },
                    onLogout = { onResult ->
                        lifecycleScope.launch {
                            val token = store.token()
                            val username = store.username()
                            if (token != null && username != null) {
                                withContext(Dispatchers.IO) {
                                    runCatching { ResonanceApi().logout(token, username) }
                                }
                            }
                            store.clearSession()
                            onResult()
                        }
                    },
                    onEnableDetection = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    onOpenWebsite = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://resonance.env.pm"))) }
                )
            }
        }
    }
}

@Composable
private fun ResonanceApp(
    store: SecureStore,
    detectionAccessGranted: () -> Boolean,
    onLogin: (String, String, (Result<String>) -> Unit) -> Unit,
    onLogout: (() -> Unit) -> Unit,
    onEnableDetection: () -> Unit,
    onOpenWebsite: () -> Unit
) {
    var selected by remember { mutableIntStateOf(0) }
    var username by remember { mutableStateOf(store.username()) }
    val tabs = listOf("Home", "Stats", "History", "Profile")
    val icons = listOf(Icons.Default.Home, Icons.Default.BarChart, Icons.Default.History, Icons.Default.Person)
    val context = androidx.compose.ui.platform.LocalContext.current
    var floatingNowPlaying by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(context) {
        while (true) {
            val raw = context.getSharedPreferences(
                app.resonance.scrobble.MediaSessionListener.NOW_PLAYING_PREFS,
                android.content.Context.MODE_PRIVATE
            ).getString("snapshot", null)
            val parsed = raw?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            val age = parsed?.optLong("updated_at", 0L)?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE
            floatingNowPlaying = parsed?.takeIf { age in 0..8_000L }
            delay(1_000L)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (selected) {
            0 -> HomePage(Modifier.fillMaxSize(), store, username, detectionAccessGranted(), onEnableDetection)
            1 -> StatsPage(Modifier.fillMaxSize(), store, username)
            2 -> HistoryPage(Modifier.fillMaxSize(), store, username)
            else -> ProfilePage(
                Modifier.fillMaxSize(), username, onEnableDetection, onOpenWebsite,
                onLogin = { user, pass, callback ->
                    onLogin(user, pass) { result ->
                        result.onSuccess { username = it }
                        callback(result)
                    }
                },
                onLogout = { onLogout { username = null } }
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (floatingNowPlaying != null) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1B2820), RoundedCornerShape(22.dp))
                        .clickable { selected = 0 }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(36.dp).background(Color(0xFF294634), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.MusicNote, null, tint = Green)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(floatingNowPlaying?.optString("track") ?: "Nothing playing", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(floatingNowPlaying?.optString("artist") ?: "", color = Muted, fontSize = 11.sp, maxLines = 1)
                    }
                    Icon(if (floatingNowPlaying?.optBoolean("is_playing", false) == true) Icons.Default.GraphicEq else Icons.Default.Pause,
                        null, tint = Green, modifier = Modifier.size(18.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Color(0xF21A211C), RoundedCornerShape(28.dp))
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, label ->
                    val active = selected == index
                    Column(
                        Modifier.weight(1f).clickable { selected = index }.padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(
                            Modifier.size(if (active) 36.dp else 32.dp)
                                .background(if (active) Green else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(icons[index], contentDescription = label,
                                tint = if (active) Color(0xFF06140C) else Muted,
                                modifier = Modifier.size(19.dp))
                        }
                        Text(label, color = if (active) Green else Muted, fontSize = 9.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
private fun PageHeader(title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).background(Color(0xFF173C29), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center) {
            Text("R", color = Green, fontSize = 25.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun HomePage(modifier: Modifier, store: SecureStore, username: String?, detectionEnabled: Boolean, onEnableDetection: () -> Unit) {
    var recent by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var today by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var recommendations by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var recommendationMeta by remember { mutableStateOf("Audra · personalized for you") }
    var loadingRecommendations by remember { mutableStateOf(false) }
    var recommendationError by remember { mutableStateOf<String?>(null) }
    var artworkUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var nowPlaying by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var nowPlayingArtwork by remember { mutableStateOf<String?>(null) }

    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(username, refreshKey) {
        val token = store.token()
        if (username == null || token == null) {
            recent = null
            today = null
            recommendations = null
            loadingRecommendations = false
            return@LaunchedEffect
        }
        val cachedRecommendations = store.cachedRecommendations(username)
        if (cachedRecommendations != null) {
            recommendations = cachedRecommendations.optJSONArray("items") ?: org.json.JSONArray()
            recommendationMeta = listOf(cachedRecommendations.optString("engine"), cachedRecommendations.optString("phase"), cachedRecommendations.optString("source"))
                .filter { value -> value.isNotBlank() }.joinToString(" · ").ifBlank { "Saved recommendations" }
        }
        loadingRecommendations = true
        val results = withContext(Dispatchers.IO) {
            val api = ResonanceApi()
            Triple(
                runCatching { api.recentListens(token, username, 5) },
                runCatching { api.wrapped(token, username, "day") },
                runCatching { api.recommendations(token, username, 8, refreshKey > 0) }
            )
        }
        results.first.onSuccess { recent = it.optJSONArray("items") ?: org.json.JSONArray() }
        results.second.onSuccess { today = it }
        results.third.onSuccess {
            store.saveRecommendations(username, it)
            recommendations = it.optJSONArray("items") ?: org.json.JSONArray()
            recommendationMeta = listOf(it.optString("engine"), it.optString("phase"), it.optString("source"))
                .filter { value -> value.isNotBlank() }.joinToString(" · ").ifBlank { "Personalized for your listening" }
            recommendationError = null
        }.onFailure {
            if (recommendations == null) recommendationError = it.message ?: "Unable to load recommendations"
        }
        loadingRecommendations = false
    }

    LaunchedEffect(username, recommendations, recent) {
        val token = store.token()
        if (token.isNullOrBlank() || username == null) {
            artworkUrls = emptyMap()
            return@LaunchedEffect
        }
        val targets = buildList {
            val recs = recommendations
            if (recs != null) for (i in 0 until recs.length()) {
                val item = recs.optJSONObject(i) ?: continue
                val artist = item.optString("artist")
                val track = item.optString("track")
                if (artist.isNotBlank() && track.isNotBlank()) add(Triple(artist, track, item.optString("album").takeIf { it.isNotBlank() }))
            }
            val listens = recent
            if (listens != null) for (i in 0 until listens.length()) {
                val item = listens.optJSONObject(i) ?: continue
                val artist = item.optString("artist")
                val track = item.optString("track")
                if (artist.isNotBlank() && track.isNotBlank()) add(Triple(artist, track, item.optString("album").takeIf { it.isNotBlank() }))
            }
        }.distinctBy { it.first + "|||" + it.second }
        val loaded = withContext(Dispatchers.IO) {
            targets.mapNotNull { (artist, track, album) ->
                runCatching { (artist + "|||" + track) to ResonanceApi().artwork(token, artist, track, album) }.getOrNull()
            }.filter { !it.second.isNullOrBlank() }.associate { it.first to it.second!! }
        }
        artworkUrls = artworkUrls + loaded
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(context) {
        while (true) {
            val raw = context.getSharedPreferences(
                app.resonance.scrobble.MediaSessionListener.NOW_PLAYING_PREFS,
                android.content.Context.MODE_PRIVATE
            ).getString("snapshot", null)
            val parsed = raw?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            val age = parsed?.optLong("updated_at", 0L)?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE
            nowPlaying = parsed?.takeIf { age in 0..8_000L }
            delay(1_000L)
        }
    }

    LaunchedEffect(username, nowPlaying?.optString("artist"), nowPlaying?.optString("track")) {
        val token = store.token()
        val current = nowPlaying ?: run { nowPlayingArtwork = null; return@LaunchedEffect }
        if (token.isNullOrBlank()) { nowPlayingArtwork = null; return@LaunchedEffect }
        val artist = current.optString("artist")
        val track = current.optString("track")
        val album = current.optString("album").takeIf { it.isNotBlank() && it != "null" }
        nowPlayingArtwork = withContext(Dispatchers.IO) {
            runCatching { ResonanceApi().artwork(token, artist, track, album) }.getOrNull()
        }
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageHeader("Home", "Your music, remembered.") }
        if (!detectionEnabled) {
            item {
                Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(20.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).background(Green, CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text("SCROBBLING SETUP", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Connect your listening", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text("Allow Resonance to detect music playing in other apps. Eligible listens will be sent to your account.",
                        color = Muted, fontSize = 13.sp)
                    Button(onClick = onEnableDetection, colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)) {
                        Icon(Icons.Default.GraphicEq, null); Spacer(Modifier.width(8.dp)); Text("Enable music detection")
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("FOR YOU")
                    Text("Recommendations", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(recommendationMeta, color = Muted, fontSize = 11.sp)
                }
                TextButton(enabled = username != null && !loadingRecommendations, onClick = { refreshKey++ }) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(5.dp))
                    Text(if (loadingRecommendations) "Refreshing" else "Refresh")
                }
            }
        }
        if (username == null) {
            item { EmptyState("Connect your account to get personal track recommendations.") }
        } else if (recommendations == null) {
            item { EmptyState(recommendationError ?: "Loading recommendations…") }
        } else if (recommendations!!.length() == 0) {
            item { EmptyState("Your recommendations will appear after Resonance has enough listening data.") }
        } else {
            items(minOf(recommendations!!.length(), 8)) { index ->
                val pick = recommendations?.optJSONObject(index)
                if (pick != null) {
                    val score = pick.optDouble("score", 0.0).coerceIn(0.0, 1.0)
                    Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(13.dp)).padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val artistName = pick.optString("artist", "Unknown artist")
                            val trackName = pick.optString("track", "Unknown track")
                            val artwork = artworkUrls[artistName + "|||" + trackName]
                            Text((index + 1).toString().padStart(2, '0'), color = Muted, modifier = Modifier.width(24.dp))
                            if (artwork != null) {
                                AsyncImage(model = artwork, contentDescription = null, modifier = Modifier.size(48.dp).background(Color(0xFF24372C), RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                            } else {
                                Box(Modifier.size(48.dp).background(Color(0xFF24372C), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.MusicNote, null, tint = Green)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(trackName, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(artistName, color = Muted, fontSize = 12.sp, maxLines = 1)
                            }
                            Text(String.format(java.util.Locale.US, "%.3f", score), color = Muted, fontSize = 11.sp)
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0xFF29342D), RoundedCornerShape(4.dp))) {
                            Box(Modifier.fillMaxWidth(score.toFloat()).height(4.dp).background(Green, RoundedCornerShape(4.dp)))
                        }
                    }
                }
            }
        }
        item { SectionTitle("NOW PLAYING") }
        item {
            Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (nowPlayingArtwork != null) {
                    AsyncImage(model = nowPlayingArtwork, contentDescription = null,
                        modifier = Modifier.size(54.dp).background(Color(0xFF24372C), RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.size(54.dp).background(Color(0xFF24372C), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.MusicNote, null, tint = Green, modifier = Modifier.size(28.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(nowPlaying?.optString("track")?.takeIf { !it.isNullOrBlank() } ?: "Nothing playing",
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(nowPlaying?.optString("artist")?.takeIf { !it.isNullOrBlank() } ?: "Play music in another app",
                        color = Muted, fontSize = 12.sp, maxLines = 1)
                    if (nowPlaying != null) {
                        val duration = nowPlaying?.optLong("duration_ms", 0L) ?: 0L
                        val position = nowPlaying?.optLong("position_ms", 0L) ?: 0L
                        if (duration > 0L) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                                color = Green,
                                trackColor = Color(0xFF29342D)
                            )
                        }
                    }
                }
                Icon(if (nowPlaying?.optBoolean("is_playing", false) == true) Icons.Default.GraphicEq else Icons.Default.Pause,
                    null, tint = Green)
            }
        }
        item { SectionTitle("RECENT SCROBBLES") }
        if (username == null) {
            item { EmptyState("Connect your account to see your recent listens.") }
        } else if (recent == null) {
            item { EmptyState("Loading recent listens…") }
        } else if (recent!!.length() == 0) {
            item { EmptyState("No scrobbles yet. Start listening with detection enabled.") }
        } else {
            items(minOf(recent!!.length(), 5)) { index ->
                val listen = recent?.optJSONObject(index)
                if (listen != null) {
                    val artistName = listen.optString("artist", "Unknown artist")
                    val trackName = listen.optString("track", "Unknown track")
                    val artwork = artworkUrls[artistName + "|||" + trackName]
                    Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(12.dp)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (artwork != null) {
                            AsyncImage(model = artwork, contentDescription = null, modifier = Modifier.size(46.dp).background(Color(0xFF24372C), RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        } else {
                            Box(Modifier.size(46.dp).background(Color(0xFF24372C), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.MusicNote, null, tint = Green)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(trackName, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(artistName, color = Muted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        item { SectionTitle("TODAY") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard((today?.optLong("total_plays", 0L) ?: 0L).toString(), "Scrobbles", Modifier.weight(1f))
                MetricCard((today?.optLong("total_artists", 0L) ?: 0L).toString(), "Artists", Modifier.weight(1f))
                MetricCard("${today?.optLong("minutes", 0L) ?: 0L} min", "Listening", Modifier.weight(1f))
            }
        }
    }
}
@Composable
private fun StatsPage(modifier: Modifier, store: SecureStore, username: String?) {
    var period by remember { mutableStateOf("month") }
    var recap by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(username, period) {
        val token = store.token()
        if (username == null || token == null) {
            recap = null
            return@LaunchedEffect
        }
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { ResonanceApi().wrapped(token, username, period) }
        }
        result.onSuccess { recap = it }.onFailure {
            error = it.message ?: "Unable to load your stats"
        }
        loading = false
    }

    val periods = listOf("day", "week", "month", "year", "all")
    val labels = listOf("DAY", "WEEK", "MONTH", "YEAR", "ALL")
    val topArtists = recap?.optJSONArray("top_artists")
    val topAlbums = recap?.optJSONArray("top_albums")
    val topTracks = recap?.optJSONArray("top_tracks")

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeader("Stats", "Explore your listening patterns.") }
        item { FilterRow(labels, labels[periods.indexOf(period)]) { selected ->
            period = periods[labels.indexOf(selected)]
        } }
        if (username == null) {
            item { EmptyState("Connect your Resonance account to see your listening statistics.") }
        } else if (loading && recap == null) {
            item { EmptyState("Loading your listening stats…") }
        } else if (error != null && recap == null) {
            item { EmptyState(error ?: "Unable to load stats") }
        } else if (recap != null) {
            item {
                SectionTitle("LISTENING OVERVIEW")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricCard(recap?.optLong("total_plays", 0L).toString(), "Plays", Modifier.weight(1f))
                    MetricCard(recap?.optLong("minutes", 0L)?.let { "$it min" } ?: "0 min", "Listening", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricCard(recap?.optLong("total_tracks", 0L).toString(), "Tracks", Modifier.weight(1f))
                    MetricCard(recap?.optLong("total_artists", 0L).toString(), "Artists", Modifier.weight(1f))
                }
            }
            item { ActivityHeatmap(recap?.optJSONObject("activity")) }
            item { RankedSection("TOP ARTISTS", topArtists, "artist") }
            item { RankedSection("TOP ALBUMS", topAlbums, "album") }
            item { RankedSection("TOP TRACKS", topTracks, "track") }
            item {
                SectionTitle("LISTENING INSIGHTS")
                Spacer(Modifier.height(8.dp))
                val days = recap?.optLong("days_active", 0L) ?: 0L
                val streak = recap?.optLong("streak_days", 0L) ?: 0L
                val longest = recap?.optLong("longest_streak", 0L) ?: 0L
                Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$days active days", fontWeight = FontWeight.SemiBold)
                    Text("$streak-day current streak · $longest-day longest streak", color = Muted, fontSize = 13.sp)
                    Text("New artists discovered: ${recap?.optInt("new_artists", 0) ?: 0}", color = Muted, fontSize = 13.sp)
                }
            }
        }
        if (error != null && recap != null) item { Text(error ?: "", color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
    }
}


@Composable
private fun ActivityHeatmap(activity: org.json.JSONObject?) {
    val weeks = activity?.optJSONArray("weeks")
    Column(
        Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("LISTENING ACTIVITY", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        if (weeks == null || weeks.length() == 0) {
            Text("Activity data is not available for this period.", color = Muted, fontSize = 12.sp)
        } else {
            val maxCount = (0 until weeks.length()).maxOfOrNull { index ->
                val week = weeks.optJSONArray(index)
                (0 until (week?.length() ?: 0)).maxOfOrNull { day -> week?.optInt(day, 0) ?: 0 } ?: 0
            }?.coerceAtLeast(1) ?: 1
            val dayLabels = listOf("M", "T", "W", "T", "F", "S", "S")
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                dayLabels.forEachIndexed { dayIndex, dayLabel ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dayLabel, color = Muted, fontSize = 9.sp, modifier = Modifier.width(14.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            for (weekIndex in 0 until weeks.length()) {
                                val count = weeks.optJSONArray(weekIndex)?.optInt(dayIndex, 0) ?: 0
                                val shade = when {
                                    count <= 0 -> Color(0xFF26312A)
                                    count.toFloat() / maxCount >= 0.75f -> Color(0xFF20C879)
                                    count.toFloat() / maxCount >= 0.4f -> Color(0xFF168B55)
                                    else -> Color(0xFF105D3A)
                                }
                                Box(Modifier.size(9.dp).background(shade, RoundedCornerShape(2.dp)))
                            }
                        }
                    }
                }
            }
            Text("Less  ▪ ▪ ▪  More", color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun RankedSection(title: String, items: org.json.JSONArray?, key: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        if (items == null || items.length() == 0) {
            EmptyState("No listening data for this period yet.")
        } else {
            Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp)) {
                for (index in 0 until minOf(items.length(), 5)) {
                    val item = items.optJSONObject(index) ?: continue
                    val name = when (key) {
                        "artist" -> item.optString("artist")
                        "album" -> item.optString("album")
                        else -> item.optString("track")
                    }
                    val artist = item.optString("artist")
                    val plays = item.optLong("plays", 0L)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text((index + 1).toString().padStart(2, '0'), color = Muted, modifier = Modifier.width(30.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name.ifBlank { "Unknown" }, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            if (key != "artist" && artist.isNotBlank()) Text(artist, color = Muted, fontSize = 12.sp, maxLines = 1)
                        }
                        Text("$plays", color = Green, fontSize = 13.sp)
                    }
                    if (index < minOf(items.length(), 5) - 1) Divider(color = Color(0xFF26332B))
                }
            }
        }
    }
}

@Composable
private fun HistoryPage(modifier: Modifier, store: SecureStore, username: String?) {
    var listens by remember { mutableStateOf<org.json.JSONArray?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(username) {
        val token = store.token()
        if (username == null || token == null) {
            listens = null
            return@LaunchedEffect
        }
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { ResonanceApi().recentListens(token, username, 100) }
        }
        result.onSuccess { listens = it.optJSONArray("items") ?: org.json.JSONArray() }
            .onFailure { error = it.message ?: "Unable to load listening history" }
        loading = false
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader("History", "Your latest listening activity.") }
        if (username == null) {
            item { EmptyState("Connect your Resonance account to see your listening history.") }
        } else if (loading && listens == null) {
            item { EmptyState("Loading your listening history…") }
        } else if (error != null && listens == null) {
            item { EmptyState(error ?: "Unable to load history") }
        } else if (listens != null && listens!!.length() == 0) {
            item { EmptyState("No listens recorded yet. Start playing music with detection enabled.") }
        } else {
            items(listens?.length() ?: 0) { index ->
                val item = listens?.optJSONObject(index)
                if (item != null) {
                    val artist = item.optString("artist", "Unknown artist")
                    val track = item.optString("track", "Unknown track")
                    val album = item.optString("album")
                    val date = item.optString("listened_at").substringBefore("T")
                    Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(14.dp)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).background(Color(0xFF24372C), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.MusicNote, null, tint = Green)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(track, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(artist, color = Muted, fontSize = 13.sp, maxLines = 1)
                            if (album.isNotBlank() && album != "null") Text(album, color = Muted, fontSize = 11.sp, maxLines = 1)
                        }
                        Text(date, color = Muted, fontSize = 10.sp)
                    }
                }
            }
        }
        if (error != null && listens != null) item { Text(error ?: "", color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
    }
}

@Composable
private fun ProfilePage(
    modifier: Modifier,
    username: String?,
    onEnableDetection: () -> Unit,
    onOpenWebsite: () -> Unit,
    onLogin: (String, String, (Result<String>) -> Unit) -> Unit,
    onLogout: () -> Unit
) {
    var showLogin by remember { mutableStateOf(false) }
    var loginName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeader("Profile", "Your Resonance account.") }
        item {
            Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(68.dp).background(Color(0xFF1B3B2A), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Person, null, tint = Green, modifier = Modifier.size(34.dp))
                }
                Text(username ?: "Not connected", fontWeight = FontWeight.SemiBold)
                Text(if (username == null) "Connect your Resonance account" else "Connected to Resonance",
                    color = Muted, fontSize = 13.sp)
                if (username == null) {
                    Button(onClick = { showLogin = true }, colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)) {
                        Text("Connect account")
                    }
                } else {
                    OutlinedButton(onClick = onLogout) { Text("Sign out") }
                }
            }
        }
        item { SettingRow("Music detection", "Grant notification access", Icons.Default.GraphicEq, onEnableDetection) }
        item { SettingRow("Import listening history", "Open Resonance website importer", Icons.Default.OpenInBrowser, onOpenWebsite) }
        item { SettingRow("About", "Resonance for Android · 0.1.0", Icons.Default.Info) { } }
    }

    if (showLogin) {
        AlertDialog(
            onDismissRequest = { if (!busy) showLogin = false },
            title = { Text("Connect to Resonance") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Sign in with your existing Resonance account.", color = Muted, fontSize = 13.sp)
                    OutlinedTextField(value = loginName, onValueChange = { loginName = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && loginName.isNotBlank() && password.isNotBlank(), onClick = {
                    busy = true
                    error = null
                    onLogin(loginName.trim(), password) { result ->
                        busy = false
                        result.onSuccess { showLogin = false; password = "" }
                            .onFailure { error = it.message ?: "Unable to sign in" }
                    }
                }) { Text(if (busy) "Connecting…" else "Sign in") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { showLogin = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
}
@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(20.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
@Composable
private fun MetricCard(value: String, label: String, modifier: Modifier) {
    Column(modifier.background(Surface, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(value, color = Green, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 11.sp)
    }
}
@Composable
private fun FilterRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(24.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { option ->
            val active = option == selected
            Text(option, modifier = Modifier.weight(1f).background(if (active) Color(0xFF164B32) else Color.Transparent, RoundedCornerShape(20.dp))
                .clickable { onSelect(option) }.padding(vertical = 10.dp),
                color = if (active) Green else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}
@Composable
private fun SettingRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Green); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }
        Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}

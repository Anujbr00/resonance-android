package app.resonance.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PeopleAlt
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PeopleAlt
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.resonance.data.AppUpdateStatus
import app.resonance.data.ResonanceApi
import app.resonance.data.ResonanceServer
import app.resonance.data.SecureStore
import app.resonance.ui.components.InlineMessage
import app.resonance.ui.components.NowPlayingStrip
import app.resonance.ui.components.Wordmark
import app.resonance.ui.screens.HistoryScreen
import app.resonance.ui.screens.HomeScreen
import app.resonance.ui.screens.CommunityScreen
import app.resonance.ui.screens.ProfileScreen
import app.resonance.ui.screens.StatsScreen
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Destination(
    val id: Int,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private const val ProfileDestinationId = 3
private const val CommunityDestinationId = 4

// Keep the original destination IDs stable because the selected tab is saveable state.
private val Destinations = listOf(
    Destination(0, "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    Destination(1, "Stats", Icons.Rounded.BarChart, Icons.Outlined.BarChart),
    Destination(2, "History", Icons.Rounded.History, Icons.Outlined.History),
    Destination(CommunityDestinationId, "Community", Icons.Rounded.PeopleAlt, Icons.Outlined.PeopleAlt),
    Destination(ProfileDestinationId, "Profile", Icons.Rounded.Person, Icons.Outlined.Person)
)

@Composable
private fun RowScope.AppNavigationItems(selected: Int, onSelect: (Int) -> Unit) {
    Destinations.forEach { destination ->
        val active = selected == destination.id
        NavigationBarItem(
            selected = active,
            onClick = { onSelect(destination.id) },
            icon = {
                Icon(
                    imageVector = if (active) destination.selectedIcon else destination.unselectedIcon,
                    contentDescription = destination.label
                )
            },
            label = { Text(destination.label) },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

@Composable
@OptIn(ExperimentalHazeApi::class)
private fun FloatingMaterialPanel(
    modifier: Modifier,
    shape: RoundedCornerShape,
    hazeState: HazeState,
    blurEnabled: Boolean,
    blurRadiusDp: Int,
    content: @Composable () -> Unit
) {
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val hazeStyle = remember(surface, blurRadiusDp) {
        HazeStyle(
            backgroundColor = surface,
            tint = HazeTint(surface.copy(alpha = 0.12f)),
            blurRadius = blurRadiusDp.dp,
            noiseFactor = 0f,
            fallbackTint = HazeTint(surface.copy(alpha = 0.94f))
        )
    }

    Surface(
        modifier = modifier
            .clip(shape)
            .then(
                if (blurEnabled) {
                    Modifier.hazeEffect(state = hazeState, style = hazeStyle) {
                        inputScale = HazeInputScale.Auto
                    }
                } else {
                    Modifier
                }
            ),
        shape = shape,
        color = if (blurEnabled) surface.copy(alpha = 0.96f) else surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (blurEnabled) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
        } else {
            null
        },
        shadowElevation = if (blurEnabled) 10.dp else 4.dp,
        content = content
    )
}

@Composable
fun ResonanceApp(
    store: SecureStore,
    accentKey: String,
    onAccentChange: (String) -> Unit,
    themeModeKey: String,
    onThemeModeChange: (String) -> Unit,
    serverUrl: String,
    onServerChange: (String) -> Unit,
    detectionAccessGranted: () -> Boolean,
    listenerConnected: Boolean,
    batteryOptimizationExempt: Boolean,
    onRequestBatteryOptimizationExemption: () -> Unit,
    onReconnectListener: () -> Unit,
    updateStatus: AppUpdateStatus,
    onCheckForUpdates: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onLogin: (String, String, (Result<ResonanceApi.Session>) -> Unit) -> Unit,
    onLogout: () -> Unit,
    onEnableDetection: () -> Unit,
    onOpenWebsite: () -> Unit
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var dismissedUpdateVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var username by remember { mutableStateOf(store.username()) }
    var displayName by remember { mutableStateOf(store.displayName()) }
    var avatar by remember { mutableStateOf(store.avatar()) }
    var profile by remember { mutableStateOf<ResonanceApi.Profile?>(null) }
    var profileLoading by remember { mutableStateOf(false) }
    var profileRefreshKey by remember { mutableIntStateOf(0) }
    var showLogin by remember { mutableStateOf(false) }
    var showBatteryPrompt by rememberSaveable {
        mutableStateOf(!store.batteryOptimizationPromptShown() && !batteryOptimizationExempt)
    }
    var pendingCount by remember { mutableIntStateOf(store.pendingCount()) }
    var floatingNavigationBarEnabled by remember {
        mutableStateOf(store.floatingNavigationBarEnabled())
    }
    var floatingNavigationBarBlurEnabled by remember {
        mutableStateOf(store.floatingNavigationBarBlurEnabled())
    }
    var floatingNavigationBarBlurRadiusDp by remember {
        mutableIntStateOf(store.floatingNavigationBarBlurRadiusDp())
    }

    val nowPlaying = rememberNowPlaying()
    var nowPlayingArtwork by remember { mutableStateOf<String?>(null) }
    val detectionEnabled = detectionAccessGranted()
    val hazeState = rememberHazeState()
    val floatingBarBottomPadding = if (floatingNavigationBarEnabled) {
        96.dp + if (nowPlaying != null) 64.dp else 0.dp
    } else {
        0.dp
    }

    LaunchedEffect(username, profileRefreshKey) {
        val account = username
        val token = store.token()
        if (account == null || token == null) {
            profile = null
            profileLoading = false
            return@LaunchedEffect
        }
        profileLoading = true
        val result = withContext(Dispatchers.IO) {
            runCatching { ResonanceApi().profile(token, account) }
        }
        result.onSuccess { fresh ->
            profile = fresh
            displayName = fresh.displayName
            avatar = fresh.avatar
            store.updateIdentity(fresh.displayName, fresh.avatar)
        }
        profileLoading = false
    }

    LaunchedEffect(username) {
        while (true) {
            pendingCount = store.pendingCount()
            delay(5_000L)
        }
    }

    LaunchedEffect(username, nowPlaying?.key) {
        val current = nowPlaying
        val account = username
        if (current == null || account == null) {
            nowPlayingArtwork = null
            return@LaunchedEffect
        }
        val cached = store.cachedArtworkUrls(account)[current.key]
        if (!cached.isNullOrBlank()) {
            nowPlayingArtwork = cached
            return@LaunchedEffect
        }
        val token = store.token() ?: return@LaunchedEffect
        val resolved = withContext(Dispatchers.IO) {
            runCatching {
                ResonanceApi().artwork(token, current.artist, current.track, current.album)
            }.getOrNull()
        }
        if (!resolved.isNullOrBlank()) {
            nowPlayingArtwork = resolved
            store.saveArtworkUrls(account, mapOf(current.key to resolved))
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!floatingNavigationBarEnabled) {
                    Column {
                        if (nowPlaying != null) {
                            NowPlayingStrip(
                                nowPlaying = nowPlaying,
                                artwork = nowPlayingArtwork,
                                onClick = { selected = 0 }
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp
                        ) {
                            AppNavigationItems(selected) { selected = it }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .then(
                        if (floatingNavigationBarEnabled && floatingNavigationBarBlurEnabled) {
                            Modifier.hazeSource(hazeState)
                        } else {
                            Modifier
                        }
                    ),
            ) {
                when (selected) {
                    0 -> HomeScreen(
                        store = store,
                        username = username,
                        displayName = displayName,
                        avatar = avatar,
                        nowPlaying = nowPlaying,
                        nowPlayingArtwork = nowPlayingArtwork,
                        floatingBarBottomPadding = floatingBarBottomPadding,
                        detectionEnabled = detectionEnabled,
                        listenerConnected = listenerConnected,
                        onEnableDetection = onEnableDetection,
                        onReconnectListener = onReconnectListener,
                        onRequestLogin = { showLogin = true },
                        onOpenProfile = { selected = ProfileDestinationId },
                        onOpenHistory = { selected = 2 },
                        onOpenStats = { selected = 1 }
                    )
                    1 -> StatsScreen(
                        store = store,
                        username = username,
                        serverHost = ResonanceServer.hostLabel(serverUrl),
                        floatingBarBottomPadding = floatingBarBottomPadding,
                        onRequestLogin = { showLogin = true }
                    )
                    2 -> HistoryScreen(
                        store = store,
                        username = username,
                        floatingBarBottomPadding = floatingBarBottomPadding,
                        onRequestLogin = { showLogin = true }
                    )
                    ProfileDestinationId -> ProfileScreen(
                        store = store,
                        username = username,
                        displayName = displayName,
                        avatar = avatar,
                        profile = profile,
                        profileLoading = profileLoading,
                        pendingCount = pendingCount,
                        detectionEnabled = detectionEnabled,
                        listenerConnected = listenerConnected,
                        batteryOptimizationExempt = batteryOptimizationExempt,
                        onRequestBatteryOptimizationExemption = onRequestBatteryOptimizationExemption,
                        onReconnectListener = onReconnectListener,
                        accentKey = accentKey,
                        onAccentChange = onAccentChange,
                        themeModeKey = themeModeKey,
                        onThemeModeChange = onThemeModeChange,
                        floatingNavigationBarEnabled = floatingNavigationBarEnabled,
                        onFloatingNavigationBarChange = {
                            floatingNavigationBarEnabled = it
                            store.setFloatingNavigationBarEnabled(it)
                        },
                        floatingNavigationBarBlurEnabled = floatingNavigationBarBlurEnabled,
                        onFloatingNavigationBarBlurChange = {
                            floatingNavigationBarBlurEnabled = it
                            store.setFloatingNavigationBarBlurEnabled(it)
                        },
                        floatingNavigationBarBlurRadiusDp = floatingNavigationBarBlurRadiusDp,
                        onFloatingNavigationBarBlurRadiusChange = {
                            floatingNavigationBarBlurRadiusDp = it
                        },
                        onFloatingNavigationBarBlurRadiusChangeFinished = {
                            store.setFloatingNavigationBarBlurRadiusDp(it)
                        },
                        floatingBarBottomPadding = floatingBarBottomPadding,
                        serverUrl = serverUrl,
                        onServerChange = { url ->
                            onServerChange(url)
                            username = null
                            displayName = null
                            avatar = null
                            profile = null
                            profileLoading = false
                            selected = 0
                        },
                        onEnableDetection = onEnableDetection,
                        onOpenWebsite = onOpenWebsite,
                        onRequestLogin = { showLogin = true },
                        updateStatus = updateStatus,
                        onCheckForUpdates = onCheckForUpdates,
                        onOpenRelease = onOpenRelease,
                        onRefreshProfile = { profileRefreshKey++ },
                        onLogout = {
                            onLogout()
                            username = null
                            displayName = null
                            avatar = null
                            profile = null
                            selected = 0
                        }
                    )
                    else -> CommunityScreen(
                        store = store,
                        username = username,
                        floatingBarBottomPadding = floatingBarBottomPadding,
                        onRequestLogin = { showLogin = true }
                    )
                }
            }
        }

        if (floatingNavigationBarEnabled) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FloatingMaterialPanel(
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    hazeState = hazeState,
                    blurEnabled = floatingNavigationBarBlurEnabled,
                    blurRadiusDp = floatingNavigationBarBlurRadiusDp
                ) {
                    Column {
                        if (nowPlaying != null) {
                            NowPlayingStrip(
                                nowPlaying = nowPlaying,
                                artwork = nowPlayingArtwork,
                                onClick = { selected = 0 },
                                floating = true
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
                            )
                        }
                        NavigationBar(
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp
                        ) {
                            AppNavigationItems(selected) { selected = it }
                        }
                    }
                }
            }
        }
    }

    if (showLogin) {
        LoginSheet(
            onDismiss = { showLogin = false },
            onLogin = onLogin,
            onLoggedIn = { session ->
                username = session.username
                displayName = session.displayName
                avatar = session.avatar
                showLogin = false
                if (selected != CommunityDestinationId) selected = ProfileDestinationId
            },
            onOpenWebsite = onOpenWebsite
        )
    }

    val availableUpdate = (updateStatus as? AppUpdateStatus.Available)?.update
    if (availableUpdate != null && dismissedUpdateVersion != availableUpdate.version) {
        AlertDialog(
            onDismissRequest = { dismissedUpdateVersion = availableUpdate.version },
            title = { Text("Update available") },
            text = {
                Text(
                    "Resonance ${availableUpdate.version} is available. Open the official release page to download it. Android will handle installation and security checks.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    dismissedUpdateVersion = availableUpdate.version
                    onOpenRelease(availableUpdate.releasePageUrl)
                }) {
                    Text("Open release")
                }
            },
            dismissButton = {
                TextButton(onClick = { dismissedUpdateVersion = availableUpdate.version }) {
                    Text("Later")
                }
            }
        )
    }

    if (showBatteryPrompt && !batteryOptimizationExempt) {
        AlertDialog(
            onDismissRequest = {
                store.setBatteryOptimizationPromptShown(true)
                showBatteryPrompt = false
            },
            title = { Text("Keep music detection running") },
            text = {
                Text(
                    "Android battery optimization can stop Resonance from seeing what's playing in the background. Allow unrestricted battery usage for reliable scrobbling.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setBatteryOptimizationPromptShown(true)
                    showBatteryPrompt = false
                    onRequestBatteryOptimizationExemption()
                }) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    store.setBatteryOptimizationPromptShown(true)
                    showBatteryPrompt = false
                }) {
                    Text("Not now")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginSheet(
    onDismiss: () -> Unit,
    onLogin: (String, String, (Result<ResonanceApi.Session>) -> Unit) -> Unit,
    onLoggedIn: (ResonanceApi.Session) -> Unit,
    onOpenWebsite: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }

    fun submit() {
        if (busy || username.isBlank() || password.isBlank()) return
        busy = true
        error = null
        onLogin(username.trim(), password) { result ->
            busy = false
            result.onSuccess { session ->
                password = ""
                onLoggedIn(session)
            }.onFailure {
                error = it.message ?: "Unable to sign in"
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(280L)
        runCatching { focusRequester.requestFocus() }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Wordmark()
            Text("Welcome back", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Sign in to sync your listening history, stats and recommendations.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it; error = null },
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                label = { Text("Username") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next
                )
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Password") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                visualTransformation = if (passwordVisible) VisualTransformation.None
                else PasswordVisualTransformation(),
                leadingIcon = null,
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (passwordVisible) "Hide password" else "Show password"
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() })
            )
            if (error != null) {
                InlineMessage(error ?: "", error = true)
            }
            Button(
                onClick = { submit() },
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                enabled = !busy && username.isNotBlank() && password.isNotBlank()
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Sign in", modifier = Modifier.padding(vertical = 3.dp))
                }
            }
            TextButton(
                onClick = onOpenWebsite,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("Create an account on ${ResonanceServer.hostLabel()}")
            }
        }
    }
}

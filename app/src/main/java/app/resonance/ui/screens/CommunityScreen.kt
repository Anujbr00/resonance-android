package app.resonance.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.PeopleAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.resonance.data.ResonanceApi
import app.resonance.data.SecureStore
import app.resonance.ui.components.Avatar
import app.resonance.ui.components.DestinationTitle
import app.resonance.ui.components.EmptyState
import app.resonance.ui.components.InlineMessage
import app.resonance.ui.components.PageLoading
import app.resonance.ui.components.PeriodSelector
import app.resonance.ui.components.ResonanceCard
import app.resonance.ui.components.SectionHeader
import app.resonance.ui.components.StatCell
import app.resonance.ui.components.TrackRow
import app.resonance.ui.components.formatCount
import app.resonance.ui.components.formatListenTime
import app.resonance.ui.components.formatMinutes
import app.resonance.ui.components.memberSince
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

private enum class CommunityPage {
    HOME,
    FOLLOWERS,
    FRIENDS,
    FEED,
    PROFILE
}

private data class CommunityProfileResponses(
    val profile: Result<ResonanceApi.Profile>,
    val relationship: Result<Boolean>,
    val recap: Result<JSONObject>,
    val comparison: Result<JSONObject?>
)

private val CommunityPeriods = listOf(
    "week" to "Week",
    "month" to "Month",
    "year" to "Year",
    "all" to "All"
)

@Composable
fun CommunityScreen(
    store: SecureStore,
    username: String,
    floatingBarBottomPadding: Dp,
    onBackToProfile: () -> Unit
) {
    var page by rememberSaveable { mutableStateOf(CommunityPage.HOME) }
    var people by remember { mutableStateOf(emptyList<String>()) }
    var feed by remember { mutableStateOf(emptyList<JSONObject>()) }
    var viewedUsername by rememberSaveable { mutableStateOf("") }
    var following by rememberSaveable { mutableStateOf(false) }
    var followingKnown by rememberSaveable { mutableStateOf(false) }
    var profile by remember { mutableStateOf<ResonanceApi.Profile?>(null) }
    var recap by remember { mutableStateOf<JSONObject?>(null) }
    var comparison by remember { mutableStateOf<JSONObject?>(null) }
    var period by rememberSaveable { mutableStateOf("month") }
    var searchUsername by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var actionLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recapError by remember { mutableStateOf<String?>(null) }
    var comparisonError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var relationshipError by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    BackHandler {
        if (page == CommunityPage.HOME) {
            onBackToProfile()
        } else {
            page = CommunityPage.HOME
        }
    }

    fun openProfile(target: String, isFriend: Boolean) {
        viewedUsername = target
        following = isFriend
        followingKnown = isFriend
        profile = null
        recap = null
        comparison = null
        actionError = null
        relationshipError = null
        page = CommunityPage.PROFILE
    }

    LaunchedEffect(page, username, viewedUsername, period, refreshKey) {
        val token = store.token()
        if (token == null) {
            loading = false
            error = "Your session has expired. Sign in again to view community profiles."
            return@LaunchedEffect
        }

        val api = ResonanceApi()
        loading = true
        error = null
        when (page) {
            CommunityPage.HOME -> Unit
            CommunityPage.FOLLOWERS, CommunityPage.FRIENDS -> {
                val kind = if (page == CommunityPage.FOLLOWERS) "followers" else "friends"
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val response = if (kind == "followers") {
                            api.followers(token, username)
                        } else {
                            api.friends(token, username)
                        }
                        parseSocialUsernames(response, kind)
                    }
                }
                result.onSuccess { people = it }
                    .onFailure { error = it.message ?: "Couldn't load $kind." }
            }
            CommunityPage.FEED -> {
                val result = withContext(Dispatchers.IO) {
                    runCatching { parseFeedItems(api.friendFeed(token, username)) }
                }
                result.onSuccess { feed = it }
                    .onFailure { error = it.message ?: "Couldn't load your friends' feed." }
            }
            CommunityPage.PROFILE -> {
                recap = store.cachedWrapped(viewedUsername, period)
                recapError = null
                comparisonError = null
                relationshipError = null
                val results = withContext(Dispatchers.IO) {
                    coroutineScope {
                        val profileRequest = async { runCatching { api.profile(token, viewedUsername) } }
                        val relationshipRequest = async {
                            runCatching {
                                if (viewedUsername.equals(username, ignoreCase = true)) {
                                    true
                                } else {
                                    val targetFollowers = parseSocialUsernames(
                                        api.followers(token, viewedUsername),
                                        "followers"
                                    )
                                    targetFollowers.any { it.equals(username, ignoreCase = true) }
                                }
                            }
                        }
                        val recapRequest = async { runCatching { api.wrapped(token, viewedUsername, period) } }
                        val compareRequest = async {
                            if (viewedUsername.equals(username, ignoreCase = true)) {
                                Result.success(null)
                            } else {
                                runCatching { api.compareTaste(token, username, viewedUsername) }
                            }
                        }
                        CommunityProfileResponses(
                            profile = profileRequest.await(),
                            relationship = relationshipRequest.await(),
                            recap = recapRequest.await(),
                            comparison = compareRequest.await()
                        )
                    }
                }
                results.profile.onSuccess { profile = it }
                    .onFailure { error = it.message ?: "Couldn't load this profile." }
                results.relationship.onSuccess {
                    following = it
                    followingKnown = true
                }.onFailure {
                    followingKnown = false
                    relationshipError = it.message ?: "Couldn't check follow status."
                }
                results.recap.onSuccess {
                    recap = it
                    store.saveWrapped(viewedUsername, period, it)
                    recapError = null
                }.onFailure { recapError = it.message ?: "Listening statistics aren't available." }
                results.comparison.onSuccess {
                    comparison = it
                    comparisonError = null
                }.onFailure {
                    comparisonError = it.message ?: "Taste comparison isn't available."
                }
            }
        }
        loading = false
    }

    val title = when (page) {
        CommunityPage.HOME -> "Community"
        CommunityPage.FOLLOWERS -> "Your followers"
        CommunityPage.FRIENDS -> "Your friends"
        CommunityPage.FEED -> "Friends' feed"
        CommunityPage.PROFILE -> profile?.displayName ?: viewedUsername
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 2.dp,
            bottom = 28.dp + floatingBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            DestinationTitle(
                title = title,
                subtitle = when (page) {
                    CommunityPage.HOME -> "People and listening you share."
                    CommunityPage.FOLLOWERS -> "People following your profile."
                    CommunityPage.FRIENDS -> "People you follow who follow you back."
                    CommunityPage.FEED -> "Recent listens and loves from mutual friends."
                    CommunityPage.PROFILE -> "@$viewedUsername"
                },
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (page != CommunityPage.HOME) {
                            IconButton(onClick = { page = CommunityPage.HOME }) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to community"
                                )
                            }
                        }
                        if (page != CommunityPage.HOME) {
                            IconButton(
                                onClick = { refreshKey++ },
                                enabled = !loading
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                            }
                        }
                    }
                }
            )
        }

        if (loading && page != CommunityPage.HOME) {
            item {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (error != null) {
            item {
                InlineMessage(error ?: "", error = true)
            }
        }

        when (page) {
            CommunityPage.HOME -> {
                item {
                    CommunityAction(
                        icon = Icons.Rounded.PeopleAlt,
                        title = "Followers",
                        subtitle = "See who follows your profile",
                        onClick = {
                            people = emptyList()
                            page = CommunityPage.FOLLOWERS
                        }
                    )
                }
                item {
                    CommunityAction(
                        icon = Icons.Rounded.Group,
                        title = "Friends",
                        subtitle = "Mutual follows and shared listening",
                        onClick = {
                            people = emptyList()
                            page = CommunityPage.FRIENDS
                        }
                    )
                }
                item {
                    CommunityAction(
                        icon = Icons.Rounded.DynamicFeed,
                        title = "Friends' feed",
                        subtitle = "Recent listens and loves from mutual friends",
                        onClick = {
                            feed = emptyList()
                            page = CommunityPage.FEED
                        }
                    )
                }
                item { SectionHeader("Find a profile") }
                item {
                    ResonanceCard(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            "Look up a Resonance username to see its public profile and available stats.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = searchUsername,
                            onValueChange = { searchUsername = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Username") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            }
                        )
                        Button(
                            onClick = { openProfile(searchUsername.trim(), isFriend = false) },
                            enabled = searchUsername.isNotBlank()
                        ) {
                            Text("View profile")
                        }
                    }
                }
            }
            CommunityPage.FOLLOWERS, CommunityPage.FRIENDS -> {
                if (!loading && error == null && people.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Rounded.Person,
                            title = if (page == CommunityPage.FOLLOWERS) "No followers yet" else "No mutual friends yet",
                            body = if (page == CommunityPage.FOLLOWERS) {
                                "When someone follows you, they will appear here."
                            } else {
                                "Follow someone who follows you back and they will appear here."
                            }
                        )
                    }
                }
                items(people, key = { it }) { person ->
                    PersonRow(
                        username = person,
                        onClick = { openProfile(person, isFriend = page == CommunityPage.FRIENDS) }
                    )
                }
            }
            CommunityPage.FEED -> {
                if (!loading && error == null && feed.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Rounded.DynamicFeed,
                            title = "Your feed is quiet",
                            body = "Recent listens and loves from mutual friends will show up here."
                        )
                    }
                }
                items(feed.withIndex().toList(), key = { (index, item) ->
                    item.optString("id").ifBlank {
                        "${item.optString("username")}-${item.optString("type")}-$index"
                    }
                }) { (_, item) ->
                    FeedCard(item)
                }
            }
            CommunityPage.PROFILE -> {
                if (loading && profile == null) {
                    item { PageLoading("Loading @$viewedUsername") }
                }
                profile?.let { publicProfile ->
                    item {
                        PublicProfileCard(
                            profile = publicProfile,
                            isSelf = publicProfile.username.equals(username, ignoreCase = true),
                            following = following,
                            followingKnown = followingKnown,
                            actionLoading = actionLoading,
                            onFollowToggle = {
                                val shouldFollow = !following
                                actionLoading = true
                                actionError = null
                                scope.launch {
                                    val token = store.token()
                                    if (token == null) {
                                        actionError = "Your session has expired. Sign in again."
                                        actionLoading = false
                                        return@launch
                                    }
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching {
                                            if (shouldFollow) {
                                                ResonanceApi().follow(token, viewedUsername)
                                            } else {
                                                ResonanceApi().unfollow(token, viewedUsername)
                                            }
                                        }
                                    }
                                    val failure = result.exceptionOrNull()
                                    if (failure != null) {
                                        actionError = failure.message ?: "Couldn't update follow status."
                                    } else {
                                        following = shouldFollow
                                        followingKnown = true
                                        actionError = null
                                        relationshipError = null
                                    }
                                    actionLoading = false
                                }
                            }
                        )
                    }
                    if (actionError != null) {
                        item { InlineMessage(actionError ?: "", error = true) }
                    }
                    if (relationshipError != null) {
                        item { InlineMessage(relationshipError ?: "", error = true) }
                    }
                    item {
                        SectionHeader(
                            title = "Listening stats",
                            supporting = "Public recap · listening history is not exposed here"
                        )
                    }
                    item {
                        PeriodSelector(
                            options = CommunityPeriods,
                            selected = period,
                            onSelect = { period = it }
                        )
                    }
                    if (recapError != null) {
                        item { InlineMessage(recapError ?: "", error = true) }
                    }
                    if (loading && recap != null) {
                        item {
                            Text(
                                "Refreshing stats…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    recap?.let { data ->
                        item { PublicListeningStats(data) }
                        val topArtists = data.optJSONArray("top_artists")
                        val topTracks = data.optJSONArray("top_tracks")
                        val topAlbums = data.optJSONArray("top_albums")
                        if ((topArtists?.length() ?: 0) > 0) {
                            item { PublicTopList("Top artists", topArtists ?: JSONArray()) }
                        }
                        if ((topTracks?.length() ?: 0) > 0) {
                            item { PublicTopList("Top tracks", topTracks ?: JSONArray()) }
                        }
                        if ((topAlbums?.length() ?: 0) > 0) {
                            item { PublicTopList("Top albums", topAlbums ?: JSONArray()) }
                        }
                    } ?: if (!loading && recapError == null) {
                        item {
                            InlineMessage(
                                "No recap data is available for this period.",
                                error = false
                            )
                        }
                    } else {
                        Unit
                    }
                    if (!publicProfile.username.equals(username, ignoreCase = true)) {
                        item {
                            SectionHeader(
                                title = "Taste overlap",
                                supporting = "Compared with your listening library"
                            )
                        }
                        if (comparisonError != null) {
                            item { InlineMessage(comparisonError ?: "", error = true) }
                        }
                        comparison?.let { data ->
                            item { ComparisonCard(data) }
                        }
                    }
                } ?: if (!loading && error == null) {
                    item {
                        EmptyState(
                            icon = Icons.Rounded.Person,
                            title = "Profile unavailable",
                            body = "Check the username and try again.",
                            actionLabel = "Try again",
                            onAction = { refreshKey++ }
                        )
                    }
                } else {
                    Unit
                }
            }
        }
    }
}

@Composable
private fun CommunityAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    ResonanceCard(
        modifier = Modifier.clickable(onClick = onClick),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 17.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PersonRow(username: String, onClick: () -> Unit) {
    ResonanceCard(
        modifier = Modifier.clickable(onClick = onClick),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(image = null, name = username, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = "@$username",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = "View profile",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FeedCard(item: JSONObject) {
    val event = item.optJSONObject("listen")
        ?: item.optJSONObject("love")
        ?: item.optJSONObject("event")
        ?: item
    val username = item.firstText("username", "user", "actor").ifBlank { "A friend" }
    val artist = event.firstText("artist")
    val track = event.firstText("track", "title")
    val album = event.firstText("album").takeIf(String::isNotBlank)
    val kind = item.firstText("type", "event_type").ifBlank { "listen" }
    val timestamp = event.firstText("listened_at", "created_at", "timestamp")
    val activity = if (kind.contains("love", ignoreCase = true)) "Loved" else "Listened"

    ResonanceCard(
        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(image = null, name = username, size = 30.dp)
            Spacer(Modifier.width(9.dp))
            Text(
                text = "@$username · $activity",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TrackRow(
            track = track.ifBlank { "Shared a track" },
            artist = artist,
            album = album,
            artwork = null,
            trailing = timestamp.takeIf(String::isNotBlank)?.let(::formatListenTime)
        )
    }
}

@Composable
private fun PublicProfileCard(
    profile: ResonanceApi.Profile,
    isSelf: Boolean,
    following: Boolean,
    followingKnown: Boolean,
    actionLoading: Boolean,
    onFollowToggle: () -> Unit
) {
    val member = memberSince(profile.createdAt)?.removePrefix("Member since ")
    ResonanceCard(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentPadding = PaddingValues(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(
                image = profile.avatar,
                name = profile.displayName ?: profile.username,
                size = 76.dp
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    profile.displayName ?: profile.username,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "@${profile.username}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            StatCell(
                profile.scrobbleCount?.let(::formatCount) ?: "—",
                "Scrobbles",
                Modifier.weight(1f)
            )
            StatCell(member ?: "—", "Member since", Modifier.weight(1f))
        }
        if (profile.isAdmin) {
            Text(
                "Resonance administrator",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (!isSelf && followingKnown) {
            if (following) {
                OutlinedButton(onClick = onFollowToggle, enabled = !actionLoading) {
                    if (actionLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Unfollow")
                }
            } else {
                Button(onClick = onFollowToggle, enabled = !actionLoading) {
                    if (actionLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Follow")
                }
            }
        }
    }
}

@Composable
private fun PublicListeningStats(data: JSONObject) {
    val plays = data.optLong("total_plays", 0L)
    val minutes = data.optLong("minutes", 0L)
    val artists = data.optLong("total_artists", 0L)
    val tracks = data.optLong("total_tracks", 0L)
    val albums = data.optLong("total_albums", 0L)
    val days = data.optLong("days_active", 0L)
    val streak = data.optLong("streak_days", 0L)
    val newArtists = data.optInt("new_artists", 0)
    val average = data.optDouble("avg_daily_plays", 0.0)

    ResonanceCard(contentPadding = PaddingValues(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatCell(formatCount(plays), "Plays", Modifier.weight(1f))
            StatCell(formatMinutes(minutes), "Listening", Modifier.weight(1f))
            StatCell(formatCount(days), "Active days", Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatCell(formatCount(artists), "Artists", Modifier.weight(1f))
            StatCell(formatCount(tracks), "Tracks", Modifier.weight(1f))
            StatCell(formatCount(albums), "Albums", Modifier.weight(1f))
        }
        Text(
            "$streak-day streak · $newArtists new artists · ${String.format(Locale.getDefault(), "%.1f", average)} plays/day",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PublicTopList(title: String, items: JSONArray) {
    SectionHeader(title)
    ResonanceCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        for (index in 0 until minOf(5, items.length())) {
            val item = items.optJSONObject(index)
            val name = item?.firstText("artist", "track", "album", "name", "title")
                ?: items.optString(index).takeIf { it.isNotBlank() && it != "null" }
                ?: continue
            val plays = item?.optLong("plays", 0L) ?: 0L
            Text(
                text = if (plays > 0) "${index + 1}. $name · ${formatCount(plays)} plays"
                else "${index + 1}. $name",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun ComparisonCard(data: JSONObject) {
    val facts = remember(data.toString()) { comparisonFacts(data) }
    ResonanceCard(contentPadding = PaddingValues(16.dp)) {
        Text(
            "Shared taste",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
        )
        if (facts.isEmpty()) {
            Text(
                "The server returned no overlap details.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            facts.forEach { (label, value) ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

private fun parseSocialUsernames(response: JSONObject, section: String): List<String> {
    val nested = response.optJSONObject("data")
    val rows = sequenceOf(
        response.optJSONArray(section),
        response.optJSONArray("users"),
        response.optJSONArray("items"),
        response.optJSONArray("results"),
        nested?.optJSONArray(section),
        nested?.optJSONArray("users"),
        nested?.optJSONArray("items")
    ).firstOrNull { it != null }
        ?: throw IllegalStateException("The server returned an unexpected $section response.")

    return (0 until rows.length()).mapNotNull { index ->
        val row = rows.opt(index)
        when (row) {
            is JSONObject -> row.firstText("username", "name").takeIf(String::isNotBlank)
            is String -> row.trim().takeIf(String::isNotBlank)
            else -> null
        }
    }.distinctBy(String::lowercase)
}

private fun parseFeedItems(response: JSONObject): List<JSONObject> {
    val nested = response.optJSONObject("data")
    val items = sequenceOf(
        response.optJSONArray("items"),
        response.optJSONArray("feed"),
        response.optJSONArray("events"),
        response.optJSONArray("results"),
        nested?.optJSONArray("items"),
        nested?.optJSONArray("feed")
    ).firstOrNull { it != null }
        ?: throw IllegalStateException("The server returned an unexpected friends' feed response.")

    return (0 until items.length()).mapNotNull(items::optJSONObject)
}

private fun JSONObject.firstText(vararg keys: String): String =
    keys.firstNotNullOfOrNull { key ->
        optString(key).takeIf { it.isNotBlank() && it != "null" }
    }.orEmpty()

private fun comparisonFacts(data: JSONObject): List<Pair<String, String>> {
    val facts = mutableListOf<Pair<String, String>>()

    fun append(source: JSONObject, prefix: String, depth: Int) {
        val keys = source.keys()
        while (keys.hasNext() && facts.size < 12) {
            val key = keys.next()
            val value = source.opt(key)
            val label = listOf(prefix, key).filter(String::isNotBlank)
                .joinToString(" · ") { it.replace('_', ' ').replaceFirstChar(Char::uppercase) }
            when (value) {
                is JSONObject -> if (depth < 2) append(value, label, depth + 1)
                is JSONArray -> {
                    val names = (0 until minOf(value.length(), 4)).mapNotNull { index ->
                        val entry = value.opt(index)
                        when (entry) {
                            is JSONObject -> entry.firstText("artist", "name", "label")
                                .takeIf(String::isNotBlank)
                            is String -> entry.takeIf(String::isNotBlank)
                            else -> null
                        }
                    }
                    val summary = if (names.isNotEmpty()) names.joinToString(", ")
                    else "${value.length()} items"
                    if (value.length() > 0) facts += label to summary
                }
                is Number -> facts += label to NumberFormat.getNumberInstance(Locale.getDefault()).format(value)
                is String -> if (value.isNotBlank() && value != "null") facts += label to value
                is Boolean -> facts += label to value.toString()
            }
        }
    }

    append(data, "", 0)
    return facts
}

package app.resonance.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.resonance.MainActivity
import app.resonance.R
import app.resonance.data.ResonanceApi
import app.resonance.data.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

internal data class WidgetStatsDisplay(
    val periodKey: String,
    val periodLabel: String,
    val streakBadge: String?,
    val showStatsGrid: Boolean,
    val playsText: String,
    val listeningText: String,
    val artistsText: String,
    val topArtistLine: String?,
    val topTrackLine: String?,
    val emptyTitle: String,
    val emptySubtitle: String
)

internal object ResonanceWidgetState {
    val PERIODS = listOf("day", "week", "month", "year", "all")

    fun nextPeriod(current: String): String {
        val index = PERIODS.indexOf(current)
        return if (index < 0) "month" else PERIODS[(index + 1) % PERIODS.size]
    }

    fun periodPillLabel(period: String): String = when (period) {
        "day" -> "TODAY ▾"
        "week" -> "WEEK ▾"
        "month" -> "MONTH ▾"
        "year" -> "YEAR ▾"
        "all" -> "ALL TIME ▾"
        else -> "MONTH ▾"
    }

    fun formatCount(value: Long): String {
        val safe = value.coerceAtLeast(0L)
        return NumberFormat.getIntegerInstance(Locale.US).format(safe)
    }

    fun formatMinutes(minutes: Long): String {
        val safe = minutes.coerceAtLeast(0L)
        if (safe < 60L) return "${safe}m"
        val hours = safe / 60L
        val rem = safe % 60L
        return if (rem == 0L) "${hours}h" else "${hours}h ${rem}m"
    }

    fun resolveFromValues(
        period: String,
        username: String?,
        totalPlays: Long?,
        minutes: Long?,
        totalArtists: Long?,
        streakDays: Long?,
        topArtistName: String?,
        topArtistPlays: Long?,
        topTrackTitle: String?,
        topTrackArtist: String?
    ): WidgetStatsDisplay {
        val pill = periodPillLabel(period)

        if (username.isNullOrBlank()) {
            return WidgetStatsDisplay(
                periodKey = period,
                periodLabel = pill,
                streakBadge = null,
                showStatsGrid = false,
                playsText = "—",
                listeningText = "—",
                artistsText = "—",
                topArtistLine = null,
                topTrackLine = null,
                emptyTitle = "Sign in to Resonance",
                emptySubtitle = "Connect your account to view your listening stats"
            )
        }

        if (totalPlays == null || minutes == null || totalArtists == null) {
            return WidgetStatsDisplay(
                periodKey = period,
                periodLabel = pill,
                streakBadge = null,
                showStatsGrid = false,
                playsText = "—",
                listeningText = "—",
                artistsText = "—",
                topArtistLine = null,
                topTrackLine = null,
                emptyTitle = "Loading your stats",
                emptySubtitle = "Tap refresh or open Statistics in Resonance"
            )
        }

        val streakBadge = streakDays?.takeIf { it > 0L }?.let { "${it}d streak" }
        val artistLine = topArtistName?.trim()?.takeIf { it.isNotBlank() }?.let { name ->
            val playsSuffix = topArtistPlays?.takeIf { it > 0L }?.let { count ->
                val unit = if (count == 1L) "play" else "plays"
                " (${formatCount(count)} $unit)"
            }.orEmpty()
            "#1 Artist: $name$playsSuffix"
        }
        val trackLine = topTrackTitle?.trim()?.takeIf { it.isNotBlank() }?.let { title ->
            val artistSuffix = topTrackArtist?.trim()?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            "#1 Track: $title$artistSuffix"
        }

        return WidgetStatsDisplay(
            periodKey = period,
            periodLabel = pill,
            streakBadge = streakBadge,
            showStatsGrid = true,
            playsText = formatCount(totalPlays),
            listeningText = formatMinutes(minutes),
            artistsText = formatCount(totalArtists),
            topArtistLine = artistLine ?: "Keep listening to surface your top artist",
            topTrackLine = trackLine,
            emptyTitle = "",
            emptySubtitle = ""
        )
    }

    fun resolveFromJson(period: String, username: String?, wrapped: JSONObject?): WidgetStatsDisplay {
        if (wrapped == null) {
            return resolveFromValues(
                period = period,
                username = username,
                totalPlays = null,
                minutes = null,
                totalArtists = null,
                streakDays = null,
                topArtistName = null,
                topArtistPlays = null,
                topTrackTitle = null,
                topTrackArtist = null
            )
        }
        val topArtist = wrapped.optJSONArray("top_artists")?.optJSONObject(0)
        val topTrack = wrapped.optJSONArray("top_tracks")?.optJSONObject(0)
        return resolveFromValues(
            period = period,
            username = username,
            totalPlays = wrapped.optLong("total_plays", 0L),
            minutes = wrapped.optLong("minutes", 0L),
            totalArtists = wrapped.optLong("total_artists", 0L),
            streakDays = wrapped.optLong("streak_days", 0L),
            topArtistName = topArtist?.optString("artist")?.takeIf { it != "null" },
            topArtistPlays = topArtist?.optLong("plays", 0L),
            topTrackTitle = topTrack?.optString("track")?.takeIf { it != "null" },
            topTrackArtist = topTrack?.optString("artist")?.takeIf { it != "null" }
        )
    }
}

class ResonanceWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                val period = selectedPeriod(appContext)
                renderWidgets(appContext, appWidgetManager, appWidgetIds, period)
                if (refreshPeriodStats(appContext, period)) {
                    renderWidgets(appContext, appWidgetManager, appWidgetIds, period)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != ACTION_REFRESH && action != ACTION_CYCLE_PERIOD) return

        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val ids = manager.getAppWidgetIds(ComponentName(appContext, ResonanceWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                val period = if (action == ACTION_CYCLE_PERIOD) {
                    val next = ResonanceWidgetState.nextPeriod(selectedPeriod(appContext))
                    saveSelectedPeriod(appContext, next)
                    next
                } else {
                    selectedPeriod(appContext)
                }
                renderWidgets(appContext, manager, ids, period)
                if (refreshPeriodStats(appContext, period)) {
                    renderWidgets(appContext, manager, ids, period)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun refreshPeriodStats(context: Context, period: String): Boolean {
        val store = SecureStore(context)
        val token = store.token() ?: return false
        val username = store.username() ?: return false
        return runCatching {
            val fresh = ResonanceApi().wrapped(token, username, period)
            store.saveWrapped(username, period, fresh)
            true
        }.getOrDefault(false)
    }

    private fun renderWidgets(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        period: String
    ) {
        val store = SecureStore(context)
        val username = store.username()
        val wrapped = username?.let { account ->
            store.cachedWrapped(account, period) ?: store.cachedWrapped(account, "day")
        }
        val display = ResonanceWidgetState.resolveFromJson(
            period = period,
            username = username,
            wrapped = wrapped
        )

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cyclePeriodIntent = Intent(context, ResonanceWidgetProvider::class.java).apply {
            action = ACTION_CYCLE_PERIOD
        }
        val cyclePeriodPending = PendingIntent.getBroadcast(
            context,
            1,
            cyclePeriodIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = Intent(context, ResonanceWidgetProvider::class.java).apply {
            action = ACTION_REFRESH
        }
        val refreshPending = PendingIntent.getBroadcast(
            context,
            2,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.resonance_widget)
            views.setTextViewText(R.id.widget_period_pill, display.periodLabel)

            if (!display.streakBadge.isNullOrBlank()) {
                views.setTextViewText(R.id.widget_streak_badge, display.streakBadge)
                views.setViewVisibility(R.id.widget_streak_badge, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_streak_badge, View.GONE)
            }

            if (display.showStatsGrid) {
                views.setViewVisibility(R.id.widget_stats_group, View.VISIBLE)
                views.setViewVisibility(R.id.widget_empty_group, View.GONE)
                views.setTextViewText(R.id.widget_plays_value, display.playsText)
                views.setTextViewText(R.id.widget_time_value, display.listeningText)
                views.setTextViewText(R.id.widget_artists_value, display.artistsText)

                if (!display.topArtistLine.isNullOrBlank()) {
                    views.setTextViewText(R.id.widget_top_artist, display.topArtistLine)
                    views.setViewVisibility(R.id.widget_top_artist, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_top_artist, View.GONE)
                }

                if (!display.topTrackLine.isNullOrBlank()) {
                    views.setTextViewText(R.id.widget_top_track, display.topTrackLine)
                    views.setViewVisibility(R.id.widget_top_track, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_top_track, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_stats_group, View.GONE)
                views.setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty_title, display.emptyTitle)
                views.setTextViewText(R.id.widget_empty_subtitle, display.emptySubtitle)
            }

            views.setOnClickPendingIntent(R.id.widget_root, openPending)
            views.setOnClickPendingIntent(R.id.widget_period_pill, cyclePeriodPending)
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending)
            manager.updateAppWidget(widgetId, views)
        }
    }

    companion object {
        const val ACTION_REFRESH = "app.resonance.widget.ACTION_REFRESH"
        const val ACTION_CYCLE_PERIOD = "app.resonance.widget.ACTION_CYCLE_PERIOD"

        private const val PREFS_NAME = "resonance_stats_widget_prefs"
        private const val KEY_PERIOD = "selected_period"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun selectedPeriod(context: Context): String {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PERIOD, "month")
            return saved?.takeIf { it in ResonanceWidgetState.PERIODS } ?: "month"
        }

        private fun saveSelectedPeriod(context: Context, period: String) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PERIOD, period)
                .apply()
        }

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, ResonanceWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val intent = Intent(appContext, ResonanceWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            appContext.sendBroadcast(intent)
        }
    }
}

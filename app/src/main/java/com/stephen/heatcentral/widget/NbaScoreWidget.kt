package com.stephen.heatcentral.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.stephen.heatcentral.MainActivity
import com.stephen.heatcentral.R
import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.NbaTeam
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.ResolvedWidgetPalette
import com.stephen.heatcentral.data.WidgetDisplayState
import com.stephen.heatcentral.data.WidgetThemeResolver
import com.stephen.heatcentral.data.formatConferencePlace
import com.stephen.heatcentral.data.formatMatchTeamRecord
import java.time.Instant

class NbaScoreWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NbaScoreWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        NbaWidgetSyncWorker.schedulePeriodicSync(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        NbaWidgetSyncWorker.schedulePeriodicSync(context)
        NbaWidgetSyncWorker.enqueueImmediateSync(context, forceRefresh = true)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        NbaWidgetSyncWorker.cancelAllSyncWork(context)
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        NbaWidgetSyncWorker.enqueueImmediateSync(context, forceRefresh = true)
    }
}

class NbaScoreWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallbackTeam = WidgetPreferences.getSelectedTeam(context)
        val fallbackStyle = WidgetPreferences.getStyleConfig(context)

        val initialPrefs = runCatching {
            getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        }.getOrNull()

        val initialState = initialPrefs?.let { WidgetPreferences.readDisplayState(it, fallbackTeam) }
            ?: WidgetDisplayState.Loading(fallbackTeam)
        val initialStyle = initialPrefs?.let { WidgetPreferences.readStyleConfig(it, fallbackStyle) }
            ?: fallbackStyle

        val initialPalette = WidgetThemeResolver.resolve(
            preset = initialStyle.themePreset,
            team = initialState.team,
            intensity = initialStyle.glassIntensity,
        )

        val widgetSizes = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetSizes(id)
        }.getOrDefault(emptyList())
        val liveDistinctBitmaps = maxOf(1, widgetSizes.size)
        val totalCapBytes = calculateWidgetMemoryCapBytes(context)

        // Decode shared glassmorphism background and team logos ONCE before provideContent so
        // RemoteViews deduplicates them across all non-live sizes.
        val sharedGlassBg = GlassBackgroundRenderer.renderBackground(
            context = context,
            palette = initialPalette,
            maxWidthDp = 340,
            maxHeightDp = 210,
            distinctImageCount = DISTINCT_BITMAP_COUNT,
        )

        val logoBitmaps = loadLogosForState(context, initialState)

        provideContent {
            val prefs = currentState<Preferences>()
            // Read KEY_REVISION so Glance reliably recomposes on every background update.
            val revision = prefs[WidgetPreferences.KEY_REVISION] ?: 0
            val state = WidgetPreferences.readDisplayState(prefs, fallbackTeam)
            val styleConfig = WidgetPreferences.readStyleConfig(prefs, fallbackStyle)
            val palette = WidgetThemeResolver.resolveForWidget(
                preset = styleConfig.themePreset,
                team = state.team,
                intensity = styleConfig.glassIntensity,
            )
            val size = LocalSize.current
            GlanceTheme {
                when (state) {
                    is WidgetDisplayState.LiveGame -> {
                        val liveKey = remember(revision, state, size) {
                            buildScoreboardCacheKey(
                                prefix = "live",
                                revision = revision,
                                game = state.game,
                                isWin = null,
                                scorer = state.bestPerformer,
                                nextGame = state.nextGame,
                                size = size,
                            )
                        }
                        val scoreboardBitmap = remember(liveKey) {
                            val (awayLogo, homeLogo) = resolveMatchLogos(context, logoBitmaps, state.game)
                            BitmapScoreboard.renderLiveScoreboard(
                                context = context,
                                game = state.game,
                                selectedTeamId = state.team.id,
                                bestPerformer = state.bestPerformer,
                                nextGame = state.nextGame,
                                awayLogo = awayLogo,
                                homeLogo = homeLogo,
                                widthDp = size.width.value,
                                heightDp = size.height.value,
                                maxBytesCap = totalCapBytes / liveDistinctBitmaps,
                            )
                        }
                        ScoreboardBitmapWidgetCard(
                            scoreboardBitmap = scoreboardBitmap,
                            contentDescription = "${state.game.awayAbbreviation} ${state.game.awayScore} at ${state.game.homeAbbreviation} ${state.game.homeScore}, ${PhtScheduleFormatter.formatLiveClockCompact(state.game)}",
                            size = size,
                        )
                    }

                    is WidgetDisplayState.RecentFinalGame -> {
                        val finalKey = remember(revision, state, size) {
                            buildScoreboardCacheKey(
                                prefix = "final",
                                revision = revision,
                                game = state.game,
                                isWin = state.isWin,
                                scorer = state.bestPerformer,
                                nextGame = state.nextGame,
                                size = size,
                            )
                        }
                        val scoreboardBitmap = remember(finalKey) {
                            val (awayLogo, homeLogo) = resolveMatchLogos(context, logoBitmaps, state.game)
                            BitmapScoreboard.renderFinalScoreboard(
                                context = context,
                                game = state.game,
                                selectedTeamId = state.team.id,
                                isWin = state.isWin,
                                bestPerformer = state.bestPerformer,
                                nextGame = state.nextGame,
                                awayLogo = awayLogo,
                                homeLogo = homeLogo,
                                widthDp = size.width.value,
                                heightDp = size.height.value,
                                maxBytesCap = totalCapBytes / liveDistinctBitmaps,
                            )
                        }
                        ScoreboardBitmapWidgetCard(
                            scoreboardBitmap = scoreboardBitmap,
                            contentDescription = "Final: ${state.game.awayAbbreviation} ${state.game.awayScore} at ${state.game.homeAbbreviation} ${state.game.homeScore}",
                            size = size,
                        )
                    }

                    is WidgetDisplayState.NextScheduledGame -> {
                        val now = Instant.now()
                        val currentMinute = now.epochSecond / 60L
                        val nextKey = remember(revision, state.game, currentMinute, size) {
                            buildString {
                                append("next|").append(revision).append('|')
                                append(state.game.id).append('|')
                                append(state.game.startTime.toEpochMilli()).append('|')
                                append(state.game.awayRecord).append('|').append(state.game.homeRecord).append('|')
                                append(state.game.awayConferencePlace).append('|').append(state.game.homeConferencePlace).append('|')
                                append(state.game.venue).append('|')
                                append(currentMinute).append('|')
                                append(size.width.value.toInt()).append('x').append(size.height.value.toInt())
                            }
                        }
                        val nextBitmap = remember(nextKey) {
                            val (awayLogo, homeLogo) = resolveMatchLogos(context, logoBitmaps, state.game)
                            BitmapScoreboard.renderNextGameScoreboard(
                                context = context,
                                game = state.game,
                                now = now,
                                awayLogo = awayLogo,
                                homeLogo = homeLogo,
                                widthDp = size.width.value,
                                heightDp = size.height.value,
                                maxBytesCap = totalCapBytes / liveDistinctBitmaps,
                            )
                        }
                        ScoreboardBitmapWidgetCard(
                            scoreboardBitmap = nextBitmap,
                            contentDescription = "Next game: ${state.game.awayName} at ${state.game.homeName}, ${PhtScheduleFormatter.formatGameTimePht(state.game.startTime, now)}",
                            size = size,
                        )
                    }

                    else -> {
                        WidgetCard(
                            state = state,
                            palette = palette,
                            glassBg = sharedGlassBg,
                            logos = logoBitmaps,
                            size = size,
                        )
                    }
                }
            }
        }
    }

    private fun resolveMatchLogos(
        context: Context,
        preloaded: Map<String, Bitmap>,
        game: NbaGame,
    ): Pair<Bitmap?, Bitmap?> {
        val awayLogo = preloaded[game.awayTeamId]
            ?: TeamLogoCache.getCachedLogoSync(
                context = context,
                teamId = game.awayTeamId,
                targetSizeDp = LOGO_TARGET_DP,
                distinctImageCount = DISTINCT_BITMAP_COUNT,
            )
        val homeLogo = preloaded[game.homeTeamId]
            ?: TeamLogoCache.getCachedLogoSync(
                context = context,
                teamId = game.homeTeamId,
                targetSizeDp = LOGO_TARGET_DP,
                distinctImageCount = DISTINCT_BITMAP_COUNT,
            )
        return awayLogo to homeLogo
    }

    private fun buildScoreboardCacheKey(
        prefix: String,
        revision: Int,
        game: NbaGame,
        isWin: Boolean?,
        scorer: BestPerformer?,
        nextGame: NbaGame?,
        size: DpSize,
    ): String = buildString {
        append(prefix).append('|').append(revision).append('|')
        append(game.id).append('|')
        append(game.awayScore).append('-').append(game.homeScore).append('|')
        append(game.statusText).append('|')
        append(game.period).append('|')
        append(game.displayClock).append('|')
        append(isWin).append('|')
        append(game.awayQuarterScores.joinToString(",")).append('|')
        append(game.homeQuarterScores.joinToString(",")).append('|')
        append(game.awayRecord).append('|').append(game.homeRecord).append('|')
        append(game.awayConferencePlace).append('|').append(game.homeConferencePlace).append('|')
        append(scorer?.let { "${it.shortName}:${it.points}:${it.rebounds}:${it.assists}" }.orEmpty()).append('|')
        append(nextGame?.id.orEmpty()).append('|')
        append(size.width.value.toInt()).append('x').append(size.height.value.toInt())
    }

    private suspend fun loadLogosForState(
        context: Context,
        state: WidgetDisplayState,
    ): Map<String, Bitmap> {
        val pairs = when (state) {
            is WidgetDisplayState.LiveGame -> listOf(
                state.game.homeTeamId to state.game.homeLogoUrl,
                state.game.awayTeamId to state.game.awayLogoUrl,
            )

            is WidgetDisplayState.RecentFinalGame -> listOf(
                state.game.homeTeamId to state.game.homeLogoUrl,
                state.game.awayTeamId to state.game.awayLogoUrl,
            )

            is WidgetDisplayState.NextScheduledGame -> listOf(
                state.game.homeTeamId to state.game.homeLogoUrl,
                state.game.awayTeamId to state.game.awayLogoUrl,
            )

            is WidgetDisplayState.PostponedGame -> listOf(
                state.game.homeTeamId to state.game.homeLogoUrl,
                state.game.awayTeamId to state.game.awayLogoUrl,
            )

            else -> listOf(state.team.id to state.team.logoUrl)
        }

        val map = LinkedHashMap<String, Bitmap>()
        for ((teamId, url) in pairs.distinctBy { it.first }) {
            val bmp = TeamLogoCache.loadLogoBitmap(
                context = context,
                teamId = teamId,
                logoUrl = url,
                targetSizeDp = LOGO_TARGET_DP,
                distinctImageCount = DISTINCT_BITMAP_COUNT,
                allowNetworkDownload = true,
            )
            if (bmp != null) {
                map[teamId] = bmp
            }
        }
        return map
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable,
    ) {
        val fallback = RemoteViews(context.packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "COURTSIDE: Tap to open widget")
        }
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
    }

    companion object {
        private const val DISTINCT_BITMAP_COUNT = 3 // 1 shared glass background + 2 team logos
        private const val LOGO_TARGET_DP = 64
    }
}

@Composable
private fun ScoreboardBitmapWidgetCard(
    scoreboardBitmap: Bitmap,
    contentDescription: String,
    size: DpSize,
) {
    val wDp = size.width.value.coerceAtLeast(160f)
    val hDp = size.height.value.coerceAtLeast(100f)
    val btnSizeDp = BitmapScoreboardMetrics.refreshButtonSizeDp(wDp, hDp)
    val endPadDp = BitmapScoreboardMetrics.refreshButtonEndPaddingDp(wDp, hDp)
    val topPadDp = BitmapScoreboardMetrics.refreshButtonTopPaddingDp(wDp, hDp)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .widgetCornerRadius(),
    ) {
        Image(
            provider = ImageProvider(scoreboardBitmap),
            contentDescription = contentDescription,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier
                .fillMaxSize()
                .widgetCornerRadius()
                .clickable(actionStartActivity<MainActivity>()),
        )

        // Native Glance refresh button overlay aligned above the home team logo.
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(top = topPadDp.dp, end = endPadDp.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(btnSizeDp.dp)
                    .cornerRadius((btnSizeDp / 2f).dp)
                    .background(ColorProvider(day = Color(0x802C2C2C), night = Color(0x802C2C2C)))
                    .clickable(actionRunCallback<RefreshWidgetAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "Refresh score",
                    colorFilter = ColorFilter.tint(solidColor(0xFFEAEAEAL)),
                    modifier = GlanceModifier.size((btnSizeDp * 0.56f).dp),
                )
            }
        }
    }
}

private fun solidColor(argb: Long) = ColorProvider(day = Color(argb), night = Color(argb))

private fun parseColorHex(hex: String, fallback: Long): Color {
    return Color(WidgetThemeResolver.parseHexArgb(hex, fallback))
}

private fun GlanceModifier.widgetCornerRadius(): GlanceModifier {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        this.cornerRadius(22.dp)
    }
}

@Composable
private fun WidgetCard(
    state: WidgetDisplayState,
    palette: ResolvedWidgetPalette,
    glassBg: Bitmap,
    logos: Map<String, Bitmap>,
    size: DpSize,
) {
    val isCompact = size.width < 245.dp
    val isTall = size.height >= 175.dp

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .widgetCornerRadius()
            .background(solidColor(palette.backgroundStart))
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        // Shared glassmorphism gradient & soft bokeh background bitmap
        Image(
            provider = ImageProvider(glassBg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = GlanceModifier.fillMaxSize(),
        )

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(
                    horizontal = if (isCompact) 10.dp else 14.dp,
                    vertical = if (isTall) 11.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderRow(state = state, palette = palette, isCompact = isCompact)

            Spacer(modifier = GlanceModifier.height(if (isTall) 8.dp else 5.dp))

            when (state) {
                is WidgetDisplayState.LiveGame -> {
                    LiveScoreBody(
                        team = state.team,
                        game = state.game,
                        updatedAt = state.updatedAt,
                        palette = palette,
                        logos = logos,
                        isCompact = isCompact,
                        isTall = isTall,
                    )
                }

                is WidgetDisplayState.RecentFinalGame -> {
                    RecentFinalBody(
                        state = state,
                        palette = palette,
                        logos = logos,
                        isCompact = isCompact,
                        isTall = isTall,
                    )
                }

                is WidgetDisplayState.NextScheduledGame -> {
                    NextGameBody(
                        team = state.team,
                        game = state.game,
                        updatedAt = state.updatedAt,
                        palette = palette,
                        logos = logos,
                        isCompact = isCompact,
                        isTall = isTall,
                    )
                }

                is WidgetDisplayState.PostponedGame -> {
                    PostponedBody(
                        state = state,
                        palette = palette,
                        logos = logos,
                        isCompact = isCompact,
                    )
                }

                is WidgetDisplayState.NoUpcomingGame -> {
                    StatusMessageBody(
                        team = state.team,
                        teamLogo = logos[state.team.id],
                        palette = palette,
                        headline = "No Upcoming Game",
                        subtitle = "No upcoming game at the selected cutoff",
                        footer = "Updated ${PhtScheduleFormatter.formatUpdatedAtPht(state.updatedAt)}",
                    )
                }

                is WidgetDisplayState.Error -> {
                    StatusMessageBody(
                        team = state.team,
                        teamLogo = logos[state.team.id],
                        palette = palette,
                        headline = "Sync Unavailable",
                        subtitle = state.message,
                        footer = "Tap refresh to try again",
                    )
                }

                is WidgetDisplayState.Loading -> {
                    StatusMessageBody(
                        team = state.team,
                        teamLogo = logos[state.team.id],
                        palette = palette,
                        headline = state.team.fullName,
                        subtitle = "Loading scores & team logos…",
                        footer = "Auto-updates when live",
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderRow(
    state: WidgetDisplayState,
    palette: ResolvedWidgetPalette,
    isCompact: Boolean,
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (state) {
            is WidgetDisplayState.LiveGame -> {
                val statusLabel = PhtScheduleFormatter.formatLiveStatus(state.game)
                StatusPill(
                    text = if (isCompact) "● $statusLabel" else "● LIVE  •  $statusLabel",
                    bgColor = palette.liveBadgeBg,
                    textColor = palette.liveBadgeText,
                )
            }

            is WidgetDisplayState.RecentFinalGame -> {
                StatusPill(
                    text = PhtScheduleFormatter.formatFinalLabel(state.game),
                    bgColor = palette.glassSurfaceStrong,
                    textColor = palette.textPrimary,
                )
                if (state.isWin != null) {
                    Spacer(modifier = GlanceModifier.width(5.dp))
                    StatusPill(
                        text = if (state.isWin) "WIN" else "LOSS",
                        bgColor = if (state.isWin) palette.winBadgeBg else palette.lossBadgeBg,
                        textColor = if (state.isWin) palette.winBadgeText else palette.lossBadgeText,
                    )
                }
            }

            is WidgetDisplayState.NextScheduledGame -> {
                StatusPill(
                    text = if (isCompact) "NEXT" else "NEXT GAME",
                    bgColor = palette.nextBadgeBg,
                    textColor = palette.nextBadgeText,
                )
            }

            is WidgetDisplayState.PostponedGame -> {
                StatusPill(
                    text = "POSTPONED",
                    bgColor = palette.postponedBadgeBg,
                    textColor = palette.postponedBadgeText,
                )
            }

            is WidgetDisplayState.NoUpcomingGame -> {
                StatusPill(
                    text = state.team.abbreviation,
                    bgColor = palette.glassSurfaceStrong,
                    textColor = palette.textSecondary,
                )
            }

            is WidgetDisplayState.Error -> {
                StatusPill(
                    text = "OFFLINE",
                    bgColor = palette.postponedBadgeBg,
                    textColor = palette.postponedBadgeText,
                )
            }

            is WidgetDisplayState.Loading -> {
                StatusPill(
                    text = state.team.abbreviation,
                    bgColor = palette.glassSurfaceStrong,
                    textColor = palette.textSecondary,
                )
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())

        Box(
            modifier = GlanceModifier
                .size(26.dp)
                .cornerRadius(13.dp)
                .background(solidColor(palette.glassSurfaceStrong))
                .clickable(actionRunCallback<RefreshWidgetAction>()),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_refresh),
                contentDescription = "Refresh score",
                colorFilter = ColorFilter.tint(solidColor(palette.textPrimary)),
                modifier = GlanceModifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    bgColor: Long,
    textColor: Long,
) {
    Box(
        modifier = GlanceModifier
            .cornerRadius(8.dp)
            .background(solidColor(bgColor))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = solidColor(textColor),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun LiveScoreBody(
    team: NbaTeam,
    game: NbaGame,
    updatedAt: Instant,
    palette: ResolvedWidgetPalette,
    logos: Map<String, Bitmap>,
    isCompact: Boolean,
    isTall: Boolean,
) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        QuarterScoreTable(
            game = game,
            selectedTeamId = team.id,
            logos = logos,
            palette = palette,
            isCompact = isCompact,
        )

        if (isTall) {
            Spacer(modifier = GlanceModifier.height(7.dp))
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(9.dp)
                    .background(solidColor(palette.glassSurface))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                val meta = buildString {
                    if (!isCompact && game.broadcast.isNotBlank()) {
                        append(game.broadcast)
                        append("  •  ")
                    }
                    append("Auto-sync  •  ")
                    append(PhtScheduleFormatter.formatUpdatedAtPht(updatedAt))
                }
                Text(
                    text = meta,
                    style = TextStyle(
                        color = solidColor(palette.textSecondary),
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QuarterScoreTable(
    game: NbaGame,
    selectedTeamId: String,
    logos: Map<String, Bitmap>,
    palette: ResolvedWidgetPalette,
    isCompact: Boolean,
) {
    val quarterCount = maxOf(4, game.homeQuarterScores.size, game.awayQuarterScores.size)
    val teamColumnWidth = if (isCompact) 62.dp else 92.dp
    val totalColumnWidth = if (isCompact) 25.dp else 34.dp

    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .cornerRadius(10.dp)
            .background(solidColor(palette.glassSurface))
            .padding(horizontal = 5.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "TEAM",
                style = TextStyle(
                    color = solidColor(palette.textMuted),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = GlanceModifier.width(teamColumnWidth),
                maxLines = 1,
            )
            repeat(quarterCount) { index ->
                Text(
                    text = if (index < 4) "${index + 1}" else "OT${index - 3}",
                    style = TextStyle(
                        color = solidColor(palette.textMuted),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                )
            }
            Text(
                text = "T",
                style = TextStyle(
                    color = solidColor(palette.textMuted),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                ),
                modifier = GlanceModifier.width(totalColumnWidth),
                maxLines = 1,
            )
        }

        QuarterScoreTeamRow(
            abbreviation = game.awayAbbreviation,
            name = game.awayName,
            record = formatMatchTeamRecord(game.awayRecord),
            conferencePlace = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
            quarterScores = game.awayQuarterScores,
            total = game.awayScore,
            colorHex = game.awayColorHex,
            logo = logos[game.awayTeamId],
            selected = game.awayTeamId == selectedTeamId,
            quarterCount = quarterCount,
            teamColumnWidth = teamColumnWidth,
            totalColumnWidth = totalColumnWidth,
            palette = palette,
            isCompact = isCompact,
        )
        QuarterScoreTeamRow(
            abbreviation = game.homeAbbreviation,
            name = game.homeName,
            record = formatMatchTeamRecord(game.homeRecord),
            conferencePlace = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
            quarterScores = game.homeQuarterScores,
            total = game.homeScore,
            colorHex = game.homeColorHex,
            logo = logos[game.homeTeamId],
            selected = game.homeTeamId == selectedTeamId,
            quarterCount = quarterCount,
            teamColumnWidth = teamColumnWidth,
            totalColumnWidth = totalColumnWidth,
            palette = palette,
            isCompact = isCompact,
        )
    }
}

@Composable
private fun QuarterScoreTeamRow(
    abbreviation: String,
    name: String,
    record: String,
    conferencePlace: String,
    quarterScores: List<String>,
    total: String,
    colorHex: String,
    logo: Bitmap?,
    selected: Boolean,
    quarterCount: Int,
    teamColumnWidth: Dp,
    totalColumnWidth: Dp,
    palette: ResolvedWidgetPalette,
    isCompact: Boolean,
) {
    val totalValue = total.toIntOrNull()
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.width(teamColumnWidth)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamLogoView(
                    abbreviation = abbreviation,
                    colorHex = colorHex,
                    logo = logo,
                    sizeDp = if (isCompact) 18 else 22,
                    palette = palette,
                )
                Spacer(modifier = GlanceModifier.width(4.dp))
                Text(
                    text = if (isCompact) abbreviation else name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(
                        color = solidColor(if (selected) palette.textPrimary else palette.textSecondary),
                        fontSize = if (isCompact) 9.sp else 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
            Text(
                text = record,
                style = TextStyle(color = solidColor(palette.textMuted), fontSize = 7.sp),
                maxLines = 1,
            )
            Text(
                text = conferencePlace,
                style = TextStyle(color = solidColor(palette.textMuted), fontSize = 7.sp),
                maxLines = 1,
            )
        }
        repeat(quarterCount) { index ->
            val quarterScore = quarterScores.getOrNull(index).orEmpty().ifBlank { "-" }
            Text(
                text = quarterScore,
                style = TextStyle(
                    color = solidColor(palette.textSecondary),
                    fontSize = 8.sp,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1,
            )
        }
        Text(
            text = total.ifBlank { "-" },
            style = TextStyle(
                color = solidColor(if (totalValue != null) palette.textPrimary else palette.textMuted),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            ),
            modifier = GlanceModifier.width(totalColumnWidth),
            maxLines = 1,
        )
    }
}

@Composable
private fun RecentFinalBody(
    state: WidgetDisplayState.RecentFinalGame,
    palette: ResolvedWidgetPalette,
    logos: Map<String, Bitmap>,
    isCompact: Boolean,
    isTall: Boolean,
) {
    val game = state.game
    val awayNum = game.awayScore.toIntOrNull()
    val homeNum = game.homeScore.toIntOrNull()
    val awayWon = awayNum != null && homeNum != null && awayNum > homeNum
    val homeWon = awayNum != null && homeNum != null && homeNum > awayNum

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        // Compact frosted scoreboard strip with official team logos & final scores
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(solidColor(palette.glassSurface))
                .padding(horizontal = if (isCompact) 8.dp else 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Away team
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = GlanceModifier.defaultWeight(),
            ) {
                TeamLogoView(
                    abbreviation = game.awayAbbreviation,
                    colorHex = game.awayColorHex,
                    logo = logos[game.awayTeamId],
                    sizeDp = if (isCompact) 26 else 30,
                    palette = palette,
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isCompact) game.awayAbbreviation else game.awayName,
                        style = TextStyle(
                            color = solidColor(if (game.awayTeamId == state.team.id) palette.textPrimary else palette.textSecondary),
                            fontSize = if (isCompact) 10.sp else 12.sp,
                            fontWeight = if (awayWon) FontWeight.Bold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = formatMatchTeamRecord(game.awayRecord),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp),
                        maxLines = 1,
                    )
                    Text(
                        text = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp),
                        maxLines = 1,
                    )
                    Text(
                        text = game.awayScore.ifBlank { "-" },
                        style = TextStyle(
                            color = solidColor(if (awayWon) palette.accentHighlight else palette.textPrimary),
                            fontSize = if (isCompact) 17.sp else 20.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }

            Text(
                text = "–",
                style = TextStyle(
                    color = solidColor(palette.textMuted),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.padding(horizontal = 4.dp),
            )

            // Home team
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.End,
                modifier = GlanceModifier.defaultWeight(),
            ) {
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = if (isCompact) game.homeAbbreviation else game.homeName,
                        style = TextStyle(
                            color = solidColor(if (game.homeTeamId == state.team.id) palette.textPrimary else palette.textSecondary),
                            fontSize = if (isCompact) 10.sp else 12.sp,
                            fontWeight = if (homeWon) FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.End,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = formatMatchTeamRecord(game.homeRecord),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp, textAlign = TextAlign.End),
                        maxLines = 1,
                    )
                    Text(
                        text = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp, textAlign = TextAlign.End),
                        maxLines = 1,
                    )
                    Text(
                        text = game.homeScore.ifBlank { "-" },
                        style = TextStyle(
                            color = solidColor(if (homeWon) palette.accentHighlight else palette.textPrimary),
                            fontSize = if (isCompact) 17.sp else 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(modifier = GlanceModifier.width(6.dp))
                TeamLogoView(
                    abbreviation = game.homeAbbreviation,
                    colorHex = game.homeColorHex,
                    logo = logos[game.homeTeamId],
                    sizeDp = if (isCompact) 26 else 30,
                    palette = palette,
                )
            }
        }

        val quarterSummary = game.quarterScoresSummary()
        if (quarterSummary != null) {
            QuarterScoresLine(summary = quarterSummary, palette = palette)
        }

        // Dedicated Best Performer highlight card
        val performer = state.bestPerformer
        if (performer != null && (isTall || (state.nextGame == null && quarterSummary == null))) {
            Spacer(modifier = GlanceModifier.height(if (isTall) 7.dp else 5.dp))
            BestPerformerGlassSection(
                performer = performer,
                palette = palette,
                isCompact = isCompact,
                isTall = isTall,
            )
        }

        // Next scheduled game after the selected cutoff.
        val next = state.nextGame
        if (next != null) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            val now = Instant.now()
            val prefix = next.opponentPrefix(state.team.id)
            val opp = next.opponentAbbreviation(state.team.id)
            val whenText = PhtScheduleFormatter.formatGameTimePht(next.startTime, now)
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(8.dp)
                    .background(solidColor(palette.nextBadgeBg))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "NEXT $prefix $opp  •  $whenText",
                    style = TextStyle(
                        color = solidColor(palette.nextBadgeText),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QuarterScoresLine(
    summary: String,
    palette: ResolvedWidgetPalette,
) {
    Text(
        text = summary,
        style = TextStyle(
            color = solidColor(palette.textSecondary),
            fontSize = 8.sp,
            textAlign = TextAlign.Center,
        ),
        maxLines = 1,
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
    )
}

private fun NbaGame.quarterScoresSummary(): String? {
    val quarterCount = maxOf(awayQuarterScores.size, homeQuarterScores.size)
    if (quarterCount == 0) return null

    val scores = (0 until quarterCount).mapNotNull { index ->
        val away = awayQuarterScores.getOrNull(index).orEmpty()
        val home = homeQuarterScores.getOrNull(index).orEmpty()
        if (away.isBlank() && home.isBlank()) {
            null
        } else {
            val quarter = if (index < 4) "Q${index + 1}" else "OT${index - 3}"
            "$quarter ${away.ifBlank { "-" }}-${home.ifBlank { "-" }}"
        }
    }
    return scores.takeIf { it.isNotEmpty() }?.let {
        "${awayAbbreviation}/${homeAbbreviation}  ${it.joinToString(" • ")}"
    }
}

@Composable
private fun BestPerformerGlassSection(
    performer: BestPerformer,
    palette: ResolvedWidgetPalette,
    isCompact: Boolean,
    isTall: Boolean,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .cornerRadius(11.dp)
            .background(solidColor(palette.glassSurfaceStrong))
            .padding(horizontal = 9.dp, vertical = if (isTall) 7.dp else 5.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "★ ${if (isCompact) performer.shortName else performer.name}",
                style = TextStyle(
                    color = solidColor(palette.textPrimary),
                    fontSize = if (isCompact) 11.sp else 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(
                text = performer.teamAbbreviation,
                style = TextStyle(
                    color = solidColor(palette.accentHighlight),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
        }

        Spacer(modifier = GlanceModifier.height(3.dp))

        val extras = performer.notableExtras(maxCount = if (isCompact) 1 else 2)
        val statLine = buildString {
            append("${performer.points} PTS  •  ${performer.rebounds} REB  •  ${performer.assists} AST")
            if (isTall && extras.isNotEmpty()) {
                append("  •  ")
                append(extras.joinToString("  •  "))
            }
        }
        Text(
            text = statLine,
            style = TextStyle(
                color = solidColor(palette.textSecondary),
                fontSize = if (isCompact) 10.sp else 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun NextGameBody(
    team: NbaTeam,
    game: NbaGame,
    updatedAt: Instant,
    palette: ResolvedWidgetPalette,
    logos: Map<String, Bitmap>,
    isCompact: Boolean,
    isTall: Boolean,
) {
    val now = Instant.now()
    val dateShort = PhtScheduleFormatter.formatGameDateShortPht(game.startTime, now)
    val timeOnly = PhtScheduleFormatter.formatTimeOnlyPht(game.startTime)
    val countdown = PhtScheduleFormatter.formatCountdown(game.startTime, now)

    Column(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = GlanceModifier.defaultWeight(),
            ) {
                TeamLogoView(
                    abbreviation = game.awayAbbreviation,
                    colorHex = game.awayColorHex,
                    logo = logos[game.awayTeamId],
                    sizeDp = if (isCompact) 32 else 40,
                    palette = palette,
                )
                Spacer(modifier = GlanceModifier.width(5.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = if (isCompact) game.awayAbbreviation else game.awayName,
                        style = TextStyle(
                            color = solidColor(
                                if (game.awayTeamId == team.id) palette.textPrimary else palette.textSecondary
                            ),
                            fontSize = if (isCompact) 9.sp else 13.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = formatMatchTeamRecord(game.awayRecord),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 7.sp),
                        maxLines = 1,
                    )
                    Text(
                        text = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 7.sp),
                        maxLines = 1,
                    )
                }
            }

            Text(
                text = "@",
                style = TextStyle(
                    color = solidColor(palette.textMuted),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.padding(horizontal = 6.dp),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.End,
                modifier = GlanceModifier.defaultWeight(),
            ) {
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = if (isCompact) game.homeAbbreviation else game.homeName,
                        style = TextStyle(
                            color = solidColor(
                                if (game.homeTeamId == team.id) palette.textPrimary else palette.textSecondary
                            ),
                            fontSize = if (isCompact) 9.sp else 13.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = formatMatchTeamRecord(game.homeRecord),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 7.sp, textAlign = TextAlign.End),
                        maxLines = 1,
                    )
                    Text(
                        text = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
                        style = TextStyle(color = solidColor(palette.textMuted), fontSize = 7.sp, textAlign = TextAlign.End),
                        maxLines = 1,
                    )
                }
                Spacer(modifier = GlanceModifier.width(5.dp))
                TeamLogoView(
                    abbreviation = game.homeAbbreviation,
                    colorHex = game.homeColorHex,
                    logo = logos[game.homeTeamId],
                    sizeDp = if (isCompact) 32 else 40,
                    palette = palette,
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(if (isTall) 12.dp else 7.dp))

        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(solidColor(palette.glassSurfaceStrong))
                .padding(horizontal = 10.dp, vertical = if (isTall) 9.dp else 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$dateShort • $timeOnly",
                    style = TextStyle(
                        color = solidColor(palette.textPrimary),
                        fontSize = if (isCompact) 12.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                )
                Spacer(modifier = GlanceModifier.height(2.dp))
                val sub = if (isTall && game.venue.isNotBlank()) {
                    "$countdown  •  ${game.venue}"
                } else {
                    "$countdown  •  Upd. ${PhtScheduleFormatter.formatUpdatedAtPht(updatedAt)}"
                }
                Text(
                    text = sub,
                    style = TextStyle(
                        color = solidColor(palette.accentHighlight),
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PostponedBody(
    state: WidgetDisplayState.PostponedGame,
    palette: ResolvedWidgetPalette,
    logos: Map<String, Bitmap>,
    isCompact: Boolean,
) {
    val game = state.game
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .cornerRadius(12.dp)
                .background(solidColor(palette.glassSurface))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TeamLogoView(
                abbreviation = game.awayAbbreviation,
                colorHex = game.awayColorHex,
                logo = logos[game.awayTeamId],
                sizeDp = 30,
                palette = palette,
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = game.awayName,
                    style = TextStyle(color = solidColor(palette.textPrimary), fontSize = if (isCompact) 9.sp else 11.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Text(
                    text = formatMatchTeamRecord(game.awayRecord),
                    style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp),
                    maxLines = 1,
                )
                Text(
                    text = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
                    style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp),
                    maxLines = 1,
                )
                Text(
                    text = game.homeName,
                    style = TextStyle(color = solidColor(palette.textSecondary), fontSize = if (isCompact) 9.sp else 11.sp),
                    maxLines = 1,
                )
                Text(
                    text = formatMatchTeamRecord(game.homeRecord),
                    style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp),
                    maxLines = 1,
                )
                Text(
                    text = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
                    style = TextStyle(color = solidColor(palette.textMuted), fontSize = 8.sp),
                    maxLines = 1,
                )
                Text(
                    text = game.statusText.ifBlank { "Matchup postponed" },
                    style = TextStyle(
                        color = solidColor(palette.postponedBadgeText),
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }
            TeamLogoView(
                abbreviation = game.homeAbbreviation,
                colorHex = game.homeColorHex,
                logo = logos[game.homeTeamId],
                sizeDp = 30,
                palette = palette,
            )
        }

        val next = state.nextGame
        if (next != null) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            val now = Instant.now()
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(8.dp)
                    .background(solidColor(palette.nextBadgeBg))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "NEXT ${next.opponentPrefix(state.team.id)} ${next.opponentAbbreviation(state.team.id)} • ${PhtScheduleFormatter.formatGameTimePht(next.startTime, now)}",
                    style = TextStyle(
                        color = solidColor(palette.nextBadgeText),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatusMessageBody(
    team: NbaTeam,
    teamLogo: Bitmap?,
    palette: ResolvedWidgetPalette,
    headline: String,
    subtitle: String,
    footer: String,
) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .cornerRadius(12.dp)
            .background(solidColor(palette.glassSurface))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TeamLogoView(
            abbreviation = team.abbreviation,
            colorHex = team.primaryColorHex,
            logo = teamLogo,
            sizeDp = 40,
            palette = palette,
        )
        Spacer(modifier = GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = headline,
                style = TextStyle(
                    color = solidColor(palette.textPrimary),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = subtitle,
                style = TextStyle(
                    color = solidColor(palette.textSecondary),
                    fontSize = 11.sp,
                ),
                maxLines = 2,
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = footer,
                style = TextStyle(
                    color = solidColor(palette.accentHighlight),
                    fontSize = 10.sp,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TeamLogoView(
    abbreviation: String,
    colorHex: String,
    logo: Bitmap?,
    sizeDp: Int,
    palette: ResolvedWidgetPalette,
) {
    if (logo != null) {
        Box(
            modifier = GlanceModifier
                .size(sizeDp.dp)
                .cornerRadius((sizeDp / 4).dp)
                .background(solidColor(palette.glassSurfaceStrong))
                .padding(3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(logo),
                contentDescription = "$abbreviation logo",
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
    } else {
        val bg = parseColorHex(colorHex, palette.primaryColor)
        Box(
            modifier = GlanceModifier
                .size(sizeDp.dp)
                .cornerRadius((sizeDp / 4).dp)
                .background(ColorProvider(day = bg, night = bg)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = abbreviation,
                style = TextStyle(
                    color = solidColor(palette.textPrimary),
                    fontSize = if (sizeDp >= 34) 11.sp else 9.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
        }
    }
}

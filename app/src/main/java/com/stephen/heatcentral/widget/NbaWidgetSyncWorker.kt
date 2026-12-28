package com.stephen.heatcentral.widget

import android.content.Context
import android.os.PowerManager
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.NbaApiClient
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.WidgetDisplayState
import com.stephen.heatcentral.notifications.NbaNotificationManager
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

class NbaWidgetSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val forceRefresh = inputData.getBoolean(KEY_FORCE_REFRESH, false)
        val isDailyCutoffWork = inputData.getBoolean(KEY_DAILY_CUTOFF_WORK, false)
        val isLivePollWork = inputData.getBoolean(KEY_LIVE_POLL_WORK, false)
        val isTipOffWakeWork = inputData.getBoolean(KEY_TIPOFF_WAKE_WORK, false)
        val isCountdownRedrawWork = inputData.getBoolean(KEY_COUNTDOWN_REDRAW_WORK, false)
        val liveErrorStreak = inputData.getInt(KEY_LIVE_ERROR_STREAK, 0)
        if (isCountdownRedrawWork) {
            return handleLocalCountdownRedraw()
        }
        val nowMs = System.currentTimeMillis()
        val lastSyncMs = WidgetPreferences.getLastSyncEpochMs(applicationContext)

        // Prevent redundant network calls if an automatic sync fired moments ago.
        if (!forceRefresh && (nowMs - lastSyncMs) in 0 until AUTO_SYNC_COOLDOWN_MS) {
            return Result.success()
        }

        val team = WidgetPreferences.getSelectedTeam(applicationContext)
        val styleConfig = WidgetPreferences.getStyleConfig(applicationContext)
        val scheduleCutoffMinutesPht = WidgetPreferences.getScheduleCutoffMinutesPht(applicationContext)
        val keepFinalAfterCutoff = WidgetPreferences.getKeepFinalAfterCutoff(applicationContext)

        val apiClient = createApiClient(applicationContext)
        val outcome = apiClient.fetchOutcome(team, scheduleCutoffMinutesPht, keepFinalAfterCutoff)
        val state = outcome.displayState

        // Check and send game notifications if applicable
        when (state) {
            is WidgetDisplayState.LiveGame -> {
                NbaNotificationManager.checkAndSendNotifications(applicationContext, team, state.game)
            }
            is WidgetDisplayState.RecentFinalGame -> {
                NbaNotificationManager.checkAndSendNotifications(applicationContext, team, state.game)
            }
            else -> {}
        }

        // Pre-cache official team logos for the displayed matchup so widget renders them instantly.
        preloadLogosForState(applicationContext, state)

        if (state !is WidgetDisplayState.Error) {
            WidgetPreferences.setLastSyncEpochMs(applicationContext, nowMs)
        }

        val hasGlanceWidgets = GlanceAppWidgetManager(applicationContext)
            .getGlanceIds(NbaScoreWidget::class.java)
            .isNotEmpty()

        if (state !is WidgetDisplayState.Error || !hasGlanceWidgets) {
            pushStateToAllWidgets(applicationContext, state, styleConfig, scheduleCutoffMinutesPht)
        }

        if (state is WidgetDisplayState.Error && hasGlanceWidgets) {
            if (isLivePollWork && liveErrorStreak < MAX_LIVE_ERROR_STREAK) {
                scheduleLiveFollowUpSync(
                    applicationContext,
                    replaceExisting = false,
                    errorStreak = liveErrorStreak + 1,
                )
            }
        } else if (hasGlanceWidgets) {
            when {
                state is WidgetDisplayState.LiveGame -> {
                    scheduleLiveFollowUpSync(
                        applicationContext,
                        replaceExisting = !isLivePollWork,
                        errorStreak = 0,
                    )
                    cancelCountdownRedraw(applicationContext)
                    if (!isTipOffWakeWork) cancelTipOffWakeSync(applicationContext)
                }

                state is WidgetDisplayState.NextScheduledGame -> {
                    if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
                    scheduleCountdownRedraw(
                        applicationContext,
                        state.game.startTime,
                        replaceExisting = true,
                    )
                    if (outcome.nextTipOffInstant != null) {
                        scheduleTipOffWakeSync(
                            applicationContext,
                            outcome.nextTipOffInstant,
                            replaceExisting = !isTipOffWakeWork,
                        )
                    } else if (!isTipOffWakeWork) {
                        cancelTipOffWakeSync(applicationContext)
                    }
                }

                outcome.nextTipOffInstant != null -> {
                    if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
                    cancelCountdownRedraw(applicationContext)
                    scheduleTipOffWakeSync(
                        applicationContext,
                        outcome.nextTipOffInstant,
                        replaceExisting = !isTipOffWakeWork,
                    )
                }

                else -> {
                    if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
                    cancelCountdownRedraw(applicationContext)
                    if (!isTipOffWakeWork) cancelTipOffWakeSync(applicationContext)
                }
            }
        } else {
            if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
            cancelCountdownRedraw(applicationContext)
            if (!isTipOffWakeWork) cancelTipOffWakeSync(applicationContext)
        }

        val shouldRetry = state is WidgetDisplayState.Error && runAttemptCount < 2
        if (isDailyCutoffWork && !shouldRetry && hasGlanceWidgets) {
            scheduleDailyCutoffSync(
                applicationContext,
                scheduleCutoffMinutesPht,
                replaceExisting = false,
            )
        }
        return if (shouldRetry) Result.retry() else Result.success()
    }

    /**
     * Local no-network redraw to keep the Next Game countdown reasonably fresh without polling ESPN.
     */
    private suspend fun handleLocalCountdownRedraw(): Result {
        val manager = GlanceAppWidgetManager(applicationContext)
        val glanceIds = manager.getGlanceIds(NbaScoreWidget::class.java)
        if (glanceIds.isEmpty()) return Result.success()

        val fallbackTeam = WidgetPreferences.getSelectedTeam(applicationContext)
        val widget = NbaScoreWidget()
        var nextTipOff: Instant? = null
        val now = Instant.now()

        for (glanceId in glanceIds) {
            val prefs = runCatching {
                getAppWidgetState(applicationContext, PreferencesGlanceStateDefinition, glanceId)
            }.getOrNull() ?: continue
            val state = WidgetPreferences.readDisplayState(prefs, fallbackTeam)
            if (state is WidgetDisplayState.NextScheduledGame && state.game.startTime.isAfter(now)) {
                widget.update(applicationContext, glanceId)
                nextTipOff = nextTipOff?.let { minOf(it, state.game.startTime) } ?: state.game.startTime
            }
        }

        if (nextTipOff != null) {
            scheduleCountdownRedraw(
                applicationContext,
                nextTipOff,
                replaceExisting = false,
            )
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "nba_widget_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "nba_widget_immediate_sync"
        private const val LIVE_POLL_WORK_NAME = "nba_widget_live_poll_sync"
        private const val TIPOFF_WAKE_WORK_NAME = "nba_widget_tipoff_wake_sync"
        private const val DAILY_CUTOFF_WORK_NAME = "nba_widget_daily_cutoff_sync"
        private const val NEXT_GAME_COUNTDOWN_WORK_NAME = "nba_widget_next_countdown_redraw"
        private const val KEY_FORCE_REFRESH = "force_refresh"
        private const val KEY_DAILY_CUTOFF_WORK = "daily_cutoff_work"
        private const val KEY_LIVE_POLL_WORK = "live_poll_work"
        private const val KEY_TIPOFF_WAKE_WORK = "tipoff_wake_work"
        private const val KEY_COUNTDOWN_REDRAW_WORK = "countdown_redraw_work"
        private const val KEY_LIVE_ERROR_STREAK = "live_error_streak"

        private const val AUTO_SYNC_COOLDOWN_MS = 30_000L
        /** Fast live poll interval when the screen is on (30-60s target window). */
        const val LIVE_POLL_INTERVAL_SECONDS = 45L
        /** Relaxed live poll interval while the screen is off to save battery. */
        const val LIVE_POLL_SCREEN_OFF_INTERVAL_SECONDS = 180L
        private const val MAX_LIVE_ERROR_STREAK = 5
        private const val MAX_TIPOFF_SCHEDULE_HOURS = 24L

        private val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun createApiClient(context: Context): NbaApiClient {
            val appCtx = context.applicationContext
            return NbaApiClient(
                getCachedBestPerformer = { eventId ->
                    runBlocking { WidgetPreferences.getCachedBestPerformer(appCtx, eventId) }
                },
                cacheBestPerformer = { eventId, performer: BestPerformer ->
                    runBlocking { WidgetPreferences.saveCachedBestPerformer(appCtx, eventId, performer) }
                },
                getCachedConferenceStandings = {
                    runBlocking { WidgetPreferences.getCachedConferenceStandings(appCtx) }
                },
                cacheConferenceStandings = { standings ->
                    runBlocking { WidgetPreferences.saveCachedConferenceStandings(appCtx, standings) }
                },
            )
        }

        suspend fun preloadLogosForState(context: Context, state: WidgetDisplayState) {
            when (state) {
                is WidgetDisplayState.LiveGame -> TeamLogoCache.ensureLogosCached(
                    context,
                    state.game.homeTeamId to state.game.homeLogoUrl,
                    state.game.awayTeamId to state.game.awayLogoUrl,
                )

                is WidgetDisplayState.RecentFinalGame -> TeamLogoCache.ensureLogosCached(
                    context,
                    state.game.homeTeamId to state.game.homeLogoUrl,
                    state.game.awayTeamId to state.game.awayLogoUrl,
                )

                is WidgetDisplayState.NextScheduledGame -> TeamLogoCache.ensureLogosCached(
                    context,
                    state.game.homeTeamId to state.game.homeLogoUrl,
                    state.game.awayTeamId to state.game.awayLogoUrl,
                )

                is WidgetDisplayState.PostponedGame -> TeamLogoCache.ensureLogosCached(
                    context,
                    state.game.homeTeamId to state.game.homeLogoUrl,
                    state.game.awayTeamId to state.game.awayLogoUrl,
                )

                else -> TeamLogoCache.ensureLogosCached(
                    context,
                    state.team.id to state.team.logoUrl,
                )
            }
        }

        suspend fun pushStateToAllWidgets(
            context: Context,
            state: WidgetDisplayState,
            styleConfig: WidgetStyleConfig? = null,
            scheduleCutoffMinutesPht: Int? = null,
        ) {
            val resolvedStyle = styleConfig ?: WidgetPreferences.getStyleConfig(context)
            val resolvedCutoffMinutesPht = scheduleCutoffMinutesPht
                ?: WidgetPreferences.getScheduleCutoffMinutesPht(context)
            val widget = NbaScoreWidget()
            val glanceIds = GlanceAppWidgetManager(context)
                .getGlanceIds(NbaScoreWidget::class.java)
            for (glanceId in glanceIds) {
                updateAppWidgetState(context, glanceId) { prefs ->
                    WidgetPreferences.writeDisplayState(
                        prefs,
                        state,
                        resolvedStyle,
                        resolvedCutoffMinutesPht,
                    )
                }
                widget.update(context, glanceId)
            }
        }

        suspend fun pushStyleToAllWidgets(context: Context, styleConfig: WidgetStyleConfig) {
            val widget = NbaScoreWidget()
            val glanceIds = GlanceAppWidgetManager(context)
                .getGlanceIds(NbaScoreWidget::class.java)
            for (glanceId in glanceIds) {
                updateAppWidgetState(context, glanceId) { prefs ->
                    prefs[WidgetPreferences.KEY_THEME_PRESET] = styleConfig.themePreset.id
                    prefs[WidgetPreferences.KEY_GLASS_INTENSITY] = styleConfig.glassIntensity.id
                    prefs[WidgetPreferences.KEY_REVISION] = (prefs[WidgetPreferences.KEY_REVISION] ?: 0) + 1
                }
                widget.update(context, glanceId)
            }
        }

        fun schedulePeriodicSync(context: Context) {
            val periodic = PeriodicWorkRequestBuilder<NbaWidgetSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodic,
            )
        }

        fun scheduleDailyCutoffSync(
            context: Context,
            scheduleCutoffMinutesPht: Int,
            replaceExisting: Boolean = true,
        ) {
            require(
                scheduleCutoffMinutesPht in 0 until PhtScheduleFormatter.MINUTES_PER_DAY_PHT,
            ) { "Schedule cutoff must be within a day" }
            val now = Instant.now()
            val nextUpdate = PhtScheduleFormatter.nextDailyUpdatePht(now, scheduleCutoffMinutesPht)
            val initialDelayMillis = Duration.between(now, nextUpdate.toInstant()).toMillis().coerceAtLeast(0L)
            val daily = OneTimeWorkRequestBuilder<NbaWidgetSyncWorker>()
                .setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
                .setConstraints(networkConstraints)
                .setInputData(
                    workDataOf(
                        KEY_FORCE_REFRESH to true,
                        KEY_DAILY_CUTOFF_WORK to true,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                DAILY_CUTOFF_WORK_NAME,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
                daily,
            )
        }

        fun enqueueImmediateSync(context: Context, forceRefresh: Boolean = true) {
            val request = OneTimeWorkRequestBuilder<NbaWidgetSyncWorker>()
                .setConstraints(networkConstraints)
                .setInputData(workDataOf(KEY_FORCE_REFRESH to forceRefresh))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                if (forceRefresh) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun scheduleLiveFollowUpSync(
            context: Context,
            replaceExisting: Boolean = true,
            errorStreak: Int = 0,
        ) {
            val isScreenOn = runCatching {
                context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
            }.getOrDefault(true)
            val delaySeconds = if (isScreenOn) {
                LIVE_POLL_INTERVAL_SECONDS
            } else {
                LIVE_POLL_SCREEN_OFF_INTERVAL_SECONDS
            }
            val followUp = OneTimeWorkRequestBuilder<NbaWidgetSyncWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setConstraints(networkConstraints)
                .setInputData(
                    workDataOf(
                        KEY_FORCE_REFRESH to true,
                        KEY_LIVE_POLL_WORK to true,
                        KEY_LIVE_ERROR_STREAK to errorStreak,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                LIVE_POLL_WORK_NAME,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
                followUp,
            )
        }

        fun scheduleTipOffWakeSync(
            context: Context,
            tipOffInstant: Instant,
            replaceExisting: Boolean = true,
        ) {
            val duration = Duration.between(Instant.now(), tipOffInstant)
            if (duration.isNegative || duration > Duration.ofHours(MAX_TIPOFF_SCHEDULE_HOURS)) {
                if (replaceExisting) cancelTipOffWakeSync(context)
                return
            }
            val delayMillis = duration.toMillis().coerceAtLeast(0L)
            val wake = OneTimeWorkRequestBuilder<NbaWidgetSyncWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setConstraints(networkConstraints)
                .setInputData(
                    workDataOf(
                        KEY_FORCE_REFRESH to true,
                        KEY_TIPOFF_WAKE_WORK to true,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                TIPOFF_WAKE_WORK_NAME,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
                wake,
            )
        }

        fun nextCountdownRefreshDelayMinutes(startTime: Instant, now: Instant = Instant.now()): Long {
            val minutesUntil = Duration.between(now, startTime).toMinutes()
            return when {
                minutesUntil <= 15L -> 3L
                minutesUntil <= 60L -> 5L
                minutesUntil <= 120L -> 10L
                minutesUntil <= 24L * 60L -> 15L
                else -> 30L
            }
        }

        fun scheduleCountdownRedraw(
            context: Context,
            startTime: Instant,
            replaceExisting: Boolean = true,
        ) {
            val now = Instant.now()
            if (!startTime.isAfter(now)) {
                if (replaceExisting) cancelCountdownRedraw(context)
                return
            }
            val delayMinutes = nextCountdownRefreshDelayMinutes(startTime, now)
            val redraw = OneTimeWorkRequestBuilder<NbaWidgetSyncWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setInputData(workDataOf(KEY_COUNTDOWN_REDRAW_WORK to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                NEXT_GAME_COUNTDOWN_WORK_NAME,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
                redraw,
            )
        }

        fun cancelCountdownRedraw(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NEXT_GAME_COUNTDOWN_WORK_NAME)
        }

        fun cancelLiveFollowUpSync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(LIVE_POLL_WORK_NAME)
        }

        fun cancelTipOffWakeSync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(TIPOFF_WAKE_WORK_NAME)
        }

        fun cancelAllSyncWork(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(IMMEDIATE_WORK_NAME)
            wm.cancelUniqueWork(LIVE_POLL_WORK_NAME)
            wm.cancelUniqueWork(TIPOFF_WAKE_WORK_NAME)
            wm.cancelUniqueWork(DAILY_CUTOFF_WORK_NAME)
            wm.cancelUniqueWork(NEXT_GAME_COUNTDOWN_WORK_NAME)
        }
    }
}

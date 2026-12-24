package com.stephen.heatcentral.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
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
            if (isLivePollWork) {
                scheduleLiveFollowUpSync(applicationContext, replaceExisting = false)
            }
        } else if (hasGlanceWidgets) {
            when {
                state is WidgetDisplayState.LiveGame -> {
                    scheduleLiveFollowUpSync(
                        applicationContext,
                        replaceExisting = !isLivePollWork,
                    )
                    if (!isTipOffWakeWork) cancelTipOffWakeSync(applicationContext)
                }

                outcome.nextTipOffInstant != null -> {
                    if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
                    scheduleTipOffWakeSync(
                        applicationContext,
                        outcome.nextTipOffInstant,
                        replaceExisting = !isTipOffWakeWork,
                    )
                }

                else -> {
                    if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
                    if (!isTipOffWakeWork) cancelTipOffWakeSync(applicationContext)
                }
            }
        } else {
            if (!isLivePollWork) cancelLiveFollowUpSync(applicationContext)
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

    companion object {
        private const val PERIODIC_WORK_NAME = "nba_widget_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "nba_widget_immediate_sync"
        private const val LIVE_POLL_WORK_NAME = "nba_widget_live_poll_sync"
        private const val TIPOFF_WAKE_WORK_NAME = "nba_widget_tipoff_wake_sync"
        private const val DAILY_CUTOFF_WORK_NAME = "nba_widget_daily_cutoff_sync"
        private const val KEY_FORCE_REFRESH = "force_refresh"
        private const val KEY_DAILY_CUTOFF_WORK = "daily_cutoff_work"
        private const val KEY_LIVE_POLL_WORK = "live_poll_work"
        private const val KEY_TIPOFF_WAKE_WORK = "tipoff_wake_work"

        private const val AUTO_SYNC_COOLDOWN_MS = 30_000L
        private const val LIVE_POLL_INTERVAL_SECONDS = 90L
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

        fun scheduleLiveFollowUpSync(context: Context, replaceExisting: Boolean = true) {
            val followUp = OneTimeWorkRequestBuilder<NbaWidgetSyncWorker>()
                .setInitialDelay(LIVE_POLL_INTERVAL_SECONDS, TimeUnit.SECONDS)
                .setConstraints(networkConstraints)
                .setInputData(
                    workDataOf(
                        KEY_FORCE_REFRESH to true,
                        KEY_LIVE_POLL_WORK to true,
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
        }
    }
}

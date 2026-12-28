package com.stephen.heatcentral.ui

import android.app.Application
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stephen.heatcentral.data.Conference
import com.stephen.heatcentral.data.GlassIntensity
import com.stephen.heatcentral.data.NbaTeam
import com.stephen.heatcentral.data.NbaTeams
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.ResolvedWidgetPalette
import com.stephen.heatcentral.data.WidgetDisplayState
import com.stephen.heatcentral.data.WidgetThemePreset
import com.stephen.heatcentral.data.WidgetThemeResolver
import com.stephen.heatcentral.widget.NbaWidgetSyncWorker
import com.stephen.heatcentral.widget.NotificationSettings
import com.stephen.heatcentral.widget.WidgetPreferences
import com.stephen.heatcentral.widget.WidgetStyleConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HeatCentralUiState(
    val selectedTeam: NbaTeam = NbaTeams.DEFAULT,
    val themePreset: WidgetThemePreset = WidgetThemePreset.TEAM_DYNAMIC,
    val glassIntensity: GlassIntensity = GlassIntensity.BALANCED,
    val scheduleCutoffMinutesPht: Int = PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT,
    val keepFinalAfterCutoff: Boolean = false,
    val notificationSettings: NotificationSettings = NotificationSettings(),
    val widgetState: WidgetDisplayState = WidgetDisplayState.Loading(NbaTeams.DEFAULT),
    val isRefreshing: Boolean = false,
    val searchQuery: String = "",
    val conferenceFilter: Conference? = null,
    val allTeams: List<NbaTeam> = NbaTeams.ALL,
) {
    val palette: ResolvedWidgetPalette
        get() = WidgetThemeResolver.resolve(themePreset, selectedTeam, glassIntensity)

    val styleConfig: WidgetStyleConfig
        get() = WidgetStyleConfig(themePreset, glassIntensity)

    val filteredTeams: List<NbaTeam>
        get() = allTeams.filter { team ->
            val matchesConf = (conferenceFilter == null) || (team.conference == conferenceFilter)
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                team.fullName.contains(q, ignoreCase = true) ||
                team.abbreviation.contains(q, ignoreCase = true) ||
                team.city.contains(q, ignoreCase = true)
            matchesConf && matchesQuery
        }
}

class HeatCentralViewModel(application: Application) : AndroidViewModel(application) {
    private val apiClient = NbaWidgetSyncWorker.createApiClient(application)
    private val _uiState = MutableStateFlow(HeatCentralUiState())
    val uiState: StateFlow<HeatCentralUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null

    init {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val savedTeam = WidgetPreferences.getSelectedTeam(app)
            val savedStyle = WidgetPreferences.getStyleConfig(app)
            val savedCutoffMinutesPht = WidgetPreferences.getScheduleCutoffMinutesPht(app)
            val savedKeepFinalAfterCutoff = WidgetPreferences.getKeepFinalAfterCutoff(app)
            val savedNotificationSettings = WidgetPreferences.getNotificationSettings(app)
            _uiState.update {
                it.copy(
                    selectedTeam = savedTeam,
                    themePreset = savedStyle.themePreset,
                    glassIntensity = savedStyle.glassIntensity,
                    scheduleCutoffMinutesPht = savedCutoffMinutesPht,
                    keepFinalAfterCutoff = savedKeepFinalAfterCutoff,
                    notificationSettings = savedNotificationSettings,
                    widgetState = WidgetDisplayState.Loading(savedTeam),
                )
            }
            NbaWidgetSyncWorker.schedulePeriodicSync(app)
            NbaWidgetSyncWorker.scheduleDailyCutoffSync(app, savedCutoffMinutesPht)
            refreshCurrentTeam(savedTeam)
        }
    }

    fun selectTeam(team: NbaTeam) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            WidgetPreferences.setSelectedTeam(app, team)
            _uiState.update {
                it.copy(
                    selectedTeam = team,
                    widgetState = WidgetDisplayState.Loading(team),
                )
            }
            NbaWidgetSyncWorker.pushStateToAllWidgets(
                app,
                WidgetDisplayState.Loading(team),
                _uiState.value.styleConfig,
            )
            refreshCurrentTeam(team)
        }
    }

    fun selectThemePreset(preset: WidgetThemePreset) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            WidgetPreferences.setThemePreset(app, preset)
            _uiState.update { it.copy(themePreset = preset) }
            NbaWidgetSyncWorker.pushStyleToAllWidgets(app, _uiState.value.styleConfig)
        }
    }

    fun selectGlassIntensity(intensity: GlassIntensity) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            WidgetPreferences.setGlassIntensity(app, intensity)
            _uiState.update { it.copy(glassIntensity = intensity) }
            NbaWidgetSyncWorker.pushStyleToAllWidgets(app, _uiState.value.styleConfig)
        }
    }

    fun selectScheduleCutoffMinutesPht(minutesPht: Int) {
        require(minutesPht in 0 until PhtScheduleFormatter.MINUTES_PER_DAY_PHT) { "Schedule cutoff must be within a day" }
        viewModelScope.launch {
            val app = getApplication<Application>()
            WidgetPreferences.setScheduleCutoffMinutesPht(app, minutesPht)
            _uiState.update { it.copy(scheduleCutoffMinutesPht = minutesPht) }
            NbaWidgetSyncWorker.scheduleDailyCutoffSync(app, minutesPht)
            refreshCurrentTeam(_uiState.value.selectedTeam)
        }
    }

    fun setKeepFinalAfterCutoff(keepFinal: Boolean) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            WidgetPreferences.setKeepFinalAfterCutoff(app, keepFinal)
            _uiState.update { it.copy(keepFinalAfterCutoff = keepFinal) }
            refreshCurrentTeam(_uiState.value.selectedTeam)
        }
    }

    fun setNotificationSetting(key: Preferences.Key<Boolean>, enabled: Boolean) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            WidgetPreferences.setNotificationSetting(app, key, enabled)
            val updatedSettings = WidgetPreferences.getNotificationSettings(app)
            _uiState.update { it.copy(notificationSettings = updatedSettings) }
        }
    }

    fun refresh() {
        refreshCurrentTeam(_uiState.value.selectedTeam)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateConferenceFilter(conference: Conference?) {
        _uiState.update { it.copy(conferenceFilter = conference) }
    }

    private fun refreshCurrentTeam(team: NbaTeam) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            val app = getApplication<Application>()
            _uiState.update { it.copy(isRefreshing = true) }
            val scheduleCutoffMinutesPht = WidgetPreferences.getScheduleCutoffMinutesPht(app)
            val keepFinalAfterCutoff = WidgetPreferences.getKeepFinalAfterCutoff(app)
            val outcome = apiClient.fetchOutcome(
                team,
                scheduleCutoffMinutesPht,
                keepFinalAfterCutoff,
            )
            val result = outcome.displayState

            NbaWidgetSyncWorker.preloadLogosForState(app, result)
            if (result !is WidgetDisplayState.Error) {
                WidgetPreferences.setLastSyncEpochMs(app, System.currentTimeMillis())
            }

            _uiState.update {
                it.copy(
                    selectedTeam = team,
                    widgetState = result,
                    isRefreshing = false,
                )
            }

            if (result !is WidgetDisplayState.Error) {
                NbaWidgetSyncWorker.pushStateToAllWidgets(
                    app,
                    result,
                    _uiState.value.styleConfig,
                    scheduleCutoffMinutesPht,
                )
            }

            if (result !is WidgetDisplayState.Error) when {
                result is WidgetDisplayState.LiveGame -> {
                    NbaWidgetSyncWorker.scheduleLiveFollowUpSync(app)
                    NbaWidgetSyncWorker.cancelCountdownRedraw(app)
                    NbaWidgetSyncWorker.cancelTipOffWakeSync(app)
                }

                result is WidgetDisplayState.NextScheduledGame -> {
                    NbaWidgetSyncWorker.cancelLiveFollowUpSync(app)
                    NbaWidgetSyncWorker.scheduleCountdownRedraw(app, result.game.startTime)
                    if (outcome.nextTipOffInstant != null) {
                        NbaWidgetSyncWorker.scheduleTipOffWakeSync(app, outcome.nextTipOffInstant)
                    } else {
                        NbaWidgetSyncWorker.cancelTipOffWakeSync(app)
                    }
                }

                outcome.nextTipOffInstant != null -> {
                    NbaWidgetSyncWorker.cancelLiveFollowUpSync(app)
                    NbaWidgetSyncWorker.cancelCountdownRedraw(app)
                    NbaWidgetSyncWorker.scheduleTipOffWakeSync(app, outcome.nextTipOffInstant)
                }

                else -> {
                    NbaWidgetSyncWorker.cancelLiveFollowUpSync(app)
                    NbaWidgetSyncWorker.cancelCountdownRedraw(app)
                    NbaWidgetSyncWorker.cancelTipOffWakeSync(app)
                }
            }
        }
    }
}

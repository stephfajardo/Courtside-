package com.stephen.heatcentral.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.CachedConferenceStandings
import com.stephen.heatcentral.data.ConferenceStanding
import com.stephen.heatcentral.data.GameState
import com.stephen.heatcentral.data.GlassIntensity
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.NbaTeam
import com.stephen.heatcentral.data.NbaTeams
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.WidgetDisplayState
import com.stephen.heatcentral.data.WidgetThemePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import org.json.JSONArray
import java.time.Instant

val Context.heatCentralDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "heat_central_prefs",
)

data class WidgetStyleConfig(
    val themePreset: WidgetThemePreset = WidgetThemePreset.TEAM_DYNAMIC,
    val glassIntensity: GlassIntensity = GlassIntensity.BALANCED,
)

data class NotificationSettings(
    val gameStarting: Boolean = true,
    val halftime: Boolean = true,
    val halftime3Min: Boolean = true,
    val halftime2Min: Boolean = true,
    val halftime1Min: Boolean = true,
    val q2Starting: Boolean = true,
    val q3Starting: Boolean = true,
    val q4Starting: Boolean = true,
    val overtime: Boolean = true,
    val closeGame: Boolean = true,
    val finalScore: Boolean = true,
)

object WidgetPreferences {
    val KEY_SELECTED_TEAM_ID = stringPreferencesKey("selected_team_id")
    val KEY_THEME_PRESET = stringPreferencesKey("selected_theme_preset")
    val KEY_GLASS_INTENSITY = stringPreferencesKey("selected_glass_intensity")
    val KEY_LAST_SYNC_MS = longPreferencesKey("last_sync_epoch_ms")
    val KEY_SCHEDULE_CUTOFF_MINUTES_PHT = intPreferencesKey("schedule_cutoff_minutes_pht")
    val KEY_KEEP_FINAL_AFTER_CUTOFF = booleanPreferencesKey("keep_final_after_cutoff")

    // Notification preference keys
    val KEY_NOTIF_GAME_STARTING = booleanPreferencesKey("notif_game_starting")
    val KEY_NOTIF_HALFTIME = booleanPreferencesKey("notif_halftime")
    val KEY_NOTIF_HALFTIME_3MIN = booleanPreferencesKey("notif_halftime_3min")
    val KEY_NOTIF_HALFTIME_2MIN = booleanPreferencesKey("notif_halftime_2min")
    val KEY_NOTIF_HALFTIME_1MIN = booleanPreferencesKey("notif_halftime_1min")
    val KEY_NOTIF_Q2_STARTING = booleanPreferencesKey("notif_q2_starting")
    val KEY_NOTIF_Q3_STARTING = booleanPreferencesKey("notif_q3_starting")
    val KEY_NOTIF_Q4_STARTING = booleanPreferencesKey("notif_q4_starting")
    val KEY_NOTIF_OVERTIME = booleanPreferencesKey("notif_overtime")
    val KEY_NOTIF_CLOSE_GAME = booleanPreferencesKey("notif_close_game")
    val KEY_NOTIF_FINAL_SCORE = booleanPreferencesKey("notif_final_score")

    private val KEY_CACHED_MVP_EVENT_ID = stringPreferencesKey("cached_mvp_event_id")
    private val KEY_CACHED_MVP_JSON = stringPreferencesKey("cached_mvp_json")
    private val KEY_CACHED_STANDINGS_JSON = stringPreferencesKey("cached_conference_standings_json")
    private val KEY_CACHED_STANDINGS_UPDATED_MS = longPreferencesKey("cached_conference_standings_updated_ms")

    // Per-widget Glance state keys
    val KEY_REVISION = intPreferencesKey("widget_revision")
    val KEY_TEAM_ID = stringPreferencesKey("widget_team_id")
    val KEY_MODE = stringPreferencesKey("widget_mode")
    val KEY_UPDATED_AT_EPOCH_MS = longPreferencesKey("widget_updated_at_ms")
    val KEY_ERROR_MESSAGE = stringPreferencesKey("widget_error_message")
    val KEY_IS_WIN = booleanPreferencesKey("widget_is_win")
    val KEY_HAS_WIN_INFO = booleanPreferencesKey("widget_has_win_info")

    val KEY_GAME_ID = stringPreferencesKey("game_id")
    val KEY_GAME_START_EPOCH_MS = longPreferencesKey("game_start_ms")
    val KEY_GAME_STATE = stringPreferencesKey("game_state")
    val KEY_STATUS_TEXT = stringPreferencesKey("game_status_text")
    val KEY_PERIOD = intPreferencesKey("game_period")
    val KEY_DISPLAY_CLOCK = stringPreferencesKey("game_display_clock")
    val KEY_HOME_TEAM_ID = stringPreferencesKey("home_team_id")
    val KEY_HOME_ABBR = stringPreferencesKey("home_abbr")
    val KEY_HOME_NAME = stringPreferencesKey("home_name")
    val KEY_HOME_SCORE = stringPreferencesKey("home_score")
    val KEY_HOME_COLOR = stringPreferencesKey("home_color")
    val KEY_HOME_RECORD = stringPreferencesKey("home_record")
    val KEY_HOME_LOGO = stringPreferencesKey("home_logo")
    val KEY_AWAY_TEAM_ID = stringPreferencesKey("away_team_id")
    val KEY_AWAY_ABBR = stringPreferencesKey("away_abbr")
    val KEY_AWAY_NAME = stringPreferencesKey("away_name")
    val KEY_AWAY_SCORE = stringPreferencesKey("away_score")
    val KEY_AWAY_COLOR = stringPreferencesKey("away_color")
    val KEY_AWAY_RECORD = stringPreferencesKey("away_record")
    val KEY_AWAY_LOGO = stringPreferencesKey("away_logo")
    val KEY_VENUE = stringPreferencesKey("game_venue")
    val KEY_BROADCAST = stringPreferencesKey("game_broadcast")
    val KEY_HOME_QUARTER_SCORES = stringPreferencesKey("home_quarter_scores")
    val KEY_AWAY_QUARTER_SCORES = stringPreferencesKey("away_quarter_scores")
    val KEY_HOME_CONFERENCE_PLACE = intPreferencesKey("home_conference_place")
    val KEY_AWAY_CONFERENCE_PLACE = intPreferencesKey("away_conference_place")
    val KEY_HOME_ACCENT_COLOR = stringPreferencesKey("home_accent_color")
    val KEY_AWAY_ACCENT_COLOR = stringPreferencesKey("away_accent_color")

    // Secondary next-game summary (shown below LiveGame / RecentFinalGame / PostponedGame)
    val KEY_NEXT_GAME_JSON = stringPreferencesKey("next_game_json")
    val KEY_MVP_JSON = stringPreferencesKey("mvp_json")

    const val MODE_LOADING = "loading"
    const val MODE_LIVE = "live"
    const val MODE_FINAL = "final"
    const val MODE_NEXT = "next"
    const val MODE_POSTPONED = "postponed"
    const val MODE_NONE = "none"
    const val MODE_ERROR = "error"

    fun selectedTeamFlow(context: Context): Flow<NbaTeam> {
        return context.heatCentralDataStore.data.map { prefs ->
            NbaTeams.findByIdOrDefault(prefs[KEY_SELECTED_TEAM_ID])
        }
    }

    suspend fun getSelectedTeam(context: Context): NbaTeam {
        return selectedTeamFlow(context).first()
    }

    suspend fun setSelectedTeam(context: Context, team: NbaTeam) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_SELECTED_TEAM_ID] = team.id
        }
    }

    fun styleConfigFlow(context: Context): Flow<WidgetStyleConfig> {
        return context.heatCentralDataStore.data.map { prefs ->
            WidgetStyleConfig(
                themePreset = WidgetThemePreset.fromId(prefs[KEY_THEME_PRESET]),
                glassIntensity = GlassIntensity.fromId(prefs[KEY_GLASS_INTENSITY]),
            )
        }
    }

    suspend fun getStyleConfig(context: Context): WidgetStyleConfig {
        return styleConfigFlow(context).first()
    }

    suspend fun setThemePreset(context: Context, preset: WidgetThemePreset) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_THEME_PRESET] = preset.id
        }
    }

    suspend fun setGlassIntensity(context: Context, intensity: GlassIntensity) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_GLASS_INTENSITY] = intensity.id
        }
    }

    fun notificationSettingsFlow(context: Context): Flow<NotificationSettings> {
        return context.heatCentralDataStore.data.map { prefs ->
            NotificationSettings(
                gameStarting = prefs[KEY_NOTIF_GAME_STARTING] ?: true,
                halftime = prefs[KEY_NOTIF_HALFTIME] ?: true,
                halftime3Min = prefs[KEY_NOTIF_HALFTIME_3MIN] ?: true,
                halftime2Min = prefs[KEY_NOTIF_HALFTIME_2MIN] ?: true,
                halftime1Min = prefs[KEY_NOTIF_HALFTIME_1MIN] ?: true,
                q2Starting = prefs[KEY_NOTIF_Q2_STARTING] ?: true,
                q3Starting = prefs[KEY_NOTIF_Q3_STARTING] ?: true,
                q4Starting = prefs[KEY_NOTIF_Q4_STARTING] ?: true,
                overtime = prefs[KEY_NOTIF_OVERTIME] ?: true,
                closeGame = prefs[KEY_NOTIF_CLOSE_GAME] ?: true,
                finalScore = prefs[KEY_NOTIF_FINAL_SCORE] ?: true,
            )
        }
    }

    suspend fun getNotificationSettings(context: Context): NotificationSettings {
        return notificationSettingsFlow(context).first()
    }

    suspend fun setNotificationSetting(context: Context, key: Preferences.Key<Boolean>, enabled: Boolean) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[key] = enabled
        }
    }

    suspend fun isNotificationSent(context: Context, gameId: String, alertType: String): Boolean {
        val key = booleanPreferencesKey("notif_sent_${gameId}_$alertType")
        return context.heatCentralDataStore.data.first()[key] == true
    }

    suspend fun markNotificationSent(context: Context, gameId: String, alertType: String) {
        val key = booleanPreferencesKey("notif_sent_${gameId}_$alertType")
        context.heatCentralDataStore.edit { prefs ->
            prefs[key] = true
        }
    }

    suspend fun getHalftimeStart(context: Context, gameId: String): Long? {
        val key = longPreferencesKey("halftime_start_$gameId")
        return context.heatCentralDataStore.data.first()[key]
    }

    suspend fun setHalftimeStart(context: Context, gameId: String, epochMs: Long) {
        val key = longPreferencesKey("halftime_start_$gameId")
        context.heatCentralDataStore.edit { prefs ->
            prefs[key] = epochMs
        }
    }

    suspend fun getScheduleCutoffMinutesPht(context: Context): Int {
        val savedMinutes = context.heatCentralDataStore.data.first()[KEY_SCHEDULE_CUTOFF_MINUTES_PHT]
        return savedMinutes?.takeIf { it in 0 until PhtScheduleFormatter.MINUTES_PER_DAY_PHT }
            ?: PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT
    }

    suspend fun setScheduleCutoffMinutesPht(context: Context, minutesPht: Int) {
        require(minutesPht in 0 until PhtScheduleFormatter.MINUTES_PER_DAY_PHT) { "Schedule cutoff must be within a day" }
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_SCHEDULE_CUTOFF_MINUTES_PHT] = minutesPht
        }
    }

    suspend fun getKeepFinalAfterCutoff(context: Context): Boolean {
        return context.heatCentralDataStore.data.first()[KEY_KEEP_FINAL_AFTER_CUTOFF] ?: false
    }

    suspend fun setKeepFinalAfterCutoff(context: Context, keepFinal: Boolean) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_KEEP_FINAL_AFTER_CUTOFF] = keepFinal
        }
    }

    suspend fun getLastSyncEpochMs(context: Context): Long {
        return context.heatCentralDataStore.data.first()[KEY_LAST_SYNC_MS] ?: 0L
    }

    suspend fun setLastSyncEpochMs(context: Context, epochMs: Long) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC_MS] = epochMs
        }
    }

    suspend fun getCachedBestPerformer(context: Context, eventId: String): BestPerformer? {
        val prefs = context.heatCentralDataStore.data.first()
        if (prefs[KEY_CACHED_MVP_EVENT_ID] != eventId) return null
        return prefs[KEY_CACHED_MVP_JSON]?.let(::decodeBestPerformer)
    }

    suspend fun saveCachedBestPerformer(context: Context, eventId: String, performer: BestPerformer) {
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_CACHED_MVP_EVENT_ID] = eventId
            prefs[KEY_CACHED_MVP_JSON] = encodeBestPerformer(performer)
        }
    }

    suspend fun getCachedConferenceStandings(context: Context): CachedConferenceStandings? {
        val prefs = context.heatCentralDataStore.data.first()
        val raw = prefs[KEY_CACHED_STANDINGS_JSON] ?: return null
        val fetchedAt = prefs[KEY_CACHED_STANDINGS_UPDATED_MS] ?: return null
        val teams = decodeConferenceStandings(raw) ?: return null
        return CachedConferenceStandings(teams, fetchedAt)
    }

    suspend fun saveCachedConferenceStandings(
        context: Context,
        standings: CachedConferenceStandings,
    ) {
        val encoded = encodeConferenceStandings(standings.teams)
        context.heatCentralDataStore.edit { prefs ->
            prefs[KEY_CACHED_STANDINGS_JSON] = encoded
            prefs[KEY_CACHED_STANDINGS_UPDATED_MS] = standings.fetchedAtEpochMs
        }
    }

    fun writeDisplayState(
        prefs: MutablePreferences,
        state: WidgetDisplayState,
        styleConfig: WidgetStyleConfig? = null,
        scheduleCutoffMinutesPht: Int = PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT,
    ) {
        val nextRev = (prefs[KEY_REVISION] ?: 0) + 1
        prefs[KEY_REVISION] = nextRev
        prefs[KEY_TEAM_ID] = state.team.id
        prefs[KEY_SCHEDULE_CUTOFF_MINUTES_PHT] = scheduleCutoffMinutesPht
        if (styleConfig != null) {
            prefs[KEY_THEME_PRESET] = styleConfig.themePreset.id
            prefs[KEY_GLASS_INTENSITY] = styleConfig.glassIntensity.id
        }

        when (state) {
            is WidgetDisplayState.Loading -> {
                prefs[KEY_MODE] = MODE_LOADING
                prefs.remove(KEY_ERROR_MESSAGE)
                prefs.remove(KEY_MVP_JSON)
                prefs.remove(KEY_NEXT_GAME_JSON)
            }

            is WidgetDisplayState.LiveGame -> {
                prefs[KEY_MODE] = MODE_LIVE
                prefs[KEY_UPDATED_AT_EPOCH_MS] = state.updatedAt.toEpochMilli()
                prefs.remove(KEY_ERROR_MESSAGE)
                prefs[KEY_HAS_WIN_INFO] = false
                writeGame(prefs, state.game)
                if (state.bestPerformer != null) {
                    prefs[KEY_MVP_JSON] = encodeBestPerformer(state.bestPerformer)
                } else {
                    prefs.remove(KEY_MVP_JSON)
                }
                if (state.nextGame != null) {
                    prefs[KEY_NEXT_GAME_JSON] = encodeGameJson(state.nextGame)
                } else {
                    prefs.remove(KEY_NEXT_GAME_JSON)
                }
            }

            is WidgetDisplayState.RecentFinalGame -> {
                prefs[KEY_MODE] = MODE_FINAL
                prefs[KEY_UPDATED_AT_EPOCH_MS] = state.updatedAt.toEpochMilli()
                prefs.remove(KEY_ERROR_MESSAGE)
                prefs[KEY_HAS_WIN_INFO] = state.isWin != null
                if (state.isWin != null) prefs[KEY_IS_WIN] = state.isWin
                writeGame(prefs, state.game)
                if (state.bestPerformer != null) {
                    prefs[KEY_MVP_JSON] = encodeBestPerformer(state.bestPerformer)
                } else {
                    prefs.remove(KEY_MVP_JSON)
                }
                if (state.nextGame != null) {
                    prefs[KEY_NEXT_GAME_JSON] = encodeGameJson(state.nextGame)
                } else {
                    prefs.remove(KEY_NEXT_GAME_JSON)
                }
            }

            is WidgetDisplayState.NextScheduledGame -> {
                prefs[KEY_MODE] = MODE_NEXT
                prefs[KEY_UPDATED_AT_EPOCH_MS] = state.updatedAt.toEpochMilli()
                prefs.remove(KEY_ERROR_MESSAGE)
                prefs.remove(KEY_MVP_JSON)
                prefs.remove(KEY_NEXT_GAME_JSON)
                prefs[KEY_HAS_WIN_INFO] = false
                writeGame(prefs, state.game)
            }

            is WidgetDisplayState.PostponedGame -> {
                prefs[KEY_MODE] = MODE_POSTPONED
                prefs[KEY_UPDATED_AT_EPOCH_MS] = state.updatedAt.toEpochMilli()
                prefs.remove(KEY_ERROR_MESSAGE)
                prefs.remove(KEY_MVP_JSON)
                prefs[KEY_HAS_WIN_INFO] = false
                writeGame(prefs, state.game)
                if (state.nextGame != null) {
                    prefs[KEY_NEXT_GAME_JSON] = encodeGameJson(state.nextGame)
                } else {
                    prefs.remove(KEY_NEXT_GAME_JSON)
                }
            }

            is WidgetDisplayState.NoUpcomingGame -> {
                prefs[KEY_MODE] = MODE_NONE
                prefs[KEY_UPDATED_AT_EPOCH_MS] = state.updatedAt.toEpochMilli()
                prefs.remove(KEY_ERROR_MESSAGE)
                prefs.remove(KEY_MVP_JSON)
                prefs.remove(KEY_NEXT_GAME_JSON)
                prefs[KEY_HAS_WIN_INFO] = false
                clearGame(prefs)
            }

            is WidgetDisplayState.Error -> {
                prefs[KEY_MODE] = MODE_ERROR
                prefs[KEY_UPDATED_AT_EPOCH_MS] = state.updatedAt.toEpochMilli()
                prefs[KEY_ERROR_MESSAGE] = state.message
            }
        }
    }

    fun readStyleConfig(prefs: Preferences, fallback: WidgetStyleConfig): WidgetStyleConfig {
        val presetId = prefs[KEY_THEME_PRESET]
        val intensityId = prefs[KEY_GLASS_INTENSITY]
        return WidgetStyleConfig(
            themePreset = if (presetId != null) WidgetThemePreset.fromId(presetId) else fallback.themePreset,
            glassIntensity = if (intensityId != null) GlassIntensity.fromId(intensityId) else fallback.glassIntensity,
        )
    }

    fun readDisplayState(prefs: Preferences, fallbackTeam: NbaTeam = NbaTeams.DEFAULT): WidgetDisplayState {
        val team = NbaTeams.findById(prefs[KEY_TEAM_ID]) ?: fallbackTeam
        val mode = prefs[KEY_MODE] ?: MODE_LOADING
        val updatedAt = prefs[KEY_UPDATED_AT_EPOCH_MS]?.let(Instant::ofEpochMilli) ?: Instant.now()
        val now = Instant.now()
        val scheduleCutoffMinutesPht = prefs[KEY_SCHEDULE_CUTOFF_MINUTES_PHT]
            ?.takeIf { it in 0 until PhtScheduleFormatter.MINUTES_PER_DAY_PHT }
            ?: PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT
        val cutoffPht = PhtScheduleFormatter.nextGameCutoffPht(now, scheduleCutoffMinutesPht)

        return when (mode) {
            MODE_LIVE -> readGame(prefs)?.let {
                WidgetDisplayState.LiveGame(
                    team = team,
                    game = it,
                    updatedAt = updatedAt,
                    bestPerformer = prefs[KEY_MVP_JSON]?.let(::decodeBestPerformer),
                    nextGame = prefs[KEY_NEXT_GAME_JSON]?.let(::decodeGameJson),
                )
            } ?: WidgetDisplayState.Loading(team)

            MODE_FINAL -> readGame(prefs)?.let { game ->
                val isWin = if (prefs[KEY_HAS_WIN_INFO] == true) prefs[KEY_IS_WIN] else game.isWinFor(team.id)
                WidgetDisplayState.RecentFinalGame(
                    team = team,
                    game = game,
                    bestPerformer = prefs[KEY_MVP_JSON]?.let(::decodeBestPerformer),
                    nextGame = prefs[KEY_NEXT_GAME_JSON]?.let(::decodeGameJson),
                    isWin = isWin,
                    cutoffPht = cutoffPht,
                    updatedAt = updatedAt,
                )
            } ?: WidgetDisplayState.Loading(team)

            MODE_NEXT -> readGame(prefs)?.let {
                WidgetDisplayState.NextScheduledGame(
                    team = team,
                    game = it,
                    cutoffPht = cutoffPht,
                    updatedAt = updatedAt,
                )
            } ?: WidgetDisplayState.Loading(team)

            MODE_POSTPONED -> readGame(prefs)?.let {
                WidgetDisplayState.PostponedGame(
                    team = team,
                    game = it,
                    nextGame = prefs[KEY_NEXT_GAME_JSON]?.let(::decodeGameJson),
                    cutoffPht = cutoffPht,
                    updatedAt = updatedAt,
                )
            } ?: WidgetDisplayState.Loading(team)

            MODE_NONE -> WidgetDisplayState.NoUpcomingGame(
                team = team,
                cutoffPht = cutoffPht,
                updatedAt = updatedAt,
            )

            MODE_ERROR -> WidgetDisplayState.Error(
                team = team,
                message = prefs[KEY_ERROR_MESSAGE] ?: "Unable to load NBA scores.",
                updatedAt = updatedAt,
            )

            else -> WidgetDisplayState.Loading(team)
        }
    }

    private fun writeGame(prefs: MutablePreferences, game: NbaGame) {
        prefs[KEY_GAME_ID] = game.id
        prefs[KEY_GAME_START_EPOCH_MS] = game.startTime.toEpochMilli()
        prefs[KEY_GAME_STATE] = game.state.name
        prefs[KEY_STATUS_TEXT] = game.statusText
        prefs[KEY_PERIOD] = game.period
        prefs[KEY_DISPLAY_CLOCK] = game.displayClock
        prefs[KEY_HOME_TEAM_ID] = game.homeTeamId
        prefs[KEY_HOME_ABBR] = game.homeAbbreviation
        prefs[KEY_HOME_NAME] = game.homeName
        prefs[KEY_HOME_SCORE] = game.homeScore
        prefs[KEY_HOME_COLOR] = game.homeColorHex
        prefs[KEY_HOME_RECORD] = game.homeRecord
        prefs[KEY_HOME_LOGO] = game.homeLogoUrl
        prefs[KEY_AWAY_TEAM_ID] = game.awayTeamId
        prefs[KEY_AWAY_ABBR] = game.awayAbbreviation
        prefs[KEY_AWAY_NAME] = game.awayName
        prefs[KEY_AWAY_SCORE] = game.awayScore
        prefs[KEY_AWAY_COLOR] = game.awayColorHex
        prefs[KEY_AWAY_RECORD] = game.awayRecord
        prefs[KEY_AWAY_LOGO] = game.awayLogoUrl
        prefs[KEY_VENUE] = game.venue
        prefs[KEY_BROADCAST] = game.broadcast
        prefs[KEY_HOME_QUARTER_SCORES] = encodeStringList(game.homeQuarterScores)
        prefs[KEY_AWAY_QUARTER_SCORES] = encodeStringList(game.awayQuarterScores)
        if (game.homeConferencePlace != null) {
            prefs[KEY_HOME_CONFERENCE_PLACE] = game.homeConferencePlace
        } else {
            prefs.remove(KEY_HOME_CONFERENCE_PLACE)
        }
        if (game.awayConferencePlace != null) {
            prefs[KEY_AWAY_CONFERENCE_PLACE] = game.awayConferencePlace
        } else {
            prefs.remove(KEY_AWAY_CONFERENCE_PLACE)
        }
        prefs[KEY_HOME_ACCENT_COLOR] = game.homeAccentColorHex
        prefs[KEY_AWAY_ACCENT_COLOR] = game.awayAccentColorHex
    }

    private fun clearGame(prefs: MutablePreferences) {
        prefs.remove(KEY_GAME_ID)
        prefs.remove(KEY_GAME_START_EPOCH_MS)
        prefs.remove(KEY_GAME_STATE)
        prefs.remove(KEY_STATUS_TEXT)
        prefs.remove(KEY_PERIOD)
        prefs.remove(KEY_DISPLAY_CLOCK)
        prefs.remove(KEY_HOME_TEAM_ID)
        prefs.remove(KEY_HOME_ABBR)
        prefs.remove(KEY_HOME_NAME)
        prefs.remove(KEY_HOME_SCORE)
        prefs.remove(KEY_HOME_COLOR)
        prefs.remove(KEY_HOME_RECORD)
        prefs.remove(KEY_HOME_LOGO)
        prefs.remove(KEY_AWAY_TEAM_ID)
        prefs.remove(KEY_AWAY_ABBR)
        prefs.remove(KEY_AWAY_NAME)
        prefs.remove(KEY_AWAY_SCORE)
        prefs.remove(KEY_AWAY_COLOR)
        prefs.remove(KEY_AWAY_RECORD)
        prefs.remove(KEY_AWAY_LOGO)
        prefs.remove(KEY_VENUE)
        prefs.remove(KEY_BROADCAST)
        prefs.remove(KEY_HOME_QUARTER_SCORES)
        prefs.remove(KEY_AWAY_QUARTER_SCORES)
        prefs.remove(KEY_HOME_CONFERENCE_PLACE)
        prefs.remove(KEY_AWAY_CONFERENCE_PLACE)
        prefs.remove(KEY_HOME_ACCENT_COLOR)
        prefs.remove(KEY_AWAY_ACCENT_COLOR)
    }

    private fun readGame(prefs: Preferences): NbaGame? {
        val gameId = prefs[KEY_GAME_ID] ?: return null
        val startMs = prefs[KEY_GAME_START_EPOCH_MS] ?: return null
        val stateName = prefs[KEY_GAME_STATE] ?: GameState.PRE.name
        val state = runCatching { GameState.valueOf(stateName) }.getOrDefault(GameState.PRE)

        return NbaGame(
            id = gameId,
            startTime = Instant.ofEpochMilli(startMs),
            state = state,
            statusText = prefs[KEY_STATUS_TEXT].orEmpty(),
            period = prefs[KEY_PERIOD] ?: 0,
            displayClock = prefs[KEY_DISPLAY_CLOCK].orEmpty(),
            homeTeamId = prefs[KEY_HOME_TEAM_ID].orEmpty(),
            homeAbbreviation = prefs[KEY_HOME_ABBR].orEmpty(),
            homeName = prefs[KEY_HOME_NAME].orEmpty(),
            homeScore = prefs[KEY_HOME_SCORE].orEmpty(),
            homeColorHex = prefs[KEY_HOME_COLOR] ?: "#333842",
            homeRecord = prefs[KEY_HOME_RECORD].orEmpty(),
            homeLogoUrl = prefs[KEY_HOME_LOGO].orEmpty(),
            awayTeamId = prefs[KEY_AWAY_TEAM_ID].orEmpty(),
            awayAbbreviation = prefs[KEY_AWAY_ABBR].orEmpty(),
            awayName = prefs[KEY_AWAY_NAME].orEmpty(),
            awayScore = prefs[KEY_AWAY_SCORE].orEmpty(),
            awayColorHex = prefs[KEY_AWAY_COLOR] ?: "#333842",
            awayRecord = prefs[KEY_AWAY_RECORD].orEmpty(),
            awayLogoUrl = prefs[KEY_AWAY_LOGO].orEmpty(),
            venue = prefs[KEY_VENUE].orEmpty(),
            broadcast = prefs[KEY_BROADCAST].orEmpty(),
            homeQuarterScores = prefs[KEY_HOME_QUARTER_SCORES]?.let(::decodeStringList).orEmpty(),
            awayQuarterScores = prefs[KEY_AWAY_QUARTER_SCORES]?.let(::decodeStringList).orEmpty(),
            homeConferencePlace = prefs[KEY_HOME_CONFERENCE_PLACE]?.takeIf { it > 0 },
            awayConferencePlace = prefs[KEY_AWAY_CONFERENCE_PLACE]?.takeIf { it > 0 },
            homeAccentColorHex = prefs[KEY_HOME_ACCENT_COLOR].orEmpty(),
            awayAccentColorHex = prefs[KEY_AWAY_ACCENT_COLOR].orEmpty(),
        )
    }

    private fun encodeBestPerformer(p: BestPerformer): String {
        return JSONObject().apply {
            put("name", p.name)
            put("shortName", p.shortName)
            put("teamId", p.teamId)
            put("teamAbbreviation", p.teamAbbreviation)
            put("points", p.points)
            put("rebounds", p.rebounds)
            put("assists", p.assists)
            put("steals", p.steals)
            put("blocks", p.blocks)
            put("turnovers", p.turnovers)
            put("fieldGoals", p.fieldGoals)
            put("threePointers", p.threePointers)
            put("plusMinus", p.plusMinus)
            put("minutes", p.minutes)
        }.toString()
    }

    private fun decodeBestPerformer(raw: String): BestPerformer? {
        return runCatching {
            val o = JSONObject(raw)
            BestPerformer(
                name = o.optString("name"),
                shortName = o.optString("shortName"),
                teamId = o.optString("teamId"),
                teamAbbreviation = o.optString("teamAbbreviation"),
                points = o.optInt("points"),
                rebounds = o.optInt("rebounds"),
                assists = o.optInt("assists"),
                steals = o.optInt("steals"),
                blocks = o.optInt("blocks"),
                turnovers = o.optInt("turnovers"),
                fieldGoals = o.optString("fieldGoals"),
                threePointers = o.optString("threePointers"),
                plusMinus = o.optString("plusMinus"),
                minutes = o.optString("minutes"),
            )
        }.getOrNull()
    }

    private fun encodeGameJson(game: NbaGame): String {
        return JSONObject().apply {
            put("id", game.id)
            put("startMs", game.startTime.toEpochMilli())
            put("state", game.state.name)
            put("statusText", game.statusText)
            put("period", game.period)
            put("displayClock", game.displayClock)
            put("homeTeamId", game.homeTeamId)
            put("homeAbbreviation", game.homeAbbreviation)
            put("homeName", game.homeName)
            put("homeScore", game.homeScore)
            put("homeColorHex", game.homeColorHex)
            put("homeRecord", game.homeRecord)
            put("homeLogoUrl", game.homeLogoUrl)
            put("awayTeamId", game.awayTeamId)
            put("awayAbbreviation", game.awayAbbreviation)
            put("awayName", game.awayName)
            put("awayScore", game.awayScore)
            put("awayColorHex", game.awayColorHex)
            put("awayRecord", game.awayRecord)
            put("awayLogoUrl", game.awayLogoUrl)
            put("venue", game.venue)
            put("broadcast", game.broadcast)
            put("homeQuarterScores", JSONArray(game.homeQuarterScores))
            put("awayQuarterScores", JSONArray(game.awayQuarterScores))
            put("homeConferencePlace", game.homeConferencePlace ?: JSONObject.NULL)
            put("awayConferencePlace", game.awayConferencePlace ?: JSONObject.NULL)
            put("homeAccentColorHex", game.homeAccentColorHex)
            put("awayAccentColorHex", game.awayAccentColorHex)
        }.toString()
    }

    private fun decodeGameJson(raw: String): NbaGame? {
        return runCatching {
            val o = JSONObject(raw)
            val state = runCatching { GameState.valueOf(o.optString("state")) }.getOrDefault(GameState.PRE)
            NbaGame(
                id = o.optString("id"),
                startTime = Instant.ofEpochMilli(o.optLong("startMs")),
                state = state,
                statusText = o.optString("statusText"),
                period = o.optInt("period"),
                displayClock = o.optString("displayClock"),
                homeTeamId = o.optString("homeTeamId"),
                homeAbbreviation = o.optString("homeAbbreviation"),
                homeName = o.optString("homeName"),
                homeScore = o.optString("homeScore"),
                homeColorHex = o.optString("homeColorHex", "#333842"),
                homeRecord = o.optString("homeRecord"),
                homeLogoUrl = o.optString("homeLogoUrl"),
                awayTeamId = o.optString("awayTeamId"),
                awayAbbreviation = o.optString("awayAbbreviation"),
                awayName = o.optString("awayName"),
                awayScore = o.optString("awayScore"),
                awayColorHex = o.optString("awayColorHex", "#333842"),
                awayRecord = o.optString("awayRecord"),
                awayLogoUrl = o.optString("awayLogoUrl"),
                venue = o.optString("venue"),
                broadcast = o.optString("broadcast"),
                homeQuarterScores = o.optJSONArray("homeQuarterScores")?.let(::readStringArray).orEmpty(),
                awayQuarterScores = o.optJSONArray("awayQuarterScores")?.let(::readStringArray).orEmpty(),
                homeConferencePlace = o.optInt("homeConferencePlace").takeIf {
                    o.has("homeConferencePlace") && !o.isNull("homeConferencePlace") && it > 0
                },
                awayConferencePlace = o.optInt("awayConferencePlace").takeIf {
                    o.has("awayConferencePlace") && !o.isNull("awayConferencePlace") && it > 0
                },
                homeAccentColorHex = o.optString("homeAccentColorHex"),
                awayAccentColorHex = o.optString("awayAccentColorHex"),
            )
        }.getOrNull()
    }

    private fun encodeConferenceStandings(standings: Map<String, ConferenceStanding>): String {
        return JSONObject().apply {
            standings.forEach { (teamId, standing) ->
                put(
                    teamId,
                    JSONObject().apply {
                        put("wins", standing.wins)
                        put("losses", standing.losses)
                        put("conferencePlace", standing.conferencePlace ?: JSONObject.NULL)
                    },
                )
            }
        }.toString()
    }

    private fun decodeConferenceStandings(raw: String): Map<String, ConferenceStanding>? = runCatching {
        val root = JSONObject(raw)
        val standings = LinkedHashMap<String, ConferenceStanding>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val teamId = keys.next()
            val team = root.optJSONObject(teamId) ?: continue
            standings[teamId] = ConferenceStanding(
                wins = team.optInt("wins"),
                losses = team.optInt("losses"),
                conferencePlace = team.optInt("conferencePlace").takeIf {
                    team.has("conferencePlace") && !team.isNull("conferencePlace") && it > 0
                },
            )
        }
        standings
    }.getOrNull()

    private fun encodeStringList(values: List<String>): String = JSONArray(values).toString()

    private fun decodeStringList(raw: String): List<String>? = runCatching {
        readStringArray(JSONArray(raw))
    }.getOrNull()

    private fun readStringArray(array: JSONArray): List<String> =
        List(array.length()) { index -> array.optString(index) }
}

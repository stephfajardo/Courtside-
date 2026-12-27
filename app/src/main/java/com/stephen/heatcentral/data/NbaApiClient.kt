package com.stephen.heatcentral.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

data class NbaFetchOutcome(
    val displayState: WidgetDisplayState,
    val nextTipOffInstant: Instant? = null,
)

class NbaApiClient(
    private val httpGet: suspend (String) -> String = ::defaultHttpGet,
    private val nowProvider: () -> Instant = { Instant.now() },
    private val getCachedBestPerformer: (eventId: String) -> BestPerformer? = { null },
    private val cacheBestPerformer: (eventId: String, performer: BestPerformer) -> Unit = { _, _ -> },
    private val getCachedConferenceStandings: () -> CachedConferenceStandings? = { null },
    private val cacheConferenceStandings: (CachedConferenceStandings) -> Unit = {},
) {
    suspend fun fetchWidgetState(
        team: NbaTeam,
        scheduleCutoffMinutesPht: Int = PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT,
        keepFinalAfterCutoff: Boolean = false,
    ): WidgetDisplayState = fetchOutcome(
        team,
        scheduleCutoffMinutesPht,
        keepFinalAfterCutoff,
    ).displayState

    suspend fun fetchOutcome(
        team: NbaTeam,
        scheduleCutoffMinutesPht: Int = PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT,
        keepFinalAfterCutoff: Boolean = false,
    ): NbaFetchOutcome = coroutineScope {
        val now = nowProvider()

        val scoreboardDeferred = async {
            runCatching { EspnJsonParser.parseEventsResponse(httpGet(SCOREBOARD_URL)) }
        }
        val scheduleDeferred = async {
            runCatching { EspnJsonParser.parseEventsResponse(httpGet(teamScheduleUrl(team.id))) }
        }
        val standingsDeferred = async {
            val cached = getCachedConferenceStandings()
            val cacheAgeMs = cached?.let { now.toEpochMilli() - it.fetchedAtEpochMs }
            if (cached != null && cacheAgeMs != null && cacheAgeMs in 0 until STANDINGS_CACHE_TTL_MS) {
                return@async cached.teams
            }

            val fetched = runCatching {
                EspnJsonParser.parseConferenceStandings(httpGet(STANDINGS_URL))
            }.getOrDefault(emptyMap())
            if (fetched.isNotEmpty()) {
                cacheConferenceStandings(
                    CachedConferenceStandings(
                        teams = fetched,
                        fetchedAtEpochMs = now.toEpochMilli(),
                    ),
                )
                fetched
            } else {
                cached?.teams.orEmpty()
            }
        }

        val scoreboardResult = scoreboardDeferred.await()
        val scheduleResult = scheduleDeferred.await()
        val standings = standingsDeferred.await()

        val scoreboardGames = scoreboardResult.getOrDefault(emptyList())
            .map { it.withConferenceStandings(standings) }
        var scheduleGames = scheduleResult.getOrDefault(emptyList())
            .map { it.withConferenceStandings(standings) }

        if (scoreboardResult.isFailure && scheduleResult.isFailure) {
            val cause = scoreboardResult.exceptionOrNull() ?: scheduleResult.exceptionOrNull()
            return@coroutineScope NbaFetchOutcome(
                displayState = WidgetDisplayState.Error(
                    team = team,
                    message = cause?.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Couldn't reach NBA feed. Check your connection.",
                    updatedAt = now,
                ),
            )
        }

        var state = NbaGameSelector.selectWidgetState(
            team = team,
            scoreboardGames = scoreboardGames,
            scheduleGames = scheduleGames,
            now = now,
            preferRecentFinal = true,
            scheduleCutoffMinutesPht = scheduleCutoffMinutesPht,
            keepFinalAfterCutoff = keepFinalAfterCutoff,
        )

        // Check postseason schedule if no upcoming game is present in regular-season feed.
        val needsPostseason = (state is WidgetDisplayState.NoUpcomingGame) ||
            (state is WidgetDisplayState.RecentFinalGame && state.nextGame == null) ||
            (state is WidgetDisplayState.LiveGame && state.nextGame == null)
        if (needsPostseason) {
            val postseasonGames = runCatching {
                EspnJsonParser.parseEventsResponse(httpGet(teamScheduleUrl(team.id, seasonType = 3)))
            }.getOrDefault(emptyList())
            if (postseasonGames.isNotEmpty()) {
                scheduleGames = scheduleGames + postseasonGames.map { it.withConferenceStandings(standings) }
                state = NbaGameSelector.selectWidgetState(
                    team = team,
                    scoreboardGames = scoreboardGames,
                    scheduleGames = scheduleGames,
                    now = now,
                    preferRecentFinal = true,
                    scheduleCutoffMinutesPht = scheduleCutoffMinutesPht,
                    keepFinalAfterCutoff = keepFinalAfterCutoff,
                )
            }
        }

        // Enrich live game with current top scorer on EVERY sync (fallback to cached on transient failure).
        if (state is WidgetDisplayState.LiveGame) {
            val gameId = state.game.id
            val summaryResult = runCatching {
                EspnJsonParser.parseTopScorer(
                    summaryJson = httpGet(gameSummaryUrl(gameId)),
                    preferredTeamId = team.id,
                )
            }
            val scorer = if (summaryResult.isSuccess) {
                summaryResult.getOrNull()?.also { parsed ->
                    cacheBestPerformer(gameId, parsed)
                }
            } else {
                getCachedBestPerformer(gameId)
            }
            state = state.copy(bestPerformer = scorer)
        }

        // Enrich finished game with best performer from boxscore summary (cached per eventId!).
        if (state is WidgetDisplayState.RecentFinalGame) {
            val gameId = state.game.id
            val cached = getCachedBestPerformer(gameId)
            val performer = cached ?: runCatching {
                EspnJsonParser.parseBestPerformer(
                    summaryJson = httpGet(gameSummaryUrl(gameId)),
                    preferredTeamId = team.id,
                )
            }.getOrNull()?.also { parsed ->
                cacheBestPerformer(gameId, parsed)
            }
            state = state.copy(bestPerformer = performer)
        }

        val nextTipOff = NbaGameSelector.findNextTipOff(
            team = team,
            scoreboardGames = scoreboardGames,
            scheduleGames = scheduleGames,
            now = now,
        )

        NbaFetchOutcome(
            displayState = state,
            nextTipOffInstant = nextTipOff,
        )
    }

    private fun NbaGame.withConferenceStandings(
        standings: Map<String, ConferenceStanding>,
    ): NbaGame {
        val homeStanding = standings[homeTeamId]
        val awayStanding = standings[awayTeamId]
        return copy(
            homeRecord = homeRecord.ifBlank { homeStanding?.record.orEmpty() },
            awayRecord = awayRecord.ifBlank { awayStanding?.record.orEmpty() },
            homeConferencePlace = homeStanding?.conferencePlace ?: homeConferencePlace,
            awayConferencePlace = awayStanding?.conferencePlace ?: awayConferencePlace,
        )
    }

    companion object {
        const val SCOREBOARD_URL =
            "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/scoreboard"
        const val STANDINGS_URL =
            "https://site.api.espn.com/apis/v2/sports/basketball/nba/standings"
        private const val STANDINGS_CACHE_TTL_MS = 15 * 60 * 1000L

        fun teamScheduleUrl(teamId: String, seasonType: Int? = null): String {
            val base = "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/teams/$teamId/schedule"
            return if (seasonType != null) "$base?seasontype=$seasonType" else base
        }

        fun gameSummaryUrl(eventId: String): String {
            return "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/summary?event=$eventId"
        }

        private suspend fun defaultHttpGet(urlString: String): String = withContext(Dispatchers.IO) {
            val url = URL(urlString)
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "CourtsideAndroid/1.0")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IOException("HTTP $code from NBA feed")
                }
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}

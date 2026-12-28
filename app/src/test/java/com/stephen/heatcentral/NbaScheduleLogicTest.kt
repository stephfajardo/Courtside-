package com.stephen.heatcentral

import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.CachedConferenceStandings
import com.stephen.heatcentral.data.EspnJsonParser
import com.stephen.heatcentral.data.GameState
import com.stephen.heatcentral.data.GlassIntensity
import com.stephen.heatcentral.data.NbaApiClient
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.NbaGameSelector
import com.stephen.heatcentral.data.NbaTeams
import com.stephen.heatcentral.data.formatConferencePlace
import com.stephen.heatcentral.data.formatMatchTeamRecord
import com.stephen.heatcentral.data.formatNextGameMetaLine
import com.stephen.heatcentral.data.formatScoreboardRecord
import com.stephen.heatcentral.data.formatScoreboardTopScorer
import com.stephen.heatcentral.data.formatTeamNameTwoLines
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.WidgetDisplayState
import com.stephen.heatcentral.data.WidgetThemePreset
import com.stephen.heatcentral.data.WidgetThemeResolver
import com.stephen.heatcentral.widget.NbaWidgetSyncWorker
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

class NbaScheduleLogicTest {

    private fun sampleGame(
        id: String,
        startIso: String,
        state: GameState,
        homeId: String = NbaTeams.HEAT.id,
        awayId: String = "2",
        homeScore: String = "0",
        awayScore: String = "0",
        venue: String = "",
        broadcast: String = "",
        statusText: String = "",
        period: Int = 0,
        displayClock: String = "",
    ): NbaGame = NbaGame(
        id = id,
        startTime = Instant.parse(startIso),
        state = state,
        statusText = statusText,
        period = period,
        displayClock = displayClock,
        homeTeamId = homeId,
        homeAbbreviation = NbaTeams.findById(homeId)?.abbreviation ?: "HOM",
        homeName = NbaTeams.findById(homeId)?.name ?: "Home",
        homeScore = homeScore,
        homeColorHex = "#98002E",
        homeRecord = "",
        homeLogoUrl = NbaTeams.logoUrlForTeamId(homeId),
        awayTeamId = awayId,
        awayAbbreviation = NbaTeams.findById(awayId)?.abbreviation ?: "AWY",
        awayName = NbaTeams.findById(awayId)?.name ?: "Away",
        awayScore = awayScore,
        awayColorHex = "#007A33",
        awayRecord = "",
        awayLogoUrl = NbaTeams.logoUrlForTeamId(awayId),
        venue = venue,
        broadcast = broadcast,
    )

    @Test
    fun requestedTeamPrimaryColorsAreUsed() {
        assertEquals("#753BBD", NbaTeams.findById("26")?.primaryColorHex)
        assertEquals("#FDBB30", NbaTeams.findById("11")?.primaryColorHex)
        assertEquals("#00788C", NbaTeams.findById("30")?.primaryColorHex)
    }

    @Test
    fun all30NbaTeamsHaveUniqueIdsAbbreviationsAndLogoUrls() {
        assertEquals(30, NbaTeams.ALL.size)
        assertEquals(30, NbaTeams.ALL.map { it.id }.toSet().size)
        assertEquals(30, NbaTeams.ALL.map { it.abbreviation }.toSet().size)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/mia.png", NbaTeams.HEAT.logoUrl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/gs.png", NbaTeams.findById("9")?.logoUrl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/no.png", NbaTeams.findById("3")?.logoUrl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/ny.png", NbaTeams.findById("18")?.logoUrl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/sa.png", NbaTeams.findById("24")?.logoUrl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/utah.png", NbaTeams.findById("26")?.logoUrl)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/wsh.png", NbaTeams.findById("27")?.logoUrl)
    }

    @Test
    fun liveGameTakesPriorityOverRecentFinalAndNextGame() {
        val now = Instant.parse("2026-12-24T04:30:00Z")
        val recentFinal = sampleGame(
            id = "final-1",
            startIso = "2026-12-23T00:30:00Z",
            state = GameState.POST,
            homeScore = "112",
            awayScore = "105",
        )
        val live = sampleGame(
            id = "live-1",
            startIso = "2026-12-24T03:00:00Z",
            state = GameState.LIVE,
            homeScore = "77",
            awayScore = "73",
            period = 3,
            displayClock = "5:12",
        )
        val future = sampleGame(
            id = "future-1",
            startIso = "2026-12-25T00:30:00Z",
            state = GameState.PRE,
        )

        val result = NbaGameSelector.selectWidgetState(
            team = NbaTeams.HEAT,
            scoreboardGames = listOf(live),
            scheduleGames = listOf(recentFinal, future),
            now = now,
        )

        assertTrue(result is WidgetDisplayState.LiveGame)
        assertEquals("live-1", (result as WidgetDisplayState.LiveGame).game.id)
        assertEquals("Q3 • 5:12", PhtScheduleFormatter.formatLiveStatus(result.game))
    }

    @Test
    fun recentFinalShowsWinLossAndAttachesNextGameAfter3PmPht() {
        // 2026-12-24 1:30 PM PHT = 05:30Z -> cutoff = 15:00 PHT = 07:00Z
        val now = Instant.parse("2026-12-24T05:30:00Z")
        val finished = sampleGame(
            id = "final-heat-win",
            startIso = "2026-12-24T00:30:00Z", // 8:30 AM PHT
            state = GameState.POST,
            homeId = NbaTeams.HEAT.id,
            awayId = "4",
            homeScore = "116",
            awayScore = "108",
        )
        val earlyPre = sampleGame(
            id = "too-early",
            startIso = "2026-12-24T06:30:00Z", // 2:30 PM PHT (before 3PM)
            state = GameState.PRE,
        )
        val nextAfter3Pm = sampleGame(
            id = "next-ok",
            startIso = "2026-12-25T00:30:00Z", // Dec 25 8:30 AM PHT
            state = GameState.PRE,
        )

        val result = NbaGameSelector.selectWidgetState(
            team = NbaTeams.HEAT,
            scoreboardGames = emptyList(),
            scheduleGames = listOf(finished, earlyPre, nextAfter3Pm),
            now = now,
            preferRecentFinal = true,
        )

        assertTrue(result is WidgetDisplayState.RecentFinalGame)
        val finalState = result as WidgetDisplayState.RecentFinalGame
        assertEquals("final-heat-win", finalState.game.id)
        assertEquals(true, finalState.isWin)
        assertEquals("too-early", finalState.nextGame?.id)
    }

    @Test
    fun configuredCutoffSwitchesRecentFinalToNextScheduledGame() {
        val now = Instant.parse("2026-12-24T07:00:00Z") // 3:00 PM PHT
        val finished = sampleGame(
            id = "final-heat",
            startIso = "2026-12-24T00:30:00Z",
            state = GameState.POST,
            homeScore = "116",
            awayScore = "108",
        )
        val next = sampleGame(
            id = "next-game",
            startIso = "2026-12-25T00:30:00Z",
            state = GameState.PRE,
        )

        val result = NbaGameSelector.selectWidgetState(
            team = NbaTeams.HEAT,
            scoreboardGames = emptyList(),
            scheduleGames = listOf(finished, next),
            now = now,
        )

        assertTrue(result is WidgetDisplayState.NextScheduledGame)
        assertEquals("next-game", (result as WidgetDisplayState.NextScheduledGame).game.id)
    }

    @Test
    fun keepFinalOptionPreservesPriorScoreAfterConfiguredCutoff() {
        val now = Instant.parse("2026-12-24T08:00:00Z") // 4:00 PM PHT
        val finished = sampleGame(
            id = "final-heat",
            startIso = "2026-12-24T00:30:00Z",
            state = GameState.POST,
            homeScore = "116",
            awayScore = "108",
        )
        val next = sampleGame(
            id = "next-game",
            startIso = "2026-12-25T00:30:00Z",
            state = GameState.PRE,
        )

        val result = NbaGameSelector.selectWidgetState(
            team = NbaTeams.HEAT,
            scoreboardGames = emptyList(),
            scheduleGames = listOf(finished, next),
            now = now,
            keepFinalAfterCutoff = true,
        )

        assertTrue(result is WidgetDisplayState.RecentFinalGame)
        assertEquals("final-heat", (result as WidgetDisplayState.RecentFinalGame).game.id)
        assertEquals("next-game", result.nextGame?.id)
    }

    @Test
    fun skipsPreGameBefore3PmPhtWhenNoRecentFinal() {
        val now = Instant.parse("2026-12-24T04:30:00Z")
        val preBefore3Pm = sampleGame("early-pre", "2026-12-24T06:00:00Z", GameState.PRE)
        val exact3Pm = sampleGame("exact-3pm", "2026-12-24T07:00:00Z", GameState.PRE)
        val nextDayMorning = sampleGame("next-day", "2026-12-25T00:30:00Z", GameState.PRE)

        val result = NbaGameSelector.selectWidgetState(
            team = NbaTeams.HEAT,
            scoreboardGames = listOf(preBefore3Pm, exact3Pm),
            scheduleGames = listOf(preBefore3Pm, exact3Pm, nextDayMorning),
            now = now,
            preferRecentFinal = false,
        )

        assertTrue(result is WidgetDisplayState.NextScheduledGame)
        assertEquals("next-day", (result as WidgetDisplayState.NextScheduledGame).game.id)
    }

    @Test
    fun configuredPhtCutoffControlsNextGameAndNextDailyUpdate() {
        val now = Instant.parse("2026-12-24T09:00:00Z") // 5:00 PM PHT
        val beforeCutoff = sampleGame("before-cutoff", "2026-12-24T10:00:00Z", GameState.PRE)
        val afterCutoff = sampleGame("after-cutoff", "2026-12-24T11:00:00Z", GameState.PRE)

        val result = NbaGameSelector.selectWidgetState(
            team = NbaTeams.HEAT,
            scoreboardGames = emptyList(),
            scheduleGames = listOf(beforeCutoff, afterCutoff),
            now = now,
            preferRecentFinal = false,
            scheduleCutoffMinutesPht = 18 * 60 + 30,
        ) as WidgetDisplayState.NextScheduledGame

        assertEquals("after-cutoff", result.game.id)
        assertEquals("18:30", result.cutoffPht.toLocalTime().toString())
        assertEquals("6:30 PM PHT", PhtScheduleFormatter.formatScheduleCutoffTimePht(18 * 60 + 30))
        assertEquals(
            Instant.parse("2026-12-24T10:30:00Z"),
            PhtScheduleFormatter.nextDailyUpdatePht(now, 18 * 60 + 30).toInstant(),
        )
        assertEquals(
            Instant.parse("2026-12-25T10:30:00Z"),
            PhtScheduleFormatter.nextDailyUpdatePht(Instant.parse("2026-12-24T11:00:00Z"), 18 * 60 + 30).toInstant(),
        )
    }

    @Test
    fun formatsRecordAndConferencePlaceSeparately() {
        assertEquals("21-11", formatMatchTeamRecord("21-11"))
        assertEquals("W-L —", formatMatchTeamRecord(""))
        assertEquals("1st (East)", formatConferencePlace("14", 1))
        assertEquals("9th (West)", formatConferencePlace("9", 9))
    }

    @Test
    fun parsesConferenceStandingsByTeamIdAndPlayoffSeed() {
        val json = """
            {
              "children": [{
                "standings": {
                  "entries": [{
                    "team": { "id": "14" },
                    "stats": [
                      { "name": "wins", "value": 21 },
                      { "name": "losses", "value": 11 },
                      { "name": "playoffSeed", "value": 4 }
                    ]
                  }]
                }
              }]
            }
        """.trimIndent()

        val standing = EspnJsonParser.parseConferenceStandings(json).getValue("14")
        assertEquals("21-11", standing.record)
        assertEquals(4, standing.conferencePlace)
    }

    @Test
    fun parsesEspnBoxscoreBestPerformerUsingDynamicLabels() {
        val summaryJson = """
        {
          "boxscore": {
            "players": [
              {
                "team": { "id": "14", "abbreviation": "MIA" },
                "statistics": [{
                  "labels": ["MIN","PTS","FG","3PT","FT","REB","AST","TO","STL","BLK","OREB","DREB","PF","+/-"],
                  "athletes": [
                    {
                      "didNotPlay": true,
                      "athlete": { "displayName": "Bench DNP", "shortName": "B. DNP" },
                      "stats": []
                    },
                    {
                      "didNotPlay": false,
                      "athlete": { "displayName": "Role Player", "shortName": "R. Player" },
                      "stats": ["18","8","3-6","2-3","0-0","2","1","0","0","0","0","2","1","+2"]
                    },
                    {
                      "didNotPlay": false,
                      "athlete": { "displayName": "Tyler Herro", "shortName": "T. Herro" },
                      "stats": ["36","31","11-20","5-9","4-4","6","7","2","2","0","1","5","2","+14"]
                    }
                  ]
                }]
              },
              {
                "team": { "id": "4", "abbreviation": "CHI" },
                "statistics": [{
                  "labels": ["MIN","PTS","FG","3PT","FT","REB","AST","TO","STL","BLK","OREB","DREB","PF","+/-"],
                  "athletes": [
                    {
                      "didNotPlay": false,
                      "athlete": { "displayName": "Zach LaVine", "shortName": "Z. LaVine" },
                      "stats": ["35","24","9-19","3-8","3-3","4","5","3","1","0","0","4","2","-6"]
                    }
                  ]
                }]
              }
            ]
          }
        }
        """.trimIndent()

        val mvp = EspnJsonParser.parseBestPerformer(summaryJson, preferredTeamId = "14")
        assertNotNull(mvp)
        assertEquals("Tyler Herro", mvp!!.name)
        assertEquals("MIA", mvp.teamAbbreviation)
        assertEquals(31, mvp.points)
        assertEquals(6, mvp.rebounds)
        assertEquals(7, mvp.assists)
        assertEquals(2, mvp.steals)
        val extras = mvp.notableExtras(maxCount = 3)
        assertTrue(extras.contains("2 STL"))
        assertTrue(extras.contains("5-9 3PT"))
        assertTrue(extras.contains("+14 +/-"))
    }

    @Test
    fun parsesPostponedAndObjectScoreAndLogo() {
        val json = """
        {
          "events": [
            {
              "id": "501",
              "date": "2026-12-25T00:30Z",
              "competitions": [{
                "date": "2026-12-25T00:30Z",
                "status": {
                  "type": { "state": "pre", "name": "STATUS_POSTPONED", "shortDetail": "Postponed" }
                },
                "competitors": [
                  {
                    "id": "14",
                    "homeAway": "home",
                    "score": { "value": 0.0, "displayValue": "0" },
                    "linescores": [{ "displayValue": "25" }, { "value": 22 }],
                    "records": [{ "name": "overall", "summary": "22-10" }],
                    "team": { "id": "14", "abbreviation": "MIA", "logo": "https://a.espncdn.com/i/teamlogos/nba/500/mia.png" }
                  },
                  {
                    "id": "9",
                    "homeAway": "away",
                    "score": "0",
                    "linescores": [{ "displayValue": "27" }, { "displayValue": "24" }],
                    "records": [{ "name": "overall", "summary": "18-14" }],
                    "team": { "id": "9", "abbreviation": "GS" }
                  }
                ]
              }]
            }
          ]
        }
        """.trimIndent()

        val games = EspnJsonParser.parseEventsResponse(json)
        assertEquals(1, games.size)
        assertEquals(GameState.POSTPONED, games[0].state)
        assertEquals("GSW", games[0].awayAbbreviation)
        assertEquals(listOf("25", "22"), games[0].homeQuarterScores)
        assertEquals(listOf("27", "24"), games[0].awayQuarterScores)
        assertEquals("22-10", games[0].homeRecord)
        assertEquals("18-14", games[0].awayRecord)
        assertEquals("https://a.espncdn.com/i/teamlogos/nba/500/gs.png", games[0].awayLogoUrl)
    }

    @Test
    fun apiClientCachesBestPerformerAcrossRefreshes() = runTest {
        var summaryFetchCount = 0
        val scheduleJson = """
        {
          "events": [{
            "id": "final-99",
            "date": "2026-12-24T00:30Z",
            "competitions": [{
              "date": "2026-12-24T00:30Z",
              "status": { "type": { "state": "post", "completed": true, "shortDetail": "Final" } },
              "competitors": [
                { "id": "14", "homeAway": "home", "score": { "displayValue": "110" }, "team": { "id": "14", "abbreviation": "MIA" } },
                { "id": "2", "homeAway": "away", "score": { "displayValue": "102" }, "team": { "id": "2", "abbreviation": "BOS" } }
              ]
            }]
          }]
        }
        """.trimIndent()
        val summaryJson = """
        {
          "boxscore": {
            "players": [{
              "team": { "id": "14", "abbreviation": "MIA" },
              "statistics": [{
                "labels": ["MIN","PTS","REB","AST","STL","BLK","TO"],
                "athletes": [{
                  "didNotPlay": false,
                  "athlete": { "displayName": "Bam Adebayo", "shortName": "B. Adebayo" },
                  "stats": ["34","25","12","5","1","2","1"]
                }]
              }]
            }]
          }
        }
        """.trimIndent()

        val cache = HashMap<String, BestPerformer>()
        val client = NbaApiClient(
            httpGet = { url ->
                when {
                    url.contains("summary?event=final-99") -> {
                        summaryFetchCount++
                        summaryJson
                    }
                    url.contains("teams/14/schedule") -> scheduleJson
                    else -> """{"events":[]}"""
                }
            },
            nowProvider = { Instant.parse("2026-12-24T05:30:00Z") },
            getCachedBestPerformer = { cache[it] },
            cacheBestPerformer = { id, performer -> cache[id] = performer },
        )

        val first = client.fetchWidgetState(NbaTeams.HEAT) as WidgetDisplayState.RecentFinalGame
        val second = client.fetchWidgetState(NbaTeams.HEAT) as WidgetDisplayState.RecentFinalGame
        assertEquals("Bam Adebayo", first.bestPerformer?.name)
        assertEquals("Bam Adebayo", second.bestPerformer?.name)
        assertEquals(1, summaryFetchCount)

        val errClient = NbaApiClient(httpGet = { throw IOException("offline") })
        assertTrue(errClient.fetchWidgetState(NbaTeams.HEAT) is WidgetDisplayState.Error)
    }

    @Test
    fun apiClientAddsStandingsToMatchAndUsesFreshStandingsCache() = runTest {
        val scheduleJson = """
            {
              "events": [{
                "id": "final-standings",
                "date": "2026-12-24T00:30Z",
                "competitions": [{
                  "date": "2026-12-24T00:30Z",
                  "status": { "type": { "state": "post", "completed": true, "shortDetail": "Final" } },
                  "competitors": [
                    { "id": "14", "homeAway": "home", "score": "110", "team": { "id": "14", "abbreviation": "MIA" } },
                    { "id": "2", "homeAway": "away", "score": "102", "team": { "id": "2", "abbreviation": "BOS" } }
                  ]
                }]
              }]
            }
        """.trimIndent()
        val standingsJson = """
            {
              "children": [{
                "standings": { "entries": [
                  { "team": { "id": "14" }, "stats": [
                    { "name": "wins", "value": 21 },
                    { "name": "losses", "value": 11 },
                    { "name": "playoffSeed", "value": 4 }
                  ] },
                  { "team": { "id": "2" }, "stats": [
                    { "name": "wins", "value": 18 },
                    { "name": "losses", "value": 14 },
                    { "name": "playoffSeed", "value": 6 }
                  ] }
                ] }
              }]
            }
        """.trimIndent()
        var standingsFetchCount = 0
        var cachedStandings: CachedConferenceStandings? = null
        val client = NbaApiClient(
            httpGet = { url ->
                when {
                    url == NbaApiClient.STANDINGS_URL -> {
                        standingsFetchCount++
                        standingsJson
                    }
                    url.contains("teams/14/schedule") -> scheduleJson
                    else -> """{"events":[]}"""
                }
            },
            nowProvider = { Instant.parse("2026-12-24T05:30:00Z") },
            getCachedConferenceStandings = { cachedStandings },
            cacheConferenceStandings = { cachedStandings = it },
        )

        repeat(2) {
            val state = client.fetchWidgetState(NbaTeams.HEAT) as WidgetDisplayState.RecentFinalGame
            assertEquals("21-11", state.game.homeRecord)
            assertEquals(4, state.game.homeConferencePlace)
            assertEquals("18-14", state.game.awayRecord)
            assertEquals(6, state.game.awayConferencePlace)
        }
        assertEquals(1, standingsFetchCount)
    }

    @Test
    fun themeResolverAdaptsToPresetsAndFrostIntensity() {
        val heatDynamic = WidgetThemeResolver.resolve(WidgetThemePreset.TEAM_DYNAMIC, NbaTeams.HEAT, GlassIntensity.BALANCED)
        val courtside = WidgetThemeResolver.resolve(WidgetThemePreset.COURTSIDE, NbaTeams.HEAT, GlassIntensity.BOLD)
        val subtle = WidgetThemeResolver.resolve(WidgetThemePreset.TEAM_DYNAMIC, NbaTeams.HEAT, GlassIntensity.SUBTLE)

        val celtics = NbaTeams.ALL.first { it.abbreviation == "BOS" }
        val celticsDynamic = WidgetThemeResolver.resolve(
            WidgetThemePreset.TEAM_DYNAMIC,
            celtics,
            GlassIntensity.BALANCED,
        )

        assertNotEquals(heatDynamic.primaryColor, courtside.primaryColor)
        assertNotEquals(heatDynamic.glassSurface, subtle.glassSurface)
        assertEquals(0xFFFFFFFFL, heatDynamic.textPrimary)
        assertEquals(0xFF080808L, heatDynamic.appBackground)
        assertEquals(heatDynamic.appBackground, celticsDynamic.appBackground)
        assertNotEquals(heatDynamic.primaryColor, celticsDynamic.primaryColor)
        assertEquals(WidgetThemePreset.COURTSIDE, WidgetThemePreset.fromId("heat_vice"))
        assertNotEquals(NbaTeams.HEAT, NbaTeams.DEFAULT)
    }

    @Test
    fun widgetGlassSurfacesUseHalfOpacityAcrossIntensitySettings() {
        for (intensity in GlassIntensity.entries) {
            val palette = WidgetThemeResolver.resolveForWidget(
                WidgetThemePreset.TEAM_DYNAMIC,
                NbaTeams.HEAT,
                intensity,
            )

            assertEquals(0x80L, palette.glassSurface ushr 24)
            assertEquals(0x80L, palette.glassSurfaceStrong ushr 24)
        }
    }

    @Test
    fun formatsCompactLiveClockAcrossAllGamePhases() {
        val q1 = sampleGame("1", "2026-12-26T00:00:00Z", GameState.LIVE, period = 1, displayClock = "8:15", statusText = "8:15 - 1st")
        val endQ1 = sampleGame("2", "2026-12-26T00:00:00Z", GameState.LIVE, period = 1, displayClock = "0.0", statusText = "End of 1st")
        val half = sampleGame("3", "2026-12-26T00:00:00Z", GameState.LIVE, period = 2, displayClock = "0.0", statusText = "Halftime")
        val q3 = sampleGame("4", "2026-12-26T00:00:00Z", GameState.LIVE, period = 3, displayClock = "5:42", statusText = "5:42 - 3rd")
        val q4 = sampleGame("5", "2026-12-26T00:00:00Z", GameState.LIVE, period = 4, displayClock = "0:42", statusText = "0:42 - 4th")
        val ot1 = sampleGame("6", "2026-12-26T00:00:00Z", GameState.LIVE, period = 5, displayClock = "2:10", statusText = "2:10 - OT")
        val ot2 = sampleGame("7", "2026-12-26T00:00:00Z", GameState.LIVE, period = 6, displayClock = "1:05", statusText = "1:05 - 2OT")
        val endOt2 = sampleGame("8", "2026-12-26T00:00:00Z", GameState.LIVE, period = 6, displayClock = "0.0", statusText = "End of 2nd OT")

        assertEquals("Q1 8:15", PhtScheduleFormatter.formatLiveClockCompact(q1))
        assertEquals("END Q1", PhtScheduleFormatter.formatLiveClockCompact(endQ1))
        assertEquals("HALF", PhtScheduleFormatter.formatLiveClockCompact(half))
        assertEquals("Q3 5:42", PhtScheduleFormatter.formatLiveClockCompact(q3))
        assertEquals("Q4 0:42", PhtScheduleFormatter.formatLiveClockCompact(q4))
        assertEquals("OT 2:10", PhtScheduleFormatter.formatLiveClockCompact(ot1))
        assertEquals("2OT 1:05", PhtScheduleFormatter.formatLiveClockCompact(ot2))
        assertEquals("END 2OT", PhtScheduleFormatter.formatLiveClockCompact(endOt2))
    }

    @Test
    fun formatsScoreboardRecordTopScorerAndNextGameBanner() {
        assertEquals("20 - 11", formatScoreboardRecord("20-11"))
        assertEquals("— - —", formatScoreboardRecord(""))

        val performer = BestPerformer(
            name = "Jayson Tatum",
            shortName = "J. Tatum",
            teamId = "2",
            teamAbbreviation = "BOS",
            points = 30,
            rebounds = 4,
            assists = 9,
        )
        assertEquals("J. TATUM" to "30 pts 4 Rebs 9 ast", formatScoreboardTopScorer(performer))

        // 2026-12-28 07:00 AM PHT = 2026-12-27T23:00:00Z
        val nextHome = sampleGame(
            id = "next-cha",
            startIso = "2026-12-27T23:00:00Z",
            state = GameState.PRE,
            homeId = NbaTeams.HEAT.id,
            awayId = "30", // CHA
        )
        assertEquals(
            "NEXT VS CHA: Mon, Dec 28 - 7:00 am PHT",
            PhtScheduleFormatter.formatNextGameBanner(nextHome, NbaTeams.HEAT.id),
        )
    }

    @Test
    fun parseTopScorerRanksByPointsAcrossBothTeamsAndSkipsZeroStats() {
        val summaryWithScorers = """
        {
          "boxscore": {
            "players": [
              {
                "team": { "id": "14", "abbreviation": "MIA" },
                "statistics": [{
                  "labels": ["MIN","PTS","REB","AST","STL","BLK","TO"],
                  "athletes": [{
                    "didNotPlay": false,
                    "athlete": { "displayName": "Bam Adebayo", "shortName": "B. Adebayo" },
                    "stats": ["28","18","12","8","3","2","0"]
                  }]
                }]
              },
              {
                "team": { "id": "2", "abbreviation": "BOS" },
                "statistics": [{
                  "labels": ["MIN","PTS","REB","AST","STL","BLK","TO"],
                  "athletes": [{
                    "didNotPlay": false,
                    "athlete": { "displayName": "Jayson Tatum", "shortName": "J. Tatum" },
                    "stats": ["29","30","4","2","0","0","2"]
                  }]
                }]
              }
            ]
          }
        }
        """.trimIndent()

        // Top scorer strictly picks Tatum (30 pts) even though Bam has higher impactScore
        val top = EspnJsonParser.parseTopScorer(summaryWithScorers, preferredTeamId = "14")
        assertNotNull(top)
        assertEquals("Jayson Tatum", top!!.name)
        assertEquals(30, top.points)

        val emptySummary = """
        {
          "boxscore": {
            "players": [{
              "team": { "id": "14", "abbreviation": "MIA" },
              "statistics": [{
                "labels": ["MIN","PTS","REB","AST"],
                "athletes": [{
                  "didNotPlay": false,
                  "athlete": { "displayName": "Starter One", "shortName": "S. One" },
                  "stats": ["1","0","0","0"]
                }]
              }]
            }]
          }
        }
        """.trimIndent()
        assertNull(EspnJsonParser.parseTopScorer(emptySummary, preferredTeamId = "14"))
    }

    @Test
    fun apiClientRefreshesLiveTopScorerEverySyncAndAttachesNextGame() = runTest {
        var summaryCall = 0
        val scoreboardJson = """
        {
          "events": [{
            "id": "live-42",
            "date": "2026-12-26T00:00Z",
            "competitions": [{
              "date": "2026-12-26T00:00Z",
              "status": { "period": 3, "displayClock": "5:42", "type": { "state": "in", "shortDetail": "5:42 - 3rd" } },
              "competitors": [
                { "id": "2", "homeAway": "home", "score": "78", "linescores": [{"value": 24},{"value": 28},{"value": 26}], "team": { "id": "2", "abbreviation": "BOS" } },
                { "id": "14", "homeAway": "away", "score": "75", "linescores": [{"value": 22},{"value": 27},{"value": 26}], "team": { "id": "14", "abbreviation": "MIA" } }
              ]
            }]
          }]
        }
        """.trimIndent()
        val scheduleJson = """
        {
          "events": [{
            "id": "next-cha",
            "date": "2026-12-27T23:00Z",
            "competitions": [{
              "date": "2026-12-27T23:00Z",
              "status": { "type": { "state": "pre", "shortDetail": "Scheduled" } },
              "competitors": [
                { "id": "14", "homeAway": "home", "score": "0", "team": { "id": "14", "abbreviation": "MIA" } },
                { "id": "30", "homeAway": "away", "score": "0", "team": { "id": "30", "abbreviation": "CHA" } }
              ]
            }]
          }]
        }
        """.trimIndent()
        val summaryFirst = """
        {
          "boxscore": { "players": [{ "team": { "id": "2", "abbreviation": "BOS" }, "statistics": [{ "labels": ["PTS","REB","AST"], "athletes": [{ "didNotPlay": false, "athlete": { "displayName": "Jayson Tatum", "shortName": "J. Tatum" }, "stats": ["22","3","5"] }] }] }] }
        }
        """.trimIndent()
        val summarySecond = """
        {
          "boxscore": { "players": [{ "team": { "id": "2", "abbreviation": "BOS" }, "statistics": [{ "labels": ["PTS","REB","AST"], "athletes": [{ "didNotPlay": false, "athlete": { "displayName": "Jayson Tatum", "shortName": "J. Tatum" }, "stats": ["30","4","9"] }] }] }] }
        }
        """.trimIndent()
        val cache = mutableMapOf<String, BestPerformer>()
        val client = NbaApiClient(
            httpGet = { url ->
                when {
                    url.contains("summary?event=live-42") -> {
                        summaryCall++
                        if (summaryCall == 1) summaryFirst else summarySecond
                    }
                    url.contains("teams/14/schedule") -> scheduleJson
                    else -> scoreboardJson
                }
            },
            nowProvider = { Instant.parse("2026-12-26T01:00:00Z") },
            getCachedBestPerformer = { cache[it] },
            cacheBestPerformer = { id, p -> cache[id] = p },
        )

        val first = client.fetchWidgetState(NbaTeams.HEAT) as WidgetDisplayState.LiveGame
        val second = client.fetchWidgetState(NbaTeams.HEAT) as WidgetDisplayState.LiveGame
        assertEquals(2, summaryCall)
        assertEquals(22, first.bestPerformer?.points)
        assertEquals(30, second.bestPerformer?.points)
        assertEquals("next-cha", first.nextGame?.id)
    }

    @Test
    fun formatsNextGameTeamTwoLinesMetaAndPhtDates() {
        assertEquals("MIAMI" to "HEAT", formatTeamNameTwoLines("14", "Heat"))
        assertEquals("MINNESOTA" to "TIMBERWOLVES", formatTeamNameTwoLines("16", "Timberwolves"))
        assertEquals("PORTLAND" to "TRAIL BLAZERS", formatTeamNameTwoLines("22", "Portland Trail Blazers"))
        assertEquals("CUSTOM" to "SQUAD ONE", formatTeamNameTwoLines("999", "Custom Squad One"))

        // Dec 27 2026 11:58 AM PHT (03:58Z) -> Tomorrow Dec 28 3:30 AM PHT (Dec 27 19:30Z) = 15h 32m
        val now = Instant.parse("2026-12-27T03:58:00Z")
        val tomorrowGame = Instant.parse("2026-12-27T19:30:00Z")
        assertEquals("Tomorrow • 3:30 AM PHT", PhtScheduleFormatter.formatGameTimePht(tomorrowGame, now))
        assertEquals("in 15h 32m • Target Center", formatNextGameMetaLine(tomorrowGame, "Target Center", now))

        val todayGame = Instant.parse("2026-12-27T08:00:00Z") // 4:00 PM PHT same day
        assertEquals("Today • 4:00 PM PHT", PhtScheduleFormatter.formatGameTimePht(todayGame, now))

        val laterGame = Instant.parse("2026-12-30T00:00:00Z") // Wed, Dec 30 8:00 AM PHT
        assertEquals("Wed, Dec 30 • 8:00 AM PHT", PhtScheduleFormatter.formatGameTimePht(laterGame, now))
    }

    @Test
    fun countdownRedrawDelayAdaptsToTipOffProximity() {
        val now = Instant.parse("2026-12-27T10:00:00Z")
        assertEquals(3L, NbaWidgetSyncWorker.nextCountdownRefreshDelayMinutes(now.plusSeconds(10 * 60), now))
        assertEquals(5L, NbaWidgetSyncWorker.nextCountdownRefreshDelayMinutes(now.plusSeconds(45 * 60), now))
        assertEquals(10L, NbaWidgetSyncWorker.nextCountdownRefreshDelayMinutes(now.plusSeconds(90 * 60), now))
        assertEquals(15L, NbaWidgetSyncWorker.nextCountdownRefreshDelayMinutes(now.plusSeconds(15 * 60 * 60), now))
        assertEquals(30L, NbaWidgetSyncWorker.nextCountdownRefreshDelayMinutes(now.plusSeconds(36 * 60 * 60), now))
    }
}

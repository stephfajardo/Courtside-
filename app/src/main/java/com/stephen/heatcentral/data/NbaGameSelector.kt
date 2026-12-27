package com.stephen.heatcentral.data

import java.time.Instant

object NbaGameSelector {
    /**
     * Selects what the widget should display for [team] at [now]:
     * 1. If the team currently has a LIVE game (preferring live scoreboard data), show it immediately.
     * 2. Otherwise, keep the most recent FINAL visible until the configured PHT cutoff, with a peek
     *    at the next scheduled game. Once the cutoff passes, show that scheduled game.
     * 3. Otherwise, show a postponed notice (if applicable) or the next scheduled game.
     */
    fun selectWidgetState(
        team: NbaTeam,
        scoreboardGames: List<NbaGame>,
        scheduleGames: List<NbaGame>,
        now: Instant,
        preferRecentFinal: Boolean = true,
        bestPerformerProvider: ((NbaGame) -> BestPerformer?)? = null,
        scheduleCutoffMinutesPht: Int = PhtScheduleFormatter.DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT,
        keepFinalAfterCutoff: Boolean = false,
    ): WidgetDisplayState {
        val mergedById = LinkedHashMap<String, NbaGame>()
        for (game in scheduleGames) {
            if (game.involves(team.id)) {
                mergedById[game.id] = game
            }
        }
        for (game in scoreboardGames) {
            if (game.involves(team.id)) {
                val existing = mergedById[game.id]
                mergedById[game.id] = existing?.let { mergePreservingDetails(game, it) } ?: game
            }
        }

        val teamGames = mergedById.values.toList()

        val previewGame = teamGames
            .asSequence()
            .filter { it.state == GameState.PRE && it.startTime.isAfter(now) }
            .minByOrNull { it.startTime }

        // 1. Live game ALWAYS takes top priority.
        val liveGame = teamGames
            .asSequence()
            .filter { it.state == GameState.LIVE }
            .minByOrNull { it.startTime }

        if (liveGame != null) {
            return WidgetDisplayState.LiveGame(
                team = team,
                game = liveGame,
                updatedAt = now,
                bestPerformer = bestPerformerProvider?.invoke(liveGame),
                nextGame = previewGame,
            )
        }

        val cutoffPht = PhtScheduleFormatter.nextGameCutoffPht(now, scheduleCutoffMinutesPht)
        val cutoffInstant = cutoffPht.toInstant()

        val nextGame = teamGames
            .asSequence()
            .filter { (it.state == GameState.PRE) && it.startTime.isAfter(cutoffInstant) }
            .minByOrNull { it.startTime }

        // 2. Keep the final score visible until the configured cutoff, with an upcoming-game peek.
        if (preferRecentFinal) {
            val mostRecentFinal = teamGames
                .asSequence()
                .filter { (it.state == GameState.POST) && !it.startTime.isAfter(now.plusSeconds(3600)) }
                .maxByOrNull { it.startTime }

            val beforeConfiguredCutoff = now.atZone(PhtScheduleFormatter.MANILA_ZONE)
                .toLocalTime()
                .isBefore(
                    java.time.LocalTime.of(
                        scheduleCutoffMinutesPht / 60,
                        scheduleCutoffMinutesPht % 60,
                    ),
                )
            if (
                mostRecentFinal != null &&
                (beforeConfiguredCutoff || keepFinalAfterCutoff || nextGame == null)
            ) {
                return WidgetDisplayState.RecentFinalGame(
                    team = team,
                    game = mostRecentFinal,
                    bestPerformer = bestPerformerProvider?.invoke(mostRecentFinal),
                    nextGame = previewGame,
                    isWin = mostRecentFinal.isWinFor(team.id),
                    cutoffPht = cutoffPht,
                    updatedAt = now,
                )
            }
        }

        // 3. Postponed game fallback if there's a recently postponed matchup and no live/final result.
        val postponedGame = teamGames
            .asSequence()
            .filter { it.state == GameState.POSTPONED }
            .maxByOrNull { it.startTime }

        if (postponedGame != null && (nextGame == null || !postponedGame.startTime.isBefore(nextGame.startTime))) {
            return WidgetDisplayState.PostponedGame(
                team = team,
                game = postponedGame,
                nextGame = nextGame,
                cutoffPht = cutoffPht,
                updatedAt = now,
            )
        }

        // 4. Next scheduled game after the configured PHT cutoff.
        return if (nextGame != null) {
            WidgetDisplayState.NextScheduledGame(
                team = team,
                game = nextGame,
                cutoffPht = cutoffPht,
                updatedAt = now,
            )
        } else {
            WidgetDisplayState.NoUpcomingGame(
                team = team,
                cutoffPht = cutoffPht,
                updatedAt = now,
            )
        }
    }

    /**
     * Finds the earliest upcoming scheduled tip-off (regardless of 3PM cutoff) so background work
     * can wake up right when the next game starts and flip from Final/Next to Live automatically.
     */
    fun findNextTipOff(
        team: NbaTeam,
        scoreboardGames: List<NbaGame>,
        scheduleGames: List<NbaGame>,
        now: Instant,
    ): Instant? {
        return (scoreboardGames + scheduleGames)
            .asSequence()
            .filter { it.involves(team.id) && (it.state == GameState.PRE) && it.startTime.isAfter(now) }
            .minOfOrNull { it.startTime }
    }

    private fun mergePreservingDetails(primary: NbaGame, fallback: NbaGame): NbaGame {
        return primary.copy(
            homeRecord = primary.homeRecord.ifBlank { fallback.homeRecord },
            awayRecord = primary.awayRecord.ifBlank { fallback.awayRecord },
            homeLogoUrl = primary.homeLogoUrl.ifBlank { fallback.homeLogoUrl },
            awayLogoUrl = primary.awayLogoUrl.ifBlank { fallback.awayLogoUrl },
            venue = primary.venue.ifBlank { fallback.venue },
            broadcast = primary.broadcast.ifBlank { fallback.broadcast },
            homeQuarterScores = primary.homeQuarterScores.ifEmpty { fallback.homeQuarterScores },
            awayQuarterScores = primary.awayQuarterScores.ifEmpty { fallback.awayQuarterScores },
            homeAccentColorHex = primary.homeAccentColorHex.ifBlank { fallback.homeAccentColorHex },
            awayAccentColorHex = primary.awayAccentColorHex.ifBlank { fallback.awayAccentColorHex },
        )
    }
}

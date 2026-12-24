package com.stephen.heatcentral.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class GameState {
    PRE,
    LIVE,
    POST,
    POSTPONED,
}

data class BestPerformer(
    val name: String,
    val shortName: String,
    val teamId: String,
    val teamAbbreviation: String,
    val points: Int,
    val rebounds: Int,
    val assists: Int,
    val steals: Int = 0,
    val blocks: Int = 0,
    val turnovers: Int = 0,
    val fieldGoals: String = "",
    val threePointers: String = "",
    val plusMinus: String = "",
    val minutes: String = "",
) {
    /**
     * Computes concise secondary highlights (e.g., "3 STL", "2 BLK", "4-7 3PT", "+14").
     */
    fun notableExtras(maxCount: Int = 2): List<String> {
        val extras = mutableListOf<String>()
        if (steals >= 2) extras.add("$steals STL")
        if (blocks >= 2) extras.add("$blocks BLK")
        val madeThree = threePointers.substringBefore('-').toIntOrNull() ?: 0
        if (madeThree >= 3) extras.add("$threePointers 3PT")
        if (plusMinus.isNotBlank() && plusMinus != "0") extras.add("$plusMinus +/-")
        if (extras.isEmpty() && fieldGoals.isNotBlank()) extras.add("$fieldGoals FG")
        if (extras.isEmpty() && minutes.isNotBlank()) extras.add("$minutes MIN")
        return extras.take(maxCount)
    }

    val impactScore: Double
        get() = points + (rebounds * 1.2) + (assists * 1.5) + (steals * 3.0) + (blocks * 3.0) - turnovers
}

data class ConferenceStanding(
    val wins: Int,
    val losses: Int,
    val conferencePlace: Int?,
) {
    val record: String get() = "$wins-$losses"
}

data class CachedConferenceStandings(
    val teams: Map<String, ConferenceStanding>,
    val fetchedAtEpochMs: Long,
)

data class NbaGame(
    val id: String,
    val startTime: Instant,
    val state: GameState,
    val statusText: String,
    val period: Int,
    val displayClock: String,
    val homeTeamId: String,
    val homeAbbreviation: String,
    val homeName: String,
    val homeScore: String,
    val homeColorHex: String,
    val homeRecord: String,
    val homeLogoUrl: String = "",
    val awayTeamId: String,
    val awayAbbreviation: String,
    val awayName: String,
    val awayScore: String,
    val awayColorHex: String,
    val awayRecord: String,
    val awayLogoUrl: String = "",
    val venue: String,
    val broadcast: String,
    val homeQuarterScores: List<String> = emptyList(),
    val awayQuarterScores: List<String> = emptyList(),
    val homeConferencePlace: Int? = null,
    val awayConferencePlace: Int? = null,
) {
    fun involves(teamId: String): Boolean = (homeTeamId == teamId) || (awayTeamId == teamId)

    fun isHome(teamId: String): Boolean = homeTeamId == teamId

    fun isWinFor(teamId: String): Boolean? {
        val homePts = homeScore.toIntOrNull() ?: return null
        val awayPts = awayScore.toIntOrNull() ?: return null
        if (homePts == awayPts) return null
        return if (homeTeamId == teamId) homePts > awayPts else awayPts > homePts
    }

    fun opponentAbbreviation(teamId: String): String =
        if (homeTeamId == teamId) awayAbbreviation else homeAbbreviation

    fun opponentPrefix(teamId: String): String =
        if (homeTeamId == teamId) "vs" else "@"
}

fun formatMatchTeamRecord(record: String): String = record.ifBlank { "W-L —" }

fun formatConferencePlace(teamId: String, conferencePlace: Int?): String {
    val conference = when (NbaTeams.findById(teamId)?.conference) {
        Conference.EAST -> "East"
        Conference.WEST -> "West"
        null -> "—"
    }
    val place = conferencePlace?.takeIf { it > 0 }?.let { rank ->
        val suffix = when {
            rank % 100 in 11..13 -> "th"
            rank % 10 == 1 -> "st"
            rank % 10 == 2 -> "nd"
            rank % 10 == 3 -> "rd"
            else -> "th"
        }
        "$rank$suffix"
    } ?: "—"
    return "$place ($conference)"
}

sealed interface WidgetDisplayState {
    val team: NbaTeam

    data class Loading(override val team: NbaTeam) : WidgetDisplayState

    data class LiveGame(
        override val team: NbaTeam,
        val game: NbaGame,
        val updatedAt: Instant,
    ) : WidgetDisplayState

    data class RecentFinalGame(
        override val team: NbaTeam,
        val game: NbaGame,
        val bestPerformer: BestPerformer?,
        val nextGame: NbaGame?,
        val isWin: Boolean?,
        val cutoffPht: ZonedDateTime,
        val updatedAt: Instant,
    ) : WidgetDisplayState

    data class NextScheduledGame(
        override val team: NbaTeam,
        val game: NbaGame,
        val cutoffPht: ZonedDateTime,
        val updatedAt: Instant,
    ) : WidgetDisplayState

    data class PostponedGame(
        override val team: NbaTeam,
        val game: NbaGame,
        val nextGame: NbaGame?,
        val cutoffPht: ZonedDateTime,
        val updatedAt: Instant,
    ) : WidgetDisplayState

    data class NoUpcomingGame(
        override val team: NbaTeam,
        val cutoffPht: ZonedDateTime,
        val updatedAt: Instant,
    ) : WidgetDisplayState

    data class Error(
        override val team: NbaTeam,
        val message: String,
        val updatedAt: Instant,
    ) : WidgetDisplayState
}

object PhtScheduleFormatter {
    val MANILA_ZONE: ZoneId = ZoneId.of("Asia/Manila")
    const val MINUTES_PER_DAY_PHT: Int = 24 * 60
    const val DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT: Int = 15 * 60

    private val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val dateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val fullDateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d • h:mm a", Locale.US)

    fun nextGameCutoffPht(
        now: Instant,
        scheduleCutoffMinutesPht: Int = DEFAULT_SCHEDULE_CUTOFF_MINUTES_PHT,
    ): ZonedDateTime {
        val nowPht = now.atZone(MANILA_ZONE)
        val cutoffTime = localTimeFromMinutes(scheduleCutoffMinutesPht)
        val todayCutoffPht = nowPht.toLocalDate().atTime(cutoffTime).atZone(MANILA_ZONE)
        return if (nowPht.isAfter(todayCutoffPht)) nowPht else todayCutoffPht
    }

    fun nextDailyUpdatePht(
        now: Instant,
        scheduleCutoffMinutesPht: Int,
    ): ZonedDateTime {
        val nowPht = now.atZone(MANILA_ZONE)
        val todayUpdatePht = nowPht.toLocalDate()
            .atTime(localTimeFromMinutes(scheduleCutoffMinutesPht))
            .atZone(MANILA_ZONE)
        return if (todayUpdatePht.toInstant().isAfter(now)) todayUpdatePht else todayUpdatePht.plusDays(1)
    }

    fun formatScheduleCutoffTimePht(scheduleCutoffMinutesPht: Int): String =
        "${localTimeFromMinutes(scheduleCutoffMinutesPht).format(timeFormatter)} PHT"

    private fun localTimeFromMinutes(minutes: Int): LocalTime {
        require(minutes in 0 until MINUTES_PER_DAY_PHT) { "Schedule cutoff must be within a day" }
        return LocalTime.of(minutes / 60, minutes % 60)
    }

    fun formatGameTimePht(startTime: Instant, now: Instant): String {
        val gamePht = startTime.atZone(MANILA_ZONE)
        val todayPht: LocalDate = now.atZone(MANILA_ZONE).toLocalDate()
        val gameDate = gamePht.toLocalDate()
        val timeText = gamePht.format(timeFormatter)
        return when (gameDate) {
            todayPht -> "Today • $timeText PHT"
            todayPht.plusDays(1) -> "Tomorrow • $timeText PHT"
            else -> "${gamePht.format(fullDateTimeFormatter)} PHT"
        }
    }

    fun formatGameDateShortPht(startTime: Instant, now: Instant): String {
        val gamePht = startTime.atZone(MANILA_ZONE)
        val todayPht = now.atZone(MANILA_ZONE).toLocalDate()
        return when (gamePht.toLocalDate()) {
            todayPht -> "Today"
            todayPht.plusDays(1) -> "Tomorrow"
            todayPht.minusDays(1) -> "Yesterday"
            else -> gamePht.format(dateFormatter)
        }
    }

    fun formatTimeOnlyPht(startTime: Instant): String {
        return "${startTime.atZone(MANILA_ZONE).format(timeFormatter)} PHT"
    }

    fun formatUpdatedAtPht(updatedAt: Instant): String {
        return updatedAt.atZone(MANILA_ZONE).format(timeFormatter) + " PHT"
    }

    fun formatCountdown(target: Instant, now: Instant): String {
        val duration = Duration.between(now, target)
        if (duration.isNegative || duration.isZero) return "Starting soon"
        val totalMinutes = duration.toMinutes()
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return when {
            days > 0 -> "In ${days}d ${hours}h"
            hours > 0 -> "In ${hours}h ${minutes}m"
            minutes > 0 -> "In ${minutes}m"
            else -> "Tip-off soon"
        }
    }

    fun formatLiveStatus(game: NbaGame): String {
        val raw = game.statusText.trim()
        if (raw.contains("half", ignoreCase = true)) return "HALFTIME"
        if (raw.startsWith("end", ignoreCase = true)) return raw.uppercase(Locale.US)
        if (game.period > 0 && game.displayClock.isNotBlank()) {
            val periodLabel = if (game.period <= 4) "Q${game.period}" else "OT${game.period - 4}"
            return "$periodLabel • ${game.displayClock}"
        }
        return raw.ifEmpty { "LIVE" }
    }

    fun formatFinalLabel(game: NbaGame): String {
        return if (game.period > 4) "FINAL/${game.period - 4}OT" else "FINAL"
    }
}

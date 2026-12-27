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
    val homeAccentColorHex: String = "",
    val awayAccentColorHex: String = "",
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

/**
 * Formats a W-L record for the live scoreboard card, e.g. "20-11" -> "20 - 11".
 */
fun formatScoreboardRecord(record: String): String {
    val trimmed = record.trim()
    if (trimmed.isBlank()) return "— - —"
    val parts = trimmed.split("-").map { it.trim() }
    return if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
        "${parts[0]} - ${parts[1]}"
    } else {
        trimmed
    }
}

/**
 * Returns (uppercased player short name, stat line) for the live scoreboard card,
 * e.g. ("J. TATUM", "30 pts 4 Rebs 9 ast").
 */
fun formatScoreboardTopScorer(performer: BestPerformer): Pair<String, String> {
    val display = performer.shortName.ifBlank { performer.name }.trim().uppercase(Locale.US)
    val stats = "${performer.points} pts ${performer.rebounds} Rebs ${performer.assists} ast"
    return display to stats
}

/**
 * Splits a team into two uppercase display lines for the Next Game scoreboard,
 * e.g. ("MIAMI", "HEAT") or ("PORTLAND", "TRAIL BLAZERS").
 */
fun formatTeamNameTwoLines(teamId: String, fallbackName: String): Pair<String, String> {
    val known = NbaTeams.findById(teamId)
    if (known != null) {
        return known.city.uppercase(Locale.US) to known.name.uppercase(Locale.US)
    }
    val parts = fallbackName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "" to ""
        parts.size == 1 -> "" to parts[0].uppercase(Locale.US)
        else -> parts.first().uppercase(Locale.US) to parts.drop(1).joinToString(" ").uppercase(Locale.US)
    }
}

/**
 * Formats the golden metadata line inside the Next Game info box,
 * e.g. "in 15h 32m • Target Center".
 */
fun formatNextGameMetaLine(startTime: Instant, venue: String, now: Instant): String {
    val rawCountdown = PhtScheduleFormatter.formatCountdown(startTime, now)
    val countdown = if (rawCountdown.startsWith("In ")) {
        "in " + rawCountdown.removePrefix("In ")
    } else {
        rawCountdown
    }
    val cleanVenue = venue.trim()
    return if (cleanVenue.isNotEmpty()) "$countdown • $cleanVenue" else countdown
}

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
        val bestPerformer: BestPerformer? = null,
        val nextGame: NbaGame? = null,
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

    /**
     * Compact live status label for the scoreboard center panel:
     * e.g. "Q3 5:42", "HALF", "END Q1", "OT 2:10", "2OT 1:05", "END OT".
     */
    fun formatLiveClockCompact(game: NbaGame): String {
        val raw = game.statusText.trim()
        if (raw.contains("half", ignoreCase = true)) return "HALF"
        if (raw.startsWith("end", ignoreCase = true)) {
            val upper = raw.uppercase(Locale.US)
            return when {
                upper.contains("2ND OT") || upper.contains("2OT") -> "END 2OT"
                upper.contains("3RD OT") || upper.contains("3OT") -> "END 3OT"
                upper.contains("4TH OT") || upper.contains("4OT") -> "END 4OT"
                upper.contains("OT") -> {
                    val otMatch = Regex("""(\d+)\s*OT""").find(upper)
                    if (otMatch != null) "END ${otMatch.groupValues[1]}OT" else "END OT"
                }
                upper.contains("1ST") || upper.contains("Q1") -> "END Q1"
                upper.contains("2ND") || upper.contains("Q2") -> "END Q2"
                upper.contains("3RD") || upper.contains("Q3") -> "END Q3"
                upper.contains("4TH") || upper.contains("Q4") -> "END Q4"
                game.period in 1..4 -> "END Q${game.period}"
                game.period == 5 -> "END OT"
                game.period >= 6 -> "END ${game.period - 4}OT"
                else -> upper
            }
        }
        if (game.period > 0) {
            val periodLabel = when {
                game.period <= 4 -> "Q${game.period}"
                game.period == 5 -> "OT"
                else -> "${game.period - 4}OT"
            }
            val clock = game.displayClock.trim()
            return if (clock.isNotBlank()) "$periodLabel $clock" else periodLabel
        }
        return raw.ifEmpty { "LIVE" }.uppercase(Locale.US)
    }

    /**
     * Formats the bottom next-game line, e.g. "NEXT VS CHA: Mon, Dec 28 - 7:00 am PHT".
     */
    fun formatNextGameBanner(nextGame: NbaGame, selectedTeamId: String): String {
        val prefix = nextGame.opponentPrefix(selectedTeamId).uppercase(Locale.US)
        val opp = nextGame.opponentAbbreviation(selectedTeamId).uppercase(Locale.US)
        val gamePht = nextGame.startTime.atZone(MANILA_ZONE)
        val datePart = gamePht.format(dateFormatter)
        val timePart = gamePht.format(timeFormatter).lowercase(Locale.US)
        return "NEXT $prefix $opp: $datePart - $timePart PHT"
    }

    fun formatFinalLabel(game: NbaGame): String {
        return if (game.period > 4) "FINAL/${game.period - 4}OT" else "FINAL"
    }
}

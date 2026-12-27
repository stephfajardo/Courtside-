package com.stephen.heatcentral.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

object EspnJsonParser {

    fun parseConferenceStandings(json: String): Map<String, ConferenceStanding> {
        if (json.isBlank()) return emptyMap()
        val children = JSONObject(json).optJSONArray("children") ?: return emptyMap()
        val result = LinkedHashMap<String, ConferenceStanding>()

        for (groupIndex in 0 until children.length()) {
            val entries = children.optJSONObject(groupIndex)
                ?.optJSONObject("standings")
                ?.optJSONArray("entries")
                ?: continue
            for (entryIndex in 0 until entries.length()) {
                val entry = entries.optJSONObject(entryIndex) ?: continue
                val teamId = entry.optJSONObject("team")?.optString("id")
                    ?.takeIf { it.isNotBlank() }
                    ?: continue
                val stats = entry.optJSONArray("stats") ?: continue
                fun statInt(name: String): Int? {
                    for (index in 0 until stats.length()) {
                        val stat = stats.optJSONObject(index) ?: continue
                        if (stat.optString("name") != name) continue
                        if (stat.has("value") && !stat.isNull("value")) {
                            return stat.optDouble("value").toInt()
                        }
                        return stat.optString("displayValue").toIntOrNull()
                    }
                    return null
                }

                val wins = statInt("wins") ?: continue
                val losses = statInt("losses") ?: continue
                result[teamId] = ConferenceStanding(
                    wins = wins,
                    losses = losses,
                    conferencePlace = statInt("playoffSeed")?.takeIf { it > 0 },
                )
            }
        }
        return result
    }

    fun parseEventsResponse(json: String): List<NbaGame> {
        if (json.isBlank()) return emptyList()
        val root = JSONObject(json)
        val events = root.optJSONArray("events") ?: return emptyList()
        val result = ArrayList<NbaGame>(events.length())
        for (i in 0 until events.length()) {
            val event = events.optJSONObject(i) ?: continue
            parseEvent(event)?.let(result::add)
        }
        return result
    }

    /**
     * Parses the best-performing player across both teams from ESPN's /summary?event={id} JSON.
     * Indexes columns dynamically via `labels` so column order changes never break parsing.
     */
    fun parseBestPerformer(summaryJson: String, preferredTeamId: String): BestPerformer? {
        return parseBoxscoreLeader(
            summaryJson = summaryJson,
            preferredTeamId = preferredTeamId,
            rankByPoints = false,
        )
    }

    /**
     * Parses the current top scorer across both teams from ESPN's /summary?event={id} JSON.
     * Returns null if no player has recorded any points, rebounds, or assists yet.
     */
    fun parseTopScorer(summaryJson: String, preferredTeamId: String): BestPerformer? {
        return parseBoxscoreLeader(
            summaryJson = summaryJson,
            preferredTeamId = preferredTeamId,
            rankByPoints = true,
        )
    }

    private fun parseBoxscoreLeader(
        summaryJson: String,
        preferredTeamId: String,
        rankByPoints: Boolean,
    ): BestPerformer? {
        if (summaryJson.isBlank()) return null
        val root = JSONObject(summaryJson)
        val boxscore = root.optJSONObject("boxscore") ?: return null
        val playersByTeam = boxscore.optJSONArray("players") ?: return null

        var best: BestPerformer? = null

        for (t in 0 until playersByTeam.length()) {
            val teamEntry = playersByTeam.optJSONObject(t) ?: continue
            val teamObj = teamEntry.optJSONObject("team")
            val teamId = teamObj?.optString("id").orEmpty()
            val knownTeam = NbaTeams.findById(teamId)
            val teamAbbr = NbaTeams.normalizeAbbreviation(
                teamObj?.optString("abbreviation").orEmpty().ifBlank { knownTeam?.abbreviation.orEmpty() }
            )

            val statistics = teamEntry.optJSONArray("statistics") ?: continue
            val primaryStats = statistics.optJSONObject(0) ?: continue
            val labels = readStringList(primaryStats.optJSONArray("labels"))
            if (labels.isEmpty()) continue

            val labelIndex = labels.withIndex().associate { (idx, label) -> label.uppercase() to idx }
            val athletes = primaryStats.optJSONArray("athletes") ?: continue

            for (a in 0 until athletes.length()) {
                val athleteEntry = athletes.optJSONObject(a) ?: continue
                if (athleteEntry.optBoolean("didNotPlay", false)) continue

                val statsArray = athleteEntry.optJSONArray("stats") ?: continue
                if (statsArray.length() == 0) continue

                val athleteObj = athleteEntry.optJSONObject("athlete") ?: continue
                val fullName = athleteObj.optString("displayName")
                    .ifBlank { athleteObj.optString("fullName") }
                    .ifBlank { athleteObj.optString("shortName") }
                if (fullName.isBlank()) continue

                val shortName = athleteObj.optString("shortName")
                    .ifBlank { abbreviateName(fullName) }

                fun statAt(label: String): String {
                    val idx = labelIndex[label] ?: return ""
                    return statsArray.optString(idx).trim()
                }

                fun intStat(label: String): Int = statAt(label).toIntOrNull() ?: 0

                val candidate = BestPerformer(
                    name = fullName,
                    shortName = shortName,
                    teamId = teamId,
                    teamAbbreviation = teamAbbr,
                    points = intStat("PTS"),
                    rebounds = intStat("REB"),
                    assists = intStat("AST"),
                    steals = intStat("STL"),
                    blocks = intStat("BLK"),
                    turnovers = intStat("TO"),
                    fieldGoals = statAt("FG"),
                    threePointers = statAt("3PT"),
                    plusMinus = statAt("+/-"),
                    minutes = statAt("MIN"),
                )

                if (rankByPoints && candidate.points == 0 && candidate.rebounds == 0 && candidate.assists == 0) {
                    continue
                }

                val currentBest = best
                val isBetter = if (rankByPoints) {
                    when {
                        currentBest == null -> true
                        candidate.points != currentBest.points -> candidate.points > currentBest.points
                        kotlin.math.abs(candidate.impactScore - currentBest.impactScore) > 0.001 ->
                            candidate.impactScore > currentBest.impactScore
                        else -> candidate.teamId == preferredTeamId && currentBest.teamId != preferredTeamId
                    }
                } else {
                    when {
                        currentBest == null -> true
                        candidate.impactScore > currentBest.impactScore + 0.001 -> true
                        kotlin.math.abs(candidate.impactScore - currentBest.impactScore) <= 0.001 ->
                            (candidate.teamId == preferredTeamId && currentBest.teamId != preferredTeamId) ||
                                candidate.points > currentBest.points
                        else -> false
                    }
                }
                if (isBetter) {
                    best = candidate
                }
            }
        }

        return best
    }

    private fun parseEvent(event: JSONObject): NbaGame? {
        val eventId = event.optString("id").takeIf { it.isNotBlank() } ?: return null
        val competitions = event.optJSONArray("competitions") ?: return null
        val competition = competitions.optJSONObject(0) ?: return null

        val dateRaw = competition.optString("date").ifBlank { event.optString("date") }
        val startTime = parseIsoInstant(dateRaw) ?: return null

        val statusObj = competition.optJSONObject("status") ?: event.optJSONObject("status")
        val statusType = statusObj?.optJSONObject("type")
        val rawState = statusType?.optString("state")?.lowercase().orEmpty()
        val rawName = statusType?.optString("name")?.uppercase().orEmpty()
        val rawDesc = statusType?.optString("description")?.uppercase().orEmpty()

        val state = when {
            rawName.contains("POSTPONED") ||
                rawName.contains("CANCEL") ||
                rawName.contains("SUSPENDED") ||
                rawDesc.contains("POSTPONED") ||
                rawDesc.contains("CANCELED") -> GameState.POSTPONED
            rawState == "in" -> GameState.LIVE
            rawState == "post" || statusType?.optBoolean("completed", false) == true -> GameState.POST
            else -> GameState.PRE
        }

        val statusText = statusType?.optString("shortDetail")
            ?.ifBlank { statusType.optString("detail") }
            ?.ifBlank { statusType.optString("description") }
            .orEmpty()
        val period = statusObj?.optInt("period", 0) ?: 0
        val displayClock = statusObj?.optString("displayClock").orEmpty()

        val competitors = competition.optJSONArray("competitors") ?: return null
        var home: CompetitorData? = null
        var away: CompetitorData? = null

        for (i in 0 until competitors.length()) {
            val competitor = competitors.optJSONObject(i) ?: continue
            val parsed = parseCompetitor(competitor) ?: continue
            if (parsed.isHome) {
                home = parsed
            } else {
                away = parsed
            }
        }

        if ((home == null) || (away == null)) return null

        val venue = competition.optJSONObject("venue")?.optString("fullName").orEmpty()
        val broadcast = extractBroadcast(competition.optJSONArray("broadcasts"))

        return NbaGame(
            id = eventId,
            startTime = startTime,
            state = state,
            statusText = statusText,
            period = period,
            displayClock = displayClock,
            homeTeamId = home.teamId,
            homeAbbreviation = home.abbreviation,
            homeName = home.name,
            homeScore = home.score,
            homeColorHex = home.colorHex,
            homeRecord = home.record,
            homeLogoUrl = home.logoUrl,
            awayTeamId = away.teamId,
            awayAbbreviation = away.abbreviation,
            awayName = away.name,
            awayScore = away.score,
            awayColorHex = away.colorHex,
            awayRecord = away.record,
            awayLogoUrl = away.logoUrl,
            venue = venue,
            broadcast = broadcast,
            homeQuarterScores = home.quarterScores,
            awayQuarterScores = away.quarterScores,
            homeAccentColorHex = home.accentColorHex,
            awayAccentColorHex = away.accentColorHex,
        )
    }

    private fun parseCompetitor(obj: JSONObject): CompetitorData? {
        val teamObj = obj.optJSONObject("team") ?: return null
        val teamId = teamObj.optString("id").ifBlank { obj.optString("id") }
        if (teamId.isBlank()) return null

        val knownTeam = NbaTeams.findById(teamId)
        val rawAbbr = teamObj.optString("abbreviation")
            .ifBlank { knownTeam?.abbreviation.orEmpty() }
        val abbr = NbaTeams.normalizeAbbreviation(rawAbbr)
        val name = knownTeam?.name
            ?: teamObj.optString("shortDisplayName")
                .ifBlank { teamObj.optString("name") }
                .ifBlank { abbr }
        val rawColor = teamObj.optString("color").trim().removePrefix("#")
        val colorHex = knownTeam?.primaryColorHex
            ?: if (rawColor.length == 6) "#$rawColor" else "#333842"
        val rawAltColor = teamObj.optString("alternateColor").trim().removePrefix("#")
        val accentColorHex = knownTeam?.secondaryColorHex
            ?: if (rawAltColor.length == 6) "#$rawAltColor" else ""

        val logoFromJson = teamObj.optString("logo")
            .ifBlank {
                teamObj.optJSONArray("logos")
                    ?.optJSONObject(0)
                    ?.optString("href")
                    .orEmpty()
            }
        val logoUrl = NbaTeams.logoUrlForTeamId(teamId, logoFromJson)

        val homeAway = obj.optString("homeAway").lowercase()
        val score = extractScore(obj.opt("score"))
        val quarterScores = obj.optJSONArray("linescores")
            ?.let { linescores ->
                List(linescores.length()) { index ->
                    extractScore(linescores.opt(index))
                }
            }
            .orEmpty()
        val record = extractOverallRecord(obj.optJSONArray("records"))

        return CompetitorData(
            teamId = teamId,
            abbreviation = abbr,
            name = name,
            score = score,
            colorHex = colorHex,
            record = record,
            logoUrl = logoUrl,
            isHome = homeAway == "home",
            quarterScores = quarterScores,
            accentColorHex = accentColorHex,
        )
    }

    private fun extractScore(raw: Any?): String {
        return when (raw) {
            null, JSONObject.NULL -> ""
            is String -> raw.trim()
            is Number -> raw.toInt().toString()
            is JSONObject -> raw.optString("displayValue")
                .ifBlank {
                    if (raw.has("value") && !raw.isNull("value")) {
                        raw.optDouble("value").toInt().toString()
                    } else {
                        ""
                    }
                }
            else -> ""
        }
    }

    private fun extractOverallRecord(records: JSONArray?): String {
        if (records == null || records.length() == 0) return ""
        for (i in 0 until records.length()) {
            val rec = records.optJSONObject(i) ?: continue
            val name = rec.optString("name").lowercase()
            if (name == "overall" || name == "total") {
                val summary = rec.optString("summary")
                if (summary.isNotBlank()) return summary
            }
        }
        return records.optJSONObject(0)?.optString("summary").orEmpty()
    }

    private fun extractBroadcast(broadcasts: JSONArray?): String {
        if (broadcasts == null || broadcasts.length() == 0) return ""
        val first = broadcasts.optJSONObject(0) ?: return ""
        val names = first.optJSONArray("names")
        if (names != null && names.length() > 0) {
            val items = mutableListOf<String>()
            for (i in 0 until minOf(2, names.length())) {
                names.optString(i).takeIf { it.isNotBlank() }?.let(items::add)
            }
            if (items.isNotEmpty()) return items.joinToString(", ")
        }
        val media = first.optJSONObject("media")
        return media?.optString("shortName").orEmpty()
    }

    private fun readStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return List(array.length()) { i -> array.optString(i) }
    }

    private fun abbreviateName(fullName: String): String {
        val parts = fullName.trim().split(" ").filter { it.isNotBlank() }
        if (parts.size < 2) return fullName
        return "${parts.first().first()}. ${parts.drop(1).joinToString(" ")}"
    }

    private fun parseIsoInstant(raw: String): Instant? {
        if (raw.isBlank()) return null
        val trimmed = raw.trim()
        return runCatching { Instant.parse(trimmed) }
            .recoverCatching { OffsetDateTime.parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant() }
            .getOrNull()
    }

    private data class CompetitorData(
        val teamId: String,
        val abbreviation: String,
        val name: String,
        val score: String,
        val colorHex: String,
        val record: String,
        val logoUrl: String,
        val isHome: Boolean,
        val quarterScores: List<String>,
        val accentColorHex: String = "",
    )
}

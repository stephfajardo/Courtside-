package com.stephen.heatcentral.data

enum class Conference(val label: String) {
    EAST("Eastern"),
    WEST("Western"),
}

data class NbaTeam(
    val id: String,
    val abbreviation: String,
    val logoCode: String,
    val city: String,
    val name: String,
    val conference: Conference,
    val primaryColorHex: String,
    val secondaryColorHex: String,
) {
    val fullName: String get() = "$city $name"
    val logoUrl: String get() = "https://a.espncdn.com/i/teamlogos/nba/500/$logoCode.png"
}

object NbaTeams {
    val HEAT = NbaTeam("14", "MIA", "mia", "Miami", "Heat", Conference.EAST, "#98002E", "#F9A01B")

    val ALL: List<NbaTeam> = listOf(
        NbaTeam("1", "ATL", "atl", "Atlanta", "Hawks", Conference.EAST, "#E03A3E", "##FDB927"),
        NbaTeam("2", "BOS", "bos", "Boston", "Celtics", Conference.EAST, "#007A33", "#BA9653"),
        NbaTeam("17", "BKN", "bkn", "Brooklyn", "Nets", Conference.EAST, "#2D2D2D", "#C4CED4"),
        NbaTeam("30", "CHA", "cha", "Charlotte", "Hornets", Conference.EAST, "#00788C", "#1D1160"),
        NbaTeam("4", "CHI", "chi", "Chicago", "Bulls", Conference.EAST, "#CE1141", "#D4D8DF"),
        NbaTeam("5", "CLE", "cle", "Cleveland", "Cavaliers", Conference.EAST, "#860038", "#FDBB30"),
        NbaTeam("6", "DAL", "dal", "Dallas", "Mavericks", Conference.WEST, "#00538C", "#B8C4CA"),
        NbaTeam("7", "DEN", "den", "Denver", "Nuggets", Conference.WEST, "#0E2240", "#FEC524"),
        NbaTeam("8", "DET", "det", "Detroit", "Pistons", Conference.EAST, "#C8102E", "#1D42BA"),
        NbaTeam("9", "GSW", "gs", "Golden State", "Warriors", Conference.WEST, "#1D428A", "#FFC72C"),
        NbaTeam("10", "HOU", "hou", "Houston", "Rockets", Conference.WEST, "#CE1141", "#C4CED4"),
        NbaTeam("11", "IND", "ind", "Indiana", "Pacers", Conference.EAST, "#FDBB30", "#002D62"),
        NbaTeam("12", "LAC", "lac", "LA", "Clippers", Conference.WEST, "#C8102E", "#1D428A"),
        NbaTeam("13", "LAL", "lal", "Los Angeles", "Lakers", Conference.WEST, "#552583", "#FDB927"),
        NbaTeam("29", "MEM", "mem", "Memphis", "Grizzlies", Conference.WEST, "#5D76A9", "#12173F"),
        HEAT,
        NbaTeam("15", "MIL", "mil", "Milwaukee", "Bucks", Conference.EAST, "#00471B", "#EEE1C6"),
        NbaTeam("16", "MIN", "min", "Minnesota", "Timberwolves", Conference.WEST, "#0C2340", "#78BE20"),
        NbaTeam("3", "NOP", "no", "New Orleans", "Pelicans", Conference.WEST, "#0C2340", "#C8102E"),
        NbaTeam("18", "NYK", "ny", "New York", "Knicks", Conference.EAST, "#006BB6", "#F58426"),
        NbaTeam("25", "OKC", "okc", "Oklahoma City", "Thunder", Conference.WEST, "#007AC1", "#EF3B24"),
        NbaTeam("19", "ORL", "orl", "Orlando", "Magic", Conference.EAST, "#0077C0", "#C4CED4"),
        NbaTeam("20", "PHI", "phi", "Philadelphia", "76ers", Conference.EAST, "#006BB6", "#ED174C"),
        NbaTeam("21", "PHX", "phx", "Phoenix", "Suns", Conference.WEST, "#1D1160", "#E56020"),
        NbaTeam("22", "POR", "por", "Portland", "Trail Blazers", Conference.WEST, "#E03A3E", "#C4CED4"),
        NbaTeam("23", "SAC", "sac", "Sacramento", "Kings", Conference.WEST, "#5A2D81", "#A6B0BD"),
        NbaTeam("24", "SAS", "sa", "San Antonio", "Spurs", Conference.WEST, "#3A3E42", "#C4CED4"),
        NbaTeam("28", "TOR", "tor", "Toronto", "Raptors", Conference.EAST, "#CE1141", "#D4D8DF"),
        NbaTeam("26", "UTA", "utah", "Utah", "Jazz", Conference.WEST, "#753BBD", "#00A9E0"),
        NbaTeam("27", "WAS", "wsh", "Washington", "Wizards", Conference.EAST, "#002B5C", "#E31837"),
    )

    val DEFAULT: NbaTeam = ALL.first()

    private val byId = ALL.associateBy { it.id }

    private val abbreviationAliases = mapOf(
        "GS" to "GSW",
        "NO" to "NOP",
        "NY" to "NYK",
        "SA" to "SAS",
        "UTAH" to "UTA",
        "WSH" to "WAS",
        "PHO" to "PHX",
        "BRK" to "BKN",
        "CHO" to "CHA",
    )

    fun findById(id: String?): NbaTeam? = id?.let { byId[it] }

    fun findByIdOrDefault(id: String?): NbaTeam = findById(id) ?: DEFAULT

    fun normalizeAbbreviation(raw: String): String {
        val upper = raw.trim().uppercase()
        return abbreviationAliases[upper] ?: upper
    }

    fun logoUrlForTeamId(teamId: String?, fallbackUrl: String = ""): String {
        if (fallbackUrl.startsWith("https://")) return fallbackUrl
        return findById(teamId)?.logoUrl.orEmpty()
    }
}

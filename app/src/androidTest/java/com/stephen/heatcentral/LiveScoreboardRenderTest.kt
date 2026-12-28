package com.stephen.heatcentral

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.GameState
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.NbaTeams
import com.stephen.heatcentral.widget.BitmapScoreboard
import com.stephen.heatcentral.widget.ScoreboardFonts
import com.stephen.heatcentral.widget.calculateWidgetMemoryCapBytes
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class LiveScoreboardRenderTest {

    private fun baseNextGame(
        awayId: String = "14",
        homeId: String = "16",
        venue: String = "Target Center",
        startIso: String = "2026-12-27T19:30:00Z", // Tomorrow 3:30 AM PHT relative to 2026-12-27T03:58Z
    ): NbaGame {
        val away = NbaTeams.findByIdOrDefault(awayId)
        val home = NbaTeams.findByIdOrDefault(homeId)
        return NbaGame(
            id = "next-${away.abbreviation}-${home.abbreviation}",
            startTime = Instant.parse(startIso),
            state = GameState.PRE,
            statusText = "Scheduled",
            period = 0,
            displayClock = "",
            homeTeamId = home.id,
            homeAbbreviation = home.abbreviation,
            homeName = home.name,
            homeScore = "0",
            homeColorHex = home.primaryColorHex,
            homeAccentColorHex = home.secondaryColorHex,
            homeRecord = "23-8",
            awayTeamId = away.id,
            awayAbbreviation = away.abbreviation,
            awayName = away.name,
            awayScore = "0",
            awayColorHex = away.primaryColorHex,
            awayAccentColorHex = away.secondaryColorHex,
            awayRecord = "20-11",
            venue = venue,
            broadcast = "",
            homeConferencePlace = 4,
            awayConferencePlace = 3,
        )
    }

    private fun matchGame(
        id: String,
        state: GameState,
        period: Int,
        clock: String,
        statusText: String,
        awayScore: String,
        homeScore: String,
        awayQs: List<String>,
        homeQs: List<String>,
        awayTeamId: String = NbaTeams.HEAT.id,
        homeTeamId: String = "2",
    ): NbaGame {
        val away = NbaTeams.findByIdOrDefault(awayTeamId)
        val home = NbaTeams.findByIdOrDefault(homeTeamId)
        return NbaGame(
            id = id,
            startTime = Instant.parse("2026-12-26T00:00:00Z"),
            state = state,
            statusText = statusText,
            period = period,
            displayClock = clock,
            homeTeamId = home.id,
            homeAbbreviation = home.abbreviation,
            homeName = home.name,
            homeScore = homeScore,
            homeColorHex = home.primaryColorHex,
            homeAccentColorHex = home.secondaryColorHex,
            homeRecord = "23-8",
            awayTeamId = away.id,
            awayAbbreviation = away.abbreviation,
            awayName = away.name,
            awayScore = awayScore,
            awayColorHex = away.primaryColorHex,
            awayAccentColorHex = away.secondaryColorHex,
            awayRecord = "20-11",
            venue = "TD Garden",
            broadcast = "ESPN",
            homeQuarterScores = homeQs,
            awayQuarterScores = awayQs,
            homeConferencePlace = 2,
            awayConferencePlace = 3,
        )
    }

    private fun saveBitmap(name: String, bitmap: Bitmap) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir ?: context.cacheDir, "scoreboard_renders").apply { mkdirs() }
        val file = File(dir, "$name.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun teamNameFontsLoadForEveryNbaTeam() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NbaTeams.ALL.forEach { team ->
            assertNotNull("Missing ${team.fullName} typeface", ScoreboardFonts.loadTeamNameTypeface(context, team.id))
        }
    }

    @Test
    fun rendersLiveFinalAndNextGameStatesWithinMemoryCap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val capBytes = calculateWidgetMemoryCapBytes(context) / 2L
        val now = Instant.parse("2026-12-27T03:58:00Z")
        val nextCha = baseNextGame(awayId = "30", homeId = "14", startIso = "2026-12-27T23:00:00Z")

        val liveBmp = BitmapScoreboard.renderLiveScoreboard(
            context = context,
            game = matchGame("live", GameState.LIVE, 3, "5:42", "5:42 - 3rd", "85", "92", listOf("24", "17", "18"), listOf("31", "27", "34")),
            selectedTeamId = NbaTeams.HEAT.id,
            bestPerformer = BestPerformer("Jayson Tatum", "J. Tatum", "2", "BOS", 30, 4, 9),
            nextGame = nextCha,
            awayLogo = null,
            homeLogo = null,
            widthDp = 343f,
            heightDp = 168f,
            maxBytesCap = capBytes,
        )
        assertTrue(liveBmp.allocationByteCount.toLong() <= capBytes)
        saveBitmap("live_q3", liveBmp)
        liveBmp.recycle()

        val finalHomeWinBmp = BitmapScoreboard.renderFinalScoreboard(
            context = context,
            game = matchGame("f-home", GameState.POST, 4, "0.0", "Final", "85", "131", listOf("24", "17", "18", "26"), listOf("31", "27", "33", "38")),
            selectedTeamId = NbaTeams.HEAT.id,
            isWin = false,
            bestPerformer = BestPerformer("Jayson Tatum", "J. Tatum", "2", "BOS", 30, 4, 9),
            nextGame = nextCha,
            awayLogo = null,
            homeLogo = null,
            widthDp = 343f,
            heightDp = 168f,
            maxBytesCap = capBytes,
        )
        assertTrue(finalHomeWinBmp.allocationByteCount.toLong() <= capBytes)
        saveBitmap("final_home_win_loss", finalHomeWinBmp)
        finalHomeWinBmp.recycle()

        val finalAwayWinBmp = BitmapScoreboard.renderFinalScoreboard(
            context = context,
            game = matchGame("f-away", GameState.POST, 4, "0.0", "Final", "118", "111", listOf("29", "30", "31", "28"), listOf("26", "28", "30", "27")),
            selectedTeamId = NbaTeams.HEAT.id,
            isWin = true,
            bestPerformer = BestPerformer("Tyler Herro", "T. Herro", "14", "MIA", 34, 5, 7),
            nextGame = nextCha,
            awayLogo = null,
            homeLogo = null,
            widthDp = 343f,
            heightDp = 168f,
            maxBytesCap = capBytes,
        )
        assertTrue(finalAwayWinBmp.allocationByteCount.toLong() <= capBytes)
        saveBitmap("final_away_win", finalAwayWinBmp)
        finalAwayWinBmp.recycle()

        val nextBmp = BitmapScoreboard.renderNextGameScoreboard(
            context = context,
            game = baseNextGame(awayId = "14", homeId = "16", venue = "Target Center"),
            now = now,
            awayLogo = null,
            homeLogo = null,
            widthDp = 343f,
            heightDp = 168f,
            maxBytesCap = capBytes,
        )
        assertTrue(nextBmp.allocationByteCount.toLong() <= capBytes)
        saveBitmap("next_mia_min", nextBmp)
        nextBmp.recycle()

        val nextLongBmp = BitmapScoreboard.renderNextGameScoreboard(
            context = context,
            game = baseNextGame(
                awayId = "14",
                homeId = "22", // Portland Trail Blazers
                venue = "Moda Center at the Rose Quarter Memorial Arena",
            ),
            now = now,
            awayLogo = null,
            homeLogo = null,
            widthDp = 343f,
            heightDp = 168f,
            maxBytesCap = capBytes,
        )
        assertTrue(nextLongBmp.allocationByteCount.toLong() <= capBytes)
        saveBitmap("next_portland_long_venue", nextLongBmp)
        nextLongBmp.recycle()

        val darkPanel = Color.rgb(0x1F, 0x1F, 0x1F)
        val memAccent = Color.rgb(0x12, 0x17, 0x3F)
        val adjusted = BitmapScoreboard.ensureReadableOnDark(memAccent, darkPanel, minContrast = 4.6)
        assertTrue(BitmapScoreboard.contrastRatio(adjusted, darkPanel) >= 4.6)
    }
}

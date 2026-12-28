package com.stephen.heatcentral.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.stephen.heatcentral.MainActivity
import com.stephen.heatcentral.R
import com.stephen.heatcentral.data.GameState
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.NbaTeam
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.widget.WidgetPreferences
import java.time.Instant
import java.util.Locale

object NbaNotificationManager {
    private const val CHANNEL_ID = "nba_game_notifications_channel"
    private const val CHANNEL_NAME = "NBA Game Notifications"
    private const val CHANNEL_DESCRIPTION = "Live game alerts for your selected NBA team"

    fun createChannel(context: Context) {
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        if (notificationManager?.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = CHANNEL_DESCRIPTION
                enableVibration(true)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    suspend fun checkAndSendNotifications(
        context: Context,
        team: NbaTeam,
        game: NbaGame,
        now: Instant = Instant.now(),
    ) {
        if (!game.involves(team.id)) return

        val settings = WidgetPreferences.getNotificationSettings(context)
        val gameId = game.id
        val opp = game.opponentAbbreviation(team.id)
        val prefix = game.opponentPrefix(team.id)
        val matchupDesc = "$prefix $opp"

        // 1. Game Starting
        if (settings.gameStarting && game.state == GameState.LIVE) {
            val alertType = "game_starting"
            if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                val timeStr = PhtScheduleFormatter.formatTimeOnlyPht(game.startTime)
                sendNotification(
                    context,
                    gameId.hashCode() + 1,
                    "${team.abbreviation} Game Starting!",
                    "${team.fullName} vs $matchupDesc is tipping off now ($timeStr).",
                )
                WidgetPreferences.markNotificationSent(context, gameId, alertType)
            }
        }

        // 2. 2nd Quarter Starting
        if (settings.q2Starting && game.state == GameState.LIVE && game.period == 2) {
            val alertType = "q2_starting"
            if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                val statusLower = game.statusText.lowercase(Locale.US)
                if (!statusLower.contains("half")) {
                    sendNotification(
                        context,
                        gameId.hashCode() + 2,
                        "2nd Quarter Starting",
                        "${team.abbreviation} vs $matchupDesc: 2nd quarter is underway.",
                    )
                    WidgetPreferences.markNotificationSent(context, gameId, alertType)
                }
            }
        }

        val isHalftimeStatus = game.state == GameState.LIVE &&
            (game.period == 2 && (game.statusText.lowercase(Locale.US).contains("half") || game.displayClock == "0.0"))

        // 3. Halftime & Halftime Estimates (3min, 2min, 1min)
        if (isHalftimeStatus) {
            var halftimeStart = WidgetPreferences.getHalftimeStart(context, gameId)
            if (halftimeStart == null) {
                halftimeStart = now.toEpochMilli()
                WidgetPreferences.setHalftimeStart(context, gameId, halftimeStart)
            }

            // Halftime notification
            if (settings.halftime) {
                val alertType = "halftime"
                if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                    val scoreText = "${team.abbreviation} ${game.homeScore.ifBlank { "0" }} - ${game.awayScore.ifBlank { "0" }}"
                    sendNotification(
                        context,
                        gameId.hashCode() + 3,
                        "Halftime • ${team.abbreviation}",
                        "Halftime in $matchupDesc. Score: $scoreText.",
                    )
                    WidgetPreferences.markNotificationSent(context, gameId, alertType)
                }
            }

            // Time elapsed since halftime began in minutes
            val elapsedMinutes = (now.toEpochMilli() - halftimeStart) / (60 * 1000L)
            val q3Started = game.period >= 3 || game.statusText.lowercase(Locale.US).contains("3rd") || game.statusText.lowercase(Locale.US).contains("second half")

            if (!q3Started) {
                // 3 minutes left estimate (12 minutes elapsed of 15 min break)
                if (settings.halftime3Min && elapsedMinutes >= 12) {
                    val alertType = "halftime_3min"
                    if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                        sendNotification(
                            context,
                            gameId.hashCode() + 4,
                            "Halftime Estimate: ~3 min left",
                            "Second half of ${team.abbreviation} vs $matchupDesc is expected to start soon (~3 min).",
                        )
                        WidgetPreferences.markNotificationSent(context, gameId, alertType)
                    }
                }

                // 2 minutes left estimate (13 minutes elapsed)
                if (settings.halftime2Min && elapsedMinutes >= 13) {
                    val alertType = "halftime_2min"
                    if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                        sendNotification(
                            context,
                            gameId.hashCode() + 5,
                            "Halftime Estimate: ~2 min left",
                            "Second half of ${team.abbreviation} vs $matchupDesc starting in about 2 minutes.",
                        )
                        WidgetPreferences.markNotificationSent(context, gameId, alertType)
                    }
                }

                // 1 minute left estimate (14 minutes elapsed)
                if (settings.halftime1Min && elapsedMinutes >= 14) {
                    val alertType = "halftime_1min"
                    if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                        sendNotification(
                            context,
                            gameId.hashCode() + 6,
                            "Halftime Estimate: ~1 min left",
                            "Second half of ${team.abbreviation} vs $matchupDesc starting in about 1 minute.",
                        )
                        WidgetPreferences.markNotificationSent(context, gameId, alertType)
                    }
                }
            }
        }

        // 4. 3rd Quarter Starting (confirmed from live game status, period == 3)
        if (settings.q3Starting && game.state == GameState.LIVE && game.period >= 3) {
            val alertType = "q3_starting"
            if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                sendNotification(
                    context,
                    gameId.hashCode() + 7,
                    "3rd Quarter Starting",
                    "${team.abbreviation} vs $matchupDesc: Second half / 3rd quarter is underway.",
                )
                WidgetPreferences.markNotificationSent(context, gameId, alertType)
            }
        }

        // 5. 4th Quarter Starting
        if (settings.q4Starting && game.state == GameState.LIVE && game.period == 4) {
            val alertType = "q4_starting"
            if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                sendNotification(
                    context,
                    gameId.hashCode() + 8,
                    "4th Quarter Starting",
                    "${team.abbreviation} vs $matchupDesc: Final quarter is underway!",
                )
                WidgetPreferences.markNotificationSent(context, gameId, alertType)
            }
        }

        // 6. Overtime
        if (settings.overtime && game.state == GameState.LIVE && game.period >= 5) {
            val alertType = "overtime_${game.period}"
            if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                val otLabel = if (game.period == 5) "Overtime" else "${game.period - 4}OT"
                sendNotification(
                    context,
                    gameId.hashCode() + 9 + game.period,
                    "$otLabel Starting!",
                    "${team.abbreviation} vs $matchupDesc is heading into $otLabel!",
                )
                WidgetPreferences.markNotificationSent(context, gameId, alertType)
            }
        }

        // 7. Close game (5 points or less late in the 4th or OT)
        if (settings.closeGame && game.state == GameState.LIVE && game.period >= 4) {
            val homePts = game.homeScore.toIntOrNull()
            val awayPts = game.awayScore.toIntOrNull()
            if (homePts != null && awayPts != null) {
                val diff = kotlin.math.abs(homePts - awayPts)
                if (diff <= 5) {
                    val alertType = "close_game_q${game.period}"
                    if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                        sendNotification(
                            context,
                            gameId.hashCode() + 20,
                            "Close Game Alert! 🏀",
                            "Tight battle between ${team.abbreviation} and $matchupDesc! Score: ${game.homeScore}-${game.awayScore} (${game.displayClock.ifBlank { "Late" }}).",
                        )
                        WidgetPreferences.markNotificationSent(context, gameId, alertType)
                    }
                }
            }
        }

        // 8. Final Score
        if (settings.finalScore && game.state == GameState.POST) {
            val alertType = "final_score"
            if (!WidgetPreferences.isNotificationSent(context, gameId, alertType)) {
                val isWin = game.isWinFor(team.id)
                val resultText = when (isWin) {
                    true -> "WIN 🎉"
                    false -> "FINAL"
                    null -> "FINAL"
                }
                val scoreText = "${game.homeAbbreviation} ${game.homeScore} - ${game.awayAbbreviation} ${game.awayScore}"
                sendNotification(
                    context,
                    gameId.hashCode() + 30,
                    "${team.abbreviation} Game $resultText",
                    "Final score vs $matchupDesc: $scoreText",
                )
                WidgetPreferences.markNotificationSent(context, gameId, alertType)
            }
        }
    }

    private fun sendNotification(context: Context, notificationId: Int, title: String, message: String) {
        createChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.notify(notificationId, notification)
    }
}

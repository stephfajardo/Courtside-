package com.stephen.heatcentral.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.stephen.heatcentral.R
import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.WidgetThemeResolver
import com.stephen.heatcentral.data.formatConferencePlace
import com.stephen.heatcentral.data.formatNextGameMetaLine
import com.stephen.heatcentral.data.formatScoreboardRecord
import com.stephen.heatcentral.data.formatScoreboardTopScorer
import com.stephen.heatcentral.data.formatTeamNameTwoLines
import java.time.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Shared proportional layout metrics used by both [BitmapScoreboard] and the native Glance
 * refresh-button overlay so hit targets stay aligned at any widget size.
 */
object BitmapScoreboardMetrics {
    const val PANEL_LEFT_FRAC = 0.235f
    const val PANEL_RIGHT_FRAC = 0.765f
    const val PANEL_TOP_WITH_NEXT_FRAC = 0.195f
    const val PANEL_BOTTOM_WITH_NEXT_FRAC = 0.835f
    const val PANEL_TOP_NO_NEXT_FRAC = 0.220f
    const val PANEL_BOTTOM_NO_NEXT_FRAC = 0.865f

    const val LEFT_COL_CENTER_FRAC = PANEL_LEFT_FRAC / 2f
    const val RIGHT_COL_CENTER_FRAC = (PANEL_RIGHT_FRAC + 1f) / 2f
    const val REFRESH_CENTER_Y_FRAC = 0.130f

    fun refreshButtonSizeDp(widthDp: Float, heightDp: Float): Float {
        val rightColW = widthDp * (1f - PANEL_RIGHT_FRAC)
        return min(heightDp * 0.17f, rightColW * 0.42f).coerceIn(22f, 32f)
    }

    fun refreshButtonEndPaddingDp(widthDp: Float, heightDp: Float): Float {
        val size = refreshButtonSizeDp(widthDp, heightDp)
        val rightColW = widthDp * (1f - PANEL_RIGHT_FRAC)
        return ((rightColW - size) / 2f).coerceAtLeast(4f)
    }

    fun refreshButtonTopPaddingDp(widthDp: Float, heightDp: Float): Float {
        val size = refreshButtonSizeDp(widthDp, heightDp)
        return (heightDp * REFRESH_CENTER_Y_FRAC - size / 2f).coerceAtLeast(4f)
    }
}

data class ScoreboardTypefaces(
    val display: Typeface,
    val bodyBold: Typeface,
    val bodySemiBold: Typeface,
)

object ScoreboardFonts {
    @Volatile
    private var cached: ScoreboardTypefaces? = null
    private val teamTypefaceCache = mutableMapOf<Int, Typeface>()

    fun load(context: Context): ScoreboardTypefaces {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val appCtx = context.applicationContext
            val bodyBold = runCatching {
                ResourcesCompat.getFont(appCtx, R.font.barlow_condensed_bold)
            }.getOrNull() ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

            val bodySemiBold = runCatching {
                ResourcesCompat.getFont(appCtx, R.font.barlow_condensed_semibold)
            }.getOrNull() ?: bodyBold

            // Use Oswald variable font at Bold (700) on API 28+ for tall condensed scoreboard numerals/status.
            val display = runCatching {
                val oswald = ResourcesCompat.getFont(appCtx, R.font.oswald_var)
                if (oswald != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Typeface.create(oswald, 700, false)
                } else {
                    bodyBold
                }
            }.getOrNull() ?: bodyBold

            return ScoreboardTypefaces(
                display = display,
                bodyBold = bodyBold,
                bodySemiBold = bodySemiBold,
            ).also { cached = it }
        }
    }

    fun loadTeamNameTypeface(context: Context, teamId: String): Typeface? {
        val fontRes = when (teamId) {
            "1" -> R.font.nba_team_atl
            "2" -> R.font.nba_team_bos
            "17" -> R.font.nba_team_bkn
            "30" -> R.font.nba_team_cha
            "4" -> R.font.nba_team_chi
            "5" -> R.font.nba_team_cle
            "6" -> R.font.nba_team_dal
            "7" -> R.font.nba_team_den
            "8" -> R.font.nba_team_det
            "9" -> R.font.nba_team_gsw
            "10" -> R.font.nba_team_hou
            "11" -> R.font.nba_team_ind
            "12" -> R.font.nba_team_lac
            "13" -> R.font.nba_team_lal
            "29" -> R.font.nba_team_mem
            "14" -> R.font.miami_heat
            "15" -> R.font.nba_team_mil
            "16" -> R.font.nba_team_min
            "3" -> R.font.nba_team_nop
            "18" -> R.font.nba_team_nyk
            "25" -> R.font.nba_team_okc
            "19" -> R.font.nba_team_orl
            "20" -> R.font.nba_team_phi
            "21" -> R.font.nba_team_phx
            "22" -> R.font.nba_team_por
            "23" -> R.font.nba_team_sac
            "24" -> R.font.nba_team_sas
            "28" -> R.font.nba_team_tor
            "26" -> R.font.nba_team_uta
            "27" -> R.font.nba_team_was
            else -> return null
        }
        return synchronized(this) {
            teamTypefaceCache[fontRes] ?: ResourcesCompat.getFont(context.applicationContext, fontRes)
                ?.also { teamTypefaceCache[fontRes] = it }
        }
    }
}

object BitmapScoreboard {

    private const val EN_DASH = "\u2013"
    private const val GOLD_ACCENT = 0xFFFFC200.toInt()
    private const val WIN_BADGE_GREEN = 0xFF00A838.toInt()
    private const val LOSS_BADGE_RED = 0xFFE60000.toInt()
    private const val NEXT_BADGE_DARK = 0x802C2C2C.toInt()

    /**
     * Renders the LIVE game scoreboard (both scores white, no WIN/LOSS badge).
     */
    fun renderLiveScoreboard(
        context: Context,
        game: NbaGame,
        selectedTeamId: String,
        bestPerformer: BestPerformer?,
        nextGame: NbaGame?,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        widthDp: Float,
        heightDp: Float,
        maxBytesCap: Long,
    ): Bitmap = allocateAndRender(context, widthDp, heightDp, maxBytesCap) { canvas, wPx, hPx, fonts ->
        drawGameScoreboard(
            canvas = canvas,
            widthPx = wPx,
            heightPx = hPx,
            game = game,
            selectedTeamId = selectedTeamId,
            bestPerformer = bestPerformer,
            nextGame = nextGame,
            awayLogo = awayLogo,
            homeLogo = homeLogo,
            isFinal = false,
            isWin = null,
            typefaces = fonts,
        )
    }

    /**
     * Renders the FINAL game scoreboard (same layout as Live, winning score golden yellow,
     * losing score white, center status "FINAL", top-left WIN/LOSS badge for selected team).
     */
    fun renderFinalScoreboard(
        context: Context,
        game: NbaGame,
        selectedTeamId: String,
        isWin: Boolean?,
        bestPerformer: BestPerformer?,
        nextGame: NbaGame?,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        widthDp: Float,
        heightDp: Float,
        maxBytesCap: Long,
    ): Bitmap = allocateAndRender(context, widthDp, heightDp, maxBytesCap) { canvas, wPx, hPx, fonts ->
        drawGameScoreboard(
            canvas = canvas,
            widthPx = wPx,
            heightPx = hPx,
            game = game,
            selectedTeamId = selectedTeamId,
            bestPerformer = bestPerformer,
            nextGame = nextGame,
            awayLogo = awayLogo,
            homeLogo = homeLogo,
            isFinal = true,
            isWin = isWin,
            typefaces = fonts,
        )
    }

    /**
     * Renders the NEXT GAME matchup card (away/home logos, two-line team names + VS, dark info box
     * with PHT date/time + golden countdown & venue, top-left "NEXT GAME" badge).
     */
    fun renderNextGameScoreboard(
        context: Context,
        game: NbaGame,
        now: Instant,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        widthDp: Float,
        heightDp: Float,
        maxBytesCap: Long,
    ): Bitmap = allocateAndRender(context, widthDp, heightDp, maxBytesCap) { canvas, wPx, hPx, fonts ->
        drawNextGame(
            canvas = canvas,
            widthPx = wPx,
            heightPx = hPx,
            game = game,
            now = now,
            awayLogo = awayLogo,
            homeLogo = homeLogo,
            typefaces = fonts,
            awayTypeface = ScoreboardFonts.loadTeamNameTypeface(context, game.awayTeamId) ?: fonts.display,
            homeTypeface = ScoreboardFonts.loadTeamNameTypeface(context, game.homeTeamId) ?: fonts.display,
        )
    }

    private fun allocateAndRender(
        context: Context,
        widthDp: Float,
        heightDp: Float,
        maxBytesCap: Long,
        draw: (Canvas, Int, Int, ScoreboardTypefaces) -> Unit,
    ): Bitmap {
        val safeWidthDp = widthDp.coerceAtLeast(160f)
        val safeHeightDp = heightDp.coerceAtLeast(100f)
        val displayDensity = context.resources.displayMetrics.density
        var scale = displayDensity.coerceIn(1.5f, 2.5f)
        var widthPx = max(160, (safeWidthDp * scale).roundToInt())
        var heightPx = max(100, (safeHeightDp * scale).roundToInt())

        val capBytes = maxBytesCap.coerceAtLeast(256L * 1024L)
        while ((widthPx.toLong() * heightPx.toLong() * 4L) > capBytes && scale > 0.75f) {
            scale *= 0.85f
            widthPx = max(160, (safeWidthDp * scale).roundToInt())
            heightPx = max(100, (safeHeightDp * scale).roundToInt())
        }

        val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), widthPx, heightPx, ScoreboardFonts.load(context))
        return bitmap
    }

    private fun drawDiagonalTeamBackground(
        canvas: Canvas,
        w: Float,
        h: Float,
        awayPrimary: Int,
        homePrimary: Int,
    ) {
        val awayBg = tuneBackgroundTeamColor(awayPrimary)
        val homeBg = tuneBackgroundTeamColor(homePrimary)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(awayBg, Color.BLACK, homeBg),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)
    }

    private fun drawTopLeftBadge(
        canvas: Canvas,
        w: Float,
        h: Float,
        text: String,
        bgColor: Int,
        unit: Float,
        typefaces: ScoreboardTypefaces,
        isCompactPill: Boolean,
    ) {
        val textSize = (if (isCompactPill) 9.8f else 9.0f) * unit
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.display
            this.textSize = textSize
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.03f
        }
        val textW = textPaint.measureText(text)
        val padX = (if (isCompactPill) 10.5f else 9.5f) * unit
        val pillH = 15.2f * unit
        val pillW = max(textW + padX * 2f, if (isCompactPill) 38f * unit else 50f * unit)

        // Center horizontally above the away column while keeping safe left margin from corner radius.
        val idealCx = w * if (isCompactPill) BitmapScoreboardMetrics.LEFT_COL_CENTER_FRAC else 0.145f
        val minLeft = w * 0.055f
        val left = max(minLeft, idealCx - pillW / 2f)
        val centerY = h * BitmapScoreboardMetrics.REFRESH_CENTER_Y_FRAC
        val rect = RectF(left, centerY - pillH / 2f, left + pillW, centerY + pillH / 2f)
        val radius = pillH / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val bounds = Rect()
        textPaint.getTextBounds(text, 0, text.length, bounds)
        val baselineY = centerY + bounds.height() / 2f - bounds.bottom
        canvas.drawText(text, rect.centerX(), baselineY, textPaint)
    }

    private fun drawDarkPanel(canvas: Canvas, panelRect: RectF, radius: Float, unit: Float) {
        val panelFillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            alpha = 128
            shader = LinearGradient(
                panelRect.left, panelRect.top, panelRect.right, panelRect.bottom,
                intArrayOf(0xFF282828.toInt(), 0xFF1F1F1F.toInt(), 0xFF0E0E0E.toInt()),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(panelRect, radius, radius, panelFillPaint)

        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                panelRect.left, panelRect.top, panelRect.right * 0.92f, panelRect.bottom * 0.85f,
                intArrayOf(
                    Color.argb(30, 255, 255, 255),
                    Color.argb(12, 255, 255, 255),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.35f, 0.72f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(panelRect, radius, radius, sheenPaint)

        val borderStroke = max(1f, unit * 0.85f)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = borderStroke
            color = Color.argb(135, 225, 225, 225)
        }
        val inset = borderStroke / 2f
        val borderRect = RectF(
            panelRect.left + inset,
            panelRect.top + inset,
            panelRect.right - inset,
            panelRect.bottom - inset,
        )
        canvas.drawRoundRect(
            borderRect,
            max(0f, radius - inset),
            max(0f, radius - inset),
            borderPaint,
        )
    }

    /**
     * Shared Live / Final scoreboard drawing routine.
     */
    fun drawGameScoreboard(
        canvas: Canvas,
        widthPx: Int,
        heightPx: Int,
        game: NbaGame,
        selectedTeamId: String,
        bestPerformer: BestPerformer?,
        nextGame: NbaGame?,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        isFinal: Boolean,
        isWin: Boolean?,
        typefaces: ScoreboardTypefaces,
    ) {
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()
        val unit = min(w / 343f, h / 168f).coerceAtLeast(0.5f)

        val awayPrimary = parseColorInt(game.awayColorHex, 0xFF333842.toInt())
        val homePrimary = parseColorInt(game.homeColorHex, 0xFF333842.toInt())
        drawDiagonalTeamBackground(canvas, w, h, awayPrimary, homePrimary)

        // Top-left WIN/LOSS pill only in FINAL state when outcome is known.
        if (isFinal && isWin != null) {
            drawTopLeftBadge(
                canvas = canvas,
                w = w,
                h = h,
                text = if (isWin) "WIN" else "LOSS",
                bgColor = if (isWin) WIN_BADGE_GREEN else LOSS_BADGE_RED,
                unit = unit,
                typefaces = typefaces,
                isCompactPill = true,
            )
        }

        val hasNextGame = nextGame != null
        val panelLeft = w * BitmapScoreboardMetrics.PANEL_LEFT_FRAC
        val panelRight = w * BitmapScoreboardMetrics.PANEL_RIGHT_FRAC
        val panelTop = h * if (hasNextGame) {
            BitmapScoreboardMetrics.PANEL_TOP_WITH_NEXT_FRAC
        } else {
            BitmapScoreboardMetrics.PANEL_TOP_NO_NEXT_FRAC
        }
        val panelBottom = h * if (hasNextGame) {
            BitmapScoreboardMetrics.PANEL_BOTTOM_WITH_NEXT_FRAC
        } else {
            BitmapScoreboardMetrics.PANEL_BOTTOM_NO_NEXT_FRAC
        }
        val panelRect = RectF(panelLeft, panelTop, panelRight, panelBottom)
        val panelRadius = min(panelRect.width(), panelRect.height()) * 0.085f
        drawDarkPanel(canvas, panelRect, panelRadius, unit)

        drawSideColumns(canvas, w, h, game, awayPrimary, homePrimary, awayLogo, homeLogo, unit, typefaces)

        // Score colors: LIVE -> both white; FINAL -> winner golden yellow, loser white.
        val awayNum = game.awayScore.toIntOrNull()
        val homeNum = game.homeScore.toIntOrNull()
        val awayScoreColor = if (isFinal && awayNum != null && homeNum != null && awayNum > homeNum) {
            GOLD_ACCENT
        } else {
            Color.WHITE
        }
        val homeScoreColor = if (isFinal && awayNum != null && homeNum != null && homeNum > awayNum) {
            GOLD_ACCENT
        } else {
            Color.WHITE
        }
        val statusText = if (isFinal) "FINAL" else PhtScheduleFormatter.formatLiveClockCompact(game)

        drawCenterPanelContent(
            canvas = canvas,
            panelRect = panelRect,
            game = game,
            statusText = statusText,
            awayScoreColor = awayScoreColor,
            homeScoreColor = homeScoreColor,
            bestPerformer = bestPerformer,
            unit = unit,
            typefaces = typefaces,
        )

        if (nextGame != null) {
            val nextText = PhtScheduleFormatter.formatNextGameBanner(nextGame, selectedTeamId)
            val maxNextWidth = w * 0.88f
            val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = typefaces.bodySemiBold
                textSize = 9.6f * unit
                textAlign = Paint.Align.CENTER
                letterSpacing = 0.01f
            }
            fitTextSize(nextPaint, nextText, maxNextWidth, minSizePx = 7.2f * unit)
            val finalNextText = TextUtils.ellipsize(
                nextText,
                nextPaint,
                maxNextWidth,
                TextUtils.TruncateAt.END,
            ).toString()

            val nextCenterY = (panelBottom + h) / 2f
            val fm = nextPaint.fontMetrics
            val baselineY = nextCenterY - (fm.ascent + fm.descent) / 2f
            canvas.drawText(finalNextText, w / 2f, baselineY, nextPaint)
        }
    }

    /**
     * NEXT GAME layout matching the reference screenshot.
     */
    fun drawNextGame(
        canvas: Canvas,
        widthPx: Int,
        heightPx: Int,
        game: NbaGame,
        now: Instant,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        typefaces: ScoreboardTypefaces,
        awayTypeface: Typeface,
        homeTypeface: Typeface,
    ) {
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()
        val unit = min(w / 343f, h / 168f).coerceAtLeast(0.5f)

        val awayPrimary = parseColorInt(game.awayColorHex, 0xFF333842.toInt())
        val homePrimary = parseColorInt(game.homeColorHex, 0xFF333842.toInt())
        drawDiagonalTeamBackground(canvas, w, h, awayPrimary, homePrimary)

        drawTopLeftBadge(
            canvas = canvas,
            w = w,
            h = h,
            text = "NEXT GAME",
            bgColor = NEXT_BADGE_DARK,
            unit = unit,
            typefaces = typefaces,
            isCompactPill = false,
        )

        drawSideColumns(canvas, w, h, game, awayPrimary, homePrimary, awayLogo, homeLogo, unit, typefaces)

        // Center matchup: two-line full team names with "VS" between them.
        val matchLeft = w * (BitmapScoreboardMetrics.PANEL_LEFT_FRAC + 0.015f)
        val matchRight = w * (BitmapScoreboardMetrics.PANEL_RIGHT_FRAC - 0.015f)
        val matchW = matchRight - matchLeft
        val matchCenterX = (matchLeft + matchRight) / 2f
        val matchCenterY = h * 0.435f

        val (awayLine1, awayLine2) = formatTeamNameTwoLines(game.awayTeamId, game.awayName)
        val (homeLine1, homeLine2) = formatTeamNameTwoLines(game.homeTeamId, game.homeName)

        var teamSize = 15.8f * unit
        var vsSize = 12.0f * unit
        val minTeamSize = 8.4f * unit
        val gapToVs = 9.0f * unit

        val awayTeamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = awayTypeface
            textAlign = Paint.Align.CENTER
            textSize = teamSize
            letterSpacing = 0.01f
        }
        val homeTeamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = homeTypeface
            textAlign = Paint.Align.CENTER
            textSize = teamSize
            letterSpacing = 0.01f
        }
        val vsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.display
            textAlign = Paint.Align.CENTER
            textSize = vsSize
        }

        val maxAwayW = { max(awayTeamPaint.measureText(awayLine1), awayTeamPaint.measureText(awayLine2)) }
        val maxHomeW = { max(homeTeamPaint.measureText(homeLine1), homeTeamPaint.measureText(homeLine2)) }
        val vsW = { vsPaint.measureText("VS") }

        while (
            maxAwayW() + maxHomeW() + vsW() + gapToVs * 2f > matchW &&
            teamSize > minTeamSize
        ) {
            teamSize = (teamSize * 0.92f).coerceAtLeast(minTeamSize)
            vsSize = (teamSize * 0.76f).coerceAtLeast(7.2f * unit)
            awayTeamPaint.textSize = teamSize
            homeTeamPaint.textSize = teamSize
            vsPaint.textSize = vsSize
        }

        val finalAwayW = maxAwayW()
        val finalHomeW = maxHomeW()
        val finalVsW = vsW()
        val totalSpan = finalAwayW + gapToVs + finalVsW + gapToVs + finalHomeW
        val startX = matchCenterX - totalSpan / 2f

        val awayCx = startX + finalAwayW / 2f
        val vsCx = startX + finalAwayW + gapToVs + finalVsW / 2f
        val homeCx = startX + finalAwayW + gapToVs + finalVsW + gapToVs + finalHomeW / 2f

        val lineHeight = teamSize * 1.12f
        val awayCapOffset = teamNameCapOffset(awayTeamPaint, awayLine1.ifBlank { awayLine2 })
        val homeCapOffset = teamNameCapOffset(homeTeamPaint, homeLine1.ifBlank { homeLine2 })
        drawTwoLineTeamName(canvas, awayLine1, awayLine2, awayCx, matchCenterY, lineHeight, awayCapOffset, awayTeamPaint)
        drawTwoLineTeamName(canvas, homeLine1, homeLine2, homeCx, matchCenterY, lineHeight, homeCapOffset, homeTeamPaint)

        val vsBounds = Rect()
        vsPaint.getTextBounds("VS", 0, 2, vsBounds)
        canvas.drawText("VS", vsCx, matchCenterY + vsBounds.height() / 2f - vsBounds.bottom, vsPaint)

        // Bottom dark rounded info box with thin light border.
        val boxRect = RectF(
            w * 0.255f,
            h * 0.605f,
            w * 0.745f,
            h * 0.818f,
        )
        val boxRadius = min(boxRect.width(), boxRect.height()) * 0.20f
        drawDarkPanel(canvas, boxRect, boxRadius, unit)

        val boxInnerW = boxRect.width() * 0.90f
        val dateText = PhtScheduleFormatter.formatGameTimePht(game.startTime, now)
        val metaText = formatNextGameMetaLine(game.startTime, game.venue, now)

        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.bodyBold
            textSize = 10.6f * unit
            textAlign = Paint.Align.CENTER
        }
        fitTextSize(datePaint, dateText, boxInnerW, minSizePx = 7.0f * unit)
        val finalDate = TextUtils.ellipsize(
            dateText,
            datePaint,
            boxInnerW,
            TextUtils.TruncateAt.END,
        ).toString()

        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GOLD_ACCENT
            typeface = typefaces.bodySemiBold
            textSize = 9.4f * unit
            textAlign = Paint.Align.CENTER
        }
        fitTextSize(metaPaint, metaText, boxInnerW, minSizePx = 6.2f * unit)
        val finalMeta = TextUtils.ellipsize(
            metaText,
            metaPaint,
            boxInnerW,
            TextUtils.TruncateAt.END,
        ).toString()

        val line1CenterY = boxRect.top + boxRect.height() * 0.34f
        val line2CenterY = boxRect.top + boxRect.height() * 0.69f
        val dfm = datePaint.fontMetrics
        val mfm = metaPaint.fontMetrics
        canvas.drawText(finalDate, boxRect.centerX(), line1CenterY - (dfm.ascent + dfm.descent) / 2f, datePaint)
        canvas.drawText(finalMeta, boxRect.centerX(), line2CenterY - (mfm.ascent + mfm.descent) / 2f, metaPaint)
    }

    private fun teamNameCapOffset(paint: Paint, sample: String): Float {
        val bounds = Rect()
        paint.getTextBounds(sample, 0, sample.length, bounds)
        return bounds.height() / 2f - bounds.bottom
    }

    private fun drawTwoLineTeamName(
        canvas: Canvas,
        line1: String,
        line2: String,
        centerX: Float,
        centerY: Float,
        lineHeight: Float,
        capOffset: Float,
        paint: Paint,
    ) {
        if (line1.isBlank()) {
            canvas.drawText(line2, centerX, centerY + capOffset, paint)
        } else {
            canvas.drawText(line1, centerX, centerY - lineHeight * 0.50f + capOffset, paint)
            canvas.drawText(line2, centerX, centerY + lineHeight * 0.50f + capOffset, paint)
        }
    }

    private fun drawSideColumns(
        canvas: Canvas,
        w: Float,
        h: Float,
        game: NbaGame,
        awayPrimary: Int,
        homePrimary: Int,
        awayLogo: Bitmap?,
        homeLogo: Bitmap?,
        unit: Float,
        typefaces: ScoreboardTypefaces,
    ) {
        val sideColW = w * BitmapScoreboardMetrics.PANEL_LEFT_FRAC
        val logoRowTop = h * 0.255f
        val logoRowBottom = h * 0.640f
        val recordTextY = h * 0.705f
        val confTextY = h * 0.778f

        drawTeamSideColumn(
            canvas = canvas,
            centerX = w * BitmapScoreboardMetrics.LEFT_COL_CENTER_FRAC,
            colWidth = sideColW,
            logoTop = logoRowTop,
            logoBottom = logoRowBottom,
            recordBaselineY = recordTextY,
            confBaselineY = confTextY,
            abbreviation = game.awayAbbreviation,
            colorInt = awayPrimary,
            logo = awayLogo,
            record = formatScoreboardRecord(game.awayRecord),
            conferencePlace = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
            unit = unit,
            typefaces = typefaces,
        )
        drawTeamSideColumn(
            canvas = canvas,
            centerX = w * BitmapScoreboardMetrics.RIGHT_COL_CENTER_FRAC,
            colWidth = sideColW,
            logoTop = logoRowTop,
            logoBottom = logoRowBottom,
            recordBaselineY = recordTextY,
            confBaselineY = confTextY,
            abbreviation = game.homeAbbreviation,
            colorInt = homePrimary,
            logo = homeLogo,
            record = formatScoreboardRecord(game.homeRecord),
            conferencePlace = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
            unit = unit,
            typefaces = typefaces,
        )
    }

    private fun drawTeamSideColumn(
        canvas: Canvas,
        centerX: Float,
        colWidth: Float,
        logoTop: Float,
        logoBottom: Float,
        recordBaselineY: Float,
        confBaselineY: Float,
        abbreviation: String,
        colorInt: Int,
        logo: Bitmap?,
        record: String,
        conferencePlace: String,
        unit: Float,
        typefaces: ScoreboardTypefaces,
    ) {
        val availLogoW = colWidth * 0.72f
        val availLogoH = (logoBottom - logoTop).coerceAtLeast(16f)
        val maxBox = min(availLogoW, availLogoH)
        val logoCenterY = (logoTop + logoBottom) / 2f

        if (logo != null && !logo.isRecycled && logo.width > 0 && logo.height > 0) {
            val fitScale = min(maxBox / logo.width.toFloat(), maxBox / logo.height.toFloat())
            val drawW = logo.width * fitScale
            val drawH = logo.height * fitScale
            val dst = RectF(
                centerX - drawW / 2f,
                logoCenterY - drawH / 2f,
                centerX + drawW / 2f,
                logoCenterY + drawH / 2f,
            )
            val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(logo, null, dst, logoPaint)
        } else {
            val radius = maxBox * 0.44f
            val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorInt
                style = Paint.Style.FILL
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(120, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = max(1f, unit * 0.9f)
            }
            canvas.drawCircle(centerX, logoCenterY, radius, circlePaint)
            canvas.drawCircle(centerX, logoCenterY, radius, strokePaint)

            val abbrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = typefaces.display
                textSize = radius * 0.72f
                textAlign = Paint.Align.CENTER
            }
            val fm = abbrPaint.fontMetrics
            canvas.drawText(
                abbreviation,
                centerX,
                logoCenterY - (fm.ascent + fm.descent) / 2f,
                abbrPaint,
            )
        }

        val maxLabelW = colWidth * 0.90f
        val recordPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.bodySemiBold
            textSize = 10.6f * unit
            textAlign = Paint.Align.CENTER
        }
        fitTextSize(recordPaint, record, maxLabelW, minSizePx = 7.0f * unit)
        canvas.drawText(record, centerX, recordBaselineY, recordPaint)

        val confPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(238, 245, 245, 245)
            typeface = typefaces.bodySemiBold
            textSize = 9.8f * unit
            textAlign = Paint.Align.CENTER
        }
        fitTextSize(confPaint, conferencePlace, maxLabelW, minSizePx = 6.5f * unit)
        val finalConf = TextUtils.ellipsize(
            conferencePlace,
            confPaint,
            maxLabelW,
            TextUtils.TruncateAt.END,
        ).toString()
        canvas.drawText(finalConf, centerX, confBaselineY, confPaint)
    }

    private fun drawCenterPanelContent(
        canvas: Canvas,
        panelRect: RectF,
        game: NbaGame,
        statusText: String,
        awayScoreColor: Int,
        homeScoreColor: Int,
        bestPerformer: BestPerformer?,
        unit: Float,
        typefaces: ScoreboardTypefaces,
    ) {
        val padX = panelRect.width() * 0.06f
        val innerLeft = panelRect.left + padX
        val innerRight = panelRect.right - padX
        val innerW = innerRight - innerLeft
        val panelH = panelRect.height()
        val hasPlayer = bestPerformer != null

        val quarterCount = maxOf(4, game.period, game.awayQuarterScores.size, game.homeQuarterScores.size)
        val hasOvertimeCols = quarterCount > 4

        val scoreBandTop = panelRect.top + panelH * if (hasPlayer) 0.08f else 0.12f
        val scoreBandBottom = panelRect.top + panelH * when {
            hasPlayer && hasOvertimeCols -> 0.50f
            hasPlayer -> 0.55f
            hasOvertimeCols -> 0.58f
            else -> 0.64f
        }
        val quarterBandTop = scoreBandBottom + panelH * 0.02f
        val quarterBandBottom = panelRect.top + panelH * if (hasPlayer) 0.80f else 0.88f
        val playerBandCenterY = panelRect.top + panelH * 0.90f

        drawMainScoreBand(
            canvas = canvas,
            innerLeft = innerLeft,
            innerRight = innerRight,
            top = scoreBandTop,
            bottom = scoreBandBottom,
            game = game,
            statusText = statusText,
            awayScoreColor = awayScoreColor,
            homeScoreColor = homeScoreColor,
            unit = unit,
            typefaces = typefaces,
        )

        drawQuarterScoresBand(
            canvas = canvas,
            innerLeft = innerLeft,
            innerRight = innerRight,
            top = quarterBandTop,
            bottom = quarterBandBottom,
            game = game,
            quarterCount = quarterCount,
            showOtHeader = hasOvertimeCols,
            unit = unit,
            typefaces = typefaces,
        )

        if (bestPerformer != null) {
            drawTopScorerLine(
                canvas = canvas,
                centerX = panelRect.centerX(),
                centerY = playerBandCenterY,
                maxWidth = innerW,
                performer = bestPerformer,
                unit = unit,
                typefaces = typefaces,
            )
        }
    }

    private fun drawMainScoreBand(
        canvas: Canvas,
        innerLeft: Float,
        innerRight: Float,
        top: Float,
        bottom: Float,
        game: NbaGame,
        statusText: String,
        awayScoreColor: Int,
        homeScoreColor: Int,
        unit: Float,
        typefaces: ScoreboardTypefaces,
    ) {
        val innerW = innerRight - innerLeft
        val bandH = (bottom - top).coerceAtLeast(16f)
        val centerX = (innerLeft + innerRight) / 2f

        val awayAbbr = game.awayAbbreviation.uppercase()
        val homeAbbr = game.homeAbbreviation.uppercase()
        val awayScoreText = game.awayScore.ifBlank { "0" }
        val homeScoreText = game.homeScore.ifBlank { "0" }

        val abbrTextSize = (11.5f * unit).coerceAtMost(bandH * 0.25f)
        val abbrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.display
            textSize = abbrTextSize
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.02f
        }
        val abbrBounds = Rect()
        abbrPaint.getTextBounds("MIA", 0, 3, abbrBounds)
        val abbrBaseline = top + abbrBounds.height() + bandH * 0.04f

        val scoreTop = abbrBaseline + bandH * 0.06f
        val scoreAvailH = (bottom - scoreTop).coerceAtLeast(12f)
        val scoreCenterY = (scoreTop + bottom) / 2f

        var scoreSize = min(33f * unit, scoreAvailH * 1.15f)
        var statusSize = min(16.5f * unit, scoreAvailH * 0.56f)
        val minScoreSize = 15f * unit
        val minStatusSize = 9.0f * unit
        val minGap = 6.5f * unit

        val awayScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = awayScoreColor
            typeface = typefaces.display
            textAlign = Paint.Align.CENTER
            textSize = scoreSize
        }
        val homeScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = homeScoreColor
            typeface = typefaces.display
            textAlign = Paint.Align.CENTER
            textSize = scoreSize
        }
        val statusPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.display
            textAlign = Paint.Align.CENTER
            textSize = statusSize
            letterSpacing = 0.02f
        }

        val awayW = { awayScorePaint.measureText(awayScoreText) }
        val homeW = { homeScorePaint.measureText(homeScoreText) }
        val statusW = { statusPaint.measureText(statusText) }

        while (
            awayW() + homeW() + statusW() + minGap * 2f > innerW &&
            (scoreSize > minScoreSize || statusSize > minStatusSize)
        ) {
            if (scoreSize > minScoreSize) {
                scoreSize = (scoreSize * 0.93f).coerceAtLeast(minScoreSize)
                awayScorePaint.textSize = scoreSize
                homeScorePaint.textSize = scoreSize
            }
            if (awayW() + homeW() + statusW() + minGap * 2f > innerW && statusSize > minStatusSize) {
                statusSize = (statusSize * 0.93f).coerceAtLeast(minStatusSize)
                statusPaint.textSize = statusSize
            }
        }

        val finalAwayW = awayW()
        val finalHomeW = homeW()
        val maxSideW = max(finalAwayW, finalHomeW)

        val sidePad = (innerW * 0.03f)
        val idealColCenterOffset = innerW * 0.34f
        val maxAllowedCenterOffset = (innerW / 2f) - sidePad - (maxSideW / 2f)
        val colOffset = min(idealColCenterOffset, maxAllowedCenterOffset).coerceAtLeast(innerW * 0.28f)

        val awayCenterX = centerX - colOffset
        val homeCenterX = centerX + colOffset

        val maxStatusAvailW = ((homeCenterX - finalHomeW / 2f) - (awayCenterX + finalAwayW / 2f) - minGap * 1.6f)
            .coerceAtLeast(16f)
        fitTextSize(statusPaint, statusText, maxStatusAvailW, minSizePx = minStatusSize * 0.85f)
        val finalStatusText = TextUtils.ellipsize(
            statusText,
            statusPaint,
            maxStatusAvailW,
            TextUtils.TruncateAt.END,
        ).toString()

        canvas.drawText(awayAbbr, awayCenterX, abbrBaseline, abbrPaint)
        canvas.drawText(homeAbbr, homeCenterX, abbrBaseline, abbrPaint)

        val awayBounds = Rect()
        awayScorePaint.getTextBounds(awayScoreText, 0, awayScoreText.length, awayBounds)
        val scoreBaseline = scoreCenterY + awayBounds.height() / 2f - awayBounds.bottom

        canvas.drawText(awayScoreText, awayCenterX, scoreBaseline, awayScorePaint)
        canvas.drawText(homeScoreText, homeCenterX, scoreBaseline, homeScorePaint)

        val statusBounds = Rect()
        statusPaint.getTextBounds(finalStatusText, 0, finalStatusText.length, statusBounds)
        val statusBaseline = scoreCenterY + statusBounds.height() / 2f - statusBounds.bottom + bandH * 0.01f
        canvas.drawText(finalStatusText, centerX, statusBaseline, statusPaint)
    }

    private fun drawQuarterScoresBand(
        canvas: Canvas,
        innerLeft: Float,
        innerRight: Float,
        top: Float,
        bottom: Float,
        game: NbaGame,
        quarterCount: Int,
        showOtHeader: Boolean,
        unit: Float,
        typefaces: ScoreboardTypefaces,
    ) {
        val innerW = innerRight - innerLeft
        val bandH = (bottom - top).coerceAtLeast(14f)
        val centerX = (innerLeft + innerRight) / 2f

        val baseSize = when {
            quarterCount <= 4 -> 9.6f * unit
            quarterCount == 5 -> 8.8f * unit
            else -> 8.0f * unit
        }

        val abbrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.bodyBold
            textSize = baseSize
            textAlign = Paint.Align.LEFT
        }
        val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(242, 245, 245, 245)
            typeface = typefaces.bodySemiBold
            textSize = baseSize
            textAlign = Paint.Align.CENTER
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 200, 200, 200)
            typeface = typefaces.bodySemiBold
            textSize = (baseSize * 0.78f).coerceAtLeast(6.0f * unit)
            textAlign = Paint.Align.CENTER
        }

        var abbrColW = max(abbrPaint.measureText(game.awayAbbreviation), abbrPaint.measureText(game.homeAbbreviation))
        var labelToFirstGap = (if (quarterCount <= 4) 9.5f else 6.5f) * unit
        var qColW = max(scorePaint.measureText("38"), scorePaint.measureText("2OT")) +
            (if (quarterCount <= 4) 6.5f else 3.2f) * unit

        while (abbrColW + labelToFirstGap + qColW * quarterCount > innerW && abbrPaint.textSize > 6.2f * unit) {
            val factor = 0.92f
            abbrPaint.textSize *= factor
            scorePaint.textSize *= factor
            headerPaint.textSize = (scorePaint.textSize * 0.78f).coerceAtLeast(5.5f * unit)
            abbrColW = max(abbrPaint.measureText(game.awayAbbreviation), abbrPaint.measureText(game.homeAbbreviation))
            labelToFirstGap *= factor
            qColW = max(scorePaint.measureText("38"), scorePaint.measureText("2OT")) + 2.6f * unit
        }

        val totalTableW = (abbrColW + labelToFirstGap + qColW * quarterCount).coerceAtMost(innerW)
        val tableLeft = centerX - totalTableW / 2f
        val effectiveQColW = ((totalTableW - abbrColW - labelToFirstGap) / quarterCount).coerceAtLeast(1f)

        val headerHeight = if (showOtHeader) bandH * 0.28f else 0f
        val dataBandH = bandH - headerHeight
        val awayCenterY = top + headerHeight + dataBandH * 0.27f
        val homeCenterY = top + headerHeight + dataBandH * 0.75f

        val fm = scorePaint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f

        if (showOtHeader) {
            val hfm = headerPaint.fontMetrics
            val headerBaseline = top + headerHeight * 0.55f - (hfm.ascent + hfm.descent) / 2f
            for (i in 0 until quarterCount) {
                val label = when {
                    i < 4 -> "${i + 1}"
                    i == 4 -> "OT"
                    else -> "${i - 3}OT"
                }
                val colCx = tableLeft + abbrColW + labelToFirstGap + effectiveQColW * (i + 0.5f)
                canvas.drawText(label, colCx, headerBaseline, headerPaint)
            }
        }

        canvas.drawText(game.awayAbbreviation.uppercase(), tableLeft, awayCenterY + baselineOffset, abbrPaint)
        for (i in 0 until quarterCount) {
            val value = quarterValueOrDash(game.awayQuarterScores, i, game.period)
            val colCx = tableLeft + abbrColW + labelToFirstGap + effectiveQColW * (i + 0.5f)
            scorePaint.color = if (value == EN_DASH) Color.argb(185, 220, 220, 220) else Color.argb(242, 245, 245, 245)
            canvas.drawText(value, colCx, awayCenterY + baselineOffset, scorePaint)
        }

        canvas.drawText(game.homeAbbreviation.uppercase(), tableLeft, homeCenterY + baselineOffset, abbrPaint)
        for (i in 0 until quarterCount) {
            val value = quarterValueOrDash(game.homeQuarterScores, i, game.period)
            val colCx = tableLeft + abbrColW + labelToFirstGap + effectiveQColW * (i + 0.5f)
            scorePaint.color = if (value == EN_DASH) Color.argb(185, 220, 220, 220) else Color.argb(242, 245, 245, 245)
            canvas.drawText(value, colCx, homeCenterY + baselineOffset, scorePaint)
        }
    }

    private fun quarterValueOrDash(scores: List<String>, index: Int, currentPeriod: Int): String {
        val raw = scores.getOrNull(index)?.trim().orEmpty()
        if (raw.isEmpty()) return EN_DASH
        if (currentPeriod > 0 && index + 1 > currentPeriod && raw == "0") return EN_DASH
        return raw
    }

    private fun drawTopScorerLine(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        maxWidth: Float,
        performer: BestPerformer,
        unit: Float,
        typefaces: ScoreboardTypefaces,
    ) {
        val (namePart, statsPart) = formatScoreboardTopScorer(performer)
        val suffix = " - $statsPart"
        val baseSize = 9.0f * unit
        val minSize = 6.8f * unit

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = typefaces.bodySemiBold
            textSize = baseSize
            textAlign = Paint.Align.CENTER
        }

        val fullText = namePart + suffix
        fitTextSize(paint, fullText, maxWidth, minSizePx = minSize)

        val finalText = if (paint.measureText(fullText) <= maxWidth) {
            fullText
        } else {
            val suffixW = paint.measureText(suffix)
            val nameMaxW = (maxWidth - suffixW).coerceAtLeast(16f)
            val ellipsizedName = TextUtils.ellipsize(
                namePart,
                paint,
                nameMaxW,
                TextUtils.TruncateAt.END,
            ).toString()
            ellipsizedName + suffix
        }

        val fm = paint.fontMetrics
        val baselineY = centerY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(finalText, centerX, baselineY, paint)
    }

    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float, minSizePx: Float) {
        while (paint.measureText(text) > maxWidth && paint.textSize > minSizePx) {
            paint.textSize = (paint.textSize * 0.93f).coerceAtLeast(minSizePx)
        }
    }

    private fun parseColorInt(hex: String, fallback: Int): Int {
        val argb = WidgetThemeResolver.parseHexArgb(hex, fallback.toLong() and 0xFFFFFFFFL)
        return (argb and 0xFFFFFFFFL).toInt()
    }

    private fun tuneBackgroundTeamColor(color: Int): Int {
        val lum = relativeLuminance(color)
        return when {
            lum > 0.35 -> blendToward(color, Color.BLACK, 0.52f)
            lum > 0.20 -> blendToward(color, Color.BLACK, 0.34f)
            lum > 0.08 -> blendToward(color, Color.BLACK, 0.20f)
            else -> color
        }
    }

    fun ensureReadableOnDark(color: Int, background: Int, minContrast: Double = 4.6): Int {
        var candidate = color
        var steps = 0
        while (contrastRatio(candidate, background) < minContrast && steps < 18) {
            candidate = blendToward(candidate, Color.WHITE, 0.14f)
            steps++
        }
        return candidate
    }

    private fun blendToward(color: Int, target: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val r = (Color.red(color) * inv + Color.red(target) * t).roundToInt().coerceIn(0, 255)
        val g = (Color.green(color) * inv + Color.green(target) * t).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(color) * inv + Color.blue(target) * t).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun contrastRatio(fg: Int, bg: Int): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Int): Double {
        fun channel(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(Color.red(color)) +
            0.7152 * channel(Color.green(color)) +
            0.0722 * channel(Color.blue(color))
    }
}

package com.stephen.heatcentral.data

import kotlin.math.roundToInt

enum class WidgetThemePreset(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val previewPrimaryHex: String?,
    val previewSecondaryHex: String?,
) {
    TEAM_DYNAMIC(
        id = "team_dynamic",
        displayName = "Team Colors",
        subtitle = "Matches selected NBA team",
        previewPrimaryHex = null,
        previewSecondaryHex = null,
    ),
    COURTSIDE(
        id = "courtside",
        displayName = "Courtside",
        subtitle = "Basketball orange & warm amber",
        previewPrimaryHex = "#F28C28",
        previewSecondaryHex = "#FFC66D",
    ),
    MIDNIGHT_GLASS(
        id = "midnight_glass",
        displayName = "Midnight",
        subtitle = "Royal indigo & sky frost",
        previewPrimaryHex = "#4F6DFF",
        previewSecondaryHex = "#38BDF8",
    ),
    SUNSET_ARENA(
        id = "sunset_arena",
        displayName = "Sunset",
        subtitle = "Arena ember & warm gold",
        previewPrimaryHex = "#D84315",
        previewSecondaryHex = "#FFB300",
    ),
    EMERALD_COURT(
        id = "emerald_court",
        displayName = "Hardwood",
        subtitle = "Emerald green & champagne",
        previewPrimaryHex = "#007A33",
        previewSecondaryHex = "#D4AF37",
    );

    companion object {
        fun fromId(id: String?): WidgetThemePreset =
            entries.firstOrNull { it.id == id } ?: if (id == "heat_vice") COURTSIDE else TEAM_DYNAMIC
    }
}

enum class GlassIntensity(
    val id: String,
    val displayName: String,
    val surfaceAlpha: Float,
    val gradientBlend: Float,
    val glowAlpha: Float,
    val borderAlpha: Float,
) {
    SUBTLE(
        id = "subtle",
        displayName = "Airy",
        surfaceAlpha = 0.08f,
        gradientBlend = 0.20f,
        glowAlpha = 0.22f,
        borderAlpha = 0.12f,
    ),
    BALANCED(
        id = "balanced",
        displayName = "Frosted",
        surfaceAlpha = 0.12f,
        gradientBlend = 0.28f,
        glowAlpha = 0.28f,
        borderAlpha = 0.18f,
    ),
    BOLD(
        id = "bold",
        displayName = "Rich",
        surfaceAlpha = 0.16f,
        gradientBlend = 0.36f,
        glowAlpha = 0.34f,
        borderAlpha = 0.24f,
    );

    companion object {
        fun fromId(id: String?): GlassIntensity = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

/**
 * Pure ARGB palette resolved from the active [WidgetThemePreset], [NbaTeam], and [GlassIntensity].
 * Shared identically by the Glance home-screen widget and the Compose app UI so zero colors are hardcoded.
 */
data class ResolvedWidgetPalette(
    val preset: WidgetThemePreset,
    val intensity: GlassIntensity,
    val primaryColor: Long,
    val secondaryColor: Long,
    val appBackground: Long,
    val backgroundStart: Long,
    val backgroundMid: Long,
    val backgroundEnd: Long,
    val glowPrimary: Long,
    val glowSecondary: Long,
    val glassSurface: Long,
    val glassSurfaceStrong: Long,
    val glassHighlight: Long,
    val glassBorderTop: Long,
    val glassBorderBottom: Long,
    val textPrimary: Long,
    val textSecondary: Long,
    val textMuted: Long,
    val accentHighlight: Long,
    val liveBadgeBg: Long,
    val liveBadgeText: Long,
    val winBadgeBg: Long,
    val winBadgeText: Long,
    val lossBadgeBg: Long,
    val lossBadgeText: Long,
    val nextBadgeBg: Long,
    val nextBadgeText: Long,
    val postponedBadgeBg: Long,
    val postponedBadgeText: Long,
)

object WidgetThemeResolver {
    private const val DARK_BASE = 0xFF151515L
    private const val DEEP_BASE = 0xFF080808L
    private const val SURFACE = 0xFF222222L
    private const val WHITE = 0xFFFFFFFFL

    fun resolveForWidget(
        preset: WidgetThemePreset,
        team: NbaTeam,
        intensity: GlassIntensity = GlassIntensity.BALANCED,
    ): ResolvedWidgetPalette = resolve(preset, team, intensity).let { palette ->
        palette.copy(
            glassSurface = withAlpha(palette.glassSurface, 0.5f),
            glassSurfaceStrong = withAlpha(palette.glassSurfaceStrong, 0.5f),
        )
    }

    fun resolve(
        preset: WidgetThemePreset,
        team: NbaTeam,
        intensity: GlassIntensity = GlassIntensity.BALANCED,
    ): ResolvedWidgetPalette {
        val rawPrimary = parseHexArgb(preset.previewPrimaryHex ?: team.primaryColorHex, 0xFF98002EL)
        val rawSecondary = parseHexArgb(preset.previewSecondaryHex ?: team.secondaryColorHex, 0xFFF9A01BL)

        // Keep selected-team accents legible beneath white labels and controls.
        val primaryTone = darkenIfTooBright(rawPrimary, maxLuma = 0.35f)
        val secondaryTone = darkenIfTooBright(rawSecondary, maxLuma = 0.56f)
        val accentTone = lightenIfTooDark(rawSecondary, minLuma = 0.46f)

        val bgStart = blend(DEEP_BASE, primaryTone, intensity.gradientBlend * 0.12f)
        val bgMid = blend(DARK_BASE, blend(primaryTone, secondaryTone, 0.45f), intensity.gradientBlend * 0.08f)
        val bgEnd = blend(SURFACE, secondaryTone, intensity.gradientBlend * 0.10f)
        val appBg = DEEP_BASE

        val glassAlpha = (0.80f + intensity.surfaceAlpha).coerceAtMost(0.96f)
        val strongGlassAlpha = (glassAlpha + 0.06f).coerceAtMost(0.98f)

        return ResolvedWidgetPalette(
            preset = preset,
            intensity = intensity,
            primaryColor = primaryTone,
            secondaryColor = accentTone,
            appBackground = appBg,
            backgroundStart = bgStart,
            backgroundMid = bgMid,
            backgroundEnd = bgEnd,
            glowPrimary = withAlpha(rawPrimary, intensity.glowAlpha * 0.14f),
            glowSecondary = withAlpha(rawSecondary, intensity.glowAlpha * 0.10f),
            glassSurface = withAlpha(SURFACE, glassAlpha),
            glassSurfaceStrong = withAlpha(SURFACE, strongGlassAlpha),
            glassHighlight = withAlpha(WHITE, (intensity.borderAlpha * 0.24f).coerceAtMost(0.08f)),
            glassBorderTop = withAlpha(WHITE, intensity.borderAlpha),
            glassBorderBottom = withAlpha(WHITE, intensity.borderAlpha * 0.25f),
            textPrimary = 0xFFFFFFFFL,
            textSecondary = 0xFFCCCCCCL,
            textMuted = 0xFFB0B0B0L,
            accentHighlight = accentTone,
            liveBadgeBg = 0xFFB71C1CL,
            liveBadgeText = WHITE,
            winBadgeBg = withAlpha(0xFF06451FL, 0.96f),
            winBadgeText = WHITE,
            lossBadgeBg = withAlpha(0xFFDC2626L, 0.86f),
            lossBadgeText = WHITE,
            nextBadgeBg = withAlpha(accentTone, 0.22f),
            nextBadgeText = WHITE,
            postponedBadgeBg = withAlpha(0xFFF59E0BL, 0.24f),
            postponedBadgeText = 0xFFFDE68AL,
        )
    }

    fun parseHexArgb(hex: String, fallback: Long): Long {
        val clean = hex.trim().removePrefix("#")
        return when (clean.length) {
            6 -> clean.toLongOrNull(16)?.or(0xFF000000L) ?: fallback
            8 -> clean.toLongOrNull(16) ?: fallback
            else -> fallback
        }
    }

    fun withAlpha(argb: Long, alpha: Float): Long {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().toLong()
        return (argb and 0x00FFFFFFL) or (a shl 24)
    }

    fun blend(c1: Long, c2: Long, ratio: Float): Long {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val a = ((alphaOf(c1) * inv) + (alphaOf(c2) * t)).roundToInt()
        val r = ((redOf(c1) * inv) + (redOf(c2) * t)).roundToInt()
        val g = ((greenOf(c1) * inv) + (greenOf(c2) * t)).roundToInt()
        val b = ((blueOf(c1) * inv) + (blueOf(c2) * t)).roundToInt()
        return (a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    private fun darkenIfTooBright(argb: Long, maxLuma: Float): Long {
        val luma = luminance(argb)
        if (luma <= maxLuma) return argb
        val factor = ((luma - maxLuma) / luma).coerceIn(0f, 0.65f)
        return blend(argb, DARK_BASE, factor)
    }

    private fun lightenIfTooDark(argb: Long, minLuma: Float): Long {
        val luma = luminance(argb)
        if (luma >= minLuma) return argb
        val factor = ((minLuma - luma) / (1f - luma).coerceAtLeast(0.01f)).coerceIn(0f, 0.72f)
        return blend(argb, WHITE, factor)
    }

    private fun luminance(argb: Long): Float {
        return (0.299f * redOf(argb) + 0.587f * greenOf(argb) + 0.114f * blueOf(argb)) / 255f
    }

    private fun alphaOf(argb: Long): Int = ((argb shr 24) and 0xFFL).toInt()
    private fun redOf(argb: Long): Int = ((argb shr 16) and 0xFFL).toInt()
    private fun greenOf(argb: Long): Int = ((argb shr 8) and 0xFFL).toInt()
    private fun blueOf(argb: Long): Int = (argb and 0xFFL).toInt()
}

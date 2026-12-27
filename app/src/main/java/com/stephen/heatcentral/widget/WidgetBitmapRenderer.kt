package com.stephen.heatcentral.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import android.view.WindowManager
import com.stephen.heatcentral.data.NbaTeams
import com.stephen.heatcentral.data.ResolvedWidgetPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Estimates Android's RemoteViews bitmap memory cap (6 * width * height bytes).
 * Always pair with target-dp downsampling so unfolding or resolution changes never exceed boot-time cap.
 */
fun calculateWidgetMemoryCapBytes(context: Context): Long {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val bounds = context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds
        if ((bounds != null) && (bounds.width() > 0) && (bounds.height() > 0)) {
            return 6L * bounds.width().toLong() * bounds.height().toLong()
        }
    }
    val dm = context.resources.displayMetrics
    return 6L * dm.widthPixels.toLong() * dm.heightPixels.toLong()
}

object TeamLogoCache {
    private const val LOGO_DIR_NAME = "team_logos"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000

    private val memoryCache = LruCache<String, Bitmap>(32)

    private fun logoDir(context: Context): File {
        return File(context.filesDir, LOGO_DIR_NAME).apply { mkdirs() }
    }

    private fun logoFile(context: Context, teamId: String): File {
        val safeId = teamId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        return File(logoDir(context), "$safeId.png")
    }

    suspend fun ensureLogosCached(
        context: Context,
        vararg requests: Pair<String, String>,
    ) = withContext(Dispatchers.IO) {
        for ((teamId, fallbackUrl) in requests) {
            if (teamId.isBlank()) continue
            val file = logoFile(context, teamId)
            if (file.exists() && file.length() > 100L) continue
            val urlStr = NbaTeams.logoUrlForTeamId(teamId, fallbackUrl)
            if (urlStr.isBlank()) continue
            downloadLogoToFile(urlStr, file)
        }
    }

    suspend fun loadLogoBitmap(
        context: Context,
        teamId: String,
        logoUrl: String = "",
        targetSizeDp: Int = 52,
        distinctImageCount: Int = 3,
        allowNetworkDownload: Boolean = true,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (teamId.isBlank()) return@withContext null
        val cacheKey = "${teamId}_$targetSizeDp"
        memoryCache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }

        val file = logoFile(context, teamId)
        if ((!file.exists() || file.length() < 100L) && allowNetworkDownload) {
            val resolvedUrl = NbaTeams.logoUrlForTeamId(teamId, logoUrl)
            if (resolvedUrl.isNotBlank()) {
                downloadLogoToFile(resolvedUrl, file)
            }
        }

        if (!file.exists() || file.length() < 100L) return@withContext null

        val decoded = decodeDownsampledLogo(
            context = context,
            sourceFile = file,
            targetSizeDp = targetSizeDp,
            distinctImageCount = distinctImageCount,
        ) ?: return@withContext null

        memoryCache.put(cacheKey, decoded)
        decoded
    }

    /**
     * Reads an already-cached logo bitmap synchronously (memory LRU or local disk only, zero network).
     */
    fun getCachedLogoSync(
        context: Context,
        teamId: String,
        targetSizeDp: Int = 64,
        distinctImageCount: Int = 3,
    ): Bitmap? {
        if (teamId.isBlank()) return null
        val cacheKey = "${teamId}_$targetSizeDp"
        memoryCache.get(cacheKey)?.let { if (!it.isRecycled) return it }
        val file = logoFile(context, teamId)
        if (!file.exists() || file.length() < 100L) return null
        val decoded = decodeDownsampledLogo(
            context = context,
            sourceFile = file,
            targetSizeDp = targetSizeDp,
            distinctImageCount = distinctImageCount,
        ) ?: return null
        memoryCache.put(cacheKey, decoded)
        return decoded
    }

    private fun downloadLogoToFile(urlString: String, target: File) {
        var connection: HttpURLConnection? = null
        val tmpFile = File(target.parentFile, "${target.name}.tmp")
        try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "CourtsideAndroid/1.0")
            }
            if (connection.responseCode !in 200..299) return
            connection.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (tmpFile.length() > 100L) {
                tmpFile.renameTo(target)
            } else {
                tmpFile.delete()
            }
        } catch (_: Exception) {
            tmpFile.delete()
        } finally {
            connection?.disconnect()
        }
    }

    private fun decodeDownsampledLogo(
        context: Context,
        sourceFile: File,
        targetSizeDp: Int,
        distinctImageCount: Int,
    ): Bitmap? {
        val density = context.resources.displayMetrics.density
        val targetPx = max(1, (targetSizeDp * density).roundToInt()).coerceAtMost(192)
        val perImageCapBytes = calculateWidgetMemoryCapBytes(context) / max(1, distinctImageCount)

        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        if ((bounds.outWidth <= 0) || (bounds.outHeight <= 0)) return null

        var sampleSize = 1
        while (
            ((bounds.outWidth / (sampleSize * 2)) >= targetPx &&
                (bounds.outHeight / (sampleSize * 2)) >= targetPx) ||
            ((bounds.outWidth / sampleSize) > targetPx * 2) ||
            ((bounds.outHeight / sampleSize) > targetPx * 2)
        ) {
            sampleSize *= 2
        }
        // ARGB_8888 = 4 bytes per pixel for crisp transparent PNG NBA logos.
        while ((max(1, bounds.outWidth / sampleSize).toLong() * max(1, bounds.outHeight / sampleSize).toLong() * 4L) > perImageCapBytes) {
            sampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = BitmapFactory.decodeFile(sourceFile.absolutePath, opts) ?: return null
        if ((sampled.width <= targetPx) && (sampled.height <= targetPx)) {
            return sampled
        }
        val scale = min(targetPx.toFloat() / sampled.width, targetPx.toFloat() / sampled.height)
        val outW = max(1, (sampled.width * scale).roundToInt())
        val outH = max(1, (sampled.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(sampled, outW, outH, true).also {
            if (it != sampled) sampled.recycle()
        }
    }
}

object GlassBackgroundRenderer {
    /**
     * Renders ONE shared theme-matched glassmorphism background bitmap (RGB_565) outside provideContent
     * so RemoteViews deduplicates it across all SizeMode.Responsive buckets.
     */
    fun renderBackground(
        context: Context,
        palette: ResolvedWidgetPalette,
        maxWidthDp: Int = 340,
        maxHeightDp: Int = 210,
        distinctImageCount: Int = 3,
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        // Keep resolution crisp while staying tiny (< 400KB in RGB_565).
        val desiredW = max(240, (maxWidthDp * min(density, 1.5f)).roundToInt())
        val desiredH = max(150, (maxHeightDp * min(density, 1.5f)).roundToInt())
        val perImageCapBytes = calculateWidgetMemoryCapBytes(context) / max(1, distinctImageCount)

        var width = desiredW
        var height = desiredH
        while ((width.toLong() * height.toLong() * 2L) > perImageCapBytes && width > 120 && height > 80) {
            width = (width * 0.8f).roundToInt()
            height = (height * 0.8f).roundToInt()
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Multi-stop diagonal gradient matching the active theme's primary & secondary colors.
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    palette.backgroundStart.toInt(),
                    palette.backgroundMid.toInt(),
                    palette.backgroundEnd.toInt(),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, basePaint)

        // 2. Soft blurred-feel radial ambient glow orbs behind opposite corners for glass depth.
        val primaryOrbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.14f, h * 0.16f, max(w, h) * 0.62f,
                intArrayOf(palette.glowPrimary.toInt(), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(w * 0.14f, h * 0.16f, max(w, h) * 0.62f, primaryOrbPaint)

        val secondaryOrbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.90f, h * 0.86f, max(w, h) * 0.58f,
                intArrayOf(palette.glowSecondary.toInt(), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(w * 0.90f, h * 0.86f, max(w, h) * 0.58f, secondaryOrbPaint)

        // 3. Soft translucent frosted sheen sweeping diagonally across top-left glass plane.
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.72f, h * 0.68f,
                intArrayOf(
                    palette.glassHighlight.toInt(),
                    Color.argb(18, 255, 255, 255),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, sheenPaint)

        // 4. Delicate glass specular reflection arc near top edge.
        val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.48f,
                intArrayOf(Color.argb(36, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val oval = RectF(-w * 0.25f, -h * 0.68f, w * 1.25f, h * 0.46f)
        canvas.drawOval(oval, arcPaint)

        // 5. Subtle gradient glass rim border (bright top-left, soft bottom-right) for crisp depth.
        val strokeWidth = max(1.5f, density * 0.9f)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    palette.glassBorderTop.toInt(),
                    Color.argb(26, 255, 255, 255),
                    palette.glassBorderBottom.toInt(),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val inset = strokeWidth / 2f
        canvas.drawRect(inset, inset, w - inset, h - inset, borderPaint)

        return bitmap
    }
}

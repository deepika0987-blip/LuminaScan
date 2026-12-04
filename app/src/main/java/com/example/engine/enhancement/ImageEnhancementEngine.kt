package com.example.engine.enhancement

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.SpeedOptimizationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class EnhancedBitmapResult(
    val enhancedBitmap: Bitmap,
    val metrics: DocumentQualityMetrics
)

class ImageEnhancementEngine {

    suspend fun analyzeAndEnhance(
        original: Bitmap,
        speedMode: SpeedOptimizationMode = SpeedOptimizationMode.AI_TURBO
    ): EnhancedBitmapResult = withContext(Dispatchers.Default) {
        val metrics = analyzeQuality(original)
        val applied = mutableListOf<String>()

        val maxWorkingDim = when (speedMode) {
            SpeedOptimizationMode.AI_TURBO -> 1500
            SpeedOptimizationMode.BALANCED -> 1750
            SpeedOptimizationMode.DEEP_ACCURACY -> 2100
        }

        // Scale down oversized phone photos or upscale low-res scans right away
        var working = prepareWorkingBitmap(original, metrics, maxWorkingDim, applied)

        // AI Smart Fast-Path: skip heavy pixel-by-pixel passes when scan is already crisp & clean
        val isCleanEnoughForFastPath = speedMode == SpeedOptimizationMode.AI_TURBO &&
            !metrics.isBlurry &&
            !metrics.isFaded &&
            !metrics.hasShadow &&
            !metrics.isTilted &&
            metrics.noiseLevel <= 0.35f

        if (isCleanEnoughForFastPath) {
            applyHardwareContrastFilter(working, contrast = 1.08f, brightness = 4f)
            applied.add("AI Fast-Path Crisp Boost")
            return@withContext EnhancedBitmapResult(
                enhancedBitmap = working,
                metrics = metrics.copy(appliedEnhancements = applied)
            )
        }

        // 2. Skew / Rotation correction
        if (metrics.isTilted && abs(metrics.estimatedSkewDeg) >= 1.5f) {
            working = rotateBitmap(working, -metrics.estimatedSkewDeg)
            applied.add("Deskew (${String.format("%.1f", -metrics.estimatedSkewDeg)}°)")
        }

        // 3. Shadow & uneven background illumination normalization (multi-core)
        if (metrics.hasShadow || (metrics.isFaded && speedMode != SpeedOptimizationMode.AI_TURBO)) {
            removeShadowsAndNormalizeParallel(working)
            applied.add("Shadow & Background Removal")
        }

        // 4. Noise & grain reduction (only when noisy & not skipped by Turbo)
        val noiseThreshold = if (speedMode == SpeedOptimizationMode.AI_TURBO) 0.42f else 0.24f
        if (metrics.noiseLevel > noiseThreshold) {
            applyEdgePreservingDenoiseParallel(working)
            applied.add("Grain & Noise Reduction")
        }

        // 5. Contrast & faded text boost
        if (metrics.isFaded || metrics.contrastScore < 0.55f) {
            if (metrics.isFaded) {
                enhanceContrastAndFadedInkParallel(working, gamma = 1.35f)
                applied.add("Faded Text & Contrast Boost")
            } else {
                applyHardwareContrastFilter(working, contrast = 1.18f, brightness = -6f)
                applied.add("Hardware Contrast Boost")
            }
        }

        // 6. Unsharp mask sharpening (skip pixel loop on Turbo when already decent)
        if (metrics.isBlurry || metrics.sharpnessScore < 0.55f || speedMode == SpeedOptimizationMode.DEEP_ACCURACY) {
            val sharpAmount = when {
                metrics.isBlurry -> 0.72f
                metrics.sharpnessScore < 0.55f -> 0.42f
                else -> 0.22f
            }
            applyUnsharpMaskParallel(working, amount = sharpAmount)
            applied.add(if (metrics.isBlurry) "AI-Guided Deblur Sharpen" else "Edge Sharpening")
        }

        if (applied.isEmpty()) {
            applied.add("Smart AI Pass-Through")
        }

        EnhancedBitmapResult(
            enhancedBitmap = working,
            metrics = metrics.copy(appliedEnhancements = applied)
        )
    }

    private fun prepareWorkingBitmap(
        original: Bitmap,
        metrics: DocumentQualityMetrics,
        maxWorkingDim: Int,
        applied: MutableList<String>
    ): Bitmap {
        val minDim = min(original.width, original.height)
        val maxDim = max(original.width, original.height)
        return when {
            metrics.isLowRes && minDim > 0 -> {
                val scale = (1320f / minDim).coerceIn(1.3f, 2.0f)
                val targetW = (original.width * scale).roundToInt().coerceAtMost(maxWorkingDim)
                val targetH = (original.height * scale).roundToInt().coerceAtMost(maxWorkingDim)
                applied.add("2x Bicubic Upscale")
                val scaled = Bitmap.createScaledBitmap(original, targetW, targetH, true)
                if (scaled === original) original.copy(Bitmap.Config.ARGB_8888, true) else scaled
            }
            maxDim > maxWorkingDim -> {
                val scale = maxWorkingDim.toFloat() / maxDim
                val targetW = (original.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (original.height * scale).roundToInt().coerceAtLeast(1)
                applied.add("Smart Resolution Fit")
                val scaled = Bitmap.createScaledBitmap(original, targetW, targetH, true)
                if (scaled === original) original.copy(Bitmap.Config.ARGB_8888, true) else scaled
            }
            else -> original.copy(Bitmap.Config.ARGB_8888, true)
        }
    }

    private fun applyHardwareContrastFilter(bitmap: Bitmap, contrast: Float, brightness: Float) {
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        val canvas = Canvas(bitmap)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
    }

    fun analyzeQuality(bitmap: Bitmap): DocumentQualityMetrics {
        val sampleMax = 300
        val scale = min(1f, sampleMax.toFloat() / max(bitmap.width, bitmap.height))
        val sw = max(32, (bitmap.width * scale).roundToInt())
        val sh = max(32, (bitmap.height * scale).roundToInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, sw, sh, true) else bitmap

        val pixels = IntArray(sw * sh)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (small !== bitmap) small.recycle()

        val lum = FloatArray(pixels.size)
        val hist = IntArray(256)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            lum[i] = y
            hist[y.roundToInt().coerceIn(0, 255)]++
        }

        val total = pixels.size
        var p1 = 0
        var p95 = 255
        var cum = 0
        val inkTarget = max(2, (total * 0.001f).roundToInt())
        for (v in 0..255) {
            cum += hist[v]
            if (cum >= inkTarget) {
                p1 = v
                break
            }
        }
        cum = 0
        for (v in 0..255) {
            cum += hist[v]
            if (cum >= total * 0.95f) {
                p95 = v
                break
            }
        }
        val contrastScore = ((p95 - p1) / 210f).coerceIn(0f, 1f)

        var lapEnergy = 0.0
        var edgeCount = 0
        var noiseSum = 0.0
        var flatCount = 0
        for (y in 1 until sh - 1 step 2) {
            val row = y * sw
            for (x in 1 until sw - 1 step 2) {
                val center = lum[row + x]
                val l = lum[row + x - 1]
                val r = lum[row + x + 1]
                val u = lum[row - sw + x]
                val d = lum[row + sw + x]
                val lap = 4f * center - l - r - u - d
                val absLap = abs(lap)
                if (absLap > 6f) {
                    lapEnergy += lap * lap
                    edgeCount++
                }
                if (abs(r - l) < 32f && abs(d - u) < 32f) {
                    val avg4 = 0.25f * (l + r + u + d)
                    noiseSum += abs(center - avg4)
                    flatCount++
                }
            }
        }
        val rmsEdgeLap = if (edgeCount > 0) sqrt(lapEnergy / edgeCount).toFloat() else 0f
        val sharpnessScore = if (edgeCount == 0) 0.85f else (rmsEdgeLap / 65f).coerceIn(0f, 1f)
        val meanResidual = if (flatCount > 0) (noiseSum / flatCount).toFloat() else 0f
        val noiseLevel = ((meanResidual - 2.5f) / 14f).coerceIn(0f, 1f)

        val gridMeans = FloatArray(16)
        val tileW = max(1, sw / 4)
        val tileH = max(1, sh / 4)
        for (gy in 0 until 4) {
            for (gx in 0 until 4) {
                var sumBright = 0f
                var n = 0
                val y0 = gy * tileH
                val x0 = gx * tileW
                for (yy in y0 until min(sh, y0 + tileH) step 2) {
                    for (xx in x0 until min(sw, x0 + tileW) step 2) {
                        val v = lum[yy * sw + xx]
                        if (v > 100f) {
                            sumBright += v
                            n++
                        }
                    }
                }
                gridMeans[gy * 4 + gx] = if (n > 0) sumBright / n else 128f
            }
        }
        val minGrid = gridMeans.minOrNull() ?: 128f
        val maxGrid = gridMeans.maxOrNull() ?: 128f
        val shadowGradient = ((maxGrid - minGrid) / 180f).coerceIn(0f, 1f)

        val estimatedSkew = estimateSkewAngle(lum, sw, sh)

        val isBlurry = sharpnessScore < 0.30f
        val isFaded = contrastScore < 0.38f
        val hasShadow = shadowGradient > 0.18f
        val isTilted = abs(estimatedSkew) >= 1.5f
        val isLowRes = min(bitmap.width, bitmap.height) < 950

        val issues = mutableListOf<String>()
        if (isBlurry) issues.add("Blurry")
        if (isFaded) issues.add("Faded")
        if (hasShadow) issues.add("Uneven Shadow")
        if (isTilted) issues.add("Tilted ${String.format("%.1f", estimatedSkew)}°")
        if (isLowRes) issues.add("Low-Res")
        val verdict = if (issues.isEmpty()) "Clean Document" else issues.joinToString(" • ")

        return DocumentQualityMetrics(
            sharpnessScore = sharpnessScore,
            contrastScore = contrastScore,
            noiseLevel = noiseLevel,
            shadowGradient = shadowGradient,
            estimatedSkewDeg = estimatedSkew,
            resolutionWidth = bitmap.width,
            resolutionHeight = bitmap.height,
            qualityVerdict = verdict,
            isBlurry = isBlurry,
            isFaded = isFaded,
            hasShadow = hasShadow,
            isTilted = isTilted,
            isLowRes = isLowRes,
            appliedEnhancements = emptyList()
        )
    }

    private fun estimateSkewAngle(lum: FloatArray, w: Int, h: Int): Float {
        val edgeX = ArrayList<Int>(1500)
        val edgeY = ArrayList<Int>(1500)
        val step = if (w * h > 40_000) 2 else 1
        var y = 2
        while (y < h - 2) {
            var x = 2
            while (x < w - 2) {
                val dy = abs(lum[(y + 1) * w + x] - lum[(y - 1) * w + x])
                if (dy > 26f) {
                    edgeX.add(x)
                    edgeY.add(y)
                }
                x += step
            }
            y += step
        }
        if (edgeX.size < 40) return 0f

        var bestAngle = 0f
        var bestVar = -1.0
        val cx = w * 0.5f
        val cy = h * 0.5f
        val bins = IntArray(h + 40)

        var angle = -10f
        while (angle <= 10f) {
            bins.fill(0)
            val rad = (angle * PI / 180.0).toFloat()
            val s = sin(rad)
            val c = cos(rad)
            for (i in edgeX.indices) {
                val dx = edgeX[i] - cx
                val dy = edgeY[i] - cy
                val projY = (dx * s + dy * c + cy).roundToInt()
                if (projY in bins.indices) bins[projY]++
            }
            var sumSq = 0.0
            for (b in bins) {
                if (b > 0) sumSq += b.toDouble() * b.toDouble()
            }
            if (sumSq > bestVar) {
                bestVar = sumSq
                bestAngle = angle
            }
            angle += 1.0f
        }
        return bestAngle
    }

    private fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        val boundsMatrix = Matrix().apply { postRotate(degrees, source.width / 2f, source.height / 2f) }
        canvas.drawBitmap(source, boundsMatrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return result
    }

    private suspend fun removeShadowsAndNormalizeParallel(bitmap: Bitmap) = coroutineScope {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val gridCols = 16
        val gridRows = 16
        val bgGrid = FloatArray(gridCols * gridRows)
        val tileW = max(1, w / gridCols)
        val tileH = max(1, h / gridRows)

        for (gy in 0 until gridRows) {
            for (gx in 0 until gridCols) {
                val yStart = gy * tileH
                val xStart = gx * tileW
                val yEnd = min(h, yStart + tileH)
                val xEnd = min(w, xStart + tileW)
                var maxLum = 60f
                var sumBright = 0f
                var brightCount = 0
                var yy = yStart
                while (yy < yEnd) {
                    var xx = xStart
                    while (xx < xEnd) {
                        val c = pixels[yy * w + xx]
                        val l = 0.299f * ((c ushr 16) and 0xFF) + 0.587f * ((c ushr 8) and 0xFF) + 0.114f * (c and 0xFF)
                        if (l > maxLum) maxLum = l
                        xx += 3
                    }
                    yy += 3
                }
                val threshold = maxLum * 0.85f
                yy = yStart
                while (yy < yEnd) {
                    var xx = xStart
                    while (xx < xEnd) {
                        val c = pixels[yy * w + xx]
                        val l = 0.299f * ((c ushr 16) and 0xFF) + 0.587f * ((c ushr 8) and 0xFF) + 0.114f * (c and 0xFF)
                        if (l >= threshold) {
                            sumBright += l
                            brightCount++
                        }
                        xx += 3
                    }
                    yy += 3
                }
                bgGrid[gy * gridCols + gx] = if (brightCount > 0) (sumBright / brightCount).coerceAtLeast(80f) else 220f
            }
        }

        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val chunkRows = max(1, (h + workers - 1) / workers)
        (0 until workers).map { workerIdx ->
            async(Dispatchers.Default) {
                val yFrom = workerIdx * chunkRows
                val yTo = min(h, yFrom + chunkRows)
                for (y in yFrom until yTo) {
                    val fy = (y.toFloat() / tileH - 0.5f).coerceIn(0f, (gridRows - 1).toFloat())
                    val y0 = fy.toInt()
                    val y1 = min(gridRows - 1, y0 + 1)
                    val wy = fy - y0
                    val row = y * w
                    for (x in 0 until w) {
                        val fx = (x.toFloat() / tileW - 0.5f).coerceIn(0f, (gridCols - 1).toFloat())
                        val x0 = fx.toInt()
                        val x1 = min(gridCols - 1, x0 + 1)
                        val wx = fx - x0
                        val b00 = bgGrid[y0 * gridCols + x0]
                        val b10 = bgGrid[y0 * gridCols + x1]
                        val b01 = bgGrid[y1 * gridCols + x0]
                        val b11 = bgGrid[y1 * gridCols + x1]
                        val localBg = (b00 * (1 - wx) + b10 * wx) * (1 - wy) + (b01 * (1 - wx) + b11 * wx) * wy
                        val c = pixels[row + x]
                        val scale = (246f / localBg).coerceIn(0.9f, 2.6f)
                        val r = (((c ushr 16) and 0xFF) * scale).toInt().coerceIn(0, 255)
                        val g = (((c ushr 8) and 0xFF) * scale).toInt().coerceIn(0, 255)
                        val b = ((c and 0xFF) * scale).toInt().coerceIn(0, 255)
                        pixels[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }.awaitAll()

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private suspend fun applyEdgePreservingDenoiseParallel(bitmap: Bitmap) = coroutineScope {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)

        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val chunkRows = max(1, (h - 2 + workers - 1) / workers)
        (0 until workers).map { workerIdx ->
            async(Dispatchers.Default) {
                val yFrom = max(1, 1 + workerIdx * chunkRows)
                val yTo = min(h - 1, 1 + (workerIdx + 1) * chunkRows)
                for (y in yFrom until yTo) {
                    val row = y * w
                    for (x in 1 until w - 1) {
                        val c = src[row + x]
                        val cr = (c ushr 16) and 0xFF
                        val cg = (c ushr 8) and 0xFF
                        val cb = c and 0xFF
                        var sr = cr
                        var sg = cg
                        var sb = cb
                        var weightSum = 1

                        val n0 = src[row + x - 1]
                        val n1 = src[row + x + 1]
                        val n2 = src[row - w + x]
                        val n3 = src[row + w + x]

                        for (k in 0..3) {
                            val nc = when (k) { 0 -> n0; 1 -> n1; 2 -> n2; else -> n3 }
                            val nr = (nc ushr 16) and 0xFF
                            val ng = (nc ushr 8) and 0xFF
                            val nb = nc and 0xFF
                            if (abs(nr - cr) + abs(ng - cg) + abs(nb - cb) < 55) {
                                sr += nr; sg += ng; sb += nb; weightSum++
                            }
                        }
                        dst[row + x] = (0xFF shl 24) or ((sr / weightSum) shl 16) or ((sg / weightSum) shl 8) or (sb / weightSum)
                    }
                }
            }
        }.awaitAll()

        bitmap.setPixels(dst, 0, w, 0, 0, w, h)
    }

    private suspend fun enhanceContrastAndFadedInkParallel(bitmap: Bitmap, gamma: Float) = coroutineScope {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val lut = IntArray(256)
        for (i in 0..255) {
            val normalized = ((i - 18f) / 222f).coerceIn(0f, 1f)
            val boosted = normalized.toDouble().pow(gamma.toDouble()).toFloat()
            lut[i] = (boosted * 255f).roundToInt().coerceIn(0, 255)
        }

        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val chunk = max(1, (pixels.size + workers - 1) / workers)
        (0 until workers).map { idx ->
            async(Dispatchers.Default) {
                val from = idx * chunk
                val to = min(pixels.size, from + chunk)
                for (i in from until to) {
                    val c = pixels[i]
                    val r = lut[(c ushr 16) and 0xFF]
                    val g = lut[(c ushr 8) and 0xFF]
                    val b = lut[c and 0xFF]
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }.awaitAll()

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private suspend fun applyUnsharpMaskParallel(bitmap: Bitmap, amount: Float) = coroutineScope {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)

        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val chunkRows = max(1, (h - 2 + workers - 1) / workers)
        (0 until workers).map { workerIdx ->
            async(Dispatchers.Default) {
                val yFrom = max(1, 1 + workerIdx * chunkRows)
                val yTo = min(h - 1, 1 + (workerIdx + 1) * chunkRows)
                for (y in yFrom until yTo) {
                    val row = y * w
                    for (x in 1 until w - 1) {
                        val c = src[row + x]
                        val l = src[row + x - 1]
                        val r = src[row + x + 1]
                        val u = src[row - w + x]
                        val d = src[row + w + x]

                        val cr = (c ushr 16) and 0xFF
                        val cg = (c ushr 8) and 0xFF
                        val cb = c and 0xFF

                        val blurR = (((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF) + ((u ushr 16) and 0xFF) + ((d ushr 16) and 0xFF)) * 0.25f
                        val blurG = (((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF) + ((u ushr 8) and 0xFF) + ((d ushr 8) and 0xFF)) * 0.25f
                        val blurB = ((l and 0xFF) + (r and 0xFF) + (u and 0xFF) + (d and 0xFF)) * 0.25f

                        val outR = (cr + amount * (cr - blurR)).toInt().coerceIn(0, 255)
                        val outG = (cg + amount * (cg - blurG)).toInt().coerceIn(0, 255)
                        val outB = (cb + amount * (cb - blurB)).toInt().coerceIn(0, 255)
                        dst[row + x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
                    }
                }
            }
        }.awaitAll()

        bitmap.setPixels(dst, 0, w, 0, 0, w, h)
    }
}

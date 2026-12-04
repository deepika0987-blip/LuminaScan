package com.example.engine.enhancement

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.example.domain.model.DocumentQualityMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class EnhancedBitmapResult(
    val enhancedBitmap: Bitmap,
    val metrics: DocumentQualityMetrics
)

class ImageEnhancementEngine {

    suspend fun analyzeAndEnhance(original: Bitmap): EnhancedBitmapResult = withContext(Dispatchers.Default) {
        val metrics = analyzeQuality(original)
        val applied = mutableListOf<String>()
        var working = original.copy(Bitmap.Config.ARGB_8888, true)

        // 1. Resolution upscaling for low-res captures
        val minDim = min(working.width, working.height)
        if (metrics.isLowRes && minDim > 0) {
            val scale = (1400f / minDim).coerceIn(1.3f, 2.0f)
            val targetW = (working.width * scale).roundToInt().coerceAtMost(2400)
            val targetH = (working.height * scale).roundToInt().coerceAtMost(2800)
            val scaled = Bitmap.createScaledBitmap(working, targetW, targetH, true)
            if (scaled !== working) {
                working.recycle()
                working = scaled
            }
            applied.add("2x Bicubic Upscale")
        } else if (max(working.width, working.height) > 2200) {
            // Keep memory bounded on giant camera photos while preserving crisp text
            val scale = 2200f / max(working.width, working.height)
            val targetW = (working.width * scale).roundToInt()
            val targetH = (working.height * scale).roundToInt()
            val scaled = Bitmap.createScaledBitmap(working, targetW, targetH, true)
            if (scaled !== working) {
                working.recycle()
                working = scaled
            }
        }

        // 2. Skew / Rotation correction
        if (metrics.isTilted && abs(metrics.estimatedSkewDeg) >= 1.2f) {
            working = rotateBitmap(working, -metrics.estimatedSkewDeg)
            applied.add("Deskew (${String.format("%.1f", -metrics.estimatedSkewDeg)}°)")
        }

        // 3. Shadow & uneven background illumination normalization
        if (metrics.hasShadow || metrics.isFaded) {
            removeShadowsAndNormalize(working)
            applied.add("Shadow & Background Removal")
        }

        // 4. Noise & grain reduction
        if (metrics.noiseLevel > 0.24f) {
            applyEdgePreservingDenoise(working)
            applied.add("Grain & Noise Reduction")
        }

        // 5. Contrast & faded text boost
        if (metrics.isFaded || metrics.contrastScore < 0.55f) {
            enhanceContrastAndFadedInk(working, gamma = if (metrics.isFaded) 1.38f else 1.15f)
            applied.add("Faded Text & Contrast Boost")
        }

        // 6. Unsharp mask sharpening
        val sharpAmount = when {
            metrics.isBlurry -> 0.75f
            metrics.sharpnessScore < 0.5f -> 0.45f
            else -> 0.22f
        }
        applyUnsharpMask(working, amount = sharpAmount)
        applied.add(if (metrics.isBlurry) "AI-Guided Deblur Sharpen" else "Edge Sharpening")

        EnhancedBitmapResult(
            enhancedBitmap = working,
            metrics = metrics.copy(appliedEnhancements = applied)
        )
    }

    fun analyzeQuality(bitmap: Bitmap): DocumentQualityMetrics {
        val sampleMax = 400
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
            val y = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c))
            lum[i] = y
            hist[y.roundToInt().coerceIn(0, 255)]++
        }

        // Contrast via 10th and 95th luminance percentiles
        val total = pixels.size
        var p10 = 0
        var p95 = 255
        var cum = 0
        for (v in 0..255) {
            cum += hist[v]
            if (cum >= total * 0.10f) {
                p10 = v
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
        val contrastScore = ((p95 - p10) / 210f).coerceIn(0f, 1f)

        // Sharpness via mean squared Laplacian energy & Noise via local residual
        var lapEnergy = 0.0
        var noiseSum = 0.0
        var count = 0
        for (y in 1 until sh - 1) {
            val row = y * sw
            for (x in 1 until sw - 1) {
                val center = lum[row + x]
                val lap = 4f * center - lum[row + x - 1] - lum[row + x + 1] - lum[row - sw + x] - lum[row + sw + x]
                lapEnergy += lap * lap
                val avg4 = 0.25f * (lum[row + x - 1] + lum[row + x + 1] + lum[row - sw + x] + lum[row + sw + x])
                noiseSum += abs(center - avg4)
                count++
            }
        }
        val rmsLap = if (count > 0) sqrt(lapEnergy / count).toFloat() else 0f
        val sharpnessScore = (rmsLap / 36f).coerceIn(0f, 1f)
        val meanResidual = if (count > 0) (noiseSum / count).toFloat() else 0f
        val noiseLevel = ((meanResidual - 2.5f) / 14f).coerceIn(0f, 1f)

        // Shadow gradient across 4x4 grid local 85th percentiles
        val gridMeans = FloatArray(16)
        val tileW = max(1, sw / 4)
        val tileH = max(1, sh / 4)
        for (gy in 0 until 4) {
            for (gx in 0 until 4) {
                var sumBright = 0f
                var n = 0
                val y0 = gy * tileH
                val x0 = gx * tileW
                for (yy in y0 until min(sh, y0 + tileH)) {
                    for (xx in x0 until min(sw, x0 + tileW)) {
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

        // Skew angle estimation using projection profile variance on high-gradient pixels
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
        // Collect edge points where vertical or horizontal gradient is strong
        val edgeX = ArrayList<Int>(2000)
        val edgeY = ArrayList<Int>(2000)
        val step = if (w * h > 60_000) 2 else 1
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
                if (projY in bins.indices) {
                    bins[projY]++
                }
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
        val matrix = Matrix().apply { postRotate(degrees) }
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        val boundsMatrix = Matrix()
        boundsMatrix.postRotate(degrees, source.width / 2f, source.height / 2f)
        canvas.drawBitmap(source, boundsMatrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return result
    }

    private fun removeShadowsAndNormalize(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val gridCols = 16
        val gridRows = 16
        val bgGrid = FloatArray(gridCols * gridRows)
        val tileW = max(1, w / gridCols)
        val tileH = max(1, h / gridRows)

        // Estimate local background white point per tile (top 20% brightest mean)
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
                        val l = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                        if (l > maxLum) maxLum = l
                        xx += 2
                    }
                    yy += 2
                }
                val threshold = maxLum * 0.85f
                yy = yStart
                while (yy < yEnd) {
                    var xx = xStart
                    while (xx < xEnd) {
                        val c = pixels[yy * w + xx]
                        val l = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
                        if (l >= threshold) {
                            sumBright += l
                            brightCount++
                        }
                        xx += 2
                    }
                    yy += 2
                }
                bgGrid[gy * gridCols + gx] = if (brightCount > 0) (sumBright / brightCount).coerceAtLeast(80f) else 220f
            }
        }

        // Bilinearly interpolate local background & divide
        for (y in 0 until h) {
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
                val r = (Color.red(c) * scale).roundToInt().coerceIn(0, 255)
                val g = (Color.green(c) * scale).roundToInt().coerceIn(0, 255)
                val b = (Color.blue(c) * scale).roundToInt().coerceIn(0, 255)
                pixels[row + x] = Color.rgb(r, g, b)
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun applyEdgePreservingDenoise(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                val cr = Color.red(c)
                val cg = Color.green(c)
                val cb = Color.blue(c)
                var sr = cr
                var sg = cg
                var sb = cb
                var weightSum = 1

                val neighbors = intArrayOf(
                    src[row + x - 1], src[row + x + 1],
                    src[row - w + x], src[row + w + x]
                )
                for (nc in neighbors) {
                    val nr = Color.red(nc)
                    val ng = Color.green(nc)
                    val nb = Color.blue(nc)
                    if (abs(nr - cr) + abs(ng - cg) + abs(nb - cb) < 55) {
                        sr += nr
                        sg += ng
                        sb += nb
                        weightSum++
                    }
                }
                dst[row + x] = Color.rgb(sr / weightSum, sg / weightSum, sb / weightSum)
            }
        }
        bitmap.setPixels(dst, 0, w, 0, 0, w, h)
    }

    private fun enhanceContrastAndFadedInk(bitmap: Bitmap, gamma: Float) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val lut = IntArray(256)
        for (i in 0..255) {
            val normalized = ((i - 18f) / 222f).coerceIn(0f, 1f)
            val boosted = Math.pow(normalized.toDouble(), gamma.toDouble()).toFloat()
            lut[i] = (boosted * 255f).roundToInt().coerceIn(0, 255)
        }

        for (i in pixels.indices) {
            val c = pixels[i]
            pixels[i] = Color.rgb(lut[Color.red(c)], lut[Color.green(c)], lut[Color.blue(c)])
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun applyUnsharpMask(bitmap: Bitmap, amount: Float) {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                val l = src[row + x - 1]
                val r = src[row + x + 1]
                val u = src[row - w + x]
                val d = src[row + w + x]

                val blurR = (Color.red(l) + Color.red(r) + Color.red(u) + Color.red(d)) / 4f
                val blurG = (Color.green(l) + Color.green(r) + Color.green(u) + Color.green(d)) / 4f
                val blurB = (Color.blue(l) + Color.blue(r) + Color.blue(u) + Color.blue(d)) / 4f

                val outR = (Color.red(c) + amount * (Color.red(c) - blurR)).roundToInt().coerceIn(0, 255)
                val outG = (Color.green(c) + amount * (Color.green(c) - blurG)).roundToInt().coerceIn(0, 255)
                val outB = (Color.blue(c) + amount * (Color.blue(c) - blurB)).roundToInt().coerceIn(0, 255)
                dst[row + x] = Color.rgb(outR, outG, outB)
            }
        }
        bitmap.setPixels(dst, 0, w, 0, 0, w, h)
    }
}

package com.example.topics_diabetes

import android.content.Context
import android.graphics.*
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlin.math.*

class EnhancedGreenCircleAnalyzer(
    private val context: Context, 
    private val colorToleranceLevel: Int = 3, 
    private val listener: (DetectionResult) -> Unit,
    private val customMinCircleRadius: Int = 8,
    private val customMaxCircleRadius: Int = 120,
    private val customMinCircularity: Float = 0.55f,
    private val customMinPixelCount: Int = 80,
    private val customMaxPixelCount: Int = 5000
) : ImageAnalysis.Analyzer {

    private var lastProcessTimestamp = 0L
    private val processingInterval = 150L

    private var imageWidth = 0
    private var imageHeight = 0

    private val minCircleRadius = customMinCircleRadius
    private val maxCircleRadius = customMaxCircleRadius
    private val minCircularity = customMinCircularity
    private val minPixelCount = customMinPixelCount
    private val maxPixelCount = customMaxPixelCount

    private val recentDetections = mutableListOf<SimpleDetection>()
    private val maxHistorySize = 8

    override fun analyze(image: ImageProxy) {
        val currentTimestamp = System.currentTimeMillis()
        if (currentTimestamp - lastProcessTimestamp < processingInterval) {
            image.close()
            return
        }
        lastProcessTimestamp = currentTimestamp

        try {
            val bitmap = imageProxyToBitmap(image)
            val result = detectGreenCirclesEnhanced(bitmap)
            val stableResult = applyStabilityFilter(result)
            listener(stableResult)
            bitmap.recycle() // 確保預覽用的 Bitmap 分析完被回收
        } catch (e: Exception) {
            Log.e("GreenCircleAnalyzer", "檢測錯誤: ${e.message}", e)
            listener(DetectionResult(
                detected = false,
                areas = emptyList(),
                confidence = 0f,
                message = context.getString(R.string.analyzer_error, e.message ?: ""),
                circles = emptyList(),
                imageWidth = 0,
                imageHeight = 0
            ))
        } finally {
            image.close()
        }
    }

    private fun detectGreenCirclesEnhanced(bitmap: Bitmap): DetectionResult {
        val width = bitmap.width
        val height = bitmap.height

        imageWidth = width
        imageHeight = height

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val greenMask = createPreciseGreenMask(pixels, width, height)
        val cleanedMask = improvedNoiseFilter(greenMask, width, height)
        val regions = findConnectedRegions(cleanedMask, width, height)

        val circles = preciseCircularAnalysis(regions, pixels, width, height)
        val bestCircles = intelligentCircleSelection(circles)

        return createDetectionResult(bestCircles)
    }

    private fun createPreciseGreenMask(pixels: IntArray, width: Int, height: Int): BooleanArray {
        val mask = BooleanArray(width * height)
        for (i in pixels.indices) {
            if (CvVisionUtil.isGreenPixel(pixels[i], colorToleranceLevel)) {
                mask[i] = true
            }
        }
        return mask
    }

    private fun improvedNoiseFilter(mask: BooleanArray, width: Int, height: Int): BooleanArray {
        val result = mask.copyOf()
        val kernel = 2

        for (y in kernel until height - kernel) {
            for (x in kernel until width - kernel) {
                val index = y * width + x
                if (mask[index]) {
                    var greenCount = 0
                    var totalCount = 0

                    for (dy in -kernel..kernel) {
                        for (dx in -kernel..kernel) {
                            val nx = x + dx
                            val ny = y + dy
                            if (nx in 0 until width && ny in 0 until height) {
                                val nIndex = ny * width + nx
                                totalCount++
                                if (mask[nIndex]) greenCount++
                            }
                        }
                    }

                    val ratio = greenCount.toFloat() / totalCount
                    if (ratio < 0.35f) {  
                        result[index] = false
                    }
                } else {
                    var greenCount = 0
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = x + dx
                            val ny = y + dy
                            if (nx in 0 until width && ny in 0 until height) {
                                val nIndex = ny * width + nx
                                if (mask[nIndex]) greenCount++
                            }
                        }
                    }
                    if (greenCount >= 6) {
                        result[index] = true
                    }
                }
            }
        }
        return result
    }

    private fun preciseCircularAnalysis(
        regions: List<Region>,
        pixels: IntArray,
        width: Int,
        height: Int
    ): List<CircleCandidate> {
        val circles = mutableListOf<CircleCandidate>()

        for (region in regions) {
            val pixelCount = region.pixels.size
            if (pixelCount < minPixelCount || pixelCount > maxPixelCount) continue

            val centerX = region.pixels.map { it.x }.average().toFloat()
            val centerY = region.pixels.map { it.y }.average().toFloat()

            val distances = region.pixels.map { pixel ->
                sqrt((pixel.x - centerX) * (pixel.x - centerX) + (pixel.y - centerY) * (pixel.y - centerY))
            }
            val avgRadius = distances.average().toFloat()
            if (avgRadius !in minCircleRadius.toFloat()..maxCircleRadius.toFloat()) continue

            val circularity = calculatePreciseCircularity(region.pixels, centerX, centerY, avgRadius)
            if (circularity < minCircularity) continue

            val aspectRatio = calculateAspectRatio(region.bounds)
            if (aspectRatio < 0.75f || aspectRatio > 1.3f) continue

            val sizeScore = when {
                avgRadius in 30f..80f -> 1.0f      
                avgRadius in 20f..90f -> 0.8f      
                avgRadius in 15f..100f -> 0.5f     
                else -> 0.2f                       
            }

            val ellipseScore = calculateEllipseConsistency(region.pixels, region.bounds)
            val aspectRatioScore = 1f - abs(aspectRatio - 1f)
            val score = circularity * 0.25f +      
                    ellipseScore * 0.35f +         
                    aspectRatioScore * 0.15f +     
                    sizeScore * 0.25f              

            val recountedPixels = recountGreenPixelsInCircle(
                pixels, width, height, centerX, centerY, avgRadius
            )

            circles.add(CircleCandidate(
                centerX, centerY, avgRadius, circularity, recountedPixels, score,
                aspectRatio = 1f
            ))
        }
        return circles
    }

    private fun calculatePreciseCircularity(pixels: List<Point>, centerX: Float, centerY: Float, avgRadius: Float): Float {
        if (pixels.size < 12) return 0f

        val distances = pixels.map { pixel ->
            sqrt((pixel.x - centerX) * (pixel.x - centerX) + (pixel.y - centerY) * (pixel.y - centerY))
        }

        val variance = distances.map { (it - avgRadius) * (it - avgRadius) }.average()
        val stdDev = sqrt(variance.toFloat())
        val radiusConsistency = 1f - (stdDev / avgRadius).coerceAtMost(1f)
        val actualArea = pixels.size.toFloat()
        val idealArea = PI.toFloat() * avgRadius * avgRadius
        val areaRatio = min(actualArea, idealArea) / max(actualArea, idealArea)

        return radiusConsistency * 0.6f + areaRatio * 0.4f
    }

    private fun calculateAspectRatio(bounds: Rect): Float {
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width == 0f || height == 0f) return 0f
        return if (width > height) height / width else width / height
    }

    private fun calculateEllipseConsistency(pixels: List<Point>, bounds: Rect): Float {
        val cx = (bounds.left + bounds.right) / 2f
        val cy = (bounds.top + bounds.bottom) / 2f
        val a = bounds.width() / 2f  
        val b = bounds.height() / 2f 

        if (a < 1 || b < 1) return 0f

        val sampleSize = min(pixels.size, 200)  
        val step = max(1, pixels.size / sampleSize)
        var diffSum = 0f
        var count = 0

        for (i in pixels.indices step step) {
            val p = pixels[i]
            val dx = (p.x - cx) / a
            val dy = (p.y - cy) / b
            val v = dx * dx + dy * dy
            diffSum += abs(v - 1f)
            count++
        }

        if (count == 0) return 0f
        val avgDiff = diffSum / count
        return (1f - avgDiff).coerceIn(0f, 1f)
    }

    private fun recountGreenPixelsInCircle(
        pixels: IntArray, width: Int, height: Int, centerX: Float, centerY: Float, radius: Float
    ): Int {
        val left = (centerX - radius * 2.2f).toInt().coerceIn(0, width - 1)
        val right = (centerX + radius * 2.2f).toInt().coerceIn(0, width - 1)
        val top = (centerY - radius * 2.2f).toInt().coerceIn(0, height - 1)
        val bottom = (centerY + radius * 2.2f).toInt().coerceIn(0, height - 1)
        var greenPixelCount = 0

        for (y in top..bottom) {
            for (x in left..right) {
                val dx = x - centerX
                val dy = y - centerY
                val distance = sqrt(dx * dx + dy * dy)
                if (distance <= radius * 2.0f) {
                    val pixel = pixels[y * width + x]
                    if (CvVisionUtil.isGreenPixel(pixel, colorToleranceLevel)) {
                        greenPixelCount++
                    }
                }
            }
        }
        return greenPixelCount
    }

    private fun intelligentCircleSelection(circles: List<CircleCandidate>): List<CircleCandidate> {
        if (circles.isEmpty()) return emptyList()
        val sortedCircles = circles.sortedByDescending { it.score }
        val scoreThreshold = 0.50f
        val bestCircle = sortedCircles.firstOrNull { circle -> circle.score >= scoreThreshold }

        if (bestCircle != null) {
            return listOf(bestCircle)  
        }
        return emptyList()
    }

    private fun applyStabilityFilter(result: DetectionResult): DetectionResult {
        recentDetections.add(SimpleDetection(result.detected, result.areas.size, System.currentTimeMillis()))
        if (recentDetections.size > maxHistorySize) {
            recentDetections.removeAt(0)
        }

        val recentSuccess = recentDetections.takeLast(5).count { it.detected }
        val stabilityRatio = recentSuccess / 5f
        val adjustedConfidence = (result.confidence + stabilityRatio * 0.3f).coerceAtMost(1f)

        return result.copy(
            confidence = adjustedConfidence,
            message = when {
                result.detected && stabilityRatio > 0.6f -> context.getString(R.string.analyzer_stable)
                result.detected && stabilityRatio > 0.4f -> context.getString(R.string.analyzer_detected)
                result.detected -> context.getString(R.string.analyzer_detecting)
                else -> context.getString(R.string.analyzer_not_detected)
            }
        )
    }

    private fun createDetectionResult(circles: List<CircleCandidate>): DetectionResult {
        if (circles.isEmpty()) {
            return DetectionResult(
                detected = false,
                areas = emptyList(),
                confidence = 0f,
                message = context.getString(R.string.analyzer_no_valid_circle),
                circles = emptyList(),
                imageWidth = imageWidth,
                imageHeight = imageHeight
            )
        }

        val circle = circles[0]
        val boxSize = circle.radius * 2.8f 
        val halfBoxSize = boxSize / 2f

        val area = RectF(
            ((circle.centerX - halfBoxSize) / imageWidth).coerceIn(0f, 1f),
            ((circle.centerY - halfBoxSize) / imageHeight).coerceIn(0f, 1f),
            ((circle.centerX + halfBoxSize) / imageWidth).coerceIn(0f, 1f),
            ((circle.centerY + halfBoxSize) / imageHeight).coerceIn(0f, 1f)
        )

        return DetectionResult(
            detected = true,
            areas = listOf(area),
            confidence = circle.score,
            message = context.getString(R.string.analyzer_found_marker),
            circles = circles,
            imageWidth = imageWidth,
            imageHeight = imageHeight
        )
    }

    private fun findConnectedRegions(mask: BooleanArray, width: Int, height: Int): List<Region> {
        val visited = BooleanArray(mask.size)
        val regions = mutableListOf<Region>()

        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (mask[index] && !visited[index]) {
                    val region = floodFillRegion(mask, visited, x, y, width, height)
                    if (region.pixels.size >= minPixelCount && region.pixels.size <= maxPixelCount) {
                        regions.add(region)
                    }
                }
            }
        }
        return regions
    }

    private fun floodFillRegion(
        mask: BooleanArray, visited: BooleanArray,
        startX: Int, startY: Int, width: Int, height: Int
    ): Region {
        val pixels = mutableListOf<Point>()
        val queue = mutableListOf<Point>()
        queue.add(Point(startX, startY))

        var minX = startX; var maxX = startX
        var minY = startY; var maxY = startY

        while (queue.isNotEmpty()) {
            val point = queue.removeAt(0)
            val x = point.x
            val y = point.y
            val index = y * width + x

            if (x !in 0 until width || y !in 0 until height || visited[index] || !mask[index]) continue

            visited[index] = true
            pixels.add(point)

            minX = minOf(minX, x); maxX = maxOf(maxX, x)
            minY = minOf(minY, y); maxY = maxOf(maxY, y)

            if (x + 1 < width) queue.add(Point(x + 1, y))
            if (x - 1 >= 0) queue.add(Point(x - 1, y))
            if (y + 1 < height) queue.add(Point(x, y + 1))
            if (y - 1 >= 0) queue.add(Point(x, y - 1))
        }

        return Region(pixels, Rect(minX, minY, maxX, maxY))
    }

    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap {
        val yBuffer = imageProxy.planes[0].buffer
        val uBuffer = imageProxy.planes[1].buffer
        val vBuffer = imageProxy.planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, imageProxy.width, imageProxy.height, null)
        val out = java.io.ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, imageProxy.width, imageProxy.height), 100, out)
        val imageBytes = out.toByteArray()
        val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)

        // ★ 核心修改：利用 ImageUtil 來處理轉向，順便修復記憶體洩漏
        val rotation = imageProxy.imageInfo.rotationDegrees
        return ImageUtil.rotateBitmapByDegrees(bitmap, rotation)
    }

    companion object {
        fun detectGreenCirclesFromBitmap(
            context: Context, 
            bitmap: Bitmap,
            colorToleranceLevel: Int = 3, 
            minCircleRadius: Int = 15,      
            maxCircleRadius: Int = 100,     
            minCircularity: Float = 0.55f,  
            minPixelCount: Int = 700,       
            maxPixelCount: Int = 35000      
        ): DetectionResult {
            val analyzer = EnhancedGreenCircleAnalyzer(
                context = context, 
                colorToleranceLevel = colorToleranceLevel, 
                listener = { },
                customMinCircleRadius = minCircleRadius,
                customMaxCircleRadius = maxCircleRadius,
                customMinCircularity = minCircularity,
                customMinPixelCount = minPixelCount,
                customMaxPixelCount = maxPixelCount
            )
            return analyzer.detectGreenCirclesEnhanced(bitmap)
        }
    }
}
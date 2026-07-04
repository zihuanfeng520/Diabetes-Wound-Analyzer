package com.example.topics_diabetes

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc

data class CircleInfo(val centerX: Float, val centerY: Float, val radius: Float, val circularity: Float, val pixelCount: Int, val score: Float)

object CvVisionUtil {

    // 全域統一的「綠色像素」判定標準
    fun isGreenPixel(pixel: Int, toleranceLevel: Int): Boolean {
        val r = android.graphics.Color.red(pixel)
        val g = android.graphics.Color.green(pixel)
        val b = android.graphics.Color.blue(pixel)

        val rgbDiff = 5 + (toleranceLevel - 1) * 3
        if (g <= r + rgbDiff || g <= b + rgbDiff) return false

        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(pixel, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]

        val minH = (45.0 - (toleranceLevel - 1) * 5.0) * 2.0
        val maxH = (75.0 + (toleranceLevel - 1) * 5.0) * 2.0
        val minSV = (80.0 - (toleranceLevel - 1) * 15.0) / 255.0

        return hue in minH..maxH && sat >= minSV && value >= minSV && value <= 0.95f
    }

    // ★ 從 CameraActivity 搬過來的：拍照後重新精確計算綠圓位置
    fun refineCirclePosition(bitmap: Bitmap, hintCenterX: Float, hintCenterY: Float, hintRadius: Float, colorToleranceLevel: Int): CircleInfo? {
        val searchRadius = hintRadius * 3.0f 
        val left = (hintCenterX - searchRadius).toInt().coerceIn(0, bitmap.width - 1)
        val right = (hintCenterX + searchRadius).toInt().coerceIn(0, bitmap.width - 1)
        val top = (hintCenterY - searchRadius).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (hintCenterY + searchRadius).toInt().coerceIn(0, bitmap.height - 1)

        val width = right - left + 1
        val height = bottom - top + 1
        if (width <= 0 || height <= 0) return null

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, left, top, width, height)

        var sumX = 0.0
        var sumY = 0.0
        var greenCount = 0

        for (y in 0 until height) {
            for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                // 呼叫統一的綠色判定標準
                if (isGreenPixel(pixel, colorToleranceLevel)) {
                    sumX += (left + x)
                    sumY += (top + y)
                    greenCount++
                }
            }
        }

        if (greenCount > hintRadius * hintRadius * 0.1f) {
            val exactCenterX = (sumX / greenCount).toFloat()
            val exactCenterY = (sumY / greenCount).toFloat()
            val exactRadius = kotlin.math.sqrt(greenCount / Math.PI).toFloat()

            return CircleInfo(exactCenterX, exactCenterY, exactRadius, 1.0f, greenCount, 1.0f)
        }
        return null
    }

    fun scaleCameraMarkerToImage(
        passedX: Float, passedY: Float, passedRadius: Float, passedPixelCount: Int,
        previewWidth: Int, previewHeight: Int, actualWidth: Int, actualHeight: Int
    ): CircleInfo {
        val scaleX = actualWidth.toFloat() / previewWidth
        val scaleY = actualHeight.toFloat() / previewHeight
        val needsScaling = (Math.abs(scaleX - 1.0f) > 0.01f || Math.abs(scaleY - 1.0f) > 0.01f)
        
        val scaledCenterX = if (needsScaling) passedX * scaleX else passedX
        val scaledCenterY = if (needsScaling) passedY * scaleY else passedY
        val scaledRadius = if (needsScaling) passedRadius * ((scaleX + scaleY) / 2f) else passedRadius
        
        val actualPixelCount = if (passedPixelCount > 0 && needsScaling) {
            val pixelScaleFactor = scaleX * scaleY
            (passedPixelCount * pixelScaleFactor).toInt()
        } else {
            passedPixelCount
        }
        
        return CircleInfo(scaledCenterX, scaledCenterY, scaledRadius, 1.0f, actualPixelCount, 1.0f)
    }

    fun snapToActualCircle(bitmap: Bitmap, tapX: Float, tapY: Float, toleranceLevel: Int, searchAreaSizeIndex: Int = 1): CircleInfo {
        val refSize = minOf(bitmap.width, bitmap.height)
        
        val searchRatio = when (searchAreaSizeIndex) {
            0 -> 0.10f 
            2 -> 0.20f 
            else -> 0.15f 
        }
        val searchWindow = (refSize * searchRatio).toInt() 
        
        val left = (tapX - searchWindow).toInt().coerceIn(0, bitmap.width - 1)
        val top = (tapY - searchWindow).toInt().coerceIn(0, bitmap.height - 1)
        val right = (tapX + searchWindow).toInt().coerceIn(0, bitmap.width - 1)
        val bottom = (tapY + searchWindow).toInt().coerceIn(0, bitmap.height - 1)

        if (right - left <= 0 || bottom - top <= 0) {
            return CircleInfo(tapX, tapY, refSize * 0.035f, 1.0f, 0, 1.0f)
        }
        
        val roiBitmap = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        val mat = Mat()
        Utils.bitmapToMat(roiBitmap, mat)
        val hsv = Mat()
        Imgproc.cvtColor(mat, hsv, Imgproc.COLOR_RGB2HSV)

        val channels = java.util.ArrayList<Mat>(3)
        Core.split(hsv, channels)
        Imgproc.equalizeHist(channels[2], channels[2])
        Core.merge(channels, hsv)

        val lowerH = 45.0 - (toleranceLevel - 1) * 5.0
        val upperH = 75.0 + (toleranceLevel - 1) * 5.0
        val svMin = 80.0 - (toleranceLevel - 1) * 15.0
        val mask = Mat()
        Core.inRange(hsv, Scalar(lowerH, svMin, svMin), Scalar(upperH, 255.0, 255.0), mask)

        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, org.opencv.core.Size(5.0, 5.0))
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)

        val circles = Mat()
        Imgproc.GaussianBlur(mask, mask, org.opencv.core.Size(9.0, 9.0), 2.0)
        Imgproc.HoughCircles(
            mask, circles, Imgproc.HOUGH_GRADIENT, 1.0, 
            (searchWindow / 4).toDouble(), 
            100.0, 20.0, 
            (refSize * 0.01).toInt(), (refSize * 0.50).toInt() 
        )

        var bestCircle: CircleInfo? = null
        var minDistance = Float.MAX_VALUE

        if (circles.cols() > 0) {
            for (i in 0 until circles.cols()) {
                val c = circles.get(0, i)
                val realX = c[0].toFloat() + left
                val realY = c[1].toFloat() + top
                val realR = c[2].toFloat()

                val dist = Math.hypot((realX - tapX).toDouble(), (realY - tapY).toDouble()).toFloat()
                if (dist < minDistance) {
                    minDistance = dist
                    bestCircle = CircleInfo(realX, realY, realR, 1.0f, 0, 1.0f)
                }
            }
        }

        mat.release(); hsv.release(); mask.release(); circles.release(); roiBitmap.recycle()
        for (c in channels) c.release()
        kernel.release()

        return bestCircle ?: CircleInfo(tapX, tapY, refSize * 0.035f, 1.0f, 0, 1.0f)
    }
}
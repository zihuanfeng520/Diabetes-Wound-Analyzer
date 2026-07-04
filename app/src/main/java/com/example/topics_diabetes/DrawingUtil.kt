package com.example.topics_diabetes

import android.graphics.*
import java.util.Locale

object DrawingUtil {

    fun drawCameraPreviewMarker(originalBitmap: Bitmap, circle: CircleInfo, label: String): Bitmap {
        val mutableBitmap = originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutableBitmap)
        val rect = RectF(circle.centerX - circle.radius, circle.centerY - circle.radius, circle.centerX + circle.radius, circle.centerY + circle.radius)
        
        val strokePaint = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 12f; isAntiAlias = true }
        val fillPaint = Paint().apply { color = Color.argb(30, 0, 255, 0); style = Paint.Style.FILL }
        canvas.drawRect(rect, fillPaint)
        canvas.drawRect(rect, strokePaint)
        drawCornerMarkers(canvas, rect, strokePaint)
        
        val textPaint = Paint().apply { color = Color.GREEN; textSize = 50f; isAntiAlias = true; isFakeBoldText = true; setShadowLayer(6f, 2f, 2f, Color.BLACK) }
        canvas.drawText(label, rect.left + 15, rect.top + 60, textPaint)
        return mutableBitmap
    }

    private fun drawCornerMarkers(canvas: Canvas, rect: RectF, paint: Paint) {
        val markerLength = 40f
        val markerPaint = Paint(paint).apply { strokeWidth = 8f }
        canvas.drawLine(rect.left, rect.top, rect.left + markerLength, rect.top, markerPaint)
        canvas.drawLine(rect.left, rect.top, rect.left, rect.top + markerLength, markerPaint)
        canvas.drawLine(rect.right, rect.top, rect.right - markerLength, rect.top, markerPaint)
        canvas.drawLine(rect.right, rect.top, rect.right, rect.top + markerLength, markerPaint)
        canvas.drawLine(rect.left, rect.bottom, rect.left + markerLength, rect.bottom, markerPaint)
        canvas.drawLine(rect.left, rect.bottom, rect.left, rect.bottom - markerLength, markerPaint)
        canvas.drawLine(rect.right, rect.bottom, rect.right - markerLength, rect.bottom, markerPaint)
        canvas.drawLine(rect.right, rect.bottom, rect.right, rect.bottom - markerLength, markerPaint)
    }

    fun createCombinedOverlay(
        inputBitmap: Bitmap,
        results: Map<String, MultiModelHelper.TissueResult>,
        models: List<ModelManager.ModelConfig>
    ): Bitmap {
        try {
            val outputBitmap = inputBitmap.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(outputBitmap)

            val gtModel = models.find { it.id == "gt_tissue" }
            val granulationModel = models.find { it.id == "granulation" }
            val otherModels = models.filter { it.id != "gt_tissue" && it.id != "granulation" }

            if (gtModel != null) {
                val result = results[gtModel.id]
                if (result != null) {
                    val maskBitmap = createMaskBitmap(
                        inputBitmap.width, inputBitmap.height, result.outputData,
                        result.outputShape, gtModel.color, gtModel.threshold
                    )
                    val paint = Paint().apply { alpha = 180 }
                    canvas.drawBitmap(maskBitmap, 0f, 0f, paint)
                    maskBitmap.recycle()
                }
            }

            for (modelConfig in otherModels) {
                val result = results[modelConfig.id] ?: continue
                val maskBitmap = createMaskBitmap(
                    inputBitmap.width, inputBitmap.height, result.outputData,
                    result.outputShape, modelConfig.color, modelConfig.threshold
                )
                val paint = Paint().apply { alpha = 180 }
                canvas.drawBitmap(maskBitmap, 0f, 0f, paint)
                maskBitmap.recycle()
            }

            if (granulationModel != null) {
                val result = results[granulationModel.id]
                if (result != null) {
                    val maskBitmap = createMaskBitmap(
                        inputBitmap.width, inputBitmap.height, result.outputData,
                        result.outputShape, granulationModel.color, granulationModel.threshold
                    )
                    val paint = Paint().apply { alpha = 180 }
                    canvas.drawBitmap(maskBitmap, 0f, 0f, paint)
                    maskBitmap.recycle()
                }
            }
            return outputBitmap
        } catch (e: Exception) {
            e.printStackTrace()
            return inputBitmap.copy(Bitmap.Config.ARGB_8888, true)
        }
    }

    fun createCombinedGrayscale(
        inputBitmap: Bitmap,
        results: Map<String, MultiModelHelper.TissueResult>,
        models: List<ModelManager.ModelConfig>
    ): Bitmap {
        try {
            val width = inputBitmap.width
            val height = inputBitmap.height
            val firstResult = results.values.firstOrNull()
            val outputWidth = if (firstResult != null && firstResult.outputShape.size >= 4) firstResult.outputShape[2] else width
            val outputHeight = if (firstResult != null && firstResult.outputShape.size >= 4) firstResult.outputShape[1] else height

            val maskPixels = IntArray(outputWidth * outputHeight)
            maskPixels.fill(Color.BLACK)

            val grayLevels = listOf(255, 200, 150, 220, 180, 240, 190)

            for ((index, modelConfig) in models.withIndex()) {
                val result = results[modelConfig.id] ?: continue
                val grayValue = grayLevels.getOrElse(index) { 255 }
                val grayColor = Color.rgb(grayValue, grayValue, grayValue)

                val outputData = result.outputData
                val minValue = outputData.minOrNull() ?: 0f
                val maxValue = outputData.maxOrNull() ?: 1f
                val valueRange = maxValue - minValue

                if (valueRange > 0) {
                    for (i in outputData.indices) {
                        val normalizedValue = (outputData[i] - minValue) / valueRange
                        if (normalizedValue > modelConfig.threshold && i < maskPixels.size) {
                            maskPixels[i] = grayColor
                        }
                    }
                }
            }

            val smallMaskBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
            smallMaskBitmap.setPixels(maskPixels, 0, outputWidth, 0, 0, outputWidth, outputHeight)

            return if (width != outputWidth || height != outputHeight) {
                val scaled = Bitmap.createScaledBitmap(smallMaskBitmap, width, height, true)
                smallMaskBitmap.recycle()
                scaled
            } else {
                smallMaskBitmap
            }
        } catch (e: Exception) {
            e.printStackTrace()
            val fallback = Bitmap.createBitmap(inputBitmap.width, inputBitmap.height, Bitmap.Config.ARGB_8888)
            fallback.eraseColor(Color.BLACK)
            return fallback
        }
    }

    private fun createMaskBitmap(targetWidth: Int, targetHeight: Int, outputData: FloatArray, outputShape: IntArray, color: Int, threshold: Float): Bitmap {
        val outputWidth = if (outputShape.size >= 4) outputShape[2] else targetWidth
        val outputHeight = if (outputShape.size >= 4) outputShape[1] else targetHeight
        val maskBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(outputWidth * outputHeight)
        val minValue = outputData.minOrNull() ?: 0f
        val maxValue = outputData.maxOrNull() ?: 1f

        for (i in pixels.indices) {
            val normalizedValue = if (maxValue > minValue) (outputData[i] - minValue) / (maxValue - minValue) else 0f
            pixels[i] = if (normalizedValue > threshold) color else Color.TRANSPARENT
        }
        maskBitmap.setPixels(pixels, 0, outputWidth, 0, 0, outputWidth, outputHeight)

        return if (targetWidth != outputWidth || targetHeight != outputHeight) {
            val scaledBitmap = Bitmap.createScaledBitmap(maskBitmap, targetWidth, targetHeight, true)
            maskBitmap.recycle()
            scaledBitmap
        } else maskBitmap
    }

    fun drawCircleMarkers(bitmap: Bitmap, circles: List<CircleInfo>, label: String): Bitmap {
        val resultBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(resultBitmap)
        val strokePaint = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 8f; isAntiAlias = true }
        val fillPaint = Paint().apply { color = Color.argb(20, 0, 255, 0); style = Paint.Style.FILL }
        val textPaint = Paint().apply { color = Color.GREEN; textSize = Math.max(40f, bitmap.width * 0.035f); isAntiAlias = true; isFakeBoldText = true; setShadowLayer(4f, 2f, 2f, Color.BLACK) }
        
        circles.forEach { circle ->
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius, fillPaint)
            canvas.drawCircle(circle.centerX, circle.centerY, circle.radius, strokePaint)
            canvas.drawText(label, circle.centerX - 100, circle.centerY - circle.radius - 20, textPaint)
            
            val markerLength = 30f
            val markerPaint = Paint(strokePaint).apply { strokeWidth = 10f }
            val r = circle.radius; val cx = circle.centerX; val cy = circle.centerY
            canvas.drawLine(cx - markerLength / 2, cy - r, cx + markerLength / 2, cy - r, markerPaint)
            canvas.drawLine(cx - markerLength / 2, cy + r, cx + markerLength / 2, cy + r, markerPaint)
            canvas.drawLine(cx - r, cy - markerLength / 2, cx - r, cy + markerLength / 2, markerPaint)
            canvas.drawLine(cx + r, cy - markerLength / 2, cx + r, cy + markerLength / 2, markerPaint)
        }
        return resultBitmap
    }

    fun addWatermark(original: Bitmap, text: String): Bitmap {
        val result = original.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val textPaint = Paint().apply { color = Color.WHITE; textSize = result.width * 0.030f; isAntiAlias = true; isFakeBoldText = true; setShadowLayer(5f, 2f, 2f, Color.BLACK) }
        val bounds = android.graphics.Rect()
        textPaint.getTextBounds(text, 0, text.length, bounds)
        val padding = result.width * 0.02f
        val x = result.width - bounds.width() - padding
        val y = result.height - padding
        val bgPaint = Paint().apply { color = Color.argb(130, 0, 0, 0); style = Paint.Style.FILL }
        canvas.drawRect(android.graphics.RectF(x - padding / 2, y - bounds.height() - padding / 2, result.width.toFloat(), result.height.toFloat()), bgPaint)
        canvas.drawText(text, x, y, textPaint)
        return result
    }

    // ★ 核心修復：讓單一組織也支援 DisplayMode (原圖、灰階、長度)
    fun createSingleModelBitmap(
        originalBitmap: Bitmap, 
        tissueResult: MultiModelHelper.TissueResult,
        displayModeIndex: Int = 0,
        maxP1: android.graphics.Point? = null,
        maxP2: android.graphics.Point? = null,
        maxLengthCm: Float = 0f
    ): Bitmap {
        // 如果是模式 1 (原圖)，直接返回乾淨的原圖
        if (displayModeIndex == 1) return originalBitmap.copy(Bitmap.Config.ARGB_8888, true)

        val width = originalBitmap.width
        val height = originalBitmap.height
        val outputData = tissueResult.outputData
        val outputShape = tissueResult.outputShape
        val outputWidth = if (outputShape.size >= 4) outputShape[2] else width
        val outputHeight = if (outputShape.size >= 4) outputShape[1] else height
        
        // 模式 2: 灰階模式 (黑底白灰)
        if (displayModeIndex == 2) {
            val maskBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(outputWidth * outputHeight)
            
            // 根據原本顏色的亮度，轉換成對應深淺的灰色，讓畫面更有層次！
            val c = tissueResult.color
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val grayVal = (r * 0.299 + g * 0.587 + b * 0.114).toInt().coerceIn(0, 255)
            val grayColor = Color.rgb(grayVal, grayVal, grayVal)
            
            for (i in pixels.indices) {
                pixels[i] = if (outputData[i] > 0.5f) grayColor else Color.BLACK
            }
            maskBitmap.setPixels(pixels, 0, outputWidth, 0, 0, outputWidth, outputHeight)
            
            return if (width != outputWidth || height != outputHeight) {
                Bitmap.createScaledBitmap(maskBitmap, width, height, true).also { maskBitmap.recycle() }
            } else maskBitmap
        }

        // 模式 0 (疊加) 或 模式 3 (長度)：彩色遮罩 + 長度線條
        val outputBitmap = originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(outputBitmap)
        
        val maskBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(outputWidth * outputHeight)
        val color = tissueResult.color
        
        for (i in pixels.indices) {
            pixels[i] = if (outputData[i] > 0.5f) (0x88 shl 24) or (color and 0x00FFFFFF) else Color.TRANSPARENT
        }
        maskBitmap.setPixels(pixels, 0, outputWidth, 0, 0, outputWidth, outputHeight)
        
        val scaledMask = if (width != outputWidth || height != outputHeight) {
            Bitmap.createScaledBitmap(maskBitmap, width, height, true).also { maskBitmap.recycle() }
        } else maskBitmap
        
        canvas.drawBitmap(scaledMask, 0f, 0f, Paint().apply { alpha = 180 })
        
        // 模式 3: 加上長度標記
        if (displayModeIndex == 3 && maxP1 != null && maxP2 != null) {
            val scaleX = width.toFloat() / outputWidth
            val scaleY = height.toFloat() / outputHeight
            val startX = maxP1.x * scaleX
            val startY = maxP1.y * scaleY
            val endX = maxP2.x * scaleX
            val endY = maxP2.y * scaleY
            
            val circlePaint = Paint().apply { this.color = Color.RED; style = Paint.Style.FILL; isAntiAlias = true }
            val linePaint = Paint().apply { this.color = Color.GREEN; strokeWidth = 8f; isAntiAlias = true; style = Paint.Style.STROKE }
            
            canvas.drawLine(startX, startY, endX, endY, linePaint)
            canvas.drawCircle(startX, startY, 15f, circlePaint)
            canvas.drawCircle(endX, endY, 15f, circlePaint)
            if (maxLengthCm > 0) {
                val textPaint = Paint().apply { this.color = Color.GREEN; textSize = Math.max(50f, width * 0.05f); isFakeBoldText = true; setShadowLayer(5f, 2f, 2f, Color.BLACK) }
                canvas.drawText(String.format(Locale.US, "%.2f cm", maxLengthCm), (startX + endX) / 2, (startY + endY) / 2 - 30f, textPaint)
            }
        }
        
        scaledMask.recycle()
        return outputBitmap
    }

    fun createLengthBitmap(bitmap: Bitmap, scaledMask: Bitmap, width: Int, height: Int, maxP1: android.graphics.Point?, maxP2: android.graphics.Point?, maxLengthCm: Float): Bitmap {
        val lengthBmp = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvasLength = Canvas(lengthBmp)
        val layerLength = canvasLength.saveLayer(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), null)
        canvasLength.drawBitmap(scaledMask, 0f, 0f, null)
        canvasLength.drawColor(Color.argb(128, 255, 0, 0), PorterDuff.Mode.SRC_IN)
        canvasLength.restoreToCount(layerLength)

        if (maxP1 != null && maxP2 != null) {
            val scaleX = bitmap.width.toFloat() / width; val scaleY = bitmap.height.toFloat() / height
            val startX = maxP1.x * scaleX; val startY = maxP1.y * scaleY; val endX = maxP2.x * scaleX; val endY = maxP2.y * scaleY
            val circlePaint = Paint().apply { color = Color.RED; style = Paint.Style.FILL; isAntiAlias = true }
            canvasLength.drawLine(startX, startY, endX, endY, Paint().apply { color = Color.GREEN; strokeWidth = 8f; isAntiAlias = true; style = Paint.Style.STROKE })
            canvasLength.drawCircle(startX, startY, 15f, circlePaint); canvasLength.drawCircle(endX, endY, 15f, circlePaint)
            if (maxLengthCm > 0) {
                val textPaint = Paint().apply { color = Color.GREEN; textSize = Math.max(50f, bitmap.width * 0.05f); isFakeBoldText = true; setShadowLayer(5f, 2f, 2f, Color.BLACK) }
                canvasLength.drawText(String.format(Locale.US, "%.2f cm", maxLengthCm), (startX + endX) / 2, (startY + endY) / 2 - 30f, textPaint)
            }
        }
        return lengthBmp
    }

    fun createFilteredCombinedBitmap(bitmap: Bitmap, scaledMask: Bitmap, combinedBitmap: Bitmap): Bitmap {
        val tempCombined = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvasCombined = Canvas(tempCombined)
        val layerCombined = canvasCombined.saveLayer(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), null)
        canvasCombined.drawBitmap(scaledMask, 0f, 0f, null)
        canvasCombined.drawBitmap(combinedBitmap, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        canvasCombined.restoreToCount(layerCombined)
        return tempCombined
    }

    fun createFilteredGrayscaleBitmap(bitmap: Bitmap, scaledMask: Bitmap, grayscaleBitmap: Bitmap): Bitmap {
        val tempGray = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvasGray = Canvas(tempGray)
        canvasGray.drawColor(Color.BLACK)
        val layerGray = canvasGray.saveLayer(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), null)
        canvasGray.drawBitmap(scaledMask, 0f, 0f, null)
        canvasGray.drawBitmap(grayscaleBitmap, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        canvasGray.restoreToCount(layerGray)
        return tempGray
    }

    fun createTissueGridBitmap(original: Bitmap, individualResults: Map<String, MultiModelHelper.TissueResult>, overlayBitmap: Bitmap?): Bitmap {
        val gridWidth = original.width; val gridHeight = original.height; val cellW = gridWidth / 3; val cellH = gridHeight / 3
        val resultBmp = Bitmap.createBitmap(gridWidth, gridHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(resultBmp).apply { drawColor(Color.BLACK) }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; textSize = cellH * 0.1f; style = Paint.Style.FILL; isFakeBoldText = true; setShadowLayer(5f, 2f, 2f, Color.BLACK) }
        val smallOriginal = Bitmap.createScaledBitmap(original, cellW, cellH, true)
        val smallCombined = if (overlayBitmap != null) Bitmap.createScaledBitmap(overlayBitmap, cellW, cellH, true) else Bitmap.createBitmap(cellW, cellH, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }

        val tasks = listOf(
            Pair("Original(原圖)", smallOriginal), Pair("Overlay(疊加)", smallCombined),
            Pair("Wound(傷口)", individualResults["gt_tissue"]), Pair("Gran.(肉芽)", individualResults["granulation"]),
            Pair("Slough(腐肉)", individualResults["slough"]), Pair("Necr.(壞死)", individualResults["necrotic_tissue"]),
            Pair("Epi.(上皮)", individualResults["epithelization"]), Pair("Tendon(肌腱)", individualResults["tendon"]),
            Pair("Adhes.(黏合)", individualResults["bond"])
        )

        for (i in tasks.indices) {
            val destX = ((i % 3) * cellW).toFloat(); val destY = ((i / 3) * cellH).toFloat()
            val data = tasks[i].second

            if (data is Bitmap) canvas.drawBitmap(data, destX, destY, null)
            else if (data is MultiModelHelper.TissueResult) {
                canvas.drawBitmap(smallOriginal, destX, destY, null)
                val mask = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
                val pixels = IntArray(512 * 512)
                
                val color = data.color
                
                for (p in data.outputData.indices) pixels[p] = if (data.outputData[p] > 0.5f) (0x88 shl 24) or (color and 0x00FFFFFF) else Color.TRANSPARENT
                mask.setPixels(pixels, 0, 512, 0, 0, 512, 512)
                val scaledMask = Bitmap.createScaledBitmap(mask, cellW, cellH, true)
                canvas.drawBitmap(scaledMask, destX, destY, null)
                mask.recycle(); scaledMask.recycle()
            }
            canvas.drawText(tasks[i].first, destX + 15f, destY + cellH * 0.12f, textPaint)
        }
        smallOriginal.recycle(); smallCombined.recycle()
        return resultBmp
    }
}
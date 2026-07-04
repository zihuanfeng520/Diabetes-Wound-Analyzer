package com.example.topics_diabetes

import android.content.Context
import android.content.res.Configuration
import java.text.SimpleDateFormat
import java.util.*

object ReportGenerator {

    // ★ 核心修復：強制根據 App 內部的語言設定，產生正確語系的 Context
    private fun getLocalizedContext(context: Context): Context {
        val prefs = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
        val langPref = prefs.getInt("REPORT_LANGUAGE", 0)
        
        val locale = when (langPref) {
            1 -> Locale.TRADITIONAL_CHINESE
            2 -> Locale.ENGLISH
            else -> Locale.getDefault()
        }
        
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    fun getLocalizedModelName(context: Context, jsonName: String): String {
        val locContext = getLocalizedContext(context)
        return when (jsonName.lowercase(Locale.ROOT)) {
            "傷口範圍", "wound area", "wound_area", "gt_tissue" -> locContext.getString(R.string.tissue_wound_area)
            "最大長度", "max length", "max_length" -> locContext.getString(R.string.trend_max_length) 
            "肉芽組織", "granulation" -> locContext.getString(R.string.tissue_granulation)
            "腐肉組織", "slough" -> locContext.getString(R.string.tissue_slough)
            "肌腱組織", "tendon" -> locContext.getString(R.string.tissue_tendon)
            "壞死組織", "necrosis", "necrotic_tissue" -> locContext.getString(R.string.tissue_necrosis)
            "上皮化組織", "epithelialization", "epithelization" -> locContext.getString(R.string.tissue_epithelial)
            "黏合組織", "adhesive", "bond" -> locContext.getString(R.string.tissue_adhesive)
            else -> jsonName
        }
    }

    fun pixelsToRealArea(
        pixelCount: Int,
        calibrationFactor: Float,
        referenceCirclePixels: Int,
        imageWidth: Int,
        imageHeight: Int
    ): Float {
        if (calibrationFactor <= 0 || referenceCirclePixels <= 0) return 0f
        val imageAreaPixels = imageWidth * imageHeight
        val scaleFactor = imageAreaPixels.toFloat() / (imageWidth * imageHeight)
        val adjustedRefPixels = referenceCirclePixels / scaleFactor
        return (pixelCount / adjustedRefPixels) * calibrationFactor
    }

    fun formatArea(area: Float): String {
        return String.format(Locale.US, "%.2f cm²", area)
    }

    fun createScreenReport(
        context: Context,
        multiResult: MultiModelHelper.MultiModelResult,
        detectedCircles: List<CircleInfo>,
        calibrationFactor: Float,
        currentStickerDiameter: Float,
        currentMaxLengthCm: Float,
        filteredPixelCounts: Map<String, Int>,
        referenceCirclePixels: Int,
        bmpW: Int,
        bmpH: Int,
        processingTime: Long
    ): String {
        val locContext = getLocalizedContext(context) // ★ 使用翻譯官
        return buildString {
            appendLine(locContext.getString(R.string.report_title))
            appendLine()
            if (detectedCircles.isNotEmpty()) {
                if (calibrationFactor > 0) {
                    appendLine(locContext.getString(R.string.report_marker_detected, currentStickerDiameter))
                    appendLine(locContext.getString(R.string.report_calibration_factor, "%.4f".format(calibrationFactor)))
                    if (currentMaxLengthCm > 0) appendLine(locContext.getString(R.string.report_max_length, "%.2f".format(currentMaxLengthCm)))
                } else {
                    appendLine(locContext.getString(R.string.analysis_marker_calibration_failed))
                }
                appendLine()
            } else { 
                appendLine(locContext.getString(R.string.report_no_marker))
                appendLine() 
            }
            
            appendLine(locContext.getString(R.string.report_tissue_distribution))
            appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
            
            val woundPixels = filteredPixelCounts["gt_tissue"] ?: (multiResult.individualResults["gt_tissue"]?.pixelCount ?: 1)
            val totalWoundArea = pixelsToRealArea(woundPixels, calibrationFactor, referenceCirclePixels, bmpW, bmpH)
            
            multiResult.individualResults.forEach { (modelId, result) ->
                val pixelArea = filteredPixelCounts[modelId] ?: result.pixelCount
                val realArea = pixelsToRealArea(pixelArea, calibrationFactor, referenceCirclePixels, bmpW, bmpH)
                appendLine("• ${getLocalizedModelName(context, result.modelName)}")
                appendLine(locContext.getString(R.string.report_pixel_count, pixelArea))
                if (calibrationFactor > 0) {
                    appendLine(locContext.getString(R.string.report_actual_area, formatArea(realArea)))
                } else {
                    appendLine(locContext.getString(R.string.report_relative_area, "%.2f".format(pixelArea / 100.0)))
                }
                
                if (modelId == "gt_tissue") {
                    appendLine(locContext.getString(R.string.analysis_ratio_100_base))
                } else {
                    val correctPercentage = if (woundPixels > 0) (pixelArea.toFloat() / woundPixels) * 100 else 0f
                    appendLine(locContext.getString(R.string.report_percentage, "%.2f".format(correctPercentage)))
                }
                appendLine()
            }
            appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
            appendLine()
            appendLine(locContext.getString(R.string.report_overall_statistics))
            appendLine(locContext.getString(R.string.report_total_pixels, multiResult.overallStatistics.totalPixels))
            if (calibrationFactor > 0) {
                appendLine(locContext.getString(R.string.report_total_wound_area, formatArea(totalWoundArea))) 
            } else {
                appendLine("• " + locContext.getString(R.string.report_relative_area, "%.2f".format(multiResult.overallStatistics.totalPixels / 100.0)))
            }
            appendLine()
            appendLine(locContext.getString(R.string.analysis_time_taken, processingTime))
            appendLine()
            if (calibrationFactor > 0) {
                appendLine(locContext.getString(R.string.report_note_calibrated, currentStickerDiameter))
            } else {
                appendLine(locContext.getString(R.string.report_note_uncalibrated))
            }
        }
    }

    fun createHistoricalReport(
        context: Context,
        woundArea: Float,
        maxLength: Float,
        tissuePercentages: Map<String, Float>
    ): String {
        val locContext = getLocalizedContext(context)
        return buildString {
            appendLine(locContext.getString(R.string.report_title))
            appendLine()
            
            if (woundArea > 0) {
                appendLine(locContext.getString(R.string.report_total_wound_area, formatArea(woundArea)))
                if (maxLength > 0) {
                    appendLine(locContext.getString(R.string.report_max_length, "%.2f".format(maxLength)))
                }
            } else {
                appendLine(locContext.getString(R.string.report_note_uncalibrated))
            }
            appendLine()
            
            appendLine(locContext.getString(R.string.report_tissue_distribution))
            appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
            
            appendLine("• ${getLocalizedModelName(context, "gt_tissue")}")
            if (woundArea > 0) {
                appendLine(locContext.getString(R.string.report_actual_area, formatArea(woundArea)))
            }
            appendLine(locContext.getString(R.string.analysis_ratio_100_base))
            appendLine()
            
            tissuePercentages.forEach { (modelId, percent) ->
                if (percent > 0f) {
                    appendLine("• ${getLocalizedModelName(context, modelId)}")
                    if (woundArea > 0) {
                        val tissueArea = woundArea * (percent / 100f)
                        appendLine(locContext.getString(R.string.report_actual_area, formatArea(tissueArea)))
                    }
                    appendLine(locContext.getString(R.string.report_percentage, "%.2f".format(percent)))
                    appendLine()
                }
            }
            appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
        }
    }

    fun generateReport(
        context: Context,
        multiResult: MultiModelHelper.MultiModelResult,
        group: WoundGroupEntity,
        detectedCircles: List<CircleInfo>,
        calibrationFactor: Float,
        currentStickerDiameter: Float,
        currentMaxLengthCm: Float,
        filteredPixelCounts: Map<String, Int>,
        referenceCirclePixels: Int,
        bitmapWidth: Int,
        bitmapHeight: Int
    ): String {
        val locContext = getLocalizedContext(context)
        return buildString {
            appendLine(locContext.getString(R.string.report_title))
            
            val timeStr = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault()).format(Date())
            appendLine(locContext.getString(R.string.wound_detail_analysis_time, timeStr))
            
            val displayId = group.barcode.ifEmpty { group.name.ifEmpty { locContext.getString(R.string.detail_record_unknown_id) } }
            appendLine(locContext.getString(R.string.detail_record_barcode, displayId))
            
            val locStr = group.location.ifEmpty { locContext.getString(R.string.detail_record_unknown_loc) }
            appendLine(locContext.getString(R.string.detail_record_location, locStr))
            appendLine()

            if (detectedCircles.isNotEmpty()) {
                if (calibrationFactor > 0) {
                    appendLine(locContext.getString(R.string.report_marker_detected, currentStickerDiameter))
                    appendLine(locContext.getString(R.string.report_calibration_factor, String.format(Locale.US, "%.4f", calibrationFactor)))
                    if (currentMaxLengthCm > 0) appendLine(locContext.getString(R.string.report_max_length, String.format(Locale.US, "%.2f", currentMaxLengthCm)))
                } else {
                    appendLine(locContext.getString(R.string.analysis_marker_calibration_failed))
                }
                appendLine()
            }

            appendLine(locContext.getString(R.string.report_tissue_distribution))
            appendLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")

            val woundPixels = filteredPixelCounts["gt_tissue"] ?: (multiResult.individualResults["gt_tissue"]?.pixelCount ?: 1)

            multiResult.individualResults.forEach { (modelId, tissueResult) ->
                val pixelArea = filteredPixelCounts[modelId] ?: tissueResult.pixelCount
                val realArea = pixelsToRealArea(pixelArea, calibrationFactor, referenceCirclePixels, bitmapWidth, bitmapHeight)
                
                appendLine("• ${getLocalizedModelName(context, tissueResult.modelName)}")
                appendLine(locContext.getString(R.string.report_pixel_count, pixelArea))
                
                if (calibrationFactor > 0) {
                    appendLine(locContext.getString(R.string.report_actual_area, formatArea(realArea)))
                } else {
                    appendLine(locContext.getString(R.string.report_relative_area, String.format(Locale.US, "%.2f", pixelArea / 100.0)))
                }
                
                if (modelId == "gt_tissue") {
                    appendLine(locContext.getString(R.string.analysis_ratio_100_base))
                } else {
                    val percentage = if(woundPixels > 0) (pixelArea.toFloat() / woundPixels) * 100 else 0f
                    appendLine(locContext.getString(R.string.report_percentage, String.format(Locale.US, "%.2f", percentage)))
                }
                appendLine()
            }
            
            if (calibrationFactor > 0) {
                appendLine()
                appendLine(locContext.getString(R.string.report_note_calibrated, currentStickerDiameter))
            } else {
                appendLine()
                appendLine(locContext.getString(R.string.report_note_uncalibrated))
            }
        }
    }
}
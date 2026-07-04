package com.example.topics_diabetes

import android.content.Context
import android.util.Log
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 綠圓校準輔助類
 * 功能:
 * 1. 根據綠圓計算像素到實際尺寸的比例
 * 2. 計算傷口的實際面積
 * 3. 提供尺寸標註功能
 */
class GreenCircleCalibration {

    companion object {
        private const val TAG = "GreenCircleCalibration"

        // 標準綠圓直徑 (可配置)
        const val STANDARD_CIRCLE_DIAMETER_MM = 12.0  // 12mm 直徑的綠色貼紙
        const val ALTERNATIVE_DIAMETER_MM = 15.0      // 備選: 15mm
        const val LEGACY_DIAMETER_MM = 20.0           // 舊版: 20mm
    }

    data class CalibrationInfo(
        val pixelsPerMm: Double,          // 像素/毫米比例
        val mmPerPixel: Double,           // 毫米/像素比例
        val circleRadiusPixels: Float,    // 偵測到的圓半徑(像素)
        val circleDiameterMm: Double,     // 使用的圓直徑(毫米)
        val imageWidth: Int,              // 影像寬度
        val imageHeight: Int,             // 影像高度
        val isCalibrated: Boolean         // 是否已校準
    )

    data class AreaMeasurement(
        val pixelCount: Int,              // 像素數量
        val areaSquareMm: Double,         // 面積(平方毫米)
        val areaSquareCm: Double,         // 面積(平方厘米)
        val perimeter: Double = 0.0,      // 周長(毫米)
        val boundingBoxWidth: Double = 0.0,   // 外框寬度(毫米)
        val boundingBoxHeight: Double = 0.0   // 外框高度(毫米)
    )

    private var currentCalibration: CalibrationInfo? = null

    fun calibrateWithDetectedCircle(
        circle: CircleCandidate,
        imageWidth: Int,
        imageHeight: Int,
        circleDiameterMm: Double = STANDARD_CIRCLE_DIAMETER_MM
    ): CalibrationInfo {
        val radiusPixels = circle.radius
        val diameterPixels = radiusPixels * 2
        val pixelsPerMm = diameterPixels / circleDiameterMm
        val mmPerPixel = circleDiameterMm / diameterPixels

        val calibration = CalibrationInfo(
            pixelsPerMm = pixelsPerMm,
            mmPerPixel = mmPerPixel,
            circleRadiusPixels = radiusPixels,
            circleDiameterMm = circleDiameterMm,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            isCalibrated = true
        )
        currentCalibration = calibration
        return calibration
    }

    fun calculateRealArea(
        pixelCount: Int,
        calibration: CalibrationInfo? = currentCalibration
    ): AreaMeasurement? {
        if (calibration == null || !calibration.isCalibrated) return null
        val areaSquareMm = pixelCount * calibration.mmPerPixel.pow(2)
        val areaSquareCm = areaSquareMm / 100.0
        return AreaMeasurement(pixelCount, areaSquareMm, areaSquareCm)
    }

    fun calculateMultiModelAreas(
        modelResults: Map<String, Int>, 
        calibration: CalibrationInfo? = currentCalibration
    ): Map<String, AreaMeasurement>? {
        if (calibration == null || !calibration.isCalibrated) return null
        return modelResults.mapValues { (modelId, pixelCount) ->
            val area = calculateRealArea(pixelCount, calibration)
            area ?: AreaMeasurement(pixelCount, 0.0, 0.0)
        }
    }

    fun calculateRealDistance(
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        calibration: CalibrationInfo? = currentCalibration
    ): Double? {
        if (calibration == null || !calibration.isCalibrated) return null
        val distancePixels = sqrt((x2 - x1).pow(2) + (y2 - y1).pow(2))
        return distancePixels * calibration.mmPerPixel
    }

    fun getCurrentCalibration(): CalibrationInfo? = currentCalibration

    fun resetCalibration() {
        currentCalibration = null
    }

    // ★ 替換為語言包字串
    fun generateCalibrationReport(context: Context, calibration: CalibrationInfo? = currentCalibration): String {
        if (calibration == null || !calibration.isCalibrated) {
            return context.getString(R.string.analysis_uncalibrated)
        }

        return buildString {
            appendLine(context.getString(R.string.calib_report_title))
            appendLine(context.getString(R.string.calib_std_diameter, calibration.circleDiameterMm.toString()))
            appendLine(context.getString(R.string.calib_detected_radius, calibration.circleRadiusPixels.toInt()))
            appendLine(context.getString(R.string.calib_image_size, calibration.imageWidth, calibration.imageHeight))
            appendLine(context.getString(R.string.calib_ratio_px_mm, "%.2f".format(calibration.pixelsPerMm)))
            appendLine(context.getString(R.string.calib_ratio_mm_px, "%.3f".format(calibration.mmPerPixel)))
            appendLine(context.getString(R.string.calib_1cm2_px, (calibration.pixelsPerMm.pow(2) * 100).toInt()))
        }
    }

    // ★ 替換為語言包字串
    fun validateCalibration(context: Context, calibration: CalibrationInfo): ValidationResult {
        val issues = mutableListOf<String>()

        if (calibration.pixelsPerMm < 5 || calibration.pixelsPerMm > 200) {
            issues.add(context.getString(R.string.calib_ratio_abnormal, "%.2f".format(calibration.pixelsPerMm)))
        }

        if (calibration.circleRadiusPixels < 20 || calibration.circleRadiusPixels > 500) {
            issues.add(context.getString(R.string.calib_radius_abnormal, calibration.circleRadiusPixels.toInt()))
        }

        val isValid = issues.isEmpty()

        return ValidationResult(
            isValid = isValid,
            issues = issues,
            recommendation = if (isValid) {
                context.getString(R.string.calib_valid)
            } else {
                context.getString(R.string.calib_invalid_recalib)
            }
        )
    }

    data class ValidationResult(
        val isValid: Boolean,
        val issues: List<String>,
        val recommendation: String
    )
}

fun DetectionResult.getCalibrationInfo(
    imageWidth: Int,
    imageHeight: Int,
    circleDiameterMm: Double = GreenCircleCalibration.STANDARD_CIRCLE_DIAMETER_MM
): GreenCircleCalibration.CalibrationInfo? {
    if (!detected || circles.isEmpty()) return null
    val bestCircle = circles.maxByOrNull { it.score } ?: return null
    val calibration = GreenCircleCalibration()
    return calibration.calibrateWithDetectedCircle(bestCircle, imageWidth, imageHeight, circleDiameterMm)
}

class MultiModelCalibrationHelper {

    private val calibration = GreenCircleCalibration()

    data class IntegratedAnalysisReport(
        val calibrationInfo: GreenCircleCalibration.CalibrationInfo?,
        val modelAreas: Map<String, GreenCircleCalibration.AreaMeasurement>,
        val totalWoundArea: GreenCircleCalibration.AreaMeasurement?,
        val tissuePercentages: Map<String, Double>,
        val recommendations: List<String>
    )

    // ★ 傳入 Context 給建議生成器使用
    fun generateIntegratedReport(
        context: Context,
        detectionResult: DetectionResult,
        modelResults: Map<String, Int>,  
        modelNames: Map<String, String>, 
        imageWidth: Int,
        imageHeight: Int
    ): IntegratedAnalysisReport {

        val calibrationInfo = detectionResult.getCalibrationInfo(imageWidth, imageHeight)
        val modelAreas = if (calibrationInfo != null) {
            calibration.calculateMultiModelAreas(modelResults, calibrationInfo) ?: emptyMap()
        } else {
            emptyMap()
        }

        val totalPixels = modelResults.values.sum()
        val totalArea = if (calibrationInfo != null) {
            calibration.calculateRealArea(totalPixels, calibrationInfo)
        } else {
            null
        }

        val tissuePercentages = if (totalPixels > 0) {
            modelResults.mapValues { (_, pixels) -> (pixels.toDouble() / totalPixels) * 100.0 }
        } else {
            emptyMap()
        }

        val recommendations = generateRecommendations(
            context, // ★ 傳遞
            tissuePercentages,
            modelNames,
            calibrationInfo != null
        )

        return IntegratedAnalysisReport(
            calibrationInfo = calibrationInfo,
            modelAreas = modelAreas,
            totalWoundArea = totalArea,
            tissuePercentages = tissuePercentages,
            recommendations = recommendations
        )
    }

    // ★ 替換為語言包字串
    private fun generateRecommendations(
        context: Context,
        percentages: Map<String, Double>,
        modelNames: Map<String, String>,
        isCalibrated: Boolean
    ): List<String> {
        val recommendations = mutableListOf<String>()

        if (!isCalibrated) {
            recommendations.add(context.getString(R.string.recom_no_marker))
            recommendations.add(context.getString(R.string.recom_put_marker))
        }

        val necroticTotal = percentages.filter { it.key.contains("necrotic") || it.key.contains("necrosis") }.values.sum()
        val granulationTotal = percentages.filter { it.key.contains("granulation") }.values.sum()
        val epithelizationTotal = percentages.filter { it.key.contains("epithelization") }.values.sum()
        val sloughTotal = percentages.filter { it.key.contains("slough") }.values.sum()

        when {
            necroticTotal > 30 -> recommendations.add(context.getString(R.string.recom_necrotic_high, necroticTotal.toInt()))
            necroticTotal > 10 -> recommendations.add(context.getString(R.string.recom_necrotic_med, necroticTotal.toInt()))
        }

        if (sloughTotal > 20) {
            recommendations.add(context.getString(R.string.recom_slough_high, sloughTotal.toInt()))
        }

        when {
            granulationTotal > 50 -> recommendations.add(context.getString(R.string.recom_granulation_high, granulationTotal.toInt()))
            granulationTotal < 20 -> recommendations.add(context.getString(R.string.recom_granulation_low, granulationTotal.toInt()))
        }

        if (epithelizationTotal > 20) {
            recommendations.add(context.getString(R.string.recom_epi_high, epithelizationTotal.toInt()))
        }

        return recommendations
    }
}